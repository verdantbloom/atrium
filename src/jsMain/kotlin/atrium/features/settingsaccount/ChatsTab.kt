package atrium.features.settingsaccount

import atrium.app.Seams
import atrium.app.SettingsHash
import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.seams.ChatListSignal
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.InputType

/** Settings › Chats: export, import, archive all, delete all. */
val ChatsTab =
    FC<Props>("ChatsTab") {
        val user = useStore(Session).user ?: return@FC
        val canExport = user.can("chat", "export")
        val canImport = user.can("chat", "import")
        val canDelete = user.can("chat", "delete")
        val (exporting, setExporting) = useState(false)
        val (importing, setImporting) = useState(false)
        val (importError, setImportError) = useState<String?>(null)
        val (confirm, setConfirm) = useState<String?>(null)
        val (busy, setBusy) = useState(false)
        val fileInput = useRef<HTMLInputElement>(null)

        fun export() {
            setExporting(true)
            AppScope.launch {
                try {
                    val records = ChatTransfer.parseNdjson(AccountApi.exportChats())
                    if (records.isEmpty()) {
                        toast(t("settings-account.chats.export-empty", "You have no chats to export yet."), ToastKind.Info)
                    } else {
                        downloadText(ChatTransfer.exportFileName(), ChatTransfer.exportFile(records))
                        toast(
                            t("settings-account.chats.exported", "Exported {n}", "n" to plural(records.size, "chat", "chats")),
                            ToastKind.Ok,
                        )
                    }
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                }
                setExporting(false)
            }
        }

        fun import(file: dynamic) {
            if (file == null) return
            setImportError(null)
            setImporting(true)
            AppScope.launch {
                try {
                    val forms = ChatTransfer.importForms(readText(file))
                    val created = AccountApi.importChats(forms)
                    ChatListSignal.bump()
                    toast(t("settings-account.chats.imported", "Imported {n}", "n" to plural(created.size, "chat", "chats")), ToastKind.Ok)
                } catch (e: ImportProblem) {
                    setImportError(e.message)
                } catch (e: ApiError) {
                    setImportError(
                        t(
                            "settings-account.chats.import-failed",
                            "The server couldn't import this file: {error}",
                            "error" to e.detail,
                        ),
                    )
                } catch (_: Throwable) {
                    setImportError(t("settings-account.chats.import-unreadable", "This file can't be read."))
                }
                setImporting(false)
            }
        }

        /** Leave a chat page whose chat may be gone, keeping the settings dialog open. */
        fun leaveChat() {
            if (Nav.value.path.startsWith("/c/")) Nav.go("/" + SettingsHash.of("chats"), replace = true)
            Seams.chatStore.open(null)
        }

        fun runBulk(kind: String) {
            setBusy(true)
            AppScope.launch {
                try {
                    if (kind == "archive") {
                        AccountApi.archiveAll()
                        toast(t("settings-account.chats.archived", "All chats archived"), ToastKind.Ok)
                    } else {
                        AccountApi.deleteAll()
                        leaveChat()
                        toast(t("settings-account.chats.deleted", "All chats deleted"), ToastKind.Ok)
                    }
                    ChatListSignal.bump()
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                }
                setBusy(false)
                setConfirm(null)
            }
        }

        div {
            className = cx("settings-account-stack")
            Section {
                title = t("settings-account.chats.backup", "Back up and restore")
                description =
                    t("settings-account.chats.backup-desc", "Download every chat as a JSON file, or bring chats in from such a file.")
                testId = "settings-chats-backup"
                SettingRow {
                    label = t("settings-account.chats.export", "Export chats")
                    description =
                        if (canExport) {
                            t("settings-account.chats.export-desc", "All your chats, archived ones too.")
                        } else {
                            t("settings-account.chats.export-denied", "Your administrator has turned off chat export for your account.")
                        }
                    Button {
                        icon = IconName.Download
                        loading = exporting
                        disabled = !canExport
                        testId = "settings-chats-export"
                        onClick = { export() }
                        +t("settings-account.chats.export-btn", "Export")
                    }
                }
                SettingRow {
                    label = t("settings-account.chats.import", "Import chats")
                    description =
                        if (canImport) {
                            t(
                                "settings-account.chats.import-desc",
                                "A file exported from Atrium. Imported chats are added to the ones you have.",
                            )
                        } else {
                            t("settings-account.chats.import-denied", "Your administrator has turned off chat import for your account.")
                        }
                    input {
                        ref = fileInput
                        type = "file".unsafeCast<InputType>()
                        accept = ".json,.ndjson,.jsonl,application/json"
                        className = cx("sr-only")
                        tabIndex = -1
                        ariaHidden = true
                        asDynamic()["data-testid"] = "settings-chats-import-file"
                        onChange = { e ->
                            val f =
                                e.target
                                    .asDynamic()
                                    .files
                                    ?.item(0)
                            e.target.value = ""
                            import(f)
                        }
                    }
                    Button {
                        icon = IconName.Upload
                        loading = importing
                        disabled = !canImport
                        testId = "settings-chats-import"
                        onClick = { fileInput.current?.click() }
                        +t("settings-account.chats.import-btn", "Import")
                    }
                }
                importError?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
            }
            Section {
                title = t("settings-account.chats.cleanup", "Clean up")
                description =
                    t(
                        "settings-account.chats.cleanup-desc",
                        "Archived chats leave the sidebar but stay searchable. Deleting can't be undone.",
                    )
                testId = "settings-chats-cleanup"
                danger = true
                SettingRow {
                    label = t("settings-account.chats.archive-all", "Archive all chats")
                    description = t("settings-account.chats.archive-all-desc", "Move every chat out of the sidebar.")
                    Button {
                        icon = IconName.Archive
                        disabled = busy
                        testId = "settings-chats-archive-all"
                        onClick = { setConfirm("archive") }
                        +t("settings-account.chats.archive-btn", "Archive all")
                    }
                }
                SettingRow {
                    label = t("settings-account.chats.delete-all", "Delete all chats")
                    description =
                        if (canDelete) {
                            t("settings-account.chats.delete-all-desc", "Remove every chat for good, archived ones too.")
                        } else {
                            t("settings-account.chats.delete-denied", "Your administrator has turned off deleting chats for your account.")
                        }
                    Button {
                        variant = ButtonVariant.Danger
                        icon = IconName.Trash
                        disabled = busy || !canDelete
                        testId = "settings-chats-delete-all"
                        onClick = { setConfirm("delete") }
                        +t("settings-account.chats.delete-btn", "Delete all")
                    }
                }
            }
        }
        ConfirmDialog {
            open = confirm == "archive"
            title = t("settings-account.chats.archive-title", "Archive all chats?")
            message = t("settings-account.chats.archive-body", "Every chat moves to the archive. You can still find and restore them.")
            confirmLabel = t("settings-account.chats.archive-btn", "Archive all")
            this.busy = busy
            onConfirm = { runBulk("archive") }
            onCancel = { setConfirm(null) }
        }
        ConfirmDialog {
            open = confirm == "delete"
            title = t("settings-account.chats.delete-title", "Delete all chats?")
            message =
                t(
                    "settings-account.chats.delete-body",
                    "Every chat, including archived ones, is deleted for good. Export them first if you may need them.",
                )
            confirmLabel = t("settings-account.chats.delete-btn", "Delete all")
            danger = true
            this.busy = busy
            onConfirm = { runBulk("delete") }
            onCancel = { setConfirm(null) }
        }
    }
