package atrium.features.chatthread

import atrium.core.api.ApiError
import atrium.core.api.ChatBody
import atrium.core.api.ChatHistory
import atrium.core.api.ChatMessage
import atrium.core.api.ChatsApi
import atrium.core.api.CompletionsApi
import atrium.core.api.NewChatForm
import atrium.core.api.TasksApi
import atrium.core.api.arr
import atrium.core.api.bool
import atrium.core.api.jsonObject
import atrium.core.api.obj
import atrium.core.api.path
import atrium.core.auth.Session
import atrium.core.auth.SessionStatus
import atrium.core.chat.MessageTree
import atrium.core.chat.newId
import atrium.core.chat.nowSeconds
import atrium.core.config.Models
import atrium.core.i18n.t
import atrium.core.js.AbortController
import atrium.core.js.clearInterval
import atrium.core.js.clearTimeout
import atrium.core.js.setInterval
import atrium.core.js.setTimeout
import atrium.core.seams.ChatListSignal
import atrium.core.seams.ChatState
import atrium.core.seams.ChatStore
import atrium.core.seams.ComposerSubmission
import atrium.core.seams.SendOptions
import atrium.core.socket.Socket
import atrium.core.socket.SocketEvents
import atrium.core.socket.SocketStatus
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.streaming.CompletionRequest
import atrium.core.ui.ToastKind
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlin.js.Date

/** Thread data that the seam's [ChatState] has no field for. */
data class ThreadExtras(
    /** The chat's tags (`chat.meta.tags`, updated by `chat:tags`). */
    val tags: List<String> = emptyList(),
    /** Bumped when the user sends: the view jumps to the bottom and sticks there. */
    val sent: Int = 0,
    /** The last reply streamed over HTTP because the socket was down. */
    val direct: Boolean = false,
    /** A message waiting for the user to confirm its deletion. */
    val deleting: String? = null,
)

/**
 * The chat store (the `ChatStore` seam): one conversation tree, its streaming replies and every action on it.
 *
 * - Socket mode (normal): `POST /api/chat/completions` with the socket's `session_id`; the reply arrives as socket
 *   `events` for the assistant message id we created. The server saves the chat (and creates new ones).
 * - Direct mode (fallback when the socket is down): the reply streams back as SSE; the store creates/saves the chat
 *   and runs the title, tags and follow-up tasks through `/api/v1/tasks/...`.
 * - Socket events are applied in batches (one state change per animation frame or so), so long replies and long
 *   chats stay smooth.
 */
class ThreadStore : ChatStore {
    override val state = Store(ChatState())
    val extras = Store(ThreadExtras())

    private val queue = mutableListOf<ThreadEvent>()
    private var flushTimer: Int? = null
    private val directChunks = mutableListOf<Pair<String, String>>()
    private var directTimer: Int? = null
    private var directAbort: AbortController? = null
    private var temporaryKey: String? = null
    private var pendingStop = false
    private var persistTimer: Int? = null
    private var usageTimer: Int? = null
    private var lastSocket: SocketStatus = Socket.value

    init {
        Socket.onEvent { call -> enqueue(ThreadEvent(call.type, call.chatId, call.messageId, call.payload)) }
        Socket.subscribe { status ->
            val was = lastSocket
            lastSocket = status
            if (status == SocketStatus.Connected && was != SocketStatus.Connected) onReconnect()
        }
        state.subscribe { syncUsage(it) }
        // Never show one user's conversation to the next one on a shared browser.
        Session.subscribe { if (it.status != SessionStatus.SignedIn) reset(ChatState()) }
    }

    // ---- opening ---------------------------------------------------------------------------------------------

    override fun open(
        chatId: String?,
        folderId: String?,
    ) {
        if (chatId == null) return openNew(folderId, temporary = false)
        val s = state.value
        if (chatId == s.chatId && s.error == null) return
        reset(ChatState(chatId = chatId, loading = true, models = s.models))
        AppScope.launch { load(chatId) }
    }

