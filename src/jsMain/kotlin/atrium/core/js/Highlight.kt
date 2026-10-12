package atrium.core.js

/** highlight.js, loaded with [Lazy.highlight]. */
external interface Hljs {
    fun highlight(
        code: String,
        options: dynamic,
    ): HljsResult

    fun highlightAuto(code: String): HljsResult

    fun getLanguage(name: String): dynamic

    fun listLanguages(): Array<String>
}

external interface HljsResult {
    val value: String
    val language: String?
}

/** KaTeX, loaded with [Lazy.katex] (which also loads its stylesheet and fonts). */
external interface Katex {
    fun renderToString(
        tex: String,
        options: dynamic = definedExternally,
    ): String
}
