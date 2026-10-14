package atrium.features.evaluations

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.Pager
import atrium.core.server.Rating
import atrium.core.server.RatingDetail
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.dd
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.dl
import react.dom.html.ReactHTML.dt
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useMemo
import react.useState

/** "Good" / "Bad" with its thumb. */
external interface ValueMarkProps : Props {
    var value: Int
}

val ValueMark =
    FC<ValueMarkProps>("EvaluationsValueMark") { props ->
        val up = props.value > 0
        span {
            className = cx("evaluations-value-mark", if (up) "evaluations-value-mark--up" else "evaluations-value-mark--down")
            asDynamic()["data-testid"] = "evaluations-value"
            asDynamic()["data-value"] = props.value.toString()
            ThumbIcon { thumb = if (up) Thumb.Up else Thumb.Down }
            +(if (up) t("evaluations.good", "Good") else t("evaluations.bad", "Bad"))
        }
    }

/** "Blind test → mock" for arena ratings, else the model. */
internal fun modelLine(r: Rating): String =
    if (r.arena) {
        t(
            "evaluations.arena-line",
            "{arena} (arena) → {model}",
            "arena" to modelName(r.modelId),
            "model" to modelName(r.actualModel.id, r.actualModel.name),
        )
    } else {
        modelName(r.actualModel.id, r.actualModel.name)
    }

/** Every rating, newest first, with filters (model, value, arena, person, time), export and deletion. */
val RatingsView =
    FC<Props>("EvaluationsRatings") {
        val f = useStore(Filters)
        val (deleting, setDeleting) = useState(false)
        val (tick, setTick) = useState(0)
        val invalid = f.range.error() != null
        val pager =
            useMemo(f.range, f.modelId, f.value, f.arena, f.userId, tick) {
                val from = f.range.from()
                val to = f.range.to()
                Pager({ c ->
                    Server.evaluations.listRatings(c, 50, f.modelParam, f.valueParam, f.userParam, f.arenaParam, from, to)
                }, key = { it.id })
            }
        val st = useStore(pager)
        useEffect(pager, invalid) { if (!invalid) pager.reload() }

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
            SelectField {
                label = t("evaluations.value", "Rating")
                inputId = "evaluations-value"
                value = f.value
                options =
                    listOf(
                        SelectOption("", t("evaluations.value.any", "Good and bad")),
                        SelectOption("1", t("evaluations.good", "Good")),
                        SelectOption("-1", t("evaluations.bad", "Bad")),
                    )
                onChange = { v -> Filters.update { it.copy(value = v) } }
            }
            SelectField {
                label = t("evaluations.kind", "Replies")
                inputId = "evaluations-arena"
                value = f.arena
                options =
                    listOf(
                        SelectOption("", t("evaluations.kind.all", "All replies")),
                        SelectOption("true", t("evaluations.kind.arena", "Arena only")),
                        SelectOption("false", t("evaluations.kind.direct", "Not arena")),
                    )
                onChange = { v -> Filters.update { it.copy(arena = v) } }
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
                Button {
                    variant = ButtonVariant.Danger
                    icon = IconName.Trash
                    testId = "evaluations-delete-all"
                    onClick = { setDeleting(true) }
                    +t("evaluations.delete-all", "Delete ratings…")
                }
            }
        }
        if (f.userId.isNotEmpty()) {
            div {
                className = cx("evaluations-active-filters")
                Chip {
                    label = t("evaluations.by-user", "By {name}", "name" to f.userName.ifEmpty { f.userId })
                    testId = "evaluations-user-filter"
                    onRemove = { Filters.update { it.copy(userId = "", userName = "") } }
                }
            }
        }
        when {
            st.error != null && st.items.isEmpty() -> {
                LoadFailed {
                    message = st.error.text
                    onRetry = { pager.reload() }
                }
            }

            !st.loaded -> {
                Skeleton { lines = 6 }
            }

            st.items.isEmpty() -> {
                EmptyState {
                    icon = IconName.Star
                    title = t("evaluations.ratings.empty", "No ratings match")
                    body = t("evaluations.ratings.empty-body", "Ratings appear here when people rate replies with a thumbs up or down.")
                    heading = 2
                }
            }

            else -> {
                ul {
                    className = cx("evaluations-list")
                    asDynamic()["data-testid"] = "evaluations-list"
                    for (r in st.items) {
                        RatingRow {
                            key = react.Key(r.id)
                            rating = r
                        }
                    }
                }
                if (st.hasMore) {
                    div {
                        className = cx("evaluations-more")
                        Button {
                            variant = ButtonVariant.Secondary
                            loading = st.loading
                            testId = "evaluations-more"
                            onClick = { pager.loadMore() }
                            +t("evaluations.more", "Show more")
                        }
                    }
                }
            }
        }
        if (deleting) {
            DeleteRatingsDialog {
                modelId = f.modelId
                onClose = { setDeleting(false) }
                onDone = { setTick(tick + 1) }
            }
        }
    }

