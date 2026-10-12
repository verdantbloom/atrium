package atrium.features.messagerender

import atrium.app.Feature
import atrium.core.seams.MessageRenderer

/**
 * Feature `message-render`: message bodies (markdown, code, math, tables, sources and citations, reasoning, tool
 * calls, code runs, status lines, errors). Implements the `MessageRenderer` seam with [MessageBody].
 */
object MessageRenderFeature : Feature {
    override val id = "message-render"

    override val messageRenderer: MessageRenderer = MessageBody
}
