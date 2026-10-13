package atrium.features.adminusersgroups

import atrium.core.api.ApiJson
import atrium.core.api.jsonObject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdminModelsTest {
    @Test
    fun decodesTheUserListPage() {
        // contract/fixtures/users/list.json, "admin: default (created_at desc)" (one row)
        val page =
            ApiJson.decodeFromString(
                AdminUserPage.serializer(),
                """
                {"users": [{"id": "00000000-0000-0000-0000-000000000003", "email": "other@example.com", "username": null,
                  "role": "user", "name": "Other", "profile_image_url": "/user.png", "profile_banner_image_url": null,
                  "bio": null, "gender": null, "date_of_birth": null, "timezone": null, "presence_state": null,
                  "status_emoji": null, "status_message": null, "status_expires_at": null, "info": null, "settings": null,
                  "oauth": null, "scim": null, "last_active_at": 1700000200, "updated_at": 1700000200,
                  "created_at": 1700000200, "group_ids": ["a1000000-0000-0000-0000-000000000001"]}], "total": 4}
                """.trimIndent(),
            )
        assertEquals(4, page.total)
        val u = page.users.single()
        assertEquals("Other", u.name)
        assertEquals("user", u.role)
        assertEquals(1700000200L, u.createdAt)
        assertEquals(listOf("a1000000-0000-0000-0000-000000000001"), u.groupIds)
    }

    @Test
    fun decodesGroupsAndUserInfo() {
        // contract/fixtures/access/list.json (admin) and users/all.json
        val groups =
            ApiJson.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(Group.serializer()),
                """
                [{"id": "e1", "user_id": "u1", "name": "Engineering", "description": "Builders",
                  "data": {"config": {"share": "members"}}, "meta": null, "permissions": {"workspace": {"models": true}},
                  "created_at": 1700003000, "updated_at": 1700003000, "member_count": 2},
                 {"id": "e3", "user_id": "u1", "name": "Empty", "description": "", "data": null, "meta": null,
                  "permissions": null, "created_at": 1700003200, "updated_at": 1700003200, "member_count": 0}]
                """.trimIndent(),
            )
        assertEquals(2, groups[0].memberCount)
        assertTrue(PermissionTree.value(groups[0].permissions, "workspace", "models"))
        assertNull(groups[1].permissions)
        val all =
            ApiJson.decodeFromString(
                UserInfoPage.serializer(),
                """
                {"users": [{"status_emoji": null, "id": "p", "name": "Pending", "email": "p@x.com", "role": "pending",
                  "bio": null, "groups": [], "is_active": false}], "total": 1}
                """.trimIndent(),
            )
        assertEquals("pending", all.users.single().role)
    }

    @Test
    fun decodesAUsersChatList() {
        // contract/fixtures/chats-rest/list_user.json
        val rows =
            ApiJson.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(UserChat.serializer()),
                """
                [{"id": "c3", "title": "Gamma", "updated_at": 1700003000, "created_at": 1700003000, "last_read_at": null,
                  "snippet": null, "active": false, "archived": true}]
                """.trimIndent(),
            )
        assertEquals("Gamma", rows.single().title)
        assertTrue(rows.single().archived)
    }

    @Test
    fun encodesTheAddUserForm() {
        val body = ApiJson.encodeToJsonElement(AddUserForm.serializer(), AddUserForm("Ann", "a@b.co", "pw", "user")).jsonObject
        assertEquals(setOf("name", "email", "password", "role"), body.keys)
    }
}

class UserSortTest {
    @Test
    fun headersFlipTheirOwnColumnAndStartOthersNaturally() {
        val start = UserSort()
        assertEquals("created_at:desc", start.key())
        val byName = start.toggle(UserSortColumn.Name)
        assertEquals(UserSort(UserSortColumn.Name, ascending = true), byName)
        assertEquals(UserSort(UserSortColumn.Name, ascending = false), byName.toggle(UserSortColumn.Name))
        val byActive = byName.toggle(UserSortColumn.LastActive)
        assertEquals("last_active_at:desc", byActive.key())
    }

    @Test
    fun ariaSortFollowsTheColumn() {
        val s = UserSort(UserSortColumn.Email, ascending = true)
        assertEquals("ascending", s.ariaSort(UserSortColumn.Email))
        assertEquals("none", s.ariaSort(UserSortColumn.Name))
        assertEquals("descending", s.copy(ascending = false).ariaSort(UserSortColumn.Email))
    }

    @Test
    fun selectOptionsRoundTrip() {
        assertEquals(UserSortColumn.entries.size * 2, UserSort.options.size)
        for ((value, _) in UserSort.options) assertEquals(value, UserSort.parse(value).key())
        assertEquals("Name, A to Z", UserSort.options.first { it.first == "name:asc" }.second)
        assertEquals("Joined, newest first", UserSort.options.first { it.first == "created_at:desc" }.second)
        assertEquals(UserSort(), UserSort.parse("nonsense"))
    }
}

class UserPagingTest {
    @Test
    fun pagesOfThirty() {
        assertEquals(1, UserPaging.pageCount(0))
        assertEquals(1, UserPaging.pageCount(30))
        assertEquals(2, UserPaging.pageCount(31))
        val rows = (1..65).toList()
        assertEquals((31..60).toList(), UserPaging.slice(rows, 2))
        assertEquals(listOf(61, 62, 63, 64, 65), UserPaging.slice(rows, 3))
        assertEquals(emptyList(), UserPaging.slice(rows, 9))
        assertEquals((1..30).toList(), UserPaging.slice(rows, 0))
    }

    @Test
    fun rangeLabels() {
        assertEquals("1–30 of 75", UserPaging.rangeLabel(1, 30, 75))
        assertEquals("61–75 of 75", UserPaging.rangeLabel(3, 15, 75))
        assertEquals("", UserPaging.rangeLabel(1, 0, 0))
    }

