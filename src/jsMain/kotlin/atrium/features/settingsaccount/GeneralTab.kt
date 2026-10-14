package atrium.features.settingsaccount

import atrium.app.Seams
import atrium.app.Shortcuts
import atrium.core.i18n.t
import atrium.core.server.UserSettingsUpdate
import atrium.core.session.ModelCatalog
import atrium.core.session.MySettings
import atrium.core.state.useStore
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.div

/** Settings › General: default model, how Enter behaves, the notification sound (`/me/settings`, auth.md rule 23). */
val GeneralTab =
    FC<Props>("GeneralTab") {
        val settings = useStore(MySettings)
        val catalog = useStore(ModelCatalog)
        val allowed = canChangeSettings()
        if (settings == null || !catalog.loaded) {
            Section {
                title = t("settings-account.general.title", "General")
                Skeleton { lines = 4 }
            }
            return@FC
        }
        val models = catalog.models.filter { !it.hidden }
        val chosen =
            settings.defaultModelIds
                .orEmpty()
                .firstOrNull()
                .orEmpty()
        val serverDefault = (catalog.models.firstOrNull { it.isDefault } ?: models.firstOrNull())
        val sendWithEnter = settings.sendWithEnter ?: true
        div {
            className = cx("settings-account-stack")
            if (!allowed) {
                Notice {
                    kind = NoticeKind.Plain
                    +t("settings-account.general.interface-denied", "Your administrator manages these settings for your account.")
                }
            }
            Section {
                title = t("settings-account.general.chat", "Chat")
                testId = "settings-general-chat"
                div {
                    asDynamic()["data-testid"] = "settings-default-model"
                    SelectField {
                        label = t("settings-account.general.model", "Default model")
                        value = chosen
                        disabled = !allowed
                        hint = t("settings-account.general.model-hint", "New chats start with this model. You can switch in any chat.")
                        options =
                            buildList {
                                add(
                                    SelectOption(
                                        "",
                                        serverDefault?.let {
                                            t("settings-account.general.model-server", "Server default ({name})", "name" to it.name)
                                        } ?: t("settings-account.general.model-server-none", "Server default"),
                                    ),
                                )
                                if (chosen.isNotEmpty() && models.none { it.id == chosen }) {
                                    add(
                                        SelectOption(
                                            chosen,
                                            t(
                                                "settings-account.general.model-missing",
                                                "{id} (not available)",
                                                "id" to chosen,
                                            ),
                                        ),
                                    )
                                }
                                models.forEach { add(SelectOption(it.id, it.name)) }
                            }
                        onChange = { id ->
                            if (id.isEmpty()) {
                                saveSettings(UserSettingsUpdate(), clear = setOf("defaultModelIds"))
                            } else {
                                saveSettings(UserSettingsUpdate(defaultModelIds = listOf(id)))
                            }
                            // A new, empty chat switches to the new default at once.
                            val chat = Seams.conversationStore.state.value
                            if (chat.chatId == null && chat.isEmpty && !chat.isStreaming) {
                                Seams.conversationStore.selectModels(if (id.isEmpty()) listOfNotNull(serverDefault?.id) else listOf(id))
                            }
                        }
                    }
                }
                SettingRow {
                    label = t("settings-account.general.enter", "Send with Enter")
                    description =
                        if (sendWithEnter) {
                            t("settings-account.general.enter-on", "On: Enter sends, Shift+Enter starts a new line.")
                        } else {
                            t(
                                "settings-account.general.enter-off",
                                "Off: {keys} sends, Enter starts a new line.",
                                "keys" to Shortcuts.label("Mod+Enter"),
                            )
                        }
                    Toggle {
                        label = t("settings-account.general.enter", "Send with Enter")
                        hideLabel = true
                        checked = sendWithEnter
                        disabled = !allowed
                        onChange = { on -> saveSettings(UserSettingsUpdate(sendWithEnter = on)) }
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
                        checked = settings.notificationSound ?: false
                        disabled = !allowed
                        onChange = { on -> saveSettings(UserSettingsUpdate(notificationSound = on)) }
                    }
                }
            }
        }
    }
