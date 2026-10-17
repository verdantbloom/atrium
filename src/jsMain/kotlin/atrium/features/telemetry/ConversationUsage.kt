package atrium.features.telemetry

import atrium.app.Seams
import atrium.app.TopBarItemProps
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.server.ChatUsage
import atrium.core.server.ChatUsageSummary
import atrium.core.server.Message
import atrium.core.server.MessageRole
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
import atrium.core.state.useStore
import atrium.core.state.useStoreSelect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.caption
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h3
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.table
import react.dom.html.ReactHTML.tbody
import react.dom.html.ReactHTML.td
import react.dom.html.ReactHTML.th
import react.dom.html.ReactHTML.thead
import react.dom.html.ReactHTML.tr
import react.useState
import web.html.ButtonType

/** Wording of the conversation usage views (features/context-usage.md), unit-tested. */
object ConversationUsageText {
    /** The chip: "18.4k tokens · $0.042"; the cost only when the server sends it, "~" when some calls had no price. */
    fun chip(s: ChatUsageSummary): String {
        val tokens = t("telemetry.conv.tokens", "{n} tokens", "n" to Format.count(s.totalTokens.toLong()))
        val cost = s.costMicros ?: return tokens
        return "$tokens · ${if (s.costComplete) "" else "~"}${Format.cost(cost.toLong(), s.currency)}"
    }

    /** A cost cell: "$0.042", "~$0.042" when incomplete, "–" without a price, null when costs are hidden. */
    fun cost(
        micros: Int?,
        complete: Boolean,
        currency: String?,
    ): String = if (micros == null) "–" else "${if (complete) "" else "~"}${Format.cost(micros.toLong(), currency)}"

    /** The kinds of work a conversation's usage is split into (rule 1). */
    fun kind(kind: String): String =
        when (kind) {
            "chat" -> t("telemetry.conv.kind.chat", "Replies")
            "task" -> t("telemetry.conv.kind.task", "Titles, tags and follow-ups")
            "context_summary" -> t("telemetry.conv.kind.summary", "Summaries of earlier messages")
            "web_search" -> t("telemetry.conv.kind.search", "Web search")
            "tool_call" -> t("telemetry.conv.kind.tools", "Tools")
            "embedding" -> t("telemetry.conv.kind.retrieval", "Retrieval")
            "speech" -> t("telemetry.conv.kind.speech", "Read aloud")
            "transcription" -> t("telemetry.conv.kind.dictation", "Dictation")
            "image" -> t("telemetry.conv.kind.images", "Images")
            else -> kindLabel(kind)
        }

    /** A reply of the open thread by its question: "Reply to “How should I…”", else its place in the list. */
    fun message(
        id: String?,
        index: Int,
        thread: List<Message>,
    ): String {
        if (id == null) return t("telemetry.conv.whole", "The whole chat (titles on request, refreshed summaries)")
        val i = thread.indexOfFirst { it.id == id }
        val question =
            thread
                .getOrNull(i - 1)
                ?.takeIf { it.role == MessageRole.User }
                ?.content
                ?.trim()
        return when {
            !question.isNullOrEmpty() -> {
                val q = if (question.length > 48) question.take(47).trimEnd() + "…" else question
                t("telemetry.conv.reply-to", "Reply to “{q}”", "q" to q)
            }

            i >= 0 -> {
                t("telemetry.conv.reply", "Reply {n}", "n" to (index + 1))
            }

            else -> {
                t("telemetry.conv.reply-other", "Reply {n} (another branch or earlier)", "n" to (index + 1))
            }
        }
    }
}

/**
 * The chat's usage in the top bar ("18.4k tokens · $0.042"), from the chat's `usageSummary`, kept live by
 * `chat.usage.updated`. It opens the conversation's usage panel.
 */
