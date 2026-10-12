package atrium.features.sidebar

/** The browser's `IntersectionObserver` (infinite scroll). */
external class IntersectionObserver(
    callback: (entries: Array<IntersectionObserverEntry>, observer: dynamic) -> Unit,
    options: dynamic = definedExternally,
) {
    fun observe(target: dynamic)

    fun disconnect()
}

external interface IntersectionObserverEntry {
    val isIntersecting: Boolean
}
