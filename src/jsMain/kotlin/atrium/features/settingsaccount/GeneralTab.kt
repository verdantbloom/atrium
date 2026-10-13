package atrium.features.settingsaccount

import atrium.app.Seams
import atrium.app.Shortcuts
import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.config.Config
import atrium.core.config.Models
import atrium.core.i18n.t
import atrium.core.settings.UserSettings
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import react.FC
import react.Props
import react.dom.html.ReactHTML.div

/** Save a settings change; it shows at once and is undone (with a message) if the server refuses it. */
fun saveSetting(
    patch: Map<String, JsonElement?>,
    done: () -> Unit = {},
) {
    AppScope.launch {
        try {
            UserSettings.save(patch)
            toast(t("settings-account.saved", "Saved"), ToastKind.Ok)
        } catch (e: ApiError) {
            toast(e.detail, ToastKind.Error)
        }
        done()
    }
}

/** Settings › General: default model, how Enter behaves, notification sound, language. */
val GeneralTab =
    FC<Props>("GeneralTab") {
        val settings = useStore(UserSettings)
        val models = useStore(Models)
        val config = useStore(Config)
        val user = useStore(Session).user ?: return@FC
        val interfaceAllowed = user.can("settings", "interface")
        if (!settings.loaded) {
            Section {
                title = t("settings-account.general.title", "General")
                Skeleton { lines = 4 }
            }
            return@FC
        }
        val ui = settings.ui
        val chosen = UserSettings.defaultModelsOf(ui).firstOrNull().orEmpty()
        val visible = models.filter { !it.isHidden }
        val serverDefault =
            config
                ?.defaultModels
                ?.split(',')
                ?.map { it.trim() }
                ?.firstOrNull { id -> id.isNotEmpty() && models.any { it.id == id } }
                ?: visible.firstOrNull { !it.arena }?.id
        val serverDefaultName = Models.byId(serverDefault)?.name
        div {
            className = cx("settings-account-stack")
            Section {
                title = t("settings-account.general.chat", "Chat")
                testId = "settings-general-chat"
                SelectField {
                    label = t("settings-account.general.model", "Default model")
                    value = chosen
                    hint = t("settings-account.general.model-hint", "New chats start with this model. You can switch in any chat.")
                    options =
                        buildList {
                            add(
                                SelectOption(
                                    "",
                                    if (serverDefaultName != null) {
                                        t("settings-account.general.model-server", "Server default ({name})", "name" to serverDefaultName)
                                    } else {
                                        t("settings-account.general.model-server-none", "Server default")
                                    },
                                ),
                            )
                            if (chosen.isNotEmpty() && models.none { it.id == chosen }) {
                                add(
                                    SelectOption(
                                        chosen,
                                        t("settings-account.general.model-missing", "{id} (not available)", "id" to chosen),
                                    ),
                                )
                            }
                            visible.forEach { add(SelectOption(it.id, it.name)) }
                        }
                    onChange = { id ->
                        saveSetting(mapOf(UserSettings.MODELS to if (id.isEmpty()) null else JsonArray(listOf(JsonPrimitive(id)))))
                        // A new, empty chat switches to the new default at once.
                        val chat = Seams.chatStore.state.value
                        if (chat.chatId == null && chat.isEmpty && !chat.isStreaming) {
                            Seams.chatStore.selectModels(if (id.isEmpty()) listOfNotNull(serverDefault) else listOf(id))
                        }
                    }
                }
                SettingRow {
                    label = t("settings-account.general.enter", "Send with Enter")
                    description =
                        if (UserSettings.sendWithCtrlEnter) {
                            t(
                                "settings-account.general.enter-off",
                                "Off: {keys} sends, Enter starts a new line.",
                                "keys" to Shortcuts.label("Mod+Enter"),
                            )
                        } else {
                            t("settings-account.general.enter-on", "On: Enter sends, Shift+Enter starts a new line.")
                        }
                    Toggle {
                        label = t("settings-account.general.enter", "Send with Enter")
                        hideLabel = true
                        checked = !UserSettings.sendWithCtrlEnter
                        disabled = !interfaceAllowed
                        onChange = { on -> saveSetting(mapOf(UserSettings.CTRL_ENTER_TO_SEND to JsonPrimitive(!on))) }
                    }
                }
                SettingRow {
                    label = t("settings-account.general.sound", "Notification sound")
                    description =
                        t(
                            "settings-account.general.sound-desc",
                            "Play a short chime when a reply finishes while Atrium is in the background.",
                        )
                    Toggle {
                        label = t("settings-account.general.sound", "Notification sound")
                        hideLabel = true
                        checked = UserSettings.notificationSound
                        onChange = { on -> saveSetting(mapOf(UserSettings.NOTIFICATION_SOUND to JsonPrimitive(on))) }
                    }
                }
                if (!interfaceAllowed) {
                    Notice {
                        kind = NoticeKind.Plain
                        +t(
                            "settings-account.general.interface-denied",
                            "Your administrator manages some interface settings for your account.",
                        )
                    }
                }
            }
            Section {
                title = t("settings-account.general.language", "Language")
                testId = "settings-general-language"
                SelectField {
                    label = t("settings-account.general.language", "Language")
                    value = "en"
                    hint = t("settings-account.general.language-hint", "Atrium is in English for now. More languages will follow.")
                    options = listOf(SelectOption("en", "English"))
                    onChange = {}
                }
            }
        }
    }
