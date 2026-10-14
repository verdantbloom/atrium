package atrium.core.conversation

import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.runs.RunStream
import atrium.core.runs.RunView
import atrium.core.runs.Runs
import atrium.core.runs.StreamPhase
import atrium.core.runs.toMessage
import atrium.core.server.ApiProblem
import atrium.core.server.Chat
import atrium.core.server.ChatCreate
import atrium.core.server.ChatThread
import atrium.core.server.ChatUpdate
import atrium.core.server.Ids
import atrium.core.server.Message
import atrium.core.server.MessageRole
import atrium.core.server.MessageStatus
import atrium.core.server.RegenerateRequest
import atrium.core.server.RunInputRequest
import atrium.core.server.SendMessageRequest
import atrium.core.server.Server
import atrium.core.server.TemporaryCompletionRequest
import atrium.core.server.TemporaryCompletionRequestMessagesItem
import atrium.core.session.Auth
import atrium.core.session.AuthStatus
import atrium.core.session.ModelCatalog
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What the conversation view shows. */
data class ConversationState(
    /** The saved chat's id; null for a new chat (nothing sent yet) or a temporary chat. */
    val chatId: String? = null,
    val chat: Chat? = null,
    /** The active branch, oldest first (user and assistant messages; replies being written included). */
    val messages: List<Message> = emptyList(),
    /** Versions of each message on the branch (its parent's children, itself included), by message id. */
    val siblings: Map<String, List<String>> = emptyMap(),
    /** Older messages of the branch not loaded ("Show earlier messages (n)"). */
    val earlierCount: Int = 0,
    /** Selected model ids (one reply per model). */
    val models: List<String> = emptyList(),
    /** Runs being followed, by run id. */
    val runs: Map<String, RunView> = emptyMap(),
    val loading: Boolean = false,
    /** Loading or sending failed. */
    val error: ApiProblem? = null,
    /** Temporary chats are never stored (streaming.md §13). */
    val temporary: Boolean = false,
    /** A new chat is created in this project. */
    val projectId: String? = null,
    /** Some followed stream is reconnecting. */
    val reconnecting: Boolean = false,
) {
    val title: String? get() = chat?.title
    val isEmpty: Boolean get() = messages.isEmpty()
    val leafId: String? get() = messages.lastOrNull()?.id

    /** Reply ids still being written. */
    val streamingIds: Set<String>
        get() =
            runs.values
                .filter { !it.finished }
                .flatMap { it.replyIds }
                .toSet()

    val isStreaming: Boolean get() = runs.values.any { !it.finished }

    /** Open input requests (tool confirmations) of the followed runs. */
    val pendingInputs: List<RunInputRequest> get() = runs.values.flatMap { it.pendingInputs }

    /** Raw argument JSON of tool calls being written, by tool call id. */
    val argumentDrafts: Map<String, String> get() = runs.values.fold(emptyMap()) { acc, r -> acc + r.argumentDrafts }
}

/**
 * SEAM: the open conversation and its actions, on Atrium API v1 (chats, thread, runs). Implemented by the
 * `chat-thread` feature (`Feature.conversationStore`); [DefaultConversationStore] is a complete, plain version.
 */
interface ConversationStore {
    val state: Store<ConversationState>

    /** Show a saved chat (null: start a new one, optionally in [projectId]). Opening the chat shown is a no-op. */
    fun open(
        chatId: String?,
        projectId: String? = null,
    )

    fun selectModels(ids: List<String>)

    /** Switch a new chat to temporary (not stored) or back. */
    fun setTemporary(on: Boolean)

    /** Send the draft as a user message and stream the replies. */
    fun send(draft: Draft)

    /** Stop every run of the chat. */
    fun stop()

    /** A new answer for the reply [messageId] (a sibling version). */
    fun regenerate(messageId: String)

    /** Send [content] as a new version of the user message [userMessageId] and get new answers. */
    fun editAndResend(
        userMessageId: String,
        content: String,
    )

    /** Show the branch through [messageId] (version arrows) and save it as the active branch. */
    fun switchBranch(messageId: String)

    /** Approve or deny a tool confirmation. */
    fun answer(
        request: RunInputRequest,
        approve: Boolean,
    )
}

