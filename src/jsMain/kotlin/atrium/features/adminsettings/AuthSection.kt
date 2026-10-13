package atrium.features.adminsettings

import atrium.core.api.jsonObject
import atrium.core.config.Config
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import react.ChildrenBuilder
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul

private val LDAP_ON = path("ENABLE_LDAP")

private fun srv(key: String) = path("server", key)

private val LDAP_RULES = listOf(NumberRule(srv("port"), "Port", min = 1.0, max = 65535.0, empty = JsonNull))

/** LDAP form checks: the server needs these when LDAP is on (it answers "Required field host is empty"). */
fun checkLdap(d: JsonObject): FieldErrors =
    buildMap {
        if (!d.flag(LDAP_ON)) return@buildMap
        val required =
            listOf(
                "host" to "Server host",
                "search_base" to "Search base",
                "attribute_for_username" to "Username attribute",
                "attribute_for_mail" to "Email attribute",
            )
        for ((key, label) in required) if (d.text(srv(key)).isBlank()) put(pathKey(srv(key)), "$label is required.")
        if (d.flag(srv("enable_group_management")) && d.text(srv("attribute_for_groups")).isBlank()) {
            put(pathKey(srv("attribute_for_groups")), "Group attribute is required for group management.")
        }
    }

/** Display names of the sign-in providers the server offers (`/api/config` `oauth.providers`). */
fun providerLabel(id: String): String =
    when (id) {
        "google" -> "Google"
        "microsoft" -> "Microsoft"
        "github" -> "GitHub"
        "oidc" -> "OpenID Connect"
        "feishu" -> "Feishu"
        else -> id
    }

/** Admin › Settings › Authentication: how people sign in. */
val AuthSection =
    FC<Props>("AdminSettingsAuth") {
        val config = useStore(Config)
        val features = config?.features
        val providers = config?.oauth?.providers.orEmpty()
        Section {
            title = t("admin-settings.auth.methods", "Sign-in methods")
            description = t("admin-settings.auth.methods-desc", "What the sign-in page offers right now.")
            testId = "as-auth-methods"
            ul {
                className = cx("admin-settings-status")
                statusRow("Email and password", features?.enableLoginForm != false, "Turn off under General › Accounts.")
                statusRow("LDAP", features?.enableLdap == true, "Set up below.")
                statusRow(
                    "Single sign-on (OAuth)",
                    providers.isNotEmpty(),
                    if (providers.isEmpty()) {
                        "No providers are configured on the server."
                    } else {
                        providers.entries.joinToString(", ") { (id, name) -> name.ifBlank { providerLabel(id) } }
                    },
                )
                statusRow(
                    "Trusted header",
                    features?.authTrustedHeader == true,
                    "A proxy in front of Atrium signs people in with a header. Set with WEBUI_AUTH_TRUSTED_EMAIL_HEADER on the server.",
                )
            }
        }
        LdapForm {}
        OAuthForm {}
    }

private fun ChildrenBuilder.statusRow(
    label: String,
    on: Boolean,
    detail: String,
) {
    li {
        className = cx("admin-settings-status-row")
        div {
            className = cx("admin-settings-status-text")
            span {
                className = cx("admin-settings-row-label")
                +label
            }
            span {
                className = cx("admin-settings-row-desc")
                +detail
            }
        }
        Tag {
            tone = if (on) TagTone.Ok else TagTone.Muted
            +(if (on) "On" else "Off")
        }
    }
}

