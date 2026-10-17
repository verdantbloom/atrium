package atrium.features.telemetry

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.ChatThreadMessage
import atrium.core.server.ChatUsage
import atrium.core.server.ChatUsageReportPage
import atrium.core.server.ChatUsageReportRow
import atrium.core.server.MessageRole
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.LoadFailed
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.caption
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h3
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.table
import react.dom.html.ReactHTML.tbody
import react.dom.html.ReactHTML.td
import react.dom.html.ReactHTML.th
import react.dom.html.ReactHTML.thead
import react.dom.html.ReactHTML.tr
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.ButtonType
import kotlin.math.round

/** The longest range the conversation reports cover (features/context-usage.md rule 11). */
const val REPORT_MAX_DAYS = 92

/** The report's two orders: most expensive (unpriced calls count as 0) or largest first. */
val REPORT_SORTS = listOf("-cost" to "By cost", "-tokens" to "By tokens")

/** Why [range] can't be asked for in a conversation report, or null. */
fun reportRangeProblem(range: UsageRange?): String? {
    if (range == null) return null
    val days = round((kotlin.js.Date.parse(range.to) - kotlin.js.Date.parse(range.from)) / 86_400_000.0)
    return if (days > REPORT_MAX_DAYS) {
        t("telemetry.conv.range-long", "The conversations report covers at most {n} days. Pick a shorter range.", "n" to REPORT_MAX_DAYS)
    } else {
        null
    }
}

/** A report row's name: its title, or why there is none. */
fun reportTitle(
    row: ChatUsageReportRow,
    titlesShown: Boolean,
): String =
    when {
        row.chatDeleted -> t("telemetry.conv.deleted", "Deleted chat")
        !row.title.isNullOrBlank() -> row.title
        !titlesShown -> t("telemetry.conv.hidden", "Title hidden")
        else -> t("telemetry.conv.untitled", "Untitled chat")
    }

external interface ConversationsTableProps : Props {
    var rows: List<ChatUsageReportRow>
    var currency: String?

    /** Show the owner column (the admin report). */
    var owners: Boolean

    /** Titles are part of the report (own report, or admin chat access on). */
    var titlesShown: Boolean
    var onOpen: ((ChatUsageReportRow) -> Unit)?
    var onOwner: ((ChatUsageReportRow) -> Unit)?
}

/** Conversations by usage: name, owner, models, tokens, cost, last record. */
val ConversationsTable =
    FC<ConversationsTableProps>("TelemetryConversationsTable") { props ->
        useStore(ModelCatalog)
        val costs = props.currency != null
        div {
            className = cx("telemetry-table-wrap")
            table {
                className = cx("telemetry-table", "telemetry-conv-table")
                asDynamic()["data-testid"] = "conv-report"
                caption {
                    className = cx("sr-only")
                    +t("telemetry.conv.report", "Conversations by usage")
                }
                thead {
                    tr {
                        val heads =
                            buildList {
                                add(t("telemetry.conv.chat", "Conversation"))
                                if (props.owners) add(t("telemetry.conv.owner", "Owner"))
                                add(t("telemetry.conv.models", "Models"))
                                add(t("telemetry.conv.total", "Tokens"))
                                if (costs) add(t("telemetry.conv.cost", "Cost"))
                                add(t("telemetry.conv.last", "Last used"))
                            }
                        for ((i, h) in heads.withIndex()) {
                            th {
                                key = react.Key("h$i")
                                scope = "col"
                                if (h == t("telemetry.conv.total", "Tokens") || h == t("telemetry.conv.cost", "Cost")) {
                                    className = cx("telemetry-num")
                                }
                                +h
                            }
                        }
                    }
                }
                tbody {
                    for (r in props.rows) {
                        tr {
                            key = react.Key(r.chatId)
                            asDynamic()["data-testid"] = "conv-report-row"
                            asDynamic()["data-chat-id"] = r.chatId
                            th {
                                scope = "row"
                                className = cx("telemetry-name")
                                val name = reportTitle(r, props.titlesShown)
                                val open = props.onOpen
                                if (open != null && !r.chatDeleted) {
                                    button {
                                        type = "button".unsafeCast<ButtonType>()
                                        className = cx("telemetry-link")
                                        asDynamic()["data-testid"] = "conv-report-open"
                                        onClick = { open(r) }
                                        +name
                                    }
                                } else {
                                    span {
                                        className = cx("telemetry-muted".takeIf { r.chatDeleted })
                                        +name
                                    }
                                }
                            }
                            if (props.owners) {
                                td {
                                    className = cx("telemetry-conv-owner")
                                    val u = r.user
                                    val pick = props.onOwner
                                    when {
                                        u == null -> {
                                            +"–"
                                        }

                                        pick != null -> {
                                            button {
                                                type = "button".unsafeCast<ButtonType>()
                                                className = cx("telemetry-link")
                                                asDynamic()["data-testid"] = "conv-report-owner"
                                                title = t("telemetry.conv.only-owner", "Only {name}'s conversations", "name" to u.name)
                                                onClick = { pick(r) }
                                                +u.name
                                            }
                                        }

                                        else -> {
                                            +u.name
                                        }
                                    }
                                }
                            }
                            td {
                                className = cx("telemetry-conv-models")
                                +r.models.joinToString(", ") { ModelCatalog.byId(it)?.name ?: it }
                            }
                            td {
                                className = cx("telemetry-num")
                                asDynamic()["data-testid"] = "conv-report-tokens"
                                +UsageFormat.exact(r.totals.inputTokens + r.totals.outputTokens)
                            }
                            if (costs) {
                                td {
                                    className = cx("telemetry-num")
                                    asDynamic()["data-testid"] = "conv-report-cost"
                                    +ConversationUsageText.cost(r.totals.costMicros, r.totals.costComplete, props.currency)
                                }
                            }
                            td {
                                className = cx("telemetry-when")
                                +Format.age(Format.epochSeconds(r.lastAt))
                            }
                        }
                    }
                }
            }
        }
    }

