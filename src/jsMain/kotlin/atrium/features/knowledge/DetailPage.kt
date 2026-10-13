package atrium.features.knowledge

import atrium.app.RouteProps
import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.state.AppScope
import atrium.core.state.useStoreSelect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.MenuButton
import atrium.core.ui.MenuItem
import atrium.core.ui.MenuSeparator
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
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
private sealed interface LoadFailure {
    data object Denied : LoadFailure

    data object Missing : LoadFailure

    data class Other(
        val message: String,
    ) : LoadFailure
}

/** `/workspace/knowledge/:id`: a base's details, access and files (or its external source). */
val KnowledgeDetailPage =
    FC<RouteProps>("KnowledgeDetailPage") { props ->
        val id = props.params.require("id")
        val user = useStoreSelect(Session) { it.user }
        val dirId = props.location.query("dir")?.takeIf { it.isNotBlank() }
        val (kb, setKb) = useState<KnowledgeBase?>(null)
        val (failure, setFailure) = useState<LoadFailure?>(null)
        val (attempt, setAttempt) = useState(0)
        val (editing, setEditing) = useState(false)
        val (sharing, setSharing) = useState(false)
        val (deleting, setDeleting) = useState(false)
        val (deleteBusy, setDeleteBusy) = useState(false)
        val (syncFiles, setSyncFiles) = useState<List<LocalFile>?>(null)
        val syncInput = useRef<HTMLInputElement>(null)
        val (pickerKey, setPickerKey) = useState(0)

        useEffect(id, attempt) {
            setKb(null)
            setFailure(null)
            try {
                setKb(KnowledgeApi.get(id))
            } catch (e: ApiError) {
                setFailure(
                    when {
                        KnowledgeLogic.isDenied(e) -> LoadFailure.Denied
                        e.isNotFound -> LoadFailure.Missing
                        else -> LoadFailure.Other(KnowledgeLogic.message(e))
                    },
                )
            }
        }

        // `webkitdirectory` isn't a React prop: set it on the element.
        useEffect(kb?.id, pickerKey) {
            syncInput.current?.asDynamic()?.webkitdirectory = true
        }

        fun delete(target: KnowledgeBase) {
            setDeleteBusy(true)
            AppScope.launch {
                try {
                    KnowledgeApi.delete(target.id)
                    toast(t("knowledge.deleted", "Deleted “{name}”", "name" to target.name), ToastKind.Ok)
                    Nav.go("/workspace/knowledge")
                } catch (e: ApiError) {
                    toast(KnowledgeLogic.message(e), ToastKind.Error)
                    setDeleteBusy(false)
                    setDeleting(false)
                }
            }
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
            when {
                failure == LoadFailure.Denied -> {
                    EmptyState {
                        icon = IconName.Lock
                        title = t("knowledge.denied", "You don't have access to this knowledge base")
                        body = t("knowledge.denied-body", "Ask its owner to share it with you.")
                    }
                }

                failure == LoadFailure.Missing -> {
                    EmptyState {
                        icon = IconName.Book
                        title = t("knowledge.missing", "This knowledge base doesn't exist")
                        body = t("knowledge.missing-body", "It may have been deleted, or the link is wrong.")
                    }
                }

                failure is LoadFailure.Other -> {
                    Notice {
                        kind = NoticeKind.Error
                        +t("knowledge.load-failed", "Couldn't load this knowledge base: {error}", "error" to failure.message)
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Refresh
                        onClick = { setAttempt(attempt + 1) }
                        +t("knowledge.retry", "Try again")
                    }
                }

                kb == null -> {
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
                    val writable = kb.writeAccess == true
                    div {
                        className = cx("knowledge-detail-head")
                        div {
                            className = cx("knowledge-detail-title")
                            h1 {
                                className = cx("ui-page-title")
                                asDynamic()["data-testid"] = "knowledge-name"
                                +kb.name.ifBlank { t("knowledge.untitled", "Untitled") }
                            }
                            div {
                                className = cx("knowledge-detail-actions")
                                Button {
                                    variant = ButtonVariant.Primary
                                    size = ButtonSize.Sm
                                    icon = IconName.Prompt
                                    testId = "knowledge-chat"
                                    onClick = { KnowledgeHandoff.chatWith(kb) }
                                    +t("knowledge.chat", "Chat with it")
                                }
                                if (writable) {
                                    Button {
                                        variant = ButtonVariant.Secondary
                                        size = ButtonSize.Sm
                                        icon = IconName.Users
                                        testId = "knowledge-access"
                                        onClick = { setSharing(true) }
                                        +t("knowledge.access", "Access")
                                    }
                                    MenuButton {
                                        label = t("knowledge.more-actions", "More actions")
                                        testId = "knowledge-menu"
                                        items =
                                            listOfNotNull(
                                                MenuItem(
                                                    t("knowledge.edit", "Edit details"),
                                                    { setEditing(true) },
                                                    IconName.Pencil,
                                                    testId = "knowledge-edit",
                                                ),
                                                if (!kb.isExternal) {
                                                    MenuItem(
                                                        t("knowledge.sync", "Sync with a folder…"),
                                                        { syncInput.current?.asDynamic()?.click() },
                                                        IconName.Refresh,
                                                        testId = "knowledge-sync",
                                                    )
                                                } else {
                                                    null
                                                },
                                                MenuSeparator,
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
                        p {
                            className = cx("knowledge-detail-desc")
                            asDynamic()["data-testid"] = "knowledge-description"
                            +kb.description.orEmpty().ifBlank { t("knowledge.no-description", "No description") }
                        }
                        div {
                            className = cx("knowledge-card-tags")
                            if (kb.isExternal) {
                                Tag {
                                    icon = IconName.Plug
                                    +t("knowledge.external", "External")
                                }
                            }
                            AudienceTag { grants = kb.accessGrants }
                            if (!writable) {
                                Tag {
                                    tone = TagTone.Muted
                                    icon = IconName.Eye
                                    +t("knowledge.read-only", "Read only")
                                }
                            }
                            span {
                                className = cx("knowledge-detail-meta")
                                +listOfNotNull(
                                    kb.user
                                        ?.name
                                        ?.takeIf { kb.userId != user?.id }
                                        ?.let { t("knowledge.by", "by {name}", "name" to it) },
                                    t("knowledge.updated", "updated {age}", "age" to Format.age(kb.updatedAt)),
                                ).joinToString(" · ")
                            }
                        }
                    }
                    if (!writable) {
                        Notice {
                            kind = NoticeKind.Plain
                            +t(
                                "knowledge.read-only-body",
                                "You can read this knowledge base and use it in chats. Only people with edit access can change it.",
                            )
                        }
                    }
                    if (kb.isExternal) {
                        ExternalPanel { this.kb = kb }
                    } else {
                        FilesPanel {
                            this.kb = kb
                            this.writable = writable
                            this.dirId = dirId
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
                        this.editing = kb
                        onClose = { setEditing(false) }
                        onSaved = { saved ->
                            setEditing(false)
                            // Update responses report write_access false even for the owner: keep ours.
                            setKb(kb.copy(name = saved.name, description = saved.description, updatedAt = saved.updatedAt))
                            toast(t("knowledge.saved", "Saved"), ToastKind.Ok)
                        }
                    }
                    AccessDialog {
                        open = sharing
                        this.kb = kb
                        onClose = { setSharing(false) }
                        onSaved = { grants ->
                            setSharing(false)
                            setKb(kb.copy(accessGrants = grants))
                            toast(t("knowledge.access-saved", "Access updated"), ToastKind.Ok)
                        }
                    }
                    ConfirmDialog {
                        open = deleting
                        title = t("knowledge.delete-title", "Delete “{name}”?", "name" to kb.name)
                        message =
                            t(
                                "knowledge.delete-body",
                                "Its files are removed from it, and models that used it lose access. This can't be undone.",
                            )
                        confirmLabel = t("knowledge.delete", "Delete")
                        danger = true
                        busy = deleteBusy
                        onConfirm = { delete(kb) }
                        onCancel = { setDeleting(false) }
                    }
                    SyncDialog {
                        this.kb = kb
                        files = syncFiles
                        onClose = { setSyncFiles(null) }
                    }
                }
            }
        }
    }
