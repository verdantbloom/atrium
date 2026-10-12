package atrium.features.notes

import atrium.core.api.ApiError
import atrium.core.api.SessionUser
import atrium.core.api.arr
import atrium.core.api.jsonObject
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.auth.Session
import atrium.core.js.YDoc
import atrium.core.js.YText
import atrium.core.js.YjsModule
import atrium.core.js.newDoc
import atrium.core.socket.Socket
import atrium.core.socket.SocketStatus
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlin.js.Date

/** Someone else with the note open (from their awareness state). */
data class NotePeer(
    /** Yjs client ids are unsigned 32-bit: kept as a JS number (an Int would wrap). */
    val clientId: Double,
    val userId: String,
    val name: String,
    val color: String,
)

/** What the editor shows about the live session. */
data class CollabState(
    val joined: Boolean = false,
    val save: SaveState = SaveState.Loading,
    val peers: List<NotePeer> = emptyList(),
    /** Bumped when the document is replaced (after a reconnect into a different history): the editor rebinds. */
    val generation: Int = 0,
    /** The title from the latest note event (renamed in another tab), with its `updated_at`. */
    val remoteTitle: Pair<String, Long>? = null,
    /** The latest note event's sharing (changed in another tab). */
    val remoteGrants: List<AccessGrant>? = null,
    /** Set when the note was deleted or access was lost while open. */
    val gone: Boolean = false,
)

/**
 * The live editing session of one note: a Yjs document whose text is shared with everyone who has the note open,
 * over the server's `ydoc:*` socket events (contract/socket.md), plus awareness (who is here, their cursors).
 *
 * - On join the server sends the merged document. An empty one is seeded with the note's saved text under a fixed
 *   client id ([NotesLogic.seedClientId]), so tabs that seed at the same time produce the same item, not two copies.
 * - Local edits are sent as updates with a `data` snapshot; the server saves the snapshot 0.5 s later. The save
 *   indicator turns to "Saved" once a read of the note shows that text (or the REST fallback saved it).
 * - After a reconnect the document is joined again; local edits made offline are merged (or, if the server's
 *   document has a different history, re-applied as one edit on top of it).
 * - `events:note` (renames, sharing, edits made outside the session) reaches the tab through `join-note`.
 */
