package atrium.features.composer

import atrium.core.format.Format
import atrium.core.server.ApiProblem
import atrium.core.server.File
import atrium.core.server.KnowledgeBase
import atrium.core.server.Prompt
import atrium.core.server.Server
import atrium.core.state.useStore
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Spinner
import atrium.core.ui.cx
import atrium.core.ui.id
import atrium.core.ui.role
import kotlinx.coroutines.delay
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useState

/** One row of the `/` or `#` list. */
sealed interface Suggestion {
    val key: String
    val label: String
    val detail: String?
    val icon: IconName
    val group: String
}

data class PromptSuggestion(
    val prompt: Prompt,
) : Suggestion {
    override val key get() = "p:${prompt.id}"
    override val label get() = "/${prompt.command}"
    override val detail get() = prompt.name.takeIf { it.isNotBlank() }
    override val icon get() = IconName.Prompt
    override val group get() = "Prompts"
}

data class KnowledgeSuggestion(
    val kb: KnowledgeBase,
) : Suggestion {
    override val key get() = "k:${kb.id}"
    override val label get() = kb.name.ifBlank { "Untitled" }
    override val detail
        get() =
            kb.description.takeIf { it.isNotBlank() }
                ?: kb.fileCount?.let { if (it == 1) "1 file" else "$it files" }
    override val icon get() = IconName.Book
    override val group get() = "Knowledge"
}

data class FileSuggestion(
    val file: File,
) : Suggestion {
    override val key get() = "f:${file.id}"
    override val label get() = file.name
    override val detail get() = Format.bytes(file.sizeBytes.toLong())
    override val icon get() = if (ComposerLogic.isImage(file.mediaType, label)) IconName.Image else IconName.Clip
    override val group get() = "Files"
}

data class PageSuggestion(
    val url: String,
) : Suggestion {
    override val key get() = "u:$url"
    override val label get() = url
    override val detail get() = "Attach this web page"
    override val icon get() = IconName.Globe
    override val group get() = "Web page"
}

data class SuggestState(
    val items: List<Suggestion> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

/**
 * The rows for the active trigger: prompts for `/`; for `#` a web page (when the query is an address), knowledge bases
 * (searched on the server: `q` needs 2 characters) and the user's recent files.
 */
fun useSuggestions(trigger: Trigger?): SuggestState {
    val kind = trigger?.kind
    val query = trigger?.query.orEmpty()
    val prompts = useStore(PromptCache)
    val files = useStore(FileCache)
    val (kbs, setKbs) = useState<List<KnowledgeBase>?>(null)
    val (kbError, setKbError) = useState<String?>(null)
    useEffect(kind) {
        when (kind) {
            Trigger.Kind.Prompt -> PromptCache.refresh()
            Trigger.Kind.Knowledge -> FileCache.refresh()
            null -> setKbs(null)
        }
    }
    useEffect(kind, query) {
        if (kind != Trigger.Kind.Knowledge) return@useEffect
        if (ComposerLogic.webAddress(query) != null) {
            setKbs(emptyList())
            return@useEffect
        }
        delay(150)
        try {
            val q = query.trim().takeIf { it.length >= 2 }
            setKbs(Server.knowledge.listKnowledgeBases(q = q, limit = 20).items)
            setKbError(null)
        } catch (e: ApiProblem) {
            setKbError(e.text)
        }
    }
    return when (kind) {
        null -> {
            SuggestState()
        }

        Trigger.Kind.Prompt -> {
            SuggestState(
                items = ComposerLogic.matchPrompts(prompts.items.orEmpty(), query).take(30).map { PromptSuggestion(it) },
                loading = prompts.items == null && prompts.error == null,
                error = prompts.error,
            )
        }

        Trigger.Kind.Knowledge -> {
            val page = ComposerLogic.webAddress(query)?.takeIf { Attachments.pagesAllowed() }
            if (page != null) {
                SuggestState(items = listOf(PageSuggestion(page)))
            } else {
                val fileRows =
                    if (Attachments.allowed()) {
                        files.items
                            .orEmpty()
                            .filter { ComposerLogic.matches(query, it.name) }
                            .take(12)
                            .map { FileSuggestion(it) }
                    } else {
                        emptyList()
                    }
                SuggestState(
                    items = kbs.orEmpty().take(12).map { KnowledgeSuggestion(it) } + fileRows,
                    loading = kbs == null || (files.items == null && files.error == null),
                    error = kbError ?: files.error,
                )
            }
        }
    }
}

external interface SuggestListProps : Props {
    var listId: String
    var kind: Trigger.Kind
    var state: SuggestState
    var active: Int
    var onPick: (Suggestion) -> Unit
    var onActive: (Int) -> Unit
}

/** Element id of the [index]th row (for `aria-activedescendant`). */
fun suggestionId(
    listId: String,
    index: Int,
): String = "$listId-$index"

/** The `/` and `#` list above the composer. The textarea keeps focus; it drives the active row. */
val SuggestList =
    FC<SuggestListProps>("SuggestList") { props ->
        val state = props.state
        val title = if (props.kind == Trigger.Kind.Prompt) "Prompts" else "Knowledge, files and pages"
        div {
            className = cx("composer-suggest")
            asDynamic()["data-testid"] = "composer-suggest"
            // Clicks on the list must not take focus from the textarea.
            onMouseDown = { it.preventDefault() }
            div {
                className = cx("composer-suggest-head")
                span { +title }
                if (state.loading) Spinner { small = true }
            }
            when {
                state.items.isEmpty() && state.error != null -> {
                    div {
                        className = cx("composer-suggest-empty")
                        role = role("status")
                        +state.error
                    }
                }

                state.items.isEmpty() && !state.loading -> {
                    div {
                        className = cx("composer-suggest-empty")
                        role = role("status")
                        +(
                            if (props.kind == Trigger.Kind.Prompt) {
                                "No prompts match. Add prompts in the workspace."
                            } else {
                                "No knowledge or files match. Type a web address to attach a page."
                            }
                        )
                    }
                }
            }
            div {
                id = id(props.listId)
                className = cx("composer-suggest-list")
                role = role("listbox")
                ariaLabel = title
                var index = 0
                for ((group, rows) in state.items.groupBy { it.group }) {
                    div {
                        key = react.Key(group)
                        role = role("group")
                        ariaLabel = group
                        if (props.kind == Trigger.Kind.Knowledge) {
                            div {
                                className = cx("composer-suggest-group")
                                ariaHidden = true
                                +group
                            }
                        }
                        for (row in rows) {
                            val i = index++
                            val selected = i == props.active
                            div {
                                key = react.Key(row.key)
                                id = id(suggestionId(props.listId, i))
                                role = role("option")
                                ariaSelected = selected
                                className = cx("composer-suggest-row", "composer-suggest-row--active".takeIf { selected })
                                asDynamic()["data-testid"] = "composer-suggest-row"
                                onMouseEnter = { props.onActive(i) }
                                onClick = { props.onPick(row) }
                                Icon { name = row.icon }
                                span {
                                    className = cx("composer-suggest-label", "truncate")
                                    +row.label
                                }
                                row.detail?.let {
                                    span {
                                        className = cx("composer-suggest-detail", "truncate")
                                        +it
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
