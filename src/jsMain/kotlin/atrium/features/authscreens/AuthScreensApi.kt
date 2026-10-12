package atrium.features.authscreens

import atrium.core.api.Api
import atrium.core.api.SessionUser
import kotlinx.serialization.Serializable

// Shapes from contract/fixtures/oauth/ldap.json and contract/fixtures/auth/admin_details.json.

/** `POST /api/v1/auths/ldap` body: the directory user name (not an email) and its password. */
@Serializable
data class LdapForm(
    val user: String,
    val password: String,
)

/** `GET /api/v1/auths/admin/details`: who to contact (400 when the server hides it). */
@Serializable
data class AdminDetails(
    val name: String? = null,
    val email: String? = null,
)

object AuthScreensApi {
    /** Sign in against the directory; the response is the same session record as `/signin`. */
    suspend fun ldap(form: LdapForm): SessionUser = Api.post("/api/v1/auths/ldap", form)

    suspend fun adminDetails(): AdminDetails = Api.get("/api/v1/auths/admin/details")
}
