package atrium.features.memoriesvoice

import atrium.core.server.Ids
import atrium.core.session.Auth
import atrium.core.state.Store
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import web.storage.localStorage
import kotlin.js.Date

@Serializable
private data class StoredEntry(
    val id: String,
    val text: String,
    val at: Double,
    val chatId: String? = null,
    val messageId: String? = null,
)

/**
 * The texts read aloud on this device (features/audio.md rule 17: kept by the client only, per user, within the
 * user's `history.limit` and `retention`; `never` keeps nothing). Stored in localStorage under the user's id.
 */
object ReadingHistory : Store<List<HistoryEntry>>(emptyList()) {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(StoredEntry.serializer())

    private fun key(): String? = Auth.me?.id?.let { "atrium.voice.history.$it" }

    /** Read this user's history and drop what the settings no longer keep. */
    fun load() {
        val k = key() ?: return set(emptyList())
        val stored =
            try {
                localStorage.getItem(k)?.let { json.decodeFromString(serializer, it) }.orEmpty()
            } catch (_: Throwable) {
                emptyList()
            }
        val p = VoiceAccess.prefs
        save(
            History.prune(
                stored.map {
                    HistoryEntry(it.id, it.text, it.at, it.chatId, it.messageId)
                },
                p.historyLimit,
                p.historyRetention,
                Date.now(),
            ),
        )
    }

    fun add(
        text: String,
        chatId: String? = null,
        messageId: String? = null,
    ) {
        val p = VoiceAccess.prefs
        save(History.add(value, HistoryEntry(Ids.uuid7(), text, Date.now(), chatId, messageId), p.historyLimit, p.historyRetention))
    }

    fun remove(id: String) = save(value.filterNot { it.id == id })

    fun clear() = save(emptyList())

    /** Apply changed limit or retention settings. */
    fun applySettings() {
        val p = VoiceAccess.prefs
        save(History.prune(value, p.historyLimit, p.historyRetention, Date.now()))
    }

    /** Signed out: forget what is in memory (the stored list stays for this user on this device). */
    fun forget() = set(emptyList())

    private fun save(list: List<HistoryEntry>) {
        set(list)
        val k = key() ?: return
        if (list.isEmpty()) {
            localStorage.removeItem(k)
        } else {
            localStorage.setItem(
                k,
                json.encodeToString(serializer, list.map { StoredEntry(it.id, it.text, it.at, it.chatId, it.messageId) }),
            )
        }
    }
}
