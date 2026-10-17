package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.session.ModelCatalog
import atrium.core.state.useStore
import atrium.core.ui.SelectOption
import atrium.core.ui.cx
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Props
import react.dom.html.ReactHTML.div

private fun summary(vararg k: String) = path("contextSummary", *k)

val SUMMARY_MODEL: Path = summary("model")

val CONVERSATION_RULES =
    listOf(
        NumberRule(summary("triggerPercent"), "Summarise above", min = 10.0, max = 100.0),
        NumberRule(summary("keepRecentTokens"), "Keep recent", min = 0.0, empty = JsonNull),
        NumberRule(summary("maxSummaryTokens"), "Summary length", min = 100.0, max = 8000.0),
        NumberRule(summary("timeoutSeconds"), "Time limit", min = 5.0, max = 600.0),
    )

/** "Default" in the model picker means `null` (the task model, else the reply's model). */
fun finishConversations(d: JsonObject): Pair<JsonObject, FieldErrors> =
    (if (d.text(SUMMARY_MODEL).isBlank()) d.put(SUMMARY_MODEL, JsonNull) else d) to emptyMap()

/**
 * Admin › Settings › Conversations (`runs.contextSummary`, features/context-usage.md rules 19–25): when long
 * conversations are folded into a summary of their older messages, how much stays word for word, and which model
 * writes the summaries.
 */
val ConversationsSection =
    FC<Props>("AdminSettingsConversations") {
        val form = useKnobForm("conversations", "runs", CONVERSATION_RULES)
        val catalog = useStore(ModelCatalog)
        val models =
            listOf(SelectOption("", t("admin-settings.conv.model-default", "Default"))) +
                catalog.models.map { SelectOption(it.id, it.name) }
        div {
            className = cx("admin-settings-stack")
            FormFrame {
                this.form = form
                testId = "as-conversations-form"
                onSave = { form.saveKnob(finish = ::finishConversations) }
                Section {
                    title = t("admin-settings.conv.summaries", "Summaries of older messages")
                    description =
                        t(
                            "admin-settings.conv.summaries-desc",
                            "When a conversation fills the model's context, the oldest messages are folded into a summary instead of being left out. People can turn it off per chat.",
                        )
                    testId = "as-conv-summaries"
                    toggleRow(
                        form,
                        summary("enabled"),
                        "Summarise long conversations",
                        "Off: the oldest messages are left out when a conversation no longer fits.",
                    )
                    FieldGrid {
                        numberInput(
                            form,
                            summary("triggerPercent"),
                            "Summarise above (% of the context)",
                            hint = "10 to 100. The context is the model's window minus what is kept for the reply.",
                        )
                        numberInput(
                            form,
                            summary("keepRecentTokens"),
                            "Keep recent messages word for word (tokens)",
                            hint = "Empty: a quarter of the window. The last two turns always stay.",
                            placeholder = "A quarter of the window",
                        )
                        selectInput(
                            form,
                            SUMMARY_MODEL,
                            "Model that writes summaries",
                            models,
                            hint = "Default: the task model, else the reply's model.",
                        )
                        numberInput(form, summary("maxSummaryTokens"), "Longest summary (tokens)", hint = "100 to 8000.")
                        numberInput(
                            form,
                            summary("timeoutSeconds"),
                            "Time limit per summary (seconds)",
                            hint = "5 to 600. On a timeout the reply leaves the oldest messages out instead.",
                        )
                    }
                }
            }
        }
    }
