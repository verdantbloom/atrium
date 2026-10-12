package atrium.features.promptstools

import atrium.core.api.SessionUser
import atrium.core.api.bool
import atrium.core.api.path

/** A group or person an item is shared with. [canEdit] adds a write grant to the read grant. */
data class Principal(
    val type: String,
    val id: String,
    val canEdit: Boolean = false,
) {
    val isGroup: Boolean get() = type == AccessLogic.GROUP
}

/** The access settings of one item, as the editor shows them. */
data class AccessValue(
    val public: Boolean = false,
    val principals: List<Principal> = emptyList(),
)

/** What the signed-in user may hand out for one kind of item (`prompts`, `skills`, `tools`). */
data class SharingRules(
    val canShare: Boolean,
    val allowPublic: Boolean,
    val allowUsers: Boolean,
    val allowGroups: Boolean,
)

/**
 * Access grants ↔ the editor's model. The server checks read and write separately (a write grant alone doesn't let
 * a group read the item), so "can edit" always sends both.
 */
object AccessLogic {
    const val USER = "user"
    const val GROUP = "group"
    const val WILDCARD = "*"

    fun isPublic(grants: List<Grant>): Boolean =
        grants.any {
            it.principalType == USER && it.principalId == WILDCARD &&
                it.permission == "read"
        }

    fun fromGrants(grants: List<Grant>): AccessValue {
        val specific = grants.filter { it.principalType in setOf(USER, GROUP) && it.principalId != WILDCARD }
        val principals =
            specific
                .groupBy { it.principalType to it.principalId }
                .map { (key, list) -> Principal(key.first, key.second, canEdit = list.any { it.permission == "write" }) }
                .sortedBy { if (it.isGroup) 0 else 1 }
        return AccessValue(isPublic(grants), principals)
    }

    fun toGrants(value: AccessValue): List<Grant> {
        val out = mutableListOf<Grant>()
        if (value.public) out += Grant(principalType = USER, principalId = WILDCARD, permission = "read")
        for (p in value.principals.distinctBy { it.type to it.id }) {
            out += Grant(principalType = p.type, principalId = p.id, permission = "read")
            if (p.canEdit) out += Grant(principalType = p.type, principalId = p.id, permission = "write")
        }
        return out
    }

    /** Same grants regardless of order and ids. */
    fun sameGrants(
        a: List<Grant>,
        b: List<Grant>,
    ): Boolean {
        fun key(list: List<Grant>) = list.map { Triple(it.principalType, it.principalId, it.permission) }.toSet()
        return key(a) == key(b)
    }

    fun add(
        value: AccessValue,
        principal: Principal,
    ): AccessValue =
        if (value.principals.any { it.type == principal.type && it.id == principal.id }) {
            value
        } else {
            value.copy(principals = value.principals + principal)
        }

    fun remove(
        value: AccessValue,
        principal: Principal,
    ): AccessValue = value.copy(principals = value.principals.filterNot { it.type == principal.type && it.id == principal.id })

    fun setEdit(
        value: AccessValue,
        principal: Principal,
        canEdit: Boolean,
    ): AccessValue =
        value.copy(
            principals =
                value.principals.map {
                    if (it.type == principal.type &&
                        it.id == principal.id
                    ) {
                        it.copy(canEdit = canEdit)
                    } else {
                        it
                    }
                },
        )

    /** One line for list rows: "Private", "Everyone", "2 groups, 1 person". */
    fun summary(grants: List<Grant>): String {
        val v = fromGrants(grants)
        val groups = v.principals.count { it.isGroup }
        val people = v.principals.size - groups
        val parts =
            listOfNotNull(
                "Everyone".takeIf { v.public },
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

    /** `sharing.<kind>`, `sharing.public_<kind>` and `access_grants.allow_*`; admins may do everything. */
    fun rules(
        user: SessionUser,
        kind: String,
    ): SharingRules {
        if (user.isAdmin) return SharingRules(canShare = true, allowPublic = true, allowUsers = true, allowGroups = true)
        val p = user.permissions
        return SharingRules(
            canShare = p.path("sharing", kind).bool == true,
            allowPublic = p.path("sharing", "public_$kind").bool == true,
            allowUsers = p.path("access_grants", "allow_users").bool != false,
            allowGroups = p.path("access_grants", "allow_groups").bool != false,
        )
    }
}
