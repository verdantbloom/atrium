package atrium.core.seams

import atrium.core.api.ApiError
import atrium.core.api.ChatHistory
import atrium.core.api.ChatMessage
import atrium.core.api.ChatsApi
import atrium.core.api.CompletionsApi
import atrium.core.api.TasksApi
import atrium.core.api.jsonObject
import atrium.core.api.str
import atrium.core.auth.Session
import atrium.core.auth.SessionStatus
import atrium.core.chat.MessageTree
import atrium.core.chat.newId
import atrium.core.chat.nowSeconds
import atrium.core.config.Models
import atrium.core.socket.ServerEventCall
import atrium.core.socket.Socket
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.streaming.CompletionRequest
import atrium.core.streaming.MessageEvents
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** What the chat view shows. */
data class ChatState(
    /** The saved chat's id; null for a new chat (nothing sent yet) or a temporary chat. */
    val chatId: String? = null,
    val title: String = "",
    val history: ChatHistory = ChatHistory(),
    /** Selected model ids (the first one answers in the default store). */
    val models: List<String> = emptyList(),
    /** Assistant message ids still streaming. */
    val streaming: Set<String> = emptySet(),
    val loading: Boolean = false,
    /** A load error ("Chat not found"). */
    val error: String? = null,
    /** Temporary chats are never saved. */
    val temporary: Boolean = false,
    val folderId: String? = null,
) {
    val messages: List<ChatMessage> get() = MessageTree.branch(history)
    val isEmpty: Boolean get() = history.messages.isEmpty()
    val isStreaming: Boolean get() = streaming.isNotEmpty()
}

/**
 * SEAM: the conversation state and its actions. Implemented by the `chat-thread` feature (`Feature.chatStore`); the
 * default ([DefaultChatStore]) keeps the tree in memory and streams replies over the socket.
 */
interface ChatStore {
    val state: Store<ChatState>

    /** Show a saved chat (null: start a new one). Opening the chat already shown is a no-op. */
    fun open(
        chatId: String?,
        folderId: String? = null,
    )

    fun selectModels(ids: List<String>)

    /** Switch a new chat to temporary (not saved) or back. */
    fun setTemporary(on: Boolean)

    /** Send a user message (with files and options) and stream the reply. */
    fun send(submission: ComposerSubmission)

    /** Stop the running reply. */
    fun stop()

    /** Ask again for an assistant message (adds a sibling answer). */
    fun regenerate(assistantId: String)

    /** Replace a user message with [content] as a new branch and get a new answer. */
    fun editAndResend(
        userMessageId: String,
        content: String,
    )

    /** Show the branch through [messageId] (sibling navigation). */
    fun switchBranch(messageId: String)
}

/** Bumped whenever chats were created, renamed or changed; the sidebar reloads its lists when it changes. */
object ChatListSignal : Store<Int>(0) {
    fun bump() = update { it + 1 }
}

/**
 * The default [ChatStore]: in-memory history, completions in socket mode (`POST /api/chat/completions` with the
 * socket's `session_id`), events matched by assistant message id. New chats are saved by the server (it returns the
 * chat id); temporary chats send the whole history and are never saved.
 */
class DefaultChatStore : ChatStore {
    override val state = Store(ChatState())
    private var temporaryId: String = "temporary:" + newId()

    init {
        Socket.onEvent { handle(it) }
        // Never show one user's conversation to the next one on a shared browser.
        Session.subscribe { if (it.status != SessionStatus.SignedIn) state.set(ChatState()) }
    }

    override fun open(
        chatId: String?,
        folderId: String?,
    ) {
        val s = state.value
        if (chatId != null && chatId == s.chatId) return
        if (chatId == null) {
            if (s.chatId == null && !s.isStreaming && s.isEmpty) return
            state.set(ChatState(models = s.models.ifEmpty { Models.defaultIds() }, folderId = folderId))
            temporaryId = "temporary:" + newId()
            return
        }
        state.set(ChatState(chatId = chatId, loading = true, models = s.models))
        AppScope.launch {
            try {
                val chat = ChatsApi.get(chatId)
                if (state.value.chatId != chatId) return@launch
                state.update {
                    it.copy(
                        title = chat.title,
                        history = chat.chat.history,
                        models = chat.chat.models.ifEmpty { it.models.ifEmpty { Models.defaultIds() } },
                        loading = false,
                        folderId = chat.folderId,
                    )
                }
            } catch (e: ApiError) {
                state.update {
                    it.copy(
                        loading = false,
                        error =
                            if (e.isNotFound ||
                                e.status == 401
                            ) {
                                "This chat doesn't exist or you can't open it."
                            } else {
                                e.detail
                            },
                    )
                }
            }
        }
    }

