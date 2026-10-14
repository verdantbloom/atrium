package atrium.features.knowledge

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.conversation.DraftExtension
import atrium.core.conversation.DraftExtensionProps
import atrium.core.nav.Nav
import atrium.core.seams.ComposerSlot
import atrium.core.server.KnowledgeAttachment
import atrium.core.server.KnowledgeBase
import atrium.core.server.Me
import atrium.core.ui.IconName
import react.FC
import react.useEffect

/**
 * Feature `knowledge` (Workspace › Knowledge) on Atrium API v1: knowledge bases (list, search, create, edit, access,
 * delete), their folders and files (uploads with progress, folder uploads, drag and drop, processing status over
 * realtime, rename, move, remove, reindex, search), sync with a local folder, "Try a search", external bases (admins),
 * and "Chat with it" (the base attached to the next composer).
 */
object KnowledgeFeature : Feature {
    override val id = "knowledge"
    override val usesServerApi = true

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
                permission = "workspace.knowledge",
            ),
        )

    override val draftExtensions =
        listOf(DraftExtension("knowledge-handoff", ComposerSlot.Leading, KnowledgeHandoffExtension, order = 900))

    override fun onSignedIn(me: Me) {
        KnowledgeHandoff.pending = null
    }

    override fun onSignedOut() {
        KnowledgeHandoff.pending = null
        KnowledgeUploads.clear()
    }
}

/** "Chat with it": the base to attach to the next composer that mounts. */
object KnowledgeHandoff {
    var pending: KnowledgeAttachment? = null

    fun chatWith(kb: KnowledgeBase) {
        pending = KnowledgeAttachment(knowledgeBaseId = kb.id, name = kb.name)
        Nav.go("/")
    }
}

/** Renders nothing: attaches a handed-off base to the composer's draft once the composer mounts. */
val KnowledgeHandoffExtension =
    FC<DraftExtensionProps>("KnowledgeHandoffExtension") { props ->
        useEffect(props.controller) {
            val att = KnowledgeHandoff.pending ?: return@useEffect
            KnowledgeHandoff.pending = null
            val already =
                props.controller.value.attachments
                    .any { (it.attachment as? KnowledgeAttachment)?.knowledgeBaseId == att.knowledgeBaseId }
            if (!already) props.controller.attach(att, att.name ?: "Knowledge")
        }
    }
