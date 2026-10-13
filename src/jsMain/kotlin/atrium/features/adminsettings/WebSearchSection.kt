package atrium.features.adminsettings

import atrium.core.config.Config
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.ui.SelectOption
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Props

enum class FieldKind { Text, Secret, Url }

/** A provider setting inside the `web` block. */
data class ProviderField(
    val key: String,
    val label: String,
    val kind: FieldKind = FieldKind.Text,
    val required: Boolean = false,
)

data class SearchProvider(
    val id: String,
    val label: String,
    val fields: List<ProviderField> = emptyList(),
)

private fun key(
    k: String,
    label: String = "API key",
) = ProviderField(k, label, FieldKind.Secret, required = true)

/** Every search provider the server supports, with the settings each one needs (`web` keys of the retrieval config). */
val SEARCH_PROVIDERS: List<SearchProvider> =
    listOf(
        SearchProvider(
            "searxng",
            "SearXNG",
            listOf(ProviderField("SEARXNG_QUERY_URL", "Query URL", FieldKind.Url, true), ProviderField("SEARXNG_LANGUAGE", "Language")),
        ),
        SearchProvider(
            "google_pse",
            "Google PSE",
            listOf(key("GOOGLE_PSE_API_KEY"), ProviderField("GOOGLE_PSE_ENGINE_ID", "Engine ID", required = true)),
        ),
        SearchProvider("brave", "Brave", listOf(key("BRAVE_SEARCH_API_KEY"))),
        SearchProvider("brave_llm_context", "Brave (LLM context)", listOf(key("BRAVE_SEARCH_API_KEY"))),
        SearchProvider("kagi", "Kagi", listOf(key("KAGI_SEARCH_API_KEY"))),
        SearchProvider("mojeek", "Mojeek", listOf(key("MOJEEK_SEARCH_API_KEY"))),
        SearchProvider("bocha", "Bocha", listOf(key("BOCHA_SEARCH_API_KEY"))),
        SearchProvider("serpstack", "Serpstack", listOf(key("SERPSTACK_API_KEY"))),
        SearchProvider("serper", "Serper", listOf(key("SERPER_API_KEY"))),
        SearchProvider("serply", "Serply", listOf(key("SERPLY_API_KEY"))),
        SearchProvider("serphouse", "SerpHouse", listOf(key("SERPHOUSE_API_KEY"), ProviderField("SERPHOUSE_DOMAIN", "Search domain"))),
        SearchProvider("searchapi", "SearchApi", listOf(key("SEARCHAPI_API_KEY"), ProviderField("SEARCHAPI_ENGINE", "Engine"))),
        SearchProvider("serpapi", "SerpApi", listOf(key("SERPAPI_API_KEY"), ProviderField("SERPAPI_ENGINE", "Engine"))),
        SearchProvider("duckduckgo", "DuckDuckGo", listOf(ProviderField("DDGS_BACKEND", "Backend"))),
        SearchProvider("tavily", "Tavily", listOf(key("TAVILY_API_KEY"))),
        SearchProvider("jina", "Jina", listOf(key("JINA_API_KEY"), ProviderField("JINA_API_BASE_URL", "API URL", FieldKind.Url))),
        SearchProvider(
            "bing",
            "Bing",
            listOf(
                key("BING_SEARCH_V7_SUBSCRIPTION_KEY", "Subscription key"),
                ProviderField("BING_SEARCH_V7_ENDPOINT", "Endpoint", FieldKind.Url),
            ),
        ),
        SearchProvider("exa", "Exa", listOf(key("EXA_API_KEY"))),
        SearchProvider("perplexity", "Perplexity", listOf(key("PERPLEXITY_API_KEY"), ProviderField("PERPLEXITY_MODEL", "Model"))),
        SearchProvider(
            "perplexity_search",
            "Perplexity Search",
            listOf(key("PERPLEXITY_API_KEY"), ProviderField("PERPLEXITY_SEARCH_API_URL", "API URL", FieldKind.Url)),
        ),
        SearchProvider("sougou", "Sougou", listOf(key("SOUGOU_API_SID", "SID"), key("SOUGOU_API_SK", "Secret key"))),
        SearchProvider(
            "firecrawl",
            "Firecrawl",
            listOf(key("FIRECRAWL_API_KEY"), ProviderField("FIRECRAWL_API_BASE_URL", "API URL", FieldKind.Url)),
        ),
        SearchProvider(
            "yacy",
            "YaCy",
            listOf(
                ProviderField("YACY_QUERY_URL", "Query URL", FieldKind.Url, true),
                ProviderField("YACY_USERNAME", "Username"),
                ProviderField("YACY_PASSWORD", "Password", FieldKind.Secret),
            ),
        ),
        SearchProvider("ollama_cloud", "Ollama Cloud", listOf(key("OLLAMA_CLOUD_WEB_SEARCH_API_KEY"))),
        SearchProvider("linkup", "Linkup", listOf(key("LINKUP_API_KEY"))),
        SearchProvider("youcom", "You.com", listOf(key("YOUCOM_API_KEY"))),
        SearchProvider(
            "yandex",
            "Yandex",
            listOf(key("YANDEX_WEB_SEARCH_API_KEY"), ProviderField("YANDEX_WEB_SEARCH_URL", "API URL", FieldKind.Url)),
        ),
        SearchProvider("staan", "Staan", listOf(key("STAAN_API_KEY"), ProviderField("STAAN_MARKET", "Market"))),
        SearchProvider("openserp", "OpenSERP", listOf(ProviderField("OPENSERP_BASE_URL", "Server URL", FieldKind.Url, true))),
        SearchProvider(
            "microsoft_web_iq",
            "Microsoft Web IQ",
            listOf(key("MICROSOFT_WEB_IQ_API_KEY"), ProviderField("MICROSOFT_WEB_IQ_API_BASE_URL", "API URL", FieldKind.Url)),
        ),
        SearchProvider(
            "external",
            "Your own search service",
            listOf(
                ProviderField("EXTERNAL_WEB_SEARCH_URL", "Search URL", FieldKind.Url, true),
                ProviderField("EXTERNAL_WEB_SEARCH_API_KEY", "API key", FieldKind.Secret),
            ),
        ),
    )

