package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.js.Downloads
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.server.ServerJson
import atrium.core.server.SettingsExportRequest
import atrium.core.server.SettingsImportRequest
import atrium.core.server.SettingsImportResult
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.InputType
import web.html.file
import kotlin.js.Date
import kotlin.js.Promise

/** Today as `2026-10-12` (local time), for file names. */
fun today(): String {
    val d = Date()

    fun two(n: Int) = n.toString().padStart(2, '0')
    return "${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())}"
}

/** A settings file read from disk (`atrium.settings.v1`), or the reason it can't be used. */
fun parseSettingsFile(text: String): Result<JsonObject> {
    val parsed =
        runCatching { ServerJson.parseToJsonElement(text) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("This file isn't JSON."))
    val obj = parsed as? JsonObject ?: return Result.failure(IllegalArgumentException("This file isn't a settings backup."))
    if (obj["format"].str != "atrium.settings.v1") {
        return Result.failure(IllegalArgumentException("This isn't an Atrium settings backup (format atrium.settings.v1)."))
    }
    return Result.success(obj)
}

/** True for a file whose sections are encrypted with a passphrase (rule E2). */
fun isEncrypted(file: JsonObject): Boolean = (file["encrypted"] as? JsonPrimitive)?.booleanOrNull == true

/** The passphrase of rule E2: empty (none) or 12–1024 characters. */
fun checkPassphrase(p: String): String? = if (p.isEmpty() || p.length in 12..1024) null else "Use at least 12 characters."

/** What an import problem says (rule E5 codes on `passphrase` and `document.*`). */
fun importProblemText(e: ApiProblem): String {
    val f = e.errors.firstOrNull() ?: return e.text
    return when (f.code) {
        "wrong_passphrase" -> "The passphrase doesn't open this file."
        "secret_required" -> "${f.field}: the file moves a stored key to a new address; enter the key again on the server first."
        else -> "${f.field.removePrefix("document.sections.")}: ${f.message}"
    }
}

/**
 * Admin › Settings › Backup: every setting as one file (secrets included unless left out; optionally encrypted with
 * a passphrase), restoring a file after a dry run shows what would change, and a copy of the SQLite database.
 */
