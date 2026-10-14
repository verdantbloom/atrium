package atrium.features.channels

import atrium.app.Feature

/**
 * Feature `channels`: channels (spec `features/channels.md`): the Channels sidebar tab with unread badges, channel pages,
 * threads, reactions, mentions and read markers.
 * Registered, not built yet: the feature task fills this object (CONVENTIONS.md §3).
 */
object ChannelsFeature : Feature {
    override val id = "channels"
    override val usesServerApi = false
}
