package atrium.app

import atrium.core.js.browser

/** Parsed shortcut: `Mod+Shift+O` → mod, shift, key "o". */
data class KeyCombo(
    val mod: Boolean,
    val shift: Boolean,
    val alt: Boolean,
    val key: String,
) {
    companion object {
        fun parse(keys: String): KeyCombo {
            val parts = keys.split('+').map { it.trim() }
            val key = parts.last()
            val mods = parts.dropLast(1).map { it.lowercase() }
            return KeyCombo(
                mod = "mod" in mods || "ctrl" in mods || "cmd" in mods,
                shift = "shift" in mods,
                alt = "alt" in mods,
                key = key.lowercase(),
            )
        }
    }

    /** Does a keydown event (`key`, `ctrlKey`, `metaKey`, `shiftKey`, `altKey`) match? */
    fun matches(
        eventKey: String,
        ctrl: Boolean,
        meta: Boolean,
        shift: Boolean,
        alt: Boolean,
        mac: Boolean,
    ): Boolean {
        val modDown = if (mac) meta else ctrl
        if (modDown != mod || alt != this.alt) return false
        val k = eventKey.lowercase()
        // For punctuation the produced character already reflects Shift ("/" vs "?"), so only the key is compared.
        if (k.length == 1 && !k[0].isLetterOrDigit()) return k == key
        return shift == this.shift && k == key
    }
}

/**
 * The global keyboard shortcuts: the built-in ones (see [Builtins]) plus every feature's [Feature.shortcuts].
 * One `keydown` listener on the document dispatches them.
 */
object Shortcuts {
    val isMac: Boolean by lazy { (browser.navigator.platform as? String ?: "").contains("Mac") }

    /** Display caps for a combo: `Mod+Shift+O` → `["Ctrl", "⇧", "O"]` (`["⌘", "⇧", "O"]` on macOS). */
    fun caps(keys: String): List<String> =
        keys.split('+').map { part ->
            when (part.trim().lowercase()) {
                "mod" -> if (isMac) "⌘" else "Ctrl"
                "shift" -> "⇧"
                "alt" -> if (isMac) "⌥" else "Alt"
                "escape" -> "Esc"
                else -> part.trim().uppercase().takeIf { it.length == 1 } ?: part.trim()
            }
        }

    /** A combo as inline text: `Mod+Enter` → `Ctrl+Enter` (`⌘+Enter` on macOS). */
    fun label(keys: String): String = caps(keys).joinToString("+")

    /** Handle a keydown; returns true when a shortcut ran (the caller prevents the default). */
    fun dispatch(
        e: dynamic,
        all: List<Shortcut>,
    ): Boolean {
        val key = e.key as? String ?: return false
        val target = e.target
        val tag = (target?.tagName as? String)?.lowercase()
        val typing = tag == "input" || tag == "textarea" || tag == "select" || target?.isContentEditable == true
        for (s in all) {
            val combo = KeyCombo.parse(s.keys)
            if (typing && !combo.mod && !combo.alt) continue
            if (!s.active()) continue
            if (combo.matches(key, e.ctrlKey == true, e.metaKey == true, e.shiftKey == true, e.altKey == true, isMac)) {
                s.run()
                return true
            }
        }
        return false
    }
}
