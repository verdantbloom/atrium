package atrium.app

import atrium.app.pages.PendingScreen
import atrium.core.conversation.ComposerView
import atrium.core.conversation.ConversationStore
import atrium.core.conversation.DefaultComposerView
import atrium.core.conversation.DefaultConversationStore
import atrium.core.conversation.DefaultMessageView
import atrium.core.conversation.DraftExtension
import atrium.core.conversation.MessageView
import atrium.core.conversation.ReplyAction
import atrium.core.conversation.ReplyImagesView
import react.FC
import react.Props

/**
 * The seam implementations in use: the first feature that provides one wins, else the core default.
 * Features call these (`Seams.messageView`, `Seams.composerView`, `Seams.conversationStore`), never each other.
 */
object Seams {
    private val features get() = Registry.features

    // Atrium API v1 seams (core.conversation).

    /** The one conversation store (the chat view and anything that needs the open conversation share it). */
    val conversationStore: ConversationStore by lazy {
        features.firstNotNullOfOrNull { it.conversationStore }?.invoke() ?: DefaultConversationStore()
    }

    val messageView: MessageView by lazy { features.firstNotNullOfOrNull { it.messageView } ?: DefaultMessageView }

    /** How a message's images are drawn; null = the message view's plain images. */
    val replyImages: ReplyImagesView? by lazy { features.firstNotNullOfOrNull { it.replyImages } }

    val composerView: ComposerView by lazy { features.firstNotNullOfOrNull { it.composerView } ?: DefaultComposerView }

    /** Every feature's composer extensions, by order. */
    val draftExtensions: List<DraftExtension> by lazy { features.flatMap { it.draftExtensions }.sortedBy { it.order } }

    /** Every feature's reply actions, by order. */
    val replyActions: List<ReplyAction> by lazy { features.flatMap { it.replyActions }.sortedBy { it.order } }

    // Model-free seams.

    /** The chat page's model picker (top bar): the `composer` feature's, else a plain menu. */
    val modelPicker: FC<RouteProps> by lazy {
        features.firstNotNullOfOrNull { it.modelPicker } ?: atrium.app.chat.BasicModelPicker
    }

    val sidebar: SidebarSlots by lazy { features.firstNotNullOfOrNull { it.sidebarSlots } ?: DefaultSidebarSlots }

    /** The screen of an account that awaits approval. */
    val pendingScreen: FC<Props> by lazy { features.firstNotNullOfOrNull { it.pendingScreen } ?: PendingScreen }
}
