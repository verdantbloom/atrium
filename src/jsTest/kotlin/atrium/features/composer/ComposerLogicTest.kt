package atrium.features.composer

import atrium.core.conversation.DraftAttachment
import atrium.core.server.ApiProblem
import atrium.core.server.ChatFeatures
import atrium.core.server.FileAttachment
import atrium.core.server.FileStatus
import atrium.core.server.KnowledgeAttachment
import atrium.core.server.Model
import atrium.core.server.Prompt
import atrium.core.server.ServerJson
import atrium.core.server.ToolCatalog
import atrium.core.server.WebPageAttachment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TriggerTest {
    @Test
    fun slashAtTheStartOpensPrompts() {
        assertEquals(Trigger(Trigger.Kind.Prompt, "", 0, 1), ComposerLogic.findTrigger("/", 1))
        assertEquals(Trigger(Trigger.Kind.Prompt, "sum", 0, 4), ComposerLogic.findTrigger("/sum", 4))
        // At the start of a later line too.
        assertEquals(Trigger(Trigger.Kind.Prompt, "x", 6, 8), ComposerLogic.findTrigger("hello\n/x", 8))
    }

    @Test
    fun slashInsideASentenceOrPathIsText() {
        assertNull(ComposerLogic.findTrigger("see /etc", 8))
        assertNull(ComposerLogic.findTrigger("a/b", 3))
        assertNull(ComposerLogic.findTrigger("/usr/bin", 8))
    }

    @Test
    fun hashAfterWhitespaceOpensKnowledge() {
        assertEquals(Trigger(Trigger.Kind.Knowledge, "", 0, 1), ComposerLogic.findTrigger("#", 1))
        assertEquals(Trigger(Trigger.Kind.Knowledge, "doc", 4, 8), ComposerLogic.findTrigger("use #doc", 8))
        assertNull(ComposerLogic.findTrigger("issue#12", 8))
        assertNull(ComposerLogic.findTrigger("##", 2))
    }

    @Test
    fun onlyTheTokenAtTheCaretCounts() {
        // Caret after a space: no token.
        assertNull(ComposerLogic.findTrigger("#doc ", 5))
        // Caret in the middle of "#document": the query is what is before the caret.
        assertEquals("doc", ComposerLogic.findTrigger("#document", 4)?.query)
        assertNull(ComposerLogic.findTrigger("", 0))
        assertNull(ComposerLogic.findTrigger("abc", 9))
    }

    @Test
    fun replaceTriggerPutsTheCaretAfterTheInsertion() {
        val t = ComposerLogic.findTrigger("/sum and more", 4)!!
        assertEquals("Summarise this: and more" to 15, ComposerLogic.replaceTrigger("/sum and more", t, "Summarise this:"))
        val k = ComposerLogic.findTrigger("look at #rep please", 12)!!
        assertEquals("look at please" to 8, ComposerLogic.replaceTrigger("look at #rep please", k, ""))
    }
}

class EnterActionTest {
    private val send = ComposerLogic.EnterAction.Send
    private val newline = ComposerLogic.EnterAction.Newline

    @Test
    fun enterSendsShiftEnterAddsALine() {
        assertEquals(send, ComposerLogic.enterAction(sendWithEnter = true, shift = false, mod = false, touch = false))
        assertEquals(newline, ComposerLogic.enterAction(sendWithEnter = true, shift = true, mod = false, touch = false))
        assertEquals(send, ComposerLogic.enterAction(sendWithEnter = true, shift = false, mod = true, touch = false))
    }

    @Test
    fun sendWithEnterOff() {
        assertEquals(newline, ComposerLogic.enterAction(sendWithEnter = false, shift = false, mod = false, touch = false))
        assertEquals(send, ComposerLogic.enterAction(sendWithEnter = false, shift = false, mod = true, touch = false))
    }

    @Test
    fun touchScreensAddALine() {
        assertEquals(newline, ComposerLogic.enterAction(sendWithEnter = true, shift = false, mod = false, touch = true))
    }
}

private fun prompt(
    command: String,
    name: String,
    content: String = "x",
    active: Boolean = true,
): Prompt =
    ServerJson.decodeFromString(
        Prompt.serializer(),
        """{"id":"p-$command","command":"$command","name":"$name","content":"$content","tags":[],"active":$active,"owner":{"id":"u","name":"U","avatarUrl":null},"access":null,"myAccess":"read","liveVersionId":"v","version":1,"createdAt":"2026-10-14T07:00:00Z","updatedAt":"2026-10-14T07:00:00Z"}""",
    )