val ChatUsageChip =
    FC<TopBarItemProps>("TelemetryChatUsageChip") {
        val chat = useStoreSelect(Seams.conversationStore.state) { it.chat }
        val (open, setOpen) = useState(false)
        val summary = chat?.usageSummary ?: return@FC
        if (summary.modelCalls == 0 && summary.totalTokens == 0) return@FC
        val text = ConversationUsageText.chip(summary)
        button {
            type = "button".unsafeCast<ButtonType>()
            className = cx("telemetry-chip")
            asDynamic()["data-testid"] = "chat-usage-chip"
            ariaLabel = t("telemetry.conv.chip-label", "Conversation usage: {text}", "text" to text)
            ariaHasPopup = "dialog".unsafeCast<react.dom.aria.AriaHasPopup>()
            ariaExpanded = open
            onClick = { setOpen(true) }
            Icon {
                name = IconName.Chart
                size = 14
            }
            span {
                className = cx("telemetry-chip-text")
                +text
            }
        }
        if (open) {
            ChatUsageDialog {
                chatId = chat.id
                onClose = { setOpen(false) }
            }
        }
    }

private external interface ChatUsageDialogProps : Props {
    var chatId: String
    var onClose: () -> Unit
}

/** The conversation's usage panel (`GET /chats/{id}/usage`), loaded again whenever the running totals change. */
private val ChatUsageDialog =
    FC<ChatUsageDialogProps>("TelemetryChatUsageDialog") { props ->
        val state = useStore(Seams.conversationStore.state)
        val summary = state.chat?.usageSummary
        val (attempt, setAttempt) = useState(0)
        val usage =
            useLoaded<ChatUsage>(props.chatId, summary?.modelCalls, summary?.totalTokens, summary?.costMicros, attempt) {
                Server.telemetry.getChatUsage(props.chatId)
            }
        Modal {
            open = true
            sheet = true
            title = t("telemetry.conv.title", "Conversation usage")
            onClose = props.onClose
            testId = "chat-usage-panel"
            val u = usage.data
            val e = usage.error
            when {
                e != null && u == null -> {
                    LoadFailed {
                        message = e.text
                        onRetry = { setAttempt(attempt + 1) }
                    }
                }

                u == null -> {
                    Skeleton { lines = 6 }
                }

                else -> {
                    ChatUsageBody {
                        this.usage = u
                        stale = usage.loading
                        thread = state.messages
                        onMessage = { id ->
                            props.onClose()
                            Nav.go("/c/${props.chatId}?message=$id")
                        }
                    }
                }
            }
        }
    }

external interface ChatUsageBodyProps : Props {
    var usage: ChatUsage
    var stale: Boolean?

    /** The thread on screen, to name replies by their question (empty: replies are numbered). */
    var thread: List<Message>

    /** Bring a reply into view (null: the rows are not links, e.g. in the admin's read). */
    var onMessage: ((String) -> Unit)?

    /** Admin read path: prices are the admin's to set, so the hint links to them. */
    var adminView: Boolean?
}

