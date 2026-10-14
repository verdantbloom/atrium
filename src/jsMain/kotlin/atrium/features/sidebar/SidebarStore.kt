package atrium.features.sidebar

import atrium.app.Seams
import atrium.core.conversation.ConversationSignals
import atrium.core.nav.Nav
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.ChatSummary
import atrium.core.server.ChatUpdate
import atrium.core.server.Project
import atrium.core.server.ProjectCreate
import atrium.core.server.ProjectUpdate
import atrium.core.server.Server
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

/** One cursor-paged list of chats (a section, or a project's chats). */
data class ChatList(
    val items: List<ChatSummary> = emptyList(),
    val cursor: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
) {
    val hasMore: Boolean get() = cursor != null
}

data class SidebarState(
    /** The first load finished (successfully or with [error]). */
    val loaded: Boolean = false,
    val error: String? = null,
    /** Pinned, not archived (project chats included). */
    val pinned: ChatList = ChatList(),
    /** Neither pinned nor in a project. */
    val chats: ChatList = ChatList(),
    /** Projects are on for this server and user. */
    val projectsEnabled: Boolean = false,
    val projects: List<Project> = emptyList(),
    /** Chats of the open projects, by project id. */
    val projectChats: Map<String, ChatList> = emptyMap(),
    val archivedCount: Int = 0,
    val sort: ChatSort = ChatSort.Updated,
    /** Chats with a reply being written right now (`active`, `run.started` / `run.finished`). */
    val active: Set<String> = emptySet(),
) {
    /** Every loaded summary of [id]. */
    fun find(id: String): ChatSummary? =
        pinned.items.firstOrNull { it.id == id }
            ?: chats.items.firstOrNull { it.id == id }
            ?: projectChats.values.firstNotNullOfOrNull { l -> l.items.firstOrNull { it.id == id } }
}

/**
 * What the sidebar lists, kept in step with the server: `chat.*`, `chats.bulk_changed`, `project.changed` and run
 * events on the user topic, reconnects and [ConversationSignals] reload or patch it.
 */
object SidebarStore : Store<SidebarState>(SidebarState(sort = ChatSort.parse(localStorage.getItem(SORT_KEY)))) {
    /** At most this many rows are read again on a reload of a list the user scrolled far into. */
    private const val MAX_RELOAD_ROWS = 600
    private val mutex = Mutex()
    private var job: Job? = null
    private var again = false
    private var subscriptions: List<() -> Unit> = emptyList()

    /** Open/closed changes not yet confirmed by the server (a reload must not undo them). */
    private val pendingExpanded = mutableMapOf<String, Boolean>()

    /** Counts local (optimistic) edits: a reload that overlapped one is stale and runs again instead of applying. */
    private var edits = 0

    /** Chats asked to be marked read and not answered yet. */
    private val marking = mutableSetOf<String>()

    private fun edit(transform: (SidebarState) -> SidebarState) {
        edits++
        update(transform)
    }

