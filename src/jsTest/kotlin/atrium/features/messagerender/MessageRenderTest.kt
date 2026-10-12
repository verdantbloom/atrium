package atrium.features.messagerender

import atrium.core.api.ApiJson
import atrium.core.api.ChatMessage
import kotlinx.serialization.json.JsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun arr(s: String): JsonArray = ApiJson.parseToJsonElement(s) as JsonArray

private fun msg(s: String): ChatMessage = ApiJson.decodeFromString(ChatMessage.serializer(), s)

class CitationsTest {
    // contract/fixtures/pipeline-rag/knowledge.json (persisted sources of a knowledge-base reply), trimmed
    private val knowledge =
        arr(
            """[{"source": {"id": "k1", "type": "collection", "name": "Physics"},
               "document": ["# Radiation\nAlpha particles are helium nuclei.", "## Beta\nBeta particles are electrons."],
               "metadata": [{"name": "radiation.md", "file_id": "f1", "source": "radiation.md"},
                            {"name": "radiation.md", "file_id": "f1", "source": "radiation.md"}],
               "distances": [0.5062, 0.5025]}]""",
        )

    // contract/fixtures/pipeline-rag/web.json: one web_search source, three pages
    private val web =
        arr(
            """[{"source": {"name": "radiation", "type": "web_search", "urls": ["http://h/page/gamma", "http://h/page/beta"]},
               "document": ["Gamma rays are photons.", "Beta particles are electrons."],
               "metadata": [{"title": "Gamma page", "source": "http://h/page/gamma"}, {"title": "Beta page", "source": "http://h/page/beta"}],
               "distances": [0.54, 0.50]},
              {"source": {"type": "file", "id": "f2", "name": "particles.md"},
               "document": ["Neutrons are uncharged."], "metadata": [{"source": "particles.md", "name": "particles.md", "file_id": "f2"}]}]""",
        )

    @Test
    fun documentsOfOneKeyShareANumber() {
        val list = Citations.of(knowledge)
        assertEquals(1, list.size)
        val s = list[0]
        assertEquals(1, s.n)
        assertEquals("radiation.md", s.title)
        assertEquals(SourceKind.Knowledge, s.kind)
        assertEquals(2, s.passages.size)
        assertEquals(0.5062, s.passages[0].score)
        assertNull(s.url)
    }

    @Test
    fun distinctKeysAreNumberedInOrderLikeTheServerContext() {
        val list = Citations.of(web)
        assertEquals(listOf(1, 2, 3), list.map { it.n })
        assertEquals(listOf("Gamma page", "Beta page", "particles.md"), list.map { it.title })
        assertEquals("http://h/page/gamma", list[0].url)
        assertEquals(SourceKind.Web, list[0].kind)
        assertEquals(SourceKind.File, list[2].kind)
    }

    @Test
    fun urlCitationAndToolResultSources() {
        // contract/fixtures/pipeline-rag/socket.json (url_citation annotation) and pipeline-tools/legacy.json (tool result)
        val list =
            Citations.of(
                arr(
                    """[{"source": {"name": "Alpha page", "url": "http://h/page/alpha"}, "document": ["Alpha page"],
                         "metadata": [{"source": "http://h/page/alpha", "name": "Alpha page"}]},
                        {"source": {"name": "server:pt/get_weather"}, "document": ["{\"temp\": 21}"],
                         "metadata": [{"source": "server:pt/get_weather", "parameters": {"city": "Rome"}}], "tool_result": true}]""",
                ),
            )
        assertEquals("Alpha page", list[0].title)
        assertEquals(SourceKind.Web, list[0].kind)
        assertEquals(SourceKind.Tool, list[1].kind)
        assertEquals("server:pt/get_weather", list[1].title)
    }

    @Test
    fun emptyAndOddInput() {
        assertTrue(Citations.of(null).isEmpty())
        assertTrue(Citations.of(arr("""[1, "x", {"source": {}}]""")).isEmpty())
        val noDocs = Citations.of(arr("""[{"source": {"id": "s1", "name": "Doc"}}]"""))
        assertEquals("Doc", noDocs.single().title)
        // a falsy metadata.source falls back to source.id
        val fallback = Citations.of(arr("""[{"source": {"id": "abc"}, "document": ["t"], "metadata": [{"source": ""}]}]"""))
        assertEquals("abc", fallback.single().key)
    }

    @Test
    fun markersAndHosts() {
        assertEquals(listOf(1), Citations.markerNumbers("1"))
        assertEquals(listOf(1, 3), Citations.markerNumbers("1, 3"))
        assertNull(Citations.markerNumbers("a"))
        assertNull(Citations.markerNumbers(""))
        assertNull(Citations.markerNumbers("1,,2"))
        assertEquals("example.org", Citations.host("https://www.example.org/a?b"))
        assertNull(Citations.host("javascript:alert(1)"))
    }
}

