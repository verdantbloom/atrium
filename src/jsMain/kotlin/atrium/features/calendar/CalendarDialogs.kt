package atrium.features.calendar

import atrium.core.i18n.t
import atrium.core.js.Clipboard
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.ApiProblem
import atrium.core.server.Calendar
import atrium.core.server.CalendarCreate
import atrium.core.server.CalendarFeedToken
import atrium.core.server.CalendarImportResult
import atrium.core.server.CalendarUpdate
import atrium.core.server.EveryoneAccess
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Spinner
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.ariaChecked
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toastError
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import react.FC
import react.Fragment
import react.Key
import react.Props
import react.create
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h3
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useMemo
import react.useState
import web.html.ButtonType
import web.html.InputType

private val buttonType: ButtonType get() = "button".unsafeCast<ButtonType>()

external interface CalendarDialogProps : Props {
    var calendar: Calendar
    var onClose: () -> Unit
}

external interface CalendarFormProps : Props {
    /** Null: a new calendar. */
    var calendar: Calendar?
    var onClose: () -> Unit
}

/** Create a calendar, or change its name, colour, time zone and description (writers). */
val CalendarFormDialog =
    FC<CalendarFormProps>("CalendarFormDialog") { props ->
        val c = props.calendar
        val (name, setName) = useState(c?.name ?: "")
        val (color, setColor) = useState(c?.color ?: CalendarLogic.COLORS.first())
        val (zone, setZone) = useState(c?.timezone ?: Zones.local())
        val (description, setDescription) = useState(c?.description ?: "")
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (saving, setSaving) = useState(false)
        val zones = useMemo(Unit) { Zones.all() }

        fun save() {
            if (name.isBlank()) {
                setErrors(mapOf("name" to t("calendar.name-required", "Give the calendar a name.")))
                return
            }
            setSaving(true)
            AppScope.launch {
                try {
                    val saved =
                        if (c == null) {
                            Server.calendar.createCalendar(
                                CalendarCreate(
                                    name = name.trim(),
                                    color = color,
                                    timezone = zone,
                                    description = description.takeIf { it.isNotEmpty() },
                                ),
                            )
                        } else {
                            val body =
                                CalendarUpdate(
                                    name = name.trim().takeIf { it != c.name },
                                    color = color.takeIf { it != c.color },
                                    timezone = zone.takeIf { it != c.timezone },
                                    description = description.takeIf { it != c.description },
                                )
                            if (body == CalendarUpdate()) {
                                props.onClose()
                                return@launch
                            }
                            Server.calendar.updateCalendar(c.id, body, ifMatch = c.version)
                        }
                    CalendarStore.upsert(saved)
                    CalendarStore.refresh()
                    Toasts.show(
                        if (c ==
                            null
                        ) {
                            t("calendar.calendar-created", "Calendar created")
                        } else {
                            t("calendar.calendar-saved", "Calendar saved")
                        },
                        ToastKind.Ok,
                    )
                    props.onClose()
                } catch (e: ApiProblem) {
                    when (e.code) {
                        ApiProblem.VALIDATION_FAILED -> {
                            setErrors(CalendarLogic.fieldErrors(e))
                        }

                        ApiProblem.VERSION_MISMATCH -> {
                            CalendarStore.reloadCalendars()
                            Toasts.show(t("calendar.calendar-stale", "The calendar was changed meanwhile. Open it again."), ToastKind.Info)
                            props.onClose()
                        }

                        else -> {
                            toastError(e)
                        }
                    }
                } finally {
                    setSaving(false)
                }
            }
        }

        Modal {
            open = true
            title = if (c == null) t("calendar.new-calendar", "New calendar") else t("calendar.edit-calendar", "Edit calendar")
            onClose = props.onClose
            testId = "calendar-form"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("calendar.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = saving
                        testId = "calendar-form-save"
                        onClick = ::save
                        +if (c == null) t("calendar.create", "Create") else t("calendar.save", "Save")
                    }
                }
            div {
                className = cx("calendar-form")
                TextField {
                    label = t("calendar.f-name", "Name")
                    value = name
                    autoFocus = true
                    inputId = "calendar-cal-name"
                    error = errors["name"]
                    onChange = { setName(it) }
                }
                div {
                    className = cx("ui-field")
                    span {
                        className = cx("ui-field-label")
                        id = atrium.core.ui.id("calendar-color-label")
                        +t("calendar.f-color", "Colour")
                    }
                    div {
                        className = cx("calendar-colors")
                        role = role("radiogroup")
                        asDynamic()["aria-labelledby"] = "calendar-color-label"
                        for (sw in CalendarLogic.COLORS) {
                            button {
                                key = Key(sw)
                                type = buttonType
                                className = cx("calendar-color", "calendar-color--on".takeIf { sw == color.lowercase() })
                                role = role("radio")
                                ariaChecked = ariaChecked(sw == color.lowercase())
                                ariaLabel = sw
                                asDynamic()["data-testid"] = "calendar-color"
                                asDynamic().style = styleOf("--cal-color" to sw)
                                onClick = { setColor(sw) }
                            }
                        }
                        label {
                            className = cx("calendar-color-custom")
                            span {
                                className = cx("sr-only")
                                +t("calendar.f-color-custom", "Custom colour")
                            }
                            input {
                                type = "color".unsafeCast<InputType>()
                                value = color
                                asDynamic()["data-testid"] = "calendar-color-custom"
                                onChange = { e -> setColor(e.target.value) }
                            }
                        }
                    }
                    errors["color"]?.let {
                        span {
                            className = cx("ui-field-error")
                            +it
                        }
                    }
                }
                SelectField {
                    label = t("calendar.f-zone", "Time zone")
                    value = zone
                    inputId = "calendar-cal-zone"
                    hint = t("calendar.f-zone-hint", "For new events in this calendar. Existing events keep their own.")
                    error = errors["timezone"]
                    options = (if (zone in zones) zones else listOf(zone) + zones).map { SelectOption(it, it.replace('_', ' ')) }
                    onChange = { setZone(it) }
                }
                TextArea {
                    label = t("calendar.f-description", "Description")
                    value = description
                    rows = 2
                    inputId = "calendar-cal-description"
                    error = errors["description"]
                    onChange = { setDescription(it) }
                }
            }
        }
    }

