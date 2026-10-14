package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.server.ApiProblem
import atrium.core.server.Paging
import atrium.core.server.Server
import atrium.core.server.ToolServer
import atrium.core.server.ToolServerCheckResult
import atrium.core.server.ToolServerStatus
import atrium.core.server.ToolServerUpdate
import atrium.core.state.AppScope
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

val TOOLS_RULES =
    listOf(
        NumberRule(path("defaultTimeoutSeconds"), "Time limit", min = 1.0, max = 600.0),
        NumberRule(path("toolListCacheSeconds"), "Tool list cache", min = 0.0, max = 86400.0),
        NumberRule(path("maxServersPerUser"), "Servers per person", min = 0.0, max = 1000.0),
    )

/** A tool server's state in a few words. */
fun toolServerStatus(s: ToolServer): Pair<String, TagTone> =
    when (s.status) {
        ToolServerStatus.Off -> "Off" to TagTone.Muted
        ToolServerStatus.Ready -> "Ready" + (s.toolCount?.let { " · $it tools" } ?: "") to TagTone.Ok
        ToolServerStatus.NotLoading -> "Not loading" to TagTone.Danger
        else -> "Not checked yet" to TagTone.Muted
    }

/**
 * Admin › Settings › Tools: the `tools` section (personal tool servers, time limits, caching) and every tool server
 * on this Atrium (MCP and OpenAPI), which admins can check, turn off or remove. Servers are added and edited in
 * Workspace › Tools.
 */
val ToolsSection =
    FC<Props>("AdminSettingsTools") {
        val form = useKnobForm("tools", "tools", TOOLS_RULES)
        div {
            className = cx("admin-settings-stack")
            FormFrame {
                this.form = form
                testId = "as-tools-form"
                onSave = { form.saveKnob() }
                Section {
                    title = t("admin-settings.tools.title", "Tools")
                    description =
                        t("admin-settings.tools.desc", "Tool servers give models actions to take: your own APIs (OpenAPI) and MCP servers.")
                    testId = "as-tools-settings"
                    toggleRow(
                        form,
                        path("personalServersEnabled"),
                        "Personal tool servers",
                        "People with the permission can add their own tool servers (public addresses only).",
                    )
                    FieldGrid {
                        numberInput(form, path("maxServersPerUser"), "Servers per person", hint = "0 to 1000.")
                        numberInput(
                            form,
                            path("defaultTimeoutSeconds"),
                            "Time limit per tool call (seconds)",
                            hint = "1 to 600, when a server sets none.",
                        )
                        numberInput(
                            form,
                            path("toolListCacheSeconds"),
                            "Keep tool lists for (seconds)",
                            hint = "0 to 86400; 0 reads them on every use.",
                        )
                    }
                }
            }
            ToolServersPanel {}
        }
    }

