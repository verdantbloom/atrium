package atrium.features.knowledge

import atrium.core.api.ApiError
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.nav
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.pre
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.ButtonType
import web.html.button

/** Longest text the viewer renders at once (very large extractions make the page slow). */
private const val VIEW_LIMIT = 200_000

external interface FileViewerProps : Props {
    var file: KbFile?
    var onClose: () -> Unit
}

/** A side sheet with a file's details and the text the server extracted from it. */
val FileViewer =
    FC<FileViewerProps>("KnowledgeFileViewer") { props ->
        val file = props.file
        val (text, setText) = useState<String?>(null)
        val (error, setError) = useState<String?>(null)
        useEffect(file?.id) {
            setText(null)
            setError(null)
            if (file == null) return@useEffect
            try {
                setText(KnowledgeApi.fileText(file.id).content.orEmpty())
            } catch (e: ApiError) {
                setError(KnowledgeLogic.message(e))
            }
        }
        Modal {
            open = file != null
            title = file?.name ?: ""
            onClose = props.onClose
            sheet = true
            testId = "knowledge-file-viewer"
            footer =
                Fragment.create {
                    if (file != null) {
                        a {
                            className = cx("ui-btn", "ui-btn--ghost")
                            href = KnowledgeApi.downloadUrl(file.id)
                            asDynamic().download = file.name
                            asDynamic()["data-testid"] = "knowledge-file-download"
                            Icon { name = IconName.Download }
                            +t("knowledge.download", "Download original")
                        }
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        onClick = props.onClose
                        +t("knowledge.close", "Close")
                    }
                }
            if (file != null) {
                div {
                    className = cx("knowledge-viewer")
                    div {
                        className = cx("knowledge-viewer-meta")
                        span { +KnowledgeLogic.kindOf(file.name) }
                        file.size?.let { span { +Format.bytes(it) } }
                        span { +t("knowledge.added", "added {age}", "age" to Format.age(file.createdAt)) }
                        file.user
                            ?.name
                            ?.takeIf { it.isNotBlank() }
                            ?.let { span { +t("knowledge.by", "by {name}", "name" to it) } }
                    }
                    div {
                        className = cx("ui-section-label", "knowledge-viewer-label")
                        +t("knowledge.extracted", "Extracted text")
                    }
                    when {
                        error != null -> {
                            Notice {
                                kind = NoticeKind.Error
                                +error
                            }
                        }

                        text == null -> {
                            loadingRow(t("knowledge.reading", "Reading…"))
                        }

                        text.isBlank() -> {
                            p {
                                className = cx("knowledge-hint")
                                +t("knowledge.no-text", "No text was found in this file.")
                            }
                        }

                        else -> {
                            pre {
                                className = cx("knowledge-text")
                                tabIndex = 0
                                asDynamic()["aria-label"] = t("knowledge.extracted-of", "Text of {name}", "name" to file.name)
                                asDynamic()["data-testid"] = "knowledge-file-text"
                                +text.take(VIEW_LIMIT)
                            }
                            if (text.length > VIEW_LIMIT) {
                                p {
                                    className = cx("knowledge-hint")
                                    +t("knowledge.truncated", "Showing the first {n} characters.", "n" to Format.count(VIEW_LIMIT.toLong()))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

external interface MoveDialogProps : Props {
    var kbId: String
    var file: KbFile?

    /** The folder the file is in now (null = root; `"?"` = unknown, e.g. a search result). */
    var fromDir: String?
    var onClose: () -> Unit
    var onMoved: () -> Unit
}

/** Pick a folder of the base and move a file there. */
val MoveDialog =
    FC<MoveDialogProps>("KnowledgeMoveDialog") { props ->
        val file = props.file
        val (at, setAt) = useState<String?>(null)
        val (page, setPage) = useState<KbFilePage?>(null)
        val (busy, setBusy) = useState(false)
        val (error, setError) = useState<String?>(null)
        useEffect(file?.id) {
            setAt(null)
            setError(null)
        }
        useEffect(file?.id, at) {
            if (file == null) return@useEffect
            setPage(null)
            try {
                setPage(KnowledgeApi.files(props.kbId, at ?: "", "", KbSort.Name, 1))
            } catch (e: ApiError) {
                setError(KnowledgeLogic.message(e))
            }
        }

        fun move() {
            val f = file ?: return
            setBusy(true)
            AppScope.launch {
                try {
                    KnowledgeApi.moveFile(props.kbId, f.id, at)
                    props.onMoved()
                } catch (e: ApiError) {
                    setError(KnowledgeLogic.message(e))
                }
                setBusy(false)
            }
        }
        val here = page?.breadcrumbs?.lastOrNull()?.name ?: t("knowledge.all-files", "All files")
        Modal {
            open = file != null
            title = t("knowledge.move-title", "Move “{name}”", "name" to (file?.name ?: ""))
            onClose = props.onClose
            testId = "knowledge-move-dialog"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("knowledge.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = busy
                        disabled = props.fromDir != "?" && props.fromDir == at
                        testId = "knowledge-move-here"
                        onClick = { move() }
                        +t("knowledge.move-here", "Move to {name}", "name" to here)
                    }
                }
            div {
                className = cx("knowledge-move")
                nav {
                    className = cx("knowledge-crumbs")
                    asDynamic()["aria-label"] = t("knowledge.move-path", "Folder to move to")
                    button {
                        type = "button".unsafeCast<ButtonType>()
                        className = cx("knowledge-crumb")
                        onClick = { setAt(null) }
                        +t("knowledge.all-files", "All files")
                    }
                    for (b in page?.breadcrumbs.orEmpty()) {
                        span {
                            key = react.Key("sep-${b.id}")
                            className = cx("knowledge-crumb-sep")
                            ariaHidden = true
                            +"/"
                        }
                        button {
                            key = react.Key(b.id)
                            type = "button".unsafeCast<ButtonType>()
                            className = cx("knowledge-crumb")
                            onClick = { setAt(b.id) }
                            +b.name
                        }
                    }
                }
                when {
                    page == null && error == null -> {
                        loadingRow(t("knowledge.loading", "Loading…"))
                    }

                    page != null && page.directories.isEmpty() -> {
                        p {
                            className = cx("knowledge-hint")
                            +t("knowledge.no-subfolders", "No folders here.")
                        }
                    }

                    page != null -> {
                        ul {
                            className = cx("knowledge-move-list")
                            for (d in page.directories) {
                                li {
                                    key = react.Key(d.id)
                                    button {
                                        type = "button".unsafeCast<ButtonType>()
                                        className = cx("knowledge-move-dir")
                                        asDynamic()["data-testid"] = "knowledge-move-dir"
                                        onClick = { setAt(d.id) }
                                        Icon { name = IconName.Folder }
                                        span {
                                            className = cx("truncate")
                                            +d.name
                                        }
                                        Icon { name = IconName.Right }
                                    }
                                }
                            }
                        }
                    }
                }
                error?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
            }
        }
    }

external interface DeleteFolderDialogProps : Props {
    var dir: KbDirectory?
    var onClose: () -> Unit

    /** Delete; [moveFiles] keeps the files (moved up a level). Returns an error to show, or null. */
    var onDelete: suspend (moveFiles: Boolean) -> String?
}

/** Delete a folder, keeping its files (moved up) or deleting them with it. */
val DeleteFolderDialog =
    FC<DeleteFolderDialogProps>("KnowledgeDeleteFolderDialog") { props ->
        val (busy, setBusy) = useState<Boolean?>(null)
        val (error, setError) = useState<String?>(null)
        useEffect(props.dir?.id) {
            setBusy(null)
            setError(null)
        }

        fun run(moveFiles: Boolean) {
            setBusy(moveFiles)
            AppScope.launch {
                setError(props.onDelete(moveFiles))
                setBusy(null)
            }
        }
        Modal {
            open = props.dir != null
            title = t("knowledge.delete-folder-title", "Delete “{name}”?", "name" to (props.dir?.name ?: ""))
            onClose = props.onClose
            testId = "knowledge-delete-folder-dialog"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("knowledge.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        loading = busy == true
                        disabled = busy == false
                        testId = "knowledge-delete-folder-keep"
                        onClick = { run(true) }
                        +t("knowledge.keep-files", "Keep files")
                    }
                    Button {
                        variant = ButtonVariant.Danger
                        loading = busy == false
                        disabled = busy == true
                        testId = "knowledge-delete-folder-all"
                        onClick = { run(false) }
                        +t("knowledge.delete-all", "Delete with files")
                    }
                }
            p {
                +t(
                    "knowledge.delete-folder-body",
                    "“Keep files” moves its files and folders up one level. “Delete with files” removes everything inside it from this knowledge base.",
                )
            }
            error?.let {
                Notice {
                    kind = NoticeKind.Error
                    +it
                }
            }
        }
    }

/** Where a folder sync is. */
private sealed interface SyncPhase {
    data class Reading(
        val done: Int,
        val total: Int,
    ) : SyncPhase

    data class Review(
        val diff: SyncDiff,
    ) : SyncPhase

    data class Applying(
        val step: String,
    ) : SyncPhase

    data class Done(
        val summary: String,
        val failed: Int,
    ) : SyncPhase

    data class Failed(
        val error: String,
    ) : SyncPhase
}

external interface SyncDialogProps : Props {
    var kb: KnowledgeBase

    /** The picked folder's files (null = closed). */
    var files: List<LocalFile>?
    var onClose: () -> Unit
}

/**
 * Make the base mirror a folder on this computer: new and changed files are uploaded, files and folders that are no
 * longer in the folder are removed. The server compares checksums, so unchanged files aren't sent again.
 */
val SyncDialog =
    FC<SyncDialogProps>("KnowledgeSyncDialog") { props ->
        val files = props.files
        val kbId = props.kb.id
        val (phase, setPhase) = useState<SyncPhase?>(null)
        val (local, setLocal) = useState<Map<Pair<String, String>, LocalFile>>(emptyMap())
        val folder = files?.firstOrNull()?.relativePath?.substringBefore('/')

        useEffect(files) {
            if (files == null) {
                setPhase(null)
                return@useEffect
            }
            val wanted = files.filterNot { KnowledgeLogic.skipped(it.relativePath) }
            setPhase(SyncPhase.Reading(0, wanted.size))
            try {
                val byKey = LinkedHashMap<Pair<String, String>, LocalFile>()
                val manifest =
                    wanted.mapIndexed { i, f ->
                        val path = KnowledgeLogic.dirOf(f.relativePath, dropTop = true)
                        byKey[path to f.name] = f
                        val sum = FilePicking.sha256(f.file)
                        setPhase(SyncPhase.Reading(i + 1, wanted.size))
                        SyncManifestEntry(f.name, path, sum, f.size)
                    }
                setLocal(byKey)
                setPhase(SyncPhase.Review(KnowledgeApi.syncDiff(kbId, manifest)))
            } catch (e: ApiError) {
                setPhase(SyncPhase.Failed(KnowledgeLogic.message(e)))
            } catch (e: Throwable) {
                setPhase(SyncPhase.Failed(e.message ?: t("knowledge.read-failed", "Couldn't read the folder.")))
            }
        }

        fun apply(diff: SyncDiff) {
            AppScope.launch {
                try {
                    setPhase(SyncPhase.Applying(t("knowledge.sync-folders", "Creating folders…")))
                    val resolver = FolderResolver(kbId, null, diff.directoryMap)
                    for (path in KnowledgeLogic.foldersNeeded(diff.mkdir)) resolver.resolve(path)
                    val toSend = diff.added.map { it.path to it.filename } + diff.modified.map { it.path to it.filename }
                    setPhase(SyncPhase.Applying(t("knowledge.sync-uploading", "Uploading {n}…", "n" to KnowledgeLogic.files(toSend.size))))
                    val keyOf = HashMap<Pair<String, String>, String>()
                    for ((path, list) in toSend.groupBy { it.first }) {
                        val dirId = resolver.resolve(path)
                        val picked = list.mapNotNull { k -> local[k]?.let { k to it } }
                        val keys = KnowledgeUploads.enqueue(kbId, dirId, picked.map { (_, f) -> PickedFile(f.file, f.name, path, f.size) })
                        picked.zip(keys).forEach { (p, key) -> keyOf[p.first] = key }
                    }
                    val results = KnowledgeUploads.await(keyOf.values.toList())
                    val ok = keyOf.filterValues { results[it] == true }.keys
                    setPhase(SyncPhase.Applying(t("knowledge.sync-cleaning", "Removing what's gone…")))
                    val stale = diff.modified.filter { (it.path to it.filename) in ok }.map { it.staleFileId }
                    val gone = diff.deleted.map { it.fileId }
                    if (stale.isNotEmpty() || gone.isNotEmpty() || diff.rmdir.isNotEmpty()) {
                        KnowledgeApi.syncCleanup(kbId, stale + gone, diff.rmdir)
                    }
                    KnowledgeChanges.bump()
                    val added = diff.added.count { (it.path to it.filename) in ok }
                    val failed = keyOf.size - ok.size
                    setPhase(
                        SyncPhase.Done(
                            t(
                                "knowledge.sync-done",
                                "{added} added, {updated} updated, {removed} removed.",
                                "added" to added,
                                "updated" to stale.size,
                                "removed" to gone.size,
                            ),
                            failed,
                        ),
                    )
                } catch (e: ApiError) {
                    KnowledgeChanges.bump()
                    setPhase(SyncPhase.Failed(KnowledgeLogic.message(e)))
                }
            }
        }

        val ph = phase
        Modal {
            open = files != null
            title = t("knowledge.sync-title", "Sync with “{name}”", "name" to (folder ?: ""))
            onClose = props.onClose
            locked = ph is SyncPhase.Applying
            testId = "knowledge-sync-dialog"
            footer =
                Fragment.create {
                    when (ph) {
                        is SyncPhase.Review -> {
                            if (KnowledgeLogic.syncIsNoop(ph.diff)) {
                                Button {
                                    variant = ButtonVariant.Secondary
                                    testId = "knowledge-sync-close"
                                    onClick = props.onClose
                                    +t("knowledge.close", "Close")
                                }
                            } else {
                                Button {
                                    variant = ButtonVariant.Ghost
                                    onClick = props.onClose
                                    +t("knowledge.cancel", "Cancel")
                                }
                                Button {
                                    variant = if (ph.diff.deleted.isEmpty()) ButtonVariant.Primary else ButtonVariant.Danger
                                    testId = "knowledge-sync-apply"
                                    onClick = { apply(ph.diff) }
                                    +t("knowledge.sync-apply", "Sync")
                                }
                            }
                        }

                        is SyncPhase.Applying -> {
                            Button {
                                variant = ButtonVariant.Primary
                                loading = true
                                +t("knowledge.syncing", "Syncing")
                            }
                        }

                        else -> {
                            Button {
                                variant = ButtonVariant.Secondary
                                testId = "knowledge-sync-close"
                                onClick = props.onClose
                                +t("knowledge.close", "Close")
                            }
                        }
                    }
                }
            div {
                className = cx("knowledge-sync")
                asDynamic()["data-testid"] = "knowledge-sync-body"
                when (ph) {
                    null -> {}

                    is SyncPhase.Reading -> {
                        loadingRow(
                            t("knowledge.sync-reading", "Comparing {done} of {total} files…", "done" to ph.done, "total" to ph.total),
                        )
                    }

                    is SyncPhase.Review -> {
                        val d = ph.diff
                        p {
                            className = cx("knowledge-sync-summary")
                            asDynamic()["data-testid"] = "knowledge-sync-summary"
                            val noop = KnowledgeLogic.syncIsNoop(d)
                            +(if (noop) t("knowledge.sync-noop", "Already in sync. Nothing to change.") else KnowledgeLogic.syncSummary(d))
                        }
                        syncList(
                            t("knowledge.sync-new", "New"),
                            d.added.map { KnowledgeLogic.joinPath(it.path, it.filename) },
                            IconName.Plus,
                        )
                        syncList(
                            t("knowledge.sync-changed", "Changed"),
                            d.modified.map { KnowledgeLogic.joinPath(it.path, it.filename) },
                            IconName.Refresh,
                        )
                        syncList(
                            t("knowledge.sync-removed", "Removed from the knowledge base"),
                            d.deleted.map { it.filename },
                            IconName.Trash,
                        )
                        if (d.deleted.isNotEmpty() || d.rmdir.isNotEmpty()) {
                            Notice {
                                kind = NoticeKind.Warn
                                +t(
                                    "knowledge.sync-warn",
                                    "Files and folders that aren't in “{name}” are removed from this knowledge base.",
                                    "name" to (folder ?: ""),
                                )
                            }
                        }
                    }

                    is SyncPhase.Applying -> {
                        loadingRow(ph.step)
                    }

                    is SyncPhase.Done -> {
                        Notice {
                            kind = if (ph.failed > 0) NoticeKind.Warn else NoticeKind.Info
                            span {
                                asDynamic()["data-testid"] = "knowledge-sync-done"
                                +t("knowledge.sync-finished", "Synced. {summary}", "summary" to ph.summary)
                                if (ph.failed > 0) {
                                    +" "
                                    +t(
                                        "knowledge.sync-failed-n",
                                        "{n} couldn't be added; see the list below the files.",
                                        "n" to KnowledgeLogic.files(ph.failed),
                                    )
                                }
                            }
                        }
                    }

                    is SyncPhase.Failed -> {
                        Notice {
                            kind = NoticeKind.Error
                            +ph.error
                        }
                    }
                }
            }
        }
    }

private fun react.ChildrenBuilder.syncList(
    title: String,
    names: List<String>,
    icon: IconName,
) {
    if (names.isEmpty()) return
    div {
        className = cx("knowledge-sync-group")
        div {
            className = cx("ui-section-label")
            +title
            span {
                className = cx("count")
                +names.size.toString()
            }
        }
        ul {
            className = cx("knowledge-sync-list")
            for (n in names.take(8)) {
                li {
                    key = react.Key(n)
                    Icon { name = icon }
                    span {
                        className = cx("truncate")
                        +n
                    }
                }
            }
            if (names.size > 8) {
                li {
                    className = cx("knowledge-hint")
                    +t("knowledge.and-more", "and {n} more", "n" to (names.size - 8))
                }
            }
        }
    }
}