class PromptTest {
    @Test
    fun fillsKnownVariablesAndKeepsOthers() {
        val text = "Hi {{USER_NAME}}, today is {{ CURRENT_DATE }}. {{topic}} {{CLIPBOARD}}"
        val vars = mapOf("{{USER_NAME}}" to "Ann", "{{CURRENT_DATE}}" to "2026-10-14", "{{CLIPBOARD}}" to "copied")
        assertEquals("Hi Ann, today is 2026-10-14. {{topic}} copied", ComposerLogic.fillPrompt(text, vars))
    }

    @Test
    fun firstPlaceholderIsSelected() {
        assertEquals(6..14, ComposerLogic.firstPlaceholder("Write {{topic}} now"))
        assertNull(ComposerLogic.firstPlaceholder("nothing to fill"))
    }

    @Test
    fun matchesByCommandThenNameLiveOnly() {
        val list = listOf(prompt("summarise", "Summary"), prompt("standup", "Daily notes"), prompt("sum-old", "Old", active = false), prompt("x", "A summary"))
        assertEquals(listOf("standup", "summarise", "x"), ComposerLogic.matchPrompts(list, "").map { it.command })
        assertEquals(listOf("summarise", "x"), ComposerLogic.matchPrompts(list, "sum").map { it.command })
        assertEquals(listOf("standup"), ComposerLogic.matchPrompts(list, "DAILY").map { it.command })
    }

    @Test
    fun variablesTheClientFills() {
        val vars = promptVariables()
        for (k in listOf("{{USER_NAME}}", "{{USER_EMAIL}}", "{{USER_LANGUAGE}}", "{{USER_LOCATION}}", "{{CURRENT_DATE}}", "{{CURRENT_TIME}}", "{{CURRENT_DATETIME}}", "{{CURRENT_WEEKDAY}}", "{{CURRENT_TIMEZONE}}")) {
            assertTrue(k in vars, k)
        }
        assertTrue(Regex("""\d{4}-\d{2}-\d{2}""").matches(vars.getValue("{{CURRENT_DATE}}")))
        assertTrue(Regex("""\d{2}:\d{2}""").matches(vars.getValue("{{CURRENT_TIME}}")))
    }
}

private fun model(
    id: String,
    name: String = id,
    hidden: Boolean = false,
    webSearch: Boolean = true,
    code: Boolean = true,
    vision: Boolean = false,
    defaults: String = """{"webSearch":false,"imageGeneration":false,"codeInterpreter":false}""",
): Model =
    ServerJson.decodeFromString(
        Model.serializer(),
        """{"id":"$id","kind":"base","name":"$name","description":"A model","baseModelId":null,"connection":{"id":"c","kind":"openai","name":"Mock LLM","personal":false},"otherConnections":[],"upstreamId":"$id","ownedBy":"owc","owner":null,"tags":["fast"],"iconUrl":null,"enabled":true,"hidden":$hidden,"available":true,"unavailableReason":null,"overridden":false,"isDefault":false,"position":0,"capabilities":{"vision":$vision,"fileUpload":true,"fileContext":true,"webSearch":$webSearch,"imageGeneration":false,"codeInterpreter":$code,"citations":true,"statusUpdates":true,"builtinTools":true,"usage":true,"reasoning":false,"toolCalling":true},"defaultFeatures":$defaults,"params":null,"systemPrompt":null,"suggestions":[],"knowledgeIds":[],"toolServerIds":[],"builtinTools":null,"skillIds":[],"voice":null,"access":null,"accessInherited":true,"contextWindow":null,"contextWindowSource":"unknown","myAccess":"read","arena":null,"contextWindowTokens":null,"maxOutputTokens":null,"meta":{},"version":0,"createdAt":"2026-10-14T07:00:00Z","updatedAt":"2026-10-14T07:00:00Z"}""",
    )

class ModelPickerLogicTest {
    private val models = listOf(model("mock", "Mock"), model("mock-reasoner", "Mock Reasoner"), model("secret", "Hidden one", hidden = true))

    @Test
    fun recentFirstWithoutAQuery() {
        val s = ComposerLogic.modelSections(models, "", listOf("mock-reasoner", "gone"))
        assertEquals(listOf("mock-reasoner"), s.recent.map { it.id })
        assertEquals(listOf("mock"), s.all.map { it.id })
    }

    @Test
    fun searchMatchesEveryWordAndSkipsHidden() {
        assertEquals(listOf("mock-reasoner"), ComposerLogic.modelSections(models, "mock reason", emptyList()).all.map { it.id })
        assertEquals(listOf("mock", "mock-reasoner"), ComposerLogic.modelSections(models, "owc fast", emptyList()).all.map { it.id })
        assertTrue(ComposerLogic.modelSections(models, "hidden", emptyList()).all.isEmpty())
    }

    @Test
    fun recentListIsUniqueAndBounded() {
        assertEquals(listOf("b", "a", "c"), ComposerLogic.pushRecent(listOf("a", "b", "c"), "b"))
        assertEquals(2, ComposerLogic.pushRecent(listOf("a", "b"), "c", max = 2).size)
    }

