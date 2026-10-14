package atrium.features.evaluations

import atrium.core.realtime.RatingChangedData
import atrium.core.server.EvaluationLeaderboard
import atrium.core.server.Message
import atrium.core.server.MessageArena
import atrium.core.server.MessageRating
import atrium.core.server.MessageRole
import atrium.core.server.MessageStatus
import atrium.core.server.Rating
import atrium.core.server.RatingDetail
import atrium.core.server.RatingModelRef
import atrium.core.server.RatingReason
import atrium.core.server.RatingUpsert
import atrium.core.server.ServerJson
import atrium.core.server.ServerJsonOut
import kotlin.js.Date
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val message: Message get() = ServerJson.decodeFromString(Message.serializer(), EvaluationsRecorded.message)
private val rating: Rating get() = ServerJson.decodeFromString(Rating.serializer(), EvaluationsRecorded.rating)

private fun near(
    expected: Double,
    actual: Double,
    what: String,
) = assertTrue(abs(expected - actual) < 0.001, "$what: expected $expected, got $actual")

/** Real answers decode into the models the feature reads. */
class EvaluationsModelsTest {
    @Test
    fun arenaReplyBeforeRating() {
        val m = message
        assertEquals("blind", m.model)
        assertEquals(MessageArena("blind", revealed = false, actualModelId = null), m.arena)
        assertNull(m.rating)
        assertNull(Ratings.revealedModel(emptyMap(), m), "nothing to reveal before the rating")
    }

    @Test
    fun ratingOfAnArenaReply() {
        val r = rating
        assertEquals(-1, r.value)
        assertEquals(listOf(RatingReason.TooShort, RatingReason.Other), r.reasons)
        assertEquals(listOf("Maths", "dates"), r.tags)
        assertEquals("Explain more.", r.comment)
        assertTrue(r.arena)
        assertEquals("blind", r.modelId)
        assertEquals("mock-reasoner", r.actualModel.id)
        assertTrue(r.comparisons.isEmpty())
    }

    @Test
    fun adminDetailWithSnapshot() {
        val d = ServerJson.decodeFromString(RatingDetail.serializer(), EvaluationsRecorded.detail)
        assertEquals("What is 2+2?", d.snapshot?.question)
        assertEquals("Four.", d.snapshot?.reply)
        assertEquals(emptyList(), d.snapshot?.questionFiles)
        assertEquals("Eve", d.user?.name)
    }

    @Test
    fun leaderboard() {
        val b = ServerJson.decodeFromString(EvaluationLeaderboard.serializer(), EvaluationsRecorded.leaderboard)
        assertEquals(1000, b.initialRating)
        assertEquals(32, b.kFactor)
        assertEquals(listOf("mock", "mock-reasoner"), b.items.map { it.model.id })
        assertEquals(listOf(1, 1), b.items.map { it.rank })
        assertNull(LeaderboardLogic.confidence(b.items[0]), "no comparisons, no interval")
    }

    @Test
    fun upsertBodyLeavesNothingOut() {
        // Rule 4: PUT sets the whole rating, so the body names reasons, tags and comment even when empty.
        val body = ServerJsonOut.encodeToString(RatingUpsert.serializer(), RatingLogic.upsert(1))
        assertEquals("""{"value":1,"reasons":[],"tags":[]}""", body)
    }
}

class RatingLogicTest {
    @Test
    fun reasonsGoWithTheirValue() {
        assertEquals(RatingLogic.positive + RatingReason.Other, RatingLogic.reasonsFor(1))
        assertEquals(RatingLogic.negative + RatingReason.Other, RatingLogic.reasonsFor(-1))
        assertTrue(RatingLogic.allowed(RatingReason.TooLong, -1))
        assertFalse(RatingLogic.allowed(RatingReason.TooLong, 1), "EVAL-4: too_long only with a thumbs down")
        assertTrue(RatingLogic.allowed(RatingReason.Other, 1))
        assertTrue(RatingLogic.allowed(RatingReason.Other, -1))
        assertEquals(15, (RatingLogic.positive + RatingLogic.negative + RatingReason.Other).toSet().size)
        assertEquals(RatingReason.entries.toSet(), (RatingLogic.positive + RatingLogic.negative + RatingReason.Other).toSet())
        assertEquals("Too long", RatingLogic.reasonLabel(RatingReason.TooLong))
        assertEquals("made up", RatingLogic.reasonLabel(RatingReason("made_up")))
    }

