package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.WebSearchTestResult
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.SelectOption
import atrium.core.ui.TextField
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import react.ChildrenBuilder
import react.FC
import react.Props
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.ol
import react.dom.html.ReactHTML.span
import react.useState

/** One field of a search provider's settings. */
data class ProviderField(
    val key: String,
    val label: String,
    val kind: String = "text",
    val options: List<SelectOption> = emptyList(),
    val hint: String? = null,
)

/** A search provider (`engine`) with its block under `providers` and its fields (features/web-search.md rule 3). */
data class SearchProvider(
    val engine: String,
    val label: String,
    val block: String,
    val fields: List<ProviderField>,
)

private val KEY = ProviderField("apiKey", "API key", "secret")

val SEARCH_PROVIDERS =
    listOf(
        SearchProvider(
            "searxng",
            "SearXNG",
            "searxng",
            listOf(
                ProviderField("queryUrl", "Search URL", "url", hint = "e.g. http://searxng:8080/search"),
                ProviderField("language", "Language", hint = "A SearXNG language code, or all."),
            ),
        ),
        SearchProvider(
            "google_pse",
            "Google Programmable Search",
            "googlePse",
            listOf(KEY, ProviderField("engineId", "Search engine id (cx)")),
        ),
        SearchProvider("brave", "Brave Search", "brave", listOf(KEY)),
        SearchProvider("kagi", "Kagi", "kagi", listOf(KEY)),
        SearchProvider("mojeek", "Mojeek", "mojeek", listOf(KEY)),
        SearchProvider("bocha", "Bocha", "bocha", listOf(KEY)),
        SearchProvider("serpstack", "serpstack", "serpstack", listOf(KEY, ProviderField("https", "Use HTTPS (paid plans)", "bool"))),
        SearchProvider("serper", "Serper", "serper", listOf(KEY)),
        SearchProvider("serply", "Serply", "serply", listOf(KEY)),
        SearchProvider(
            "searchapi",
            "SearchApi",
            "searchapi",
            listOf(KEY, ProviderField("engine", "SearchApi engine", hint = "Default google.")),
        ),
        SearchProvider("serpapi", "SerpApi", "serpapi", listOf(KEY, ProviderField("engine", "SerpApi engine", hint = "Default google."))),
        SearchProvider("duckduckgo", "DuckDuckGo", "duckduckgo", emptyList()),
        SearchProvider(
            "tavily",
            "Tavily",
            "tavily",
            listOf(
                KEY,
                ProviderField(
                    "searchDepth",
                    "Search depth",
                    "select",
                    listOf(SelectOption("basic", "Basic"), SelectOption("advanced", "Advanced")),
                ),
            ),
        ),
        SearchProvider("jina", "Jina", "jina", listOf(KEY, ProviderField("apiUrl", "API URL", "url", hint = "Default https://s.jina.ai/"))),
        SearchProvider(
            "bing",
            "Bing",
            "bing",
            listOf(
                ProviderField("subscriptionKey", "Subscription key", "secret"),
                ProviderField("endpoint", "Endpoint", "url"),
                ProviderField("market", "Market", hint = "e.g. en-US"),
            ),
        ),
        SearchProvider("exa", "Exa", "exa", listOf(KEY)),
        SearchProvider("perplexity", "Perplexity", "perplexity", listOf(KEY, ProviderField("model", "Model", hint = "Default sonar."))),
        SearchProvider(
            "sougou",
            "Sogou (Tencent Cloud)",
            "sougou",
            listOf(ProviderField("sid", "SecretId"), ProviderField("secret", "SecretKey", "secret")),
        ),
        SearchProvider(
            "firecrawl",
            "Firecrawl",
            "firecrawl",
            listOf(KEY, ProviderField("apiUrl", "API URL", "url", hint = "Default https://api.firecrawl.dev")),
        ),
        SearchProvider(
            "yacy",
            "YaCy",
            "yacy",
            listOf(
                ProviderField("queryUrl", "Search URL", "url", hint = "e.g. http://yacy:8090/yacysearch.json"),
                ProviderField("username", "User name"),
                ProviderField("password", "Password", "secret"),
            ),
        ),
        SearchProvider(
            "linkup",
            "Linkup",
            "linkup",
            listOf(
                KEY,
                ProviderField("depth", "Depth", "select", listOf(SelectOption("standard", "Standard"), SelectOption("deep", "Deep"))),
            ),
        ),
        SearchProvider("external", "Your own search service", "external", listOf(ProviderField("url", "URL", "url"), KEY)),
    )

