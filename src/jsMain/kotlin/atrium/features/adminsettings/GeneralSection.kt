package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.session.Auth
import atrium.core.state.AppScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Props

private val INSTANCE_NAME = path("instanceName")
private val PUBLIC_URL = path("publicUrl")
private val LOCALE = path("defaultLocale")

/** A feature switch of the `general` section (permissions.md §5) with the feature name it controls. */
data class FeatureSwitch(
    val key: String,
    val feature: String,
    val label: String,
    val description: String,
)

/** The feature switches of the `general` section, in the order the page shows them (rule G1). */
val FEATURE_SWITCHES =
    listOf(
        FeatureSwitch("projectsEnabled", "projects", "Projects", "Folders that group chats with shared instructions and files."),
        FeatureSwitch("notesEnabled", "notes", "Notes", "Personal notes, also as a tool in chats."),
        FeatureSwitch("channelsEnabled", "channels", "Channels", "Group conversations between people, with models on call."),
        FeatureSwitch("memoriesEnabled", "memories", "Memories", "Facts the assistant remembers about each person."),
        FeatureSwitch("ratingsEnabled", "ratings", "Message ratings", "Thumbs up and down on replies, for evaluations."),
        FeatureSwitch("calendarEnabled", "calendar", "Calendar", "Personal calendars, events and reminders."),
        FeatureSwitch("automationsEnabled", "automations", "Automations", "Prompts that run on a schedule."),
        FeatureSwitch("userWebhooksEnabled", "user_webhooks", "Personal webhooks", "Let people send their own notifications to a webhook."),
    )

/** Field checks of the General form (rule G1, G2); the server checks the rest (a query in the URL, ...). */
fun checkGeneral(d: JsonObject): FieldErrors =
    buildMap {
        checkLength(d.text(INSTANCE_NAME), "Name", max = 60, min = 1)?.let { put(pathKey(INSTANCE_NAME), it) }
        checkUrl(d.text(PUBLIC_URL))?.let { put(pathKey(PUBLIC_URL), it) }
        checkLocale(d.text(LOCALE))?.let { put(pathKey(LOCALE), it) }
    }

/** Admin › Settings › General: the server's name and address, its default language, and the feature switches. */
val GeneralSection =
    FC<Props>("AdminSettingsGeneral") {
        val form = useSectionForm("general", "general")
        FormFrame {
            this.form = form
            testId = "as-general-form"
            onSave = {
                form.saveSection(::checkGeneral) { _, _ ->
                    // Feature switches change what this admin's own menus show: read /me and /instance again.
                    AppScope.launch {
                        Auth.refreshInstance()
                        Auth.refreshMe()
                    }
                    null
                }
            }
            Section {
                title = t("admin-settings.general.instance", "This server")
                description = t("admin-settings.general.instance-desc", "How Atrium introduces itself, and where people reach it.")
                testId = "as-general-instance"
                FieldGrid {
                    textInput(
                        form,
                        INSTANCE_NAME,
                        t("admin-settings.general.name", "Name"),
                        hint = t("admin-settings.general.name-hint", "Shown in the page title and on the sign-in page."),
                        placeholder = "Atrium",
                    )
                    textInput(
                        form,
                        LOCALE,
                        t("admin-settings.general.locale", "Default language"),
                        hint = t("admin-settings.general.locale-hint", "A language tag such as en or de-CH, for people who chose none."),
                        placeholder = "en",
                    )
                }
                textInput(
                    form,
                    PUBLIC_URL,
                    t("admin-settings.general.url", "Public URL"),
                    hint =
                        t(
                            "admin-settings.general.url-hint",
                            "The address people use, without a query. Used for links in notifications and webhooks and for single sign-on.",
                        ),
                    type = "url",
                    placeholder = "https://atrium.example.com",
                    nullable = true,
                )
            }
            Section {
                title = t("admin-settings.general.features", "Features")
                description =
                    t(
                        "admin-settings.general.features-desc",
                        "Turning a feature off hides it for everyone at once. Its data is kept and comes back when you turn it on again.",
                    )
                testId = "as-general-features"
                for (f in FEATURE_SWITCHES) toggleRow(form, path(f.key), f.label, f.description)
            }
        }
    }
