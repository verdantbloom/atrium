package atrium.features.promptstools

import atrium.app.RouteProps
import atrium.core.js.browser
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.Me
import atrium.core.server.Paging
import atrium.core.server.Server
import atrium.core.server.ToolServer
import atrium.core.server.ToolServerAuthType
import atrium.core.server.ToolServerCheckResult
import atrium.core.server.ToolServerExport
import atrium.core.server.ToolServerKind
import atrium.core.server.ToolServerOAuthStartRequest
import atrium.core.server.ToolServerSignIn
import atrium.core.server.ToolServerStatus
import atrium.core.server.ToolServerToolList
import atrium.core.server.ToolServerUpdate
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Spinner
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.InputType

private enum class ServerOwnership(
    val api: String,
    val label: String,
) {
    All("all", "All servers"),
    Mine("mine", "Mine"),
    Shared("shared", "Shared with me"),
}

private enum class KindFilter(
    val api: ToolServerKind?,
    val label: String,
) {
    Any(null, "OpenAPI and MCP"),
    OpenApi(ToolServerKind.Openapi, "OpenAPI"),
    Mcp(ToolServerKind.Mcp, "MCP"),
}

/** The page the OAuth callback returns to. */
const val TOOLS_PATH = "/workspace/tools"

/**
 * Workspace › Tools: the tool servers the user can use (status, sign-in state, tools), and for owners: turn on or off,
 * check, edit, delete; add, export and import for those allowed. OAuth sign-in starts here and returns here. The list
 * follows `tool_server.changed` / `tool_server.oauth_changed` and reloads after a reconnect.
 */