private fun prov(
    block: String,
    key: String,
) = path("providers", block, key)

val WEB_SEARCH_RULES =
    listOf(
        NumberRule(path("resultCount"), "Results", min = 1.0, max = 50.0),
        NumberRule(path("concurrency"), "Queries at once", min = 1.0, max = 20.0),
        NumberRule(path("timeoutSeconds"), "Time limit", min = 1.0, max = 120.0),
    )

val WEB_SEARCH_LISTS: ListRules = mapOf(path("domainFilter") to { s -> parseList(s).map { it.lowercase() } })

/** Each secret of a provider travels with the provider's URL fields (rule S6). */
val WEB_SEARCH_SECRETS: List<SecretRule> =
    SEARCH_PROVIDERS.flatMap { p ->
        val urls = p.fields.filter { it.kind == "url" }.map { prov(p.block, it.key) }
        p.fields.filter { it.kind == "secret" }.map { SecretRule(prov(p.block, it.key), urls) }
    }

val WEB_LOADER_RULES =
    listOf(
        NumberRule(path("timeoutSeconds"), "Time limit", min = 1.0, max = 300.0),
        NumberRule(path("maxBytes"), "Most bytes", min = 65536.0, max = 104_857_600.0),
        NumberRule(path("maxChars"), "Most characters", min = 1000.0, max = 1_000_000.0),
        NumberRule(path("maxRedirects"), "Redirects", min = 0.0, max = 10.0),
        NumberRule(path("concurrency"), "Pages at once", min = 1.0, max = 32.0),
    )

val WEB_LOADER_SECRETS =
    listOf(
        SecretRule(path("firecrawl", "apiKey"), listOf(path("firecrawl", "apiUrl"))),
        SecretRule(path("tavilyExtract", "apiKey"), emptyList()),
    )

val LOADER_ENGINES =
    listOf(
        SelectOption("builtin", "Built in (the server loads pages itself)"),
        SelectOption("playwright_remote", "A remote browser (Playwright)"),
        SelectOption("firecrawl", "Firecrawl"),
        SelectOption("tavily_extract", "Tavily Extract"),
    )

private val DOMAIN = Regex("^!?[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*$")

/** The domain filter: host names, `!` in front to exclude (rule 9). */
fun checkDomains(items: List<String>): String? {
    if (items.size > 200) return "At most 200 entries."
    val bad = items.filterNot { DOMAIN.matches(it) }
    return if (bad.isEmpty()) null else "Not a host name: ${bad.joinToString(", ")}"
}

fun checkWebSearch(d: JsonObject): FieldErrors =
    buildMap {
        val domains = (d.at(path("domainFilter")) as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it.str }.orEmpty()
        checkDomains(domains)?.let { put("domainFilter", it) }
        for (p in SEARCH_PROVIDERS) {
            for (f in p.fields.filter { it.kind == "url" }) {
                checkUrl(
                    d.text(prov(p.block, f.key)),
                )?.let { put(pathKey(prov(p.block, f.key)), it) }
            }
        }
    }

private fun ChildrenBuilder.providerFields(
    form: ConfigForm,
    p: SearchProvider,
) {
    if (p.fields.isEmpty()) {
        note(t("admin-settings.web.ddg", "Nothing to set up. DuckDuckGo may limit how often the server can search."))
        return
    }
    FieldGrid {
        for (f in p.fields) {
            val fp = prov(p.block, f.key)
            when (f.kind) {
                "secret" -> {
                    knobSecret(form, fp, f.label, f.hint)
                }

                "url" -> {
                    textInput(form, fp, f.label, hint = f.hint, type = "url", nullable = true)
                }

                "select" -> {
                    selectInput(form, fp, f.label, f.options, f.hint)
                }

                "bool" -> {}

                else -> {
                    textInput(form, fp, f.label, hint = f.hint, nullable = true)
                }
            }
        }
    }
    for (f in p.fields.filter { it.kind == "bool" }) toggleRow(form, prov(p.block, f.key), f.label)
}

