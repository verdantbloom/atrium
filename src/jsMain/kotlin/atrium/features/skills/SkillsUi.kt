package atrium.features.skills

import atrium.core.format.Format
import atrium.core.js.MarkdownIt
import atrium.core.nav.Link
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.cx
import kotlinx.coroutines.await
import react.FC
import react.Props
import web.blob.Blob
import kotlin.js.Promise

/** Markdown without raw HTML; the output still goes through `SafeHtml` (DOMPurify). */
private val markdown by lazy { MarkdownIt(js("({ html: false, linkify: true, breaks: false })")) }

fun renderMarkdown(text: String): String = markdown.render(text)

/** The bytes of a browser `File` / `Blob`. */
suspend fun readBytes(file: dynamic): ByteArray {
    val buffer = file.arrayBuffer().unsafeCast<Promise<dynamic>>().await()
    return js("new Int8Array(buffer)").unsafeCast<ByteArray>()
}

/** A zip `Blob` of [bytes]. */
fun zipBlob(bytes: ByteArray): Blob {
    val parts = arrayOf(bytes)
    return js("new Blob(parts, { type: 'application/zip' })").unsafeCast<Blob>()
}

/** "updated 3h ago"-style age of an RFC 3339 time. */
fun ageOf(iso: String): String = Format.age(Format.epochSeconds(iso))

external interface BackLinkProps : Props

/** "← Skills" at the top of a skill's pages. */
val BackLink =
    FC<BackLinkProps>("SkillsBackLink") {
        Link {
            to = "/workspace/skills"
            className = cx("skills-back")
            Icon { name = IconName.ArrowLeft }
            +"Skills"
        }
    }
