package atrium.features.adminusersgroups

import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvent
import kotlinx.coroutines.awaitCancellation
import react.useEffectOnce
import react.useRef
import react.useState

/** Admin-topic events the users screens follow (realtime.md §6, users-groups "Events"). */
object AdminEvents {
    const val USER_CREATED = "user.created"
    const val USER_CHANGED = "user.changed"
    const val USER_DELETED = "user.deleted"
    const val GROUP_CHANGED = "group.changed"
    const val GROUP_DELETED = "group.deleted"
    const val SETTINGS_CHANGED = "settings.changed"

    val users = listOf(USER_CREATED, USER_CHANGED, USER_DELETED)
    val groups = listOf(GROUP_CHANGED, GROUP_DELETED)
}

/**
 * A counter that grows on every realtime event named in [events] that [accept] lets through, and after every
 * reconnect (events are not replayed). Put it in an effect's dependencies to refetch: HTTP is the source of truth.
 * [accept] is read when the event arrives, so it may close over the latest props.
 */
fun useLiveTick(
    events: List<String>,
    accept: (RealtimeEvent) -> Boolean = { true },
): Int {
    val (tick, setTick) = useState(0)
    val filter = useRef(accept)
    filter.current = accept
    useEffectOnce {
        val bump = { setTick { it + 1 } }
        val offs =
            events.map { name -> Realtime.on(name) { e -> if (filter.current?.invoke(e) != false) bump() } } +
                Realtime.onReconnect { bump() }
        try {
            awaitCancellation()
        } finally {
            offs.forEach { it() }
        }
    }
    return tick
}
