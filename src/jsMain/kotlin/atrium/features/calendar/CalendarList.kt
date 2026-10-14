package atrium.features.calendar

import atrium.core.i18n.t
import atrium.core.js.Downloads
import atrium.core.server.ApiProblem
import atrium.core.server.Calendar
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.ButtonSize
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.MenuButton
import atrium.core.ui.MenuEntry
import atrium.core.ui.MenuItem
import atrium.core.ui.MenuSeparator
import atrium.core.ui.Placement
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.cx
import atrium.core.ui.toastError
import kotlinx.coroutines.launch
import react.ChildrenBuilder
import react.FC
import react.Key
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useState
import web.html.InputType

/** A dialog the list opens for one calendar (or for a new one: [calendar] null). */
private data class ListDialog(
    val kind: String,
    val calendar: Calendar?,
)

external interface CalendarListProps : Props {
    /** After an action that should close the phone sheet. */
    var onDone: () -> Unit
}

/**
 * The calendars: mine (the default first) and those shared with me, each with a checkbox in its colour (shown or
 * hidden in the views), and a menu by access: show only this, edit, share, import, export, feed URL, delete.
 */
val CalendarList =
    FC<CalendarListProps>("CalendarList") { props ->
        val st = useStore(CalendarStore)
        val (dialog, setDialog) = useState<ListDialog?>(null)
        val (busy, setBusy) = useState(false)
        val cals = st.calendars ?: return@FC
        val (mine, shared) = CalendarLogic.groups(cals)

        fun export(c: Calendar) {
            AppScope.launch {
                try {
                    val file = Server.calendar.exportCalendar(c.id)
                    Downloads.blob(file.fileName ?: "${c.name}.ics", file.blob())
                } catch (e: ApiProblem) {
                    toastError(e)
                }
            }
        }

        fun menu(c: Calendar): List<MenuEntry> {
            val owner = CalendarLogic.isOwner(c)
            val writer = CalendarLogic.canWrite(c.myAccess)
            val canShare = owner && (Auth.can("sharing.calendars") || Auth.can("sharing.calendars_public"))
            return buildList {
                add(
                    MenuItem(
                        t("calendar.only", "Show only this"),
                        { CalendarStore.only(c.id) },
                        IconName.Eye,
                        testId = "calendar-menu-only",
                    ),
                )
                if (writer) {
                    add(
                        MenuItem(t("calendar.edit-calendar", "Edit calendar"), {
                            setDialog(ListDialog("edit", c))
                        }, IconName.Pencil, testId = "calendar-menu-edit"),
                    )
                }
                if (canShare) {
                    add(
                        MenuItem(t("calendar.share", "Share"), {
                            setDialog(ListDialog("share", c))
                        }, IconName.Share, testId = "calendar-menu-share"),
                    )
                }
                add(MenuSeparator)
                if (writer) {
                    add(
                        MenuItem(t("calendar.import", "Import .ics"), {
                            setDialog(ListDialog("import", c))
                        }, IconName.Upload, testId = "calendar-menu-import"),
                    )
                }
                add(MenuItem(t("calendar.export", "Export .ics"), { export(c) }, IconName.Download, testId = "calendar-menu-export"))
                if (owner && Auth.feature("calendar_feeds")) {
                    add(
                        MenuItem(
                            t("calendar.feed", "Subscription link"),
                            { setDialog(ListDialog("feed", c)) },
                            IconName.Link,
                            testId = "calendar-menu-feed",
                        ),
                    )
                }
                if (owner && !c.isDefault) {
                    add(MenuSeparator)
                    add(
                        MenuItem(t("calendar.delete-calendar", "Delete calendar"), {
                            setDialog(ListDialog("delete", c))
                        }, IconName.Trash, danger = true, testId = "calendar-menu-delete"),
                    )
                }
            }
        }

        fun ChildrenBuilder.rows(list: List<Calendar>) {
            ul {
                className = cx("calendar-cals")
                for (c in list) {
                    val shown = c.id !in st.hidden
                    li {
                        key = Key(c.id)
                        className = cx("calendar-cal")
                        asDynamic()["data-testid"] = "calendar-cal"
                        asDynamic()["data-calendar"] = c.id
                        asDynamic().style = styleOf("--cal-color" to CalendarLogic.cssColor(c.color))
                        label {
                            className = cx("calendar-cal-label")
                            input {
                                type = "checkbox".unsafeCast<InputType>()
                                className = cx("calendar-cal-check")
                                checked = shown
                                asDynamic()["data-testid"] = "calendar-cal-toggle"
                                onChange = { CalendarStore.toggle(c.id) }
                            }
                            span {
                                className = cx("calendar-cal-text")
                                span {
                                    className = cx("calendar-cal-name", "truncate")
                                    +c.name
                                }
                                val sub =
                                    when {
                                        !CalendarLogic.isOwner(c) -> {
                                            "${c.owner.name} · " +
                                                if (CalendarLogic.canWrite(
                                                        c.myAccess,
                                                    )
                                                ) {
                                                    t("calendar.can-edit", "can edit")
                                                } else {
                                                    t("calendar.can-view", "view only")
                                                }
                                        }

                                        else -> {
                                            CalendarLogic.sharingLabel(c)?.let {
                                                if (it ==
                                                    "Everyone"
                                                ) {
                                                    t("calendar.shared-everyone", "Shared with everyone")
                                                } else {
                                                    t("calendar.shared", "Shared")
                                                }
                                            }
                                        }
                                    }
                                if (sub != null) {
                                    span {
                                        className = cx("calendar-cal-sub", "truncate")
                                        +sub
                                    }
                                }
                            }
                        }
                        MenuButton {
                            items = menu(c)
                            label = t("calendar.cal-actions", "Actions for {name}", "name" to c.name)
                            icon = IconName.More
                            size = ButtonSize.Sm
                            placement = Placement.BottomEnd
                            testId = "calendar-cal-menu"
                        }
                    }
                }
            }
        }

        div {
            className = cx("calendar-list")
            section {
                className = cx("calendar-list-section")
                div {
                    className = cx("calendar-list-head")
                    h2 {
                        className = cx("ui-section-label")
                        +t("calendar.mine", "My calendars")
                    }
                    IconButton {
                        icon = IconName.Plus
                        label = t("calendar.new-calendar", "New calendar")
                        size = ButtonSize.Sm
                        testId = "calendar-new-calendar"
                        onClick = { setDialog(ListDialog("new", null)) }
                    }
                }
                rows(mine)
            }
            if (shared.isNotEmpty()) {
                section {
                    className = cx("calendar-list-section")
                    h2 {
                        className = cx("ui-section-label")
                        +t("calendar.shared-with-me", "Shared with me")
                    }
                    rows(shared)
                }
            }
            if (st.calendarsTruncated) {
                span {
                    className = cx("calendar-cal-sub")
                    +t("calendar.list-truncated", "Only the first 1000 calendars are listed.")
                }
            }
        }

        val d = dialog
        when (d?.kind) {
            "new", "edit" -> {
                CalendarFormDialog {
                    calendar = d.calendar
                    onClose = { setDialog(null) }
                }
            }

            "share" -> {
                CalendarShareDialog {
                    calendar = d.calendar!!
                    onClose = { setDialog(null) }
                }
            }

            "import" -> {
                CalendarImportDialog {
                    calendar = d.calendar!!
                    onClose = { setDialog(null) }
                }
            }

            "feed" -> {
                CalendarFeedDialog {
                    calendar = d.calendar!!
                    onClose = { setDialog(null) }
                }
            }

            "delete" -> {
                val c = d.calendar!!
                ConfirmDialog {
                    open = true
                    title = t("calendar.delete-calendar-title", "Delete \"{name}\"?", "name" to c.name)
                    message =
                        t(
                            "calendar.delete-calendar-body",
                            "The calendar and all its events are deleted for everyone it is shared with, and its subscription link stops working.",
                        )
                    confirmLabel = t("calendar.delete-calendar", "Delete calendar")
                    danger = true
                    this.busy = busy
                    onCancel = { setDialog(null) }
                    onConfirm = {
                        setBusy(true)
                        AppScope.launch {
                            try {
                                Server.calendar.deleteCalendar(c.id)
                                CalendarStore.remove(c.id)
                                CalendarStore.refresh()
                                Toasts.show(t("calendar.calendar-deleted", "Calendar deleted"), ToastKind.Ok)
                                setDialog(null)
                                props.onDone()
                            } catch (e: ApiProblem) {
                                toastError(e)
                                if (e.isNotFound) CalendarStore.reloadCalendars()
                            } finally {
                                setBusy(false)
                            }
                        }
                    }
                }
            }
        }
    }
