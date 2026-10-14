package atrium.features.adminsettings

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.js.MarkdownIt
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.Banner
import atrium.core.server.BannerCreate
import atrium.core.server.BannerKind
import atrium.core.server.BannerOrder
import atrium.core.server.BannerUpdate
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SafeHtml
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.strong
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import kotlin.js.Date

/** At most this many banners exist (rule B5). */
const val MAX_BANNERS = 50
const val BANNER_TITLE_MAX = 120
const val BANNER_CONTENT_MAX = 2000

val BANNER_KINDS =
    listOf(
        SelectOption("info", "Information"),
        SelectOption("success", "Good news"),
        SelectOption("warning", "Warning"),
        SelectOption("error", "Problem"),
    )

fun bannerKindLabel(kind: BannerKind): String = BANNER_KINDS.firstOrNull { it.value == kind.value }?.label ?: kind.value

/** Where a banner is in its life (rule B2). */
enum class BannerStatus(
    val label: String,
    val tone: TagTone,
) {
    Active("Showing", TagTone.Ok),
    Off("Off", TagTone.Muted),
    Scheduled("Scheduled", TagTone.Accent),
    Ended("Ended", TagTone.Muted),
}

fun bannerStatus(
    b: Banner,
    nowMs: Double = Date.now(),
): BannerStatus {
    if (!b.enabled) return BannerStatus.Off
    val start = b.startsAt?.let { Date.parse(it) }
    val end = b.endsAt?.let { Date.parse(it) }
    return when {
        start != null && start > nowMs -> BannerStatus.Scheduled
        end != null && end <= nowMs -> BannerStatus.Ended
        else -> BannerStatus.Active
    }
}

/** An RFC 3339 instant as the value of a `datetime-local` input (local time, minutes): `2026-10-14T09:30`. */
fun isoToLocalInput(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    val ms = Date.parse(iso)
    if (ms.isNaN()) return ""
    val d = Date(ms)

    fun two(n: Int) = n.toString().padStart(2, '0')
    return "${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())}T${two(d.getHours())}:${two(d.getMinutes())}"
}

/** A `datetime-local` value (local time) as an RFC 3339 instant in UTC; null when empty or unreadable. */
fun localInputToIso(value: String): String? {
    val m = Regex("""^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})""").find(value.trim()) ?: return null
    val (y, mo, d, h, mi) = m.destructured
    val date = Date(y.toInt(), mo.toInt() - 1, d.toInt(), h.toInt(), mi.toInt(), 0, 0)
    return if (date.getTime().isNaN()) null else date.toISOString()
}

/** What the banner dialog edits. */
data class BannerDraft(
    val id: String? = null,
    val kind: String = "info",
    val title: String = "",
    val content: String = "",
    val dismissible: Boolean = true,
    val enabled: Boolean = true,
    val startsAt: String = "",
    val endsAt: String = "",
)

fun Banner.toDraft(): BannerDraft =
    BannerDraft(id, kind.value, title.orEmpty(), content, dismissible, enabled, isoToLocalInput(startsAt), isoToLocalInput(endsAt))

/** Rule B1 on a draft: a title or text, the lengths, and a start before the end. */
fun checkBanner(d: BannerDraft): FieldErrors =
    buildMap {
        if (d.title.isBlank() && d.content.isBlank()) put("content", "Write the announcement (or at least a title).")
        checkLength(d.title, "The title", BANNER_TITLE_MAX)?.let { put("title", it) }
        if (d.content.length > BANNER_CONTENT_MAX) put("content", "At most $BANNER_CONTENT_MAX characters (now ${d.content.length}).")
        val start = d.startsAt.takeIf { it.isNotBlank() }
        val end = d.endsAt.takeIf { it.isNotBlank() }
        if (start != null && localInputToIso(start) == null) put("startsAt", "Pick a date and time.")
        if (end != null && localInputToIso(end) == null) put("endsAt", "Pick a date and time.")
        val s = start?.let(::localInputToIso)
        val e = end?.let(::localInputToIso)
        if (s != null && e != null && Date.parse(s) >= Date.parse(e)) put("endsAt", "The end must be after the start.")
    }

fun BannerDraft.toCreate(): BannerCreate =
    BannerCreate(
        kind = BannerKind(kind),
        title = title.trim().ifEmpty { null },
        content = content,
        dismissible = dismissible,
        enabled = enabled,
        startsAt = localInputToIso(startsAt),
        endsAt = localInputToIso(endsAt),
    )