class CollabSession(
    val noteId: String,
    seedMarkdown: String,
    val canWrite: Boolean,
    private val me: SessionUser,
    private val y: YjsModule,
    private val awarenessModule: dynamic,
) {
    val documentId = NotesLogic.documentId(noteId)
    val state = Store(CollabState(save = if (canWrite) SaveState.Loading else SaveState.ReadOnly))

    var doc: YDoc = y.newDoc()
        private set
    var text: YText = doc.getText(TEXT_NAME)
        private set
    var awareness: dynamic = newAwareness(doc)
        private set

    private var seedText = seedMarkdown
    private val color = NotesLogic.colorFor(me.id)
    private val unsubscribers = mutableListOf<() -> Unit>()
    private var sessions: List<String> = emptyList()
    private var lastTraffic = 0.0
    private var dirtyOffline = false
    private var everJoined = false
    private var joinedSid: String? = null
    private var verifyJob: Job? = null
    private var stopped = false
    private var discarded = false
    private val docUpdateHandler: (dynamic, dynamic) -> Unit = { update, origin -> onLocalUpdate(update, origin) }

    fun start() {
        listen("ydoc:document:state") { onState(it) }
        listen("ydoc:document:update") { onRemoteUpdate(it) }
        listen("ydoc:awareness:update") { onRemoteAwareness(it) }
        listen("ydoc:user:joined") { onUserJoined(it) }
        listen("ydoc:user:left") { onUserLeft(it) }
        listen("events:note") { onNoteEvent(it) }
        unsubscribers += Socket.subscribe { status -> onSocketStatus(status) }
        bindDoc()
        if (Socket.value == SocketStatus.Connected) join() else markOfflineIfNeeded()
    }

    fun stop() {
        if (stopped) return
        stopped = true
        verifyJob?.cancel()
        for (u in unsubscribers) u()
        unsubscribers.clear()
        if (Socket.value == SocketStatus.Connected && joinedSid != null) {
            awarenessModule.removeAwarenessStates(awareness, arrayOf(doc.clientID), "local")
            Socket.emit("ydoc:document:leave", jsonObject("document_id" to documentId, "user_id" to me.id))
        }
        // Edits that never reached the server (offline, or not yet confirmed) are saved over REST.
        val pending =
            canWrite && !discarded && (dirtyOffline || state.value.save == SaveState.Saving || state.value.save == SaveState.Offline)
        val markdown = text.toString()
        unbindDoc()
        undo?.destroy()
        awareness.destroy()
        doc.destroy()
        if (pending) {
            AppScope.launch {
                // The server saves the last snapshot 0.5 s after it arrives: only write if that didn't happen.
                delay(VERIFY_DELAY_MS)
                try {
                    val current = NotesApi.get(noteId)
                    if (NotesLogic.markdownOf(current.data) != markdown) NotesApi.save(noteId, current.title, markdown)
                } catch (_: ApiError) {
                }
            }
        }
    }

    private var undo: dynamic = null
    private var undoGeneration = -1

    /** The undo manager of the current document (only your own edits are undone). */
    fun undoManager(): dynamic {
        val generation = state.value.generation
        if (undo == null || undoGeneration != generation) {
            undo?.destroy()
            val ctor = y.asDynamic().UndoManager
            val t = text
            undo = js("new ctor(t)")
            undoGeneration = generation
        }
        return undo
    }

    /** Remote cursors and the presence list read the local user from here. */
    fun localUser(): dynamic {
        val u = js("({})")
        u.id = me.id
        u.name = me.name.ifBlank { me.email }
        u.color = color
        u.colorLight = color + "33"
        return u
    }

    // ---- socket ------------------------------------------------------------------------------------------------

    private fun listen(
        event: String,
        handler: (JsonElement) -> Unit,
    ) {
        unsubscribers += Socket.on(event) { if (!stopped) handler(it) }
    }

    private fun join() {
        val token = Session.token ?: return
        joinedSid = Socket.id
        Socket.emit("join-note", jsonObject("note_id" to noteId, "auth" to jsonObject("token" to token)))
        Socket.emit(
            "ydoc:document:join",
            jsonObject("document_id" to documentId, "user_id" to me.id, "user_name" to me.name, "user_color" to color),
        )
    }

    private fun onSocketStatus(status: SocketStatus) {
        if (stopped) return
        if (status == SocketStatus.Connected) {
            if (Socket.id != joinedSid) {
                state.update { it.copy(joined = false) }
                // Next tick: the shell's `user-join` for this connection goes out first.
                AppScope.launch { if (!stopped && Socket.value == SocketStatus.Connected && Socket.id != joinedSid) join() }
            }
        } else {
            joinedSid = null
            dropRemoteAwareness()
            state.update { it.copy(joined = false, peers = emptyList()) }
            markOfflineIfNeeded()
        }
    }

    private fun markOfflineIfNeeded() {
        if (canWrite && (dirtyOffline || state.value.save == SaveState.Saving)) {
            dirtyOffline = true
            state.update { it.copy(save = SaveState.Offline) }
        }
    }

    private fun refreshSessions() {
        if (Socket.value == SocketStatus.Connected) Socket.emit("ydoc:document:state", jsonObject("document_id" to documentId))
    }

    private fun onState(payload: JsonElement) {
        val o = payload.obj ?: return
        if (o["document_id"].str != documentId) return
        sessions = o["sessions"].arr?.mapNotNull { it.str }.orEmpty()
        val bytes = toBytes(o["state"])
        val serverEmpty = isEmptyUpdate(bytes)
        if (state.value.joined) {
            // A refresh (after someone joined or left): applying the merged state again changes nothing new.
            if (!serverEmpty) y.applyUpdate(doc, bytes, REMOTE)
            return
        }
        lastTraffic = Date.now()
        if (!everJoined) {
            everJoined = true
            if (serverEmpty) {
                seed()
            } else {
                y.applyUpdate(doc, bytes, REMOTE)
            }
        } else {
            rejoin(bytes, serverEmpty)
        }
        state.update {
            it.copy(
                joined = true,
                save =
                    when {
                        !canWrite -> SaveState.ReadOnly
                        it.save == SaveState.Offline || it.save == SaveState.Saving -> SaveState.Saving
                        else -> SaveState.Saved
                    },
            )
        }
        if (dirtyOffline) {
            dirtyOffline = false
            scheduleVerify()
        }
        broadcastAwareness()
        refreshPeers()
    }

    /** First tab on an empty document: write the saved text under the shared seed client id. */
    private fun seed() {
        if (seedText.isEmpty()) return
        val seedDoc = y.newDoc()
        seedDoc.asDynamic().clientID = NotesLogic.seedClientId(seedText)
        seedDoc.getText(TEXT_NAME).insert(0, seedText)
        val update = y.encodeStateAsUpdate(seedDoc)
        seedDoc.destroy()
        y.applyUpdate(doc, update, SEED)
        if (canWrite) sendUpdate(update, withSnapshot = false)
    }

    /** Joined again after a reconnect: merge with the server's document. */
    private fun rejoin(
        serverState: dynamic,
        serverEmpty: Boolean,
    ) {
        val local = text.toString()
        if (serverEmpty) {
            if (canWrite) {
                // The document was dropped while everyone was away: our copy (with any offline edits) becomes it again.
                if (local.isNotEmpty()) sendUpdate(y.encodeStateAsUpdate(doc), withSnapshot = true)
            } else {
                // A reader can't send its copy; the next writer seeds from the saved text. Start over from that text
                // (the same seed, so it merges with theirs instead of doubling).
                AppScope.launch {
                    val saved =
                        try {
                            NotesLogic.markdownOf(NotesApi.get(noteId).data)
                        } catch (_: ApiError) {
                            local
                        }
                    if (stopped) return@launch
                    seedText = saved
                    resetDoc()
                    seed()
                    state.update { it.copy(generation = it.generation + 1) }
                    refreshSessions()
                }
            }
            return
        }
        val serverClients = clientsOf(serverState)
        val localClients = clientsOf(y.encodeStateAsUpdate(doc))
        if (localClients.isEmpty() || serverClients.any { it in localClients }) {
            y.applyUpdate(doc, serverState, REMOTE)
            if (canWrite && dirtyOffline) sendUpdate(y.encodeStateAsUpdate(doc), withSnapshot = true)
            return
        }
        // A different history (someone seeded it anew while we were away): take theirs, re-apply our text on top.
        resetDoc()
        y.applyUpdate(doc, serverState, REMOTE)
        if (canWrite && dirtyOffline && local != text.toString()) {
            // Not joined yet (this runs inside the join reply), so send it here rather than as a normal local edit.
            applyText(local, REAPPLY)
            sendUpdate(y.encodeStateAsUpdate(doc), withSnapshot = true)
        }
        state.update { it.copy(generation = it.generation + 1) }
    }

    /** Replace the document (and its awareness) with an empty one; the editor rebinds on the generation bump. */
    private fun resetDoc() {
        unbindDoc()
        awarenessModule.removeAwarenessStates(awareness, arrayOf(doc.clientID), "local")
        awareness.destroy()
        doc.destroy()
        doc = y.newDoc()
        text = doc.getText(TEXT_NAME)
        awareness = newAwareness(doc)
        bindDoc()
    }

    private fun onRemoteUpdate(payload: JsonElement) {
        val o = payload.obj ?: return
        if (o["document_id"].str != documentId) return
        if (o["socket_id"].str != null && o["socket_id"].str == Socket.id) return
        val bytes = toBytes(o["update"])
        if (bytes.length.unsafeCast<Int>() == 0) return
        lastTraffic = Date.now()
        try {
            y.applyUpdate(doc, bytes, REMOTE)
        } catch (_: Throwable) {
            // An update we can't read: ask for the whole document instead.
            refreshSessions()
        }
        // Someone else's edit since our last snapshot: their snapshot is the one the server saves.
        if (state.value.save == SaveState.Saving) scheduleVerify()
    }

    private fun onRemoteAwareness(payload: JsonElement) {
        val o = payload.obj ?: return
        if (o["document_id"].str != documentId) return
        try {
            awarenessModule.applyAwarenessUpdate(awareness, toBytes(o["update"]), "remote")
        } catch (_: Throwable) {
        }
    }

    private fun onUserJoined(payload: JsonElement) {
        if (payload.obj?.get("document_id").str != documentId) return
        // Tell the newcomer who is here (awareness only renews every 15 s), and learn the new session list.
        broadcastAwareness()
        refreshSessions()
    }

    private fun onUserLeft(payload: JsonElement) {
        val o = payload.obj ?: return
        if (o["document_id"].str != documentId) return
        // Their cursor goes now rather than when awareness times out (their other tabs renew within 15 s).
        val userId = o["user_id"].str
        val own = doc.clientID
        val gone = mutableListOf<Double>()
        awareness.getStates().forEach { value: dynamic, key: dynamic ->
            val id = key.unsafeCast<Double>()
            if (id != own && userId != null && value?.user?.id == userId) gone += id
        }
        if (gone.isNotEmpty()) awarenessModule.removeAwarenessStates(awareness, gone.toTypedArray(), "left")
        refreshSessions()
    }

    private fun onNoteEvent(payload: JsonElement) {
        val o = payload.obj ?: return
        if (o["id"].str != noteId) return
        val event =
            try {
                atrium.core.api.ApiJson
                    .decodeFromJsonElement(Note.serializer(), o)
            } catch (_: Throwable) {
                return
            }
        state.update {
            it.copy(
                remoteTitle = event.title to event.updatedAt,
                remoteGrants = if (o.containsKey("access_grants")) event.accessGrants.orEmpty() else it.remoteGrants,
            )
        }
        val md =
            o["data"]
                .obj
                ?.get("content")
                ?.obj
                ?.get("md")
                ?.str ?: return
        val current = text.toString()
        if (NotesLogic.shouldApplyExternal(md, current, Date.now() - lastTraffic, NotesLogic.isLeader(Socket.id, sessions), canWrite)) {
            applyText(md)
        }
    }

    /** Don't save anything on [stop] (the note is being deleted). */
    fun discard() {
        discarded = true
        verifyJob?.cancel()
    }

    /** Mark the session as gone (the note was deleted or access was revoked). */
    fun markGone() = state.update { it.copy(gone = true) }

    // ---- document ----------------------------------------------------------------------------------------------

    private fun bindDoc() {
        doc.on("update", docUpdateHandler)
        awareness.setLocalStateField("user", localUser())
        awareness.on("change", { _: dynamic, _: dynamic -> refreshPeers() })
        awareness.on("update", { changes: dynamic, origin: dynamic -> onAwarenessUpdate(changes, origin) })
    }

    private fun unbindDoc() {
        doc.off("update", docUpdateHandler)
    }

    /** Replace the text with [markdown] as one local edit (the smallest change). */
    private fun applyText(
        markdown: String,
        origin: String = LOCAL_REPLACE,
    ) {
        val change = NotesLogic.diff(text.toString(), markdown) ?: return
        doc.asDynamic().transact({
            if (change.remove > 0) text.delete(change.from, change.remove)
            if (change.insert.isNotEmpty()) text.insert(change.from, change.insert)
        }, origin)
    }

    private fun onLocalUpdate(
        update: dynamic,
        origin: dynamic,
    ) {
        if (origin == REMOTE || origin == SEED || origin == REAPPLY || stopped) return
        if (!canWrite) return
        lastTraffic = Date.now()
        if (Socket.value != SocketStatus.Connected || !state.value.joined) {
            dirtyOffline = true
            state.update { it.copy(save = SaveState.Offline) }
            return
        }
        sendUpdate(update, withSnapshot = true)
        state.update { it.copy(save = SaveState.Saving) }
        scheduleVerify()
    }

    private fun sendUpdate(
        update: dynamic,
        withSnapshot: Boolean,
    ) {
        val fields =
            mutableListOf<Pair<String, Any?>>(
                "document_id" to documentId,
                "user_id" to me.id,
                "socket_id" to Socket.id,
                "update" to bytesToJson(update),
            )
        if (withSnapshot) fields += "data" to snapshot()
        Socket.emit("ydoc:document:update", jsonObject(*fields.toTypedArray()))
    }

    private fun snapshot(): JsonElement = NotesLogic.contentData(text.toString())

    /**
     * Confirm the save: the server writes the last snapshot 0.5 s after it arrives, so read the note back once edits
     * pause. After a few misses (the socket path failed silently) save over REST instead.
     */
    private fun scheduleVerify() {
        verifyJob?.cancel()
        verifyJob =
            AppScope.launch {
                var attempts = 0
                while (!stopped) {
                    delay(VERIFY_DELAY_MS)
                    if (Date.now() - lastTraffic < VERIFY_DELAY_MS - 50) continue
                    val expected = text.toString()
                    val saved =
                        try {
                            NotesLogic.markdownOf(NotesApi.get(noteId).data)
                        } catch (e: ApiError) {
                            if (e.status == 403 || e.status == 404) markGone()
                            null
                        }
                    if (stopped) return@launch
                    if (saved == expected) {
                        if (state.value.save == SaveState.Saving) state.update { it.copy(save = SaveState.Saved) }
                        return@launch
                    }
                    if (++attempts >= 3) {
                        try {
                            val current = NotesApi.get(noteId)
                            NotesApi.save(noteId, current.title, text.toString())
                            state.update { it.copy(save = SaveState.Saved) }
                        } catch (_: ApiError) {
                            state.update { it.copy(save = SaveState.Failed) }
                        }
                        return@launch
                    }
                }
            }
    }

    // ---- awareness ---------------------------------------------------------------------------------------------

    private fun onAwarenessUpdate(
        changes: dynamic,
        origin: dynamic,
    ) {
        if (origin != "local" || Socket.value != SocketStatus.Connected || !state.value.joined) return
        val changed = changes.added.concat(changes.updated).concat(changes.removed)
        val update = awarenessModule.encodeAwarenessUpdate(awareness, changed)
        Socket.emit("ydoc:awareness:update", jsonObject("document_id" to documentId, "user_id" to me.id, "update" to bytesToJson(update)))
    }

    /** Offline: other people's cursors are stale (they come back when they renew after we rejoin). */
    private fun dropRemoteAwareness() {
        val own = doc.clientID
        val others = mutableListOf<Double>()
        awareness.getStates().forEach { _: dynamic, key: dynamic ->
            if (key.unsafeCast<Double>() !=
                own
            ) {
                others += key.unsafeCast<Double>()
            }
        }
        if (others.isNotEmpty()) awarenessModule.removeAwarenessStates(awareness, others.toTypedArray(), "offline")
    }

    private fun broadcastAwareness() {
        if (Socket.value != SocketStatus.Connected) return
        val update = awarenessModule.encodeAwarenessUpdate(awareness, arrayOf(doc.clientID))
        Socket.emit("ydoc:awareness:update", jsonObject("document_id" to documentId, "user_id" to me.id, "update" to bytesToJson(update)))
    }

    private fun refreshPeers() {
        val peers = mutableListOf<NotePeer>()
        val states = awareness.getStates()
        val own = doc.clientID
        states.forEach { value: dynamic, key: dynamic ->
            val clientId = key.unsafeCast<Double>()
            val user = value?.user
            if (clientId != own && user != null) {
                peers +=
                    NotePeer(
                        clientId,
                        (user.id as? String) ?: "",
                        (user.name as? String) ?: "Someone",
                        (user.color as? String) ?: NotesLogic.cursorColors[0],
                    )
            }
        }
        val distinct = peers.distinctBy { it.userId.ifEmpty { "c${it.clientId}" } }.sortedBy { it.name.lowercase() }
        if (distinct != state.value.peers) state.update { it.copy(peers = distinct) }
    }

    private fun newAwareness(d: YDoc): dynamic {
        val ctor = awarenessModule.Awareness
        return js("new ctor(d)")
    }

    companion object {
        /** The name of the shared text in the Yjs document. */
        const val TEXT_NAME = "markdown"

        /** Transaction origins: updates applied from the server, and the initial seed (neither is sent back). */
        const val REMOTE = "atrium-remote"
        const val SEED = "atrium-seed"
        const val LOCAL_REPLACE = "atrium-replace"
        const val REAPPLY = "atrium-reapply"
        private const val VERIFY_DELAY_MS = 1500L

        fun toBytes(value: JsonElement?): dynamic {
            val list = value.arr?.map { (it as? JsonPrimitive)?.intOrNull ?: 0 }.orEmpty()
            val array = list.toTypedArray()
            return js("new Uint8Array(array)")
        }

        fun bytesToJson(bytes: dynamic): JsonArray {
            val n = bytes.length.unsafeCast<Int>()
            return JsonArray(List(n) { JsonPrimitive(bytes[it].unsafeCast<Int>()) })
        }

        /** `[0, 0]` (no structs, no deletes) is how the server sends an empty document. */
        fun isEmptyUpdate(bytes: dynamic): Boolean {
            val n = bytes.length.unsafeCast<Int>()
            if (n == 0) return true
            for (i in 0 until n) if (bytes[i].unsafeCast<Int>() != 0) return false
            return true
        }
    }

    /** The client ids that wrote into an update (its state vector's keys). */
    private fun clientsOf(update: dynamic): Set<Double> {
        val out = HashSet<Double>()
        try {
            val sv = y.asDynamic().decodeStateVector(y.asDynamic().encodeStateVectorFromUpdate(update))
            sv.forEach { _: dynamic, key: dynamic -> out += key.unsafeCast<Double>() }
        } catch (_: Throwable) {
        }
        return out
    }
}
