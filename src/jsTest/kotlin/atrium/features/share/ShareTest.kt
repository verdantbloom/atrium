package atrium.features.share

import atrium.core.api.ApiError
import atrium.core.api.ApiJson
import atrium.core.api.Chat
import atrium.core.api.PeoplePage
import atrium.core.api.SessionUser
import atrium.core.api.jsonObject
import kotlinx.serialization.builtins.ListSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Shapes from the chats-rest fixtures (share, shared list, access) and users/all.json. */
class ShareModelsTest {
    @Test
    fun sharedListRow() {
        val json =
            """[{"id":"c0000000-0000-0000-0000-000000000002","chat_id":"c0000000-0000-0000-0000-000000000002","title":"Beta",
            "share_id":"s0000000-0000-0000-0000-000000000002","updated_at":1700000300,"created_at":1700000200}]"""
        val rows = ApiJson.decodeFromString(ListSerializer(SharedChatItem.serializer()), json)
        assertEquals(1, rows.size)
        assertEquals("s0000000-0000-0000-0000-000000000002", rows[0].shareId)
        assertEquals("c0000000-0000-0000-0000-000000000002", rows[0].chatId)
        assertEquals("Beta", rows[0].title)
        assertEquals(1700000300L, rows[0].updatedAt)
    }

    @Test
    fun shareResponseCarriesShareId() {
        val json =
            """{"id":"c1","user_id":"u2","title":"Alpha","chat":{"id":"","title":"Alpha","models":["mock"],"params":{},
            "history":{"currentId":"m2","messages":{
            "m1":{"id":"m1","parentId":null,"childrenIds":["m2"],"role":"user","content":"hello there","timestamp":1700000000,"models":["mock"]},
            "m2":{"id":"m2","parentId":"m1","childrenIds":[],"role":"assistant","content":"General Kenobi","model":"mock","done":true,"timestamp":1700000003}}},
            "messages":[],"tags":[],"files":[],"timestamp":1700000000000},
            "updated_at":1700001000,"created_at":1700001000,"share_id":"sid-1","archived":false,"pinned":false,"meta":{},
            "variables":{},"folder_id":null,"tasks":null,"summary":null,"current_message_id":null,"context_usage":null}"""
        val chat = ApiJson.decodeFromString(Chat.serializer(), json)
        assertEquals("sid-1", chat.shareId)
        val t = ShareLogic.transcript(chat)
        assertEquals(listOf("hello there", "General Kenobi"), t.map { it.content })
        assertEquals(listOf("mock"), ShareLogic.modelsOf(t))
    }

    @Test
    fun accessGrants() {
        val json = """[{"id":"g1","principal_type":"user","principal_id":"00000000-0000-0000-0000-000000000003","permission":"read"}]"""
        val grants = ApiJson.decodeFromString(ListSerializer(AccessGrant.serializer()), json)
        assertEquals("user", grants[0].principalType)
        assertEquals(listOf("00000000-0000-0000-0000-000000000003"), ShareLogic.peopleOf(grants))
        assertEquals(Audience.People, ShareLogic.audienceOf(grants))
    }

    @Test
    fun userSearch() {
        val json =
            """{"users":[{"status_emoji":null,"id":"u3","name":"Other","email":"other@example.com","role":"user","bio":null,
            "groups":[],"is_active":false}],"total":1}"""
        val list = ApiJson.decodeFromString(PeoplePage.serializer(), json)
        assertEquals("Other", list.users.single().name)
        assertEquals(1, list.total)
    }
}

class ShareLogicTest {
    private fun grant(
        type: String,
        id: String,
    ) = AccessGrant(principalType = type, principalId = id, permission = "read")

    @Test
    fun audienceIsTheBroadestGrant() {
        assertEquals(Audience.People, ShareLogic.audienceOf(emptyList()))
        assertEquals(Audience.SignedIn, ShareLogic.audienceOf(listOf(grant("user", "*"), grant("user", "u3"))))
        assertEquals(Audience.Anyone, ShareLogic.audienceOf(listOf(grant("user", "*"), grant("anyone", "*"))))
        // A write grant to anyone is not an open link.
        assertEquals(Audience.People, ShareLogic.audienceOf(listOf(AccessGrant(principalType = "anyone", principalId = "*", permission = "write"))))
    }

    @Test
    fun grantsKeepPeopleAndGroups() {
        val existing = listOf(AccessGrant("x1", "group", "g1", "read"), grant("user", "*"), grant("user", "u3"))
        val anyone = ShareLogic.grantsFor(Audience.Anyone, listOf("u3", "u4", "u3"), existing)
        assertEquals(
            listOf(grant("anyone", "*"), grant("user", "u3"), grant("user", "u4"), grant("group", "g1")),
            anyone,
        )
        val people = ShareLogic.grantsFor(Audience.People, listOf("u3"), existing)
        assertEquals(listOf(grant("user", "u3"), grant("group", "g1")), people)
        assertEquals(listOf(grant("user", "*")), ShareLogic.grantsFor(Audience.SignedIn, emptyList(), emptyList()))
        // Round trip: what we send reads back as the same audience and people.
        assertEquals(Audience.Anyone, ShareLogic.audienceOf(anyone))
        assertEquals(listOf("u3", "u4"), ShareLogic.peopleOf(anyone))
    }

