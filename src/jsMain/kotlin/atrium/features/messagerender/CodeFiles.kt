package atrium.features.messagerender

import atrium.core.js.Clipboard
import atrium.core.js.Downloads
import atrium.core.js.browser
import atrium.core.js.setTimeout
import kotlinx.coroutines.await
import kotlin.js.Promise

/** Copying and downloading code. */
object CodeFiles {
    private val extensions =
        mapOf(
            "python" to "py",
            "py" to "py",
            "javascript" to "js",
            "js" to "js",
            "jsx" to "jsx",
            "typescript" to "ts",
            "ts" to "ts",
            "tsx" to "tsx",
            "kotlin" to "kt",
            "kt" to "kt",
            "java" to "java",
            "rust" to "rs",
            "rs" to "rs",
            "go" to "go",
            "golang" to "go",
            "c" to "c",
            "cpp" to "cpp",
            "c++" to "cpp",
            "csharp" to "cs",
            "cs" to "cs",
            "c#" to "cs",
            "ruby" to "rb",
            "rb" to "rb",
            "php" to "php",
            "swift" to "swift",
            "scala" to "scala",
            "bash" to "sh",
            "sh" to "sh",
            "shell" to "sh",
            "zsh" to "sh",
            "console" to "txt",
            "powershell" to "ps1",
            "sql" to "sql",
            "html" to "html",
            "xml" to "xml",
            "css" to "css",
            "scss" to "scss",
            "json" to "json",
            "yaml" to "yaml",
            "yml" to "yaml",
            "toml" to "toml",
            "ini" to "ini",
            "markdown" to "md",
            "md" to "md",
            "dockerfile" to "Dockerfile",
            "makefile" to "Makefile",
            "lua" to "lua",
            "r" to "r",
            "perl" to "pl",
            "haskell" to "hs",
            "elixir" to "ex",
            "dart" to "dart",
            "latex" to "tex",
            "tex" to "tex",
            "diff" to "diff",
            "graphql" to "graphql",
        )

    /** A file name for a code block in [language] (`snippet.py`; `Dockerfile` as is; `snippet.txt` when unknown). */
    fun fileName(language: String): String {
        val ext = extensions[language.lowercase()] ?: "txt"
        return if (ext.first().isUpperCase()) ext else "snippet.$ext"
    }

    /** Copy [text] to the clipboard; false when the browser refused. */
    suspend fun copy(text: String): Boolean = Clipboard.copy(text)

    /** Save [text] as a file named [name]. */
    fun download(
        text: String,
        name: String,
    ) = Downloads.text(name, text)
}
