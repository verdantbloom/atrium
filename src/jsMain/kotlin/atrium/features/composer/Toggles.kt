package atrium.features.composer

import atrium.app.Seams
import atrium.app.TopBarItemProps
import atrium.core.auth.Session
import atrium.core.seams.ComposerController
import atrium.core.state.useStore
import atrium.core.state.useStoreSelect
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Placement
import atrium.core.ui.Popover
import atrium.core.ui.Spinner
import atrium.core.ui.Toggle
import atrium.core.ui.ariaPressed
import atrium.core.ui.cx
import atrium.core.ui.role
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.span
import react.useEffect
import web.dom.Element
import web.html.ButtonType

fun ComposerController.toggleTool(
    id: String,
    on: Boolean,
) = updateOptions { o -> o.copy(toolIds = if (on) (o.toolIds - id) + id else o.toolIds - id) }

external interface OptionsPanelProps : Props {
    var controller: ComposerController
    var open: Boolean
    var onClose: () -> Unit
    var anchor: Element?
    var toggles: List<FeatureToggle>

    /** Insert `#` to pick knowledge (closes the panel); null hides the action. */
    var onKnowledge: (() -> Unit)?
}

/** The "Tools and features" panel: feature switches, tools, and the knowledge picker. */
val OptionsPanel =
    FC<OptionsPanelProps>("OptionsPanel") { props ->
        val state = useStore(props.controller)
        val tools = useStore(ToolCache)
        useEffect(props.open) { if (props.open) ToolCache.refresh() }
        Popover {
            open = props.open
            onClose = props.onClose
            anchor = props.anchor
            placement = Placement.TopStart
            ariaLabel = "Tools and features"
            extraClass = "composer-options"
            div {
                className = cx("composer-options-body")
                asDynamic()["data-testid"] = "composer-options"
                if (props.toggles.isNotEmpty()) {
                    div {
                        className = cx("ui-section-label")
                        +"Features"
                    }
                    for (t in props.toggles) {
                        div {
                            key = react.Key(t.feature)
                            className = cx("composer-options-row")
                            Toggle {
                                label = t.label
                                checked = t.feature in state.options.features
                                onChange = { on -> props.controller.setFeature(t.feature, on) }
                            }
                        }
                    }
                }
                val list = tools.items.orEmpty()
                if (list.isNotEmpty() || tools.loading) {
                    div {
                        className = cx("ui-section-label")
                        +"Tools"
                    }
                    if (list.isEmpty()) Spinner { small = true }
                    for (tool in list) {
                        div {
                            key = react.Key(tool.id)
                            className = cx("composer-options-row")
                            Toggle {
                                label = tool.name
                                checked = tool.id in state.options.toolIds
                                onChange = { on -> props.controller.toggleTool(tool.id, on) }
                            }
                            tool.description?.let {
                                span {
                                    className = cx("composer-options-hint")
                                    +it
                                }
                            }
                        }
                    }
                }
                tools.error?.let {
                    div {
                        className = cx("composer-options-hint")
                        role = role("status")
                        +"Tools unavailable: $it"
                    }
                }
                props.onKnowledge?.let { onKnowledge ->
                    button {
                        type = "button".unsafeCast<ButtonType>()
                        className = cx("composer-options-action")
                        asDynamic()["data-testid"] = "composer-options-knowledge"
                        onClick = {
                            props.onClose()
                            onKnowledge()
                        }
                        Icon { name = IconName.Book }
                        span { +"Add knowledge or files" }
                        span {
                            className = cx("composer-options-key")
                            ariaHidden = true
                            +"#"
                        }
                    }
                }
            }
        }
    }

external interface ActiveTagsProps : Props {
    var controller: ComposerController
    var toggles: List<FeatureToggle>
}

/** The switched-on features as small tags inside the docked box (click one to switch it off). */
val ActiveTags =
    FC<ActiveTagsProps>("ActiveTags") { props ->
        val state = useStore(props.controller)
        val on = props.toggles.filter { it.feature in state.options.features }
        val toolCount = state.options.toolIds.size
        if (on.isEmpty() && toolCount == 0) return@FC
        div {
            className = cx("composer-tags")
            for (t in on) {
                button {
                    key = react.Key(t.feature)
                    type = "button".unsafeCast<ButtonType>()
                    className = cx("ui-tag", "composer-tag")
                    ariaLabel = "${t.label}: on. Switch off"
                    onClick = { props.controller.setFeature(t.feature, false) }
                    Icon { name = iconFor(t.feature) }
                    +t.short
                }
            }
            if (toolCount > 0) {
                span {
                    className = cx("ui-tag", "composer-tag")
                    Icon { name = IconName.Plug }
                    +(if (toolCount == 1) "1 tool" else "$toolCount tools")
                }
            }
        }
    }

fun iconFor(feature: String): IconName =
    when (feature) {
        ComposerLogic.WEB_SEARCH -> IconName.Globe
        ComposerLogic.CODE_INTERPRETER -> IconName.Code
        else -> IconName.Spark
    }

/**
 * The top bar's "Temporary" switch (new chats only): a temporary chat is never saved. Hidden without the
 * `chat.temporary` permission; always on (and locked) when the server enforces it.
 */
val TemporaryToggle =
    FC<TopBarItemProps>("TemporaryToggle") {
        val store = Seams.chatStore
        val chat = useStore(store.state)
        val user = useStoreSelect(Session) { it.user }
        val prefs = useStore(ComposerPrefs)
        val allowed = user?.can("chat", "temporary") == true
        val enforced = user != null && !user.isAdmin && user.can("chat", "temporary_enforced")
        val fresh = chat.chatId == null && chat.isEmpty
        useEffect(fresh, enforced, prefs.temporaryByDefault) {
            if (fresh && (enforced || prefs.temporaryByDefault) && !store.state.value.temporary) store.setTemporary(true)
        }
        if (!allowed && !enforced) return@FC
        if (chat.chatId != null) return@FC
        val on = chat.temporary
        button {
            type = "button".unsafeCast<ButtonType>()
            className = cx("composer-temp")
            ariaPressed = ariaPressed(on)
            disabled = enforced || !chat.isEmpty
            title = if (on) "Temporary chat: not saved" else "Start a temporary chat (not saved)"
            ariaLabel = "Temporary chat"
            asDynamic()["data-testid"] = "composer-temporary"
            onClick = { store.setTemporary(!on) }
            Icon { name = IconName.Clock }
            span {
                className = cx("composer-temp-label")
                +"Temporary"
            }
        }
    }