external interface RatingRowProps : Props {
    var rating: Rating
}

private val RatingRow =
    FC<RatingRowProps>("EvaluationsRatingRow") { props ->
        val r = props.rating
        li {
            className = cx("evaluations-row")
            asDynamic()["data-testid"] = "evaluations-row"
            asDynamic()["data-rating-id"] = r.id
            div {
                className = cx("evaluations-row-head")
                ValueMark { value = r.value }
                Link {
                    to = AdminPlace.href(AdminPlace.RATINGS, r.id)
                    className = cx("evaluations-row-link")
                    ariaLabel =
                        t(
                            "evaluations.open",
                            "Rating of {model}, {when}",
                            "model" to modelLine(r),
                            "when" to Format.dateTime(Format.epochSeconds(r.createdAt)),
                        )
                    +modelLine(r)
                }
                span {
                    className = cx("evaluations-muted", "evaluations-row-meta")
                    +"${r.user?.name ?: t("evaluations.user.gone", "Deleted user")} · ${Format.age(Format.epochSeconds(r.createdAt))}"
                }
            }
            if (r.reasons.isNotEmpty() || r.tags.isNotEmpty()) {
                div {
                    className = cx("evaluations-row-tags")
                    for (reason in r.reasons) {
                        Tag {
                            key = react.Key("r-${reason.value}")
                            tone = if (r.value > 0) TagTone.Ok else TagTone.Danger
                            +RatingLogic.reasonLabel(reason)
                        }
                    }
                    for (tag in r.tags) {
                        Tag {
                            key = react.Key("t-$tag")
                            tone = TagTone.Muted
                            icon = IconName.Tag
                            +tag
                        }
                    }
                }
            }
            r.comment?.let {
                p {
                    className = cx("evaluations-row-comment")
                    +it
                }
            }
        }
    }

external interface RatingDetailProps : Props {
    var ratingId: String
}

