package atrium.features.channels

import atrium.core.conversation.isSendKey
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.ChannelAttachment
import atrium.core.server.FilePurpose
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.uniqueId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.textarea
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useMemo
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.HTMLTextAreaElement
import web.html.InputType

/** A file being attached: uploading ([progress]), ready ([file]) or failed ([error]). */
data class Upload(
    val key: String,
    val name: String,
    val progress: Double? = null,
    val file: ChannelAttachment? = null,
    val error: String? = null,
)

external interface ChannelComposerProps : Props {
    /** The textarea's accessible name ("Message #release-team", "Reply in thread", "Edit message"). */
    var label: String
    var placeholder: String?

    /** Editing an existing message: its text (tokens as `@Name`) and mentions; Save and Cancel instead of Send. */
    var initialText: String?
    var initialPicks: List<MentionPick>?
    var editing: Boolean?

    /** Files can be attached (not when editing: attachments of a message can't change, rule 8). */
    var allowAttach: Boolean?

    /** Send or save. Return true when done (the composer empties), false to keep the text. */
    var onSubmit: suspend (content: String, attachments: List<ChannelAttachment>, picks: List<MentionPick>) -> Boolean
    var onCancel: (() -> Unit)?

    /** The user typed (the room publishes `channel.typing`, throttled). */
    var onTyping: (() -> Unit)?
    var testId: String?
    var autoFocus: Boolean?
}

/**
 * The channel composer: a growing textarea (Enter sends, Shift+Enter a new line, as the user's setting says), an
 * `@` picker for people and models (rule 9: shown as `@Name`, sent as `<@user:ID>` / `<@model:ID>`), attachments
 * (uploaded as `channel_attachment`, at most 10), and the 20,000-character limit.
 */
