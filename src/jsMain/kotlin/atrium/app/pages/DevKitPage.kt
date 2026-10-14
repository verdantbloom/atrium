package atrium.app.pages

import atrium.app.RouteProps
import atrium.core.conversation.ComposerPlacement
import atrium.core.conversation.ComposerSlot
import atrium.core.conversation.DefaultComposerView
import atrium.core.conversation.DefaultMessageView
import atrium.core.conversation.DraftController
import atrium.core.conversation.DraftExtension
import atrium.core.conversation.DraftExtensionProps
import atrium.core.js.Lazy
import atrium.core.js.MarkdownIt
import atrium.core.js.newDoc
import atrium.core.js.yjsRoundTrip
import atrium.core.runs.RunReducer
import atrium.core.server.MessageStatus
import atrium.core.server.TextPart
import atrium.core.state.useStore
import atrium.core.ui.Avatar
import atrium.core.ui.AvatarSize
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Kbd
import atrium.core.ui.ListRow
import atrium.core.ui.MenuButton
import atrium.core.ui.MenuGroup
import atrium.core.ui.MenuItem
import atrium.core.ui.MenuSeparator
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SafeHtml
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Spinner
import atrium.core.ui.TabItem
import atrium.core.ui.Tabs
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.Tooltip
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.awaitCancellation
import react.FC
import react.Fragment
import react.Props
import react.PropsWithChildren
import react.create
import react.dom.html.ReactHTML.code
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.pre
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useMemo
import react.useRef
import react.useState
import web.html.HTMLDivElement
import kotlin.js.json

private external interface KitSectionProps : PropsWithChildren {
    var title: String
}

private val KitSection =
    FC<KitSectionProps>("KitSection") { props ->
        section {
            className = cx("devkit-section")
            ariaLabel = props.title
            h2 {
                className = cx("ui-section-label")
                +props.title
            }
            div {
                className = cx("devkit-row")
                +props.children
            }
        }
    }

