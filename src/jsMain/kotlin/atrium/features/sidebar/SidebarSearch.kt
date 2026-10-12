package atrium.features.sidebar

import atrium.core.api.ApiError
import atrium.core.api.ChatListItem
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class SearchState(
    val query: String = "",
    /** Null while the first page is loading. */
    val results: List<ChatListItem>? = null,
    val page: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
)

/** The sidebar's search box: server search over titles and messages, debounced, paged. */
object SidebarSearch : Store<SearchState>(SearchState()) {
    private const val DEBOUNCE_MS = 250L
    private var job: Job? = null

    fun setQuery(query: String) {
        job?.cancel()
        val q = query.trim()
        if (q.isEmpty()) {
            set(SearchState(query = query))
            return
        }
        update { it.copy(query = query, loading = true, error = null) }
        job =
            AppScope.launch {
                delay(DEBOUNCE_MS)
                try {
                    val rows = SidebarApi.search(q, 1)
                    update { it.copy(results = rows, page = 1, hasMore = rows.size >= PAGE_SIZE, loading = false) }
                } catch (e: ApiError) {
                    update { it.copy(loading = false, error = friendlyError(e)) }
                }
            }
    }

    fun loadMore() {
        val s = value
        val q = s.query.trim()
        if (q.isEmpty() || !s.hasMore || s.loading) return
        update { it.copy(loading = true) }
        job =
            AppScope.launch {
                try {
                    val rows = SidebarApi.search(q, s.page + 1)
                    update {
                        it.copy(
                            results = SidebarLogic.merge(it.results.orEmpty(), rows),
                            page = s.page + 1,
                            hasMore = rows.size >= PAGE_SIZE,
                            loading = false,
                        )
                    }
                } catch (e: ApiError) {
                    update { it.copy(loading = false, hasMore = false, error = friendlyError(e)) }
                }
            }
    }

    fun clear() {
        job?.cancel()
        set(SearchState())
    }
}