val ChannelComposer =
    FC<ChannelComposerProps>("ChannelComposer") { props ->
        val editing = props.editing == true
        val (text, setText) = useState(props.initialText ?: "")
        val (picks, setPicks) = useState(props.initialPicks ?: emptyList())
        val (uploads, setUploads) = useState<List<Upload>>(emptyList())
        val (caret, setCaret) = useState(0)
        val (people, setPeople) = useState<List<MentionPick>?>(null)
        val (found, setFound) = useState<List<MentionPick>>(emptyList())
        val (active, setActive) = useState(0)
        val (dismissed, setDismissed) = useState<Int?>(null)
        val (sending, setSending) = useState(false)
        val ref = useRef<HTMLTextAreaElement>(null)
        val fileRef = useRef<HTMLInputElement>(null)
        val listId = useMemo { uniqueId("channels-mentions") }
        val catalogue = atrium.core.state.useStore(ModelCatalog)
        val meId = Auth.me?.id

        val mention = ChannelsLogic.mentionQuery(text, caret)?.takeIf { it.first != dismissed }
        val models =
            useMemo(catalogue.models) {
                catalogue.models.filter { it.enabled && !it.hidden && it.available }.map { MentionPick("model", it.id, it.name, it.id) }
            }

        // The people list: everyone in the directory for 0-1 letters (filtered here), a server search from 2 (q rule).
        useEffect(mention?.second, people, models) {
            val q = mention?.second ?: return@useEffect
            if (people == null) {
                try {
                    val all = Server.usersGroups.searchDirectory("user", limit = 20).items
                    setPeople(all.filter { it.id != meId }.map { MentionPick("user", it.id, it.name, it.email.orEmpty()) })
                } catch (_: ApiProblem) {
                    setPeople(emptyList())
                }
                return@useEffect
            }
            val local = ChannelsLogic.filterPicks(people + models, q)
            setFound(local)
            setActive(0)
            if (q.length >= 2) {
                delay(150)
                try {
                    val remote =
                        Server.usersGroups
                            .searchDirectory("user", q = q, limit = 8)
                            .items
                            .filter { it.id != meId }
                            .map { MentionPick("user", it.id, it.name, it.email.orEmpty()) }
                    val merged = (remote + local).distinctBy { it.kind + it.id }
                    setFound(ChannelsLogic.filterPicks(merged, q))
                } catch (_: ApiProblem) {
                }
            }
        }

        val open = mention != null && found.isNotEmpty()
        val ready = uploads.mapNotNull { it.file }
        val busyUploads = uploads.any { it.file == null && it.error == null }
        val tooLong = text.length > ChannelsLogic.MAX_CONTENT
        val canSend = !sending && !busyUploads && !tooLong && (text.isNotBlank() || (!editing && ready.isNotEmpty()))

        fun grow() {
            val el = ref.current ?: return
            el.style.height = "auto"
            el.style.height = "${minOf(el.scrollHeight, 240)}px"
        }

        useEffect(text) { grow() }

        fun pick(p: MentionPick) {
            val m = mention ?: return
            val (next, at) = ChannelsLogic.insertMention(text, m.first, caret, p.name)
            setText(next)
            setPicks((picks.filterNot { it.name == p.name } + p))
            setCaret(at)
            setDismissed(null)
            AppScope.launch {
                delay(0)
                ref.current?.let { el ->
                    el.focus()
                    el.setSelectionRange(at, at)
                }
            }
        }

        fun submit() {
            if (!canSend) return
            val content = ChannelsLogic.encodeMentions(text, picks)
            val used = picks.filter { p -> content.contains("<@${p.kind}:${p.id}>") }
            setSending(true)
            AppScope.launch {
                try {
                    val done = props.onSubmit(content, ready, used)
                    if (done && !editing) {
                        setText("")
                        setPicks(emptyList())
                        setUploads(emptyList())
                        setCaret(0)
                    }
                } finally {
                    setSending(false)
                    ref.current?.focus()
                }
            }
        }

        fun attach(files: List<web.file.File>) {
            val room = ChannelsLogic.MAX_ATTACHMENTS - uploads.size
            for (f in files.take(room.coerceAtLeast(0))) {
                val key = uniqueId("up")
                val up = Upload(key, f.name, progress = 0.0)
                setUploads { it + up }
                AppScope.launch {
                    try {
                        val r =
                            Server.files.uploadFile(f, fileName = f.name, purpose = FilePurpose.ChannelAttachment, onProgress = { p ->
                                setUploads { list -> list.map { if (it.key == key) it.copy(progress = p.fraction) else it } }
                            })
                        val file = ChannelAttachment(fileId = r.id, name = r.name, mediaType = r.mediaType, sizeBytes = r.sizeBytes)
                        setUploads { list -> list.map { if (it.key == key) it.copy(file = file, progress = 1.0) else it } }
                    } catch (e: ApiProblem) {
                        setUploads { list -> list.map { if (it.key == key) it.copy(error = e.text) else it } }
                    }
                }
            }
        }

        form {
            className = cx("channels-composer", "channels-composer--edit".takeIf { editing })
            props.testId?.let { asDynamic()["data-testid"] = it }
            onSubmit = { e ->
                e.preventDefault()
                submit()
            }
            if (open) {
                // Keys: the children come and go; without them the textarea would be re-created (and lose focus).
                ul {
                    key = react.Key("mentions")
                    id = atrium.core.ui.id(listId)
                    className = cx("channels-mentions")
                    role = role("listbox")
                    ariaLabel = t("channels.mention-list", "People and models to mention")
                    asDynamic()["data-testid"] = "channels-mention-list"
                    found.forEachIndexed { i, p ->
                        li {
                            key = react.Key(p.kind + p.id)
                            id = atrium.core.ui.id("$listId-$i")
                            role = role("option")
                            ariaSelected = i == active
                            className = cx("channels-mention", "channels-mention--active".takeIf { i == active })
                            asDynamic()["data-testid"] = "channels-mention-option"
                            // Keep the focus in the textarea.
                            onMouseDown = { e ->
                                e.preventDefault()
                                pick(p)
                            }
                            Icon { name = if (p.kind == "model") IconName.Bot else IconName.User }
                            span {
                                className = cx("channels-mention-name", "truncate")
                                +p.name
                            }
                            span {
                                className = cx("channels-mention-sub", "truncate")
                                +if (p.kind == "model") t("channels.model", "model") else p.sub
                            }
                        }
                    }
                }
            }
            if (uploads.isNotEmpty()) {
                ul {
                    key = react.Key("uploads")
                    className = cx("channels-uploads")
                    ariaLabel = t("channels.attachments", "Attachments")
                    for (u in uploads) {
                        li {
                            key = react.Key(u.key)
                            className = cx("channels-upload", "channels-upload--error".takeIf { u.error != null })
                            asDynamic()["data-testid"] = "channels-upload"
                            Icon { name = IconName.Clip }
                            span {
                                className = cx("truncate")
                                +u.name
                            }
                            span {
                                className = cx("channels-upload-state")
                                +when {
                                    u.error != null -> u.error
                                    u.file != null -> Format.bytes(u.file.sizeBytes.toLong())
                                    else -> "${((u.progress ?: 0.0) * 100).toInt()} %"
                                }
                            }
                            IconButton {
                                icon = IconName.Close
                                label = t("channels.remove-file", "Remove {name}", "name" to u.name)
                                size = ButtonSize.Sm
                                onClick = { setUploads { list -> list.filterNot { it.key == u.key } } }
                            }
                        }
                    }
                }
            }
            div {
                key = react.Key("box")
                className = cx("channels-composer-box")
                if (props.allowAttach == true && !editing) {
                    input {
                        this.ref = fileRef
                        type = "file".unsafeCast<InputType>()
                        multiple = true
                        asDynamic().hidden = true
                        tabIndex = -1
                        ariaHidden = true
                        onChange = { e ->
                            val list = e.target.asDynamic().files
                            if (list != null) {
                                val n = list.length.unsafeCast<Int>()
                                attach((0 until n).map { i -> list.item(i).unsafeCast<web.file.File>() })
                            }
                            e.target.asDynamic().value = ""
                        }
                    }
                    IconButton {
                        icon = IconName.Clip
                        label = t("channels.attach", "Attach files")
                        disabled = uploads.size >= ChannelsLogic.MAX_ATTACHMENTS
                        testId = "channels-attach"
                        onClick = { fileRef.current?.click() }
                    }
                }
                label {
                    className = cx("sr-only")
                    htmlFor = atrium.core.ui.id("$listId-input")
                    +props.label
                }
                textarea {
                    this.ref = ref
                    id = atrium.core.ui.id("$listId-input")
                    className = cx("channels-composer-input")
                    asDynamic()["data-testid"] = "channels-composer-input"
                    value = text
                    rows = 1
                    props.placeholder?.let { placeholder = it }
                    autoFocus = props.autoFocus == true
                    asDynamic()["aria-autocomplete"] = "list"
                    if (open) {
                        asDynamic()["aria-controls"] = listId
                        asDynamic()["aria-activedescendant"] = "$listId-$active"
                    }
                    if (tooLong) ariaInvalid = "true".unsafeCast<react.dom.aria.AriaInvalid>()
                    onChange = { e ->
                        val v = e.target.value
                        setText(v)
                        setCaret(e.target.selectionStart)
                        if (v.isNotBlank()) props.onTyping?.invoke()
                    }
                    onSelect = { e -> setCaret(e.currentTarget.selectionStart) }
                    onKeyDown = { e ->
                        val composing = e.asDynamic().isComposing == true || e.asDynamic().nativeEvent?.isComposing == true
                        when {
                            open && e.key == "ArrowDown" -> {
                                e.preventDefault()
                                setActive((active + 1) % found.size)
                            }

                            open && e.key == "ArrowUp" -> {
                                e.preventDefault()
                                setActive((active - 1 + found.size) % found.size)
                            }

                            open && (e.key == "Enter" || e.key == "Tab") && !e.shiftKey -> {
                                e.preventDefault()
                                found.getOrNull(active)?.let { pick(it) }
                            }

                            open && e.key == "Escape" -> {
                                e.preventDefault()
                                e.stopPropagation()
                                setDismissed(mention.first)
                            }

                            editing && e.key == "Escape" -> {
                                e.preventDefault()
                                e.stopPropagation()
                                props.onCancel?.invoke()
                            }

                            isSendKey(e.key, e.shiftKey, e.ctrlKey || e.metaKey, composing) -> {
                                e.preventDefault()
                                submit()
                            }
                        }
                    }
                }
                if (!editing) {
                    IconButton {
                        icon = IconName.Up
                        label = t("channels.send", "Send")
                        submit = true
                        disabled = !canSend
                        extraClass = if (canSend) "channels-send channels-send--ready" else "channels-send"
                        testId = "channels-send"
                    }
                }
            }
            if (tooLong) {
                div {
                    key = react.Key("error")
                    className = cx("channels-composer-error")
                    role = role("alert")
                    +t("channels.too-long", "Messages can have at most 20,000 characters ({n} now).", "n" to text.length)
                }
            }
            if (editing) {
                div {
                    key = react.Key("actions")
                    className = cx("channels-edit-actions")
                    span {
                        className = cx("channels-edit-hint")
                        +t("channels.edit-hint", "Escape to cancel · Enter to save")
                    }
                    Button {
                        variant = ButtonVariant.Ghost
                        size = ButtonSize.Sm
                        onClick = { props.onCancel?.invoke() }
                        +t("channels.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        size = ButtonSize.Sm
                        submit = true
                        loading = sending
                        disabled = !canSend
                        testId = "channels-edit-save"
                        +t("channels.save", "Save")
                    }
                }
            }
        }
    }
