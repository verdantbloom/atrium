package atrium.features.evaluations

import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.IconName
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TabItem
import atrium.core.ui.Tabs
import atrium.core.ui.TextField
import atrium.core.ui.cx
import atrium.core.ui.role
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.p
import react.useState

/** Where the admin tab is: `/admin/evaluations[/<view>[/<rating id>]]`. */
data class AdminPlace(
    val view: String,
    val ratingId: String? = null,
) {
    companion object {
        const val BASE = "/admin/evaluations"
        const val LEADERBOARD = "leaderboard"
        const val RATINGS = "ratings"
        const val TAGS = "tags"

        fun parse(path: String): AdminPlace {
            val rest =
                path
                    .removePrefix(BASE)
                    .trim('/')
                    .split('/')
                    .filter { it.isNotEmpty() }
            return when (rest.firstOrNull()) {
                RATINGS -> AdminPlace(RATINGS, rest.getOrNull(1))
                TAGS -> AdminPlace(TAGS)
                else -> AdminPlace(LEADERBOARD)
            }
        }

        fun href(
            view: String,
            ratingId: String? = null,
        ): String = if (ratingId != null) "$BASE/$view/$ratingId" else "$BASE/$view"
    }
}

/** The filters of the admin views; kept while switching views. */
data class AdminFilters(
    val range: Range = Range(),
    /** Ratings whose chosen or actual model is this id. */
    val modelId: String = "",
    /** "", "1" or "-1". */
    val value: String = "",
    /** "", "true" or "false". */
    val arena: String = "",
    val userId: String = "",
    val userName: String = "",
    val minComparisons: String = "",
) {
    val valueParam: Int? get() = value.toIntOrNull()
    val arenaParam: Boolean? get() = arena.toBooleanStrictOrNull()
    val modelParam: List<String>? get() = modelId.takeIf { it.isNotEmpty() }?.let { listOf(it) }
    val userParam: String? get() = userId.takeIf { it.isNotEmpty() }

    /** `minComparisons` (0–100 000), null when empty; [minError] says what is wrong with it. */
    val minParam: Int? get() = minComparisons.trim().toIntOrNull()?.takeIf { it in 0..100_000 }
    val minError: String?
        get() =
            if (minComparisons.isNotBlank() && minParam == null) {
                t("evaluations.min.bad", "A whole number from 0 to 100000.")
            } else {
                null
            }
}

object Filters : Store<AdminFilters>(AdminFilters())

/** Model options for the filters: every model the admin sees (arena models included), by name. */
internal fun modelOptions(extra: List<Pair<String, String?>> = emptyList()): List<SelectOption> {
    val catalog =
        atrium.core.session.ModelCatalog.value.models
            .map { it.id to it.name }
    val all = (catalog + extra.map { it.first to (it.second ?: it.first) }).distinctBy { it.first }.sortedBy { it.second.lowercase() }
    return listOf(SelectOption("", t("evaluations.model.all", "All models"))) + all.map { SelectOption(it.first, it.second) }
}

external interface RangeFieldsProps : Props {
    var range: Range
    var onChange: (Range) -> Unit
}

/** Time range: a preset, or two days. */
val RangeFields =
    FC<RangeFieldsProps>("EvaluationsRange") { props ->
        val r = props.range
        SelectField {
            label = t("evaluations.range", "Time")
            inputId = "evaluations-range"
            value = r.preset.id
            options =
                listOf(
                    SelectOption(Range.Preset.All.id, t("evaluations.range.all", "All time")),
                    SelectOption(Range.Preset.Week.id, t("evaluations.range.week", "Last 7 days")),
                    SelectOption(Range.Preset.Month.id, t("evaluations.range.month", "Last 30 days")),
                    SelectOption(Range.Preset.Custom.id, t("evaluations.range.custom", "Between dates")),
                )
            onChange = { props.onChange(r.copy(preset = Range.Preset.of(it))) }
        }
        if (r.preset == Range.Preset.Custom) {
            TextField {
                label = t("evaluations.range.from", "From")
                inputId = "evaluations-from"
                type = "date"
                value = r.fromDay
                onChange = { props.onChange(r.copy(fromDay = it)) }
            }
            TextField {
                label = t("evaluations.range.to", "To (including)")
                inputId = "evaluations-to"
                type = "date"
                value = r.toDay
                error = r.error()
                onChange = { props.onChange(r.copy(toDay = it)) }
            }
        }
    }

external interface ExportButtonProps : Props {
    var filters: AdminFilters
}

/** Download the ratings as JSON Lines with the model and time filters (`GET /evaluations/export`). */
val ExportButton =
    FC<ExportButtonProps>("EvaluationsExport") { props ->
        val (busy, setBusy) = useState(false)
        Button {
            variant = ButtonVariant.Secondary
            icon = IconName.Download
            loading = busy
            testId = "evaluations-export"
            onClick = {
                if (!busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            val f = props.filters
                            val file = Server.evaluations.exportRatings(f.modelParam, f.range.from(), f.range.to())
                            atrium.core.js.Downloads
                                .blob(file.fileName ?: "atrium-ratings.jsonl", file.blob())
                        } catch (e: Throwable) {
                            toastProblem(e)
                        } finally {
                            setBusy(false)
                        }
                    }
                }
            }
            +t("evaluations.export", "Export ratings")
        }
    }

/** Admin › Evaluations: the leaderboard, every rating with its snapshot, and ratings by tag. */
val EvaluationsAdmin =
    FC<Props>("EvaluationsAdmin") {
        val loc = useStore(Nav)
        val place = AdminPlace.parse(loc.path)
        div {
            className = cx("ui-page", "evaluations-page")
            asDynamic()["data-testid"] = "evaluations-admin"
            div {
                className = cx("ui-page-head")
                div {
                    className = cx("evaluations-head-text")
                    h1 {
                        className = cx("ui-page-title")
                        +t("evaluations.title", "Evaluations")
                    }
                    p {
                        className = cx("ui-page-sub")
                        +t(
                            "evaluations.sub",
                            "How people rate replies, and how models rank in blind arena comparisons.",
                        )
                    }
                }
            }
            Tabs {
                idPrefix = "evaluations"
                ariaLabel = t("evaluations.views", "Evaluation views")
                selected = place.view
                items =
                    listOf(
                        TabItem(AdminPlace.LEADERBOARD, t("evaluations.leaderboard", "Leaderboard")),
                        TabItem(AdminPlace.RATINGS, t("evaluations.ratings", "Ratings")),
                        TabItem(AdminPlace.TAGS, t("evaluations.by-tag", "By tag")),
                    )
                onSelect = { Nav.go(AdminPlace.href(it)) }
            }
            div {
                id = atrium.core.ui.id("evaluations-panel-${place.view}")
                role = role("tabpanel")
                asDynamic()["aria-labelledby"] = "evaluations-tab-${place.view}"
                className = cx("evaluations-panel")
                when {
                    place.view == AdminPlace.RATINGS && place.ratingId != null -> RatingDetailView { ratingId = place.ratingId }
                    place.view == AdminPlace.RATINGS -> RatingsView {}
                    place.view == AdminPlace.TAGS -> TagsView {}
                    else -> LeaderboardView {}
                }
            }
        }
    }
