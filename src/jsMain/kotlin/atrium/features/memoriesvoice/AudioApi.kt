package atrium.features.memoriesvoice

import atrium.core.api.Api
import atrium.core.api.ApiJson
import atrium.core.js.FormData
import kotlinx.coroutines.await
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class Voice(
    val id: String,
    val name: String = "",
)

/** `GET /api/v1/audio/voices`. */
@Serializable
data class VoiceList(
    val voices: List<Voice> = emptyList(),
)

/** `POST /api/v1/audio/transcriptions` (the engine's result plus the stored `filename`). */
@Serializable
data class Transcript(
    val text: String = "",
    val filename: String? = null,
)

/** Speech in and out through the server's audio engines (`routers/audio.py`). */
object AudioApi {
    /** The voices of the server's speech engine (empty when the engine has no list). */
    suspend fun voices(): List<Voice> = Api.get<VoiceList>("/api/v1/audio/voices").voices

    /**
     * Speak [input] with [voice] (null: the server's default voice). Returns the audio as a `Blob` (MP3 for every
     * engine but the local one). The server caches identical requests.
     */
    suspend fun speech(
        input: String,
        voice: String?,
        signal: dynamic = null,
    ): dynamic {
        val body = linkedMapOf("input" to JsonPrimitive(input))
        if (!voice.isNullOrBlank()) body["voice"] = JsonPrimitive(voice)
        val response = Api.send("POST", "/api/v1/audio/speech", JsonObject(body), signal = signal, accept = "audio/*")
        return response.blob().await()
    }

    /** Send a recording (a `Blob`) for transcription; the multipart field is `file`. */
    suspend fun transcribe(
        audio: dynamic,
        filename: String,
        language: String? = null,
    ): Transcript {
        val form = FormData()
        form.append("file", audio, filename)
        if (!language.isNullOrBlank()) form.append("language", language)
        return ApiJson.decodeFromJsonElement(Transcript.serializer(), Api.json("POST", "/api/v1/audio/transcriptions", form))
    }
}