/** `/dev/kit`: every shared component, the tokens, and a smoke test of each bundled library. */
val DevKitPage =
    FC<RouteProps>("DevKitPage") {
        val (draft, setDraft) = useState("")
        val (email, setEmail) = useState("not-an-email")
        val (notes, setNotes) = useState("")
        val (on, setOn) = useState(true)
        val (choice, setChoice) = useState("b")
        val (tab, setTab) = useState("one")
        val (modal, setModal) = useState(false)
        val (sheet, setSheet) = useState(false)
        val (confirm, setConfirm) = useState(false)
        val (chip, setChip) = useState(false)
        div {
            className = cx("ui-page", "devkit")
            div {
                className = cx("ui-page-head")
                h1 {
                    className = cx("ui-page-title")
                    +"Component kit"
                }
                Tag {
                    tone = TagTone.Muted
                    +"atrium.core.ui"
                }
            }
            p {
                className = cx("ui-page-sub")
                +"The shared components and tokens. Feature screens are built from these."
            }

            KitSection {
                title = "Colour tokens"
                for (token in listOf(
                    "bg",
                    "panel-solid",
                    "raise",
                    "hover",
                    "line",
                    "line-2",
                    "ink",
                    "ink-2",
                    "muted",
                    "faint",
                    "accent",
                    "accent-soft",
                    "ok",
                    "warn",
                    "danger",
                )) {
                    div {
                        key = react.Key(token)
                        className = cx("devkit-swatch")
                        span {
                            className = cx("devkit-swatch-chip")
                            asDynamic().style = json("background" to "var(--$token)")
                        }
                        code { +"--$token" }
                    }
                }
            }

            KitSection {
                title = "Buttons"
                Button {
                    variant = ButtonVariant.Primary
                    icon = IconName.Plus
                    +"Primary"
                }
                Button { +"Secondary" }
                Button {
                    variant = ButtonVariant.Ghost
                    +"Ghost"
                }
                Button {
                    variant = ButtonVariant.Danger
                    icon = IconName.Trash
                    +"Danger"
                }
                Button {
                    size = ButtonSize.Sm
                    +"Small"
                }
                Button {
                    variant = ButtonVariant.Primary
                    loading = true
                    +"Loading"
                }
                Button {
                    disabled = true
                    +"Disabled"
                }
            }

            KitSection {
                title = "Icon buttons and tooltips"
                IconButton {
                    icon = IconName.Copy
                    label = "Copy"
                }
                IconButton {
                    icon = IconName.Pin
                    label = "Pinned"
                    pressed = true
                }
                IconButton {
                    icon = IconName.Refresh
                    label = "Regenerate"
                    size = ButtonSize.Lg
                }
                IconButton {
                    icon = IconName.Trash
                    label = "Delete (disabled)"
                    disabled = true
                }
                Tooltip {
                    text = "A tooltip on any element"
                    Tag {
                        icon = IconName.Info
                        +"hover me"
                    }
                }
                Kbd { keys = listOf("Ctrl", "⇧", "O") }
            }

            KitSection {
                title = "Fields"
                div {
                    className = cx("devkit-col")
                    TextField {
                        label = "Name"
                        value = draft
                        onChange = { setDraft(it) }
                        placeholder = "Ada Lovelace"
                        hint = "Shown to other users."
                    }
                    TextField {
                        label = "Email"
                        type = "email"
                        value = email
                        onChange = { setEmail(it) }
                        error = if ('@' in email) null else "Enter a valid email address."
                    }
                    TextArea {
                        label = "System prompt"
                        value = notes
                        onChange = { setNotes(it) }
                        rows = 3
                        placeholder = "You are a helpful assistant."
                    }
                    SelectField {
                        label = "Default model"
                        value = choice
                        options = listOf(SelectOption("a", "mock"), SelectOption("b", "mock-reasoner"), SelectOption("c", "mock-tools"))
                        onChange = { setChoice(it) }
                    }
                    Toggle {
                        label = "Stream responses"
                        checked = on
                        onChange = { setOn(it) }
                    }
                }
            }

            KitSection {
                title = "Chips and tags"
                Chip {
                    label = "Search the web"
                    icon = IconName.Globe
                    pressed = chip
                    onClick = { setChip(!chip) }
                }
                Chip {
                    label = "Run code"
                    icon = IconName.Code
                    pressed = false
                    onClick = {}
                }
                Chip {
                    label = "report.pdf"
                    icon = IconName.Clip
                    small = true
                    onRemove = { toast("Removed") }
                }
                Tag {
                    icon = IconName.Globe
                    +"Web"
                }
                Tag {
                    tone = TagTone.Ok
                    +"active"
                }
                Tag {
                    tone = TagTone.Warn
                    +"pending"
                }
                Tag {
                    tone = TagTone.Danger
                    +"error"
                }
            }

            KitSection {
                title = "Tabs"
                div {
                    className = cx("devkit-col")
                    Tabs {
                        items =
                            listOf(TabItem("one", "General"), TabItem("two", "Interface", badge = KitTabBadge), TabItem("three", "Audio"))
                        selected = tab
                        onSelect = { setTab(it) }
                        ariaLabel = "Example tabs"
                        idPrefix = "kit"
                    }
                    div {
                        id = atrium.core.ui.id("kit-panel-$tab")
                        role = atrium.core.ui.role("tabpanel")
                        asDynamic()["aria-labelledby"] = "kit-tab-$tab"
                        className = cx("muted")
                        asDynamic().style = json("padding" to "10px 2px")
                        +"Panel: $tab"
                    }
                }
            }

            KitSection {
                title = "Menu, modal, sheet, confirm, toast"
                MenuButton {
                    label = "Chat actions"
                    testId = "kit-menu"
                    items =
                        listOf(
                            MenuGroup("Chat"),
                            MenuItem("Rename", { toast("Rename") }, IconName.Pencil),
                            MenuItem("Pin", { toast("Pinned", ToastKind.Ok) }, IconName.Pin, meta = "Ctrl+P"),
                            MenuItem("Share", { toast("Share") }, IconName.Share),
                            MenuSeparator,
                            MenuItem("Delete", { setConfirm(true) }, IconName.Trash, danger = true),
                        )
                }
                MenuButton {
                    label = "Choose a model"
                    text = "mock"
                    items = listOf(MenuItem("mock", {}, checked = true), MenuItem("mock-reasoner", {}, checked = false))
                }
                Button {
                    onClick = { setModal(true) }
                    testId = "kit-open-modal"
                    +"Open modal"
                }
                Button {
                    onClick = { setSheet(true) }
                    +"Open sheet"
                }
                Button {
                    onClick = { toast("Saved", ToastKind.Ok) }
                    +"Toast"
                }
                Button {
                    onClick = { toast("Couldn't save: the server said no.", ToastKind.Error) }
                    +"Error toast"
                }
            }

            KitSection {
                title = "Loading and empty states"
                Spinner()
                Spinner { large = true }
                div {
                    className = cx("devkit-col")
                    Skeleton { lines = 3 }
                }
                div {
                    className = cx("devkit-col", "ui-card")
                    EmptyState {
                        icon = IconName.Note
                        title = "No notes yet"
                        body = "Notes you write show up here."
                        Button {
                            variant = ButtonVariant.Primary
                            icon = IconName.Plus
                            +"New note"
                        }
                    }
                }
            }

            KitSection {
                title = "Notices"
                div {
                    className = cx("devkit-col")
                    Notice {
                        kind = NoticeKind.Info
                        +"Models are loaded from your connections."
                    }
                    Notice {
                        kind = NoticeKind.Warn
                        +"This connection has no API key."
                    }
                    Notice {
                        kind = NoticeKind.Error
                        +"The email or password is incorrect."
                    }
                }
            }

            KitSection {
                title = "List rows and avatars"
                div {
                    className = cx("devkit-col", "ui-card")
                    ListRow {
                        icon = IconName.Folder
                        label = "homelab"
                        meta = "4 · now"
                        onClick = {}
                    }
                    ListRow {
                        label = "Explain RAG chunk overlap"
                        sub = "qwen3:32b"
                        meta = "2h"
                        active = true
                        onClick = {}
                    }
                    ListRow {
                        icon = IconName.Hash
                        label = "general"
                        meta = "3 new"
                        onClick = {}
                    }
                }
                Avatar {
                    name = "Ada Lovelace"
                    size = AvatarSize.Sm
                }
                Avatar { name = "excal" }
                Avatar {
                    name = "Grace Hopper"
                    size = AvatarSize.Lg
                }
            }

            KitSection {
                title = "Icons"
                for (icon in IconName.entries) {
                    Tooltip {
                        key = react.Key(icon.name)
                        text = icon.name
                        span {
                            className = cx("devkit-icon")
                            tabIndex = 0
                            role = atrium.core.ui.role("img")
                            ariaLabel = icon.name
                            Icon { name = icon }
                        }
                    }
                }
            }

            KitSection {
                title = "Composer (default, with a demo extension) and message renderer"
                div {
                    className = cx("devkit-col")
                    asDynamic().style = json("maxWidth" to "760px", "width" to "100%")
                    KitComposer()
                    div {
                        className = cx("seam-msg-ai")
                        DefaultMessageView {
                            message =
                                RunReducer.placeholder("kit", null, null, "mock").copy(
                                    content = "A plain-text reply.\nThe message-render feature adds markdown.",
                                    parts = listOf(TextPart(text = "A plain-text reply.\nThe message-render feature adds markdown.")),
                                    status = MessageStatus.Streaming,
                                )
                            streaming = true
                            chatId = null
                        }
                    }
                }
            }

            KitSection {
                title = "Libraries"
                LibrarySmoke()
            }
        }
        Modal {
            open = modal
            title = "Rename chat"
            onClose = { setModal(false) }
            testId = "kit-modal"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = { setModal(false) }
                        +"Cancel"
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        onClick = { setModal(false) }
                        +"Save"
                    }
                }
            TextField {
                label = "Title"
                value = draft
                onChange = { setDraft(it) }
                autoFocus = true
            }
        }
        Modal {
            open = sheet
            this.sheet = true
            title = "Chat controls"
            onClose = { setSheet(false) }
            p { +"A side sheet (a bottom sheet on phones)." }
            Toggle {
                label = "Temporary chat"
                checked = on
                onChange = { setOn(it) }
            }
        }
        ConfirmDialog {
            open = confirm
            title = "Delete chat?"
            message = "This deletes the chat and its messages. You can't undo it."
            confirmLabel = "Delete"
            danger = true
            onConfirm = {
                setConfirm(false)
                toast("Deleted", ToastKind.Ok)
            }
            onCancel = { setConfirm(false) }
        }
    }

