package atrium.features.settingsaccount

import atrium.app.Command
import atrium.app.Feature
import atrium.app.SettingsTab
import atrium.app.ShellState
import atrium.app.TopBarItem
import atrium.core.server.Me
import atrium.core.ui.IconName

/**
 * Feature `settings-account`: the settings dialog (a full page on phones) and its tabs: Account (profile, picture,
 * language, password, sessions, API keys), General (default model, Enter to send, notification sound), System prompt,
 * Chats (export, import, archive all, delete all) and About (versions, licences). Interface settings live in
 * [atrium.core.session.MySettings] (`/me/settings`); the profile in [atrium.core.session.Auth] (`/me`).
 */
object SettingsAccountFeature : Feature {
    override val id = "settings-account"
    override val usesServerApi = true

    override val settingsTabs =
        listOf(
            SettingsTab("account", "Account", IconName.User, AccountTab, order = 10),
            SettingsTab("general", "General", IconName.Sliders, GeneralTab, order = 20),
            SettingsTab("prompt", "System prompt", IconName.Prompt, PromptTab, order = 25),
            SettingsTab("chats", "Chats", IconName.Archive, ChatsTab, order = 40),
            SettingsTab("about", "About", IconName.Info, AboutTab, order = 90),
        )

    override val topBarItems = listOf(TopBarItem("settings-account.dialog", SettingsDialogHost, order = 1000))

    override val commands =
        listOf(
            Command(
                "settings-account.password",
                "Change password",
                { ShellState.openSettings("account") },
                IconName.Lock,
                show = { it.canChangePassword },
            ),
            Command("settings-account.sessions", "Manage sessions", {
                ShellState.openSettings("account")
            }, IconName.Shield, listOf("devices", "sign out")),
            Command("settings-account.api-keys", "API keys", {
                ShellState.openSettings("account")
            }, IconName.Code, listOf("token"), feature = "api_keys"),
            Command(
                "settings-account.export",
                "Export chats",
                { ShellState.openSettings("chats") },
                IconName.Download,
                listOf("backup"),
                permission = "chat.export",
            ),
        )

    override fun onSignedIn(me: Me) {
        SettingsDialog.start()
        Chime.start()
    }

    override fun onSignedOut() {
        ShownSecret.set(null)
        SettingsDialog.stop()
        Chime.stop()
    }
}
