package atrium.features.composer

import atrium.app.Seams
import atrium.app.Shortcuts
import atrium.core.api.str
import atrium.core.auth.Session
import atrium.core.config.Config
import atrium.core.config.Models
import atrium.core.js.browser
import atrium.core.js.mediaMatches
import atrium.core.seams.ComposerComponent
import atrium.core.seams.ComposerController
import atrium.core.seams.ComposerExtension
import atrium.core.seams.ComposerFile
import atrium.core.seams.ComposerPlacement
import atrium.core.seams.ComposerProps
import atrium.core.seams.ComposerSlot
import atrium.core.seams.SendOptions
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.state.useStoreSelect
import atrium.core.streaming.CompletionRequest
import atrium.core.ui.Chip
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.cx
import atrium.core.ui.id
import atrium.core.ui.portal
import atrium.core.ui.role
import kotlinx.coroutines.await
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import react.ChildrenBuilder
import react.FC
import react.create
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.textarea
import react.useEffect
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLDivElement
import web.html.HTMLInputElement
import web.html.HTMLTextAreaElement
import web.html.InputType
import kotlin.js.Promise

private const val INPUT_ID = "composer-input"
private const val SUGGEST_ID = "composer-suggest-list"
private const val HINT_ID = "composer-hint"

/**
 * The message composer: the centred "Ask anything" bar on an empty chat and the docked bar under a thread.
 *
 * - Multiline input that grows; Enter sends and Shift+Enter adds a line (Ctrl+Enter with `ui.ctrlEnterToSend`).
 * - Attach files with the button, by dropping them anywhere on the page, or by pasting; upload progress, reading
 *   status, "Try again" and remove.
 * - `#` picks knowledge bases and files, `/` inserts a saved prompt.
 * - Feature toggles (web search, code) when the server and the model allow them, tools, and the extension slots.
 * - While a reply streams the send button becomes Stop.
 */
