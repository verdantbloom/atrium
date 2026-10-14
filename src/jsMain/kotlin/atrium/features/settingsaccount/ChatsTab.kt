package atrium.features.settingsaccount

import atrium.app.Seams
import atrium.app.SettingsHash
import atrium.core.conversation.ConversationSignals
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.js.Downloads
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.ChatStats
import atrium.core.server.Server
import atrium.core.session.Auth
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
import react.useEffect
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.InputType

/**
 * Settings › Chats: export every chat (`GET /chats/export`, JSON Lines), import a file (Atrium's export, the
 * history-map format or a ChatGPT export; the server detects it), archive all, delete all. Rights: `chat.export`,
 * `chat.import`, `chat.delete`.
 */
val ChatsTab =
    FC<Props>("ChatsTab") {
        useStore(Auth)
        val canExport = Auth.can("chat.export")
        val canImport = Auth.can("chat.import")
        val canDelete = Auth.can("chat.delete")
        val signal = useStore(ConversationSignals)
        val (stats, setStats) = useState<ChatStats?>(null)
        val (exporting, setExporting) = useState(false)
        val (importing, setImporting) = useState(false)
        val (importError, setImportError) = useState<String?>(null)
        val (importNote, setImportNote) = useState<String?>(null)
        val (confirm, setConfirm) = useState<String?>(null)
        val (busy, setBusy) = useState(false)
        val fileInput = useRef<HTMLInputElement>(null)

        useEffect(signal) {
            try {
                setStats(Server.chats.getChatStats())
            } catch (_: ApiProblem) {
                // the counts are a nicety
            }
        }

        fun export() {
            setExporting(true)
            AppScope.launch {
                try {
                    val file = Server.chats.exportChats()
                    val name = file.fileName ?: "atrium-chats.jsonl"
                    Downloads.blob(name, file.blob())
                    toast(t("settings-account.chats.exported", "Export downloaded ({name})", "name" to name), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    toast(e.text, ToastKind.Error)
                } finally {
                    setExporting(false)
                }
            }
        }

        fun import(file: dynamic) {
            if (file == null) return
            setImportError(null)
            setImportNote(null)
            setImporting(true)
            AppScope.launch {
                try {
                    val answer = Server.chats.importChats(file, fileName = file.name as? String)
                    val result = answer.ok
                    ConversationSignals.bump()
                    if (result == null) {
                        setImportNote(t("settings-account.chats.import-job", "The import is large and continues in the background."))
                    } else {
                        toast(
                            t("settings-account.chats.imported", "Imported {n}", "n" to plural(result.created.size, "chat", "chats")),
                            ToastKind.Ok,
                        )
                        if (result.failed.isNotEmpty()) {
                            setImportNote(
                                t(
                                    "settings-account.chats.import-some-failed",
                                    "{n} couldn't be imported.",
                                    "n" to plural(result.failed.size, "chat", "chats"),
                                ),
                            )
                        }
                    }
                } catch (e: ApiProblem) {
                    setImportError(
                        t("settings-account.chats.import-failed", "The server couldn't import this file: {error}", "error" to e.text),
                    )
                } finally {
                    setImporting(false)
                }
            }
        }

        /** Leave a chat page whose chat may be gone, keeping the settings dialog open. */
        fun leaveChat() {
            if (Nav.value.path.startsWith("/c/")) Nav.go("/" + SettingsHash.of("chats"), replace = true)
            Seams.conversationStore.open(null)
        }

        fun runBulk(kind: String) {
            setBusy(true)
            AppScope.launch {
                try {
                    if (kind == "archive") {
                        val n = Server.chats.archiveAllChats().count
                        toast(t("settings-account.chats.archived", "Archived {n}", "n" to plural(n, "chat", "chats")), ToastKind.Ok)
                    } else {
                        val answer = Server.chats.deleteAllChats()
                        leaveChat()
                        val n = answer.ok?.count
                        toast(
                            if (n != null) {
                                t("settings-account.chats.deleted", "Deleted {n}", "n" to plural(n, "chat", "chats"))
                            } else {
                                t("settings-account.chats.deleting", "Deleting your chats in the background")
                            },
                            ToastKind.Ok,
                        )
                    }
                    ConversationSignals.bump()
                } catch (e: ApiProblem) {
                    toast(e.text, ToastKind.Error)
                } finally {
                    setBusy(false)
                    setConfirm(null)
                }
            }
        }

        val total = stats?.total
        div {
            className = cx("settings-account-stack")
            Section {
                title = t("settings-account.chats.backup", "Back up and restore")
                description =
                    t(
                        "settings-account.chats.backup-desc",
                        "Download every chat as a file, or bring chats in from Atrium or ChatGPT exports.",
                    )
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
                                "An Atrium or ChatGPT export. Imported chats are added to the ones you have.",
                            )
                        } else {
                            t("settings-account.chats.import-denied", "Your administrator has turned off chat import for your account.")
                        }
                    input {
                        ref = fileInput
                        type = "file".unsafeCast<InputType>()
                        accept = ".json,.ndjson,.jsonl,application/json,application/x-ndjson"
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
                importNote?.let {
                    Notice {
                        kind = NoticeKind.Info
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
                    description =
                        stats?.let {
                            t(
                                "settings-account.chats.archive-all-count",
                                "Move every chat out of the sidebar ({n} not archived).",
                                "n" to (it.total - it.archived),
                            )
                        } ?: t("settings-account.chats.archive-all-desc", "Move every chat out of the sidebar.")
                    Button {
                        icon = IconName.Archive
                        disabled = busy || (stats != null && stats.total - stats.archived == 0)
                        testId = "settings-chats-archive-all"
                        onClick = { setConfirm("archive") }
                        +t("settings-account.chats.archive-btn", "Archive all")
                    }
                }
                SettingRow {
                    label = t("settings-account.chats.delete-all", "Delete all chats")
                    description =
                        if (canDelete) {
                            total?.let {
                                t(
                                    "settings-account.chats.delete-all-count",
                                    "Remove all {n} for good, archived ones too.",
                                    "n" to plural(it, "chat", "chats"),
                                )
                            } ?: t("settings-account.chats.delete-all-desc", "Remove every chat for good, archived ones too.")
                        } else {
                            t("settings-account.chats.delete-denied", "Your administrator has turned off deleting chats for your account.")
                        }
                    Button {
                        variant = ButtonVariant.Danger
                        icon = IconName.Trash
                        disabled = busy || !canDelete || total == 0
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
