package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectOption
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import react.ChildrenBuilder
import react.FC
import react.Props

private fun exec(vararg k: String) = path("execution", *k)

private fun interp(vararg k: String) = path("interpreter", *k)

val CODE_RULES =
    listOf(
        NumberRule(exec("jupyter", "timeoutSeconds"), "Time limit", min = 1.0, max = 3600.0),
        NumberRule(interp("jupyter", "timeoutSeconds"), "Time limit", min = 1.0, max = 3600.0, empty = JsonNull),
        NumberRule(path("sessions", "idleMinutes"), "Idle minutes", min = 1.0, max = 1440.0),
        NumberRule(path("sessions", "maxKernels"), "Kernels", min = 1.0, max = 500.0),
        NumberRule(path("maxOutputBytes"), "Output", min = 1024.0, max = 1_048_576.0),
    )

val CODE_SECRETS: List<SecretRule> =
    listOf("execution", "interpreter").flatMap { part ->
        listOf(
            SecretRule(path(part, "jupyter", "token"), listOf(path(part, "jupyter", "url"))),
            SecretRule(path(part, "jupyter", "password"), listOf(path(part, "jupyter", "url"))),
        )
    }

val CODE_ENGINES =
    listOf(
        SelectOption("pyodide", "In the browser (Pyodide)"),
        SelectOption("jupyter", "On a Jupyter server"),
    )

val JUPYTER_AUTH = listOf(SelectOption("none", "None"), SelectOption("token", "Token"), SelectOption("password", "Password"))

/** Jupyter URLs may hold `{{USER_ID}}`; anything else must be an http(s) URL. */
fun checkCode(d: JsonObject): FieldErrors =
    buildMap {
        for (p in listOf(exec("jupyter", "url"), interp("jupyter", "url"))) {
            val v = d.text(p).replace("{{USER_ID}}", "user")
            checkUrl(v)?.let { put(pathKey(p), it) }
        }
        if (d.text(exec("engine")) == "jupyter" && d.text(exec("jupyter", "url")).isBlank()) {
            put(pathKey(exec("jupyter", "url")), "Jupyter needs the server's URL.")
        }
    }

private fun ChildrenBuilder.jupyterFields(
    form: ConfigForm,
    part: String,
    override: Boolean,
) {
    val p = { k: String -> path(part, "jupyter", k) }
    val auth = form.text(p("auth"))
    FieldGrid {
        textInput(
            form,
            p("url"),
            "Jupyter URL",
            hint =
                if (override) {
                    "Empty: the code execution server."
                } else {
                    "For example http://jupyter:8888. {{USER_ID}} gives each person their own server."
                },
            type = "url",
            nullable = true,
        )
        selectInput(
            form,
            p("auth"),
            "Sign-in",
            if (override) listOf(SelectOption("", "Same as code execution")) + JUPYTER_AUTH else JUPYTER_AUTH,
        )
        if (auth == "token") knobSecret(form, p("token"), "Token")
        if (auth == "password") knobSecret(form, p("password"), "Password")
        numberInput(
            form,
            p("timeoutSeconds"),
            "Time limit per run (seconds)",
            hint = if (override) "Empty: the code execution value." else "1 to 3600.",
        )
    }
}

/**
 * Admin › Settings › Code execution: the Run button on code blocks and the code interpreter of the models
 * (features/code.md), each in the browser (Pyodide, nothing to install) or on a Jupyter server.
 */
val CodeSection =
    FC<Props>("AdminSettingsCode") {
        val form = useKnobForm("code", "code", CODE_RULES)
        val execEngine = form.text(exec("engine"))
        val interpEngine = form.text(interp("engine"))
        FormFrame {
            this.form = form
            testId = "as-code-form"
            onSave = { form.saveKnob(CODE_SECRETS, check = ::checkCode) }
            Section {
                title = t("admin-settings.code.execution", "Code execution")
                description = t("admin-settings.code.execution-desc", "A Run button on code blocks in replies.")
                testId = "as-code-execution"
                toggleRow(form, exec("enabled"), "Code execution", "Show the Run button on code blocks.")
                selectInput(form, exec("engine"), "Where code runs", CODE_ENGINES)
                if (execEngine == "pyodide") {
                    note(
                        t(
                            "admin-settings.code.pyodide",
                            "Pyodide runs Python in each person's browser; the server runs nothing and there's nothing to set up.",
                        ),
                    )
                } else {
                    jupyterFields(form, "execution", override = false)
                }
            }
            Section {
                title = t("admin-settings.code.interpreter", "Code interpreter")
                description = t("admin-settings.code.interpreter-desc", "Models write and run code to answer (a tool in chats).")
                testId = "as-code-interpreter"
                toggleRow(form, interp("enabled"), "Code interpreter", "Offer the code interpreter to models.")
                selectInput(form, interp("engine"), "Where code runs", CODE_ENGINES)
                if (interpEngine == "jupyter") jupyterFields(form, "interpreter", override = true)
                textAreaInput(
                    form,
                    interp("promptTemplate"),
                    "Instructions for the model",
                    hint = "Empty uses the built-in instructions.",
                    rows = 4,
                    nullable = true,
                )
            }
            if (execEngine == "jupyter" || interpEngine == "jupyter") {
                Section {
                    title = t("admin-settings.code.sessions", "Jupyter sessions")
                    testId = "as-code-sessions"
                    if (!form.flag(path("sessions", "sharedServerAcknowledged")) &&
                        !form.text(exec("jupyter", "url")).contains("{{USER_ID}}")
                    ) {
                        Notice {
                            kind = NoticeKind.Warn
                            +t(
                                "admin-settings.code.shared-warning",
                                "On one shared Jupyter server, everyone's code can reach other people's kernels and files. Confirm below to use it anyway, or give each person their own server with {{USER_ID}} in the URL.",
                            )
                        }
                    }
                    toggleRow(
                        form,
                        path("sessions", "sharedServerAcknowledged"),
                        "I understand the server is shared",
                        "Needed to use one Jupyter server for everyone.",
                    )
                    FieldGrid {
                        numberInput(form, path("sessions", "idleMinutes"), "Stop idle kernels after (minutes)", hint = "1 to 1440.")
                        numberInput(form, path("sessions", "maxKernels"), "Kernels at once", hint = "1 to 500.")
                    }
                }
            }
            Section {
                title = t("admin-settings.code.output", "Output")
                testId = "as-code-output"
                FieldGrid {
                    numberInput(form, path("maxOutputBytes"), "Most output kept per run (bytes)", hint = "1024 to 1048576.")
                }
            }
        }
    }
