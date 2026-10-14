package atrium.features.evaluations

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.Paging
import atrium.core.server.Rating
import atrium.core.server.Server
import atrium.core.state.useStore
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.Skeleton
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.details
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.summary
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** Pages of 200 the tag view reads at most (5000 ratings). */
private const val TAG_PAGES = 25

/**
 * Ratings by tag: for each tag people gave, how many replies were rated good or bad, and per model. Built from the
 * ratings in the time range (and model filter); the newest 5000 at most.
 */
val TagsView =
    FC<Props>("EvaluationsTags") {
        val f = useStore(Filters)
        val (ratings, setRatings) = useState<List<Rating>?>(null)
        val (error, setError) = useState<String?>(null)
        val (tick, setTick) = useState(0)
        val invalid = f.range.error() != null

        useEffect(f.range, f.modelId, tick, invalid) {
            if (invalid) return@useEffect
            setRatings(null)
            try {
                val from = f.range.from()
                val to = f.range.to()
                setRatings(Paging.all(TAG_PAGES) { c -> Server.evaluations.listRatings(c, 200, f.modelParam, from = from, to = to) })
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
            SelectField {
                label = t("evaluations.model", "Model")
                inputId = "evaluations-model"
                value = f.modelId
                options = modelOptions(listOfNotNull(f.modelId.takeIf { it.isNotEmpty() }?.let { it to null }))
                onChange = { v -> Filters.update { it.copy(modelId = v) } }
            }
            div {
                className = cx("evaluations-tools-end")
                IconButton {
                    icon = IconName.Refresh
                    label = t("evaluations.refresh", "Refresh")
                    testId = "evaluations-refresh"
                    onClick = { setTick(tick + 1) }
                }
            }
        }
        when {
            error != null -> {
                LoadFailed {
                    message = error
                    onRetry = { setTick(tick + 1) }
                }
            }

            ratings == null -> {
                Skeleton { lines = 5 }
            }

            else -> {
                val tags = TagLogic.summarise(ratings)
                if (ratings.size >= TAG_PAGES * 200) {
                    Notice {
                        kind = NoticeKind.Info
                        +t(
                            "evaluations.tags.capped",
                            "Counted from the newest {n} ratings. Narrow the time range to see all of it.",
                            "n" to ratings.size,
                        )
                    }
                }
                if (tags.isEmpty()) {
                    EmptyState {
                        icon = IconName.Tag
                        title = t("evaluations.tags.empty", "No tagged ratings")
                        body =
                            t(
                                "evaluations.tags.empty-body",
                                "People can add tags when they rate a reply (\"dates\", \"code\"). They are grouped here.",
                            )
                        heading = 2
                    }
                } else {
                    ul {
                        className = cx("evaluations-tags")
                        asDynamic()["data-testid"] = "evaluations-tags"
                        for (tag in tags) {
                            TagRow {
                                key = react.Key(tag.tag.lowercase())
                                summary = tag
                            }
                        }
                    }
                }
            }
        }
    }

external interface TagRowProps : Props {
    var summary: TagSummary
}

private val TagRow =
    FC<TagRowProps>("EvaluationsTagRow") { props ->
        val s = props.summary
        li {
            className = cx("evaluations-tag")
            asDynamic()["data-testid"] = "evaluations-tag"
            asDynamic()["data-tag"] = s.tag
            details {
                summary {
                    className = cx("evaluations-tag-head")
                    span {
                        className = cx("evaluations-tag-name")
                        +s.tag
                    }
                    Bar {
                        up = s.up
                        down = s.down
                    }
                    span {
                        className = cx("evaluations-tag-counts")
                        asDynamic()["data-testid"] = "evaluations-tag-counts"
                        +t("evaluations.tags.counts", "{up} good · {down} bad", "up" to s.up, "down" to s.down)
                    }
                }
                ul {
                    className = cx("evaluations-tag-models")
                    for (m in s.models) {
                        li {
                            key = react.Key(m.id)
                            asDynamic()["data-testid"] = "evaluations-tag-model"
                            asDynamic()["data-model-id"] = m.id
                            span {
                                className = cx("evaluations-tag-model-name")
                                +modelName(m.id, m.name)
                            }
                            Bar {
                                up = m.up
                                down = m.down
                            }
                            span {
                                className = cx("evaluations-tag-counts")
                                +t("evaluations.tags.counts", "{up} good · {down} bad", "up" to m.up, "down" to m.down)
                            }
                        }
                    }
                }
            }
        }
    }

external interface BarProps : Props {
    var up: Int
    var down: Int
}

/** Good and bad as one split bar (decorative: the counts are written next to it). */
private val Bar =
    FC<BarProps>("EvaluationsBar") { props ->
        val total = props.up + props.down
        span {
            className = cx("evaluations-bar")
            ariaHidden = true
            if (total > 0) {
                span {
                    className = cx("evaluations-bar-up")
                    val style: dynamic = js("({})")
                    style.width = "${props.up * 100.0 / total}%"
                    asDynamic().style = style
                }
            }
        }
    }