val DatabaseSection =
    FC<Props>("AdminSettingsDatabase") {
        val auth = useStore(Auth)
        val dbExport = auth.instance?.features?.get("database_export") == true
        val (includeSecrets, setIncludeSecrets) = useState(true)
        val (passphrase, setPassphrase) = useState("")
        val (exporting, setExporting) = useState(false)
        val (exportProblem, setExportProblem) = useState<String?>(null)
        val (file, setFile) = useState<JsonObject?>(null)
        val (fileName, setFileName) = useState("")
        val (importPass, setImportPass) = useState("")
        val (preview, setPreview) = useState<SettingsImportResult?>(null)
        val (importing, setImporting) = useState(false)
        val (importProblem, setImportProblem) = useState<String?>(null)
        val (downloading, setDownloading) = useState(false)
        val (dbProblem, setDbProblem) = useState<String?>(null)
        val (fileKey, setFileKey) = useState(0)
        val fileInput = useRef<HTMLInputElement>(null)

        fun export() {
            checkPassphrase(passphrase)?.let {
                setExportProblem(it)
                return
            }
            setExporting(true)
            setExportProblem(null)
            AppScope.launch {
                try {
                    val doc =
                        Server.adminSettings.exportSettings(
                            SettingsExportRequest(passphrase = passphrase.ifEmpty { null }, includeSecrets = includeSecrets),
                        )
                    val text = ServerJson.encodeToString(JsonObject.serializer(), doc)
                    Downloads.text("atrium-settings-${today()}.json", text, "application/json")
                    toast(t("admin-settings.backup.exported", "Settings exported"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    setExportProblem(e.fieldError("passphrase")?.message ?: e.text)
                }
                setExporting(false)
            }
        }

        fun runImport(dryRun: Boolean) {
            val doc = file ?: return
            setImporting(true)
            setImportProblem(null)
            AppScope.launch {
                try {
                    val r =
                        Server.adminSettings.importSettings(
                            SettingsImportRequest(document = doc, passphrase = importPass.ifEmpty { null }, dryRun = dryRun),
                        )
                    if (dryRun) {
                        setPreview(r)
                    } else {
                        val n = r.sections.count { it.status == "changed" }
                        toast(t("admin-settings.backup.imported", "Settings restored: {n} sections changed", "n" to n), ToastKind.Ok)
                        setFile(null)
                        setPreview(null)
                        setImportPass("")
                    }
                } catch (e: ApiProblem) {
                    setImportProblem(importProblemText(e))
                    setPreview(null)
                }
                setImporting(false)
            }
        }

        div {
            className = cx("admin-settings-stack")
            Section {
                title = t("admin-settings.backup.export", "Back up settings")
                description =
                    t(
                        "admin-settings.backup.export-desc",
                        "Every saved setting in one file, to restore here or on another Atrium. Banners, webhooks and connections aren't included.",
                    )
                testId = "as-backup-export"
                SettingRow {
                    label = t("admin-settings.backup.secrets", "Include API keys and passwords")
                    description =
                        t("admin-settings.backup.secrets-desc", "Off writes them as ******** and a restore keeps the server's own.")
                    Toggle {
                        label = t("admin-settings.backup.secrets", "Include API keys and passwords")
                        hideLabel = true
                        checked = includeSecrets
                        onChange = { setIncludeSecrets(it) }
                    }
                }
                TextField {
                    label = t("admin-settings.backup.passphrase", "Passphrase")
                    value = passphrase
                    type = "password"
                    inputId = "as-backup-passphrase"
                    autoComplete = "new-password"
                    hint =
                        t(
                            "admin-settings.backup.passphrase-hint",
                            "Optional. At least 12 characters; the file is encrypted with it. Keep it safe: it can't be recovered.",
                        )
                    onChange = { setPassphrase(it) }
                }
                exportProblem?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
                div {
                    className = cx("admin-settings-actions", "admin-settings-actions--start")
                    Button {
                        variant = ButtonVariant.Secondary
                        icon = atrium.core.ui.IconName.Download
                        loading = exporting
                        testId = "as-backup-export-run"
                        onClick = { export() }
                        +t("admin-settings.backup.export-run", "Download settings")
                    }
                }
            }
            Section {
                title = t("admin-settings.backup.import", "Restore settings")
                description =
                    t(
                        "admin-settings.backup.import-desc",
                        "Applies the sections in a backup file over the current settings. Check first: nothing changes until you restore.",
                    )
                testId = "as-backup-import"
                div {
                    className = cx("admin-settings-actions", "admin-settings-actions--start")
                    Button {
                        variant = ButtonVariant.Secondary
                        icon = atrium.core.ui.IconName.Upload
                        testId = "as-backup-choose"
                        onClick = { fileInput.current?.click() }
                        +t("admin-settings.backup.choose", "Choose a backup file")
                    }
                    if (fileName.isNotEmpty()) {
                        span {
                            className = cx("admin-settings-text")
                            +fileName
                        }
                    }
                    input {
                        key = react.Key("f$fileKey")
                        ref = fileInput
                        type = InputType.file
                        className = cx("sr-only")
                        tabIndex = -1
                        accept = "application/json,.json"
                        ariaLabel = "Settings backup file"
                        asDynamic()["data-testid"] = "as-backup-file"
                        onChange = { e ->
                            val f: dynamic =
                                e.target
                                    .asDynamic()
                                    .files
                                    ?.item(0)
                            setFileKey { it + 1 }
                            setImportProblem(null)
                            setPreview(null)
                            if (f != null) {
                                val name = f.name.unsafeCast<String>()
                                AppScope.launch {
                                    val text = f.text().unsafeCast<Promise<String>>().await()
                                    parseSettingsFile(text).fold(
                                        onSuccess = {
                                            setFile(it)
                                            setFileName(name)
                                        },
                                        onFailure = {
                                            setFile(null)
                                            setFileName("")
                                            setImportProblem(it.message)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                if (file != null) {
                    if (isEncrypted(file)) {
                        TextField {
                            label = t("admin-settings.backup.file-passphrase", "Passphrase of the file")
                            value = importPass
                            type = "password"
                            inputId = "as-backup-import-passphrase"
                            autoComplete = "off"
                            onChange = {
                                setImportPass(it)
                                setPreview(null)
                            }
                        }
                    }
                    div {
                        className = cx("admin-settings-actions", "admin-settings-actions--start")
                        Button {
                            variant = ButtonVariant.Secondary
                            loading = importing && preview == null
                            testId = "as-backup-check"
                            onClick = { runImport(dryRun = true) }
                            +t("admin-settings.backup.check", "Check what would change")
                        }
                        if (preview != null) {
                            Button {
                                variant = ButtonVariant.Primary
                                loading = importing
                                disabled = preview.sections.none { it.status == "changed" }
                                testId = "as-backup-apply"
                                onClick = { runImport(dryRun = false) }
                                +t("admin-settings.backup.apply", "Restore")
                            }
                        }
                    }
                }
                importProblem?.let {
                    div {
                        asDynamic()["data-testid"] = "as-backup-error"
                        Notice {
                            kind = NoticeKind.Error
                            +it
                        }
                    }
                }
                preview?.let { p ->
                    ul {
                        className = cx("admin-settings-list")
                        asDynamic()["data-testid"] = "as-backup-preview"
                        for (s in p.sections) {
                            li {
                                key = react.Key(s.section)
                                className = cx("admin-settings-list-row")
                                asDynamic()["data-section"] = s.section
                                asDynamic()["data-status"] = s.status
                                div {
                                    className = cx("admin-settings-list-main")
                                    div {
                                        className = cx("admin-settings-list-title")
                                        span { +s.section }
                                        Tag {
                                            tone = if (s.status == "changed") TagTone.Warn else TagTone.Muted
                                            +if (s.status == "changed") "Changes" else "No change"
                                        }
                                    }
                                    if (s.changedKeys.isNotEmpty()) {
                                        div {
                                            className = cx("admin-settings-text", "admin-settings-break")
                                            +s.changedKeys.joinToString(", ")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (!dbExport) {
                Section {
                    title = t("admin-settings.db.title", "Database copy")
                    testId = "as-db"
                    note(
                        t(
                            "admin-settings.db.unavailable",
                            "Not offered by this server: it uses PostgreSQL (back it up with pg_dump), or the download is turned off in its environment.",
                        ),
                    )
                }
            } else {
                Section {
                    title = t("admin-settings.db.title", "Database copy")
                    description =
                        t(
                            "admin-settings.db.desc",
                            "A consistent copy of the SQLite database while the server keeps running. It holds every chat, hashed passwords and encrypted secrets: keep it safe.",
                        )
                    testId = "as-db"
                    dbProblem?.let {
                        div {
                            asDynamic()["data-testid"] = "as-db-error"
                            Notice {
                                kind = NoticeKind.Warn
                                +it
                            }
                        }
                    }
                    div {
                        className = cx("admin-settings-actions", "admin-settings-actions--start")
                        Button {
                            variant = ButtonVariant.Secondary
                            icon = atrium.core.ui.IconName.Download
                            loading = downloading
                            testId = "as-db-download"
                            onClick = {
                                setDownloading(true)
                                setDbProblem(null)
                                AppScope.launch {
                                    try {
                                        val r = Server.adminSettings.exportDatabase()
                                        Downloads.blob(r.fileName ?: "atrium-${today()}.sqlite3", r.blob())
                                    } catch (e: ApiProblem) {
                                        setDbProblem(
                                            when (e.code) {
                                                "admin.database_not_sqlite" -> {
                                                    e.detail ?: "This server uses PostgreSQL: back it up with pg_dump."
                                                }

                                                "admin.export_in_progress" -> {
                                                    "Another download is being prepared. Try again in a moment."
                                                }

                                                else -> {
                                                    e.text
                                                }
                                            },
                                        )
                                    }
                                    setDownloading(false)
                                }
                            }
                            +t("admin-settings.db.download", "Download the database")
                        }
                    }
                }
            }
        }
    }
