package atrium.features.sidebar

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.nav.Nav
import atrium.core.server.ChatSummary
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.state.useStoreSelect
import atrium.core.ui.ButtonSize
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.MenuButton
import atrium.core.ui.MenuGroup
import atrium.core.ui.MenuItem
import atrium.core.ui.MenuSeparator
import atrium.core.ui.Modal
import atrium.core.ui.cx
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useId
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLAnchorElement
import web.html.HTMLDivElement

/** What is being dragged inside the sidebar (HTML drag and drop can't read its data during `dragover`). */
sealed interface DragItem {
    data class Chat(
        val chat: ChatSummary,
        val from: String?,
    ) : DragItem

    data class Project(
        val id: String,
    ) : DragItem
}

object Drag {
    var current: DragItem? = null
}

/** A mutable flag that survives re-renders without causing one. */
internal class Flag(
    var on: Boolean = false,
)

/** CSS custom property for nesting depth (indentation). */
internal fun depthStyle(depth: Int): dynamic {
    val style = js("({})")
    style["--depth"] = depth
    return style
}

/** The chat whose row takes the focus when it shows up in its new list (pinned from its menu: a new row). */
internal object RowFocus {
    var pending: String? = null
}

external interface ChatRowProps : Props {
    var chat: ChatSummary

    /** The list the row is in: `pinned`, `chats`, or a project id. */
    var list: String
    var depth: Int
}

/**
 * One chat: a link (Shift-click pins or unpins), its unread / writing dot, its age, and an actions menu (pin, rename,
 * tags, move, copy, download, archive, delete). Draggable onto projects. F2 renames, Delete asks to delete.
 */