    /** Start a new chat (a no-op when that is already what is shown); temporary if asked or enforced for the user. */
    fun openNew(
        folderId: String?,
        temporary: Boolean,
    ) {
        val s = state.value
        val temp = (temporary && temporaryAllowed()) || temporaryEnforced()
        if (s.chatId == null && s.isEmpty && !s.isStreaming && !s.loading && s.error == null && s.folderId == folderId &&
            s.temporary == temp
        ) {
            return
        }
        reset(ChatState(models = s.models.ifEmpty { Models.defaultIds() }, folderId = folderId, temporary = temp))
    }

    private fun reset(next: ChatState) {
        directAbort?.abort()
        directAbort = null
        queue.clear()
        directChunks.clear()
        temporaryKey = null
        pendingStop = false
        state.set(next)
        extras.set(ThreadExtras())
    }

    private suspend fun load(chatId: String) {
        try {
            val chat = ChatsApi.get(chatId)
            if (state.value.chatId != chatId) return
            val (history, streaming) = withRunning(chatId, chat.chat.history)
            state.update {
                it.copy(
                    title = chat.title,
                    history = history,
                    streaming = streaming,
                    models = chat.chat.models.ifEmpty { it.models.ifEmpty { Models.defaultIds() } },
                    loading = false,
                    folderId = chat.folderId,
                )
            }
            extras.update { it.copy(tags = chat.tags) }
        } catch (e: ApiError) {
            if (state.value.chatId != chatId) return
            // The server answers 401 (not 404) for a chat that is missing or someone else's.
            val text =
                if (e.isNotFound || e.status == 401 || e.status == 403) {
                    t("chat-thread.no-access", "This chat doesn't exist, or you don't have access to it.")
                } else {
                    e.detail
                }
            state.update { it.copy(loading = false, error = text) }
        }
    }

    /** Replies left `done: false` are still running only if the server has tasks for the chat. */
    private suspend fun withRunning(
        chatId: String,
        history: ChatHistory,
    ): Pair<ChatHistory, Set<String>> {
        val unfinished = ThreadLogic.unfinished(history)
        if (unfinished.isEmpty()) return history to emptySet()
        val running =
            try {
                TasksApi.forChat(chatId).taskIds.isNotEmpty()
            } catch (_: ApiError) {
                false
            }
        if (running) return history to unfinished
        var h = history
        for (id in unfinished) h = MessageTree.update(h, id) { it.copy(done = true) }
        return h to emptySet()
    }

    /** Re-read the open chat from the server (missed events, another tab's reply). */
    private fun refresh(keepCurrent: Boolean) {
        val chatId = state.value.chatId ?: return
        AppScope.launch {
            try {
                val chat = ChatsApi.get(chatId)
                if (state.value.chatId != chatId) return@launch
                val merged = ThreadLogic.mergeHistory(state.value.history, chat.chat.history, keepCurrent)
                val (history, streaming) = withRunning(chatId, merged)
                state.update { it.copy(title = chat.title, history = history, streaming = streaming) }
                extras.update { it.copy(tags = chat.tags) }
            } catch (_: ApiError) {
                // Keep what is on screen; the next event or reload tries again.
            }
        }
    }

    // ---- models and temporary chats --------------------------------------------------------------------------

    override fun selectModels(ids: List<String>) = state.update { it.copy(models = ids) }

    override fun setTemporary(on: Boolean) {
        val s = state.value
        if (s.chatId != null || !s.isEmpty) return
        if (!on && temporaryEnforced()) return
        if (on && !temporaryAllowed()) return
        state.update { it.copy(temporary = on) }
    }

    fun temporaryAllowed(): Boolean = Session.user?.can("chat", "temporary") == true

    fun temporaryEnforced(): Boolean {
        val u = Session.user ?: return false
        return !u.isAdmin && u.permissions.path("chat", "temporary_enforced").bool == true
    }

    // ---- sending -----------------------------------------------------------------------------------------------

