package atrium.app

import atrium.core.api.SessionUser
import atrium.core.nav.Location
import atrium.features.adminconnectionsmodels.AdminConnectionsModelsFeature
import atrium.features.adminsettings.AdminSettingsFeature
import atrium.features.adminusersgroups.AdminUsersGroupsFeature
import atrium.features.authscreens.AuthScreensFeature
import atrium.features.chatthread.ChatThreadFeature
import atrium.features.composer.ComposerFeature
import atrium.features.images.ImagesFeature
import atrium.features.knowledge.KnowledgeFeature
import atrium.features.memoriesvoice.MemoriesVoiceFeature
import atrium.features.messagerender.MessageRenderFeature
import atrium.features.notes.NotesFeature
import atrium.features.promptstools.PromptsToolsFeature
import atrium.features.settingsaccount.SettingsAccountFeature
import atrium.features.share.ShareFeature
import atrium.features.sidebar.SidebarFeature
import atrium.features.workspacemodels.WorkspaceModelsFeature

/**
 * Every feature, registered once by the foundation. Feature tasks never edit this file: they fill in their own
 * `<Name>Feature` object. Everything else (routes, sidebar, tabs, commands, shortcuts) is derived from here.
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
            MemoriesVoiceFeature,
            ImagesFeature,
            AdminUsersGroupsFeature,
            AdminConnectionsModelsFeature,
            AdminSettingsFeature,
        )

    /** Feature routes plus the shell's own (settings, admin, workspace, dev kit, licences). */
    val routes: List<RouteDef> by lazy { features.flatMap { it.routes } + Builtins.routes }

    private val routeCandidates by lazy { routes.map { it.path to it } }

    /** The route for [path] and its parameters, or null (404). */
    fun resolve(path: String): Pair<RouteDef, RouteParams>? =
        RouteMatch.best(routeCandidates, path)?.let { (route, params) -> route to RouteParams(params) }

    fun sidebarEntries(
        section: SidebarSection,
        user: SessionUser,
    ): List<SidebarEntry> =
        features
            .flatMap { it.sidebarEntries }
            .filter { it.section == section && it.visible(user) && (section != SidebarSection.Admin || user.isAdmin) }
            .sortedBy { it.order }

    fun settingsTabs(user: SessionUser): List<SettingsTab> =
        features.flatMap { it.settingsTabs }.filter { it.visible(user) }.sortedBy { it.order }

    val adminTabs: List<AdminTab> by lazy { features.flatMap { it.adminTabs }.sortedBy { it.order } }

    fun commands(user: SessionUser): List<Command> = (Builtins.commands + features.flatMap { it.commands }).filter { it.visible(user) }

    val shortcuts: List<Shortcut> by lazy { Builtins.shortcuts + features.flatMap { it.shortcuts } }

    fun topBarItems(location: Location): List<TopBarItem> =
        features.flatMap { it.topBarItems }.filter { it.showOn(location) }.sortedBy { it.order }
}