    override fun selectModels(ids: List<String>) = state.update { it.copy(models = ids) }

    override fun setTemporary(on: Boolean) {
        if (state.value.chatId != null) return
        state.update { it.copy(temporary = on) }
    }

    override fun send(submission: ComposerSubmission) {
        val s = state.value
        val user =
            ChatMessage(
                id = newId(),
                parentId = s.history.currentId,
                role = "user",
                content = submission.text,
                timestamp = nowSeconds(),
                models = s.models.ifEmpty { Models.defaultIds() },
                files =
                    submission.files
                        .mapNotNull { it.record }
                        .takeIf { it.isNotEmpty() }
                        ?.let { kotlinx.serialization.json.JsonArray(it) },
            )
        submit(user, submission.options, newUserMessage = true)
    }

    override fun regenerate(assistantId: String) {
        val s = state.value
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
        val old = s.history.messages[userMessageId] ?: return
        val user = old.copy(id = newId(), content = content, childrenIds = emptyList(), timestamp = nowSeconds())
        submit(user, SendOptions(), newUserMessage = true)
    }

    override fun switchBranch(messageId: String) =
        state.update { s -> s.copy(history = s.history.copy(currentId = MessageTree.latestLeaf(s.history, messageId))) }

    override fun stop() {
        val s = state.value
        val key = if (s.temporary || s.chatId == null) temporaryId else s.chatId
        AppScope.launch {
            try {
                TasksApi.stopChat(key)
            } catch (_: ApiError) {
            }
        }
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
            it.copy(
                history = history,
                streaming = it.streaming + assistant.id,
                models = it.models.ifEmpty { listOfNotNull(modelId) },
            )
        }

        fun fail(text: String) =
            finish(assistant.id) {
                it.copy(
                    error =
                        JsonObject(
                            mapOf("content" to kotlinx.serialization.json.JsonPrimitive(text)),
                        ),
                    done = true,
                )
            }
        if (model == null) return fail("No model is available. Ask an administrator to add a connection.")
        val sessionId = Socket.id ?: return fail("Not connected to the server. Wait a moment and try again.")
        val temporary = s.temporary
        val chatId = if (temporary) temporaryId else s.chatId
        val request =
            CompletionRequest(
                model = model,
                userMessage = linkedUser,
                assistantId = assistant.id,
                sessionId = sessionId,
                chatId = chatId,
                parentId = linkedUser.parentId,
                history =
                    if (temporary) {
                        MessageTree
                            .branch(history, linkedUser.id)
                            .map { jsonObject("role" to it.role, "content" to it.content) }
                    } else {
                        null
                    },
                features = options.features.associateWith { true },
                files = linkedUser.files?.mapNotNull { it as? JsonObject }.orEmpty() + options.knowledge,
                toolIds = options.toolIds,
                folderId = s.folderId,
                user = Session.user,
                newChat = !temporary && s.chatId == null,
                extra = if (options.extra.isEmpty()) null else JsonObject(options.extra),
            )
        AppScope.launch {
            try {
                val started = CompletionsApi.start(request.toJson())
                val newId = started.chatId
                if (!temporary && s.chatId == null && newId != null) {
                    state.update { it.copy(chatId = newId, title = it.title.ifEmpty { "New Chat" }) }
                    ChatListSignal.bump()
                }
            } catch (e: ApiError) {
                fail(e.detail)
            }
        }
    }

    private fun finish(
        assistantId: String,
        transform: (ChatMessage) -> ChatMessage,
    ) = state.update { s ->
        s.copy(history = MessageTree.update(s.history, assistantId, transform), streaming = s.streaming - assistantId)
    }

    private fun handle(call: ServerEventCall) {
        val s = state.value
        val type = call.type
        val ours = (call.chatId != null && (call.chatId == s.chatId || call.chatId == temporaryId))
        when (type) {
            "chat:title" -> {
                if (ours) state.update { it.copy(title = call.payload.str ?: it.title) }
                ChatListSignal.bump()
                return
            }

            "chat:list", "chat:tags" -> {
                ChatListSignal.bump()
                return
            }
        }
        if (type in MessageEvents.chatLevel) return
        val messageId = call.messageId ?: return
        if (messageId !in s.history.messages) return
        val terminal = MessageEvents.isTerminal(type, call.payload)
        state.update { cur ->
            val history = MessageTree.update(cur.history, messageId) { MessageEvents.apply(it, type, call.payload) }
            cur.copy(history = history, streaming = if (terminal) cur.streaming - messageId else cur.streaming)
        }
    }
}
