package atrium.features.knowledge

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.api.SessionUser
import atrium.core.api.jsonObject
import atrium.core.api.str
import atrium.core.nav.Nav
import atrium.core.seams.ComposerExtension
import atrium.core.seams.ComposerExtensionProps
import atrium.core.seams.ComposerSlot
import atrium.core.ui.IconName
import kotlinx.serialization.json.JsonObject
import react.FC
import react.useEffect

/**
 * Feature `knowledge`: knowledge bases under Workspace (list, search, create, edit, share, delete), their files and
 * folders (upload, drag and drop, folder upload, folder sync, processing status, extracted text), external sources
 * (admins), and the hand-off that opens a chat with a base attached.
 */
object KnowledgeFeature : Feature {
    override val id = "knowledge"

    override val routes =
        listOf(
            RouteDef("/workspace/knowledge", "Knowledge", KnowledgeListPage),
            RouteDef("/workspace/knowledge/:id", "Knowledge", KnowledgeDetailPage, inPalette = false),
        )

    override val sidebarEntries =
        listOf(SidebarEntry("knowledge", "Knowledge", IconName.Book, "/workspace/knowledge", SidebarSection.Workspace, order = 20))

    override val commands =
        listOf(
            Command(
                "knowledge.new",
                "New knowledge base",
                { Nav.go("/workspace/knowledge?new=1") },
                IconName.Book,
                keywords = listOf("knowledge", "documents", "files", "collection"),
                visible = { KnowledgeLogic.canCreate(it) },
            ),
        )

    override val composerExtensions =
        listOf(ComposerExtension("knowledge-handoff", ComposerSlot.Leading, KnowledgeComposerHandoff, order = 900))

    override fun onSessionStart(user: SessionUser) {
        KnowledgeHandoff.pending = null
    }

    override fun onSessionEnd() {
        KnowledgeHandoff.pending = null
        KnowledgeUploads.clear()
    }
}

/** "Chat with it": the base to attach to the next composer that mounts. */
object KnowledgeHandoff {
    var pending: KnowledgeBase? = null

    fun chatWith(kb: KnowledgeBase) {
        pending = kb
        Nav.go("/")
    }

    /** The composer's `files` entry for a whole base (the same shape its own `#` picker sends). */
    fun record(kb: KnowledgeBase): JsonObject =
        jsonObject(
            "type" to "collection",
            "id" to kb.id,
            "name" to kb.name,
            "description" to kb.description.orEmpty(),
            "status" to "processed",
        )
}

/** Renders nothing: attaches a handed-off base to the composer's knowledge once it mounts. */
val KnowledgeComposerHandoff =
    FC<ComposerExtensionProps>("KnowledgeComposerHandoff") { props ->
        useEffect(props.controller) {
            val kb = KnowledgeHandoff.pending ?: return@useEffect
            KnowledgeHandoff.pending = null
            props.controller.updateOptions { o ->
                if (o.knowledge.any { it["id"].str == kb.id }) o else o.copy(knowledge = o.knowledge + KnowledgeHandoff.record(kb))
            }
        }
    }
