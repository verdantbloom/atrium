package atrium.features.telemetry

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.server.UsageBreakdown
import atrium.core.server.UsageBreakdownRow
import atrium.core.server.UsageGranularity
import atrium.core.server.UsageMetric
import atrium.core.server.UsageSummary
import atrium.core.server.UsageTimeseries
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.caption
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.table
import react.dom.html.ReactHTML.tbody
import react.dom.html.ReactHTML.td
import react.dom.html.ReactHTML.th
import react.dom.html.ReactHTML.thead
import react.dom.html.ReactHTML.tr
import react.useEffect
import react.useState

/** A request's answer, kept while the next one loads (the view holds its frame instead of flashing). */
data class Loaded<T>(
    val data: T? = null,
    val loading: Boolean = true,
    val error: ApiProblem? = null,
)

/** Load with [fetch] whenever [deps] change; the previous answer stays shown, dimmed, until the new one arrives. */
fun <T> useLoaded(
    vararg deps: Any?,
    fetch: suspend () -> T,
): Loaded<T> {
    val (state, setState) = useState(Loaded<T>())
    useEffect(*deps) {
        setState { it.copy(loading = true) }
        try {
            val data = fetch()
            setState(Loaded(data, loading = false))
        } catch (e: ApiProblem) {
            setState { it.copy(loading = false, error = e) }
        }
    }
    return state
}

internal val METRICS =
    listOf(
        UsageMetric.Requests to "Requests",
        UsageMetric.Tokens to "Tokens",
        UsageMetric.InputTokens to "Input tokens",
        UsageMetric.OutputTokens to "Output tokens",
        UsageMetric.Cost to "Cost",
        UsageMetric.Users to "Active users",
        UsageMetric.Errors to "Errors",
        UsageMetric.AvgDuration to "Average duration",
    )

internal val DIMENSIONS =
    listOf(
        "model" to "Model",
        "user" to "User",
        "group" to "Group",
        "connection" to "Connection",
        "kind" to "Kind",
        "source" to "Source",
    )

private val SORTS =
    listOf(
        "-tokens" to "Most tokens",
        "-requests" to "Most requests",
        "-cost" to "Highest cost",
        "-users" to "Most users",
        "-errors" to "Most errors",
    )

/** "Numbers up to 14:05 UTC (hourly rollups)": how fresh the dashboards are (rule 5, `dataUntil`). */
fun freshness(
    dataUntil: String,
    granularity: UsageGranularity?,
): String {
    val at = Format.epochSeconds(dataUntil)
    val roll =
        when (granularity) {
            UsageGranularity.Hour -> " from hourly rollups"
            UsageGranularity.Day -> " from daily rollups"
            else -> ""
        }
    return if (at <= 0) {
        "No rollup has run yet: new usage appears within about five minutes."
    } else {
        "Numbers up to ${Format.dateTime(at)}$roll. Usage appears within about five minutes; dates are UTC."
    }
}

external interface OverviewProps : Props {
    var refresh: Int
}