/** One rating with the snapshot of the question and reply taken when it was set (rule 5). */
val RatingDetailView =
    FC<RatingDetailProps>("EvaluationsRatingDetail") { props ->
        val (r, setR) = useState<RatingDetail?>(null)
        val (error, setError) = useState<ApiProblem?>(null)
        val (confirm, setConfirm) = useState(false)
        val (busy, setBusy) = useState(false)
        useEffect(props.ratingId) {
            try {
                setR(Server.evaluations.getRating(props.ratingId))
                setError(null)
            } catch (e: ApiProblem) {
                setError(e)
            }
        }
        div {
            className = cx("evaluations-back")
            Link {
                to = AdminPlace.href(AdminPlace.RATINGS)
                className = cx("evaluations-linkbtn")
                Icon { name = IconName.ArrowLeft }
                +t("evaluations.back", "All ratings")
            }
        }
        when {
            error != null && error.status == 404 -> {
                EmptyState {
                    icon = IconName.Star
                    title = t("evaluations.detail.gone", "This rating is gone")
                    body = t("evaluations.detail.gone-body", "It was deleted, or the address is wrong.")
                    heading = 2
                }
            }

            error != null -> {
                LoadFailed { message = error.text }
            }

            r == null -> {
                Skeleton { lines = 8 }
            }

            else -> {
                div {
                    className = cx("ui-card", "evaluations-detail")
                    asDynamic()["data-testid"] = "evaluations-detail"
                    div {
                        className = cx("evaluations-detail-head")
                        h2 {
                            className = cx("evaluations-detail-title")
                            ValueMark { value = r.value }
                        }
                        Button {
                            variant = ButtonVariant.Danger
                            size = ButtonSize.Sm
                            icon = IconName.Trash
                            testId = "evaluations-delete"
                            onClick = { setConfirm(true) }
                            +t("evaluations.delete", "Delete")
                        }
                    }
                    dl {
                        className = cx("evaluations-facts")
                        dt { +t("evaluations.fact.by", "By") }
                        dd {
                            asDynamic()["data-testid"] = "evaluations-detail-user"
                            val user = r.user
                            if (user == null) {
                                +t("evaluations.user.gone", "Deleted user")
                            } else {
                                +user.name
                                +" "
                                atrium.core.ui.Button {
                                    variant = ButtonVariant.Ghost
                                    size = ButtonSize.Sm
                                    testId = "evaluations-filter-user"
                                    onClick = {
                                        Filters.update { it.copy(userId = user.id, userName = user.name) }
                                        Nav.go(AdminPlace.href(AdminPlace.RATINGS))
                                    }
                                    +t("evaluations.user.all", "All their ratings")
                                }
                            }
                        }
                        dt { +t("evaluations.fact.when", "Rated") }
                        dd {
                            +Format.dateTime(Format.epochSeconds(r.createdAt))
                            if (r.updatedAt != r.createdAt) {
                                +t(
                                    "evaluations.fact.changed",
                                    " · changed {when}",
                                    "when" to Format.dateTime(Format.epochSeconds(r.updatedAt)),
                                )
                            }
                        }
                        dt { +t("evaluations.fact.model", "Model") }
                        dd {
                            asDynamic()["data-testid"] = "evaluations-detail-model"
                            if (r.arena) {
                                +t(
                                    "evaluations.fact.arena",
                                    "Arena {arena}, answered by {model}",
                                    "arena" to modelName(r.modelId),
                                    "model" to modelName(r.actualModel.id, r.actualModel.name),
                                )
                            } else {
                                +modelName(r.actualModel.id, r.actualModel.name)
                            }
                        }
                        if (r.reasons.isNotEmpty()) {
                            dt { +t("evaluations.fact.reasons", "Reasons") }
                            dd {
                                asDynamic()["data-testid"] = "evaluations-detail-reasons"
                                +r.reasons.joinToString(", ") { RatingLogic.reasonLabel(it) }
                            }
                        }
                        if (r.tags.isNotEmpty()) {
                            dt { +t("evaluations.fact.tags", "Tags") }
                            dd {
                                asDynamic()["data-testid"] = "evaluations-detail-tags"
                                +r.tags.joinToString(", ")
                            }
                        }
                        r.comment?.let {
                            dt { +t("evaluations.fact.comment", "Comment") }
                            dd {
                                className = cx("evaluations-pre")
                                asDynamic()["data-testid"] = "evaluations-detail-comment"
                                +it
                            }
                        }
                        if (r.comparisons.isNotEmpty()) {
                            dt { +t("evaluations.fact.comparisons", "Compared with") }
                            dd {
                                ul {
                                    className = cx("evaluations-comparisons")
                                    asDynamic()["data-testid"] = "evaluations-detail-comparisons"
                                    for (c in r.comparisons) {
                                        li {
                                            key = react.Key(c.opponentMessageId)
                                            val other = modelName(c.opponentModel.id, c.opponentModel.name)
                                            +when (c.outcome) {
                                                "win" -> t("evaluations.cmp.win", "Beat {model}", "model" to other)
                                                "loss" -> t("evaluations.cmp.loss", "Lost to {model}", "model" to other)
                                                else -> t("evaluations.cmp.tie", "Tied with {model}", "model" to other)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Snapshot { rating = r }
            }
        }
        ConfirmDialog {
            open = confirm
            title = t("evaluations.delete.title", "Delete this rating?")
            message =
                t(
                    "evaluations.delete.body",
                    "The rating and its snapshot go; the leaderboard no longer counts it. An arena reply stays revealed.",
                )
            confirmLabel = t("evaluations.delete", "Delete")
            danger = true
            this.busy = busy
            onCancel = { setConfirm(false) }
            onConfirm = {
                setBusy(true)
                AppScope.launch {
                    try {
                        Server.evaluations.deleteRating(props.ratingId)
                        toast(t("evaluations.deleted", "Rating deleted."), ToastKind.Ok)
                        setConfirm(false)
                        Nav.go(AdminPlace.href(AdminPlace.RATINGS))
                    } catch (e: Throwable) {
                        toastProblem(e)
                    } finally {
                        setBusy(false)
                    }
                }
            }
        }
    }

external interface SnapshotProps : Props {
    var rating: RatingDetail
}

/** The question and the reply as they were when rated: plain text, never the live chat. */
private val Snapshot =
    FC<SnapshotProps>("EvaluationsSnapshot") { props ->
        val snap = props.rating.snapshot
        div {
            className = cx("evaluations-snapshot")
            asDynamic()["data-testid"] = "evaluations-snapshot"
            h2 {
                className = cx("ui-section-label")
                +t("evaluations.snapshot", "Snapshot")
            }
            if (snap == null) {
                Notice {
                    kind = NoticeKind.Info
                    +t("evaluations.snapshot.gone", "The chat or the reply was deleted, so the snapshot is gone. The rating still counts.")
                }
                return@div
            }
            p {
                className = cx("evaluations-muted")
                +t("evaluations.snapshot.when", "Taken {when}", "when" to Format.dateTime(Format.epochSeconds(snap.capturedAt)))
            }
            div {
                className = cx("evaluations-snap-block")
                div {
                    className = cx("evaluations-snap-label")
                    +t("evaluations.snapshot.question", "Question")
                }
                div {
                    className = cx("evaluations-snap-text", "evaluations-pre")
                    asDynamic()["data-testid"] = "evaluations-snap-question"
                    +snap.question
                }
                if (snap.questionFiles.isNotEmpty()) {
                    div {
                        className = cx("evaluations-row-tags")
                        for (name in snap.questionFiles) {
                            Tag {
                                key = react.Key(name)
                                icon = IconName.Clip
                                tone = TagTone.Muted
                                +name
                            }
                        }
                    }
                }
            }
            div {
                className = cx("evaluations-snap-block")
                div {
                    className = cx("evaluations-snap-label")
                    +t("evaluations.snapshot.reply", "Reply")
                }
                div {
                    className = cx("evaluations-snap-text", "evaluations-pre")
                    asDynamic()["data-testid"] = "evaluations-snap-reply"
                    +snap.reply
                }
            }
        }
    }

external interface DeleteRatingsProps : Props {
    var modelId: String
    var onClose: () -> Unit
    var onDone: () -> Unit
}

/** Delete every rating, or every rating of one model (`DELETE /ratings?confirm=true[&modelId=]`). */
private val DeleteRatingsDialog =
    FC<DeleteRatingsProps>("EvaluationsDeleteRatings") { props ->
        val (model, setModel) = useState(props.modelId)
        val (busy, setBusy) = useState(false)
        Modal {
            open = true
            title = t("evaluations.delete-all.title", "Delete ratings")
            onClose = props.onClose
            testId = "evaluations-delete-dialog"
            footer =
                react.Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("evaluations.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Danger
                        loading = busy
                        testId = "evaluations-delete-confirm"
                        onClick = {
                            setBusy(true)
                            AppScope.launch {
                                try {
                                    Server.evaluations.deleteAllRatings(confirm = true, modelId = model.takeIf { it.isNotEmpty() })
                                    toast(t("evaluations.deleted-all", "Ratings deleted."), ToastKind.Ok)
                                    props.onDone()
                                    props.onClose()
                                } catch (e: Throwable) {
                                    toastProblem(e)
                                } finally {
                                    setBusy(false)
                                }
                            }
                        }
                        +(
                            if (model.isEmpty()) {
                                t("evaluations.delete-all.all", "Delete every rating")
                            } else {
                                t("evaluations.delete-all.model", "Delete these ratings")
                            }
                        )
                    }
                }
            SelectField {
                label = t("evaluations.delete-all.which", "Which ratings")
                inputId = "evaluations-delete-model"
                value = model
                options =
                    listOf(SelectOption("", t("evaluations.delete-all.every", "Every rating"))) +
                    modelOptions(listOfNotNull(model.takeIf { it.isNotEmpty() }?.let { it to null })).drop(1).map {
                        SelectOption(it.value, t("evaluations.delete-all.of", "Ratings of {model}", "model" to it.label))
                    }
                onChange = { setModel(it) }
            }
            p {
                className = cx("evaluations-muted")
                +t(
                    "evaluations.delete-all.body",
                    "Deleted ratings and their snapshots can't be restored, and the leaderboard is computed again without them. Arena replies stay revealed. Export first if you want to keep them.",
                )
            }
        }
    }
