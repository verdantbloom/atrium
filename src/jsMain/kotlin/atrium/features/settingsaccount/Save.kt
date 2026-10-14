package atrium.features.settingsaccount

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.UserSettingsUpdate
import atrium.core.session.Auth
import atrium.core.session.MySettings
import atrium.core.state.AppScope
import atrium.core.ui.ToastKind
import atrium.core.ui.toast
import kotlinx.coroutines.launch

/** May the user change their interface settings at all (`settings.interface`, auth.md rule 23)? */
fun canChangeSettings(): Boolean = Auth.can("settings.interface")

/**
 * Save an interface-settings change (`PATCH /me/settings`, a merge patch; name fields to reset in [clear]). The
 * stored result replaces [MySettings]; a refusal shows the server's reason.
 */
fun saveSettings(
    change: UserSettingsUpdate,
    clear: Set<String> = emptySet(),
    done: (Boolean) -> Unit = {},
) {
    AppScope.launch {
        val ok =
            try {
                MySettings.patch(change, clear)
                toast(t("settings-account.saved", "Saved"), ToastKind.Ok)
                true
            } catch (e: ApiProblem) {
                toast(settingsProblem(e), ToastKind.Error)
                false
            }
        done(ok)
    }
}

/** A refused settings change in words. */
fun settingsProblem(e: ApiProblem): String =
    when (e.code) {
        ApiProblem.PERMISSION_DENIED -> {
            when (e.permission) {
                "chat.system_prompt", "chat.controls" -> {
                    t(
                        "settings-account.denied.prompt",
                        "Your administrator doesn't allow custom system prompts.",
                    )
                }

                "settings.interface" -> {
                    t(
                        "settings-account.denied.interface",
                        "Your administrator manages these settings for your account.",
                    )
                }

                else -> {
                    e.text
                }
            }
        }

        ApiProblem.VALIDATION_FAILED -> {
            e.errors.firstOrNull()?.message ?: e.text
        }

        else -> {
            e.text
        }
    }
