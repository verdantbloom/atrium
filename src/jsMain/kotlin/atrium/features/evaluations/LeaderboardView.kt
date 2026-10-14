package atrium.features.evaluations

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.EvaluationLeaderboard
import atrium.core.server.EvaluationLeaderboardEntry
import atrium.core.server.Server
import atrium.core.state.useStore
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Skeleton
import atrium.core.ui.TextField
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.table
import react.dom.html.ReactHTML.tbody
import react.dom.html.ReactHTML.td
import react.dom.html.ReactHTML.th
import react.dom.html.ReactHTML.thead
import react.dom.html.ReactHTML.tr
import react.useEffect
import react.useState
import web.cssom.ClassName
import web.html.ButtonType

/**
 * The Elo leaderboard (rules 9–12): rank, model, rating, a 95 % interval of its win rate with how much to trust it,
 * wins / losses / ties and thumbs. Filters: time range and a minimum number of comparisons. A model opens its ratings.
 */
val LeaderboardView =
    FC<Props>("EvaluationsLeaderboard") {
        val f = useStore(Filters)
        val (board, setBoard) = useState<EvaluationLeaderboard?>(null)
        val (error, setError) = useState<String?>(null)
        val (tick, setTick) = useState(0)
        val min = f.minParam
        val invalid = f.range.error() != null || f.minError != null

        useEffect(f.range, min, tick, invalid) {
            if (invalid) return@useEffect
            try {
                setBoard(Server.evaluations.getEvaluationLeaderboard(f.range.from(), f.range.to(), min))
                setError(null)
            } catch (e: ApiProblem) {
                setError(e.text)
            }
        }

        div {
            className = cx("evaluations-tools")
            RangeFields {
                range = f.range
                onChange = { r -> Filters.update { it.copy(range = r) } }
            }
            TextField {
                label = t("evaluations.min", "Min. comparisons")
                inputId = "evaluations-min"
                type = "number"
                value = f.minComparisons
                this.error = f.minError
                onChange = { v -> Filters.update { it.copy(minComparisons = v) } }
            }
            div {
                className = cx("evaluations-tools-end")
                IconButton {
                    icon = IconName.Refresh
                    label = t("evaluations.refresh", "Refresh")
                    testId = "evaluations-refresh"
                    onClick = { setTick(tick + 1) }
                }
                ExportButton { filters = f }
            }
        }
        when {
            error != null -> {
                LoadFailed {
                    message = error
                    onRetry = { setTick(tick + 1) }
                }
            }

            board == null -> {
                Skeleton { lines = 5 }
            }

            else -> {
                Board { this.board = board }
            }
        }
    }

external interface BoardProps : Props {
    var board: EvaluationLeaderboard
}

private val Board =
    FC<BoardProps>("EvaluationsBoard") { props ->
        val b = props.board
        p {
            className = cx("evaluations-summary")
            asDynamic()["data-testid"] = "evaluations-summary"
            +t(
                "evaluations.summary",
                "{ratings} ratings · {comparisons} blind comparisons · Elo from {start}, K {k} · computed {at}",
                "ratings" to b.ratingCount,
                "comparisons" to b.comparisonCount,
                "start" to b.initialRating,
                "k" to b.kFactor,
                "at" to Format.time(Format.epochSeconds(b.computedAt)),
            )
        }
        if (b.items.isEmpty()) {
            EmptyState {
                icon = IconName.Star
                title = t("evaluations.board.empty", "No models to rank yet")
                body =
                    t(
                        "evaluations.board.empty-body",
                        "Models appear here once people rate their replies. Rating two arena replies to the same question compares them blind.",
                    )
                heading = 2
            }
            return@FC
        }
        div {
            className = cx("evaluations-table-wrap")
            table {
                className = cx("evaluations-table")
                asDynamic()["data-testid"] = "evaluations-board"
                thead {
                    tr {
                        th { +t("evaluations.col.rank", "Rank") }
                        th { +t("evaluations.col.model", "Model") }
                        th {
                            className = ClassName("evaluations-num")
                            +t("evaluations.col.elo", "Elo")
                        }
                        th { +t("evaluations.col.confidence", "Win rate (95% interval)") }
                        th {
                            className = ClassName("evaluations-num")
                            +t("evaluations.col.wlt", "W / L / T")
                        }
                        th {
                            className = ClassName("evaluations-num")
                            +t("evaluations.col.thumbs", "Good / bad")
                        }
                    }
                }
                tbody {
                    for (e in b.items) {
                        Row {
                            key = react.Key(e.model.id)
                            entry = e
                        }
                    }
                }
            }
        }
    }