/** Admin › Usage › Overview: totals, a chart over time (metric, split) and the top models/users/groups. */
val UsageOverview =
    FC<OverviewProps>("UsageOverview") { props ->
        val f = useStore(UsageFilterStore)
        val (metricId, setMetric) = useState(UsageMetric.Tokens.value)
        val (split, setSplit) = useState("none")
        val (by, setBy) = useState("model")
        val (sort, setSort) = useState("-tokens")
        val (range, rangeProblem) = f.range()
        val metric = UsageMetric(metricId)

        val summary =
            useLoaded<UsageSummary?>(f, props.refresh) {
                val r = range ?: return@useLoaded null
                Server.telemetry.getUsageSummary(
                    from = r.from,
                    to = r.to,
                    modelId = f.modelIds,
                    userId = f.user?.id,
                    groupId = f.group,
                    kind = f.kinds,
                    source = f.sources,
                )
            }
        val series =
            useLoaded<UsageTimeseries?>(f, metricId, split, props.refresh) {
                val r = range ?: return@useLoaded null
                Server.telemetry.getUsageTimeseries(
                    from = r.from,
                    to = r.to,
                    interval = r.interval,
                    metric = metric,
                    groupBy = split,
                    top = if (split == "none") null else 5,
                    modelId = f.modelIds,
                    userId = f.user?.id,
                    groupId = f.group,
                    kind = f.kinds,
                    source = f.sources,
                )
            }
        val breakdown =
            useLoaded<UsageBreakdown?>(f, by, sort, props.refresh) {
                val r = range ?: return@useLoaded null
                Server.telemetry.getUsageBreakdown(
                    by,
                    from = r.from,
                    to = r.to,
                    sort = sort,
                    limit = 10,
                    modelId = f.modelIds,
                    userId = f.user?.id,
                    groupId = f.group,
                    kind = f.kinds,
                    source = f.sources,
                )
            }
        if (rangeProblem != null) return@FC
        val currency = summary.data?.currency ?: "USD"

        summary.data?.let { s ->
            p {
                className = cx("telemetry-fresh")
                asDynamic()["data-testid"] = "usage-fresh"
                asDynamic()["data-granularity"] = s.granularity.value
                +freshness(s.dataUntil, s.granularity)
            }
        }

        // Totals
        section {
            className = cx("telemetry-tiles", if (summary.loading && summary.data != null) "telemetry-stale" else null)
            ariaLabel = t("telemetry.totals", "Totals")
            asDynamic()["data-testid"] = "usage-totals"
            val s = summary.data
            when {
                summary.error != null && s == null -> {
                    LoadFailed {
                        message = summary.error.text
                    }
                }

                s == null -> {
                    Skeleton { lines = 2 }
                }

                else -> {
                    val tt = s.totals
                    StatTile {
                        label = t("telemetry.requests", "Requests")
                        value = UsageFormat.exact(tt.requests)
                        sub =
                            t(
                                "telemetry.requests-sub",
                                "{errors} errors ({rate}) · {cancelled} stopped",
                                "errors" to UsageFormat.exact(tt.errors),
                                "rate" to UsageFormat.percent(tt.errors, tt.requests),
                                "cancelled" to UsageFormat.exact(tt.cancelled),
                            )
                        testId = "tile-requests"
                    }
                    StatTile {
                        label = t("telemetry.tokens", "Tokens")
                        value = UsageFormat.count(tt.inputTokens.toLong() + tt.outputTokens)
                        sub =
                            t(
                                "telemetry.tokens-sub",
                                "{input} in · {output} out",
                                "input" to UsageFormat.count(tt.inputTokens),
                                "output" to UsageFormat.count(tt.outputTokens),
                            )
                        testId = "tile-tokens"
                    }
                    StatTile {
                        label = t("telemetry.cost", "Estimated cost")
                        value = if (tt.costMicros == null) "–" else UsageFormat.cost(tt.costMicros, s.currency)
                        sub =
                            if (tt.costMicros == null) {
                                t("telemetry.cost-none", "No prices match: set them in Settings › Usage")
                            } else {
                                t("telemetry.cost-sub", "From the price table, when recorded")
                            }
                        testId = "tile-cost"
                    }
                    StatTile {
                        label = t("telemetry.active-users", "Active users")
                        value = UsageFormat.exact(tt.activeUsers)
                        sub = t("telemetry.active-users-sub", "People with any usage")
                        testId = "tile-users"
                    }
                    StatTile {
                        label = t("telemetry.duration", "Average duration")
                        value = UsageFormat.duration(tt.avgDurationMs)
                        sub =
                            tt.avgTimeToFirstTokenMs?.let {
                                t("telemetry.ttft", "First token after {ms}", "ms" to UsageFormat.duration(it))
                            }
                        testId = "tile-duration"
                    }
                }
            }
        }

        // Over time
        section {
            className = cx("telemetry-card")
            asDynamic()["data-testid"] = "usage-timeseries"
            div {
                className = cx("telemetry-card-head")
                h2 {
                    className = cx("telemetry-card-title")
                    +t("telemetry.over-time", "Over time")
                }
                div {
                    className = cx("telemetry-card-tools")
                    div {
                        className = cx("telemetry-filter")
                        asDynamic()["data-testid"] = "usage-metric"
                        SelectField {
                            label = t("telemetry.metric", "Show")
                            value = metricId
                            inputId = "telemetry-metric"
                            options = METRICS.map { SelectOption(it.first.value, it.second) }
                            onChange = { setMetric(it) }
                        }
                    }
                    div {
                        className = cx("telemetry-filter")
                        asDynamic()["data-testid"] = "usage-split"
                        SelectField {
                            label = t("telemetry.split", "Split by")
                            value = split
                            inputId = "telemetry-split"
                            options =
                                listOf(SelectOption("none", t("telemetry.no-split", "Nothing"))) +
                                DIMENSIONS.map { SelectOption(it.first, it.second) }
                            onChange = { setSplit(it) }
                        }
                    }
                }
            }
            val ts = series.data
            div {
                className = cx(if (series.loading && ts != null) "telemetry-stale" else null)
                when {
                    series.error != null && ts == null -> {
                        LoadFailed { message = series.error.text }
                    }

                    ts == null -> {
                        Skeleton { height = 230 }
                    }

                    else -> {
                        val dim = ts.groupBy
                        val slots = if (dim == "none") emptyMap() else SeriesColors.slots(dim, ts.series.map { it.key })
                        val metricLabel = METRICS.firstOrNull { it.first == ts.metric }?.second ?: ts.metric.value
                        val per =
                            when (ts.interval) {
                                "hour" -> t("telemetry.per-hour", "per hour")
                                "week" -> t("telemetry.per-week", "per week")
                                else -> t("telemetry.per-day", "per day")
                            }
                        TimeChart {
                            buckets = ts.buckets
                            interval = ts.interval
                            title = "$metricLabel $per"
                            columns = additive(ts.metric)
                            testId = "usage-chart"
                            this.series =
                                ts.series.map { s ->
                                    val k = s.key ?: "null"
                                    ChartSeries(
                                        key = k,
                                        label = keyLabel(s.key, s.label, dim),
                                        color = if (dim == "none") "var(--accent)" else slotColor(slots[s.key] ?: -1),
                                        points = s.points,
                                        total = s.total,
                                    )
                                }
                            format = { v -> UsageFormat.metric(ts.metric, v, currency, exactValue = true) }
                            tick = { v -> UsageFormat.tick(ts.metric, v, currency) }
                        }
                    }
                }
            }
        }

        // Top N
        section {
            className = cx("telemetry-card")
            asDynamic()["data-testid"] = "usage-breakdown"
            div {
                className = cx("telemetry-card-head")
                h2 {
                    className = cx("telemetry-card-title")
                    +t("telemetry.top", "Top")
                }
                div {
                    className = cx("telemetry-card-tools")
                    div {
                        className = cx("telemetry-filter")
                        asDynamic()["data-testid"] = "usage-by"
                        SelectField {
                            label = t("telemetry.by", "By")
                            value = by
                            inputId = "telemetry-by"
                            options = DIMENSIONS.map { SelectOption(it.first, it.second) }
                            onChange = { setBy(it) }
                        }
                    }
                    div {
                        className = cx("telemetry-filter")
                        asDynamic()["data-testid"] = "usage-sort"
                        SelectField {
                            label = t("telemetry.sort", "Order")
                            value = sort
                            inputId = "telemetry-sort"
                            options = SORTS.map { SelectOption(it.first, it.second) }
                            onChange = { setSort(it) }
                        }
                    }
                }
            }
            val b = breakdown.data
            div {
                className = cx(if (breakdown.loading && b != null) "telemetry-stale" else null)
                when {
                    breakdown.error != null && b == null -> {
                        LoadFailed { message = breakdown.error.text }
                    }

                    b == null -> {
                        Skeleton { lines = 4 }
                    }

                    b.items.isEmpty() -> {
                        p {
                            className = cx("telemetry-empty")
                            asDynamic()["data-testid"] = "usage-breakdown-empty"
                            +t("telemetry.nothing", "No usage in this range.")
                        }
                    }

                    else -> {
                        BreakdownTable {
                            this.breakdown = b
                            this.sort = sort
                            this.currency = currency
                        }
                    }
                }
            }
        }
    }

