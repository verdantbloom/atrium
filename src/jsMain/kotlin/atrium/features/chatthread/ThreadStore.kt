package atrium.features.chatthread

import atrium.core.conversation.ConversationSignals
import atrium.core.conversation.ConversationState
import atrium.core.conversation.ConversationStore
import atrium.core.conversation.Draft
import atrium.core.js.browser
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.runs.RunStream
import atrium.core.runs.Runs
import atrium.core.runs.StreamPhase
import atrium.core.runs.toMessage
import atrium.core.server.ApiProblem
import atrium.core.server.ChatCreate
import atrium.core.server.ChatFeatures
import atrium.core.server.ChatMessageUpdate
import atrium.core.server.ChatUpdate
import atrium.core.server.Ids
import atrium.core.server.Message
import atrium.core.server.MessageRole
import atrium.core.server.RegenerateRequest
import atrium.core.server.RunInputRequest
import atrium.core.server.SendMessageRequest
import atrium.core.server.Server
import atrium.core.server.TemporaryCompletionRequest
import atrium.core.session.Auth
import atrium.core.session.AuthStatus
import atrium.core.session.ModelCatalog
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Thread data the seam's [ConversationState] has no field for. */
data class ThreadExtras(
    /** Bumped when the user sends: the view jumps to the bottom and sticks there. */
    val sent: Int = 0,
    /** A message waiting for the user to confirm its deletion. */
    val deleting: String? = null,
    /** Older messages of the branch are loading ("Show earlier messages"). */
    val loadingEarlier: Boolean = false,
    /** Something the user did failed (send, stop, edit, delete, answer): shown under the thread. */
    val problem: ApiProblem? = null,
    /** Versions of replies fetched to show multi-model answers side by side, by message id. */
    val known: Map<String, Message> = emptyMap(),
    /** The chat was deleted (here or elsewhere) while it was open. */
    val deleted: Boolean = false,
    /** A send the server refused: the page puts its text back in the composer (then clears this). */
    val restore: Draft? = null,
    /** A message to bring into view (`/c/<id>?message=<messageId>`), and a counter that changes with each request. */
    val reveal: String? = null,
    val revealSeq: Int = 0,
)

/**
 * The open conversation (the `ConversationStore` seam) on Atrium API v1:
 *
 * - opening a chat reads it and its active branch (`GET /chats/{id}`, `GET /chats/{id}/thread`), joins the runs still
 *   writing in it (`activeRunIds` → `Runs.attach`: snapshot, then the event stream from its `lastEventId`), and
 *   subscribes `chat:<id>` (run events of other tabs and devices, message edits);
 * - sending streams the run in the send response (`Runs.send`); new chats are created first (`POST /chats`);
 * - stop, regenerate, continue, edit (a new version, or in place), delete, version switching (`activeLeafId`),
 *   tool confirmations;
 * - temporary chats (`POST /completions`) keep everything in this tab only.
 */
class ThreadStore : ConversationStore {
    companion object {
        /** The one store of the page (also handed out as `Seams.conversationStore`). */
        val instance: ThreadStore by lazy { ThreadStore() }
    }

    override val state = Store(ConversationState())
    val extras = Store(ThreadExtras())

    /** Followed runs by run id, and streams that have not learnt their run id yet. */
    private val streams = mutableMapOf<String, RunStream>()
    private val pendingStreams = mutableListOf<RunStream>()
    private val adopting = mutableSetOf<String>()
    private var loadJob: Job? = null
    private var unsubscribeChat: (() -> Unit)? = null

    /** Bumped on every [reset]: streams and loads of an earlier conversation must not touch the new one. */
    private var generation = 0

