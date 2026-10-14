package atrium.app

import atrium.core.auth.SessionStatus
import atrium.core.nav.Location
import atrium.core.session.AuthStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class RouteMatchTest {
    @Test
    fun paramsAndLiterals() {
        assertEquals(mapOf("id" to "abc"), RouteMatch.match("/c/:id", "/c/abc"))
        assertEquals(emptyMap(), RouteMatch.match("/", "/"))
        assertEquals(emptyMap(), RouteMatch.match("/notes", "/notes/"))
        assertNull(RouteMatch.match("/c/:id", "/c"))
        assertNull(RouteMatch.match("/c/:id", "/c/a/b"))
        assertEquals(mapOf("id" to "a b"), RouteMatch.match("/c/:id", "/c/a%20b"))
    }

    @Test
    fun splat() {
        assertEquals(mapOf("*" to "a/b"), RouteMatch.match("/files/*", "/files/a/b"))
        assertEquals(mapOf("*" to ""), RouteMatch.match("/files/*", "/files"))
    }

    @Test
    fun specificRoutesWin() {
        val routes = listOf("/workspace/models/:id" to "detail", "/workspace/models/new" to "new", "/workspace/*" to "any")
        assertEquals("new", RouteMatch.best(routes, "/workspace/models/new")?.first)
        assertEquals("detail", RouteMatch.best(routes, "/workspace/models/x")?.first)
        assertEquals("any", RouteMatch.best(routes, "/workspace/other")?.first)
        assertNull(RouteMatch.best(routes, "/nope"))
    }
}

class ShortcutsTest {
    @Test
    fun parseAndMatch() {
        val c = KeyCombo.parse("Mod+Shift+O")
        assertTrue(c.mod && c.shift && !c.alt)
        assertTrue(c.matches("O", ctrl = true, meta = false, shift = true, alt = false, mac = false))
        assertTrue(c.matches("o", ctrl = false, meta = true, shift = true, alt = false, mac = true))
        assertFalse(c.matches("o", ctrl = true, meta = false, shift = false, alt = false, mac = false))
        assertFalse(c.matches("o", ctrl = false, meta = true, shift = true, alt = false, mac = false))
        val slash = KeyCombo.parse("Mod+/")
        assertTrue(slash.matches("/", ctrl = true, meta = false, shift = false, alt = false, mac = false))
        val esc = KeyCombo.parse("Escape")
        assertTrue(esc.matches("Escape", ctrl = false, meta = false, shift = false, alt = false, mac = false))
        assertFalse(esc.matches("Escape", ctrl = true, meta = false, shift = false, alt = false, mac = false))
    }
}

class DecideScreenTest {
    private val user = RouteDef("/notes", "Notes", react.FC { })
    private val admin = RouteDef("/admin", "Admin", react.FC { }, access = Access.Admin)
    private val guest = RouteDef("/auth", "Sign in", react.FC { }, access = Access.Guest)
    private val public = RouteDef("/licences", "Licences", react.FC { }, access = Access.Public)
    private val none = RouteParams(emptyMap())

    @Test
    fun signedOutGoesToAuthWithRedirect() {
        val s = decideScreen(Location("/notes", "?x=1"), user to none, SessionStatus.SignedOut, false, false)
        assertEquals(Screen.Redirect("/auth?redirect=%2Fnotes%3Fx%3D1"), s)
        assertEquals(Screen.Redirect("/auth"), decideScreen(Location("/"), user to none, SessionStatus.SignedOut, false, false))
        assertEquals(Screen.Redirect("/auth?redirect=%2Fnope"), decideScreen(Location("/nope"), null, SessionStatus.SignedOut, false, false))
    }

    @Test
    fun guestPagesSendSignedInUsersOn() {
        assertEquals(Screen.Redirect("/c/1"), decideScreen(Location("/auth", "?redirect=%2Fc%2F1"), guest to none, SessionStatus.SignedIn, false, false))
        assertEquals(Screen.Redirect("/"), decideScreen(Location("/auth", "?redirect=https%3A%2F%2Fevil"), guest to none, SessionStatus.SignedIn, false, false))
        assertEquals(Screen.Redirect("/"), decideScreen(Location("/auth", "?redirect=%2F%2Fevil"), guest to none, SessionStatus.SignedIn, false, false))
        assertTrue(decideScreen(Location("/auth"), guest to none, SessionStatus.SignedOut, false, false) is Screen.Page)
    }

    @Test
    fun accessRules() {
        assertTrue(decideScreen(Location("/licences"), public to none, SessionStatus.SignedOut, false, false) is Screen.Page)
        assertEquals(Screen.Forbidden, decideScreen(Location("/admin"), admin to none, SessionStatus.SignedIn, false, false))
        assertTrue(decideScreen(Location("/admin"), admin to none, SessionStatus.SignedIn, true, false) is Screen.Page)
        assertEquals(Screen.Pending, decideScreen(Location("/notes"), user to none, SessionStatus.SignedIn, false, true))
        assertEquals(Screen.NotFound, decideScreen(Location("/nope"), null, SessionStatus.SignedIn, false, false))
    }

