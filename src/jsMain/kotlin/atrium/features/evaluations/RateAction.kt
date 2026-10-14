package atrium.features.evaluations

import atrium.app.Seams
import atrium.core.conversation.ReplyActionProps
import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.Message
import atrium.core.server.Rating
import atrium.core.server.RatingReason
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.state.useStoreSelect
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Spinner
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.TooltipBubble
import atrium.core.ui.ariaPressed
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.svg.ReactSVG.path
import react.dom.svg.ReactSVG.svg
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLButtonElement

/** Show an API problem as an error toast (its own text, not the status line). */
internal fun toastProblem(e: Throwable) {
    toast((e as? ApiProblem)?.text ?: e.message ?: t("evaluations.error", "Something went wrong."), ToastKind.Error)
}

/** Thumb glyphs (the kit's icon set has none): stroked like the kit's icons, on the same 24-unit grid. */
enum class Thumb(
    val d: String,
) {
    Up("M7 10v11H4V10zM7 10l4-7a2.5 2.5 0 0 1 2.5 2.5V9h5.2a2 2 0 0 1 2 2.3l-1.4 8a2 2 0 0 1-2 1.7H7"),
    Down("M7 14V3H4v11zM7 14l4 7a2.5 2.5 0 0 0 2.5-2.5V15h5.2a2 2 0 0 0 2-2.3l-1.4-8a2 2 0 0 0-2-1.7H7"),
}

/** A thumb glyph, decorative. */
val ThumbIcon =
    FC<ThumbIconProps>("EvaluationsThumbIcon") { props ->
        svg {
            className = cx("ui-icon", "evaluations-thumb")
            viewBox = "0 0 24 24"
            ariaHidden = true
            asDynamic().focusable = "false"
            path { d = props.thumb.d }
        }
    }

external interface ThumbIconProps : Props {
    var thumb: Thumb
}

external interface ThumbButtonProps : Props {
    var thumb: Thumb
    var label: String
    var pressed: Boolean
    var busy: Boolean
    var onClick: () -> Unit
    var testId: String
}

/** A small toggle button like the kit's `IconButton` (same classes and tooltip) with a thumb. */
val ThumbButton =
    FC<ThumbButtonProps>("EvaluationsThumbButton") { props ->
        val ref = useRef<HTMLButtonElement>(null)
        val (tip, setTip) = useState(false)
        button {
            this.ref = ref
            type = "button".unsafeCast<ButtonType>()
            className = cx("ui-icon-btn", "ui-icon-btn--sm", "evaluations-thumb-btn", "evaluations-thumb-btn--on".takeIf { props.pressed })
            ariaLabel = props.label
            ariaPressed = ariaPressed(props.pressed)
            if (props.busy) ariaBusy = true
            asDynamic()["data-testid"] = props.testId
            onClick = { if (!props.busy) props.onClick() }
            onMouseEnter = { setTip(true) }
            onMouseLeave = { setTip(false) }
            onFocus = { e -> if (e.target.asDynamic().matches(":focus-visible") == true) setTip(true) }
            onBlur = { setTip(false) }
            ThumbIcon { thumb = props.thumb }
        }
        if (tip) {
            TooltipBubble {
                text = props.label
                anchor = ref.current
            }
        }
    }

/** The model name for an id: the catalogue's, else the recorded one, else the id. */
internal fun modelName(
    id: String,
    recorded: String? = null,
): String = RatingLogic.modelName(id, recorded) { ModelCatalog.byId(it)?.name }

/**
 * Rating on a finished reply (features/evaluations.md): thumbs up and down. A click rates at once and opens the
 * details (reasons, tags, comment); clicking the chosen thumb again opens them to change or remove the rating. Only
 * in the chat owner's stored chats, with the `ratings` feature and `chat.rate` (removing one's rating needs only the
 * feature). Arena replies show "hidden model" until rated, then the model that answered.
 */
