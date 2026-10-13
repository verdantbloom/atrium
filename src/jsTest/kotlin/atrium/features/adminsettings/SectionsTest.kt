package atrium.features.adminsettings

import atrium.core.api.ApiJson
import atrium.core.api.Banner
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SectionsTest {
    private fun obj(json: String) = ApiJson.parseToJsonElement(json) as JsonObject

    /** `GET /api/v1/auths/admin/config` on a fresh server (shape of the Kotlin backend's `adminConfig`). */
    private val adminConfig =
        obj(
            """{"SHOW_ADMIN_DETAILS": true, "ADMIN_EMAIL": null, "WEBUI_URL": "", "ENABLE_SIGNUP": true,
            "ENABLE_API_KEYS": false, "ENABLE_API_KEYS_ENDPOINT_RESTRICTIONS": false, "API_KEYS_ALLOWED_ENDPOINTS": "",
            "DEFAULT_USER_ROLE": "pending", "DEFAULT_GROUP_ID": "", "JWT_EXPIRES_IN": "4w",
            "ENABLE_COMMUNITY_SHARING": true, "ENABLE_MESSAGE_RATING": true}""",
        )

    @Test
    fun generalChecks() {
        assertTrue(checkGeneral(adminConfig).isEmpty())
        val bad =
            adminConfig
                .put(path("JWT_EXPIRES_IN"), JsonPrimitive("4 weeks"))
                .put(path("ADMIN_EMAIL"), JsonPrimitive("not-an-email"))
                .put(path("WEBUI_URL"), JsonPrimitive("atrium.example"))
                .put(path("DEFAULT_USER_ROLE"), JsonPrimitive("owner"))
        assertEquals(setOf("JWT_EXPIRES_IN", "ADMIN_EMAIL", "WEBUI_URL", "DEFAULT_USER_ROLE"), checkGeneral(bad).keys)
    }

    /** The LDAP defaults of contract/fixtures/oauth/admin_config.json ("ldap settings: server"). */
    private val ldap =
        obj(
            """{"ENABLE_LDAP": false, "server": {"label": "LDAP Server", "host": "localhost", "port": 389,
            "attribute_for_mail": "mail", "attribute_for_username": "uid", "app_dn": "", "app_dn_password": "",
            "search_base": "", "search_filters": "", "use_tls": true, "certificate_path": "", "validate_cert": true,
            "ciphers": "ALL", "enable_group_management": false, "enable_group_creation": false, "attribute_for_groups": "memberOf"}}""",
        )

    @Test
    fun ldapChecksOnlyWhenOn() {
        assertTrue(checkLdap(ldap).isEmpty(), "off: incomplete settings may be stored")
        val on = ldap.put(path("ENABLE_LDAP"), JsonPrimitive(true))
        assertEquals(setOf("server.search_base"), checkLdap(on).keys)
        val groups =
            on
                .put(path("server", "search_base"), JsonPrimitive("dc=x"))
                .put(path("server", "enable_group_management"), JsonPrimitive(true))
                .put(path("server", "attribute_for_groups"), JsonPrimitive(""))
        assertEquals(setOf("server.attribute_for_groups"), checkLdap(groups).keys)
    }

    @Test
    fun documentsSendOnlyChangedSettings() {
        val original = obj("""{"TOP_K": 3, "CHUNK_SIZE": 1000, "web": {"ENABLE_WEB_SEARCH": false}}""")
        val body = obj("""{"TOP_K": 7, "CHUNK_SIZE": 1000, "web": {"ENABLE_WEB_SEARCH": true}}""")
        assertEquals(obj("""{"TOP_K": 7}"""), documentsUpdate(original, body))
        assertEquals(obj("{}"), documentsUpdate(original, original))
    }

    @Test
    fun documentsChecks() {
        val d = obj("""{"CHUNK_SIZE": 500, "CHUNK_OVERLAP": 500, "ENABLE_RAG_HYBRID_SEARCH": true, "RAG_RERANKING_ENGINE": "external", "RAG_EXTERNAL_RERANKER_URL": ""}""")
        assertEquals(setOf("CHUNK_OVERLAP", "RAG_EXTERNAL_RERANKER_URL"), checkDocuments(d).keys)
    }

    @Test
    fun hybridSearchTurnedOffByTheServerIsReported() {
        val sent = obj("""{"ENABLE_RAG_HYBRID_SEARCH": true}""")
        assertTrue(hybridNote(sent, obj("""{"ENABLE_RAG_HYBRID_SEARCH": false}""")) != null)
        assertNull(hybridNote(sent, sent))
        assertNull(hybridNote(obj("""{"ENABLE_RAG_HYBRID_SEARCH": false}"""), obj("""{"ENABLE_RAG_HYBRID_SEARCH": false}""")))
    }

    /** Keys of the `web` block in contract/fixtures/retrieval-api/config.json (defaults). */
    private val webKeys =
        (
            "BING_SEARCH_V7_ENDPOINT,BING_SEARCH_V7_SUBSCRIPTION_KEY,BOCHA_SEARCH_API_KEY,BRAVE_SEARCH_API_KEY,BRAVE_SEARCH_CONTEXT_TOKENS," +
                "BYPASS_WEB_SEARCH_EMBEDDING_AND_RETRIEVAL,BYPASS_WEB_SEARCH_WEB_LOADER,DDGS_BACKEND,ENABLE_WEB_LOADER_SSL_VERIFICATION," +
                "ENABLE_WEB_SEARCH,ENABLE_WEB_SEARCH_CONFIRMATION,EXA_API_KEY,EXA_MAX_CONTENT_LENGTH,EXTERNAL_WEB_LOADER_API_KEY," +
                "EXTERNAL_WEB_LOADER_URL,EXTERNAL_WEB_SEARCH_API_KEY,EXTERNAL_WEB_SEARCH_URL,FIRECRAWL_API_BASE_URL,FIRECRAWL_API_KEY," +
                "FIRECRAWL_TIMEOUT,GOOGLE_PSE_API_KEY,GOOGLE_PSE_ENGINE_ID,JINA_API_BASE_URL,JINA_API_KEY,KAGI_SEARCH_API_KEY,LINKUP_API_KEY," +
                "LINKUP_SEARCH_PARAMS,MICROSOFT_WEB_IQ_API_BASE_URL,MICROSOFT_WEB_IQ_API_KEY,MICROSOFT_WEB_IQ_LANGUAGE,MOJEEK_SEARCH_API_KEY," +
                "OLLAMA_CLOUD_WEB_SEARCH_API_KEY,OPENSERP_BASE_URL,PERPLEXITY_API_KEY,PERPLEXITY_MODEL,PERPLEXITY_SEARCH_API_URL," +
                "PERPLEXITY_SEARCH_CONTEXT_USAGE,PLAYWRIGHT_TIMEOUT,PLAYWRIGHT_WS_URL,SEARCHAPI_API_KEY,SEARCHAPI_ENGINE,SEARXNG_LANGUAGE," +
                "SEARXNG_QUERY_URL,SERPAPI_API_KEY,SERPAPI_ENGINE,SERPER_API_KEY,SERPHOUSE_API_KEY,SERPHOUSE_DOMAIN,SERPLY_API_KEY," +
                "SERPSTACK_API_KEY,SERPSTACK_HTTPS,SOUGOU_API_SID,SOUGOU_API_SK,STAAN_API_KEY,STAAN_MARKET,STAAN_MAX_SNIPPETS,TAVILY_API_KEY," +
                "TAVILY_EXTRACT_DEPTH,WEB_FETCH_MAX_CONTENT_LENGTH,WEB_LOADER_CONCURRENT_REQUESTS,WEB_LOADER_ENGINE,WEB_LOADER_TIMEOUT," +
                "WEB_SEARCH_CONCURRENT_REQUESTS,WEB_SEARCH_CONFIRMATION_CONTENT,WEB_SEARCH_DOMAIN_FILTER_LIST,WEB_SEARCH_ENGINE," +
                "WEB_SEARCH_RESULT_COUNT,WEB_SEARCH_TRUST_ENV,YACY_PASSWORD,YACY_QUERY_URL,YACY_USERNAME,YANDEX_WEB_SEARCH_API_KEY," +
                "YANDEX_WEB_SEARCH_CONFIG,YANDEX_WEB_SEARCH_URL,YOUCOM_API_KEY,YOUTUBE_LOADER_LANGUAGE,YOUTUBE_LOADER_PROXY_URL," +
                "YOUTUBE_LOADER_TRANSLATION"
        ).split(',').toSet()

    @Test
    fun everyProviderFieldIsARealWebSetting() {
        assertEquals(SEARCH_PROVIDERS.size, SEARCH_PROVIDERS.map { it.id }.toSet().size, "provider ids are unique")
        for (p in SEARCH_PROVIDERS) for (f in p.fields) assertTrue(f.key in webKeys, "${p.id}: ${f.key}")
        for (r in WEB_RULES) assertTrue(r.path.last() in webKeys)
        for (p in WEB_LISTS.keys) assertTrue(p.last() in webKeys)
    }

    @Test
    fun webChecks() {
        val off = obj("""{"web": {"ENABLE_WEB_SEARCH": false, "WEB_SEARCH_ENGINE": ""}}""")
        assertTrue(checkWeb(off).isEmpty())
        val on = off.put(path("web", "ENABLE_WEB_SEARCH"), JsonPrimitive(true))
        assertEquals(setOf("web.WEB_SEARCH_ENGINE"), checkWeb(on).keys)
        val external = on.put(path("web", "WEB_SEARCH_ENGINE"), JsonPrimitive("external"))
        assertEquals(setOf("web.EXTERNAL_WEB_SEARCH_URL"), checkWeb(external).keys)
        val ready = external.put(path("web", "EXTERNAL_WEB_SEARCH_URL"), JsonPrimitive("http://127.0.0.1:9/search"))
        assertTrue(checkWeb(ready).isEmpty())
        assertEquals(setOf("web"), webOnly(obj("""{"status": true, "TOP_K": 3, "web": {"A": 1}}""")).keys)
    }

    @Test
    fun audioChecksAndVoices() {
        val d = obj("""{"tts": {"ENGINE": "openai", "VOICE": "", "OPENAI_API_BASE_URL": "nope"}, "stt": {"ENGINE": ""}}""")
        assertEquals(setOf("tts.OPENAI_API_BASE_URL", "tts.VOICE"), checkAudio(d).keys)
        // contract/fixtures/audio-remote/voices.json
        val voices = voiceOptions(obj("""{"voices": [{"id": "v-a", "name": "Voice A"}, {"id": "alloy", "name": "alloy"}, {"name": "no id"}]}"""))
        assertEquals(listOf("v-a" to "Voice A", "alloy" to "alloy"), voices.map { it.value to it.label })
    }

    @Test
    fun imagesChecks() {
        val base =
            obj(
                """{"ENABLE_IMAGE_GENERATION": true, "IMAGE_GENERATION_ENGINE": "openai", "IMAGE_GENERATION_MODEL": "dall-e-3",
                "IMAGE_SIZE": "512x512", "IMAGES_OPENAI_API_BASE_URL": "https://api.openai.com/v1", "ENABLE_IMAGE_EDIT": false,
                "USER_PERMISSIONS": {"chat": {}}}""",
            )
        assertTrue(checkImages(base).isEmpty())
        assertEquals(setOf("IMAGE_SIZE"), checkImages(base.put(path("IMAGE_SIZE"), JsonPrimitive("auto"))).keys)
        val comfy =
            base
                .put(path("IMAGE_GENERATION_ENGINE"), JsonPrimitive("comfyui"))
                .put(path("COMFYUI_BASE_URL"), JsonPrimitive(""))
                .put(path("COMFYUI_WORKFLOW"), JsonPrimitive("{not json"))
        assertEquals(setOf("COMFYUI_BASE_URL", "COMFYUI_WORKFLOW"), checkImages(comfy).keys)
        assertFalse("USER_PERMISSIONS" in imagesOnly(base))
    }

    @Test
    fun codeChecks() {
        // contract/fixtures/configs/code_execution.json defaults
        val d =
            obj(
                """{"ENABLE_CODE_EXECUTION": true, "CODE_EXECUTION_ENGINE": "pyodide", "CODE_EXECUTION_JUPYTER_URL": "",
                "CODE_EXECUTION_JUPYTER_AUTH": "", "CODE_EXECUTION_JUPYTER_TIMEOUT": 60, "ENABLE_CODE_INTERPRETER": true,
                "CODE_INTERPRETER_ENGINE": "pyodide", "CODE_INTERPRETER_JUPYTER_URL": null, "CODE_INTERPRETER_JUPYTER_AUTH": ""}""",
            )
        assertTrue(checkCode(d).isEmpty())
        val jupyter =
            d
                .put(path("CODE_EXECUTION_ENGINE"), JsonPrimitive("jupyter"))
                .put(path("CODE_EXECUTION_JUPYTER_AUTH"), JsonPrimitive("token"))
        assertEquals(setOf("CODE_EXECUTION_JUPYTER_URL", "CODE_EXECUTION_JUPYTER_AUTH_TOKEN"), checkCode(jupyter).keys)
    }

    @Test
    fun embeddingChecks() {
        val d = obj("""{"RAG_EMBEDDING_ENGINE": "openai", "RAG_EMBEDDING_MODEL": " ", "openai_config": {"url": "", "key": ""}}""")
        assertEquals(setOf("RAG_EMBEDDING_MODEL", "openai_config.url"), checkEmbedding(d).keys)
        assertTrue(checkEmbedding(obj("""{"RAG_EMBEDDING_ENGINE": "", "RAG_EMBEDDING_MODEL": "m"}""")).isEmpty())
        assertEquals(setOf("RAG_EMBEDDING_ENGINE"), withoutStatus(obj("""{"status": true, "RAG_EMBEDDING_ENGINE": ""}""")).keys)
    }

    @Test
    fun bannersDecodeAndCheck() {
        // contract/fixtures/configs/banners.json ("set" response)
        val banners =
            ApiJson.decodeFromString(
                ListSerializer(Banner.serializer()),
                """[{"i18n": null, "id": "b1", "type": "warning", "title": null, "content": "Hello", "dismissible": true, "timestamp": 1700000001},
                {"i18n": {"de": {"content": "Hallo"}}, "id": "b2", "type": "custom-type", "title": "T", "content": "", "dismissible": false, "timestamp": 1700000002}]""",
            )
        assertEquals(listOf("b1", "b2"), banners.map { it.id })
        assertTrue(checkBanners(banners).isEmpty(), "a title alone is enough")
        assertEquals(setOf("1.content"), checkBanners(listOf(banners[0], newBanner())).keys)
        assertTrue(newBanner().id.isNotEmpty())
    }

    @Test
    fun suggestionsDecodeCleanAndCheck() {
        // contract/fixtures/configs/suggestions.json
        val parsed =
            suggestionsOf(
                ApiJson.parseToJsonElement(
                    """[{"title": ["Help me study", "vocabulary for an exam"], "content": "Help me study vocabulary"}, {"title": [], "content": ""}, 5]""",
                ),
            )
        assertEquals(2, parsed.size)
        assertEquals(listOf("Help me study", "vocabulary for an exam"), parsed[0].title)
        assertEquals(setOf("1.title", "1.content"), checkSuggestions(parsed).keys)
        assertEquals(PromptSuggestion(listOf("Plan"), "Plan a trip"), PromptSuggestion(listOf(" Plan ", " "), " Plan a trip ").cleaned())
        assertEquals(emptyList(), suggestionsOf(null))
    }

    @Test
    fun webhooks() {
        // contract/fixtures/notifications/events.json ("create" response)
        val w =
            ApiJson.decodeFromString(
                EventWebhook.serializer(),
                """{"id": "w1", "name": "Ops", "url": "http://127.0.0.1:9/hook", "enabled": true, "events": ["config.*"], "targets": null, "created_at": 1, "updated_at": 2}""",
            )
        assertEquals("config.*", w.toDraft().events)
        assertEquals("All events", eventsSummary(listOf("*")))
        assertEquals("All events", eventsSummary(null))
        assertEquals("user.*, config.updated", eventsSummary(listOf("user.*", "config.updated")))
        assertEquals(setOf("url", "events"), checkWebhook(WebhookDraft(url = "x", events = " , ")).keys)
        val body = webhookBody(WebhookDraft(name = " ", url = " https://h.example/x ", events = "user.*, config.*", enabled = false))
        assertEquals(obj("""{"name": null, "url": "https://h.example/x", "enabled": false, "events": ["user.*", "config.*"]}"""), body)
    }

    @Test
    fun configBackupFiles() {
        assertTrue(parseConfigBackup("""{"ui.enable_signup": false}""").isSuccess)
        assertTrue(parseConfigBackup("[1, 2]").isFailure)
        assertTrue(parseConfigBackup("{}").isFailure)
        assertTrue(parseConfigBackup("not json").isFailure)
    }

    @Test
    fun sectionsAndMoving() {
        assertEquals("general", sectionOf(null).id)
        assertEquals("documents", sectionOf("documents").id)
        assertEquals("general", sectionOf("nope").id)
        assertEquals("/admin/settings", sectionPath("general"))
        assertEquals("/admin/settings?section=audio", sectionPath("audio"))
        assertEquals(SECTIONS.size, SECTIONS.map { it.id }.toSet().size)
        assertEquals(listOf("b", "a", "c"), listOf("a", "b", "c").moved(0, 1))
        assertEquals(listOf("a", "b", "c"), listOf("a", "b", "c").moved(2, 1))
        assertEquals(listOf("a", "c", "b"), listOf("a", "b", "c").moved(2, -1))
    }
}
