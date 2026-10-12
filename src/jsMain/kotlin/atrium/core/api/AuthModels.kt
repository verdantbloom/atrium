package atrium.core.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// Shapes from contract/fixtures/auth/*.json and contract/auth.md.

/** `POST /api/v1/auths/signin` body. */
@Serializable
data class SigninForm(
    val email: String,
    val password: String,
)

/** `POST /api/v1/auths/signup` body. */
@Serializable
data class SignupForm(
    val name: String,
    val email: String,
    val password: String,
    @SerialName("profile_image_url") val profileImageUrl: String? = null,
)

/**
 * The signed-in user: the session response of signin/signup (`SessionUserResponse`) and `GET /api/v1/auths/`
 * (`SessionUserInfoResponse`, which adds the profile fields).
 */
@Serializable
data class SessionUser(
    val id: String,
    val name: String = "",
    val role: String = "pending",
    val email: String = "",
    @SerialName("profile_image_url") val profileImageUrl: String? = null,
    val token: String? = null,
    @SerialName("token_type") val tokenType: String? = null,
    /** Epoch seconds; null = the token does not expire. */
    @SerialName("expires_at") val expiresAt: Long? = null,
    /** The effective permission tree (`workspace`, `sharing`, `chat`, `features`, `settings`). */
    val permissions: JsonObject? = null,
    val bio: String? = null,
    val gender: String? = null,
    @SerialName("date_of_birth") val dateOfBirth: String? = null,
    @SerialName("status_emoji") val statusEmoji: String? = null,
    @SerialName("status_message") val statusMessage: String? = null,
    @SerialName("status_expires_at") val statusExpiresAt: Long? = null,
) {
    val isAdmin: Boolean get() = role == "admin"
    val isPending: Boolean get() = role == "pending"

    /** `permissions.<group>.<key>`; admins have every permission. */
    fun can(
        group: String,
        key: String,
    ): Boolean = isAdmin || permissions.path(group, key).bool == true
}

/** `POST /api/v1/auths/signout` response. */
@Serializable
data class SignoutResponse(
    val status: Boolean = true,
    @SerialName("redirect_url") val redirectUrl: String? = null,
)

/** `POST /api/v1/auths/update/password` body (response: `true`). */
@Serializable
data class UpdatePasswordForm(
    val password: String,
    @SerialName("new_password") val newPassword: String,
)

/** `POST /api/v1/auths/update/profile` body. */
@Serializable
data class UpdateProfileForm(
    val name: String,
    @SerialName("profile_image_url") val profileImageUrl: String,
    val bio: String? = null,
    val gender: String? = null,
    @SerialName("date_of_birth") val dateOfBirth: String? = null,
)

/** `POST /api/v1/auths/update/timezone` body. */
@Serializable
data class UpdateTimezoneForm(
    val timezone: String,
)

/** `GET/POST /api/v1/auths/api_key`. */
@Serializable
data class ApiKey(
    @SerialName("api_key") val apiKey: String? = null,
)
