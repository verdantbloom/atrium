package atrium.features.knowledge

import atrium.app.RouteProps
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.KnowledgeBase
import atrium.core.server.MyAccess
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.useSyncEffect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.MenuButton
import atrium.core.ui.MenuEntry
import atrium.core.ui.MenuItem
import atrium.core.ui.MenuSeparator
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.TabItem
import atrium.core.ui.Tabs
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.id
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.dom.aria.AriaRole
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.InputType
import web.html.file

/** Why a base can't be shown. */
private sealed interface Unavailable {
    /** `404`: not there or not readable (README §9). */
    data object Missing : Unavailable

    /** Deleted while the page was open (`knowledge.deleted`, `unsubscribed: deleted`). */
    data object Deleted : Unavailable

    /** Access taken away while the page was open (`unsubscribed: access_revoked`). */
    data object Revoked : Unavailable

    data class Failed(
        val message: String,
    ) : Unavailable
}

/** `/workspace/knowledge/:id`: a base's details, files and folders (or its external source), and "Try a search". */
val KnowledgeDetailPage =
    FC<RouteProps>("KnowledgeDetailPage") { props ->
        val id = props.params.require("id")
        val folderId = props.location.query("folder")?.takeIf { it.isNotBlank() }
        val tab = props.location.query("tab") ?: "files"
        val (kb, setKb) = useState<KnowledgeBase?>(null)
        val (gone, setGone) = useState<Unavailable?>(null)
        val (attempt, setAttempt) = useState(0)
        val (editing, setEditing) = useState(false)
        val (sharing, setSharing) = useState(false)
        val (deleting, setDeleting) = useState(false)
        val (deleteBusy, setDeleteBusy) = useState(false)
        val (reindexing, setReindexing) = useState(false)
        val (syncFiles, setSyncFiles) = useState<List<LocalFile>?>(null)
        val syncInput = useRef<HTMLInputElement>(null)
        val (pickerKey, setPickerKey) = useState(0)

        // Whether this page showed the base already: a 404 then means access was taken away (a deletion is told
        // apart by `knowledge.deleted`, which arrives first).
        val shownOnce = useRef(false)

        suspend fun load() {
            try {
                setKb(Server.knowledge.getKnowledgeBase(id))
                shownOnce.current = true
                setGone(null)
            } catch (e: ApiProblem) {
                setGone { was ->
                    when {
                        !e.isNotFound -> Unavailable.Failed(KnowledgeLogic.message(e))
                        was == Unavailable.Deleted -> was
                        shownOnce.current == true -> Unavailable.Revoked
                        else -> Unavailable.Missing
                    }
                }
            }
        }

        useEffect(id, attempt) {
            setKb(null)
            setGone(null)
            shownOnce.current = false
            load()
        }

        // Live: details, access and reindex changes; deletion; access taken away; a reconnect refetches. Only once
        // the base has loaded: a base that isn't there (or isn't readable) has no topic to follow.
        val loadedId = kb?.id
        useSyncEffect(loadedId) {
            if (loadedId == null) return@useSyncEffect null
            val topic = "knowledge:$loadedId"
            val offs =
                listOf(
                    Realtime.subscribe(topic) { e ->
                        when (e.event) {
                            RealtimeEvents.KnowledgeDeleted.name -> setGone(Unavailable.Deleted)
                            RealtimeEvents.KnowledgeChanged.name -> AppScope.launch { load() }
                        }
                    },
                    Realtime.onTopicEnded { ended ->
                        if (ended.topic == topic) {
                            setGone(
                                if (ended.reason ==
                                    "deleted"
                                ) {
                                    Unavailable.Deleted
                                } else if (ended.reason ==
                                    "access_revoked"
                                ) {
                                    Unavailable.Revoked
                                } else {
                                    Unavailable.Missing
                                },
                            )
                        }
                    },
                    Realtime.onReconnect { AppScope.launch { load() } },
                )
            ({ offs.forEach { it() } })
        }

        // `webkitdirectory` isn't a React prop: set it on the element.
        useEffect(kb?.id, pickerKey) {
            syncInput.current?.asDynamic()?.webkitdirectory = true
        }

        fun delete(target: KnowledgeBase) {
            setDeleteBusy(true)
            AppScope.launch {
                try {
                    Server.knowledge.deleteKnowledgeBase(target.id)
                    toast(t("knowledge.deleted", "Deleted “{name}”", "name" to target.name), ToastKind.Ok)
                    Nav.go("/workspace/knowledge")
                } catch (e: ApiProblem) {
                    toast(KnowledgeLogic.message(e), ToastKind.Error)
                    setDeleteBusy(false)
                    setDeleting(false)
                }
            }
        }

        fun reindex(target: KnowledgeBase) {
            setReindexing(true)
            AppScope.launch {
                try {
                    Server.knowledge.reindexKnowledgeBase(target.id)
                    toast(
                        t(
                            "knowledge.reindex-started",
                            "Reindexing “{name}”. Files show their progress as they are read again.",
                            "name" to target.name,
                        ),
                        ToastKind.Ok,
                    )
                } catch (e: ApiProblem) {
                    toast(KnowledgeLogic.message(e), if (e.code == "knowledge.reindex_running") ToastKind.Info else ToastKind.Error)
                }
                setReindexing(false)
            }
        }

        fun setTab(next: String) {
            val q = listOfNotNull(folderId?.let { "folder=$it" }, next.takeIf { it != "files" }?.let { "tab=$it" })
            Nav.go("/workspace/knowledge/$id" + (if (q.isEmpty()) "" else "?" + q.joinToString("&")), replace = true)
        }

        div {
            className = cx("ui-page", "knowledge-page")
            asDynamic()["data-testid"] = "knowledge-detail-page"
            Link {
                to = "/workspace/knowledge"
                className = cx("knowledge-back")
                testId = "knowledge-back"
                Icon { name = IconName.ArrowLeft }
                +t("knowledge.back", "All knowledge")
            }
            val shown = kb
            when {
                gone != null && gone !is Unavailable.Failed -> {
                    EmptyState {
                        icon = if (gone == Unavailable.Revoked) IconName.Lock else IconName.Book
                        heading = 1
                        title =
                            when (gone) {
                                Unavailable.Deleted -> t("knowledge.was-deleted", "This knowledge base was deleted")
                                Unavailable.Revoked -> t("knowledge.revoked", "You no longer have access to this knowledge base")
                                else -> t("knowledge.missing", "Knowledge base not found")
                            }
                        body =
                            when (gone) {
                                Unavailable.Deleted -> {
                                    t("knowledge.was-deleted-body", "Its owner deleted it while you had it open.")
                                }

                                Unavailable.Revoked -> {
                                    t(
                                        "knowledge.revoked-body",
                                        "Its owner changed who can read it. Ask them to share it with you again.",
                                    )
                                }

                                else -> {
                                    t("knowledge.missing-body", "It doesn't exist, or it isn't shared with you.")
                                }
                            }
                        Button {
                            variant = ButtonVariant.Secondary
                            icon = IconName.ArrowLeft
                            testId = "knowledge-gone-back"
                            onClick = { Nav.go("/workspace/knowledge") }
                            +t("knowledge.back", "All knowledge")
                        }
                    }
                }

                gone is Unavailable.Failed && shown == null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +t("knowledge.load-failed", "Couldn't load this knowledge base: {error}", "error" to gone.message)
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Refresh
                        onClick = { setAttempt(attempt + 1) }
                        +t("knowledge.retry", "Try again")
                    }
                }

                shown == null -> {
                    Skeleton {
                        lines = 2
                        height = 18
                    }
                    div {
                        className = cx("knowledge-gap")
                        Skeleton { lines = 6 }
                    }
                }

                else -> {
                    val writable = KnowledgeLogic.canWrite(shown)
                    val owner = KnowledgeLogic.isOwner(shown)
                    val external = KnowledgeLogic.isExternal(shown)
                    div {
                        className = cx("knowledge-detail-head")
                        div {
                            className = cx("knowledge-detail-title")
                            h1 {
                                className = cx("ui-page-title")
                                asDynamic()["data-testid"] = "knowledge-name"
                                +shown.name.ifBlank { t("knowledge.untitled", "Untitled") }
                            }
                            div {
                                className = cx("knowledge-detail-actions")
                                Button {
                                    variant = ButtonVariant.Primary
                                    size = ButtonSize.Sm
                                    icon = IconName.Prompt
                                    testId = "knowledge-chat"
                                    onClick = { KnowledgeHandoff.chatWith(shown) }
                                    +t("knowledge.chat", "Chat with it")
                                }
                                if (owner) {
                                    Button {
                                        variant = ButtonVariant.Secondary
                                        size = ButtonSize.Sm
                                        icon = IconName.Users
                                        testId = "knowledge-access"
                                        onClick = { setSharing(true) }
                                        +t("knowledge.access", "Access")
                                    }
                                }
                                if (writable) {
                                    MenuButton {
                                        label = t("knowledge.more-actions", "More actions")
                                        testId = "knowledge-menu"
                                        items =
                                            buildList<MenuEntry> {
                                                add(
                                                    MenuItem(
                                                        t("knowledge.edit", "Edit details"),
                                                        { setEditing(true) },
                                                        IconName.Pencil,
                                                        testId = "knowledge-edit",
                                                    ),
                                                )
                                                if (!external) {
                                                    add(
                                                        MenuItem(
                                                            t("knowledge.sync", "Sync with a folder…"),
                                                            { syncInput.current?.asDynamic()?.click() },
                                                            IconName.Refresh,
                                                            testId = "knowledge-sync",
                                                        ),
                                                    )
                                                    add(
                                                        MenuItem(
                                                            t("knowledge.reindex", "Reindex"),
                                                            { reindex(shown) },
                                                            IconName.Spark,
                                                            disabled = reindexing,
                                                            testId = "knowledge-reindex",
                                                        ),
                                                    )
                                                }
                                                if (owner) {
                                                    add(MenuSeparator)
                                                    add(
                                                        MenuItem(
                                                            t("knowledge.delete", "Delete"),
                                                            { setDeleting(true) },
                                                            IconName.Trash,
                                                            danger = true,
                                                            testId = "knowledge-delete",
                                                        ),
                                                    )
                                                }
                                            }
                                    }
                                }
                            }
                        }
                        p {
                            className = cx("knowledge-detail-desc")
                            asDynamic()["data-testid"] = "knowledge-description"
                            +shown.description.ifBlank { t("knowledge.no-description", "No description") }
                        }
                        div {
                            className = cx("knowledge-card-tags")
                            if (external) {
                                Tag {
                                    icon = IconName.Plug
                                    +t("knowledge.external", "External")
                                }
                            }
                            AudienceTag { audience = shown.audience }
                            if (shown.myAccess == MyAccess.Read) {
                                Tag {
                                    tone = TagTone.Muted
                                    icon = IconName.Eye
                                    +t("knowledge.read-only", "Read only")
                                }
                            }
                            span {
                                className = cx("knowledge-detail-meta")
                                asDynamic()["data-testid"] = "knowledge-meta"
                                +listOfNotNull(
                                    shown.fileCount?.let { KnowledgeLogic.files(it) },
                                    shown.sizeBytes?.takeIf { it > 0 }?.let { Format.bytes(it.toLong()) },
                                    t("knowledge.by", "by {name}", "name" to shown.owner.name),
                                    t("knowledge.updated", "updated {age}", "age" to Format.age(Format.epochSeconds(shown.updatedAt))),
                                ).joinToString(" · ")
                            }
                        }
                    }
                    if (gone is Unavailable.Failed) {
                        Notice {
                            kind = NoticeKind.Warn
                            +gone.message
                        }
                    }
                    if (shown.myAccess == MyAccess.Read) {
                        Notice {
                            kind = NoticeKind.Plain
                            span {
                                asDynamic()["data-testid"] = "knowledge-read-only"
                                +t(
                                    "knowledge.read-only-body",
                                    "You can read this knowledge base and use it in chats. Only people with edit access can change it.",
                                )
                            }
                        }
                    }
                    if (shown.needsReindex) {
                        Notice {
                            kind = NoticeKind.Warn
                            span {
                                asDynamic()["data-testid"] = "knowledge-needs-reindex"
                                +(
                                    if (external) {
                                        t(
                                            "knowledge.needs-reindex-external",
                                            "The embedding model changed and this collection's vectors no longer match. Recreate it after re-embedding the collection.",
                                        )
                                    } else {
                                        t(
                                            "knowledge.needs-reindex",
                                            "The embedding model changed. Reindex this knowledge base before it can be searched.",
                                        )
                                    }
                                )
                            }
                            if (writable && !external) {
                                Button {
                                    variant = ButtonVariant.Secondary
                                    size = ButtonSize.Sm
                                    loading = reindexing
                                    testId = "knowledge-reindex-now"
                                    onClick = { reindex(shown) }
                                    +t("knowledge.reindex", "Reindex")
                                }
                            }
                        }
                    }
                    Tabs {
                        items =
                            listOf(
                                TabItem("files", if (external) t("knowledge.tab-source", "Source") else t("knowledge.tab-files", "Files")),
                                TabItem("search", t("knowledge.tab-search", "Try a search")),
                            )
                        selected = if (tab == "search") "search" else "files"
                        onSelect = { setTab(it) }
                        ariaLabel = t("knowledge.sections", "Knowledge base sections")
                        idPrefix = "knowledge"
                        extraClass = "knowledge-tabs"
                    }
                    div {
                        val which = if (tab == "search") "search" else "files"
                        this.id = id("knowledge-panel-$which")
                        role = AriaRole.tabpanel
                        asDynamic()["aria-labelledby"] = "knowledge-tab-$which"
                        className = cx("knowledge-panel")
                        when {
                            which == "search" -> {
                                QueryPanel { this.kb = shown }
                            }

                            external -> {
                                ExternalPanel { this.kb = shown }
                            }

                            else -> {
                                FilesPanel {
                                    this.kb = shown
                                    this.writable = writable
                                    this.folderId = folderId
                                }
                            }
                        }
                    }
                    input {
                        key = react.Key("sync-$pickerKey")
                        ref = syncInput
                        type = InputType.file
                        className = cx("sr-only")
                        tabIndex = -1
                        ariaHidden = true
                        asDynamic()["data-testid"] = "knowledge-sync-input"
                        multiple = true
                        onChange = { e ->
                            val picked = FilePicking.fromInput(e.target)
                            setPickerKey { it + 1 }
                            if (picked.isNotEmpty()) setSyncFiles(picked)
                        }
                    }
                    KnowledgeFormDialog {
                        open = editing
                        this.editing = shown
                        onClose = { setEditing(false) }
                        onSaved = { saved ->
                            setEditing(false)
                            setKb(saved)
                            toast(t("knowledge.saved", "Saved"), ToastKind.Ok)
                        }
                        onStale = {
                            setEditing(false)
                            AppScope.launch { load() }
                        }
                    }
                    if (owner) {
                        AccessDialog {
                            open = sharing
                            this.kb = shown
                            onClose = { setSharing(false) }
                            onSaved = { saved ->
                                setSharing(false)
                                setKb(saved)
                                toast(t("knowledge.access-saved", "Access updated"), ToastKind.Ok)
                            }
                            onStale = {
                                setSharing(false)
                                AppScope.launch { load() }
                            }
                        }
                    }
                    ConfirmDialog {
                        open = deleting
                        title = t("knowledge.delete-title", "Delete “{name}”?", "name" to shown.name)
                        message = t("knowledge.delete-body", "Files are removed from it, and models that used it lose access.")
                        confirmLabel = t("knowledge.delete", "Delete")
                        danger = true
                        busy = deleteBusy
                        onConfirm = { delete(shown) }
                        onCancel = { setDeleting(false) }
                    }
                    SyncDialog {
                        this.kb = shown
                        files = syncFiles
                        onClose = { setSyncFiles(null) }
                    }
                }
            }
        }
    }
