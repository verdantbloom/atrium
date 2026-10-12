package atrium.core.js

/** DOMPurify. Every HTML string Atrium renders goes through [sanitize] (see [atrium.core.ui.SafeHtml]). */
@JsModule("dompurify")
@JsNonModule
external object DomPurify {
    fun sanitize(
        dirty: String,
        config: dynamic = definedExternally,
    ): String

    fun addHook(
        entryPoint: String,
        hook: Function<Unit>,
    )

    val isSupported: Boolean
}