private val demoExtension =
    DraftExtension(
        id = "kit.web",
        slot = ComposerSlot.Below,
        component =
            FC<DraftExtensionProps>("KitWebChip") { props ->
                val s = useStore(props.controller)
                Chip {
                    label = "Search the web"
                    icon = IconName.Globe
                    pressed = s.features.webSearch == true
                    onClick = { props.controller.setFeatures { it.copy(webSearch = it.webSearch != true) } }
                }
            },
    )

private val KitComposer =
    FC<Props>("KitComposer") {
        val controller = useMemo(Unit) { DraftController() }
        DefaultComposerView {
            this.controller = controller
            onSend = { toast("Sent: ${it.text}") }
            streaming = false
            placement = ComposerPlacement.Centered
            extensions = listOf(demoExtension)
        }
    }

/** Loads every bundled library once and shows a result; the e2e checks the `data-ok` markers. */
private val LibrarySmoke =
    FC<Props>("LibrarySmoke") {
        val (results, setResults) = useState<Map<String, String>>(emptyMap())
        val editor = useRef<HTMLDivElement>(null)
        val markdownHtml = useMemo(Unit) { MarkdownIt().render("**markdown-it** + DOMPurify <img src=x onerror=alert(1)>") }
        useEffect(Unit) {
            val out = mutableMapOf<String, String>()

            fun put(
                k: String,
                v: String,
            ) {
                out[k] = v
                setResults(out.toMap())
            }
            put("markdown-it + DOMPurify", if ("<strong>" in markdownHtml) "ok" else "failed")
            try {
                val h = Lazy.highlight()
                val html = h.highlight("val answer = 42", json("language" to "kotlin")).value
                put("highlight.js", if ("hljs-" in html) "ok" else "failed")
            } catch (e: Throwable) {
                put("highlight.js", "failed: ${e.message}")
            }
            try {
                val k = Lazy.katex()
                put("KaTeX", if ("katex" in k.renderToString("e^{i\\pi}+1=0")) "ok" else "failed")
            } catch (e: Throwable) {
                put("KaTeX", "failed: ${e.message}")
            }
            try {
                val y = Lazy.yjs()
                put("Yjs", if (yjsRoundTrip(y)) "ok" else "failed")
            } catch (e: Throwable) {
                put("Yjs", "failed: ${e.message}")
            }
            try {
                val cm = Lazy.codeMirror()
                val y = Lazy.yjs()
                val doc = y.newDoc()
                val ytext = doc.getText("kit")
                val awarenessCtor = cm.awareness.Awareness
                val awareness = js("new awarenessCtor(doc)")
                val collab = cm.yCodeMirror.yCollab(ytext, awareness)
                val viewCtor = cm.view.EditorView
                val config =
                    json(
                        "doc" to "CodeMirror 6 with y-codemirror.next",
                        "extensions" to arrayOf(cm.codemirror.basicSetup, cm.langMarkdown.markdown(), collab),
                        "parent" to editor.current,
                    )
                val view = js("new viewCtor(config)")
                put(
                    "CodeMirror + y-codemirror.next",
                    if (ytext.toString().isNotEmpty() ||
                        view.state.doc.length
                            .unsafeCast<Int>() > 0
                    ) {
                        "ok"
                    } else {
                        "failed"
                    },
                )
                try {
                    awaitCancellation()
                } finally {
                    view.destroy()
                    doc.destroy()
                }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                put("CodeMirror + y-codemirror.next", "failed: ${e.message}")
            }
        }
        div {
            className = cx("devkit-col")
            asDynamic()["data-testid"] = "library-smoke"
            for ((name, result) in results) {
                div {
                    key = react.Key(name)
                    className = cx("devkit-lib")
                    asDynamic()["data-lib"] = name
                    asDynamic()["data-ok"] = (result == "ok").toString()
                    Tag {
                        tone = if (result == "ok") TagTone.Ok else TagTone.Danger
                        +result
                    }
                    span { +name }
                }
            }
            SafeHtml {
                html = markdownHtml
                extraClass = "devkit-md"
            }
            div {
                this.ref = editor
                className = cx("devkit-editor")
            }
            pre {
                className = cx("muted")
                +"Realtime (WebSocket, atrium.v1): see the status bar (Connected)"
            }
        }
    }

/** The kit's example of a tab badge (`TabItem.badge`, `SidebarTab.badge`, `SidebarEntry.badge`): a count and its words. */
private val KitTabBadge =
    FC<Props>("KitTabBadge") {
        span {
            className = cx("ui-badge")
            +"3"
        }
        span {
            className = cx("sr-only")
            +" new"
        }
    }
