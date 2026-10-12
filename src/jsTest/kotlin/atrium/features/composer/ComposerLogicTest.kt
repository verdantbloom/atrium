package atrium.features.composer

import atrium.core.api.ApiJson
import atrium.core.api.AppConfig
import atrium.core.api.FileItem
import atrium.core.api.FileMeta
import atrium.core.api.Model
import atrium.core.api.ModelInfo
import atrium.core.api.ModelMeta
import atrium.core.api.SessionUser
import atrium.core.api.jsonObject
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.seams.ComposerFile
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
        assertEquals(send, ComposerLogic.enterAction(ctrlEnterToSend = false, shift = false, mod = false, touch = false))
        assertEquals(newline, ComposerLogic.enterAction(ctrlEnterToSend = false, shift = true, mod = false, touch = false))
        assertEquals(send, ComposerLogic.enterAction(ctrlEnterToSend = false, shift = false, mod = true, touch = false))
    }

    @Test
    fun ctrlEnterSetting() {
        assertEquals(newline, ComposerLogic.enterAction(ctrlEnterToSend = true, shift = false, mod = false, touch = false))
        assertEquals(send, ComposerLogic.enterAction(ctrlEnterToSend = true, shift = false, mod = true, touch = false))
    }

    @Test
    fun touchScreensAddALine() {
        assertEquals(newline, ComposerLogic.enterAction(ctrlEnterToSend = false, shift = false, mod = false, touch = true))
    }
}

class PromptTest {
    private fun prompt(
        command: String,
        name: String,
    ) = PromptItem(id = command, command = command, name = name, content = "c")

    @Test
    fun fillsKnownVariablesAndKeepsOthers() {
        val vars = mapOf("{{USER_NAME}}" to "Ada", "{{CURRENT_DATE}}" to "2026-10-12")
        assertEquals(
            "Hi Ada, today is 2026-10-12. Topic: {{topic}}",
            ComposerLogic.fillPrompt("Hi {{USER_NAME}}, today is {{ CURRENT_DATE }}. Topic: {{topic}}", vars),
        )
    }

    @Test
    fun firstPlaceholderIsSelected() {
        assertEquals(10..18, ComposerLogic.firstPlaceholder("Write on: {{topic}} now"))
        assertNull(ComposerLogic.firstPlaceholder("nothing to fill"))
    }

    @Test
    fun matchesByCommandThenName() {
        val list = listOf(prompt("summarize", "Summary"), prompt("email", "Write an email"), prompt("resum", "Resume helper"))
        assertEquals(listOf("email", "resum", "summarize"), ComposerLogic.matchPrompts(list, "").map { it.command })
        // Prefix matches first.
        assertEquals(listOf("summarize", "resum"), ComposerLogic.matchPrompts(list, "su").map { it.command })
        assertEquals(listOf("email"), ComposerLogic.matchPrompts(list, "WRITE").map { it.command })
    }

    @Test
    fun legacyCommandsLoseTheirSlash() {
        assertEquals("old", PromptItem(command = "/old").slug)
        assertEquals("new", PromptItem(command = "new").slug)
    }
}

class ModelPickerLogicTest {
    private val models =
        listOf(
            Model("mock", ownedBy = "openai"),
            Model("mock-reasoner", ownedBy = "openai"),
            Model("hidden", info = ModelInfo(meta = ModelMeta(hidden = true))),
            Model("arena-model", name = "Arena Model", arena = true),
        )

    @Test
    fun recentFirstWithoutAQuery() {
        val s = ComposerLogic.modelSections(models, "", listOf("arena-model", "gone", "mock"))
        assertEquals(listOf("arena-model", "mock"), s.recent.map { it.id })
        assertEquals(listOf("mock-reasoner"), s.all.map { it.id })
        assertEquals(listOf("arena-model", "mock", "mock-reasoner"), s.flat.map { it.id })
    }

    @Test
    fun searchMatchesEveryWordAndSkipsHidden() {
        assertEquals(listOf("mock-reasoner"), ComposerLogic.modelSections(models, "reason open", emptyList()).flat.map { it.id })
        assertEquals(emptyList(), ComposerLogic.modelSections(models, "hidden", emptyList()).flat)
        assertEquals(listOf("arena-model"), ComposerLogic.modelSections(models, "ARENA", listOf("mock")).flat.map { it.id })
    }