class StatusTest {
    @Test
    fun webSearchSteps() {
        // contract/fixtures/pipeline-rag/web.json status events, in order
        val steps =
            Status.steps(
                arr(
                    """[{"action": "web_search", "description": "Searching the web", "done": false},
                        {"action": "web_search_queries_generated", "queries": ["radiation"], "done": false},
                        {"action": "web_search", "description": "Searched {{count}} sites", "urls": ["http://h/a", "http://h/b"],
                         "items": [{"link": "http://h/a", "title": "Alpha page"}, {"link": "http://h/b", "title": "Beta page"}], "done": true},
                        {"action": "knowledge_search", "query": "q", "done": true, "hidden": true}]""",
                ),
            )
        assertEquals(3, steps.size)
        assertEquals("Searching the web", steps[0].text)
        assertEquals("Searching the web for “radiation”", steps[1].text)
        assertEquals("Searched 2 sites", steps[2].text)
        assertEquals(listOf("Alpha page", "Beta page"), steps[2].links.map { it.title })
        assertTrue(steps[2].done)
    }

    @Test
    fun retrievalStepsAndErrors() {
        val steps =
            Status.steps(
                arr(
                    """[{"action": "queries_generated", "queries": [], "done": false},
                        {"action": "sources_retrieved", "count": 1, "done": true},
                        {"action": "sources_retrieved", "count": 3, "done": true},
                        {"action": "web_search", "description": "No search results found", "done": true, "error": true},
                        {"action": "context_compaction", "description": "Compacting", "done": false},
                        {"description": "Custom {{count}}", "done": true}]""",
                ),
            )
        assertEquals(
            listOf("Reading your files", "Found 1 source", "Found 3 sources", "No search results found", "Compacting", "Custom 0"),
            steps.map { it.text },
        )
        assertTrue(steps[3].error)
    }

    @Test
    fun unsafeLinksAreDropped() {
        val steps = Status.steps(arr("""[{"action": "web_search", "urls": ["javascript:alert(1)", "https://ok.example"], "done": true}]"""))
        assertEquals(listOf("https://ok.example"), steps.single().links.map { it.url })
    }
}

class BlocksTest {
    @Test
    fun outputItemsInOrderWithToolResults() {
        // contract/fixtures/pipeline-tools/native.json and streaming.md §4.3 item shapes
        val m =
            msg(
                """{"id": "a", "role": "assistant", "content": "It is 21 degrees.", "done": true, "output": [
                    {"type": "reasoning", "id": "r_1", "status": "completed", "content": [{"type": "output_text", "text": "Check weather."}],
                     "summary": null, "started_at": 1760011200.1, "ended_at": 1760011203.3, "duration": 3},
                    {"type": "function_call", "id": "call_w1", "call_id": "call_w1", "name": "get_weather",
                     "arguments": "{\"city\":\"Paris\"}", "status": "completed"},
                    {"type": "function_call_output", "id": "fco_1", "call_id": "call_w1",
                     "output": [{"type": "input_text", "text": "{\"temp\": 21}"}], "status": "completed"},
                    {"type": "message", "id": "msg_1", "status": "completed", "role": "assistant",
                     "content": [{"type": "output_text", "text": "It is 21 degrees."}]}]}""",
            )
        val blocks = Blocks.of(m, streaming = false)
        assertEquals(3, blocks.size)
        val r = assertIs<Block.Reasoning>(blocks[0])
        assertEquals("Check weather.", r.text)
        assertTrue(r.done)
        assertEquals(3L, r.seconds)
        val call = assertIs<Block.ToolCall>(blocks[1])
        assertEquals("get_weather", call.name)
        assertEquals("{\"temp\": 21}", call.result?.text)
        assertFalse(call.result!!.failed)
        assertEquals("It is 21 degrees.", assertIs<Block.Text>(blocks[2]).markdown)
    }

    @Test
    fun streamingReasoningHasNoDurationYet() {
        val m =
            msg(
                """{"id": "a", "role": "assistant", "content": "", "output": [
                    {"type": "reasoning", "id": "r_1", "status": "in_progress", "content": [{"type": "output_text", "text": "hmm"}]}]}""",
            )
        val r = assertIs<Block.Reasoning>(Blocks.of(m, streaming = true).single())
        assertFalse(r.done)
        assertNull(r.seconds)
        assertEquals("Thinking…", reasoningLabel(r))
        assertTrue(assertIs<Block.Reasoning>(Blocks.of(m, streaming = false).single()).done)
    }