val Composer: ComposerComponent =
    FC("Composer") { props ->
        val controller = props.controller
        val state = useStore(controller)
        val prefs = useStore(ComposerPrefs)
        val config = useStore(Config)
        val user = useStoreSelect(Session) { it.user }
        val chatModels = useStoreSelect(Seams.chatStore.state) { it.models }
        val chatId = useStoreSelect(Seams.chatStore.state) { it.chatId }
        useStore(Models)
        val textRef = useRef<HTMLTextAreaElement>(null)
        val fileRef = useRef<HTMLInputElement>(null)
        val optionsAnchor = useRef<HTMLDivElement>(null)
        val pendingSelection = useRef<IntRange>(null)
        val (caret, setCaret) = useState(0)
        val (focused, setFocused) = useState(false)
        val (dismissedAt, setDismissedAt) = useState(-1)
        val (active, setActive) = useState(0)
        val (optionsOpen, setOptionsOpen) = useState(false)
        val (dragging, setDragging) = useState(false)

        val centered = props.placement == ComposerPlacement.Centered
        val disabled = props.disabled == true
        val model = Models.byId(chatModels.firstOrNull() ?: Models.defaultIds().firstOrNull())
        val toggles = ComposerLogic.featureToggles(config, user, model)
        val canAttach = user?.can("chat", "file_upload") == true
        val rawTrigger = if (focused && !disabled) ComposerLogic.findTrigger(state.text, caret) else null
        val trigger = rawTrigger?.takeIf { it.start != dismissedAt }
        val suggestions = useSuggestions(trigger)
        val options = suggestions.items
        val activeRow = active.coerceIn(0, (options.size - 1).coerceAtLeast(0))

        fun extensions(slot: ComposerSlot): List<ComposerExtension> = props.extensions.filter { it.slot == slot }

        fun ChildrenBuilder.renderSlot(slot: ComposerSlot) {
            for (ext in extensions(slot)) {
                ext.component {
                    key = react.Key(ext.id)
                    this.controller = controller
                    placement = props.placement
                    streaming = props.streaming
                }
            }
        }

        // Grow with the text (CSS caps the height; then it scrolls).
        useEffect(state.text) {
            val el = textRef.current.asDynamic() ?: return@useEffect
            el.style.height = "auto"
            el.style.height = "${el.scrollHeight}px"
            val sel = pendingSelection.current
            if (sel != null) {
                pendingSelection.current = null
                el.focus()
                el.setSelectionRange(sel.first, sel.last + 1)
                setCaret(sel.last + 1)
            }
        }
        // A new chat gets its own URL after the first message, and the page (with a new controller) mounts again:
        // keep the switched-on features and tools.
        useEffect(chatId) {
            if (chatId == null) return@useEffect
            val carried = CarryOver.take(controller) ?: return@useEffect
            controller.updateOptions { o ->
                if (o.features.isEmpty() && o.toolIds.isEmpty()) o.copy(features = carried.features, toolIds = carried.toolIds) else o
            }
        }
        // The chat page mounts the composer again once the chat has loaded: never pull focus out of an open dialog
        // (Ctrl+K pressed while the chat was loading).
        useEffect(props.autoFocus) {
            val active: dynamic = browser.document.activeElement
            val inDialog = active?.closest("[role=dialog]") != null
            if (props.autoFocus == true && !inDialog) textRef.current?.focus()
        }
        // Stop turns back into Send (a different button) when the reply ends: if Stop had the focus, the text field
        // gets it rather than the page losing it (keyboard users would have to start over from the top).
        val stopFocused = useRef(false)
        useEffect(props.streaming) {
            if (props.streaming || stopFocused.current != true) return@useEffect
            stopFocused.current = false
            val active: dynamic = browser.document.activeElement
            if (active == null || active == browser.document.body) textRef.current?.focus()
        }
        useEffect(trigger?.kind, trigger?.query) { setActive(0) }
        useEffect(rawTrigger == null) { if (rawTrigger == null) setDismissedAt(-1) }
        // Drop managed feature flags the current model or server no longer offers.
        val offered = toggles.map { it.feature }.toSet()
        useEffect(offered.sorted().joinToString(",")) {
            val stale = state.options.features.filter { it in ComposerLogic.managedFeatures && it !in offered }
            stale.forEach { controller.setFeature(it, false) }
        }
        // Files dropped anywhere on the page while the composer is shown.
        useEffect(canAttach, controller) {
            var depth = 0
            val doc = browser.document
            val enter: (dynamic) -> Unit = { e ->
                if (Attachments.dragHasFiles(e)) {
                    e.preventDefault()
                    depth++
                    setDragging(true)
                }
            }
            val over: (dynamic) -> Unit = { e ->
                if (Attachments.dragHasFiles(e)) {
                    e.preventDefault()
                    e.dataTransfer.dropEffect = if (canAttach) "copy" else "none"
                }
            }
            val leave: (dynamic) -> Unit = { e ->
                if (Attachments.dragHasFiles(e)) {
                    depth = (depth - 1).coerceAtLeast(0)
                    if (depth == 0) setDragging(false)
                }
            }
            val drop: (dynamic) -> Unit = { e ->
                if (Attachments.dragHasFiles(e)) {
                    e.preventDefault()
                    depth = 0
                    setDragging(false)
                    Attachments.attach(controller, Attachments.filesOf(e.dataTransfer))
                }
            }
            doc.addEventListener("dragenter", enter)
            doc.addEventListener("dragover", over)
            doc.addEventListener("dragleave", leave)
            doc.addEventListener("drop", drop)
            try {
                awaitCancellation()
            } finally {
                doc.removeEventListener("dragenter", enter)
                doc.removeEventListener("dragover", over)
                doc.removeEventListener("dragleave", leave)
                doc.removeEventListener("drop", drop)
            }
        }

        fun syncCaret() {
            val el = textRef.current ?: return
            setCaret(el.selectionStart)
        }

        fun send() {
            if (props.streaming || disabled || !state.canSend) return
            val submission = controller.submission()
            val chat = Seams.chatStore.state.value
            CarryOver.keep(submission.options.takeIf { chat.chatId == null && !chat.temporary }, controller)
            props.onSend(submission.copy(files = submission.files.filter { it.status == ComposerFile.Status.Ready }))
            controller.clearDraft()
            controller.updateOptions { it.copy(knowledge = emptyList()) }
        }

        /** Replace the trigger token and put the caret (or a selection) at [select] (default: after the insertion). */
        fun replaceToken(
            t: Trigger,
            replacement: String,
            select: IntRange? = null,
        ) {
            val (text, after) = ComposerLogic.replaceTrigger(controller.value.text, t, replacement)
            pendingSelection.current = select?.let { (it.first + t.start)..(it.last + t.start) } ?: (after until after)
            controller.setText(text)
        }

        fun pick(s: Suggestion) {
            val t = trigger ?: return
            when (s) {
                is PromptSuggestion -> {
                    AppScope.launch {
                        val vars = CompletionRequest.variables(user).toMutableMap()
                        if ("{{CLIPBOARD}}" in s.prompt.content) vars["{{CLIPBOARD}}"] = readClipboard()
                        val content = ComposerLogic.fillPrompt(s.prompt.content, vars)
                        replaceToken(t, content, ComposerLogic.firstPlaceholder(content))
                    }
                }

                is KnowledgeSuggestion -> {
                    val record = ComposerLogic.knowledgeRecord(s.kb)
                    controller.updateOptions { o ->
                        if (o.knowledge.any { it["id"].str == s.kb.id }) o else o.copy(knowledge = o.knowledge + record)
                    }
                    replaceToken(t, "")
                }

                is FileSuggestion -> {
                    Attachments.attachExisting(controller, s.file)
                    replaceToken(t, "")
                }
            }
        }

        /** Start a `#` token at the caret (the "Use knowledge" chip and the options panel). */
        fun startKnowledge() {
            val el = textRef.current ?: return
            val text = controller.value.text
            val at = el.selectionStart.coerceIn(0, text.length)
            val prefix = if (at > 0 && !text[at - 1].isWhitespace()) " #" else "#"
            pendingSelection.current = (at + prefix.length) until (at + prefix.length)
            controller.setText(text.substring(0, at) + prefix + text.substring(at))
        }

        val touch = mediaMatches("(pointer: coarse)")
        val hint =
            when {
                prefs.ctrlEnterToSend -> "${Shortcuts.label("Mod+Enter")} to send, Enter for a new line."
                touch -> "Use the send button to send."
                else -> "Enter to send, Shift+Enter for a new line."
            } + " Type / for prompts, # for knowledge and files."
        val images = state.files.any { it.type == "image" }
        val warning =
            if (images && model != null && !ComposerLogic.capable(model, "vision")) "${model.name} can't read images." else null

        div {
            className = cx("composer", "composer--${if (centered) "centered" else "docked"}", "composer--disabled".takeIf { disabled })
            if (extensions(ComposerSlot.Above).isNotEmpty()) {
                div {
                    className = cx("composer-above")
                    renderSlot(ComposerSlot.Above)
                }
            }
            AttachmentList {
                this.controller = controller
                this.warning = warning
            }
            form {
                className = cx("composer-box")
                asDynamic()["data-testid"] = "composer"
                onSubmit = { e ->
                    e.preventDefault()
                    send()
                }
                // Always rendered, so the textarea after it keeps its identity (and focus) when the list opens.
                div {
                    className = cx("composer-suggest-slot")
                    if (trigger != null) {
                        SuggestList {
                            listId = SUGGEST_ID
                            kind = trigger.kind
                            this.state = suggestions
                            this.active = activeRow
                            onActive = { setActive(it) }
                            onPick = { pick(it) }
                        }
                    }
                }
                div {
                    this.ref = optionsAnchor
                    className = cx("composer-lead")
                    if (canAttach) {
                        IconButton {
                            icon = IconName.Clip
                            label = "Attach files"
                            testId = "composer-attach"
                            this.disabled = disabled
                            onClick = { fileRef.current?.click() }
                        }
                    }
                    if (!centered) {
                        IconButton {
                            icon = IconName.Sliders
                            label = "Tools and features"
                            testId = "composer-options-btn"
                            hasPopup = true
                            expanded = optionsOpen
                            this.disabled = disabled
                            onClick = { setOptionsOpen(!optionsOpen) }
                        }
                    }
                    renderSlot(ComposerSlot.Leading)
                }
                input {
                    this.ref = fileRef
                    type = "file".unsafeCast<InputType>()
                    multiple = true
                    asDynamic().hidden = true
                    tabIndex = -1
                    ariaHidden = true
                    asDynamic()["data-testid"] = "composer-file-input"
                    onChange = { e ->
                        val el = e.target.asDynamic()
                        Attachments.attach(controller, Attachments.filesOf(el))
                        el.value = ""
                    }
                }
                label {
                    className = cx("sr-only")
                    htmlFor = id(INPUT_ID)
                    +"Message"
                }
                textarea {
                    this.ref = textRef
                    id = id(INPUT_ID)
                    rows = 1
                    placeholder = props.placeholder ?: "Ask anything…"
                    value = state.text
                    this.disabled = disabled
                    asDynamic()["data-testid"] = "composer-input"
                    asDynamic()["aria-describedby"] = HINT_ID
                    if (trigger != null) {
                        ariaAutoComplete = "list".unsafeCast<react.dom.aria.AriaAutoComplete>()
                        asDynamic()["aria-controls"] = SUGGEST_ID
                        if (options.isNotEmpty()) ariaActiveDescendant = id(suggestionId(SUGGEST_ID, activeRow))
                    }
                    onChange = { e ->
                        controller.setText(e.target.value)
                        setCaret(e.target.selectionStart)
                    }
                    onSelect = { syncCaret() }
                    onClick = { syncCaret() }
                    onFocus = {
                        setFocused(true)
                        syncCaret()
                    }
                    onBlur = { setFocused(false) }
                    onPaste = { e ->
                        val files = Attachments.filesOf(e.clipboardData)
                        if (files.isNotEmpty()) {
                            e.preventDefault()
                            Attachments.attach(controller, files)
                        }
                    }
                    onKeyDown = { e ->
                        val composing = e.asDynamic().nativeEvent.isComposing == true || e.asDynamic().keyCode == 229
                        val open = trigger != null
                        when {
                            composing -> {}

                            open && options.isNotEmpty() && e.key == "ArrowDown" -> {
                                e.preventDefault()
                                setActive((activeRow + 1) % options.size)
                            }

                            open && options.isNotEmpty() && e.key == "ArrowUp" -> {
                                e.preventDefault()
                                setActive(if (activeRow <= 0) options.size - 1 else activeRow - 1)
                            }

                            open && options.isNotEmpty() && (e.key == "Enter" || e.key == "Tab") && !e.shiftKey -> {
                                e.preventDefault()
                                pick(options[activeRow])
                            }

                            open && e.key == "Escape" -> {
                                e.preventDefault()
                                e.stopPropagation()
                                setDismissedAt(trigger.start)
                            }

                            e.key == "Enter" -> {
                                val action = ComposerLogic.enterAction(prefs.ctrlEnterToSend, e.shiftKey, e.ctrlKey || e.metaKey, touch)
                                if (action == ComposerLogic.EnterAction.Send) {
                                    e.preventDefault()
                                    send()
                                }
                            }
                        }
                    }
                }
                if (!centered) {
                    ActiveTags {
                        this.controller = controller
                        this.toggles = toggles
                    }
                }
                renderSlot(ComposerSlot.Trailing)
                if (props.streaming) {
                    button {
                        type = "button".unsafeCast<ButtonType>()
                        className = cx("composer-send", "composer-send--stop")
                        ariaLabel = "Stop"
                        title = "Stop"
                        asDynamic()["data-testid"] = "composer-stop"
                        onClick = { props.onStop?.invoke() }
                        onFocus = { stopFocused.current = true }
                        Icon { name = IconName.Stop }
                    }
                } else {
                    button {
                        type = "submit".unsafeCast<ButtonType>()
                        className = cx("composer-send", "composer-send--ready".takeIf { state.canSend && !disabled })
                        ariaLabel = "Send"
                        title = "Send"
                        this.disabled = !state.canSend || disabled
                        asDynamic()["data-testid"] = "composer-send"
                        Icon { name = IconName.Up }
                    }
                }
            }
            p {
                id = id(HINT_ID)
                className = cx("sr-only")
                +hint
            }
            span {
                className = cx("sr-only")
                role = role("status")
                if (trigger != null && !suggestions.loading) {
                    +(if (options.isEmpty()) "No suggestions" else "${options.size} suggestions. Use the arrow keys and Enter.")
                }
            }
            if (centered) {
                div {
                    className = cx("composer-below")
                    for (t in toggles) {
                        Chip {
                            key = react.Key(t.feature)
                            label = t.label
                            icon = iconFor(t.feature)
                            pressed = t.feature in state.options.features
                            testId = "composer-chip-${t.feature}"
                            onClick = { controller.toggleFeature(t.feature) }
                        }
                    }
                    Chip {
                        label = "Use knowledge"
                        icon = IconName.Book
                        testId = "composer-chip-knowledge"
                        onClick = { startKnowledge() }
                    }
                    ToolsChip {
                        this.controller = controller
                    }
                    renderSlot(ComposerSlot.Below)
                }
            }
            OptionsPanel {
                this.controller = controller
                open = optionsOpen && !centered
                onClose = { setOptionsOpen(false) }
                anchor = optionsAnchor.current
                this.toggles = toggles
                onKnowledge = { startKnowledge() }
            }
            if (dragging) {
                +portal(
                    div.create {
                        className = cx("composer-drop")
                        asDynamic()["data-testid"] = "composer-drop"
                        ariaHidden = true
                        div {
                            className = cx("composer-drop-card")
                            Icon { name = IconName.Upload }
                            span { +(if (canAttach) "Drop files to attach" else "You can't attach files") }
                        }
                    },
                )
            }
        }
    }