    @Test
    fun upsertDropsReasonsThatDoNotFitAndBlankComments() {
        val u = RatingLogic.upsert(1, setOf(RatingReason.Accurate, RatingReason.TooLong, RatingReason.Other), listOf("a"), "  ")
        assertEquals(listOf(RatingReason.Accurate, RatingReason.Other), u.reasons)
        assertEquals(listOf("a"), u.tags)
        assertNull(u.comment)
        assertEquals("kept as typed ", RatingLogic.upsert(-1, comment = "kept as typed ").comment)
    }

    @Test
    fun switchingKeepsTagsAndComment() {
        val r = rating
        val up = RatingLogic.switchTo(r, 1)
        assertEquals(1, up.value)
        assertEquals(listOf(RatingReason.Other), up.reasons, "too_short goes, other stays")
        assertEquals(listOf("Maths", "dates"), up.tags)
        assertEquals("Explain more.", up.comment)
        assertEquals(RatingUpsert(-1, emptyList(), emptyList(), null), RatingLogic.switchTo(null, -1))
    }

    @Test
    fun tagsAreTrimmedAndDeduplicated() {
        assertEquals(listOf("Maths", "dates"), RatingLogic.parseTags(" Maths, dates ,maths,, \nDATES"))
        assertEquals(emptyList(), RatingLogic.parseTags(" , "))
        assertNull(RatingLogic.tagsError((1..10).map { "t$it" }))
        assertNotNull(RatingLogic.tagsError((1..11).map { "t$it" }), "EVAL-5: 11 tags")
        assertNull(RatingLogic.tagsError(listOf("x".repeat(50))))
        assertNotNull(RatingLogic.tagsError(listOf("x".repeat(51))))
        assertNull(RatingLogic.commentError("x".repeat(2000)))
        assertNotNull(RatingLogic.commentError("x".repeat(2001)), "EVAL-5: a 2001-character comment")
    }

    @Test
    fun onlyFinishedRepliesAreRateable() {
        val m = message
        assertTrue(RatingLogic.rateable(m))
        assertFalse(RatingLogic.rateable(m, streaming = true))
        assertTrue(RatingLogic.rateable(m.copy(status = MessageStatus.Cancelled)))
        assertFalse(RatingLogic.rateable(m.copy(status = MessageStatus.Streaming)))
        assertFalse(RatingLogic.rateable(m.copy(status = MessageStatus.Pending)))
        assertTrue(RatingLogic.rateable(m.copy(status = MessageStatus.Failed)), "failed with content")
        assertFalse(RatingLogic.rateable(m.copy(status = MessageStatus.Failed, content = " ")), "failed without content")
        assertFalse(RatingLogic.rateable(m.copy(role = MessageRole.User)), "EVAL-3: a user message")
    }

    @Test
    fun modelNames() {
        assertEquals("Mock", RatingLogic.modelName("mock", "old") { if (it == "mock") "Mock" else null })
        assertEquals("old", RatingLogic.modelName("gone", "old") { null })
        assertEquals("gone", RatingLogic.modelName("gone", null) { null })
    }
}

class RatingsStoreTest {
    @Test
    fun localValueWinsOverTheMessage() {
        val m = message.copy(rating = MessageRating(1))
        assertEquals(1, Ratings.valueOf(emptyMap(), m))
        assertEquals(-1, Ratings.valueOf(mapOf(m.id to LocalRating(-1, null)), m))
        assertNull(Ratings.valueOf(mapOf(m.id to LocalRating(null, null)), m), "removed here")
    }