external interface RowProps : Props {
    var entry: EvaluationLeaderboardEntry
}

private val Row =
    FC<RowProps>("EvaluationsBoardRow") { props ->
        val e = props.entry
        val c = LeaderboardLogic.confidence(e)
        tr {
            asDynamic()["data-testid"] = "evaluations-board-row"
            asDynamic()["data-model-id"] = e.model.id
            td {
                className = ClassName("evaluations-rank")
                asDynamic()["data-testid"] = "evaluations-rank"
                +"${e.rank}"
            }
            td {
                className = ClassName("evaluations-model-cell")
                button {
                    type = "button".unsafeCast<ButtonType>()
                    className = cx("evaluations-linkbtn")
                    asDynamic()["data-testid"] = "evaluations-board-model"
                    ariaLabel = t("evaluations.model.ratings", "Ratings of {model}", "model" to modelName(e.model.id, e.model.name))
                    onClick = {
                        Filters.update { it.copy(modelId = e.model.id) }
                        Nav.go(AdminPlace.href(AdminPlace.RATINGS))
                    }
                    +modelName(e.model.id, e.model.name)
                }
                if (e.model.name == null) {
                    span {
                        className = cx("evaluations-muted")
                        +t("evaluations.model.gone", " (no longer listed)")
                    }
                }
            }
            td {
                className = ClassName("evaluations-num evaluations-elo")
                asDynamic()["data-testid"] = "evaluations-elo"
                +"${e.rating}"
            }
            td {
                asDynamic()["data-testid"] = "evaluations-confidence"
                if (c == null) {
                    span {
                        className = cx("evaluations-muted")
                        +t("evaluations.confidence.none", "no comparisons")
                    }
                } else {
                    div {
                        className = cx("evaluations-ci")
                        span {
                            className = cx("evaluations-ci-text")
                            +"${LeaderboardLogic.percent(c.rate)} (${LeaderboardLogic.percent(c.low)}–${LeaderboardLogic.percent(c.high)})"
                        }
                        span {
                            className = cx("evaluations-ci-bar")
                            ariaHidden = true
                            span {
                                className = cx("evaluations-ci-range")
                                val style: dynamic = js("({})")
                                style.left = "${c.low * 100}%"
                                style.width = "${(c.high - c.low) * 100}%"
                                asDynamic().style = style
                            }
                            span {
                                className = cx("evaluations-ci-point")
                                val style: dynamic = js("({})")
                                style.left = "${c.rate * 100}%"
                                asDynamic().style = style
                            }
                        }
                        span {
                            className = cx("evaluations-ci-level", "evaluations-ci-level--${c.level.name.lowercase()}")
                            +LeaderboardLogic.levelLabel(c.level)
                        }
                    }
                }
            }
            td {
                className = ClassName("evaluations-num")
                asDynamic()["data-testid"] = "evaluations-wlt"
                +"${e.wins} / ${e.losses} / ${e.ties}"
            }
            td {
                className = ClassName("evaluations-num")
                asDynamic()["data-testid"] = "evaluations-thumbs"
                span {
                    className = cx("evaluations-up-count")
                    +"${e.thumbsUp}"
                }
                +" / "
                span {
                    className = cx("evaluations-down-count")
                    +"${e.thumbsDown}"
                }
            }
        }
    }
