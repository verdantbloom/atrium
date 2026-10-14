package atrium.features.composer

import atrium.core.conversation.DraftController
import atrium.core.server.Model
import atrium.core.session.Auth
import atrium.core.state.useStore
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Placement
import atrium.core.ui.Popover
import atrium.core.ui.Spinner
import atrium.core.ui.Toggle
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

/** Turn a tool on or off for the next message. */
fun DraftController.toggleTool(
    id: String,
    on: Boolean,
) = setToolIds(if (on) (value.toolIds - id) + id else value.toolIds - id)

external interface OptionsPanelProps : Props {
    var controller: DraftController
    var open: Boolean
    var onClose: () -> Unit
    var anchor: Element?
    var switches: List<Switch>
    var model: Model?

    /** Insert `#` to pick knowledge (closes the panel); null hides the action. */
    var onKnowledge: (() -> Unit)?
}

/** The "Tools and features" panel: the switches, the tools the user may turn on, and the knowledge picker. */
val OptionsPanel =
    FC<OptionsPanelProps>("OptionsPanel") { props ->
        val draft = useStore(props.controller)
        val tools = useStore(ToolCache)
        useEffect(props.open, props.model?.id) { if (props.open) ToolCache.refresh(props.model?.id) }
        val list = ComposerLogic.choosableTools(tools.items.orEmpty(), Auth.can("chat.tools"))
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
                if (props.switches.isNotEmpty()) {
                    div {
                        className = cx("ui-section-label")
                        +"Features"
                    }
                    for (sw in props.switches) {
                        div {
                            key = react.Key(sw.name)
                            className = cx("composer-options-row")
                            asDynamic()["data-testid"] = "composer-switch-${sw.name}"
                            Toggle {
                                label = sw.label
                                checked = ComposerLogic.isOn(sw, draft.features, props.model)
                                onChange = { on -> props.controller.setFeatures { ComposerLogic.set(it, sw, on) } }
                            }
                        }
                    }
                }
                if (list.isNotEmpty() || tools.loading) {
                    div {
                        className = cx("ui-section-label")
                        +"Tools"
                    }
                    if (list.isEmpty()) Spinner { small = true }
                    for (tool in list) {
                        val why = ComposerLogic.unavailableText(tool)
                        div {
                            key = react.Key(tool.id)
                            className = cx("composer-options-row", "composer-options-row--off".takeIf { why != null })
                            asDynamic()["data-testid"] = "composer-tool"
                            asDynamic()["data-tool"] = tool.id
                            Toggle {
                                label = tool.name
                                checked = tool.id in draft.toolIds
                                disabled = why != null && tool.id !in draft.toolIds
                                onChange = { on -> props.controller.toggleTool(tool.id, on) }
                            }
                            (why ?: tool.description?.takeIf { it.isNotBlank() })?.let {
                                span {
                                    className = cx("composer-options-hint")
                                    +it
                                }
                            }
                            if (tool.confirm) {
                                span {
                                    className = cx("composer-options-hint")
                                    +"Asks before each use."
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
                        span { +"Add knowledge, files or a web page" }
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
    var controller: DraftController
    var switches: List<Switch>
    var model: Model?
}

/** The switched-on features as small tags inside the docked box (click one to switch it off). */
val ActiveTags =
    FC<ActiveTagsProps>("ActiveTags") { props ->
        val draft = useStore(props.controller)
        val on = props.switches.filter { ComposerLogic.isOn(it, draft.features, props.model) }
        val toolCount = draft.toolIds.size
        if (on.isEmpty() && toolCount == 0) return@FC
        div {
            className = cx("composer-tags")
            for (sw in on) {
                button {
                    key = react.Key(sw.name)
                    type = "button".unsafeCast<ButtonType>()
                    className = cx("ui-tag", "composer-tag")
                    ariaLabel = "${sw.label}: on. Switch off"
                    asDynamic()["data-testid"] = "composer-tag-${sw.name}"
                    onClick = { props.controller.setFeatures { ComposerLogic.set(it, sw, false) } }
                    Icon { name = iconFor(sw) }
                    +sw.short
                }
            }
            if (toolCount > 0) {
                span {
                    className = cx("ui-tag", "composer-tag")
                    asDynamic()["data-testid"] = "composer-tag-tools"
                    Icon { name = IconName.Plug }
                    +(if (toolCount == 1) "1 tool" else "$toolCount tools")
                }
            }
        }
    }

fun iconFor(sw: Switch): IconName =
    when (sw) {
        Switch.WebSearch -> IconName.Globe
        Switch.CodeInterpreter -> IconName.Code
    }
