package atrium.features.messagerender

import atrium.app.Feature
import atrium.core.seams.MessageRenderer

/**
 * Feature `message-render`: Message bodies: markdown, code, math, sources, reasoning, tool calls. Implements the MessageRenderer seam.
 *
 * STUB written by the foundation. The `message-render` task replaces this body (and adds files in this package).
 */
object MessageRenderFeature : Feature {
    override val id = "message-render"

    // Until this feature provides its own, the chat uses DefaultMessageRenderer (plain text).
    override val messageRenderer: MessageRenderer? = null
}
