package atrium.core.js

/** markdown-it (CommonJS default export). Always sanitise its output with [DomPurify] before rendering it. */
@JsModule("markdown-it")
@JsNonModule
external class MarkdownIt(
    options: dynamic = definedExternally,
) {
    fun render(
        src: String,
        env: dynamic = definedExternally,
    ): String

    fun renderInline(
        src: String,
        env: dynamic = definedExternally,
    ): String

    fun use(
        plugin: dynamic,
        vararg params: dynamic,
    ): MarkdownIt

    val renderer: dynamic
    val utils: dynamic
}
