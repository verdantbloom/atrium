package atrium.features.workspacemodels

import atrium.core.server.ApiProblem
import atrium.core.server.AudioTtsEngine
import atrium.core.server.AudioVoice
import atrium.core.server.FieldError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelFilesTest {
    @Test
    fun readsAnExportFile() {
        val file =
            """
            {"format":"atrium.models.v1","exportedAt":"2026-10-14T07:44:15.630Z","items":[
              {"id":"research-helper","name":"Research helper","baseModelId":"mock","tags":["work"],
               "params":{"temperature":0.3,"extra":{"foo":1}},"voice":{"voiceId":"af_heart","blend":null,"speed":1.1},
               "knowledgeIds":["k1"],"icon":null,"somethingNew":true}]}
            """.trimIndent()
        val export = parseImportFile(file)
        assertEquals(EXPORT_FORMAT, export.format)
        val item = export.items.single()
        assertEquals("research-helper", item.id)
        assertEquals(0.3, item.params?.temperature)
        assertEquals("af_heart", item.voice?.voiceId)
        assertEquals(listOf("k1"), item.knowledgeIds)
    }

    @Test
    fun acceptsABareListOrOneModel() {
        assertEquals(2, parseImportFile("""[{"id":"a","name":"A","baseModelId":"m"},{"id":"b","name":"B","baseModelId":"m"}]""").items.size)
        assertEquals("a", parseImportFile("""{"id":"a","name":"A","baseModelId":"m"}""").items.single().id)
    }

    @Test
    fun refusesWhatIsNotAnExport() {
        assertFailsWith<ImportProblem> { parseImportFile("not json") }
        assertFailsWith<ImportProblem> { parseImportFile("""{"hello":"world"}""") }
        assertFailsWith<ImportProblem> { parseImportFile("""{"format":"other.v2","items":[{"id":"a","name":"A","baseModelId":"m"}]}""") }
        assertFailsWith<ImportProblem> { parseImportFile("""[]""") }
        assertFailsWith<ImportProblem> { parseImportFile("""[{"id":"a"}]""") }
        val many = (1..501).joinToString(",", "[", "]") { """{"id":"m$it","name":"M","baseModelId":"m"}""" }
        assertFailsWith<ImportProblem> { parseImportFile(many) }
    }

    @Test
    fun exportFileNames() {
        assertEquals("atrium-models-2026-03-07.json", exportFileName(2026, 3, 7))
    }

    @Test
    fun iconsAreCheckedBeforeUploading() {
        assertNull(iconProblem("image/png", 1000.0))
        assertNull(iconProblem("image/webp", MAX_ICON_BYTES.toDouble()))
        assertTrue(iconProblem("application/pdf", 1000.0)!!.contains("PNG"))
        assertTrue(iconProblem("image/png", 3.0 * 1024 * 1024)!!.contains("2 MB"))
    }

    @Test
    fun problemFieldsMapToEditorFields() {
        assertEquals("params.temperature", fieldKey("params.temperature"))
        assertEquals("extra", fieldKey("params.extra.model"))
        assertEquals("knowledgeIds", fieldKey("knowledgeIds[2]"))
        assertEquals("toolServerIds", fieldKey("toolServerIds[0]"))
        assertEquals("access", fieldKey("access.grants[3]"))
        assertEquals("defaultFeatures", fieldKey("defaultFeatures.webSearch"))
        assertEquals("voice", fieldKey("voice.blend"))
        assertEquals("speed", fieldKey("voice.speed"))
        assertEquals("suggestions[1].title", fieldKey("suggestions[1].title"))
        assertEquals("baseModelId", fieldKey("baseModelId"))
        val problem =
            ApiProblem(
                422,
                "validation_failed",
                "Invalid",
                errors = listOf(FieldError("knowledgeIds[0]", "not_found", "No such knowledge base."), FieldError("knowledgeIds[1]", "not_found", "Second")),
            )
        assertEquals(mapOf("knowledgeIds" to "No such knowledge base."), fieldErrors(problem))
        assertEquals("Check the highlighted fields.", problemText(problem))
        assertEquals("id", fieldErrors(ApiProblem(409, "models.id_taken", "Taken")).keys.single())
        assertTrue(problemText(ApiProblem(403, "permission_denied", "No", raw = kotlinx.serialization.json.buildJsonObject { put("permission", kotlinx.serialization.json.JsonPrimitive("workspace.models")) })).contains("workspace.models"))
        assertTrue(problemText(ApiProblem(412, "version_mismatch", "Stale")).contains("Reload"))
    }

    @Test
    fun attachmentsThatNoLongerResolve() {
        val views = attachedViews(listOf("k1", "gone"), listOf(AttachOption("k1", "Style guide")), reader = false)
        assertEquals("Style guide", views[0].name)
        assertEquals("Not available any more", views[1].name)
        assertTrue(views[1].missing)
        assertEquals("Not shared with you", attachedViews(listOf("gone"), emptyList(), reader = true).single().name)
    }

    @Test
    fun voiceOptionsKeepAStoredVoiceTheListLacks() {
        val heart = AudioVoice("af_heart", "Heart", "en-US", "female", AudioTtsEngine("kokoro"), true, null)
        val sky = AudioVoice("af_sky", "Sky", "en-US", "female", AudioTtsEngine("kokoro"), false, "model_missing")
        val options = voiceOptions(listOf(heart, sky), "zz_old")
        assertEquals(listOf("", "zz_old", "af_heart", "af_sky"), options.map { it.value })
        assertEquals("Heart (en-US)", options[2].label)
        assertTrue(options[3].label.contains("not available now"))
        assertTrue(options[1].label.contains("not available any more"))
    }

    @Test
    fun listFiltersSearchFromTwoCharacters() {
        assertNull(ModelFilters(q = "r").query)
        assertEquals("re", ModelFilters(q = " re ").query)
        assertTrue(ModelFilters(tag = "work").filtered)
        assertTrue(!ModelFilters(q = "r").filtered)
    }
}
