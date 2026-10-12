package atrium.features.share

import atrium.core.api.ApiError
import atrium.core.api.ApiJson
import atrium.core.api.Chat
import atrium.core.api.ChatMessage
import atrium.core.api.SessionUser
import atrium.core.chat.MessageTree
import kotlinx.serialization.json.JsonObject

/** Who can open a share link, on top of the owner, the people added by name, and (server setting) admins. */
enum class Audience(
    val label: String,
    val hint: String,
) {
    People("Only people you add", "You, the people listed below and administrators."),
    SignedIn("Everyone signed in", "Anyone with an account on this server."),
    Anyone("Anyone with the link", "No account needed. Anyone who has the link can read it."),
}

/** Pure rules of the share dialog and the shared page (unit-tested). */
object ShareLogic {
    const val WILDCARD = "*"
    const val USER = "user"
    const val GROUP = "group"
    const val ANYONE = "anyone"

    /** The server's message for a missing chat or share (sent with 401). */
    private const val NOT_FOUND_TEXT = "could not find"

    /** The broadest audience the grants give. */
    fun audienceOf(grants: List<AccessGrant>): Audience =
        when {
            grants.any { it.principalType == ANYONE && it.principalId == WILDCARD && it.permission == "read" } -> Audience.Anyone
            grants.any { it.principalType == USER && it.principalId == WILDCARD } -> Audience.SignedIn
            else -> Audience.People
        }

    /** Ids of the users added one by one. */
    fun peopleOf(grants: List<AccessGrant>): List<String> =
        grants.filter { it.principalType == USER && it.principalId != WILDCARD }.map { it.principalId }.distinct()

    /**
     * The grants to send: the chosen [audience], the [people] by id, and every other grant already there (groups)
     * kept as they are.
     */
    fun grantsFor(
        audience: Audience,
        people: List<String>,
        existing: List<AccessGrant>,
    ): List<AccessGrant> {
        val kept = existing.filter { it.principalType == GROUP }.map { it.copy(id = null) }
        val wide =
            when (audience) {
                Audience.People -> emptyList()
                Audience.SignedIn -> listOf(AccessGrant(principalType = USER, principalId = WILDCARD, permission = "read"))
                Audience.Anyone -> listOf(AccessGrant(principalType = ANYONE, principalId = WILDCARD, permission = "read"))
            }
        val named = people.distinct().map { AccessGrant(principalType = USER, principalId = it, permission = "read") }
        return wide + named + kept
    }

    /** Whether [user] may pick [audience] (the server drops grants the user may not give). */
    fun allowed(
        user: SessionUser?,
        audience: Audience,
    ): Boolean =
        when (audience) {
            Audience.People -> true
            Audience.SignedIn -> user?.can("sharing", "public_chats") == true
            Audience.Anyone -> user?.can("sharing", "open_chats") == true
        }

    /** Whether [user] may add people one by one. */
    fun canAddPeople(user: SessionUser?): Boolean = user?.can("access_grants", "allow_users") == true

    /** The public address of a link. */
    fun linkFor(
        origin: String,
        shareId: String,
    ): String = origin.trimEnd('/') + "/s/" + shareId

    /** Why the shared page can't show a chat. */
    enum class Problem { NotFound, SignInNeeded, NoAccess, Offline, Failed }

    /**
     * The server answers 401 for a missing link ("We could not find..."), for a closed link without sign-in (invalid
     * token) and for a signed-in user without access.
     */
    fun problemOf(
        error: ApiError,
        signedIn: Boolean,
    ): Problem =
        when {
            error.status == 0 -> Problem.Offline
            error.status == 404 -> Problem.NotFound
            error.status == 401 && error.detail.contains(NOT_FOUND_TEXT, ignoreCase = true) -> Problem.NotFound
            error.status == 401 || error.status == 403 -> if (signedIn) Problem.NoAccess else Problem.SignInNeeded
            else -> Problem.Failed
        }

    /**
     * The conversation to show: the branch ending at the history's current message, or (old chats without a tree)
     * the flat `messages` list. System messages are left out.
     */
    fun transcript(chat: Chat): List<ChatMessage> {
        val history = chat.chat.history
        val branch =
            if (history.messages.isNotEmpty()) {
                val leaf =
                    history.currentId?.takeIf { it in history.messages }
                        ?: history.messages.values
                            .maxByOrNull { it.timestamp ?: 0 }
                            ?.id
                MessageTree.branch(history, leaf)
            } else {
                chat.chat.messages
                    .orEmpty()
                    .mapNotNull {
                        (it as? JsonObject)?.let { o ->
                            runCatching { ApiJson.decodeFromJsonElement(ChatMessage.serializer(), o) }.getOrNull()
                        }
                    }
            }
        return branch.filter { it.role != "system" }
    }

    /** The distinct model names that answered, in order. */
    fun modelsOf(messages: List<ChatMessage>): List<String> =
        messages
            .filter { it.isAssistant }
            .mapNotNull { (it.modelName ?: it.model)?.takeIf { name -> name.isNotBlank() } }
            .distinct()

    /** The title to show for a chat or link. */
    fun titleOf(title: String?): String = title?.trim()?.ifEmpty { null } ?: "Untitled chat"
}
