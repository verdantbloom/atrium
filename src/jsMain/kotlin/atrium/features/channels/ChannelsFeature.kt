package atrium.features.channels

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarTab
import atrium.core.nav.Nav
import atrium.core.server.Me
import atrium.core.ui.IconName

/**
 * Feature `channels` (spec features/channels.md): shared rooms on the `channel:<id>` realtime topic.
 *
 * - The Channels sidebar tab lists the channels you can read with unread and mention counts (the tab's badge sums
 *   them); `/channels` browses and searches them (archived ones too; admins see every channel).
 * - `/channels/<id>`: Markdown messages (drawn by the message-render seam), edit, delete, reactions, pins, threads
 *   in a side panel (`?thread=<id>`), typing indicators, the read marker with a "New" divider and "Mark unread",
 *   @mentions of people and models (a mentioned model's reply streams into the thread), attachments, search,
 *   channel settings and members, archive and delete. Everything stays live over realtime.
 *
 * Gates: the instance feature `channels` and the key `features.channels`; creating needs `workspace.channels`.
 */
object ChannelsFeature : Feature {
    override val id = "channels"
    override val usesServerApi = true

    override val routes =
        listOf(
            RouteDef("/channels", "Channels", ChannelsIndexPage, feature = "channels", permission = "features.channels"),
            RouteDef(
                "/channels/:id",
                "Channel",
                ChannelPage,
                topBar = ChannelTopBar,
                fill = true,
                inPalette = false,
                feature = "channels",
                permission = "features.channels",
            ),
        )

    override val sidebarTabs =
        listOf(
            SidebarTab(
                "channels",
                "Channels",
                ChannelsSidebar,
                order = 10,
                badge = ChannelsTabBadge,
                feature = "channels",
                permission = "features.channels",
            ),
        )

    override val commands =
        listOf(
            Command(
                "channels.new",
                "New channel",
                { Nav.go("/channels?new=1") },
                IconName.Hash,
                listOf("room", "create", "team"),
                feature = "channels",
                permission = "workspace.channels",
            ),
        )

    override fun onSignedIn(me: Me) {
        ChannelDirectory.start(me.id)
    }

    override fun onSignedOut() {
        ChannelDirectory.stop()
    }
}