    @Test
    fun failedToolAndCodeInterpreter() {
        val m =
            msg(
                """{"id": "a", "role": "assistant", "content": "", "output": [
                    {"type": "function_call", "id": "c_fail", "call_id": "c_fail", "name": "failing", "arguments": "{}", "status": "completed"},
                    {"type": "function_call_output", "call_id": "c_fail", "output": [{"type": "input_text", "text": "boom"}], "status": "failed"},
                    {"type": "open_webui:code_interpreter", "id": "ci_1", "status": "completed", "attributes": {"type": "code", "lang": "python"},
                     "lang": "python", "code": "\nprint(1)\n", "output": {"stdout": "1\n", "stderr": "", "result": null}, "duration": 2}]}""",
            )
        val blocks = Blocks.of(m, streaming = false)
        assertTrue(assertIs<Block.ToolCall>(blocks[0]).result!!.failed)
        val run = assertIs<Block.CodeRun>(blocks[1])
        assertEquals("print(1)", run.code)
        assertEquals("1\n", run.output?.stdout)
        assertEquals("", run.output?.result)
        assertEquals(2L, run.seconds)
    }

    @Test
    fun codeExecutionEvents() {
        val m =
            msg(
                """{"id": "a", "role": "assistant", "content": "Done.", "code_executions": [
                    {"type": "code_execution", "id": "x1", "code": "1+1", "language": "python", "result": {"output": "2"}}]}""",
            )
        val blocks = Blocks.of(m, streaming = false)
        assertEquals("Done.", assertIs<Block.Text>(blocks[0]).markdown)
        assertEquals("2", assertIs<Block.CodeRun>(blocks[1]).output?.stdout)
    }

    @Test
    fun contentWithReasoningTags() {
        val closed = Blocks.fromContent("<think>plan</think>\nHello", streaming = false)
        assertEquals("plan", assertIs<Block.Reasoning>(closed[0]).text)
        assertEquals("\nHello", assertIs<Block.Text>(closed[1]).markdown)
        val open = Blocks.fromContent("<thinking>still going", streaming = true)
        assertFalse(assertIs<Block.Reasoning>(open.single()).done)
        assertTrue(Blocks.fromContent("  ", streaming = false).isEmpty())
        assertEquals("a <think> b", assertIs<Block.Text>(Blocks.fromContent("a <think> b", false).single()).markdown)
    }

    @Test
    fun editedContentWinsOverOldItems() {
        val m =
            msg(
                """{"id": "a", "role": "assistant", "content": "Edited text", "done": true, "output": [
                    {"type": "message", "id": "msg_1", "content": [{"type": "output_text", "text": "Original"}]}]}""",
            )
        assertEquals("Edited text", assertIs<Block.Text>(Blocks.of(m, streaming = false).single()).markdown)
    }

    @Test
    fun jsonHelpers() {
        assertEquals("{\n  \"a\": 1\n}", Blocks.prettyJson("{\"a\":1}"))
        assertEquals("not json", Blocks.prettyJson("not json"))
        assertTrue(Blocks.isJson("[1]"))
        assertFalse(Blocks.isJson("{oops"))
        assertEquals("````\na ``` b\n````", fenced("a ``` b", ""))
    }

    @Test
    fun reasoningLabels() {
        fun r(s: Long?) = Block.Reasoning("k", "", true, s)
        assertEquals("Thought for under a second", reasoningLabel(r(0)))
        assertEquals("Thought for 1 second", reasoningLabel(r(1)))
        assertEquals("Thought for 12 seconds", reasoningLabel(r(12)))
        assertEquals("Thought for 2 min", reasoningLabel(r(120)))
        assertEquals("Thought for 1 min 5 s", reasoningLabel(r(65)))
        assertEquals("Thought it through", reasoningLabel(r(null)))
    }
}

class InlineMathTest {
    private fun find(s: String) = InlineMath.find(s, s.indexOfFirst { it == '$' || it == '\\' }, s.length)

    @Test
    fun delimiters() {
        assertEquals("x^2", find("\$x^2\$ is")?.tex)
        assertEquals("a+b", find("\\(a+b\\)")?.tex)
        val display = find("\$\$\\sum_i i\$\$")
        assertEquals("\\sum_i i", display?.tex)
        assertTrue(display!!.display)
        assertTrue(find("\\[x\\]")!!.display)
    }

    @Test
    fun moneyAndUnclosedAreNotMath() {
        assertNull(find("costs \$5 and \$10"))
        assertNull(find("\$ x\$"))
        assertNull(find("\$x"))
        assertNull(find("\$\$x"))
        assertNull(find("\\(x"))
        assertNull(InlineMath.find("US\$5 and US\$6", 2, 14))
    }
}