/** A report page and its continuation, loaded again from the start when [deps] change. */
private data class ReportState(
    val rows: List<ChatUsageReportRow> = emptyList(),
    val currency: String? = null,
    val cursor: String? = null,
    val loaded: Boolean = false,
    val busy: Boolean = false,
    val error: ApiProblem? = null,
)

private fun useReport(
    vararg deps: Any?,
    enabled: Boolean,
    fetch: suspend (cursor: String?) -> ChatUsageReportPage,
): Pair<ReportState, () -> Unit> {
    val (st, setSt) = useState(ReportState())
    val (more, setMore) = useState(0)
    useEffect(*deps, enabled) {
        if (!enabled) {
            setSt(ReportState(loaded = true))
            return@useEffect
        }
        setSt { it.copy(busy = true) }
        try {
            val page = fetch(null)
            setSt(ReportState(page.items, page.currency, page.nextCursor, loaded = true))
        } catch (e: ApiProblem) {
            setSt { it.copy(busy = false, loaded = true, error = e) }
        }
    }
    useEffect(more) {
        val c = st.cursor
        if (more == 0 || c == null) return@useEffect
        setSt { it.copy(busy = true) }
        try {
            val page = fetch(c)
            setSt { old ->
                val seen = old.rows.map { it.chatId }.toSet()
                old.copy(rows = old.rows + page.items.filter { it.chatId !in seen }, cursor = page.nextCursor, busy = false)
            }
        } catch (e: ApiProblem) {
            setSt { it.copy(busy = false, error = e) }
        }
    }
    return st to { setMore(more + 1) }
}

private external interface ReportFooterProps : Props {
    var hasMore: Boolean
    var busy: Boolean
    var onMore: () -> Unit
}

private val ReportFooter =
    FC<ReportFooterProps>("TelemetryReportFooter") { props ->
        if (!props.hasMore) return@FC
        div {
            className = cx("telemetry-more")
            Button {
                variant = ButtonVariant.Secondary
                size = ButtonSize.Sm
                loading = props.busy
                testId = "conv-report-more"
                onClick = { props.onMore() }
                +t("telemetry.more", "Load more")
            }
        }
    }

private external interface SortPickProps : Props {
    var value: String
    var inputId: String
    var onChange: (String) -> Unit
}

