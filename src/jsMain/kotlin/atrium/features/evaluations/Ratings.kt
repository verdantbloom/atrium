package atrium.features.evaluations

import atrium.core.realtime.RatingChangedData
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.Message
import atrium.core.server.Rating
import atrium.core.server.RatingUpsert
import atrium.core.server.Server
import atrium.core.state.Store

/**
 * What this tab knows about a reply's rating beyond the loaded message: [value] after a rating set or removed here,
 * in another tab, or by an admin (`rating.changed`); null value = removed. [rating] is the whole rating when known
 * (from `PUT`/`GET`), for its reasons, tags, comment and, for arena replies, the revealed model.
 */
data class LocalRating(
    val value: Int?,
    val rating: Rating?,
)

/** Local ratings by message id. The message's own `rating` is the truth until something changes here. */
object Ratings : Store<Map<String, LocalRating>>(emptyMap()) {
    private var offEvents: (() -> Unit)? = null

    /** The reply's current value: the local one if known, else the message's. */
    fun valueOf(
        state: Map<String, LocalRating>,
        m: Message,
    ): Int? = if (m.id in state) state[m.id]?.value else m.rating?.value

    /** The model that wrote an arena reply once revealed (from the rating set here, else the message), or null. */
    fun revealedModel(
        state: Map<String, LocalRating>,
        m: Message,
    ): Pair<String, String?>? {
        val arena = m.arena ?: return null
        state[m.id]?.rating?.takeIf { it.arena }?.let { return it.actualModel.id to it.actualModel.name }
        val actual = arena.actualModelId
        return if (arena.revealed && actual != null) actual to null else null
    }

    /** `PUT` the rating; returns the stored rating. Throws [atrium.core.server.ApiProblem]. */
    suspend fun rate(
        chatId: String,
        messageId: String,
        body: RatingUpsert,
    ): Rating {
        val r = Server.evaluations.rateMessage(chatId, messageId, body)
        update { it + (messageId to LocalRating(r.value, r)) }
        return r
    }

    /** `DELETE` the rating. An arena reply stays revealed (rule 7): the old rating keeps its model for that. */
    suspend fun remove(
        chatId: String,
        messageId: String,
    ) {
        Server.evaluations.deleteMessageRating(chatId, messageId)
        update { it + (messageId to LocalRating(null, it[messageId]?.rating)) }
    }

    /** The whole rating of a rated reply (reasons, tags, comment), fetched once and kept. */
    suspend fun full(
        chatId: String,
        messageId: String,
    ): Rating {
        value[messageId]?.rating?.takeIf { it.value == value[messageId]?.value }?.let { return it }
        val r = Server.evaluations.getMessageRating(chatId, messageId)
        update { it + (messageId to LocalRating(r.value, r)) }
        return r
    }

    /** Apply a `rating.changed` event (pure, for tests). The known rating stays when it still matches. */
    fun applyEvent(
        state: Map<String, LocalRating>,
        e: RatingChangedData,
    ): Map<String, LocalRating> {
        if (e.messageId.isEmpty()) return state
        val known = state[e.messageId]?.rating
        val keep = known?.takeIf { it.id == e.ratingId && (e.value == null || it.value == e.value) }
        // A removed arena rating still names the revealed model.
        val kept = if (e.value == null) known else keep
        return state + (e.messageId to LocalRating(e.value, kept))
    }

    fun start() {
        offEvents?.invoke()
        offEvents = Realtime.on(RealtimeEvents.RatingChanged) { data, _ -> update { applyEvent(it, data) } }
    }

    fun stop() {
        offEvents?.invoke()
        offEvents = null
        set(emptyMap())
    }
}