    @Test
    fun roleCountsListEveryRole() {
        val counts =
            UserPaging.roleCounts(
                listOf(UserInfo("a", role = "admin"), UserInfo("b", role = "pending"), UserInfo("c", role = "pending")),
            )
        assertEquals(mapOf("admin" to 1, "user" to 0, "pending" to 2), counts)
        assertEquals(listOf("admin", "user", "pending"), counts.keys.toList())
    }
}

class UserFormsTest {
    private val original = AdminUser("u1", name = "Ann", email = "ann@example.com", role = "user")

    @Test
    fun addFormNeedsEverything() {
        assertEquals(setOf("name", "email", "password"), UserForms.addErrors(" ", "", "").keys)
        assertEquals(setOf("email"), UserForms.addErrors("Ann", "ann@", "pw").keys)
        assertTrue(UserForms.addErrors("Ann", " ann@example.com ", "pw").isEmpty())
    }

    @Test
    fun passwordsOverSeventyTwoBytesAreRefused() {
        assertNotNull(UserForms.passwordError("x".repeat(73), required = false))
        // multi-byte characters count as bytes
        assertNotNull(UserForms.passwordError("é".repeat(37), required = false))
        assertNull(UserForms.passwordError("x".repeat(72), required = true))
        assertNull(UserForms.passwordError("", required = false))
    }

    @Test
    fun editSendsOnlyWhatChanged() {
        assertEquals(JsonObject(emptyMap()), UserForms.changes(original, "Ann", "ANN@example.com", "user", ""))
        assertEquals(
            jsonObject("name" to "Anna", "role" to "admin", "password" to "secret"),
            UserForms.changes(original, " Anna ", "ann@example.com", "admin", "secret"),
        )
        assertEquals(jsonObject("email" to "new@example.com"), UserForms.changes(original, "Ann", "new@example.com ", "user", ""))
    }

    @Test
    fun rolesHaveLabels() {
        assertEquals("Admin", Roles.label("admin"))
        assertEquals("Pending", Roles.plural("pending"))
        assertEquals("Moderator", Roles.label("moderator"))
    }
}

class PermissionTreeTest {
    // contract/fixtures/users/permissions.json shape, trimmed, plus a section and a key a newer server might add
    private val template =
        ApiJson
            .parseToJsonElement(
                """
                {"workspace": {"models": false, "knowledge": false, "prompts": true},
                 "chat": {"controls": true, "delete": true, "temporary_enforced": false},
                 "features": {"notes": true, "brand_new": false},
                 "labs": {"teleport": false, "limit": 5},
                 "settings": {"interface": true}}
                """.trimIndent(),
            ).jsonObject

    @Test
    fun sectionsInOurOrderWithLabels() {
        val sections = PermissionTree.sections(template)
        assertEquals(listOf("workspace", "chat", "features", "settings", "labs"), sections.map { it.key })
        val workspace = sections.first()
        assertEquals("Workspace", workspace.title)
        assertEquals(listOf("Build models", "Build knowledge bases", "Write prompts"), workspace.items.map { it.label })
        // unknown keys and sections get readable labels; non-boolean leaves are not switches
        assertEquals(
            "Brand new",
            sections
                .first { it.key == "features" }
                .items
                .last()
                .label,
        )
        val labs = sections.first { it.key == "labs" }
        assertEquals("Labs", labs.title)
        assertEquals(listOf("teleport"), labs.items.map { it.key })
    }

    @Test
    fun setAndCount() {
        var tree = PermissionTree.set(template, "workspace", "models", true)
        assertTrue(PermissionTree.value(tree, "workspace", "models"))
        assertFalse(PermissionTree.value(template, "workspace", "models"))
        assertEquals(5, PermissionTree.countOn(template, template))
        tree = PermissionTree.setAll(tree, template, "chat", false)
        assertFalse(PermissionTree.value(tree, "chat", "controls"))
        assertFalse(PermissionTree.value(tree, "chat", "delete"))
        // the non-boolean leaf is untouched
        tree = PermissionTree.setAll(tree, template, "labs", true)
        assertEquals(JsonPrimitive(5), (tree["labs"] as JsonObject)["limit"])
        assertTrue(PermissionTree.value(tree, "labs", "teleport"))
        assertFalse(PermissionTree.value(tree, "nope", "missing"))
    }

    @Test
    fun groupsAreCompletedWithSwitchesOff() {
        val group = jsonObject("workspace" to mapOf("models" to true), "custom" to mapOf("x" to 1))
        val full = PermissionTree.completeForGroup(group, template)
        assertTrue(PermissionTree.value(full, "workspace", "models"))
        // a default that is on is still off for the group: groups only add
        assertFalse(PermissionTree.value(full, "workspace", "prompts"))
        assertFalse(PermissionTree.value(full, "chat", "delete"))
        assertEquals(JsonPrimitive(5), (full["labs"] as JsonObject)["limit"])
        // the group's own extra keys survive
        assertEquals(JsonPrimitive(1), (full["custom"] as JsonObject)["x"])
        assertEquals(PermissionTree.completeForGroup(null, template), PermissionTree.completeForGroup(PermissionTree.empty(), template))
        assertEquals(1, PermissionTree.countOn(full, template))
    }

    @Test
    fun sameSwitchesIgnoresMissingVersusOff() {
        val a = PermissionTree.completeForGroup(null, template)
        assertTrue(PermissionTree.sameSwitches(a, PermissionTree.empty(), template))
        assertFalse(PermissionTree.sameSwitches(PermissionTree.set(a, "chat", "delete", true), a, template))
    }
}
