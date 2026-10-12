package atrium.features.memoriesvoice

import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.config.Config
import atrium.core.format.Format
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.settings.UserSettings
import atrium.core.socket.Socket
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.streaming.MessageEvents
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
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** Why the list can't be shown. */
private enum class Blocked { Off, Denied }

/** Loading state of the memory list. */
private data class ListState(
    val items: List<Memory>? = null,
    val error: String? = null,
    val blocked: Blocked? = null,
)

/** The memory being edited: null id = a new one. */
private data class Draft(
    val id: String? = null,
    val content: String = "",
    val type: String = MemoryType.CONTEXT,
    val path: String = "",
)

/**
 * Settings › Personalisation: use memories in chats (the `memory` feature of every message), and the list of saved
 * memories with search, add, edit, delete and clear all. Memories models save during chats show up here after the
 * reply finishes.
 */
val MemoriesTab =
    FC<Props>("MemoriesTab") {
        val settings = useStore(UserSettings)
        val config = useStore(Config)
        val user = useStore(Session).user ?: return@FC
        val (state, setState) = useState(ListState())
        val (reload, setReload) = useState(0)
        val (query, setQuery) = useState("")
        val (draft, setDraft) = useState<Draft?>(null)
        val (editorSeq, setEditorSeq) = useState(0)
        val (confirmClear, setConfirmClear) = useState(false)
        val (busy, setBusy) = useState(false)

        val serverOff = !VoiceAccess.memoriesEnabled(config)
        val allowed = VoiceAccess.canUseMemories(user)

        useEffect(reload, serverOff, allowed) {
            if (serverOff) {
                setState(ListState(blocked = Blocked.Off))
                return@useEffect
            }
            if (!allowed) {
                setState(ListState(blocked = Blocked.Denied))
                return@useEffect
            }
            try {
                val items = MemoriesApi.list()
                setState(ListState(items = MemoryLogic.sorted(items)))
            } catch (e: ApiError) {
                setState(
                    when (e.status) {
                        404 -> ListState(blocked = Blocked.Off)
                        403 -> ListState(blocked = Blocked.Denied)
                        else -> ListState(error = e.detail)
                    },
                )
            }
        }
        // Models may save memories during a chat: refresh when a reply finishes, and when the window comes back.
        useEffect(Unit) {
            val off = Socket.onEvent { call -> if (MessageEvents.isTerminal(call.type, call.payload)) setReload { it + 1 } }
            val onFocus: (dynamic) -> Unit = { setReload { it + 1 } }
            browser.addEventListener("focus", onFocus)
            try {
                awaitCancellation()
            } finally {
                off()
                browser.removeEventListener("focus", onFocus)
            }
        }

        val items = state.items
        val shown = items?.filter { MemoryLogic.matches(it, query) }

        fun refresh() = setReload { it + 1 }

        // A fresh editor (and form state) for every opening.
        fun edit(d: Draft) {
            setEditorSeq { it + 1 }
            setDraft(d)
        }

        fun remove(m: Memory) {
            setState { s -> s.copy(items = s.items?.filterNot { it.id == m.id }) }
            AppScope.launch {
                try {
                    if (MemoriesApi.delete(m.id)) {
                        toast(t("memories-voice.memories.deleted", "Memory deleted"), ToastKind.Ok)
                    } else {
                        toast(t("memories-voice.memories.gone", "That memory was already gone."), ToastKind.Info)
                    }
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                }
                refresh()
            }
        }

        fun clearAll() {
            setBusy(true)
            AppScope.launch {
                try {
                    MemoriesApi.deleteAll()
                    setState { s -> s.copy(items = emptyList()) }
                    setQuery("")
                    toast(t("memories-voice.memories.cleared", "All memories deleted"), ToastKind.Ok)
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                    refresh()
                }
                setBusy(false)
                setConfirmClear(false)
            }
        }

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
                            "Adds your saved memories to each message you send, and lets models save new ones.",
                        )
                    Toggle {
                        label = t("memories-voice.memories.use", "Use memories in chats")
                        hideLabel = true
                        checked = VoicePrefs.memoryOn(settings.ui)
                        disabled = state.blocked != null || !settings.loaded
                        onChange = { on -> saveSetting(VoicePrefs.MEMORY_KEY, JsonPrimitive(on)) }
                    }
                }
                when (state.blocked) {
                    Blocked.Off -> {
                        Notice {
                            kind = NoticeKind.Plain
                            +t("memories-voice.memories.off", "Memories are turned off on this server.")
                        }
                    }

                    Blocked.Denied -> {
                        Notice {
                            kind = NoticeKind.Plain
                            +t(
                                "memories-voice.memories.denied",
                                "Your administrator hasn't enabled memories for your account.",
                            )
                        }
                    }

                    null -> {}
                }
            }
            if (state.blocked == null) {
                Card {
                    title = t("memories-voice.memories.saved", "Saved memories")
                    testId = "memories-list-card"
                    actions =
                        Button.create {
                            variant = ButtonVariant.Primary
                            size = ButtonSize.Sm
                            icon = IconName.Plus
                            testId = "memories-add"
                            disabled = items == null
                            onClick = { edit(Draft()) }
                            +t("memories-voice.memories.add", "Add memory")
                        }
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
                                    onClick = { refresh() }
                                    +t("memories-voice.memories.retry", "Try again")
                                }
                            }
                        }

                        items == null -> {
                            Skeleton { lines = 3 }
                        }

                        items.isEmpty() -> {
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

                        else -> {
                            TextField {
                                label = t("memories-voice.memories.search", "Search memories")
                                hideLabel = true
                                type = "search"
                                value = query
                                placeholder = t("memories-voice.memories.search-hint", "Search memories")
                                inputId = "memories-search"
                                onChange = { setQuery(it) }
                            }
                            p {
                                className = cx("memories-voice-count")
                                asDynamic()["data-testid"] = "memories-count"
                                ariaLive = "polite".unsafeCast<react.dom.aria.AriaLive>()
                                +if (query.isBlank()) {
                                    plural(items.size, "memory", "memories")
                                } else {
                                    t("memories-voice.memories.matches", "{n} of {total} match", "n" to shown!!.size, "total" to items.size)
                                }
                            }
                            if (shown!!.isEmpty()) {
                                p {
                                    className = cx("memories-voice-none")
                                    +t("memories-voice.memories.no-match", "No memories match “{q}”.", "q" to query.trim())
                                }
                            } else {
                                ul {
                                    className = cx("memories-voice-list")
                                    asDynamic()["data-testid"] = "memories-list"
                                    for (m in shown) {
                                        MemoryItem {
                                            key = react.Key(m.id)
                                            memory = m
                                            onEdit = { edit(Draft(m.id, m.content, m.type, m.path.orEmpty())) }
                                            onDelete = { remove(m) }
                                        }
                                    }
                                }
                            }
                            div {
                                className = cx("memories-voice-foot")
                                Button {
                                    variant = ButtonVariant.Danger
                                    size = ButtonSize.Sm
                                    icon = IconName.Trash
                                    testId = "memories-clear"
                                    onClick = { setConfirmClear(true) }
                                    +t("memories-voice.memories.clear", "Delete all memories")
                                }
                            }
                        }
                    }
                }
            }
        }
        MemoryEditor {
            key = react.Key("editor-$editorSeq")
            this.draft = draft
            onClose = { setDraft(null) }
            onSaved = { saved, isNew ->
                setDraft(null)
                setState { s ->
                    val rest = s.items.orEmpty().filterNot { it.id == saved.id }
                    s.copy(items = MemoryLogic.sorted(rest + saved))
                }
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
            onFailed = { refresh() }
        }
        ConfirmDialog {
            open = confirmClear
            title = t("memories-voice.memories.clear-title", "Delete all memories?")
            message =
                t(
                    "memories-voice.memories.clear-body",
                    "Every saved memory ({n}) is removed for good. Models start over knowing nothing about you.",
                    "n" to (items?.size ?: 0),
                )
            confirmLabel = t("memories-voice.memories.clear-confirm", "Delete all")
            danger = true
            this.busy = busy
            onConfirm = { clearAll() }
            onCancel = { setConfirmClear(false) }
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
        li {
            className = cx("memories-voice-item")
            asDynamic()["data-testid"] = "memory"
            asDynamic()["data-memory-id"] = m.id
            div {
                className = cx("memories-voice-item-body")
                p {
                    className = cx("memories-voice-item-text")
                    +m.content
                }
                div {
                    className = cx("memories-voice-item-meta")
                    Tag {
                        tone = if (m.type == MemoryType.USER) TagTone.Accent else TagTone.Muted
                        +MemoryLogic.typeLabel(m.type)
                    }
                    m.path?.let {
                        span {
                            className = cx("memories-voice-path")
                            +it
                        }
                    }
                    span {
                        className = cx("memories-voice-age")
                        title = Format.dateTime(m.updatedAt)
                        +if (m.createdBy == null || m.createdBy == "manual") {
                            t("memories-voice.memories.age", "Updated {age}", "age" to Format.age(m.updatedAt))
                        } else {
                            t("memories-voice.memories.age-model", "Saved in a chat · {age}", "age" to Format.age(m.updatedAt))
                        }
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
    var onSaved: (Memory, Boolean) -> Unit

    /** A save failed: the server may still have stored it (a failing embedding answers 500 after the row is written). */
    var onFailed: () -> Unit
}

private val MemoryEditor =
    FC<MemoryEditorProps>("MemoriesVoiceEditor") { props ->
        val open = props.draft != null
        val (form, setForm) = useState { props.draft ?: Draft() }
        val (error, setError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val isNew = form.id == null

        fun save() {
            if (saving) return
            val content = form.content.trim()
            if (content.isEmpty()) {
                setError(t("memories-voice.editor.empty", "Write what should be remembered."))
                return
            }
            setSaving(true)
            setError(null)
            AppScope.launch {
                try {
                    val path = MemoryLogic.tidyPath(form.path)
                    val saved =
                        if (form.id == null) {
                            MemoriesApi.add(AddMemoryForm(content, form.type, path.ifEmpty { null }))
                        } else {
                            MemoriesApi.update(form.id, content, form.type, path)
                        }
                    props.onSaved(saved, form.id == null)
                } catch (e: ApiError) {
                    setSaving(false)
                    setError(e.detail)
                    props.onFailed()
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
                TextArea {
                    label = t("memories-voice.editor.content", "Memory")
                    value = form.content
                    rows = 4
                    inputId = "memory-content"
                    placeholder = t("memories-voice.editor.content-hint", "e.g. I'm a nurse and work night shifts.")
                    this.error = error
                    onChange = { v -> setForm { it.copy(content = v) } }
                }
                SelectField {
                    label = t("memories-voice.editor.type", "Kind")
                    value = form.type
                    hint =
                        t(
                            "memories-voice.editor.type-hint",
                            "“About you” is always shared with models; “Context” only when it relates to what you ask.",
                        )
                    options =
                        listOf(
                            SelectOption(MemoryType.USER, MemoryLogic.typeLabel(MemoryType.USER)),
                            SelectOption(MemoryType.CONTEXT, MemoryLogic.typeLabel(MemoryType.CONTEXT)),
                        )
                    onChange = { v -> setForm { it.copy(type = v) } }
                }
                TextField {
                    label = t("memories-voice.editor.path", "Group (optional)")
                    value = form.path
                    inputId = "memory-path"
                    placeholder = "work/projects"
                    hint = t("memories-voice.editor.path-hint", "Slash-separated, to keep related memories together.")
                    onChange = { v -> setForm { it.copy(path = v) } }
                }
            }
        }
    }

/** Save one `ui` key; shows at once, undone with a message if the server refuses it. */
fun saveSetting(
    key: String,
    value: kotlinx.serialization.json.JsonElement,
) {
    AppScope.launch {
        try {
            UserSettings.save(mapOf(key to value))
            toast(t("memories-voice.saved", "Saved"), ToastKind.Ok)
        } catch (e: ApiError) {
            toast(e.detail, ToastKind.Error)
        }
    }
}
