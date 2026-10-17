package atrium.features.chatthread

import atrium.core.conversation.DraftExtensionProps
import atrium.core.i18n.t
import atrium.core.server.ChatContext
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
import atrium.core.state.useStore
import atrium.core.ui.Placement
import atrium.core.ui.Popover
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toastError
import kotlinx.coroutines.delay
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.dd
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.dl
import react.dom.html.ReactHTML.dt
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.svg.ReactSVG.circle
import react.dom.svg.ReactSVG.svg
import react.useEffect
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLButtonElement
import kotlin.math.PI
import kotlin.math.min

private const val RING_R = 7.0

/**
 * The context meter next to the composer's send button (a composer extension): a ring and "41k / 262k", the server's
 * measure of the path plus the draft as it is typed (rule 18). Hover or tap shows the breakdown, whether the counts
 * are exact, what the next reply will do, and the chat's switch for automatic summaries.
 */
val ContextMeter =
    FC<DraftExtensionProps>("ChatThreadContextMeter") { props ->
        val thread = ThreadStore.instance
        val state = useStore(thread.state)
        val ctx = useStore(ContextStore)
        val draft = useStore(props.controller)
        useStore(ModelCatalog)
        useStore(Auth)
        val anchor = useRef<HTMLButtonElement>(null)
        val (open, setOpen) = useState(false)
        val (pinned, setPinned) = useState(false)
        val (hover, setHover) = useState(false)
        if (state.temporary) return@FC
        val model = ModelCatalog.byId(state.models.firstOrNull() ?: ModelCatalog.defaultIds().firstOrNull())
        // A measure of another chat or leaf (the thread moved on) still shows until the new one arrives.
        val context = ctx.context?.takeIf { it.chatId == state.chatId }
        if (model == null && context == null) return@FC
        val m =
            ContextLogic.meter(
                context = context,
                window = model?.contextWindow,
                draft = draft,
                summariesOn = state.chat?.contextSummaryEnabled ?: true,
            )
        // Hover opens after a moment and closes when the pointer leaves, unless a click pinned it open.
        useEffect(hover) {
            if (hover) {
                delay(250)
                setOpen(true)
            } else if (!pinned) {
                delay(200)
                setOpen(false)
            }
        }
        val level = ContextLogic.level(m)
        val label =
            if (m.window == null) {
                t("chat-thread.ctx.unknown-short", "unknown window")
            } else {
                "${ContextLogic.compact(m.total)} / ${ContextLogic.compact(m.window)}"
            }
        val spoken =
            when {
                m.window == null -> {
                    t("chat-thread.ctx.label-unknown", "Context: {used} tokens, the model's window is unknown", "used" to m.total)
                }

                else -> {
                    t(
                        "chat-thread.ctx.label",
                        "Context: {used} of {window} tokens",
                        "used" to ContextLogic.compact(m.total),
                        "window" to ContextLogic.compact(m.window),
                    )
                }
            }
        button {
            this.ref = anchor
            type = "button".unsafeCast<ButtonType>()
            className = cx("chat-thread-ctx", "chat-thread-ctx--$level")
            ariaLabel = spoken
            ariaExpanded = open
            ariaHasPopup = "dialog".unsafeCast<react.dom.aria.AriaHasPopup>()
            asDynamic()["data-testid"] = "context-meter"
            asDynamic()["data-total"] = m.total.toString()
            asDynamic()["data-level"] = level
            onClick = {
                val next = !(open && pinned)
                setPinned(next)
                setOpen(next)
            }
            onMouseEnter = { setHover(true) }
            onMouseLeave = { setHover(false) }
            Ring { fraction = (m.percent ?: 0.0) / 100.0 }
            span {
                className = cx("chat-thread-ctx-text")
                ariaHidden = true
                asDynamic()["data-testid"] = "context-meter-text"
                +label
            }
        }
        Popover {
            this.open = open
            onClose = {
                setOpen(false)
                setPinned(false)
            }
            this.anchor = anchor.current
            placement = Placement.TopEnd
            ariaLabel = t("chat-thread.ctx.title", "Context")
            extraClass = "chat-thread-ctx-pop"
            Breakdown {
                meter = m
                this.context = context
                chatId = state.chatId
                summariesOn = state.chat?.contextSummaryEnabled ?: true
                interactive = pinned
            }
        }
    }

private external interface RingProps : Props {
    var fraction: Double
}

/** A small SVG ring filled to [RingProps.fraction] (capped at a full turn). */
private val Ring =
    FC<RingProps>("ChatThreadContextRing") { props ->
        val c = 2 * PI * RING_R
        val f = min(1.0, props.fraction.coerceAtLeast(0.0))
        svg {
            className = cx("chat-thread-ctx-ring")
            asDynamic().viewBox = "0 0 18 18"
            asDynamic().width = 18
            asDynamic().height = 18
            ariaHidden = true
            circle {
                className = cx("chat-thread-ctx-track")
                asDynamic().cx = 9
                asDynamic().cy = 9
                asDynamic().r = RING_R
            }
            circle {
                className = cx("chat-thread-ctx-fill")
                asDynamic().cx = 9
                asDynamic().cy = 9
                asDynamic().r = RING_R
                asDynamic().strokeDasharray = "${c * f} $c"
                asDynamic().transform = "rotate(-90 9 9)"
            }
        }
    }

