package atrium.features.adminusersgroups

import atrium.app.AdminTab
import atrium.app.Command
import atrium.app.Feature
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.nav.Nav
import atrium.core.ui.IconName

/**
 * Feature `admin-users-groups`: Admin → Users (table, add, edit, approve, delete, read a user's chats) and Admin →
 * Groups (groups, their members and permissions, and the default permissions everyone has). Admins only: the admin
 * frame shows everyone else the shell's "Admins only" page.
 */
object AdminUsersGroupsFeature : Feature {
    override val id = "admin-users-groups"

    override val adminTabs =
        listOf(
            AdminTab("users", "Users", IconName.User, UsersTab, order = 10),
            AdminTab("groups", "Groups", IconName.Users, GroupsTab, order = 20),
        )

    override val sidebarEntries =
        listOf(SidebarEntry("admin-users", "Users & groups", IconName.Users, "/admin/users", SidebarSection.Admin, order = 10))

    override val commands =
        listOf(
            Command(
                "admin.users.pending",
                "Review pending users",
                { Nav.go("/admin/users") },
                IconName.User,
                keywords = listOf("approve", "sign-ups", "accounts"),
                visible = { it.isAdmin },
            ),
            Command(
                "admin.groups.defaults",
                "Edit default permissions",
                { Nav.go(groupsPath(DEFAULTS_ID)) },
                IconName.Shield,
                keywords = listOf("permissions", "groups", "access"),
                visible = { it.isAdmin },
            ),
        )
}
