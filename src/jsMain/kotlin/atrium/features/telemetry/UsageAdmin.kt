package atrium.features.telemetry

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.server.ActivitySnapshot
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.server.UsageRecord
import atrium.core.server.UsageStatus
import atrium.core.state.useStore
import atrium.core.ui.Avatar
import atrium.core.ui.AvatarSize
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.LoadFailed
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.TabItem
import atrium.core.ui.Tabs
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.avatarImage
import atrium.core.ui.cx
import atrium.core.ui.id
import kotlinx.coroutines.delay
import react.FC
import react.Props
import react.dom.html.ReactHTML.caption
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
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

private val VIEWS =
    listOf(
        TabItem("overview", "Overview"),
        TabItem("chats", "Conversations"),
        TabItem("activity", "Live activity"),
        TabItem("records", "Records"),
    )

/** The view of `/admin/usage[/<view>]`. */
fun usageView(path: String): String =
    when (path.removePrefix("/admin/usage").trim('/').substringBefore('/')) {
        "activity" -> "activity"
        "records" -> "records"
        "chats" -> "chats"
        else -> "overview"
    }

/**
 * Admin › Usage (spec `features/telemetry.md`): overview dashboards over the rollups, live activity, and the raw
 * records, and the conversations report. Sub-pages: `/admin/usage/chats`, `/admin/usage/activity`, `/admin/usage/records`.
 */
val UsageAdminTab =
    FC<Props>("UsageAdminTab") {
        val loc = useStore(Nav)
        val view = usageView(loc.path)
        val (refresh, setRefresh) = useState(0)
        val currency =
            useLoaded<String>(Unit) {
                try {
                    Server.telemetry.getTelemetrySettings().currency
                } catch (_: ApiProblem) {
                    "USD"
                }
            }.data ?: "USD"
        div {
            className = cx("telemetry-page")
            asDynamic()["data-testid"] = "usage-admin"
            div {
                className = cx("telemetry-head")
                h1 {
                    className = cx("ui-page-title")
                    +t("telemetry.title", "Usage")
                }
                span { className = cx("spacer") }
                if (view != "activity") {
                    RefreshButton { onRefresh = { setRefresh(refresh + 1) } }
                }
                if (view == "overview") UsageExportLink {}
            }
            Tabs {
                items = VIEWS
                selected = view
                ariaLabel = t("telemetry.views", "Usage views")
                idPrefix = "telemetry"
                onSelect = { v -> Nav.go(if (v == "overview") "/admin/usage" else "/admin/usage/$v") }
            }
            div {
                id = id("telemetry-panel-$view")
                role = atrium.core.ui.role("tabpanel")
                asDynamic()["aria-labelledby"] = "telemetry-tab-$view"
                className = cx("telemetry-panel")
                if (view != "activity") UsageFilterBar { conversations = view == "chats" }
                when (view) {
                    "chats" -> {
                        ConversationsView {}
                    }

                    "activity" -> {
                        ActivityView {}
                    }

                    "records" -> {
                        RecordsView {
                            this.refresh = refresh
                            this.currency = currency
                        }
                    }

                    else -> {
                        UsageOverview { this.refresh = refresh }
                    }
                }
            }
        }
    }

