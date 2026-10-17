package atrium.features.chatthread

import atrium.core.conversation.ConversationState
import atrium.core.realtime.Realtime
import atrium.core.server.ApiProblem
import atrium.core.server.ChatContext
import atrium.core.server.ChatContextSummary
import atrium.core.server.ChatUpdate
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The open chat's context as the server measures it (`GET /chats/{id}/context`) and its summaries. */
data class ContextState(
    /** What [context] was measured for: chat, leaf and model. */
    val key: ContextKey? = null,
    val context: ChatContext? = null,
    /** The path's summaries (`GET …/context/summary`), the one in use first; loaded when the summary is opened. */
    val summaries: List<ChatContextSummary>? = null,
    val summariesLoading: Boolean = false,
    /** A summary refresh or clear in flight. */
    val working: Boolean = false,
    val problem: ApiProblem? = null,
)

data class ContextKey(
    val chatId: String,
    val leafId: String,
    val model: String?,
)

/**
 * Keeps [ContextState] in step with the thread: measures again when the chat, its branch or its model changes and
 * whenever a reply finishes (never while one is written: its leaf is not stored yet), after `context.summarized`, and
 * when the chat's summary switch changes. Measuring is the chat owner's read; temporary and new chats have none.
 */
object ContextStore : Store<ContextState>(ContextState()) {
    private var job: Job? = null
    private var last: ContextKey? = null
    private var lastSignal = ""

    /** The leaf a measure is taken for: the branch's last stored message (local messages have no `createdAt`). */
    fun keyOf(s: ConversationState): ContextKey? {
        val chatId = s.chatId ?: return null
        if (s.temporary || s.loading || s.error != null || s.writing) return null
        val leaf = s.messages.lastOrNull { it.createdAt.isNotEmpty() } ?: return null
        if (leaf.id != s.messages.last().id) return null
        return ContextKey(chatId, leaf.id, s.models.firstOrNull())
    }

    /**
     * What else makes a new measure worth taking: summaries made by runs, the chat's switch and system prompt, and
     * the messages on screen (an edit in place clears their counts). Not the chat record's own changes: a measure
     * started between a message's deletion and the thread's reload would ask for a leaf that is gone.
     */
    private fun signalOf(s: ConversationState): String =
        listOf(
            s.runs.values.sumOf { it.summaries.size },
            s.chat?.contextSummaryEnabled,
            s.chat?.systemPrompt?.length,
            s.messages.joinToString("") { it.updatedAt }.hashCode(),
        ).joinToString("|")

    fun start(thread: ThreadStore) {
        thread.state.subscribe { s -> onThread(s) }
        Realtime.onReconnect { refresh() }
    }

    private fun onThread(s: ConversationState) {
        if (s.chatId == null || s.temporary) {
            if (value != ContextState()) {
                job?.cancel()
                last = null
                set(ContextState())
            }
            return
        }
        val key = keyOf(s) ?: return
        val signal = signalOf(s)
        if (key == last && signal == lastSignal) return
        val sameChat = last?.chatId == key.chatId
        last = key
        lastSignal = signal
        if (!sameChat) set(ContextState())
        measure(key, debounce = sameChat)
    }

    /** Measure the current path again (after a summary was refreshed or cleared, a reconnect). */
    fun refresh() {
        val key = last ?: return
        measure(key, debounce = false)
    }

    private fun measure(
        key: ContextKey,
        debounce: Boolean,
    ) {
        job?.cancel()
        job =
            AppScope.launch {
                if (debounce) delay(150)
                try {
                    val ctx = Server.runs.getChatContext(key.chatId, leafId = key.leafId, model = key.model)
                    if (last == key) {
                        update { it.copy(key = key, context = ctx, problem = null, summaries = if (it.key == key) it.summaries else null) }
                    }
                } catch (e: ApiProblem) {
                    // A model that can't be resolved, a chat gone meanwhile: the meter shows no measure.
                    if (last == key) update { it.copy(key = key, context = null, problem = e) }
                }
            }
    }

    /** Load the summaries of the path in view (for the summary dialog). */
    fun loadSummaries() {
        val key = last ?: return
        update { it.copy(summariesLoading = true) }
        AppScope.launch {
            try {
                val list = Server.runs.listChatContextSummaries(key.chatId, leafId = key.leafId).items
                update { if (last == key) it.copy(summaries = list, summariesLoading = false) else it.copy(summariesLoading = false) }
            } catch (e: ApiProblem) {
                update { it.copy(summariesLoading = false, problem = e) }
            }
        }
    }

    /** Summarise the path again from scratch (`POST …/context/summary/refresh`). */
    fun refreshSummary(onDone: (ApiProblem?) -> Unit) {
        val key = last ?: return
        update { it.copy(working = true) }
        AppScope.launch {
            try {
                Server.runs.refreshChatContextSummary(key.chatId, leafId = key.leafId, model = key.model)
                update { it.copy(working = false) }
                loadSummaries()
                refresh()
                onDone(null)
            } catch (e: ApiProblem) {
                update { it.copy(working = false) }
                onDone(e)
            }
        }
    }

    /** Delete every summary of the chat (`DELETE …/context/summary`); the next reply measures and may summarise anew. */
    fun clearSummaries(onDone: (ApiProblem?) -> Unit) {
        val key = last ?: return
        update { it.copy(working = true) }
        AppScope.launch {
            try {
                Server.runs.deleteChatContextSummaries(key.chatId)
                update { it.copy(working = false, summaries = emptyList()) }
                refresh()
                onDone(null)
            } catch (e: ApiProblem) {
                update { it.copy(working = false) }
                onDone(e)
            }
        }
    }

    /** Turn automatic summaries on or off for the open chat (`contextSummaryEnabled`, rule 19). */
    fun setSummaries(
        thread: ThreadStore,
        on: Boolean,
        onDone: (ApiProblem?) -> Unit,
    ) {
        val chatId = thread.state.value.chatId ?: return
        AppScope.launch {
            try {
                val chat = Server.chats.updateChat(chatId, ChatUpdate(contextSummaryEnabled = on))
                if (thread.state.value.chatId == chatId) thread.state.update { it.copy(chat = chat) }
                onDone(null)
            } catch (e: ApiProblem) {
                onDone(e)
            }
        }
    }
}