private val ToolServersPanel =
    FC<Props>("AdminSettingsToolServers") {
        val (servers, setServers) = useState<List<ToolServer>?>(null)
        val (problem, setProblem) = useState<ApiProblem?>(null)
        val (reload, setReload) = useState(0)
        val (busy, setBusy) = useState<Set<String>>(emptySet())
        val (checks, setChecks) = useState<Map<String, ToolServerCheckResult>>(emptyMap())
        val (removing, setRemoving) = useState<ToolServer?>(null)

        useEffect(reload) {
            try {
                setServers(Paging.all { c -> Server.tools.listToolServers(cursor = c, limit = 100, sort = "name") })
                setProblem(null)
            } catch (e: ApiProblem) {
                setProblem(e)
            }
        }

        fun act(
            s: ToolServer,
            block: suspend () -> Unit,
        ) {
            setBusy { it + s.id }
            AppScope.launch {
                try {
                    block()
                } catch (e: ApiProblem) {
                    toast(e.text, ToastKind.Error)
                }
                setBusy { it - s.id }
                setReload { it + 1 }
            }
        }

        Section {
            title = t("admin-settings.tools.servers", "Tool servers")
            description = t("admin-settings.tools.servers-desc", "Every tool server on this Atrium, also people's own.")
            testId = "as-tool-servers"
            div {
                className = cx("admin-settings-text")
                +t("admin-settings.tools.add-in-workspace", "Add and edit servers in ")
                Link {
                    to = "/workspace/tools"
                    +t("admin-settings.tools.workspace-link", "Workspace › Tools")
                }
                +"."
            }
            problemNotice(problem, "as-tool-servers-error")
            when {
                servers == null && problem == null -> {
                    Skeleton { lines = 3 }
                }

                servers.isNullOrEmpty() -> {
                    note(t("admin-settings.tools.none", "No tool servers yet."))
                }

                else -> {
                    ul {
                        className = cx("admin-settings-list")
                        for (s in servers) {
                            val (status, tone) = toolServerStatus(s)
                            li {
                                key = react.Key(s.id)
                                className = cx("admin-settings-list-row")
                                asDynamic()["data-testid"] = "as-tool-server"
                                asDynamic()["data-name"] = s.name
                                div {
                                    className = cx("admin-settings-list-main")
                                    div {
                                        className = cx("admin-settings-list-title")
                                        span { +s.name }
                                        Tag {
                                            this.tone = TagTone.Muted
                                            +if (s.kind.value == "mcp") "MCP" else "OpenAPI"
                                        }
                                        Tag {
                                            this.tone = tone
                                            +status
                                        }
                                    }
                                    div {
                                        className = cx("admin-settings-text")
                                        +listOfNotNull(
                                            s.config?.baseUrl,
                                            t("admin-settings.tools.owner", "owner {name}", "name" to s.owner.name),
                                            s.lastError,
                                        ).joinToString(" · ")
                                    }
                                    checks[s.id]?.let { r ->
                                        CheckResult {
                                            lines =
                                                listOf(
                                                    CheckLine(
                                                        t("admin-settings.tools.check", "Check"),
                                                        r.ok,
                                                        if (r.ok) "${r.tools.size} tools, ${r.durationMs} ms" else r.error?.message,
                                                    ),
                                                )
                                            testId = "as-tool-check-${s.id}"
                                        }
                                    }
                                }
                                div {
                                    className = cx("admin-settings-list-actions")
                                    Toggle {
                                        label = t("admin-settings.tools.enabled", "{name} on", "name" to s.name)
                                        hideLabel = true
                                        checked = s.enabled
                                        disabled = s.id in busy
                                        onChange =
                                            { on ->
                                                act(
                                                    s,
                                                ) {
                                                    Server.tools.updateToolServer(
                                                        s.id,
                                                        ToolServerUpdate(enabled = on),
                                                        ifMatch = s.version,
                                                    )
                                                }
                                            }
                                    }
                                    IconButton {
                                        icon = IconName.Refresh
                                        label = t("admin-settings.tools.check-label", "Check {name}", "name" to s.name)
                                        disabled = s.id in busy
                                        onClick = { act(s) { setChecks(checks + (s.id to Server.tools.checkToolServer(s.id))) } }
                                    }
                                    IconButton {
                                        icon = IconName.Trash
                                        label = t("admin-settings.tools.remove-label", "Remove {name}", "name" to s.name)
                                        disabled = s.id in busy
                                        onClick = { setRemoving(s) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        ConfirmDialog {
            open = removing != null
            title = t("admin-settings.tools.remove-title", "Remove {name}?", "name" to (removing?.name ?: ""))
            message = t("admin-settings.tools.remove-body", "Models can't use its tools any more, for everyone it was shared with.")
            confirmLabel = t("admin-settings.remove", "Remove")
            danger = true
            onCancel = { setRemoving(null) }
            onConfirm = {
                val s = removing
                setRemoving(null)
                if (s != null) {
                    act(s) {
                        Server.tools.deleteToolServer(s.id)
                        toast(t("admin-settings.tools.removed", "{name} removed", "name" to s.name), ToastKind.Ok)
                    }
                }
            }
        }
    }
