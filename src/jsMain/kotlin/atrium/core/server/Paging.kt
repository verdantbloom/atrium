package atrium.core.server

import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A page of a cursor-paginated list (README §6): `{items, nextCursor}`; `nextCursor` is null on the last page. */
interface CursorPage<T> {
    val items: List<T>
    val nextCursor: String?
}

/** A small bounded list without a cursor: `{items}` (the spec states the bound per endpoint). */
interface ItemList<T> {
    val items: List<T>
}

object Paging {
    /**
     * Every item of a cursor list, following `nextCursor` (at most [maxPages] pages). [fetch] gets the cursor
     * (null first): `Paging.all { Server.chats.listChats(cursor = it, limit = 200) }`.
     */
    suspend fun <T> all(
        maxPages: Int = 50,
        fetch: suspend (cursor: String?) -> CursorPage<T>,
    ): List<T> {
        val out = mutableListOf<T>()
        var cursor: String? = null
        var pages = 0
        do {
            val page = fetch(cursor)
            out += page.items
            cursor = page.nextCursor
            pages++
        } while (cursor != null && pages < maxPages)
        return out
    }
}

/** What a [Pager] holds. */
data class PagerState<T>(
    val items: List<T> = emptyList(),
    /** The cursor of the next page; null when everything is loaded (or before the first load). */
    val nextCursor: String? = null,
    val loading: Boolean = false,
    /** The first page has been loaded. */
    val loaded: Boolean = false,
    val error: ApiProblem? = null,
) {
    val hasMore: Boolean get() = nextCursor != null
}

/**
 * A "load more" list over a cursor endpoint, as a [Store]: `reload()` fetches the first page, `loadMore()` the next
 * one. Items are de-duplicated with [key] (an item that moved between pages appears once).
 *
 * ```
 * val chats = Pager({ c -> Server.chats.listChats(cursor = c, limit = 50) }, key = { it.id })
 * chats.reload()
 * ```
 */
class Pager<T>(
    private val fetch: suspend (cursor: String?) -> CursorPage<T>,
    private val key: (T) -> Any = { it as Any },
) : Store<PagerState<T>>(PagerState()) {
    private var job: Job? = null

    fun reload() {
        job?.cancel()
        set(PagerState(loading = true))
        job = AppScope.launch { load(null, replace = true) }
    }

    fun loadMore() {
        val s = value
        if (s.loading || s.nextCursor == null) return
        set(s.copy(loading = true, error = null))
        job = AppScope.launch { load(s.nextCursor, replace = false) }
    }

    /** Change the loaded items locally (after an edit, or a realtime event). */
    fun edit(transform: (List<T>) -> List<T>) = update { it.copy(items = transform(it.items)) }

    private suspend fun load(
        cursor: String?,
        replace: Boolean,
    ) {
        try {
            val page = fetch(cursor)
            update { s ->
                val base = if (replace) emptyList() else s.items
                val seen = base.map(key).toMutableSet()
                s.copy(
                    items = base + page.items.filter { seen.add(key(it)) },
                    nextCursor = page.nextCursor,
                    loading = false,
                    loaded = true,
                    error = null,
                )
            }
        } catch (e: ApiProblem) {
            update { it.copy(loading = false, loaded = it.loaded || !replace, error = e) }
        }
    }
}
