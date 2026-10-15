package atrium.app

import atrium.core.nav.Location
import atrium.core.server.Me
import atrium.core.server.UserRole
import atrium.features.adminconnectionsmodels.AdminConnectionsModelsFeature
import atrium.features.adminsettings.AdminSettingsFeature
import atrium.features.adminusersgroups.AdminUsersGroupsFeature
import atrium.features.authscreens.AuthScreensFeature
import atrium.features.automations.AutomationsFeature
import atrium.features.calendar.CalendarFeature
import atrium.features.channels.ChannelsFeature
import atrium.features.chatthread.ChatThreadFeature
import atrium.features.composer.ComposerFeature
import atrium.features.evaluations.EvaluationsFeature
import atrium.features.images.ImagesFeature
import atrium.features.knowledge.KnowledgeFeature
import atrium.features.memoriesvoice.MemoriesVoiceFeature
import atrium.features.messagerender.MessageRenderFeature
import atrium.features.notes.NotesFeature
import atrium.features.notifications.NotificationsFeature
import atrium.features.promptstools.PromptsToolsFeature
import atrium.features.settingsaccount.SettingsAccountFeature
import atrium.features.share.ShareFeature
import atrium.features.sidebar.SidebarFeature
import atrium.features.skills.SkillsFeature
import atrium.features.telemetry.TelemetryFeature
import atrium.features.workspacemodels.WorkspaceModelsFeature

/**
 * Every feature, registered once. Feature tasks never edit this file: they fill in their own `<Name>Feature` object.
 * Everything else (routes, sidebar, tabs, commands, shortcuts) is derived from [features].
 */
object Registry {
    val features: List<Feature> =
        listOf(
            ChatThreadFeature,
            MessageRenderFeature,
            ComposerFeature,
            SidebarFeature,
            AuthScreensFeature,
            SettingsAccountFeature,
            ShareFeature,
            KnowledgeFeature,
            NotesFeature,
            WorkspaceModelsFeature,
            PromptsToolsFeature,
            SkillsFeature,
            MemoriesVoiceFeature,
            ImagesFeature,
            AdminUsersGroupsFeature,
            AdminConnectionsModelsFeature,
            AdminSettingsFeature,
            ChannelsFeature,
            CalendarFeature,
            AutomationsFeature,
            NotificationsFeature,
            TelemetryFeature,
            EvaluationsFeature,
        )

    /** Feature routes and the shell's own (settings, admin, workspace, dev kit, licences). */
    val routes: List<RouteDef> by lazy { features.flatMap { it.routes } + Builtins.routes }

    private val routeCandidates by lazy { routes.map { it.path to it } }

    /** The route for [path] and its parameters, or null (404). */
    fun resolve(path: String): Pair<RouteDef, RouteParams>? =
        RouteMatch.best(routeCandidates, path)?.let { (route, params) -> route to RouteParams(params) }

    fun sidebarEntries(
        section: SidebarSection,
        me: Me,
    ): List<SidebarEntry> =
        features
            .flatMap { it.sidebarEntries }
            .filter { it.section == section && allowed(me, it.feature, it.permission) && it.show(me) }
            .filter { section != SidebarSection.Admin || me.role == UserRole.Admin }
            .sortedBy { it.order }

    /** The features' own sidebar tabs [me] may see, after the shell's Chats and Workspace. */
    fun sidebarTabs(me: Me): List<SidebarTab> =
        features
            .flatMap { it.sidebarTabs }
            .filter { allowed(me, it.feature, it.permission) && it.show(me) }
            .sortedBy { it.order }

    fun settingsTabs(me: Me): List<SettingsTab> =
        features
            .flatMap { it.settingsTabs }
            .filter { allowed(me, it.feature, it.permission) && it.show(me) }
            .sortedBy { it.order }

    fun adminTabs(me: Me): List<AdminTab> = features.flatMap { it.adminTabs }.filter { allowed(me, it.feature, null) }.sortedBy { it.order }

    fun commands(me: Me): List<Command> =
        (Builtins.commands + features.flatMap { it.commands })
            .filter { allowed(me, it.feature, it.permission) && it.show(me) }

    val shortcuts: List<Shortcut> by lazy { Builtins.shortcuts + features.flatMap { it.shortcuts } }

    fun topBarItems(location: Location): List<TopBarItem> =
        features.flatMap { it.topBarItems }.filter { it.showOn(location) }.sortedBy { it.order }

    /** [feature] is on for [me] (null: no condition) and [me] has [permission] (null: none needed). */
    fun allowed(
        me: Me,
        feature: String?,
        permission: String?,
    ): Boolean = (feature == null || me.features[feature] == true) && (permission == null || me.permissions[permission] == true)
}