private external interface BreakdownProps : Props {
    var meter: Meter
    var context: ChatContext?
    var chatId: String?
    var summariesOn: Boolean

    /** Opened by a click or tap (not by hovering): the switch can be used. */
    var interactive: Boolean
}

/** The meter's popover: what fills the context, against what, and what the next reply does about it. */
private val Breakdown =
    FC<BreakdownProps>("ChatThreadContextBreakdown") { props ->
        val m = props.meter
        val c = props.context
        val (saving, setSaving) = useState(false)
        div {
            className = cx("chat-thread-ctx-body")
            asDynamic()["data-testid"] = "context-breakdown"
            div {
                className = cx("chat-thread-ctx-head")
                span {
                    className = cx("chat-thread-ctx-title")
                    +t("chat-thread.ctx.title", "Context")
                }
                span {
                    className = cx("chat-thread-ctx-sum")
                    asDynamic()["data-testid"] = "context-total"
                    +if (m.budget != null) {
                        t(
                            "chat-thread.ctx.of",
                            "{used} of {budget} ({pct})",
                            "used" to number(m.total),
                            "budget" to number(m.budget),
                            "pct" to "${m.percent?.let { p -> p.toString().removeSuffix(".0") } ?: "0"}%",
                        )
                    } else {
                        t("chat-thread.ctx.tokens", "{n} tokens", "n" to number(m.total))
                    }
                }
            }
            dl {
                className = cx("chat-thread-ctx-list")

                fun row(
                    id: String,
                    name: String,
                    value: Int,
                ) {
                    div {
                        asDynamic()["data-part"] = id
                        dt { +name }
                        dd { +number(value) }
                    }
                }
                if (c != null) {
                    row("system", t("chat-thread.ctx.system", "System prompts"), c.parts.system)
                    if (c.parts.summary > 0) row("summary", t("chat-thread.ctx.summary", "Summary of earlier messages"), c.parts.summary)
                    row(
                        "history",
                        t("chat-thread.ctx.history", "Messages ({n})", "n" to c.historyMessages.sent),
                        c.parts.history,
                    )
                    row("attachments", t("chat-thread.ctx.attachments", "Files and knowledge"), c.parts.attachments)
                    row("tools", t("chat-thread.ctx.tools", "Tools"), c.parts.tools)
                }
                row("draft", t("chat-thread.ctx.draft", "This message"), m.draft)
                if (m.attachments > 0) row("draft-attachments", t("chat-thread.ctx.draft-files", "Its attachments"), m.attachments)
                if (m.window != null) row("reserve", t("chat-thread.ctx.reserve", "Kept for the reply"), m.reserve)
            }
            p {
                className = cx("chat-thread-ctx-note")
                asDynamic()["data-testid"] = "context-exact"
                +when {
                    c == null -> {
                        t("chat-thread.ctx.new", "Estimated: 4 characters per token.")
                    }

                    m.exact -> {
                        t(
                            "chat-thread.ctx.exact",
                            "Counted with the model's tokenizer ({name}); this message is estimated.",
                            "name" to c.tokenizer,
                        )
                    }

                    c.tokenizer == "estimate" -> {
                        t("chat-thread.ctx.estimate", "Estimated: 4 characters per token.")
                    }

                    else -> {
                        t("chat-thread.ctx.partly", "Partly estimated (tokenizer {name}).", "name" to c.tokenizer)
                    }
                }
            }
            val status =
                when {
                    m.window == null -> {
                        t(
                            "chat-thread.ctx.unknown",
                            "This model's context window is unknown, so nothing is summarised or left out. An administrator can set it on the model.",
                        )
                    }

                    m.willSummarize -> {
                        t("chat-thread.ctx.will-summarize", "Older messages will be summarised on the next reply.")
                    }

                    m.willDrop -> {
                        t("chat-thread.ctx.will-drop", "The oldest messages will be left out of the next reply.")
                    }

                    else -> {
                        null
                    }
                }
            if (status != null) {
                p {
                    className = cx("chat-thread-ctx-status", "chat-thread-ctx-status--warn".takeIf { m.willSummarize || m.willDrop })
                    role = role("status")
                    asDynamic()["data-testid"] = "context-status"
                    +status
                }
            }
            if (props.chatId != null && props.interactive) {
                div {
                    className = cx("chat-thread-ctx-switch")
                    asDynamic()["data-testid"] = "context-summaries-toggle"
                    Toggle {
                        label = t("chat-thread.ctx.auto", "Summarise older messages automatically")
                        checked = props.summariesOn
                        disabled = saving
                        onChange = { on ->
                            setSaving(true)
                            ContextStore.setSummaries(ThreadStore.instance, on) { e ->
                                setSaving(false)
                                if (e != null) toastError(e)
                            }
                        }
                    }
                }
            }
        }
    }
