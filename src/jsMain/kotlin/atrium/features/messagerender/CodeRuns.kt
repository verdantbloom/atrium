package atrium.features.messagerender

import atrium.app.Seams
import atrium.core.i18n.t
import atrium.core.runs.CodeConsent
import atrium.core.runs.CodeDecision
import atrium.core.runs.CodeQuestion
import atrium.core.server.ApiProblem
import atrium.core.server.CodeConfig
import atrium.core.server.CodeEngine
import atrium.core.server.CodeExecutionRequest
import atrium.core.server.CodeLanguage
import atrium.core.server.FilePurpose
import atrium.core.server.RunInputAnswerCodeResult
import atrium.core.server.RunInputRequest
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import web.blob.Blob

/** Whether code can run, and where (`GET /code/config`); null until loaded (or when it could not be). */
object CodeSupport : Store<CodeConfig?>(null) {
    private var job: Job? = null

    fun reload() {
        job?.cancel()
        job =
            AppScope.launch {
                try {
                    set(Server.code.getCodeConfig())
                } catch (_: ApiProblem) {
                    set(null)
                }
            }
    }

    fun clear() {
        job?.cancel()
        set(null)
    }

    /** The Run button is offered (feature on and the caller holds `features.code_interpreter`). */
    val canRun: Boolean get() = value?.execution?.available == true
}

/** One Run of a code block in a reply. */
data class CodeRunState(
    val running: Boolean,
    /** `ok`, `error`, `timeout` once done. */
    val status: String? = null,
    val stdout: String = "",
    val stderr: String = "",
    val result: String? = null,
    val error: String? = null,
    /** Image sources: `data:image/png;base64,…` (browser) or the stored file's content URL (Jupyter). */
    val images: List<String> = emptyList(),
    val durationMs: Int? = null,
    val truncated: Boolean = false,
    /** `browser` or `jupyter`. */
    val engine: String = "browser",
    /** Python is being loaded for the first time. */
    val starting: Boolean = false,
)

/**
 * Runs of code blocks (the Run button, features/code.md "Code execution"), keyed by `<run key>#<fence index>`, where
 * the run key names one text block of one reply. With the `pyodide` engine the browser runs the code ([Pyodide]);
 * with `jupyter` the server does (`POST /code/executions`). Results are kept for this tab only (they are not stored
 * on the server).
 */
object CodeRuns : Store<Map<String, CodeRunState>>(emptyMap()) {
    private val languages = setOf("python", "py", "python3")

    fun runnable(language: String): Boolean = language.lowercase() in languages

    fun key(
        runKey: String,
        fence: Int,
    ) = "$runKey#$fence"

    /** The outputs of one text block (fence index → output HTML), for [Markdown.render]. */
    fun outputsFor(
        runKey: String,
        all: Map<String, CodeRunState>,
    ): Map<Int, String> {
        val prefix = "$runKey#"
        return all.entries
            .filter { it.key.startsWith(prefix) }
            .associate { (k, v) -> k.removePrefix(prefix).toInt() to outputHtml(v) }
    }

    fun run(
        runKey: String,
        fence: Int,
        code: String,
        chatId: String?,
    ) {
        val k = key(runKey, fence)
        if (value[k]?.running == true) return
        val config = CodeSupport.value ?: return
        val jupyter = config.execution.engine == CodeEngine.Jupyter
        update {
            it +
                (k to CodeRunState(running = true, engine = if (jupyter) "jupyter" else "browser", starting = !jupyter && !Pyodide.loaded))
        }
        AppScope.launch {
            val done =
                if (jupyter) {
                    onServer(code, chatId)
                } else {
                    val r =
                        Pyodide.run(code, session(chatId), config.execution.timeoutSeconds) { stream, text ->
                            edit(k) {
                                if (stream ==
                                    "stderr"
                                ) {
                                    it.copy(stderr = it.stderr + text, starting = false)
                                } else {
                                    it.copy(stdout = it.stdout + text, starting = false)
                                }
                            }
                        }
                    CodeRunState(
                        running = false,
                        status = r.status,
                        stdout = r.stdout,
                        stderr = r.stderr,
                        result = r.result,
                        error = r.error,
                        images = r.images.map { "data:image/png;base64,$it" },
                        durationMs = r.durationMs,
                        truncated = r.truncated,
                    )
                }
            update { it + (k to done) }
        }
    }

    private suspend fun onServer(
        code: String,
        chatId: String?,
    ): CodeRunState =
        try {
            val r = Server.code.runCode(CodeExecutionRequest(CodeLanguage.Python, code, chatId = chatId))
            CodeRunState(
                running = false,
                status = r.status,
                stdout = r.stdout,
                stderr =
                    r.stderr.ifEmpty {
                        r.error
                            ?.traceback
                            .orEmpty()
                            .joinToString("\n")
                    },
                result = r.result,
                error = r.error?.let { "${it.name}: ${it.message}" },
                images = r.images.map { it.contentUrl },
                durationMs = r.durationMs,
                truncated = r.truncated,
                engine = "jupyter",
            )
        } catch (e: ApiProblem) {
            CodeRunState(running = false, status = "error", error = e.text, engine = "jupyter")
        }

    private fun edit(
        k: String,
        f: (CodeRunState) -> CodeRunState,
    ) = update { m -> m[k]?.let { m + (k to f(it)) } ?: m }