val RateAction =
    FC<ReplyActionProps>("EvaluationsRateAction") { props ->
        val session = useStore(Auth)
        val local = useStore(Ratings)
        val messageId = props.message.id
        // Plain values, so a reply's thumbs do not re-render for every streamed word of the thread.
        val owner = useStoreSelect(Seams.conversationStore.state) { st -> st.chat?.let { "${it.id}/${it.owner.id}" }.orEmpty() }
        val streaming = useStoreSelect(Seams.conversationStore.state) { st -> messageId in st.streamingIds }
        val (busy, setBusy) = useState(false)
        val (dialog, setDialog) = useState<Rating?>(null)
        val m = props.message
        val chatId = props.chatId ?: return@FC
        val me = session.me ?: return@FC
        if (!Auth.feature("ratings")) return@FC
        // Only the owner rates; a chat of someone else (an admin's support view) shows no thumbs.
        if (owner.substringBefore('/') == chatId && owner.substringAfter('/') != me.id) return@FC
        if (!RatingLogic.rateable(m, streaming)) return@FC
        val value = Ratings.valueOf(local, m)
        val canRate = Auth.can("chat.rate")
        if (!canRate && value == null) {
            ArenaLabel { message = m }
            return@FC
        }

        fun open(r: Rating) {
            setDialog(r)
        }

        fun click(v: Int) {
            if (busy) return
            setBusy(true)
            AppScope.launch {
                try {
                    if (value == v || !canRate) {
                        open(Ratings.full(chatId, m.id))
                    } else {
                        val existing = if (value != null) Ratings.full(chatId, m.id) else null
                        open(Ratings.rate(chatId, m.id, RatingLogic.switchTo(existing, v)))
                    }
                } catch (e: Throwable) {
                    toastProblem(e)
                } finally {
                    setBusy(false)
                }
            }
        }

        span {
            className = cx("evaluations-rate")
            role = role("group")
            ariaLabel = t("evaluations.rate", "Rate this reply")
            asDynamic()["data-testid"] = "evaluations-rate"
            if (canRate || value == 1) {
                ThumbButton {
                    thumb = Thumb.Up
                    label =
                        if (value == 1) t("evaluations.rated-up", "Rated good: change") else t("evaluations.up", "Good reply")
                    pressed = value == 1
                    this.busy = busy
                    testId = "evaluations-up"
                    onClick = { click(1) }
                }
            }
            if (canRate || value == -1) {
                ThumbButton {
                    thumb = Thumb.Down
                    label =
                        if (value == -1) t("evaluations.rated-down", "Rated bad: change") else t("evaluations.down", "Bad reply")
                    pressed = value == -1
                    this.busy = busy
                    testId = "evaluations-down"
                    onClick = { click(-1) }
                }
            }
        }
        ArenaLabel { message = m }
        dialog?.let { r ->
            RatingDialog {
                key = react.Key(r.id)
                this.chatId = chatId
                message = m
                rating = r
                this.canRate = canRate
                onClose = { setDialog(null) }
            }
        }
    }

external interface ArenaLabelProps : Props {
    var message: Message
}

/** Arena replies: "hidden model" until rated, then which model answered (rules 42–43). */
val ArenaLabel =
    FC<ArenaLabelProps>("EvaluationsArenaLabel") { props ->
        val local = useStore(Ratings)
        useStore(ModelCatalog)
        val m = props.message
        if (m.arena == null) return@FC
        val revealed = Ratings.revealedModel(local, m)
        if (revealed != null) {
            span {
                className = cx("evaluations-reveal")
                asDynamic()["data-testid"] = "evaluations-reveal"
                asDynamic()["data-model-id"] = revealed.first
                Tag {
                    icon = IconName.Eye
                    +t("evaluations.revealed", "Answered by {model}", "model" to modelName(revealed.first, revealed.second))
                }
            }
        } else {
            span {
                className = cx("evaluations-reveal")
                asDynamic()["data-testid"] = "evaluations-hidden"
                Tag {
                    icon = IconName.EyeOff
                    tone = TagTone.Muted
                    +t("evaluations.hidden", "Hidden model: rate to reveal")
                }
            }
        }
    }

