package atrium.features.workspacemodels

import atrium.core.js.Downloads
import atrium.core.server.ModelExport
import atrium.core.server.ModelExportItem
import atrium.core.server.ServerJson
import kotlinx.coroutines.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.js.Promise

// Files of the models screens: the export download, reading an import file, checking a picked icon.

const val EXPORT_FORMAT = "atrium.models.v1"
const val MAX_IMPORT_ITEMS = 500

private val PrettyJson =
    Json {
        prettyPrint = true
        explicitNulls = false
    }

/** An import file that can't be used (the message is shown to the user). */
class ImportProblem(
    message: String,
) : Exception(message)

/**
 * The models of an export file (`atrium.models.v1`). Older shapes are accepted and wrapped, as the API allows: a bare
 * list of items, or a single item.
 */
fun parseImportFile(text: String): ModelExport {
    val root =
        try {
            ServerJson.parseToJsonElement(text)
        } catch (_: Exception) {
            throw ImportProblem("This file is not JSON. Choose a file exported from Atrium.")
        }
    val items: List<JsonElement> =
        when {
            root is JsonArray -> {
                root
            }

            root is JsonObject && root["items"] is JsonArray -> {
                val format = (root["format"] as? JsonPrimitive)?.contentOrNull
                if (format != null &&
                    format != EXPORT_FORMAT
                ) {
                    throw ImportProblem("This file has the format “$format”; Atrium reads “$EXPORT_FORMAT”.")
                }
                root["items"] as JsonArray
            }

            root is JsonObject && root["id"] != null -> {
                listOf(root)
            }

            else -> {
                throw ImportProblem("This file holds no models.")
            }
        }
    if (items.isEmpty()) throw ImportProblem("This file holds no models.")
    if (items.size > MAX_IMPORT_ITEMS) throw ImportProblem("A file can hold at most $MAX_IMPORT_ITEMS models; this one has ${items.size}.")
    val decoded =
        items.mapIndexed { i, el ->
            try {
                ServerJson.decodeFromJsonElement(ModelExportItem.serializer(), el)
            } catch (_: Exception) {
                throw ImportProblem("Model ${i + 1} in the file is incomplete: each needs an id, a name and a base model.")
            }
        }
    return ModelExport(format = EXPORT_FORMAT, items = decoded)
}

/** `atrium-models-2026-10-14.json`. */
fun exportFileName(
    year: Int,
    month: Int,
    day: Int,
): String = "atrium-models-$year-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}.json"

/** Save an export as a pretty-printed JSON download. */
fun downloadExport(
    fileName: String,
    export: ModelExport,
) = Downloads.text(fileName, PrettyJson.encodeToString(ModelExport.serializer(), export), "application/json")

/** The text of a picked `File`. */
suspend fun readFileText(file: dynamic): String = file.text().unsafeCast<Promise<String>>().await()

const val MAX_ICON_BYTES = 2 * 1024 * 1024
val ICON_TYPES = listOf("image/png", "image/jpeg", "image/webp", "image/gif")

/** Why a picked file can't be a model icon (features/models.md rule 28), or null. */
fun iconProblem(
    type: String,
    size: Double,
): String? =
    when {
        type !in ICON_TYPES -> "Choose a PNG, JPEG, WebP or GIF image."
        size > MAX_ICON_BYTES -> "That image is too large. Choose one up to 2 MB."
        else -> null
    }