/** Admin › Settings › Web search: the provider, how results are used, and how pages are loaded (web-search.md). */
val WebSearchSection =
    FC<Props>("AdminSettingsWebSearch") {
        val form = useKnobForm("web-search", "web-search", WEB_SEARCH_RULES, WEB_SEARCH_LISTS)
        val loader = useKnobForm("web-loader", "web-loader", WEB_LOADER_RULES)
        val engine = form.text(path("engine"))
        val provider = SEARCH_PROVIDERS.firstOrNull { it.engine == engine }
        div {
            className = cx("admin-settings-stack")
            FormFrame {
                this.form = form
                testId = "as-web-form"
                onSave = { form.saveKnob(WEB_SEARCH_SECRETS, check = ::checkWebSearch) }
                Section {
                    title = t("admin-settings.web.search", "Web search")
                    description = t("admin-settings.web.search-desc", "Models search the web and answer with sources.")
                    testId = "as-web-search"
                    toggleRow(form, path("enabled"), "Web search", "Offer web search in chats.")
                    selectInput(
                        form,
                        path("engine"),
                        "Provider",
                        listOf(SelectOption("", "Choose a provider…")) + SEARCH_PROVIDERS.map { SelectOption(it.engine, it.label) },
                    )
                    provider?.let { providerFields(form, it) }
                    WebSearchTry { this.form = form }
                }
                Section {
                    title = t("admin-settings.web.results", "Results")
                    testId = "as-web-results"
                    FieldGrid {
                        numberInput(form, path("resultCount"), "Results per search", hint = "1 to 50.")
                        numberInput(form, path("concurrency"), "Searches at once", hint = "1 to 20.")
                        numberInput(form, path("timeoutSeconds"), "Time limit (seconds)", hint = "1 to 120.")
                    }
                    listInput(
                        form,
                        path("domainFilter"),
                        "Only these sites",
                        hint = "Host names separated by commas; a ! in front leaves a site out (!pinterest.com). Empty: every site.",
                        placeholder = "wikipedia.org, !pinterest.com",
                    )
                    toggleRow(form, path("snippetsOnly"), "Use search snippets only", "Don't load the pages; the snippets are the sources.")
                    toggleRow(
                        form,
                        path("bypassEmbedding"),
                        "Give pages whole",
                        "Put loaded pages into the context whole instead of their most relevant parts.",
                    )
                    toggleRow(
                        form,
                        path("confirmBeforeSearch"),
                        "Ask before searching",
                        "A reply pauses until the person allows each search.",
                    )
                    toggleRow(
                        form,
                        path("trustProxyEnv"),
                        "Use the server's proxy",
                        "Send searches and page loads through HTTP_PROXY / HTTPS_PROXY.",
                    )
                }
            }
            FormFrame {
                this.form = loader
                testId = "as-loader-form"
                onSave =
                    {
                        loader.saveKnob(WEB_LOADER_SECRETS, check = { d ->
                            buildMap { checkUrl(d.text(path("firecrawl", "apiUrl")))?.let { put("firecrawl.apiUrl", it) } }
                        })
                    }
                Section {
                    title = t("admin-settings.web.loader", "Loading pages")
                    description =
                        t("admin-settings.web.loader-desc", "How the server reads the pages a search found, and links people paste.")
                    testId = "as-web-loader"
                    selectInput(loader, path("engine"), "Loader", LOADER_ENGINES)
                    when (loader.text(path("engine"))) {
                        "playwright_remote" -> {
                            textInput(loader, path("playwright", "wsUrl"), "Playwright server (ws://…)", nullable = true)
                        }

                        "firecrawl" -> {
                            FieldGrid {
                                textInput(
                                    loader,
                                    path("firecrawl", "apiUrl"),
                                    "Firecrawl URL",
                                    hint = "Empty: the search provider's, or Firecrawl's.",
                                    type = "url",
                                    nullable = true,
                                )
                                knobSecret(loader, path("firecrawl", "apiKey"), "API key", hint = "Empty: the Firecrawl search key.")
                            }
                        }

                        "tavily_extract" -> {
                            FieldGrid {
                                knobSecret(loader, path("tavilyExtract", "apiKey"), "API key", hint = "Empty: the Tavily search key.")
                                selectInput(
                                    loader,
                                    path("tavilyExtract", "extractDepth"),
                                    "Depth",
                                    listOf(SelectOption("basic", "Basic"), SelectOption("advanced", "Advanced")),
                                )
                            }
                        }
                    }
                    FieldGrid {
                        numberInput(loader, path("timeoutSeconds"), "Time limit per page (seconds)", hint = "1 to 300.")
                        numberInput(loader, path("concurrency"), "Pages at once", hint = "1 to 32.")
                        numberInput(loader, path("maxBytes"), "Most bytes read per page", hint = "64 KiB to 100 MiB.")
                        numberInput(loader, path("maxChars"), "Most characters kept per page", hint = "1000 to 1000000.")
                        numberInput(loader, path("maxRedirects"), "Redirects followed", hint = "0 to 10.")
                        textInput(loader, path("userAgent"), "User agent")
                    }
                    toggleRow(loader, path("verifySsl"), "Check TLS certificates", "Refuse pages with invalid certificates.")
                }
            }
        }
    }

