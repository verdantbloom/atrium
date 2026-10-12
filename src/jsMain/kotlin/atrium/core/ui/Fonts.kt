package atrium.core.ui

// JetBrains Mono (OFL-1.1, from @fontsource/jetbrains-mono), bundled by webpack: no font CDN.
// Requiring these CSS files injects their @font-face rules; the font files are emitted under /assets/.

@JsModule("@fontsource/jetbrains-mono/300.css")
@JsNonModule
private external val mono300: dynamic

@JsModule("@fontsource/jetbrains-mono/400.css")
@JsNonModule
private external val mono400: dynamic

@JsModule("@fontsource/jetbrains-mono/400-italic.css")
@JsNonModule
private external val mono400Italic: dynamic

@JsModule("@fontsource/jetbrains-mono/500.css")
@JsNonModule
private external val mono500: dynamic

@JsModule("@fontsource/jetbrains-mono/600.css")
@JsNonModule
private external val mono600: dynamic

@JsModule("@fontsource/jetbrains-mono/700.css")
@JsNonModule
private external val mono700: dynamic

/** Called once at startup (referencing the modules keeps them in the bundle). */
fun loadFonts() {
    listOf(mono300, mono400, mono400Italic, mono500, mono600, mono700)
}
