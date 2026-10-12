package atrium.features.notes

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.api.ApiError
import atrium.core.nav.Nav
import atrium.core.seams.ComposerExtension
import atrium.core.seams.ComposerSlot
import atrium.core.state.AppScope
import atrium.core.ui.IconName
import atrium.core.ui.toastError
import kotlinx.coroutines.launch

/**
 * Feature `notes`: markdown notes with live co-editing. The list (`/notes`: pinned, recent, search, mine/shared),
 * the editor (`/notes/<id>`: CodeMirror bound to a shared Yjs document over the socket, other people's cursors and
 * names, save state, preview, sharing with people and groups as read or edit), and attaching a note to a chat as
 * context (a composer button, and "Use in chat" on a note).
 */
object NotesFeature : Feature {
    override val id = "notes"

    override val routes =
        listOf(
            RouteDef("/notes", "Notes", NotesListPage),
            RouteDef("/notes/:id", "Note", NoteEditorPage, fill = true, inPalette = false),
        )

    override val sidebarEntries =
        listOf(SidebarEntry("notes", "Notes", IconName.Note, "/notes", SidebarSection.Main, order = 20, visible = ::notesAvailable))

    override val commands =
        listOf(
            Command("notes.new", "New note", ::createNote, IconName.Plus, listOf("write", "document"), visible = ::notesAvailable),
        )

    override val composerExtensions =
        listOf(ComposerExtension("notes.attach", ComposerSlot.Leading, NoteAttachButton, order = 60))

    override fun onSessionEnd() {
        PendingAttachment.set(null)
    }

    /** Create an empty note and open it. */
    fun createNote() {
        AppScope.launch {
            try {
                val note = NotesApi.create(NotesLogic.UNTITLED)
                NotesSignal.bump()
                Nav.go("/notes/${note.id}")
            } catch (e: ApiError) {
                toastError(e)
            }
        }
    }
}
