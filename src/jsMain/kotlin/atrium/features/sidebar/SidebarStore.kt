package atrium.features.sidebar

import atrium.app.Seams
import atrium.core.api.ApiError
import atrium.core.api.ChatListItem
import atrium.core.api.ChatsApi
import atrium.core.api.FolderForm
import atrium.core.api.FolderListItem
import atrium.core.api.FoldersApi
import atrium.core.auth.Session
import atrium.core.config.Config
import atrium.core.nav.Nav
import atrium.core.seams.ChatListSignal
import atrium.core.socket.ChatActive
import atrium.core.socket.EventTypes
import atrium.core.socket.ServerEventCall
import atrium.core.socket.Socket
import atrium.core.socket.decodeAs
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.ui.ToastKind
import atrium.core.ui.toast
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import web.storage.localStorage

/** The loaded chats of one open project. */
data class FolderChats(
    val chats: List<ChatListItem> = emptyList(),
    val pages: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = true,
    val error: String? = null,
)

data class SidebarState(
    /** The first load finished (successfully or with [error]). */
    val loaded: Boolean = false,
    val error: String? = null,
    val pinned: List<ChatListItem> = emptyList(),
    /** Chats that are neither pinned nor in a project, [pages] pages of them so far. */
    val chats: List<ChatListItem> = emptyList(),
    val pages: Int = 0,
    val hasMore: Boolean = false,
    val loadingMore: Boolean = false,
    /** Projects are switched on for this server and user. */
    val foldersEnabled: Boolean = false,
    val folders: List<FolderListItem> = emptyList(),
    /** Chats of the open projects, by project id. */
    val folderChats: Map<String, FolderChats> = emptyMap(),
    val archivedCount: Int = 0,
    val sort: ChatSort = ChatSort.Updated,
    /** Chats with a reply being written right now (`chat:active`). */
    val active: Set<String> = emptySet(),
)

/** What the sidebar lists, kept in step with the server: socket events and [ChatListSignal] reload it. */
object SidebarStore : Store<SidebarState>(SidebarState(sort = ChatSort.parse(localStorage.getItem(SORT_KEY)))) {
    private const val MAX_CLIENT_SORTED_PAGES = 50
    private val mutex = Mutex()
    private var job: Job? = null
    private var again = false
    private var subscriptions: List<() -> Unit> = emptyList()

    /** Open/closed changes not yet confirmed by the server (a reload must not undo them). */
    private val pendingExpanded = mutableMapOf<String, Boolean>()

    /** Counts local (optimistic) edits: a reload that overlapped one is stale and runs again instead of applying. */
    private var edits = 0

    private fun edit(transform: (SidebarState) -> SidebarState) {
        edits++
        update(transform)
    }

    /** After sign-in: subscribe to changes and load. */
    fun start() {
        stop()
        subscriptions =
            listOf(
                ChatListSignal.subscribe { reload() },
                Socket.onEvent { handle(it) },
            )
        reload()
    }

    /** After sign-out: forget everything (the next user must not see this one's chats). */
    fun stop() {
        subscriptions.forEach { it() }
        subscriptions = emptyList()
        job?.cancel()
        job = null
        again = false
        pendingExpanded.clear()
        set(SidebarState(sort = value.sort))
    }

    /** Whether this server and user have projects (folders) at all. */
    fun foldersAllowed(): Boolean {
        val user = Session.user ?: return false
        return Config.features?.enableFolders != false && user.can("features", "folders")
    }

    /** Reload every list (coalesced: calls during a reload trigger one more afterwards). */
    fun reload() {
        if (job?.isActive == true) {
            again = true
            return
        }
        job =
            AppScope.launch {
                do {
                    again = false
                    delay(60)
                    mutex.withLock { fetchAll() }
                } while (again)
            }
    }

    private suspend fun fetchAll() {
        val sort = value.sort
        val editsAtStart = edits
        val foldersOn = foldersAllowed()
        try {
            val pinned = SidebarApi.pinned()
            val (chats, pages, more) = fetchPages(maxOf(1, value.pages), sort) { SidebarApi.chats(it, sort) }
            val fetched = if (foldersOn) FoldersApi.list() else emptyList()
            val open = fetched.filter { pendingExpanded[it.id] ?: it.isExpanded }
            val folderChats = mutableMapOf<String, FolderChats>()
            for (f in open) folderChats[f.id] = fetchFolder(f.id, sort, value.folderChats[f.id]?.pages ?: 1)
            val archived = SidebarApi.archivedCount()
            if (edits != editsAtStart || sort != value.sort) {
                again = true
                return
            }
            val folders = fetched.map { f -> pendingExpanded[f.id]?.let { f.copy(isExpanded = it) } ?: f }
            update {
                it.copy(
                    loaded = true,
                    error = null,
                    pinned = pinned,
                    chats = chats,
                    pages = pages,
                    hasMore = more,
                    foldersEnabled = foldersOn,
                    folders = folders,
                    folderChats = folderChats,
                    archivedCount = archived,
                )
            }
        } catch (e: ApiError) {
            update { it.copy(loaded = true, error = friendlyError(e)) }
        }
    }

