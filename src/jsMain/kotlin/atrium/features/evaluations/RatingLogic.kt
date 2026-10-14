package atrium.features.evaluations

import atrium.core.i18n.t
import atrium.core.server.EvaluationLeaderboardEntry
import atrium.core.server.Message
import atrium.core.server.MessageRole
import atrium.core.server.MessageStatus
import atrium.core.server.Rating
import atrium.core.server.RatingReason
import atrium.core.server.RatingUpsert
import kotlin.js.Date
import kotlin.math.sqrt

/** The rules of features/evaluations.md that the screens check before sending (the server checks them again). */
object RatingLogic {
    const val MAX_TAGS = 10
    const val MAX_TAG_LENGTH = 50
    const val MAX_COMMENT = 2000

    /** Reasons that go with a thumbs up (rule 3). */
    val positive: List<RatingReason> =
        listOf(
            RatingReason.Accurate,
            RatingReason.Helpful,
            RatingReason.WellWritten,
            RatingReason.FollowedInstructions,
            RatingReason.Creative,
            RatingReason.GoodSources,
        )

    /** Reasons that go with a thumbs down (rule 3). */
    val negative: List<RatingReason> =
        listOf(
            RatingReason.Inaccurate,
            RatingReason.Unhelpful,
            RatingReason.PoorlyWritten,
            RatingReason.IgnoredInstructions,
            RatingReason.Harmful,
            RatingReason.TooLong,
            RatingReason.TooShort,
            RatingReason.MissingSources,
        )

    /** The reasons offered for [value] (`1` or `-1`), `other` last. */
    fun reasonsFor(value: Int): List<RatingReason> = (if (value > 0) positive else negative) + RatingReason.Other

    /** Whether [reason] may go with [value]. */
    fun allowed(
        reason: RatingReason,
        value: Int,
    ): Boolean = reason == RatingReason.Other || reason in (if (value > 0) positive else negative)

    fun reasonLabel(r: RatingReason): String =
        when (r) {
            RatingReason.Accurate -> t("evaluations.reason.accurate", "Accurate")
            RatingReason.Helpful -> t("evaluations.reason.helpful", "Helpful")
            RatingReason.WellWritten -> t("evaluations.reason.well_written", "Well written")
            RatingReason.FollowedInstructions -> t("evaluations.reason.followed_instructions", "Followed instructions")
            RatingReason.Creative -> t("evaluations.reason.creative", "Creative")
            RatingReason.GoodSources -> t("evaluations.reason.good_sources", "Good sources")
            RatingReason.Inaccurate -> t("evaluations.reason.inaccurate", "Inaccurate")
            RatingReason.Unhelpful -> t("evaluations.reason.unhelpful", "Not helpful")
            RatingReason.PoorlyWritten -> t("evaluations.reason.poorly_written", "Poorly written")
            RatingReason.IgnoredInstructions -> t("evaluations.reason.ignored_instructions", "Ignored instructions")
            RatingReason.Harmful -> t("evaluations.reason.harmful", "Harmful")
            RatingReason.TooLong -> t("evaluations.reason.too_long", "Too long")
            RatingReason.TooShort -> t("evaluations.reason.too_short", "Too short")
            RatingReason.MissingSources -> t("evaluations.reason.missing_sources", "Missing sources")
            RatingReason.Other -> t("evaluations.reason.other", "Other")
            else -> r.value.replace('_', ' ')
        }

    /**
     * Rule 2: an assistant reply that is finished (completed, stopped, or failed with content). [streaming] is the
     * thread's own knowledge that the reply is still being written.
     */
    fun rateable(
        m: Message,
        streaming: Boolean = false,
    ): Boolean {
        if (streaming || m.role != MessageRole.Assistant) return false
        return when (m.status) {
            MessageStatus.Completed, MessageStatus.Cancelled -> true
            MessageStatus.Failed -> m.content.isNotBlank()
            else -> false
        }
    }

    /**
     * Tags from what the user typed (comma or newline separated): trimmed, empty ones dropped, duplicates dropped
     * case-insensitively (the first spelling stays), as the server stores them (rule 3).
     */
    fun parseTags(input: String): List<String> {
        val seen = mutableSetOf<String>()
        return input
            .split(',', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() && seen.add(it.lowercase()) }
    }

