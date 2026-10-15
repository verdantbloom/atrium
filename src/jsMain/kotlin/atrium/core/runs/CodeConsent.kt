package atrium.core.runs

import atrium.core.server.ApiProblem
import atrium.core.server.UserSettingsUpdate
import atrium.core.session.MySettings
import atrium.core.state.Store
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** The user's answer to "the model wants to run this code in your browser". */
enum class CodeDecision {
    /** Run it this once. */
    Run,

    /** Run it, and run the model's code in this chat from now on without asking. */
    AlwaysForChat,

    /** Don't run it: the model is told the user declined. */
    DontRun,
}

/** Whether model-written code asks first: the user's choice in Settings (stored in `/me/settings` `client.codeRuns`). */
enum class CodeRunPolicy(
    val id: String,
) {
    /** Ask before each run (the default). */
    Ask("ask"),

    /** Run without asking. */
    Always("always"),
    ;

    companion object {
        fun of(id: String?): CodeRunPolicy = entries.firstOrNull { it.id == id } ?: Ask
    }
}

/** One open question: a run's `browser_code` request waiting for the user. */
data class CodeQuestion(
    val requestId: String,
    val chatId: String?,
    val language: String,
    val code: String,
)

/**
 * Asks the user before code a model wrote runs in the browser (a run's `browser_code` request, features/code.md
 * rule 2). The code runs in a sandbox either way (no session, no access to the page), but the user decides whether it
 * runs at all: Run, Always for this chat, Don't run. Settings can turn the question off ([CodeRunPolicy.Always]).
 *
 * The runner (message-render) calls [ask]; the conversation (chat-thread) shows a card for every open question in
 * [value] and answers with [decide]. Choices are kept in `/me/settings` `client.codeRuns`: `{policy, chats: [ids]}`
 * (at most [MAX_CHATS] chats, newest last), so they follow the user to other devices.
 */
object CodeConsent : Store<Map<String, CodeQuestion>>(emptyMap()) {
    const val MAX_CHATS = 200

    private val waiting = mutableMapOf<String, CompletableDeferred<CodeDecision>>()

    /** Chats allowed in this tab when the choice could not be saved (no `settings.interface` permission). */
    private val allowedHere = mutableSetOf<String>()

    /** The user's policy from settings. */
    val policy: CodeRunPolicy get() = policyOf(MySettings.value?.client)

    /** Chats whose code runs without asking. */
    fun allowedChats(): Set<String> =
        ((stored()["chats"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet() ?: emptySet()) + allowedHere

    /** True when code of [chatId] runs without asking. */
    fun runsWithoutAsking(chatId: String?): Boolean = policy == CodeRunPolicy.Always || (chatId != null && chatId in allowedChats())

    /**
     * The user's decision for [question]: at once when settings or an earlier "Always for this chat" allow it, else
     * when the user answers the card. "Always for this chat" is saved before this returns.
     */
    suspend fun ask(question: CodeQuestion): CodeDecision {
        if (runsWithoutAsking(question.chatId)) return CodeDecision.Run
        val answer = CompletableDeferred<CodeDecision>()
        waiting[question.requestId] = answer
        update { it + (question.requestId to question) }
        try {
            val decision = answer.await()
            if (decision == CodeDecision.AlwaysForChat && question.chatId != null) allowChat(question.chatId)
            return decision
        } finally {
            waiting.remove(question.requestId)
            update { it - question.requestId }
        }
    }

    /** Answer the open question [requestId] (the card's buttons). */
    fun decide(
        requestId: String,
        decision: CodeDecision,
    ) {
        waiting[requestId]?.complete(decision)
    }

    /** Questions of a run that ended (or sign-out): they are dropped as "don't run". */
    fun cancel(requestId: String) = decide(requestId, CodeDecision.DontRun)

    fun clear() {
        for (w in waiting.values) w.complete(CodeDecision.DontRun)
        waiting.clear()
        allowedHere.clear()
        set(emptyMap())
    }

    /** Save the policy (Settings). Throws [ApiProblem]. */
    suspend fun savePolicy(policy: CodeRunPolicy) {
        MySettings.patch(UserSettingsUpdate(client = patchOf(policy = policy)))
    }

    private suspend fun allowChat(chatId: String) {
        allowedHere += chatId
        val chats = (allowedChats() - chatId).toList().takeLast(MAX_CHATS - 1) + chatId
        try {
            MySettings.patch(UserSettingsUpdate(client = patchOf(chats = chats)))
        } catch (e: ApiProblem) {
            console.warn("atrium.core.runs: \"always for this chat\" is kept for this tab only: ${e.code}")
        }
    }

    private fun stored(): JsonObject = MySettings.value?.client?.get(CLIENT_KEY) as? JsonObject ?: JsonObject(emptyMap())

    /** A merge patch of `client.codeRuns` (only the given fields). */
    fun patchOf(
        policy: CodeRunPolicy? = null,
        chats: List<String>? = null,
    ): JsonObject =
        buildJsonObject {
            putJsonObject(CLIENT_KEY) {
                if (policy != null) put("policy", policy.id)
                if (chats != null) put("chats", JsonArray(chats.map { JsonPrimitive(it) }))
            }
        }

    /** The `client` key of this setting. */
    const val CLIENT_KEY = "codeRuns"

    /** The stored policy id of a `client` object (for tests and the settings page). */
    fun policyOf(client: JsonObject?): CodeRunPolicy =
        CodeRunPolicy.of((client?.get(CLIENT_KEY) as? JsonObject)?.get("policy")?.jsonPrimitive?.contentOrNull)
}