/** A person or group with access, for the share dialog. */
private data class ShareRow(
    val type: String,
    val id: String,
    val name: String,
    val sub: String,
    val level: AccessLevel,
)

/**
 * Share a calendar (owner, rule 3): everyone signed in (needs `sharing.calendars_public`), and people
 * (`sharing.with_users`) or groups (`sharing.with_groups`) with "Can view" or "Can edit" (needs `sharing.calendars`).
 * Saved with `PATCH /calendars/{id}` (`access`, `If-Match`).
 */
val CalendarShareDialog =
    FC<CalendarDialogProps>("CalendarShareDialog") { props ->
        val c = props.calendar
        val allowPublic = Auth.can("sharing.calendars_public")
        val allowUsers = Auth.can("sharing.calendars") && Auth.can("sharing.with_users")
        val allowGroups = Auth.can("sharing.calendars") && Auth.can("sharing.with_groups")
        val start = c.access ?: CalendarLogic.privateAccess()
        val (access, setAccess) = useState(start)
        val (query, setQuery) = useState("")
        val (results, setResults) = useState<List<ShareRow>?>(null)
        val (searching, setSearching) = useState(false)
        val (saving, setSaving) = useState(false)
        val (errors, setErrors) = useState<Map<Int, String>>(emptyMap())

        useEffect(query) {
            val q = query.trim()
            if (q.length < 2) {
                setResults(null)
                return@useEffect
            }
            delay(250)
            setSearching(true)
            val found = mutableListOf<ShareRow>()
            for (kind in listOfNotNull("user".takeIf { allowUsers }, "group".takeIf { allowGroups })) {
                try {
                    Server.usersGroups.searchDirectory(kind, q = q.take(200), limit = 8).items.forEach { d ->
                        if (d.id == c.owner.id) return@forEach
                        val sub = if (d.kind == "group") "${d.memberCount ?: 0} members" else d.email.orEmpty()
                        found += ShareRow(d.kind, d.id, d.name, sub, AccessLevel.Read)
                    }
                } catch (e: ApiProblem) {
                    if (e.status != 403) toastError(e)
                }
            }
            setResults(found.filterNot { f -> access.grants.any { it.principalType == f.type && it.principalId == f.id } }.take(10))
            setSearching(false)
        }

        fun add(r: ShareRow) {
            val principal = JsonObject(mapOf("name" to JsonPrimitive(r.name), "email" to JsonPrimitive(r.sub)))
            setAccess(CalendarLogic.withGrant(access, AccessGrant(r.type, r.id, r.level, principal)))
            setQuery("")
            setResults(null)
        }

        fun save() {
            setSaving(true)
            setErrors(emptyMap())
            AppScope.launch {
                try {
                    val saved =
                        Server.calendar.updateCalendar(
                            c.id,
                            CalendarUpdate(access = CalendarLogic.accessToSend(access)),
                            ifMatch = c.version,
                        )
                    CalendarStore.upsert(saved)
                    Toasts.show(t("calendar.share-saved", "Sharing updated"), ToastKind.Ok)
                    props.onClose()
                } catch (e: ApiProblem) {
                    when (e.code) {
                        ApiProblem.VALIDATION_FAILED -> {
                            setErrors(
                                e.errors.associate { err ->
                                    val idx =
                                        Regex("grants[.\\[](\\d+)")
                                            .find(err.field)
                                            ?.groupValues
                                            ?.get(1)
                                            ?.toIntOrNull() ?: -1
                                    idx to err.message
                                },
                            )
                        }

                        ApiProblem.VERSION_MISMATCH -> {
                            CalendarStore.reloadCalendars()
                            Toasts.show(t("calendar.share-stale", "Sharing changed in the meantime. Open it again."), ToastKind.Info)
                            props.onClose()
                        }

                        else -> {
                            toastError(e)
                        }
                    }
                } finally {
                    setSaving(false)
                }
            }
        }

        val everyoneOptions =
            listOfNotNull(
                SelectOption(EveryoneAccess.None.value, t("calendar.access-private", "Only the people below")),
                SelectOption(EveryoneAccess.Read.value, t("calendar.access-all-read", "Everyone signed in can view"))
                    .takeIf { allowPublic || access.everyone == EveryoneAccess.Read },
                SelectOption(EveryoneAccess.Write.value, t("calendar.access-all-write", "Everyone signed in can edit"))
                    .takeIf { allowPublic || access.everyone == EveryoneAccess.Write },
            )

        Modal {
            open = true
            title = t("calendar.share-title", "Share \"{name}\"", "name" to c.name)
            onClose = props.onClose
            wide = true
            testId = "calendar-share"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("calendar.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = saving
                        testId = "calendar-share-save"
                        onClick = ::save
                        +t("calendar.save", "Save")
                    }
                }
            div {
                className = cx("calendar-share")
                SelectField {
                    label = t("calendar.access-general", "General access")
                    value = access.everyone.value
                    options = everyoneOptions
                    inputId = "calendar-share-everyone"
                    disabled = !allowPublic && access.everyone == EveryoneAccess.None
                    error = errors[-1]
                    hint = if (allowPublic) null else t("calendar.access-no-public", "Your account can't share calendars with everyone.")
                    onChange = { v -> setAccess(access.copy(everyone = EveryoneAccess(v))) }
                }
                h3 {
                    className = cx("ui-section-label")
                    +t("calendar.access-people", "People and groups")
                }
                if (allowUsers || allowGroups) {
                    div {
                        className = cx("calendar-share-add")
                        TextField {
                            label = t("calendar.access-add", "Add people or groups")
                            type = "search"
                            value = query
                            inputId = "calendar-share-search"
                            placeholder = t("calendar.access-add-ph", "Search by name or email")
                            onChange = { setQuery(it) }
                        }
                        if (searching) Spinner { small = true }
                        results?.let { list ->
                            if (list.isEmpty()) {
                                p {
                                    className = cx("calendar-cal-sub")
                                    +t("calendar.access-none", "No one matches \"{q}\"", "q" to query.trim())
                                }
                            } else {
                                ul {
                                    className = cx("calendar-share-results")
                                    ariaLabel = t("calendar.access-results", "Matches")
                                    for (r in list) {
                                        li {
                                            key = Key("${r.type}:${r.id}")
                                            button {
                                                type = buttonType
                                                className = cx("calendar-share-result")
                                                asDynamic()["data-testid"] = "calendar-share-result"
                                                onClick = { add(r) }
                                                Icon { name = if (r.type == "group") IconName.Users else IconName.User }
                                                span {
                                                    className = cx("truncate")
                                                    +r.name
                                                }
                                                span {
                                                    className = cx("calendar-cal-sub", "truncate")
                                                    +r.sub
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Notice {
                        kind = NoticeKind.Info
                        +t("calendar.access-cant-add", "Your account can't share calendars with specific people or groups.")
                    }
                }
                if (access.grants.isEmpty()) {
                    EmptyState {
                        icon = IconName.Lock
                        heading = 4
                        title =
                            if (access.everyone == EveryoneAccess.None) {
                                t("calendar.access-only-you", "Only you can see this calendar")
                            } else {
                                t("calendar.access-no-people", "No one else has been added")
                            }
                    }
                } else {
                    ul {
                        className = cx("calendar-share-list")
                        ariaLabel = t("calendar.access-people", "People and groups")
                        access.grants.forEachIndexed { index, g ->
                            val who = CalendarLogic.principalName(g)
                            li {
                                key = Key("${g.principalType}:${g.principalId}")
                                className = cx("calendar-share-row")
                                asDynamic()["data-testid"] = "calendar-share-row"
                                Icon { name = if (g.principalType == "group") IconName.Users else IconName.User }
                                div {
                                    className = cx("calendar-share-who")
                                    span {
                                        className = cx("truncate")
                                        +who
                                    }
                                    errors[index]?.let { msg ->
                                        span {
                                            className = cx("ui-field-error")
                                            +msg
                                        }
                                    }
                                }
                                SelectField {
                                    label = t("calendar.access-level-for", "Access for {name}", "name" to who)
                                    hideLabel = true
                                    value = g.level.value
                                    options =
                                        listOf(
                                            SelectOption(AccessLevel.Read.value, t("calendar.can-view-opt", "Can view")),
                                            SelectOption(AccessLevel.Write.value, t("calendar.can-edit-opt", "Can edit")),
                                        )
                                    onChange = { v -> setAccess(CalendarLogic.withGrant(access, g.copy(level = CalendarLogic.levelOf(v)))) }
                                }
                                IconButton {
                                    icon = IconName.Close
                                    label = t("calendar.access-remove", "Remove {name}", "name" to who)
                                    size = ButtonSize.Sm
                                    testId = "calendar-share-remove"
                                    onClick = { setAccess(CalendarLogic.withoutGrant(access, g.principalType, g.principalId)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

/** Import an `.ics` file into a calendar (writers, rule 12) and show what happened. */
val CalendarImportDialog =
    FC<CalendarDialogProps>("CalendarImportDialog") { props ->
        val c = props.calendar
        val (file, setFile) = useState<dynamic>(null)
        val (busy, setBusy) = useState(false)
        val (progress, setProgress) = useState(0.0)
        val (result, setResult) = useState<CalendarImportResult?>(null)
        val (error, setError) = useState<String?>(null)

        fun upload() {
            val f = file ?: return
            setBusy(true)
            setError(null)
            setResult(null)
            AppScope.launch {
                try {
                    val r =
                        Server.calendar.importCalendar(c.id, f.unsafeCast<web.blob.Blob>(), fileName = f.name as String, onProgress = { p ->
                            setProgress(p.fraction ?: 0.0)
                        })
                    setResult(r)
                    CalendarStore.reveal(c.id)
                    CalendarStore.refresh()
                } catch (e: ApiProblem) {
                    setError(
                        when {
                            e.status == 413 -> t("calendar.import-too-big", "The file is too large: at most 5 MB.")
                            e.code == "calendar.invalid_ics" -> t("calendar.import-invalid", "This isn't an iCalendar (.ics) file.")
                            else -> e.text
                        },
                    )
                } finally {
                    setBusy(false)
                }
            }
        }

        Modal {
            open = true
            title = t("calendar.import-title", "Import into \"{name}\"", "name" to c.name)
            onClose = props.onClose
            testId = "calendar-import"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +if (result != null) t("calendar.done", "Done") else t("calendar.cancel", "Cancel")
                    }
                    if (result == null) {
                        Button {
                            variant = ButtonVariant.Primary
                            loading = busy
                            disabled = file == null
                            testId = "calendar-import-go"
                            onClick = ::upload
                            +t("calendar.import-go", "Import")
                        }
                    }
                }
            div {
                className = cx("calendar-form")
                p {
                    className = cx("calendar-cal-sub")
                    +t(
                        "calendar.import-help",
                        "Events from an .ics file (at most 5 MB) are added; events already imported are updated. Nothing is deleted.",
                    )
                }
                div {
                    className = cx("ui-field")
                    label {
                        className = cx("ui-field-label")
                        htmlFor = atrium.core.ui.id("calendar-import-file")
                        +t("calendar.import-file", "File")
                    }
                    input {
                        id = atrium.core.ui.id("calendar-import-file")
                        type = "file".unsafeCast<InputType>()
                        className = cx("calendar-file")
                        accept = ".ics,text/calendar"
                        onChange = { e ->
                            setFile(e.target.asDynamic().files[0])
                            setResult(null)
                            setError(null)
                        }
                    }
                }
                if (busy && progress > 0 && progress < 1) {
                    span {
                        className = cx("calendar-cal-sub")
                        +t("calendar.import-progress", "Uploading… {p}%", "p" to (progress * 100).toInt())
                    }
                }
                error?.let {
                    Notice {
                        kind = NoticeKind.Error
                        span {
                            asDynamic()["data-testid"] = "calendar-import-error"
                            +it
                        }
                    }
                }
                result?.let { r ->
                    div {
                        className = cx("calendar-import-result")
                        asDynamic()["data-testid"] = "calendar-import-result"
                        p {
                            +t(
                                "calendar.import-summary",
                                "{created} added, {updated} updated, {unchanged} unchanged, {skipped} skipped.",
                                "created" to r.created,
                                "updated" to r.updated,
                                "unchanged" to r.unchanged,
                                "skipped" to r.skipped,
                            )
                        }
                        if (r.errors.isNotEmpty()) {
                            h3 {
                                className = cx("ui-section-label")
                                +t("calendar.import-errors", "Not imported")
                            }
                            ul {
                                className = cx("calendar-import-errors")
                                for (err in r.errors) {
                                    li {
                                        key = Key("e${err.index}:${err.code}")
                                        asDynamic()["data-testid"] = "calendar-import-problem"
                                        span {
                                            className = cx("calendar-import-code")
                                            +err.code
                                        }
                                        +" ${t(
                                            "calendar.import-event-n",
                                            "Event {n}",
                                            "n" to (err.index + 1),
                                        )}${err.uid?.let { " ($it)" } ?: ""}: ${err.message}"
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

/**
 * The private subscription link (owner, rule 14): create, replace or turn off. The link is shown once, right after it
 * was made; creating needs `sharing.calendars_public` and the feature `calendar_feeds`, turning it off does not.
 */
val CalendarFeedDialog =
    FC<CalendarDialogProps>("CalendarFeedDialog") { props ->
        val c = CalendarStore.calendar(props.calendar.id) ?: props.calendar
        val (token, setToken) = useState<CalendarFeedToken?>(null)
        val (busy, setBusy) = useState(false)
        val active = token != null || c.feed?.active == true
        val allowed = Auth.can("sharing.calendars_public")

        fun create() {
            setBusy(true)
            AppScope.launch {
                try {
                    val tk = Server.calendar.createCalendarFeedToken(c.id)
                    setToken(tk)
                    CalendarStore.reloadCalendars()
                } catch (e: ApiProblem) {
                    toastError(e)
                } finally {
                    setBusy(false)
                }
            }
        }

        fun revoke() {
            setBusy(true)
            AppScope.launch {
                try {
                    Server.calendar.deleteCalendarFeedToken(c.id)
                    setToken(null)
                    CalendarStore.reloadCalendars()
                    Toasts.show(t("calendar.feed-off", "Subscription link turned off"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    toastError(e)
                } finally {
                    setBusy(false)
                }
            }
        }

        Modal {
            open = true
            title = t("calendar.feed-title", "Subscription link for \"{name}\"", "name" to c.name)
            onClose = props.onClose
            wide = true
            testId = "calendar-feed"
            footer =
                Fragment.create {
                    if (active) {
                        Button {
                            variant = ButtonVariant.Danger
                            loading = busy
                            testId = "calendar-feed-revoke"
                            onClick = ::revoke
                            +t("calendar.feed-revoke", "Turn off")
                        }
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = busy
                        disabled = !allowed
                        testId = "calendar-feed-create"
                        onClick = ::create
                        +if (active) t("calendar.feed-rotate", "New link") else t("calendar.feed-create", "Create link")
                    }
                }
            div {
                className = cx("calendar-form")
                p {
                    +t(
                        "calendar.feed-help",
                        "Other calendar apps (your phone, a desktop calendar) can subscribe to this calendar with a private link. " +
                            "Anyone who has the link can see every event, so share it only with your own devices.",
                    )
                }
                if (!allowed) {
                    Notice {
                        kind = NoticeKind.Info
                        +t("calendar.feed-not-allowed", "Your account can't create subscription links. Ask an admin.")
                    }
                }
                val tk = token
                when {
                    tk != null -> {
                        div {
                            className = cx("calendar-feed-url")
                            TextField {
                                label = t("calendar.feed-url", "Subscription link")
                                value = tk.url
                                inputId = "calendar-feed-url"
                                hint = t("calendar.feed-once", "Copy it now: it is shown only once. Making a new link stops this one.")
                                onChange = {}
                            }
                            Button {
                                variant = ButtonVariant.Secondary
                                icon = IconName.Copy
                                testId = "calendar-feed-copy"
                                onClick = {
                                    AppScope.launch {
                                        if (Clipboard.copy(tk.url)) Toasts.show(t("calendar.copied", "Link copied"), ToastKind.Ok)
                                    }
                                }
                                +t("calendar.copy", "Copy")
                            }
                        }
                    }

                    active -> {
                        p {
                            className = cx("calendar-cal-sub")
                            asDynamic()["data-testid"] = "calendar-feed-status"
                            +t(
                                "calendar.feed-active",
                                "A link is active{since}. It can't be shown again; make a new one to see a link.",
                                "since" to
                                    (
                                        c.feed?.createdAt?.let {
                                            " since ${longDate(
                                                Zones.toLocal(Zones.parseInstant(it), Zones.local()).date,
                                            )}"
                                        }
                                            ?: ""
                                    ),
                            )
                        }
                    }

                    else -> {
                        p {
                            className = cx("calendar-cal-sub")
                            asDynamic()["data-testid"] = "calendar-feed-status"
                            +t("calendar.feed-none", "No link yet.")
                        }
                    }
                }
            }
        }
    }
