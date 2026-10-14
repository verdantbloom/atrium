package atrium.features.automations

import atrium.core.format.Format
import atrium.core.server.ApiProblem
import atrium.core.server.AutomationsSettings
import atrium.core.server.AutomationsSettingsUpdate
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.p
import react.useEffect
import react.useState

/** One number of the `automations` settings section (config.md `automations.*`). */
data class AdminKnob(
    val key: String,
    val label: String,
    val hint: String,
    val range: IntRange,
    val read: (AutomationsSettings) -> Int,
)

object AutomationsAdmin {
    val knobs =
        listOf(
            AdminKnob("maxPerUser", "Automations per person", "One more is refused.", 1..1000) { it.maxPerUser },
            AdminKnob("minIntervalMinutes", "Minimum minutes between runs", "Repeating schedules closer than this are refused.", 1..10080) {
                it.minIntervalMinutes
            },
            AdminKnob(
                "pauseAfterFailures",
                "Pause after failed runs in a row",
                "The owner is told when it pauses.",
                1..100,
            ) { it.pauseAfterFailures },
            AdminKnob(
                "runTimeoutMinutes",
                "Run time limit (minutes)",
                "Longer runs are stopped and fail.",
                1..240,
            ) { it.runTimeoutMinutes },
            AdminKnob(
                "runRetentionDays",
                "Keep run history (days)",
                "Older runs are deleted; their chats stay.",
                1..3650,
            ) { it.runRetentionDays },
            AdminKnob(
                "onceGraceHours",
                "Late one-time runs (hours)",
                "A one-time run missed while the server was down still runs within this.",
                0..168,
            ) {
                it.onceGraceHours
            },
            AdminKnob(
                "maxConcurrentRuns",
                "Runs at the same time",
                "Per server instance; more wait their turn.",
                1..100,
            ) { it.maxConcurrentRuns },
        )

    /** The values as typed, by key. */
    fun values(s: AutomationsSettings): Map<String, String> = knobs.associate { it.key to it.read(s).toString() }

    /** Problems by key: not a whole number, or out of range. */
    fun validate(values: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (k in knobs) {
            val n = values[k.key]?.trim()?.toIntOrNull()
            if (n == null || n !in k.range) out[k.key] = "A whole number from ${k.range.first} to ${k.range.last}."
        }
        return out
    }

    /** The changed values as a patch (null when nothing changed); locked keys are never sent. */
    fun patch(
        s: AutomationsSettings,
        values: Map<String, String>,
    ): AutomationsSettingsUpdate? {
        fun changed(key: String): Int? {
            val knob = knobs.first { it.key == key }
            val n = values[key]?.trim()?.toIntOrNull() ?: return null
            return n.takeIf { it != knob.read(s) && key !in s.lockedFields }
        }
        val body =
            AutomationsSettingsUpdate(
                maxPerUser = changed("maxPerUser"),
                minIntervalMinutes = changed("minIntervalMinutes"),
                pauseAfterFailures = changed("pauseAfterFailures"),
                runTimeoutMinutes = changed("runTimeoutMinutes"),
                runRetentionDays = changed("runRetentionDays"),
                onceGraceHours = changed("onceGraceHours"),
                maxConcurrentRuns = changed("maxConcurrentRuns"),
            )
        return body.takeIf { it != AutomationsSettingsUpdate() }
    }
}