    /** What is wrong with [tags] (rule 3: at most 10, each 1–50 characters), or null. */
    fun tagsError(tags: List<String>): String? =
        when {
            tags.size > MAX_TAGS -> {
                t("evaluations.tags.too-many", "At most {n} tags.", "n" to MAX_TAGS)
            }

            tags.any { it.length > MAX_TAG_LENGTH } -> {
                t("evaluations.tags.too-long", "A tag can have at most {n} characters.", "n" to MAX_TAG_LENGTH)
            }

            else -> {
                null
            }
        }

    fun commentError(comment: String): String? =
        if (comment.length > MAX_COMMENT) {
            t("evaluations.comment.too-long", "At most {n} characters.", "n" to MAX_COMMENT)
        } else {
            null
        }

    /**
     * The whole rating to `PUT` (rule 4: a set, not a patch). Reasons that do not go with [value] are dropped (a
     * thumbs up keeps no "Too long"); a blank comment is sent as null.
     */
    fun upsert(
        value: Int,
        reasons: Collection<RatingReason> = emptyList(),
        tags: List<String> = emptyList(),
        comment: String? = null,
    ): RatingUpsert =
        RatingUpsert(
            value = value,
            reasons = reasonsFor(value).filter { it in reasons },
            tags = tags,
            comment = comment?.takeIf { it.isNotBlank() },
        )

    /** Switching an existing rating to [value]: tags and comment stay, reasons that no longer fit go. */
    fun switchTo(
        existing: Rating?,
        value: Int,
    ): RatingUpsert = upsert(value, existing?.reasons.orEmpty(), existing?.tags.orEmpty(), existing?.comment)

    /** The name to show for a model id: the catalogue's [names] first, then the name the rating recorded, then the id. */
    fun modelName(
        id: String,
        recorded: String?,
        names: (String) -> String?,
    ): String = names(id) ?: recorded ?: id
}

/** A 95 % interval of a win rate (ties count half), and how much to trust it. */
data class Confidence(
    /** Wins plus half the ties, over the comparisons (0–1). */
    val rate: Double,
    val low: Double,
    val high: Double,
    val level: Level,
) {
    enum class Level { Low, Medium, High }
}

object LeaderboardLogic {
    private const val Z = 1.96

    /**
     * The Wilson score interval of the entry's win rate, or null without comparisons. The leaderboard's Elo is a point
     * value; this says how sure it is: few comparisons give a wide interval. Level: wide (> 40 points) or fewer than
     * 10 comparisons is Low, wider than 20 points Medium, else High.
     */
    fun confidence(e: EvaluationLeaderboardEntry): Confidence? = confidence(e.wins + e.ties * 0.5, e.comparisons)

    fun confidence(
        score: Double,
        n: Int,
    ): Confidence? {
        if (n <= 0) return null
        val p = score / n
        val z2 = Z * Z
        val denom = 1 + z2 / n
        val centre = (p + z2 / (2.0 * n)) / denom
        val half = Z * sqrt(p * (1 - p) / n + z2 / (4.0 * n * n)) / denom
        val low = (centre - half).coerceIn(0.0, 1.0)
        val high = (centre + half).coerceIn(0.0, 1.0)
        val width = high - low
        val level =
            when {
                n < 10 || width > 0.4 -> Confidence.Level.Low
                width > 0.2 -> Confidence.Level.Medium
                else -> Confidence.Level.High
            }
        return Confidence(p, low, high, level)
    }

    /** "62 %" */
    fun percent(x: Double): String = "${kotlin.math.round(x * 100).toInt()}%"

    fun levelLabel(l: Confidence.Level): String =
        when (l) {
            Confidence.Level.Low -> t("evaluations.confidence.low", "low confidence")
            Confidence.Level.Medium -> t("evaluations.confidence.medium", "medium confidence")
            Confidence.Level.High -> t("evaluations.confidence.high", "high confidence")
        }
}

