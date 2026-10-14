package atrium.features.adminusersgroups

import atrium.core.server.ApiProblem
import atrium.core.server.FieldError
import atrium.core.server.GroupSource
import atrium.core.server.PermissionCatalog
import atrium.core.server.ScimSettings
import atrium.core.server.ServerJson
import atrium.core.server.User
import atrium.core.server.UserRole
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdminUsersGroupsTest {
    private val catalog =
        ServerJson.decodeFromString(
            PermissionCatalog.serializer(),
            """
            {"sections": [{"id": "workspace", "label": "Workspace", "description": "Build things"},
                          {"id": "chat", "label": "Chat", "description": ""}],
             "items": [
               {"key": "workspace.models", "section": "workspace", "label": "Build models", "description": "d", "builtInDefault": false, "requires": []},
               {"key": "workspace.prompts", "section": "workspace", "label": "Prompts", "description": "d", "builtInDefault": true, "requires": []},
               {"key": "chat.controls", "section": "chat", "label": "Chat controls", "description": "d", "builtInDefault": true, "requires": []},
               {"key": "chat.system_prompt", "section": "chat", "label": "System prompt", "description": "d", "builtInDefault": true, "requires": ["chat.controls", "feature:api_keys"]},
               {"key": "future.thing", "section": "future_stuff", "label": "Later", "description": "", "builtInDefault": false, "requires": []}
             ]}
            """.trimIndent(),
        )

    private fun user(
        role: String = "user",
        locale: String? = null,
    ) = ServerJson.decodeFromString(
        User.serializer(),
        """{"id":"u1","email":"dana@example.com","name":"Dana Reyes","avatarUrl":null,"role":"$role","active":true,"source":"local","hasPassword":true,
           "locale":${locale?.let { "\"$it\"" } ?: "null"},"groups":[],"groupCount":0,"lastActiveAt":null,"createdAt":"2026-10-01T00:00:00Z","updatedAt":"2026-10-01T00:00:00Z"}""",
    )

    @Test
    fun sortParamsRoundTripAndToggle() {
        assertEquals("-createdAt", UserSort().param)
        val byName = UserSort().toggle(UserSortColumn.Name)
        assertEquals("name", byName.param)
        assertEquals("-name", byName.toggle(UserSortColumn.Name).param)
        assertEquals("-lastActiveAt", byName.toggle(UserSortColumn.LastActive).param, "dates start newest first")
        assertEquals(byName, UserSort.parse("name"))
        assertEquals(UserSort(), UserSort.parse("bogus"))
        assertEquals("ascending", byName.ariaSort(UserSortColumn.Name))
        assertEquals("none", byName.ariaSort(UserSortColumn.Email))
        assertEquals(10, UserSort.options.size)
    }

    @Test
    fun offsetPaging() {
        assertEquals(3, UserPaging.pageCount(75))
        assertEquals(1, UserPaging.pageCount(0))
        assertEquals(60, UserPaging.offset(3))
        assertEquals("31–60 of 75", UserPaging.rangeLabel(2, 30, 75))
        assertEquals("", UserPaging.rangeLabel(1, 0, 0))
        assertNull(UserPaging.query("d"), "one letter is not a search (q needs 2 characters)")
        assertEquals("da", UserPaging.query(" da "))
    }

    @Test
    fun activeNowIsThreeMinutes() {
        assertTrue(activeNow("2027-01-15T08:00:00Z", kotlin.js.Date.parse("2027-01-15T08:02:00Z")))
        assertFalse(activeNow("2027-01-15T08:00:00Z", kotlin.js.Date.parse("2027-01-15T08:04:00Z")))
        assertFalse(activeNow(null, kotlin.js.Date.parse("2027-01-15T08:04:00Z")))
    }

    @Test
    fun formsValidateAndOnlySendChanges() {
        assertEquals(setOf("name", "email", "password"), UserForms.addErrors("", "nope", "").keys)
        assertTrue(UserForms.editErrors("Dana", "dana@example.com", "").isEmpty())
        val c = UserForms.changes(user(), "Dana Reyes", "DANA@example.com", UserRole.Admin, "", "")
        assertNull(c.update.name)
        assertNull(c.update.email, "a change of letter case only is not a change")
        assertEquals(UserRole.Admin, c.update.role)
        assertNull(c.update.password)
        assertTrue(c.clear.isEmpty())
        val clearLocale = UserForms.changes(user(locale = "de"), "Dana Reyes", "dana@example.com", UserRole.User, "", "")
        assertEquals(setOf("locale"), clearLocale.clear)
        assertTrue(UserForms.changes(user(), "Dana Reyes", "dana@example.com", UserRole.User, "", "").isEmpty)
        assertEquals("de", UserForms.create("Dana", "d@x.io", "secret-password", UserRole.User, "de").locale)
    }

    @Test
    fun problemsInOurWords() {
        val self = ApiProblem(409, UserProblems.SELF_CHANGE, "Conflict")
        assertTrue(UserProblems.text(self).contains("your own"))
        assertEquals("email" to "Another account already uses this email address.", UserProblems.field(ApiProblem(409, UserProblems.EMAIL_TAKEN, "Conflict")))
        val transfer = ApiProblem(422, ApiProblem.VALIDATION_FAILED, "Invalid", errors = listOf(FieldError("transferTo", "not_allowed", "Pick an active user")))
        assertEquals("transferTo" to "Pick an active user", UserProblems.field(transfer))
        assertTrue(groupProblemText(ApiProblem(409, GroupProblems.MANAGED_EXTERNALLY, "Conflict")).contains("source"))
    }

    @Test
    fun catalogSectionsAndCounts() {
        val sections = Perms.sections(catalog)
        assertEquals(listOf("workspace", "chat", "future_stuff"), sections.map { it.id })
        assertEquals("Future stuff", sections.last().label)
        val set = mapOf("workspace.models" to true, "workspace.prompts" to false)
        assertEquals(1, Perms.countOn(set, Perms.allKeys(catalog)))
        assertEquals(mapOf("workspace.models" to true, "workspace.prompts" to true), Perms.withAll(set, sections[0].keys, true))
        assertEquals("Also needs “Chat controls” and the api keys feature", Perms.requiresText(catalog.items[3], catalog))
        assertNull(Perms.requiresText(catalog.items[0], catalog))
    }

    @Test
    fun permissionPatchesOnlyChangedKeys() {
        val keys = Perms.allKeys(catalog)
        val saved = mapOf("workspace.models" to true, "chat.controls" to false)
        val draft = mapOf("workspace.models" to false, "chat.controls" to false, "workspace.prompts" to true)
        assertEquals(mapOf("workspace.models" to false, "workspace.prompts" to true), Perms.patch(saved, draft, keys))
        assertTrue(Perms.same(saved, saved + ("chat.controls" to false), keys))
        assertFalse(Perms.same(saved, draft, keys))
    }

    @Test
    fun groupsAndMembers() {
        assertFalse(managedExternally(GroupSource.Manual))
        assertTrue(managedExternally(GroupSource.Scim))
        assertEquals("Single sign-on", groupSourceLabel(GroupSource.Oidc))
        val sel =
            MemberSelection()
                .toggle("a", true)
                .toggle("b", true)
                .toggle("c", true)
                .toggle("b", false)
        val (add, remove) = sel.split { it == "c" }
        assertEquals(listOf("a"), add)
        assertEquals(listOf("c"), remove)
    }

    @Test
    fun scimHelpers() {
        assertEquals("https://chat.example.com/scim/v2", Scim.baseUrl("https://chat.example.com/", "http://x"))
        assertEquals("http://127.0.0.1:22460/scim/v2", Scim.baseUrl(null, "http://127.0.0.1:22460"))
        assertTrue(Scim.looksLikeSecret("atscim_" + "a".repeat(43)))
        assertFalse(Scim.looksLikeSecret("atscim_short"))
        assertNull(Scim.expiresAt(0))
        assertNotNull(Scim.expiresAt(30))
        assertTrue(Scim.expired("2020-01-01T00:00:00Z"))
        assertFalse(Scim.expired(null))
        val s =
            ServerJson.decodeFromString(
                ScimSettings.serializer(),
                """{"enabled":false,"deleteMode":"deactivate","defaultRole":"user","adoptAdmins":false,"version":0,"updatedAt":null,"updatedBy":null,"lockedFields":[]}""",
            )
        val form = Scim.Form.of(s)
        assertNull(Scim.patch(form, form))
        val p = Scim.patch(form, form.copy(enabled = true, deleteMode = "delete"))
        assertEquals(true, p?.enabled)
        assertEquals("delete", p?.deleteMode)
        assertNull(p?.defaultRole)
    }

    @Test
    fun rolesAndLocales() {
        assertEquals("Admins", Roles.plural(UserRole.Admin))
        assertEquals(listOf(UserRole.Admin, UserRole.User, UserRole.Pending), Roles.all)
        assertEquals("xx-YY", Locales.options("xx-YY").last().first)
        assertEquals(Locales.known, Locales.options("de"))
    }
}
