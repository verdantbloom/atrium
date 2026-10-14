package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.js.Clipboard
import atrium.core.state.AppScope
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Props
import react.dom.html.ReactHTML.code
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul

private val DOMAINS = path("allowedDomains")
private val OAUTH_LISTS: ListRules =
    mapOf(
        DOMAINS to ::parseList,
        path("allowedRoles") to ::parseList,
        path("adminRoles") to ::parseList,
    )

/** A provider configured in the environment, as the section lists it (read-only). */
data class ProviderRow(
    val id: String,
    val label: String,
    val protocol: String,
    val ready: Boolean,
    val redirectUri: String,
)

/** The read-only `providers` of the `oauth` section. */
fun providersOf(section: JsonObject?): List<ProviderRow> =
    (section?.get("providers") as? JsonArray).orEmpty().mapNotNull { item ->
        val o = item as? JsonObject ?: return@mapNotNull null
        val id = o["id"].str ?: return@mapNotNull null
        ProviderRow(id, o["label"].str ?: id, o["protocol"].str ?: "oidc", o.flag(path("ready")), o["redirectUri"].str.orEmpty())
    }

/** `allowedDomains` must not be empty (`*` allows every domain). */
fun checkOauth(d: JsonObject): FieldErrors =
    buildMap {
        if ((d.at(DOMAINS) as? JsonArray)?.isEmpty() == true) put(pathKey(DOMAINS), "List at least one domain, or * for every domain.")
    }

/** Section: how single sign-on accounts are handled (`oauth`); the providers themselves live in the environment. */
val OauthForm =
    FC<Props>("AdminSettingsOauth") {
        val form = useSectionForm("oauth", "oauth", lists = OAUTH_LISTS)
        val providers = providersOf(form.state.original)
        FormFrame {
            this.form = form
            testId = "as-oauth-form"
            onSave = {
                form.saveSection(::checkOauth) { _, _ ->
                    refreshSignInMethods()
                    null
                }
            }
            Section {
                title = t("admin-settings.oauth", "Single sign-on")
                description =
                    t(
                        "admin-settings.oauth-desc",
                        "Google, Microsoft, GitHub or any OpenID Connect provider. Client IDs and secrets are set in the server's " +
                            "environment (ATRIUM_OAUTH_<PROVIDER>_CLIENT_ID and _CLIENT_SECRET); these settings apply to all of them.",
                    )
                testId = "as-oauth"
                if (providers.isEmpty()) {
                    note(t("admin-settings.oauth.none", "No providers are configured, so single sign-on is off."))
                } else {
                    ul {
                        className = cx("admin-settings-status")
                        for (p in providers) {
                            li {
                                key = react.Key(p.id)
                                className = cx("admin-settings-status-row")
                                asDynamic()["data-testid"] = "as-oauth-provider-${p.id}"
                                div {
                                    className = cx("admin-settings-status-text")
                                    span {
                                        className = cx("admin-settings-row-label")
                                        +"${p.label} (${if (p.protocol == "oauth2") "OAuth 2.0" else "OpenID Connect"})"
                                    }
                                    span {
                                        className = cx("admin-settings-row-desc")
                                        +"Redirect URI to register: "
                                        code { +p.redirectUri }
                                    }
                                }
                                IconButton {
                                    icon = IconName.Copy
                                    label = "Copy the redirect URI of ${p.label}"
                                    onClick = {
                                        AppScope.launch {
                                            if (Clipboard.copy(p.redirectUri)) toast("Redirect URI copied", ToastKind.Ok)
                                        }
                                    }
                                }
                                Tag {
                                    tone = if (p.ready) TagTone.Ok else TagTone.Warn
                                    +(if (p.ready) "Ready" else "Not reachable")
                                }
                            }
                        }
                    }
                }
                toggleRow(
                    form,
                    path("signupEnabled"),
                    "Create accounts at first sign-in",
                    "Otherwise only people who already have an account get in.",
                )
                toggleRow(
                    form,
                    path("mergeByEmail"),
                    "Link to existing accounts by email",
                    "A first sign-in joins the account with the same verified email.",
                )
                listInput(form, DOMAINS, "Allowed email domains", hint = "Comma-separated, e.g. example.com. * allows every domain.")
                toggleRow(
                    form,
                    path("autoRedirect"),
                    "Go straight to the provider",
                    "When it is the only way to sign in, skip the sign-in page.",
                )
                toggleRow(
                    form,
                    path("providerSignOut"),
                    "Sign out at the provider too",
                    "Signing out of Atrium also ends the provider session.",
                )
                toggleRow(form, path("roleManagement"), "Roles from the provider", "Set each person's role from a claim at every sign-in.")
                FieldGrid {
                    textInput(form, path("rolesClaim"), "Roles claim", placeholder = "roles")
                    listInput(form, path("allowedRoles"), "Roles allowed to sign in", hint = "Empty allows everyone.")
                    listInput(form, path("adminRoles"), "Roles that make an admin", placeholder = "admin")
                }
                toggleRow(
                    form,
                    path("groupManagement"),
                    "Groups from the provider",
                    "Set each person's single sign-on groups from a claim.",
                )
                FieldGrid {
                    textInput(form, path("groupsClaim"), "Groups claim", placeholder = "groups")
                }
                toggleRow(form, path("createMissingGroups"), "Create missing groups")
                FieldGrid {
                    textInput(form, path("emailClaim"), "Email claim", placeholder = "email")
                    textInput(form, path("nameClaim"), "Name claim", placeholder = "name")
                    textInput(
                        form,
                        path("pictureClaim"),
                        "Picture claim",
                        hint = "Empty skips pictures.",
                        placeholder = "picture",
                        nullable = true,
                    )
                }
                toggleRow(
                    form,
                    path("storeProviderTokens"),
                    "Keep the provider's tokens",
                    "Stored encrypted, so connections and tool servers can act for the person.",
                )
                toggleRow(
                    form,
                    path("backChannelLogout"),
                    "Accept back-channel sign-out",
                    "The provider can end Atrium sessions (OpenID Connect).",
                )
            }
        }
    }
