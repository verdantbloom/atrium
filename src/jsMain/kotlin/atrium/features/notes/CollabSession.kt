package atrium.features.notes

import atrium.core.js.YDoc
import atrium.core.js.YText
import atrium.core.js.YjsModule
import atrium.core.js.browser
import atrium.core.js.clearTimeout
import atrium.core.js.newDoc
import atrium.core.js.setTimeout
import atrium.core.realtime.NoteChangedData
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvent
import atrium.core.realtime.RealtimeEvents
import atrium.core.realtime.RealtimeStatus
import atrium.core.realtime.YjsAwarenessData
import atrium.core.realtime.YjsErrorData
import atrium.core.realtime.YjsSavedData
import atrium.core.realtime.YjsSyncData
import atrium.core.server.ApiProblem
import atrium.core.server.Me
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.await
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.js.Promise

/** What the editor shows about the live session. */
data class CollabState(
    val canWrite: Boolean,
    /** The handshake finished on the current connection (step 2 arrived). */
    val joined: Boolean = false,
    val save: SaveState = SaveState.Connecting,
    val peers: List<NotePeer> = emptyList(),
    /** "<name> left", shown for a few seconds. */
    val left: String? = null,
    val gone: GoneReason? = null,
    /** Why the last change was refused (`update_too_large`, `document_too_large`), if it was. */
    val failure: String? = null,
)

/**
 * The live editing session of one note (features/notes.md, "Realtime protocol for notes"): a Yjs document whose
 * `Y.Text` `content` is shared with everyone who has the note open, synced over the `note:<id>` topic of the realtime
 * socket, plus awareness (who is here, their cursors).
 *
 * - Joining: the server sends its state vector (`step1`); we answer with what it lacks (`step2`, our offline edits)
 *   and our own state vector, and it sends what we lack (`step2`). Then we are "Saved" / "Live (read-only)".
 *   The server seeds new notes; the client never inserts saved text into the document (rule 6).
 * - Local edits are batched (every [BATCH_MS]) into one `update` with a `ref`; "Saving…" until the server answers
 *   `yjs.saved` for every ref. Refused updates stay in the document and go again on the next resync.
 * - Offline the document stays here ("Offline: changes are kept here"); after a reconnect the handshake runs again
 *   and delivers them. While the socket can't be used but the server can, changes go over HTTP
 *   (`POST`/`GET /notes/{id}/yjs`).
 * - `note.deleted` and `note.access_revoked` end the session ("Gone"); `note.changed` goes to [onChanged].
 */
