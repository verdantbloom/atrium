package atrium.features.telemetry

import atrium.core.format.Format
import atrium.core.server.UsageMetric
import kotlin.js.Date
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round

private const val HOUR_MS = 3_600_000.0
private const val DAY_MS = 86_400_000.0

/** A time range for the usage endpoints: `from` inclusive, `to` exclusive (RFC 3339, UTC), and the chart's bucket. */
data class UsageRange(
    val from: String,
    val to: String,
    /** `hour`, `day` or `week` (timeseries `interval`). */
    val interval: String,
)

/** The date range choices (presets first, then a custom range: dataviz filter order). */
enum class RangePreset(
    val id: String,
    val label: String,
) {
    Day("24h", "Last 24 hours"),
    Week("7d", "Last 7 days"),
    Month("30d", "Last 30 days"),
    Quarter("90d", "Last 90 days"),
    Year("12m", "Last 12 months"),
    Custom("custom", "Custom range"),
    ;

    companion object {
        fun of(id: String): RangePreset = entries.firstOrNull { it.id == id } ?: Month
    }
}

/** Ranges in whole UTC hours, days or ISO weeks, so the server answers from the rollup we expect (rule 6). */
object Ranges {
    fun iso(ms: Double): String = Date(ms).toISOString()

    fun utcDay(ms: Double): Double = floor(ms / DAY_MS) * DAY_MS

    fun utcHour(ms: Double): Double = floor(ms / HOUR_MS) * HOUR_MS

    /** Monday 00:00 UTC of the ISO week of [ms]. */
    fun utcWeek(ms: Double): Double {
        val day = utcDay(ms)
        val weekday = Date(day).getUTCDay() // 0 = Sunday
        return day - ((weekday + 6) % 7) * DAY_MS
    }

    /**
     * A preset ending now: 24 hourly buckets (this hour included), 7/30/90 daily buckets (today included), or 53
     * weekly buckets (this week included; 371 days, under the 400-day limit).
     */
    fun preset(
        preset: RangePreset,
        nowMs: Double = Date.now(),
    ): UsageRange =
        when (preset) {
            RangePreset.Day -> {
                val end = utcHour(nowMs) + HOUR_MS
                UsageRange(iso(end - 24 * HOUR_MS), iso(end), "hour")
            }

            RangePreset.Week -> {
                days(7, nowMs)
            }

            RangePreset.Quarter -> {
                days(90, nowMs)
            }

            RangePreset.Year -> {
                val end = utcWeek(nowMs) + 7 * DAY_MS
                UsageRange(iso(end - 53 * 7 * DAY_MS), iso(end), "week")
            }

            else -> {
                days(30, nowMs)
            }
        }

    /** [n] whole UTC days ending with today. */
    fun days(
        n: Int,
        nowMs: Double = Date.now(),
    ): UsageRange {
        val end = utcDay(nowMs) + DAY_MS
        return UsageRange(iso(end - n * DAY_MS), iso(end), "day")
    }

    /** `YYYY-MM-DD` as UTC midnight in ms, or null. */
    fun parseDay(day: String): Double? {
        if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(day)) return null
        val ms = Date.parse("${day}T00:00:00Z")
        return if (ms.isNaN()) null else ms
    }

    /** `YYYY-MM-DD` of an instant (UTC). */
    fun dayOf(ms: Double): String = iso(ms).substring(0, 10)

    /**
     * A custom range of whole days, [fromDay] to [toDay] both included. Daily buckets up to 120 days, weekly beyond;
     * at most 400 days (the server's limit). Returns the range or the problem.
     */
    fun custom(
        fromDay: String,
        toDay: String,
    ): Pair<UsageRange?, String?> {
        val a = parseDay(fromDay) ?: return null to "Pick a start date."
        val b = parseDay(toDay) ?: return null to "Pick an end date."
        if (b < a) return null to "The end date is before the start date."
        val end = b + DAY_MS
        val days = round((end - a) / DAY_MS).toInt()
        if (days > 400) return null to "At most 400 days."
        return UsageRange(iso(a), iso(end), if (days <= 120) "day" else "week") to null
    }
}

/** Number formats of the dashboards. */
object UsageFormat {
    fun count(n: Number): String = Format.count(n.toLong())

