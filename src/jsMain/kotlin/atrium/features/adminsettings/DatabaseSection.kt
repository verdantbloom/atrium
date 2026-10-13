package atrium.features.adminsettings

import atrium.core.api.ApiError
import atrium.core.api.ApiJson
import atrium.core.config.Config
import atrium.core.i18n.t
import atrium.core.js.browser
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
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.InputType
import web.html.file
import kotlin.js.Date
import kotlin.js.Promise

/** Save a `Blob` as a download named [fileName]. */
fun saveBlob(
    fileName: String,
    blob: dynamic,
) {
    val document = browser.document
    val url = browser.URL.createObjectURL(blob)
    val a = document.createElement("a")
    a.href = url
    a.download = fileName
    a.style.display = "none"
    document.body.appendChild(a)
    a.click()
    a.remove()
    browser.setTimeout({ browser.URL.revokeObjectURL(url) }, 1000)
}

/** Today as `2026-10-12` (local time), for file names. */
fun today(): String {
    val d = Date()

    fun two(n: Int) = n.toString().padStart(2, '0')
    return "${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())}"
}

/** A settings backup read from a file: a JSON object of config keys, or the reason it can't be used. */
fun parseConfigBackup(text: String): Result<JsonObject> {
    val parsed =
        runCatching { ApiJson.parseToJsonElement(text) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("This file isn't JSON."))
    val obj =
        parsed as? JsonObject
            ?: return Result.failure(IllegalArgumentException("This file isn't a settings backup (expected a JSON object)."))
    if (obj.isEmpty()) return Result.failure(IllegalArgumentException("This backup has no settings in it."))
    return Result.success(obj)
}

/** Admin › Settings › Database: settings backup and restore, and a copy of the database file. */
val DatabaseSection =
    FC<Props>("AdminSettingsDatabase") {
        val config = useStore(Config)
        val exportAllowed = config?.features?.enableAdminExport != false
        val (exporting, setExporting) = useState(false)
        val (downloading, setDownloading) = useState(false)
        val (importing, setImporting) = useState(false)
        val (pendingImport, setPendingImport) = useState<JsonObject?>(null)
        val (problem, setProblem) = useState<String?>(null)
        val (dbProblem, setDbProblem) = useState<String?>(null)
        val (fileKey, setFileKey) = useState(0)
        val fileInput = useRef<HTMLInputElement>(null)

        div {
            className = cx("admin-settings-stack")
            Section {
                title = t("admin-settings.db.config", "Settings backup")
                description =
                    t(
                        "admin-settings.db.config-desc",
                        "All server settings as one JSON file (API keys included). Restoring a backup replaces the settings it contains.",
                    )
                testId = "as-db-config"
                div {
                    className = cx("admin-settings-actions", "admin-settings-actions--start")
                    Button {
                        variant = ButtonVariant.Secondary
                        icon = IconName.Download
                        loading = exporting
                        testId = "as-db-export"
                        onClick = {
                            setExporting(true)
                            setProblem(null)
                            AppScope.launch {
                                try {
                                    val cfg = AdminSettingsApi.exportConfig()
                                    val text = ApiJson.encodeToString(JsonObject.serializer(), cfg)
                                    saveBlob("atrium-settings-${today()}.json", js("new Blob([text], { type: 'application/json' })"))
                                    toast("Settings exported", ToastKind.Ok)
                                } catch (e: ApiError) {
                                    setProblem(e.detail)
                                }
                                setExporting(false)
                            }
                        }
                        +t("admin-settings.db.export", "Export settings")
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        icon = IconName.Upload
                        loading = importing
                        testId = "as-db-import"
                        onClick = { fileInput.current?.click() }
                        +t("admin-settings.db.import", "Restore from file")
                    }
                    input {
                        key = react.Key("f$fileKey")
                        ref = fileInput
                        type = InputType.file
                        className = cx("sr-only")
                        tabIndex = -1
                        accept = "application/json,.json"
                        ariaLabel = "Settings backup file"
                        asDynamic()["data-testid"] = "as-db-import-file"
                        onChange = { e ->
                            val file: dynamic =
                                e.target
                                    .asDynamic()
                                    .files
                                    ?.item(0)
                            setFileKey { it + 1 }
                            setProblem(null)
                            if (file != null) {
                                AppScope.launch {
                                    val text = file.text().unsafeCast<Promise<String>>().await()
                                    parseConfigBackup(text).fold(
                                        onSuccess = { setPendingImport(it) },
                                        onFailure = { setProblem(it.message) },
                                    )
                                }
                            }
                        }
                    }
                }
                problem?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
            }
            Section {
                title = t("admin-settings.db.file", "Database")
                description =
                    t(
                        "admin-settings.db.file-desc",
                        "A copy of the whole database: users, chats, file records and settings, including API keys. Keep it somewhere safe.",
                    )
                testId = "as-db-file"
                if (!exportAllowed) {
                    note("Downloads are turned off on this server (ENABLE_ADMIN_EXPORT).")
                } else {
                    div {
                        className = cx("admin-settings-actions", "admin-settings-actions--start")
                        Button {
                            variant = ButtonVariant.Secondary
                            icon = IconName.Download
                            loading = downloading
                            testId = "as-db-download"
                            onClick = {
                                setDownloading(true)
                                setDbProblem(null)
                                AppScope.launch {
                                    try {
                                        saveBlob("atrium-${today()}.db", AdminSettingsApi.downloadDatabase())
                                        toast("Database downloaded", ToastKind.Ok)
                                    } catch (e: ApiError) {
                                        setDbProblem(e.detail)
                                    }
                                    setDownloading(false)
                                }
                            }
                            +t("admin-settings.db.download", "Download database")
                        }
                    }
                }
                dbProblem?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
            }
        }
        ConfirmDialog {
            open = pendingImport != null
            title = t("admin-settings.db.import-title", "Restore these settings?")
            message =
                "The file has ${pendingImport?.size ?: 0} settings. Each one replaces the server's current value; " +
                "settings not in the file stay as they are."
            confirmLabel = "Restore"
            busy = importing
            onCancel = { setPendingImport(null) }
            onConfirm = {
                val cfg = pendingImport
                if (cfg != null) {
                    setImporting(true)
                    AppScope.launch {
                        try {
                            AdminSettingsApi.importConfig(cfg)
                            runCatching { Config.load() }
                            toast("Settings restored", ToastKind.Ok)
                        } catch (e: ApiError) {
                            setProblem(e.detail)
                        }
                        setImporting(false)
                        setPendingImport(null)
                    }
                }
            }
        }
    }
