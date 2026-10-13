package atrium.features.promptstools

import atrium.app.RouteProps
import atrium.core.api.ApiError
import atrium.core.api.SessionUser
import atrium.core.api.str
import atrium.core.auth.Session
import atrium.core.format.Format
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Spinner
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.id
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import react.FC
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** The tool-server dialog's target: a connection index, or null for a new server. */
private data class Editing(
    val index: Int?,
)

/** Stored Python tools are listed for admins and users who may export tools. */
private fun mayListStored(user: SessionUser) = user.isAdmin || user.can("workspace", "tools_export")

/**
 * Workspace → Tools. Everyone sees the tool servers they may use. Admins also manage the connections (add, edit,
 * check, turn on or off, share, remove). Python tools stored in the database are shown as unsupported.
 */
val ToolsPage =
    FC<RouteProps>("ToolsPage") {
        val user = useStore(Session).user ?: return@FC
        val admin = user.isAdmin
        val (available, setAvailable) = useState<List<ToolEntry>?>(null)
        val (availableError, setAvailableError) = useState<String?>(null)
        val (connections, setConnections) = useState<List<JsonObject>?>(null)
        val (connectionsError, setConnectionsError) = useState<String?>(null)
        val (stored, setStored) = useState<List<StoredTool>>(emptyList())
        val (reload, setReload) = useState(0)
        val (editing, setEditing) = useState<Editing?>(null)
        val (removing, setRemoving) = useState<Int?>(null)
        val (removingStored, setRemovingStored) = useState<StoredTool?>(null)
        val (busy, setBusy) = useState(false)
        val (checks, setChecks) = useState<Map<Int, CheckResult?>>(emptyMap())

        useEffect(reload) {
            try {
                setAvailable(ToolsApi.available())
                setAvailableError(null)
            } catch (e: ApiError) {
                setAvailableError(e.detail)
            }
        }
        useEffect(reload) {
            if (!admin) return@useEffect
            try {
                setConnections(ToolsApi.connections())
                setConnectionsError(null)
            } catch (e: ApiError) {
                setConnectionsError(e.detail)
            }
        }
        useEffect(reload) {
            if (!mayListStored(user)) return@useEffect
            try {
                setStored(ToolsApi.stored())
            } catch (_: ApiError) {
                setStored(emptyList())
            }
        }

        /** Save the whole list (the server stores connections as one setting). */
        suspend fun saveAll(list: List<JsonObject>) {
            setConnections(ToolsApi.saveConnections(list))
            setChecks(emptyMap())
            try {
                setAvailable(ToolsApi.available())
            } catch (e: ApiError) {
                setAvailableError(e.detail)
            }
        }

        fun toggle(
            index: Int,
            on: Boolean,
        ) {
            val list = connections ?: return
            val next = list.mapIndexed { i, c -> if (i == index) ToolServerLogic.withEnabled(c, on) else c }
            setConnections(next)
            AppScope.launch {
                try {
                    saveAll(next)
                    Toasts.show("${ToolServerLogic.displayName(list[index])} is ${if (on) "on" else "off"}", ToastKind.Ok)
                } catch (e: ApiError) {
                    setConnections(list)
                    Toasts.show(e.detail, ToastKind.Error)
                }
            }
        }

        fun check(index: Int) {
            val conn = connections?.getOrNull(index) ?: return
            setChecks { it + (index to null) }
            AppScope.launch {
                val result = checkConnection(conn)
                setChecks { it + (index to result) }
            }
        }

        div {
            className = cx("ui-page", "prompts-tools-page")
            asDynamic()["data-testid"] = "tools-page"
            div {
                className = cx("ui-page-head", "prompts-tools-head")
                div {
                    className = cx("prompts-tools-heading")
                    h1 {
                        className = cx("ui-page-title")
                        +"Tools"
                    }
                    p {
                        className = cx("ui-page-sub")
                        +"Tool servers let models take actions, like looking something up. Turn them on per chat in the composer."
                    }
                }
                if (admin) {
                    Button {
                        variant = ButtonVariant.Primary
                        icon = IconName.Plus
                        testId = "tools-add"
                        disabled = connections == null
                        onClick = { setEditing(Editing(null)) }
                        +"Add tool server"
                    }
                }
            }

            if (admin) {
                section {
                    className = cx("prompts-tools-section")
                    ariaLabelledBy = id("tools-servers-title")
                    h2 {
                        id = id("tools-servers-title")
                        className = cx("prompts-tools-section-title")
                        +"Tool servers"
                    }
                    when {
                        connectionsError != null -> {
                            Notice {
                                kind = NoticeKind.Error
                                +"Couldn't load the tool servers: $connectionsError"
                            }
                            div {
                                className = cx("prompts-tools-actions")
                                Button {
                                    variant = ButtonVariant.Secondary
                                    size = ButtonSize.Sm
                                    icon = IconName.Refresh
                                    onClick = { setReload(reload + 1) }
                                    +"Try again"
                                }
                            }
                        }

                        connections == null -> {
                            Skeleton { lines = 3 }
                        }

                        connections.isEmpty() -> {
                            EmptyState {
                                icon = IconName.Plug
                                title = "No tool servers yet"
                                body = "Add an OpenAPI or MCP server. Its tools become available to the people you share it with."
                                Button {
                                    variant = ButtonVariant.Primary
                                    icon = IconName.Plus
                                    onClick = { setEditing(Editing(null)) }
                                    +"Add tool server"
                                }
                            }
                        }

                        else -> {
                            val loadedIds = available.orEmpty().map { it.id }.toSet()
                            ul {
                                className = cx("prompts-tools-list")
                                ariaLabel = "Tool servers"
                                for ((index, conn) in connections.withIndex()) {
                                    val name = ToolServerLogic.displayName(conn)
                                    val enabled = ToolServerLogic.isEnabled(conn)
                                    val mcp = ToolServerLogic.typeOf(conn) == ToolServerLogic.MCP
                                    val toolId = ToolServerLogic.toolId(conn)
                                    val check = checks[index]
                                    li {
                                        key = react.Key("$index:${toolId ?: name}")
                                        className = cx("prompts-tools-row", "prompts-tools-row--off".takeIf { !enabled })
                                        asDynamic()["data-testid"] = "tool-server-row"
                                        div {
                                            className = cx("prompts-tools-row-main")
                                            div {
                                                className = cx("prompts-tools-row-title")
                                                span {
                                                    className = cx("prompts-tools-row-name", "truncate")
                                                    +name
                                                }
                                                Tag {
                                                    tone = TagTone.Muted
                                                    +(if (mcp) "MCP" else "OpenAPI")
                                                }
                                            }
                                            p {
                                                className = cx("prompts-tools-row-preview", "prompts-tools-url")
                                                +listOfNotNull(
                                                    conn["url"].str,
                                                    conn["path"].str?.takeIf { !mcp && it.isNotBlank() },
                                                ).joinToString(" · ")
                                            }
                                            div {
                                                className = cx("prompts-tools-row-meta")
                                                when {
                                                    !enabled -> {
                                                        Tag {
                                                            tone = TagTone.Warn
                                                            +"Off"
                                                        }
                                                    }

                                                    available != null && toolId != null && toolId !in loadedIds -> {
                                                        Tag {
                                                            tone = TagTone.Danger
                                                            +"Not loading"
                                                        }
                                                    }

                                                    available != null && toolId != null -> {
                                                        Tag {
                                                            tone = TagTone.Ok
                                                            +"Ready"
                                                        }
                                                    }

                                                    else -> {}
                                                }
                                                span {
                                                    +listOf(
                                                        "Sign-in: ${ToolServerLogic.authLabel(conn["auth_type"].str ?: "bearer")}",
                                                        AccessLogic.summary(ToolServerLogic.grants(conn)).let {
                                                            if (it ==
                                                                "Private"
                                                            ) {
                                                                "Admins only"
                                                            } else {
                                                                it
                                                            }
                                                        },
                                                    ).joinToString(" · ")
                                                }
                                            }
                                        }
                                        div {
                                            className = cx("prompts-tools-row-actions")
                                            Toggle {
                                                label = "Turn $name on"
                                                hideLabel = true
                                                checked = enabled
                                                onChange = { on -> toggle(index, on) }
                                            }
                                            IconButton {
                                                icon = IconName.Refresh
                                                label = "Check $name"
                                                testId = "tool-server-row-check"
                                                onClick = { check(index) }
                                            }
                                            IconButton {
                                                icon = IconName.Pencil
                                                label = "Edit $name"
                                                testId = "tool-server-edit"
                                                onClick = { setEditing(Editing(index)) }
                                            }
                                            IconButton {
                                                icon = IconName.Trash
                                                label = "Remove $name"
                                                testId = "tool-server-remove"
                                                onClick = { setRemoving(index) }
                                            }
                                        }
                                        if (index in checks) {
                                            div {
                                                className = cx("prompts-tools-row-check")
                                                asDynamic()["data-testid"] = "tool-server-row-result"
                                                when (check) {
                                                    null -> {
                                                        Spinner {
                                                            small = true
                                                            label = "Checking $name"
                                                        }
                                                    }

                                                    is CheckResult.Failed -> {
                                                        Notice {
                                                            kind = NoticeKind.Error
                                                            +"Couldn't connect: ${check.message}"
                                                        }
                                                    }

                                                    is CheckResult.Ok -> {
                                                        p {
                                                            className = cx("prompts-tools-hint")
                                                            +(
                                                                when (check.tools.size) {
                                                                    0 -> "Connected. It offers no tools."
                                                                    1 -> "Connected. 1 tool:"
                                                                    else -> "Connected. ${check.tools.size} tools:"
                                                                }
                                                            )
                                                        }
                                                        ToolSpecList { tools = check.tools }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!admin) {
                section {
                    className = cx("prompts-tools-section")
                    ariaLabelledBy = id("tools-available-title")
                    h2 {
                        id = id("tools-available-title")
                        className = cx("prompts-tools-section-title")
                        +"Available to you"
                    }
                    when {
                        availableError != null -> {
                            Notice {
                                kind = NoticeKind.Error
                                +"Couldn't load your tools: $availableError"
                            }
                        }

                        available == null -> {
                            Skeleton { lines = 3 }
                        }

                        available.isEmpty() -> {
                            EmptyState {
                                icon = IconName.Plug
                                title = "No tools yet"
                                body = "An administrator adds tool servers and shares them with you."
                            }
                        }

                        else -> {
                            ul {
                                className = cx("prompts-tools-list")
                                ariaLabel = "Available tools"
                                for (tool in available) {
                                    li {
                                        key = react.Key(tool.id)
                                        className = cx("prompts-tools-row")
                                        asDynamic()["data-testid"] = "tool-row"
                                        span {
                                            className = cx("prompts-tools-row-icon")
                                            Icon { name = IconName.Plug }
                                        }
                                        div {
                                            className = cx("prompts-tools-row-main")
                                            div {
                                                className = cx("prompts-tools-row-title")
                                                span {
                                                    className = cx("prompts-tools-row-name", "truncate")
                                                    +tool.name
                                                }
                                                Tag {
                                                    tone = TagTone.Muted
                                                    +(if (tool.isMcp) "MCP" else "OpenAPI")
                                                }
                                                if (tool.authenticated == false) {
                                                    Tag {
                                                        tone = TagTone.Warn
                                                        +"Sign-in needed"
                                                    }
                                                }
                                            }
                                            tool.description?.let {
                                                p {
                                                    className = cx("prompts-tools-row-preview")
                                                    +it
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            p {
                                className = cx("prompts-tools-hint")
                                +"Tool servers are added by an administrator."
                            }
                        }
                    }
                }
            }

            if (stored.isNotEmpty()) {
                section {
                    className = cx("prompts-tools-section")
                    ariaLabelledBy = id("tools-python-title")
                    asDynamic()["data-testid"] = "tools-python"
                    h2 {
                        id = id("tools-python-title")
                        className = cx("prompts-tools-section-title")
                        +"Python tools"
                    }
                    Notice {
                        kind = NoticeKind.Warn
                        +(
                            "Atrium's server can't run Python tools. These were saved earlier and do nothing in chats. " +
                                "Use an OpenAPI or MCP tool server instead."
                        )
                    }
                    ul {
                        className = cx("prompts-tools-list")
                        ariaLabel = "Python tools"
                        for (tool in stored) {
                            val canDelete = admin || tool.userId == user.id
                            li {
                                key = react.Key(tool.id)
                                className = cx("prompts-tools-row", "prompts-tools-row--off")
                                asDynamic()["data-testid"] = "python-tool-row"
                                div {
                                    className = cx("prompts-tools-row-main")
                                    div {
                                        className = cx("prompts-tools-row-title")
                                        span {
                                            className = cx("prompts-tools-row-name", "truncate")
                                            +tool.name.ifBlank { tool.id }
                                        }
                                        Tag {
                                            tone = TagTone.Warn
                                            +"Not supported"
                                        }
                                    }
                                    p {
                                        className = cx("prompts-tools-row-preview")
                                        +listOfNotNull(
                                            tool.description,
                                            "id ${tool.id}",
                                            "saved ${Format.age(tool.updatedAt)}",
                                        ).joinToString(" · ")
                                    }
                                }
                                if (canDelete) {
                                    div {
                                        className = cx("prompts-tools-row-actions")
                                        IconButton {
                                            icon = IconName.Trash
                                            label = "Delete ${tool.name.ifBlank { tool.id }}"
                                            testId = "python-tool-delete"
                                            onClick = { setRemovingStored(tool) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val current = connections
        if (editing != null && current != null) {
            ToolServerDialog {
                key = react.Key("tool-server-${editing.index ?: "new"}")
                open = true
                original = editing.index?.let { current.getOrNull(it) }
                others = current.filterIndexed { i, _ -> i != editing.index }
                onClose = { setEditing(null) }
                onSave = { conn ->
                    val next =
                        if (editing.index == null) current + conn else current.mapIndexed { i, c -> if (i == editing.index) conn else c }
                    saveAll(next)
                    setEditing(null)
                    Toasts.show(if (editing.index == null) "Tool server added" else "Tool server saved", ToastKind.Ok)
                }
            }
        }

        ConfirmDialog {
            open = removing != null
            title = "Remove tool server?"
            message =
                "\"${removing?.let { connections?.getOrNull(it) }?.let { ToolServerLogic.displayName(it) }}\" and its tools stop " +
                "working in every chat and model that uses them."
            confirmLabel = "Remove"
            danger = true
            this.busy = busy
            onCancel = { setRemoving(null) }
            onConfirm = {
                val index = removing
                val list = connections
                if (index != null && list != null && !busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            saveAll(list.filterIndexed { i, _ -> i != index })
                            setRemoving(null)
                            Toasts.show("Tool server removed", ToastKind.Ok)
                        } catch (e: ApiError) {
                            Toasts.show(e.detail, ToastKind.Error)
                        } finally {
                            setBusy(false)
                        }
                    }
                }
            }
        }

        ConfirmDialog {
            open = removingStored != null
            title = "Delete Python tool"
            message = "\"${removingStored?.name}\" will be deleted from the server."
            confirmLabel = "Delete"
            danger = true
            this.busy = busy
            onCancel = { setRemovingStored(null) }
            onConfirm = {
                val tool = removingStored
                if (tool != null && !busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            ToolsApi.deleteStored(tool.id)
                            setRemovingStored(null)
                            setStored { list -> list.filterNot { it.id == tool.id } }
                            Toasts.show("Python tool deleted", ToastKind.Ok)
                        } catch (e: ApiError) {
                            Toasts.show(e.detail, ToastKind.Error)
                        } finally {
                            setBusy(false)
                        }
                    }
                }
            }
        }
    }
