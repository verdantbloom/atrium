package atrium.features.adminusersgroups

import atrium.core.server.GroupSource
import atrium.core.server.PermissionCatalog
import atrium.core.server.PermissionCatalogItem
import atrium.core.server.PermissionSet

/** The permission catalog (`GET /permissions/catalog`) as the editor shows it, and edits of permission sets. */
object Perms {
    data class Section(
        val id: String,
        val label: String,
        val description: String,
        val items: List<PermissionCatalogItem>,
    ) {
        val keys: List<String> get() = items.map { it.key }
    }

    /** `public_models` → "Public models" (sections a newer server adds without listing them). */
    fun humanize(key: String): String = key.replace('_', ' ').replaceFirstChar { it.uppercase() }

    /** The catalog's sections in its order, each with its items in catalog order; items of unlisted sections last. */
    fun sections(catalog: PermissionCatalog): List<Section> {
        val listed =
            catalog.sections.map { s -> Section(s.id, s.label, s.description, catalog.items.filter { it.section == s.id }) }
        val known = catalog.sections.map { it.id }.toSet()
        val extra =
            catalog.items
                .filter { it.section !in known }
                .groupBy { it.section }
                .map { (id, items) -> Section(id, humanize(id), "", items) }
        return (listed + extra).filter { it.items.isNotEmpty() }
    }

    fun allKeys(catalog: PermissionCatalog): List<String> = catalog.items.map { it.key }

    fun on(
        set: PermissionSet?,
        key: String,
    ): Boolean = set?.get(key) == true

    fun countOn(
        set: PermissionSet?,
        keys: List<String>,
    ): Int = keys.count { on(set, it) }

    fun with(
        set: PermissionSet,
        key: String,
        value: Boolean,
    ): PermissionSet = set + (key to value)

    /** Every key of [keys] set to [value] ("All on" / "All off" of a section). */
    fun withAll(
        set: PermissionSet,
        keys: List<String>,
        value: Boolean,
    ): PermissionSet = set + keys.associateWith { value }

    /** True when [a] and [b] switch the same keys of [keys] on. */
    fun same(
        a: PermissionSet?,
        b: PermissionSet?,
        keys: List<String>,
    ): Boolean = keys.all { on(a, it) == on(b, it) }

    /**
     * The merge patch that turns [saved] into [draft] over [keys]: changed keys only, with their new value (`false`
     * is kept for display and grants nothing, so switching off never needs a `null`).
     */
    fun patch(
        saved: PermissionSet?,
        draft: PermissionSet,
        keys: List<String>,
    ): Map<String, Boolean?> = keys.filter { on(saved, it) != on(draft, it) }.associateWith { on(draft, it) }

    /**
     * What else an item needs, readable: other keys by their label ("Chat controls"), feature flags by name
     * ("the api keys feature").
     */
    fun requiresText(
        item: PermissionCatalogItem,
        catalog: PermissionCatalog,
    ): String? {
        if (item.requires.isEmpty()) return null
        val labels = catalog.items.associate { it.key to it.label }
        val parts =
            item.requires.map { r ->
                when {
                    r.startsWith("feature:") -> "the ${r.removePrefix("feature:").replace('_', ' ')} feature"
                    else -> labels[r]?.let { "“$it”" } ?: r
                }
            }
        return "Also needs " + parts.joinToString(" and ")
    }
}

/** Groups synced from LDAP, OIDC or SCIM: their name and members belong to the source (`groups.managed_externally`). */
fun managedExternally(source: GroupSource): Boolean = source != GroupSource.Manual

fun groupSourceLabel(source: GroupSource): String =
    when (source) {
        GroupSource.Manual -> "Manual"
        GroupSource.Ldap -> "LDAP"
        GroupSource.Oidc -> "Single sign-on"
        GroupSource.Scim -> "SCIM"
        else -> source.value
    }

/** Problem codes of the groups screens. */
object GroupProblems {
    const val NAME_TAKEN = "groups.name_taken"
    const val MANAGED_EXTERNALLY = "groups.managed_externally"
}

/** A selection of people for "add these" / "remove these" on the members tab. */
data class MemberSelection(
    val ids: Set<String> = emptySet(),
) {
    fun toggle(
        id: String,
        on: Boolean,
    ): MemberSelection = MemberSelection(if (on) ids + id else ids - id)

    /** The ids to add (selected non-members) and to remove (selected members), given who is a member. */
    fun split(memberOf: (String) -> Boolean): Pair<List<String>, List<String>> {
        val add = ids.filterNot(memberOf).sorted()
        val remove = ids.filter(memberOf).sorted()
        return add to remove
    }
}