/** Admin › Automations: the limits of everyone's automations (`GET`/`PATCH /admin/settings/automations`). */
val AutomationsAdminTab =
    FC<Props>("AutomationsAdminTab") {
        val (settings, setSettings) = useState<AutomationsSettings?>(null)
        val (loadError, setLoadError) = useState<ApiProblem?>(null)
        val (values, setValues) = useState<Map<String, String>>(emptyMap())
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (formError, setFormError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val (version, setVersion) = useState(0)

        useEffect(version) {
            try {
                val s = Server.automations.getAutomationsSettings()
                setSettings(s)
                setValues(AutomationsAdmin.values(s))
                setLoadError(null)
            } catch (e: ApiProblem) {
                setLoadError(e)
            }
        }

        div {
            className = cx("automations-admin")
            asDynamic()["data-testid"] = "automations-admin"
            h1 {
                className = cx("ui-page-title")
                +"Automations"
            }
            p {
                className = cx("ui-page-sub")
                +"Limits for everyone's scheduled prompts. "
                +"Stored automations keep running; their schedules are checked again when next edited."
            }
            when {
                loadError != null -> {
                    LoadFailed {
                        message = "Couldn't load the settings: ${loadError.text}"
                        onRetry = { setVersion { it + 1 } }
                    }
                }

                settings == null -> {
                    Skeleton { lines = 6 }
                }

                else -> {
                    val s = settings

                    fun save() {
                        if (saving) return
                        val errs = AutomationsAdmin.validate(values)
                        setErrors(errs)
                        if (errs.isNotEmpty()) {
                            setFormError("Check the highlighted fields.")
                            return
                        }
                        val body = AutomationsAdmin.patch(s, values)
                        if (body == null) {
                            Toasts.show("Nothing to save", ToastKind.Info)
                            return
                        }
                        setFormError(null)
                        setSaving(true)
                        AppScope.launch {
                            try {
                                val saved = Server.automations.updateAutomationsSettings(body, ifMatch = s.version)
                                setSettings(saved)
                                setValues(AutomationsAdmin.values(saved))
                                Toasts.show("Automation limits saved", ToastKind.Ok)
                            } catch (e: ApiProblem) {
                                when {
                                    e.code == ApiProblem.VERSION_MISMATCH -> {
                                        setFormError(
                                            "Another admin changed these settings meanwhile. The page shows their values now; make your change again.",
                                        )
                                        setVersion { it + 1 }
                                    }

                                    e.code == ApiProblem.VALIDATION_FAILED && e.errors.isNotEmpty() -> {
                                        setErrors(e.errors.associate { it.field to it.message.replaceFirstChar { c -> c.uppercase() } })
                                        setFormError("Check the highlighted fields.")
                                    }

                                    e.code == "settings.locked" -> {
                                        setFormError(e.detail ?: "A value is set by the server environment.")
                                        setVersion { it + 1 }
                                    }

                                    else -> {
                                        setFormError(e.text)
                                    }
                                }
                            } finally {
                                setSaving(false)
                            }
                        }
                    }

                    form {
                        className = cx("ui-card", "automations-admin-form")
                        noValidate = true
                        ariaLabel = "Automation limits"
                        onSubmit = { e ->
                            e.preventDefault()
                            save()
                        }
                        if (s.lockedFields.isNotEmpty()) {
                            Notice {
                                kind = NoticeKind.Info
                                +"Some values are set by the server environment and can't be changed here."
                            }
                        }
                        div {
                            className = cx("automations-grid")
                            for (k in AutomationsAdmin.knobs) {
                                val locked = k.key in s.lockedFields
                                TextField {
                                    key = react.Key(k.key)
                                    label = k.label
                                    type = "number"
                                    inputId = "automations-admin-${k.key}"
                                    value = values[k.key] ?: ""
                                    disabled = locked
                                    error = errors[k.key]
                                    hint = if (locked) "Set by the server environment." else "${k.hint} ${k.range.first}–${k.range.last}."
                                    onChange = { v -> setValues { it + (k.key to v) } }
                                }
                            }
                        }
                        formError?.let {
                            div {
                                role = atrium.core.ui.role("alert")
                                asDynamic()["data-testid"] = "automations-admin-error"
                                Notice {
                                    kind = NoticeKind.Error
                                    +it
                                }
                            }
                        }
                        div {
                            className = cx("automations-actions")
                            Button {
                                variant = ButtonVariant.Primary
                                submit = true
                                loading = saving
                                icon = IconName.Check
                                testId = "automations-admin-save"
                                +"Save"
                            }
                            s.updatedAt?.let { at ->
                                p {
                                    className = cx("automations-hint")
                                    +"Last changed ${Format.dateTime(
                                        Format.epochSeconds(at),
                                    )}${s.updatedBy?.let { " by ${it.name}" } ?: ""}."
                                }
                            }
                        }
                    }
                }
            }
        }
    }
