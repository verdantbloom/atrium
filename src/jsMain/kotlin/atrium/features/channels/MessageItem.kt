package atrium.features.channels

import atrium.app.Seams
import atrium.core.format.Format
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.js.Clipboard
import atrium.core.js.browser
import atrium.core.server.ApiProblem
import atrium.core.server.Channel
import atrium.core.server.ChannelMessage
import atrium.core.server.ChannelMessageStatus
import atrium.core.server.Message
import atrium.core.server.MessageRole
import atrium.core.server.MessageStatus
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.ui.Avatar
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.MenuButton
import atrium.core.ui.MenuItem
import atrium.core.ui.MenuSeparator
import atrium.core.ui.Placement
import atrium.core.ui.Popover
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.article
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.img
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.time
import react.useMemo
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLSpanElement
import web.html.InputType

external interface MessageItemProps : Props {
    var message: ChannelMessage
    var channel: Channel
    var room: ChannelRoom
    var compact: Boolean

    /** Drawn inside the thread panel (no "reply in thread", no reply count). */
    var inThread: Boolean

    /** The thread's top-level message at the top of the panel. */
    var threadHead: Boolean?
    var pending: Boolean
    var failed: String?

    /** The model writing a reply in this message's thread, if any. */
    var replying: String?
    var onOpenThread: (String) -> Unit
}

/** A channel message as the message-render seam's `Message` (Markdown body; mentions already shown as `@Name`). */
fun asSeamMessage(
    m: ChannelMessage,
    text: String,
): Message =
    Message(
        id = m.id,
        chatId = m.channelId,
        parentId = m.parentId,
        role = if (ChannelsLogic.isModel(m)) MessageRole.Assistant else MessageRole.User,
        content = text,
        parts = emptyList(),
        attachments = emptyList(),
        model = if (ChannelsLogic.isModel(m)) m.author.id else null,
        modelName = if (ChannelsLogic.isModel(m)) m.author.name else null,
        arena = null,
        status = if (ChannelsLogic.isStreaming(m)) MessageStatus.Streaming else MessageStatus.Completed,
        finishReason = null,
        error = null,
        citations = emptyList(),
        statusSteps = emptyList(),
        usage = null,
        followUps = emptyList(),
        rating = null,
        runId = m.runId,
        edited = m.editedAt != null,
        createdAt = m.createdAt,
        updatedAt = m.updatedAt,
        completedAt = null,
    )

/**
 * One message: author, time, the Markdown body (message-render seam), attachments, reactions, the thread link, and
 * its actions (react, reply in thread, edit, pin, mark unread, copy, delete; stop for a streaming model reply). What
 * is offered follows rules 3, 7, 8, 12-14.
 */