    @Test
    fun recentListIsUniqueAndBounded() {
        assertEquals(listOf("b", "a", "c"), ComposerLogic.pushRecent(listOf("a", "b", "c"), "b"))
        assertEquals(listOf("x", "a", "b"), ComposerLogic.pushRecent(listOf("a", "b", "c"), "x", max = 3))
    }

    @Test
    fun pickReplacesOrToggles() {
        assertEquals(listOf("b"), ComposerLogic.pickModel(listOf("a"), "b", add = false))
        assertEquals(listOf("a", "b"), ComposerLogic.pickModel(listOf("a"), "b", add = true))
        assertEquals(listOf("b"), ComposerLogic.pickModel(listOf("a", "b"), "a", add = true))
        // The last model can't be removed.
        assertEquals(listOf("a"), ComposerLogic.pickModel(listOf("a"), "a", add = true))
    }

    @Test
    fun capabilitiesDefaultToAllowed() {
        assertTrue(ComposerLogic.capable(null, "vision"))
        assertTrue(ComposerLogic.capable(Model("m"), "vision"))
        val blind = Model("m", info = ModelInfo(meta = ModelMeta(capabilities = jsonObject("vision" to false, "web_search" to true))))
        assertFalse(ComposerLogic.capable(blind, "vision"))
        assertTrue(ComposerLogic.capable(blind, "web_search"))
    }
}

class FeatureToggleTest {
    private val config =
        ApiJson.decodeFromString(
            AppConfig.serializer(),
            """{"features":{"enable_web_search":true,"enable_code_interpreter":true}}""",
        )
    private val user =
        SessionUser(id = "u", role = "user", permissions = jsonObject("features" to mapOf("web_search" to true, "code_interpreter" to false)))

    @Test
    fun serverPermissionAndModelMustAllIndicate() {
        assertEquals(listOf("web_search"), ComposerLogic.featureToggles(config, user, null).map { it.feature })
        val admin = user.copy(role = "admin")
        assertEquals(listOf("web_search", "code_interpreter"), ComposerLogic.featureToggles(config, admin, null).map { it.feature })
        val noSearch = Model("m", info = ModelInfo(meta = ModelMeta(capabilities = jsonObject("web_search" to false))))
        assertEquals(listOf("code_interpreter"), ComposerLogic.featureToggles(config, admin, noSearch).map { it.feature })
        val off = ApiJson.decodeFromString(AppConfig.serializer(), """{"features":{"enable_web_search":false,"enable_code_interpreter":false}}""")
        assertEquals(emptyList(), ComposerLogic.featureToggles(off, admin, null))
        assertEquals(emptyList(), ComposerLogic.featureToggles(null, admin, null))
        assertEquals(emptyList(), ComposerLogic.featureToggles(config, null, null))
    }
}

class FileLogicTest {
    @Test
    fun imagesByTypeOrExtension() {
        assertTrue(ComposerLogic.isImage("image/png", "a.png"))
        assertTrue(ComposerLogic.isImage(null, "photo.JPG"))
        assertTrue(ComposerLogic.isImage("", "x.webp"))
        assertFalse(ComposerLogic.isImage("image/svg+xml", "logo.svg"))
        assertFalse(ComposerLogic.isImage("text/plain", "notes.txt"))
    }

    @Test
    fun limits() {
        val files = listOf(ComposerLogic.Candidate("a.txt", 10), ComposerLogic.Candidate("empty.txt", 0), ComposerLogic.Candidate("big.pdf", 3L * 1024 * 1024))
        val unlimited = ComposerLogic.checkFiles(files, 0, null, null)
        assertEquals(listOf(0, 2), unlimited.accepted)
        assertEquals(listOf("empty.txt is empty."), unlimited.errors)
        val small = ComposerLogic.checkFiles(files, 0, 2.0, null)
        assertEquals(listOf(0), small.accepted)
        assertEquals(listOf("empty.txt is empty.", "big.pdf is larger than 2 MB."), small.errors)
        val counted = ComposerLogic.checkFiles(listOf(ComposerLogic.Candidate("a", 1), ComposerLogic.Candidate("b", 1)), 2, null, 3)
        assertEquals(listOf(0), counted.accepted)
        assertEquals(listOf("You can attach up to 3 files."), counted.errors)
    }

