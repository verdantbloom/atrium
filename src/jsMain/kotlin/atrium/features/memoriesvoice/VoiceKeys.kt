package atrium.features.memoriesvoice

import atrium.app.Seams
import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.server.MessageRole
import atrium.core.server.MessageStatus
import atrium.core.ui.ToastKind
import atrium.core.ui.toast

/**
 * The reading shortcuts (rule 17: `readSelectionShortcut`, default Alt+Shift+R; `stopShortcut`, default Alt+Shift+S)
 * and "read new replies aloud" (`autoRead`). The keys are the user's own, so they are matched here rather than
 * registered as fixed app shortcuts; they work everywhere, also while typing (they need Alt, Ctrl or Meta).
 */
object VoiceKeys {
    private var keyListener: ((dynamic) -> Unit)? = null
    private var offConversation: (() -> Unit)? = null

    fun start() {
        stop()
        val listener: (dynamic) -> Unit = { e -> onKey(e) }
        keyListener = listener
        browser.document.addEventListener("keydown", listener, true)
        watchReplies()
    }

    fun stop() {
        keyListener?.let { browser.document.removeEventListener("keydown", it, true) }
        keyListener = null
        offConversation?.invoke()
        offConversation = null
    }

    private fun onKey(e: dynamic) {
        if (e.repeat == true) return
        val prefs = VoiceAccess.prefs
        val key = e.key as? String ?: return
        val code = e.code as? String ?: ""
        val ctrl = e.ctrlKey == true
        val alt = e.altKey == true
        val shift = e.shiftKey == true
        val meta = e.metaKey == true
        val read = KeyCombo.parse(prefs.readSelectionShortcut)
        val stopKeys = KeyCombo.parse(prefs.stopShortcut)
        // A shortcut field being edited takes the keys itself.
        if (browser.document.activeElement?.getAttribute("data-shortcut-field") != null) return
        when {
            stopKeys != null && stopKeys.matches(key, code, ctrl, alt, shift, meta) -> {
                if (SpeechPlayer.value.active) {
                    e.preventDefault()
                    SpeechPlayer.stop()
                }
            }

            read != null && read.matches(key, code, ctrl, alt, shift, meta) -> {
                if (!VoiceAccess.canListen()) return
                e.preventDefault()
                readSelection()
            }
        }
    }

    /** Read the text selected on the page (or in a field). */
    fun readSelection() {
        val text = selectedText()
        if (text.isBlank()) {
            toast(t("memories-voice.read.no-selection", "Select some text to read it aloud."), ToastKind.Info)
            return
        }
        SpeechPlayer.read(
            ReadRequest(
                "selection",
                text,
                speechChoice(
                    VoiceAccess.prefs,
                    null,
                    AudioSetup.value.config
                        ?.tts
                        ?.blendSupported ?: true,
                ),
            ),
        )
    }

    private fun selectedText(): String {
        val active = browser.document.activeElement
        if (active != null && (active.tagName == "TEXTAREA" || active.tagName == "INPUT")) {
            val start = active.selectionStart as? Int
            val end = active.selectionEnd as? Int
            if (start != null && end != null && end > start) return (active.value as String).substring(start, end)
        }
        return browser.window
            .getSelection()
            ?.toString()
            ?.unsafeCast<String>()
            .orEmpty()
    }

    /**
     * Auto-read: when a reply in the open chat finishes (it was being written and is now completed), read it, if the
     * user turned "Read new replies aloud" on. Replies loaded with the chat are not read.
     */
    private fun watchReplies() {
        val store = Seams.conversationStore.state
        var streaming = store.value.streamingIds
        offConversation =
            store.subscribe { st ->
                val before = streaming
                streaming = st.streamingIds
                val finished = before - streaming
                if (finished.isEmpty()) return@subscribe
                val prefs = VoiceAccess.prefs
                if (!prefs.autoRead || !VoiceAccess.canListen()) return@subscribe
                val reply =
                    st.messages.lastOrNull { m ->
                        m.id in finished && m.role == MessageRole.Assistant && m.status != MessageStatus.Failed &&
                            m.status != MessageStatus.Cancelled
                    } ?: return@subscribe
                if (spokenText(reply).isNotBlank()) readReply(reply, st.chatId)
            }
    }
}
