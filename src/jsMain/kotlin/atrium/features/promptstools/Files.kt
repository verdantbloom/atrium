package atrium.features.promptstools

import atrium.core.js.Downloads
import kotlinx.coroutines.await
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlin.js.Date
import kotlin.js.Promise

// Export and import files: JSON downloads and reading a picked file.

/** Export files are pretty-printed and keep every field the server sent (secrets come as `null`). */
private val ExportJson =
    Json {
        prettyPrint = true
        encodeDefaults = true
        explicitNulls = true
    }

/** Save [value] as a pretty JSON download `<prefix>-YYYY-MM-DD.json` (the server's file name). */
fun <T> downloadJson(
    prefix: String,
    serializer: KSerializer<T>,
    value: T,
) {
    val d = Date()
    val day = "${d.getFullYear()}-${(d.getMonth() + 1).toString().padStart(2, '0')}-${d.getDate().toString().padStart(2, '0')}"
    Downloads.text("$prefix-$day.json", ExportJson.encodeToString(serializer, value), "application/json")
}

/** The text of a picked `File`. */
suspend fun readFileText(file: dynamic): String = file.text().unsafeCast<Promise<String>>().await()

/** The size of a picked `File` in bytes. */
fun fileSize(file: dynamic): Double = (file.size as? Number)?.toDouble() ?: 0.0