    /** After sign-in: subscribe to changes and load. */
    fun start() {
        stop()
        subscriptions =
            listOf(
                ConversationSignals.subscribe { reload() },
                Realtime.on(RealtimeEvents.ChatCreated) { data, _ -> created(data.chat) },
                Realtime.on(RealtimeEvents.ChatUpdated) { data, _ -> updated(data.chatId, data.changes, data.updatedAt) },
                Realtime.on(RealtimeEvents.ChatDeleted) { data, _ -> removed(data.chatId) },
                Realtime.on(RealtimeEvents.ChatsBulkChanged) { _, _ -> reload() },
                Realtime.on(RealtimeEvents.ProjectChanged) { data, _ ->
                    if (data.change == "deleted") {
                        val gone = data.deletedProjectIds.toSet() + data.projectId
                        update { s -> s.copy(projects = s.projects.filterNot { it.id in gone }, projectChats = s.projectChats - gone) }
                    }
                    reload()
                },
                Realtime.on(RealtimeEvents.RunStarted) { data, _ ->
                    data.chatId?.let { id -> update { it.copy(active = it.active + id) } }
                },
                Realtime.on(RealtimeEvents.RunFinished) { data, _ ->
                    data.chatId?.let { id -> update { it.copy(active = it.active - id) } }
                },
                Realtime.onReconnect { reload() },
                Nav.subscribe { markOpenChatRead() },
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
        marking.clear()
        set(SidebarState(sort = value.sort))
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
        val projectsOn = SidebarApi.projectsAllowed()
        try {
            val pinned = readList(value.pinned) { c -> SidebarApi.page(c, sort, pinned = true) }
            val chats = readList(value.chats) { c -> SidebarApi.page(c, sort, pinned = false, projectId = chatsProjectFilter(projectsOn)) }
            val fetched = if (projectsOn) Server.projects.listProjects().items else emptyList()
            val open = fetched.filter { pendingExpanded[it.id] ?: it.expanded }
            val projectChats = mutableMapOf<String, ChatList>()
            for (p in open) projectChats[p.id] = fetchProject(p.id, sort, value.projectChats[p.id])
            val stats = Server.chats.getChatStats()
            if (edits != editsAtStart || sort != value.sort) {
                again = true
                return
            }
            val projects = fetched.map { p -> pendingExpanded[p.id]?.let { p.copy(expanded = it) } ?: p }
            val all = pinned.items + chats.items + projectChats.values.flatMap { it.items }
            update {
                it.copy(
                    loaded = true,
                    error = null,
                    pinned = pinned,
                    chats = chats,
                    projectsEnabled = projectsOn,
                    projects = projects,
                    projectChats = projectChats,
                    archivedCount = stats.archived,
                    active = all.filter { c -> c.active }.mapTo(HashSet()) { c -> c.id },
                )
            }
            markOpenChatRead()
        } catch (e: ApiProblem) {
            update { it.copy(loaded = true, error = friendly(e)) }
        }
    }

    /** The rows of a list again, as many as were loaded (at least one page). */
    private suspend fun readList(
        before: ChatList,
        fetch: suspend (String?) -> atrium.core.server.ChatPage,
    ): ChatList {
        val (rows, cursor) = SidebarApi.firstRows(before.items.size.coerceIn(1, MAX_RELOAD_ROWS)) { fetch(it) }
        return ChatList(rows, cursor)
    }

    private suspend fun fetchProject(
        id: String,
        sort: ChatSort,
        before: ChatList?,
    ): ChatList =
        try {
            readList(before ?: ChatList()) { c -> SidebarApi.page(c, sort, projectId = id) }
        } catch (e: ApiProblem) {
            ChatList(error = friendly(e))
        }

    /** Infinite scroll: the next page of the Chats section. */
    fun loadMore() =
        loadMoreIn({ it.chats }, { s, l -> s.copy(chats = l) }) { c, sort ->
            SidebarApi.page(c, sort, pinned = false, projectId = chatsProjectFilter(value.projectsEnabled))
        }

    /**
     * The Chats section holds chats outside projects; with projects off (feature or permission) there is no Projects
     * section, so it holds every unpinned chat (chats keep their project, features/projects.md Rule 1).
     */
    private fun chatsProjectFilter(projectsOn: Boolean): String? = if (projectsOn) "none" else null

    /** The next page of pinned chats. */
    fun loadMorePinned() = loadMoreIn({ it.pinned }, { s, l -> s.copy(pinned = l) }) { c, sort -> SidebarApi.page(c, sort, pinned = true) }

    /** The next page of a project's chats. */
    fun loadMoreInProject(id: String) =
        loadMoreIn(
            { it.projectChats[id] ?: ChatList() },
            { s, l -> s.copy(projectChats = s.projectChats + (id to l)) },
        ) { c, sort -> SidebarApi.page(c, sort, projectId = id) }

    private fun loadMoreIn(
        get: (SidebarState) -> ChatList,
        put: (SidebarState, ChatList) -> SidebarState,
        fetch: suspend (String?, ChatSort) -> atrium.core.server.ChatPage,
    ) {
        val cur = get(value)
        if (!value.loaded || cur.cursor == null || cur.loading) return
        update { put(it, get(it).copy(loading = true)) }
        AppScope.launch {
            mutex.withLock {
                val list = get(value)
                val cursor = list.cursor
                if (cursor == null) {
                    update { put(it, get(it).copy(loading = false)) }
                    return@withLock
                }
                try {
                    val page = fetch(cursor, value.sort)
                    update {
                        put(
                            it,
                            get(it).copy(items = SidebarLogic.merge(get(it).items, page.items), cursor = page.nextCursor, loading = false),
                        )
                    }
                } catch (e: ApiProblem) {
                    update { put(it, get(it).copy(loading = false, cursor = null, error = friendly(e))) }
                    toast(friendly(e), ToastKind.Error)
                }
            }
        }
    }

    fun setSort(sort: ChatSort) {
        if (sort == value.sort) return
        localStorage.setItem(SORT_KEY, sort.id)
        edit { it.copy(sort = sort) }
        reload()
    }

    // ---- realtime -------------------------------------------------------------------------------------------------

    private fun created(chat: ChatSummary) {
        if (chat.archived || value.find(chat.id) != null) return
        if (value.sort == ChatSort.Title) return reload()
        update { s ->
            s.copy(
                pinned = if (SidebarLogic.inPinned(chat)) s.pinned.copy(items = listOf(chat) + s.pinned.items) else s.pinned,
                chats = if (SidebarLogic.inChats(chat, s.projectsEnabled)) s.chats.copy(items = listOf(chat) + s.chats.items) else s.chats,
                projectChats =
                    s.projectChats.mapValues { (pid, l) ->
                        if (SidebarLogic.inProject(chat, pid)) l.copy(items = listOf(chat) + l.items) else l
                    },
                active = if (chat.active) s.active + chat.id else s.active,
            )
        }
        if (chat.projectId != null) reload()
    }

    private fun updated(
        id: String,
        changes: kotlinx.serialization.json.JsonObject,
        updatedAt: String?,
    ) {
        val before = value.find(id)
        if (before == null || SidebarLogic.movesRows(changes, updatedAt, before, value.sort)) reload()
        if (before !=
            null
        ) {
            everywhere(edit = false) { list ->
                list.map {
                    if (it.id ==
                        id
                    ) {
                        SidebarLogic.applyChanges(it, changes, updatedAt)
                    } else {
                        it
                    }
                }
            }
        }
        markOpenChatRead()
    }

    private fun removed(id: String) {
        everywhere(edit = false) { list -> list.filterNot { it.id == id } }
        reload()
    }

    /** Mark the open chat read when the sidebar shows it unread (Rule 4: the server writes only when it is unread). */
    private fun markOpenChatRead() {
        val path = Nav.value.path
        if (!path.startsWith("/c/")) return
        val id = path.removePrefix("/c/").substringBefore('/')
        val c = value.find(id) ?: return
        if (!c.unread || !marking.add(id)) return
        AppScope.launch {
            try {
                Server.chats.markChatRead(id)
                everywhere(edit = false) { list -> list.map { if (it.id == id) it.copy(unread = false) else it } }
            } catch (_: ApiProblem) {
                // Gone or not ours: the next event or reload shows the truth.
            } finally {
                marking.remove(id)
            }
        }
    }

    // ---- chat actions ---------------------------------------------------------------------------------------------

    private fun everywhere(
        edit: Boolean = true,
        transform: (List<ChatSummary>) -> List<ChatSummary>,
    ) {
        val apply = { s: SidebarState ->
            s.copy(
                pinned = s.pinned.copy(items = transform(s.pinned.items)),
                chats = s.chats.copy(items = transform(s.chats.items)),
                projectChats = s.projectChats.mapValues { (_, v) -> v.copy(items = transform(v.items)) },
            )
        }
        if (edit) edit(apply) else update(apply)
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
            } catch (e: ApiProblem) {
                toast(friendly(e), ToastKind.Error)
            }
            reload()
        }
    }

    fun togglePin(chat: ChatSummary) {
        val pin = !chat.pinned
        val next = chat.copy(pinned = pin)
        everywhere { list -> list.map { if (it.id == chat.id) next else it } }
        edit { s ->
            s.copy(
                pinned =
                    s.pinned.copy(
                        items =
                            if (pin) {
                                listOf(next) + s.pinned.items.filterNot { it.id == chat.id }
                            } else {
                                s.pinned.items.filterNot {
                                    it.id ==
                                        chat.id
                                }
                            },
                    ),
                chats = if (pin) s.chats.copy(items = s.chats.items.filterNot { it.id == chat.id }) else s.chats,
            )
        }
        act({ Server.chats.updateChat(chat.id, ChatUpdate(pinned = pin)) })
    }

    /** Rename; returns an error to show, or null. */
    suspend fun rename(
        chat: ChatSummary,
        title: String,
    ): String? {
        val t = title.trim()
        if (t.isEmpty() || t == chat.title) return null
        return try {
            Server.chats.updateChat(chat.id, ChatUpdate(title = t))
            everywhere { list -> list.map { if (it.id == chat.id) it.copy(title = t) else it } }
            null
        } catch (e: ApiProblem) {
            friendly(e)
        }
    }

    /** Replace a chat's tags; returns an error to show, or null. */
    suspend fun setTags(
        chat: ChatSummary,
        tags: List<String>,
    ): String? =
        try {
            val saved = Server.chats.updateChat(chat.id, ChatUpdate(tags = tags))
            everywhere { list -> list.map { if (it.id == chat.id) it.copy(tags = saved.tags) else it } }
            null
        } catch (e: ApiProblem) {
            friendly(e)
        }

    /** Rule 4: `lastReadAt: null` makes the chat unread (on every device). */
    fun markUnread(chat: ChatSummary) {
        everywhere { list -> list.map { if (it.id == chat.id) it.copy(unread = true, lastReadAt = null) else it } }
        act({ Server.chats.updateChat(chat.id, ChatUpdate(), clear = setOf("lastReadAt")) })
    }

    fun archive(chat: ChatSummary) {
        everywhere { list -> list.filterNot { it.id == chat.id } }
        edit { it.copy(archivedCount = it.archivedCount + 1) }
        act({ Server.chats.updateChat(chat.id, ChatUpdate(archived = true)) }, "Chat archived")
    }

    fun delete(chat: ChatSummary) {
        everywhere { list -> list.filterNot { it.id == chat.id } }
        leaveIfOpen(chat.id)
        act({ Server.chats.deleteChat(chat.id) }, "Chat deleted")
    }

    /** The chat is going away: if it is open, start a new chat instead (the conversation first, then the address). */
    fun leaveIfOpen(chatId: String) {
        if (Nav.value.path != "/c/$chatId") return
        Seams.conversationStore.open(null)
        Nav.go("/")
    }

    /** Put a chat in a project ([projectId] null: take it out of its project). */
    fun moveChat(
        chat: ChatSummary,
        projectId: String?,
    ) {
        if (chat.projectId == projectId) return
        // Pinned rows stay (they only change project); the row leaves Chats or its old project until the reload.
        edit { s ->
            s.copy(
                pinned = s.pinned.copy(items = s.pinned.items.map { if (it.id == chat.id) it.copy(projectId = projectId) else it }),
                chats =
                    if (projectId != null || !s.projectsEnabled) {
                        s.chats.copy(
                            items =
                                s.chats.items
                                    .map {
                                        if (it.id ==
                                            chat.id
                                        ) {
                                            it.copy(projectId = projectId)
                                        } else {
                                            it
                                        }
                                    }.filter { SidebarLogic.inChats(it, s.projectsEnabled) },
                        )
                    } else {
                        s.chats
                    },
                projectChats = s.projectChats.mapValues { (_, l) -> l.copy(items = l.items.filterNot { it.id == chat.id }) },
            )
        }
        if (projectId != null) setExpanded(projectId, true)
        act({
            if (projectId == null) {
                Server.chats.updateChat(chat.id, ChatUpdate(), clear = setOf("projectId"))
            } else {
                Server.chats.updateChat(chat.id, ChatUpdate(projectId = projectId))
            }
        })
    }

    /** Copy a chat (`cloneChat`) and open the copy. */
    fun duplicate(chat: ChatSummary) {
        act({
            val copy = Server.chats.cloneChat(chat.id)
            Nav.go("/c/${copy.id}")
        }, "Chat copied")
    }

    // ---- project actions ------------------------------------------------------------------------------------------

    /** Open or close a project (remembered by the server, so other devices follow). */
    fun toggleProject(id: String) {
        val p = value.projects.firstOrNull { it.id == id } ?: return
        setExpanded(id, !p.expanded)
    }

    fun setExpanded(
        id: String,
        expanded: Boolean,
    ) {
        val p = value.projects.firstOrNull { it.id == id } ?: return
        if (p.expanded == expanded) return
        pendingExpanded[id] = expanded
        edit { s -> s.copy(projects = s.projects.map { if (it.id == id) it.copy(expanded = expanded) else it }) }
        AppScope.launch {
            if (expanded && value.projectChats[id] == null) {
                update { s -> s.copy(projectChats = s.projectChats + (id to ChatList(loading = true))) }
                mutex.withLock {
                    val loaded = fetchProject(id, value.sort, null)
                    update { s -> s.copy(projectChats = s.projectChats + (id to loaded)) }
                }
            }
            try {
                Server.projects.updateProject(id, ProjectUpdate(expanded = expanded))
            } catch (_: ApiProblem) {
                // Only the remembered state is lost; the project still opens here.
            } finally {
                pendingExpanded.remove(id)
            }
        }
    }

    /** Create a project; returns an error to show, or null. */
    suspend fun createProject(
        name: String,
        parentId: String?,
    ): String? {
        val n = name.trim()
        if (n.isEmpty()) return "Give the project a name."
        return try {
            val p = Server.projects.createProject(ProjectCreate(name = n, parentId = parentId))
            edit { s -> s.copy(projects = s.projects + p) }
            parentId?.let { setExpanded(it, true) }
            reload()
            null
        } catch (e: ApiProblem) {
            friendly(e)
        }
    }

    /** Rename a project; returns an error to show, or null. */
    suspend fun renameProject(
        id: String,
        name: String,
    ): String? {
        val n = name.trim()
        val p = value.projects.firstOrNull { it.id == id } ?: return null
        if (n.isEmpty() || n == p.name) return null
        return try {
            val saved = Server.projects.updateProject(id, ProjectUpdate(name = n))
            projectSaved(saved)
            null
        } catch (e: ApiProblem) {
            friendly(e)
        }
    }

    /** A project changed through a dialog: show it at once. */
    fun projectSaved(p: Project) {
        edit { s -> s.copy(projects = s.projects.map { if (it.id == p.id) p.copy(expanded = it.expanded) else it }) }
        reload()
    }

    /** Move a project under [parentId] (null: top level). */
    fun moveProject(
        id: String,
        parentId: String?,
    ) {
        if (!SidebarLogic.canNest(value.projects, id, parentId)) return
        edit { s -> s.copy(projects = s.projects.map { if (it.id == id) it.copy(parentId = parentId) else it }) }
        parentId?.let { setExpanded(it, true) }
        act({
            if (parentId == null) {
                Server.projects.updateProject(id, ProjectUpdate(), clear = setOf("parentId"))
            } else {
                Server.projects.updateProject(id, ProjectUpdate(parentId = parentId))
            }
        })
    }

    /** Delete a project and its subprojects; their chats are deleted too or moved out ([deleteChats]). */
    fun deleteProject(
        id: String,
        deleteChats: Boolean,
    ) {
        val gone = SidebarLogic.subtree(value.projects, id)
        edit { s -> s.copy(projects = s.projects.filterNot { it.id in gone }, projectChats = s.projectChats - gone) }
        act({ Server.projects.deleteProject(id, deleteChats = deleteChats) }, "Project deleted")
    }
}

private const val SORT_KEY = "atrium.sidebar.sort"
