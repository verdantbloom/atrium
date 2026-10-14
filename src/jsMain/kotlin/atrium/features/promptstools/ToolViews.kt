package atrium.features.promptstools

import atrium.core.server.ToolServerCheckResult
import atrium.core.server.ToolServerToolInfo
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.details
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.summary
import react.dom.html.ReactHTML.ul

external interface CheckResultViewProps : Props {
    var result: ToolServerCheckResult
    var fallbackName: String
}

/** The outcome of "Check connection": the headline, the error, skipped operations, OAuth discovery, the tools. */
val CheckResultView =
    FC<CheckResultViewProps>("CheckResultView") { props ->
        val r = props.result
        div {
            className = cx("prompts-tools-check")
            asDynamic()["data-testid"] = "tool-check-result"
            asDynamic()["data-ok"] = r.ok.toString()
            Notice {
                kind = if (r.ok) NoticeKind.Info else NoticeKind.Error
                +ToolServerLogic.checkHeadline(r, props.fallbackName)
                r.error?.let { e ->
                    span {
                        className = cx("prompts-tools-muted")
                        +" (${e.code}${e.httpStatus?.let { ", HTTP $it" } ?: ""})"
                    }
                }
            }
            r.spec?.let { s ->
                p {
                    className = cx("prompts-tools-hint")
                    +"OpenAPI ${s.openapiVersion} document${s.title?.let { " \"$it\"" } ?: ""}${s.version?.let { ", version $it" } ?: ""}."
                }
            }
            r.server?.let { s ->
                p {
                    className = cx("prompts-tools-hint")
                    +"MCP protocol ${s.protocolVersion}${s.version?.let { ", server version $it" } ?: ""}."
                }
                s.instructions?.takeIf { it.isNotBlank() }?.let {
                    p {
                        className = cx("prompts-tools-hint")
                        +"The server's instructions: $it"
                    }
                }
            }
            r.oauth?.let { o ->
                p {
                    className = cx("prompts-tools-hint")
                    asDynamic()["data-testid"] = "tool-check-oauth"
                    +"Sign-in through ${o.issuer}"
                    +(if (o.registration == "dynamic") " (Atrium registers itself)" else " (needs a client id from the provider)")
                    if (o.scopesSupported.isNotEmpty()) +"; scopes offered: ${o.scopesSupported.joinToString(" ")}"
                    +"."
                }
            }
            if (r.skippedOperations.isNotEmpty()) {
                div {
                    className = cx("prompts-tools-skipped")
                    asDynamic()["data-testid"] = "tool-check-skipped"
                    p {
                        className = cx("prompts-tools-label")
                        +"Not offered as tools (${r.skippedOperations.size})"
                    }
                    ul {
                        className = cx("prompts-tools-specs")
                        for (s in r.skippedOperations) {
                            li {
                                key = react.Key(s.name)
                                span {
                                    className = cx("prompts-tools-spec-name")
                                    +s.name
                                }
                                span {
                                    className = cx("prompts-tools-muted")
                                    +s.reason
                                }
                            }
                        }
                    }
                }
            }
            if (r.tools.isNotEmpty()) {
                details {
                    className = cx("prompts-tools-check-tools")
                    summary { +"Show the ${r.tools.size} ${if (r.tools.size == 1) "tool" else "tools"}" }
                    ToolList { items = r.tools }
                }
            }
        }
    }

external interface ToolListProps : Props {
    var items: List<ToolServerToolInfo>
}

/** A server's tools: name, method and path (OpenAPI), description, and whether models get it or it asks first. */
val ToolList =
    FC<ToolListProps>("ToolList") { props ->
        ul {
            className = cx("prompts-tools-specs")
            ariaLabel = "Tools"
            asDynamic()["data-testid"] = "tool-list"
            for (t in props.items) {
                li {
                    key = react.Key(t.name)
                    asDynamic()["data-testid"] = "tool-item"
                    asDynamic()["data-name"] = t.name
                    span {
                        className = cx("prompts-tools-spec-name")
                        +t.name
                    }
                    val method = t.method
                    if (method != null && t.path != null) {
                        span {
                            className = cx("prompts-tools-muted")
                            +"${method.uppercase()} ${t.path}"
                        }
                    }
                    if (!t.enabled) {
                        Tag {
                            tone = TagTone.Muted
                            +"Not offered"
                        }
                    }
                    if (t.confirm) {
                        Tag {
                            tone = TagTone.Warn
                            +"Asks first"
                        }
                    }
                    (t.description ?: t.title)?.takeIf { it.isNotBlank() }?.let { d ->
                        span {
                            className = cx("prompts-tools-muted", "prompts-tools-spec-desc")
                            +d
                        }
                    }
                }
            }
        }
    }
