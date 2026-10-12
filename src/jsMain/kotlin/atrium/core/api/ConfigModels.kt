package atrium.core.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * `GET /api/config` (contract/fixtures/boot/config.json). Anonymous calls get the short shape (onboarding, oauth,
 * a few features); signed-in calls add the rest. Never show [name]: the product name in the UI is always "Atrium".
 */
@Serializable
data class AppConfig(
    /** True only while no user exists: the first sign-up creates the admin. */
    val onboarding: Boolean = false,
    val status: Boolean = true,
    val name: String = "",
    val version: String = "",
    @SerialName("default_locale") val defaultLocale: String = "",
    val oauth: OAuthConfig = OAuthConfig(),
    val features: ConfigFeatures = ConfigFeatures(),
    /** Comma-separated model ids. */
    @SerialName("default_models") val defaultModels: String? = null,
    @SerialName("default_pinned_models") val defaultPinnedModels: String? = null,
    /** `[{title: [..], content: ".."}]` */
    @SerialName("default_prompt_suggestions") val defaultPromptSuggestions: JsonElement? = null,
    val code: JsonObject? = null,
    val audio: JsonObject? = null,
    val file: JsonObject? = null,
    /** The user's effective permissions (signed in only). */
    val permissions: JsonObject? = null,
    val ui: JsonObject? = null,
)

@Serializable
data class OAuthConfig(
    /** provider id (`google`, `microsoft`, `github`, `oidc`, `feishu`) to display name. Sign-in URL: `/oauth/<id>/login`. */
    val providers: Map<String, String> = emptyMap(),
    @SerialName("auto_redirect") val autoRedirect: Boolean = false,
)

/** `features` of [AppConfig]; every flag defaults to the reference default. */
@Serializable
data class ConfigFeatures(
    val auth: Boolean = true,
    @SerialName("auth_trusted_header") val authTrustedHeader: Boolean = false,
    @SerialName("enable_signup_password_confirmation") val enableSignupPasswordConfirmation: Boolean = false,
    @SerialName("enable_ldap") val enableLdap: Boolean = false,
    @SerialName("enable_signup") val enableSignup: Boolean = false,
    @SerialName("enable_login_form") val enableLoginForm: Boolean = true,
    @SerialName("enable_websocket") val enableWebsocket: Boolean = true,
    @SerialName("websocket_heartbeat_interval") val websocketHeartbeatInterval: Int? = null,
    @SerialName("enable_api_keys") val enableApiKeys: Boolean = false,
    @SerialName("enable_password_change_form") val enablePasswordChangeForm: Boolean = true,
    @SerialName("enable_folders") val enableFolders: Boolean = true,
    @SerialName("enable_channels") val enableChannels: Boolean = false,
    @SerialName("enable_notes") val enableNotes: Boolean = true,
    @SerialName("enable_memories") val enableMemories: Boolean = true,
    @SerialName("enable_web_search") val enableWebSearch: Boolean = false,
    @SerialName("enable_code_execution") val enableCodeExecution: Boolean = true,
    @SerialName("enable_code_interpreter") val enableCodeInterpreter: Boolean = true,
    @SerialName("enable_image_generation") val enableImageGeneration: Boolean = false,
    @SerialName("enable_autocomplete_generation") val enableAutocompleteGeneration: Boolean = false,
    @SerialName("enable_community_sharing") val enableCommunitySharing: Boolean = false,
    @SerialName("enable_message_rating") val enableMessageRating: Boolean = true,
    @SerialName("enable_user_status") val enableUserStatus: Boolean = true,
    @SerialName("enable_admin_export") val enableAdminExport: Boolean = true,
    @SerialName("enable_admin_chat_access") val enableAdminChatAccess: Boolean = true,
    @SerialName("enable_admin_analytics") val enableAdminAnalytics: Boolean = true,
    @SerialName("enable_direct_connections") val enableDirectConnections: Boolean = false,
    @SerialName("enable_calendar") val enableCalendar: Boolean = false,
    @SerialName("enable_automations") val enableAutomations: Boolean = false,
)

/** `GET /api/version`. */
@Serializable
data class VersionInfo(
    val version: String = "",
    @SerialName("deployment_id") val deploymentId: String? = null,
)

/** `GET /api/v1/configs/banners`. */
@Serializable
data class Banner(
    val id: String,
    val type: String = "info",
    val title: String? = null,
    val content: String = "",
    val dismissible: Boolean = true,
    val timestamp: Long? = null,
)
