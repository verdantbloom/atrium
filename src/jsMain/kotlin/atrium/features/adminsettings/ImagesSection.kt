package atrium.features.adminsettings

import atrium.core.api.ApiJson
import atrium.core.config.Config
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.ui.SelectOption
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Props

private val ON = path("ENABLE_IMAGE_GENERATION")
private val ENGINE = path("IMAGE_GENERATION_ENGINE")
private val MODEL = path("IMAGE_GENERATION_MODEL")
private val SIZE = path("IMAGE_SIZE")
private val EDIT_ON = path("ENABLE_IMAGE_EDIT")
private val EDIT_ENGINE = path("IMAGE_EDIT_ENGINE")
private val EDIT_MODEL = path("IMAGE_EDIT_MODEL")
private val EDIT_SIZE = path("IMAGE_EDIT_SIZE")
private val WORKFLOW = path("COMFYUI_WORKFLOW")

val IMAGE_ENGINES =
    listOf(
        SelectOption("openai", "OpenAI-compatible API"),
        SelectOption("gemini", "Gemini"),
        SelectOption("comfyui", "ComfyUI"),
        SelectOption("automatic1111", "Automatic1111"),
    )

val IMAGE_RULES = listOf(NumberRule(path("IMAGE_STEPS"), "Steps", min = 0.0))

/** The server's answer has response-only keys (`USER_PERMISSIONS`) that aren't settings. */
fun imagesOnly(o: JsonObject): JsonObject = JsonObject(o - "USER_PERMISSIONS")

/** The base URL each engine needs. */
private fun baseUrlOf(engine: String): Path? =
    when (engine) {
        "openai" -> path("IMAGES_OPENAI_API_BASE_URL")
        "gemini" -> path("IMAGES_GEMINI_API_BASE_URL")
        "comfyui" -> path("COMFYUI_BASE_URL")
        "automatic1111" -> path("AUTOMATIC1111_BASE_URL")
        else -> null
    }

/** Image checks: size format (the server's rule), URLs, and a ComfyUI workflow that is valid JSON. */
fun checkImages(d: JsonObject): FieldErrors =
    buildMap {
        checkImageSize(d.text(SIZE), d.text(MODEL))?.let { put(pathKey(SIZE), it) }
        if (d.flag(EDIT_ON)) checkImageSize(d.text(EDIT_SIZE), d.text(EDIT_MODEL))?.let { put(pathKey(EDIT_SIZE), it) }
        val url = baseUrlOf(d.text(ENGINE))
        if (url != null) checkUrl(d.text(url), optional = !d.flag(ON) || d.text(ENGINE) == "openai")?.let { put(pathKey(url), it) }
        if (d.text(ENGINE) == "comfyui" && d.text(WORKFLOW).isNotBlank()) {
            val ok = runCatching { ApiJson.parseToJsonElement(d.text(WORKFLOW)) is JsonObject }.getOrDefault(false)
            if (!ok) put(pathKey(WORKFLOW), "The workflow must be a JSON object (export it from ComfyUI in API format).")
        }
    }

/** Admin › Settings › Images: the image engine, model and size, and image editing. */
val ImagesSection =
    FC<Props>("AdminSettingsImages") {
        val form = useConfigForm("images", IMAGE_RULES, prepare = ::imagesOnly) { AdminSettingsApi.images() }
        val engine = form.text(ENGINE)
        val editEngine = form.text(EDIT_ENGINE)
        FormFrame {
            this.form = form
            testId = "as-images-form"
            onSave = {
                form.save(::checkImages) { body, _ ->
                    val saved = imagesOnly(AdminSettingsApi.saveImages(body))
                    AppScope.launch { runCatching { Config.load() } }
                    saved
                }
            }
            Section {
                title = t("admin-settings.images", "Image creation")
                description = t("admin-settings.images-desc", "Create pictures from a description, in chats and on the Images page.")
                toggleRow(form, ON, "Image creation")
                toggleRow(
                    form,
                    path("ENABLE_IMAGE_PROMPT_GENERATION"),
                    "Improve descriptions first",
                    "The chat model rewrites a description into a better image prompt.",
                )
                selectInput(form, ENGINE, "Engine", IMAGE_ENGINES)
                FieldGrid {
                    textInput(form, MODEL, "Model", placeholder = if (engine == "openai") "gpt-image-1" else null)
                    textInput(form, SIZE, "Size", hint = "Width x height, like 1024x1024.", placeholder = "512x512")
                    if (engine == "comfyui" || engine == "automatic1111") numberInput(form, path("IMAGE_STEPS"), "Steps")
                }
                when (engine) {
                    "openai" -> {
                        FieldGrid {
                            textInput(form, path("IMAGES_OPENAI_API_BASE_URL"), "API URL", type = "url")
                            secretInput(form, path("IMAGES_OPENAI_API_KEY"), "API key")
                            textInput(form, path("IMAGES_OPENAI_API_VERSION"), "API version", hint = "Azure only.")
                        }
                    }

                    "gemini" -> {
                        FieldGrid {
                            textInput(form, path("IMAGES_GEMINI_API_BASE_URL"), "API URL", type = "url")
                            secretInput(form, path("IMAGES_GEMINI_API_KEY"), "API key")
                        }
                    }

                    "comfyui" -> {
                        FieldGrid {
                            textInput(form, path("COMFYUI_BASE_URL"), "ComfyUI URL", type = "url")
                            secretInput(form, path("COMFYUI_API_KEY"), "API key")
                        }
                        textAreaInput(form, WORKFLOW, "Workflow (API format JSON)", rows = 6)
                    }

                    "automatic1111" -> {
                        FieldGrid {
                            textInput(form, path("AUTOMATIC1111_BASE_URL"), "Automatic1111 URL", type = "url")
                            secretInput(form, path("AUTOMATIC1111_API_AUTH"), "Login", hint = "user:password, if the server needs one.")
                        }
                    }
                }
            }
            Section {
                title = t("admin-settings.images.edit", "Image editing")
                toggleRow(form, EDIT_ON, "Image editing", "Change an existing picture with a description.")
                if (form.flag(EDIT_ON)) {
                    selectInput(form, EDIT_ENGINE, "Engine", IMAGE_ENGINES.filter { it.value != "automatic1111" })
                    FieldGrid {
                        textInput(form, EDIT_MODEL, "Model")
                        textInput(form, EDIT_SIZE, "Size", hint = "Empty keeps the picture's size.")
                    }
                    when (editEngine) {
                        "openai" -> {
                            FieldGrid {
                                textInput(form, path("IMAGES_EDIT_OPENAI_API_BASE_URL"), "API URL", type = "url")
                                secretInput(form, path("IMAGES_EDIT_OPENAI_API_KEY"), "API key")
                            }
                        }

                        "gemini" -> {
                            FieldGrid {
                                textInput(form, path("IMAGES_EDIT_GEMINI_API_BASE_URL"), "API URL", type = "url")
                                secretInput(form, path("IMAGES_EDIT_GEMINI_API_KEY"), "API key")
                            }
                        }

                        "comfyui" -> {
                            FieldGrid {
                                textInput(form, path("IMAGES_EDIT_COMFYUI_BASE_URL"), "ComfyUI URL", type = "url")
                                secretInput(form, path("IMAGES_EDIT_COMFYUI_API_KEY"), "API key")
                            }
                        }
                    }
                }
            }
        }
    }