private external interface BreakdownTableProps : Props {
    var breakdown: UsageBreakdown
    var sort: String
    var currency: String
}

private fun sortValue(
    r: UsageBreakdownRow,
    sort: String,
): Double =
    when (sort) {
        "-requests" -> r.requests.toDouble()
        "-cost" -> (r.costMicros ?: 0).toDouble()
        "-users" -> r.activeUsers.toDouble()
        "-errors" -> r.errors.toDouble()
        else -> r.inputTokens.toDouble() + r.outputTokens
    }

/** Drill into a row: it becomes a filter of every view (users and models as chips, the rest in their selects). */
private fun drill(
    by: String,
    r: UsageBreakdownRow,
) {
    val key = r.key ?: return
    val label = keyLabel(r.key, r.label, by)
    UsageFilterStore.update {
        when (by) {
            "user" -> it.copy(user = PickedFilter(key, label))
            "model" -> it.copy(model = PickedFilter(key, label))
            "group" -> it.copy(groupId = key)
            "kind" -> it.copy(kind = key)
            "source" -> it.copy(source = key)
            else -> it
        }
    }
}

private val BreakdownTable =
    FC<BreakdownTableProps>("BreakdownTable") { props ->
        val b = props.breakdown
        val rows = b.items + listOfNotNull(b.other?.copy(key = OTHER_KEY))
        val max = b.items.maxOfOrNull { sortValue(it, props.sort) } ?: 0.0
        val canDrill = b.by != "connection"
        div {
            className = cx("telemetry-table-wrap")
            table {
                className = cx("telemetry-table", "telemetry-breakdown")
                caption {
                    className = cx("sr-only")
                    +t("telemetry.top-caption", "Top {by}", "by" to (DIMENSIONS.firstOrNull { it.first == b.by }?.second ?: b.by))
                }
                thead {
                    tr {
                        th {
                            scope = "col"
                            +(DIMENSIONS.firstOrNull { it.first == b.by }?.second ?: b.by)
                        }
                        th {
                            scope = "col"
                            className = cx("telemetry-bar-col")
                            span {
                                className = cx("sr-only")
                                +t("telemetry.share", "Share")
                            }
                        }
                        for (h in listOf("Requests", "Tokens", "Cost", "Users", "Errors", "Avg time")) {
                            th {
                                key = react.Key(h)
                                scope = "col"
                                className = cx("telemetry-num")
                                +h
                            }
                        }
                        th {
                            scope = "col"
                            span {
                                className = cx("sr-only")
                                +t("telemetry.actions", "Actions")
                            }
                        }
                    }
                }
                tbody {
                    for (r in rows) {
                        val other = r.key == OTHER_KEY
                        tr {
                            key = react.Key(r.key ?: "null")
                            className = cx(if (other) "telemetry-row-other" else null)
                            asDynamic()["data-testid"] = "breakdown-row"
                            asDynamic()["data-key"] = r.key ?: ""
                            th {
                                scope = "row"
                                className = cx("telemetry-name")
                                +keyLabel(r.key, r.label, b.by)
                            }
                            td {
                                className = cx("telemetry-bar-col")
                                if (!other) {
                                    InlineBar {
                                        value = sortValue(r, props.sort)
                                        this.max = max
                                    }
                                }
                            }
                            td {
                                className = cx("telemetry-num")
                                +UsageFormat.exact(r.requests)
                            }
                            td {
                                className = cx("telemetry-num")
                                +UsageFormat.count(r.inputTokens.toLong() + r.outputTokens)
                            }
                            td {
                                className = cx("telemetry-num")
                                +UsageFormat.cost(r.costMicros, props.currency)
                            }
                            td {
                                className = cx("telemetry-num")
                                +UsageFormat.exact(r.activeUsers)
                            }
                            td {
                                className = cx("telemetry-num")
                                +UsageFormat.exact(r.errors)
                            }
                            td {
                                className = cx("telemetry-num")
                                +UsageFormat.duration(r.avgDurationMs)
                            }
                            td {
                                className = cx("telemetry-actions")
                                if (!other && r.key != null) {
                                    if (canDrill) {
                                        IconButton {
                                            icon = IconName.Funnel
                                            label = t("telemetry.filter-to", "Show only {name}", "name" to keyLabel(r.key, r.label, b.by))
                                            size = ButtonSize.Sm
                                            testId = "breakdown-filter"
                                            onClick = { drill(b.by, r) }
                                        }
                                    }
                                    if (b.by == "user") {
                                        Link {
                                            to = "/admin/usage/records?userId=${r.key}"
                                            className = cx("ui-icon-btn", "ui-icon-btn--sm")
                                            ariaLabel =
                                                t("telemetry.records-of", "Records of {name}", "name" to keyLabel(r.key, r.label, b.by))
                                            title = t("telemetry.records-of", "Records of {name}", "name" to keyLabel(r.key, r.label, b.by))
                                            testId = "breakdown-records"
                                            onNavigate = {
                                                UsageFilterStore.update {
                                                    it.copy(
                                                        user = PickedFilter(r.key, keyLabel(r.key, r.label, b.by)),
                                                    )
                                                }
                                            }
                                            Icon { name = IconName.List }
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

/** The CSV download of daily rollups for the current range, model and user (TEL-16). */
val UsageExportLink =
    FC<Props>("UsageExportLink") {
        val f = useStore(UsageFilterStore)
        val range = f.range().first ?: return@FC
        a {
            className = cx("ui-btn", "ui-btn--sm")
            href = Server.telemetry.exportUsageUrl(from = range.from, to = range.to, modelId = f.modelIds, userId = f.user?.id)
            asDynamic()["download"] = "atrium-usage.csv"
            asDynamic()["data-testid"] = "usage-export"
            Icon { name = IconName.Download }
            +t("telemetry.export", "Export CSV")
        }
    }

/** The refresh button of the usage views (dashboards poll nothing: usage has no events, rule "Events"). */
external interface RefreshProps : Props {
    var onRefresh: () -> Unit
    var busy: Boolean?
}

val RefreshButton =
    FC<RefreshProps>("RefreshButton") { props ->
        Button {
            variant = ButtonVariant.Ghost
            size = ButtonSize.Sm
            icon = IconName.Refresh
            loading = props.busy == true
            testId = "usage-refresh"
            onClick = { props.onRefresh() }
            +t("telemetry.refresh", "Refresh")
        }
    }
