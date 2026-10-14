package atrium.features.notes

import atrium.core.i18n.t
import atrium.core.js.Clipboard
import atrium.core.js.browser
import atrium.core.server.ApiProblem
import atrium.core.server.NoteAssistCompleted
import atrium.core.server.NoteAssistDelta
import atrium.core.server.NoteAssistFailed
import atrium.core.server.NoteAssistStarted
import atrium.core.server.Server
import atrium.core.server.ServerJson
import atrium.core.session.ModelCatalog
import atrium.core.session.MySettings
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Spinner
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.cx
import atrium.core.ui.role
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.useEffect
import react.useRef
import react.useState

external interface AssistPanelProps : Props {
    var session: CollabSession
    var noteId: String
    var canWrite: Boolean

    /** The CodeMirror view (for the selection), or null while previewing. */
    var view: () -> dynamic
    var onClose: () -> Unit
}

/** What the panel is doing. */
private enum class AssistPhase { Idle, Streaming, Done, Failed }

/** The text the request was about, anchored so the suggestion lands in the right place after concurrent edits. */
private class AssistScope(
    val start: dynamic,
    val end: dynamic,
    val selected: Boolean,
)

private const val AUTO_MODEL = ""

/**
 * "Default model" lets the server choose (`notes.assistModelId`, else the caller's default chat model). Without a
 * default chat model of your own the server may have none (`notes.no_model`), so the model new chats start with is
 * preselected instead.
 */
private fun initialModel(): String =
    if (MySettings.value
            ?.defaultModelIds
            .orEmpty()
            .isNotEmpty()
    ) {
        AUTO_MODEL
    } else {
        ModelCatalog.defaultIds().firstOrNull() ?: AUTO_MODEL
    }

/**
 * AI help (rule 21, `POST /notes/{id}/assist`): pick an action, optionally a model, and the selection (or the whole
 * note) is sent; the suggestion streams in. The server never changes the note: writers can replace the selection or
 * insert the suggestion below it (a normal, undoable edit); anyone can copy it or discard it.
 */
