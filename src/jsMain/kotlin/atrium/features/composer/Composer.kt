package atrium.features.composer

import atrium.app.Seams
import atrium.app.Shortcuts
import atrium.core.conversation.ComposerPlacement
import atrium.core.conversation.ComposerSlot
import atrium.core.conversation.ComposerView
import atrium.core.conversation.DraftController
import atrium.core.conversation.DraftExtension
import atrium.core.js.browser
import atrium.core.js.mediaMatches
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
import atrium.core.session.MySettings
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.state.useStoreSelect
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
import kotlin.js.Date
import kotlin.js.Promise

private const val INPUT_ID = "composer-input"
private const val SUGGEST_ID = "composer-suggest-list"
private const val HINT_ID = "composer-hint"

/**
 * The message composer (the `ComposerView` seam): the centred "Ask anything" bar on an empty chat and the docked bar
 * under a thread.
 *
 * - Multiline input that grows; Enter sends and Shift+Enter adds a line (Ctrl+Enter when "send with Enter" is off).
 * - Attach files with the button, by dropping them anywhere on the page, or by pasting; upload progress, the server
 *   reading documents, "Try again" and remove. `#` attaches knowledge bases, earlier files and web pages; `/` inserts
 *   a saved prompt with its variables filled.
 * - "Search the web" and "Run code" when the server, the user's rights and the model allow them; tools; the
 *   extension slots of other features.
 * - While a reply is written the send button becomes Stop.
 */