    @Test
    fun featureAndPermissionGuards() {
        val notes = RouteDef("/notes", "Notes", react.FC { }, feature = "notes")
        val models = RouteDef("/workspace/models", "Models", react.FC { }, permission = "workspace.models")
        val at = { r: RouteDef -> Location(r.path) }
        assertEquals(Screen.NotFound, decideScreen(at(notes), notes to none, AuthStatus.SignedIn, false, false, mapOf("notes" to false)))
        assertTrue(decideScreen(at(notes), notes to none, AuthStatus.SignedIn, false, false, mapOf("notes" to true)) is Screen.Page)
        assertEquals(Screen.Forbidden, decideScreen(at(models), models to none, AuthStatus.SignedIn, false, false, permissions = mapOf("workspace.models" to false)))
        assertTrue(decideScreen(at(models), models to none, AuthStatus.SignedIn, false, false, permissions = mapOf("workspace.models" to true)) is Screen.Page)
        assertEquals(Screen.Redirect("/auth?redirect=%2Fnotes"), decideScreen(at(notes), notes to none, AuthStatus.SignedOut, false, false))
        assertEquals(Screen.Pending, decideScreen(at(notes), notes to none, AuthStatus.SignedIn, false, true))
    }
}

class PaletteTest {
    @Test
    fun matchesEveryWord() {
        val item = PaletteItem("x", "Go to Notes", null, listOf("open"), null) {}
        assertTrue(paletteMatches(item, "notes"))
        assertTrue(paletteMatches(item, "go NOTES"))
        assertTrue(paletteMatches(item, "open"))
        assertTrue(paletteMatches(item, ""))
        assertFalse(paletteMatches(item, "notes settings"))
    }
}

/** The registry is the contract the parallel feature tasks rely on: check it is consistent. */
class RegistryTest {
    private val manifest =
        listOf(
            "chat-thread",
            "message-render",
            "composer",
            "sidebar",
            "auth-screens",
            "settings-account",
            "share",
            "knowledge",
            "notes",
            "workspace-models",
            "prompts-tools",
            "skills",
            "memories-voice",
            "images",
            "admin-users-groups",
            "admin-connections-models",
            "admin-settings",
            "channels",
            "calendar",
            "automations",
            "notifications",
            "telemetry",
            "evaluations",
        )

    @Test
    fun everyManifestFeatureIsRegisteredOnce() {
        assertEquals(manifest, Registry.features.map { it.id })
    }

    @Test
    fun routesAreUnique() {
        val paths = Registry.routes.map { it.path }
        assertEquals(paths.toSet().size, paths.size, "duplicate route paths: $paths")
        // Every feature's routes, active or not, must not collide with each other or the shell's own.
        val all = Registry.features.flatMap { it.routes }.map { it.path } + Builtins.routes.map { it.path }
        assertEquals(all.toSet().size, all.size, "duplicate route paths: $all")
    }

    @Test
    fun fallbacksStandInUntilAFeatureServesThePath() {
        for (f in Builtins.fallbackRoutes) {
            val served = Registry.active.any { a -> a.routes.any { it.path == f.path } }
            val resolved = Registry.resolve(f.path.replace(":id", "x"))?.first
            if (served) assertTrue(resolved !== f) else assertTrue(resolved === f, f.path)
        }
    }

    @Test
    fun sidebarEntriesPointAtRoutes() {
        val all = Registry.features.flatMap { it.routes } + Builtins.routes + Builtins.fallbackRoutes
        val candidates = all.map { it.path to it }
        for (f in Registry.features) {
            for (e in f.sidebarEntries) {
                val resolved = RouteMatch.best(candidates, e.href) ?: fail("${f.id}: sidebar entry ${e.id} -> ${e.href} has no route")
                assertNotNull(resolved.first)
            }
        }
        val ids = Registry.features.flatMap { it.sidebarEntries }.map { it.id }
        assertEquals(ids.toSet().size, ids.size, "duplicate sidebar entry ids")
    }

    @Test
    fun tabIdsAreUnique() {
        val settings = Registry.features.flatMap { it.settingsTabs }.map { it.id }
        assertEquals(settings.toSet().size, settings.size)
        val admin = Registry.features.flatMap { it.adminTabs }.map { it.id }
        assertEquals(admin.toSet().size, admin.size)
        for (id in admin) assertNotNull(Registry.resolve("/admin/$id"))
        // The shell's own sidebar tabs are `chats` and `workspace`; feature tabs come after them.
        val side = Registry.features.flatMap { it.sidebarTabs }.map { it.id } + listOf("chats", "workspace")
        assertEquals(side.toSet().size, side.size, "duplicate sidebar tab ids: $side")
    }

    @Test
    fun shortcutsDoNotCollide() {
        val keys = (Builtins.shortcuts + Registry.features.flatMap { it.shortcuts }).map { KeyCombo.parse(it.keys) }
        assertEquals(keys.toSet().size, keys.size, "two shortcuts share a key combination")
    }

    @Test
    fun deepLinksResolve() {
        assertEquals("/c/:id", Registry.resolve("/c/123")?.first?.path)
        assertEquals("/", Registry.resolve("/")?.first?.path)
        assertEquals("/auth", Registry.resolve("/auth")?.first?.path)
        assertTrue(Registry.features.any { f -> f.routes.any { it.path == "/s/:id" } }, "the share feature declares /s/:id")
        assertEquals("/settings/:tab", Registry.resolve("/settings/account")?.first?.path)
        // Admin tabs keep their sub-pages inside the frame.
        val (adminTab, adminParams) = Registry.resolve("/admin/usage/users/42") ?: fail("admin sub-page")
        assertEquals("/admin/:tab/*", adminTab.path)
        assertEquals("usage", adminParams["tab"])
        assertEquals("users/42", adminParams["*"])
        assertEquals("/admin/:tab/*", Registry.resolve("/admin/users")?.first?.path)
        assertNull(Registry.resolve("/definitely/not/here"))
    }
}