val AssistPanel =
    FC<AssistPanelProps>("NotesAssistPanel") { props ->
        val catalog = useStore(ModelCatalog)
        val (choice, setChoice) = useState(AssistChoice.Improve)
        val (instruction, setInstruction) = useState("")
        val (language, setLanguage) = useState("")
        val (modelId, setModelId) = useState { initialModel() }
        val (phase, setPhase) = useState(AssistPhase.Idle)
        val (suggestion, setSuggestion) = useState("")
        val (failure, setFailure) = useState<String?>(null)
        val (invalid, setInvalid) = useState<String?>(null)
        val (usedModel, setUsedModel) = useState<String?>(null)
        val job = useRef<Job>(null)
        val scope = useRef<AssistScope>(null)

        // The selection the help is about: taken when the panel opens and whenever it changes in the editor (focus
        // moving into the panel must not lose it), kept as Yjs positions so concurrent edits don't shift it.
        fun pick(): AssistScope? {
            val view = props.view()
            if (view == null || view.hasFocus != true) return props.session.lastSelection?.let { (a, b) -> AssistScope(a, b, true) }
            val sel = view.state.selection.main
            val from = sel.from.unsafeCast<Int>()
            val to = sel.to.unsafeCast<Int>()
            return if (to > from) AssistScope(props.session.anchor(from), props.session.anchor(to), true) else null
        }
        val (picked, setPicked) = useState { pick() }

        useEffect(Unit) {
            val onSelection: (dynamic) -> Unit = {
                if (props.view()?.hasFocus == true) setPicked(pick())
            }
            browser.document.addEventListener("selectionchange", onSelection)
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                browser.document.removeEventListener("selectionchange", onSelection)
                job.current?.cancel()
            }
        }

        /** The picked range as it is now, or null for the whole note. */
        fun range(): Pair<Int, Int>? {
            val p = picked ?: return null
            val from = props.session.indexOf(p.start) ?: return null
            val to = props.session.indexOf(p.end) ?: return null
            return if (to > from) from to to else null
        }

        val range = range()

        fun ask() {
            val problem = NotesLogic.assistProblem(choice, instruction, language)
            setInvalid(problem)
            if (problem != null) return
            val s = props.session
            val text = s.text.toString()
            val (from, to) = range ?: (0 to text.length)
            scope.current = AssistScope(s.anchor(from), s.anchor(to), range != null)
            val request =
                NotesLogic.assistRequest(
                    choice,
                    if (range != null) text.substring(from, to) else "",
                    instruction,
                    language,
                    modelId.ifEmpty { null },
                )
            job.current?.cancel()
            setSuggestion("")
            setFailure(null)
            setUsedModel(null)
            setPhase(AssistPhase.Streaming)
            job.current =
                AppScope.launch {
                    var collected = ""
                    var ended = false
                    try {
                        val stream = Server.notes.assistNote(props.noteId, request)
                        try {
                            while (!ended) {
                                val ev = stream.next() ?: break
                                when (ev.event) {
                                    "assist.started" -> {
                                        setUsedModel(ServerJson.decodeFromString(NoteAssistStarted.serializer(), ev.data).modelId)
                                    }

                                    "assist.delta" -> {
                                        collected += ServerJson.decodeFromString(NoteAssistDelta.serializer(), ev.data).text
                                        setSuggestion(collected)
                                    }

                                    "assist.completed" -> {
                                        collected = ServerJson.decodeFromString(NoteAssistCompleted.serializer(), ev.data).text
                                        setSuggestion(collected)
                                        setPhase(AssistPhase.Done)
                                        ended = true
                                    }

                                    "assist.failed" -> {
                                        setFailure(ServerJson.decodeFromString(NoteAssistFailed.serializer(), ev.data).message)
                                        setPhase(AssistPhase.Failed)
                                        ended = true
                                    }
                                }
                            }
                        } finally {
                            stream.close()
                        }
                        if (!ended) setPhase(if (collected.isNotEmpty()) AssistPhase.Done else AssistPhase.Failed)
                    } catch (e: ApiProblem) {
                        setFailure(
                            when {
                                e.code == "notes.no_model" -> {
                                    t("notes.assist-no-model", "No model is set for AI help. Pick one above.")
                                }

                                e.fieldError("modelId") != null -> {
                                    t("notes.assist-model-not-allowed", "You can't use that model. Pick another one.")
                                }

                                e.code == ApiProblem.RATE_LIMITED -> {
                                    t(
                                        "notes.assist-limited",
                                        "Too many requests. Try again in {s} s.",
                                        "s" to (e.retryAfterSeconds ?: 30).toString(),
                                    )
                                }

                                else -> {
                                    e.text
                                }
                            },
                        )
                        setPhase(AssistPhase.Failed)
                    }
                }
        }

        fun stop() {
            job.current?.cancel()
            setPhase(if (suggestion.isNotEmpty()) AssistPhase.Done else AssistPhase.Idle)
        }

        fun discard() {
            job.current?.cancel()
            setSuggestion("")
            setFailure(null)
            setPhase(AssistPhase.Idle)
        }

        fun replace() {
            val sc = scope.current ?: return
            val s = props.session
            val from = s.indexOf(sc.start) ?: return
            val to = s.indexOf(sc.end) ?: s.text.length
            s.replaceRange(from, maxOf(from, to), suggestion)
            Toasts.show(t("notes.assist-applied", "Suggestion applied"), ToastKind.Ok)
            props.onClose()
        }

        fun insertBelow() {
            val sc = scope.current
            val s = props.session
            val pos = sc?.let { s.indexOf(it.end) } ?: s.text.length
            val before = s.text.toString().substring(0, pos)
            s.replaceRange(pos, pos, NotesLogic.insertion(suggestion, before, continuing = choice == AssistChoice.Continue))
            Toasts.show(t("notes.assist-inserted", "Suggestion inserted"), ToastKind.Ok)
            props.onClose()
        }

        val models =
            listOf(SelectOption(AUTO_MODEL, t("notes.assist-model-auto", "Default model"))) +
                catalog.models.map { SelectOption(it.id, it.name.ifBlank { it.id }) }

        section {
            className = cx("notes-assist")
            ariaLabel = t("notes.assist", "AI help")
            asDynamic()["data-testid"] = "notes-assist"
            div {
                className = cx("notes-assist-head")
                h2 {
                    className = cx("notes-assist-title")
                    +t("notes.assist", "AI help")
                }
                IconButton {
                    icon = IconName.Close
                    label = t("notes.assist-close", "Close AI help")
                    size = ButtonSize.Sm
                    testId = "notes-assist-close"
                    onClick = props.onClose
                }
            }
            form {
                className = cx("notes-assist-form")
                onSubmit = { e ->
                    e.preventDefault()
                    if (phase != AssistPhase.Streaming) ask()
                }
                div {
                    className = cx("notes-assist-fields")
                    SelectField {
                        label = t("notes.assist-action", "Action")
                        value = choice.name
                        options = AssistChoice.entries.map { SelectOption(it.name, it.label) }
                        inputId = "notes-assist-action"
                        onChange = {
                            setChoice(AssistChoice.valueOf(it))
                            setInvalid(null)
                        }
                    }
                    if (choice == AssistChoice.Translate) {
                        TextField {
                            label = t("notes.assist-language", "Into")
                            value = language
                            placeholder = t("notes.assist-language-ph", "German, fr, Japanese…")
                            inputId = "notes-assist-language"
                            error = invalid
                            onChange = {
                                setLanguage(it)
                                setInvalid(null)
                            }
                        }
                    }
                    if (choice == AssistChoice.Custom) {
                        TextField {
                            label = t("notes.assist-instruction", "Instruction")
                            value = instruction
                            placeholder = t("notes.assist-instruction-ph", "Turn this into a checklist")
                            inputId = "notes-assist-instruction"
                            error = invalid
                            onChange = {
                                setInstruction(it)
                                setInvalid(null)
                            }
                        }
                    }
                    SelectField {
                        label = t("notes.assist-model", "Model")
                        value = modelId
                        options = models
                        inputId = "notes-assist-model"
                        onChange = { setModelId(it) }
                    }
                }
                div {
                    className = cx("notes-assist-actions")
                    p {
                        className = cx("notes-assist-scope")
                        asDynamic()["data-testid"] = "notes-assist-scope"
                        +if (range != null) {
                            t(
                                "notes.assist-on-selection",
                                "Uses the selected text ({n} characters).",
                                "n" to (range.second - range.first).toString(),
                            )
                        } else {
                            t("notes.assist-on-note", "Uses the whole note. Select text first to work on part of it.")
                        }
                    }
                    // Distinct keys: one button turning into the other would animate between the two colours.
                    if (phase == AssistPhase.Streaming) {
                        Button {
                            key = react.Key("stop")
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            icon = IconName.Stop
                            testId = "notes-assist-stop"
                            onClick = ::stop
                            +t("notes.assist-stop", "Stop")
                        }
                    } else {
                        Button {
                            key = react.Key("ask")
                            variant = ButtonVariant.Primary
                            size = ButtonSize.Sm
                            icon = IconName.Spark
                            submit = true
                            testId = "notes-assist-ask"
                            +t("notes.assist-ask", "Ask")
                        }
                    }
                }
            }
            if (phase != AssistPhase.Idle) {
                div {
                    className = cx("notes-assist-result")
                    role = role("region")
                    ariaLabel = t("notes.assist-suggestion", "Suggestion")
                    asDynamic()["aria-live"] = "polite"
                    asDynamic()["aria-busy"] = (phase == AssistPhase.Streaming).toString()
                    asDynamic()["data-testid"] = "notes-assist-result"
                    asDynamic()["data-phase"] = phase.name.lowercase()
                    if (suggestion.isNotEmpty()) {
                        div {
                            className = cx("notes-assist-text")
                            asDynamic()["data-testid"] = "notes-assist-text"
                            +suggestion
                        }
                    } else if (phase == AssistPhase.Streaming) {
                        Spinner {
                            small = true
                            label = t("notes.assist-writing", "Writing a suggestion…")
                        }
                    }
                    failure?.let {
                        Notice {
                            kind = NoticeKind.Error
                            +it
                        }
                    }
                    usedModel?.let {
                        p {
                            className = cx("notes-assist-model")
                            +t("notes.assist-by", "Suggested by {model}", "model" to (ModelCatalog.byId(it)?.name ?: it))
                        }
                    }
                    if (phase == AssistPhase.Done && suggestion.isNotEmpty()) {
                        div {
                            className = cx("notes-assist-buttons")
                            if (props.canWrite && choice != AssistChoice.Continue) {
                                Button {
                                    variant = ButtonVariant.Primary
                                    size = ButtonSize.Sm
                                    icon = IconName.Check
                                    testId = "notes-assist-replace"
                                    onClick = ::replace
                                    +if (scope.current?.selected == true) {
                                        t("notes.assist-replace", "Replace selection")
                                    } else {
                                        t("notes.assist-replace-all", "Replace the text")
                                    }
                                }
                            }
                            if (props.canWrite) {
                                Button {
                                    variant = if (choice == AssistChoice.Continue) ButtonVariant.Primary else ButtonVariant.Secondary
                                    size = ButtonSize.Sm
                                    icon = IconName.Plus
                                    testId = "notes-assist-insert"
                                    onClick = ::insertBelow
                                    +if (choice ==
                                        AssistChoice.Continue
                                    ) {
                                        t("notes.assist-insert", "Insert")
                                    } else {
                                        t("notes.assist-insert-below", "Insert below")
                                    }
                                }
                            }
                            Button {
                                variant = ButtonVariant.Ghost
                                size = ButtonSize.Sm
                                icon = IconName.Copy
                                testId = "notes-assist-copy"
                                onClick = {
                                    AppScope.launch {
                                        if (Clipboard.copy(suggestion)) Toasts.show(t("notes.copied", "Copied"), ToastKind.Ok)
                                    }
                                }
                                +t("notes.copy", "Copy")
                            }
                            Button {
                                variant = ButtonVariant.Ghost
                                size = ButtonSize.Sm
                                icon = IconName.Close
                                testId = "notes-assist-discard"
                                onClick = ::discard
                                +t("notes.assist-discard", "Discard")
                            }
                        }
                    }
                }
            }
        }
    }
