package atrium.features.share

import atrium.app.Access
import atrium.app.Command
import atrium.app.Feature
import atrium.app.Layout
import atrium.app.RouteDef
import atrium.app.SettingsTab
import atrium.app.TopBarItem
import atrium.core.api.SessionUser
import atrium.core.nav.Nav
import atrium.core.ui.IconName
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts

/**
 * Feature `share`: shared chats. The share dialog on a chat (top-bar button, "Share this chat" command), the
 * "Shared links" settings tab, and the public read-only page `/s/<id>`.
 */
object ShareFeature : Feature {
    override val id = "share"

    override val routes =
        listOf(
            RouteDef("/s/:id", "Shared chat", SharedChatPage, access = Access.Public, layout = Layout.Bare, inPalette = false),
        )

    override val settingsTabs =
        listOf(
            SettingsTab("shared", "Shared links", IconName.Link, SharedLinksTab, order = 60),
        )

    override val topBarItems =
        listOf(
            TopBarItem("share.button", ShareTopBarButton, showOn = { chatIdOf(it.path) != null }, order = 90),
        )

    override val commands =
        listOf(
            Command(
                "share.chat",
                "Share this chat",
                {
                    val chatId = chatIdOf(Nav.value.path)
                    if (chatId != null) {
                        ShareDialogState.open(chatId)
                    } else {
                        Toasts.show("Open a saved chat to share it.", ToastKind.Info)
                    }
                },
                IconName.Share,
                listOf("link", "publish"),
            ),
            Command("share.links", "Shared links", { Nav.go("/settings/shared") }, IconName.Link, listOf("share", "unshare")),
        )

    override fun onSessionEnd() {
        ShareDialogState.close()
    }

    override fun onSessionStart(user: SessionUser) {
        ShareDialogState.close()
    }
}
