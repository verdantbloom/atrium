package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.Http
import atrium.core.server.LdapTestResult
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectOption
import atrium.core.ui.TextField
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.ol
import react.dom.html.ReactHTML.span
import react.useState

private val LDAP_ON = path("enabled")
private val HOST = path("host")
private val PORT = path("port")
private val TLS = path("tlsMode")
private val BIND_PASSWORD = path("bindPassword")
private val SEARCH_BASE = path("searchBase")
private val CIPHERS = path("ciphers")

private val LDAP_RULES =
    listOf(
        NumberRule(PORT, "Port", min = 1.0, max = 65535.0),
        NumberRule(path("connectTimeoutSeconds"), "Timeout", min = 1.0, max = 60.0),
    )
private val LDAP_LISTS: ListRules = mapOf(CIPHERS to ::parseList)

/** Fields that decide where the bind password is sent (auth.md rule 26). */
private val LDAP_DESTINATION = listOf(HOST, PORT, TLS)

/**
 * The stored bind password can't follow a change of address (rule S6): with a new host, port or TLS mode it must be
 * typed again (or removed). [original] is what the server has, [d] the normalized draft.
 */
fun ldapSecretMoved(
    original: JsonObject,
    d: JsonObject,
): Boolean =
    original.at(BIND_PASSWORD).str == SECRET_MASK &&
        d.at(BIND_PASSWORD).str == SECRET_MASK &&
        LDAP_DESTINATION.any { original.at(it) != d.at(it) }

/** LDAP checks: a turned-on directory needs a host and a search base; the password can't move to a new address. */
fun checkLdap(
    original: JsonObject,
    d: JsonObject,
): FieldErrors =
    buildMap {
        if (d.flag(LDAP_ON)) {
            if (d.text(HOST).isBlank()) put(pathKey(HOST), "Enter the directory's host name to turn LDAP on.")
            if (d.text(SEARCH_BASE).isBlank()) put(pathKey(SEARCH_BASE), "Enter where to look for people to turn LDAP on.")
        }
        if (ldapSecretMoved(original, d)) {
            put(
                pathKey(BIND_PASSWORD),
                "Type the bind password again: a saved password is only sent to the server it was saved for.",
            )
        }
    }

/** Section: LDAP sign-in (`ldap`), with a connection test that uses the unsaved changes. */
val LdapForm =
    FC<Props>("AdminSettingsLdap") {
        val form = useSectionForm("ldap", "ldap", LDAP_RULES, LDAP_LISTS)
        FormFrame {
            this.form = form
            testId = "as-ldap-form"
            onSave = {
                val original = form.state.original
                form.saveSection({ d -> if (original == null) emptyMap() else checkLdap(original, d) }) { _, _ ->
                    refreshSignInMethods()
                    null
                }
            }
            Section {
                title = t("admin-settings.ldap", "LDAP")
                description = t("admin-settings.ldap-desc", "Sign in with a username and password from a directory server.")
                testId = "as-ldap"
                toggleRow(form, LDAP_ON, t("admin-settings.ldap.on", "LDAP sign-in"))
                FieldGrid {
                    textInput(form, path("label"), "Name on the sign-in page", placeholder = "LDAP")
                    textInput(form, HOST, "Host", placeholder = "ldap.example.com", nullable = true)
                    numberInput(form, PORT, "Port", hint = "389, or 636 for LDAPS.")
                    selectInput(
                        form,
                        TLS,
                        "Connection security",
                        listOf(
                            SelectOption("starttls", "StartTLS (upgrade a plain connection)"),
                            SelectOption("ldaps", "LDAPS (TLS from the start)"),
                            SelectOption("none", "None: passwords in clear text"),
                        ),
                        hint = "\"None\" works only when the server allows it (ATRIUM_LDAP_ALLOW_PLAINTEXT).",
                    )
                }
                toggleRow(form, path("validateCert"), "Check the server certificate", "Verify the certificate chain and the host name.")
                FieldGrid {
                    textInput(
                        form,
                        path("caCertPath"),
                        "Extra CA certificates",
                        hint = "Path of a PEM file on the server.",
                        nullable = true,
                    )
                    listInput(
                        form,
                        CIPHERS,
                        "TLS cipher suites",
                        hint = "Comma-separated Java names. Empty uses the defaults.",
                        nullable = true,
                    )
                    numberInput(form, path("connectTimeoutSeconds"), "Timeout (seconds)", hint = "Per step, 1 to 60.")
                }
                FieldGrid {
                    textInput(
                        form,
                        path("bindDn"),
                        "Bind DN",
                        hint = "The account Atrium searches with. Empty searches anonymously.",
                        placeholder = "cn=atrium,ou=services,dc=example,dc=com",
                        nullable = true,
                    )
                    secretInput(form, BIND_PASSWORD, "Bind password")
                }
                FieldGrid {
                    textInput(form, SEARCH_BASE, "Search base", placeholder = "ou=people,dc=example,dc=com", nullable = true)
                    textInput(form, path("searchFilter"), "Search filter", hint = "Optional, e.g. (objectClass=person).", nullable = true)
                }
                FieldGrid {
                    textInput(form, path("usernameAttribute"), "Username attribute", placeholder = "uid")
                    textInput(form, path("emailAttribute"), "Email attribute", placeholder = "mail")
                    textInput(form, path("nameAttribute"), "Name attribute", placeholder = "cn")
                }
                toggleRow(
                    form,
                    path("groupSync"),
                    "Sync groups",
                    "At each sign-in, make the person's LDAP groups in Atrium match the directory.",
                )
                FieldGrid {
                    textInput(form, path("groupAttribute"), "Group attribute", placeholder = "memberOf", nullable = true)
                }
                toggleRow(form, path("createMissingGroups"), "Create missing groups")
                toggleRow(
                    form,
                    path("mergeByEmail"),
                    "Link to existing accounts by email",
                    "A first LDAP sign-in joins the account with the same email. Never links to an admin account.",
                )
                LdapTester { this.form = form }
            }
        }
    }

