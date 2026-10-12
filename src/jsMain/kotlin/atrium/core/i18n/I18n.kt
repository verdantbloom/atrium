package atrium.core.i18n

import atrium.core.state.Store

/**
 * Translation scaffold. Atrium ships English only; every user-visible string goes through [t] with a stable key and
 * its English text, so a catalogue can be added later without touching call sites:
 *
 * ```
 * t("notes.empty.title", "No notes yet")
 * t("chat.count", "{n} chats", "n" to 3)
 * ```
 * Keys are `<feature>.<area>.<name>`; each feature uses its own prefix (no shared string file to edit).
 */
object I18n : Store<String>("en") {
    private val catalogues = mutableMapOf<String, Map<String, String>>()

    /** Register translations for a locale (keys → text). Later registrations win. */
    fun register(
        locale: String,
        entries: Map<String, String>,
    ) {
        catalogues[locale] = catalogues[locale].orEmpty() + entries
    }

    fun lookup(key: String): String? = catalogues[value]?.get(key)
}

/** The text for [key] in the current locale, else [english]; `{name}` placeholders are filled from [args]. */
fun t(
    key: String,
    english: String,
    vararg args: Pair<String, Any?>,
): String {
    var text = I18n.lookup(key) ?: english
    for ((name, v) in args) text = text.replace("{$name}", v.toString())
    return text
}

/** English plural helper: `plural(n, "chat", "chats")` → "1 chat" / "3 chats". */
fun plural(
    n: Int,
    one: String,
    many: String,
): String = "$n ${if (n == 1) one else many}"