    @Test
    fun revealFromTheRatingOrTheMessage() {
        val m = message
        val r = rating.copy(messageId = m.id)
        assertEquals("mock-reasoner" to "mock-reasoner", Ratings.revealedModel(mapOf(m.id to LocalRating(-1, r)), m))
        val revealed = m.copy(arena = MessageArena("blind", revealed = true, actualModelId = "mock-reasoner"))
        assertEquals("mock-reasoner" to null, Ratings.revealedModel(emptyMap(), revealed))
        assertNull(Ratings.revealedModel(emptyMap(), m.copy(arena = null)), "not an arena reply")
        assertNull(Ratings.revealedModel(mapOf(m.id to LocalRating(1, r)), m.copy(arena = null)))
    }

    @Test
    fun ratingChangedEvents() {
        val r = rating
        val id = r.messageId!!
        val chat = r.chatId!!
        val known = mapOf(id to LocalRating(-1, r))
        // EVAL-25: the same rating, same value: keep what we know.
        assertEquals(LocalRating(-1, r), Ratings.applyEvent(known, RatingChangedData(r.id, chat, id, -1))[id])
        // changed elsewhere: the value, and the details must be fetched again
        assertEquals(LocalRating(1, null), Ratings.applyEvent(known, RatingChangedData(r.id, chat, id, 1))[id])
        // removed (also by an admin): the arena reply stays revealed, so the old rating is kept for its model
        assertEquals(LocalRating(null, r), Ratings.applyEvent(known, RatingChangedData(r.id, chat, id, null))[id])
        // a new rating after a removal
        assertEquals(LocalRating(1, null), Ratings.applyEvent(known, RatingChangedData("other", chat, id, 1))[id])
        assertEquals(LocalRating(1, null), Ratings.applyEvent(emptyMap(), RatingChangedData("x", "c", "m", 1))["m"])
        assertEquals(known, Ratings.applyEvent(known, RatingChangedData()), "an event without a message is ignored")
    }
}

class LeaderboardLogicTest {
    @Test
    fun wilsonInterval() {
        assertNull(LeaderboardLogic.confidence(0.0, 0))
        val one = LeaderboardLogic.confidence(1.0, 1)!!
        near(1.0, one.rate, "rate")
        near(0.2065, one.low, "low of 1/1")
        near(1.0, one.high, "high of 1/1")
        assertEquals(Confidence.Level.Low, one.level)
        val half = LeaderboardLogic.confidence(50.0, 100)!!
        near(0.5, half.rate, "rate")
        near(0.4038, half.low, "low of 50/100")
        near(0.5962, half.high, "high of 50/100")
        assertEquals(Confidence.Level.High, half.level, "19 points wide")
        val some = LeaderboardLogic.confidence(20.0, 40)!!
        near(0.3520, some.low, "low of 20/40")
        near(0.6480, some.high, "high of 20/40")
        assertEquals(Confidence.Level.Medium, some.level)
        val many = LeaderboardLogic.confidence(700.0, 1000)!!
        assertEquals(Confidence.Level.High, many.level)
        assertTrue(many.low < 0.7 && 0.7 < many.high)
    }

    @Test
    fun tiesCountHalf() {
        val b = ServerJson.decodeFromString(EvaluationLeaderboard.serializer(), EvaluationsRecorded.leaderboard)
        val e = b.items[0].copy(comparisons = 4, wins = 1, losses = 1, ties = 2)
        near(0.5, LeaderboardLogic.confidence(e)!!.rate, "1 win + 2 ties of 4")
        assertEquals("50%", LeaderboardLogic.percent(0.5))
        assertEquals("21%", LeaderboardLogic.percent(0.2065))
    }
}

class RangeTest {
    private val now = Date(2026, 9, 14, 12, 0, 0).getTime()

    @Test
    fun presets() {
        assertNull(Range().from(now))
        assertNull(Range().to())
        assertEquals(Date(now - 7 * Range.DAY_MS).toISOString(), Range(Range.Preset.Week).from(now))
        assertEquals(Date(now - 30 * Range.DAY_MS).toISOString(), Range(Range.Preset.Month).from(now))
        assertEquals(Range.Preset.Week, Range.Preset.of("7d"))
        assertEquals(Range.Preset.All, Range.Preset.of("nope"))
    }