private external interface LdapTesterProps : Props {
    var form: ConfigForm
}

/** "Test connection": tries the saved settings with the unsaved changes on top, step by step. */
private val LdapTester =
    FC<LdapTesterProps>("AdminSettingsLdapTest") { props ->
        val form = props.form
        val (username, setUsername) = useState("")
        val (password, setPassword) = useState("")
        val (busy, setBusy) = useState(false)
        val (result, setResult) = useState<LdapTestResult?>(null)
        val (problem, setProblem) = useState<String?>(null)

        fun run() {
            val original = form.state.original ?: return
            val draft = form.draft ?: return
            val (normalized, numberErrors) = normalize(draft, LDAP_RULES, LDAP_LISTS)
            val errors = numberErrors + checkLdap(original, normalized).filterKeys { it == pathKey(BIND_PASSWORD) }
            if (errors.isNotEmpty()) {
                form.fail(errors, t("admin-settings.ldap.test-fix", "Fix these fields to test the connection."))
                return
            }
            val changes = mergePatch(original, normalized)
            setBusy(true)
            setResult(null)
            setProblem(null)
            AppScope.launch {
                try {
                    val body =
                        buildJsonObject {
                            if (changes.isNotEmpty()) put("settings", changes)
                            if (username.isNotBlank()) put("username", username.trim())
                            if (password.isNotEmpty()) put("password", password)
                        }
                    setResult(
                        Http.json(
                            LdapTestResult.serializer(),
                            "POST",
                            "/api/v1/admin/settings/ldap/test",
                            body = Http.RequestBody.JsonBody(body),
                        ),
                    )
                } catch (e: ApiProblem) {
                    val fields = e.fieldErrors().mapKeys { (k, _) -> k.removePrefix("settings.") }
                    if (fields.isNotEmpty()) {
                        form.fail(fields, t("admin-settings.ldap.test-fix", "Fix these fields to test the connection."))
                    } else {
                        setProblem(e.text)
                    }
                }
                setBusy(false)
            }
        }

        div {
            className = cx("admin-settings-subsection")
            asDynamic()["data-testid"] = "as-ldap-test"
            div {
                className = cx("admin-settings-row-label")
                +t("admin-settings.ldap.test", "Test the connection")
            }
            note(
                t(
                    "admin-settings.ldap.test-desc",
                    "Connects with these settings, unsaved changes included, and binds with the service account. " +
                        "Add a username to look someone up, and their password to check it too. Nobody is signed in.",
                ),
            )
            FieldGrid {
                TextField {
                    label = "Username to look up"
                    value = username
                    inputId = "as-ldap-test-username"
                    autoComplete = "off"
                    hint = "Optional."
                    onChange = { setUsername(it) }
                }
                TextField {
                    label = "Their password"
                    value = password
                    inputId = "as-ldap-test-password"
                    type = "password"
                    autoComplete = "new-password"
                    hint = "Optional. Never stored."
                    onChange = { setPassword(it) }
                }
            }
            div {
                className = cx("admin-settings-actions", "admin-settings-actions--start")
                Button {
                    variant = ButtonVariant.Secondary
                    icon = IconName.Plug
                    loading = busy
                    testId = "as-ldap-test-run"
                    onClick = { run() }
                    +t("admin-settings.ldap.test-run", "Test connection")
                }
            }
            problem?.let {
                Notice {
                    kind = NoticeKind.Error
                    +it
                }
            }
            result?.let { r ->
                div {
                    asDynamic()["data-testid"] = "as-ldap-test-result"
                    Notice {
                        kind = if (r.ok) NoticeKind.Info else NoticeKind.Error
                        +(if (r.ok) "Every step worked." else "The test stopped at a failed step.")
                    }
                    ol {
                        className = cx("admin-settings-steps")
                        for ((i, step) in r.steps.withIndex()) {
                            li {
                                key = react.Key("$i")
                                className =
                                    cx("admin-settings-step", if (step.ok) "admin-settings-step--ok" else "admin-settings-step--fail")
                                Icon { name = if (step.ok) IconName.Check else IconName.Alert }
                                span {
                                    className = cx("admin-settings-step-name")
                                    +ldapStepLabel(step.step)
                                }
                                span {
                                    className = cx("admin-settings-step-detail")
                                    +listOfNotNull(step.detail, "${step.durationMs} ms").joinToString(" · ")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

/** Readable names of the test steps (unknown steps show as sent). */
fun ldapStepLabel(step: String): String =
    when (step) {
        "connect" -> "Connect"
        "tls", "starttls" -> "Secure the connection"
        "service_bind", "bind" -> "Bind with the service account"
        "search" -> "Look up the user"
        "user_bind" -> "Check the user's password"
        else -> step.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
