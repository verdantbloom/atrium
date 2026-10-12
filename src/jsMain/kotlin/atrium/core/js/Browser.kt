package atrium.core.js

/**
 * The browser `window` as a dynamic object, for the few APIs the typed wrappers make awkward (history, matchMedia,
 * location). Prefer `web.*` from kotlin-browser where it is simple.
 */
@JsName("window")
external val browser: dynamic

/** `window.matchMedia(query).matches`. */
fun mediaMatches(query: String): Boolean = browser.matchMedia(query).matches == true
