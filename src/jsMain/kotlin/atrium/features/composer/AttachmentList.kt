package atrium.features.composer

import atrium.core.conversation.DraftAttachment
import atrium.core.conversation.DraftController
import atrium.core.format.Format
import atrium.core.server.FileAttachment
import atrium.core.server.FileStatus
import atrium.core.server.KnowledgeAttachment
import atrium.core.server.NoteAttachment
import atrium.core.server.WebPageAttachment
import atrium.core.state.useStore
import atrium.core.ui.ButtonSize
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.cx
import atrium.core.ui.role
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.img
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul

external interface AttachmentListProps : Props {
    var controller: DraftController

    /** Shown under the list (e.g. the model can't see images). */
    var warning: String?
}

/** What the message will carry: files (upload progress, reading, failed with "Try again"), knowledge, pages, notes. */
val AttachmentList =
    FC<AttachmentListProps>("AttachmentList") { props ->
        val draft = useStore(props.controller)
        val reading = useStore(FileReading)
        if (draft.attachments.isEmpty()) return@FC
        ul {
            className = cx("composer-files")
            ariaLabel = "Attachments"
            asDynamic()["data-testid"] = "composer-attachments"
            for (f in draft.attachments) {
                val fileId = (f.attachment as? FileAttachment)?.fileId
                val read = fileId?.let { reading[it] }
                val phase = phaseOf(f, read)
                li {
                    key = react.Key(f.localId)
                    className = cx("composer-file", "composer-file--$phase")
                    asDynamic()["data-testid"] = "composer-file"
                    asDynamic()["data-status"] = phase
                    div {
                        className = cx("composer-file-thumb")
                        val url = f.previewUrl
                        when {
                            phase == "failed" -> {
                                Icon { name = IconName.Alert }
                            }

                            f.isImage && url != null -> {
                                img {
                                    src = url
                                    alt = ""
                                }
                            }

                            else -> {
                                Icon { name = iconOf(f) }
                            }
                        }
                    }
                    div {
                        className = cx("composer-file-text")
                        span {
                            className = cx("composer-file-name", "truncate")
                            title = f.name
                            +f.name
                        }
                        span {
                            className = cx("composer-file-status", "truncate")
                            asDynamic()["data-testid"] = "composer-file-status"
                            +statusText(f, read)
                        }
                    }
                    if (phase == "uploading" || phase == "reading") {
                        val pct = ((f.progress ?: 0.0) * 100).toInt()
                        val busy = phase == "reading"
                        div {
                            className = cx("composer-file-bar", "composer-file-bar--busy".takeIf { busy })
                            role = role("progressbar")
                            ariaLabel = if (busy) "Reading ${f.name}" else "Uploading ${f.name}"
                            if (!busy) {
                                ariaValueNow = pct.toDouble()
                                ariaValueMin = 0.0
                                ariaValueMax = 100.0
                            }
                            div {
                                className = cx("composer-file-bar-fill")
                                val style = js("({})")
                                style.width = "${if (busy) 100 else pct}%"
                                asDynamic().style = style
                            }
                        }
                    }
                    if (phase == "failed") {
                        IconButton {
                            icon = IconName.Refresh
                            label = "Try again"
                            size = ButtonSize.Sm
                            testId = "composer-file-retry"
                            onClick = { Attachments.retry(props.controller, f.localId) }
                        }
                    }
                    IconButton {
                        icon = IconName.Close
                        label = "Remove ${f.name}"
                        size = ButtonSize.Sm
                        testId = "composer-file-remove"
                        onClick = { Attachments.remove(props.controller, f.localId) }
                    }
                }
            }
        }
        props.warning?.let {
            div {
                className = cx("composer-warning")
                role = role("status")
                asDynamic()["data-testid"] = "composer-warning"
                Icon { name = IconName.Alert }
                span { +it }
            }
        }
    }

/** `uploading`, `reading` (the server extracts the text), `ready` or `failed`. */
fun phaseOf(
    f: DraftAttachment,
    read: Reading?,
): String =
    when {
        f.status == DraftAttachment.Status.Failed -> "failed"
        f.status == DraftAttachment.Status.Uploading -> "uploading"
        read?.status == FileStatus.Failed -> "failed"
        read?.status == FileStatus.Pending || read?.status == FileStatus.Processing -> "reading"
        else -> "ready"
    }

private fun iconOf(f: DraftAttachment): IconName =
    when (f.attachment) {
        is KnowledgeAttachment -> IconName.Book
        is NoteAttachment -> IconName.Note
        is WebPageAttachment -> IconName.Globe
        else -> if (f.isImage) IconName.Image else IconName.Clip
    }

/** The second line of an attachment: progress, reading, size or kind, or what went wrong. */
fun statusText(
    f: DraftAttachment,
    read: Reading?,
): String =
    when (phaseOf(f, read)) {
        "failed" -> {
            f.error?.text ?: read?.error ?: "Couldn't read this file"
        }

        "uploading" -> {
            "Uploading ${((f.progress ?: 0.0) * 100).toInt()}%"
        }

        "reading" -> {
            "Reading…"
        }

        else -> {
            when (f.attachment) {
                is KnowledgeAttachment -> "Knowledge"
                is NoteAttachment -> "Note"
                is WebPageAttachment -> "Web page, read when sent"
                else -> if (f.sizeBytes > 0) Format.bytes(f.sizeBytes.toLong()) else "Ready"
            }
        }
    }