/** Totals, a small daily chart, and the usage by model, by kind of work and by reply. */
val ChatUsageBody =
    FC<ChatUsageBodyProps>("TelemetryChatUsageBody") { props ->
        val u = props.usage
        val tt = u.totals
        val cur = u.currency
        val costs = u.costsVisible
        useStore(ModelCatalog)
        useStore(Auth)
        div {
            className = cx("telemetry-conv", "telemetry-stale".takeIf { props.stale == true })
            asDynamic()["data-testid"] = "chat-usage"
            div {
                className = cx("telemetry-tiles")
                StatTile {
                    label = t("telemetry.conv.total", "Tokens")
                    value = UsageFormat.exact(tt.inputTokens + tt.outputTokens)
                    sub =
                        t(
                            "telemetry.conv.in-out",
                            "{in} in · {out} out",
                            "in" to UsageFormat.exact(tt.inputTokens),
                            "out" to UsageFormat.exact(tt.outputTokens),
                        )
                    testId = "conv-tile-tokens"
                }
                StatTile {
                    label = t("telemetry.conv.calls", "Model calls")
                    value = UsageFormat.exact(tt.modelCalls)
                    sub = if (tt.toolCalls > 0) t("telemetry.conv.tool-calls", "{n} tool calls", "n" to tt.toolCalls) else null
                    testId = "conv-tile-calls"
                }
                if (costs) {
                    StatTile {
                        label = t("telemetry.conv.cost", "Cost")
                        value = ConversationUsageText.cost(tt.costMicros, tt.costComplete, cur)
                        sub = if (!tt.costComplete && tt.records > 0) t("telemetry.conv.cost-partial", "some calls have no price") else null
                        testId = "conv-tile-cost"
                    }
                }
            }
            if (costs && !tt.costComplete && tt.modelCalls > 0) {
                div {
                    className = cx("telemetry-conv-note")
                    asDynamic()["data-testid"] = "conv-prices-missing"
                    Notice {
                        kind = NoticeKind.Plain
                        +t(
                            "telemetry.conv.no-price",
                            "Some model calls have no price, so the cost is missing or too low. Prices apply to calls made after they are set.",
                        )
                    }
                    if (Auth.isAdmin) {
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            icon = IconName.Sliders
                            testId = "conv-set-prices"
                            onClick = { Nav.go("/admin/settings?section=usage") }
                            +t("telemetry.conv.set-prices", "Set prices")
                        }
                    }
                }
            }
            if (u.daily.isNotEmpty()) {
                section {
                    className = cx("telemetry-conv-section")
                    TimeChart {
                        buckets = u.daily.map { "${it.day}T00:00:00Z" }
                        interval = "day"
                        title = t("telemetry.conv.chart", "Tokens per day")
                        columns = true
                        series =
                            listOf(
                                ChartSeries(
                                    "input",
                                    t("telemetry.input", "Input tokens"),
                                    slotColor(0),
                                    u.daily.map { it.inputTokens.toDouble() },
                                    tt.inputTokens.toDouble(),
                                ),
                                ChartSeries(
                                    "output",
                                    t("telemetry.output", "Output tokens"),
                                    slotColor(1),
                                    u.daily.map { it.outputTokens.toDouble() },
                                    tt.outputTokens.toDouble(),
                                ),
                            )
                        testId = "conv-daily-chart"
                        format = { v -> if (v == null) "–" else UsageFormat.exact(v.toLong()) }
                        tick = { v -> UsageFormat.count(v.toLong()) }
                    }
                }
            }
            val costHead = if (costs) listOf(t("telemetry.conv.cost", "Cost")) else emptyList()
            val inOut = arrayOf(t("telemetry.conv.in", "In"), t("telemetry.conv.out", "Out"))
            UsageTable {
                heading = t("telemetry.conv.by-model", "By model")
                heads = listOf(t("telemetry.conv.model", "Model"), t("telemetry.conv.calls", "Model calls"), *inOut) + costHead
                testId = "conv-by-model"
                rows =
                    u.byModel.map { r ->
                        UsageRow(
                            key = r.modelId ?: "-",
                            name =
                                r.modelName ?: r.modelId?.let {
                                    ModelCatalog
                                        .byId(
                                            it,
                                        )?.name ?: it
                                } ?: t("telemetry.conv.no-model", "Tools"),
                            cells =
                                listOf(
                                    UsageFormat.exact(r.modelCalls),
                                    UsageFormat.exact(r.inputTokens),
                                    UsageFormat.exact(r.outputTokens),
                                ) +
                                    if (costs) listOf(ConversationUsageText.cost(r.costMicros, r.costComplete, cur)) else emptyList(),
                        )
                    }
            }
            UsageTable {
                heading = t("telemetry.conv.by-kind", "By kind of work")
                heads = listOf(t("telemetry.conv.kind", "Kind"), t("telemetry.conv.calls", "Model calls"), *inOut) + costHead
                testId = "conv-by-kind"
                rows =
                    u.byKind.map { r ->
                        UsageRow(
                            key = r.kind.value,
                            name = ConversationUsageText.kind(r.kind.value),
                            cells =
                                listOf(
                                    UsageFormat.exact(if (r.modelCalls > 0) r.modelCalls else r.toolCalls),
                                    UsageFormat.exact(r.inputTokens),
                                    UsageFormat.exact(r.outputTokens),
                                ) + if (costs) listOf(ConversationUsageText.cost(r.costMicros, r.costComplete, cur)) else emptyList(),
                        )
                    }
            }
            UsageTable {
                heading = t("telemetry.conv.by-message", "By reply")
                heads = listOf(t("telemetry.conv.reply-col", "Reply"), t("telemetry.conv.calls", "Model calls"), *inOut) + costHead
                testId = "conv-by-message"
                onRow = props.onMessage
                rows =
                    u.byMessage.mapIndexed { i, r ->
                        UsageRow(
                            key = r.messageId ?: "chat",
                            name = ConversationUsageText.message(r.messageId, i, props.thread),
                            cells =
                                listOf(
                                    UsageFormat.exact(r.modelCalls),
                                    UsageFormat.exact(r.inputTokens),
                                    UsageFormat.exact(r.outputTokens),
                                ) +
                                    if (costs) listOf(ConversationUsageText.cost(r.costMicros, r.costComplete, cur)) else emptyList(),
                            link = r.messageId,
                        )
                    }
            }
            if (u.firstAt != null) {
                p {
                    className = cx("telemetry-fresh")
                    asDynamic()["data-testid"] = "conv-range"
                    +t(
                        "telemetry.conv.range",
                        "From {from} to {to}. Counts kept records only (older ones go after the retention period).",
                        "from" to Format.dateTime(Format.epochSeconds(u.firstAt)),
                        "to" to Format.dateTime(Format.epochSeconds(u.lastAt)),
                    )
                }
            }
        }
    }