/** Bumped whenever chats were created, renamed or changed here; sidebars reload their lists when it changes. */
object ConversationSignals : Store<Int>(0) {
    fun bump() = update { it + 1 }
}

/**
 * The default [ConversationStore]: loads the branch with `GET /chats/{id}/thread`, sends with
 * `POST /chats/{id}/messages` streamed through [Runs], resumes active runs on open, and follows runs started in
 * other tabs (`run.started` on the user topic). Temporary chats use `POST /completions`.
 */
class DefaultConversationStore : ConversationStore {
    override val state = Store(ConversationState())
    private val streams = mutableMapOf<String, RunStream>()
    private var pendingStreams = mutableListOf<RunStream>()
    private var loadJob: Job? = null
    private var unsubscribeChat: (() -> Unit)? = null
    private val adopting = mutableSetOf<String>()

    /** Bumped on every [reset]: streams of an earlier conversation must not touch the new one. */
    private var generation = 0

    init {
        Auth.subscribe { if (it.status != AuthStatus.SignedIn) reset(ConversationState()) }
        Realtime.on(RealtimeEvents.RunStarted) { data, _ ->
            val id = state.value.chatId
            if (id != null && data.chatId == id && !knows(data.runId)) adopt(data.runId)
        }
        Realtime.on(RealtimeEvents.ChatMessagesChanged) { data, _ -> if (data.chatId == state.value.chatId) reload() }
        Realtime.on(RealtimeEvents.ChatUpdated) { data, _ -> if (data.chatId == state.value.chatId) refreshChat() }
        Realtime.onReconnect { if (state.value.chatId != null && !state.value.isStreaming) reload() }
    }

    override fun open(
        chatId: String?,
        projectId: String?,
    ) {
        val s = state.value
        if (chatId != null && chatId == s.chatId) return
        if (chatId == null) {
            if (s.chatId == null && s.isEmpty && !s.isStreaming && s.projectId == projectId) return
            reset(ConversationState(models = s.models.ifEmpty { ModelCatalog.defaultIds() }, projectId = projectId))
            return
        }
        reset(ConversationState(chatId = chatId, loading = true, models = s.models))
        watch(chatId)
        load(chatId, through = null)
    }

    /**
     * The run is followed already, or may be: a stream of ours has not learnt its run id yet (our own send, whose
     * events also arrive on the topic).
     */
    private fun knows(runId: String): Boolean =
        runId in streams || runId in adopting || pendingStreams.any { it.runId == null || it.runId == runId }

    /**
     * A run started elsewhere (another tab, a device, an automation): reload the branch, which has its user message
     * and lists it in `activeRunIds`, so [load] follows it.
     */
    private fun adopt(runId: String) {
        adopting += runId
        reload()
    }

    /** Run events of this chat from other tabs and devices (`chat:<id>`, same `seq` as SSE): follow those runs. */
    private fun watch(chatId: String) {
        unsubscribeChat?.invoke()
        unsubscribeChat =
            Realtime.runEvents(chatId) { e ->
                if (state.value.chatId != chatId) return@runEvents
                val stream = streams[e.runId]
                if (stream != null) {
                    stream.apply(e)
                } else if (!knows(e.runId)) {
                    adopt(e.runId)
                }
            }
    }

    private fun reset(next: ConversationState) {
        generation++
        loadJob?.cancel()
        unsubscribeChat?.invoke()
        unsubscribeChat = null
        adopting.clear()
        streams.values.forEach { it.close() }
        streams.clear()
        pendingStreams.forEach { it.close() }
        pendingStreams.clear()
        state.set(next)
    }

    private fun reload() {
        val id = state.value.chatId ?: return
        load(id, through = null)
    }

    private fun refreshChat() {
        val id = state.value.chatId ?: return
        AppScope.launch {
            try {
                val chat = Server.chats.getChat(id)
                if (state.value.chatId == id) state.update { it.copy(chat = chat) }
            } catch (_: ApiProblem) {
            }
        }
    }