class MarkdownTest {
    @Test
    fun basicsAndSafety() {
        val html = Markdown.render("# Title\n\n**bold** <script>alert(1)</script> [x](javascript:alert(1)) [ok](https://example.org)").html
        assertTrue("<h1>Title</h1>" in html, html)
        assertTrue("<strong>bold</strong>" in html, html)
        assertFalse("<script" in html, html)
        assertTrue("&lt;script&gt;" in html, html)
        assertFalse("href=\"javascript:" in html, html)
        assertTrue("href=\"https://example.org\"" in html, html)
        assertTrue("rel=\"noopener noreferrer\"" in html, html)
        assertTrue("target=\"_blank\"" in html, html)
    }

    @Test
    fun codeBlocksHaveAToolbar() {
        val r = Markdown.render("```python\nprint('hi')\n```")
        assertTrue(r.usesCode)
        assertFalse(r.usesMath)
        assertTrue("data-mr-action=\"copy\"" in r.html, r.html)
        assertTrue("data-mr-action=\"download\"" in r.html, r.html)
        assertTrue("Download as snippet.py" in r.html, r.html)
        assertTrue("print('hi')" in r.html || "print(&#39;hi&#39;)" in r.html, r.html)
        assertTrue("message-render-code-lang\">python<" in r.html, r.html)
    }

    @Test
    fun unclosedFenceStillRendersAsCode() {
        val r = Markdown.render("Here:\n```js\nconst a = 1", caret = true)
        assertTrue("<pre" in r.html && "const a = 1" in r.html, r.html)
        assertTrue(r.html.indexOf(Markdown.CARET) > r.html.indexOf("const a = 1"), r.html)
    }

    @Test
    fun mathNeedsKatexAndShowsSourceMeanwhile() {
        val r = Markdown.render("Euler: \$e^{i\\pi}+1=0\$\n\n\$\$\n\\int_0^1 x\\,dx\n\$\$")
        assertTrue(r.usesMath)
        assertTrue("message-render-math-src" in r.html, r.html)
        assertTrue("message-render-math-block" in r.html, r.html)
        assertTrue("e^{i\\pi}+1=0" in r.html, r.html)
        // an unclosed block (still streaming) is plain text
        val partial = Markdown.render("\$\$\n\\int x")
        assertFalse(partial.usesMath, partial.html)
    }

    @Test
    fun citationsOnlyForKnownSources() {
        val r = Markdown.render("Alpha [1] and both [1, 2], not [3], link [1](https://a.example) `[1]`", listOf("A", "B"))
        assertEquals(3, Regex("data-mr-cite=").findAll(r.html).count(), r.html)
        assertTrue("[3]" in r.html, r.html)
        assertTrue("<code>[1]</code>" in r.html, r.html)
        assertTrue("aria-label=\"Source 1: A\"" in r.html, r.html)
        val none = Markdown.render("See [1].")
        assertFalse("data-mr-cite" in none.html, none.html)
    }

    @Test
    fun tablesScrollInTheirOwnBox() {
        val html = Markdown.render("| a | b |\n|---|---|\n| 1 | 2 |").html
        assertTrue("class=\"message-render-table\"" in html, html)
        assertTrue("<th>a</th>" in html, html)
    }

    @Test
    fun imagesLoadLazilyAndBadSchemesAreDropped() {
        val html = Markdown.render("![dot](data:image/png;base64,AAAA) ![bad](javascript:alert(1))").html
        assertTrue("loading=\"lazy\"" in html, html)
        assertTrue("src=\"data:image/png;base64,AAAA\"" in html, html)
        assertFalse("src=\"javascript:" in html, html)
        assertEquals(1, Regex("<img").findAll(html).count(), html)
    }

    @Test
    fun caretGoesInsideTheLastBlock() {
        assertEquals("<p>hi<span class=\"message-render-caret seam-caret\" aria-hidden=\"true\"></span></p>", Markdown.withCaret("<p>hi</p>\n"))
        val list = Markdown.render("- a\n- b", caret = true).html
        assertTrue("b<span class=\"message-render-caret seam-caret\"" in list, list)
    }

    @Test
    fun onlySafeImageUrls() {
        assertEquals("/api/v1/files/x/content", safeImageUrl("/api/v1/files/x/content"))
        assertEquals("data:image/png;base64,AA", safeImageUrl("data:image/png;base64,AA"))
        assertEquals("https://img.example/a.png", safeImageUrl("https://img.example/a.png"))
        assertNull(safeImageUrl("//evil.example/a.png"))
        assertNull(safeImageUrl("javascript:alert(1)"))
        assertNull(safeImageUrl("data:text/html,<b>x</b>"))
    }

    @Test
    fun fileNames() {
        assertEquals("snippet.py", CodeFiles.fileName("python"))
        assertEquals("snippet.kt", CodeFiles.fileName("Kotlin"))
        assertEquals("Dockerfile", CodeFiles.fileName("dockerfile"))
        assertEquals("snippet.txt", CodeFiles.fileName(""))
        assertNotNull(CodeFiles.fileName("whatever"))
    }
}