private val LdapForm =
    FC<Props>("AdminSettingsLdap") {
        val form =
            useConfigForm("ldap", LDAP_RULES) {
                val enabled = AdminSettingsApi.ldap()["ENABLE_LDAP"] ?: JsonPrimitive(false)
                jsonObject("ENABLE_LDAP" to enabled, "server" to AdminSettingsApi.ldapServer())
            }
        FormFrame {
            this.form = form
            testId = "as-ldap-form"
            onSave = {
                form.save(::checkLdap) { body, original ->
                    var server = original["server"] as JsonObject
                    if (body["server"] != original["server"]) server = AdminSettingsApi.saveLdapServer(body["server"] as JsonObject)
                    var enabled = original["ENABLE_LDAP"] ?: JsonPrimitive(false)
                    if (body.flag(LDAP_ON) != original.flag(LDAP_ON)) {
                        enabled = AdminSettingsApi.saveLdap(body.flag(LDAP_ON))["ENABLE_LDAP"] ?: JsonPrimitive(false)
                        AppScope.launch { runCatching { Config.load() } }
                    }
                    jsonObject("ENABLE_LDAP" to enabled, "server" to server)
                }
            }
            Section {
                title = t("admin-settings.ldap", "LDAP")
                description = t("admin-settings.ldap-desc", "Sign in with accounts from a directory server.")
                toggleRow(form, LDAP_ON, t("admin-settings.ldap.on", "LDAP sign-in"))
                FieldGrid {
                    textInput(form, srv("label"), "Name on the sign-in page")
                    textInput(form, srv("host"), "Server host", placeholder = "ldap.example.com")
                    numberInput(form, srv("port"), "Port", placeholder = "389")
                    textInput(form, srv("search_base"), "Search base", placeholder = "ou=people,dc=example,dc=com")
                    textInput(form, srv("app_dn"), "Bind DN", hint = "The account Atrium searches the directory with.")
                    secretInput(form, srv("app_dn_password"), "Bind password")
                    textInput(form, srv("attribute_for_username"), "Username attribute", placeholder = "uid")
                    textInput(form, srv("attribute_for_mail"), "Email attribute", placeholder = "mail")
                    textInput(form, srv("search_filters"), "Search filter", placeholder = "(objectClass=person)")
                }
                toggleRow(form, srv("use_tls"), "Use TLS")
                toggleRow(form, srv("validate_cert"), "Check the server certificate")
                FieldGrid {
                    textInput(form, srv("certificate_path"), "CA certificate path")
                    textInput(form, srv("ciphers"), "TLS ciphers", placeholder = "ALL")
                }
                toggleRow(
                    form,
                    srv("enable_group_management"),
                    "Sync groups",
                    "Keep Atrium group membership in step with the directory.",
                )
                toggleRow(form, srv("enable_group_creation"), "Create missing groups")
                textInput(form, srv("attribute_for_groups"), "Group attribute", placeholder = "memberOf")
            }
        }
    }

private val OAUTH_KEYS =
    listOf(
        "ENABLE_OAUTH_SIGNUP",
        "OAUTH_MERGE_ACCOUNTS_BY_EMAIL",
        "OAUTH_ALLOWED_DOMAINS",
        "ENABLE_OAUTH_ROLE_MANAGEMENT",
        "OAUTH_ROLES_CLAIM",
        "OAUTH_ADMIN_ROLES",
        "OAUTH_ALLOWED_ROLES",
        "ENABLE_OAUTH_GROUP_MANAGEMENT",
        "OAUTH_GROUP_CLAIM",
    )

private val OAuthForm =
    FC<Props>("AdminSettingsOAuth") {
        val form = useConfigForm("oauth") { AdminSettingsApi.oauth() }
        FormFrame {
            this.form = form
            testId = "as-oauth-form"
            onSave = {
                form.save { body, original ->
                    // The server takes a partial update: send only what changed here.
                    val changed = changedKeys(original, body).filter { it in OAUTH_KEYS }
                    AdminSettingsApi.saveOauth(JsonObject(changed.associateWith { body[it]!! }))
                }
            }
            Section {
                title = t("admin-settings.oauth", "Single sign-on")
                description =
                    t(
                        "admin-settings.oauth-desc",
                        "How accounts from OAuth providers are handled. Providers themselves (client IDs and secrets) are set up in the server's environment.",
                    )
                if (form.draft?.flag(path("ENABLE_OAUTH_PERSISTENT_CONFIG")) == false) {
                    note("The server reads these from its environment at startup, so changes here may be undone by a restart.")
                }
                toggleRow(form, path("ENABLE_OAUTH_SIGNUP"), "Create accounts on first sign-in")
                toggleRow(
                    form,
                    path("OAUTH_MERGE_ACCOUNTS_BY_EMAIL"),
                    "Match existing accounts by email",
                    "Only safe when every provider verifies email addresses.",
                )
                textInput(
                    form,
                    path("OAUTH_ALLOWED_DOMAINS"),
                    "Allowed email domains",
                    hint = "Comma-separated. * allows every domain.",
                )
                toggleRow(form, path("ENABLE_OAUTH_ROLE_MANAGEMENT"), "Roles from the provider")
                FieldGrid {
                    textInput(form, path("OAUTH_ROLES_CLAIM"), "Roles claim")
                    textInput(form, path("OAUTH_ALLOWED_ROLES"), "Roles allowed to sign in")
                    textInput(form, path("OAUTH_ADMIN_ROLES"), "Roles that make an admin")
                }
                toggleRow(form, path("ENABLE_OAUTH_GROUP_MANAGEMENT"), "Groups from the provider")
                textInput(form, path("OAUTH_GROUP_CLAIM"), "Groups claim")
            }
        }
    }
