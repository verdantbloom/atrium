package atrium.core.seams

import atrium.core.state.Store
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Props

/** A file attached in the composer (uploaded through `FilesApi.upload`). */
data class ComposerFile(
    /** Local id (stable while uploading). */
    val localId: String,
    val name: String,
    val size: Long = 0,
    /** `file` or `image`. */
    val type: String = "file",
    /** Server file id once uploaded. */
    val fileId: String? = null,
    /** Preview URL (object URL or data URL for images). */
    val url: String? = null,
    val status: Status = Status.Uploading,
    val error: String? = null,
    /** The server's file record, sent back in the completion's `files`. */
    val record: JsonObject? = null,
) {
    enum class Status { Uploading, Ready, Failed }
}

/**
 * Per-message options gathered by the composer and its extensions:
 * - [features]: completion `features` flags (`web_search`, `image_generation`, `code_interpreter`, `voice`)
 * - [toolIds]: selected tools; [knowledge]: knowledge bases / collections to attach as `files`
 * - [extra]: anything else, merged into the completion body as top-level fields
 */
data class SendOptions(
    val features: Set<String> = emptySet(),
    val toolIds: List<String> = emptyList(),
    val knowledge: List<JsonObject> = emptyList(),
    val extra: Map<String, JsonElement> = emptyMap(),
)

/** What the composer hands to `onSend`. */
data class ComposerSubmission(
    val text: String,
    val files: List<ComposerFile> = emptyList(),
    val options: SendOptions = SendOptions(),
)

data class ComposerState(
    val text: String = "",
    val files: List<ComposerFile> = emptyList(),
    val options: SendOptions = SendOptions(),
) {
    val uploading: Boolean get() = files.any { it.status == ComposerFile.Status.Uploading }
    val canSend: Boolean get() = (text.isNotBlank() || files.any { it.status == ComposerFile.Status.Ready }) && !uploading
}

/**
 * The composer's state, shared by the composer component and its extensions (voice button, knowledge picker,
 * image toggle, tools). The chat view owns one per chat; extensions change it through these methods.
 */
class ComposerController : Store<ComposerState>(ComposerState()) {
    fun setText(text: String) = update { it.copy(text = text) }

    /** Insert at the end (voice transcripts, prompt snippets), separated by a space. */
    fun append(text: String) = update { s -> s.copy(text = if (s.text.isBlank()) text else s.text.trimEnd() + " " + text) }

    fun addFile(file: ComposerFile) = update { it.copy(files = it.files + file) }

    fun updateFile(
        localId: String,
        transform: (ComposerFile) -> ComposerFile,
    ) = update { s -> s.copy(files = s.files.map { if (it.localId == localId) transform(it) else it }) }

    fun removeFile(localId: String) = update { s -> s.copy(files = s.files.filterNot { it.localId == localId }) }

    fun setFeature(
        name: String,
        on: Boolean,
    ) = update { s -> s.copy(options = s.options.copy(features = if (on) s.options.features + name else s.options.features - name)) }

    fun toggleFeature(name: String) = setFeature(name, name !in value.options.features)

    fun updateOptions(transform: (SendOptions) -> SendOptions) = update { it.copy(options = transform(it.options)) }

    /** The submission for the current state. */
    fun submission(): ComposerSubmission = ComposerSubmission(value.text.trim(), value.files, value.options)

    /** After sending: clear text and files, keep the toggles. */
    fun clearDraft() = update { it.copy(text = "", files = emptyList()) }
}

/** Where the composer sits: centred on the empty chat screen, or docked under a thread. */
enum class ComposerPlacement { Centered, Docked }

/**
 * SEAM: the message composer. Implemented by the `composer` feature; the chat view renders
 * `Seams.composer` with these props.
 */
external interface ComposerProps : Props {
    var controller: ComposerController
    var onSend: (ComposerSubmission) -> Unit

    /** Stop the running reply (shown instead of send while [streaming]). */
    var onStop: (() -> Unit)?
    var streaming: Boolean
    var disabled: Boolean?
    var placement: ComposerPlacement
    var placeholder: String?
    var autoFocus: Boolean?

    /** Registered extensions (`Seams.composerExtensions`), already sorted; render each in its [ComposerSlot]. */
    var extensions: List<ComposerExtension>
}

typealias ComposerComponent = FC<ComposerProps>

/** Where an extension renders in the composer. */
enum class ComposerSlot {
    /** Inside the box, before the text (attach, tools). */
    Leading,

    /** Inside the box, before send (voice, toggles). */
    Trailing,

    /** Above the box (attachment previews, selected knowledge). */
    Above,

    /** Under the box, centred placement only (tool chips: web search, image, knowledge, code). */
    Below,
}

external interface ComposerExtensionProps : Props {
    var controller: ComposerController
    var placement: ComposerPlacement
    var streaming: Boolean
}

/** A piece of UI a feature adds to the composer (registered through `Feature.composerExtensions`). */
data class ComposerExtension(
    val id: String,
    val slot: ComposerSlot,
    val component: FC<ComposerExtensionProps>,
    val order: Int = 100,
)
