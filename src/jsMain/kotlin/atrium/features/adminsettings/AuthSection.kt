package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.Group
import atrium.core.server.Paging
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Chip
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.cx
import atrium.core.ui.id
import atrium.core.ui.role
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import react.ChildrenBuilder
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useEffectOnce
import react.useId
import react.useState

private val SIGNUP = path("signupEnabled")
private val DEFAULT_ROLE = path("defaultRole")
private val DEFAULT_GROUPS = path("defaultGroupIds")
private val PASSWORD_LOGIN = path("passwordLoginEnabled")
private val MIN_LENGTH = path("passwordMinLength")
private val SESSION_TTL = path("sessionTtlSeconds")
private val SESSION_MAX = path("sessionAbsoluteMaxTtlSeconds")
private val CONTACT_EMAIL = path("adminContactEmail")
private val PENDING_TITLE = path("pendingTitle")
private val PENDING_MESSAGE = path("pendingMessage")

private val AUTH_RULES = listOf(NumberRule(MIN_LENGTH, "Minimum length", min = 6.0, max = 128.0))

/** Session lifetimes the server accepts (config.md `auth`), in seconds. */
val SESSION_TTL_RANGE = 300L..31_536_000L
val SESSION_MAX_RANGE = 3_600L..31_536_000L

/** A duration unit of the session fields. */
data class DurationUnit(
    val seconds: Long,
    val one: String,
    val many: String,
)

val DURATION_UNITS =
    listOf(
        DurationUnit(86_400, "day", "days"),
        DurationUnit(3_600, "hour", "hours"),
        DurationUnit(60, "minute", "minutes"),
        DurationUnit(1, "second", "seconds"),
    )

/** The largest unit that divides [seconds] evenly (7 days for 604800, 90 minutes for 5400). */
fun durationUnitOf(seconds: Long): DurationUnit = DURATION_UNITS.first { seconds % it.seconds == 0L }

/** "7 days", "1 hour", "90 minutes". */
fun describeDuration(seconds: Long): String {
    val u = durationUnitOf(seconds)
    val n = seconds / u.seconds
    return "$n ${if (n == 1L) u.one else u.many}"
}

