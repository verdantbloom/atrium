package atrium.features.promptstools

import atrium.core.server.AccessControl
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.EveryoneAccess
import atrium.core.server.Me
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** A user or group an item is shared with, as the access editor shows it. */
data class Principal(
    /** `user` or `group`. */
    val type: String,
    val id: String,
    val name: String,
    val level: AccessLevel = AccessLevel.Read,
) {
    val isGroup: Boolean get() = type == AccessLogic.GROUP
    val key: String get() = "$type:$id"
}

/** The access of one item in the editor: what everyone may do, and the grants. */
data class AccessValue(
    val everyone: EveryoneAccess = EveryoneAccess.None,
    val principals: List<Principal> = emptyList(),
)

/** What the signed-in user may hand out for one kind of item (permissions.md §4.3). */
data class SharingRules(
    /** Any sharing at all (`sharing.<kind>`, or `everyone` with `sharing.<kind>_public`). */
    val canShare: Boolean,
    val allowPublic: Boolean,
    val allowUsers: Boolean,
    val allowGroups: Boolean,
)

/** Access control (README §9, permissions.md §4) ↔ the editor's model. */
object AccessLogic {
    const val USER = "user"
    const val GROUP = "group"

    val PRIVATE = AccessControl(EveryoneAccess.None, emptyList())

    /** The editor's model of [access] (null for callers below write level: shown as private). */
    fun fromControl(access: AccessControl?): AccessValue {
        val a = access ?: return AccessValue()
        val principals =
            a.grants
                .groupBy { it.principalType to it.principalId }
                .map { (key, list) ->
                    val best = if (list.any { it.level == AccessLevel.Write }) AccessLevel.Write else AccessLevel.Read
                    Principal(key.first, key.second, nameOf(list.first()), best)
                }.sortedWith(compareBy({ if (it.isGroup) 0 else 1 }, { it.name.lowercase() }))
        return AccessValue(a.everyone, principals)
    }

    /** The grant's display name (`principal` is a `UserRef` or `GroupRef`). */
    fun nameOf(grant: AccessGrant): String =
        (grant.principal?.get("name") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: if (grant.principalType == GROUP) "Unknown group" else "Unknown person"

    /** [value] as the API's access; [readOnly] items (tool servers) only have `read` grants. */
    fun toControl(
        value: AccessValue,
        readOnly: Boolean = false,
    ): AccessControl {
        val everyone = if (readOnly && value.everyone == EveryoneAccess.Write) EveryoneAccess.Read else value.everyone
        val grants =
            value.principals.distinctBy { it.key }.map {
                AccessGrant(it.type, it.id, if (readOnly) AccessLevel.Read else it.level)
            }
        return AccessControl(everyone, grants)
    }

    /** Same access regardless of grant order and display data. */
    fun same(
        a: AccessControl?,
        b: AccessControl?,
    ): Boolean {
        fun key(x: AccessControl?) =
            (x ?: PRIVATE).let { c ->
                c.everyone.value to c.grants.map { Triple(it.principalType, it.principalId, it.level.value) }.toSet()
            }
        return key(a) == key(b)
    }

    fun add(
        value: AccessValue,
        principal: Principal,
    ): AccessValue = if (value.principals.any { it.key == principal.key }) value else value.copy(principals = value.principals + principal)

    fun remove(
        value: AccessValue,
        principal: Principal,
    ): AccessValue = value.copy(principals = value.principals.filterNot { it.key == principal.key })

    fun setLevel(
        value: AccessValue,
        principal: Principal,
        level: AccessLevel,
    ): AccessValue = value.copy(principals = value.principals.map { if (it.key == principal.key) it.copy(level = level) else it })

    /** One line for list rows: "Private", "Everyone can use", "2 groups, 1 person". */
    fun summary(access: AccessControl?): String {
        val v = fromControl(access)
        val groups = v.principals.count { it.isGroup }
        val people = v.principals.size - groups
        val parts =
            listOfNotNull(
                when (v.everyone) {
                    EveryoneAccess.Read -> "Everyone can use"
                    EveryoneAccess.Write -> "Everyone can edit"
                    else -> null
                },
                plural(groups, "group", "groups").takeIf { groups > 0 },
                plural(people, "person", "people").takeIf { people > 0 },
            )
        return if (parts.isEmpty()) "Private" else parts.joinToString(", ")
    }

    private fun plural(
        n: Int,
        one: String,
        many: String,
    ) = "$n ${if (n == 1) one else many}"

    /** The sharing keys of [kind] (`prompts`, `tools`) for [me]; admins may do everything. */
    fun rules(
        me: Me?,
        kind: String,
    ): SharingRules {
        if (Rights.isAdmin(me)) return SharingRules(canShare = true, allowPublic = true, allowUsers = true, allowGroups = true)
        val p = me?.permissions.orEmpty()
        val share = p["sharing.$kind"] == true
        val public = p["sharing.${kind}_public"] == true
        return SharingRules(
            canShare = share || public,
            allowPublic = public,
            allowUsers = share && p["sharing.with_users"] == true,
            allowGroups = share && p["sharing.with_groups"] == true,
        )
    }

    /**
     * The access field problems of a `422` as messages per principal key (`group:<id>`) or `everyone`. The server
     * names grants by their index in the request (`access.grants[3]`), so [sent] is the access that was sent.
     */
    fun errors(
        fieldMessages: Map<String, String>,
        sent: AccessControl?,
    ): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((field, message) in fieldMessages) {
            if (!field.startsWith("access")) continue
            if (field == "access.everyone") {
                out["everyone"] = message
                continue
            }
            val index =
                Regex("""^access\.grants\[(\d+)\]""")
                    .find(field)
                    ?.groupValues
                    ?.get(1)
                    ?.toIntOrNull()
            val grant = index?.let { sent?.grants?.getOrNull(it) }
            out[grant?.let { "${it.principalType}:${it.principalId}" } ?: "access"] = message
        }
        return out
    }
}
