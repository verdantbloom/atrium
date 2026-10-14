package atrium.app

import atrium.core.api.SessionUser
import atrium.core.server.Me
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The signed-in user as the old user record, for the legacy members of [Feature] (`visible = { it.isAdmin }`,
 * `onSessionStart(user)`). Permission keys become the old nested tree (`chat.share` → `{chat: {share: true}}`).
 * Removed with the old client by the integration task.
 */
fun Me.toLegacyUser(): SessionUser {
    val tree = mutableMapOf<String, MutableMap<String, JsonElement>>()
    for ((key, on) in permissions) {
        val group = key.substringBefore('.', "")
        val name = key.substringAfter('.')
        if (group.isNotEmpty()) tree.getOrPut(group) { mutableMapOf() }[name] = JsonPrimitive(on)
    }
    return SessionUser(
        id = id,
        name = name,
        role = role.value,
        email = email,
        profileImageUrl = avatarUrl,
        permissions = JsonObject(tree.mapValues { JsonObject(it.value) }),
    )
}
