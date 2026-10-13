package atrium.features.adminconnectionsmodels

import atrium.core.api.ApiError
import atrium.core.i18n.plural
import atrium.core.i18n.t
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
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.id
import atrium.core.ui.toast
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** The connection dialog's target. */
private data class Editing(
    val kind: ConnKind,
    val index: Int?,
)

/** How many models each connection offers right now (from `GET /api/models/base`). */
private data class Counts(
    val openai: Map<Int, Int>,
    val ollama: Map<Int, Int>,
) {
    fun of(
        kind: ConnKind,
        index: Int,
    ): Int = (if (kind == ConnKind.OpenAI) openai else ollama)[index] ?: 0

    companion object {
        fun of(models: List<ProviderModel>): Counts {
            val rows = ModelsLogic.merge(models, emptyList())
            val openai = mutableMapOf<Int, Int>()
            val ollama = mutableMapOf<Int, Int>()
            for (m in rows) {
                when (val s = m.source) {
                    is ModelSource.OpenAI -> {
                        s.index?.let { openai[it] = (openai[it] ?: 0) + 1 }
                    }

                    is ModelSource.Ollama -> {
                        s.indexes.forEach { ollama[it] = (ollama[it] ?: 0) + 1 }
                    }

                    ModelSource.Missing -> {}
                }
            }
            return Counts(openai, ollama)
        }
    }
}

