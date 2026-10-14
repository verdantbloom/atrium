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
import atrium.core.seams.ChatStore
import atrium.core.seams.ComposerComponent
import atrium.core.seams.ComposerExtension
import atrium.core.seams.DefaultChatStore
import atrium.core.seams.DefaultComposer
import atrium.core.seams.DefaultMessageRenderer
import atrium.core.seams.DefaultSidebarSlots
import atrium.core.seams.MessageAction
import atrium.core.seams.MessageImagesRenderer
import atrium.core.seams.MessageRenderer
import atrium.core.seams.SidebarSlots
import react.FC
import react.Props

/**
 * The seam implementations in use: the first active feature that provides one wins, else the core default.
 * Features call these (`Seams.messageView`, `Seams.composerView`, `Seams.conversationStore`), never each other.
 */
object Seams {
    private val active get() = Registry.active

    // Atrium API v1 seams (core.conversation).

    /** The one conversation store (the chat view and anything that needs the open conversation share it). */
    val conversationStore: ConversationStore by lazy {
        active.firstNotNullOfOrNull { it.conversationStore }?.invoke() ?: DefaultConversationStore()
    }

    val messageView: MessageView by lazy { active.firstNotNullOfOrNull { it.messageView } ?: DefaultMessageView }

    /** How a message's images are drawn; null = the message view's plain images. */
    val replyImages: ReplyImagesView? by lazy { active.firstNotNullOfOrNull { it.replyImages } }

    val composerView: ComposerView by lazy { active.firstNotNullOfOrNull { it.composerView } ?: DefaultComposerView }

    /** Every active feature's composer extensions, by order. */
    val draftExtensions: List<DraftExtension> by lazy { active.flatMap { it.draftExtensions }.sortedBy { it.order } }

    /** Every active feature's reply actions, by order. */
    val replyActions: List<ReplyAction> by lazy { active.flatMap { it.replyActions }.sortedBy { it.order } }

    // Model-free seams.

    /** The chat page's model picker (top bar): the `composer` feature's, else a plain menu. */
    val modelPicker: FC<RouteProps> by lazy {
        active.firstNotNullOfOrNull { it.modelPicker } ?: atrium.app.chat.BasicModelPicker
    }

    val sidebar: SidebarSlots by lazy { active.firstNotNullOfOrNull { it.sidebarSlots } ?: DefaultSidebarSlots }

    /** The screen of an account that awaits approval. */
    val pendingScreen: FC<Props> by lazy { active.firstNotNullOfOrNull { it.pendingScreen } ?: PendingScreen }

    // LEGACY seams (old models): kept so unmigrated features compile; the shell no longer renders them.

    val messageRenderer: MessageRenderer by lazy { active.firstNotNullOfOrNull { it.messageRenderer } ?: DefaultMessageRenderer }

    val messageImages: MessageImagesRenderer? by lazy { active.firstNotNullOfOrNull { it.messageImages } }

    val composer: ComposerComponent by lazy { active.firstNotNullOfOrNull { it.composer } ?: DefaultComposer }

    val chatStore: ChatStore by lazy { active.firstNotNullOfOrNull { it.chatStore }?.invoke() ?: DefaultChatStore() }

    val composerExtensions: List<ComposerExtension> by lazy { active.flatMap { it.composerExtensions }.sortedBy { it.order } }

    val messageActions: List<MessageAction> by lazy { active.flatMap { it.messageActions }.sortedBy { it.order } }
}
