package atrium.core.format

import kotlin.js.Date
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round

/** Date and size formatting shared by every screen. Times are epoch **seconds** unless the name says otherwise. */
object Format {
    /** An RFC 3339 instant from the API (`Timestamp`, `2026-10-13T14:05:09.120Z`) as epoch seconds; 0 when absent or unreadable. */
    fun epochSeconds(iso: String?): Long {
        if (iso.isNullOrEmpty()) return 0
        val ms = Date.parse(iso)
        return if (ms.isNaN()) 0 else (ms / 1000).toLong()
    }

    private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val longMonths =
        listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

    private fun startOfDay(d: Date): Double = Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime()

    /** Whole calendar days between [epochSeconds] and [nowMs] in local time (0 = today, 1 = yesterday). */
    fun daysAgo(
        epochSeconds: Long,
        nowMs: Double = Date.now(),
    ): Int {
        val then = startOfDay(Date(epochSeconds * 1000.0))
        val today = startOfDay(Date(nowMs))
        return round((today - then) / 86_400_000.0).toInt()
    }

    /**
     * The sidebar group of a chat: "Today", "Yesterday", "Previous 7 days", "Previous 30 days", then the month
     * ("March") within the current year, else the year ("2024").
     */
    fun dayBucket(
        epochSeconds: Long,
        nowMs: Double = Date.now(),
    ): String {
        val days = daysAgo(epochSeconds, nowMs)
        val d = Date(epochSeconds * 1000.0)
        val now = Date(nowMs)
        return when {
            days <= 0 -> "Today"
            days == 1 -> "Yesterday"
            days <= 7 -> "Previous 7 days"
            days <= 30 -> "Previous 30 days"
            d.getFullYear() == now.getFullYear() -> longMonths[d.getMonth()]
            else -> d.getFullYear().toString()
        }
    }

    /** Compact age for list rows: "now", "5m", "3h", "2d", "3w", then "Mar 4" / "Mar 4, 2024". */
    fun age(
        epochSeconds: Long,
        nowMs: Double = Date.now(),
    ): String {
        val s = (nowMs / 1000 - epochSeconds).toLong()
        return when {
            s < 60 -> "now"
            s < 3600 -> "${s / 60}m"
            s < 86_400 -> "${s / 3600}h"
            s < 7 * 86_400 -> "${s / 86_400}d"
            s < 30 * 86_400 -> "${s / (7 * 86_400)}w"
            else -> shortDate(epochSeconds, nowMs)
        }
    }

    /** "Mar 4" this year, "Mar 4, 2024" otherwise. */
    fun shortDate(
        epochSeconds: Long,
        nowMs: Double = Date.now(),
    ): String {
        val d = Date(epochSeconds * 1000.0)
        val base = "${months[d.getMonth()]} ${d.getDate()}"
        return if (d.getFullYear() == Date(nowMs).getFullYear()) base else "$base, ${d.getFullYear()}"
    }

    /** "14:05" (24-hour, local time). */
    fun time(epochSeconds: Long): String {
        val d = Date(epochSeconds * 1000.0)
        return "${d.getHours().toString().padStart(2, '0')}:${d.getMinutes().toString().padStart(2, '0')}"
    }

    /** "Today 14:05", "Yesterday 09:30", "Mar 4 14:05". */
    fun dateTime(
        epochSeconds: Long,
        nowMs: Double = Date.now(),
    ): String =
        when (daysAgo(epochSeconds, nowMs)) {
            0 -> "Today ${time(epochSeconds)}"
            1 -> "Yesterday ${time(epochSeconds)}"
            else -> "${shortDate(epochSeconds, nowMs)} ${time(epochSeconds)}"
        }

    /** Byte sizes: "512 B", "1.5 KB", "20 MB", "1.2 GB" (1024-based, one decimal under 10). */
    fun bytes(size: Long): String {
        if (size < 1024) return "$size B"
        val units = listOf("KB", "MB", "GB", "TB")
        var v = size / 1024.0
        var i = 0
        while (v >= 1024 && i < units.lastIndex) {
            v /= 1024
            i++
        }
        val text = if (v < 10) (round(v * 10) / 10).toString() else round(v).toLong().toString()
        return "${text.removeSuffix(".0")} ${units[i]}"
    }

    /** Compact counts: 950 → "950", 1200 → "1.2k", 3400000 → "3.4M". */
    fun count(n: Long): String {
        val a = abs(n)
        return when {
            a < 1000 -> n.toString()
            a < 1_000_000 -> "${(round(n / 100.0) / 10).toString().removeSuffix(".0")}k"
            else -> "${(round(n / 100_000.0) / 10).toString().removeSuffix(".0")}M"
        }
    }

    /**
     * A cost in micro-units of [currency] (features/context-usage.md): "$0.042", "$1.24", "EUR 0.0031". Amounts under
     * a cent keep four decimals, under one unit three, else two. USD is written with "$"; other codes go in front.
     */
    fun cost(
        micros: Long,
        currency: String?,
    ): String {
        val v = micros / 1_000_000.0
        val digits =
            when {
                v != 0.0 && abs(v) < 0.01 -> 4
                abs(v) < 1 -> 3
                else -> 2
            }
        val f = 10.0.pow(digits)
        val r = round(abs(v) * f) / f
        val whole = r.toLong()
        val frac = round((r - whole) * f).toLong().toString().padStart(digits, '0')
        val text = "${if (v < 0) "-" else ""}$whole.$frac"
        return when (currency) {
            null, "", "USD" -> "$$text"
            else -> "$currency $text"
        }
    }

    /** Initials for avatars: "Ada Lovelace" → "AL", "excal" → "EX". */
    fun initials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            parts.isEmpty() -> "?"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> (parts[0].take(1) + parts.last().take(1)).uppercase()
        }
    }
}
