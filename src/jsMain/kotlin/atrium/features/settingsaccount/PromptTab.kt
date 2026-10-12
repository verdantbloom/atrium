package atrium.features.settingsaccount

import atrium.core.auth.Session
import atrium.core.i18n.t
import atrium.core.settings.UserSettings
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.TextArea
import atrium.core.ui.cx
import kotlinx.serialization.json.JsonPrimitive
import react.FC
import react.Props
import react.dom.html.ReactHTML.form
import react.useEffect
import react.useState

/** Settings › System prompt: instructions sent with every chat. */
val PromptTab =
    FC<Props>("PromptTab") {
        val settings = useStore(UserSettings)
        val user = useStore(Session).user ?: return@FC
        val allowed = user.can("chat", "controls") && user.can("chat", "system_prompt")
        val stored = UserSettings.systemPrompt
        val (draft, setDraft) = useState(stored)
        val (busy, setBusy) = useState(false)
        // Follow the stored value (first load, or a save elsewhere) unless the user is editing.
        val (base, setBase) = useState(stored)
        useEffect(stored) {
            if (draft == base) setDraft(stored)
            setBase(stored)
        }

        Section {
            title = t("settings-account.prompt.title", "System prompt")
            description =
                t(
                    "settings-account.prompt.desc",
                    "Instructions the model gets at the start of every chat: tone, language, what to keep in mind about you.",
                )
            testId = "settings-prompt"
            if (!settings.loaded) {
                Skeleton { lines = 4 }
                return@Section
            }
            if (!allowed) {
                Notice {
                    kind = NoticeKind.Plain
                    +t("settings-account.prompt.denied", "Your administrator doesn't allow custom system prompts for your account.")
                }
                return@Section
            }
            form {
                className = cx("settings-account-form")
                asDynamic().noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    setBusy(true)
                    val text = draft.trim()
                    saveSetting(mapOf(UserSettings.SYSTEM to if (text.isEmpty()) null else JsonPrimitive(draft))) { setBusy(false) }
                }
                TextArea {
                    label = t("settings-account.prompt.label", "System prompt")
                    hideLabel = true
                    value = draft
                    rows = 9
                    inputId = "settings-system-prompt"
                    placeholder = t("settings-account.prompt.placeholder", "For example: Answer briefly. Use metric units.")
                    hint = t("settings-account.prompt.hint", "{{USER_NAME}}, {{CURRENT_DATE}} and similar variables are filled in for you.")
                    onChange = { setDraft(it) }
                }
                Actions {
                    if (stored.isNotEmpty()) {
                        Button {
                            variant = ButtonVariant.Ghost
                            disabled = busy
                            testId = "settings-prompt-clear"
                            onClick = {
                                setDraft("")
                                setBusy(true)
                                saveSetting(mapOf(UserSettings.SYSTEM to null)) { setBusy(false) }
                            }
                            +t("settings-account.prompt.clear", "Clear")
                        }
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        submit = true
                        loading = busy
                        disabled = draft == stored
                        testId = "settings-prompt-save"
                        +t("settings-account.prompt.save", "Save")
                    }
                }
            }
        }
    }