    private fun load(
        chatId: String,
        through: String?,
    ) {
        loadJob?.cancel()
        loadJob =
            AppScope.launch {
                try {
                    val chat = Server.chats.getChat(chatId)
                    val thread = Server.chats.getChatThread(chatId, through = through)
                    if (state.value.chatId != chatId) return@launch
                    state.update {
                        it
                            .withThread(
                                thread,
                            ).copy(chat = chat, models = chat.models.ifEmpty { it.models }, loading = false, error = null)
                    }
                    for (runId in thread.activeRunIds) if (runId !in streams) follow(Runs.attach(runId))
                    adopting.clear()
                    if (through != null && thread.leafId != null && thread.leafId != chat.activeLeafId) {
                        Server.chats.updateChat(chatId, ChatUpdate(activeLeafId = thread.leafId))
                    }
                } catch (e: ApiProblem) {
                    if (state.value.chatId == chatId) state.update { it.copy(loading = false, error = e) }
                }
            }
    }

    override fun selectModels(ids: List<String>) {
        state.update { it.copy(models = ids) }
        val id = state.value.chatId ?: return
        AppScope.launch {
            try {
                Server.chats.updateChat(id, ChatUpdate(models = ids))
            } catch (_: ApiProblem) {
            }
        }
    }

    override fun setTemporary(on: Boolean) {
        val s = state.value
        if (s.chatId != null) return
        reset(ConversationState(models = s.models, temporary = on, projectId = s.projectId))
    }

    override fun send(draft: Draft) {
        val s = state.value
        val models = s.models.ifEmpty { ModelCatalog.defaultIds() }
        if (models.isEmpty() || !draft.canSend || s.isStreaming) return
        val userId = Ids.uuid7()
        val parentId = s.leafId
        val local = localUserMessage(userId, s.chatId ?: "", parentId, draft)
        state.update { it.copy(messages = it.messages + local, models = models, error = null) }
        if (s.temporary) {
            val history =
                (s.messages + local).filter { it.status != MessageStatus.Failed }.map {
                    TemporaryCompletionRequestMessagesItem(
                        role = it.role,
                        content = it.content,
                        attachments = it.attachments.ifEmpty { null },
                    )
                }
            follow(
                Runs
                    .temporary(
                        TemporaryCompletionRequest(
                            messages = history,
                            model = models.first(),
                            features = draft.features,
                            toolIds =
                                draft.toolIds
                                    .ifEmpty {
                                        null
                                    },
                        ),
                    ),
            )
            return
        }
        val gen = generation
        AppScope.launch {
            try {
                val chatId =
                    s.chatId ?: Server.chats.createChat(ChatCreate(models = models, projectId = s.projectId)).id.also { id ->
                        ConversationSignals.bump()
                        if (gen == generation) {
                            state.update { it.copy(chatId = id) }
                            watch(id)
                        }
                    }
                val request =
                    SendMessageRequest(
                        id = userId,
                        parentId = parentId,
                        content = draft.text,
                        attachments = draft.ready.ifEmpty { null },
                        models = models,
                        features = draft.features,
                        toolIds = draft.toolIds.ifEmpty { null },
                    )
                // Sent after the user moved to another chat: it still runs, unobserved here.
                if (gen == generation) follow(Runs.send(chatId, request)) else Runs.send(chatId, request)
            } catch (e: ApiProblem) {
                if (gen == generation) state.update { st -> st.copy(error = e, messages = st.messages.filter { it.id != userId }) }
            }
        }
    }

    override fun stop() {
        val s = state.value
        val chatId = s.chatId
        AppScope.launch {
            try {
                if (chatId != null) {
                    Server.runs.stopChat(chatId)
                } else {
                    streams.values.forEach { it.stop() }
                }
            } catch (e: ApiProblem) {
                state.update { it.copy(error = e) }
            }
        }
    }

    override fun regenerate(messageId: String) {
        val chatId = state.value.chatId ?: return
        if (state.value.isStreaming) return
        // The new reply replaces the old one on the branch: cut the branch at the old reply.
        state.update { s -> s.copy(messages = s.messages.takeWhile { it.id != messageId }) }
        follow(Runs.regenerate(chatId, messageId, RegenerateRequest(model = state.value.models.firstOrNull())))
    }