val ChatRow =
    FC<ChatRowProps>("SidebarChatRow") { props ->
        val c = props.chat
        val location = useStore(Nav)
        val active = useStoreSelect(SidebarStore) { it.active }
        val (renaming, setRenaming) = useState(false)
        val (deleting, setDeleting) = useState(false)
        val (moving, setMoving) = useState(false)
        val (tagging, setTagging) = useState(false)
        val (settings, setSettings) = useState(false)
        val projectsOn = useStoreSelect(SidebarStore) { it.projectsEnabled }
        val link = useRef<HTMLAnchorElement>(null)
        val refocus = useRef(false)
        // The focus goes back to the row when renaming ends, and to the row in its new list after Pin (the old row,
        // and the menu button that had the focus, went away): unless something else has taken it meanwhile.
        useEffect(renaming) {
            if (renaming) return@useEffect
            val moved = RowFocus.pending == c.id
            if (refocus.current != true && !moved) return@useEffect
            refocus.current = false
            if (moved) RowFocus.pending = null
            val active: dynamic = browser.document.activeElement
            if (active == null || active == browser.document.body) link.current?.focus()
        }
        val href = "/c/${c.id}"
        val current = location.path == href
        val title = c.title?.trim()?.ifEmpty { null } ?: t("sidebar.untitled", "New chat")
        val canDelete = Auth.can("chat.delete")
        val usage = SidebarLogic.usageText(c.usageSummary)
        li {
            className = cx("sidebar-row", "sidebar-row--current".takeIf { current })
            asDynamic().style = depthStyle(props.depth)
            if (renaming) {
                NameField {
                    label = t("sidebar.chat-title", "Chat title")
                    initial = c.title
                    testId = "sidebar-rename-input"
                    onSubmit = { name -> SidebarStore.rename(c, name) }
                    onDone = {
                        refocus.current = true
                        setRenaming(false)
                    }
                }
                return@li
            }
            a {
                this.ref = link
                this.href = href
                className = cx("sidebar-chat")
                this.title =
                    if (usage != null) {
                        t("sidebar.row-hint-usage", "{title} · {usage} · Shift-click to pin", "title" to title, "usage" to usage)
                    } else {
                        t("sidebar.row-hint", "{title} · Shift-click to pin", "title" to title)
                    }
                if (current) asDynamic()["aria-current"] = "page"
                asDynamic()["data-testid"] = "sidebar-chat"
                asDynamic()["data-chat-id"] = c.id
                asDynamic().draggable = true
                onClick = { e ->
                    if (e.shiftKey && !e.ctrlKey && !e.metaKey) {
                        e.preventDefault()
                        SidebarStore.togglePin(c)
                    } else if (!e.ctrlKey && !e.metaKey && !e.altKey && e.asDynamic().button == 0) {
                        e.preventDefault()
                        Nav.go(href)
                    }
                }
                onKeyDown = { e ->
                    when (e.key) {
                        "F2" -> {
                            e.preventDefault()
                            setRenaming(true)
                        }

                        "Delete" -> {
                            if (canDelete) {
                                e.preventDefault()
                                setDeleting(true)
                            }
                        }
                    }
                }
                onDragStart = { e ->
                    Drag.current = DragItem.Chat(c, c.projectId)
                    val dt = e.asDynamic().dataTransfer
                    dt.effectAllowed = "move"
                    dt.setData("text/plain", title)
                }
                onDragEnd = { Drag.current = null }
                span {
                    className = cx("sidebar-dot")
                    asDynamic()["data-state"] =
                        when {
                            c.id in active -> "active"
                            c.unread -> "unread"
                            else -> "idle"
                        }
                }
                span {
                    className = cx("sidebar-chat-title")
                    +title
                }
                if (usage != null) {
                    span {
                        className = cx("sidebar-usage")
                        asDynamic()["data-testid"] = "sidebar-chat-usage"
                        +usage
                    }
                }
                span {
                    className = cx("sidebar-meta")
                    +Format.age(Format.epochSeconds(c.updatedAt))
                }
                if (c.id in active || c.unread) {
                    span {
                        className = cx("sr-only")
                        +(if (c.id in active) t("sidebar.writing", ", reply being written") else t("sidebar.unread", ", unread"))
                    }
                }
            }
            span {
                className = cx("sidebar-row-actions")
                MenuButton {
                    label = t("sidebar.chat-actions", "Actions for {title}", "title" to title)
                    size = ButtonSize.Sm
                    testId = "sidebar-chat-menu"
                    items =
                        buildList {
                            add(
                                MenuItem(
                                    if (c.pinned) t("sidebar.unpin", "Unpin") else t("sidebar.pin", "Pin"),
                                    {
                                        RowFocus.pending = c.id
                                        SidebarStore.togglePin(c)
                                    },
                                    IconName.Pin,
                                    testId = "sidebar-action-pin",
                                ),
                            )
                            add(
                                MenuItem(
                                    t("sidebar.rename", "Rename"),
                                    { setRenaming(true) },
                                    IconName.Pencil,
                                    meta = "F2",
                                    testId = "sidebar-action-rename",
                                ),
                            )
                            if (!c.unread && !current) {
                                add(
                                    MenuItem(
                                        t("sidebar.mark-unread", "Mark as unread"),
                                        { SidebarStore.markUnread(c) },
                                        IconName.Mail,
                                        testId = "sidebar-action-unread",
                                    ),
                                )
                            }
                            add(MenuItem(t("sidebar.tags", "Tags…"), { setTagging(true) }, IconName.Tag, testId = "sidebar-action-tags"))
                            add(
                                MenuItem(
                                    t("sidebar.chat-settings", "Chat settings…"),
                                    { setSettings(true) },
                                    IconName.Sliders,
                                    testId = "sidebar-action-settings",
                                ),
                            )
                            if (projectsOn) {
                                add(
                                    MenuItem(
                                        t("sidebar.move", "Move to project…"),
                                        { setMoving(true) },
                                        IconName.Folder,
                                        testId = "sidebar-action-move",
                                    ),
                                )
                            }
                            if (!projectsOn && c.projectId != null) {
                                add(
                                    MenuItem(
                                        t("sidebar.leave-project", "Remove from project"),
                                        { SidebarStore.moveChat(c, null) },
                                        IconName.Folder,
                                        testId = "sidebar-action-leave-project",
                                    ),
                                )
                            }
                            add(
                                MenuItem(
                                    t("sidebar.copy", "Make a copy"),
                                    { SidebarStore.duplicate(c) },
                                    IconName.Copy,
                                    testId = "sidebar-action-copy",
                                ),
                            )
                            if (Auth.can("chat.export")) {
                                add(MenuGroup(t("sidebar.download", "Download")))
                                for (f in ExportFormat.entries) {
                                    add(
                                        MenuItem(
                                            f.label,
                                            { downloadChat(c.id, c.title, f) },
                                            IconName.Download,
                                            testId = "sidebar-action-export-${f.id}",
                                        ),
                                    )
                                }
                                add(MenuSeparator)
                            }
                            add(
                                MenuItem(
                                    t("sidebar.archive", "Archive"),
                                    { SidebarStore.archive(c) },
                                    IconName.Archive,
                                    testId = "sidebar-action-archive",
                                ),
                            )
                            if (canDelete) {
                                add(MenuSeparator)
                                add(
                                    MenuItem(
                                        t("sidebar.delete", "Delete"),
                                        { setDeleting(true) },
                                        IconName.Trash,
                                        danger = true,
                                        testId = "sidebar-action-delete",
                                    ),
                                )
                            }
                        }
                }
            }
        }
        ConfirmDialog {
            open = deleting
            this.title = t("sidebar.delete-title", "Delete chat?")
            message = t("sidebar.delete-body", "“{title}” and all its messages will be deleted. This can't be undone.", "title" to title)
            confirmLabel = t("sidebar.delete", "Delete")
            danger = true
            onConfirm = {
                setDeleting(false)
                SidebarStore.delete(c)
            }
            onCancel = { setDeleting(false) }
        }
        if (settings) {
            ChatSettingsDialog {
                chatId = c.id
                chatTitle = title
                onClose = { setSettings(false) }
            }
        }
        if (tagging) {
            TagsDialog {
                chat = c
                onClose = { setTagging(false) }
            }
        }
        if (moving) {
            val projects = SidebarStore.value.projects
            PickProjectDialog {
                this.title = t("sidebar.move-title", "Move “{title}”", "title" to title)
                options =
                    listOf(PickOption(null, t("sidebar.no-project", "No project"), current = c.projectId == null)) +
                    projects
                        .map { PickOption(it.id, SidebarLogic.path(projects, it.id), current = it.id == c.projectId) }
                        .sortedBy { it.label.lowercase() }
                onPick = { id ->
                    setMoving(false)
                    SidebarStore.moveChat(c, id)
                }
                onClose = { setMoving(false) }
            }
        }
    }

