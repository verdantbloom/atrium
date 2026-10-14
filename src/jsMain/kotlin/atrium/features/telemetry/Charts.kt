package atrium.features.telemetry

import atrium.core.i18n.t
import atrium.core.ui.cx
import kotlinx.coroutines.awaitCancellation
import react.FC
import react.Props
import react.RefObject
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.caption
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.table
import react.dom.html.ReactHTML.tbody
import react.dom.html.ReactHTML.td
import react.dom.html.ReactHTML.th
import react.dom.html.ReactHTML.thead
import react.dom.html.ReactHTML.tr
import react.dom.html.ReactHTML.ul
import react.dom.svg.ReactSVG.circle
import react.dom.svg.ReactSVG.g
import react.dom.svg.ReactSVG.line
import react.dom.svg.ReactSVG.path
import react.dom.svg.ReactSVG.rect
import react.dom.svg.ReactSVG.svg
import react.dom.svg.ReactSVG.text
import react.useEffect
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLDivElement
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** The width of [ref]'s element, kept current with a `ResizeObserver` (charts are drawn in real pixels). */
fun useWidth(ref: RefObject<HTMLDivElement>): Double {
    val (width, setWidth) = useState(0.0)
    useEffect(Unit) {
        val el = ref.current ?: return@useEffect
        val measure: (dynamic) -> Unit = { setWidth(el.asDynamic().clientWidth.unsafeCast<Double>()) }
        val observer = js("new ResizeObserver(measure)")
        observer.observe(el)
        measure(null)
        try {
            awaitCancellation()
        } finally {
            observer.disconnect()
        }
    }
    return width
}

/** A React `style` object from CSS property names (camelCase) and values. */
fun inlineStyle(vararg props: Pair<String, String>): dynamic {
    val o: dynamic = js("({})")
    for ((k, v) in props) o[k] = v
    return o
}

/** One series of a [TimeChart]: its colour comes from its slot ([slotColor]). */
data class ChartSeries(
    val key: String,
    val label: String,
    val color: String,
    val points: List<Double?>,
    val total: Double,
)

external interface TimeChartProps : Props {
    /** Bucket starts (RFC 3339, UTC). */
    var buckets: List<String>
    var interval: String
    var series: List<ChartSeries>

    /** Columns (stacked when several series); false draws lines (metrics that don't add up). */
    var columns: Boolean

    /** What is plotted, for the accessible name and the table caption ("Tokens per day"). */
    var title: String

    /** A value in full (tooltip, table). */
    var format: (Double?) -> String

    /** A short axis tick. */
    var tick: (Double) -> String
    var testId: String?
}

private const val PAD_LEFT = 52.0
private const val PAD_RIGHT = 10.0
private const val PAD_TOP = 12.0
private const val PAD_BOTTOM = 26.0

/** A path for a column with 4px rounded corners at its data end (top) and square at the baseline. */
private fun columnPath(
    x: Double,
    y: Double,
    w: Double,
    h: Double,
    rounded: Boolean,
): String {
    val r = if (rounded) min(4.0, min(w / 2, h)) else 0.0
    return "M$x ${y + h}V${y + r}" +
        (if (r > 0) "Q$x $y ${x + r} ${y}H${x + w - r}Q${x + w} $y ${x + w} ${y + r}" else "H${x + w}") +
        "V${y + h}Z"
}

/**
 * Usage over time, drawn in SVG with the design tokens: columns (one series, or stacked series with a 2px surface
 * gap) or 2px lines with end dots. A hairline grid, round ticks, every few bucket labels. Hover or the arrow keys
 * (the chart is focusable) show one tooltip with every series at that bucket; a legend for two or more series; the
 * table view shows every value.
 */
