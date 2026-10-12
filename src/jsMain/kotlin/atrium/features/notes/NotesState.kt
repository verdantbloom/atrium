package atrium.features.notes

import atrium.core.api.ApiError
import atrium.core.i18n.t
import atrium.core.js.browser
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

/** Bumped when notes change elsewhere (created, deleted, renamed): open lists reload. */
object NotesSignal : Store<Int>(0) {
    fun bump() = update { it + 1 }
}

/**
 * A note waiting to be attached to the next chat ("Use in chat" on a note): the composer extension picks it up
 * when the chat's composer mounts.
 */
object PendingAttachment : Store<Note?>(null) {
    fun take(): Note? = value.also { set(null) }
}

/** Save [text] as a file named [fileName] (a download). */
fun downloadText(
    fileName: String,
    text: String,
) {
    val document = browser.document
    val blob = js("new Blob([text], { type: 'text/markdown;charset=utf-8' })")
    val url = browser.URL.createObjectURL(blob)
    val a = document.createElement("a")
    a.href = url
    a.download = fileName
    a.style.display = "none"
    document.body.appendChild(a)
    a.click()
    a.remove()
    browser.setTimeout({ browser.URL.revokeObjectURL(url) }, 1000)
}

external interface RenameDialogProps : Props {
    /** The note to rename; null keeps the dialog closed. */
    var note: Note?
    var onClose: () -> Unit
    var onRenamed: (Note) -> Unit
}

/** Rename a note from the list. */
val RenameDialog =
    FC<RenameDialogProps>("NotesRenameDialog") { props ->
        val note = props.note
        val (title, setTitle) = useState("")
        val (busy, setBusy) = useState(false)
        val (error, setError) = useState<String?>(null)
        useEffect(note?.id) {
            setTitle(note?.title.orEmpty())
            setError(null)
            setBusy(false)
        }

        fun save() {
            val target = note ?: return
            val next = title.trim()
            if (next.isEmpty()) {
                setError(t("notes.title-required", "Give the note a title."))
                return
            }
            setBusy(true)
            AppScope.launch {
                try {
                    val saved = NotesApi.rename(target.id, next)
                    props.onRenamed(saved)
                    props.onClose()
                } catch (e: ApiError) {
                    toastError(e)
                } finally {
                    setBusy(false)
                }
            }
        }

        Modal {
            open = note != null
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
                    this.error = error
                    autoFocus = true
                    inputId = "notes-rename-input"
                }
            }
        }
    }
