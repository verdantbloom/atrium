package atrium.app

import atrium.app.pages.PendingScreen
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
 * The seam implementations in use: the first feature that provides one wins, else the core default.
 * Features call these (`Seams.messageRenderer`, `Seams.composer`, `Seams.chatStore`), never each other.
 */
object Seams {
    val messageRenderer: MessageRenderer by lazy {
        Registry.features.firstNotNullOfOrNull { it.messageRenderer } ?: DefaultMessageRenderer
    }

    /** How a message's images are drawn; null = the message renderer's plain images. */
    val messageImages: MessageImagesRenderer? by lazy {
        Registry.features.firstNotNullOfOrNull { it.messageImages }
    }

    val composer: ComposerComponent by lazy {
        Registry.features.firstNotNullOfOrNull { it.composer } ?: DefaultComposer
    }

    /** The chat page's model picker (top bar): the `composer` feature's, else a plain menu. */
    val modelPicker: FC<RouteProps> by lazy {
        Registry.features.firstNotNullOfOrNull { it.modelPicker } ?: atrium.app.chat.BasicModelPicker
    }

    /** The one chat store (the chat view and anything that needs the open conversation share it). */
    val chatStore: ChatStore by lazy {
        Registry.features.firstNotNullOfOrNull { it.chatStore }?.invoke() ?: DefaultChatStore()
    }

    val sidebar: SidebarSlots by lazy {
        Registry.features.firstNotNullOfOrNull { it.sidebarSlots } ?: DefaultSidebarSlots
    }

    /** The screen of an account that awaits approval. */
    val pendingScreen: FC<Props> by lazy {
        Registry.features.firstNotNullOfOrNull { it.pendingScreen } ?: PendingScreen
    }

    /** Every feature's composer extensions, by slot order. */
    val composerExtensions: List<ComposerExtension> by lazy {
        Registry.features.flatMap { it.composerExtensions }.sortedBy { it.order }
    }

    /** Every feature's reply actions, by order. */
    val messageActions: List<MessageAction> by lazy {
        Registry.features.flatMap { it.messageActions }.sortedBy { it.order }
    }
}
