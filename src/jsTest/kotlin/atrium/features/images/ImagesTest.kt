package atrium.features.images

import atrium.core.api.ApiError
import atrium.core.api.ApiJson
import atrium.core.api.AppConfig
import atrium.core.api.ChatMessage
import atrium.core.api.ConfigFeatures
import atrium.core.api.Model
import atrium.core.api.ModelInfo
import atrium.core.api.ModelMeta
import atrium.core.api.SessionUser
import atrium.core.api.jsonObject
import atrium.core.seams.ComposerFile
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Shapes from contract/fixtures/images/{generations,edit,models,config}.json and files/list.json. */
class ImagesModelsTest {
    @Test
    fun generationsResponse() {
        val json =
            """[{"id":"f1","url":"/api/v1/files/f1/content","name":"generated-image.png","content_type":"image/png"},
            {"id":"f2","url":"/api/v1/files/f2/content","name":"generated-image.png","content_type":"image/png"}]"""
        val images = ApiJson.decodeFromString(ListSerializer(GeneratedImage.serializer()), json)
        assertEquals(listOf("f1", "f2"), images.map { it.id })
        assertEquals("/api/v1/files/f2/content", images[1].url)
        assertEquals("image/png", images[0].contentType)
    }

    @Test
    fun modelsResponseAndNull() {
        val json = """[{"id":"dall-e-2","name":"DALL·E 2"},{"id":"gpt-image-1","name":"GPT-IMAGE 1"}]"""
        val models = ApiJson.decodeFromString(ListSerializer(ImageModelOption.serializer()).nullable, json)
        assertEquals(listOf("dall-e-2", "gpt-image-1"), models?.map { it.id })
        assertNull(ApiJson.decodeFromString(ListSerializer(ImageModelOption.serializer()).nullable, "null"))
    }

    @Test
    fun storedGeneratedFile() {
        val json =
            """{"items":[{"id":"f1","user_id":"u2","hash":null,"filename":"generated-image.png","data":{},
            "meta":{"name":"generated-image.png","content_type":"image/png","size":69,"file_hash":"b1",
            "data":{"model":"dall-e-2","prompt":"two cats","n":2,"size":"256x256","response_format":"b64_json"}},
            "created_at":1700000000,"updated_at":1700000000},
            {"id":"f9","filename":"notes.txt","meta":{"name":"notes.txt","content_type":"text/plain","size":11,"data":{}},
            "created_at":1700000001,"updated_at":1700000001}],"total":2}"""
        val page = ApiJson.decodeFromString(StoredFilePage.serializer(), json)
        assertEquals(2, page.total)
        assertTrue(ImagesLogic.isGenerated(page.items[0]))
        assertFalse(ImagesLogic.isGenerated(page.items[1]))
        assertEquals("two cats", ImagesLogic.promptOf(page.items[0].meta.data))
    }

    @Test
    fun formsLeaveOutUnsetFields() {
        val body = ApiJson.encodeToString(CreateImageForm.serializer(), CreateImageForm("a cat"))
        assertEquals("""{"prompt":"a cat"}""", body)
        val full = ApiJson.encodeToString(CreateImageForm.serializer(), CreateImageForm("x", n = 2, size = "256x256", negativePrompt = "dogs"))
        val o = ApiJson.parseToJsonElement(full).jsonObject
        assertEquals(JsonPrimitive("dogs"), o["negative_prompt"])
        assertEquals(JsonPrimitive(2), o["n"])
        val edit = ApiJson.encodeToString(EditImageForm.serializer(), EditImageForm(JsonPrimitive("f1"), "make it blue"))
        assertEquals("""{"image":"f1","prompt":"make it blue"}""", edit)
    }
}

class ImagesLogicTest {
    private fun config(on: Boolean) = AppConfig(features = ConfigFeatures(enableImageGeneration = on))

