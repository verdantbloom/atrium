package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.ui.SelectOption
import kotlinx.serialization.json.JsonObject
import react.ChildrenBuilder
import react.FC
import react.Props

private fun gen(vararg k: String) = path("generation", *k)

private fun edit(vararg k: String) = path("edit", *k)

val IMAGES_RULES =
    listOf(
        NumberRule(gen("steps"), "Steps", min = 1.0, max = 150.0),
        NumberRule(path("timeoutSeconds"), "Time limit", min = 10.0, max = 1800.0),
        NumberRule(path("maxConcurrentJobsPerUser"), "Jobs at once", min = 1.0, max = 20.0),
    )

/** Each key of the image engines and the address it goes to (rule S6). */
val IMAGES_SECRETS: List<SecretRule> =
    listOf("generation", "edit").flatMap { part ->
        listOf(
            SecretRule(path(part, "openai", "apiKey"), listOf(path(part, "openai", "baseUrl"))),
            SecretRule(path(part, "gemini", "apiKey"), listOf(path(part, "gemini", "baseUrl"))),
            SecretRule(path(part, "comfyui", "apiKey"), listOf(path(part, "comfyui", "baseUrl"))),
        )
    } + SecretRule(gen("automatic1111", "auth"), listOf(gen("automatic1111", "baseUrl")))

/** ComfyUI workflows and their node maps are edited as JSON text. */
val IMAGES_JSON: List<Pair<Path, Boolean>> =
    listOf(
        gen("comfyui", "workflow") to true,
        gen("comfyui", "nodes") to false,
        edit("comfyui", "workflow") to true,
        edit("comfyui", "nodes") to false,
    )

val IMAGE_ENGINES =
    listOf(
        SelectOption("openai", "OpenAI or compatible (also Azure OpenAI)"),
        SelectOption("gemini", "Google Gemini"),
        SelectOption("comfyui", "ComfyUI"),
        SelectOption("automatic1111", "AUTOMATIC1111"),
    )

private val SIZE_PATTERN = Regex("^(auto|[1-9][0-9]{1,3}x[1-9][0-9]{1,3})$")

/** `WxH` (each side 64–4096) or `auto`; [optional] allows an empty field. */
fun checkSize(
    text: String,
    optional: Boolean,
): String? {
    val s = text.trim()
    if (s.isEmpty()) return if (optional) null else "Enter a size such as 1024x1024."
    if (!SIZE_PATTERN.matches(s)) return "Use width x height without spaces (1024x1024), or auto."
    if (s == "auto") return null
    val (w, h) = s.split('x').map { it.toInt() }
    return if (w in 64..4096 && h in 64..4096) null else "Each side must be 64 to 4096 pixels."
}

fun checkImages(d: JsonObject): FieldErrors =
    buildMap {
        checkSize(d.text(gen("size")), optional = false)?.let { put(pathKey(gen("size")), it) }
        checkSize(d.text(edit("size")), optional = true)?.let { put(pathKey(edit("size")), it) }
        for (part in listOf("generation", "edit")) {
            for (engine in listOf("openai", "gemini", "comfyui", "automatic1111")) {
                val p = path(part, engine, "baseUrl")
                checkUrl(d.text(p))?.let { put(pathKey(p), it) }
            }
        }
    }

