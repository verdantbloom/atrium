package atrium.features.sidebar

import atrium.core.server.ApiProblem
import atrium.core.server.ChatSummary
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class SearchState(
    val query: String = "",
    /** Null while the first page is loading (or the query is too short to send). */
    val results: List<ChatSummary>? = null,
    val cursor: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
    /** Show the results most expensive first (else in the sidebar's sort). */
    val byCost: Boolean = false,
) {
    val hasMore: Boolean get() = cursor != null

    /** Text typed but not enough to search (`q` needs 2 characters). */
    val tooShort: Boolean get() = query.isNotBlank() && !SidebarLogic.searchable(query)
}

/**
 * The sidebar's search box: `GET /chats?q=` over titles and messages (with `tag:`, `project:`, `pinned:`,
 * `archived:` operators), debounced, paged by cursor, in the sidebar's sort.
 */
object SidebarSearch : Store<SearchState>(SearchState()) {
    private const val DEBOUNCE_MS = 250L
    private var job: Job? = null

    fun setQuery(query: String) {
        job?.cancel()
        val q = query.trim()
        if (!SidebarLogic.searchable(q)) {
            set(SearchState(query = query, byCost = value.byCost))
            return
        }
        update { it.copy(query = query, loading = true, error = null) }
        job =
            AppScope.launch {
                delay(DEBOUNCE_MS)
                try {
                    val page = SidebarApi.page(null, SidebarStore.value.sort, archived = SidebarLogic.archivedParam(q), q = q)
                    update { it.copy(results = page.items, cursor = page.nextCursor, loading = false) }
                } catch (e: ApiProblem) {
                    update { it.copy(results = emptyList(), cursor = null, loading = false, error = friendly(e)) }
                }
            }
    }

    fun loadMore() {
        val s = value
        val q = s.query.trim()
        val cursor = s.cursor
        if (!SidebarLogic.searchable(q) || cursor == null || s.loading) return
        update { it.copy(loading = true) }
        job =
            AppScope.launch {
                try {
                    val page = SidebarApi.page(cursor, SidebarStore.value.sort, archived = SidebarLogic.archivedParam(q), q = q)
                    update {
                        it.copy(
                            results = SidebarLogic.merge(it.results.orEmpty(), page.items),
                            cursor = page.nextCursor,
                            loading = false,
                        )
                    }
                } catch (e: ApiProblem) {
                    update { it.copy(loading = false, cursor = null, error = friendly(e)) }
                }
            }
    }

    fun clear() {
        job?.cancel()
        set(SearchState())
    }

    fun setByCost(on: Boolean) = update { it.copy(byCost = on) }
}