    private val admin = SessionUser("a", role = "admin")
    private val allowed = SessionUser("u", role = "user", permissions = jsonObject("features" to jsonObject("image_generation" to true)))
    private val denied = SessionUser("u", role = "user", permissions = jsonObject("features" to jsonObject("image_generation" to false)))

    @Test
    fun availability() {
        assertEquals(Availability.Off, ImagesLogic.availability(config(false), admin))
        assertEquals(Availability.Off, ImagesLogic.availability(null, admin))
        assertEquals(Availability.Off, ImagesLogic.availability(config(true), null))
        assertEquals(Availability.On, ImagesLogic.availability(config(true), admin))
        assertEquals(Availability.On, ImagesLogic.availability(config(true), allowed))
        assertEquals(Availability.NotAllowed, ImagesLogic.availability(config(true), denied))
    }

    @Test
    fun toggleRespectsModelCapability() {
        assertTrue(ImagesLogic.toggleOffered(config(true), allowed, Model("mock")))
        assertTrue(ImagesLogic.toggleOffered(config(true), allowed, null))
        val cannot = Model("m", info = ModelInfo(meta = ModelMeta(capabilities = jsonObject("image_generation" to false))))
        assertFalse(ImagesLogic.toggleOffered(config(true), allowed, cannot))
        assertFalse(ImagesLogic.toggleOffered(config(true), denied, Model("mock")))
        assertFalse(ImagesLogic.toggleOffered(config(false), admin, Model("mock")))
    }

    @Test
    fun editsOnlyReadyImages() {
        val ready = ComposerFile("1", "a.png", type = "image", status = ComposerFile.Status.Ready)
        val uploading = ready.copy(status = ComposerFile.Status.Uploading)
        val doc = ComposerFile("2", "a.pdf", type = "file", status = ComposerFile.Status.Ready)
        assertTrue(ImagesLogic.editsAttachment(listOf(doc, ready)))
        assertFalse(ImagesLogic.editsAttachment(listOf(doc, uploading)))
        assertFalse(ImagesLogic.editsAttachment(emptyList()))
    }

    @Test
    fun chatImages() {
        val text = ChatMessage("1", content = "hi")
        val doc = ChatMessage("2", files = JsonArray(listOf(jsonObject("type" to "file", "name" to "a.pdf"))))
        val generated = ChatMessage("3", role = "assistant", files = JsonArray(listOf(jsonObject("type" to "image", "url" to "/api/v1/files/f/content"))))
        val typed = ChatMessage("4", files = JsonArray(listOf(jsonObject("type" to "file", "content_type" to "image/jpeg"))))
        assertFalse(ImagesLogic.hasImages(listOf(text, doc)))
        assertTrue(ImagesLogic.hasImages(listOf(text, generated)))
        assertTrue(ImagesLogic.hasImages(listOf(typed)))
    }

    @Test
    fun fileIds() {
        assertEquals("abc-1", ImagesLogic.fileIdOf("/api/v1/files/abc-1/content"))
        assertEquals("abc-1", ImagesLogic.fileIdOf("http://host:8080/api/v1/files/abc-1/content?x=1"))
        assertNull(ImagesLogic.fileIdOf("/api/v1/files/abc-1"))
        assertNull(ImagesLogic.fileIdOf("data:image/png;base64,AAAA"))
        assertNull(ImagesLogic.fileIdOf("/api/v1/files/abc-1/content/extra"))
    }

    @Test
    fun promptsOfEveryEngine() {
        assertEquals("castle", ImagesLogic.promptOf(jsonObject("prompt" to "castle", "batch_size" to 2)))
        assertEquals(
            "imagen",
            ImagesLogic.promptOf(ApiJson.parseToJsonElement("""{"instances":{"prompt":"imagen"},"parameters":{"sampleCount":2}}""").jsonObject),
        )
        val gemini =
            ApiJson
                .parseToJsonElement(
                    """{"contents":[{"parts":[{"text":"gem edit"},{"inline_data":{"mime_type":"image/png","data":"iVBO"}}]}]}""",
                ).jsonObject
        assertEquals("gem edit", ImagesLogic.promptOf(gemini))
        val comfy = ApiJson.parseToJsonElement("""{"workflow":{"workflow":"{}"}}""").jsonObject
        assertNull(ImagesLogic.promptOf(comfy))
        assertNull(ImagesLogic.promptOf(null))
        assertNull(ImagesLogic.promptOf(jsonObject("prompt" to "  ")))
    }

