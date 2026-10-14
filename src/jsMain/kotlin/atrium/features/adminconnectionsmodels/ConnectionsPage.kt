package atrium.features.adminconnectionsmodels

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.Connection
import atrium.core.server.ConnectionCheckResult
import atrium.core.server.ConnectionOrder
import atrium.core.server.ModelsSettings
import atrium.core.server.ModelsSettingsUpdate
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.id
import atrium.core.ui.toast
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** A row's check: running (null result) or done. */
private data class RowCheck(
    val result: ConnectionCheckResult?,
    val error: String? = null,
)

/**
 * Admin → Connections: every connection in order (the first one serves a model id several offer), add / edit /
 * check / refresh / reorder / remove, the master switch of each kind, and the connection options of the models
 * settings (personal connections, list caching, timeouts).
 */
val ConnectionsPage =
    FC<Props>("AdminConnectionsPage") {
        val changed = useModelsChanged()
        val (list, setList) = useState<List<Connection>?>(null)
        val (settings, setSettings) = useState<ModelsSettings?>(null)
        val (loadError, setLoadError) = useState<ApiProblem?>(null)
        val (reload, setReload) = useState(0)
        val (editing, setEditing) = useState<Connection?>(null)
        val (adding, setAdding) = useState(false)
        val (removing, setRemoving) = useState<Connection?>(null)
        val (busy, setBusy) = useState(false)
        val (checks, setChecks) = useState<Map<String, RowCheck>>(emptyMap())

        useEffect(reload, changed) {
            try {
                val (l, s) =
                    coroutineScope {
                        val l = async { Server.models.listConnections() }
                        val s = async { Server.models.getModelsSettings() }
                        l.await() to s.await()
                    }
                setList(l.items)
                setSettings(s)
                setLoadError(null)
            } catch (e: ApiProblem) {
                setLoadError(e)
            }
        }

        fun replace(c: Connection) = setList { cur -> cur?.map { if (it.id == c.id) c else it } }

        fun act(
            done: String?,
            block: suspend () -> Unit,
        ) {
            setBusy(true)
            AppScope.launch {
                try {
                    block()
                    done?.let { toast(it, ToastKind.Ok) }
                } catch (e: Throwable) {
                    toast(problemText(e), ToastKind.Error)
                    if (e is ApiProblem && (e.code == ApiProblem.VERSION_MISMATCH || e.code == ApiProblem.NOT_FOUND)) setReload { it + 1 }
                }
                setBusy(false)
            }
        }

        suspend fun saveSettings(patch: ModelsSettingsUpdate) {
            setSettings(Server.models.updateModelsSettings(patch, ifMatch = settings?.version))
        }

        fun move(
            index: Int,
            by: Int,
        ) {
            val cur = list ?: return
            val ids = ModelsLogic.move(cur.map { it.id }, index, by)
            if (ids == cur.map { it.id }) return
            val name = cur[index].name
            act(t("$P.conn.moved", "{name} moved", "name" to name)) {
                setList(Server.models.reorderConnections(ConnectionOrder(ids)).items)
            }
        }

        fun check(c: Connection) {
            setChecks { it + (c.id to RowCheck(null)) }
            AppScope.launch {
                val r =
                    try {
                        RowCheck(Server.models.checkConnection(c.id))
                    } catch (e: Throwable) {
                        RowCheck(null, problemText(e))
                    }
                setChecks { it + (c.id to r) }
            }
        }

        div {
            className = cx("ui-page", "$P-page")
            asDynamic()["data-testid"] = "$P-connections-page"
            div {
                className = cx("ui-page-head", "$P-head")
                div {
                    className = cx("$P-heading")
                    h1 {
                        className = cx("ui-page-title")
                        +t("$P.conn.title", "Connections")
                    }
                    p {
                        className = cx("ui-page-sub")
                        +t(
                            "$P.conn.sub",
                            "Where models come from. Every model of a connection that's on appears in Admin › Models and, for the people allowed to use it, in the model picker.",
                        )
                    }
                }
            }
            when {
                loadError != null -> {
                    LoadError {
                        what = t("$P.conn.what", "connections")
                        error = loadError
                    }
                    if (!isDenied(loadError)) {
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            icon = IconName.Refresh
                            onClick = { setReload(reload + 1) }
                            +t("$P.retry", "Try again")
                        }
                    }
                }

                list == null || settings == null -> {
                    Skeleton { lines = 6 }
                }

                else -> {
                    section {
                        className = cx("$P-section")
                        ariaLabelledBy = id("$P-conn-list-title")
                        asDynamic()["data-testid"] = "$P-connections"
                        SectionHead {
                            title = t("$P.conn.list", "Connections")
                            titleId = "$P-conn-list-title"
                            sub =
                                t(
                                    "$P.conn.list-sub",
                                    "In order: when two connections offer the same model id, the first one serves it.",
                                )
                            Button {
                                variant = ButtonVariant.Ghost
                                size = ButtonSize.Sm
                                icon = IconName.Refresh
                                testId = "$P-refresh-all"
                                disabled = busy || list.isEmpty()
                                onClick = {
                                    act(t("$P.conn.refreshed-all", "Model lists read again")) {
                                        setList(Server.models.refreshAllConnections().items)
                                    }
                                }
                                +t("$P.conn.refresh-all", "Refresh all")
                            }
                            Button {
                                variant = ButtonVariant.Secondary
                                size = ButtonSize.Sm
                                icon = IconName.Plus
                                testId = "$P-add-connection"
                                onClick = { setAdding(true) }
                                +t("$P.conn.add-short", "Add connection")
                            }
                        }
                        if (list.isEmpty()) {
                            EmptyState {
                                icon = IconName.Link
                                title = t("$P.conn.empty", "No connections yet")
                                body =
                                    t("$P.conn.empty-body", "Add the address of an OpenAI-compatible API, an Ollama server or Anthropic.")
                            }
                        } else {
                            ul {
                                className = cx("$P-list")
                                ariaLabel = t("$P.conn.list", "Connections")
                                for ((index, conn) in list.withIndex()) {
                                    ConnectionRow {
                                        key = react.Key(conn.id)
                                        this.conn = conn
                                        this.index = index
                                        last = index == list.lastIndex
                                        kindOn = Kinds.isOn(settings, conn.kind)
                                        disabled = busy
                                        check = checks[conn.id]
                                        onToggle = { v ->
                                            act(
                                                if (v) {
                                                    t("$P.conn.on-done", "{name} turned on", "name" to conn.name)
                                                } else {
                                                    t("$P.conn.off-done", "{name} turned off", "name" to conn.name)
                                                },
                                            ) {
                                                replace(
                                                    AdminApi.patchConnection(
                                                        conn.id,
                                                        JsonObject(mapOf("enabled" to JsonPrimitive(v))),
                                                        conn.version,
                                                    ),
                                                )
                                            }
                                        }
                                        onMove = { by -> move(index, by) }
                                        onCheck = { check(conn) }
                                        onRefresh = {
                                            act(t("$P.conn.refreshed", "Model list of {name} read again", "name" to conn.name)) {
                                                replace(Server.models.refreshConnection(conn.id))
                                            }
                                        }
                                        onEdit = { setEditing(conn) }
                                        onRemove = { setRemoving(conn) }
                                    }
                                }
                            }
                        }
                    }

                    section {
                        className = cx("$P-section")
                        ariaLabelledBy = id("$P-kinds-title")
                        SectionHead {
                            title = t("$P.conn.kinds", "Kinds of connection")
                            titleId = "$P-kinds-title"
                            sub =
                                t(
                                    "$P.conn.kinds-sub",
                                    "Turning a kind off pauses all its connections (people's own too); nothing else changes.",
                                )
                        }
                        div {
                            className = cx("$P-card", "$P-options")
                            for (k in Kinds.all) {
                                val locked = Kinds.settingKey(k) in settings.lockedFields
                                SwitchRow {
                                    key = react.Key(k.value)
                                    label = Kinds.label(k)
                                    description = Kinds.description(k) + if (locked) " " + lockedNote() else ""
                                    checked = Kinds.isOn(settings, k)
                                    disabled = busy || locked
                                    testId = "$P-kind-${k.value}"
                                    onChange = { v ->
                                        act(
                                            if (v) {
                                                t("$P.conn.kind-on", "{kind} connections turned on", "kind" to Kinds.label(k))
                                            } else {
                                                t("$P.conn.kind-off", "{kind} connections paused", "kind" to Kinds.label(k))
                                            },
                                        ) {
                                            saveSettings(Kinds.switchPatch(k, v))
                                            setList(Server.models.listConnections().items)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    OptionsSection {
                        this.settings = settings
                        disabled = busy
                        onToggle = { label, patch -> act(label) { saveSettings(patch) } }
                        onSave = { patch -> saveSettings(patch) }
                    }
                }
            }
        }

        if (adding || editing != null) {
            ConnectionDialog {
                key = react.Key(editing?.id ?: "new")
                this.editing = editing
                onClose = {
                    setAdding(false)
                    setEditing(null)
                }
                onSaved = { c, created ->
                    setList { cur -> if (created) cur.orEmpty() + c else cur?.map { if (it.id == c.id) c else it } }
                    setAdding(false)
                    setEditing(null)
                    toast(if (created) t("$P.conn.added", "Connection added") else t("$P.conn.saved", "Connection saved"), ToastKind.Ok)
                }
            }
        }
        ConfirmDialog {
            open = removing != null
            title = t("$P.conn.remove-title", "Remove this connection?")
            message =
                t(
                    "$P.conn.remove-msg",
                    "Models from {name} will no longer be offered. Changes made to those models in Admin › Models are kept and apply again if a connection offers them later.",
                    "name" to (removing?.name ?: ""),
                )
            confirmLabel = t("$P.conn.remove", "Remove")
            danger = true
            this.busy = busy
            onCancel = { setRemoving(null) }
            onConfirm = {
                val target = removing!!
                act(t("$P.conn.removed", "Connection removed")) {
                    Server.models.deleteConnection(target.id)
                    setList { cur -> cur?.filter { it.id != target.id } }
                    setRemoving(null)
                }
            }
        }
    }

internal fun lockedNote() = t("$P.locked", "Set by the server's environment.")

private external interface ConnectionRowProps : Props {
    var conn: Connection
    var index: Int
    var last: Boolean
    var kindOn: Boolean
    var disabled: Boolean
    var check: RowCheck?
    var onToggle: (Boolean) -> Unit
    var onMove: (Int) -> Unit
    var onCheck: () -> Unit
    var onRefresh: () -> Unit
    var onEdit: () -> Unit
    var onRemove: () -> Unit
}

private val ConnectionRow =
    FC<ConnectionRowProps>("AdminConnectionsRow") { props ->
        val conn = props.conn
        val name = conn.name
        val live = props.kindOn && conn.enabled
        val (status, tone) = ConnectionsLogic.statusLabel(conn)
        li {
            className = cx("$P-row", "$P-row--off".takeIf { !live })
            asDynamic()["data-testid"] = "$P-conn-row"
            asDynamic()["data-connection-id"] = conn.id
            asDynamic()["data-name"] = conn.name
            div {
                className = cx("$P-row-main")
                div {
                    className = cx("$P-row-title")
                    span {
                        className = cx("$P-row-name")
                        +name
                    }
                    Tag {
                        this.tone = TagTone.Muted
                        +Kinds.label(conn.kind)
                    }
                    span {
                        asDynamic()["data-testid"] = "$P-conn-status"
                        asDynamic()["data-status"] = conn.status.value
                        Tag {
                            this.tone =
                                when (tone) {
                                    "ok" -> TagTone.Ok
                                    "warn" -> TagTone.Warn
                                    "danger" -> TagTone.Danger
                                    else -> TagTone.Muted
                                }
                            +status
                        }
                    }
                    conn.prefix?.let {
                        Tag {
                            this.tone = TagTone.Muted
                            +t("$P.conn.prefix-tag", "prefix {p}", "p" to it)
                        }
                    }
                    if (conn.azure != null) {
                        Tag {
                            this.tone = TagTone.Muted
                            +"Azure"
                        }
                    }
                }
                div {
                    className = cx("$P-row-meta")
                    span {
                        +listOfNotNull(
                            ConnectionsLogic.displayUrl(conn.baseUrl),
                            if (conn.locality == "local") t("$P.conn.local", "Local") else t("$P.conn.external", "External"),
                            when {
                                conn.auth.type.value == "api_key" -> {
                                    if (conn.apiKey !=
                                        null
                                    ) {
                                        t("$P.conn.key-set", "key set")
                                    } else {
                                        t("$P.conn.key-missing", "no key")
                                    }
                                }

                                else -> {
                                    AuthTypes.label(conn.auth.type.value).lowercase()
                                }
                            },
                            conn.modelAllowlist.takeIf { it.isNotEmpty() }?.let {
                                t("$P.conn.only", "only {n}", "n" to (if (it.size == 1) "1 model" else "${it.size} models"))
                            },
                            conn.tags.takeIf { it.isNotEmpty() }?.let { t("$P.conn.tags-list", "tags: {t}", "t" to it.joinToString(", ")) },
                            conn.headers.takeIf { it.isNotEmpty() }?.let {
                                t("$P.conn.headers-n", "{n} extra headers", "n" to it.size)
                            },
                        ).joinToString(" · ")
                    }
                }
                conn.lastError?.let { err ->
                    div {
                        className = cx("$P-row-error")
                        asDynamic()["data-testid"] = "$P-conn-error"
                        Notice {
                            kind = NoticeKind.Warn
                            +t(
                                "$P.conn.last-error",
                                "The last model list read failed: {msg}",
                                "msg" to err.message,
                            )
                        }
                    }
                }
            }
            div {
                className = cx("$P-row-actions")
                Toggle {
                    label = t("$P.conn.use", "Use {name}", "name" to name)
                    hideLabel = true
                    checked = conn.enabled
                    disabled = props.disabled
                    onChange = props.onToggle
                }
                IconButton {
                    icon = IconName.Up
                    label = t("$P.conn.up", "Move {name} up", "name" to name)
                    testId = "$P-conn-row-up"
                    disabled = props.disabled || props.index == 0
                    onClick = { props.onMove(-1) }
                }
                IconButton {
                    icon = IconName.Down
                    label = t("$P.conn.down", "Move {name} down", "name" to name)
                    testId = "$P-conn-row-down"
                    disabled = props.disabled || props.last
                    onClick = { props.onMove(1) }
                }
                IconButton {
                    icon = IconName.Check
                    label = t("$P.conn.check-one", "Check {name}", "name" to name)
                    testId = "$P-conn-row-check"
                    onClick = props.onCheck
                }
                IconButton {
                    icon = IconName.Refresh
                    label = t("$P.conn.refresh-one", "Read the model list of {name} again", "name" to name)
                    testId = "$P-conn-row-refresh"
                    disabled = props.disabled || !conn.enabled
                    onClick = props.onRefresh
                }
                IconButton {
                    icon = IconName.Pencil
                    label = t("$P.conn.edit-one", "Edit {name}", "name" to name)
                    testId = "$P-conn-row-edit"
                    onClick = props.onEdit
                }
                IconButton {
                    icon = IconName.Trash
                    label = t("$P.conn.remove-one", "Remove {name}", "name" to name)
                    testId = "$P-conn-row-remove"
                    disabled = props.disabled
                    onClick = props.onRemove
                }
            }
            props.check?.let { c ->
                div {
                    className = cx("$P-row-check")
                    if (c.error != null) {
                        Notice {
                            kind = NoticeKind.Error
                            +c.error
                        }
                    } else {
                        CheckView {
                            kindValue = conn.kind.value
                            result = c.result
                            busy = c.result == null
                        }
                    }
                }
            }
        }
    }

private external interface OptionsSectionProps : Props {
    var settings: ModelsSettings
    var disabled: Boolean
    var onToggle: (String, ModelsSettingsUpdate) -> Unit
    var onSave: suspend (ModelsSettingsUpdate) -> Unit
}

/** Options of the models settings that concern connections: personal connections, list caching and timeouts. */
private val OptionsSection =
    FC<OptionsSectionProps>("AdminConnectionsOptions") { props ->
        val s = props.settings
        val locked = s.lockedFields.toSet()
        val (draft, setDraft) = useState { LimitsDraft.of(s) }
        val (base, setBase) = useState(s)
        val (saving, setSaving) = useState(false)
        val (error, setError) = useState<String?>(null)
        // The section changed on the server (another admin, or a switch here): show its values unless edited.
        if (base.version != s.version) {
            setBase(s)
            if (draft == LimitsDraft.of(base)) setDraft(LimitsDraft.of(s))
        }
        val dirty = draft != LimitsDraft.of(s)
        val errors = draft.errors()

        section {
            className = cx("$P-section")
            ariaLabelledBy = id("$P-options-title")
            asDynamic()["data-testid"] = "$P-options"
            SectionHead {
                title = t("$P.conn.options", "Options")
                titleId = "$P-options-title"
            }
            div {
                className = cx("$P-card", "$P-options")
                SwitchRow {
                    label = t("$P.conn.personal", "People can add their own connections")
                    description =
                        t(
                            "$P.conn.personal-hint",
                            "With the permission to, people add their own API keys in their settings; only they see those models. Their keys are stored encrypted on the server.",
                        ) + if ("personalConnectionsEnabled" in locked) " " + lockedNote() else ""
                    checked = s.personalConnectionsEnabled
                    disabled = props.disabled || "personalConnectionsEnabled" in locked
                    testId = "$P-opt-personal"
                    onChange = { v -> props.onToggle(t("$P.saved", "Saved"), ModelsSettingsUpdate(personalConnectionsEnabled = v)) }
                }
                SwitchRow {
                    label = t("$P.conn.cache", "Keep model lists until refreshed")
                    description =
                        t(
                            "$P.conn.cache-hint",
                            "Lists are only read again when an admin refreshes them. Off: lists older than the age below are read again in the background.",
                        ) + if ("cacheModelLists" in locked) " " + lockedNote() else ""
                    checked = s.cacheModelLists
                    disabled = props.disabled || "cacheModelLists" in locked
                    testId = "$P-opt-cache"
                    onChange = { v -> props.onToggle(t("$P.saved", "Saved"), ModelsSettingsUpdate(cacheModelLists = v)) }
                }
                form {
                    className = cx("$P-limits")
                    noValidate = true
                    asDynamic()["data-testid"] = "$P-limits"
                    onSubmit = { e ->
                        e.preventDefault()
                        if (errors.isEmpty() && dirty) {
                            setSaving(true)
                            setError(null)
                            AppScope.launch {
                                try {
                                    props.onSave(draft.patch(s))
                                    toast(t("$P.saved", "Saved"), ToastKind.Ok)
                                } catch (e: Throwable) {
                                    setError(problemText(e))
                                }
                                setSaving(false)
                            }
                        }
                    }
                    div {
                        className = cx("$P-grid3")
                        for ((field, label, value) in draft.fields()) {
                            TextField {
                                key = react.Key(field)
                                this.label = label
                                this.value = value
                                inputId = "$P-limit-$field"
                                type = "number"
                                disabled = field in locked
                                hint = if (field in locked) lockedNote() else null
                                this.error = errors[field]
                                onChange = { v -> setDraft(draft.with(field, v)) }
                            }
                        }
                    }
                    error?.let {
                        Notice {
                            kind = NoticeKind.Error
                            +it
                        }
                    }
                    div {
                        className = cx("$P-limits-foot")
                        Button {
                            variant = ButtonVariant.Primary
                            size = ButtonSize.Sm
                            submit = true
                            loading = saving
                            disabled = !dirty || errors.isNotEmpty()
                            testId = "$P-limits-save"
                            +t("$P.conn.limits-save", "Save limits")
                        }
                    }
                }
            }
        }
    }

/** The time limits of the models settings, as typed (seconds). */
data class LimitsDraft(
    val cacheTtl: String,
    val connect: String,
    val firstToken: String,
    val idle: String,
    val list: String,
) {
    fun fields(): List<Triple<String, String, String>> =
        listOf(
            Triple("cacheTtlSeconds", "Re-read lists after (s)", cacheTtl),
            Triple("connectTimeoutMs", "Connect timeout (s)", connect),
            Triple("firstTokenTimeoutMs", "First token timeout (s)", firstToken),
            Triple("idleTimeoutMs", "Between tokens timeout (s)", idle),
            Triple("listTimeoutMs", "Model list timeout (s)", list),
        )

    fun with(
        field: String,
        v: String,
    ): LimitsDraft =
        when (field) {
            "cacheTtlSeconds" -> copy(cacheTtl = v)
            "connectTimeoutMs" -> copy(connect = v)
            "firstTokenTimeoutMs" -> copy(firstToken = v)
            "idleTimeoutMs" -> copy(idle = v)
            else -> copy(list = v)
        }

    fun errors(): Map<String, String> =
        buildMap {
            val ttl = cacheTtl.trim().toIntOrNull()
            if (ttl == null || ttl !in 0..86400) put("cacheTtlSeconds", "0 to 86400 seconds.")
            for ((f, _, v) in fields().drop(1)) {
                val ms = ConnectionsLogic.parseSeconds(v)
                if (v.isBlank() || ms.isFailure) put(f, "Enter a number of seconds above 0.")
            }
        }

    /** Only what changed against [s]. */
    fun patch(s: ModelsSettings): ModelsSettingsUpdate {
        fun ms(v: String) = ConnectionsLogic.parseSeconds(v).getOrNull()
        return ModelsSettingsUpdate(
            cacheTtlSeconds = cacheTtl.trim().toIntOrNull()?.takeIf { it != s.cacheTtlSeconds },
            connectTimeoutMs = ms(connect)?.takeIf { it != s.connectTimeoutMs },
            firstTokenTimeoutMs = ms(firstToken)?.takeIf { it != s.firstTokenTimeoutMs },
            idleTimeoutMs = ms(idle)?.takeIf { it != s.idleTimeoutMs },
            listTimeoutMs = ms(list)?.takeIf { it != s.listTimeoutMs },
        )
    }

    companion object {
        fun of(s: ModelsSettings) =
            LimitsDraft(
                s.cacheTtlSeconds.toString(),
                ConnectionsLogic.secondsText(s.connectTimeoutMs),
                ConnectionsLogic.secondsText(s.firstTokenTimeoutMs),
                ConnectionsLogic.secondsText(s.idleTimeoutMs),
                ConnectionsLogic.secondsText(s.listTimeoutMs),
            )
    }
}
