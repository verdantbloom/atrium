package atrium.features.memoriesvoice

import atrium.core.format.Format
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.Memory
import atrium.core.server.MemoryCreate
import atrium.core.server.MemoryIndexStatus
import atrium.core.server.MemoryKind
import atrium.core.server.MemoryQuery
import atrium.core.server.MemoryQueryResult
import atrium.core.server.MemorySource
import atrium.core.server.MemoryStats
import atrium.core.server.MemoryUpdate
import atrium.core.server.Server
import atrium.core.server.UserSettingsUpdate
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
import atrium.core.session.MySettings
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** Why the list can't be shown (rule 1). */
private enum class Blocked { Off, Denied }

/** The loaded list: the first pages for the current filters. */
private data class ListState(
    val items: List<Memory>? = null,
    val nextCursor: String? = null,
    val loadingMore: Boolean = false,
    val error: String? = null,
)

/** The memory being edited: null id = a new one. */
private data class Draft(
    val id: String? = null,
    val content: String = "",
    val kind: MemoryKind = MemoryKind.Context,
    val group: String = "",
)

private const val PAGE = 50

/**
 * Settings › Personalisation (features/memories.md): "Use memories in chats" (`memoriesEnabled`), the saved memories
 * with server-side search (`q`), kind, source and group filters and sorting, add, edit, delete and delete all (with the
 * count), memories saved by a model linked to their chat, and a check of which memories a message would use
 * (`POST /memories/query`). Live: `memory.changed`, `memories.cleared`, and a reload after reconnecting.
 */
