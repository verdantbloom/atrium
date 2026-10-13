package atrium.features.adminsettings

import atrium.core.config.Config
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.ui.SelectOption
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import react.ChildrenBuilder
import react.FC
import react.Props

val CODE_RULES =
    listOf(
        NumberRule(path("CODE_EXECUTION_JUPYTER_TIMEOUT"), "Time limit", min = 1.0),
        NumberRule(path("CODE_INTERPRETER_JUPYTER_TIMEOUT"), "Time limit", min = 1.0),
    )

private val ENGINES =
    listOf(
        SelectOption("pyodide", "In the browser (Pyodide)"),
        SelectOption("jupyter", "Jupyter server"),
    )

/** Jupyter needs a URL, and a token or password when that sign-in is chosen. */
fun checkCode(d: JsonObject): FieldErrors =
    buildMap {
        for (prefix in listOf("CODE_EXECUTION", "CODE_INTERPRETER")) {
            if (d.text(path("${prefix}_ENGINE")) != "jupyter") continue
            val url = path("${prefix}_JUPYTER_URL")
            checkUrl(d.text(url), optional = false)?.let { put(pathKey(url), it) }
            when (d.text(path("${prefix}_JUPYTER_AUTH"))) {
                "token" -> {
                    val p = path("${prefix}_JUPYTER_AUTH_TOKEN")
                    if (d.text(p).isBlank()) put(pathKey(p), "Enter the token.")
                }

                "password" -> {
                    val p = path("${prefix}_JUPYTER_AUTH_PASSWORD")
                    if (d.text(p).isBlank()) put(pathKey(p), "Enter the password.")
                }
            }
        }
    }

private fun ChildrenBuilder.jupyter(
    form: ConfigForm,
    prefix: String,
) {
    if (form.text(path("${prefix}_ENGINE")) != "jupyter") return
    textInput(form, path("${prefix}_JUPYTER_URL"), "Jupyter URL", type = "url", placeholder = "http://jupyter:8888")
    FieldGrid {
        selectInput(
            form,
            path("${prefix}_JUPYTER_AUTH"),
            "Sign-in",
            listOf(SelectOption("", "None"), SelectOption("token", "Token"), SelectOption("password", "Password")),
        )
        when (form.text(path("${prefix}_JUPYTER_AUTH"))) {
            "token" -> secretInput(form, path("${prefix}_JUPYTER_AUTH_TOKEN"), "Token")
            "password" -> secretInput(form, path("${prefix}_JUPYTER_AUTH_PASSWORD"), "Password")
        }
        numberInput(form, path("${prefix}_JUPYTER_TIMEOUT"), "Time limit (seconds)")
    }
}

/** Admin › Settings › Code execution: running code blocks, and the code interpreter models can use. */
val CodeSection =
    FC<Props>("AdminSettingsCode") {
        val form = useConfigForm("code", CODE_RULES) { AdminSettingsApi.codeExecution() }
        FormFrame {
            this.form = form
            testId = "as-code-form"
            onSave = {
                form.save(::checkCode) { body, _ ->
                    val saved = AdminSettingsApi.saveCodeExecution(body)
                    AppScope.launch { runCatching { Config.load() } }
                    saved
                }
            }
            Section {
                title = t("admin-settings.code.run", "Run code")
                description = t("admin-settings.code.run-desc", "A run button on code blocks in replies.")
                toggleRow(form, path("ENABLE_CODE_EXECUTION"), "Code execution")
                selectInput(form, path("CODE_EXECUTION_ENGINE"), "Runs in", ENGINES)
                jupyter(form, "CODE_EXECUTION")
            }
            Section {
                title = t("admin-settings.code.interpreter", "Code interpreter")
                description = t("admin-settings.code.interpreter-desc", "Models write and run code while they answer.")
                toggleRow(form, path("ENABLE_CODE_INTERPRETER"), "Code interpreter")
                selectInput(form, path("CODE_INTERPRETER_ENGINE"), "Runs in", ENGINES)
                jupyter(form, "CODE_INTERPRETER")
                textAreaInput(
                    form,
                    path("CODE_INTERPRETER_PROMPT_TEMPLATE"),
                    "Instructions for the model",
                    hint = "Empty uses the server's built-in instructions.",
                    rows = 4,
                )
            }
        }
    }