private val SortPick =
    FC<SortPickProps>("TelemetryConvSort") { props ->
        div {
            className = cx("telemetry-filter")
            asDynamic()["data-testid"] = "conv-sort"
            SelectField {
                label = t("telemetry.conv.sort", "Order")
                value = props.value
                inputId = props.inputId
                options = REPORT_SORTS.map { SelectOption(it.first, it.second) }
                onChange = props.onChange
            }
        }
    }

/**
 * Admin › Usage › Conversations (`GET /admin/telemetry/chats`): the most expensive or largest conversations in the
 * range, filtered by user, group and model; a row opens the chat's usage through the audited admin read.
 */
val ConversationsView =
    FC<Props>("TelemetryConversationsView") {
        val f = useStore(UsageFilterStore)
        useStore(Auth)
        val (sort, setSort) = useState("-cost")
        val (open, setOpen) = useState<ChatUsageReportRow?>(null)
        val range = f.range().first
        val tooLong = reportRangeProblem(range)
        val chatAccess = Auth.feature("admin_chat_access")
        val (st, loadMore) =
            useReport(f, sort, enabled = range != null && tooLong == null) { c ->
                Server.telemetry.listChatUsageReport(
                    cursor = c,
                    limit = 25,
                    from = range?.from,
                    to = range?.to,
                    userId = f.user?.id,
                    groupId = f.group,
                    modelId = f.modelIds,
                    sort = sort,
                )
            }
        div {
            className = cx("telemetry-chips")
            SortPick {
                value = sort
                inputId = "telemetry-conv-sort"
                onChange = { setSort(it) }
            }
        }
        if (!chatAccess) {
            p {
                className = cx("telemetry-fresh")
                asDynamic()["data-testid"] = "conv-no-access"
                +t(
                    "telemetry.conv.no-access",
                    "Titles and the usage of single conversations need admin chat access (ATRIUM_ADMIN_CHAT_ACCESS) on the server.",
                )
            }
        }
        when {
            tooLong != null -> {
                Notice {
                    kind = NoticeKind.Warn
                    +tooLong
                }
            }

            st.error != null && st.rows.isEmpty() -> {
                LoadFailed { message = st.error.text }
            }

            !st.loaded -> {
                Skeleton { lines = 5 }
            }

            st.rows.isEmpty() -> {
                p {
                    className = cx("telemetry-empty")
                    asDynamic()["data-testid"] = "conv-report-empty"
                    +t("telemetry.conv.none", "No conversations used models in this range.")
                }
            }

            else -> {
                div {
                    className = cx(if (st.busy) "telemetry-stale" else null)
                    ConversationsTable {
                        rows = st.rows
                        currency = st.currency
                        owners = true
                        titlesShown = chatAccess
                        onOpen = if (chatAccess) ({ r -> setOpen(r) }) else null
                        onOwner = { r ->
                            val u = r.user
                            if (u != null) UsageFilterStore.update { it.copy(user = PickedFilter(u.id, u.name)) }
                        }
                    }
                }
                ReportFooter {
                    hasMore = st.cursor != null
                    busy = st.busy
                    onMore = loadMore
                }
            }
        }
        open?.let { row ->
            AdminChatUsageDialog {
                this.row = row
                onClose = { setOpen(null) }
            }
        }
    }

private external interface AdminChatProps : Props {
    var row: ChatUsageReportRow
    var onClose: () -> Unit
}

/**
 * One conversation for an admin: its usage (`GET /users/{u}/chats/{c}/usage`, audited as `chats.admin_usage_read`)
 * and, on request, its messages read-only (`GET /users/{u}/chats/{c}/thread`, the audited support read).
 */
private val AdminChatUsageDialog =
    FC<AdminChatProps>("TelemetryAdminChatUsage") { props ->
        val row = props.row
        val owner = row.user
        val (reading, setReading) = useState(false)
        val usage =
            useLoaded<ChatUsage>(row.chatId) {
                Server.telemetry.getUserChatUsage(owner?.id ?: "", row.chatId)
            }
        Modal {
            open = true
            sheet = true
            title = reportTitle(row, titlesShown = true)
            onClose = props.onClose
            testId = "admin-chat-usage"
            if (owner != null) {
                p {
                    className = cx("telemetry-fresh")
                    +t("telemetry.conv.of", "{name}'s conversation · opening it is recorded in the audit log.", "name" to owner.name)
                }
            }
            val u = usage.data
            val e = usage.error
            when {
                e != null && u == null -> {
                    LoadFailed { message = e.text }
                }

                u == null -> {
                    Skeleton { lines = 6 }
                }

                else -> {
                    ChatUsageBody {
                        this.usage = u
                        thread = emptyList()
                        onMessage = null
                        adminView = true
                    }
                }
            }
            if (owner != null) {
                div {
                    className = cx("telemetry-conv-section")
                    if (!reading) {
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            testId = "admin-chat-read"
                            onClick = { setReading(true) }
                            +t("telemetry.conv.read", "Read the conversation")
                        }
                    } else {
                        AdminThread {
                            userId = owner.id
                            chatId = row.chatId
                        }
                    }
                }
            }
        }
    }