    @Test
    fun pickReplacesOrTogglesUpToFour() {
        assertEquals(listOf("b"), ComposerLogic.pickModel(listOf("a"), "b", add = false))
        assertEquals(listOf("a", "b"), ComposerLogic.pickModel(listOf("a"), "b", add = true))
        assertEquals(listOf("a"), ComposerLogic.pickModel(listOf("a", "b"), "b", add = true))
        assertEquals(listOf("a"), ComposerLogic.pickModel(listOf("a"), "a", add = true), "the last one stays")
        assertEquals(listOf("a", "b", "c", "d"), ComposerLogic.pickModel(listOf("a", "b", "c", "d"), "e", add = true))
    }
}

class SwitchesTest {
    private val all = Gates(mapOf("web_search" to true, "code_interpreter" to true)) { true }

    @Test
    fun flagPermissionAndCapabilityMustAllAllow() {
        assertEquals(listOf(Switch.WebSearch, Switch.CodeInterpreter), ComposerLogic.switches(all, model("m")))
        assertEquals(listOf(Switch.CodeInterpreter), ComposerLogic.switches(all, model("m", webSearch = false)))
        assertEquals(listOf(Switch.WebSearch), ComposerLogic.switches(Gates(mapOf("web_search" to true)) { true }, model("m")))
        assertEquals(listOf(Switch.CodeInterpreter), ComposerLogic.switches(Gates(all.features) { it != "features.web_search" }, model("m")))
        assertTrue(ComposerLogic.switches(Gates(emptyMap()) { true }, null).isEmpty())
    }

    @Test
    fun explicitValuesWinOverTheModelsDefaults() {
        val m = model("m", defaults = """{"webSearch":true,"imageGeneration":false,"codeInterpreter":false}""")
        assertTrue(ComposerLogic.isOn(Switch.WebSearch, ChatFeatures(), m))
        assertFalse(ComposerLogic.isOn(Switch.WebSearch, ChatFeatures(webSearch = false), m))
        assertTrue(ComposerLogic.isOn(Switch.CodeInterpreter, ComposerLogic.set(ChatFeatures(), Switch.CodeInterpreter, true), m))
        assertFalse(ComposerLogic.isOn(Switch.CodeInterpreter, ChatFeatures(), null))
    }

    @Test
    fun switchesNoLongerOfferedAreCleared() {
        val f = ChatFeatures(webSearch = true, codeInterpreter = true, memory = false)
        assertEquals(ChatFeatures(codeInterpreter = true, memory = false), ComposerLogic.withoutStale(f, listOf(Switch.CodeInterpreter)))
        assertEquals(f, ComposerLogic.withoutStale(f, Switch.entries))
    }
}

class ToolsTest {
    private val catalog = ServerJson.decodeFromString(ToolCatalog.serializer(), TOOL_CATALOG).items

    @Test
    fun onlyToolsTheUserTurnsOnThemselves() {
        assertEquals(
            listOf("builtin:note_create", "builtin:calendar_list_events", "server:s1"),
            ComposerLogic.choosableTools(catalog, canChooseServers = true).map { it.id },
        )
        assertEquals(listOf("builtin:note_create", "builtin:calendar_list_events"), ComposerLogic.choosableTools(catalog, false).map { it.id })
    }

    @Test
    fun whyAToolIsOff() {
        assertNull(ComposerLogic.unavailableText(catalog[1]))
        assertEquals("You don't have permission to use it.", ComposerLogic.unavailableText(catalog[2]))
    }
}

class FilesTest {
    @Test
    fun imagesByTypeOrExtension() {
        assertTrue(ComposerLogic.isImage("image/png", "x"))
        assertFalse(ComposerLogic.isImage("image/svg+xml", "x.svg"))
        assertTrue(ComposerLogic.isImage(null, "photo.JPG"))
        assertFalse(ComposerLogic.isImage("application/pdf", "a.pdf"))
    }

    @Test
    fun limitsFromTheServer() {
        val files = listOf(ComposerLogic.Candidate("a.txt", 10.0), ComposerLogic.Candidate("empty.txt", 0.0), ComposerLogic.Candidate("big.pdf", 3e6), ComposerLogic.Candidate("b.exe", 5.0))
        val c = ComposerLogic.checkFiles(files, alreadyAttached = 0, maxBytes = 2.0 * 1024 * 1024, maxCount = null, allowedExtensions = listOf("txt", ".PDF"))
        assertEquals(listOf(0), c.accepted)
        assertEquals(listOf("empty.txt is empty.", "big.pdf is larger than 2 MB.", "b.exe: this type of file can't be attached."), c.errors)
        val many = ComposerLogic.checkFiles(List(3) { ComposerLogic.Candidate("f$it.txt", 1.0) }, alreadyAttached = 1, maxBytes = null, maxCount = 2)
        assertEquals(listOf(0), many.accepted)
        assertEquals(listOf("You can attach up to 2 files to a message."), many.errors)
    }

