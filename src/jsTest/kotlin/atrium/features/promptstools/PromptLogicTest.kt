package atrium.features.promptstools

import atrium.core.server.AccessControl
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.EveryoneAccess
import atrium.core.server.PromptExport
import atrium.core.server.PromptExportItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PromptLogicTest {
    @Test
    fun commandsAreNormalisedLikeTheServer() {
        // PROMPT-4: a leading slash and surrounding spaces go; "/ Sum" keeps its space and is refused.
        assertEquals("sum", PromptLogic.normalizeCommand("/sum"))
        assertEquals("standup", PromptLogic.normalizeCommand("  /standup "))
        assertEquals(" Sum", PromptLogic.normalizeCommand("/ Sum"))
        assertNotNull(PromptLogic.commandError(PromptLogic.normalizeCommand("/ Sum")))
        assertNull(PromptLogic.commandError("sum"))
        assertNull(PromptLogic.commandError("a.b_c-9"))
        assertNotNull(PromptLogic.commandError(""))
        assertNotNull(PromptLogic.commandError("-start"))
        assertNotNull(PromptLogic.commandError("a".repeat(65)))
        assertNull(PromptLogic.commandError("a".repeat(64)))
    }

    @Test
    fun commandSuggestedFromName() {
        assertEquals("weekly-report", PromptLogic.commandFrom("Weekly report!"))
        assertEquals("v2.notes", PromptLogic.commandFrom("  v2.notes "))
        assertNull(PromptLogic.commandError(PromptLogic.commandFrom("Ünïcode & more")))
    }

    @Test
    fun variablesInOrderAndWhoFillsThem() {
        val vars = PromptLogic.variables("Hi {{USER_NAME}}, about {{ topic }} on {{CURRENT_DATE}} and {{topic}} {{}}")
        assertEquals(listOf("USER_NAME", "topic", "CURRENT_DATE"), vars.map { it.name })
        assertEquals(listOf(true, false, true), vars.map { it.auto })
    }

    @Test
    fun formValidation() {
        val errs = PromptForm(name = " ", command = "/ x", content = "").validate()
        assertEquals(setOf("name", "command", "content"), errs.keys)
        assertTrue(PromptForm(name = "A", command = "/a", content = "b").validate().isEmpty())
        assertEquals(setOf("versionNote"), PromptForm(name = "A", command = "a", content = "b", note = "n".repeat(501)).validate().keys)
    }

    @Test
    fun createBodyIsPrivateByDefault() {
        val body = PromptForm(name = " Standup ", command = "/standup", content = "Hi {{USER_NAME}}", tags = listOf("team")).toCreate(true)
        assertEquals("standup", body.command)
        assertEquals("Standup", body.name)
        assertEquals("Hi {{USER_NAME}}", body.content)
        assertNull(body.access)
        val shared =
            PromptForm(name = "A", command = "a", content = "b", access = AccessValue(EveryoneAccess.Read)).toCreate(true)
        assertEquals(EveryoneAccess.Read, shared.access?.everyone)
        assertNull(PromptForm(name = "A", command = "a", content = "b", access = AccessValue(EveryoneAccess.Read)).toCreate(false).access)
    }

    @Test
    fun updateBodyHasOnlyWhatChanged() {
        val p = prompt()
        val form = PromptForm.of(p)
        assertNull(form.toUpdate(p, withAccess = true), "nothing changed")
        // Tags only: no version, so no note either (PROMPT-5).
        val tagsOnly = form.copy(tags = listOf("team", "daily"), note = "ignored").toUpdate(p, withAccess = true)!!
        assertEquals(listOf("team", "daily"), tagsOnly.tags)
        assertNull(tagsOnly.content)
        assertNull(tagsOnly.versionNote)
        assertNull(tagsOnly.access)
        val content = form.copy(content = "v3", note = " third ").toUpdate(p, withAccess = true)!!
        assertEquals("v3", content.content)
        assertEquals("third", content.versionNote)
        assertNull(content.command)
        val off = form.copy(active = false).toUpdate(p, withAccess = false)!!
        assertEquals(false, off.active)
    }

    @Test
    fun onlyOwnersSendAccess() {
        val p = prompt()
        val form = PromptForm.of(p).copy(access = AccessValue(EveryoneAccess.Read, PromptForm.of(p).access.principals))
        assertNull(form.toUpdate(p, withAccess = false))
        val body = form.toUpdate(p, withAccess = true)!!
        assertEquals(EveryoneAccess.Read, body.access?.everyone)
        assertEquals(listOf(AccessGrant("group", "g1", AccessLevel.Write)), body.access?.grants)
    }

    @Test
    fun tagsAreAddedOnceIgnoringCase() {
        assertEquals(listOf("team", "Daily"), TagLogic.add(listOf("team"), "Team, Daily ,"))
    }

    @Test
    fun importFilesAreChecked() {
        assertTrue(PromptFiles.parse("not json").isFailure)
        assertTrue(PromptFiles.parse("""{"format":"atrium.tool_servers.v1","items":[]}""").isFailure)
        assertTrue(PromptFiles.parse("""{"format":"atrium.prompts.v1","items":[]}""").isFailure)
        val ok = PromptFiles.parse("""{"format":"atrium.prompts.v1","items":[{"command":"standup","name":"S","content":"x","extra":1}]}""")
        assertEquals(
            "standup",
            ok
                .getOrThrow()
                .items
                .single()
                .command,
        )
    }

    @Test
    fun renamedCommandsAfterImport() {
        // PROMPT-13: a clashing command comes back as <command>-2.
        val sent =
            PromptExport(
                "atrium.prompts.v1",
                items = listOf(PromptExportItem("standup", "S", "x"), PromptExportItem("other", "O", "y")),
            )
        val created = listOf(prompt().copy(command = "standup-2"), prompt().copy(command = "other"))
        assertEquals(listOf("standup" to "standup-2"), PromptFiles.renamed(sent, created))
    }

    @Test
    fun accessFromRecordedPrompt() {
        val v = AccessLogic.fromControl(prompt().access)
        assertEquals(EveryoneAccess.None, v.everyone)
        assertEquals(listOf(Principal("group", "g1", "Support", AccessLevel.Write)), v.principals)
        assertEquals("1 group", AccessLogic.summary(prompt().access))
        assertEquals("Private", AccessLogic.summary(null))
        assertEquals(
            "Everyone can use, 1 person",
            AccessLogic.summary(AccessControl(EveryoneAccess.Read, listOf(AccessGrant("user", "u2", AccessLevel.Read)))),
        )
    }
}
