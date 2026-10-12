package atrium.features.composer

import atrium.core.api.str
import atrium.core.format.Format
import atrium.core.seams.ComposerController
import atrium.core.seams.ComposerFile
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
    var controller: ComposerController

    /** Shown under the list (e.g. the model can't read images). */
    var warning: String?
}

/** Attached files (upload progress, reading, failed with "Try again") and knowledge, each removable. */
val AttachmentList =
    FC<AttachmentListProps>("AttachmentList") { props ->
        val state = useStore(props.controller)
        val progress = useStore(UploadProgress)
        val knowledge = state.options.knowledge
        if (state.files.isEmpty() && knowledge.isEmpty()) return@FC
        ul {
            className = cx("composer-files")
            ariaLabel = "Attachments"
            asDynamic()["data-testid"] = "composer-attachments"
            for (f in state.files) {
                val phase = progress[f.localId]
                li {
                    key = react.Key(f.localId)
                    className = cx("composer-file", "composer-file--${f.status.name.lowercase()}")
                    asDynamic()["data-testid"] = "composer-file"
                    asDynamic()["data-status"] = f.status.name.lowercase()
                    div {
                        className = cx("composer-file-thumb")
                        val url = f.url
                        when {
                            f.status == ComposerFile.Status.Failed -> {
                                Icon { name = IconName.Alert }
                            }

                            f.type == "image" && url != null -> {
                                img {
                                    src = url
                                    alt = ""
                                }
                            }

                            f.type == "image" -> {
                                Icon { name = IconName.Image }
                            }

                            else -> {
                                Icon { name = IconName.Clip }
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
                            +statusText(f, phase)
                        }
                    }
                    if (f.status == ComposerFile.Status.Uploading) {
                        val pct = ((phase?.progress ?: 0.0) * 100).toInt()
                        div {
                            className = cx("composer-file-bar", "composer-file-bar--busy".takeIf { phase?.processing == true })
                            role = role("progressbar")
                            ariaLabel = "Uploading ${f.name}"
                            if (phase?.processing != true) {
                                ariaValueNow = pct.toDouble()
                                ariaValueMin = 0.0
                                ariaValueMax = 100.0
                            }
                            div {
                                className = cx("composer-file-bar-fill")
                                val style = js("({})")
                                style.width = "${if (phase?.processing == true) 100 else pct}%"
                                asDynamic().style = style
                            }
                        }
                    }
                    if (f.status == ComposerFile.Status.Failed) {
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
                        onClick = { Attachments.remove(props.controller, f) }
                    }
                }
            }
            for (kb in knowledge) {
                val kbId = kb["id"].str ?: continue
                val kbName = kb["name"].str ?: "Knowledge"
                li {
                    key = react.Key("kb:$kbId")
                    className = cx("composer-file", "composer-file--kb")
                    asDynamic()["data-testid"] = "composer-knowledge"
                    div {
                        className = cx("composer-file-thumb")
                        Icon { name = IconName.Book }
                    }
                    div {
                        className = cx("composer-file-text")
                        span {
                            className = cx("composer-file-name", "truncate")
                            +kbName
                        }
                        span {
                            className = cx("composer-file-status")
                            +"Knowledge"
                        }
                    }
                    IconButton {
                        icon = IconName.Close
                        label = "Remove $kbName"
                        size = ButtonSize.Sm
                        testId = "composer-knowledge-remove"
                        onClick = {
                            props.controller.updateOptions { o -> o.copy(knowledge = o.knowledge.filterNot { it["id"].str == kbId }) }
                        }
                    }
                }
            }
        }
        props.warning?.let {
            div {
                className = cx("composer-warning")
                role = role("status")
                Icon { name = IconName.Alert }
                span { +it }
            }
        }
    }

/** The second line of an attachment: progress, reading, size, or the error. */
fun statusText(
    f: ComposerFile,
    phase: UploadPhase?,
): String =
    when (f.status) {
        ComposerFile.Status.Failed -> {
            f.error ?: "Upload failed"
        }

        ComposerFile.Status.Ready -> {
            if (f.size > 0) Format.bytes(f.size) else "Ready"
        }

        ComposerFile.Status.Uploading -> {
            when {
                phase?.processing == true -> "Reading…"
                else -> "Uploading ${((phase?.progress ?: 0.0) * 100).toInt()}%"
            }
        }
    }