    private val item =
        FileItem(
            id = "f1",
            filename = "notes.md",
            meta = FileMeta(name = "notes.md", contentType = "text/markdown", size = 23),
        )

    @Test
    fun documentRecordCarriesTheFile() {
        val r = ComposerLogic.fileRecord(item, image = false)
        assertEquals("file", r["type"].str)
        assertEquals("f1", r["id"].str)
        assertEquals("/api/v1/files/f1", r["url"].str)
        assertEquals("file-f1", r["collection_name"].str)
        assertEquals("notes.md", r["file"].obj?.get("filename").str)
        assertEquals("uploaded", r["status"].str)
    }

    @Test
    fun imageRecordPointsAtTheContent() {
        val r = ComposerLogic.fileRecord(item.copy(meta = FileMeta(name = "p.png", contentType = "image/png", size = 70)), image = true)
        assertEquals("image", r["type"].str)
        assertEquals("/api/v1/files/f1/content", r["url"].str)
        assertNull(r["file"])
    }

    @Test
    fun knowledgeRecordIsACollection() {
        val r = ComposerLogic.knowledgeRecord(KnowledgeItem("k1", "Handbook", "Policies"))
        assertEquals("collection", r["type"].str)
        assertEquals("k1", r["id"].str)
        assertEquals("Handbook", r["name"].str)
    }

    @Test
    fun attachmentStatusLine() {
        val f = ComposerFile("l", "a.txt", size = 2048)
        assertEquals("Uploading 0%", statusText(f, null))
        assertEquals("Uploading 42%", statusText(f, UploadPhase(0.425)))
        assertEquals("Reading…", statusText(f, UploadPhase(1.0, processing = true)))
        assertEquals("2 KB", statusText(f.copy(status = ComposerFile.Status.Ready), null))
        assertEquals("Too big", statusText(f.copy(status = ComposerFile.Status.Failed, error = "Too big"), null))
    }
}

/** The recorded responses (contract/fixtures) decode into the composer's models. */
class ComposerModelsTest {
    @Test
    fun promptList() {
        val json =
            """[{"id":"p1","command":"summarize","user_id":"u","name":"Summarize","content":"Summarize {{CLIPBOARD}}","data":{},
            "meta":{},"tags":[],"is_active":true,"version_id":"v","created_at":1,"updated_at":2,"access_grants":[]},
            {"id":"p2","command":"shared-write","user_id":"o","name":"C written","content":"mentions other","data":{},"meta":{},
            "tags":[],"is_active":false,"version_id":null,"created_at":1,"updated_at":1,"access_grants":[],"user":null,"write_access":true}]"""
        val list = ApiJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(PromptItem.serializer()), json)
        assertEquals(listOf("summarize", "shared-write"), list.map { it.command })
        assertFalse(list[1].isActive)
    }

    @Test
    fun knowledgeList() {
        val json =
            """{"items":[{"id":"e1","user_id":"u","name":"Mine","description":"first","meta":null,"access_grants":[],
            "created_at":1700004000,"updated_at":1700009000,"user":{"id":"u","name":"User","role":"user","email":"user@example.com"},
            "file_count":2,"write_access":true}],"total":5}"""
        val list = ApiJson.decodeFromString(KnowledgeList.serializer(), json)
        assertEquals(5, list.total)
        assertEquals("Mine", list.items[0].name)
        assertEquals(2, list.items[0].fileCount)
        assertEquals("2 files", KnowledgeSuggestion(list.items[0].copy(description = "")).detail)
    }

    @Test
    fun fileList() {
        val json =
            """{"items":[{"id":"f","user_id":"u","hash":"h","filename":"notes.md","data":{"status":"completed","error":null},
            "meta":{"name":"notes.md","content_type":"text/markdown","size":23,"file_hash":"h","data":{}},"created_at":1,"updated_at":2}],"total":1}"""
        val list = ApiJson.decodeFromString(FileList.serializer(), json)
        assertEquals(
            "notes.md",
            list.items
                .single()
                .meta.name,
        )
        assertEquals("23 B", FileSuggestion(list.items.single()).detail)
    }

    @Test
    fun toolList() {
        val json = """[{"id":"server:weather","name":"Weather","meta":{"description":"Forecasts"},"user":null}]"""
        val tools = ApiJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(ToolItem.serializer()), json)
        assertEquals("Weather", tools.single().name)
        assertEquals("Forecasts", tools.single().description)
    }
}