    private suspend fun fetchFolder(
        id: String,
        sort: ChatSort,
        pages: Int,
    ): FolderChats =
        try {
            val (list, p, more) = fetchPages(maxOf(1, pages), sort) { SidebarApi.folderChats(id, it, sort) }
            FolderChats(list, p, more, loading = false)
        } catch (e: ApiError) {
            FolderChats(loading = false, error = friendlyError(e))
        }

    /** Pages 1..[count] (every page for client-side sorts), merged and ordered; returns rows, pages read, more left. */
    private suspend fun fetchPages(
        count: Int,
        sort: ChatSort,
        page: suspend (Int) -> List<ChatListItem>,
    ): Triple<List<ChatListItem>, Int, Boolean> {
        var all = emptyList<ChatListItem>()
        var read = 0
        var more = true
        val limit = if (sort.clientSorted) MAX_CLIENT_SORTED_PAGES else count
        while (more && read < limit) {
            val rows = page(read + 1)
            read++
            all = SidebarLogic.merge(all, rows)
            more = rows.size >= PAGE_SIZE
        }
        return Triple(SidebarLogic.order(all, sort), read, more)
    }

    /** Infinite scroll: the next page of the chats list. */
    fun loadMore() {
        val s = value
        if (!s.loaded || !s.hasMore || s.loadingMore) return
        update { it.copy(loadingMore = true) }
        AppScope.launch {
            mutex.withLock {
                val sort = value.sort
                try {
                    val rows = SidebarApi.chats(value.pages + 1, sort)
                    update {
                        it.copy(
                            chats = SidebarLogic.order(SidebarLogic.merge(it.chats, rows), sort),
                            pages = it.pages + 1,
                            hasMore = rows.size >= PAGE_SIZE,
                            loadingMore = false,
                        )
                    }
                } catch (e: ApiError) {
                    update { it.copy(loadingMore = false, hasMore = false) }
                    toast(friendlyError(e), ToastKind.Error)
                }
            }
        }
    }

    /** The next page of a project's chats. */
    fun loadMoreInFolder(id: String) {
        val cur = value.folderChats[id] ?: return
        if (!cur.hasMore || cur.loading) return
        setFolderChats(id) { it.copy(loading = true) }
        AppScope.launch {
            mutex.withLock {
                val sort = value.sort
                try {
                    val rows = SidebarApi.folderChats(id, cur.pages + 1, sort)
                    setFolderChats(id) {
                        it.copy(
                            chats = SidebarLogic.order(SidebarLogic.merge(it.chats, rows), sort),
                            pages = it.pages + 1,
                            hasMore = rows.size >= PAGE_SIZE,
                            loading = false,
                        )
                    }
                } catch (e: ApiError) {
                    setFolderChats(id) { it.copy(loading = false, hasMore = false, error = friendlyError(e)) }
                }
            }
        }
    }

    private fun setFolderChats(
        id: String,
        transform: (FolderChats) -> FolderChats,
    ) = update { s -> s.copy(folderChats = s.folderChats + (id to transform(s.folderChats[id] ?: FolderChats()))) }

    fun setSort(sort: ChatSort) {
        if (sort == value.sort) return
        localStorage.setItem(SORT_KEY, sort.id)
        // Reorder what is loaded now (the reload replaces it), so the list never shows one order in the other's groups.
        edit { s ->
            s.copy(
                sort = sort,
                pages = 1,
                chats = SidebarLogic.order(s.chats, sort),
                folderChats = s.folderChats.mapValues { it.value.copy(pages = 1, chats = SidebarLogic.order(it.value.chats, sort)) },
            )
        }
        reload()
    }

    private fun handle(call: ServerEventCall) {
        when (call.type) {
            EventTypes.CHAT_ACTIVE -> {
                val id = call.chatId ?: return
                val active = call.payload.decodeAs<ChatActive>()?.active ?: return
                update { it.copy(active = if (active) it.active + id else it.active - id) }
                if (!active) reload()
            }

            EventTypes.CHAT_LIST, EventTypes.CHAT_TITLE, EventTypes.CHAT_TAGS -> {
                reload()
            }
        }
    }

    // ---- chat actions -------------------------------------------------------------------------------------------

    private fun everywhere(transform: (List<ChatListItem>) -> List<ChatListItem>) =
        edit { s ->
            s.copy(
                pinned = transform(s.pinned),
                chats = transform(s.chats),
                folderChats = s.folderChats.mapValues { (_, v) -> v.copy(chats = transform(v.chats)) },
            )
        }

    /** Run [call]; on failure show why. Either way reload, so the lists match the server again. */
    private fun act(
        call: suspend () -> Unit,
        done: String? = null,
    ) {
        AppScope.launch {
            try {
                call()
                done?.let { toast(it, ToastKind.Ok) }
            } catch (e: ApiError) {
                toast(friendlyError(e), ToastKind.Error)
            }
            ChatListSignal.bump()
        }
    }