    @Test
    fun customDaysAreLocalAndTheEndDayIsIncluded() {
        val r = Range(Range.Preset.Custom, "2026-10-01", "2026-10-14")
        assertEquals(Date(2026, 9, 1).toISOString(), r.from(now))
        assertEquals(Date(2026, 9, 15).toISOString(), r.to(), "to is exclusive: the start of the next day")
        assertNull(r.error())
        assertNotNull(Range(Range.Preset.Custom, "2026-10-14", "2026-10-01").error())
        assertNotNull(Range(Range.Preset.Custom, "2026-02-30", "").error())
        assertNull(Range(Range.Preset.Custom, "", "").error())
        assertNull(Range(Range.Preset.Custom, "", "").from(now))
        assertNull(Range.dayStart("14.10.2026"))
    }
}

class TagLogicTest {
    private fun r(
        id: String,
        value: Int,
        model: String,
        vararg tags: String,
    ) = rating.copy(id = id, value = value, actualModel = RatingModelRef(model, model.uppercase()), tags = tags.toList())

    @Test
    fun groupsByTagCaseInsensitively() {
        val s =
            TagLogic.summarise(
                listOf(
                    r("1", 1, "a", "Maths", "dates"),
                    r("2", -1, "a", "maths"),
                    r("3", -1, "b", "Maths"),
                    r("4", 1, "b"),
                    r("5", 1, "c", "dates", "DATES"),
                ),
            )
        assertEquals(listOf("Maths", "dates"), s.map { it.tag }, "most used first; the most common spelling")
        val maths = s[0]
        assertEquals(3, maths.total)
        assertEquals(1, maths.up)
        assertEquals(2, maths.down)
        assertEquals(listOf(TagModel("a", "A", 1, 1), TagModel("b", "B", 0, 1)), maths.models)
        val dates = s[1]
        assertEquals(2, dates.total, "a rating counts once per tag")
        assertEquals(listOf("a", "c"), dates.models.map { it.id })
        assertTrue(TagLogic.summarise(listOf(r("9", 1, "a"))).isEmpty())
    }
}

class AdminPlaceTest {
    @Test
    fun subPaths() {
        assertEquals(AdminPlace(AdminPlace.LEADERBOARD), AdminPlace.parse("/admin/evaluations"))
        assertEquals(AdminPlace(AdminPlace.LEADERBOARD), AdminPlace.parse("/admin/evaluations/leaderboard"))
        assertEquals(AdminPlace(AdminPlace.RATINGS), AdminPlace.parse("/admin/evaluations/ratings/"))
        assertEquals(AdminPlace(AdminPlace.RATINGS, "r1"), AdminPlace.parse("/admin/evaluations/ratings/r1"))
        assertEquals(AdminPlace(AdminPlace.TAGS), AdminPlace.parse("/admin/evaluations/tags"))
        assertEquals(AdminPlace(AdminPlace.LEADERBOARD), AdminPlace.parse("/admin/evaluations/whatever"))
        assertEquals("/admin/evaluations/ratings/r1", AdminPlace.href(AdminPlace.RATINGS, "r1"))
    }

    @Test
    fun filterParams() {
        val f = AdminFilters(modelId = "mock", value = "-1", arena = "true", minComparisons = "3")
        assertEquals(listOf("mock"), f.modelParam)
        assertEquals(-1, f.valueParam)
        assertEquals(true, f.arenaParam)
        assertEquals(3, f.minParam)
        assertNull(f.minError)
        assertNull(f.userParam)
        val empty = AdminFilters()
        assertNull(empty.modelParam)
        assertNull(empty.valueParam)
        assertNull(empty.arenaParam)
        assertNull(empty.minParam)
        assertNotNull(AdminFilters(minComparisons = "-1").minError)
        assertNotNull(AdminFilters(minComparisons = "1.5").minError)
    }
}