/** The full edit as a patch, and the fields to clear (`title`, `startsAt`, `endsAt` emptied). */
fun BannerDraft.toUpdate(): Pair<BannerUpdate, Set<String>> {
    val update =
        BannerUpdate(
            kind = BannerKind(kind),
            title = title.trim().ifEmpty { null },
            content = content,
            dismissible = dismissible,
            enabled = enabled,
            startsAt = localInputToIso(startsAt),
            endsAt = localInputToIso(endsAt),
        )
    val clear =
        buildSet {
            if (update.title == null) add("title")
            if (update.startsAt == null) add("startsAt")
            if (update.endsAt == null) add("endsAt")
        }
    return update to clear
}

private val markdown by lazy { MarkdownIt(js("({html: false, linkify: true, breaks: true})")) }

/** A banner's Markdown as HTML (no raw HTML; [SafeHtml] sanitises it as well). */
fun bannerHtml(content: String): String = markdown.render(content)

/** Admin › Settings › Banners: announcements above every page (rules B1–B6). */
val BannersSection =
    FC<Props>("AdminSettingsBanners") {
        val (items, setItems) = useState<List<Banner>?>(null)
        val (loadError, setLoadError) = useState<ApiProblem?>(null)
        val (reload, setReload) = useState(0)
        val (editing, setEditing) = useState<BannerDraft?>(null)
        val (deleting, setDeleting) = useState<Banner?>(null)
        val (busy, setBusy) = useState(false)

        useEffect(reload) {
            try {
                setItems(
                    Server.adminSettings
                        .listBanners(scope = "all")
                        .items
                        .sortedBy { it.position },
                )
                setLoadError(null)
            } catch (e: ApiProblem) {
                setLoadError(e)
            }
        }
        useEffect(Unit) {
            val off = Realtime.on(RealtimeEvents.BannersChanged) { _, _ -> setReload { it + 1 } }
            val off2 = Realtime.onReconnect { setReload { it + 1 } }
            try {
                awaitCancellation()
            } finally {
                off()
                off2()
            }
        }

        fun replace(saved: Banner) = setItems { list -> list?.map { if (it.id == saved.id) saved else it } }

        fun move(
            i: Int,
            delta: Int,
        ) {
            val list = items ?: return
            val next = list.moved(i, delta)
            setItems(next)
            AppScope.launch {
                try {
                    setItems(
                        Server.adminSettings
                            .reorderBanners(BannerOrder(next.map { it.id }))
                            .items
                            .sortedBy { it.position },
                    )
                } catch (e: ApiProblem) {
                    toast(e.text, ToastKind.Error)
                    setReload { it + 1 }
                }
            }
        }

        fun setEnabled(
            b: Banner,
            on: Boolean,
        ) {
            AppScope.launch {
                try {
                    replace(Server.adminSettings.updateBanner(b.id, BannerUpdate(enabled = on)))
                    toast(if (on) "Banner turned on" else "Banner turned off", ToastKind.Ok)
                } catch (e: ApiProblem) {
                    toast(e.text, ToastKind.Error)
                }
            }
        }

        if (loadError != null) {
            LoadProblem {
                error = loadError
                onRetry = { setReload { it + 1 } }
            }
            return@FC
        }
        if (items == null) {
            div {
                className = cx("admin-settings-section")
                asDynamic()["aria-busy"] = "true"
                Skeleton { lines = 4 }
            }
            return@FC
        }
        Section {
            title = t("admin-settings.banners", "Banners")
            description =
                t(
                    "admin-settings.banners-desc",
                    "Announcements above every page, in this order. Markdown works in the text. People who closed a banner see it again after you edit it.",
                )
            testId = "as-banners"
            if (items.isEmpty()) {
                EmptyState {
                    icon = IconName.Info
                    title = t("admin-settings.banners-empty", "No banners")
                    body = t("admin-settings.banners-empty-body", "Add one to tell everyone about maintenance or news.")
                }
            }
            ul {
                className = cx("admin-settings-cards")
                items.forEachIndexed { i, b ->
                    val status = bannerStatus(b)
                    val name = b.title?.takeIf { it.isNotBlank() } ?: "Banner ${i + 1}"
                    li {
                        key = react.Key(b.id)
                        className = cx("admin-settings-card", "admin-settings-banner")
                        asDynamic()["data-testid"] = "as-banner-row"
                        asDynamic()["data-id"] = b.id
                        div {
                            className = cx("admin-settings-card-head")
                            div {
                                className = cx("admin-settings-card-title", "admin-settings-banner-title")
                                Tag {
                                    tone =
                                        when (b.kind) {
                                            BannerKind.Error -> TagTone.Danger
                                            BannerKind.Warning -> TagTone.Warn
                                            BannerKind.Success -> TagTone.Ok
                                            else -> TagTone.Accent
                                        }
                                    +bannerKindLabel(b.kind)
                                }
                                strong { +name }
                                span {
                                    asDynamic()["data-testid"] = "as-banner-status"
                                    Tag {
                                        tone = status.tone
                                        +status.label
                                    }
                                }
                            }
                            IconButton {
                                icon = IconName.Up
                                label = "Move $name up"
                                disabled = i == 0
                                onClick = { move(i, -1) }
                            }
                            IconButton {
                                icon = IconName.Down
                                label = "Move $name down"
                                disabled = i == items.lastIndex
                                onClick = { move(i, 1) }
                            }
                            IconButton {
                                icon = IconName.Pencil
                                label = "Edit $name"
                                testId = "as-banner-edit"
                                onClick = { setEditing(b.toDraft()) }
                            }
                            IconButton {
                                icon = IconName.Trash
                                label = "Delete $name"
                                testId = "as-banner-delete"
                                onClick = { setDeleting(b) }
                            }
                        }
                        if (b.content.isNotBlank()) {
                            SafeHtml {
                                html = bannerHtml(b.content)
                                extraClass = "admin-settings-banner-preview"
                            }
                        }
                        div {
                            className = cx("admin-settings-banner-foot")
                            span {
                                className = cx("admin-settings-list-sub")
                                +bannerSchedule(b)
                            }
                            Toggle {
                                label = "Show $name"
                                checked = b.enabled
                                onChange = { setEnabled(b, it) }
                            }
                        }
                    }
                }
            }
            div {
                className = cx("admin-settings-actions")
                span {
                    className = cx("admin-settings-text")
                    asDynamic()["data-testid"] = "as-banner-count"
                    +"${items.size} of $MAX_BANNERS"
                }
                Button {
                    variant = ButtonVariant.Secondary
                    size = ButtonSize.Sm
                    icon = IconName.Plus
                    testId = "as-banner-add"
                    disabled = items.size >= MAX_BANNERS
                    onClick = { setEditing(BannerDraft()) }
                    +"Add banner"
                }
            }
        }
        Modal {
            open = editing != null
            title = if (editing?.id == null) "Add banner" else "Edit banner"
            onClose = { setEditing(null) }
            testId = "as-banner-dialog"
            wide = true
            editing?.let { d ->
                BannerForm {
                    key = react.Key(d.id ?: "new")
                    draft = d
                    onClose = { setEditing(null) }
                    onSaved = { saved ->
                        setEditing(null)
                        setItems { list ->
                            val l = list.orEmpty()
                            if (l.any { it.id == saved.id }) l.map { if (it.id == saved.id) saved else it } else l + saved
                        }
                    }
                }
            }
        }
        ConfirmDialog {
            open = deleting != null
            title = t("admin-settings.banners-delete", "Delete this banner?")
            message = "It disappears for everyone at once."
            confirmLabel = "Delete"
            danger = true
            this.busy = busy
            onCancel = { setDeleting(null) }
            onConfirm = {
                val b = deleting
                if (b != null) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            Server.adminSettings.deleteBanner(b.id)
                            setItems { list -> list?.filter { it.id != b.id } }
                            toast("Banner deleted", ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            toast(e.text, ToastKind.Error)
                            setReload { it + 1 }
                        }
                        setBusy(false)
                        setDeleting(null)
                    }
                }
            }
        }
    }