    /** Exact counts with thousands separators ("12,345") for tables and tooltips. */
    fun exact(n: Number): String {
        val v = n.toLong()
        val s = abs(v).toString()
        val grouped =
            s
                .reversed()
                .chunked(3)
                .joinToString(",")
                .reversed()
        return if (v < 0) "-$grouped" else grouped
    }

    /** A cost in micro-units of [currency]: "USD 1.24", "USD 0.0031" (small amounts keep 4 decimals). */
    fun cost(
        micros: Number?,
        currency: String,
    ): String {
        if (micros == null) return "–"
        val v = micros.toDouble() / 1_000_000
        val digits = if (v != 0.0 && abs(v) < 0.01) 4 else 2
        return "$currency ${fixed(v, digits)}"
    }

    fun fixed(
        v: Double,
        digits: Int,
    ): String {
        val f = 10.0.pow(digits)
        val r = round(v * f) / f
        val neg = r < 0
        val whole = floor(abs(r)).toLong()
        val frac = round((abs(r) - whole) * f).toLong()
        val text = if (digits == 0) exact(whole) else "${exact(whole)}.${frac.toString().padStart(digits, '0')}"
        return if (neg) "-$text" else text
    }

    /** Milliseconds: "850 ms", "1.2 s", "12 s". */
    fun duration(ms: Number?): String {
        if (ms == null) return "–"
        val v = ms.toDouble()
        return when {
            v < 1000 -> "${round(v).toLong()} ms"
            v < 10_000 -> "${fixed(v / 1000, 1)} s"
            else -> "${round(v / 1000).toLong()} s"
        }
    }

    /** "3.2%" of [part] in [whole]; "0%" for an empty whole. */
    fun percent(
        part: Number,
        whole: Number,
    ): String {
        val w = whole.toDouble()
        if (w <= 0) return "0%"
        val p = part.toDouble() * 100 / w
        return if (p > 0 && p < 0.1) "<0.1%" else "${fixed(p, 1).removeSuffix(".0")}%"
    }

    /** A value of [metric] (timeseries points): costs in micro-units, durations in ms. */
    fun metric(
        metric: UsageMetric,
        v: Double?,
        currency: String,
        exactValue: Boolean = false,
    ): String =
        when {
            v == null -> "–"
            metric == UsageMetric.Cost -> cost(v, currency)
            metric == UsageMetric.AvgDuration -> duration(v)
            exactValue -> exact(round(v))
            else -> count(round(v))
        }

    /** A short axis tick of [metric]. */
    fun tick(
        metric: UsageMetric,
        v: Double,
        currency: String,
    ): String =
        when (metric) {
            UsageMetric.Cost -> {
                val units = v / 1_000_000
                if (units == 0.0) {
                    "0"
                } else if (units < 1) {
                    fixed(units, 2)
                } else {
                    count(round(units))
                }
            }

            UsageMetric.AvgDuration -> {
                duration(v)
            }

            else -> {
                count(round(v))
            }
        }

    private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** A bucket start (UTC) as a label: "14:00" for hours, "Oct 14" for days and weeks. */
    fun bucket(
        iso: String,
        interval: String,
    ): String {
        val d = Date(Date.parse(iso))
        val day = "${months[d.getUTCMonth()]} ${d.getUTCDate()}"
        return if (interval == "hour") "${d.getUTCHours().toString().padStart(2, '0')}:00" else day
    }

    /** The bucket in full for tooltips: "Oct 14, 14:00 UTC", "Oct 14, 2026", "Week of Oct 12, 2026". */
    fun bucketLong(
        iso: String,
        interval: String,
    ): String {
        val d = Date(Date.parse(iso))
        val day = "${months[d.getUTCMonth()]} ${d.getUTCDate()}, ${d.getUTCFullYear()}"
        return when (interval) {
            "hour" -> "$day, ${d.getUTCHours().toString().padStart(2, '0')}:00 UTC"
            "week" -> "Week of $day"
            else -> day
        }
    }
}

/** Metrics that add up across series, so a split chart stacks them; the others are drawn as lines. */
fun additive(metric: UsageMetric): Boolean = metric != UsageMetric.Users && metric != UsageMetric.AvgDuration

/**
 * Up to [count] + 1 round axis ticks from 0 covering [max] (0, 250, 500, 750, 1000). An empty chart still gets an
 * axis (0 to 1).
 */
