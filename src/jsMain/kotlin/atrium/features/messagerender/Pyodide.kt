package atrium.features.messagerender

import atrium.core.js.browser
import atrium.core.js.clearTimeout
import atrium.core.js.setTimeout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/** What one run of Python in the browser produced. */
data class BrowserRun(
    /** `ok`, `error` (the code raised), `timeout` (the time limit passed; the interpreter was restarted). */
    val status: String,
    val stdout: String,
    val stderr: String,
    /** `repr` of the last expression, if it had a value. */
    val result: String?,
    /** `ZeroDivisionError: division by zero`, when the code raised. */
    val error: String?,
    /** PNG images (base64) of matplotlib figures the code left open. */
    val images: List<String>,
    val truncated: Boolean,
    val durationMs: Int,
)

/**
 * Python in the browser with Pyodide (MPL-2.0), for the Run button on code blocks and for runs whose code interpreter
 * asks the browser (`browser_code` input requests, features/code.md rule 2).
 *
 * Pyodide is loaded on first use, in a module Web Worker (`/features/message-render-pyodide.js`), from
 * [baseUrl]: by default the same origin's `/pyodide/`; never a public CDN unless an operator points the
 * `<meta name="atrium-pyodide-base">` of index.html at one. One worker holds one interpreter with a namespace per
 * session (a chat). Runs go one at a time; a run that passes its time limit terminates the worker (its sessions are
 * lost) and the next run starts a fresh one.
 */
object Pyodide {
    private const val WORKER = "/features/message-render-pyodide.js"
    const val DEFAULT_BASE = "/pyodide/"

    /** Output beyond this many characters (stdout and stderr together) is cut (the server's default `maxOutputBytes`). */
    const val MAX_OUTPUT = 65_536

    private val lock = Mutex()
    private var worker: dynamic = null
    private var ready: CompletableDeferred<String?>? = null
    private var nextId = 0
    private val pending = mutableMapOf<Int, Pending>()

    private class Pending(
        val done: CompletableDeferred<dynamic>,
        val onOutput: ((String, String) -> Unit)?,
        val stdout: StringBuilder = StringBuilder(),
        val stderr: StringBuilder = StringBuilder(),
    )

    /** Where Pyodide is loaded from (absolute URL ending in `/`). */
    val baseUrl: String
        get() {
            val meta: dynamic = browser.document.querySelector("meta[name=\"atrium-pyodide-base\"]")
            val configured = (meta?.getAttribute("content") as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_BASE
            val withSlash = if (configured.endsWith("/")) configured else "$configured/"
            return js("new URL(withSlash, location.href).href").unsafeCast<String>()
        }

    /** True once the interpreter loaded (the first run waits for it; later ones start at once). */
    var loaded: Boolean = false
        private set

    /**
     * Run [code] in [session]'s namespace. [onOutput] gets output as it is printed (`stdout` / `stderr`, text).
     * Never throws for problems of the code or of loading Python: they come back as a result.
     */
    suspend fun run(
        code: String,
        session: String,
        timeoutSeconds: Int,
        onOutput: ((stream: String, text: String) -> Unit)? = null,
    ): BrowserRun =
        lock.withLock {
            val loadError = start()
            if (loadError != null) {
                return@withLock BrowserRun("error", "", loadError, null, loadError, emptyList(), false, 0)
            }
            val id = ++nextId
            val p = Pending(CompletableDeferred(), onOutput)
            pending[id] = p
            val t0 = kotlin.js.Date.now()
            val timer =
                setTimeout({
                    if (pending.remove(id) != null) {
                        stop()
                        p.done.complete(null)
                    }
                }, timeoutSeconds.coerceAtLeast(1) * 1000)
            try {
                val msg: dynamic = js("({type: 'run'})")
                msg.id = id
                msg.code = code
                msg.session = session
                msg.maxOutput = MAX_OUTPUT
                worker.postMessage(msg)
                val done = p.done.await()
                val ms = (kotlin.js.Date.now() - t0).toInt()
                if (done == null) {
                    val note = "\n[Stopped after $timeoutSeconds s; the Python session was restarted]"
                    BrowserRun("timeout", p.stdout.toString(), p.stderr.toString() + note, null, null, emptyList(), false, ms)
                } else {
                    val error = done.error
                    BrowserRun(
                        status = done.status as String,
                        stdout = p.stdout.toString(),
                        stderr = p.stderr.toString(),
                        result = done.result as String?,
                        error = if (error == null) null else "${error.name}: ${error.message}",
                        images = (done.images as Array<String>).toList(),
                        truncated = done.truncated == true,
                        durationMs = (done.durationMs as Int?) ?: ms,
                    )
                }
            } catch (e: CancellationException) {
                // The caller gave up (left the page): the code may still be running; start over next time.
                if (pending.remove(id) != null) stop()
                throw e
            } finally {
                clearTimeout(timer)
            }
        }

    /** Create the worker if needed and wait until Python is up; returns why it could not load, or null. */
    private suspend fun start(): String? {
        val r = ready
        if (r != null) return r.await()
        val deferred = CompletableDeferred<String?>()
        ready = deferred
        val base = baseUrl
        val url = WORKER
        val w: dynamic =
            try {
                js("new Worker(url, {type: 'module'})")
            } catch (e: Throwable) {
                deferred.complete("Python could not start in this browser: ${e.message}")
                return deferred.await()
            }
        worker = w
        w.onmessage = { e: dynamic -> onMessage(e.data) }
        w.onerror = { e: dynamic ->
            e.preventDefault()
            if (!deferred.isCompleted) deferred.complete("Python could not be loaded from $base.")
        }
        val init: dynamic = js("({type: 'init'})")
        init.base = base
        w.postMessage(init)
        return deferred.await()
    }

    private fun onMessage(m: dynamic) {
        when (m.type as String) {
            "ready" -> {
                loaded = true
                ready?.complete(null)
            }

            "failed" -> {
                ready?.complete("Python could not be loaded from $baseUrl (${m.message}).")
                stop(keepFailure = true)
            }

            "out" -> {
                val p = pending[m.id as Int] ?: return
                val stream = m.stream as String
                val text = m.text as String
                (if (stream == "stderr") p.stderr else p.stdout).append(text)
                p.onOutput?.invoke(stream, text)
            }

            "done" -> {
                pending.remove(m.id as Int)?.done?.complete(m)
            }
        }
    }

    /** Terminate the worker (time limit, sign-out). The next run loads Python again. */
    fun stop(keepFailure: Boolean = false) {
        worker?.terminate()
        worker = null
        loaded = false
        if (!keepFailure) ready = null
        for (p in pending.values) p.done.complete(null)
        pending.clear()
    }

    /** Forget a failed load too (sign-out), so the next user tries again. */
    fun reset() {
        stop()
        ready = null
    }
}