/** "From Oct 14 09:30 until Oct 15 18:00 · people can close it". */
fun bannerSchedule(b: Banner): String {
    val parts = mutableListOf<String>()
    b.startsAt?.let { parts += "From ${Format.dateTime(Format.epochSeconds(it))}" }
    b.endsAt?.let { parts += "until ${Format.dateTime(Format.epochSeconds(it))}" }
    if (parts.isEmpty()) parts += "No end date"
    return parts.joinToString(" ") + if (b.dismissible) " · people can close it" else " · stays until it ends"
}

private external interface BannerFormProps : Props {
    var draft: BannerDraft
    var onClose: () -> Unit
    var onSaved: (Banner) -> Unit
}

private val BannerForm =
    FC<BannerFormProps>("AdminSettingsBannerForm") { props ->
        val (d, setD) = useState(props.draft)
        val (errors, setErrors) = useState<FieldErrors>(emptyMap())
        val (problem, setProblem) = useState<String?>(null)
        val (saving, setSaving) = useState(false)

        fun edit(
            field: String,
            f: (BannerDraft) -> BannerDraft,
        ) {
            setD(f)
            setErrors { it - field }
            setProblem(null)
        }

        fun submit() {
            val errs = checkBanner(d)
            setErrors(errs)
            if (errs.isNotEmpty()) return
            setSaving(true)
            setProblem(null)
            AppScope.launch {
                try {
                    val id = d.id
                    val saved =
                        if (id == null) {
                            Server.adminSettings.createBanner(d.toCreate())
                        } else {
                            val (update, clear) = d.toUpdate()
                            Server.adminSettings.updateBanner(id, update, clear)
                        }
                    toast(if (id == null) "Banner added" else "Banner saved", ToastKind.Ok)
                    props.onSaved(saved)
                } catch (e: ApiProblem) {
                    setErrors(e.fieldErrors())
                    setProblem(
                        when (e.code) {
                            "banners.limit_reached" -> "There are already $MAX_BANNERS banners. Delete one to add another."
                            ApiProblem.VALIDATION_FAILED -> if (e.errors.isEmpty()) e.text else null
                            else -> e.text
                        },
                    )
                    setSaving(false)
                }
            }
        }

        form {
            className = cx("admin-settings-dialog-form")
            noValidate = true
            onSubmit = { e ->
                e.preventDefault()
                if (!saving) submit()
            }
            div {
                className = cx("admin-settings-grid")
                SelectField {
                    label = "Kind"
                    value = d.kind
                    inputId = "as-banner-kind"
                    options = if (BANNER_KINDS.any { it.value == d.kind }) BANNER_KINDS else BANNER_KINDS + SelectOption(d.kind, d.kind)
                    onChange = { v -> edit("kind") { it.copy(kind = v) } }
                }
                TextField {
                    label = "Title"
                    value = d.title
                    inputId = "as-banner-title"
                    hint = "Optional, up to $BANNER_TITLE_MAX characters."
                    error = errors["title"]
                    onChange = { v -> edit("title") { it.copy(title = v) } }
                }
            }
            TextArea {
                label = "Text"
                value = d.content
                inputId = "as-banner-content"
                rows = 3
                hint = "Markdown: **bold**, _italic_, [links](https://example.com). ${d.content.length}/$BANNER_CONTENT_MAX"
                error = errors["content"]
                onChange = { v -> edit("content") { it.copy(content = v) } }
            }
            if (d.content.isNotBlank()) {
                div {
                    className = cx("admin-settings-banner-sample", "admin-settings-banner-sample--${d.kind}")
                    asDynamic()["data-testid"] = "as-banner-preview"
                    span {
                        className = cx("admin-settings-row-desc")
                        +"Preview"
                    }
                    if (d.title.isNotBlank()) strong { +d.title.trim() }
                    SafeHtml { html = bannerHtml(d.content) }
                }
            }
            div {
                className = cx("admin-settings-grid")
                TextField {
                    label = "Show from"
                    type = "datetime-local"
                    value = d.startsAt
                    inputId = "as-banner-starts"
                    hint = "Empty: right away."
                    error = errors["startsAt"]
                    onChange = { v -> edit("startsAt") { it.copy(startsAt = v) } }
                }
                TextField {
                    label = "Hide from"
                    type = "datetime-local"
                    value = d.endsAt
                    inputId = "as-banner-ends"
                    hint = "Empty: until you remove it."
                    error = errors["endsAt"]
                    onChange = { v -> edit("endsAt") { it.copy(endsAt = v) } }
                }
            }
            div {
                className = cx("admin-settings-dialog-toggle")
                Toggle {
                    label = "People can close it"
                    checked = d.dismissible
                    onChange = { v -> edit("dismissible") { it.copy(dismissible = v) } }
                }
            }
            div {
                className = cx("admin-settings-dialog-toggle")
                Toggle {
                    label = "On"
                    checked = d.enabled
                    onChange = { v -> edit("enabled") { it.copy(enabled = v) } }
                }
            }
            problem?.let {
                div {
                    asDynamic()["data-testid"] = "as-banner-error"
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
            }
            div {
                className = cx("admin-settings-dialog-foot")
                Button {
                    variant = ButtonVariant.Ghost
                    onClick = props.onClose
                    +"Cancel"
                }
                Button {
                    variant = ButtonVariant.Primary
                    submit = true
                    loading = saving
                    testId = "as-banner-save"
                    +(if (d.id == null) "Add banner" else "Save")
                }
            }
        }
    }