external interface RatingDialogProps : Props {
    var chatId: String
    var message: Message
    var rating: Rating
    var canRate: Boolean
    var onClose: () -> Unit
}

/** The details of a rating: thumbs, reasons that fit it, tags, comment; Save sets the whole rating, Remove deletes it. */
val RatingDialog =
    FC<RatingDialogProps>("EvaluationsRatingDialog") { props ->
        val r = props.rating
        val (value, setValue) = useState(r.value)
        val (reasons, setReasons) = useState(r.reasons.toSet())
        val (tagsText, setTagsText) = useState(r.tags.joinToString(", "))
        val (comment, setComment) = useState(r.comment.orEmpty())
        val (saving, setSaving) = useState(false)
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val tags = RatingLogic.parseTags(tagsText)
        val tagsProblem = RatingLogic.tagsError(tags) ?: errors["tags"]
        val commentProblem = RatingLogic.commentError(comment) ?: errors["comment"]
        val invalid = RatingLogic.tagsError(tags) != null || RatingLogic.commentError(comment) != null

        fun save() {
            if (invalid || saving) return
            setSaving(true)
            AppScope.launch {
                try {
                    Ratings.rate(props.chatId, props.message.id, RatingLogic.upsert(value, reasons, tags, comment))
                    toast(t("evaluations.saved", "Thanks: your rating is saved."), ToastKind.Ok)
                    props.onClose()
                } catch (e: ApiProblem) {
                    if (e.code == ApiProblem.VALIDATION_FAILED) {
                        setErrors(
                            e.errors.associate { f ->
                                when {
                                    f.field.startsWith("tags") -> "tags" to f.message
                                    f.field.startsWith("comment") -> "comment" to f.message
                                    else -> "reasons" to f.message
                                }
                            },
                        )
                    } else {
                        toastProblem(e)
                    }
                } finally {
                    setSaving(false)
                }
            }
        }

        fun remove() {
            if (saving) return
            setSaving(true)
            AppScope.launch {
                try {
                    Ratings.remove(props.chatId, props.message.id)
                    toast(t("evaluations.removed", "Rating removed."), ToastKind.Info)
                    props.onClose()
                } catch (e: Throwable) {
                    toastProblem(e)
                } finally {
                    setSaving(false)
                }
            }
        }

        Modal {
            open = true
            title = t("evaluations.dialog.title", "Rate this reply")
            onClose = props.onClose
            testId = "evaluations-dialog"
            footer =
                react.Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        extraClass = "evaluations-remove"
                        icon = IconName.Trash
                        disabled = saving
                        testId = "evaluations-remove"
                        onClick = { remove() }
                        +t("evaluations.remove", "Remove rating")
                    }
                    if (props.canRate) {
                        Button {
                            variant = ButtonVariant.Ghost
                            onClick = props.onClose
                            testId = "evaluations-skip"
                            +t("evaluations.skip", "Done")
                        }
                        Button {
                            variant = ButtonVariant.Primary
                            loading = saving
                            disabled = invalid
                            testId = "evaluations-save"
                            onClick = { save() }
                            +t("evaluations.save", "Save details")
                        }
                    }
                }
            if (!props.canRate) {
                Notice {
                    kind = NoticeKind.Info
                    +t("evaluations.no-permission", "You can no longer rate replies; you can still remove this rating.")
                }
            } else {
                RatingFields {
                    this.value = value
                    this.reasons = reasons
                    this.tagsText = tagsText
                    this.comment = comment
                    this.errors = errors
                    tagsError = tagsProblem
                    commentError = commentProblem
                    onValue = { v ->
                        setValue(v)
                        setReasons(reasons.filter { RatingLogic.allowed(it, v) }.toSet())
                    }
                    onReasons = { setReasons(it) }
                    onTags = {
                        setTagsText(it)
                        setErrors(errors - "tags")
                    }
                    onComment = {
                        setComment(it)
                        setErrors(errors - "comment")
                    }
                }
            }
        }
    }