    @Test
    fun webAddresses() {
        assertEquals("https://example.org/a", ComposerLogic.webAddress("https://example.org/a"))
        assertEquals("http://localhost:8080/x", ComposerLogic.webAddress("http://localhost:8080/x"))
        assertNull(ComposerLogic.webAddress("example.org"))
        assertNull(ComposerLogic.webAddress("https://"))
        assertNull(ComposerLogic.webAddress("report"))
    }

    @Test
    fun attachmentPhasesAndStatusLines() {
        val up = DraftAttachment("l1", "a.pdf", 2048.0, "application/pdf", DraftAttachment.Status.Uploading, 0.42)
        assertEquals("uploading", phaseOf(up, null))
        assertEquals("Uploading 42%", statusText(up, null))
        val ready = up.copy(status = DraftAttachment.Status.Ready, attachment = FileAttachment(fileId = "f1", name = "a.pdf"))
        assertEquals("reading", phaseOf(ready, Reading(FileStatus.Processing)))
        assertEquals("Reading…", statusText(ready, Reading(FileStatus.Pending)))
        assertEquals("ready", phaseOf(ready, Reading(FileStatus.Ready)))
        assertEquals("2 KB", statusText(ready, Reading(FileStatus.Ready)))
        assertEquals("failed", phaseOf(ready, Reading(FileStatus.Failed, "The PDF is encrypted")))
        assertEquals("The PDF is encrypted", statusText(ready, Reading(FileStatus.Failed, "The PDF is encrypted")))
        val failed = up.copy(status = DraftAttachment.Status.Failed, error = ApiProblem(413, "payload_too_large", "Too large", "The file is larger than 1 MB."))
        assertEquals("The file is larger than 1 MB.", statusText(failed, null))
        assertEquals("Knowledge", statusText(DraftAttachment("k", "Physics", attachment = KnowledgeAttachment(knowledgeBaseId = "kb")), null))
        assertEquals("Web page, read when sent", statusText(DraftAttachment("w", "https://e.org", attachment = WebPageAttachment(url = "https://e.org")), null))
    }

    @Test
    fun sendingWaitsForDocumentsBeingRead() {
        val a = DraftAttachment("l1", "a.pdf", attachment = FileAttachment(fileId = "f1"))
        assertTrue(Attachments.reading(listOf(a), mapOf("f1" to Reading(FileStatus.Pending))))
        assertFalse(Attachments.reading(listOf(a), mapOf("f1" to Reading(FileStatus.Ready))))
        assertFalse(Attachments.reading(listOf(a), mapOf("f1" to Reading(FileStatus.Failed))))
        assertFalse(Attachments.reading(listOf(a), emptyMap()))
    }
}

private const val TOOL_CATALOG =
    """{"items":[
              {"id":"builtin:web_search","type":"builtin","name":"Search the web","description":null,"toolServerId":null,"serverKind":null,"gates":{"feature":"web_search","permission":"features.web_search","capability":null},"available":false,"unavailableReason":"feature_disabled","needsSignIn":false,"confirm":false,"toolCount":null},
              {"id":"builtin:note_create","type":"builtin","name":"Create a note","description":"Writes a note","toolServerId":null,"serverKind":null,"gates":{"feature":"notes","permission":"features.notes","capability":null},"available":true,"unavailableReason":null,"needsSignIn":false,"confirm":true,"toolCount":null},
              {"id":"builtin:calendar_list_events","type":"builtin","name":"Calendar","description":null,"toolServerId":null,"serverKind":null,"gates":{"feature":"calendar","permission":"features.calendar","capability":null},"available":false,"unavailableReason":"permission_denied","needsSignIn":false,"confirm":false,"toolCount":null},
              {"id":"builtin:image_generate","type":"builtin","name":"Create images","description":null,"toolServerId":null,"serverKind":null,"gates":{"feature":"image_generation","permission":null,"capability":null},"available":true,"unavailableReason":null,"needsSignIn":false,"confirm":false,"toolCount":null},
              {"id":"server:s1","type":"server","name":"Stamp office","description":"Stamps","toolServerId":"s1","serverKind":"openapi","gates":{"feature":null,"permission":null,"capability":null},"available":true,"unavailableReason":null,"needsSignIn":false,"confirm":true,"toolCount":1},
              {"id":"server:s1/stamp","type":"server_tool","name":"stamp","description":null,"toolServerId":"s1","serverKind":"openapi","gates":{"feature":null,"permission":null,"capability":null},"available":true,"unavailableReason":null,"needsSignIn":false,"confirm":true,"toolCount":null}
            ]}"""
