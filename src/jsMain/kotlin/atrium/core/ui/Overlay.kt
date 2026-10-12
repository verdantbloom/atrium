package atrium.core.ui

import atrium.core.js.browser
import kotlinx.coroutines.awaitCancellation
import react.FC
import react.PropsWithChildren
import react.ReactNode
import react.create
import react.dom.createPortal
import react.dom.html.ReactHTML.div
import react.useEffect
import react.useRef
import react.useState
import web.dom.Element
import web.dom.document
import web.html.HTMLDivElement

/** Where a popover opens relative to its anchor. */
enum class Placement { BottomStart, BottomEnd, TopStart, TopEnd, RightStart }

/** Render [node] into `document.body` (above the app, outside overflow clipping). */
fun portal(node: ReactNode): ReactNode = createPortal(node, document.body.unsafeCast<Element>())

/** Run [handler] for DOM events of [type] on `document` while the calling effect is active. */
suspend fun listenDocument(
    type: String,
    capture: Boolean = false,
    handler: (dynamic) -> Unit,
): Nothing {
    val fn: (dynamic) -> Unit = { e -> handler(e) }
    browser.document.addEventListener(type, fn, capture)
    try {
        awaitCancellation()
    } finally {
        browser.document.removeEventListener(type, fn, capture)
    }
}

/** Keyboard-focusable elements inside [root], in DOM order. */
fun focusables(root: dynamic): List<dynamic> {
    if (root == null) return emptyList()
    val nodes =
        root.querySelectorAll(
            "a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), " +
                "[tabindex]:not([tabindex='-1']), [contenteditable='true']",
        )
    val out = mutableListOf<dynamic>()
    val n = nodes.length.unsafeCast<Int>()
    for (i in 0 until n) {
        val el = nodes[i]
        if (el.offsetParent != null || el === browser.document.activeElement) out.add(el)
    }
    return out
}

external interface PopoverProps : PropsWithChildren {
    var open: Boolean
    var onClose: () -> Unit

    /** The element the popover is attached to (usually the trigger button); focus returns there on close. */
    var anchor: Element?
    var placement: Placement?

    /** ARIA role of the surface (`menu`, `dialog`, `listbox`); default `dialog`. */
    var surfaceRole: String?
    var ariaLabel: String?
    var extraClass: String?

    /** Match the anchor's width. */
    var matchWidth: Boolean?
}

/**
 * A floating surface anchored to an element: positioned in the viewport (flips when there is no room), closes on
 * Escape and outside clicks, and returns focus to the anchor. [Menu] builds on it.
 */