private fun web(k: String) = path("web", k)

private val ON = web("ENABLE_WEB_SEARCH")
private val ENGINE = web("WEB_SEARCH_ENGINE")

val WEB_RULES =
    listOf(
        NumberRule(web("WEB_SEARCH_RESULT_COUNT"), "Results", min = 1.0),
        NumberRule(web("WEB_SEARCH_CONCURRENT_REQUESTS"), "Parallel searches", min = 0.0),
    )

val WEB_LISTS: ListRules = mapOf(web("WEB_SEARCH_DOMAIN_FILTER_LIST") to ::parseList)

/** Web search checks: a provider and its required settings when search is on, valid URLs always. */
fun checkWeb(d: JsonObject): FieldErrors =
    buildMap {
        val provider = SEARCH_PROVIDERS.firstOrNull { it.id == d.text(ENGINE) }
        if (d.flag(ON) && d.text(ENGINE).isEmpty()) put(pathKey(ENGINE), "Choose a provider, or turn web search off.")
        for (f in provider?.fields.orEmpty()) {
            val p = web(f.key)
            val v = d.text(p)
            if (f.kind == FieldKind.Url) checkUrl(v)?.let { put(pathKey(p), it) }
            if (d.flag(ON) && f.required && v.isBlank()) put(pathKey(p), "${f.label} is required.")
        }
    }

/** Only the `web` block of the retrieval config. */
fun webOnly(o: JsonObject): JsonObject = JsonObject(mapOf("web" to (o["web"] as? JsonObject ?: JsonObject(emptyMap()))))

/** Admin › Settings › Web search: on/off, the provider and its keys, how many results. */
val WebSearchSection =
    FC<Props>("AdminSettingsWebSearch") {
        val form = useConfigForm("web", WEB_RULES, WEB_LISTS, ::webOnly) { AdminSettingsApi.retrieval() }
        val provider = SEARCH_PROVIDERS.firstOrNull { it.id == form.text(ENGINE) }
        FormFrame {
            this.form = form
            testId = "as-web-form"
            onSave = {
                form.save(::checkWeb) { body, _ ->
                    // The server replaces the whole web block: send every web setting back.
                    val saved = webOnly(AdminSettingsApi.saveRetrieval(webOnly(body)))
                    AppScope.launch { runCatching { Config.load() } }
                    saved
                }
            }
            Section {
                title = t("admin-settings.web", "Web search")
                description = t("admin-settings.web-desc", "Let chats look things up on the web.")
                toggleRow(form, ON, "Web search", "Shows a web search switch in the composer.")
                selectInput(
                    form,
                    ENGINE,
                    "Provider",
                    listOf(SelectOption("", "Choose a provider")) + SEARCH_PROVIDERS.map { SelectOption(it.id, it.label) },
                )
                if (provider != null && provider.fields.isNotEmpty()) {
                    FieldGrid {
                        for (f in provider.fields) {
                            when (f.kind) {
                                FieldKind.Secret -> secretInput(form, web(f.key), f.label)
                                FieldKind.Url -> textInput(form, web(f.key), f.label, type = "url")
                                FieldKind.Text -> textInput(form, web(f.key), f.label)
                            }
                        }
                    }
                }
            }
            Section {
                title = t("admin-settings.web.results", "Results")
                FieldGrid {
                    numberInput(form, web("WEB_SEARCH_RESULT_COUNT"), "Results per search")
                    numberInput(form, web("WEB_SEARCH_CONCURRENT_REQUESTS"), "Parallel searches", hint = "0 = no limit.")
                }
                listInput(
                    form,
                    web("WEB_SEARCH_DOMAIN_FILTER_LIST"),
                    "Only these domains",
                    hint = "Comma-separated. Start one with ! to exclude it. Empty searches everywhere.",
                    placeholder = "wikipedia.org, !example.com",
                )
                toggleRow(
                    form,
                    web("BYPASS_WEB_SEARCH_EMBEDDING_AND_RETRIEVAL"),
                    "Give pages to the model whole",
                    "Skip splitting and searching the fetched pages.",
                )
                toggleRow(form, web("BYPASS_WEB_SEARCH_WEB_LOADER"), "Use search snippets only", "Don't fetch the result pages.")
                toggleRow(
                    form,
                    web("ENABLE_WEB_SEARCH_CONFIRMATION"),
                    "Ask before searching",
                    "People confirm before their query is sent to the provider.",
                )
            }
        }
    }
