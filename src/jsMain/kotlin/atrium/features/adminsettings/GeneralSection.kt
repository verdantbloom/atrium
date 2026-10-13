package atrium.features.adminsettings

import atrium.core.config.Config
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.ui.SelectOption
import kotlinx.coroutines.launch
import react.FC
import react.Props

private val ROLE = path("DEFAULT_USER_ROLE")
private val JWT = path("JWT_EXPIRES_IN")
private val ADMIN_EMAIL = path("ADMIN_EMAIL")
private val WEBUI_URL = path("WEBUI_URL")

/** Field checks of the General form (exposed for tests). */
fun checkGeneral(d: kotlinx.serialization.json.JsonObject): FieldErrors =
    buildMap {
        checkJwtExpiry(d.text(JWT))?.let { put(pathKey(JWT), it) }
        if (d.text(ROLE) !in USER_ROLES) put(pathKey(ROLE), "Choose pending, user or admin.")
        val email = d.text(ADMIN_EMAIL).trim()
        if (email.isNotEmpty() &&
            !Regex("""^[^@\s]+@[^@\s]+$""").matches(email)
        ) {
            put(pathKey(ADMIN_EMAIL), "Enter an email address, or leave it empty.")
        }
        checkUrl(d.text(WEBUI_URL))?.let { put(pathKey(WEBUI_URL), it) }
    }

/** Admin › Settings › General: sign-up, roles, sessions, admin contact, sharing and features, webhooks. */
val GeneralSection =
    FC<Props>("AdminSettingsGeneral") {
        val form = useConfigForm("general") { AdminSettingsApi.adminConfig() }
        FormFrame {
            this.form = form
            testId = "as-general-form"
            onSave = {
                form.save(::checkGeneral) { body, _ ->
                    val saved = AdminSettingsApi.saveAdminConfig(body)
                    // Sign-up, sharing and feature flags show up in /api/config: refresh it for the rest of the app.
                    AppScope.launch { runCatching { Config.load() } }
                    saved
                }
            }
            Section {
                title = t("admin-settings.general.accounts", "Accounts")
                description = t("admin-settings.general.accounts-desc", "Who can create an account and what they start with.")
                testId = "as-general-accounts"
                toggleRow(
                    form,
                    path("ENABLE_SIGNUP"),
                    t("admin-settings.general.signup", "Allow sign-ups"),
                    t("admin-settings.general.signup-desc", "Anyone who can reach the sign-in page can create an account."),
                )
                selectInput(
                    form,
                    ROLE,
                    t("admin-settings.general.role", "Role for new accounts"),
                    listOf(
                        SelectOption("pending", "Pending: an admin approves them first"),
                        SelectOption("user", "User"),
                        SelectOption("admin", "Admin"),
                    ),
                )
                if (form.draft?.containsKey("ENABLE_LOGIN_FORM") == true) {
                    toggleRow(
                        form,
                        path("ENABLE_LOGIN_FORM"),
                        t("admin-settings.general.login-form", "Email and password sign-in"),
                        t("admin-settings.general.login-form-desc", "Turn off to allow only single sign-on (OAuth, LDAP, trusted header)."),
                    )
                }
                toggleRow(
                    form,
                    path("ENABLE_API_KEYS"),
                    t("admin-settings.general.api-keys", "API keys"),
                    t("admin-settings.general.api-keys-desc", "Let people create keys to use the API from scripts."),
                )
            }
            Section {
                title = t("admin-settings.general.sessions", "Sessions")
                textInput(
                    form,
                    JWT,
                    t("admin-settings.general.jwt", "Sign-in lasts"),
                    hint =
                        describeJwtExpiry(form.text(JWT))
                            ?: t("admin-settings.general.jwt-hint", "A number and a unit: ms, s, m, h, d or w. -1 means no expiry."),
                    placeholder = "4w",
                )
            }
            Section {
                title = t("admin-settings.general.contact", "Admin contact")
                toggleRow(
                    form,
                    path("SHOW_ADMIN_DETAILS"),
                    t("admin-settings.general.show-admin", "Show admin contact"),
                    t("admin-settings.general.show-admin-desc", "People waiting for approval see who to ask."),
                )
                textInput(
                    form,
                    ADMIN_EMAIL,
                    t("admin-settings.general.admin-email", "Contact email"),
                    hint = t("admin-settings.general.admin-email-hint", "Leave empty to show the first admin's address."),
                    type = "email",
                )
            }
            Section {
                title = t("admin-settings.general.features", "Sharing and features")
                toggleRow(
                    form,
                    path("ENABLE_COMMUNITY_SHARING"),
                    t("admin-settings.general.community", "Community sharing"),
                    t("admin-settings.general.community-desc", "Offer sharing chats outside this server."),
                )
                toggleRow(form, path("ENABLE_MESSAGE_RATING"), t("admin-settings.general.rating", "Message ratings"))
                toggleRow(form, path("ENABLE_FOLDERS"), t("admin-settings.general.folders", "Folders"))
                toggleRow(form, path("ENABLE_NOTES"), t("admin-settings.general.notes", "Notes"))
                toggleRow(form, path("ENABLE_MEMORIES"), t("admin-settings.general.memories", "Memories"))
                toggleRow(form, path("ENABLE_CHANNELS"), t("admin-settings.general.channels", "Channels"))
                toggleRow(
                    form,
                    path("ENABLE_USER_WEBHOOKS"),
                    t("admin-settings.general.user-webhooks", "Personal webhooks"),
                    t("admin-settings.general.user-webhooks-desc", "Let people send their own notifications to a webhook."),
                )
            }
            Section {
                title = t("admin-settings.general.address", "Server address")
                textInput(
                    form,
                    WEBUI_URL,
                    t("admin-settings.general.url", "Public URL"),
                    hint = t("admin-settings.general.url-hint", "Used in links the server sends out (notifications, sign-in callbacks)."),
                    type = "url",
                    placeholder = "https://atrium.example.com",
                )
            }
        }
        if (form.loaded) WebhooksPanel {}
    }