    override fun editAndResend(
        userMessageId: String,
        content: String,
    ) {
        val s = state.value
        val chatId = s.chatId ?: return
        if (s.isStreaming) return
        val original = s.messages.firstOrNull { it.id == userMessageId } ?: return
        val models = s.models.ifEmpty { ModelCatalog.defaultIds() }
        val newId = Ids.uuid7()
        val local = localUserMessage(newId, chatId, original.parentId, Draft(text = content)).copy(attachments = original.attachments)
        state.update { st -> st.copy(messages = st.messages.takeWhile { it.id != userMessageId } + local) }
        val request =
            SendMessageRequest(
                id = newId,
                parentId = original.parentId,
                content = content,
                attachments =
                    original.attachments.ifEmpty {
                        null
                    },
                models = models,
            )
        follow(Runs.send(chatId, request))
    }

    override fun switchBranch(messageId: String) {
        val chatId = state.value.chatId ?: return
        if (state.value.isStreaming) return
        load(chatId, through = messageId)
    }

    override fun answer(
        request: RunInputRequest,
        approve: Boolean,
    ) {
        val stream = streams.values.firstOrNull { st -> st.view?.pendingInputs?.any { it.id == request.id } == true } ?: return
        AppScope.launch {
            try {
                stream.confirm(request, approve)
            } catch (e: ApiProblem) {
                state.update { it.copy(error = e) }
            }
        }
    }

    /** Follow [stream]: merge its replies into the branch as they change. */
    private fun follow(stream: RunStream) {
        pendingStreams += stream
        val gen = generation
        stream.subscribe { st ->
            if (gen != generation) return@subscribe
            val view = st.view
            if (view != null) {
                if (streams[view.runId] == null) {
                    streams[view.runId] = stream
                    pendingStreams -= stream
                }
                state.update { it.merge(view, reconnecting = streams.values.any { s -> s.value.phase == StreamPhase.Reconnecting }) }
                if (view.finished && view.title != null) ConversationSignals.bump()
            }
            if (st.phase == StreamPhase.Failed && st.problem != null) state.update { it.copy(error = st.problem) }
            if (st.phase == StreamPhase.Done && view?.chatId != null && view.chatId == state.value.chatId) refreshChat()
        }
    }

    private fun localUserMessage(
        id: String,
        chatId: String,
        parentId: String?,
        draft: Draft,
    ): Message =
        Message(
            id = id,
            chatId = chatId,
            parentId = parentId,
            role = MessageRole.User,
            content = draft.text,
            parts = emptyList(),
            attachments = draft.ready,
            model = null,
            modelName = null,
            arena = null,
            status = MessageStatus.Completed,
            finishReason = null,
            error = null,
            citations = emptyList(),
            statusSteps = emptyList(),
            usage = null,
            followUps = emptyList(),
            rating = null,
            runId = null,
            edited = false,
            createdAt = "",
            updatedAt = "",
            completedAt = null,
        )
}

/** The state with a loaded branch. */
fun ConversationState.withThread(thread: ChatThread): ConversationState =
    copy(
        messages = thread.items.map { it.toMessage() },
        siblings = thread.items.associate { it.id to it.siblingIds },
        earlierCount = thread.earlierCount,
    )

/**
 * The state with a run's replies on the branch: its user message (from `run.created`) replaces the local copy, and
 * its first reply follows it (other models' replies are its versions).
 */
fun ConversationState.merge(
    view: RunView,
    reconnecting: Boolean = this.reconnecting,
): ConversationState {
    val user = view.userMessage
    var list = messages
    if (user != null) {
        val i = list.indexOfFirst { it.id == user.id }
        list = if (i >= 0) list.subList(0, i) + user else list + user
    }
    val replies = view.messages
    val first = replies.firstOrNull()
    if (first != null) {
        val i = list.indexOfFirst { m -> replies.any { it.id == m.id } }
        list = if (i >= 0) list.subList(0, i) + first else list + first
    }
    var sib = siblings
    if (replies.size > 1) for (r in replies) sib = sib + (r.id to replies.map { it.id })
    return copy(
        messages = list,
        siblings = sib,
        runs = runs + (view.runId to view),
        chatId = chatId ?: view.chatId,
        chat = if (view.title != null && chat != null) chat.copy(title = view.title) else chat,
        reconnecting = reconnecting,
    )
}
