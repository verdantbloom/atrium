package atrium.features.knowledge

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.KnowledgeBase
import atrium.core.server.KnowledgeSyncApplyRequest
import atrium.core.server.KnowledgeSyncApplyRequestMovesItem
import atrium.core.server.KnowledgeSyncPlan
import atrium.core.server.KnowledgeSyncPlanRequest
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
import react.ChildrenBuilder
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** Where a folder sync is. */
private sealed interface SyncPhase {
    data class Reading(
        val done: Int,
        val total: Int,
    ) : SyncPhase

    data class Review(
        val plan: KnowledgeSyncPlan,
    ) : SyncPhase

    data class Applying(
        val step: String,
    ) : SyncPhase

    data class Done(
        val summary: String,
        val failed: List<String>,
        val keptFolders: Int,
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
 * Sync a base with a folder on this computer (Rules 18–19): hidden files are skipped, each file is hashed (SHA-256)
 * and the server plans what changed; after review, missing folders are created (parents first), new and changed files
 * uploaded (3 at a time), then one `sync/apply` moves renamed files and removes old versions, deleted files and
 * empty folders.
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
            val wanted = files.filterNot { KnowledgeLogic.isHidden(it.relativePath) }
            setPhase(SyncPhase.Reading(0, wanted.size))
            try {
                val byKey = LinkedHashMap<Pair<String, String>, LocalFile>()
                val hashed =
                    wanted.mapIndexed { i, f ->
                        byKey[KnowledgeLogic.dirOf(f.relativePath, dropTop = true) to f.name] = f
                        val sum = FilePicking.sha256(f.file)
                        setPhase(SyncPhase.Reading(i + 1, wanted.size))
                        HashedFile(f.relativePath, f.size, sum)
                    }
                setLocal(byKey)
                val plan = Server.knowledge.planKnowledgeSync(kbId, KnowledgeSyncPlanRequest(KnowledgeLogic.manifest(hashed)))
                setPhase(SyncPhase.Review(plan))
            } catch (e: ApiProblem) {
                setPhase(SyncPhase.Failed(KnowledgeLogic.message(e)))
            } catch (e: Throwable) {
                setPhase(SyncPhase.Failed(e.message ?: t("knowledge.read-failed", "Couldn't read the folder.")))
            }
        }

