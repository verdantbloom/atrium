package atrium.features.settingsaccount

import atrium.app.Feature
import atrium.app.SettingsTab
import atrium.core.ui.IconName
import atrium.features.comingSoon

/**
 * Feature `settings-account`: User settings: account, profile, password, general preferences.
 *
 * STUB written by the foundation. The `settings-account` task replaces this body (and adds files in this package).
 */
object SettingsAccountFeature : Feature {
    override val id = "settings-account"

    override val settingsTabs =
        listOf(
            SettingsTab("account", "Account", IconName.User, comingSoon("Account settings"), order = 10),
        )
}
