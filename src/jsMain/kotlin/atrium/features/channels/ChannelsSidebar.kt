package atrium.features.channels

import atrium.app.SidebarTabProps
import atrium.core.i18n.t
import atrium.core.server.Channel
import atrium.core.session.Auth
import atrium.core.state.useStore
import atrium.core.ui.ButtonSize
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.ListRow
import atrium.core.ui.Skeleton
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.nav
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** The tab's badge: unread messages over every listed channel ("3", "99+"), or nothing. */
val ChannelsTabBadge =
    FC<Props>("ChannelsTabBadge") {
        val unread = useStore(ChannelDirectory).unread
        if (unread <= 0) return@FC
        span {
            className = cx("ui-badge")
            asDynamic()["data-testid"] = "channels-tab-badge"
            +ChannelsLogic.countText(unread)
            span {
                className = cx("sr-only")
                +" unread"
            }
        }
    }

/** The Channels sidebar tab: the channels you can read, newest activity first, with counts; create and browse. */
val ChannelsSidebar =
    FC<SidebarTabProps>("ChannelsSidebar") { props ->
        val dir = useStore(ChannelDirectory)
        val (creating, setCreating) = useState(false)
        val canCreate = Auth.can("workspace.channels")

        // Channels shared with you meanwhile have no event of their own: refresh when the tab is shown.
        useEffect(Unit) { if (ChannelDirectory.value.loaded) ChannelDirectory.reload() }

        div {
            className = cx("channels-side")
            asDynamic()["data-testid"] = "channels-side"
            div {
                className = cx("ui-section-label", "channels-side-label")
                span {
                    className = cx("channels-side-label-text")
                    +t("channels.title", "Channels")
                }
                if (canCreate) {
                    IconButton {
                        icon = IconName.Plus
                        label = t("channels.new", "New channel")
                        size = ButtonSize.Sm
                        testId = "channels-side-new"
                        onClick = { setCreating(true) }
                    }
                }
            }
            when {
                !dir.loaded -> {
                    div {
                        className = cx("channels-side-loading")
                        Skeleton { lines = 3 }
                    }
                }

                dir.channels.isEmpty() -> {
                    p {
                        className = cx("channels-side-empty")
                        asDynamic()["data-testid"] = "channels-side-empty"
                        +if (canCreate) {
                            t("channels.side-empty", "No channels yet. Start one for your team.")
                        } else {
                            t("channels.side-empty-member", "You're not in any channel yet. Someone who runs one can add you.")
                        }
                    }
                }

                else -> {
                    nav {
                        ariaLabel = t("channels.title", "Channels")
                        ul {
                            className = cx("channels-side-list")
                            for (c in dir.channels) {
                                li {
                                    key = react.Key(c.id)
                                    ChannelRow {
                                        channel = c
                                        active = props.location.path == "/channels/${c.id}"
                                    }
                                }
                            }
                        }
                    }
                }
            }
            nav {
                ariaLabel = t("channels.more", "More channels")
                ul {
                    className = cx("channels-side-list")
                    li {
                        ListRow {
                            label = t("channels.browse", "Browse channels")
                            icon = IconName.Search
                            href = "/channels"
                            active = props.location.path == "/channels"
                            testId = "channels-side-browse"
                        }
                    }
                }
            }
        }
        CreateChannelDialog {
            open = creating
            onClose = { setCreating(false) }
        }
    }

private external interface ChannelRowProps : Props {
    var channel: Channel
    var active: Boolean
}

private val ChannelRow =
    FC<ChannelRowProps>("ChannelsSideRow") { props ->
        val c = props.channel
        ListRow {
            label = c.name
            icon = if (c.access?.everyone?.value == "none") IconName.Lock else IconName.Hash
            href = "/channels/${c.id}"
            active = props.active
            testId = "channels-side-row"
            extraClass = if (c.unreadCount > 0) "channels-side-row--unread" else null
            title = c.description.ifBlank { null }
            if (c.mentionCount > 0) {
                span {
                    className = cx("ui-badge", "channels-mention-badge")
                    asDynamic()["data-testid"] = "channels-mention-badge"
                    +"@${ChannelsLogic.countText(c.mentionCount)}"
                    span {
                        className = cx("sr-only")
                        +" mentions"
                    }
                }
            }
            if (c.unreadCount > 0) {
                span {
                    className = cx("ui-badge")
                    asDynamic()["data-testid"] = "channels-unread-badge"
                    +ChannelsLogic.countText(c.unreadCount)
                    span {
                        className = cx("sr-only")
                        +" unread"
                    }
                }
            }
        }
    }