/** A whole-number duration field's value in seconds, or null while it holds unfinished text. */
private fun JsonObject.seconds(p: Path): Long? = (at(p) as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull

/** Checks of the `auth` form that the server would refuse (config.md `auth`). */
fun checkAuth(d: JsonObject): FieldErrors =
    buildMap {
        val ttl = d.seconds(SESSION_TTL)
        val max = d.seconds(SESSION_MAX)
        if (ttl == null) {
            put(pathKey(SESSION_TTL), "Enter a whole number.")
        } else if (ttl !in SESSION_TTL_RANGE) {
            put(pathKey(SESSION_TTL), "Must be between 5 minutes and 365 days.")
        }
        if (max == null) {
            put(pathKey(SESSION_MAX), "Enter a whole number.")
        } else if (max !in SESSION_MAX_RANGE) {
            put(pathKey(SESSION_MAX), "Must be between 1 hour and 365 days.")
        } else if (ttl != null && max < ttl) {
            put(pathKey(SESSION_MAX), "Must be at least as long as the idle limit (${describeDuration(ttl)}).")
        }
        checkEmail(d.text(CONTACT_EMAIL))?.let { put(pathKey(CONTACT_EMAIL), it) }
        checkLength(d.text(PENDING_TITLE), "The title", 200)?.let { put(pathKey(PENDING_TITLE), it) }
        checkLength(d.text(PENDING_MESSAGE), "The message", 2000)?.let { put(pathKey(PENDING_MESSAGE), it) }
    }

/** Admin › Settings › Sign-in: the methods on offer, accounts and sessions, LDAP, single sign-on, trusted header. */
val AuthSection =
    FC<Props>("AdminSettingsAuth") {
        useEffectOnce { AppScope.launch { Auth.refreshMethods() } }
        div {
            className = cx("admin-settings-stack")
            SignInMethods {}
            AuthForm {}
            LdapForm {}
            OauthForm {}
            TrustedHeaderInfo {}
        }
    }

/** Ask the server again what the sign-in page offers (after a save in this section). */
internal fun refreshSignInMethods() {
    AppScope.launch { Auth.refreshMethods() }
}

private val SignInMethods =
    FC<Props>("AdminSettingsSignInMethods") {
        val auth = useStore(Auth)
        val m = auth.methods
        Section {
            title = t("admin-settings.auth.methods", "Sign-in methods")
            description = t("admin-settings.auth.methods-desc", "What the sign-in page offers right now.")
            testId = "as-auth-methods"
            ul {
                className = cx("admin-settings-status")
                statusRow(
                    "password",
                    "Email and password",
                    m?.passwordLogin == true,
                    if (m?.signupEnabled == true) "Anyone can create an account." else "Only people with an account can sign in.",
                )
                statusRow("ldap", "LDAP", m?.ldap != null, m?.ldap?.let { "Shown as \"${it.label}\"." } ?: "Set up below.")
                val providers = m?.oauthProviders.orEmpty()
                statusRow(
                    "oauth",
                    "Single sign-on",
                    providers.isNotEmpty(),
                    if (providers.isEmpty()) "No providers are configured on the server." else providers.joinToString(", ") { it.label },
                )
                statusRow(
                    "trusted",
                    "Trusted header",
                    m?.trustedHeader == true,
                    "A proxy in front of Atrium signs people in. Set in the server's environment.",
                )
            }
        }
    }

private fun ChildrenBuilder.statusRow(
    id: String,
    label: String,
    on: Boolean,
    detail: String,
) {
    li {
        className = cx("admin-settings-status-row")
        asDynamic()["data-testid"] = "as-method-$id"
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

private val AuthForm =
    FC<Props>("AdminSettingsAuthForm") {
        val form = useSectionForm("auth", "auth", AUTH_RULES)
        FormFrame {
            this.form = form
            testId = "as-auth-form"
            onSave = {
                form.saveSection(::checkAuth) { _, _ ->
                    refreshSignInMethods()
                    null
                }
            }
            Section {
                title = t("admin-settings.auth.accounts", "Accounts")
                description = t("admin-settings.auth.accounts-desc", "Who can create an account and what new accounts start with.")
                testId = "as-auth-accounts"
                toggleRow(
                    form,
                    SIGNUP,
                    t("admin-settings.auth.signup", "Allow sign-ups"),
                    t("admin-settings.auth.signup-desc", "Anyone who can reach the sign-in page can create an account."),
                )
                toggleRow(
                    form,
                    path("signupPasswordConfirmation"),
                    t("admin-settings.auth.confirm", "Ask for the password twice"),
                    t("admin-settings.auth.confirm-desc", "The sign-up form asks people to repeat their password."),
                )
                selectInput(
                    form,
                    DEFAULT_ROLE,
                    t("admin-settings.auth.role", "Role of new accounts"),
                    listOf(
                        SelectOption("pending", "Pending: an admin approves them first"),
                        SelectOption("user", "User: they can start right away"),
                    ),
                    hint =
                        t(
                            "admin-settings.auth.role-hint",
                            "For sign-ups and first sign-ins through LDAP, single sign-on or a trusted header.",
                        ),
                )
                DefaultGroups { this.form = form }
            }
            Section {
                title = t("admin-settings.auth.passwords", "Passwords and API keys")
                testId = "as-auth-passwords"
                toggleRow(
                    form,
                    PASSWORD_LOGIN,
                    t("admin-settings.auth.password-login", "Email and password sign-in"),
                    t("admin-settings.auth.password-login-desc", "Turn off to allow only LDAP, single sign-on or a trusted header."),
                )
                if (form.draft?.flag(PASSWORD_LOGIN) == false && form.state.original?.flag(PASSWORD_LOGIN) == true) {
                    note(
                        t(
                            "admin-settings.auth.password-off-warn",
                            "People who sign in with a password, you included, won't be able to sign in again this way. Signed-in sessions stay.",
                        ),
                    )
                }
                numberInput(
                    form,
                    MIN_LENGTH,
                    t("admin-settings.auth.min-length", "Minimum password length"),
                    hint = t("admin-settings.auth.min-length-hint", "6 to 128 characters. Applies to new passwords."),
                )
                toggleRow(
                    form,
                    path("apiKeysEnabled"),
                    t("admin-settings.auth.api-keys", "API keys"),
                    t(
                        "admin-settings.auth.api-keys-desc",
                        "Let people create keys to use the API from scripts. Turning this off stops existing keys.",
                    ),
                )
            }
            Section {
                title = t("admin-settings.auth.sessions", "Sessions")
                description =
                    t("admin-settings.auth.sessions-desc", "How long people stay signed in. Changes apply at each session's next use.")
                testId = "as-auth-sessions"
                FieldGrid {
                    DurationInput {
                        this.form = form
                        this.path = SESSION_TTL
                        label = t("admin-settings.auth.idle", "Sign out after being idle for")
                    }
                    DurationInput {
                        this.form = form
                        this.path = SESSION_MAX
                        label = t("admin-settings.auth.absolute", "Sign out at the latest after")
                    }
                }
            }
            Section {
                title = t("admin-settings.auth.pending", "Waiting screen")
                description = t("admin-settings.auth.pending-desc", "What people see while their new account waits for approval.")
                testId = "as-auth-pending"
                toggleRow(form, path("showAdminContact"), t("admin-settings.auth.contact", "Show who to ask"))
                textInput(
                    form,
                    CONTACT_EMAIL,
                    t("admin-settings.auth.contact-email", "Contact email"),
                    hint = t("admin-settings.auth.contact-email-hint", "Leave empty to show the longest-serving admin's address."),
                    type = "email",
                    nullable = true,
                )
                textInput(
                    form,
                    PENDING_TITLE,
                    t("admin-settings.auth.pending-title", "Title"),
                    placeholder = "Waiting for approval",
                    nullable = true,
                )
                textAreaInput(
                    form,
                    PENDING_MESSAGE,
                    t("admin-settings.auth.pending-message", "Message"),
                    hint = t("admin-settings.auth.pending-message-hint", "Plain text, up to 2000 characters."),
                    rows = 3,
                    nullable = true,
                )
            }
        }
    }

private external interface FormFieldProps : Props {
    var form: ConfigForm
}

/** The groups every new account joins: toggle chips over the server's groups. */
private val DefaultGroups =
    FC<FormFieldProps>("AdminSettingsDefaultGroups") { props ->
        val form = props.form
        val (groups, setGroups) = useState<List<Group>?>(null)
        val (problem, setProblem) = useState<String?>(null)
        val labelId = "g" + useId()
        useEffectOnce {
            try {
                setGroups(Paging.all { c -> Server.usersGroups.listGroups(cursor = c, limit = 200) })
            } catch (e: ApiProblem) {
                setProblem(e.text)
            }
        }
        val selected = (form.draft?.at(DEFAULT_GROUPS) as? JsonArray).orEmpty().mapNotNull { it.str }
        val locked = form.locked(DEFAULT_GROUPS)
        div {
            className = cx("admin-settings-field")
            asDynamic()["data-testid"] = "as-auth-groups"
            div {
                id = id(labelId)
                className = cx("ui-field-label")
                +t("admin-settings.auth.groups", "Groups of new accounts")
            }
            div {
                className = cx("admin-settings-chips")
                role = role("group")
                asDynamic()["aria-labelledby"] = labelId
                when {
                    problem != null -> {
                        span {
                            className = cx("admin-settings-text")
                            +problem
                        }
                    }

                    groups == null -> {
                        span {
                            className = cx("admin-settings-text")
                            +"Loading groups…"
                        }
                    }

                    groups.isEmpty() && selected.isEmpty() -> {
                        span {
                            className = cx("admin-settings-text")
                            +t("admin-settings.auth.groups-none", "There are no groups yet. Create them under Admin › Groups.")
                        }
                    }

                    else -> {
                        val known =
                            groups.map { it.id to it.name } +
                                selected.filter { s -> groups.none { it.id == s } }.map { it to "Deleted group" }
                        for ((gid, name) in known) {
                            Chip {
                                key = react.Key(gid)
                                label = name
                                pressed = gid in selected
                                testId = "as-auth-group-$gid"
                                onClick = {
                                    if (!locked) {
                                        val next = if (gid in selected) selected - gid else selected + gid
                                        form.set(DEFAULT_GROUPS, stringArray(next))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            span {
                className = cx("ui-field-hint")
                +(
                    form.lockedHint(DEFAULT_GROUPS)
                        ?: t("admin-settings.auth.groups-hint", "Every new account joins these, however it was created.")
                )
            }
            form.error(DEFAULT_GROUPS)?.let {
                span {
                    className = cx("ui-field-error")
                    +it
                }
            }
        }
    }

private external interface DurationProps : Props {
    var form: ConfigForm
    var path: Path
    var label: String
}

/**
 * A duration stored in seconds, edited as a whole number and a unit. While the number is not a whole number, the
 * draft holds the typed text (the form's check reports it).
 */
private val DurationInput =
    FC<DurationProps>("AdminSettingsDuration") { props ->
        val form = props.form
        val p = props.path
        val value = form.draft?.at(p) as? JsonPrimitive
        val secs = value?.takeIf { !it.isString }?.longOrNull
        val (unitSecs, setUnitSecs) = useState<Long?>(null)
        // A value from the server (or a discard) picks the unit that shows it best.
        useEffect(form.state.original?.at(p)) { setUnitSecs(null) }
        val unit = DURATION_UNITS.firstOrNull { it.seconds == unitSecs } ?: secs?.let { durationUnitOf(it) } ?: DURATION_UNITS[1]
        val text =
            when {
                value != null && value.isString -> value.content
                secs != null && secs % unit.seconds == 0L -> (secs / unit.seconds).toString()
                secs != null -> (secs.toDouble() / unit.seconds).toString()
                else -> ""
            }
        val fid = form.fieldId(p)
        val locked = form.locked(p)

        fun store(
            t: String,
            u: DurationUnit,
        ) {
            // the unit shown stays while typing (an emptied field would otherwise fall back to hours)
            if (unitSecs == null) setUnitSecs(u.seconds)
            val n = t.trim().toLongOrNull()
            if (n != null && n >= 0) form.set(p, JsonPrimitive(n * u.seconds)) else form.setText(p, t)
        }
        div {
            className = cx("admin-settings-duration")
            TextField {
                label = props.label
                this.value = text
                inputId = fid
                disabled = locked
                autoComplete = "off"
                asDynamic().inputMode = "numeric"
                hint = form.lockedHint(p) ?: secs?.let { describeDuration(it) }
                error = form.error(p)
                onChange = { store(it, unit) }
            }
            SelectField {
                label = "${props.label}: unit"
                hideLabel = true
                inputId = "$fid-unit"
                this.value = unit.seconds.toString()
                options = DURATION_UNITS.map { SelectOption(it.seconds.toString(), it.many) }
                disabled = locked
                onChange = { v ->
                    val u = DURATION_UNITS.first { it.seconds.toString() == v }
                    setUnitSecs(u.seconds)
                    store(text, u)
                }
            }
        }
    }

private val TrustedHeaderInfo =
    FC<Props>("AdminSettingsTrustedHeader") {
        val auth = useStore(Auth)
        val on = auth.methods?.trustedHeader == true
        Section {
            title = t("admin-settings.trusted", "Trusted header")
            description =
                t(
                    "admin-settings.trusted-desc",
                    "A reverse proxy that already knows who people are can sign them in by passing their email in a header.",
                )
            testId = "as-trusted-header"
            SettingRow {
                label = if (on) "On" else "Off"
                description =
                    if (on) {
                        "The proxy's header signs people in; new people get the role and groups of new accounts above."
                    } else {
                        "Set ATRIUM_AUTH_TRUSTED_EMAIL_HEADER (and optionally ATRIUM_AUTH_TRUSTED_NAME_HEADER, " +
                            "ATRIUM_AUTH_TRUSTED_GROUPS_HEADER) and ATRIUM_TRUSTED_PROXIES with the proxy's addresses, then restart the server."
                    }
                Tag {
                    tone = if (on) TagTone.Ok else TagTone.Muted
                    +(if (on) "On" else "Off")
                }
            }
        }
    }