/** The options of the first message of a new chat, for the composer that mounts on the chat's new URL. */
private object CarryOver {
    private var options: SendOptions? = null
    private var source: ComposerController? = null
    private var at = 0.0

    fun keep(
        value: SendOptions?,
        from: ComposerController,
    ) {
        options = value
        source = from
        at = kotlin.js.Date.now()
    }

    /** The kept options for another controller than the one that sent them (then they are used up). */
    fun take(to: ComposerController): SendOptions? {
        if (to === source) return null
        val v = options?.takeIf { kotlin.js.Date.now() - at < 60_000 }
        options = null
        source = null
        return v
    }
}

private suspend fun readClipboard(): String =
    try {
        browser.navigator.clipboard
            .readText()
            .unsafeCast<Promise<String>>()
            .await()
    } catch (_: Throwable) {
        ""
    }

external interface ToolsChipProps : react.Props {
    var controller: ComposerController
}

/** The centred composer's "Tools" chip (only when the user has tools). */
private val ToolsChip =
    FC<ToolsChipProps>("ToolsChip") { props ->
        val tools = useStore(ToolCache)
        val state = useStore(props.controller)
        val (open, setOpen) = useState(false)
        val anchor = useRef<HTMLDivElement>(null)
        if (tools.items.isNullOrEmpty()) return@FC
        val count = state.options.toolIds.size
        div {
            this.ref = anchor
            className = cx("composer-chip-wrap")
            Chip {
                label = if (count > 0) "Tools · $count" else "Tools"
                icon = IconName.Plug
                pressed = count > 0
                testId = "composer-chip-tools"
                onClick = { setOpen(!open) }
            }
        }
        OptionsPanel {
            controller = props.controller
            this.open = open
            onClose = { setOpen(false) }
            this.anchor = anchor.current
            toggles = emptyList()
            onKnowledge = null
        }
    }