val MemoriesTab =
    FC<Props>("MemoriesTab") {
        val settings = useStore(MySettings)
        useStore(Auth)
        val blocked =
            when {
                !VoiceAccess.memoriesOn() -> Blocked.Off
                !Auth.can("features.memories") -> Blocked.Denied
                else -> null
            }
        val (filter, setFilter) = useState(MemoryFilter())
        val (state, setState) = useState(ListState())
        val (stats, setStats) = useState<MemoryStats?>(null)
        val (tick, setTick) = useState(0)
        val (draft, setDraft) = useState<Draft?>(null)
        val (editorSeq, setEditorSeq) = useState(0)
        val (confirmClear, setConfirmClear) = useState(false)
        val (busy, setBusy) = useState(false)
        val (accessProblem, setAccessProblem) = useState<Blocked?>(null)
        val shownBlock = blocked ?: accessProblem

        // The search waits until typing pauses.
        val (debounced, setDebounced) = useState(filter)
        useEffect(filter) {
            if (filter.query != debounced.query) delay(300)
            setDebounced(filter)
        }

        fun problemOf(e: ApiProblem): Boolean {
            when (e.code) {
                ApiProblem.FEATURE_DISABLED -> setAccessProblem(Blocked.Off)
                ApiProblem.PERMISSION_DENIED -> setAccessProblem(Blocked.Denied)
                else -> return false
            }
            return true
        }

        useEffect(debounced, tick, blocked) {
            if (blocked != null) return@useEffect
            try {
                val page =
                    Server.memories.listMemories(
                        limit = PAGE,
                        q = debounced.q,
                        kind = debounced.kind,
                        source = debounced.source,
                        group = debounced.group,
                        sort = debounced.sort,
                    )
                setState(ListState(page.items, page.nextCursor))
                setAccessProblem(null)
            } catch (e: ApiProblem) {
                if (!problemOf(e)) setState { it.copy(error = e.text) }
            }
        }
        useEffect(tick, blocked) {
            if (blocked != null) return@useEffect
            try {
                setStats(Server.memories.getMemoryStats())
            } catch (e: ApiProblem) {
                problemOf(e)
            }
        }
        // Models save memories during chats; other tabs edit them: follow the user's topic.
        useEffect(Unit) {
            val offs =
                listOf(
                    Realtime.on(RealtimeEvents.MemoryChanged) { _, _ -> setTick { it + 1 } },
                    Realtime.on(RealtimeEvents.MemoriesCleared) { _, _ -> setTick { it + 1 } },
                    Realtime.onReconnect { setTick { it + 1 } },
                )
            try {
                awaitCancellation()
            } finally {
                offs.forEach { it() }
            }
        }

        fun loadMore() {
            val cursor = state.nextCursor ?: return
            setState { it.copy(loadingMore = true) }
            AppScope.launch {
                try {
                    val page =
                        Server.memories.listMemories(
                            cursor = cursor,
                            limit = PAGE,
                            q = debounced.q,
                            kind = debounced.kind,
                            source = debounced.source,
                            group = debounced.group,
                            sort = debounced.sort,
                        )
                    setState { s ->
                        val have = s.items.orEmpty()
                        val ids = have.map { it.id }.toSet()
                        s.copy(items = have + page.items.filter { it.id !in ids }, nextCursor = page.nextCursor, loadingMore = false)
                    }
                } catch (e: ApiProblem) {
                    setState { it.copy(loadingMore = false) }
                    toast(e.text, ToastKind.Error)
                }
            }
        }

        fun edit(d: Draft) {
            setEditorSeq { it + 1 }
            setDraft(d)
        }

        fun remove(m: Memory) {
            setState { s -> s.copy(items = s.items?.filterNot { it.id == m.id }) }
            AppScope.launch {
                try {
                    Server.memories.deleteMemory(m.id)
                    toast(t("memories-voice.memories.deleted", "Memory deleted"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    if (e.isNotFound) {
                        toast(t("memories-voice.memories.gone", "That memory was already gone."), ToastKind.Info)
                    } else {
                        toast(e.text, ToastKind.Error)
                    }
                }
                setTick { it + 1 }
            }
        }

        fun clearAll() {
            setBusy(true)
            AppScope.launch {
                try {
                    Server.memories.deleteAllMemories(confirm = true)
                    setState(ListState(emptyList()))
                    setFilter(MemoryFilter())
                    toast(t("memories-voice.memories.cleared", "All memories deleted"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    toast(e.text, ToastKind.Error)
                }
                setTick { it + 1 }
                setBusy(false)
                setConfirmClear(false)
            }
        }

        val total = stats?.total
        div {
            className = cx("memories-voice-stack")
            asDynamic()["data-testid"] = "memories"
            Card {
                title = t("memories-voice.memories.title", "Memories")
                description =
                    t(
                        "memories-voice.memories.desc",
                        "Facts models can recall about you in any chat: your name, your work, how you like answers.",
                    )
                SettingLine {
                    label = t("memories-voice.memories.use", "Use memories in chats")
                    description =
                        t(
                            "memories-voice.memories.use-desc",
                            "Adds the most useful memories to each reply, and lets models save new ones while you chat.",
                        )
                    Toggle {
                        label = t("memories-voice.memories.use", "Use memories in chats")
                        hideLabel = true
                        checked = settings?.memoriesEnabled ?: false
                        disabled = shownBlock != null || settings == null || !VoiceAccess.canChangeSettings()
                        onChange = { on -> saveSetting(UserSettingsUpdate(memoriesEnabled = on)) }
                    }
                }
                when (shownBlock) {
                    Blocked.Off -> {
                        Notice {
                            kind = NoticeKind.Plain
                            +t("memories-voice.memories.off", "Memories are turned off on this server.")
                        }
                    }

                    Blocked.Denied -> {
                        Notice {
                            kind = NoticeKind.Plain
                            +t("memories-voice.memories.denied", "Your administrator hasn't enabled memories for your account.")
                        }
                    }

                    null -> {}
                }
            }
            if (shownBlock == null) {
                Card {
                    title = t("memories-voice.memories.saved", "Saved memories")
                    description =
                        stats?.let {
                            t(
                                "memories-voice.memories.counts",
                                "{total} · {about} about you · {context} context",
                                "total" to plural(it.total, "memory", "memories"),
                                "about" to it.aboutYou,
                                "context" to it.context,
                            )
                        }
                    testId = "memories-list-card"
                    actions =
                        Button.create {
                            variant = ButtonVariant.Primary
                            size = ButtonSize.Sm
                            icon = IconName.Plus
                            testId = "memories-add"
                            onClick = { edit(Draft()) }
                            +t("memories-voice.memories.add", "Add memory")
                        }
                    Filters {
                        value = filter
                        this.stats = stats
                        onChange = { setFilter(it) }
                    }
                    val items = state.items
                    when {
                        state.error != null -> {
                            Notice {
                                kind = NoticeKind.Error
                                +t("memories-voice.memories.load-failed", "Couldn't load your memories: {detail}", "detail" to state.error)
                            }
                            div {
                                Button {
                                    variant = ButtonVariant.Secondary
                                    size = ButtonSize.Sm
                                    icon = IconName.Refresh
                                    testId = "memories-retry"
                                    onClick = { setTick { it + 1 } }
                                    +t("memories-voice.memories.retry", "Try again")
                                }
                            }
                        }

                        items == null -> {
                            Skeleton { lines = 3 }
                        }

                        items.isEmpty() && !debounced.narrowed -> {
                            EmptyState {
                                icon = IconName.Memory
                                title = t("memories-voice.memories.empty", "No memories yet")
                                body =
                                    t(
                                        "memories-voice.memories.empty-body",
                                        "Add something you'd like every chat to know, or let a model save it while you talk.",
                                    )
                            }
                        }

                        items.isEmpty() -> {
                            p {
                                className = cx("memories-voice-none")
                                asDynamic()["data-testid"] = "memories-no-match"
                                +t("memories-voice.memories.no-match", "No memories match these filters.")
                            }
                        }

                        else -> {
                            p {
                                className = cx("memories-voice-count")
                                asDynamic()["data-testid"] = "memories-count"
                                ariaLive = "polite".unsafeCast<react.dom.aria.AriaLive>()
                                +if (debounced.narrowed || state.nextCursor != null) {
                                    t(
                                        "memories-voice.memories.showing",
                                        "Showing {n}{more}",
                                        "n" to plural(items.size, "memory", "memories"),
                                        "more" to if (state.nextCursor != null) "+" else "",
                                    )
                                } else {
                                    plural(items.size, "memory", "memories")
                                }
                            }
                            ul {
                                className = cx("memories-voice-list")
                                asDynamic()["data-testid"] = "memories-list"
                                for (m in items) {
                                    MemoryItem {
                                        key = react.Key(m.id)
                                        memory = m
                                        onEdit = { edit(Draft(m.id, m.content, m.kind, m.group.orEmpty())) }
                                        onDelete = { remove(m) }
                                    }
                                }
                            }
                            if (state.nextCursor != null) {
                                div {
                                    className = cx("memories-voice-more")
                                    Button {
                                        variant = ButtonVariant.Ghost
                                        size = ButtonSize.Sm
                                        loading = state.loadingMore
                                        testId = "memories-more"
                                        onClick = { loadMore() }
                                        +t("memories-voice.memories.more", "Show more")
                                    }
                                }
                            }
                        }
                    }
                    if (total != null && total > 0) {
                        div {
                            className = cx("memories-voice-foot")
                            Button {
                                variant = ButtonVariant.Danger
                                size = ButtonSize.Sm
                                icon = IconName.Trash
                                testId = "memories-clear"
                                onClick = { setConfirmClear(true) }
                                +t("memories-voice.memories.clear", "Delete all memories ({n})", "n" to total)
                            }
                        }
                    }
                }
                PromptCheck {}
            }
        }
        MemoryEditor {
            key = react.Key("editor-$editorSeq")
            this.draft = draft
            onClose = { setDraft(null) }
            onSaved = { isNew ->
                setDraft(null)
                setTick { it + 1 }
                toast(
                    if (isNew) {
                        t(
                            "memories-voice.memories.added",
                            "Memory saved",
                        )
                    } else {
                        t("memories-voice.memories.updated", "Memory updated")
                    },
                    ToastKind.Ok,
                )
            }
        }
        ConfirmDialog {
            open = confirmClear
            title = t("memories-voice.memories.clear-title", "Delete all memories?")
            message =
                t(
                    "memories-voice.memories.clear-body",
                    "All {n} are removed for good. Models start over knowing nothing about you.",
                    "n" to plural(total ?: 0, "memory", "memories"),
                )
            confirmLabel = t("memories-voice.memories.clear-confirm", "Delete all")
            danger = true
            this.busy = busy
            onConfirm = { clearAll() }
            onCancel = { setConfirmClear(false) }
        }
    }

private external interface FiltersProps : Props {
    var value: MemoryFilter
    var stats: MemoryStats?
    var onChange: (MemoryFilter) -> Unit
}

private val Filters =
    FC<FiltersProps>("MemoriesVoiceFilters") { props ->
        val f = props.value
        val groups = MemoryLogic.groupOptions(props.stats?.groups.orEmpty())
        div {
            className = cx("memories-voice-filters")
            asDynamic()["data-testid"] = "memories-filters"
            div {
                className = cx("memories-voice-search")
                TextField {
                    label = t("memories-voice.memories.search", "Search memories")
                    hideLabel = true
                    type = "search"
                    value = f.query
                    placeholder = t("memories-voice.memories.search-hint", "Search memories")
                    inputId = "memories-search"
                    hint = if (f.tooShort) t("memories-voice.memories.search-short", "Type at least two letters.") else null
                    onChange = { props.onChange(f.copy(query = it)) }
                }
            }
            div {
                asDynamic()["data-testid"] = "memories-filter-kind"
                SelectField {
                    label = t("memories-voice.memories.kind", "Kind")
                    value = f.kind?.value.orEmpty()
                    options =
                        listOf(
                            SelectOption("", t("memories-voice.memories.kind-all", "All kinds")),
                            SelectOption(MemoryKind.AboutYou.value, MemoryLogic.kindLabel(MemoryKind.AboutYou)),
                            SelectOption(MemoryKind.Context.value, MemoryLogic.kindLabel(MemoryKind.Context)),
                        )
                    onChange = { v -> props.onChange(f.copy(kind = v.takeIf { it.isNotEmpty() }?.let { MemoryKind(it) })) }
                }
            }
            div {
                asDynamic()["data-testid"] = "memories-filter-source"
                SelectField {
                    label = t("memories-voice.memories.source", "Saved by")
                    value = f.source?.value.orEmpty()
                    options =
                        listOf(
                            SelectOption("", t("memories-voice.memories.source-all", "Anyone")),
                            SelectOption(MemorySource.Manual.value, t("memories-voice.memories.source-manual", "You")),
                            SelectOption(MemorySource.Model.value, t("memories-voice.memories.source-model", "A model")),
                        )
                    onChange = { v -> props.onChange(f.copy(source = v.takeIf { it.isNotEmpty() }?.let { MemorySource(it) })) }
                }
            }
            if (groups.isNotEmpty() || f.group != null) {
                div {
                    asDynamic()["data-testid"] = "memories-filter-group"
                    SelectField {
                        label = t("memories-voice.memories.group", "Group")
                        value = f.group.orEmpty()
                        options =
                            buildList {
                                add(SelectOption("", t("memories-voice.memories.group-all", "All groups")))
                                groups.forEach { (g, n) -> add(SelectOption(g, "$g ($n)")) }
                                f.group?.takeIf { g -> groups.none { it.first == g } }?.let { add(SelectOption(it, it)) }
                            }
                        onChange = { v -> props.onChange(f.copy(group = v.takeIf { it.isNotEmpty() })) }
                    }
                }
            }
            div {
                asDynamic()["data-testid"] = "memories-sort"
                SelectField {
                    label = t("memories-voice.memories.sort", "Order")
                    value = f.sort
                    options =
                        listOf(
                            SelectOption("-createdAt", t("memories-voice.memories.sort-new", "Newest first")),
                            SelectOption("-updatedAt", t("memories-voice.memories.sort-edited", "Recently edited")),
                        )
                    onChange = { props.onChange(f.copy(sort = it)) }
                }
            }
        }
    }

private external interface MemoryItemProps : Props {
    var memory: Memory
    var onEdit: () -> Unit
    var onDelete: () -> Unit
}

private val MemoryItem =
    FC<MemoryItemProps>("MemoriesVoiceItem") { props ->
        val m = props.memory
        val updated = Format.epochSeconds(m.updatedAt)
        li {
            className = cx("memories-voice-item")
            asDynamic()["data-testid"] = "memory"
            asDynamic()["data-memory-id"] = m.id
            div {
                className = cx("memories-voice-item-body")
                p {
                    className = cx("memories-voice-item-text")
                    asDynamic()["data-testid"] = "memory-content"
                    +m.content
                }
                div {
                    className = cx("memories-voice-item-meta")
                    Tag {
                        tone = if (m.kind == MemoryKind.AboutYou) TagTone.Accent else TagTone.Muted
                        +MemoryLogic.kindLabel(m.kind)
                    }
                    m.group?.let {
                        span {
                            className = cx("memories-voice-path")
                            asDynamic()["data-testid"] = "memory-group"
                            +it
                        }
                    }
                    if (m.source == MemorySource.Model) {
                        span {
                            className = cx("memories-voice-source")
                            asDynamic()["data-testid"] = "memory-source"
                            val model = m.sourceModelId?.let { ModelCatalog.byId(it)?.name ?: it }
                            val chat = MemoryLogic.sourceChat(m)
                            +(
                                model?.let { t("memories-voice.memories.by-model", "Saved by {model}", "model" to it) }
                                    ?: t("memories-voice.memories.by-a-model", "Saved by a model")
                            )
                            if (chat != null) {
                                +" · "
                                Link {
                                    to = "/c/$chat"
                                    testId = "memory-chat"
                                    +t("memories-voice.memories.open-chat", "open the chat")
                                }
                            }
                        }
                    }
                    if (m.indexStatus == MemoryIndexStatus.Pending || m.indexStatus == MemoryIndexStatus.Failed) {
                        span {
                            className = cx("memories-voice-index")
                            title =
                                t(
                                    "memories-voice.memories.index-hint",
                                    "Found by its words now; found by meaning once it is indexed.",
                                )
                            +if (m.indexStatus == MemoryIndexStatus.Pending) {
                                t("memories-voice.memories.indexing", "Indexing…")
                            } else {
                                t("memories-voice.memories.index-failed", "Not indexed")
                            }
                        }
                    }
                    span {
                        className = cx("memories-voice-age")
                        title = Format.dateTime(updated)
                        +t("memories-voice.memories.age", "Updated {age}", "age" to Format.age(updated))
                    }
                }
            }
            div {
                className = cx("memories-voice-item-actions")
                IconButton {
                    icon = IconName.Pencil
                    label = t("memories-voice.memories.edit", "Edit memory")
                    size = ButtonSize.Sm
                    testId = "memory-edit"
                    onClick = { props.onEdit() }
                }
                IconButton {
                    icon = IconName.Trash
                    label = t("memories-voice.memories.delete", "Delete memory")
                    size = ButtonSize.Sm
                    testId = "memory-delete"
                    onClick = { props.onDelete() }
                }
            }
        }
    }

private external interface MemoryEditorProps : Props {
    var draft: Draft?
    var onClose: () -> Unit
    var onSaved: (Boolean) -> Unit
}

private val MemoryEditor =
    FC<MemoryEditorProps>("MemoriesVoiceEditor") { props ->
        val open = props.draft != null
        val (form, setForm) = useState { props.draft ?: Draft() }
        val (contentError, setContentError) = useState<String?>(null)
        val (groupError, setGroupError) = useState<String?>(null)
        val (error, setError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val isNew = form.id == null

        fun save() {
            if (saving) return
            val c = MemoryLogic.contentProblem(form.content)
            val g = MemoryLogic.groupProblem(form.group)
            setContentError(c)
            setGroupError(g)
            if (c != null || g != null) return
            setSaving(true)
            setError(null)
            AppScope.launch {
                try {
                    val content = form.content.trim()
                    val group = MemoryLogic.tidyGroup(form.group)
                    if (form.id == null) {
                        Server.memories.createMemory(MemoryCreate(content = content, kind = form.kind, group = group))
                    } else {
                        Server.memories.updateMemory(
                            form.id,
                            MemoryUpdate(content = content, kind = form.kind, group = group),
                            clear = if (group == null) setOf("group") else emptySet(),
                        )
                    }
                    props.onSaved(form.id == null)
                } catch (e: ApiProblem) {
                    setSaving(false)
                    when {
                        e.code == "memories.limit_reached" -> {
                            setError(t("memories-voice.editor.limit", "You have the most memories allowed. Delete some first."))
                        }

                        e.fieldError("content") != null -> {
                            setContentError(e.fieldError("content")!!.message)
                        }

                        e.fieldError("group") != null -> {
                            setGroupError(e.fieldError("group")!!.message)
                        }

                        e.isNotFound -> {
                            setError(t("memories-voice.editor.gone", "This memory was deleted meanwhile."))
                        }

                        else -> {
                            setError(e.text)
                        }
                    }
                }
            }
        }

        Modal {
            this.open = open
            title = if (isNew) t("memories-voice.editor.add", "Add memory") else t("memories-voice.editor.edit", "Edit memory")
            onClose = props.onClose
            testId = "memory-editor"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        testId = "memory-editor-cancel"
                        onClick = props.onClose
                        +t("memories-voice.editor.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = saving
                        testId = "memory-editor-save"
                        onClick = { save() }
                        +t("memories-voice.editor.save", "Save")
                    }
                }
            div {
                className = cx("memories-voice-form")
                onKeyDown = { e ->
                    if (e.key == "Enter" && (e.ctrlKey || e.metaKey)) {
                        e.preventDefault()
                        save()
                    }
                }
                error?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
                TextArea {
                    label = t("memories-voice.editor.content", "Memory")
                    value = form.content
                    rows = 4
                    inputId = "memory-content"
                    placeholder = t("memories-voice.editor.content-hint", "e.g. I'm a nurse and work night shifts.")
                    hint = t("memories-voice.editor.count", "{n} of 2000 characters", "n" to form.content.trim().length)
                    this.error = contentError
                    onChange = { v ->
                        setForm { it.copy(content = v) }
                        setContentError(null)
                    }
                }
                div {
                    asDynamic()["data-testid"] = "memory-kind"
                    SelectField {
                        label = t("memories-voice.editor.type", "Kind")
                        value = form.kind.value
                        hint =
                            t(
                                "memories-voice.editor.type-hint",
                                "“About you” is always offered to models; “Context” only when it relates to what you ask.",
                            )
                        options =
                            listOf(
                                SelectOption(MemoryKind.AboutYou.value, MemoryLogic.kindLabel(MemoryKind.AboutYou)),
                                SelectOption(MemoryKind.Context.value, MemoryLogic.kindLabel(MemoryKind.Context)),
                            )
                        onChange = { v -> setForm { it.copy(kind = MemoryKind(v)) } }
                    }
                }
                TextField {
                    label = t("memories-voice.editor.path", "Group (optional)")
                    value = form.group
                    inputId = "memory-group"
                    placeholder = "work/projects"
                    hint = t("memories-voice.editor.path-hint", "Slash-separated, to keep related memories together.")
                    this.error = groupError
                    onChange = { v ->
                        setForm { it.copy(group = v) }
                        setGroupError(null)
                    }
                }
            }
        }
    }

/** "Which memories would a message use?" (`POST /memories/query`, rule 9; works before memories are turned on). */
private val PromptCheck =
    FC<Props>("MemoriesVoicePromptCheck") {
        val (text, setText) = useState("")
        val (result, setResult) = useState<MemoryQueryResult?>(null)
        val (busy, setBusy) = useState(false)
        val (error, setError) = useState<String?>(null)

        fun check() {
            if (text.isBlank()) return
            setBusy(true)
            setError(null)
            AppScope.launch {
                try {
                    setResult(Server.memories.queryMemories(MemoryQuery(text = text.trim())))
                } catch (e: ApiProblem) {
                    setError(e.text)
                } finally {
                    setBusy(false)
                }
            }
        }
        Card {
            title = t("memories-voice.check.title", "Try a message")
            description = t("memories-voice.check.desc", "See which memories a model would get for a message, before you turn memories on.")
            testId = "memories-check"
            form {
                className = cx("memories-voice-check")
                asDynamic().noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    check()
                }
                TextField {
                    label = t("memories-voice.check.label", "Message")
                    hideLabel = true
                    value = text
                    inputId = "memories-check-text"
                    placeholder = t("memories-voice.check.placeholder", "e.g. Plan my week")
                    onChange = { setText(it) }
                }
                Button {
                    submit = true
                    variant = ButtonVariant.Secondary
                    size = ButtonSize.Sm
                    loading = busy
                    disabled = text.isBlank()
                    testId = "memories-check-run"
                    +t("memories-voice.check.run", "Check")
                }
            }
            error?.let {
                Notice {
                    kind = NoticeKind.Error
                    +it
                }
            }
            result?.let { r ->
                if (r.items.isEmpty()) {
                    p {
                        className = cx("memories-voice-none")
                        asDynamic()["data-testid"] = "memories-check-none"
                        +t("memories-voice.check.none", "No memories would be added to this message.")
                    }
                } else {
                    ul {
                        className = cx("memories-voice-list", "memories-voice-list--compact")
                        asDynamic()["data-testid"] = "memories-check-result"
                        for (item in r.items) {
                            li {
                                key = react.Key(item.memory.id)
                                className = cx("memories-voice-item")
                                div {
                                    className = cx("memories-voice-item-body")
                                    p {
                                        className = cx("memories-voice-item-text")
                                        +item.memory.content
                                    }
                                    div {
                                        className = cx("memories-voice-item-meta")
                                        Tag {
                                            tone = if (item.matchedBy == "always") TagTone.Accent else TagTone.Muted
                                            +MemoryLogic.matchedLabel(item.matchedBy)
                                        }
                                        item.score?.let { s -> span { +"${(s * 100).toInt()} %" } }
                                    }
                                }
                            }
                        }
                    }
                    p {
                        className = cx("memories-voice-count")
                        +if (r.method == "keyword") {
                            t("memories-voice.check.keyword", "Matched by words (no embedding model is set up).")
                        } else {
                            t("memories-voice.check.similarity", "Matched by meaning.")
                        }
                    }
                }
            }
        }
    }

/** Save a settings change of this feature; the server's reason when it refuses. */
fun saveSetting(
    change: UserSettingsUpdate,
    clear: Set<String> = emptySet(),
    quiet: Boolean = false,
) {
    AppScope.launch {
        try {
            MySettings.patch(change, clear)
            if (!quiet) toast(t("memories-voice.saved", "Saved"), ToastKind.Ok)
        } catch (e: ApiProblem) {
            toast(
                when (e.code) {
                    ApiProblem.PERMISSION_DENIED -> t("memories-voice.denied", "Your administrator manages this setting for your account.")
                    ApiProblem.VALIDATION_FAILED -> e.errors.firstOrNull()?.message ?: e.text
                    else -> e.text
                },
                ToastKind.Error,
            )
        }
    }
}