val TimeChart =
    FC<TimeChartProps>("TimeChart") { props ->
        val wrap = useRef<HTMLDivElement>(null)
        val plot = useRef<HTMLDivElement>(null)
        val width = useWidth(wrap)
        val (active, setActive) = useState<Int?>(null)
        val (asTable, setAsTable) = useState(false)
        val n = props.buckets.size
        val series = props.series
        val phone = width in 1.0..520.0
        val height = if (phone) 190.0 else 230.0
        val plotW = max(10.0, width - PAD_LEFT - PAD_RIGHT)
        val plotH = height - PAD_TOP - PAD_BOTTOM
        val stacked = props.columns && series.size > 1
        val tops = if (stacked) stackTops(series.map { it.points }) else series.map { s -> s.points.map { it ?: 0.0 } }
        val maxV = tops.flatten().maxOrNull() ?: 0.0
        val ticks = niceTicks(maxV)
        val top = ticks.last()
        val band = if (n > 0) plotW / n else plotW

        fun y(v: Double): Double = PAD_TOP + plotH - (v / top) * plotH

        fun xMid(i: Int): Double = PAD_LEFT + band * i + band / 2
        val labelEvery = max(1, kotlin.math.ceil(n / max(1.0, floor(plotW / 70.0))).toInt())

        // Measured on the outer box: it stays mounted while the table view replaces the plot.
        div {
            ref = wrap
            className = cx("telemetry-chart")
            props.testId?.let { asDynamic()["data-testid"] = it }
            if (series.size > 1) {
                ul {
                    className = cx("telemetry-legend")
                    ariaLabel = t("telemetry.legend", "Legend")
                    for (s in series) {
                        li {
                            key = react.Key(s.key)
                            asDynamic()["data-testid"] = "legend-item"
                            span {
                                className = cx(if (props.columns) "telemetry-key-box" else "telemetry-key-line")
                                asDynamic().style = inlineStyle("background" to s.color)
                            }
                            span {
                                className = cx("telemetry-legend-label")
                                +s.label
                            }
                            span {
                                className = cx("telemetry-legend-total")
                                +props.format(s.total)
                            }
                        }
                    }
                }
            }
            div {
                className = cx("telemetry-chart-tools")
                button {
                    type = "button".unsafeCast<ButtonType>()
                    className = cx("telemetry-link-btn")
                    ariaPressed = atrium.core.ui.ariaPressed(asTable)
                    asDynamic()["data-testid"] = "chart-table-toggle"
                    onClick = { setAsTable(!asTable) }
                    +if (asTable) t("telemetry.show-chart", "Show chart") else t("telemetry.show-table", "Show table")
                }
            }
            if (asTable) {
                div {
                    className = cx("telemetry-table-wrap")
                    table {
                        className = cx("telemetry-table")
                        asDynamic()["data-testid"] = "chart-table"
                        caption {
                            className = cx("sr-only")
                            +props.title
                        }
                        thead {
                            tr {
                                th {
                                    scope = "col"
                                    +t("telemetry.when", "When")
                                }
                                for (s in series) {
                                    th {
                                        key = react.Key(s.key)
                                        scope = "col"
                                        className = cx("telemetry-num")
                                        +s.label
                                    }
                                }
                            }
                        }
                        tbody {
                            props.buckets.forEachIndexed { i, b ->
                                tr {
                                    key = react.Key(b)
                                    th {
                                        scope = "row"
                                        +UsageFormat.bucketLong(b, props.interval)
                                    }
                                    for (s in series) {
                                        td {
                                            key = react.Key(s.key)
                                            className = cx("telemetry-num")
                                            +props.format(s.points.getOrNull(i))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                return@div
            }
            div {
                ref = plot
                className = cx("telemetry-plot")
                tabIndex = 0
                role = atrium.core.ui.role("group")
                asDynamic()["aria-roledescription"] = "chart"
                ariaLabel =
                    t(
                        "telemetry.chart-label",
                        "{title}, {from} to {to}. Arrow keys read each value.",
                        "title" to props.title,
                        "from" to (props.buckets.firstOrNull()?.let { UsageFormat.bucketLong(it, props.interval) } ?: ""),
                        "to" to (props.buckets.lastOrNull()?.let { UsageFormat.bucketLong(it, props.interval) } ?: ""),
                    )
                onKeyDown = { e ->
                    val cur = active ?: n
                    val next =
                        when (e.key) {
                            "ArrowLeft" -> cur - 1
                            "ArrowRight" -> if (active == null) n - 1 else cur + 1
                            "Home" -> 0
                            "End" -> n - 1
                            "Escape" -> -1
                            else -> null
                        }
                    if (next != null && n > 0) {
                        e.preventDefault()
                        setActive(if (next < 0) null else next.coerceIn(0, n - 1))
                    }
                }
                onBlur = { setActive(null) }
                onMouseLeave = { setActive(null) }
                onMouseMove = { e ->
                    val el = plot.current.asDynamic()
                    val rect = el.getBoundingClientRect()
                    val x = e.clientX - rect.left.unsafeCast<Double>()
                    val i = floor((x - PAD_LEFT) / band).toInt()
                    setActive(if (n == 0 || i < 0 || i >= n) null else i)
                }
                if (width > 0) {
                    svg {
                        className = cx("telemetry-svg")
                        this.width = width
                        this.height = height
                        viewBox = "0 0 $width $height"
                        ariaHidden = true
                        // grid and y ticks
                        g {
                            for (tv in ticks) {
                                val yy = y(tv)
                                line {
                                    key = react.Key("g$tv")
                                    className = cx(if (tv == 0.0) "telemetry-baseline" else "telemetry-grid")
                                    x1 = PAD_LEFT
                                    x2 = PAD_LEFT + plotW
                                    y1 = yy
                                    y2 = yy
                                }
                                text {
                                    key = react.Key("t$tv")
                                    className = cx("telemetry-tick")
                                    x = PAD_LEFT - 8
                                    this.y = yy + 3.5
                                    asDynamic()["textAnchor"] = "end"
                                    +props.tick(tv)
                                }
                            }
                        }
                        // the hovered bucket
                        active?.let { i ->
                            if (props.columns) {
                                rect {
                                    className = cx("telemetry-band")
                                    x = PAD_LEFT + band * i
                                    this.y = PAD_TOP
                                    this.width = band
                                    this.height = plotH
                                }
                            } else {
                                line {
                                    className = cx("telemetry-crosshair")
                                    x1 = xMid(i)
                                    x2 = xMid(i)
                                    y1 = PAD_TOP
                                    y2 = PAD_TOP + plotH
                                }
                            }
                        }
                        // marks
                        if (props.columns) {
                            val barW = max(1.0, min(24.0, band * 0.72))
                            g {
                                series.forEachIndexed { si, s ->
                                    for (i in 0 until n) {
                                        val v = s.points.getOrNull(i) ?: 0.0
                                        if (v <= 0) continue
                                        val upper = tops[si][i]
                                        val lower = if (stacked && si > 0) tops[si - 1][i] else 0.0
                                        val y0 = y(upper)
                                        // A 2px surface gap above each segment that has one on top of it.
                                        val hasAbove = stacked && series.drop(si + 1).any { (it.points.getOrNull(i) ?: 0.0) > 0 }
                                        val yTop = if (hasAbove) y0 + 1.0 else y0
                                        val yBottom = if (lower > 0) y(lower) - 1.0 else y(0.0)
                                        val h = max(1.0, yBottom - yTop)
                                        path {
                                            key = react.Key("${s.key}-$i")
                                            d = columnPath(xMid(i) - barW / 2, yBottom - h, barW, h, rounded = !hasAbove)
                                            fill = s.color
                                        }
                                    }
                                }
                            }
                        } else {
                            g {
                                for (s in series) {
                                    val pts = s.points.mapIndexedNotNull { i, v -> v?.let { xMid(i) to y(it) } }
                                    if (pts.isEmpty()) continue
                                    path {
                                        key = react.Key("l-${s.key}")
                                        className = cx("telemetry-line")
                                        d = pts.mapIndexed { j, (px, py) -> "${if (j == 0) "M" else "L"}$px $py" }.joinToString("")
                                        stroke = s.color
                                    }
                                    val (lx, ly) = pts.last()
                                    circle {
                                        key = react.Key("d-${s.key}")
                                        className = cx("telemetry-dot")
                                        cx = lx
                                        cy = ly
                                        r = 4.0
                                        fill = s.color
                                    }
                                    active?.let { i ->
                                        val v = s.points.getOrNull(i)
                                        if (v != null) {
                                            circle {
                                                key = react.Key("a-${s.key}")
                                                className = cx("telemetry-dot")
                                                cx = xMid(i)
                                                cy = y(v)
                                                r = 4.0
                                                fill = s.color
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        // x labels
                        g {
                            for (i in 0 until n step labelEvery) {
                                text {
                                    key = react.Key("x$i")
                                    className = cx("telemetry-tick")
                                    x = xMid(i)
                                    this.y = height - 8
                                    asDynamic()["textAnchor"] = "middle"
                                    +UsageFormat.bucket(props.buckets[i], props.interval)
                                }
                            }
                        }
                    }
                }
                div {
                    className = cx("telemetry-tooltip-live")
                    ariaLive = "polite".unsafeCast<react.dom.aria.AriaLive>()
                    active?.let { i ->
                        val left = min(max(xMid(i) + 12, PAD_LEFT), max(PAD_LEFT, width - 220))
                        div {
                            className = cx("telemetry-tooltip")
                            asDynamic()["data-testid"] = "chart-tooltip"
                            asDynamic().style = inlineStyle("left" to "${left}px")
                            div {
                                className = cx("telemetry-tooltip-when")
                                +UsageFormat.bucketLong(props.buckets[i], props.interval)
                            }
                            for (s in series) {
                                div {
                                    key = react.Key(s.key)
                                    className = cx("telemetry-tooltip-row")
                                    span {
                                        className = cx("telemetry-key-line")
                                        asDynamic().style = inlineStyle("background" to s.color)
                                    }
                                    span {
                                        className = cx("telemetry-tooltip-value")
                                        +props.format(s.points.getOrNull(i))
                                    }
                                    span {
                                        className = cx("telemetry-tooltip-label")
                                        +s.label
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

/** A figure: label, value, an optional line under it. */
external interface StatTileProps : Props {
    var label: String
    var value: String
    var sub: String?
    var testId: String?
}

val StatTile =
    FC<StatTileProps>("StatTile") { props ->
        div {
            className = cx("telemetry-tile")
            props.testId?.let { asDynamic()["data-testid"] = it }
            div {
                className = cx("telemetry-tile-label")
                +props.label
            }
            div {
                className = cx("telemetry-tile-value")
                +props.value
            }
            props.sub?.let {
                div {
                    className = cx("telemetry-tile-sub")
                    +it
                }
            }
        }
    }

/** A magnitude bar inside a table cell (one hue, the accent), its share of [max]. */
external interface InlineBarProps : Props {
    var value: Double
    var max: Double
}

val InlineBar =
    FC<InlineBarProps>("InlineBar") { props ->
        span {
            className = cx("telemetry-bar")
            ariaHidden = true
            span {
                className = cx("telemetry-bar-fill")
                val pct = if (props.max <= 0) 0.0 else (props.value / props.max * 100).coerceIn(0.0, 100.0)
                asDynamic().style = inlineStyle("width" to "$pct%")
            }
        }
    }
