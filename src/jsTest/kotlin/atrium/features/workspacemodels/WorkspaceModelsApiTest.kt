package atrium.features.workspacemodels

import atrium.core.api.ApiJson
import atrium.core.api.SessionUser
import atrium.core.api.str
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Response shapes from contract/fixtures/models-workspace/*.json, contract/fixtures/access/*.json and
// contract/fixtures/users/all.json ("$any:int" placeholders replaced by numbers).
class WorkspaceModelsApiTest {
    private val listPage =
        """
        {"items": [
          {"id": "own", "user_id": "00000000-0000-0000-0000-000000000002", "base_model_id": "mock", "name": "Own",
           "params": {"system": "Hi {{chat.variables.name}}", "top_k": 3},
           "meta": {"background_image_url": null, "description": "mine", "i18n": null, "capabilities": null, "knowledge": null,
                    "tags": [{"name": "Work"}], "chat_variables_schema": {"fields": [{"key": "name", "type": "text", "required": false}]}},
           "access_grants": [], "is_active": true, "updated_at": 1700000100, "created_at": 1700000100,
           "user": {"id": "00000000-0000-0000-0000-000000000002", "name": "User", "role": "user", "email": "user@example.com"},
           "write_access": true},
          {"id": "pub", "user_id": "00000000-0000-0000-0000-000000000003", "base_model_id": "mock", "name": "Public", "params": {},
           "meta": {"background_image_url": null, "description": "pub", "i18n": null, "capabilities": null, "knowledge": null, "tags": [{"name": "fun"}]},
           "access_grants": [{"id": "a9100000-0000-0000-0000-000000000001", "resource_type": "model", "resource_id": "pub",
                              "principal_type": "user", "principal_id": "*", "permission": "read", "created_at": 1700000000}],
           "is_active": true, "updated_at": 1700000000, "created_at": 1700000000,
           "user": {"id": "00000000-0000-0000-0000-000000000003", "name": "Other", "role": "user", "email": "other@example.com"},
           "write_access": false},
          {"id": "off", "user_id": "00000000-0000-0000-0000-000000000001", "base_model_id": "mock", "name": "Off", "params": {},
           "meta": {"background_image_url": null, "description": "seeded", "i18n": null, "capabilities": null, "knowledge": null},
           "access_grants": [], "is_active": false, "updated_at": 1700000000, "created_at": 1700000000, "user": null, "write_access": false}
        ], "total": 3}
        """.trimIndent()

    @Test
    fun decodesAListPage() {
        val page = ApiJson.decodeFromString(ModelListPage.serializer(), listPage)
        assertEquals(3, page.total)
        assertEquals(listOf("own", "pub", "off"), page.items.map { it.id })
        val own = page.items[0]
        assertEquals("mock", own.baseModelId)
        assertEquals("User", own.user?.name)
        assertEquals(true, own.writeAccess)
        assertEquals(listOf("Work"), tagNames(own.meta?.get("tags")))
        val pub = page.items[1]
        assertEquals(false, pub.writeAccess)
        assertTrue(isPublic(pub.accessGrants))
        assertFalse(page.items[2].isActive)
        assertNull(page.items[2].user)
    }

    @Test
    fun decodesAModelRecord() {
        val m =
            ApiJson.decodeFromString(
                WorkspaceModel.serializer(),
                """
                {"id": "m1", "user_id": "00000000-0000-0000-0000-000000000003", "base_model_id": "mock", "name": "m1",
                 "params": {"system": "Be calm"},
                 "meta": {"profile_image_url": null, "background_image_url": null, "description": "one", "i18n": null, "capabilities": null,
                          "knowledge": null, "tags": [{"name": "x"}, {"name": "y"}], "extra": {"a": 1}},
                 "access_grants": [{"id": "a9100000-0000-0000-0000-000000000007", "resource_type": "model", "resource_id": "m1",
                                    "principal_type": "user", "principal_id": "00000000-0000-0000-0000-000000000002", "permission": "read",
                                    "created_at": 1700000000}],
                 "is_active": true, "updated_at": 1700000000, "created_at": 1700000000, "user": null, "write_access": true}
                """.trimIndent(),
            )
        assertEquals("Be calm", m.params?.get("system").str)
        assertEquals(1, m.accessGrants.size)
        assertEquals("user", m.accessGrants[0].principalType)
        assertEquals(1700000000L, m.updatedAt)
    }

    @Test
    fun decodesGroupsUsersKnowledgeAndTools() {
        val groups =
            ApiJson.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(GroupItem.serializer()),
                """[{"id": "e0000000-0000-0000-0000-000000000001", "user_id": "00000000-0000-0000-0000-000000000001", "name": "Engineering",
                     "description": "Builders", "data": {"config": {"share": "members"}}, "meta": null, "permissions": {"workspace": {"models": true}},
                     "created_at": 1700003000, "updated_at": 1700003000, "member_count": 2}]""",
            )
        assertEquals("Engineering", groups[0].name)
        assertEquals(2, groups[0].memberCount)
        val users =
            ApiJson.decodeFromString(
                UserSearchPage.serializer(),
                """{"users": [{"status_emoji": null, "status_message": null, "status_expires_at": null, "id": "00000000-0000-0000-0000-000000000003",
                   "name": "Other", "email": "other@example.com", "role": "user", "bio": null, "groups": [], "is_active": false}], "total": 4}""",
            )
        assertEquals("other@example.com", users.users[0].email)
        assertEquals(4, users.total)
        val kbs =
            ApiJson.decodeFromString(
                KnowledgePage.serializer(),
                """{"items": [{"id": "e0000000-0000-0000-0000-000000000001", "user_id": "u", "name": "Mine", "description": "first", "meta": null,
                   "access_grants": [], "created_at": 1700004000, "updated_at": 1700009000, "file_count": 2, "write_access": true}], "total": 5}""",
            )
        assertEquals("Mine", kbs.items[0].name)
        val tools = ApiJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(ToolItem.serializer()), """[{"id": "weather", "name": "Weather", "meta": {"description": "Forecasts"}}]""")
        assertEquals("Forecasts", tools[0].meta?.get("description").str)
    }

    @Test
    fun grantsAreSentWithoutStoredFields() {
        val body = grantsJson(listOf(AccessGrant(id = "x", principalType = "group", principalId = "g1", permission = "write")))
        assertEquals("""[{"principal_type":"group","principal_id":"g1","permission":"write"}]""", body.toString())
    }

    @Test
    fun permissionsFollowTheSessionUser() {
        val admin = SessionUser(id = "a", role = "admin")
        assertEquals(ModelPerms(true, true, true, true, true, true), ModelPerms.of(admin))
        assertEquals(ModelPerms(false, false, false, false, false, false), ModelPerms.of(null))
        val perms =
            ApiJson
                .parseToJsonElement(
                    """{"workspace": {"models": true, "models_import": false, "models_export": true},
                        "sharing": {"models": true, "public_models": false}, "access_grants": {"allow_users": true, "allow_groups": false}}""",
                ).jsonObject
        val user = SessionUser(id = "u", role = "user", permissions = perms)
        assertEquals(ModelPerms(create = true, import = false, export = true, sharePublic = false, shareUsers = true, shareGroups = false), ModelPerms.of(user))
    }

    @Test
    fun morePagesAppendWithoutDuplicates() {
        val a = WorkspaceModel("a")
        val b = WorkspaceModel("b")
        val c = WorkspaceModel("c")
        assertEquals(listOf("a", "b", "c"), mergeRows(listOf(a, b), listOf(b, c)).map { it.id })
    }

    @Test
    fun editorPathsEncodeIds() {
        assertEquals("/workspace/models/edit/org%2Fmodel%3Alatest", editorPath("org/model:latest"))
    }
}
