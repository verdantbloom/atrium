package atrium.core.session

import atrium.app.Banners
import atrium.app.toLegacyUser
import atrium.core.conversation.ConversationState
import atrium.core.conversation.isSendKey
import atrium.core.conversation.merge
import atrium.core.runs.RunReducer
import atrium.core.runs.RunView
import atrium.core.server.Banner
import atrium.core.server.BannerKind
import atrium.core.server.Me
import atrium.core.server.MessageRole
import atrium.core.server.RecordedResponses
import atrium.core.server.RunStatus
import atrium.core.server.ServerJson
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AuthTest {
    private val me = ServerJson.decodeFromString(Me.serializer(), RecordedResponses.me)

    @AfterTest
    fun reset() = Auth.set(AuthState())

    @Test
    fun canAndFeatureFollowMe() {
        Auth.set(AuthState(status = AuthStatus.SignedIn, me = me.copy(permissions = mapOf("chat.share" to true, "chat.delete" to false))))
        assertTrue(Auth.can("chat.share"))
        assertFalse(Auth.can("chat.delete"))
        assertFalse(Auth.can("no.such.key"))
        assertTrue(Auth.isAdmin)
        val withFeatures = me.copy(features = mapOf("notes" to true, "channels" to false))
        Auth.set(AuthState(status = AuthStatus.SignedIn, me = withFeatures))
        assertTrue(Auth.feature("notes"))
        assertFalse(Auth.feature("channels"))
    }

    @Test
    fun expireEndsOnlyASignedInSession() {
        Auth.expire("gone")
        assertEquals(AuthStatus.Unknown, Auth.value.status, "nothing to end")
        Auth.set(AuthState(status = AuthStatus.SignedIn, me = me))
        Auth.expire("Your session has ended.")
        assertEquals(AuthStatus.SignedOut, Auth.value.status)
        assertEquals("Your session has ended.", Auth.value.notice)
        assertEquals(null, Auth.me)
        Auth.clearNotice()
        assertEquals(null, Auth.value.notice)
    }

    @Test
    fun legacyUserRecord() {
        val legacy = me.copy(permissions = mapOf("chat.share" to true, "workspace.models" to false)).toLegacyUser()
        assertEquals(me.id, legacy.id)
        assertTrue(legacy.isAdmin)
        assertEquals("admin", legacy.role)
        assertTrue(legacy.can("chat", "share"))
    }
}

class ConversationMergeTest {
    private fun view(): RunView {
        val created = RunReducer.placeholder("r1", "c1", "u1", "mock").copy(content = "Hi", status = atrium.core.server.MessageStatus.Streaming)
        val user = RunReducer.placeholder("u1", "c1", null, null).copy(role = MessageRole.User, content = "Hello")
        return RunView("run1", chatId = "c1", status = RunStatus.Running, userMessage = user, replyIds = listOf("r1"), replies = mapOf("r1" to created))
    }

    @Test
    fun runRepliesJoinTheBranch() {
        val local = RunReducer.placeholder("u1", "c1", null, null).copy(role = MessageRole.User, content = "Hello")
        val s = ConversationState(chatId = "c1", messages = listOf(local)).merge(view())
        assertEquals(listOf("u1", "r1"), s.messages.map { it.id })
        assertEquals(setOf("r1"), s.streamingIds)
        assertTrue(s.isStreaming)
        val done = s.merge(view().copy(status = RunStatus.Completed))
        assertEquals(listOf("u1", "r1"), done.messages.map { it.id })
        assertFalse(done.isStreaming)
    }

    @Test
    fun comparedRepliesAreVersions() {
        val second = RunReducer.placeholder("r2", "c1", "u1", "mock-reasoner")
        val v = view().let { it.copy(replyIds = listOf("r1", "r2"), replies = it.replies + ("r2" to second)) }
        val s = ConversationState(chatId = "c1").merge(v)
        assertEquals(listOf("u1", "r1"), s.messages.map { it.id })
        assertEquals(listOf("r1", "r2"), s.siblings["r1"])
    }

    @Test
    fun sendKey() {
        assertTrue(isSendKey("Enter", shift = false, mod = false, composing = false, sendWithEnter = true))
        assertFalse(isSendKey("Enter", shift = true, mod = false, composing = false, sendWithEnter = true))
        assertFalse(isSendKey("Enter", shift = false, mod = false, composing = true, sendWithEnter = true))
        assertFalse(isSendKey("Enter", shift = false, mod = false, composing = false, sendWithEnter = false))
        assertTrue(isSendKey("Enter", shift = false, mod = true, composing = false, sendWithEnter = false))
    }
}

class BannersTest {
    private fun banner(
        id: String,
        dismissible: Boolean,
        enabled: Boolean = true,
        position: Int = 0,
    ) = Banner(id, BannerKind.Info, null, "x", dismissible, enabled, position, null, null, "2026-01-01T00:00:00.000Z", "2026-01-02T00:00:00.000Z")

    @Test
    fun closedBannersStayClosedUntilEdited() {
        val a = banner("a", dismissible = true, position = 1)
        val b = banner("b", dismissible = false, position = 0)
        val off = banner("c", dismissible = true, enabled = false)
        assertEquals(listOf("b", "a"), Banners.visible(listOf(a, b, off), emptySet()).map { it.id })
        assertEquals(listOf("b"), Banners.visible(listOf(a, b), setOf(Banners.key(a), Banners.key(b))).map { it.id }, "non-dismissible banners always show")
        val edited = a.copy(updatedAt = "2026-02-01T00:00:00.000Z")
        assertEquals(listOf("a"), Banners.visible(listOf(edited), setOf(Banners.key(a))).map { it.id })
    }
}
