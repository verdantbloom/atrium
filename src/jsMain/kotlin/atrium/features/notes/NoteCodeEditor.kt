package atrium.features.notes

import atrium.core.js.CodeMirrorModules
import atrium.core.js.Lazy
import atrium.core.ui.cx
import kotlinx.coroutines.await
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.useEffect
import react.useRef
import web.html.HTMLDivElement
import kotlin.js.Promise

external interface NoteCodeEditorProps : Props {
    var session: CollabSession

    /** Read-only for people without edit access. */
    var readOnly: Boolean

    /** Called with the view once it exists (focus, tests). */
    var onReady: ((dynamic) -> Unit)?
}

/**
 * The note's text editor: CodeMirror 6 with markdown highlighting in Atrium's theme, bound to the session's shared
 * Yjs text (`y-codemirror.next`), so edits, cursors and names of other people show up live. Undo/redo only undo your
 * own edits. Loaded lazily (CodeMirror is its own chunk).
 */
val NoteCodeEditor =
    FC<NoteCodeEditorProps>("NoteCodeEditor") { props ->
        val host = useRef<HTMLDivElement>(null)
        val viewRef = useRef<dynamic>(null)
        useEffect(props.session, props.readOnly) {
            val cm = Lazy.codeMirror()
            val highlight = importLezerHighlight().await()
            val parent = host.current ?: return@useEffect
            val view = createView(cm, highlight, props.session, props.readOnly, parent)
            viewRef.current = view
            props.onReady?.invoke(view)
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                viewRef.current = null
                view.destroy()
            }
        }
        div {
            ref = host
            className = cx("notes-cm")
            asDynamic()["data-testid"] = "notes-editor"
            // Focus leaving the editor: remember the selection before the click elsewhere collapses it.
            onBlur = {
                val v = viewRef.current
                if (v != null) {
                    val sel = v.state.selection.main
                    props.session.rememberSelection(sel.from.unsafeCast<Int>(), sel.to.unsafeCast<Int>())
                }
            }
        }
    }

private fun createView(
    cm: CodeMirrorModules,
    highlight: dynamic,
    session: CollabSession,
    readOnly: Boolean,
    parent: HTMLDivElement,
): dynamic {
    val view = cm.view
    val state = cm.state
    val y = session.text
    val yUndo = session.undoManager()
    val keys =
        js("[]")
            .concat(cm.yCodeMirror.yUndoManagerKeymap)
            .concat(cm.langMarkdown.markdownKeymap)
            .concat(cm.commands.defaultKeymap)
    val collabOptions = js("({})")
    collabOptions.undoManager = yUndo
    val contentAttrs = js("({})")
    contentAttrs["aria-label"] = "Note text"
    contentAttrs["data-testid"] = "notes-editor-content"
    val extensions =
        arrayOf(
            view.drawSelection(),
            view.dropCursor(),
            view.EditorView.lineWrapping,
            view.placeholder(if (readOnly) "This note is empty." else "Start writing. Markdown works here."),
            view.keymap.of(keys),
            cm.langMarkdown.markdown(),
            cm.language.syntaxHighlighting(highlightStyle(cm, highlight)),
            cm.yCodeMirror.yCollab(y, session.awareness, collabOptions),
            state.EditorState.readOnly.of(readOnly),
            view.EditorView.editable.of(!readOnly),
            view.EditorView.contentAttributes.of(contentAttrs),
            theme(cm),
        )
    val config = js("({})")
    config.doc = y.toString()
    config.extensions = extensions
    val editorState = state.EditorState.create(config)
    val viewConfig = js("({})")
    viewConfig.state = editorState
    viewConfig.parent = parent
    val ctor = view.EditorView
    return js("new ctor(viewConfig)")
}

/** Markdown tokens get our classes (styled with the tokens in notes.css), not colours. */
private fun highlightStyle(
    cm: CodeMirrorModules,
    highlight: dynamic,
): dynamic {
    val tags = highlight.tags

    fun rule(
        tag: dynamic,
        cls: String,
    ): dynamic {
        val r = js("({})")
        r.tag = tag
        r["class"] = cls
        return r
    }
    val rules =
        arrayOf(
            rule(tags.heading, "notes-tok-heading"),
            rule(tags.heading1, "notes-tok-h1"),
            rule(tags.heading2, "notes-tok-h2"),
            rule(tags.strong, "notes-tok-strong"),
            rule(tags.emphasis, "notes-tok-em"),
            rule(tags.strikethrough, "notes-tok-strike"),
            rule(tags.link, "notes-tok-link"),
            rule(tags.url, "notes-tok-url"),
            rule(tags.monospace, "notes-tok-code"),
            rule(tags.quote, "notes-tok-quote"),
            rule(tags.list, "notes-tok-list"),
            rule(tags.processingInstruction, "notes-tok-mark"),
            rule(tags.contentSeparator, "notes-tok-mark"),
            rule(tags.meta, "notes-tok-mark"),
        )
    return cm.language.HighlightStyle.define(rules)
}

/** Layout-level theme; colours come from the CSS custom properties. */
private fun theme(cm: CodeMirrorModules): dynamic {
    val spec: dynamic =
        js(
            """({
            "&": { color: "var(--ink)", backgroundColor: "transparent", height: "100%" },
            "&.cm-focused": { outline: "none" },
            ".cm-scroller": { fontFamily: "var(--font)", lineHeight: "1.7", overflow: "visible" },
            ".cm-content": { caretColor: "var(--accent)", padding: "4px 0 40vh" },
            ".cm-line": { padding: "0" },
            ".cm-cursor, .cm-dropCursor": { borderLeftColor: "var(--accent)", borderLeftWidth: "2px" },
            "&.cm-focused > .cm-scroller > .cm-selectionLayer .cm-selectionBackground, .cm-selectionBackground, .cm-content ::selection":
                { backgroundColor: "var(--accent-soft)" },
            ".cm-placeholder": { color: "var(--muted)" },
            ".cm-ySelectionInfo": { fontFamily: "var(--font)", fontSize: "11px", padding: "1px 5px", borderRadius: "4px", color: "var(--accent-ink)", opacity: "1", top: "-1.35em" }
        })""",
        )
    val options = js("({ dark: true })")
    return cm.view.EditorView.theme(spec, options)
}

// `@lezer/highlight` (the tag set) ships with CodeMirror's language package; imported lazily like CodeMirror itself.
private fun importLezerHighlight(): Promise<dynamic> = js("import('@lezer/highlight')")