    override fun send(submission: ComposerSubmission) {
        val s = state.value
        if (s.loading || s.error != null) return
        val user =
            ChatMessage(
                id = newId(),
                parentId = s.history.currentId,
                role = "user",
                content = submission.text,
                timestamp = nowSeconds(),
                models = s.models.ifEmpty { Models.defaultIds() },
                // The knowledge picked with `#` belongs to the question like its files: it is shown on it, stored
                // with it, and sent again on a regenerate or an edit.
                files =
                    (submission.files.mapNotNull { it.record } + submission.options.knowledge)
                        .takeIf { it.isNotEmpty() }
                        ?.let { JsonArray(it) },
            )
        submit(user, submission.options.copy(knowledge = emptyList()), newUserMessage = true)
    }

    override fun regenerate(assistantId: String) {
        val s = state.value
        if (s.isStreaming) return
        val user =
            s.history.messages[assistantId]
                ?.parentId
                ?.let { s.history.messages[it] } ?: return
        submit(user, SendOptions(), newUserMessage = false)
    }

    override fun editAndResend(
        userMessageId: String,
        content: String,
    ) {
        val s = state.value
        if (s.isStreaming || content.isBlank()) return
        val old = s.history.messages[userMessageId] ?: return
        val user = old.copy(id = newId(), content = content.trim(), childrenIds = emptyList(), timestamp = nowSeconds())
        submit(user, SendOptions(), newUserMessage = true)
    }

    private fun submit(
        userMessage: ChatMessage,
        options: SendOptions,
        newUserMessage: Boolean,
    ) {
        val s = state.value
        val modelId = s.models.firstOrNull() ?: Models.defaultIds().firstOrNull()
        val model = Models.byId(modelId)
        val assistant =
            ChatMessage(
                id = newId(),
                parentId = userMessage.id,
                role = "assistant",
                content = "",
                model = modelId,
                modelName = model?.name,
                modelIdx = 0,
                done = false,
                timestamp = nowSeconds(),
            )
        var history = if (newUserMessage) MessageTree.append(s.history, userMessage) else s.history
        history = MessageTree.append(history, assistant)
        val linkedUser = history.messages.getValue(userMessage.id)
        state.update {
            it.copy(history = history, streaming = it.streaming + assistant.id, models = it.models.ifEmpty { listOfNotNull(modelId) })
        }
        extras.update { it.copy(sent = it.sent + 1, direct = false) }

        if (model ==
            null
        ) {
            return fail(
                assistant.id,
                t("chat-thread.no-model-error", "No model is available. Ask an administrator to add a connection."),
            )
        }
        val sessionId = Socket.id
        val temporary = s.temporary
        if (temporary && sessionId != null) temporaryKey = ThreadLogic.TEMPORARY_PREFIX + sessionId
        val branch = MessageTree.branch(history, linkedUser.id)
        val request =
            CompletionRequest(
                model = model,
                userMessage = linkedUser,
                assistantId = assistant.id,
                sessionId = sessionId,
                chatId = if (temporary) temporaryKey else s.chatId,
                parentId = linkedUser.parentId,
                history = if (temporary) ThreadLogic.promptMessages(branch) else null,
                features = options.features.associateWith { true },
                files = ThreadLogic.fileRecords(linkedUser.files) + options.knowledge,
                toolIds = options.toolIds,
                folderId = s.folderId,
                user = Session.user,
                newChat = !temporary && s.chatId == null,
                extra = if (options.extra.isEmpty()) null else JsonObject(options.extra),
            )
        if (sessionId == null) {
            AppScope.launch { direct(request, branch, assistant.id, temporary) }
            return
        }
        AppScope.launch {
            try {
                val started = CompletionsApi.start(request.toJson())
                val id = started.chatId
                if (!temporary && state.value.chatId == null && id != null && assistant.id in state.value.history.messages) {
                    state.update { it.copy(chatId = id, title = it.title.ifEmpty { "New Chat" }) }
                }
                ChatListSignal.bump()
                if (pendingStop) stop()
            } catch (e: ApiError) {
                fail(assistant.id, e.detail)
            }
        }
    }