/** The fields of one engine of generation or edit. */
private fun ChildrenBuilder.engineFields(
    form: ConfigForm,
    part: String,
    engine: String,
) {
    val p = { k: String -> path(part, engine, k) }
    when (engine) {
        "openai" -> {
            FieldGrid {
                textInput(
                    form,
                    p("baseUrl"),
                    "Service URL",
                    hint =
                        "Empty: OpenAI" + if (part == "edit") " or the generation value." else ".",
                    type = "url",
                    nullable = true,
                )
                knobSecret(form, p("apiKey"), "API key")
                textInput(form, p("apiVersion"), "Azure API version", hint = "Only for Azure OpenAI.", nullable = true)
            }
        }

        "gemini" -> {
            FieldGrid {
                textInput(form, p("baseUrl"), "Service URL", hint = "Empty: Google's.", type = "url", nullable = true)
                knobSecret(form, p("apiKey"), "API key")
            }
        }

        "comfyui" -> {
            FieldGrid {
                textInput(form, p("baseUrl"), "ComfyUI URL", type = "url", nullable = true)
                knobSecret(form, p("apiKey"), "API key", hint = "Only if your ComfyUI asks for one.")
            }
            jsonInput(
                form,
                p("workflow"),
                "Workflow (API format JSON)",
                hint = "Exported from ComfyUI with \"Save (API)\". At most 1 MB.",
                rows = 6,
            )
            jsonInput(
                form,
                p("nodes"),
                "Where values go",
                hint =
                    "A JSON list like [{\"input\": \"prompt\", \"nodeIds\": [\"6\"]}]. " +
                        "Inputs: prompt, negative_prompt, model, width, height, batch_size, steps, seed, image, mask.",
                rows = 4,
            )
        }

        "automatic1111" -> {
            FieldGrid {
                textInput(form, p("baseUrl"), "AUTOMATIC1111 URL", type = "url", nullable = true)
                knobSecret(form, p("auth"), "Sign-in (user:password)", hint = "For HTTP basic sign-in; empty when not needed.")
            }
        }
    }
}

/** Admin › Settings › Images: generating and editing images in chats (features/images.md). */
val ImagesSection =
    FC<Props>("AdminSettingsImages") {
        val form = useKnobForm("images", "images", IMAGES_RULES)
        val genEngine = form.text(gen("engine"))
        val editEngine = form.text(edit("engine"))
        FormFrame {
            this.form = form
            testId = "as-images-form"
            onSave = {
                form.saveKnob(
                    IMAGES_SECRETS,
                    check = ::checkImages,
                    finish = { d -> finishJsonFields(d, IMAGES_JSON) },
                )
            }
            Section {
                title = t("admin-settings.images.generation", "Image generation")
                description = t("admin-settings.images.generation-desc", "People ask for a picture in a chat; this service draws it.")
                testId = "as-images-generation"
                toggleRow(form, gen("enabled"), "Image generation", "Offer image generation in chats.")
                toggleRow(
                    form,
                    gen("improvePrompt"),
                    "Improve descriptions first",
                    "A model rewrites the request into a detailed description before drawing.",
                )
                FieldGrid {
                    selectInput(form, gen("engine"), "Engine", IMAGE_ENGINES)
                    textInput(form, gen("model"), "Model", hint = "As the service names it, e.g. gpt-image-1.", nullable = true)
                    textInput(form, gen("size"), "Size", hint = "Width x height (1024x1024), or auto where the engine picks.")
                    numberInput(form, gen("steps"), "Steps", hint = "1 to 150; for ComfyUI and AUTOMATIC1111.")
                }
                engineFields(form, "generation", genEngine)
            }
            Section {
                title = t("admin-settings.images.edit", "Image editing")
                description = t("admin-settings.images.edit-desc", "People change an image they attached or one that was generated.")
                testId = "as-images-edit"
                toggleRow(form, edit("enabled"), "Image editing", "Offer editing images in chats.")
                FieldGrid {
                    selectInput(form, edit("engine"), "Engine", IMAGE_ENGINES.filter { it.value != "automatic1111" })
                    textInput(form, edit("model"), "Model", hint = "Empty: the generation model when the engines match.", nullable = true)
                    textInput(form, edit("size"), "Size", hint = "Empty keeps the size of the image.", nullable = true)
                }
                engineFields(form, "edit", editEngine)
            }
            Section {
                title = t("admin-settings.images.limits", "Limits")
                testId = "as-images-limits"
                FieldGrid {
                    numberInput(form, path("timeoutSeconds"), "Time limit per image (seconds)", hint = "10 to 1800.")
                    numberInput(form, path("maxConcurrentJobsPerUser"), "Images at once per person", hint = "1 to 20.")
                }
            }
        }
    }