/** Admin → Connections: OpenAI-compatible and Ollama connections, plus connection options. */
val ConnectionsPage =
    FC<Props>("AdminConnectionsPage") {
        val (state, setState) = useState<ConnectionsState?>(null)
        val (loadError, setLoadError) = useState<ApiError?>(null)
        val (options, setOptions) = useState<ConnectionsOptions?>(null)
        val (counts, setCounts) = useState<Counts?>(null)
        val (reload, setReload) = useState(0)
        val (countsVersion, setCountsVersion) = useState(0)
        val (editing, setEditing) = useState<Editing?>(null)
        val (removing, setRemoving) = useState<Editing?>(null)
        val (busy, setBusy) = useState(false)
        val (checks, setChecks) = useState<Map<String, CheckResult?>>(emptyMap())

        useEffect(reload) {
            try {
                val (o, l, opts) =
                    coroutineScope {
                        val o = async { ConnectionsApi.openai() }
                        val l = async { ConnectionsApi.ollama() }
                        val opts = async { ConnectionsApi.options() }
                        Triple(o.await(), l.await(), opts.await())
                    }
                setState(
                    ConnectionsState(o.enabled == true, ConnectionsLogic.openaiList(o), l.enabled == true, ConnectionsLogic.ollamaList(l)),
                )
                setOptions(opts)
                setLoadError(null)
            } catch (e: ApiError) {
                setLoadError(e)
            }
        }
        useEffect(reload, countsVersion) {
            try {
                setCounts(Counts.of(ConnectionsApi.providerModels()))
            } catch (_: ApiError) {
                setCounts(null)
            }
        }

        /** Store one kind's list and switch; the page shows what the server stored. */
        suspend fun store(
            kind: ConnKind,
            enabled: Boolean,
            list: List<Connection>,
        ) {
            val current = state ?: return
            val next =
                if (kind == ConnKind.OpenAI) {
                    val saved = ConnectionsApi.saveOpenai(ConnectionsLogic.openaiForm(enabled, list))
                    current.copy(openaiEnabled = saved.enabled == true, openai = ConnectionsLogic.openaiList(saved))
                } else {
                    val saved = ConnectionsApi.saveOllama(ConnectionsLogic.ollamaForm(enabled, list))
                    current.copy(ollamaEnabled = saved.enabled == true, ollama = ConnectionsLogic.ollamaList(saved))
                }
            setState(next)
            setChecks { it.filterKeys { k -> !k.startsWith(kind.name) } }
            setCountsVersion { it + 1 }
            refreshAppModels()
        }

        fun connsOf(kind: ConnKind): List<Connection> = if (kind == ConnKind.OpenAI) state?.openai.orEmpty() else state?.ollama.orEmpty()

        fun enabledOf(kind: ConnKind): Boolean = if (kind == ConnKind.OpenAI) state?.openaiEnabled == true else state?.ollamaEnabled == true

        fun act(
            done: String,
            block: suspend () -> Unit,
        ) {
            setBusy(true)
            AppScope.launch {
                try {
                    block()
                    toast(done, ToastKind.Ok)
                } catch (e: Throwable) {
                    toast(ConnectionsLogic.errorText(e), ToastKind.Error)
                }
                setBusy(false)
            }
        }

        fun check(
            kind: ConnKind,
            index: Int,
        ) {
            val conn = connsOf(kind).getOrNull(index) ?: return
            val k = "${kind.name}:$index"
            setChecks { it + (k to null) }
            AppScope.launch {
                val result =
                    try {
                        val r =
                            if (kind ==
                                ConnKind.OpenAI
                            ) {
                                ConnectionsApi.verifyOpenai(conn.url, conn.key, conn.config)
                            } else {
                                ConnectionsApi.verifyOllama(conn.url, conn.key)
                            }
                        ConnectionsLogic.checkResult(kind, r)
                    } catch (e: Throwable) {
                        CheckResult.Failed(ConnectionsLogic.errorText(e))
                    }
                setChecks { it + (k to result) }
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
                            "Where models come from. Every model of a connection that's on appears in Admin › Models and in the model picker.",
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

                state == null -> {
                    Skeleton { lines = 6 }
                }

                else -> {
                    for (ck in ConnKind.entries) {
                        val list = connsOf(ck)
                        val on = enabledOf(ck)
                        val titleId = "$P-${ck.name.lowercase()}-title"
                        section {
                            key = react.Key(ck.name)
                            className = cx("$P-section")
                            ariaLabelledBy = id(titleId)
                            asDynamic()["data-testid"] = "$P-section-${ck.name.lowercase()}"
                            SectionHead {
                                title =
                                    if (ck ==
                                        ConnKind.OpenAI
                                    ) {
                                        t("$P.conn.openai", "OpenAI-compatible APIs")
                                    } else {
                                        t("$P.conn.ollama", "Ollama")
                                    }
                                this.titleId = titleId
                                sub =
                                    if (ck == ConnKind.OpenAI) {
                                        t(
                                            "$P.conn.openai-sub",
                                            "OpenAI and any server that speaks its API: vLLM, LM Studio, llama.cpp, OpenRouter and more.",
                                        )
                                    } else {
                                        t("$P.conn.ollama-sub", "Ollama servers on your machines or network.")
                                    }
                                div {
                                    asDynamic()["data-testid"] = "$P-${ck.name.lowercase()}-enabled"
                                    Toggle {
                                        label = if (on) t("$P.on", "On") else t("$P.off", "Off")
                                        checked = on
                                        disabled = busy
                                        onChange = { v ->
                                            act(
                                                if (v) {
                                                    t("$P.conn.kind-on", "{kind} connections turned on", "kind" to ck.label)
                                                } else {
                                                    t("$P.conn.kind-off", "{kind} connections turned off", "kind" to ck.label)
                                                },
                                            ) { store(ck, v, list) }
                                        }
                                    }
                                }
                                Button {
                                    variant = ButtonVariant.Secondary
                                    size = ButtonSize.Sm
                                    icon = IconName.Plus
                                    testId = "$P-add-${ck.name.lowercase()}"
                                    onClick = { setEditing(Editing(ck, null)) }
                                    +t("$P.conn.add-short", "Add")
                                }
                            }
                            if (!on) {
                                Notice {
                                    kind = NoticeKind.Plain
                                    +t("$P.conn.kind-off-note", "Turned off: models from these connections aren't offered.")
                                }
                            }
                            if (list.isEmpty()) {
                                EmptyState {
                                    icon = IconName.Link
                                    title = t("$P.conn.empty", "No connections yet")
                                    body =
                                        if (ck == ConnKind.OpenAI) {
                                            t("$P.conn.empty-openai", "Add the address and key of an OpenAI-compatible API.")
                                        } else {
                                            t("$P.conn.empty-ollama", "Add the address of an Ollama server.")
                                        }
                                }
                            } else {
                                ul {
                                    className = cx("$P-list")
                                    ariaLabel =
                                        if (ck ==
                                            ConnKind.OpenAI
                                        ) {
                                            t("$P.conn.openai-list", "OpenAI-compatible connections")
                                        } else {
                                            t("$P.conn.ollama-list", "Ollama connections")
                                        }
                                    for ((index, conn) in list.withIndex()) {
                                        ConnectionRow {
                                            key = react.Key("$index:${conn.url}")
                                            this.kind = ck
                                            this.index = index
                                            this.conn = conn
                                            kindOn = on
                                            count = counts?.of(ck, index)
                                            disabled = busy
                                            checked = "${ck.name}:$index" in checks
                                            check = checks["${ck.name}:$index"]
                                            onToggle = { v ->
                                                val name = ConnectionsLogic.displayName(conn.url)
                                                act(
                                                    if (v) {
                                                        t("$P.conn.on-done", "{name} turned on", "name" to name)
                                                    } else {
                                                        t(
                                                            "$P.conn.off-done",
                                                            "{name} turned off",
                                                            "name" to name,
                                                        )
                                                    },
                                                ) {
                                                    store(
                                                        ck,
                                                        on,
                                                        list.mapIndexed { i, c ->
                                                            if (i ==
                                                                index
                                                            ) {
                                                                ConnectionsLogic.withEnabled(c, v)
                                                            } else {
                                                                c
                                                            }
                                                        },
                                                    )
                                                }
                                            }
                                            onCheck = { check(ck, index) }
                                            onEdit = { setEditing(Editing(ck, index)) }
                                            onRemove = { setRemoving(Editing(ck, index)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    options?.let { opts ->
                        section {
                            className = cx("$P-section")
                            ariaLabelledBy = id("$P-options-title")
                            SectionHead {
                                title = t("$P.conn.options", "Options")
                                titleId = "$P-options-title"
                            }
                            div {
                                className = cx("$P-card", "$P-options")
                                SwitchRow {
                                    label = t("$P.conn.direct", "People can add their own connections")
                                    description =
                                        t(
                                            "$P.conn.direct-hint",
                                            "Each person can connect an OpenAI-compatible API from their settings. Their key stays in their browser.",
                                        )
                                    checked = opts.directConnections
                                    disabled = busy
                                    testId = "$P-opt-direct"
                                    onChange = { v ->
                                        act(t("$P.saved", "Saved")) {
                                            setOptions(ConnectionsApi.saveOptions(opts.copy(directConnections = v)))
                                            refreshAppModels(config = true)
                                        }
                                    }
                                }
                                SwitchRow {
                                    label = t("$P.conn.cache", "Remember the model list")
                                    description =
                                        t(
                                            "$P.conn.cache-hint",
                                            "Faster start-up: the list is only re-read when an admin refreshes it, not on every visit.",
                                        )
                                    checked = opts.baseModelsCache
                                    disabled = busy
                                    testId = "$P-opt-cache"
                                    onChange = { v ->
                                        act(
                                            t("$P.saved", "Saved"),
                                        ) { setOptions(ConnectionsApi.saveOptions(opts.copy(baseModelsCache = v))) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        editing?.let { e ->
            ConnectionDialog {
                key = react.Key("${e.kind}:${e.index}")
                kind = e.kind
                this.editing = e.index?.let { connsOf(e.kind).getOrNull(it) }
                onClose = { setEditing(null) }
                onSave = { conn ->
                    store(e.kind, enabledOf(e.kind), ConnectionsLogic.upsert(connsOf(e.kind), e.index, conn))
                    setEditing(null)
                    toast(
                        if (e.index ==
                            null
                        ) {
                            t("$P.conn.added", "Connection added")
                        } else {
                            t("$P.conn.saved", "Connection saved")
                        },
                        ToastKind.Ok,
                    )
                }
            }
        }
        val target = removing?.let { r -> connsOf(r.kind).getOrNull(r.index ?: -1)?.let { r to it } }
        ConfirmDialog {
            open = target != null
            title = t("$P.conn.remove-title", "Remove this connection?")
            message =
                t(
                    "$P.conn.remove-msg",
                    "Models from {name} will no longer be offered. Changes made to those models in Admin › Models are kept and apply again if you add it back.",
                    "name" to (target?.second?.url?.let(ConnectionsLogic::displayName) ?: ""),
                )
            confirmLabel = t("$P.conn.remove", "Remove")
            danger = true
            this.busy = busy
            onCancel = { setRemoving(null) }
            onConfirm = {
                val (r, _) = target!!
                act(t("$P.conn.removed", "Connection removed")) {
                    store(r.kind, enabledOf(r.kind), ConnectionsLogic.remove(connsOf(r.kind), r.index!!))
                    setRemoving(null)
                }
            }
        }
    }

private external interface ConnectionRowProps : Props {
    var kind: ConnKind
    var index: Int
    var conn: Connection
    var kindOn: Boolean
    var count: Int?
    var disabled: Boolean
    var checked: Boolean
    var check: CheckResult?
    var onToggle: (Boolean) -> Unit
    var onCheck: () -> Unit
    var onEdit: () -> Unit
    var onRemove: () -> Unit
}

private val ConnectionRow =
    FC<ConnectionRowProps>("AdminConnectionsRow") { props ->
        val conn = props.conn
        val kind = props.kind
        val name = ConnectionsLogic.displayName(conn.url)
        val live = props.kindOn && conn.enabled
        li {
            className = cx("$P-row", "$P-row--off".takeIf { !live })
            asDynamic()["data-testid"] = "$P-conn-row"
            asDynamic()["data-url"] = conn.url
            div {
                className = cx("$P-row-main")
                div {
                    className = cx("$P-row-title")
                    span {
                        className = cx("$P-row-name")
                        +name
                    }
                    conn.prefixId?.let {
                        Tag {
                            tone = TagTone.Muted
                            +t("$P.conn.prefix-tag", "prefix {p}", "p" to it)
                        }
                    }
                    if (conn.azure) {
                        Tag {
                            tone = TagTone.Muted
                            +"Azure"
                        }
                    }
                }
                div {
                    className = cx("$P-row-meta")
                    when {
                        !conn.enabled -> {
                            Tag {
                                tone = TagTone.Warn
                                +t("$P.off", "Off")
                            }
                        }

                        !props.kindOn -> {
                            Tag {
                                tone = TagTone.Muted
                                +t("$P.conn.paused", "Paused")
                            }
                        }

                        props.count == 0 -> {
                            Tag {
                                tone = TagTone.Danger
                                +t("$P.conn.no-models", "No models")
                            }
                        }

                        props.count != null -> {
                            Tag {
                                tone = TagTone.Ok
                                +plural(props.count!!, "model", "models")
                            }
                        }

                        else -> {}
                    }
                    span {
                        +listOfNotNull(
                            if (conn.connectionType(kind) == "local") t("$P.conn.local", "Local") else t("$P.conn.external", "External"),
                            when {
                                kind == ConnKind.OpenAI && conn.authType == "none" -> t("$P.conn.no-key", "no key")
                                kind == ConnKind.OpenAI && conn.authType == "session" -> t("$P.conn.session", "person's session")
                                conn.key.isNotBlank() -> t("$P.conn.key-set", "key set")
                                kind == ConnKind.OpenAI -> t("$P.conn.key-missing", "no key")
                                else -> null
                            },
                            conn.modelIds.takeIf { it.isNotEmpty() }?.let {
                                t(
                                    "$P.conn.only",
                                    "only {n}",
                                    "n" to plural(it.size, "model", "models"),
                                )
                            },
                            conn.tags.takeIf { it.isNotEmpty() }?.let { t("$P.conn.tags-list", "tags: {t}", "t" to it.joinToString(", ")) },
                        ).joinToString(" · ")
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
                    icon = IconName.Refresh
                    label = t("$P.conn.check-one", "Check {name}", "name" to name)
                    testId = "$P-conn-row-check"
                    onClick = props.onCheck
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
            if (props.checked) {
                div {
                    className = cx("$P-row-check")
                    CheckView {
                        this.kind = kind
                        result = props.check
                        busy = props.check == null
                    }
                }
            }
        }
    }
