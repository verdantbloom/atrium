package atrium.features.settingsaccount

import atrium.core.api.Api
import atrium.core.api.ApiKey
import atrium.core.api.AuthApi
import atrium.core.api.UpdatePasswordForm
import atrium.core.api.UpdateProfileForm
import kotlinx.coroutines.await
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** `POST /api/v1/auths/update/profile` response (`UserProfileImageResponse`). */
@Serializable
data class ProfileResponse(
    val id: String = "",
    val name: String = "",
    val role: String = "",
    val email: String = "",
    @SerialName("profile_image_url") val profileImageUrl: String = DEFAULT_PROFILE_IMAGE,
)

/** `POST /api/v1/chats/import` body (`ChatsImportForm`). */
@Serializable
data class ChatsImportForm(
    val chats: List<JsonObject>,
)

/** The stored value that means "no picture" (the server serves its default image). */
const val DEFAULT_PROFILE_IMAGE = "/user.png"

/** Account, password, API key and bulk chat endpoints used by the settings screens. */
object AccountApi {
    suspend fun updateProfile(
        name: String,
        profileImageUrl: String,
    ): ProfileResponse = Api.post("/api/v1/auths/update/profile", UpdateProfileForm(name = name, profileImageUrl = profileImageUrl))

    suspend fun updatePassword(
        current: String,
        next: String,
    ): Boolean = AuthApi.updatePassword(UpdatePasswordForm(current, next))

    /** The user's API key; the server answers 404 when there is none and 403 when keys are turned off. */
    suspend fun apiKey(): ApiKey = Api.get("/api/v1/auths/api_key")

    /** Create (or replace) the user's API key. */
    suspend fun createApiKey(): ApiKey = Api.post("/api/v1/auths/api_key")

    suspend fun deleteApiKey(): Boolean = Api.delete("/api/v1/auths/api_key")

    /** Every chat of the user (archived and pinned too), newest first, as the server's NDJSON text. */
    suspend fun exportChats(): String = Api.send("GET", "/api/v1/chats/all", accept = "application/x-ndjson").text().await()

    suspend fun importChats(chats: List<JsonObject>): List<JsonObject> = Api.post("/api/v1/chats/import", ChatsImportForm(chats))

    suspend fun archiveAll(): Boolean = Api.post("/api/v1/chats/archive/all")

    suspend fun deleteAll(): Boolean = Api.delete("/api/v1/chats/")

    suspend fun archivedCount(): Int = Api.get("/api/v1/chats/archived/count")
}
