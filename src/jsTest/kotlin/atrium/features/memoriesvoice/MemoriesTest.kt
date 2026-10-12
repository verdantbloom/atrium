package atrium.features.memoriesvoice

import atrium.core.api.ApiJson
import kotlinx.serialization.builtins.ListSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemoriesTest {
    // contract/fixtures/memories/crud.json, "list: own rows only, every field"
    private val listJson =
        """[{"id": "e0000000-0000-0000-0000-000000000001", "user_id": "00000000-0000-0000-0000-000000000002", "type": "user", "path": "people/sam", "content": "Sam likes tea", "meta": {"created_by": "manual"}, "updated_at": 1700001000, "created_at": 1700001000}, {"id": "e0000000-0000-0000-0000-000000000002", "user_id": "00000000-0000-0000-0000-000000000002", "type": "context", "path": null, "content": "Lives in Porto", "meta": null, "updated_at": 1700003000, "created_at": 1700002000}]"""

    private val list = ApiJson.decodeFromString(ListSerializer(Memory.serializer()), listJson)

    @Test
    fun decodesTheFixtureList() {
        assertEquals(2, list.size)
        val sam = list[0]
        assertEquals(MemoryType.USER, sam.type)
        assertEquals("people/sam", sam.path)
        assertEquals("manual", sam.createdBy)
        assertEquals(1700001000, sam.updatedAt)
        assertNull(list[1].path)
        assertNull(list[1].createdBy)
    }

    @Test
    fun addFormLeavesOutABlankPath() {
        val json = ApiJson.encodeToJsonElement(AddMemoryForm.serializer(), AddMemoryForm("Lives in Porto")).toString()
        assertEquals("""{"content":"Lives in Porto","type":"context"}""", json)
        val withPath = ApiJson.encodeToJsonElement(AddMemoryForm.serializer(), AddMemoryForm("x", MemoryType.USER, "a/b")).toString()
        assertEquals("""{"content":"x","type":"user","path":"a/b"}""", withPath)
    }

    @Test
    fun searchMatchesEveryWordInTextOrPath() {
        assertTrue(MemoryLogic.matches(list[0], ""))
        assertTrue(MemoryLogic.matches(list[0], "TEA"))
        assertTrue(MemoryLogic.matches(list[0], "sam tea"))
        assertTrue(MemoryLogic.matches(list[0], "people"))
        assertFalse(MemoryLogic.matches(list[0], "tea porto"))
        assertTrue(MemoryLogic.matches(list[1], "  porto  "))
    }

    @Test
    fun newestFirst() {
        assertEquals(listOf(list[1].id, list[0].id), MemoryLogic.sorted(list).map { it.id })
        // Same second: the later row first.
        val tied = listOf(list[0].copy(id = "a"), list[0].copy(id = "b"))
        assertEquals(listOf("b", "a"), MemoryLogic.sorted(tied).map { it.id })
    }

    @Test
    fun pathsAndLabels() {
        assertEquals("people/sam", MemoryLogic.tidyPath(" /people/sam/ "))
        assertEquals("", MemoryLogic.tidyPath("  "))
        assertEquals("About you", MemoryLogic.typeLabel(MemoryType.USER))
        assertEquals("Context", MemoryLogic.typeLabel(MemoryType.CONTEXT))
    }

    @Test
    fun decodesAudioResponses() {
        // contract/fixtures/audio-remote/voices.json and transcriptions.json
        val voices = ApiJson.decodeFromString(VoiceList.serializer(), """{"voices": [{"id": "v-a", "name": "Voice A"}, {"id": "v-b", "name": "Voice B"}]}""")
        assertEquals(listOf("v-a", "v-b"), voices.voices.map { it.id })
        assertEquals("Voice A", voices.voices[0].name)
        assertEquals(emptyList(), ApiJson.decodeFromString(VoiceList.serializer(), """{"voices": []}""").voices)
        val transcript =
            ApiJson.decodeFromString(Transcript.serializer(), """{"text": " hello there ", "filename": "0b9c.mp3", "duration": 1.5}""")
        assertEquals(" hello there ", transcript.text)
        assertEquals("0b9c.mp3", transcript.filename)
    }
}