    private fun fail(
        assistantId: String,
        text: String,
    ) = state.update { s ->
        s.copy(
            history = MessageTree.update(s.history, assistantId) { it.copy(error = ThreadLogic.errorObject(text), done = true) },
            streaming = s.streaming - assistantId,
        )
    }

    // ---- direct mode (no socket) -------------------------------------------------------------------------------

    private suspend fun direct(
        request: CompletionRequest,
        branch: List<ChatMessage>,
        assistantId: String,
        temporary: Boolean,
    ) {
        extras.update { it.copy(direct = true) }
        var chatId = state.value.chatId
        try {
            if (!temporary && chatId == null) {
                // Create the chat first so it has a URL and a sidebar entry while the reply streams.
                val s = state.value
                val chat =
                    ChatsApi.create(
                        NewChatForm(
                            ChatBody(title = "New Chat", models = s.models, history = s.history, timestamp = Date.now().toLong()),
                            folderId = s.folderId,
                        ),
                    )
                if (assistantId !in state.value.history.messages) return
                chatId = chat.id
                state.update { it.copy(chatId = chat.id, title = chat.title) }
                ChatListSignal.bump()
            } else if (!temporary && chatId != null) {
                ThreadApi.saveHistory(chatId, state.value.history, state.value.models)
            }
        } catch (e: ApiError) {
            return fail(assistantId, e.detail)
        }

        val controller = AbortController()
        directAbort = controller
        try {
            DirectStream.run(DirectStream.body(request.toJson(), ThreadLogic.promptMessages(branch)), controller.signal) { data ->
                directChunks += assistantId to data
                if (directTimer == null) directTimer = setTimeout({ flushDirect() }, FRAME_MS)
            }
        } catch (e: ApiError) {
            flushDirect()
            fail(assistantId, e.detail)
        } catch (e: Throwable) {
            // Aborted by stop (or the connection dropped): keep what arrived.
            if (controller.signal.aborted != true) toast(t("chat-thread.interrupted", "The reply was interrupted."), ToastKind.Error)
        } finally {
            if (directAbort === controller) directAbort = null
        }
        flushDirect()
        if (assistantId !in state.value.history.messages) return
        state.update { s ->
            s.copy(
                history = MessageTree.update(s.history, assistantId) { it.copy(done = true) },
                streaming = s.streaming - assistantId,
            )
        }
        afterDirectReply(chatId, assistantId, temporary)
    }

    private fun flushDirect() {
        directTimer?.let { clearTimeout(it) }
        directTimer = null
        if (directChunks.isEmpty()) return
        val chunks = directChunks.toList()
        directChunks.clear()
        state.update { s ->
            var history = s.history
            for ((id, data) in chunks) history = MessageTree.update(history, id) { DirectStream.apply(it, data) }
            s.copy(history = history)
        }
    }

