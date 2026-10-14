package atrium.features.messagerender

import atrium.core.js.browser
import atrium.core.js.clearTimeout
import atrium.core.js.setTimeout
import atrium.core.state.AppScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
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
 * The code runs in a sandbox, never in Atrium's origin: a hidden `<iframe sandbox="allow-scripts">` (opaque origin: no
 * cookies, no storage, no access to this page) hosts a worker that loads Pyodide (`/features/message-render-sandbox.js`,
 * `/features/message-render-pyodide.js`). Requests the code makes to Atrium's origin are cross-origin and carry no
 * session. The page and the worker talk over a `MessageChannel`; Pyodide's own files come through it too: the page
 * fetches only URLs under [baseUrl], without credentials ([serveAsset]). Pyodide is loaded on first use from [baseUrl]
 * (by default the same origin's `/pyodide/`; never a public CDN unless an operator points the
 * `<meta name="atrium-pyodide-base">` of index.html at one). One sandbox holds one interpreter with a namespace per
 * session (a chat). Runs go one at a time; a run that passes its time limit removes the sandbox (its sessions are lost)
 * and the next run starts a fresh one.
 */
object Pyodide {
    private const val SANDBOX = "/features/message-render-sandbox.js"
    private const val WORKER = "/features/message-render-pyodide.js"
    const val DEFAULT_BASE = "/pyodide/"

    /** Output beyond this many characters (stdout and stderr together) is cut (the server's default `maxOutputBytes`). */
    const val MAX_OUTPUT = 65_536

    private val lock = Mutex()
    private var frame: dynamic = null
    private var port: dynamic = null
    private var offFrameMessages: (() -> Unit)? = null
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
                port.postMessage(msg)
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

    /** Create the sandbox if needed and wait until Python is up; returns why it could not load, or null. */
    private suspend fun start(): String? {
        val r = ready
        if (r != null) return r.await()
        val deferred = CompletableDeferred<String?>()
        ready = deferred
        val base = baseUrl
        val origin = browser.window.location.origin
        val channel: dynamic = js("new MessageChannel()")
        val f: dynamic = browser.document.createElement("iframe")
        f.setAttribute("sandbox", "allow-scripts")
        f.setAttribute("title", "Python sandbox")
        f.setAttribute("aria-hidden", "true")
        f.setAttribute("tabindex", "-1")
        f.className = "message-render-sandbox"
        f.srcdoc = "<!doctype html><meta charset=\"utf-8\"><title>Python sandbox</title><script src=\"$origin$SANDBOX\"></script>"
        frame = f
        port = channel.port1
        channel.port1.onmessage = { e: dynamic -> onMessage(e.data) }
        val onFrame: (dynamic) -> Unit = { e ->
            if (e.source == f.contentWindow && e.data?.type == "atrium-python-failed" && !deferred.isCompleted) {
                deferred.complete("Python could not start in this browser (${e.data.message}).")
                stop(keepFailure = true)
            }
        }
        browser.window.addEventListener("message", onFrame)
        offFrameMessages = { browser.window.removeEventListener("message", onFrame) }
        f.onload = {
            val hello: dynamic = js("({type: 'atrium-python'})")
            hello.worker = origin + WORKER
            f.contentWindow?.postMessage(hello, "*", arrayOf(channel.port2))
            val init: dynamic = js("({type: 'init'})")
            init.base = base
            channel.port1.postMessage(init)
        }
        browser.document.body?.appendChild(f)
        return deferred.await()
    }

    private fun onMessage(m: dynamic) {
        when (m.type as String) {
            "asset-request" -> {
                AppScope.launch { serveAsset(m.id as Int, m.url as String) }
            }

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

    /**
     * Answer the sandbox's request for one of Pyodide's files: only URLs inside [baseUrl] (after normalising `..` and
     * escapes), fetched without credentials. Anything else is refused, so the sandbox cannot use this to reach the API.
     */
    private suspend fun serveAsset(
        id: Int,
        url: String,
    ) {
        val p = port ?: return
        val reply: dynamic = js("({type: 'asset'})")
        reply.id = id
        val target = assetUrl(url, baseUrl)
        if (target == null) {
            reply.ok = false
            reply.message = "Not a Pyodide file: $url"
            p.postMessage(reply)
            return
        }
        try {
            val init: dynamic = js("({credentials: 'omit', cache: 'default'})")
            val response: dynamic =
                browser.window
                    .fetch(target, init)
                    .unsafeCast<kotlin.js.Promise<dynamic>>()
                    .await()
            val body: dynamic = response.arrayBuffer().unsafeCast<kotlin.js.Promise<dynamic>>().await()
            reply.ok = response.ok
            reply.status = response.status
            reply.contentType = response.headers.get("Content-Type")
            reply.message = "HTTP ${response.status}"
            reply.body = body
            if (port === p) p.postMessage(reply, arrayOf(body))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            reply.ok = false
            reply.message = e.message ?: "Failed to fetch"
            if (port === p) p.postMessage(reply)
        }
    }

    /** Remove the sandbox (time limit, sign-out). The next run loads Python again. */
    fun stop(keepFailure: Boolean = false) {
        offFrameMessages?.invoke()
        offFrameMessages = null
        port?.close()
        port = null
        frame?.remove()
        frame = null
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

    /**
     * [url] as an absolute URL inside [base] (same origin, path under the base's path once `..` and escaped dots are
     * resolved), or null.
     */
    fun assetUrl(
        url: String,
        base: String,
    ): String? {
        val u: dynamic =
            try {
                js("new URL(url)")
            } catch (_: Throwable) {
                return null
            }
        val b: dynamic = js("new URL(base)")
        if (u.origin != b.origin || u.username != "" || u.password != "") return null
        val path = u.pathname as String
        if (!path.startsWith(b.pathname as String) || path.contains("%2e", ignoreCase = true) || path.contains("%2f", ignoreCase = true)) {
            return null
        }
        return u.origin as String + path
    }
}
