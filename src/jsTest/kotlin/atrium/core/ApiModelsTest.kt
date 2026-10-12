package atrium.core

import atrium.core.api.ApiError
import atrium.core.api.ApiJson
import atrium.core.api.AppConfig
import atrium.core.api.Chat
import atrium.core.api.ChatListItem
import atrium.core.api.FileItem
import atrium.core.api.FolderListItem
import atrium.core.api.ModelList
import atrium.core.api.SessionUser
import atrium.core.api.jsonObject
import kotlinx.serialization.json.JsonNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Decoding the recorded fixture shapes (contract/fixtures) into the core models. */
class ApiModelsTest {
    @Test
    fun sessionUserFromSignin() {
        val json =
            """{"id":"u1","name":"Signer","role":"user","email":"a@example.com","profile_image_url":"/api/v1/users/u1/profile/image",
            "token":"eyJ","token_type":"Bearer","expires_at":1793998957,
            "permissions":{"workspace":{"models":false},"chat":{"controls":true,"temporary":true},"features":{"notes":true}}}"""
        val u = ApiJson.decodeFromString(SessionUser.serializer(), json)
        assertEquals("u1", u.id)
        assertEquals(1793998957L, u.expiresAt)
        assertTrue(u.can("chat", "temporary"))
        assertFalse(u.can("workspace", "models"))
        assertFalse(u.isAdmin)
        assertTrue(u.copy(role = "admin").can("workspace", "models"))
    }

    @Test
    fun sessionUserInfoWithNulls() {
        val json = """{"status_emoji":null,"status_message":null,"id":"u1","name":"Admin","role":"admin","email":"x@y.z","profile_image_url":"/user.png","token":"t","token_type":"Bearer","expires_at":null,"permissions":{},"bio":null}"""
        val u = ApiJson.decodeFromString(SessionUser.serializer(), json)
        assertTrue(u.isAdmin)
        assertNull(u.expiresAt)
        assertEquals("/user.png", u.profileImageUrl)
    }

    @Test
    fun anonymousConfig() {
        val json =
            """{"onboarding":true,"status":true,"name":"x","version":"0.11.4","default_locale":"","i18n":{},
            "oauth":{"providers":{},"auto_redirect":false},"features":{"slim":false,"auth":true,"auth_trusted_header":false,
            "enable_signup_password_confirmation":false,"enable_ldap":false,"enable_signup":true,"enable_login_form":true,"enable_websocket":true}}"""
        val c = ApiJson.decodeFromString(AppConfig.serializer(), json)
        assertTrue(c.onboarding)
        assertTrue(c.features.enableSignup)
        assertTrue(c.features.enableFolders, "missing flags keep their defaults")
        assertNull(c.defaultModels)
    }

    @Test
    fun fullConfig() {
        val json =
            """{"status":true,"name":"x","version":"0.11.4","oauth":{"providers":{"google":"Google"},"auto_redirect":false},
            "features":{"auth":true,"enable_websocket":false,"enable_folders":true,"folder_max_file_count":"","enable_notes":true},
            "default_models":"mock,mock-tools","default_prompt_suggestions":null,"code":{"engine":"pyodide"},
            "permissions":{"chat":{"temporary":true}},"license_metadata":null}"""
        val c = ApiJson.decodeFromString(AppConfig.serializer(), json)
        assertFalse(c.onboarding)
        assertFalse(c.features.enableWebsocket)
        assertEquals("Google", c.oauth.providers["google"])
        assertEquals("mock,mock-tools", c.defaultModels)
    }

    @Test
    fun modelList() {
        val json =
            """{"data":[{"id":"mock","object":"model","created":1,"owned_by":"openai","connection_type":"external","name":"mock",
            "openai":{"id":"mock"},"provider":"","urlIdx":0,"actions":[],"filters":[],"tags":[]},
            {"id":"arena-model","name":"Arena Model","info":{"meta":{"description":"Anonymous","model_ids":null}},
            "object":"model","created":0,"owned_by":"arena","arena":true,"actions":[],"filters":[],"tags":[{"name":"x"}]}]}"""
        val m = ApiJson.decodeFromString(ModelList.serializer(), json).data
        assertEquals(listOf("mock", "arena-model"), m.map { it.id })
        assertTrue(m[1].arena)
        assertEquals("Anonymous", m[1].description)
        assertEquals("x", m[1].tags.single().name)
    }

