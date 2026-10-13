package atrium.core.state

/**
 * React's own `useEffect`: its cleanup runs synchronously when the deps change or the component unmounts.
 *
 * kotlin-react's coroutine `useEffect { ... finally { } }` runs its cleanup a dispatcher task later, so anything that
 * must stop at once (observers or listeners that can re-trigger each other) belongs here. Return the cleanup, or null.
 */
fun useSyncEffect(
    vararg deps: Any?,
    effect: () -> (() -> Unit)?,
) {
    ReactHooks.useEffect({ effect() ?: undefined }, arrayOf(*deps))
}

@JsModule("react")
@JsNonModule
private external object ReactHooks {
    fun useEffect(
        effect: () -> (() -> Unit)?,
        deps: Array<Any?>,
    )
}
