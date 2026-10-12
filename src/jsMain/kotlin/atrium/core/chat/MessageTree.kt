package atrium.core.chat

import atrium.core.api.ChatHistory
import atrium.core.api.ChatMessage

/** Helpers for the chat message tree ([ChatHistory]): branches, siblings, inserting and replacing messages. */
object MessageTree {
    /** The visible conversation: root → [leafId] (default: `currentId`) following `parentId`. */
    fun branch(
        history: ChatHistory,
        leafId: String? = history.currentId,
    ): List<ChatMessage> {
        val out = ArrayList<ChatMessage>()
        val seen = HashSet<String>()
        var id = leafId
        while (id != null && seen.add(id)) {
            val m = history.messages[id] ?: break
            out += m
            id = m.parentId
        }
        out.reverse()
        return out
    }

    /** Ids of the messages that share [id]'s parent (including [id]), in order. */
    fun siblings(
        history: ChatHistory,
        id: String,
    ): List<String> {
        val m = history.messages[id] ?: return emptyList()
        val parent = m.parentId
        if (parent == null) {
            return history.messages.values
                .filter { it.parentId == null }
                .sortedBy { it.timestamp ?: 0 }
                .map { it.id }
        }
        return history.messages[parent]?.childrenIds ?: listOf(id)
    }

    /** The deepest descendant of [id], following the last child each time (the branch you get by switching to [id]). */
    fun latestLeaf(
        history: ChatHistory,
        id: String,
    ): String {
        var cur = id
        val seen = HashSet<String>()
        while (seen.add(cur)) {
            val next = history.messages[cur]?.childrenIds?.lastOrNull() ?: return cur
            if (next !in history.messages) return cur
            cur = next
        }
        return cur
    }

    /** Add [message] under its `parentId` (linking the parent's `childrenIds`) and make it current. */
    fun append(
        history: ChatHistory,
        message: ChatMessage,
    ): ChatHistory {
        val messages = history.messages.toMutableMap()
        val parent = message.parentId?.let { messages[it] }
        if (parent != null && message.id !in parent.childrenIds) {
            messages[parent.id] = parent.copy(childrenIds = parent.childrenIds + message.id)
        }
        messages[message.id] = message
        return ChatHistory(messages, message.id)
    }

    /** Replace a message (by id) with [transform]; unknown ids leave the history unchanged. */
    fun update(
        history: ChatHistory,
        id: String,
        transform: (ChatMessage) -> ChatMessage,
    ): ChatHistory {
        val m = history.messages[id] ?: return history
        return history.copy(messages = history.messages + (id to transform(m)))
    }

    /** The `[{role, content}]` list of a branch, for temporary chats (the server rebuilds saved chats itself). */
    fun toPromptMessages(branch: List<ChatMessage>): List<Pair<String, String>> =
        branch.filter { it.content.isNotEmpty() || it.isUser }.map { it.role to it.content }
}

/** A random id for new messages (UUID v4, like the server's). Works on plain-http origins too. */
fun newId(): String {
    val bytes: dynamic = js("crypto.getRandomValues(new Uint8Array(16))")
    bytes[6] = (bytes[6].unsafeCast<Int>() and 0x0f) or 0x40
    bytes[8] = (bytes[8].unsafeCast<Int>() and 0x3f) or 0x80
    val hex = (0 until 16).joinToString("") { i -> bytes[i].unsafeCast<Int>().toString(16).padStart(2, '0') }
    return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
}

/** Epoch seconds now. */
fun nowSeconds(): Long = (kotlin.js.Date.now() / 1000).toLong()
