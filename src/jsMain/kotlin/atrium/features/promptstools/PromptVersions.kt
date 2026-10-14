package atrium.features.promptstools

import atrium.core.format.Format
import atrium.core.server.ApiProblem
import atrium.core.server.Pager
import atrium.core.server.Prompt
import atrium.core.server.PromptVersion
import atrium.core.server.Server
import atrium.core.server.ServerJson
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.cx
import atrium.core.ui.id
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.details
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.pre
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.summary
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useMemo
import react.useState

external interface PromptVersionsProps : Props {
    var prompt: Prompt
    var reloadKey: Int
    var writable: Boolean

    /** The prompt after a restore. */
    var onChanged: (Prompt) -> Unit

    /** Someone else changed the prompt (`412`): their version, if the answer carried it. */
    var onConflict: (Prompt?) -> Unit
}

/** The title of a version in the history. */
fun versionTitle(v: PromptVersion): String =
    v.note?.takeIf { it.isNotBlank() } ?: "Version of ${Format.dateTime(Format.epochSeconds(v.createdAt))}"

/**
 * A prompt's versions, newest first (features/prompts.md rules 2–4): which one is live, the text of each, make an
 * older one live again (restore), delete versions that are not live.
 */
val PromptVersions =
    FC<PromptVersionsProps>("PromptVersions") { props ->
        val prompt = props.prompt
        val pager =
            useMemo(prompt.id, props.reloadKey) {
                Pager({ c -> Server.prompts.listPromptVersions(prompt.id, cursor = c, limit = 20) }, key = { it.id })
            }
        useEffect(pager) { pager.reload() }
        val list = useStore(pager)
        val (busy, setBusy) = useState<String?>(null)
        val (deleting, setDeleting) = useState<PromptVersion?>(null)

        fun restore(v: PromptVersion) {
            setBusy(v.id)
            AppScope.launch {
                try {
                    props.onChanged(Server.prompts.restorePromptVersion(prompt.id, v.id, ifMatch = prompt.version))
                    Toasts.show("\"${versionTitle(v)}\" is live again", ToastKind.Ok)
                } catch (e: ApiProblem) {
                    when (e.code) {
                        ApiProblem.VERSION_MISMATCH -> {
                            props.onConflict(
                                e.current?.let { runCatching { ServerJson.decodeFromJsonElement(Prompt.serializer(), it) }.getOrNull() },
                            )
                        }

                        "prompts.command_taken" -> {
                            Toasts.show(
                                "Can't restore it: /${v.command} is now used by another prompt of the owner.",
                                ToastKind.Error,
                            )
                        }

                        else -> {
                            Toasts.show(problemText(e, "restore versions"), ToastKind.Error)
                        }
                    }
                } finally {
                    setBusy(null)
                }
            }
        }

        section {
            className = cx("prompts-tools-history")
            asDynamic()["data-testid"] = "prompt-history"
            ariaLabelledBy = id("prompt-history-title")
            h2 {
                id = id("prompt-history-title")
                className = cx("prompts-tools-section-title")
                +"Versions"
            }
            when {
                list.error != null && list.items.isEmpty() -> {
                    LoadFailed {
                        message = "Couldn't load the versions: ${problemText(list.error, "see the versions")}"
                        onRetry = { pager.reload() }
                    }
                }

                !list.loaded -> {
                    Skeleton { lines = 2 }
                }

                else -> {
                    ul {
                        className = cx("prompts-tools-versions")
                        for (v in list.items) {
                            val live = v.id == prompt.liveVersionId
                            li {
                                key = react.Key(v.id)
                                className = cx("prompts-tools-version", "prompts-tools-version--live".takeIf { live })
                                asDynamic()["data-testid"] = "prompt-version"
                                div {
                                    className = cx("prompts-tools-version-head")
                                    span {
                                        className = cx("prompts-tools-version-title")
                                        +versionTitle(v)
                                    }
                                    if (live) {
                                        Tag {
                                            tone = TagTone.Ok
                                            +"Live"
                                        }
                                    }
                                    span {
                                        className = cx("prompts-tools-muted")
                                        +"${v.author.name} · ${Format.dateTime(Format.epochSeconds(v.createdAt))}"
                                    }
                                }
                                details {
                                    className = cx("prompts-tools-version-body")
                                    summary { +"Show /${v.command} · ${v.name}" }
                                    pre { +v.content }
                                }
                                if (props.writable && !live) {
                                    div {
                                        className = cx("prompts-tools-actions")
                                        Button {
                                            variant = ButtonVariant.Secondary
                                            size = ButtonSize.Sm
                                            icon = IconName.Refresh
                                            loading = busy == v.id
                                            ariaLabel = "Restore \"${versionTitle(v)}\""
                                            testId = "prompt-version-restore"
                                            onClick = { restore(v) }
                                            +"Restore"
                                        }
                                        Button {
                                            variant = ButtonVariant.Ghost
                                            size = ButtonSize.Sm
                                            icon = IconName.Trash
                                            ariaLabel = "Delete \"${versionTitle(v)}\""
                                            testId = "prompt-version-delete"
                                            onClick = { setDeleting(v) }
                                            +"Delete"
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (list.items.size == 1) {
                        p {
                            className = cx("prompts-tools-hint")
                            +"Saving a change to the command, name or text adds a version here."
                        }
                    }
                    if (list.hasMore) {
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            loading = list.loading
                            onClick = { pager.loadMore() }
                            +"Show older versions"
                        }
                    }
                }
            }
        }

        ConfirmDialog {
            open = deleting != null
            title = "Delete version?"
            message = "\"${deleting?.let { versionTitle(it) }}\" will be removed from the history. The live prompt doesn't change."
            confirmLabel = "Delete version"
            danger = true
            this.busy = busy != null
            onCancel = { setDeleting(null) }
            onConfirm = {
                val v = deleting
                if (v != null && busy == null) {
                    setBusy(v.id)
                    AppScope.launch {
                        try {
                            Server.prompts.deletePromptVersion(prompt.id, v.id)
                            pager.edit { items -> items.filterNot { it.id == v.id } }
                            Toasts.show("Version deleted", ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            Toasts.show(
                                if (e.code == "prompts.version_live") {
                                    "That version is live now, so it can't be deleted."
                                } else {
                                    problemText(e, "delete versions")
                                },
                                ToastKind.Error,
                            )
                            pager.reload()
                        } finally {
                            setDeleting(null)
                            setBusy(null)
                        }
                    }
                }
            }
        }
    }
