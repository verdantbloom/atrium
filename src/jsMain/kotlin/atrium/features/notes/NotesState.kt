package atrium.features.notes

import atrium.core.i18n.t
import atrium.core.js.YjsModule
import atrium.core.js.browser
import atrium.core.server.ApiProblem
import atrium.core.server.NoteAttachment
import atrium.core.server.NoteUpdate
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Modal
import atrium.core.ui.TextField
import atrium.core.ui.toastError
import kotlinx.coroutines.launch
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.form
import react.useEffect
import react.useState
import web.blob.Blob

/** Bumped when notes change in this tab (created, deleted, renamed, pinned): open lists reload. */
object NotesSignal : Store<Int>(0) {
    fun bump() = update { it + 1 }
}

/**
 * A note waiting to be attached to the next chat ("Use in chat" on a note): the composer extension picks it up when
 * the chat's composer mounts.
 */
object PendingAttachment : Store<NoteAttachment?>(null) {
    fun take(): NoteAttachment? = value.also { set(null) }
}

/** Whether the signed-in account can use notes: the instance feature `notes` and the key `features.notes` (rule 1). */
fun notesAvailable(): Boolean = Auth.feature("notes") && Auth.can("features.notes")

/** A refused request that means notes are off for this account (`feature_disabled`, `permission_denied`). */
fun notesOff(problem: ApiProblem?): Boolean =
    problem != null && problem.status == 403 &&
        (problem.code == ApiProblem.FEATURE_DISABLED || problem.code == ApiProblem.PERMISSION_DENIED)

/** A Kotlin [ByteArray] over the same memory as a `Uint8Array` (both are typed arrays in Kotlin/JS). */
fun bytesOf(u8: dynamic): ByteArray = js("new Int8Array(u8.buffer, u8.byteOffset, u8.length)").unsafeCast<ByteArray>()

/** A `Uint8Array` over the same memory as [bytes] (what Yjs takes). */
fun uint8Of(bytes: ByteArray): dynamic {
    val b = bytes.asDynamic()
    return js("new Uint8Array(b.buffer, b.byteOffset, b.length)")
}

/** A binary request body. */
fun blobOf(u8: dynamic): Blob = js("new Blob([u8], { type: 'application/octet-stream' })").unsafeCast<Blob>()

/**
 * Changes that could not reach the server before their editor closed (offline, or still unconfirmed): one merged Yjs
 * update per note, sent with `POST /notes/{id}/yjs` as soon as the server is reachable again (on reconnect, when the
 * browser is back online, or when the note is opened again). Retries are safe: the server ignores what it already has.
 */
object NotesOutbox {
    private val pending = mutableMapOf<String, dynamic>()

    val size: Int get() = pending.size

    fun keep(
        noteId: String,
        update: dynamic,
        yjs: YjsModule,
    ) {
        val prev = pending[noteId]
        pending[noteId] = if (prev == null) update else yjs.asDynamic().mergeUpdates(arrayOf(prev, update))
        AppScope.launch { flush(noteId) }
    }

    /** Send what is kept for [noteId]. False if it is still kept (the server can't be reached). */
    suspend fun flush(noteId: String): Boolean {
        val update = pending[noteId] ?: return true
        if (browser.navigator.onLine == false) return false
        return try {
            Server.notes.applyNoteYjsUpdate(noteId, blobOf(update))
            if (pending[noteId] === update) pending.remove(noteId)
            true
        } catch (e: ApiProblem) {
            // Gone or no longer writable: nothing more can be done with these changes.
            if (!e.isNetwork) pending.remove(noteId)
            false
        }
    }

    fun flushAll() {
        for (id in pending.keys.toList()) AppScope.launch { flush(id) }
    }

    fun clear() = pending.clear()
}

external interface RenameDialogProps : Props {
    /** The note to rename (id and current title); null keeps the dialog closed. */
    var target: Pair<String, String>?
    var onClose: () -> Unit
    var onRenamed: (id: String, title: String) -> Unit
}

/** Rename a note from the list. An empty title is allowed (shown as "Untitled"). */
val RenameDialog =
    FC<RenameDialogProps>("NotesRenameDialog") { props ->
        val target = props.target
        val (title, setTitle) = useState("")
        val (busy, setBusy) = useState(false)
        val (error, setError) = useState<String?>(null)
        useEffect(target?.first) {
            setTitle(target?.second.orEmpty())
            setError(null)
            setBusy(false)
        }

        fun save() {
            val (id, _) = target ?: return
            setBusy(true)
            AppScope.launch {
                try {
                    val saved = Server.notes.updateNote(id, NoteUpdate(title = title.trim()))
                    props.onRenamed(saved.id, saved.title)
                    NotesSignal.bump()
                    props.onClose()
                } catch (e: ApiProblem) {
                    if (e.code == ApiProblem.VALIDATION_FAILED) setError(e.fieldError("title")?.message ?: e.text) else toastError(e)
                } finally {
                    setBusy(false)
                }
            }
        }

        Modal {
            open = target != null
            this.title = t("notes.rename-title", "Rename note")
            onClose = props.onClose
            testId = "notes-rename-dialog"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("notes.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = busy
                        testId = "notes-rename-save"
                        onClick = ::save
                        +t("notes.save", "Save")
                    }
                }
            form {
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                TextField {
                    label = t("notes.title-label", "Title")
                    value = title
                    onChange = {
                        setTitle(it)
                        setError(null)
                    }
                    placeholder = NotesLogic.UNTITLED
                    this.error = error
                    autoFocus = true
                    inputId = "notes-rename-input"
                }
            }
        }
    }
