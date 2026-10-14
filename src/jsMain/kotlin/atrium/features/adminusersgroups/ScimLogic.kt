package atrium.features.adminusersgroups

import atrium.core.format.Format
import atrium.core.server.ScimSettings
import atrium.core.server.ScimSettingsUpdate
import kotlin.js.Date

/** SCIM provisioning: the endpoint address, token expiry and the settings form. */
object Scim {
    /** `<public URL>/scim/v2`; the page's origin when the server has no public URL. */
    fun baseUrl(
        publicUrl: String?,
        origin: String,
    ): String = (publicUrl?.takeIf { it.isNotBlank() } ?: origin).trimEnd('/') + "/scim/v2"

    /** Expiry choices of a new token (days; 0 = never). */
    val expiryDays: List<Pair<Int, String>> =
        listOf(
            0 to "Never",
            30 to "In 30 days",
            90 to "In 90 days",
            365 to "In 1 year",
        )

    /** The `expiresAt` of a token made now that lasts [days] (null = never). */
    fun expiresAt(
        days: Int,
        nowMs: Double = Date.now(),
    ): String? = if (days <= 0) null else Date(nowMs + days * 86_400_000.0).toISOString()

    fun expired(
        expiresAt: String?,
        nowMs: Double = Date.now(),
    ): Boolean = expiresAt != null && Format.epochSeconds(expiresAt) * 1000.0 <= nowMs

    /** `atscim_` plus 43 base64url characters. */
    private val secretPattern = Regex("^atscim_[A-Za-z0-9_-]{43}$")

    fun looksLikeSecret(s: String): Boolean = secretPattern.matches(s)

    /** The editable fields of the settings section. */
    data class Form(
        val enabled: Boolean,
        val deleteMode: String,
        val defaultRole: String,
        val adoptAdmins: Boolean,
    ) {
        companion object {
            fun of(s: ScimSettings): Form = Form(s.enabled, s.deleteMode, s.defaultRole, s.adoptAdmins)
        }
    }

    /** The merge patch from [saved] to [draft] (null when nothing changed). */
    fun patch(
        saved: Form,
        draft: Form,
    ): ScimSettingsUpdate? {
        val u =
            ScimSettingsUpdate(
                enabled = draft.enabled.takeIf { it != saved.enabled },
                deleteMode = draft.deleteMode.takeIf { it != saved.deleteMode },
                defaultRole = draft.defaultRole.takeIf { it != saved.defaultRole },
                adoptAdmins = draft.adoptAdmins.takeIf { it != saved.adoptAdmins },
            )
        return if (u == ScimSettingsUpdate()) null else u
    }
}