    @Test
    fun downloadNames() {
        assertEquals("atrium-a-lighthouse-at-dusk.png", ImagesLogic.downloadName("A lighthouse, at dusk!"))
        assertEquals("atrium-a-lighthouse-at-dusk-2.png", ImagesLogic.downloadName("A lighthouse, at dusk!", 1))
        assertEquals("atrium-image.png", ImagesLogic.downloadName(null))
        assertEquals("atrium-image.jpg", ImagesLogic.downloadName("…", contentType = "image/jpeg"))
        val long = ImagesLogic.downloadName("word ".repeat(30))
        assertTrue(long.length <= "atrium-".length + 40 + ".png".length, long)
        assertFalse(long.contains("--"))
        assertFalse(long.removeSuffix(".png").endsWith("-"))
    }

    @Test
    fun viewerSteps() {
        assertEquals(1, ImagesLogic.step(0, 1, 3))
        assertEquals(0, ImagesLogic.step(2, 1, 3))
        assertEquals(2, ImagesLogic.step(0, -1, 3))
        assertEquals(0, ImagesLogic.step(0, 1, 1))
        assertEquals(0, ImagesLogic.step(5, 1, 0))
    }

    @Test
    fun sizes() {
        assertTrue(ImagesLogic.validSize(""))
        assertTrue(ImagesLogic.validSize("1024x1536"))
        assertFalse(ImagesLogic.validSize("axb"))
        assertFalse(ImagesLogic.validSize("512 x 512"))
        assertFalse(ImagesLogic.validSize("512"))
        assertTrue(ImagesLogic.SIZES.all { ImagesLogic.validSize(it) })
    }

    @Test
    fun errorTexts() {
        val forbidden = ApiError(403, "You do not have permission to access this resource.")
        assertTrue(ImagesLogic.errorText(forbidden, edit = false).contains("isn't allowed to create images"))
        assertTrue(ImagesLogic.errorText(forbidden, edit = true).startsWith("Editing images is switched off"))
        assertEquals("The image service answered: Bad Request", ImagesLogic.errorText(ApiError(400, "[ERROR: Bad Request]"), false))
        assertTrue(ImagesLogic.errorText(ApiError(400, "Something went wrong :/"), false).startsWith("The image service failed"))
        assertTrue(ImagesLogic.errorText(ApiError(404, "We could not find what you're looking for :/"), true).contains("gone"))
        assertEquals("Can't reach the server.", ImagesLogic.errorText(ApiError(0, "Can't reach the server."), false))
    }

    @Test
    fun engineSummaryFromConfig() {
        val cfg =
            ApiJson
                .parseToJsonElement(
                    """{"ENABLE_IMAGE_GENERATION":true,"IMAGE_GENERATION_ENGINE":"openai","IMAGE_GENERATION_MODEL":"",
                    "IMAGE_SIZE":"512x512","IMAGE_STEPS":50,"ENABLE_IMAGE_EDIT":false}""",
                ).jsonObject
        assertEquals("OpenAI · default model · 512x512", ImagesLogic.engineSummary(cfg))
        assertTrue(ImagesLogic.generationEnabled(cfg))
        assertFalse(ImagesLogic.editEnabled(cfg))
        val comfy = JsonObject(cfg + mapOf("IMAGE_GENERATION_ENGINE" to JsonPrimitive("comfyui"), "IMAGE_GENERATION_MODEL" to JsonPrimitive("sdxl")))
        assertEquals("ComfyUI · sdxl · 512x512 · 50 steps", ImagesLogic.engineSummary(comfy))
    }
}