    @Test
    fun permissionsDecideTheOptions() {
        val perms = jsonObject("sharing" to mapOf("public_chats" to false, "open_chats" to true), "access_grants" to mapOf("allow_users" to true))
        val user = SessionUser(id = "u", role = "user", permissions = perms)
        assertTrue(ShareLogic.allowed(user, Audience.People))
        assertFalse(ShareLogic.allowed(user, Audience.SignedIn))
        assertTrue(ShareLogic.allowed(user, Audience.Anyone))
        assertTrue(ShareLogic.canAddPeople(user))
        val admin = SessionUser(id = "a", role = "admin")
        assertTrue(Audience.entries.all { ShareLogic.allowed(admin, it) })
        assertFalse(ShareLogic.allowed(null, Audience.Anyone))
        assertFalse(ShareLogic.canAddPeople(SessionUser(id = "u", role = "user")))
    }

    @Test
    fun problems() {
        val notFound = ApiError(401, "We could not find what you're looking for :/")
        val invalid = ApiError(401, "Your session has expired or the token is invalid. Please sign in again.")
        val denied = ApiError(401, "You do not have permission to access this resource. Please contact your administrator for assistance.")
        assertEquals(ShareLogic.Problem.NotFound, ShareLogic.problemOf(notFound, signedIn = false))
        assertEquals(ShareLogic.Problem.NotFound, ShareLogic.problemOf(notFound, signedIn = true))
        assertEquals(ShareLogic.Problem.SignInNeeded, ShareLogic.problemOf(invalid, signedIn = false))
        assertEquals(ShareLogic.Problem.NoAccess, ShareLogic.problemOf(denied, signedIn = true))
        assertEquals(ShareLogic.Problem.Offline, ShareLogic.problemOf(ApiError(0, "Can't reach the server."), signedIn = true))
        assertEquals(ShareLogic.Problem.Failed, ShareLogic.problemOf(ApiError(500, "boom"), signedIn = true))
        assertEquals(ShareLogic.Problem.NotFound, ShareLogic.problemOf(ApiError(404, "nope"), signedIn = false))
    }

    @Test
    fun linksAndPaths() {
        assertEquals("http://h:1/s/abc", ShareLogic.linkFor("http://h:1/", "abc"))
        assertEquals("c1", chatIdOf("/c/c1"))
        assertNull(chatIdOf("/c/"))
        assertNull(chatIdOf("/"))
        assertNull(chatIdOf("/c/c1/extra"))
        assertNull(chatIdOf("/s/c1"))
        assertEquals("Untitled chat", ShareLogic.titleOf("  "))
        assertEquals("Alpha", ShareLogic.titleOf(" Alpha "))
    }

    @Test
    fun transcriptFollowsTheCurrentBranchAndSkipsSystem() {
        val json =
            """{"id":"c","chat":{"history":{"currentId":"a2","messages":{
            "s":{"id":"s","parentId":null,"childrenIds":["u"],"role":"system","content":"be nice"},
            "u":{"id":"u","parentId":"s","childrenIds":["a1","a2"],"role":"user","content":"q"},
            "a1":{"id":"a1","parentId":"u","childrenIds":[],"role":"assistant","content":"first","modelName":"Mock"},
            "a2":{"id":"a2","parentId":"u","childrenIds":[],"role":"assistant","content":"second","model":"mock"}}}}}"""
        val chat = ApiJson.decodeFromString(Chat.serializer(), json)
        assertEquals(listOf("q", "second"), ShareLogic.transcript(chat).map { it.content })
    }

    @Test
    fun transcriptFallsBackToTheFlatList() {
        val json =
            """{"id":"c","chat":{"messages":[{"id":"m1","role":"user","content":"hi"},{"id":"m2","role":"assistant","content":"yo","model":"x"}]}}"""
        val chat = ApiJson.decodeFromString(Chat.serializer(), json)
        val t = ShareLogic.transcript(chat)
        assertEquals(listOf("hi", "yo"), t.map { it.content })
        assertEquals(listOf("x"), ShareLogic.modelsOf(t))
    }

    @Test
    fun transcriptWithAStaleCurrentIdUsesTheNewest() {
        val json =
            """{"id":"c","chat":{"history":{"currentId":"gone","messages":{
            "u":{"id":"u","parentId":null,"childrenIds":["a"],"role":"user","content":"q","timestamp":1},
            "a":{"id":"a","parentId":"u","childrenIds":[],"role":"assistant","content":"r","timestamp":2}}}}}"""
        val chat = ApiJson.decodeFromString(Chat.serializer(), json)
        assertEquals(listOf("q", "r"), ShareLogic.transcript(chat).map { it.content })
    }
}
