package atrium.features.notifications

import atrium.core.server.Notification
import atrium.core.server.NotificationKind
import atrium.core.server.NotificationPage
import atrium.core.server.NotificationPreferences
import atrium.core.server.NotificationPreferencesUpdate
import atrium.core.server.ServerJson
import atrium.core.server.ServerJsonOut
import atrium.core.server.UserWebhook
import atrium.core.server.UserWebhookTestResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotificationsTest {
    private fun n(
        id: String,
        updatedAt: String,
        kind: NotificationKind = NotificationKind.Share,
        readAt: String? = null,
        count: Int = 1,
    ) = Notification(
        id = id,
        kind = kind,
        title = "t$id",
        body = "",
        link = "/c/$id",
        actor = null,
        resource = null,
        count = count,
        readAt = readAt,
        createdAt = updatedAt,
        updatedAt = updatedAt,
    )

    private val all = FeedFilter()
    private val unread = FeedFilter(unreadOnly = true)

    @Test
    fun decodesAPageWithAFoldedMentionAndUnknownFields() {
        val json =
            """{"items":[{"id":"0192a","kind":"mention","title":"Ann mentioned you in #ops","body":"ping","link":"/channels/c1?message=m3",
            "actor":{"id":"u1","name":"Ann","avatarUrl":null},"resource":{"type":"channel","id":"c1"},"count":3,"readAt":null,
            "createdAt":"2026-10-14T10:00:00.000Z","updatedAt":"2026-10-14T10:02:00.000Z","later":1},
            {"id":"0192b","kind":"something_new","title":"New","body":"","link":null,"actor":null,"resource":null,"count":1,
            "readAt":"2026-10-14T09:00:00.000Z","createdAt":"2026-10-14T08:00:00.000Z","updatedAt":"2026-10-14T08:00:00.000Z"}],
            "nextCursor":"abc","unreadCount":1}"""
        val page = ServerJson.decodeFromString(NotificationPage.serializer(), json)
        assertEquals(1, page.unreadCount)
        assertEquals("abc", page.nextCursor)
        val (mention, unknown) = page.items
        assertEquals(NotificationKind.Mention, mention.kind)
        assertEquals(3, mention.count)
        assertEquals("Ann", mention.actor?.name)
        assertEquals("channel", mention.resource?.type)
        assertEquals("something_new", unknown.kind.value)
        assertEquals("something new", kindInfo(unknown.kind).label)
        assertEquals("Mentions", kindInfo(mention.kind).label)
    }

    @Test
    fun upsertPutsNewAndFoldedNotificationsOnTop() {
        var s = FeedState(items = listOf(n("02", "2026-10-14T10:00:00Z"), n("01", "2026-10-14T09:00:00Z")), loaded = true)
        s = Feed.upsert(s, n("03", "2026-10-14T11:00:00Z"), all)
        assertEquals(listOf("03", "02", "01"), s.items.map { it.id })
        // An event folded into 01: same id, higher count, newer updatedAt: it moves up, once.
        s = Feed.upsert(s, n("01", "2026-10-14T12:00:00Z", count = 2), all)
        assertEquals(listOf("01", "03", "02"), s.items.map { it.id })
        assertEquals(2, s.items.first().count)
        // Same updatedAt: the larger id first (NOTIF-4 order).
        s = Feed.upsert(s, n("04", "2026-10-14T12:00:00Z"), all)
        assertEquals(listOf("04", "01", "03", "02"), s.items.map { it.id })
    }

    @Test
    fun upsertRespectsTheFilterAndUnloadedPages() {
        val s = FeedState(items = listOf(n("02", "2026-10-14T10:00:00Z")), loaded = true)
        val mentionsOnly = FeedFilter(kinds = setOf(NotificationKind.Mention))
        assertEquals(listOf("02"), Feed.upsert(s, n("03", "2026-10-14T11:00:00Z"), mentionsOnly).items.map { it.id })
        // Older than the last loaded item while more pages remain: it comes with those pages.
        val paged = s.copy(nextCursor = "c")
        assertEquals(listOf("02"), Feed.upsert(paged, n("01", "2026-10-14T09:00:00Z"), all).items.map { it.id })
        assertEquals(listOf("02", "01"), Feed.upsert(s, n("01", "2026-10-14T09:00:00Z"), all).items.map { it.id })
    }

    @Test
    fun readAndUnreadChangesFollowTheFilter() {
        val s = FeedState(items = listOf(n("02", "2026-10-14T10:00:00Z"), n("01", "2026-10-14T09:00:00Z")), loaded = true)
        val read = Feed.changed(s, "02", "2026-10-14T13:00:00Z", all)
        assertEquals("2026-10-14T13:00:00Z", read.items.first().readAt)
        assertEquals(listOf("01"), Feed.changed(s, "02", "2026-10-14T13:00:00Z", unread).items.map { it.id })
        assertNull(
            Feed
                .changed(read, "02", null, all)
                .items
                .first()
                .readAt,
        )
        assertEquals(listOf("01"), Feed.deleted(s, "02").items.map { it.id })
    }

    @Test
    fun readAllMarksOnlyWhatWasThereBefore() {
        val s =
            FeedState(
                items = listOf(n("03", "2026-10-14T12:00:01Z"), n("02", "2026-10-14T12:00:00Z"), n("01", "2026-10-14T09:00:00Z")),
                loaded = true,
            )
        val r = Feed.readAll(s, "2026-10-14T12:00:00.500Z", "2026-10-14T12:00:00.500Z", all)
        assertEquals(listOf(null, "2026-10-14T12:00:00.500Z", "2026-10-14T12:00:00.500Z"), r.items.map { it.readAt })
        assertEquals(listOf("03"), Feed.readAll(s, "x", "2026-10-14T12:00:00.500Z", unread).items.map { it.id })
        assertTrue(Feed.readAll(s, "2026-10-14T13:00:00Z", null, all).items.all { it.readAt != null })
    }

    @Test
    fun clearedRemovesReadOnesOrAll() {
        val s = FeedState(items = listOf(n("02", "2026-10-14T10:00:00Z", readAt = "2026-10-14T11:00:00Z"), n("01", "2026-10-14T09:00:00Z")))
        assertEquals(listOf("01"), Feed.cleared(s, "read").items.map { it.id })
        assertTrue(Feed.cleared(s, "all").items.isEmpty())
    }

    @Test
    fun unreadCountMovesOnlyForNewNotifications() {
        assertEquals(1, Feed.unreadDelta(n("01", "2026-10-14T09:00:00Z")))
        assertEquals(0, Feed.unreadDelta(n("01", "2026-10-14T09:00:00Z", count = 3)))
        assertEquals(0, Feed.unreadDelta(n("01", "2026-10-14T09:00:00Z", readAt = "2026-10-14T09:00:00Z")))
        assertNull(badgeText(0))
        assertEquals("7", badgeText(7))
        assertEquals("99+", badgeText(100))
        assertEquals("999+", unreadText(1000))
        assertEquals("12", unreadText(12))
    }

    @Test
    fun preferencePatchChangesOneSwitch() {
        val patch = preferencePatch(NotificationKind.Mention, webhook = false)
        assertNotNull(patch)
        assertEquals("""{"mention":{"webhook":false}}""", ServerJsonOut.encodeToString(NotificationPreferencesUpdate.serializer(), patch))
        val inApp = preferencePatch(NotificationKind.ReplyCompleted, inApp = false)!!
        assertEquals("""{"replyCompleted":{"inApp":false}}""", ServerJsonOut.encodeToString(NotificationPreferencesUpdate.serializer(), inApp))
        assertNull(preferencePatch(NotificationKind("later")))
    }

    @Test
    fun defaultsDecodeAndChangeLocally() {
        val json =
            """{"replyCompleted":{"inApp":true,"webhook":true},"mention":{"inApp":true,"webhook":true},"channelReply":{"inApp":true,"webhook":false},
            "share":{"inApp":true,"webhook":false},"calendarReminder":{"inApp":true,"webhook":true},"automationCompleted":{"inApp":true,"webhook":true},
            "automationFailed":{"inApp":true,"webhook":true},"webhookDisabled":{"inApp":true,"webhook":false},"system":{"inApp":true,"webhook":false},"updatedAt":null}"""
        val p = ServerJson.decodeFromString(NotificationPreferences.serializer(), json)
        assertTrue(KINDS.all { p.of(it.kind)?.inApp == true })
        assertFalse(p.of(NotificationKind.Share)!!.webhook)
        val q = p.with(NotificationKind.Mention, webhook = false)
        assertFalse(q.mention.webhook)
        assertTrue(q.mention.inApp)
        assertEquals(p.share, q.share)
        assertTrue(KINDS.first { it.kind == NotificationKind.WebhookDisabled }.noWebhook)
        assertTrue(KINDS.first { it.kind == NotificationKind.System }.adminOnly)
    }

    @Test
    fun webhookUrlsAreCheckedBeforeSaving() {
        assertNull(webhookUrlProblem("https://hooks.example.com/atrium?x=1"))
        assertNull(webhookUrlProblem("http://[2001:4860::1]/hook"))
        assertNotNull(webhookUrlProblem(""))
        assertNotNull(webhookUrlProblem("ftp://example.com/"))
        assertNotNull(webhookUrlProblem("https://user:pw@example.com/"))
        assertNotNull(webhookUrlProblem("https://example.com/#frag"))
        assertNotNull(webhookUrlProblem("https:///path"))
        assertNotNull(webhookUrlProblem("https://example.com/" + "a".repeat(2048)))
        assertTrue(webhookFieldText("address_not_allowed", "x").contains("public addresses"))
        assertEquals("Bad", webhookFieldText("format", "Bad"))
    }

    @Test
    fun webhookStatusAndTestResultInWords() {
        val json =
            """{"url":"https://hooks.example.com/a","enabled":false,"secret":null,"disabledReason":"failures","consecutiveFailures":5,
            "lastAttemptAt":"2026-10-14T10:00:00Z","lastSuccessAt":null,"lastStatusCode":500,"lastError":"status 500",
            "createdAt":"2026-10-14T09:00:00Z","updatedAt":"2026-10-14T10:00:00Z"}"""
        val w = ServerJson.decodeFromString(UserWebhook.serializer(), json)
        assertTrue(disabledText(w)!!.contains("5 failed deliveries"))
        assertTrue(disabledText(w.copy(disabledReason = "gone"))!!.contains("410"))
        assertNull(disabledText(w.copy(disabledReason = null)))
        assertEquals(
            "Delivered: the receiver answered 204 in 120 ms.",
            testResultText(UserWebhookTestResult(delivered = true, statusCode = 204, durationMs = 120, error = null)),
        )
        assertEquals(
            "Not delivered (status 500, status 500) after 30 ms.",
            testResultText(UserWebhookTestResult(delivered = false, statusCode = 500, durationMs = 30, error = "status 500")),
        )
        assertEquals(
            "Not delivered (timeout) after 10000 ms.",
            testResultText(UserWebhookTestResult(delivered = false, statusCode = null, durationMs = 10000, error = "timeout")),
        )
    }
}
