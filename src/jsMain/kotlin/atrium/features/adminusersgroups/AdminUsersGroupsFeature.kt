package atrium.features.adminusersgroups

import atrium.app.AdminTab
import atrium.app.Feature
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.ui.IconName
import atrium.features.comingSoon

/**
 * Feature `admin-users-groups`: Admin: users (list, roles, add, edit) and groups (members, permissions).
 *
 * STUB written by the foundation. The `admin-users-groups` task replaces this body (and adds files in this package).
 */
object AdminUsersGroupsFeature : Feature {
    override val id = "admin-users-groups"

    override val adminTabs =
        listOf(
            AdminTab("users", "Users", IconName.User, comingSoon("Users"), order = 10),
            AdminTab("groups", "Groups", IconName.Users, comingSoon("Groups"), order = 20),
        )

    override val sidebarEntries =
        listOf(SidebarEntry("admin-users", "Users & groups", IconName.Users, "/admin/users", SidebarSection.Admin, order = 10))
}