external interface RatingFieldsProps : Props {
    var value: Int
    var reasons: Set<RatingReason>
    var tagsText: String
    var comment: String
    var errors: Map<String, String>
    var tagsError: String?
    var commentError: String?
    var onValue: (Int) -> Unit
    var onReasons: (Set<RatingReason>) -> Unit
    var onTags: (String) -> Unit
    var onComment: (String) -> Unit
}

/** The fields of [RatingDialog]. */
private val RatingFields =
    FC<RatingFieldsProps>("EvaluationsRatingFields") { props ->
        val value = props.value
        val reasons = props.reasons
        div {
            className = cx("evaluations-fields")
            p {
                className = cx("evaluations-dialog-lead")
                +t("evaluations.dialog.lead", "Your rating is saved. Add details if you like: they help the admins compare models.")
            }
            div {
                className = cx("evaluations-value")
                role = role("radiogroup")
                ariaLabel = t("evaluations.value", "Rating")
                for ((v, thumb) in listOf(1 to Thumb.Up, -1 to Thumb.Down)) {
                    button {
                        key = react.Key(v.toString())
                        type = "button".unsafeCast<ButtonType>()
                        role = role("radio")
                        asDynamic()["aria-checked"] = (value == v).toString()
                        className = cx("ui-chip", "evaluations-value-opt", "evaluations-value-opt--on".takeIf { value == v })
                        asDynamic()["data-testid"] = if (v > 0) "evaluations-value-up" else "evaluations-value-down"
                        onClick = { props.onValue(v) }
                        ThumbIcon { this.thumb = thumb }
                        +(if (v > 0) t("evaluations.good", "Good") else t("evaluations.bad", "Bad"))
                    }
                }
            }
            div {
                className = cx("ui-field")
                span {
                    className = cx("ui-field-label")
                    id = atrium.core.ui.id("evaluations-reasons-label")
                    +(if (value > 0) t("evaluations.reasons.up", "What was good?") else t("evaluations.reasons.down", "What went wrong?"))
                }
                div {
                    className = cx("evaluations-reasons")
                    role = role("group")
                    asDynamic()["aria-labelledby"] = "evaluations-reasons-label"
                    asDynamic()["data-testid"] = "evaluations-reasons"
                    for (reason in RatingLogic.reasonsFor(value)) {
                        Chip {
                            key = react.Key(reason.value)
                            label = RatingLogic.reasonLabel(reason)
                            pressed = reason in reasons
                            small = true
                            testId = "evaluations-reason-${reason.value}"
                            onClick = { props.onReasons(if (reason in reasons) reasons - reason else reasons + reason) }
                        }
                    }
                }
                props.errors["reasons"]?.let {
                    span {
                        className = cx("ui-field-error")
                        +it
                    }
                }
            }
            TextField {
                label = t("evaluations.tags", "Tags")
                inputId = "evaluations-tags"
                this.value = props.tagsText
                placeholder = t("evaluations.tags.placeholder", "dates, maths")
                hint = t("evaluations.tags.hint", "Separate with commas; up to {n}.", "n" to RatingLogic.MAX_TAGS)
                error = props.tagsError
                onChange = props.onTags
            }
            TextArea {
                label = t("evaluations.comment", "Comment")
                inputId = "evaluations-comment"
                this.value = props.comment
                rows = 3
                hint = "${props.comment.length} / ${RatingLogic.MAX_COMMENT}"
                error = props.commentError
                onChange = props.onComment
            }
        }
    }