private external interface AdminThreadProps : Props {
    var userId: String
    var chatId: String
}

/** The active branch's latest messages, read-only (plain text). */
private val AdminThread =
    FC<AdminThreadProps>("TelemetryAdminThread") { props ->
        val thread =
            useLoaded<List<ChatThreadMessage>>(props.chatId) {
                Server.chats.getUserChatThread(props.userId, props.chatId, limit = 50).items
            }
        h3 {
            className = cx("ui-section-label")
            +t("telemetry.conv.messages", "Messages (read-only)")
        }
        val items = thread.data
        val e = thread.error
        when {
            e != null && items == null -> {
                LoadFailed { message = e.text }
            }

            items == null -> {
                Skeleton { lines = 4 }
            }

            items.isEmpty() -> {
                p { +t("telemetry.conv.no-messages", "No messages.") }
            }

            else -> {
                ul {
                    className = cx("telemetry-thread")
                    asDynamic()["data-testid"] = "admin-chat-thread"
                    for (m in items) {
                        li {
                            key = react.Key(m.id)
                            className = cx("telemetry-thread-msg", "telemetry-thread-msg--${m.role.value}")
                            span {
                                className = cx("telemetry-thread-role")
                                +if (m.role == MessageRole.User) {
                                    t("telemetry.conv.user", "User")
                                } else {
                                    ModelCatalog.byId(m.model)?.name ?: m.modelName ?: m.model ?: t("telemetry.conv.reply-col", "Reply")
                                }
                            }
                            div {
                                className = cx("telemetry-thread-text")
                                +m.content
                            }
                        }
                    }
                }
            }
        }
    }

external interface MyConversationsProps : Props {
    var days: Int
}

/** Settings › My usage › Conversations (`GET /me/usage/chats`): the caller's largest or most expensive chats. */
val MyConversations =
    FC<MyConversationsProps>("TelemetryMyConversations") { props ->
        val (sort, setSort) = useState("-tokens")
        val range = Ranges.days(props.days)
        val (st, loadMore) =
            useReport(props.days, sort, enabled = true) { c ->
                Server.telemetry.listMyChatUsage(cursor = c, limit = 20, from = range.from, to = range.to, sort = sort)
            }
        div {
            className = cx("telemetry-card-head")
            h3 {
                className = cx("telemetry-section-title")
                +t("telemetry.conv.mine", "Conversations")
            }
            SortPick {
                value = sort
                inputId = "telemetry-my-conv-sort"
                onChange = { setSort(it) }
            }
        }
        when {
            st.error != null && st.rows.isEmpty() -> {
                LoadFailed { message = st.error.text }
            }

            !st.loaded -> {
                Skeleton { lines = 3 }
            }

            st.rows.isEmpty() -> {
                p {
                    className = cx("telemetry-empty")
                    asDynamic()["data-testid"] = "my-conv-empty"
                    +t("telemetry.conv.mine-none", "None of your conversations used models in this range.")
                }
            }

            else -> {
                div {
                    className = cx(if (st.busy) "telemetry-stale" else null)
                    asDynamic()["data-testid"] = "my-conversations"
                    ConversationsTable {
                        rows = st.rows
                        currency = st.currency
                        owners = false
                        titlesShown = true
                        onOpen = { r -> Nav.go("/c/${r.chatId}") }
                        onOwner = null
                    }
                }
                ReportFooter {
                    hasMore = st.cursor != null
                    busy = st.busy
                    onMore = loadMore
                }
            }
        }
    }