val ToolsPage =
    FC<RouteProps>("ToolsPage") { props ->
        val me = useStore(Auth).me ?: return@FC
        val (typed, setTyped) = useState("")
        val (query, setQuery) = useState("")
        val (ownership, setOwnership) = useState(ServerOwnership.All)
        val (kindFilter, setKind) = useState(KindFilter.Any)
        val (servers, setServers) = useState<List<ToolServer>?>(null)
        val (loadError, setLoadError) = useState<ApiProblem?>(null)
        val (tick, setTick) = useState(0)
        val (deleting, setDeleting) = useState<ToolServer?>(null)
        val (busy, setBusy) = useState(false)
        val (oauthNote, setOauthNote) = useState<OAuthReturn?>(null)
        val (importNote, setImportNote) = useState<Pair<NoticeKind, List<String>>?>(null)
        val fileInput = useRef<HTMLInputElement>(null)
        val mayCreate = Rights.createToolServers(me)
        val mayImport = Rights.importToolServers(me)
        val mayExport = Rights.exportToolServers(me)
        val refresh = { setTick { it + 1 } }

        // Back from the OAuth callback: show the outcome, reload, and clear the query.
        useEffect(props.location.search) {
            val ret = OAuthReturn.parse { props.location.query(it) } ?: return@useEffect
            setOauthNote(ret)
            Nav.go(TOOLS_PATH, replace = true)
            refresh()
        }

        useEffect(Unit) {
            val offs =
                listOf(
                    Realtime.on(RealtimeEvents.ToolServerChanged) { _, _ -> refresh() },
                    Realtime.on(RealtimeEvents.ToolServerOauthChanged) { _, _ -> refresh() },
                    Realtime.onReconnect { refresh() },
                )
            try {
                awaitCancellation()
            } finally {
                offs.forEach { it() }
            }
        }

        useEffect(typed) {
            val q = typed.trim()
            if (q.isNotEmpty()) delay(250)
            setQuery(if (q.length >= 2) q.take(200) else "")
        }

        useEffect(query, ownership, kindFilter, tick) {
            try {
                val all =
                    Paging.all(maxPages = 20) { c ->
                        Server.tools.listToolServers(
                            cursor = c,
                            limit = 100,
                            q = query.ifEmpty { null },
                            ownership = ownership.api,
                            kind = kindFilter.api,
                        )
                    }
                setServers(all)
                setLoadError(null)
            } catch (e: ApiProblem) {
                setLoadError(e)
            }
        }

        fun export() {
            AppScope.launch {
                try {
                    val file = Server.tools.exportToolServers()
                    downloadJson("atrium-tool-servers", ToolServerExport.serializer(), file)
                    Toasts.show(
                        if (file.items.size == 1) "Exported 1 tool server" else "Exported ${file.items.size} tool servers",
                        ToastKind.Ok,
                    )
                } catch (e: ApiProblem) {
                    Toasts.show(problemText(e, "export tool servers"), ToastKind.Error)
                }
            }
        }

        fun importFile(file: dynamic) {
            setImportNote(null)
            AppScope.launch {
                val export =
                    ToolServerFiles.parse(readFileText(file)).getOrElse {
                        setImportNote(NoticeKind.Error to listOf(it.message ?: "This file can't be imported."))
                        return@launch
                    }
                try {
                    val result = Server.tools.importToolServers(export)
                    setImportNote(NoticeKind.Info to ToolServerFiles.report(export, result))
                    refresh()
                } catch (e: ApiProblem) {
                    val fields = e.fieldMessages()
                    val msg =
                        when {
                            e.code == "tools.server_limit" -> {
                                "Nothing was imported: you would have more tool servers than you may own."
                            }

                            e.code == ApiProblem.VALIDATION_FAILED && fields.isNotEmpty() -> {
                                "Nothing was imported: " + fields.entries.take(3).joinToString("; ") { (f, m) -> "$f: $m" }
                            }

                            else -> {
                                "Nothing was imported: " + problemText(e, "import tool servers")
                            }
                        }
                    setImportNote(NoticeKind.Error to listOf(msg))
                }
            }
        }

        val filtered = query.isNotEmpty() || ownership != ServerOwnership.All || kindFilter != KindFilter.Any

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
                        +"Tool servers let models take actions, like looking up a ticket. Turn them on per chat in the composer."
                    }
                }
                div {
                    className = cx("prompts-tools-actions")
                    if (mayExport) {
                        Button {
                            variant = ButtonVariant.Ghost
                            size = ButtonSize.Sm
                            icon = IconName.Download
                            testId = "tools-export"
                            onClick = { export() }
                            +"Export"
                        }
                    }
                    if (mayImport) {
                        Button {
                            variant = ButtonVariant.Ghost
                            size = ButtonSize.Sm
                            icon = IconName.Upload
                            testId = "tools-import"
                            onClick = { fileInput.current?.click() }
                            +"Import"
                        }
                    }
                    if (mayCreate) {
                        Button {
                            variant = ButtonVariant.Primary
                            size = ButtonSize.Sm
                            icon = IconName.Plus
                            testId = "tools-add"
                            onClick = { Nav.go("/workspace/tools/new") }
                            +"Add tool server"
                        }
                    }
                }
                input {
                    ref = fileInput
                    type = "file".unsafeCast<InputType>()
                    accept = "application/json,.json"
                    className = cx("sr-only")
                    tabIndex = -1
                    ariaHidden = true
                    asDynamic()["data-testid"] = "tools-import-file"
                    onChange = { e ->
                        val f =
                            e.target
                                .asDynamic()
                                .files
                                ?.item(0)
                        e.target.value = ""
                        if (f != null) importFile(f)
                    }
                }
            }
            oauthNote?.let { ret ->
                val name = servers?.firstOrNull { it.id == ret.toolServerId }?.name
                div {
                    className = cx("prompts-tools-banner")
                    asDynamic()["data-testid"] = "tools-oauth-result"
                    asDynamic()["data-connected"] = ret.connected.toString()
                    Notice {
                        kind = if (ret.connected) NoticeKind.Info else NoticeKind.Error
                        +ret.message(name)
                    }
                    IconButton {
                        icon = IconName.Close
                        label = "Dismiss"
                        onClick = { setOauthNote(null) }
                    }
                }
            }
            importNote?.let { (noteKind, lines) ->
                div {
                    className = cx("prompts-tools-banner")
                    asDynamic()["data-testid"] = "tools-import-result"
                    Notice {
                        kind = noteKind
                        div { +lines.first() }
                        if (lines.size > 1) {
                            ul {
                                className = cx("prompts-tools-import-lines")
                                for (l in lines.drop(1)) li { +l }
                            }
                        }
                    }
                    IconButton {
                        icon = IconName.Close
                        label = "Dismiss"
                        onClick = { setImportNote(null) }
                    }
                }
            }
            div {
                className = cx("prompts-tools-toolbar")
                div {
                    className = cx("prompts-tools-search")
                    TextField {
                        label = "Search tool servers"
                        hideLabel = true
                        type = "search"
                        value = typed
                        placeholder = "Search name or description"
                        inputId = "tools-search"
                        autoComplete = "off"
                        hint = if (typed.trim().length == 1) "Type at least 2 characters to search." else null
                        onChange = { setTyped(it) }
                    }
                }
                div {
                    className = cx("prompts-tools-filter")
                    SelectField {
                        label = "Show"
                        hideLabel = true
                        inputId = "tools-ownership"
                        value = ownership.name
                        options = ServerOwnership.entries.map { SelectOption(it.name, it.label) }
                        onChange = { setOwnership(ServerOwnership.valueOf(it)) }
                    }
                }
                div {
                    className = cx("prompts-tools-filter")
                    SelectField {
                        label = "Kind"
                        hideLabel = true
                        inputId = "tools-kind"
                        value = kindFilter.name
                        options = KindFilter.entries.map { SelectOption(it.name, it.label) }
                        onChange = { setKind(KindFilter.valueOf(it)) }
                    }
                }
            }
            when {
                loadError != null && servers == null -> {
                    LoadFailed {
                        message = "Couldn't load the tool servers: ${problemText(loadError, "list tool servers")}"
                        onRetry = { refresh() }
                    }
                }

                servers == null -> {
                    Skeleton { lines = 4 }
                }

                servers.isEmpty() -> {
                    EmptyState {
                        icon = IconName.Plug
                        heading = 2
                        title = if (filtered) "No tool servers match" else "No tool servers yet"
                        body =
                            when {
                                filtered -> "Try other words or clear the filters."
                                mayCreate -> "Add an OpenAPI or MCP server. Its tools become available to the people you share it with."
                                else -> "Tool servers shared with you show up here."
                            }
                        if (!filtered && mayCreate) {
                            Button {
                                variant = ButtonVariant.Primary
                                icon = IconName.Plus
                                onClick = { Nav.go("/workspace/tools/new") }
                                +"Add tool server"
                            }
                        }
                    }
                }

                else -> {
                    ul {
                        className = cx("prompts-tools-list")
                        ariaLabel = "Tool servers"
                        for (s in servers) {
                            ToolServerRow {
                                key = react.Key(s.id)
                                server = s
                                this.me = me
                                onChanged = { updated ->
                                    setServers { list -> list?.map { if (it.id == updated.id) updated else it } }
                                }
                                onRefresh = refresh
                                onDelete = { setDeleting(it) }
                            }
                        }
                    }
                }
            }
            if (!mayCreate && servers != null) {
                p {
                    className = cx("prompts-tools-hint", "prompts-tools-footnote")
                    +"You can use the tool servers shared with you. Adding your own needs an administrator's permission."
                }
            }
        }

        ConfirmDialog {
            open = deleting != null
            title = "Remove tool server?"
            message =
                "${deleting?.name} will be removed for everyone it's shared with, with everyone's sign-ins. " +
                "Chats and models that use it keep working without its tools."
            confirmLabel = "Remove"
            danger = true
            this.busy = busy
            onCancel = { setDeleting(null) }
            onConfirm = {
                val s = deleting
                if (s != null && !busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            Server.tools.deleteToolServer(s.id)
                            setServers { list -> list?.filterNot { it.id == s.id } }
                            Toasts.show("${s.name} removed", ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            Toasts.show(problemText(e, "remove this server"), ToastKind.Error)
                            refresh()
                        } finally {
                            setDeleting(null)
                            setBusy(false)
                        }
                    }
                }
            }
        }
    }