        fun apply(plan: KnowledgeSyncPlan) {
            AppScope.launch {
                try {
                    setPhase(SyncPhase.Applying(t("knowledge.sync-folders", "Creating folders…")))
                    val folders = Server.knowledge.listKnowledgeFolders(kbId).items
                    val resolver = FolderResolver(kbId, null, folders, plan.folderIdsByPath)
                    for (path in plan.foldersToCreate) resolver.resolve(path)
                    val toSend = plan.added.map { it.path to it.name } + plan.modified.map { it.path to it.name }
                    setPhase(SyncPhase.Applying(t("knowledge.sync-uploading", "Uploading {n}…", "n" to KnowledgeLogic.files(toSend.size))))
                    val keyOf = LinkedHashMap<Pair<String, String>, String>()
                    val requests = ArrayList<Pair<Pair<String, String>, UploadRequest>>()
                    for (k in toSend) {
                        val f = local[k] ?: continue
                        requests += k to UploadRequest(f.blob, f.name, resolver.resolve(k.first))
                    }
                    val keys = KnowledgeUploads.enqueue(kbId, requests.map { it.second })
                    requests.zip(keys).forEach { (r, key) -> keyOf[r.first] = key }
                    val results = KnowledgeUploads.await(keys)
                    val ok = keyOf.filterValues { results[it] is UploadOutcome.Linked }.keys
                    setPhase(SyncPhase.Applying(t("knowledge.sync-cleaning", "Removing what's gone…")))
                    val moves = plan.moved.map { KnowledgeSyncApplyRequestMovesItem(it.fileId, resolver.resolve(it.path), it.name) }
                    val stale = plan.modified.filter { (it.path to it.name) in ok }.map { it.staleFileId }
                    val result =
                        Server.knowledge.applyKnowledgeSync(
                            kbId,
                            KnowledgeSyncApplyRequest(
                                moves = moves,
                                staleFileIds = stale,
                                deletedFileIds = plan.deleted.map { it.fileId },
                                removedFolderIds = plan.foldersToRemove.map { it.folderId },
                            ),
                        )
                    val added = plan.added.count { (it.path to it.name) in ok }
                    val failed = keyOf.keys.filter { it !in ok }.map { join(it.first, it.second) }
                    setPhase(SyncPhase.Done(KnowledgeLogic.applySummary(added, result), failed, result.skippedFolders.size))
                } catch (e: ApiProblem) {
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
            wide = true
            testId = "knowledge-sync-dialog"
            footer =
                Fragment.create {
                    when (ph) {
                        is SyncPhase.Review -> {
                            if (ph.plan.inSync) {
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
                                    variant = if (ph.plan.deleted.isEmpty()) ButtonVariant.Primary else ButtonVariant.Danger
                                    testId = "knowledge-sync-apply"
                                    onClick = { apply(ph.plan) }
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
                        val plan = ph.plan
                        p {
                            className = cx("knowledge-sync-summary")
                            asDynamic()["data-testid"] = "knowledge-sync-summary"
                            +KnowledgeLogic.planSummary(plan)
                        }
                        syncList(t("knowledge.sync-new", "New"), plan.added.map { join(it.path, it.name) }, IconName.Plus)
                        syncList(t("knowledge.sync-changed", "Changed"), plan.modified.map { join(it.path, it.name) }, IconName.Refresh)
                        syncList(
                            t("knowledge.sync-moved", "Moved or renamed"),
                            plan.moved.map {
                                "${join(it.fromPath, it.fromName)} → ${join(it.path, it.name)}"
                            },
                            IconName.Right,
                        )
                        syncList(
                            t("knowledge.sync-removed", "Removed from the knowledge base"),
                            plan.deleted.map { join(it.path, it.name) },
                            IconName.Trash,
                        )
                        syncList(
                            t("knowledge.sync-skipped", "Skipped"),
                            plan.skipped.map {
                                "${join(it.path, it.name)} (${skipReason(it.reason)})"
                            },
                            IconName.Alert,
                        )
                        syncList(
                            t("knowledge.sync-duplicates", "Same content as another file"),
                            plan.duplicates.map { join(it.path, it.name) },
                            IconName.Copy,
                        )
                        if (plan.deleted.isNotEmpty() || plan.foldersToRemove.isNotEmpty()) {
                            Notice {
                                kind = NoticeKind.Warn
                                span {
                                    asDynamic()["data-testid"] = "knowledge-sync-warning"
                                    +t(
                                        "knowledge.sync-warn",
                                        "Files and folders that aren't in “{name}” are removed from this knowledge base.",
                                        "name" to (folder ?: ""),
                                    )
                                }
                            }
                        }
                    }

                    is SyncPhase.Applying -> {
                        loadingRow(ph.step)
                    }

                    is SyncPhase.Done -> {
                        Notice {
                            kind = if (ph.failed.isNotEmpty()) NoticeKind.Warn else NoticeKind.Info
                            span {
                                asDynamic()["data-testid"] = "knowledge-sync-done"
                                +t("knowledge.sync-finished", "Synced: {summary}.", "summary" to ph.summary)
                                if (ph.keptFolders > 0) {
                                    +" "
                                    +t("knowledge.sync-kept", "{n} folders still hold files and were kept.", "n" to ph.keptFolders)
                                }
                            }
                        }
                        syncList(t("knowledge.sync-not-added", "Couldn't be added (see the uploads list)"), ph.failed, IconName.Alert)
                    }

                    is SyncPhase.Failed -> {
                        Notice {
                            kind = NoticeKind.Error
                            span {
                                asDynamic()["data-testid"] = "knowledge-sync-error"
                                +ph.error
                            }
                        }
                    }
                }
            }
        }
    }

private fun join(
    path: String,
    name: String,
): String = if (path.isEmpty()) name else "$path/$name"

private fun skipReason(code: String): String =
    when (code) {
        "extension_not_allowed" -> "type not allowed"
        "too_large" -> "too large"
        "empty" -> "empty"
        else -> code
    }

private fun ChildrenBuilder.syncList(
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
                +" ${names.size}"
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