val Popover =
    FC<PopoverProps>("Popover") { props ->
        val ref = useRef<HTMLDivElement>(null)
        val (pos, setPos) = useState<Pair<Double, Double>?>(null)
        useEffect(props.open, props.anchor) {
            if (!props.open) {
                setPos(null)
                return@useEffect
            }
            val anchor = props.anchor.asDynamic()
            val el = ref.current.asDynamic()
            if (anchor == null || el == null) return@useEffect
            val a = anchor.getBoundingClientRect()
            val w = el.offsetWidth.unsafeCast<Double>()
            val h = el.offsetHeight.unsafeCast<Double>()
            val vw = browser.innerWidth.unsafeCast<Double>()
            val vh = browser.innerHeight.unsafeCast<Double>()
            val aLeft = a.left.unsafeCast<Double>()
            val aRight = a.right.unsafeCast<Double>()
            val aTop = a.top.unsafeCast<Double>()
            val aBottom = a.bottom.unsafeCast<Double>()
            val placement = props.placement ?: Placement.BottomStart
            var left =
                when (placement) {
                    Placement.BottomEnd, Placement.TopEnd -> aRight - w
                    Placement.RightStart -> aRight + 6
                    else -> aLeft
                }
            var top =
                when (placement) {
                    Placement.TopStart, Placement.TopEnd -> aTop - h - 6
                    Placement.RightStart -> aTop
                    else -> aBottom + 6
                }
            if (top + h > vh - 8 && placement != Placement.RightStart) top = (aTop - h - 6).coerceAtLeast(8.0)
            if (top < 8) top = (aBottom + 6).coerceAtMost(vh - h - 8).coerceAtLeast(8.0)
            left = left.coerceIn(8.0, (vw - w - 8).coerceAtLeast(8.0))
            setPos(left to top)
        }
        useEffect(props.open) {
            if (!props.open) return@useEffect
            listenDocument("keydown") { e ->
                if (e.key == "Escape") {
                    e.stopPropagation()
                    props.onClose()
                    props.anchor.asDynamic()?.focus()
                }
            }
        }
        useEffect(props.open) {
            if (!props.open) return@useEffect
            listenDocument("mousedown", capture = true) { e ->
                val target = e.target
                val inside = ref.current.asDynamic()?.contains(target) == true
                val onAnchor = props.anchor.asDynamic()?.contains(target) == true
                if (!inside && !onAnchor) props.onClose()
            }
        }
        if (!props.open) return@FC
        +portal(
            div.create {
                this.ref = ref
                className = cx("ui-popover", props.extraClass)
                role = role(props.surfaceRole ?: "dialog")
                props.ariaLabel?.let { ariaLabel = it }
                val style = js("({})")
                if (pos == null) {
                    style.visibility = "hidden"
                    style.left = "0px"
                    style.top = "0px"
                } else {
                    style.left = "${pos.first}px"
                    style.top = "${pos.second}px"
                }
                if (props.matchWidth == true) style.minWidth = "${props.anchor.asDynamic()?.offsetWidth ?: 180}px"
                asDynamic().style = style
                +props.children
            },
        )
    }

external interface TooltipBubbleProps : react.Props {
    var text: String
    var anchor: Element?
}

/** The tooltip bubble shown by [IconButton] and [Tooltip]: below the anchor (above when there is no room). */
val TooltipBubble =
    FC<TooltipBubbleProps>("TooltipBubble") { props ->
        val ref = useRef<HTMLDivElement>(null)
        val (pos, setPos) = useState<Pair<Double, Double>?>(null)
        useEffect(props.anchor, props.text) {
            val a = props.anchor.asDynamic()?.getBoundingClientRect() ?: return@useEffect
            val el = ref.current.asDynamic() ?: return@useEffect
            val w = el.offsetWidth.unsafeCast<Double>()
            val h = el.offsetHeight.unsafeCast<Double>()
            val vw = browser.innerWidth.unsafeCast<Double>()
            val vh = browser.innerHeight.unsafeCast<Double>()
            val cx = (a.left.unsafeCast<Double>() + a.right.unsafeCast<Double>()) / 2
            var top = a.bottom.unsafeCast<Double>() + 6
            if (top + h > vh - 30) top = a.top.unsafeCast<Double>() - h - 6
            val left = (cx - w / 2).coerceIn(6.0, (vw - w - 6).coerceAtLeast(6.0))
            setPos(left to top)
        }
        +portal(
            div.create {
                this.ref = ref
                className = cx("ui-tooltip")
                role = role("tooltip")
                val style = js("({})")
                if (pos == null) {
                    style.visibility = "hidden"
                } else {
                    style.left = "${pos.first}px"
                    style.top = "${pos.second}px"
                }
                asDynamic().style = style
                +props.text
            },
        )
    }

external interface TooltipProps : PropsWithChildren {
    var text: String
}

/** Wrap any element to show [TooltipProps.text] on hover and keyboard focus. */
val Tooltip =
    FC<TooltipProps>("Tooltip") { props ->
        val ref = useRef<HTMLDivElement>(null)
        val (show, setShow) = useState(false)
        react.dom.html.ReactHTML.span {
            this.ref = ref.unsafeCast<react.Ref<web.html.HTMLSpanElement>>()
            asDynamic().style = js("({display: 'inline-flex'})")
            onMouseEnter = { setShow(true) }
            onMouseLeave = { setShow(false) }
            onFocus = { setShow(true) }
            onBlur = { setShow(false) }
            +props.children
        }
        if (show) {
            TooltipBubble {
                text = props.text
                anchor = ref.current
            }
        }
    }
