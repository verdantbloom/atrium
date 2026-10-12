package atrium.features.composer

import atrium.app.Feature
import atrium.core.seams.ComposerComponent

/**
 * Feature `composer`: The message composer: input, attachments, toggles, extension slots. Implements the Composer seam.
 *
 * STUB written by the foundation. The `composer` task replaces this body (and adds files in this package).
 */
object ComposerFeature : Feature {
    override val id = "composer"

    // Until this feature provides its own, the chat uses DefaultComposer (textarea + send).
    override val composer: ComposerComponent? = null
}