    init {
        // Never show one user's conversation to the next one on a shared browser.
        Auth.subscribe { if (it.status != AuthStatus.SignedIn && state.value != ConversationState()) reset(ConversationState()) }
        Realtime.on(RealtimeEvents.RunStarted) { data, _ ->
            val id = state.value.chatId
            if (id != null && data.chatId == id && !knows(data.runId)) adopt(data.runId)
        }
        Realtime.on(RealtimeEvents.ChatMessagesChanged) { data, _ ->
            if (data.chatId == state.value.chatId && !state.value.writing) reload()
        }
        Realtime.on(RealtimeEvents.ChatUpdated) { data, _ -> if (data.chatId == state.value.chatId) refreshChat() }
        // The running totals of the open chat (features/context-usage.md rule 10): the top bar's usage chip reads them.
        Realtime.on(RealtimeEvents.ChatUsageUpdated) { data, _ ->
            val summary = data.usageSummary ?: return@on
            state.update { st -> if (st.chat?.id == data.chatId) st.copy(chat = st.chat.copy(usageSummary = summary)) else st }
        }
        Realtime.on(RealtimeEvents.ChatDeleted) { data, _ ->
            if (data.chatId == state.value.chatId) extras.update { it.copy(deleted = true) }
        }
        Realtime.onReconnect { if (state.value.chatId != null && !state.value.writing) reload() }
        Realtime.onTopicEnded { ended ->
            val id = state.value.chatId
            // A chat that was open and readable went away (deleted elsewhere). A refused topic of a chat that never
            // loaded (someone else's, a wrong address) is the load's 404, not a deletion.
            val loaded = state.value.chat?.id == id
            if (id != null && ended.topic == "chat:$id" && loaded && (ended.reason == "deleted" || ended.reason == "not_found")) {
                extras.update { it.copy(deleted = true) }
            }
        }
        browser.document.addEventListener("visibilitychange", { markRead() })
        ContextStore.start(this)
    }

    // ---- opening -------------------------------------------------------------------------------------------------

    override fun open(
        chatId: String?,
        projectId: String?,
    ) {
        if (chatId == null) return openNew(projectId, temporary = false)
        val s = state.value
        if (chatId == s.chatId && s.error == null && !extras.value.deleted) return
        reset(ConversationState(chatId = chatId, loading = true, models = s.models))
        watch(chatId)
        load(chatId, through = null)
    }

    /** Start a new chat (a no-op when that is what is shown); temporary when asked, or always for some users. */
    fun openNew(
        projectId: String?,
        temporary: Boolean,
    ) {
        val s = state.value
        val temp = (temporary && temporaryAllowed()) || temporaryEnforced()
        if (s.chatId == null && s.isEmpty && !s.writing && !s.loading && s.error == null && s.projectId == projectId &&
            s.temporary == temp
        ) {
            return
        }
        reset(ConversationState(models = s.models.ifEmpty { ModelCatalog.defaultIds() }, projectId = projectId, temporary = temp))
    }

    fun temporaryAllowed(): Boolean = Auth.can("chat.temporary")

