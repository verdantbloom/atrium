package atrium.features.settingsaccount

import atrium.core.api.ApiError
import atrium.core.api.ChatMessage
import atrium.core.api.Model
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.config.Models
import atrium.core.settings.UserSettings
import atrium.core.settings.UserSettingsState
import atrium.core.streaming.CompletionRequest
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.promise
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.js.Promise
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** The user settings store (core/settings) against a fake `fetch`, and where the settings apply. */
@OptIn(DelicateCoroutinesApi::class)
class UserSettingsTest {
    private var realFetch: dynamic = null

    @BeforeTest
    fun fakeFetch() {
        realFetch = js("window.fetch")
        js(
            """
            window.__settingsNext = [];
            window.__settingsSent = [];
            window.fetch = function (url, init) {
                window.__settingsSent.push({url: url, method: init.method, body: init.body});
                var n = window.__settingsNext.shift() || {status: 200, body: 'null'};
                return Promise.resolve(new Response(n.body, {status: n.status, headers: {'Content-Type': 'application/json'}}));
            };
            """,
        )
        UserSettings.clear()
    }

    @AfterTest
    fun restore() {
        val f = realFetch
        js("window.fetch = f")
        UserSettings.clear()
        Models.set(emptyList())
    }

    private fun respond(
        status: Int,
        body: String,
    ) {
        js("window.__settingsNext.push({status: status, body: body})")
    }

    private fun sent(): dynamic = js("window.__settingsSent")

    @Test
    fun patchesSetAndRemoveKeys() {
        val ui = JsonObject(mapOf("a" to JsonPrimitive(1), "b" to JsonPrimitive(2)))
        val next = UserSettings.applyPatch(ui, mapOf("a" to null, "c" to JsonPrimitive("x")))
        assertEquals(JsonObject(mapOf("b" to JsonPrimitive(2), "c" to JsonPrimitive("x"))), next)
    }

    @Test
    fun refusedKeysAreTheOnesTheServerDidNotStore() {
        val saved = JsonObject(mapOf("models" to JsonArray(listOf(JsonPrimitive("m")))))
        val patch = mapOf("models" to JsonArray(listOf(JsonPrimitive("m"))), "system" to JsonPrimitive("Be brief"), "x" to null)
        assertEquals(listOf("system"), UserSettings.refusedKeys(patch, saved))
    }

    @Test
    fun sendKey() {
        // Enter sends by default; Shift+Enter and IME composition never do
        assertTrue(UserSettings.isSendKey("Enter", shift = false, mod = false, composing = false, ctrlEnter = false))
        assertFalse(UserSettings.isSendKey("Enter", shift = true, mod = false, composing = false, ctrlEnter = false))
        assertFalse(UserSettings.isSendKey("Enter", shift = false, mod = false, composing = true, ctrlEnter = false))
        assertFalse(UserSettings.isSendKey("a", shift = false, mod = false, composing = false, ctrlEnter = false))
        // Ctrl+Enter mode: only Ctrl/⌘+Enter sends
        assertFalse(UserSettings.isSendKey("Enter", shift = false, mod = false, composing = false, ctrlEnter = true))
        assertTrue(UserSettings.isSendKey("Enter", shift = false, mod = true, composing = false, ctrlEnter = true))
    }

    @Test
    fun loadsTheUiObject(): Promise<Unit> =
        GlobalScope.promise {
            // contract/fixtures/boot/user_settings.json, "read back"
            respond(200, """{"ui": {"version": "0.11.4", "models": ["mock"], "params": {"temperature": 0.5}}, "extra": 1}""")
            UserSettings.load()
            assertTrue(UserSettings.value.loaded)
            assertEquals(listOf("mock"), UserSettings.defaultModels)
            assertFalse(UserSettings.sendWithCtrlEnter)
            assertTrue(UserSettings.notificationSound, "the sound is on until turned off")
            assertEquals("", UserSettings.systemPrompt)
        }

    @Test
    fun aFreshUserHasNoSettings(): Promise<Unit> =
        GlobalScope.promise {
            respond(200, "null")
            UserSettings.load()
            assertTrue(UserSettings.value.loaded)
            assertEquals(JsonObject(emptyMap()), UserSettings.ui)
        }

