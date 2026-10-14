package atrium.features.skills

import atrium.core.format.Format
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useRef
import react.useState
import web.blob.Blob
import web.html.HTMLInputElement
import web.html.InputType

/** Whether the import dialog is open (the list page renders it; the command palette opens it). */
object SkillsImport : Store<Boolean>(false) {
    fun open() = set(true)

    fun close() = set(false)
}

/** What was picked: a folder (its files, by relative path) or a zip file. */
private class Picked(
    val label: String,
    val detail: String,
    /** Folder files, by path inside the folder (`my-skill/SKILL.md`). */
    val folder: List<Pair<String, dynamic>>? = null,
    val zip: dynamic = null,
    val zipName: String = "skill.zip",
    /** A problem found before sending (no SKILL.md, too large). */
    val problem: String? = null,
)

/**
 * "Import a skill": pick a skill folder (the browser zips it, store-only) or a `.zip`, optionally another id, then
 * `POST /skills/import`. Shows `422 skills.zip_invalid` details, `409 skills.slug_taken` (asks for another id) and
 * `413`.
 */
val SkillImportDialog =
    FC<Props>("SkillImportDialog") {
        val open = useStore(SkillsImport)
        val (picked, setPicked) = useState<Picked?>(null)
        val (slug, setSlug) = useState("")
        val (slugError, setSlugError) = useState<String?>(null)
        val (enabled, setEnabled) = useState(true)
        val (busy, setBusy) = useState(false)
        val (progress, setProgress) = useState<String?>(null)
        val (failure, setError) = useState<String?>(null)
        val folderRef = useRef<HTMLInputElement>(null)
        val zipRef = useRef<HTMLInputElement>(null)

        useEffect(open) {
            if (!open) {
                setPicked(null)
                setSlug("")
                setSlugError(null)
                setEnabled(true)
                setError(null)
                setProgress(null)
            }
        }

        fun pickFolder(files: dynamic) {
            val list = mutableListOf<Pair<String, dynamic>>()
            val count = (files?.length as? Int) ?: 0
            for (i in 0 until count) {
                val f = files.item(i)
                val path = (f.webkitRelativePath as? String)?.ifEmpty { null } ?: (f.name as String)
                if (!SkillsLogic.ignoredInFolder(path)) list += path to f
            }
            if (list.isEmpty()) return
            val paths = list.map { it.first }
            val total = list.sumOf { (it.second.size as Number).toLong() }
            setError(null)
            setPicked(
                Picked(
                    label = paths.first().substringBefore('/'),
                    detail = "${list.size} files · ${Format.bytes(total)}",
                    folder = list,
                    zipName = SkillsLogic.zipNameFor(paths),
                    problem =
                        when {
                            !SkillsLogic.folderHasSkillFile(paths) -> "This folder has no SKILL.md at its top. Pick the skill's own folder."
                            total > SkillsLogic.MAX_ZIP_BYTES -> "This folder is larger than 25 MB, more than a skill may hold."
                            else -> null
                        },
                ),
            )
        }

        fun pickZip(file: dynamic) {
            if (file == null) return
            val size = (file.size as Number).toLong()
            setError(null)
            setPicked(
                Picked(
                    label = file.name as String,
                    detail = Format.bytes(size),
                    zip = file,
                    zipName = file.name as String,
                    problem = if (size > SkillsLogic.MAX_ZIP_BYTES) "This zip is larger than 25 MB, the most an import takes." else null,
                ),
            )
        }

        fun submit() {
            val p = picked ?: return
            if (busy || p.problem != null) return
            val wanted = slug.trim()
            val slugProblem = wanted.takeIf { it.isNotEmpty() }?.let { SkillsLogic.slugError(it) }
            setSlugError(slugProblem)
            if (slugProblem != null) return
            setBusy(true)
            setError(null)
            AppScope.launch {
                try {
                    val blob: Blob =
                        if (p.folder != null) {
                            setProgress("Packing ${p.folder.size} files…")
                            val entries = p.folder.map { (path, f) -> ZipEntry(path, readBytes(f)) }
                            zipBlob(ZipWriter.write(entries))
                        } else {
                            p.zip.unsafeCast<Blob>()
                        }
                    setProgress("Uploading…")
                    val skill =
                        Server.skills.importSkill(
                            blob,
                            fileName = p.zipName,
                            slug = wanted.ifEmpty { null },
                            enabled = enabled,
                            onProgress = { pr -> pr.fraction?.let { setProgress("Uploading… ${(it * 100).toInt()} %") } },
                        )
                    toast("Imported ${skill.name}", ToastKind.Ok)
                    SkillsImport.close()
                    Nav.go("/workspace/skills/${skill.id}")
                } catch (e: ApiProblem) {
                    setError(SkillsLogic.importErrorText(e))
                    if (e.code == "skills.slug_taken") setSlugError("Another skill already uses this id.")
                } finally {
                    setBusy(false)
                    setProgress(null)
                }
            }
        }

        Modal {
            this.open = open
            title = "Import a skill"
            testId = "skills-import"
            onClose = { if (!busy) SkillsImport.close() }
            footer =
                div.create {
                    className = cx("skills-dialog-foot")
                    Button {
                        variant = ButtonVariant.Ghost
                        disabled = busy
                        onClick = { SkillsImport.close() }
                        +"Cancel"
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        icon = IconName.Upload
                        loading = busy
                        disabled = picked == null || picked.problem != null
                        testId = "skills-import-submit"
                        onClick = { submit() }
                        +"Import"
                    }
                }
            div {
                className = cx("skills-import")
                p {
                    className = cx("skills-hint")
                    +(
                        "A skill is a folder with a SKILL.md file (a name and description at the top, then the " +
                            "instructions) and any files it needs. Pick the folder, or a zip of it."
                    )
                }
                div {
                    className = cx("skills-import-pick")
                    Button {
                        variant = ButtonVariant.Secondary
                        icon = IconName.Folder
                        testId = "skills-import-folder"
                        disabled = busy
                        onClick = { folderRef.current?.click() }
                        +"Choose a folder"
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        icon = IconName.Archive
                        testId = "skills-import-zip"
                        disabled = busy
                        onClick = { zipRef.current?.click() }
                        +"Choose a zip file"
                    }
                    input {
                        ref = folderRef
                        type = "file".unsafeCast<InputType>()
                        multiple = true
                        // A folder input: the browser asks for a directory and gives every file with its relative path.
                        asDynamic()["webkitdirectory"] = ""
                        asDynamic().hidden = true
                        tabIndex = -1
                        ariaHidden = true
                        asDynamic()["data-testid"] = "skills-import-folder-input"
                        onChange = { e ->
                            val el = e.target.asDynamic()
                            pickFolder(el.files)
                            el.value = ""
                        }
                    }
                    input {
                        ref = zipRef
                        type = "file".unsafeCast<InputType>()
                        accept = ".zip,application/zip"
                        asDynamic().hidden = true
                        tabIndex = -1
                        ariaHidden = true
                        asDynamic()["data-testid"] = "skills-import-zip-input"
                        onChange = { e ->
                            val el = e.target.asDynamic()
                            pickZip(el.files?.item(0))
                            el.value = ""
                        }
                    }
                }
                picked?.let { p ->
                    div {
                        className = cx("skills-import-picked")
                        asDynamic()["data-testid"] = "skills-import-picked"
                        span {
                            className = cx("skills-import-name")
                            +p.label
                        }
                        span {
                            className = cx("skills-hint")
                            +p.detail
                        }
                    }
                    p.problem?.let { msg ->
                        Notice {
                            kind = NoticeKind.Warn
                            +msg
                        }
                    }
                }
                TextField {
                    label = "Id (optional)"
                    value = slug
                    onChange = { v ->
                        setSlug(v.trim().lowercase())
                        setSlugError(null)
                    }
                    placeholder = "release-notes"
                    hint = "Leave empty to use the name in SKILL.md. Lowercase letters, digits and hyphens."
                    error = slugError
                    autoComplete = "off"
                    inputId = "skills-import-slug"
                }
                Toggle {
                    label = "Turn the skill on"
                    checked = enabled
                    onChange = { setEnabled(it) }
                }
                progress?.let {
                    p {
                        className = cx("skills-hint")
                        role = role("status")
                        +it
                    }
                }
                failure?.let { msg ->
                    div {
                        asDynamic()["data-testid"] = "skills-import-error"
                        Notice {
                            kind = NoticeKind.Error
                            +msg
                        }
                    }
                }
            }
        }
    }