    /** One interpreter namespace per chat (shared by Run buttons and the model's code in that chat). */
    private fun session(chatId: String?) = if (chatId == null) "scratch" else "chat:$chatId"

    /**
     * Answer a run's `browser_code` request (`payload: {language, code, timeoutSeconds}`): ask the user first
     * ([CodeConsent]: Run, Always for this chat, Don't run; settings may skip the question), run it with [Pyodide] (in
     * its sandbox), upload the images the code made (only files uploaded during the run may be named, runs.md rule 16),
     * and return the result in the part's terms (`succeeded`, `failed`, `timeout`). Installed as
     * `Runs.browserCodeRunner`.
     */
    suspend fun answerBrowserCode(request: RunInputRequest): RunInputAnswerCodeResult {
        val payload = request.payload
        val code = (payload["code"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val language = (payload["language"] as? JsonPrimitive)?.contentOrNull ?: "python"
        val timeout = (payload["timeoutSeconds"] as? JsonPrimitive)?.intOrNull ?: CodeSupport.value?.interpreter?.timeoutSeconds ?: 60
        if (!runnable(language)) {
            return RunInputAnswerCodeResult("failed", "", "The browser can only run Python, not $language.")
        }
        val chatId = Seams.conversationStore.state.value.chatId
        if (CodeConsent.ask(CodeQuestion(request.id, chatId, language, code)) == CodeDecision.DontRun) {
            return RunInputAnswerCodeResult("failed", "", DECLINED)
        }
        val r = Pyodide.run(code, session(chatId), timeout)
        val fileIds = mutableListOf<String>()
        for ((i, png) in r.images.withIndex()) {
            try {
                val blob = base64Png(png)
                fileIds += Server.files.uploadFile(blob, fileName = "figure-${i + 1}.png", purpose = FilePurpose.ImageInput).id
            } catch (e: ApiProblem) {
                console.warn("atrium.message-render: a figure could not be uploaded: ${e.code}")
            }
        }
        val status =
            when (r.status) {
                "ok" -> "succeeded"
                "timeout" -> "timeout"
                else -> "failed"
            }
        val stderr = if (r.error != null && r.stderr.isBlank()) r.error else r.stderr
        return RunInputAnswerCodeResult(status, r.stdout, stderr, r.result, fileIds.ifEmpty { null })
    }

    /** What the model is told when the user does not let its code run. */
    const val DECLINED = "The user chose not to run this code in their browser."

    private fun base64Png(b64: String): Blob =
        js("new Blob([Uint8Array.from(atob(b64), function (c) { return c.charCodeAt(0); })], {type: 'image/png'})").unsafeCast<Blob>()

    fun clear() = set(emptyMap())

    /** The output shown under a code block (escaped text; images are data URLs or our own file URLs). */
    fun outputHtml(r: CodeRunState): String {
        val e = Markdown::escape
        val sb = StringBuilder("<div class=\"message-render-code-out\" data-testid=\"mr-code-output\" data-state=\"")
        sb.append(if (r.running) "running" else r.status ?: "ok").append("\" role=\"status\">")
        val head =
            when {
                r.running && r.starting -> t("message-render.run.starting", "Starting Python…")
                r.running -> t("message-render.run.running", "Running…")
                r.status == "timeout" -> t("message-render.run.timeout", "Stopped: it ran too long")
                r.status == "error" && r.stdout.isEmpty() && r.stderr.isEmpty() && r.error != null -> r.error
                r.status == "error" -> t("message-render.run.error", "Finished with an error")
                else -> t("message-render.run.ok", "Ran")
            }
        sb.append("<div class=\"message-render-code-out-head\"><span>").append(e(head)).append("</span>")
        r.durationMs?.takeIf { !r.running }?.let {
            sb.append("<span class=\"message-render-code-out-time\">").append(e(seconds(it))).append("</span>")
        }
        sb.append("</div>")
        if (r.stdout.isNotEmpty()) sb.append("<pre class=\"message-render-output\" tabindex=\"0\">").append(e(r.stdout)).append("</pre>")
        if (r.result != null) {
            sb
                .append(
                    "<pre class=\"message-render-output message-render-output--result\" tabindex=\"0\">",
                ).append(e(r.result))
                .append("</pre>")
        }
        if (r.stderr.isNotEmpty()) {
            sb
                .append(
                    "<pre class=\"message-render-output message-render-output--error\" tabindex=\"0\">",
                ).append(e(r.stderr))
                .append("</pre>")
        }
        for ((i, src) in r.images.withIndex()) {
            if (!(src.startsWith("data:image/png;base64,") || src.startsWith("/api/v1/files/"))) continue
            val alt = t("message-render.run.image", "Output image {n}", "n" to i + 1)
            sb
                .append("<img class=\"message-render-image\" src=\"")
                .append(e(src))
                .append("\" alt=\"")
                .append(e(alt))
                .append("\">")
        }
        if (r.truncated) {
            sb
                .append(
                    "<p class=\"message-render-muted\">",
                ).append(e(t("message-render.run.cut", "Some output was cut.")))
                .append("</p>")
        }
        sb.append("</div>")
        return sb.toString()
    }

    private fun seconds(ms: Int): String =
        if (ms < 1000) {
            t("message-render.run.ms", "{n} ms", "n" to ms)
        } else {
            t("message-render.run.s", "{n} s", "n" to (ms / 100) / 10.0)
        }
}