/** A choice in [PickProjectDialog]. */
data class PickOption(
    val id: String?,
    val label: String,
    val current: Boolean = false,
)

external interface PickProjectProps : Props {
    var title: String
    var options: List<PickOption>
    var onPick: (String?) -> Unit
    var onClose: () -> Unit
}

/** Choose a project (or none / top level) from a list: the keyboard way to do what dragging does. */
val PickProjectDialog =
    FC<PickProjectProps>("SidebarPickProject") { props ->
        Modal {
            open = true
            title = props.title
            onClose = props.onClose
            testId = "sidebar-pick-project"
            ul {
                className = cx("sidebar-pick")
                for (o in props.options) {
                    li {
                        key = react.Key(o.id ?: "-")
                        button {
                            type = "button".unsafeCast<ButtonType>()
                            className = cx("ui-menu-item", "sidebar-pick-item")
                            disabled = o.current
                            onClick = { props.onPick(o.id) }
                            Icon { name = if (o.id == null) IconName.Close else IconName.Folder }
                            span {
                                className = cx("truncate")
                                +o.label
                            }
                            if (o.current) {
                                span {
                                    className = cx("ui-menu-item-meta")
                                    +t("sidebar.current", "current")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

external interface NameFieldProps : Props {
    var label: String
    var initial: String?
    var placeholder: String?
    var testId: String?

    /** Save; returns an error to show (the field stays open), or null to close. */
    var onSubmit: suspend (String) -> String?
    var onDone: () -> Unit
}

/** An inline name editor: Enter saves, Escape cancels, leaving it saves a changed name. */
val NameField =
    FC<NameFieldProps>("SidebarNameField") { props ->
        val (text, setText) = useState(props.initial ?: "")
        val (error, setError) = useState<String?>(null)
        val (busy, setBusy) = useState(false)
        val fieldId = "sb" + useId()
        val closed = react.useMemo(Unit) { Flag() }

        fun close() {
            if (closed.on) return
            closed.on = true
            props.onDone()
        }

        fun submit() {
            if (busy || closed.on) return
            if (text.isBlank() || text.trim() == props.initial) return close()
            setBusy(true)
            AppScope.launch {
                val err = props.onSubmit(text)
                setBusy(false)
                if (err == null) close() else setError(err)
            }
        }
        div {
            className = cx("sidebar-name-field")
            label {
                htmlFor = atrium.core.ui.id(fieldId)
                className = cx("sr-only")
                +props.label
            }
            input {
                id = atrium.core.ui.id(fieldId)
                className = cx("ui-input", "sidebar-name-input")
                value = text
                autoFocus = true
                // Read-only (not disabled) while saving: a disabled field drops focus, and Escape with it.
                readOnly = busy
                if (busy) ariaBusy = true
                props.placeholder?.let { placeholder = it }
                props.testId?.let { asDynamic()["data-testid"] = it }
                asDynamic().autoComplete = "off"
                if (error != null) {
                    ariaInvalid = "true".unsafeCast<react.dom.aria.AriaInvalid>()
                    asDynamic()["aria-describedby"] = "$fieldId-err"
                }
                onFocus = { e -> e.target.select() }
                onChange = { e ->
                    setText(e.target.value)
                    setError(null)
                }
                onKeyDown = { e ->
                    when (e.key) {
                        "Enter" -> {
                            e.preventDefault()
                            submit()
                        }

                        "Escape" -> {
                            e.preventDefault()
                            e.stopPropagation()
                            close()
                        }
                    }
                }
                onBlur = { if (error == null) submit() }
            }
            if (error != null) {
                span {
                    id = atrium.core.ui.id("$fieldId-err")
                    className = cx("ui-field-error")
                    role = atrium.core.ui.role("alert")
                    +error
                }
            }
        }
    }

external interface SentinelProps : Props {
    var onVisible: () -> Unit

    /** Changes whenever the list grows, so a sentinel still in view asks again. */
    var token: Int
}

/** Infinite scroll: calls [SentinelProps.onVisible] when it scrolls into view. */
val Sentinel =
    FC<SentinelProps>("SidebarSentinel") { props ->
        val ref = useRef<HTMLDivElement>(null)
        useEffect(props.token) {
            val el = ref.current ?: return@useEffect
            val observer =
                IntersectionObserver(
                    { entries, _ -> if (entries.any { it.isIntersecting }) props.onVisible() },
                    js("({rootMargin: '160px'})"),
                )
            observer.observe(el)
            try {
                awaitCancellation()
            } finally {
                observer.disconnect()
            }
        }
        div {
            this.ref = ref
            className = cx("sidebar-sentinel")
            ariaHidden = true
        }
    }
