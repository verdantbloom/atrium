package atrium.core.js

import kotlinx.coroutines.async
import kotlinx.coroutines.await
import kotlinx.coroutines.coroutineScope
import kotlin.js.Promise

/**
 * Lazily loaded libraries: each loader is a webpack dynamic `import()` (its own chunk under `/chunks/`), cached after
 * the first call. Use these instead of `@JsModule` for the heavy libraries so the first page load stays small.
 */
object Lazy {
    private var hljs: Hljs? = null
    private var katexModule: Katex? = null
    private var yjsModule: YjsModule? = null
    private var codeMirror: CodeMirrorModules? = null

    /** highlight.js with its common languages. Style the tokens with the `.hljs-*` classes in `kit.css`. */
    suspend fun highlight(): Hljs =
        hljs ?: importHighlight()
            .await()
            .default
            .unsafeCast<Hljs>()
            .also { hljs = it }

    /** KaTeX plus `katex.min.css` (its fonts are emitted as files by webpack). */
    suspend fun katex(): Katex {
        katexModule?.let { return it }
        importKatexCss().await()
        return importKatex()
            .await()
            .default
            .unsafeCast<Katex>()
            .also { katexModule = it }
    }

    /** The `yjs` module namespace (`Y`). */
    suspend fun yjs(): YjsModule = yjsModule ?: importYjs().await().unsafeCast<YjsModule>().also { yjsModule = it }

    /** CodeMirror 6 plus the Yjs binding, as module namespaces (see [CodeMirrorModules]). */
    suspend fun codeMirror(): CodeMirrorModules {
        codeMirror?.let { return it }
        return coroutineScope {
            val base = async { importCodeMirror().await() }
            val state = async { importCmState().await() }
            val view = async { importCmView().await() }
            val commands = async { importCmCommands().await() }
            val language = async { importCmLanguage().await() }
            val markdown = async { importCmMarkdown().await() }
            val yCollab = async { importYCodeMirror().await() }
            val awareness = async { importAwareness().await() }
            CodeMirrorModules(
                codemirror = base.await(),
                state = state.await(),
                view = view.await(),
                commands = commands.await(),
                language = language.await(),
                langMarkdown = markdown.await(),
                yCodeMirror = yCollab.await(),
                awareness = awareness.await(),
            )
        }.also { codeMirror = it }
    }
}

/** Module namespaces of CodeMirror 6 (`codemirror`, `@codemirror/...`), `y-codemirror.next` and `y-protocols/awareness`. */
class CodeMirrorModules(
    val codemirror: dynamic,
    val state: dynamic,
    val view: dynamic,
    val commands: dynamic,
    val language: dynamic,
    val langMarkdown: dynamic,
    val yCodeMirror: dynamic,
    val awareness: dynamic,
)

// Each import() must be a literal for webpack to split it into a chunk.
private fun importHighlight(): Promise<dynamic> = js("import('highlight.js/lib/common')")

private fun importKatex(): Promise<dynamic> = js("import('katex')")

private fun importKatexCss(): Promise<dynamic> = js("import('katex/dist/katex.min.css')")

private fun importYjs(): Promise<dynamic> = js("import('yjs')")

private fun importCodeMirror(): Promise<dynamic> = js("import('codemirror')")

private fun importCmState(): Promise<dynamic> = js("import('@codemirror/state')")

private fun importCmView(): Promise<dynamic> = js("import('@codemirror/view')")

private fun importCmCommands(): Promise<dynamic> = js("import('@codemirror/commands')")

private fun importCmLanguage(): Promise<dynamic> = js("import('@codemirror/language')")

private fun importCmMarkdown(): Promise<dynamic> = js("import('@codemirror/lang-markdown')")

private fun importYCodeMirror(): Promise<dynamic> = js("import('y-codemirror.next')")

private fun importAwareness(): Promise<dynamic> = js("import('y-protocols/awareness')")