/** Live activity (rule 8, TEL-19): who is online, replies being written per model; polled every 15 seconds. */
private val ActivityView =
    FC<Props>("ActivityView") {
        val (snap, setSnap) = useState<ActivitySnapshot?>(null)
        val (error, setError) = useState<ApiProblem?>(null)
        useEffect(Unit) {
            while (true) {
                try {
                    setSnap(Server.telemetry.getActivity())
                    setError(null)
                } catch (e: ApiProblem) {
                    setError(e)
                }
                delay(15_000)
            }
        }
        if (snap == null) {
            if (error != null) LoadFailed { message = error.text } else Skeleton { lines = 3 }
            return@FC
        }
        p {
            className = cx("telemetry-fresh")
            +t(
                "telemetry.activity-at",
                "As of {time}; refreshes every 15 seconds.",
                "time" to Format.dateTime(Format.epochSeconds(snap.generatedAt)),
            )
        }
        section {
            className = cx("telemetry-tiles")
            asDynamic()["data-testid"] = "activity-tiles"
            ariaLabel = t("telemetry.now", "Right now")
            StatTile {
                label = t("telemetry.online", "Online now")
                value = UsageFormat.exact(snap.onlineUsers)
                sub = t("telemetry.online-sub", "With Atrium open")
                testId = "tile-online"
            }
            StatTile {
                label = t("telemetry.active-5m", "Active in 5 minutes")
                value = UsageFormat.exact(snap.activeUsers5m)
                testId = "tile-active"
            }
            StatTile {
                label = t("telemetry.in-progress", "Replies in progress")
                value = UsageFormat.exact(snap.runsInProgress)
                testId = "tile-runs"
            }
        }
        div {
            className = cx("telemetry-split")
            section {
                className = cx("telemetry-card")
                asDynamic()["data-testid"] = "activity-models"
                h2 {
                    className = cx("telemetry-card-title")
                    +t("telemetry.by-model", "Replies by model")
                }
                if (snap.runsByModel.isEmpty()) {
                    p {
                        className = cx("telemetry-empty")
                        +t("telemetry.no-runs", "No replies are being written.")
                    }
                } else {
                    val max = snap.runsByModel.maxOf { it.count }.toDouble()
                    ul {
                        className = cx("telemetry-barlist")
                        for (m in snap.runsByModel) {
                            li {
                                key = react.Key(m.modelId)
                                asDynamic()["data-testid"] = "activity-model"
                                asDynamic()["data-model"] = m.modelId
                                span {
                                    className = cx("telemetry-name")
                                    +(
                                        atrium.core.session.ModelCatalog
                                            .byId(m.modelId)
                                            ?.name ?: m.modelId
                                    )
                                }
                                InlineBar {
                                    value = m.count.toDouble()
                                    this.max = max
                                }
                                span {
                                    className = cx("telemetry-num")
                                    +m.count.toString()
                                }
                            }
                        }
                    }
                }
            }
            section {
                className = cx("telemetry-card")
                asDynamic()["data-testid"] = "activity-users"
                h2 {
                    className = cx("telemetry-card-title")
                    +t("telemetry.recent-users", "Recently active")
                }
                if (snap.recentUsers.isEmpty()) {
                    p {
                        className = cx("telemetry-empty")
                        +t("telemetry.no-users", "Nobody in the last five minutes.")
                    }
                } else {
                    ul {
                        className = cx("telemetry-people")
                        for (u in snap.recentUsers) {
                            li {
                                key = react.Key(u.user.id)
                                asDynamic()["data-testid"] = "activity-user"
                                Avatar {
                                    name = u.user.name
                                    imageUrl = avatarImage(u.user.avatarUrl)
                                    size = AvatarSize.Sm
                                }
                                span {
                                    className = cx("telemetry-name")
                                    +u.user.name
                                }
                                if (u.online) {
                                    Tag {
                                        tone = TagTone.Ok
                                        +t("telemetry.online-tag", "Online")
                                    }
                                } else {
                                    span {
                                        className = cx("telemetry-muted")
                                        +(u.lastActiveAt?.let { Format.age(Format.epochSeconds(it)) } ?: "")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

private external interface RecordsProps : Props {
    var refresh: Int
    var currency: String
}

/** Raw records, newest first (TEL-1, TEL-17): drill into one user, chat or run (`?userId=`, `?chatId=`, `?runId=`). */
private val RecordsView =
    FC<RecordsProps>("RecordsView") { props ->
        val f = useStore(UsageFilterStore)
        val loc = useStore(Nav)
        val runId = loc.query("runId")?.takeIf { it.isNotEmpty() }
        val chatId = loc.query("chatId")?.takeIf { it.isNotEmpty() }
        val queryUser = loc.query("userId")?.takeIf { it.isNotEmpty() }
        val (status, setStatus) = useState("")
        val (items, setItems) = useState<List<UsageRecord>>(emptyList())
        val (cursor, setCursor) = useState<String?>(null)
        val (loaded, setLoaded) = useState(false)
        val (busy, setBusy) = useState(false)
        val (error, setError) = useState<ApiProblem?>(null)
        val (more, setMore) = useState(0)
        // A link with `?userId=` (from the overview) filters by that user.
        useEffect(queryUser) {
            if (queryUser != null && f.user?.id != queryUser) {
                UsageFilterStore.update { it.copy(user = PickedFilter(queryUser, it.user?.label ?: queryUser)) }
            }
        }
        val range = f.range().first

        suspend fun page(c: String?) =
            Server.telemetry.listUsageRecords(
                cursor = c,
                limit = 50,
                from = if (runId != null || chatId != null) null else range?.from,
                to = if (runId != null || chatId != null) null else range?.to,
                userId = f.user?.id,
                modelId = f.modelIds,
                kind = f.kinds,
                chatId = chatId,
                runId = runId,
                status = status.takeIf { it.isNotEmpty() }?.let { UsageStatus(it) },
            )
        useEffect(f, status, runId, chatId, props.refresh) {
            setBusy(true)
            try {
                val p = page(null)
                setItems(p.items)
                setCursor(p.nextCursor)
                setError(null)
                setLoaded(true)
                // Name the user chip once a record shows who it is.
                val u = f.user
                if (u != null && u.label == u.id) {
                    p.items.firstOrNull { it.user?.id == u.id }?.user?.let { ref ->
                        UsageFilterStore.update { it.copy(user = PickedFilter(ref.id, ref.name)) }
                    }
                }
            } catch (e: ApiProblem) {
                setError(e)
                setLoaded(true)
            } finally {
                setBusy(false)
            }
        }
        useEffect(more) {
            val c = cursor
            if (more == 0 || c == null) return@useEffect
            setBusy(true)
            try {
                val p = page(c)
                setItems { old ->
                    val seen = old.map { it.id }.toSet()
                    old + p.items.filter { it.id !in seen }
                }
                setCursor(p.nextCursor)
            } catch (e: ApiProblem) {
                setError(e)
            } finally {
                setBusy(false)
            }
        }
        div {
            className = cx("telemetry-chips")
            div {
                className = cx("telemetry-filter")
                asDynamic()["data-testid"] = "records-status"
                SelectField {
                    label = t("telemetry.status", "Status")
                    value = status
                    inputId = "telemetry-status"
                    options =
                        listOf(
                            SelectOption("", t("telemetry.any-status", "Any status")),
                            SelectOption("ok", t("telemetry.status-ok", "Succeeded")),
                            SelectOption("error", t("telemetry.status-error", "Failed")),
                            SelectOption("cancelled", t("telemetry.status-cancelled", "Stopped")),
                        )
                    onChange = { setStatus(it) }
                }
            }
            if (runId != null || chatId != null) {
                Chip {
                    label =
                        if (runId !=
                            null
                        ) {
                            t("telemetry.run-chip", "Run {id}", "id" to runId.take(8))
                        } else {
                            t(
                                "telemetry.chat-chip",
                                "Chat {id}",
                                "id" to (chatId ?: "").take(8),
                            )
                        }
                    testId = "records-scope-chip"
                    onRemove = { Nav.go("/admin/usage/records") }
                }
            }
        }
        if (runId != null || chatId != null) {
            p {
                className = cx("telemetry-fresh")
                +t("telemetry.scope-note", "Every record of this run or chat, whatever the date range.")
            }
        }
        when {
            error != null && items.isEmpty() -> {
                LoadFailed { message = error.text }
            }

            !loaded -> {
                Skeleton { lines = 5 }
            }

            items.isEmpty() -> {
                p {
                    className = cx("telemetry-empty")
                    asDynamic()["data-testid"] = "records-empty"
                    +t("telemetry.no-records", "No records match.")
                }
            }

            else -> {
                div {
                    className = cx("telemetry-table-wrap", if (busy) "telemetry-stale" else null)
                    table {
                        className = cx("telemetry-table", "telemetry-records")
                        asDynamic()["data-testid"] = "records"
                        caption {
                            className = cx("sr-only")
                            +t("telemetry.records", "Records")
                        }
                        thead {
                            tr {
                                for (h in listOf(
                                    "When",
                                    "User",
                                    "What",
                                    "Model or tool",
                                    "Status",
                                    "Tokens in",
                                    "Tokens out",
                                    "Time",
                                    "Cost",
                                )) {
                                    th {
                                        key = react.Key(h)
                                        scope = "col"
                                        if (h.startsWith("Tokens") || h == "Time" || h == "Cost") className = cx("telemetry-num")
                                        +h
                                    }
                                }
                            }
                        }
                        tbody {
                            for (r in items) {
                                tr {
                                    key = react.Key(r.id)
                                    asDynamic()["data-testid"] = "record"
                                    asDynamic()["data-kind"] = r.kind.value
                                    asDynamic()["data-status"] = r.status.value
                                    td { +Format.dateTime(Format.epochSeconds(r.occurredAt)) }
                                    td { +(r.user?.name ?: if (r.source.value == "system") "System" else "Deleted user") }
                                    td {
                                        span { +kindLabel(r.kind.value) }
                                        span {
                                            className = cx("telemetry-muted", "telemetry-block")
                                            +sourceLabel(r.source.value)
                                        }
                                    }
                                    td {
                                        className = cx("telemetry-name")
                                        +(r.toolName ?: r.modelId ?: "–")
                                    }
                                    td {
                                        when (r.status) {
                                            UsageStatus.Ok -> {
                                                Tag {
                                                    tone = TagTone.Ok
                                                    +t("telemetry.status-ok", "Succeeded")
                                                }
                                            }

                                            UsageStatus.Cancelled -> {
                                                Tag {
                                                    tone = TagTone.Muted
                                                    +t("telemetry.status-cancelled", "Stopped")
                                                }
                                            }

                                            else -> {
                                                Tag {
                                                    tone = TagTone.Danger
                                                    +(r.errorCode ?: t("telemetry.status-error", "Failed"))
                                                }
                                            }
                                        }
                                    }
                                    td {
                                        className = cx("telemetry-num")
                                        +UsageFormat.exact(r.inputTokens)
                                    }
                                    td {
                                        className = cx("telemetry-num")
                                        +UsageFormat.exact(r.outputTokens)
                                    }
                                    td {
                                        className = cx("telemetry-num")
                                        +UsageFormat.duration(r.durationMs)
                                        r.timeToFirstTokenMs?.let {
                                            span {
                                                className = cx("telemetry-muted", "telemetry-block")
                                                +t("telemetry.first-token", "first {ms}", "ms" to UsageFormat.duration(it))
                                            }
                                        }
                                    }
                                    td {
                                        className = cx("telemetry-num")
                                        +UsageFormat.cost(r.costMicros, props.currency)
                                    }
                                }
                            }
                        }
                    }
                }
                if (cursor != null) {
                    div {
                        className = cx("telemetry-more")
                        Button {
                            variant = ButtonVariant.Secondary
                            loading = busy
                            testId = "records-more"
                            onClick = { setMore(more + 1) }
                            +t("telemetry.more", "Load more")
                        }
                    }
                }
            }
        }
    }
