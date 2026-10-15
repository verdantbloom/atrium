package atrium.features.share

import atrium.core.server.ApiProblem
import atrium.core.server.DirectoryEntry
import atrium.core.server.FieldError
import atrium.core.server.FileAttachment
import atrium.core.server.ServerJson
import atrium.core.server.ShareLink
import atrium.core.server.ShareLinkAudience
import atrium.core.server.SharedChat
import atrium.core.server.SharedChatFile
import kotlin.js.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShareTest {
    private val linkJson =
        """{"id":"l1","token":"AbCdEfGhIjKlMnOpQrStUv","url":"http://127.0.0.1:22430/s/AbCdEfGhIjKlMnOpQrStUv",
        "chatId":"c1","owner":{"id":"u1","name":"Ann","avatarUrl":null},"title":"Q3 budget","audience":"public",
        "effectiveAudience":"signed_in","grants":[
          {"principalType":"user","principalId":"u2","principal":{"id":"u2","name":"Bob","avatarUrl":null}},
          {"principalType":"group","principalId":"g1","principal":{"id":"g1","name":"Finance","memberCount":3}}],
        "snapshotAt":"2026-10-13T14:05:09.120Z","messageCount":2,"models":["Mock"],"expiresAt":null,"expired":false,
        "createdAt":"2026-10-13T14:05:09.120Z","updatedAt":"2026-10-13T14:05:09.120Z","somethingNew":true}"""

    @Test
    fun theAddressIsKeptOnlyForTheSameLink() {
        val created = ServerJson.decodeFromString(ShareLink.serializer(), linkJson)
        // Reads, updates and refreshes carry no token or address (sharing.md Rule 2).
        val read = created.copy(token = null, url = null)
        assertEquals(created.url, ShareLogic.urlAfter(created, null, null))
        assertEquals(created.url, ShareLogic.urlAfter(read, "l1", created.url))
        assertNull(ShareLogic.urlAfter(read, null, null))
        assertNull(ShareLogic.urlAfter(read.copy(id = "l2"), "l1", created.url))
        assertNull(ShareLogic.urlAfter(null, "l1", created.url))
        // A new address replaces the old one.
        val renewed = created.copy(token = null, url = "http://127.0.0.1:22430/s/ZyXwVuTsRqPoNmLkJiHgFe")
        assertEquals(renewed.url, ShareLogic.urlAfter(renewed, "l1", created.url))
    }

    @Test
    fun decodesALinkAndItsGrants() {
        val link = ServerJson.decodeFromString(ShareLink.serializer(), linkJson)
        assertEquals(Audience.Public, Audience.of(link.audience))
        assertEquals(Audience.SignedIn, Audience.of(link.effectiveAudience))
        val grants = link.grants.map { ShareLogic.principalOf(it) }
        assertEquals(listOf("Bob", "Finance"), grants.map { it.name })
        assertFalse(grants[0].isGroup)
        assertTrue(grants[1].isGroup)
        assertEquals("3 members", grants[1].sub)
        assertEquals("group", grants[1].input.principalType)
        assertEquals(Audience.People, Audience.of(ShareLinkAudience("someday")))
    }

    @Test
    fun audiencesNeedTheirPermission() {
        val keys = setOf("sharing.chats_signed_in")
        assertTrue(ShareLogic.allowed(Audience.People) { it in keys })
        assertTrue(ShareLogic.allowed(Audience.SignedIn) { it in keys })
        assertFalse(ShareLogic.allowed(Audience.Public) { it in keys })
    }

    @Test
    fun grantsAreAddedOnceAndRemoved() {
        val bob = Principal("user", "u2", "Bob")
        val fin = Principal("group", "g1", "Finance")
        val list = ShareLogic.withGrant(ShareLogic.withGrant(listOf(bob), bob), fin)
        assertEquals(listOf(bob, fin), list)
        assertEquals(listOf(fin), ShareLogic.withoutGrant(list, bob))
        // A user and a group with the same id are different principals.
        assertEquals(3, ShareLogic.withGrant(list, Principal("group", "u2", "Odd")).size)
    }

    @Test
    fun directoryEntries() {
        val u = ShareLogic.principalOf(DirectoryEntry(kind = "user", id = "u2", name = "Bob", avatarUrl = null, email = "bob@x", memberCount = null))
        assertEquals(Principal("user", "u2", "Bob", "bob@x"), u)
        val g = ShareLogic.principalOf(DirectoryEntry(kind = "group", id = "g1", name = "Ops", avatarUrl = null, email = null, memberCount = 1))
        assertEquals("1 member", g.sub)
        assertTrue(g.isGroup)
    }

    private fun problem(
        status: Int,
        code: String,
        errors: List<FieldError> = emptyList(),
    ) = ApiProblem(
        status = status,
        code = code,
        title = "t",
        detail = "server says no",
        errors = errors,
    )

    @Test
    fun openingProblemsFollowRule7() {
        assertEquals(ShareLogic.Problem.NotFound, ShareLogic.problemOf(problem(404, "not_found")))
        assertEquals(ShareLogic.Problem.Expired, ShareLogic.problemOf(problem(410, "sharing.link_expired")))
        assertEquals(ShareLogic.Problem.SignInNeeded, ShareLogic.problemOf(problem(401, "unauthenticated")))
        assertEquals(ShareLogic.Problem.NoAccess, ShareLogic.problemOf(problem(403, "sharing.not_admitted")))
        assertEquals(ShareLogic.Problem.Pending, ShareLogic.problemOf(problem(403, "account_pending")))
        assertEquals(ShareLogic.Problem.Offline, ShareLogic.problemOf(problem(0, "network_error")))
        assertEquals(ShareLogic.Problem.Failed, ShareLogic.problemOf(problem(500, "internal")))
    }

    @Test
    fun refusedChangesInOurWords() {
        val grants = listOf(Principal("user", "u2", "Bob"), Principal("group", "g1", "Finance"))
        assertEquals(
            "Your account may not share this widely.",
            ShareLogic.changeProblem(problem(422, "validation_failed", listOf(FieldError("audience", "not_allowed", "x"))), grants),
        )
        assertEquals(
            "You can only share with groups you belong to (Finance).",
            ShareLogic.changeProblem(problem(422, "validation_failed", listOf(FieldError("grants[1]", "not_allowed", "x"))), grants),
        )
        assertEquals(
            "Bob is no longer available.",
            ShareLogic.changeProblem(problem(422, "validation_failed", listOf(FieldError("grants[0]", "not_found", "x"))), grants),
        )
        assertEquals("This chat has no messages to share yet.", ShareLogic.changeProblem(problem(409, "sharing.chat_empty"), grants))
        assertEquals("server says no", ShareLogic.changeProblem(problem(500, "internal"), grants))
    }

    @Test
    fun expiryIsCountedFromNow() {
        val now = Date(2026, 9, 12, 12, 0, 0).getTime()
        assertNull(ShareLogic.expiresAt(Expiry.Never, now))
        assertEquals(Date(now + 7 * 86_400_000.0).toISOString(), ShareLogic.expiresAt(Expiry.Week, now))
    }

    @Test
    fun titles() {
        assertEquals("Untitled chat", ShareLogic.titleOf(null))
        assertEquals("Untitled chat", ShareLogic.titleOf("  "))
        assertEquals("Trip", ShareLogic.titleOf(" Trip "))
    }

    @Test
    fun onlyFilesTheLinkMakesReadableAreShown() {
        val img = FileAttachment(fileId = "f1", name = "cat.png", mediaType = "image/png")
        val pdf = FileAttachment(fileId = "f2", name = "report.pdf", mediaType = "application/pdf")
        val files = listOf(SharedChatFile(fileId = "f1", name = "cat.png", mediaType = "image/png", sizeBytes = 10, contentUrl = "/api/v1/shared/t/files/f1/content"))
        assertEquals("/api/v1/shared/t/files/f1/content", ShareLogic.readableFile(img, files)?.contentUrl)
        assertNull(ShareLogic.readableFile(pdf, files))
        assertEquals("report.pdf", ShareLogic.attachmentName(pdf))
    }

    @Test
    fun decodesASharedChat() {
        val json =
            """{"token":"t","title":null,"owner":null,"snapshotAt":"2026-10-13T14:05:09.120Z","messageCount":2,"models":["Mock"],
            "messages":[{"id":"m1","chatId":"c1","parentId":null,"role":"user","content":"Hi","parts":[],"attachments":[],
            "model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],
            "statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,
            "createdAt":"2026-10-13T14:05:09.120Z","updatedAt":"2026-10-13T14:05:09.120Z","completedAt":null}],
            "files":[],"audience":"public","expiresAt":null,"isOwner":false,"canContinue":false}"""
        val chat = ServerJson.decodeFromString(SharedChat.serializer(), json)
        assertNull(chat.owner)
        assertFalse(chat.canContinue)
        assertEquals("Hi", chat.messages.single().content)
        assertEquals("Untitled chat", ShareLogic.titleOf(chat.title))
    }

    @Test
    fun chatIdsOfPaths() {
        assertEquals("abc", chatIdOf("/c/abc"))
        assertNull(chatIdOf("/c/"))
        assertNull(chatIdOf("/c/abc/x"))
        assertNull(chatIdOf("/notes"))
    }
}
