package atrium.features.settingsaccount

import atrium.app.Command
import atrium.app.Feature
import atrium.app.SettingsTab
import atrium.app.ShellState
import atrium.app.TopBarItem
import atrium.core.api.SessionUser
import atrium.core.ui.IconName

/**
 * Feature `settings-account`: the settings dialog (a full page on phones) and its tabs: Account (profile, picture,
 * password, API key), General (default model, Enter to send, notification sound, language), System prompt, Chats
 * (export, import, archive all, delete all) and About (versions, licences). Preferences live in
 * [atrium.core.settings.UserSettings].
 */
object SettingsAccountFeature : Feature {
    override val id = "settings-account"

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
            Command("settings-account.password", "Change password", { ShellState.openSettings("account") }, IconName.Lock),
            Command("settings-account.export", "Export chats", { ShellState.openSettings("chats") }, IconName.Download, listOf("backup")),
        )

    override fun onSessionStart(user: SessionUser) {
        SettingsDialog.start()
        Chime.start()
    }

    override fun onSessionEnd() {
        SettingsDialog.stop()
        Chime.stop()
    }
}