    @Test
    fun saveSendsOnlyTheChangedKeysAndKeepsTheServersAnswer(): Promise<Unit> =
        GlobalScope.promise {
            respond(200, """{"ui": {"models": ["mock"]}}""")
            UserSettings.load()
            respond(200, """{"ui": {"models": ["mock"], "system": "Be brief"}}""")
            UserSettings.save(mapOf(UserSettings.SYSTEM to JsonPrimitive("Be brief")))
            val req = sent()[1]
            assertEquals("/api/v1/users/user/settings/update", req.url)
            assertEquals("POST", req.method)
            assertEquals("""{"ui":{"system":"Be brief"}}""", req.body)
            assertEquals("Be brief", UserSettings.systemPrompt)
            assertEquals(listOf("mock"), UserSettings.defaultModels)
        }

    @Test
    fun resetSendsAnExplicitNull(): Promise<Unit> =
        GlobalScope.promise {
            respond(200, """{"ui": {"models": ["mock"]}}""")
            UserSettings.load()
            respond(200, """{"ui": {}}""")
            UserSettings.save(mapOf(UserSettings.MODELS to null))
            assertEquals("""{"ui":{"models":null}}""", sent()[1].body)
            assertEquals(emptyList(), UserSettings.defaultModels)
        }

    @Test
    fun aRefusedSaveIsUndone(): Promise<Unit> =
        GlobalScope.promise {
            respond(200, """{"ui": {"ctrlEnterToSend": false}}""")
            UserSettings.load()
            respond(422, """{"detail": [{"type": "dict_type", "loc": ["body", "ui"], "msg": "Input should be a valid dictionary"}]}""")
            try {
                UserSettings.save(mapOf(UserSettings.CTRL_ENTER_TO_SEND to JsonPrimitive(true)))
                fail("expected an ApiError")
            } catch (e: ApiError) {
                assertEquals(422, e.status)
            }
            assertFalse(UserSettings.sendWithCtrlEnter)
        }

    @Test
    fun aSilentlyDroppedKeyIsReported(): Promise<Unit> =
        GlobalScope.promise {
            // A user without chat.system_prompt: the server drops `system` and answers 200 with what it stored.
            respond(200, """{"ui": {}}""")
            UserSettings.load()
            respond(200, """{"ui": {}}""")
            try {
                UserSettings.save(mapOf(UserSettings.SYSTEM to JsonPrimitive("Be brief")))
                fail("expected an ApiError")
            } catch (e: ApiError) {
                assertEquals(403, e.status)
            }
            assertEquals("", UserSettings.systemPrompt)
        }

    @Test
    fun defaultModelPrefersTheUsersChoice() {
        Models.set(listOf(Model("mock"), Model("mock-reasoner"), Model("arena-model", arena = true)))
        assertEquals(listOf("mock"), Models.defaultIds())
        UserSettings.set(UserSettingsState(JsonObject(mapOf("models" to JsonArray(listOf(JsonPrimitive("mock-reasoner"))))), true))
        assertEquals(listOf("mock-reasoner"), Models.defaultIds())
        // a default that no longer exists falls back
        UserSettings.set(UserSettingsState(JsonObject(mapOf("models" to JsonArray(listOf(JsonPrimitive("gone"))))), true))
        assertEquals(listOf("mock"), Models.defaultIds())
    }

    @Test
    fun theSystemPromptLeadsTheMessages() {
        val model = Model("mock")
        val user = ChatMessage(id = "u1", content = "hi")
        assertNull(CompletionRequest(model, user, "a1", "sid").toJson()["messages"], "no prompt, no messages")

        UserSettings.set(UserSettingsState(JsonObject(mapOf("system" to JsonPrimitive("Be brief"))), true))
        val saved = CompletionRequest(model, user, "a1", "sid", chatId = "c1").toJson()["messages"] as JsonArray
        assertEquals(1, saved.size)
        assertEquals("system", saved[0].obj!!["role"].str)
        assertEquals("Be brief", saved[0].obj!!["content"].str)

        val temporary =
            CompletionRequest(model, user, "a1", "sid", history = listOf(atrium.core.api.jsonObject("role" to "user", "content" to "hi")))
                .toJson()["messages"] as JsonArray
        assertEquals(listOf("system", "user"), temporary.map { it.obj!!["role"].str })

        assertNull(CompletionRequest(model, user, "a1", "sid", system = null).toJson()["messages"], "a caller can leave it out")
    }
}