class CollabSession(
    val noteId: String,
    canWrite: Boolean,
    private val me: Me,
    private val y: YjsModule,
    private val awarenessModule: dynamic,
    /** `note.changed` (title, access or an outside edit changed). */
    private val onChanged: (NoteChangedData) -> Unit,
    /** The server refused a change as read-only: the page refetches the note to learn the new access. */
    private val onAccessCheck: () -> Unit,
) {
    val topic = NotesLogic.topic(noteId)
    val state = Store(CollabState(canWrite = canWrite))

    val doc: YDoc = y.newDoc()
    val text: YText = doc.getText(TEXT_NAME)
    val awareness: dynamic = newAwareness(doc)

    private var canWrite = canWrite
    private var joined = false
    private var stopped = false
    private var discarded = false
    private var httpSynced = false

    /** Local updates not sent yet (batched, or waiting for the connection). */
    private val outbox = mutableListOf<dynamic>()

    /** Sent updates by ref, until `yjs.saved`. */
    private val unconfirmed = LinkedHashMap<String, dynamic>()
    private var refs = 0

    /** The server's state vector as last told (handshake or HTTP): what to diff against for the server. */
    private var serverVector: dynamic = null
    private var flushTimer: Int? = null
    private var awarenessTimer: Int? = null
    private var leftTimer: Int? = null
    private var fallback: Job? = null
    private var resyncJob: Job? = null
    private val offs = mutableListOf<() -> Unit>()
    private val docHandler: (dynamic, dynamic) -> Unit = { update, origin -> onDocUpdate(update, origin) }
    private val onlineHandler: (dynamic) -> Unit = {
        // Frames may have been lost while the browser was offline even if the socket survived: resync both ways.
        if (joined && Realtime.connected) resync(0) else startFallback()
        refresh()
    }
    private val offlineHandler: (dynamic) -> Unit = { refresh() }

    fun start() {
        doc.on("update", docHandler)
        awareness.setLocalStateField("user", localUser())
        awareness.on("change", { changes: dynamic, origin: dynamic -> onAwarenessChange(changes, origin) })
        awareness.on("update", { _: dynamic, origin: dynamic -> if (origin == LOCAL) scheduleAwareness() })
        offs += Realtime.subscribe(topic) { e -> if (!stopped) onEvent(e) }
        offs +=
            Realtime.onTopicEnded { ended ->
                if (ended.topic != topic || stopped) return@onTopicEnded
                when (ended.reason) {
                    "deleted" -> {
                        end(GoneReason.Deleted)
                    }

                    "not_found", "forbidden", "access_revoked", "feature_disabled" -> {
                        end(GoneReason.Revoked)
                    }

                    else -> {}
                }
            }
        offs += Realtime.subscribe { st -> if (!stopped) onStatus(st.status) }
        browser.addEventListener("online", onlineHandler)
        browser.addEventListener("offline", offlineHandler)
        if (!Realtime.connected) onStatus(Realtime.value.status)
        refresh()
    }

    fun stop() {
        if (stopped) return
        stopped = true
        flushTimer?.let { clearTimeout(it) }
        awarenessTimer?.let { clearTimeout(it) }
        leftTimer?.let { clearTimeout(it) }
        fallback?.cancel()
        resyncJob?.cancel()
        browser.removeEventListener("online", onlineHandler)
        browser.removeEventListener("offline", offlineHandler)
        if (canWrite && joined && Realtime.connected && !browserOffline()) sendOutbox()
        // What the server may not have yet is kept and sent over HTTP (safe to repeat if it arrives meanwhile).
        if (canWrite && !discarded && state.value.gone == null && (outbox.isNotEmpty() || unconfirmed.isNotEmpty())) {
            val missing = if (serverVector != null) y.encodeStateAsUpdate(doc, serverVector) else y.encodeStateAsUpdate(doc)
            if (!NotesLogic.isEmptyUpdate(bytesOf(missing))) NotesOutbox.keep(noteId, missing, y)
        }
        if (joined && Realtime.connected) {
            awarenessModule.removeAwarenessStates(awareness, arrayOf(doc.clientID), LOCAL)
            publishAwareness()
        }
        for (off in offs) off()
        offs.clear()
        doc.off("update", docHandler)
        undo?.destroy()
        awareness.destroy()
        doc.destroy()
    }

    /** Don't keep anything on [stop] (the note is being deleted). */
    fun discard() {
        discarded = true
    }

    /** The account's access changed (refetched note): readers stop sending, writers start. */
    fun setCanWrite(value: Boolean) {
        if (value == canWrite) return
        canWrite = value
        if (!value) {
            outbox.clear()
            unconfirmed.clear()
        }
        state.update { it.copy(canWrite = value) }
        refresh()
    }

    private var undo: dynamic = null

    /** The undo manager (only your own edits are undone; the server has no undo). */
    fun undoManager(): dynamic {
        if (undo == null) {
            val ctor = y.asDynamic().UndoManager
            val t = text
            undo = js("new ctor(t)")
        }
        return undo
    }

    /** Remote cursors and the presence list read the local user from here (`user.id` must be ours: the server checks). */
    fun localUser(): dynamic {
        val color = NotesLogic.colorFor(me.id)
        val u = js("({})")
        u.id = me.id
        u.name = me.name.ifBlank { me.email }
        u.color = color
        u.colorLight = color + "33"
        return u
    }

    /** Replace `[from, to)` of the text with [insert] as one local change (undoable, sent like typing). */
    fun replaceRange(
        from: Int,
        to: Int,
        insert: String,
    ) {
        doc.asDynamic().transact({
            if (to > from) text.delete(from, to - from)
            if (insert.isNotEmpty()) text.insert(from, insert)
        })
    }

    /**
     * The editor's selection when it last lost focus, as positions that follow edits (null: nothing selected). AI help
     * reads it: clicking outside the editor collapses the editor's own selection right after.
     */
    var lastSelection: Pair<dynamic, dynamic>? = null
        private set

    fun rememberSelection(
        from: Int,
        to: Int,
    ) {
        lastSelection = if (to > from) Pair(anchor(from), anchor(to)) else null
    }

    /** A position that follows concurrent edits (for an AI suggestion applied later). */
    fun anchor(index: Int): dynamic = y.asDynamic().createRelativePositionFromTypeIndex(text, index)

    /** Where an [anchor] is now, or null if its text was deleted. */
    fun indexOf(anchor: dynamic): Int? {
        val abs = y.asDynamic().createAbsolutePositionFromRelativePosition(anchor, doc) ?: return null
        return abs.index.unsafeCast<Int>()
    }

    // ---- the socket --------------------------------------------------------------------------------------------

    private fun onStatus(status: RealtimeStatus) {
        if (status == RealtimeStatus.Connected) {
            // The handshake starts with the server's step 1 once the subscription is sent again.
            fallback?.cancel()
            fallback = null
            return
        }
        if (joined) {
            joined = false
            dropRemoteAwareness()
        }
        httpSynced = false
        if (status == RealtimeStatus.Offline) startFallback()
        refresh()
    }

    private fun onEvent(e: RealtimeEvent) {
        when (e.event) {
            RealtimeEvents.YjsSync.name -> {
                onSync(e.decode(YjsSyncData.serializer()))
            }

            RealtimeEvents.YjsSaved.name -> {
                onSaved(e.decode(YjsSavedData.serializer()))
            }

            RealtimeEvents.YjsError.name -> {
                onError(e.decode(YjsErrorData.serializer()))
            }

            RealtimeEvents.YjsAwareness.name -> {
                applyRemoteAwareness(e.decode(YjsAwarenessData.serializer()).payload)
            }

            RealtimeEvents.NoteChanged.name -> {
                onChanged(e.decode(NoteChangedData.serializer()))
            }

            RealtimeEvents.NoteDeleted.name -> {
                end(GoneReason.Deleted)
            }

            RealtimeEvents.NoteAccessRevoked.name -> {
                end(GoneReason.Revoked)
            }

            else -> {}
        }
    }

    private fun onSync(d: YjsSyncData) {
        val payload =
            try {
                uint8Of(NotesLogic.fromBase64(d.payload))
            } catch (_: Throwable) {
                return
            }
        when (d.kind) {
            "step1" -> {
                // Handshake step 2 (or a resync): the server tells what it has. Answer with what it lacks, then ask.
                serverVector = payload
                unconfirmed.clear()
                outbox.clear()
                if (canWrite) {
                    val missing = y.encodeStateAsUpdate(doc, payload)
                    if (!NotesLogic.isEmptyUpdate(bytesOf(missing))) send("step2", missing, track = true)
                }
                send("step1", y.encodeStateVector(doc), track = false)
            }

            "step2" -> {
                apply(payload)
                if (!joined) {
                    joined = true
                    httpSynced = false
                    fallback?.cancel()
                    fallback = null
                    publishAwareness()
                }
                refresh()
            }

            "update" -> {
                apply(payload)
            }
        }
    }

    private fun apply(update: dynamic) {
        try {
            y.applyUpdate(doc, update, REMOTE)
        } catch (_: Throwable) {
            // An update we can't read: ask for everything we lack instead.
            resync(0)
        }
    }

    private fun onSaved(d: YjsSavedData) {
        d.ref?.let { unconfirmed.remove(it) }
        if (state.value.failure != null && unconfirmed.isEmpty()) state.update { it.copy(failure = null) }
        refresh()
    }

    private fun onError(d: YjsErrorData) {
        when (d.code) {
            "read_only" -> {
                unconfirmed.clear()
                outbox.clear()
                onAccessCheck()
            }

            "update_too_large", "document_too_large" -> {
                d.ref?.let { unconfirmed.remove(it) }
                state.update { it.copy(failure = d.code) }
            }

            "invalid_awareness" -> {}

            "rate_limited" -> {
                resync(RATE_LIMIT_WAIT_MS)
            }

            else -> {
                resync(0)
            }
        }
        refresh()
    }

    /** Send again what the server hasn't confirmed (after [waitMs]) and ask for what we lack. */
    private fun resync(waitMs: Long) {
        resyncJob?.cancel()
        resyncJob =
            AppScope.launch {
                if (waitMs > 0) delay(waitMs)
                if (stopped || !joined || browserOffline()) return@launch
                val pending = unconfirmed.values.toList() + outbox
                unconfirmed.clear()
                outbox.clear()
                if (canWrite && pending.isNotEmpty()) send("update", merge(pending), track = true)
                send("step1", y.encodeStateVector(doc), track = false)
                refresh()
            }
    }

    private fun send(
        kind: String,
        update: dynamic,
        track: Boolean,
    ) {
        val ref = if (track) NotesLogic.ref(++refs) else null
        if (ref != null) unconfirmed[ref] = update
        Realtime.publish(
            topic,
            RealtimeEvents.YjsSync.name,
            buildJsonObject {
                put("noteId", noteId)
                put("kind", kind)
                put("payload", NotesLogic.toBase64(bytesOf(update)))
                if (ref != null) put("ref", ref)
            },
        )
    }

    // ---- local changes -----------------------------------------------------------------------------------------

    private fun onDocUpdate(
        update: dynamic,
        origin: dynamic,
    ) {
        if (origin == REMOTE || stopped || !canWrite) return
        outbox.add(update)
        if (flushTimer == null) {
            flushTimer =
                setTimeout({
                    flushTimer = null
                    if (!stopped && joined && Realtime.connected && !browserOffline()) sendOutbox()
                    refresh()
                }, BATCH_MS)
        }
        refresh()
    }

    private fun sendOutbox() {
        if (outbox.isEmpty()) return
        val merged = merge(outbox.toList())
        outbox.clear()
        send("update", merged, track = true)
    }

    private fun merge(updates: List<dynamic>): dynamic =
        if (updates.size ==
            1
        ) {
            updates[0]
        } else {
            y.asDynamic().mergeUpdates(updates.toTypedArray())
        }

    private fun refresh() {
        if (stopped) return
        val st = state.value
        val next =
            NotesLogic.saveState(
                gone = st.gone != null,
                canWrite = canWrite,
                joined = joined,
                httpSynced = httpSynced,
                socketDown = Realtime.value.status == RealtimeStatus.Offline,
                unsaved = outbox.isNotEmpty() || unconfirmed.isNotEmpty(),
                failed = st.failure != null,
                browserOffline = browserOffline(),
            )
        if (next != st.save || joined != st.joined) state.update { it.copy(save = next, joined = joined) }
    }

    private fun browserOffline(): Boolean = browser.navigator.onLine == false

    private fun end(reason: GoneReason) {
        if (state.value.gone != null) return
        joined = false
        outbox.clear()
        unconfirmed.clear()
        fallback?.cancel()
        dropRemoteAwareness()
        state.update { it.copy(gone = reason, peers = emptyList()) }
        refresh()
    }

    // ---- HTTP fallback -----------------------------------------------------------------------------------------

    /**
     * The socket can't be used but the server may be reachable (a proxy without WebSocket upgrades): send pending
     * changes with `POST /notes/{id}/yjs` and fetch missing ones with `GET …/yjs?stateVector=…`, every few seconds
     * until the socket is back. Skipped while the browser knows it is offline.
     */
    private fun startFallback() {
        if (fallback?.isActive == true || stopped || state.value.gone != null) return
        fallback =
            AppScope.launch {
                while (!stopped && !joined && state.value.gone == null) {
                    if (Realtime.value.status == RealtimeStatus.Offline && browser.navigator.onLine != false) httpSync()
                    delay(FALLBACK_EVERY_MS)
                }
            }
    }

    private suspend fun httpSync() {
        try {
            if (canWrite && (outbox.isNotEmpty() || unconfirmed.isNotEmpty())) {
                val missing = if (serverVector != null) y.encodeStateAsUpdate(doc, serverVector) else y.encodeStateAsUpdate(doc)
                val sent = outbox.size
                val result = Server.notes.applyNoteYjsUpdate(noteId, blobOf(missing))
                if (stopped || joined) return
                repeat(sent) { outbox.removeAt(0) }
                unconfirmed.clear()
                serverVector = uint8Of(NotesLogic.fromBase64(result.stateVector))
            }
            val ours = NotesLogic.toBase64Url(bytesOf(y.encodeStateVector(doc)))
            val answer = Server.notes.getNoteYjsState(noteId, stateVector = ours)
            val blob: dynamic = answer.blob()
            val buffer = blob.arrayBuffer().unsafeCast<Promise<dynamic>>().await()
            if (stopped || joined) return
            val bytes = js("new Uint8Array(buffer)")
            if (bytes.length.unsafeCast<Int>() > 0) apply(bytes)
            answer.header("Atrium-Yjs-State-Vector")?.let { sv -> serverVector = uint8Of(NotesLogic.fromBase64(sv)) }
            httpSynced = true
        } catch (e: ApiProblem) {
            httpSynced = false
            if (e.status == 404) end(GoneReason.Revoked)
            if (e.status == 403 && !notesOff(e)) onAccessCheck()
        }
        refresh()
    }

    // ---- awareness ---------------------------------------------------------------------------------------------

    private fun scheduleAwareness() {
        if (awarenessTimer != null) return
        awarenessTimer =
            setTimeout({
                awarenessTimer = null
                if (!stopped) publishAwareness()
            }, AWARENESS_MS)
    }

    private fun publishAwareness() {
        if (!joined || !Realtime.connected) return
        val update = awarenessModule.encodeAwarenessUpdate(awareness, arrayOf(doc.clientID))
        Realtime.publish(
            topic,
            RealtimeEvents.YjsAwareness.name,
            buildJsonObject {
                put("noteId", noteId)
                put("payload", NotesLogic.toBase64(bytesOf(update)))
            },
        )
    }

    private fun applyRemoteAwareness(payload: String) {
        try {
            awarenessModule.applyAwarenessUpdate(awareness, uint8Of(NotesLogic.fromBase64(payload)), REMOTE)
        } catch (_: Throwable) {
        }
    }

    /** Offline: other people's cursors are stale (the server sends the current ones when we join again). */
    private fun dropRemoteAwareness() {
        val own = doc.clientID
        val others = mutableListOf<Double>()
        awareness.getStates().forEach { _: dynamic, key: dynamic ->
            val id = key.unsafeCast<Double>()
            if (id != own) others += id
        }
        if (others.isNotEmpty()) awarenessModule.removeAwarenessStates(awareness, others.toTypedArray(), OFFLINE)
    }

    private fun onAwarenessChange(
        @Suppress("UNUSED_PARAMETER") changes: dynamic,
        origin: dynamic,
    ) {
        if (stopped) return
        val before = state.value.peers
        val states = mutableListOf<NotePeer>()
        awareness.getStates().forEach { value: dynamic, key: dynamic ->
            val user = value?.user
            if (user != null) {
                states +=
                    NotePeer(
                        key.unsafeCast<Double>(),
                        (user.id as? String) ?: "",
                        (user.name as? String) ?: "Someone",
                        (user.color as? String) ?: NotesLogic.cursorColors[0],
                    )
            }
        }
        val peers = NotesLogic.peersOf(states, doc.clientID)
        val gone = if (origin == REMOTE) NotesLogic.leftNames(before, peers) else emptyList()
        if (peers != before || gone.isNotEmpty()) {
            state.update { it.copy(peers = peers, left = if (gone.isNotEmpty()) "${gone.joinToString(", ")} left" else it.left) }
        }
        if (gone.isNotEmpty()) {
            leftTimer?.let { clearTimeout(it) }
            leftTimer = setTimeout({ if (!stopped) state.update { it.copy(left = null) } }, LEFT_NOTICE_MS)
        }
    }

    private fun newAwareness(d: YDoc): dynamic {
        val ctor = awarenessModule.Awareness
        return js("new ctor(d)")
    }

    companion object {
        /** The document's one root type (rule 5). */
        const val TEXT_NAME = "content"

        /** Transaction and awareness origins: from the server (never sent back), ours, and dropped while offline. */
        const val REMOTE = "atrium-remote"
        const val LOCAL = "local"
        const val OFFLINE = "atrium-offline"

        /** Keystrokes are sent together every this many ms (the server takes at most 60 sync frames a second). */
        const val BATCH_MS = 80

        /** Cursor moves at most every this many ms (the server drops awareness frames over 20 a second). */
        const val AWARENESS_MS = 120
        const val RATE_LIMIT_WAIT_MS = 2000L
        const val FALLBACK_EVERY_MS = 4000L
        const val LEFT_NOTICE_MS = 5000
    }
}