    @Test
    fun chatListAndChat() {
        val rows =
            ApiJson.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(ChatListItem.serializer()),
                """[{"id":"c1","title":"Chat 61","updated_at":1700000610,"created_at":1700000610,"last_read_at":null,"snippet":null,"active":false,"archived":false}]""",
            )
        assertEquals("Chat 61", rows.single().title)
        assertFalse(rows.single().unread)
        val chat =
            ApiJson.decodeFromString(
                Chat.serializer(),
                """{"id":"c1","user_id":"u","title":"New Chat","chat":{"id":"c1","title":"New Chat","models":["mock"],
                "history":{"currentId":"a1","messages":{
                "b1":{"id":"b1","parentId":null,"childrenIds":["a1"],"role":"user","content":"hi","timestamp":1700000000,"models":["mock"]},
                "a1":{"id":"a1","parentId":"b1","childrenIds":[],"role":"assistant","content":"The latency is so.","done":true,"model":"mock",
                "timestamp":1,"modelIdx":0,"output":[{"type":"message","id":"msg_1","status":"completed","role":"assistant",
                "content":[{"type":"output_text","text":"The latency is so."}]}],"usage":{"prompt_tokens":1}}}},
                "messages":[{"role":"user","content":"hi"}],"files":[],"tags":[],"timestamp":1},
                "updated_at":1,"created_at":1,"share_id":null,"archived":false,"pinned":false,"meta":{"tags":["work"]},"variables":{},
                "folder_id":null,"tasks":null,"summary":null,"current_message_id":"a1","context_usage":null}""",
            )
        assertEquals("a1", chat.chat.history.currentId)
        assertEquals(
            "The latency is so.",
            chat.chat.history.messages
                .getValue("a1")
                .content,
        )
        assertEquals(listOf("work"), chat.tags)
    }

    @Test
    fun folderAndFile() {
        val f =
            ApiJson.decodeFromString(
                FolderListItem.serializer(),
                """{"id":"f1","name":"Work","meta":{"icon":null},"parent_id":null,"is_expanded":false,"unread_count":0,"created_at":1,"updated_at":2}""",
            )
        assertEquals("Work", f.name)
        val file =
            ApiJson.decodeFromString(
                FileItem.serializer(),
                """{"id":"x","user_id":"u","hash":null,"filename":"hello.txt","data":{},"meta":{"name":"hello.txt","content_type":"text/plain","size":11,"file_hash":"64","data":{}},"created_at":1,"updated_at":1}""",
            )
        assertEquals(11L, file.meta.size)
    }

    @Test
    fun errorDetails() {
        assertEquals("Not authenticated", ApiError.detailOf(ApiJson.parseToJsonElement("""{"detail":"Not authenticated"}"""), "x"))
        val validation =
            ApiJson.parseToJsonElement(
                """{"detail":[{"type":"extra_forbidden","loc":["body","color"],"msg":"Extra inputs are not permitted","input":"red"}]}""",
            )
        assertEquals("color: Extra inputs are not permitted", ApiError.detailOf(validation, "x"))
        assertEquals("fallback", ApiError.detailOf(JsonNull, "fallback"))
        assertEquals("boom", ApiError.detailOf(ApiJson.parseToJsonElement("""{"detail":{"message":"boom"}}"""), "x"))
    }

    @Test
    fun jsonObjectKeepsExplicitNull() {
        val o = jsonObject("parent_id" to null, "n" to 1, "list" to listOf("a"))
        assertEquals("""{"parent_id":null,"n":1,"list":["a"]}""", o.toString())
    }
}
