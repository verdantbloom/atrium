package atrium.features.notes

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.conversation.DraftExtension
import atrium.core.js.browser
import atrium.core.nav.Nav
import atrium.core.realtime.Realtime
import atrium.core.seams.ComposerSlot
import atrium.core.server.ApiProblem
import atrium.core.server.Me
import atrium.core.server.NoteCreate
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.ui.IconName
import atrium.core.ui.toastError
import kotlinx.coroutines.launch

/**
 * Feature `notes` (spec features/notes.md): Markdown notes with live co-editing. The list (`/notes`: pinned, recent,
 * search, mine/shared, sort), the editor (`/notes/<id>`: CodeMirror bound to the note's Yjs document over the
 * `note:<id>` realtime topic, other people's cursors and names, save state, offline edits merged on reconnect,
 * preview, files, AI help, export, sharing with people, groups or everyone), and attaching a note to a chat as
 * context (a composer button, and "Use in chat" on a note).
 *
 * The routes check the gates themselves (rule 1: "Notes aren't available on your account"); the sidebar entry and
 * the command are hidden without them.
 */
object NotesFeature : Feature {
    override val id = "notes"
    override val usesServerApi = true

    override val routes =
        listOf(
            RouteDef("/notes", "Notes", NotesListPage),
            RouteDef("/notes/:id", "Note", NoteEditorPage, fill = true, inPalette = false),
        )

    override val sidebarEntries =
        listOf(
            SidebarEntry(
                "notes",
                "Notes",
                IconName.Note,
                "/notes",
                SidebarSection.Main,
                order = 20,
                feature = "notes",
                permission = "features.notes",
            ),
        )

    override val commands =
        listOf(
            Command(
                "notes.new",
                "New note",
                ::createNote,
                IconName.Plus,
                listOf("write", "document"),
                feature = "notes",
                permission = "features.notes",
            ),
        )

    override val draftExtensions =
        listOf(DraftExtension("notes.attach", ComposerSlot.Leading, NoteAttachButton, order = 60))

    private val offs = mutableListOf<() -> Unit>()
    private val online: (dynamic) -> Unit = { NotesOutbox.flushAll() }

    override fun onSignedIn(me: Me) {
        // Changes kept while offline go out as soon as the server can be reached again.
        offs += Realtime.onReconnect { NotesOutbox.flushAll() }
        browser.addEventListener("online", online)
        offs += { browser.removeEventListener("online", online) }
    }

    override fun onSignedOut() {
        for (off in offs) off()
        offs.clear()
        PendingAttachment.set(null)
        NotesOutbox.clear()
    }

    /** Create an empty note and open it. */
    fun createNote() {
        AppScope.launch {
            try {
                val note = Server.notes.createNote(NoteCreate())
                NotesSignal.bump()
                Nav.go("/notes/${note.id}")
            } catch (e: ApiProblem) {
                toastError(e)
            }
        }
    }
}