val Composer: ComposerView =
    FC("Composer") { props ->
        val controller = props.controller
        val draft = useStore(controller)
        val settings = useStore(MySettings)
        useStore(Auth)
        useStore(ModelCatalog)
        val reading = useStore(FileReading)
        val chatModels = useStoreSelect(Seams.conversationStore.state) { it.models }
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
        val model = ModelCatalog.byId(chatModels.firstOrNull() ?: ModelCatalog.defaultIds().firstOrNull())
        val gates = Gates(Auth.me?.features ?: Auth.instance?.features.orEmpty()) { Auth.can(it) }
        val switches = ComposerLogic.switches(gates, model)
        val canAttach = Attachments.allowed()
        val rawTrigger = if (focused && !disabled) ComposerLogic.findTrigger(draft.text, caret) else null
        val trigger = rawTrigger?.takeIf { it.start != dismissedAt }
        val suggestions = useSuggestions(trigger)
        val options = suggestions.items
        val activeRow = active.coerceIn(0, (options.size - 1).coerceAtLeast(0))
        val busyReading = Attachments.reading(draft.attachments, reading)
        val canSend = draft.canSend && !busyReading && !disabled

        fun extensions(slot: ComposerSlot): List<DraftExtension> = props.extensions.filter { it.slot == slot }

        // For extensions (dictation's "send after dictation"): the draft as it is when they call, not as rendered.
        fun sendNow() {
            val current = controller.value
            val ready = current.canSend && !Attachments.reading(current.attachments, FileReading.value)
            if (props.streaming || disabled || !ready) return
            props.onSend(current)
            controller.clearMessage()
        }

        fun ChildrenBuilder.renderSlot(slot: ComposerSlot) {
            for (ext in extensions(slot)) {
                ext.component {
                    key = react.Key(ext.id)
                    this.controller = controller
                    placement = props.placement
                    streaming = props.streaming
                    send = { sendNow() }
                }
            }
        }

        // Grow with the text (CSS caps the height; then it scrolls).
        useEffect(draft.text) {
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
        // The chat page mounts the composer again once the chat has loaded: never pull focus out of an open dialog.
        useEffect(props.autoFocus) {
            val activeEl: dynamic = browser.document.activeElement
            val inDialog = activeEl?.closest("[role=dialog]") != null
            if (props.autoFocus == true && !inDialog) textRef.current?.focus()
        }
        // Stop turns back into Send (a different button) when the reply ends: if Stop had the focus, the text field
        // gets it rather than the page losing it (keyboard users would have to start over from the top).
        val stopFocused = useRef(false)
        useEffect(props.streaming) {
            if (props.streaming || stopFocused.current != true) return@useEffect
            stopFocused.current = false
            val activeEl: dynamic = browser.document.activeElement
            if (activeEl == null || activeEl == browser.document.body) textRef.current?.focus()
        }
        useEffect(trigger?.kind, trigger?.query) { setActive(0) }
        useEffect(rawTrigger == null) { if (rawTrigger == null) setDismissedAt(-1) }
        // Drop switches the current model or server no longer offers.
        useEffect(switches.joinToString(",")) {
            val f = ComposerLogic.withoutStale(controller.value.features, switches)
            if (f != controller.value.features) controller.setFeatures { f }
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
            if (props.streaming || !canSend) return
            props.onSend(controller.value)
            controller.clearMessage()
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
                        val vars = promptVariables().toMutableMap()
                        if ("{{CLIPBOARD}}" in s.prompt.content) vars["{{CLIPBOARD}}"] = readClipboard()
                        val content = ComposerLogic.fillPrompt(s.prompt.content, vars)
                        replaceToken(t, content, ComposerLogic.firstPlaceholder(content))
                    }
                }

                is KnowledgeSuggestion -> {
                    Attachments.attachKnowledge(controller, s.kb)
                    replaceToken(t, "")
                }

                is FileSuggestion -> {
                    Attachments.attachFile(controller, s.file)
                    replaceToken(t, "")
                }

                is PageSuggestion -> {
                    Attachments.attachPage(controller, s.url)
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

        val sendWithEnter = settings?.sendWithEnter ?: true
        val touch = mediaMatches("(pointer: coarse)")
        val hint =
            when {
                !sendWithEnter -> "${Shortcuts.label("Mod+Enter")} to send, Enter for a new line."
                touch -> "Use the send button to send."
                else -> "Enter to send, Shift+Enter for a new line."
            } + " Type / for prompts, # for knowledge, files and web pages."
        val images = draft.attachments.any { it.isImage }
        val warning =
            when {
                images && model != null && !model.capabilities.vision -> "${model.name} can't see images: they will be left out."
                busyReading -> "Waiting for the server to read your files…"
                else -> null
            }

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
                    value = draft.text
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
                                val action = ComposerLogic.enterAction(sendWithEnter, e.shiftKey, e.ctrlKey || e.metaKey, touch)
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
                        this.switches = switches
                        this.model = model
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
                        className = cx("composer-send", "composer-send--ready".takeIf { canSend })
                        ariaLabel = "Send"
                        title = "Send"
                        this.disabled = !canSend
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
                    for (sw in switches) {
                        Chip {
                            key = react.Key(sw.name)
                            label = sw.label
                            icon = iconFor(sw)
                            pressed = ComposerLogic.isOn(sw, draft.features, model)
                            testId = "composer-chip-${sw.name}"
                            onClick = {
                                val on = ComposerLogic.isOn(sw, controller.value.features, model)
                                controller.setFeatures { ComposerLogic.set(it, sw, !on) }
                            }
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
                        this.model = model
                    }
                    renderSlot(ComposerSlot.Below)
                }
            }
            OptionsPanel {
                this.controller = controller
                open = optionsOpen && !centered
                onClose = { setOptionsOpen(false) }
                anchor = optionsAnchor.current
                this.switches = switches
                this.model = model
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

/** The values of the prompt variables the client fills (features/prompts.md rule 7), except the clipboard. */
fun promptVariables(): Map<String, String> {
    val now = Date()

    fun two(n: Int) = n.toString().padStart(2, '0')
    val date = "${now.getFullYear()}-${two(now.getMonth() + 1)}-${two(now.getDate())}"
    val time = "${two(now.getHours())}:${two(now.getMinutes())}"
    val zone = js("Intl.DateTimeFormat().resolvedOptions().timeZone").unsafeCast<String?>() ?: "UTC"
    val weekday = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")[now.getDay()]
    val me = Auth.me
    return mapOf(
        "{{USER_NAME}}" to (me?.name ?: ""),
        "{{USER_EMAIL}}" to (me?.email ?: ""),
        "{{USER_LANGUAGE}}" to (browser.navigator.language as String? ?: "en"),
        "{{USER_LOCATION}}" to "unknown",
        "{{CURRENT_DATE}}" to date,
        "{{CURRENT_TIME}}" to time,
        "{{CURRENT_DATETIME}}" to "$date $time $zone",
        "{{CURRENT_WEEKDAY}}" to weekday,
        "{{CURRENT_TIMEZONE}}" to zone,
    )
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
    var controller: DraftController
    var model: atrium.core.server.Model?
}

/** The centred composer's "Tools" chip (only when the user has tools to choose). */
private val ToolsChip =
    FC<ToolsChipProps>("ToolsChip") { props ->
        val tools = useStore(ToolCache)
        val draft = useStore(props.controller)
        val (open, setOpen) = useState(false)
        val anchor = useRef<HTMLDivElement>(null)
        useEffect(props.model?.id) { ToolCache.refresh(props.model?.id) }
        if (ComposerLogic.choosableTools(tools.items.orEmpty(), Auth.can("chat.tools")).isEmpty()) return@FC
        val count = draft.toolIds.size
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
            switches = emptyList()
            model = props.model
            onKnowledge = null
        }
    }
