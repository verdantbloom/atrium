package atrium.core.runs

import atrium.core.server.ApiProblem
import atrium.core.server.Idempotency
import atrium.core.server.RegenerateRequest
import atrium.core.server.Run
import atrium.core.server.RunCompletedEvent
import atrium.core.server.RunEvent
import atrium.core.server.RunInputAnswer
import atrium.core.server.RunInputAnswerCodeResult
import atrium.core.server.RunInputRequest
import atrium.core.server.SendMessageRequest
import atrium.core.server.Server
import atrium.core.server.ServerJson
import atrium.core.server.SseResponse
import atrium.core.server.TemporaryCompletionRequest
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlin.math.min

/** Where a [RunStream]'s connection is. */
enum class StreamPhase {
    /** Sending the request / opening the stream. */
    Connecting,

    /** Events are arriving. */
    Streaming,

    /** The stream dropped; reopening it with `Last-Event-ID` (streaming.md §4). */
    Reconnecting,

    /** `run.completed` was applied. */
    Done,

    /** The request was refused (see [RunStreamState.problem]) or the stream could not be reopened. */
    Failed,

    /** [RunStream.close] was called: no longer following (the run itself goes on). */
    Closed,
}

data class RunStreamState(
    /** Null until the first event (a send whose request failed never gets one). */
    val view: RunView? = null,
    val phase: StreamPhase = StreamPhase.Connecting,
    /** Why the request failed or the stream gave up. */
    val problem: ApiProblem? = null,
    /** Reconnect attempts since the last event. */
    val attempts: Int = 0,
)

/**
 * Follows one run over SSE (spec/streaming.md): reads the event stream, applies it with [RunReducer], resumes with
 * `Last-Event-ID` after a drop, and offers stop and input answers. UI-free; observe it as a [Store].
 *
 * Start one with [Runs.send], [Runs.regenerate], [Runs.continueReply], [Runs.temporary] or [Runs.attach].
 */
class RunStream internal constructor(
    initial: RunView?,
    private val open: suspend (RunStream) -> SseResponse,
) : Store<RunStreamState>(RunStreamState(view = initial)) {
    private var job: Job? = null
    private var current: SseResponse? = null
    private val finished = CompletableDeferred<RunView?>()
    private val answeredCode = mutableSetOf<String>()

    val view: RunView? get() = value.view
    val runId: String? get() = value.view?.runId

    internal fun start() {
        job =
            AppScope.launch {
                try {
                    run()
                } catch (e: CancellationException) {
                    throw e
                } finally {
                    current?.close()
                    if (!finished.isCompleted) finished.complete(value.view)
                }
            }
    }

    private suspend fun run() {
        var stream: SseResponse? =
            try {
                open(this)
            } catch (e: ApiProblem) {
                update { it.copy(phase = StreamPhase.Failed, problem = e) }
                return
            }
        var attempts = 0
        while (true) {
            val s = stream
            if (s != null) {
                current = s
                val progressed = read(s)
                if (progressed) attempts = 0
                if (value.view?.finished == true) {
                    update { it.copy(phase = StreamPhase.Done, attempts = 0) }
                    return
                }
            }
            // The stream ended or broke before run.completed: resume after the last applied event.
            val id = runId
            if (id == null || attempts >= MAX_ATTEMPTS) {
                update { it.copy(phase = StreamPhase.Failed, problem = it.problem ?: ApiProblem.network()) }
                return
            }
            attempts++
            update { it.copy(phase = StreamPhase.Reconnecting, attempts = attempts) }
            delay(backoffMs(attempts))
            stream =
                try {
                    Server.runs.streamRunEvents(id, lastEventId = value.view?.lastSeq?.takeIf { it > 0 })
                } catch (e: ApiProblem) {
                    if (e.isNetwork || e.status >= 500) {
                        null
                    } else {
                        update { it.copy(phase = StreamPhase.Failed, problem = e) }
                        return
                    }
                }
        }
    }

    /** Read [s] to its end; true when at least one event was applied. */
    private suspend fun read(s: SseResponse): Boolean {
        var any = false
        try {
            while (true) {
                val e = s.next() ?: break
                val event =
                    try {
                        ServerJson.decodeFromString(RunEvent.serializer(), e.data)
                    } catch (x: SerializationException) {
                        console.error("atrium.core.runs: unreadable ${e.event} event: ${x.message}")
                        continue
                    } catch (x: IllegalArgumentException) {
                        console.error("atrium.core.runs: unreadable ${e.event} event: ${x.message}")
                        continue
                    }
                apply(event)
                any = true
                if (event is RunCompletedEvent) break
            }
        } catch (e: ApiProblem) {
            update { it.copy(problem = e) }
        } finally {
            s.close()
            current = null
        }
        return any
    }

    /** Apply one event (also used for run events relayed on the `chat:` topic: duplicates are ignored by `seq`). */
    fun apply(event: RunEvent) {
        update { st ->
            val base = st.view ?: RunReducer.empty(event.runId)
            st.copy(
                view = RunReducer.apply(base, event),
                phase =
                    if (st.phase ==
                        StreamPhase.Closed
                    ) {
                        st.phase
                    } else {
                        StreamPhase.Streaming
                    },
                problem = null,
            )
        }
        autoAnswerBrowserCode()
    }

    /** Stop the run (`POST /runs/{runId}/cancel`); the stream then delivers the final events. */
    suspend fun stop() {
        val id = runId ?: return
        Server.runs.cancelRun(id)
    }

    /** Answer an input request (a confirmation, a browser code result). */
    suspend fun answer(answer: RunInputAnswer): RunInputRequest {
        val id = runId ?: error("no run yet")
        return Server.runs.answerRunInput(id, answer)
    }

    /** Approve or deny a `tool_confirmation` request. */
    suspend fun confirm(
        request: RunInputRequest,
        approve: Boolean,
        alwaysAllow: Boolean = false,
    ): RunInputRequest =
        answer(
            RunInputAnswer(
                request.id,
                decision = if (approve) "approve" else "deny",
                alwaysAllow =
                    alwaysAllow.takeIf {
                        approve &&
                            it
                    },
            ),
        )

    /** Stop following (close the stream). The run goes on; [Runs.attach] picks it up again. */
    fun close() {
        job?.cancel()
        current?.close()
        update { it.copy(phase = StreamPhase.Closed) }
        if (!finished.isCompleted) finished.complete(value.view)
    }

    /** Suspends until the run finished (or the stream failed or was closed); returns the last view. */
    suspend fun await(): RunView? = finished.await()

    private fun autoAnswerBrowserCode() {
        val runner = Runs.browserCodeRunner ?: return
        val open = value.view?.pendingInputs.orEmpty()
        // A question the run no longer waits for (expired, the run ended or was stopped) is dropped.
        for (id in answeredCode) if (open.none { it.id == id } && id in CodeConsent.value) CodeConsent.cancel(id)
        val requests = open.filter { it.kind == "browser_code" && it.id !in answeredCode }
        for (r in requests) {
            answeredCode += r.id
            // Two streams can follow one run (a send and a page that attached it): only one answers each request.
            if (!Runs.claimBrowserCode(r.id)) continue
            AppScope.launch {
                val result =
                    try {
                        runner(r)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        RunInputAnswerCodeResult(
                            status = "failed",
                            stdout = "",
                            stderr = e.message ?: "The browser could not run the code.",
                        )
                    }
                try {
                    answer(RunInputAnswer(r.id, codeResult = result))
                } catch (e: ApiProblem) {
                    console.error("atrium.core.runs: answering ${r.id} failed: ${e.code}")
                }
            }
        }
    }

    internal companion object {
        const val MAX_ATTEMPTS = 8

        /** 0.5 s, 1 s, 2 s, 4 s, then 5 s. */
        fun backoffMs(attempt: Int): Long = min(5_000L, 500L shl (attempt - 1).coerceIn(0, 4))
    }
}