fun niceTicks(
    max: Double,
    count: Int = 4,
): List<Double> {
    if (max <= 0 || max.isNaN()) return listOf(0.0, 1.0)
    val raw = max / count
    val mag = 10.0.pow(floor(log10(raw)))
    val step =
        listOf(1.0, 2.0, 2.5, 5.0, 10.0)
            .map { it * mag }
            .first { it >= raw }
    val top = ceil(max / step) * step
    val n = round(top / step).toInt()
    return (0..n).map { it * step }
}

/** Stacked tops per bucket: element `[s][b]` is the sum of series 0..s at bucket b (nulls count as 0). */
fun stackTops(series: List<List<Double?>>): List<List<Double>> {
    val buckets = series.maxOfOrNull { it.size } ?: 0
    val sums = DoubleArray(buckets)
    return series.map { points ->
        (0 until buckets).map { b ->
            sums[b] += points.getOrNull(b) ?: 0.0
            sums[b]
        }
    }
}

/** Key of the remainder series (`other`) and of "no group" (`null`): neutral grey, never a categorical slot. */
const val OTHER_KEY = "other"

/**
 * Colour slots that follow the entity, never its rank (dataviz): a key keeps the slot it had before while it is
 * still on screen; new keys take the lowest free slot. `other` and `null` (no group) get -1 (neutral grey). With
 * more keys than [slots], the extra ones get -1 too (the API's `top` keeps series below that).
 */
fun assignColors(
    previous: Map<String, Int>,
    keys: List<String?>,
    slots: Int = 8,
): Map<String, Int> {
    val out = mutableMapOf<String, Int>()
    val taken = mutableSetOf<Int>()
    val real = keys.filterNotNull().filter { it != OTHER_KEY }.distinct()
    for (k in real) {
        val p = previous[k]
        if (p != null && p >= 0 && p !in taken) {
            out[k] = p
            taken += p
        }
    }
    for (k in real) {
        if (k in out) continue
        val free = (0 until slots).firstOrNull { it !in taken }
        out[k] = free ?: -1
        if (free != null) taken += free
    }
    return out
}

/** Session memory of [assignColors] per dimension (`model`, `user`, ...), so switching filters keeps colours. */
object SeriesColors {
    private val byDimension = mutableMapOf<String, Map<String, Int>>()

    fun slots(
        dimension: String,
        keys: List<String?>,
    ): Map<String, Int> {
        val prev = byDimension[dimension].orEmpty()
        val next = assignColors(prev, keys)
        // Keep the slots of keys not shown now: they come back in the same colour unless another key took it.
        byDimension[dimension] = prev.filterKeys { it !in next }.filterValues { it !in next.values } + next
        return next
    }
}

/** The CSS colour of a slot (`telemetry.css` defines the validated categorical palette). */
fun slotColor(slot: Int): String = if (slot < 0) "var(--telemetry-other)" else "var(--telemetry-series-${slot + 1})"

/** Display name of a series or row key (labels are null for deleted items, rule 6; `null` key = no group). */
fun keyLabel(
    key: String?,
    label: String?,
    dimension: String,
): String =
    when {
        key == OTHER_KEY -> {
            "Other"
        }

        key == "all" && dimension == "none" -> {
            "All usage"
        }

        dimension == "kind" -> {
            kindLabel(key ?: "")
        }

        dimension == "source" -> {
            sourceLabel(key ?: "")
        }

        key == null -> {
            when (dimension) {
                "group" -> "No group"
                "user" -> "No user (system)"
                "connection" -> "No connection"
                else -> "None"
            }
        }

        label != null -> {
            label
        }

        else -> {
            when (dimension) {
                "user" -> "Deleted user"
                "group" -> "Deleted group"
                "connection" -> "Deleted connection"
                "model" -> "$key (removed)"
                else -> key
            }
        }
    }

/** Labels of kinds and sources (`UsageKind`, `UsageSource`). */
fun kindLabel(kind: String): String =
    when (kind) {
        "chat" -> "Chat replies"
        "task" -> "Background tasks"
        "embedding" -> "Embeddings"
        "image" -> "Images"
        "speech" -> "Speech"
        "transcription" -> "Transcription"
        "web_search" -> "Web search"
        "tool_call" -> "Tool calls"
        else -> kind
    }

fun sourceLabel(source: String): String =
    when (source) {
        "ui" -> "App"
        "api_key" -> "API keys"
        "automation" -> "Automations"
        "channel" -> "Channels"
        "system" -> "System"
        else -> source
    }
