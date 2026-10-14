package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.ExtractionCheckResult
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.SelectOption
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.useState

val UPLOADS_RULES =
    listOf(
        NumberRule(path("maxFileSizeMb"), "Largest file", min = 1.0, max = 5120.0, empty = JsonNull),
        NumberRule(path("maxFilesPerUpload"), "Files at once", min = 1.0, max = 1000.0, empty = JsonNull),
        NumberRule(path("maxImagePixels"), "Largest image", min = 1_000_000.0, max = 500_000_000.0),
    )

val UPLOADS_LISTS: ListRules = mapOf(path("allowedExtensions") to ::parseExtensions)

val EXTRACTION_RULES =
    listOf(
        NumberRule(path("maxExtractedChars"), "Most characters", min = 10_000.0, max = 50_000_000.0),
        NumberRule(path("timeoutSeconds"), "Time limit", min = 5.0, max = 3600.0),
        NumberRule(path("concurrency"), "Files at once", min = 1.0, max = 32.0),
    )

val EXTRACTION_LISTS: ListRules = mapOf(path("doclingOptions", "ocrLanguages") to ::parseList)

val EXTRACTION_ENGINES =
    listOf(
        SelectOption("builtin", "Built in"),
        SelectOption("tika", "Apache Tika server"),
        SelectOption("docling", "Docling server"),
    )

/**
 * Admin › Settings › Files: what people may upload (`uploads`) and how text is read from files (`extraction`), with a
 * check of the extraction engine on a sample document.
 */
val FilesSection =
    FC<Props>("AdminSettingsFiles") {
        val uploads = useKnobForm("uploads", "uploads", UPLOADS_RULES, UPLOADS_LISTS)
        val extraction = useKnobForm("extraction", "extraction", EXTRACTION_RULES, EXTRACTION_LISTS)
        val engine = extraction.text(path("engine"))
        div {
            className = cx("admin-settings-stack")
            FormFrame {
                form = uploads
                testId = "as-uploads-form"
                onSave = { uploads.saveKnob() }
                Section {
                    title = t("admin-settings.files.uploads", "Uploads")
                    description = t("admin-settings.files.uploads-desc", "Files people attach to messages and add to knowledge.")
                    testId = "as-uploads"
                    FieldGrid {
                        numberInput(
                            uploads,
                            path("maxFileSizeMb"),
                            "Largest file (MiB)",
                            hint = "1 to 5120, within the server's hard limit. Empty: 100.",
                        )
                        numberInput(uploads, path("maxFilesPerUpload"), "Files at once", hint = "Empty: no limit.")
                        numberInput(
                            uploads,
                            path("maxImagePixels"),
                            "Largest image (pixels)",
                            hint = "Width × height; 1 million to 500 million.",
                        )
                    }
                    listInput(
                        uploads,
                        path("allowedExtensions"),
                        "Allowed file types",
                        hint = "Extensions separated by commas, without dots. Empty allows every type.",
                        placeholder = "pdf, docx, md, txt",
                    )
                }
            }
            FormFrame {
                form = extraction
                testId = "as-extraction-form"
                onSave = {
                    extraction.saveKnob(
                        check = { d ->
                            buildMap {
                                checkUrl(d.text(path("tikaUrl")))?.let { put("tikaUrl", it) }
                                checkUrl(d.text(path("doclingUrl")))?.let { put("doclingUrl", it) }
                                if (d.text(path("engine")) == "tika" &&
                                    d.text(path("tikaUrl")).isBlank()
                                ) {
                                    put("tikaUrl", "Tika needs its URL.")
                                }
                                if (d.text(path("engine")) == "docling" &&
                                    d.text(path("doclingUrl")).isBlank()
                                ) {
                                    put("doclingUrl", "Docling needs its URL.")
                                }
                            }
                        },
                    )
                }
                Section {
                    title = t("admin-settings.files.extraction", "Reading text from files")
                    description =
                        t("admin-settings.files.extraction-desc", "PDFs, office documents and images become text for chats and knowledge.")
                    testId = "as-extraction"
                    selectInput(extraction, path("engine"), "Engine", EXTRACTION_ENGINES)
                    when (engine) {
                        "tika" -> {
                            textInput(
                                extraction,
                                path("tikaUrl"),
                                "Tika URL",
                                hint = "e.g. http://tika:9998",
                                type = "url",
                                nullable = true,
                            )
                        }

                        "docling" -> {
                            textInput(
                                extraction,
                                path("doclingUrl"),
                                "Docling URL",
                                hint = "e.g. http://docling:5001",
                                type = "url",
                                nullable = true,
                            )
                            toggleRow(extraction, path("doclingOptions", "doOcr"), "Read text in images", "OCR images and scanned pages.")
                            toggleRow(
                                extraction,
                                path("doclingOptions", "forceOcr"),
                                "OCR every page",
                                "Even pages that have a text layer.",
                            )
                            FieldGrid {
                                textInput(extraction, path("doclingOptions", "ocrEngine"), "OCR engine")
                                listInput(
                                    extraction,
                                    path("doclingOptions", "ocrLanguages"),
                                    "OCR languages",
                                    hint = "Separated by commas.",
                                )
                                selectInput(
                                    extraction,
                                    path("doclingOptions", "tableMode"),
                                    "Tables",
                                    listOf(SelectOption("fast", "Fast"), SelectOption("accurate", "Accurate")),
                                )
                            }
                        }
                    }
                    if (engine != "builtin") {
                        toggleRow(
                            extraction,
                            path("pdfExtractImages"),
                            "Read images inside PDFs",
                            "Ask the engine to OCR pictures in PDFs.",
                        )
                    }
                    FieldGrid {
                        numberInput(extraction, path("maxExtractedChars"), "Most characters kept per file", hint = "10000 to 50000000.")
                        numberInput(extraction, path("timeoutSeconds"), "Time limit per file (seconds)", hint = "5 to 3600.")
                        numberInput(extraction, path("concurrency"), "Files at once", hint = "1 to 32.")
                    }
                    ExtractionCheck { form = extraction }
                }
            }
        }
    }

private external interface ExtractionCheckProps : Props {
    var form: ConfigForm
}

/** "Check": extract a sample document with the engine on screen (`POST /admin/extraction/check`). */
private val ExtractionCheck =
    FC<ExtractionCheckProps>("AdminSettingsExtractionCheck") { props ->
        val (busy, setBusy) = useState(false)
        val (result, setResult) = useState<ExtractionCheckResult?>(null)
        val (problem, setProblem) = useState<ApiProblem?>(null)
        div {
            className = cx("admin-settings-try")
            Button {
                variant = ButtonVariant.Secondary
                loading = busy
                testId = "as-extraction-check"
                onClick = {
                    setBusy(true)
                    setProblem(null)
                    AppScope.launch {
                        try {
                            setResult(
                                postJson(ExtractionCheckResult.serializer(), "/api/v1/admin/extraction/check", props.form.unsavedPatch()),
                            )
                        } catch (e: ApiProblem) {
                            setProblem(e)
                        }
                        setBusy(false)
                    }
                }
                +t("admin-settings.files.check", "Check the engine")
            }
            problemNotice(problem, "as-extraction-error")
            result?.let { r ->
                CheckResult {
                    lines =
                        listOf(
                            CheckLine(
                                r.engine.value,
                                r.ok,
                                if (r.ok) listOfNotNull(r.engineVersion, "${r.latencyMs} ms").joinToString(", ") else r.error?.message(),
                            ),
                        )
                    testId = "as-extraction-result"
                }
            }
        }
    }
