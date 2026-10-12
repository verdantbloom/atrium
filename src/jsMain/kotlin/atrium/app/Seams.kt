package atrium.app

import atrium.core.seams.ChatStore
import atrium.core.seams.ComposerComponent
import atrium.core.seams.ComposerExtension
import atrium.core.seams.DefaultChatStore
import atrium.core.seams.DefaultComposer
import atrium.core.seams.DefaultMessageRenderer
import atrium.core.seams.DefaultSidebarSlots
import atrium.core.seams.MessageRenderer
import atrium.core.seams.SidebarSlots

/**
 * The seam implementations in use: the first feature that provides one wins, else the core default.
 * Features call these (`Seams.messageRenderer`, `Seams.composer`, `Seams.chatStore`), never each other.
 */
object Seams {
    val messageRenderer: MessageRenderer by lazy {
        Registry.features.firstNotNullOfOrNull { it.messageRenderer } ?: DefaultMessageRenderer
    }

    val composer: ComposerComponent by lazy {
        Registry.features.firstNotNullOfOrNull { it.composer } ?: DefaultComposer
    }

    /** The one chat store (the chat view and anything that needs the open conversation share it). */
    val chatStore: ChatStore by lazy {
        Registry.features.firstNotNullOfOrNull { it.chatStore }?.invoke() ?: DefaultChatStore()
    }

    val sidebar: SidebarSlots by lazy {
        Registry.features.firstNotNullOfOrNull { it.sidebarSlots } ?: DefaultSidebarSlots
    }

    /** Every feature's composer extensions, by slot order. */
    val composerExtensions: List<ComposerExtension> by lazy {
        Registry.features.flatMap { it.composerExtensions }.sortedBy { it.order }
    }
}
