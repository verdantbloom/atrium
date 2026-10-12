package atrium.features.messagerender

import atrium.core.js.Hljs
import atrium.core.js.Katex
import atrium.core.js.Lazy
import atrium.core.js.clearTimeout
import atrium.core.js.setTimeout
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import react.useEffect
import react.useRef
import react.useState
import kotlin.js.Date

/** The lazily loaded libraries, once they are there (every rendered message re-renders when one arrives). */
data class RenderLibsState(
    val hljs: Hljs? = null,
    val katex: Katex? = null,
)

object RenderLibs : Store<RenderLibsState>(RenderLibsState()) {
    private var highlightRequested = false
    private var katexRequested = false

    /** Load highlight.js once (a message has code). A failed load leaves code uncoloured. */
    fun wantHighlight() {
        if (highlightRequested) return
        highlightRequested = true
        AppScope.launch {
            try {
                val h = Lazy.highlight()
                update { it.copy(hljs = h) }
            } catch (e: Throwable) {
                console.warn("highlight.js did not load", e)
            }
        }
    }

    /** Load KaTeX once (a message has math). A failed load leaves the TeX source visible. */
    fun wantKatex() {
        if (katexRequested) return
        katexRequested = true
        AppScope.launch {
            try {
                val k = Lazy.katex()
                update { it.copy(katex = k) }
            } catch (e: Throwable) {
                console.warn("KaTeX did not load", e)
            }
        }
    }
}

/**
 * [value], but while [ms] > 0 it changes at most once per [ms] milliseconds (the latest value always lands). Keeps a
 * fast stream from re-rendering markdown on every token.
 */
fun <T> useThrottled(
    value: T,
    ms: Int,
): T {
    val (shown, setShown) = useState { value }
    val latest = useRef(value)
    val last = useRef(0.0)
    val timer = useRef<Int>(null)
    latest.current = value
    useEffect(value, ms) {
        if (ms <= 0) {
            setShown { value }
            return@useEffect
        }
        if (timer.current != null) return@useEffect
        val wait = (last.current ?: 0.0) + ms - Date.now()
        if (wait <= 0) {
            last.current = Date.now()
            setShown { value }
        } else {
            timer.current =
                setTimeout({
                    timer.current = null
                    last.current = Date.now()
                    @Suppress("UNCHECKED_CAST")
                    val v = latest.current as T
                    setShown { v }
                }, wait.toInt() + 1)
        }
    }
    useEffect(Unit) {
        try {
            awaitCancellation()
        } finally {
            timer.current?.let { clearTimeout(it) }
            timer.current = null
        }
    }
    return if (ms <= 0) value else shown
}