    /** Save the reply and run what the server would have run in socket mode: title, tags, follow-ups. */
    private suspend fun afterDirectReply(
        chatId: String?,
        assistantId: String,
        temporary: Boolean,
    ) {
        val modelId =
            state.value.history.messages[assistantId]
                ?.model ?: return
        // Outlet filters: in socket mode the server runs them; here we ask for them.
        try {
            val hookChat = if (temporary || chatId == null) ThreadLogic.LOCAL_PREFIX + newId() else chatId
            val branch = MessageTree.branch(state.value.history, assistantId)
            val res = ThreadApi.completed(ThreadLogic.hookBody(modelId, branch, hookChat, assistantId, Socket.id ?: ""))
            state.update { it.copy(history = ThreadLogic.applyOutlet(it.history, res.obj?.get("messages").arr)) }
        } catch (_: ApiError) {
            // No filters ran; the reply stays as it streamed.
        }
        val s = state.value
        val assistant = s.history.messages[assistantId] ?: return
        val prompt = ThreadLogic.promptMessages(MessageTree.branch(s.history, assistantId))
        try {
            if (!temporary && chatId != null) {
                ThreadApi.saveHistory(chatId, s.history, s.models)
                ChatListSignal.bump()
                if (s.history.messages.size == 2 && assistant.error == null) {
                    val question =
                        MessageTree
                            .branch(s.history, assistantId)
                            .firstOrNull()
                            ?.content
                            .orEmpty()
                    val title = ThreadLogic.titleFrom(ThreadApi.task(TaskKind.Title, modelId, prompt), question)
                    ThreadApi.rename(chatId, title)
                    if (state.value.chatId == chatId) state.update { it.copy(title = title) }
                    ChatListSignal.bump()
                    val tags = ThreadLogic.tagsFrom(ThreadApi.task(TaskKind.Tags, modelId, prompt))
                    for (tag in tags) ChatsApi.addTag(chatId, tag)
                    if (tags.isNotEmpty() && state.value.chatId == chatId) {
                        val saved = ChatsApi.tags(chatId).map { it.name }
                        extras.update { it.copy(tags = saved) }
                    }
                }
            }
            if (assistant.error != null) return
            val followUps = ThreadLogic.followUpsFrom(ThreadApi.task(TaskKind.FollowUps, modelId, prompt))
            if (followUps.isEmpty() || assistantId !in state.value.history.messages) return
            state.update { it.copy(history = MessageTree.update(it.history, assistantId) { m -> m.copy(followUps = followUps) }) }
            if (!temporary && chatId != null &&
                state.value.chatId == chatId
            ) {
                ThreadApi.saveHistory(chatId, state.value.history, state.value.models)
            }
        } catch (_: ApiError) {
            // Titles, tags and suggestions are extras; the reply itself is saved.
        }
    }

    // ---- stopping -------------------------------------------------------------------------------------------------

    override fun stop() {
        val s = state.value
        if (!s.isStreaming) return
        directAbort?.let {
            it.abort()
            return
        }
        val key = if (s.temporary) temporaryKey else s.chatId
        if (key == null) {
            pendingStop = true
            return
        }
        pendingStop = false
        AppScope.launch {
            try {
                TasksApi.stopChat(key)
            } catch (e: ApiError) {
                if (!e.isNotFound) toast(e.detail, ToastKind.Error)
            }
            // The server answers with `chat:tasks:cancel`; if that got lost, settle from the server's copy.
            kotlinx.coroutines.delay(STOP_GRACE_MS)
            if (state.value.isStreaming && (state.value.chatId == s.chatId)) reconcile()
        }
    }

    /** Something was missed (a lost terminal event): settle the streaming replies. */
    private fun reconcile() {
        val s = state.value
        if (s.streaming.isEmpty()) return
        if (s.chatId == null || s.temporary) {
            state.update { cur ->
                var h = cur.history
                for (id in cur.streaming) h = MessageTree.update(h, id) { it.copy(done = true) }
                cur.copy(history = h, streaming = emptySet())
            }
        } else {
            refresh(keepCurrent = true)
        }
    }

    private fun onReconnect() {
        val s = state.value
        if (s.chatId != null && !s.temporary && (s.isStreaming || s.history.messages.isNotEmpty())) refresh(keepCurrent = true)
    }

    // ---- branches and edits --------------------------------------------------------------------------------------

    override fun switchBranch(messageId: String) {
        val s = state.value
        if (s.isStreaming || messageId !in s.history.messages) return
        state.update { it.copy(history = it.history.copy(currentId = MessageTree.latestLeaf(it.history, messageId))) }
        persistSoon()
    }

    /** Run one of the model's actions (`/api/chat/actions/{id}`) on a reply; its effects arrive as events. */
    fun runAction(
        actionId: String,
        messageId: String,
    ) {
        val s = state.value
        val message = s.history.messages[messageId] ?: return
        val model = message.model ?: return
        val chatId = if (s.temporary) temporaryKey ?: (ThreadLogic.LOCAL_PREFIX + newId()) else s.chatId ?: return
        val body = ThreadLogic.hookBody(model, MessageTree.branch(s.history, messageId), chatId, messageId, Socket.id ?: "")
        AppScope.launch {
            try {
                ThreadApi.action(actionId, body)
                if (!s.temporary && state.value.chatId == chatId) refresh(keepCurrent = true)
            } catch (e: ApiError) {
                toast(e.detail, ToastKind.Error)
            }
        }
    }