private external interface ToolServerRowProps : Props {
    var server: ToolServer
    var me: Me
    var onChanged: (ToolServer) -> Unit
    var onRefresh: () -> Unit
    var onDelete: (ToolServer) -> Unit
}

/** Start signing in to an OAuth tool server: the browser goes to the authorization server and comes back here. */
fun startSignIn(
    s: ToolServer,
    onError: (String) -> Unit,
) {
    AppScope.launch {
        try {
            val start = Server.tools.startToolServerOAuth(s.id, ToolServerOAuthStartRequest(returnPath = TOOLS_PATH))
            browser.location.assign(start.authorizationUrl)
        } catch (e: ApiProblem) {
            onError(
                when (e.code) {
                    "tools.server_off" -> "${s.name} is turned off."
                    "tools.pkce_unsupported" -> "Can't sign in to ${s.name}: its authorization server doesn't support PKCE."
                    "tools.issuer_mismatch" -> "Can't sign in to ${s.name}: its authorization server isn't the configured one."
                    else -> "Can't sign in to ${s.name}: ${problemText(e, "sign in")}"
                },
            )
        }
    }
}

private val ToolServerRow =
    FC<ToolServerRowProps>("ToolServerRow") { props ->
        val s = props.server
        val owner = ToolServerLogic.isOwner(s)
        val (check, setCheck) = useState<ToolServerCheckResult?>(null)
        val (checking, setChecking) = useState(false)
        val (tools, setTools) = useState<ToolServerToolList?>(null)
        val (toolsOpen, setToolsOpen) = useState(false)
        val (toolsError, setToolsError) = useState<String?>(null)
        val (rowError, setRowError) = useState<String?>(null)
        val (signing, setSigning) = useState(false)

        useEffect(toolsOpen, s.version, s.lastCheckedAt) {
            if (!toolsOpen) return@useEffect
            try {
                setTools(Server.tools.listToolServerTools(s.id))
                setToolsError(null)
            } catch (e: ApiProblem) {
                setToolsError(problemText(e, "see its tools"))
            }
        }

        fun toggle(on: Boolean) {
            props.onChanged(s.copy(enabled = on, status = if (on) s.status else ToolServerStatus.Off))
            AppScope.launch {
                try {
                    props.onChanged(Server.tools.updateToolServer(s.id, ToolServerUpdate(enabled = on), ifMatch = s.version))
                    Toasts.show("${s.name} is ${if (on) "on" else "off"}", ToastKind.Ok)
                } catch (e: ApiProblem) {
                    props.onChanged(s)
                    if (e.code == ApiProblem.VERSION_MISMATCH) {
                        Toasts.show("Someone else changed ${s.name} meanwhile. The list shows their version now.", ToastKind.Error)
                        props.onRefresh()
                    } else {
                        Toasts.show(problemText(e, "change this server"), ToastKind.Error)
                    }
                }
            }
        }

        fun runCheck() {
            setChecking(true)
            setCheck(null)
            AppScope.launch {
                try {
                    setCheck(Server.tools.checkToolServer(s.id))
                    props.onRefresh()
                } catch (e: ApiProblem) {
                    setRowError(problemText(e, "check this server"))
                } finally {
                    setChecking(false)
                }
            }
        }

        fun disconnect() {
            AppScope.launch {
                try {
                    Server.tools.disconnectToolServerOAuth(s.id)
                    Toasts.show("Signed out of ${s.name}", ToastKind.Ok)
                    props.onRefresh()
                } catch (e: ApiProblem) {
                    setRowError(problemText(e, "sign out"))
                }
            }
        }

        li {
            className = cx("prompts-tools-row", "prompts-tools-row--off".takeIf { !s.enabled })
            asDynamic()["data-testid"] = "tool-server-row"
            asDynamic()["data-name"] = s.name
            div {
                className = cx("prompts-tools-row-main")
                div {
                    className = cx("prompts-tools-row-title")
                    if (owner) {
                        Link {
                            to = "/workspace/tools/${s.id}"
                            className = cx("prompts-tools-row-name", "truncate")
                            +s.name
                        }
                    } else {
                        span {
                            className = cx("prompts-tools-row-name", "truncate")
                            +s.name
                        }
                    }
                    Tag {
                        tone = TagTone.Muted
                        +ToolServerLogic.kindLabel(s.kind)
                    }
                }
                s.description?.takeIf { it.isNotBlank() }?.let {
                    p {
                        className = cx("prompts-tools-row-preview")
                        +it
                    }
                }
                div {
                    className = cx("prompts-tools-row-meta")
                    span {
                        asDynamic()["data-testid"] = "tool-server-status"
                        Tag {
                            tone =
                                when (s.status) {
                                    ToolServerStatus.Ready -> TagTone.Ok
                                    ToolServerStatus.NotLoading -> TagTone.Danger
                                    ToolServerStatus.Off -> TagTone.Muted
                                    else -> TagTone.Warn
                                }
                            +ToolServerLogic.statusLabel(s.status)
                        }
                    }
                    ToolServerLogic.signInLabel(s.signIn)?.let { label ->
                        span {
                            asDynamic()["data-testid"] = "tool-server-signin"
                            Tag {
                                tone = if (s.signIn == ToolServerSignIn.Connected) TagTone.Ok else TagTone.Warn
                                +label
                            }
                        }
                    }
                    span {
                        +listOfNotNull(
                            s.owner.name
                                .takeIf { s.owner.id != props.me.id }
                                ?.let { "by $it" },
                            s.toolCount?.let { if (it == 1) "1 tool" else "$it tools" },
                            if (owner) s.access?.let { AccessLogic.summary(it) } else "You can use it",
                        ).joinToString(" · ")
                    }
                }
                if (s.status == ToolServerStatus.NotLoading && s.lastError != null) {
                    p {
                        className = cx("prompts-tools-row-error")
                        asDynamic()["data-testid"] = "tool-server-error"
                        +"Last check failed: ${s.lastError}"
                    }
                }
            }
            div {
                className = cx("prompts-tools-row-actions")
                if (s.authType == ToolServerAuthType.Oauth2 && s.enabled) {
                    if (s.signIn == ToolServerSignIn.Connected) {
                        Button {
                            variant = ButtonVariant.Ghost
                            size = ButtonSize.Sm
                            testId = "tool-server-disconnect"
                            ariaLabel = "Sign out of ${s.name}"
                            onClick = { disconnect() }
                            +"Disconnect"
                        }
                    } else {
                        Button {
                            variant = ButtonVariant.Primary
                            size = ButtonSize.Sm
                            icon = IconName.Lock
                            testId = "tool-server-signin-button"
                            ariaLabel = "Sign in to ${s.name}"
                            loading = signing
                            onClick = {
                                setSigning(true)
                                startSignIn(s) {
                                    setSigning(false)
                                    setRowError(it)
                                }
                            }
                            +"Sign in"
                        }
                    }
                }
                if (owner) {
                    Toggle {
                        label = "Turn ${s.name} on"
                        hideLabel = true
                        checked = s.enabled
                        onChange = { on -> toggle(on) }
                    }
                }
                IconButton {
                    icon = IconName.List
                    label = if (toolsOpen) "Hide the tools of ${s.name}" else "Show the tools of ${s.name}"
                    expanded = toolsOpen
                    testId = "tool-server-tools"
                    onClick = { setToolsOpen(!toolsOpen) }
                }
                if (owner) {
                    IconButton {
                        icon = IconName.Refresh
                        label = "Check the connection to ${s.name}"
                        testId = "tool-server-check"
                        disabled = checking
                        onClick = { runCheck() }
                    }
                    IconButton {
                        icon = IconName.Pencil
                        label = "Edit ${s.name}"
                        testId = "tool-server-edit"
                        onClick = { Nav.go("/workspace/tools/${s.id}") }
                    }
                    IconButton {
                        icon = IconName.Trash
                        label = "Remove ${s.name}"
                        testId = "tool-server-delete"
                        onClick = { props.onDelete(s) }
                    }
                }
            }
            if (checking || check != null || rowError != null || toolsOpen) {
                div {
                    className = cx("prompts-tools-row-check")
                    rowError?.let {
                        Notice {
                            kind = NoticeKind.Error
                            +it
                        }
                    }
                    if (checking) {
                        Spinner {
                            small = true
                            label = "Checking ${s.name}"
                        }
                    }
                    check?.let { r ->
                        CheckResultView {
                            result = r
                            fallbackName = s.name
                        }
                    }
                    if (toolsOpen) {
                        div {
                            asDynamic()["data-testid"] = "tool-server-tools-panel"
                            when {
                                toolsError != null -> {
                                    Notice {
                                        kind = NoticeKind.Error
                                        +"Couldn't load the tools: $toolsError"
                                    }
                                }

                                tools == null -> {
                                    Spinner {
                                        small = true
                                        label = "Loading the tools of ${s.name}"
                                    }
                                }

                                tools.items.isEmpty() -> {
                                    p {
                                        className = cx("prompts-tools-hint")
                                        +(
                                            when {
                                                s.needsSignIn -> "Sign in to see its tools."
                                                owner -> "No tools loaded yet. Check the connection to load them."
                                                else -> "No tools loaded yet."
                                            }
                                        )
                                    }
                                }

                                else -> {
                                    ToolList { items = tools.items }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