    fun togglePin(
        chat: ChatListItem,
        pinned: Boolean,
    ) {
        if (pinned) {
            edit { it.copy(pinned = SidebarLogic.without(it.pinned, chat.id).orEmpty()) }
        } else {
            everywhere { list -> list.filterNot { it.id == chat.id } }
            edit { it.copy(pinned = listOf(chat) + it.pinned) }
        }
        act({ ChatsApi.togglePin(chat.id) })
    }

    fun rename(
        chat: ChatListItem,
        title: String,
    ) {
        val t = title.trim()
        if (t.isEmpty() || t == chat.title) return
        everywhere { SidebarLogic.retitled(it, chat.id, t).orEmpty() }
        act({
            SidebarApi.rename(chat.id, t)
            // The open chat names itself in its header and the tab title: keep it in step.
            Seams.chatStore.state.update { if (it.chatId == chat.id) it.copy(title = t) else it }
        })
    }

    fun archive(chat: ChatListItem) {
        everywhere { SidebarLogic.without(it, chat.id).orEmpty() }
        edit { it.copy(archivedCount = it.archivedCount + 1) }
        act({ ChatsApi.toggleArchive(chat.id) }, "Chat archived")
    }

    fun delete(chat: ChatListItem) {
        everywhere { SidebarLogic.without(it, chat.id).orEmpty() }
        if (Nav.value.path == "/c/${chat.id}") Nav.go("/")
        act({ ChatsApi.delete(chat.id) }, "Chat deleted")
    }

    /** Put a chat in a project ([folderId] null: take it out of its project). */
    fun moveChat(
        chat: ChatListItem,
        folderId: String?,
    ) {
        everywhere { SidebarLogic.without(it, chat.id).orEmpty() }
        if (folderId != null) setExpanded(folderId, true)
        act({ ChatsApi.moveToFolder(chat.id, folderId) })
    }

    // ---- project actions ----------------------------------------------------------------------------------------

    /** Open or close a project (remembered by the server). */
    fun toggleFolder(id: String) {
        val folder = value.folders.firstOrNull { it.id == id } ?: return
        setExpanded(id, !folder.isExpanded)
    }

    fun setExpanded(
        id: String,
        expanded: Boolean,
    ) {
        val folder = value.folders.firstOrNull { it.id == id } ?: return
        if (folder.isExpanded == expanded) return
        pendingExpanded[id] = expanded
        edit { s -> s.copy(folders = s.folders.map { if (it.id == id) it.copy(isExpanded = expanded) else it }) }
        AppScope.launch {
            if (expanded && value.folderChats[id] == null) {
                setFolderChats(id) { FolderChats(loading = true) }
                mutex.withLock {
                    val loaded = fetchFolder(id, value.sort, 1)
                    setFolderChats(id) { loaded }
                }
            }
            try {
                FoldersApi.setExpanded(id, expanded)
            } catch (_: ApiError) {
                // Only the remembered state is lost; the project still opens here.
            } finally {
                pendingExpanded.remove(id)
            }
        }
    }

    /** Create a project; returns an error to show, or null. */
    suspend fun createFolder(
        name: String,
        parentId: String?,
    ): String? {
        val n = name.trim()
        if (n.isEmpty()) return "Give the project a name."
        return try {
            FoldersApi.create(FolderForm(name = n, parentId = parentId))
            parentId?.let { setExpanded(it, true) }
            reload()
            null
        } catch (e: ApiError) {
            friendlyError(e)
        }
    }

    /** Rename a project; returns an error to show, or null. */
    suspend fun renameFolder(
        id: String,
        name: String,
    ): String? {
        val n = name.trim()
        val folder = value.folders.firstOrNull { it.id == id } ?: return null
        if (n.isEmpty() || n == folder.name) return null
        return try {
            FoldersApi.rename(id, n)
            edit { s -> s.copy(folders = s.folders.map { if (it.id == id) it.copy(name = n) else it }) }
            reload()
            null
        } catch (e: ApiError) {
            friendlyError(e)
        }
    }

    /** Move a project under [parentId] (null: top level). */
    fun moveFolder(
        id: String,
        parentId: String?,
    ) {
        if (!SidebarLogic.canNest(value.folders, id, parentId)) return
        edit { s -> s.copy(folders = s.folders.map { if (it.id == id) it.copy(parentId = parentId) else it }) }
        parentId?.let { setExpanded(it, true) }
        act({ SidebarApi.moveFolder(id, parentId) })
    }

    /** Delete a project and its subprojects; their chats are deleted too or moved out ([deleteChats]). */
    fun deleteFolder(
        id: String,
        deleteChats: Boolean,
    ) {
        val gone = SidebarLogic.subtree(value.folders, id)
        edit { s -> s.copy(folders = s.folders.filterNot { it.id in gone }, folderChats = s.folderChats - gone) }
        act({ FoldersApi.delete(id, deleteContents = deleteChats) }, "Project deleted")
    }

    /** After un-archiving from the archived view. */
    fun archivedChanged() = ChatListSignal.bump()
}

private const val SORT_KEY = "atrium.sidebar.sort"
