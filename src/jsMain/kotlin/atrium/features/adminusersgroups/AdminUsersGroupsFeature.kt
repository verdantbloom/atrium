package atrium.features.adminusersgroups

import atrium.app.AdminTab
import atrium.app.Command
import atrium.app.Feature
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.nav.Nav
import atrium.core.server.UserRole
import atrium.core.ui.IconName

/**
 * Feature `admin-users-groups`: Admin → Users (table, add, edit, approve, deactivate, delete with hand-over, sign-in
 * identities, read a user's chats), Admin → Groups (groups, their members and permissions, and the default
 * permissions everyone has) and Admin → Provisioning (SCIM settings and tokens), on Atrium API v1. Admins only: the
 * admin frame shows everyone else the shell's "Admins only" page.
 */
object AdminUsersGroupsFeature : Feature {
    override val id = "admin-users-groups"
    override val usesServerApi = true

    override val adminTabs =
        listOf(
            AdminTab("users", "Users", IconName.User, UsersTab, order = 10),
            AdminTab("groups", "Groups", IconName.Users, GroupsTab, order = 20),
            AdminTab("provisioning", "Provisioning", IconName.Lock, ScimTab, order = 25),
        )

    private val isAdmin: (atrium.core.server.Me) -> Boolean = { it.role == UserRole.Admin }

    override val sidebarEntries =
        listOf(
            SidebarEntry(
                "admin-users",
                "Users & groups",
                IconName.Users,
                "/admin/users",
                SidebarSection.Admin,
                order = 10,
                show = isAdmin,
            ),
        )

    override val commands =
        listOf(
            Command(
                "admin.users.pending",
                "Review pending users",
                { Nav.go("/admin/users?role=pending") },
                IconName.User,
                keywords = listOf("approve", "sign-ups", "accounts"),
                show = isAdmin,
            ),
            Command(
                "admin.groups.defaults",
                "Edit default permissions",
                { Nav.go(groupsPath(DEFAULTS_ID)) },
                IconName.Shield,
                keywords = listOf("permissions", "groups", "access"),
                show = isAdmin,
            ),
            Command(
                "admin.scim",
                "Set up SCIM provisioning",
                { Nav.go("/admin/provisioning") },
                IconName.Lock,
                keywords = listOf("scim", "provisioning", "identity provider", "tokens"),
                show = isAdmin,
            ),
        )
}