/**
 * Starting and following runs. Every call returns a [RunStream] that is already reading.
 *
 * ```
 * val stream = Runs.send(chatId, SendMessageRequest(parentId = leafId, content = text, models = listOf(model)))
 * stream.subscribe { st -> render(st.view?.messages) }
 * ```
 */
object Runs {
    /**
     * Runs `browser_code` input requests (Pyodide; features/code.md). When set, the stream answers them on its own
     * with the result; when null they stay in [RunView.pendingInputs] and expire.
     */
    var browserCodeRunner: (suspend (RunInputRequest) -> RunInputAnswerCodeResult)? = null

    /** `browser_code` requests already being answered in this tab (the most recent ones; ids are unique). */
    private val claimedCode = LinkedHashSet<String>()

    /** True the first time [requestId] is claimed: that stream runs the code and answers; the others leave it. */
    internal fun claimBrowserCode(requestId: String): Boolean {
        if (!claimedCode.add(requestId)) return false
        if (claimedCode.size > 500) claimedCode.remove(claimedCode.first())
        return true
    }

    /** Send a user message and stream the replies in the same response (`Accept: text/event-stream`). */
    fun send(
        chatId: String,
        request: SendMessageRequest,
        idempotencyKey: String = Idempotency.newKey(),
    ): RunStream = RunStream(null) { Server.runs.sendMessageStream(chatId, request, idempotencyKey) }.also { it.start() }

    /** A new answer to the user message of [messageId]'s reply (a sibling). */
    fun regenerate(
        chatId: String,
        messageId: String,
        request: RegenerateRequest = RegenerateRequest(),
        idempotencyKey: String = Idempotency.newKey(),
    ): RunStream = RunStream(null) { Server.runs.regenerateMessageStream(chatId, messageId, request, idempotencyKey) }.also { it.start() }

    /** Continue a reply that stopped (length, cancel). */
    fun continueReply(
        chatId: String,
        messageId: String,
        idempotencyKey: String = Idempotency.newKey(),
    ): RunStream = RunStream(null) { Server.runs.continueMessageStream(chatId, messageId, idempotencyKey) }.also { it.start() }

    /** A temporary chat's reply: nothing is stored (streaming.md §13). */
    fun temporary(request: TemporaryCompletionRequest): RunStream =
        RunStream(null) { Server.runs.createTemporaryCompletion(request) }.also { it.start() }

    /**
     * Follow a run that is already going (another tab, a reload): `GET /runs/{runId}` gives a snapshot consistent
     * with its `lastEventId`, then the stream resumes after it (late join, streaming.md §4).
     */
    fun attach(runId: String): RunStream =
        RunStream(null) { stream ->
            val snapshot = Server.runs.getRun(runId)
            stream.update { it.copy(view = RunReducer.fromSnapshot(snapshot)) }
            Server.runs.streamRunEvents(runId, lastEventId = snapshot.lastEventId.takeIf { it > 0 })
        }.also { it.start() }

    /** The chat's active runs (to [attach] after a reload). */
    suspend fun active(chatId: String): List<Run> = Server.runs.listRuns(chatId = chatId, active = true).items
}