    /** Ask before deleting (the page shows the confirmation). */
    fun askDelete(messageId: String?) = extras.update { it.copy(deleting = messageId) }

    /** Delete a message and the replies to it. */
    fun deleteMessage(messageId: String) {
        askDelete(null)
        val s = state.value
        if (s.isStreaming || messageId !in s.history.messages) return
        state.update { it.copy(history = ThreadLogic.deleteMessage(it.history, messageId)) }
        val chatId = s.chatId
        if (chatId == null || s.temporary) return
        AppScope.launch {
            try {
                val chat = ThreadApi.deleteMessage(chatId, messageId)
                if (state.value.chatId == chatId) state.update { it.copy(history = chat.chat.history) }
                ChatListSignal.bump()
            } catch (e: ApiError) {
                toast(e.detail, ToastKind.Error)
                refresh(keepCurrent = false)
            }
        }
    }

    /** Save the tree a moment after the visible branch changed (rapid sibling clicks make one request). */
    private fun persistSoon() {
        persistTimer?.let { clearTimeout(it) }
        persistTimer =
            setTimeout({
                persistTimer = null
                val s = state.value
                val chatId = s.chatId
                if (chatId != null && !s.temporary && !s.isStreaming) {
                    AppScope.launch {
                        try {
                            ThreadApi.saveHistory(chatId, s.history, s.models)
                        } catch (e: ApiError) {
                            toast(e.detail, ToastKind.Error)
                        }
                    }
                }
            }, PERSIST_MS)
    }

    // ---- socket events ---------------------------------------------------------------------------------------------

    private fun enqueue(event: ThreadEvent) {
        queue += event
        if (flushTimer == null) flushTimer = setTimeout({ flush() }, FRAME_MS)
    }

    /** Apply every queued event in one state change, then run their side effects. */
    fun flush() {
        flushTimer?.let { clearTimeout(it) }
        flushTimer = null
        if (queue.isEmpty()) return
        val events = queue.toList()
        queue.clear()
        var s = state.value
        val effects = LinkedHashSet<EventEffect>()
        var tags: List<String>? = null
        for (e in events) {
            s = ThreadLogic.apply(s, e)
            effects += ThreadLogic.effect(s, e)
            if (e.type == "chat:tags" && e.chatId != null && e.chatId == s.chatId) tags = ThreadLogic.tags(e.payload)
        }
        state.set(s)
        tags?.let { t -> extras.update { it.copy(tags = t) } }
        if (EventEffect.RefreshList in effects) ChatListSignal.bump()
        when {
            EventEffect.Refresh in effects -> {
                refresh(keepCurrent = false)
            }

            EventEffect.Reconcile in effects -> {
                setTimeout({ if (state.value.isStreaming) reconcile() }, RECONCILE_MS)
            }

            else -> {}
        }
    }

    /** `usage` pings (1 Hz) while a reply streams, so admins see which models are in use. */
    private fun syncUsage(s: ChatState) {
        if (s.isStreaming && usageTimer == null) {
            usageTimer =
                setInterval({
                    val cur = state.value
                    val model = cur.models.firstOrNull()
                    if (cur.isStreaming && model != null) {
                        Socket.emit(SocketEvents.USAGE, jsonObject("action" to "chat", "model" to model, "chat_id" to (cur.chatId ?: "")))
                    }
                }, 1000)
        } else if (!s.isStreaming) {
            usageTimer?.let { clearInterval(it) }
            usageTimer = null
        }
    }

    companion object {
        const val FRAME_MS = 16
        const val PERSIST_MS = 400
        const val RECONCILE_MS = 1500
        const val STOP_GRACE_MS = 4000L

        /** The one instance (also what `Seams.chatStore` returns). */
        val instance: ThreadStore by lazy { ThreadStore() }
    }
}