/** The time range filter of the admin views (`from` inclusive, `to` exclusive, as the API takes them). */
data class Range(
    val preset: Preset = Preset.All,
    /** `YYYY-MM-DD` (local day) for [Preset.Custom]. */
    val fromDay: String = "",
    val toDay: String = "",
) {
    enum class Preset(
        val id: String,
    ) {
        All("all"),
        Week("7d"),
        Month("30d"),
        Custom("custom"),
        ;

        companion object {
            fun of(id: String?): Preset = entries.firstOrNull { it.id == id } ?: All
        }
    }

    /** `from` as an RFC 3339 instant, or null. */
    fun from(nowMs: Double = Date.now()): String? =
        when (preset) {
            Preset.All -> null
            Preset.Week -> Date(nowMs - 7 * DAY_MS).toISOString()
            Preset.Month -> Date(nowMs - 30 * DAY_MS).toISOString()
            Preset.Custom -> dayStart(fromDay)?.let { Date(it).toISOString() }
        }

    /** `to` as an RFC 3339 instant (the start of the day after [toDay]), or null. */
    fun to(): String? = if (preset == Preset.Custom) dayStart(toDay)?.let { Date(it + DAY_MS).toISOString() } else null

    /** What is wrong with a custom range, or null. */
    fun error(): String? {
        if (preset != Preset.Custom) return null
        val start = dayStart(fromDay)
        val end = dayStart(toDay)
        if ((fromDay.isNotEmpty() && start == null) || (toDay.isNotEmpty() && end == null)) {
            return t("evaluations.range.bad", "Use a date like 2026-10-14.")
        }
        if (start != null && end != null && end < start) return t("evaluations.range.order", "The end is before the start.")
        return null
    }

    companion object {
        const val DAY_MS = 86_400_000.0

        /** Local midnight of `YYYY-MM-DD` in epoch ms, or null. */
        fun dayStart(day: String): Double? {
            val m = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").find(day.trim()) ?: return null
            val (y, mo, d) = m.destructured
            val date = Date(y.toInt(), mo.toInt() - 1, d.toInt())
            if (date.getFullYear() != y.toInt() || date.getMonth() != mo.toInt() - 1 || date.getDate() != d.toInt()) return null
            return date.getTime()
        }
    }
}

/** One tag of the per-tag view: how its ratings went, overall and per model. */
data class TagSummary(
    val tag: String,
    val up: Int,
    val down: Int,
    /** By actual model id: (name, up, down), most ratings first. */
    val models: List<TagModel>,
) {
    val total: Int get() = up + down
}

data class TagModel(
    val id: String,
    val name: String?,
    val up: Int,
    val down: Int,
)

object TagLogic {
    /**
     * Ratings grouped by tag (case-insensitive; the most common spelling is shown), most used first, then by name.
     * Each rating counts once per tag, for its actual model.
     */
    fun summarise(ratings: List<Rating>): List<TagSummary> {
        data class Acc(
            val spellings: MutableMap<String, Int> = mutableMapOf(),
            val models: MutableMap<String, IntArray> = linkedMapOf(),
            val names: MutableMap<String, String?> = mutableMapOf(),
        )
        val byTag = linkedMapOf<String, Acc>()
        for (r in ratings) {
            for (tag in r.tags.distinctBy { it.lowercase() }) {
                val acc = byTag.getOrPut(tag.lowercase()) { Acc() }
                acc.spellings[tag] = (acc.spellings[tag] ?: 0) + 1
                val counts = acc.models.getOrPut(r.actualModel.id) { IntArray(2) }
                if (r.value > 0) counts[0]++ else counts[1]++
                if (acc.names[r.actualModel.id] == null) acc.names[r.actualModel.id] = r.actualModel.name
            }
        }
        return byTag.values
            .map { acc ->
                val models =
                    acc.models
                        .map { (id, c) -> TagModel(id, acc.names[id], c[0], c[1]) }
                        .sortedWith(compareByDescending<TagModel> { it.up + it.down }.thenBy { it.id })
                TagSummary(
                    tag =
                        acc.spellings.entries
                            .sortedWith(
                                compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key },
                            ).first()
                            .key,
                    up = models.sumOf { it.up },
                    down = models.sumOf { it.down },
                    models = models,
                )
            }.sortedWith(compareByDescending<TagSummary> { it.total }.thenBy { it.tag.lowercase() })
    }
}