/** One row of a [UsageTable]: a name, its cells, and the reply it opens (if any). */
data class UsageRow(
    val key: String,
    val name: String,
    val cells: List<String>,
    val link: String? = null,
)

external interface UsageTableProps : Props {
    var heading: String
    var heads: List<String>
    var rows: List<UsageRow>
    var testId: String?
    var onRow: ((String) -> Unit)?
}

/** A titled table of usage rows; the first column names the row, the others are numbers. */
val UsageTable =
    FC<UsageTableProps>("TelemetryUsageTable") { props ->
        if (props.rows.isEmpty()) return@FC
        section {
            className = cx("telemetry-conv-section")
            h3 {
                className = cx("ui-section-label")
                +props.heading
            }
            div {
                className = cx("telemetry-table-wrap")
                table {
                    className = cx("telemetry-table")
                    props.testId?.let { asDynamic()["data-testid"] = it }
                    caption {
                        className = cx("sr-only")
                        +props.heading
                    }
                    thead {
                        tr {
                            for ((i, h) in props.heads.withIndex()) {
                                th {
                                    key = react.Key("h$i")
                                    scope = "col"
                                    if (i > 0) className = cx("telemetry-num")
                                    +h
                                }
                            }
                        }
                    }
                    tbody {
                        for (r in props.rows) {
                            tr {
                                key = react.Key(r.key)
                                asDynamic()["data-testid"] = "usage-row"
                                asDynamic()["data-key"] = r.key
                                th {
                                    scope = "row"
                                    className = cx("telemetry-name")
                                    val open = props.onRow
                                    if (r.link != null && open != null) {
                                        button {
                                            type = "button".unsafeCast<ButtonType>()
                                            className = cx("telemetry-link")
                                            asDynamic()["data-testid"] = "usage-row-open"
                                            onClick = { open(r.link) }
                                            +r.name
                                        }
                                    } else {
                                        +r.name
                                    }
                                }
                                for ((i, c) in r.cells.withIndex()) {
                                    td {
                                        key = react.Key("c$i")
                                        className = cx("telemetry-num")
                                        +c
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