val MessageItem =
    FC<MessageItemProps>("ChannelsMessage") { props ->
        val m = props.message
        val channel = props.channel
        val room = props.room
        val me = room.me.id
        val (editing, setEditing) = useState(false)
        val (confirmDelete, setConfirmDelete) = useState(false)
        val (picker, setPicker) = useState(false)
        val pickerAnchor = useRef<HTMLSpanElement>(null)
        val text = useMemo(m.content, m.mentions) { ChannelsLogic.displayText(m) }
        val seam = useMemo(m, text) { asSeamMessage(m, text) }
        val streaming = ChannelsLogic.isStreaming(m)
        val model = ChannelsLogic.isModel(m)
        val at = ChannelsLogic.atSeconds(m)
        val canReact = ChannelsLogic.canReact(m, channel) && !props.pending

        val menu =
            buildList {
                if (ChannelsLogic.canEdit(m, channel, me) && !props.pending) {
                    add(MenuItem(t("channels.edit", "Edit"), { setEditing(true) }, IconName.Pencil, testId = "channels-msg-edit"))
                }
                if (ChannelsLogic.canPin(m, channel) && !props.pending) {
                    add(
                        MenuItem(
                            if (m.pinned) t("channels.unpin", "Unpin") else t("channels.pin", "Pin to channel"),
                            { room.setPinned(m, !m.pinned) },
                            IconName.Pin,
                            testId = "channels-msg-pin",
                        ),
                    )
                }
                if (m.parentId == null && !props.pending && !props.inThread) {
                    add(
                        MenuItem(
                            t("channels.mark-unread", "Mark unread"),
                            { room.markUnreadFrom(m) },
                            IconName.Eye,
                            testId = "channels-msg-unread",
                        ),
                    )
                }
                if (!m.deleted) {
                    add(
                        MenuItem(t("channels.copy", "Copy text"), {
                            AppScope.launch { if (Clipboard.copy(text)) toast(t("channels.copied", "Copied"), ToastKind.Ok) }
                        }, IconName.Copy),
                    )
                }
                if (!props.pending) {
                    add(
                        MenuItem(t("channels.copy-link", "Copy link"), {
                            val thread = m.parentId ?: m.id
                            val url = "${browser.location.origin}/channels/${channel.id}?thread=$thread"
                            AppScope.launch { if (Clipboard.copy(url)) toast(t("channels.link-copied", "Link copied"), ToastKind.Ok) }
                        }, IconName.Link),
                    )
                }
                if (ChannelsLogic.canDelete(m, channel, me) && !props.pending) {
                    add(MenuSeparator)
                    add(
                        MenuItem(
                            t("channels.delete", "Delete"),
                            { setConfirmDelete(true) },
                            IconName.Trash,
                            danger = true,
                            testId = "channels-msg-delete",
                        ),
                    )
                }
            }

        article {
            className =
                cx(
                    "channels-msg",
                    "channels-msg--compact".takeIf { props.compact && !editing },
                    "channels-msg--model".takeIf { model },
                    "channels-msg--pending".takeIf { props.pending && props.failed == null },
                    "channels-msg--failed".takeIf { props.failed != null },
                    "channels-msg--head".takeIf { props.threadHead == true },
                    "channels-msg--pinned".takeIf { m.pinned },
                )
            asDynamic()["data-testid"] = "channels-msg"
            asDynamic()["data-id"] = m.id
            // Focusable by a tap (touch screens have no hover): its actions show while it has the focus.
            tabIndex = -1
            ariaLabel = "${m.author.name}, ${Format.dateTime(at)}"
            div {
                className = cx("channels-msg-gutter")
                if (props.compact && !editing) {
                    time {
                        className = cx("channels-msg-time-side")
                        dateTime = m.createdAt
                        +Format.time(at)
                    }
                } else if (model) {
                    span {
                        className = cx("ui-avatar", "channels-model-avatar")
                        ariaHidden = true
                        Icon { name = IconName.Bot }
                    }
                } else {
                    Avatar {
                        name = m.author.name
                        imageUrl = m.author.avatarUrl
                    }
                }
            }
            div {
                className = cx("channels-msg-main")
                if (m.pinned && !props.compact) {
                    div {
                        className = cx("channels-msg-pinned")
                        Icon {
                            name = IconName.Pin
                            size = 12
                        }
                        +(
                            m.pinnedBy?.let { t("channels.pinned-by", "Pinned by {name}", "name" to it.name) }
                                ?: t("channels.pinned", "Pinned")
                        )
                    }
                }
                if (!props.compact || editing) {
                    div {
                        className = cx("channels-msg-head")
                        span {
                            className = cx("channels-msg-author", "truncate")
                            asDynamic()["data-testid"] = "channels-msg-author"
                            +m.author.name
                        }
                        if (model) {
                            Tag {
                                tone = TagTone.Muted
                                +t("channels.model", "model")
                            }
                        }
                        time {
                            className = cx("channels-msg-time")
                            dateTime = m.createdAt
                            title = Format.dateTime(at)
                            +Format.time(at)
                        }
                        if (m.editedAt != null && !m.deleted) {
                            span {
                                className = cx("channels-msg-edited")
                                asDynamic()["data-testid"] = "channels-msg-edited"
                                +t("channels.edited", "(edited)")
                            }
                        }
                    }
                }
                when {
                    m.deleted -> {
                        div {
                            className = cx("channels-msg-deleted")
                            +t("channels.deleted", "This message was deleted.")
                        }
                    }

                    editing -> {
                        val (initial, picks) = ChannelsLogic.editableText(m)
                        ChannelComposer {
                            key = react.Key("edit")
                            label = t("channels.edit-label", "Edit message")
                            initialText = initial
                            initialPicks = picks
                            this.editing = true
                            autoFocus = true
                            testId = "channels-edit"
                            onCancel = { setEditing(false) }
                            onSubmit = { content, _, _ ->
                                if (content == m.content) {
                                    setEditing(false)
                                    true
                                } else {
                                    val problem = room.edit(m, content)
                                    if (problem == null) {
                                        setEditing(false)
                                        true
                                    } else {
                                        toast(problem, ToastKind.Error)
                                        false
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        div {
                            className = cx("channels-msg-body")
                            asDynamic()["data-testid"] = "channels-msg-body"
                            if (text.isNotEmpty() || streaming) {
                                Seams.messageView {
                                    message = seam
                                    this.streaming = streaming
                                    chatId = null
                                }
                            }
                        }
                    }
                }
                if (m.attachments.isNotEmpty() && !m.deleted) {
                    div {
                        className = cx("channels-files")
                        for (f in m.attachments) {
                            val url = Server.files.getFileContentUrl(f.fileId)
                            if (f.mediaType.startsWith("image/")) {
                                a {
                                    key = react.Key(f.fileId)
                                    href = url
                                    asDynamic().target = "_blank"
                                    rel = "noopener"
                                    className = cx("channels-file-image")
                                    ariaLabel = t("channels.open-image", "Open {name}", "name" to f.name)
                                    img {
                                        src = url
                                        alt = f.name
                                        asDynamic().loading = "lazy"
                                    }
                                }
                            } else {
                                a {
                                    key = react.Key(f.fileId)
                                    href = Server.files.getFileContentUrl(f.fileId, disposition = "attachment")
                                    className = cx("channels-file")
                                    asDynamic()["data-testid"] = "channels-file"
                                    asDynamic().download = f.name
                                    Icon { name = IconName.Clip }
                                    span {
                                        className = cx("truncate")
                                        +f.name
                                    }
                                    span {
                                        className = cx("channels-file-size")
                                        +Format.bytes(f.sizeBytes.toLong())
                                    }
                                }
                            }
                        }
                    }
                }
                ReplyStatus { message = m }
                if (streaming && ChannelsLogic.canStop(m, channel, me)) {
                    div {
                        className = cx("channels-msg-stop")
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            icon = IconName.Stop
                            testId = "channels-msg-stop"
                            onClick = { room.stopReply(m) }
                            +t("channels.stop", "Stop")
                        }
                    }
                }
                if (m.reactions.isNotEmpty()) {
                    div {
                        className = cx("channels-reactions")
                        role = role("group")
                        ariaLabel = t("channels.reactions", "Reactions")
                        for (r in m.reactions) {
                            ReactionChip {
                                key = react.Key(r.emoji)
                                message = m
                                emoji = r.emoji
                                count = r.count
                                mine = r.reactedByMe
                                disabled = !canReact
                                this.room = room
                            }
                        }
                    }
                }
                if (!props.inThread && m.parentId == null && (m.replyCount > 0 || props.replying != null)) {
                    button {
                        type = "button".unsafeCast<ButtonType>()
                        className = cx("channels-thread-link")
                        asDynamic()["data-testid"] = "channels-thread-link"
                        onClick = { props.onOpenThread(m.id) }
                        Icon {
                            name = IconName.Prompt
                            size = 14
                        }
                        span {
                            +plural(m.replyCount, "reply", "replies")
                        }
                        val replying = props.replying
                        if (replying != null) {
                            span {
                                className = cx("channels-thread-live")
                                +t("channels.replying", "{name} is replying…", "name" to replying)
                            }
                        } else {
                            m.lastReplyAt?.let {
                                span {
                                    className = cx("channels-thread-age")
                                    +t("channels.last-reply", "last {age}", "age" to Format.age(Format.epochSeconds(it)))
                                }
                            }
                        }
                    }
                }
                when {
                    props.failed != null -> {
                        div {
                            className = cx("channels-msg-failed")
                            role = role("alert")
                            asDynamic()["data-testid"] = "channels-msg-failed"
                            Icon {
                                name = IconName.Alert
                                size = 14
                            }
                            span { +t("channels.not-sent", "Not sent: {why}", "why" to props.failed) }
                            Button {
                                variant = ButtonVariant.Ghost
                                size = ButtonSize.Sm
                                onClick = { room.retry(m.id) }
                                +t("channels.retry-send", "Retry")
                            }
                            Button {
                                variant = ButtonVariant.Ghost
                                size = ButtonSize.Sm
                                onClick = { room.discard(m.id) }
                                +t("channels.discard", "Discard")
                            }
                        }
                    }

                    props.pending -> {
                        div {
                            className = cx("channels-msg-sending")
                            +t("channels.sending", "Sending…")
                        }
                    }
                }
            }
            if (!m.deleted && !editing && !props.pending) {
                div {
                    className = cx("channels-msg-actions")
                    role = role("toolbar")
                    ariaLabel = t("channels.actions-for", "Actions for the message by {name}", "name" to m.author.name)
                    if (canReact) {
                        span {
                            ref = pickerAnchor
                            IconButton {
                                icon = IconName.Spark
                                label = t("channels.react", "Add reaction")
                                size = ButtonSize.Sm
                                hasPopup = true
                                expanded = picker
                                testId = "channels-msg-react"
                                onClick = { setPicker(!picker) }
                            }
                        }
                    }
                    if (!props.inThread && m.parentId == null) {
                        IconButton {
                            icon = IconName.Prompt
                            label = t("channels.reply-thread", "Reply in thread")
                            size = ButtonSize.Sm
                            testId = "channels-msg-reply"
                            onClick = { props.onOpenThread(m.id) }
                        }
                    }
                    if (menu.isNotEmpty()) {
                        MenuButton {
                            items = menu
                            label = t("channels.more-actions", "More actions")
                            size = ButtonSize.Sm
                            testId = "channels-msg-menu"
                        }
                    }
                }
            }
        }
        Popover {
            open = picker
            onClose = { setPicker(false) }
            anchor = pickerAnchor.current?.firstElementChild
            placement = Placement.BottomEnd
            ariaLabel = t("channels.react", "Add reaction")
            extraClass = "channels-picker-pop"
            EmojiPicker {
                onPick = { emoji ->
                    setPicker(false)
                    val already = m.reactions.firstOrNull { it.emoji == emoji }?.reactedByMe == true
                    if (!already) room.toggleReaction(m, emoji)
                }
            }
        }
        ConfirmDialog {
            open = confirmDelete
            title = t("channels.delete-title", "Delete this message?")
            message =
                if (m.parentId == null && m.replyCount > 0) {
                    t("channels.delete-thread", "Its replies stay; the message shows as deleted.")
                } else {
                    t("channels.delete-body", "It's removed for everyone in the channel.")
                }
            confirmLabel = t("channels.delete", "Delete")
            danger = true
            onConfirm = {
                setConfirmDelete(false)
                room.delete(m)
            }
            onCancel = { setConfirmDelete(false) }
        }
    }

private external interface ReplyStatusProps : Props {
    var message: ChannelMessage
}

/** How a model reply ended when it did not complete (rules 11-12). */
private val ReplyStatus =
    FC<ReplyStatusProps>("ChannelsReplyStatus") { props ->
        val m = props.message
        when (m.status) {
            ChannelMessageStatus.Streaming -> {
                if (m.content.isEmpty()) {
                    div {
                        className = cx("channels-msg-note")
                        +t("channels.writing", "Writing…")
                    }
                }
            }

            ChannelMessageStatus.Stopped -> {
                div {
                    className = cx("channels-msg-note")
                    asDynamic()["data-testid"] = "channels-msg-stopped"
                    +t("channels.stopped", "Stopped")
                }
            }

            ChannelMessageStatus.Failed -> {
                div {
                    className = cx("channels-msg-note", "channels-msg-note--error")
                    role = role("alert")
                    +(m.error?.message?.takeIf { it.isNotBlank() } ?: t("channels.reply-failed", "The reply failed."))
                }
            }

            else -> {}
        }
    }

private external interface ReactionChipProps : Props {
    var message: ChannelMessage
    var emoji: String
    var count: Int
    var mine: Boolean
    var disabled: Boolean
    var room: ChannelRoom
}

/** A reaction: emoji and count; pressed when it is yours (click toggles); the tooltip names who reacted. */
private val ReactionChip =
    FC<ReactionChipProps>("ChannelsReaction") { props ->
        val (who, setWho) = useState<Pair<Int, String>?>(null)
        val shortcode = props.emoji.startsWith(":")
        button {
            type = "button".unsafeCast<ButtonType>()
            className = cx("channels-reaction", "channels-reaction--mine".takeIf { props.mine })
            asDynamic()["data-testid"] = "channels-reaction"
            asDynamic()["data-emoji"] = props.emoji
            ariaPressed = atrium.core.ui.ariaPressed(props.mine)
            ariaLabel =
                buildString {
                    append(props.emoji)
                    append(", ")
                    append(plural(props.count, "reaction", "reactions"))
                    if (props.mine) append(", including you")
                    who?.takeIf { it.first == props.count }?.let { append(": ${it.second}") }
                }
            title = who?.takeIf { it.first == props.count }?.second ?: props.emoji
            disabled = props.disabled
            onClick = { props.room.toggleReaction(props.message, props.emoji) }
            val load = {
                if (who?.first != props.count) {
                    AppScope.launch {
                        try {
                            val names = props.room.reactors(props.message, props.emoji)
                            val more = props.count - names.size
                            setWho(props.count to (names.joinToString(", ") + if (more > 0) " and $more more" else ""))
                        } catch (_: ApiProblem) {
                        }
                    }
                }
            }
            onMouseEnter = { load() }
            onFocus = { load() }
            span {
                className = cx("channels-reaction-emoji", "channels-reaction-code".takeIf { shortcode })
                +props.emoji
            }
            span {
                className = cx("channels-reaction-count")
                +props.count.toString()
            }
        }
    }

private external interface EmojiPickerProps : Props {
    var onPick: (String) -> Unit
}

/** The quick reactions, and any other emoji or a `:shortcode:` typed in (rule 13). */
private val EmojiPicker =
    FC<EmojiPickerProps>("ChannelsEmojiPicker") { props ->
        val (other, setOther) = useState("")
        val valid = ChannelsLogic.isEmoji(other)
        div {
            className = cx("channels-picker")
            asDynamic()["data-testid"] = "channels-picker"
            div {
                className = cx("channels-picker-quick")
                for (e in ChannelsLogic.quickEmoji) {
                    button {
                        key = react.Key(e)
                        type = "button".unsafeCast<ButtonType>()
                        className = cx("channels-picker-emoji")
                        ariaLabel = t("channels.react-with", "React with {emoji}", "emoji" to e)
                        asDynamic()["data-testid"] = "channels-picker-emoji"
                        onClick = { props.onPick(e) }
                        +e
                    }
                }
            }
            form {
                className = cx("channels-picker-other")
                onSubmit = { ev ->
                    ev.preventDefault()
                    if (valid) props.onPick(other.trim())
                }
                label {
                    className = cx("sr-only")
                    htmlFor = atrium.core.ui.id("channels-picker-input")
                    +t("channels.other-emoji", "Another emoji or :shortcode:")
                }
                input {
                    id = atrium.core.ui.id("channels-picker-input")
                    className = cx("channels-picker-input")
                    type = "text".unsafeCast<InputType>()
                    value = other
                    placeholder = t("channels.other-emoji-ph", "Other emoji or :code:")
                    onChange = { e -> setOther(e.target.value) }
                }
                Button {
                    variant = ButtonVariant.Secondary
                    size = ButtonSize.Sm
                    submit = true
                    disabled = !valid
                    +t("channels.add", "Add")
                }
            }
        }
    }
