package atrium.features.knowledge

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.FileText
import atrium.core.server.KnowledgeFile
import atrium.core.server.KnowledgeFolder
import atrium.core.server.Server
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
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.pre
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.ButtonType
import web.html.button

/** Longest slice the viewer asks for (the server's maximum). */
private const val VIEW_LIMIT = 200_000

external interface FileViewerProps : Props {
    var file: KnowledgeFile?
    var onClose: () -> Unit
}

/** A side sheet with a file's details in this base and the text the server extracted from it. */
val FileViewer =
    FC<FileViewerProps>("KnowledgeFileViewer") { props ->
        val file = props.file
        val (text, setText) = useState<FileText?>(null)
        val (error, setError) = useState<String?>(null)
        useEffect(file?.fileId) {
            setText(null)
            setError(null)
            if (file == null) return@useEffect
            try {
                setText(Server.files.getFileText(file.fileId, maxChars = VIEW_LIMIT))
            } catch (e: ApiProblem) {
                setError(
                    when (e.code) {
                        "files.no_text" -> {
                            t(
                                "knowledge.no-text-yet",
                                "There is no text yet (the file is still being read, or it has none).",
                            )
                        }

                        else -> {
                            KnowledgeLogic.message(e)
                        }
                    },
                )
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
                            href = Server.files.getFileContentUrl(file.fileId)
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
                        span { +Format.bytes(file.sizeBytes.toLong()) }
                        span { +KnowledgeLogic.statusLabel(file.status) }
                        if (file.chunkCount > 0) span { +t("knowledge.chunks", "{n} chunks", "n" to file.chunkCount) }
                        span { +t("knowledge.added", "added {age}", "age" to Format.age(Format.epochSeconds(file.createdAt))) }
                        span { +t("knowledge.by", "by {name}", "name" to (file.addedBy ?: file.uploader).name) }
                    }
                    file.error?.let {
                        Notice {
                            kind = NoticeKind.Error
                            +it.message.ifBlank { it.code }
                        }
                    }
                    div {
                        className = cx("ui-section-label", "knowledge-viewer-label")
                        +t("knowledge.extracted", "Extracted text")
                    }
                    when {
                        error != null -> {
                            p {
                                className = cx("knowledge-hint")
                                +error
                            }
                        }

                        text == null -> {
                            loadingRow(t("knowledge.reading", "Reading…"))
                        }

                        text.text.isBlank() -> {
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
                                +text.text
                            }
                            if (text.nextOffset != null) {
                                p {
                                    className = cx("knowledge-hint")
                                    +t(
                                        "knowledge.truncated",
                                        "Showing the first {n} of {total} characters.",
                                        "n" to Format.count(text.length.toLong()),
                                        "total" to Format.count(text.totalLength.toLong()),
                                    )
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
    var open: Boolean

    /** The name of what moves (a file or a folder). */
    var what: String

    /** Moving a folder: it and its subfolders can't be the target. */
    var movingFolder: KnowledgeFolder?

    /** Where it is now (null = the root). */
    var currentFolder: String?
    var onClose: () -> Unit

    /** Move to the folder (null = the root); return an error to show, or null when done. */
    var onMove: suspend (String?) -> String?
}

/** "Move to…": every folder of the base as a tree (read when the dialog opens), the root first. */
val MoveDialog =
    FC<MoveDialogProps>("KnowledgeMoveDialog") { props ->
        val (tree, setTree) = useState<FolderTree?>(null)
        val (target, setTarget) = useState<String?>(null)
        val (busy, setBusy) = useState(false)
        val (error, setError) = useState<String?>(null)
        useEffect(props.open) {
            setTree(null)
            setError(null)
            setBusy(false)
            setTarget(props.currentFolder)
            if (!props.open) return@useEffect
            try {
                setTree(FolderTree(Server.knowledge.listKnowledgeFolders(props.kbId).items))
            } catch (e: ApiProblem) {
                setError(KnowledgeLogic.message(e))
            }
        }
        val blocked = props.movingFolder?.let { m -> tree?.subtree(m.id) }.orEmpty()

        fun move() {
            setBusy(true)
            setError(null)
            AppScope.launch {
                setError(props.onMove(target))
                setBusy(false)
            }
        }

        fun react.ChildrenBuilder.targetRow(
            id: String?,
            label: String,
            depth: Int,
        ) {
            val disabled = id != null && id in blocked
            val here = id == props.currentFolder
            li {
                key = react.Key(id ?: "root")
                button {
                    type = ButtonType.button
                    className = cx("knowledge-move-dir", "knowledge-move-dir--on".takeIf { target == id && !disabled })
                    asDynamic()["data-testid"] = "knowledge-move-target"
                    asDynamic()["data-name"] = label
                    asDynamic()["aria-pressed"] = (target == id).toString()
                    asDynamic().style = js("({})")
                    asDynamic().style.paddingLeft = "calc(var(--sp-2) + ${depth * 16}px)"
                    this.disabled = disabled
                    title = if (disabled) t("knowledge.cannot-into-itself", "A folder can't go into itself or its subfolders") else ""
                    onClick = { setTarget(id) }
                    Icon { name = if (id == null) IconName.Home else IconName.Folder }
                    span {
                        className = cx("truncate")
                        +label
                    }
                    if (here) {
                        span {
                            className = cx("knowledge-hint")
                            +t("knowledge.current", "current")
                        }
                    }
                }
            }
        }

        Modal {
            open = props.open
            title = t("knowledge.move-title", "Move “{name}”", "name" to props.what)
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
                        disabled = tree == null || target == props.currentFolder
                        testId = "knowledge-move-here"
                        onClick = { move() }
                        +t("knowledge.move-here", "Move here")
                    }
                }
            div {
                className = cx("knowledge-move")
                if (tree == null && error == null) {
                    loadingRow(t("knowledge.loading", "Loading…"))
                } else if (tree != null) {
                    ul {
                        className = cx("knowledge-move-list")
                        asDynamic()["aria-label"] = t("knowledge.move-targets", "Folders")
                        targetRow(null, t("knowledge.all-files", "All files"), 0)
                        for ((f, depth) in tree.flatten()) targetRow(f.id, f.name, depth + 1)
                    }
                }
                error?.let {
                    Notice {
                        kind = NoticeKind.Error
                        span {
                            asDynamic()["data-testid"] = "knowledge-move-error"
                            +it
                        }
                    }
                }
            }
        }
    }

external interface DeleteFolderDialogProps : Props {
    var folder: KnowledgeFolder?
    var onClose: () -> Unit

    /** Delete with `mode` (`keep_files` or `delete_files`). Returns an error to show, or null. */
    var onDelete: suspend (mode: String) -> String?
}

/** Delete a folder, keeping its files (moved up a level) or removing them from the base with it. */
val DeleteFolderDialog =
    FC<DeleteFolderDialogProps>("KnowledgeDeleteFolderDialog") { props ->
        val (busy, setBusy) = useState<String?>(null)
        val (error, setError) = useState<String?>(null)
        useEffect(props.folder?.id) {
            setBusy(null)
            setError(null)
        }

        fun run(mode: String) {
            setBusy(mode)
            AppScope.launch {
                setError(props.onDelete(mode))
                setBusy(null)
            }
        }
        Modal {
            open = props.folder != null
            title = t("knowledge.delete-folder-title", "Delete “{name}”?", "name" to (props.folder?.name ?: ""))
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
                        loading = busy == "keep_files"
                        disabled = busy == "delete_files"
                        testId = "knowledge-delete-folder-keep"
                        onClick = { run("keep_files") }
                        +t("knowledge.keep-files", "Keep files")
                    }
                    Button {
                        variant = ButtonVariant.Danger
                        loading = busy == "delete_files"
                        disabled = busy == "keep_files"
                        testId = "knowledge-delete-folder-all"
                        onClick = { run("delete_files") }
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
