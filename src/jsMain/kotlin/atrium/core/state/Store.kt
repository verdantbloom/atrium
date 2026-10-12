package atrium.core.state

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import react.useEffect
import react.useState

/**
 * A minimal observable value: the one state primitive Atrium uses outside React components.
 *
 * Hold immutable values (data classes, lists) and replace them with [set] / [update]; subscribers run synchronously.
 * In components read a store with [useStore] (re-renders on change) or a slice of it with [useStoreSelect].
 */
open class Store<T>(
    initial: T,
) {
    var value: T = initial
        private set
    private val listeners = mutableListOf<(T) -> Unit>()

    fun set(next: T) {
        if (next == value) return
        value = next
        for (l in listeners.toList()) l(next)
    }

    fun update(transform: (T) -> T) = set(transform(value))

    /** Returns the unsubscribe function. */
    fun subscribe(listener: (T) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }
}

/** The current value of [store]; the component re-renders when it changes. */
fun <T> useStore(store: Store<T>): T = useStoreSelect(store) { it }

/** A derived value of [store]; the component re-renders only when the selected value changes (by `equals`). */
fun <T, R> useStoreSelect(
    store: Store<T>,
    select: (T) -> R,
): R {
    val (selected, setSelected) = useState { select(store.value) }
    useEffect(store) {
        setSelected { select(store.value) }
        val unsubscribe = store.subscribe { v -> setSelected { select(v) } }
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            unsubscribe()
        }
    }
    return selected
}

/** Application-wide coroutine scope for work that outlives a component (API calls started by stores). */
val AppScope: CoroutineScope = MainScope()