    /** `chat.temporary_enforced`: every chat of this (non-admin) user is temporary (chats.md rule 38). */
    fun temporaryEnforced(): Boolean = !Auth.isAdmin && Auth.can("chat.temporary_enforced")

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
        extras.set(ThreadExtras())
        SummaryDialogOpen.set(false)
    }

    /** Follow `chat:<id>`: run events of other tabs and devices (same `seq` as SSE). */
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

    /** The run is followed already, or may be (a stream of ours that has not learnt its run id yet). */
    private fun knows(runId: String): Boolean =
        runId in streams || runId in adopting || pendingStreams.any { it.runId == null || it.runId == runId }

    /**
     * A run started elsewhere (another tab, a device, an automation): read the branch again (the server moved the
     * active leaf to its reply and lists it in `activeRunIds`), which joins it.
     */
    private fun adopt(runId: String) {
        adopting += runId
        reload()
    }

    fun reload() {
        val id = state.value.chatId ?: return
        load(id, through = null)
    }

    private fun refreshChat() {
        val id = state.value.chatId ?: return
        AppScope.launch {
            try {
                val chat = Server.chats.getChat(id)
                if (state.value.chatId == id) {
                    state.update { it.copy(chat = chat) }
                    markRead()
                }
            } catch (_: ApiProblem) {
                // the next event or reload tries again
            }
        }
    }

    private fun load(
        chatId: String,
        through: String?,
    ) {
        loadJob?.cancel()
        val gen = generation
        loadJob =
            AppScope.launch {
                try {
                    val chat = Server.chats.getChat(chatId)
                    val thread = Server.chats.getChatThread(chatId, through = through, limit = ThreadLogic.PAGE)
                    if (gen != generation) return@launch
                    state.update {
                        ThreadLogic.withThread(it, thread).copy(
                            chat = chat,
                            models = chat.models.ifEmpty { it.models.ifEmpty { ModelCatalog.defaultIds() } },
                            loading = false,
                            error = null,
                        )
                    }
                    for (runId in thread.activeRunIds) if (runId !in streams) follow(Runs.attach(runId))
                    adopting.clear()
                    loadVersions()
                    markRead()
                    if (through != null && thread.leafId != null && thread.leafId != chat.activeLeafId) {
                        Server.chats.updateChat(chatId, ChatUpdate(activeLeafId = thread.leafId))
                    }
                } catch (e: ApiProblem) {
                    if (gen == generation) state.update { it.copy(loading = false, error = e) }
                }
            }
    }

    /** Show "Show earlier messages": the branch's older messages, one page more. */
    fun loadEarlier() {
        val s = state.value
        val chatId = s.chatId ?: return
        val first = s.messages.firstOrNull() ?: return
        if (s.earlierCount == 0 || extras.value.loadingEarlier) return
        extras.update { it.copy(loadingEarlier = true) }
        val gen = generation
        AppScope.launch {
            try {
                val older = Server.chats.getChatThread(chatId, before = first.id, limit = ThreadLogic.PAGE)
                if (gen == generation) state.update { ThreadLogic.withEarlier(it, older) }
            } catch (e: ApiProblem) {
                if (gen == generation) extras.update { it.copy(problem = e) }
            } finally {
                if (gen == generation) extras.update { it.copy(loadingEarlier = false) }
            }
        }
    }

    /**
     * Replies that have versions written by the same run (several models at once) are shown side by side: fetch the
     * versions we have not seen (at most a few per reply, for the newest replies).
     */
    private fun loadVersions() {
        val s = state.value
        val chatId = s.chatId ?: return
        val known = extras.value.known
        val wanted =
            s.messages
                .takeLast(20)
                .filter { it.role == MessageRole.Assistant && it.runId != null }
                .flatMap { m ->
                    s.siblings[m.id]
                        .orEmpty()
                        .takeIf { it.size in 2..8 }
                        .orEmpty()
                }.filter { id -> id !in known && s.messages.none { it.id == id } }
                .distinct()
        if (wanted.isEmpty()) return
        val gen = generation
        AppScope.launch {
            val found = mutableMapOf<String, Message>()
            for (id in wanted) {
                try {
                    found[id] = Server.chats.getChatMessage(chatId, id).toMessage()
                } catch (_: ApiProblem) {
                    // deleted meanwhile
                }
            }
            if (gen == generation) extras.update { it.copy(known = it.known + found) }
        }
    }

    /** Mark the chat read while it is on screen (the server writes only when it is unread, chats.md rule 4). */
    private fun markRead() {
        val s = state.value
        val chat = s.chat ?: return
        if (!chat.unread || browser.document.visibilityState != "visible") return
        val id = chat.id
        state.update { st -> if (st.chat?.id == id) st.copy(chat = st.chat.copy(unread = false)) else st }
        AppScope.launch {
            try {
                Server.chats.markChatRead(id)
            } catch (_: ApiProblem) {
            }
        }
    }

    // ---- models and temporary chats ------------------------------------------------------------------------------

    override fun selectModels(ids: List<String>) {
        state.update { it.copy(models = ids) }
        val id = state.value.chatId ?: return
        AppScope.launch {
            try {
                Server.chats.updateChat(id, ChatUpdate(models = ids))
            } catch (e: ApiProblem) {
                extras.update { it.copy(problem = e) }
            }
        }
    }

    override fun setTemporary(on: Boolean) {
        val s = state.value
        if (s.chatId != null) return
        openNew(s.projectId, on)
    }

    // ---- sending -------------------------------------------------------------------------------------------------

    override fun send(draft: Draft) {
        val s = state.value
        val models = s.models.ifEmpty { ModelCatalog.defaultIds() }
        if (models.isEmpty() || !draft.canSend || s.writing || s.loading || s.error != null) return
        val userId = Ids.uuid7()
        val parentId = s.leafId
        val local = ThreadLogic.localUserMessage(userId, s.chatId ?: "", parentId, draft)
        state.update { it.copy(messages = it.messages + local, models = models) }
        extras.update { it.copy(sent = it.sent + 1, problem = null) }
        if (s.temporary) {
            followTemporary(state.value.messages, models.first(), draft.features, draft.toolIds, refused = draft)
            return
        }
        val gen = generation
        AppScope.launch {
            try {
                val chatId =
                    s.chatId ?: Server.chats
                        .createChat(
                            ChatCreate(
                                models = models,
                                projectId = s.projectId,
                                features = draft.features.takeIf { it != ChatFeatures() },
                                toolIds = draft.toolIds.ifEmpty { null },
                            ),
                        ).also { chat ->
                            ConversationSignals.bump()
                            if (gen == generation) {
                                state.update { it.copy(chatId = chat.id, chat = chat) }
                                watch(chat.id)
                            }
                        }.id
                val request =
                    SendMessageRequest(
                        id = userId,
                        parentId = parentId,
                        content = draft.text,
                        attachments = draft.ready.ifEmpty { null },
                        models = models,
                        features = draft.features.takeIf { it != ChatFeatures() },
                        toolIds = draft.toolIds.ifEmpty { null },
                    )
                // Sent after the user moved to another chat: it still runs, unobserved here.
                if (gen == generation) follow(Runs.send(chatId, request), refused = draft) else Runs.send(chatId, request)
                rememberSwitches(chatId, draft)
            } catch (e: ApiProblem) {
                if (gen == generation) {
                    state.update { st -> st.copy(messages = st.messages.filter { it.id != userId }) }
                    extras.update { it.copy(problem = e, restore = draft) }
                }
            }
        }
    }

    /** The chat remembers the composer's switches and tools (`features`, `toolIds`) for the next visit. */
    private suspend fun rememberSwitches(
        chatId: String,
        draft: Draft,
    ) {
        val chat = state.value.chat ?: return
        val features = draft.features.takeIf { it != ChatFeatures() }
        if (chat.features == features && chat.toolIds == draft.toolIds) return
        try {
            val updated =
                Server.chats.updateChat(
                    chatId,
                    ChatUpdate(features = features, toolIds = draft.toolIds),
                    clear = if (features == null) setOf("features") else emptySet(),
                )
            if (state.value.chatId == chatId) state.update { it.copy(chat = updated) }
        } catch (_: ApiProblem) {
            // only a convenience
        }
    }

    private fun followTemporary(
        conversation: List<Message>,
        model: String,
        features: ChatFeatures?,
        toolIds: List<String>,
        refused: Draft? = null,
    ) {
        follow(
            refused = refused,
            stream =
                Runs.temporary(
                    TemporaryCompletionRequest(
                        messages = ThreadLogic.temporaryHistory(conversation),
                        model = model,
                        features = features?.takeIf { it != ChatFeatures() },
                        toolIds = toolIds.ifEmpty { null },
                    ),
                ),
        )
    }

    fun restored() = extras.update { it.copy(restore = null) }

    override fun stop() {
        val s = state.value
        val chatId = s.chatId
        AppScope.launch {
            try {
                if (chatId != null) {
                    Server.runs.stopChat(chatId)
                } else {
                    (streams.values + pendingStreams).filter { it.view?.finished != true }.forEach { it.stop() }
                }
            } catch (e: ApiProblem) {
                extras.update { it.copy(problem = e) }
            }
        }
    }

    override fun regenerate(messageId: String) {
        val s = state.value
        if (s.writing) return
        val reply = s.messages.firstOrNull { it.id == messageId } ?: return
        extras.update { it.copy(sent = it.sent + 1, problem = null) }
        if (s.temporary) {
            val upTo = s.messages.takeWhile { it.id != messageId }
            state.update { it.copy(messages = upTo) }
            followTemporary(upTo, reply.model ?: s.models.firstOrNull() ?: return, null, emptyList())
            return
        }
        val chatId = s.chatId ?: return
        // The new answer replaces the old one on the branch; the old one stays a version.
        val newId = Ids.uuid7()
        val versions = (s.siblings[messageId] ?: listOf(messageId)) + newId
        state.update { st ->
            st.copy(
                messages = st.messages.takeWhile { it.id != messageId },
                siblings = st.siblings + versions.associateWith { versions },
            )
        }
        follow(Runs.regenerate(chatId, messageId, RegenerateRequest(id = newId)))
    }

    /** Write more of a reply that stopped early (`POST …/continue`): the same message grows. */
    fun continueReply(messageId: String) {
        val s = state.value
        val chatId = s.chatId ?: return
        if (s.writing) return
        extras.update { it.copy(sent = it.sent + 1, problem = null) }
        follow(Runs.continueReply(chatId, messageId))
    }

    override fun editAndResend(
        userMessageId: String,
        content: String,
    ) {
        val s = state.value
        if (s.writing) return
        val original = s.messages.firstOrNull { it.id == userMessageId } ?: return
        val models = s.models.ifEmpty { ModelCatalog.defaultIds() }
        if (models.isEmpty()) return
        val newId = Ids.uuid7()
        val local =
            ThreadLogic
                .localUserMessage(
                    newId,
                    s.chatId ?: "",
                    original.parentId,
                    Draft(text = content),
                ).copy(attachments = original.attachments)
        val versions = (s.siblings[userMessageId] ?: listOf(userMessageId)) + newId
        state.update { st ->
            st.copy(
                messages = st.messages.takeWhile { it.id != userMessageId } + local,
                siblings = st.siblings + versions.associateWith { versions },
            )
        }
        extras.update { it.copy(sent = it.sent + 1, problem = null) }
        if (s.temporary) {
            followTemporary(state.value.messages, models.first(), null, emptyList())
            return
        }
        val chatId = s.chatId ?: return
        val request =
            SendMessageRequest(
                id = newId,
                parentId = original.parentId,
                content = content,
                attachments = original.attachments.ifEmpty { null },
                models = models,
            )
        // A refused edit (no `chat.edit`, a run under the same parent) reloads the branch as the server has it.
        follow(Runs.send(chatId, request))
    }

    /** Fix a message without asking again (`PATCH /chats/{id}/messages/{messageId}`, chats.md rule 20). */
    fun editInPlace(
        messageId: String,
        content: String,
    ) {
        val s = state.value
        if (s.temporary) {
            state.update { st ->
                st.copy(
                    messages =
                        st.messages.map {
                            if (it.id ==
                                messageId
                            ) {
                                it.copy(content = content, edited = true)
                            } else {
                                it
                            }
                        },
                )
            }
            return
        }
        val chatId = s.chatId ?: return
        AppScope.launch {
            try {
                val m = Server.chats.updateChatMessage(chatId, messageId, ChatMessageUpdate(content = content)).toMessage()
                if (state.value.chatId == chatId) state.update { ThreadLogic.replaceMessage(it, m) }
            } catch (e: ApiProblem) {
                extras.update { it.copy(problem = e) }
            }
        }
    }

    /** Ask to delete [messageId] (null closes the question). */
    fun askDelete(messageId: String?) = extras.update { it.copy(deleting = messageId) }

    /** Delete a message (a question goes with its answers; what followed moves up, chats.md rule 19). */
    fun deleteMessage(messageId: String) {
        extras.update { it.copy(deleting = null) }
        val s = state.value
        if (s.temporary) {
            state.update { it.copy(messages = ThreadLogic.deleteLocal(it.messages, messageId)) }
            return
        }
        val chatId = s.chatId ?: return
        AppScope.launch {
            try {
                Server.chats.deleteChatMessage(chatId, messageId)
                ConversationSignals.bump()
                if (state.value.chatId == chatId) load(chatId, through = null)
            } catch (e: ApiProblem) {
                extras.update { it.copy(problem = e) }
            }
        }
    }

    /**
     * Bring [messageId] into view (the usage panel's "by message" list links to `?message=<id>`): load older pages of
     * the branch until it is there, or, for a message of another branch, show that branch.
     */
    fun reveal(messageId: String) {
        val gen = generation
        AppScope.launch {
            var switched = false
            repeat(60) {
                if (gen != generation) return@launch
                val s = state.value
                when {
                    s.messages.any { it.id == messageId } -> {
                        extras.update { it.copy(reveal = messageId, revealSeq = it.revealSeq + 1) }
                        return@launch
                    }

                    s.loading || s.writing || loadJob?.isActive == true || extras.value.loadingEarlier -> {
                        delay(100)
                    }

                    s.earlierCount > 0 -> {
                        loadEarlier()
                        delay(50)
                    }

                    !switched -> {
                        switched = true
                        switchBranch(messageId)
                        delay(50)
                    }

                    else -> {
                        return@launch
                    }
                }
            }
        }
    }

    override fun switchBranch(messageId: String) {
        val s = state.value
        val chatId = s.chatId ?: return
        if (s.writing) return
        load(chatId, through = messageId)
    }

    override fun answer(
        request: RunInputRequest,
        approve: Boolean,
    ) = answer(request, approve, alwaysAllow = false)

    /** Approve or deny a tool confirmation; [alwaysAllow] skips asking again for this tool in this reply. */
    fun answer(
        request: RunInputRequest,
        approve: Boolean,
        alwaysAllow: Boolean,
    ) {
        val stream =
            (streams.values + pendingStreams).firstOrNull { st -> st.view?.pendingInputs?.any { it.id == request.id } == true }
                ?: return
        AppScope.launch {
            try {
                stream.confirm(request, approve, alwaysAllow)
            } catch (e: ApiProblem) {
                extras.update { it.copy(problem = e) }
            }
        }
    }

    fun dismissProblem() = extras.update { it.copy(problem = null) }

    /**
     * Follow [stream]: merge its replies into the branch as they change. [refused]: the draft it sent, put back in
     * the composer if the server refuses the request.
     */
    private fun follow(
        stream: RunStream,
        refused: Draft? = null,
    ) {
        pendingStreams += stream
        val gen = generation
        val temporary = state.value.temporary
        stream.subscribe { st ->
            if (gen != generation) return@subscribe
            val view = st.view
            if (view != null) {
                if (streams[view.runId] == null) {
                    streams[view.runId] = stream
                    pendingStreams -= stream
                }
                val reconnecting = (streams.values + pendingStreams).any { it.value.phase == StreamPhase.Reconnecting }
                state.update { ThreadLogic.mergeRun(it, view, ignoreUser = temporary).copy(reconnecting = reconnecting) }
                if (view.finished && view.title != null) ConversationSignals.bump()
            }
            if (st.phase == StreamPhase.Failed && st.problem != null) {
                pendingStreams -= stream
                if (view == null) {
                    // The request was refused: nothing of it is on the server. Show the branch as it is there.
                    // The question was never stored: it leaves the thread at once (its text goes back to the
                    // composer), then a stored chat is read again as the server has it.
                    state.update { s ->
                        s.copy(
                            messages =
                                s.messages.dropLastWhile {
                                    it.role == MessageRole.User &&
                                        it.createdAt.isEmpty()
                                },
                        )
                    }
                    extras.update { it.copy(problem = st.problem, restore = refused) }
                    if (state.value.chatId != null && !state.value.temporary) reload()
                } else {
                    state.update { it.copy(reconnecting = false) }
                    extras.update { it.copy(problem = st.problem) }
                }
            }
            if (st.phase == StreamPhase.Done && view?.chatId != null && view.chatId == state.value.chatId) {
                refreshChat()
                loadVersions()
            }
        }
    }
}
