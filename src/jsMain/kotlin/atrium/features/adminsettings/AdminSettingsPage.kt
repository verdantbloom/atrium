package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.state.useStore
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.TabItem
import atrium.core.ui.Tabs
import atrium.core.ui.cx
import atrium.core.ui.id
import atrium.core.ui.role
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.p
import react.useState

/** One section of the admin settings page; the page lists them by [order]. */
class SettingsSection(
    val id: String,
    val label: String,
    val component: FC<Props>,
    val keywords: List<String> = emptyList(),
    val order: Int = 100,
)

/** The page's own sections (general, sign-in, interface, ...); the service sections are in [KNOB_SECTIONS]. */
val CORE_SECTIONS: List<SettingsSection> by lazy {
    listOf(
        SettingsSection("general", "General", GeneralSection, listOf("name", "url", "features", "language"), order = 10),
        SettingsSection("auth", "Sign-in", AuthSection, listOf("signup", "ldap", "oauth", "sso", "trusted header", "sessions"), order = 20),
        SettingsSection("interface", "Interface", InterfaceSection, listOf("suggestions", "prompts", "defaults"), order = 80),
        SettingsSection("banners", "Banners", BannersSection, listOf("announcement", "maintenance", "notice"), order = 82),
        SettingsSection("webhooks", "Webhooks", WebhooksSection, listOf("events", "deliveries", "signature"), order = 85),
        SettingsSection("backup", "Backup", DatabaseSection, listOf("export", "import", "restore", "database", "download"), order = 90),
        SettingsSection("audit", "Audit log", AuditSection, listOf("audit", "history", "who changed"), order = 95),
    )
}

val SECTIONS: List<SettingsSection> by lazy { (CORE_SECTIONS + KNOB_SECTIONS).sortedBy { it.order } }

/** The page URL of a section (`general` is the bare page). */
fun sectionPath(id: String): String = if (id == "general") "/admin/settings" else "/admin/settings?section=$id"

/** The section a location points at (unknown or missing = the first). */
fun sectionOf(query: String?): SettingsSection = SECTIONS.firstOrNull { it.id == query } ?: SECTIONS.first()

/**
 * `/admin/settings[?section=<id>]`: the server-wide settings, one tab per area. Leaving a section with unsaved
 * changes asks first.
 */
val AdminSettingsPage =
    FC<Props>("AdminSettingsPage") {
        val location = useStore(Nav)
        val current = sectionOf(location.query("section"))
        val (pending, setPending) = useState<String?>(null)

        div {
            className = cx("admin-settings-page")
            asDynamic()["data-testid"] = "admin-settings"
            div {
                className = cx("admin-settings-head")
                h1 {
                    className = cx("ui-page-title")
                    +t("admin-settings.title", "Server settings")
                }
                p {
                    className = cx("ui-page-sub")
                    +t("admin-settings.sub", "These apply to everyone who uses this Atrium server.")
                }
            }
            Tabs {
                items = SECTIONS.map { TabItem(it.id, it.label) }
                selected = current.id
                ariaLabel = t("admin-settings.sections", "Settings sections")
                idPrefix = "as"
                extraClass = "admin-settings-tabs"
                onSelect = { next ->
                    if (next != current.id) {
                        if (UnsavedForms.value.isNotEmpty()) setPending(next) else Nav.go(sectionPath(next))
                    }
                }
            }
            div {
                key = react.Key(current.id)
                id = id("as-panel-${current.id}")
                className = cx("admin-settings-panel")
                role = role("tabpanel")
                asDynamic()["aria-labelledby"] = "as-tab-${current.id}"
                asDynamic()["data-testid"] = "as-panel-${current.id}"
                current.component()
            }
            ConfirmDialog {
                open = pending != null
                title = t("admin-settings.leave-title", "Discard unsaved changes?")
                message = t("admin-settings.leave-body", "This section has changes that aren't saved yet. They'll be lost if you leave.")
                confirmLabel = t("admin-settings.leave-confirm", "Discard and leave")
                danger = true
                onCancel = { setPending(null) }
                onConfirm = {
                    val next = pending
                    setPending(null)
                    UnsavedForms.set(emptySet())
                    if (next != null) Nav.go(sectionPath(next))
                }
            }
        }
    }