private external interface WebSearchTryProps : Props {
    var form: ConfigForm
}

/** "Try it": one search with the values on screen (`POST /admin/web-search/test`), saved or not. */
private val WebSearchTry =
    FC<WebSearchTryProps>("AdminSettingsWebSearchTry") { props ->
        val form = props.form
        val (query, setQuery) = useState("")
        val (busy, setBusy) = useState(false)
        val (result, setResult) = useState<WebSearchTestResult?>(null)
        val (problem, setProblem) = useState<ApiProblem?>(null)

        fun run() {
            if (query.isBlank() || busy) return
            setBusy(true)
            setProblem(null)
            setResult(null)
            AppScope.launch {
                try {
                    val unsaved = form.unsavedPatch(WEB_SEARCH_SECRETS)
                    val body =
                        JsonObject(
                            buildMap {
                                put("query", JsonPrimitive(query.trim()))
                                if (unsaved.isNotEmpty()) put("settings", unsaved)
                            },
                        )
                    setResult(postJson(WebSearchTestResult.serializer(), "/api/v1/admin/web-search/test", body))
                } catch (e: ApiProblem) {
                    setProblem(e)
                }
                setBusy(false)
            }
        }

        div {
            className = cx("admin-settings-try")
            asDynamic()["data-testid"] = "as-web-try"
            div {
                className = cx("admin-settings-try-row")
                TextField {
                    label = t("admin-settings.web.try", "Try a search")
                    value = query
                    inputId = "as-web-try-query"
                    placeholder = t("admin-settings.web.try-placeholder", "What to search for")
                    autoComplete = "off"
                    onChange = { setQuery(it) }
                }
                Button {
                    variant = ButtonVariant.Secondary
                    loading = busy
                    disabled = query.isBlank()
                    testId = "as-web-try-run"
                    onClick = { run() }
                    +t("admin-settings.web.try-run", "Search")
                }
            }
            problemNotice(problem, "as-web-try-error")
            result?.let { r ->
                CheckResult {
                    lines =
                        listOf(
                            CheckLine(
                                r.engine?.value ?: "Provider",
                                r.ok,
                                if (r.ok) "${r.items.size} results, ${r.latencyMs} ms" else r.error?.message(),
                            ),
                        )
                    testId = "as-web-try-result"
                }
                if (r.items.isNotEmpty()) {
                    ol {
                        className = cx("admin-settings-results")
                        for (item in r.items.take(10)) {
                            li {
                                key = react.Key(item.url)
                                a {
                                    href = item.url
                                    asDynamic().target = "_blank"
                                    rel = "noopener noreferrer"
                                    +item.title.ifBlank { item.url }
                                }
                                span {
                                    className = cx("admin-settings-text")
                                    +" ${item.url}"
                                }
                            }
                        }
                    }
                }
            }
        }
    }
