package atrium.features.telemetry

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.server.UsageMine
import atrium.core.session.ModelCatalog
import atrium.core.state.useStore
import atrium.core.ui.LoadFailed
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.caption
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.table
import react.dom.html.ReactHTML.tbody
import react.dom.html.ReactHTML.td
import react.dom.html.ReactHTML.th
import react.dom.html.ReactHTML.thead
import react.dom.html.ReactHTML.tr
import react.useState

private val MY_RANGES = listOf(7 to "Last 7 days", 30 to "Last 30 days", 90 to "Last 90 days")

/** The two series of the daily chart, in the first two categorical slots. */
internal fun myUsageSeries(m: UsageMine): List<ChartSeries> =
    listOf(
        ChartSeries("input", "Input tokens", slotColor(0), m.daily.map { it.inputTokens.toDouble() }, m.totals.inputTokens.toDouble()),
        ChartSeries("output", "Output tokens", slotColor(1), m.daily.map { it.outputTokens.toDouble() }, m.totals.outputTokens.toDouble()),
    )

/** Settings › My usage (`GET /me/usage`, rule 9): the caller's tokens per day and per model; costs when shown. */
val MyUsageTab =
    FC<Props>("MyUsageTab") {
        val catalog = useStore(ModelCatalog)
        val (days, setDays) = useState(30)
        val (attempt, setAttempt) = useState(0)
        val range = Ranges.days(days)
        val mine =
            useLoaded<UsageMine>(days, attempt) {
                Server.telemetry.getMyUsage(from = range.from, to = range.to)
            }
        div {
            className = cx("telemetry-settings")
            asDynamic()["data-testid"] = "my-usage"
            section {
                className = cx("telemetry-section")
                div {
                    className = cx("telemetry-card-head")
                    h2 {
                        className = cx("telemetry-section-title")
                        +t("telemetry.mine.title", "Your usage")
                    }
                    div {
                        className = cx("telemetry-filter")
                        asDynamic()["data-testid"] = "my-usage-range"
                        SelectField {
                            label = t("telemetry.range", "Date range")
                            value = days.toString()
                            inputId = "telemetry-my-range"
                            options = MY_RANGES.map { SelectOption(it.first.toString(), it.second) }
                            onChange = { setDays(it.toIntOrNull() ?: 30) }
                        }
                    }
                }
                p {
                    className = cx("telemetry-section-desc")
                    +t(
                        "telemetry.mine.desc",
                        "Requests and tokens of your chats, tasks and tools, per UTC day. New usage appears within about five minutes.",
                    )
                }
                val m = mine.data
                val e = mine.error
                when {
                    e != null && e.code == ApiProblem.FEATURE_DISABLED -> {
                        Notice {
                            kind = NoticeKind.Plain
                            +t("telemetry.mine.off", "Your administrator doesn't show usage to users.")
                        }
                    }

                    e != null && m == null -> {
                        LoadFailed {
                            message = e.text
                            onRetry = { setAttempt(attempt + 1) }
                        }
                    }

                    m == null -> {
                        Skeleton { lines = 5 }
                    }

                    else -> {
                        val showCost = m.totals.costMicros != null || m.models.any { it.costMicros != null }
                        div {
                            className = cx("telemetry-tiles", if (mine.loading) "telemetry-stale" else null)
                            asDynamic()["data-testid"] = "my-usage-totals"
                            StatTile {
                                label = t("telemetry.requests", "Requests")
                                value = UsageFormat.exact(m.totals.requests)
                                testId = "my-tile-requests"
                            }
                            StatTile {
                                label = t("telemetry.input", "Input tokens")
                                value = UsageFormat.exact(m.totals.inputTokens)
                                testId = "my-tile-input"
                            }
                            StatTile {
                                label = t("telemetry.output", "Output tokens")
                                value = UsageFormat.exact(m.totals.outputTokens)
                                sub =
                                    if (m.totals.reasoningTokens > 0) {
                                        t(
                                            "telemetry.reasoning",
                                            "{n} of them reasoning",
                                            "n" to UsageFormat.exact(m.totals.reasoningTokens),
                                        )
                                    } else {
                                        null
                                    }
                                testId = "my-tile-output"
                            }
                            if (showCost) {
                                StatTile {
                                    label = t("telemetry.cost", "Estimated cost")
                                    value = UsageFormat.cost(m.totals.costMicros, m.currency)
                                    testId = "my-tile-cost"
                                }
                            }
                        }
                        div {
                            className = cx(if (mine.loading) "telemetry-stale" else null)
                            TimeChart {
                                buckets = m.daily.map { "${it.day}T00:00:00Z" }
                                interval = "day"
                                title = t("telemetry.mine.chart", "Your tokens per day")
                                columns = true
                                series = myUsageSeries(m)
                                testId = "my-usage-chart"
                                format = { v -> if (v == null) "–" else UsageFormat.exact(v.toLong()) }
                                tick = { v -> UsageFormat.count(v.toLong()) }
                            }
                        }
                        if (m.models.isEmpty()) {
                            p {
                                className = cx("telemetry-empty")
                                asDynamic()["data-testid"] = "my-usage-empty"
                                +t("telemetry.mine.none", "No usage in this range yet.")
                            }
                        } else {
                            div {
                                className = cx("telemetry-table-wrap")
                                table {
                                    className = cx("telemetry-table")
                                    asDynamic()["data-testid"] = "my-usage-models"
                                    caption {
                                        className = cx("sr-only")
                                        +t("telemetry.mine.per-model", "Your usage per model")
                                    }
                                    thead {
                                        tr {
                                            val heads =
                                                listOf("Model", "Requests", "Input tokens", "Output tokens") +
                                                    if (showCost) listOf("Cost") else emptyList()
                                            for (h in heads) {
                                                th {
                                                    key = react.Key(h)
                                                    scope = "col"
                                                    if (h != "Model") className = cx("telemetry-num")
                                                    +h
                                                }
                                            }
                                        }
                                    }
                                    tbody {
                                        for (row in m.models) {
                                            tr {
                                                key = react.Key(row.modelId)
                                                asDynamic()["data-testid"] = "my-usage-model"
                                                th {
                                                    scope = "row"
                                                    className = cx("telemetry-name")
                                                    +(catalog.models.firstOrNull { it.id == row.modelId }?.name ?: row.modelId)
                                                }
                                                td {
                                                    className = cx("telemetry-num")
                                                    +UsageFormat.exact(row.requests)
                                                }
                                                td {
                                                    className = cx("telemetry-num")
                                                    +UsageFormat.exact(row.inputTokens)
                                                }
                                                td {
                                                    className = cx("telemetry-num")
                                                    +UsageFormat.exact(row.outputTokens)
                                                }
                                                if (showCost) {
                                                    td {
                                                        className = cx("telemetry-num")
                                                        +UsageFormat.cost(row.costMicros, m.currency)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        div {
                            className = cx("telemetry-conv-section", "telemetry-conv-mine")
                            MyConversations { this.days = days }
                        }
                    }
                }
            }
        }
    }
