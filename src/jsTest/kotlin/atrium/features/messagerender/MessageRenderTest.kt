package atrium.features.messagerender

import atrium.core.server.Message
import atrium.core.server.ServerJson
import atrium.core.server.StatusStep
import atrium.core.server.ToolCallStatus
import kotlinx.serialization.builtins.ListSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A reply as `GET /chats/{id}/thread` returned it from atrium-server (an imported `atrium.chats.v1` record). */
private const val REPLY =
    """{"id": "01a1395e-fddd-70b4-9caf-cf344b506fad", "chatId": "01a1395e-fddd-70b2-b113-621a48672524", "parentId": "01a1395e-fddd-70b3-a8ec-6d9548d2092a", "role": "assistant", "content": "Alpha [1] and beta [2].", "parts": [{"type": "reasoning", "text": "Let me think", "durationMs": 2300, "redacted": false}, {"type": "text", "text": "Alpha [1] and beta [2]."}, {"type": "tool_call", "id": "c1", "toolId": "builtin:web_search", "name": "web_search", "displayName": "Search the web", "arguments": {"query": "alpha"}, "status": "succeeded", "result": {"text": "[]", "files": [], "isError": false, "truncated": false}, "startedAt": "2026-10-14T07:00:00.000Z", "finishedAt": "2026-10-14T07:00:00.000Z"}, {"type": "code_execution", "id": "x1", "language": "python", "code": "print(2)", "status": "succeeded", "stdout": "2\n", "stderr": "", "result": null, "files": [], "durationMs": 120, "executedBy": "browser"}, {"type": "file", "file": {"id": "f9", "name": "plot.png", "mediaType": "image/png", "sizeBytes": 2048, "contentUrl": "/api/v1/files/f9/content"}, "origin": "code"}, {"type": "hologram", "beams": 3}], "attachments": [], "model": "mock", "modelName": "Mock", "arena": null, "status": "completed", "finishReason": "stop", "error": null, "citations": [{"index": 2, "sourceType": "knowledge", "sourceId": "f", "title": "beta.md", "url": null, "fileId": "f", "knowledgeBaseId": "kb", "snippets": [{"text": "Beta is an electron", "score": 0.5, "page": 3, "location": "Results > Q3"}]}, {"index": 1, "sourceType": "web", "sourceId": "https://www.example.org/a", "title": "", "url": null, "fileId": null, "knowledgeBaseId": null, "snippets": [{"text": "Alpha is helium", "score": 0.8, "page": null, "location": null}]}], "statusSteps": [{"id": "s1", "kind": "web_search", "text": "Searched", "done": true, "error": false, "hidden": false, "queries": ["alpha"], "links": [{"url": "https://example.org/a", "title": "Alpha page"}], "count": 1, "startedAt": "2026-10-14T07:00:00.000Z", "finishedAt": "2026-10-14T07:00:00.000Z"}], "usage": {"inputTokens": 10, "outputTokens": 20, "reasoningTokens": 5, "cachedInputTokens": 0, "estimated": false, "modelCalls": 2, "durationMs": 1500, "timeToFirstTokenMs": 300}, "followUps": ["What about gamma?"], "rating": null, "runId": null, "edited": false, "createdAt": "2026-10-14T07:00:00.000Z", "updatedAt": "2026-10-14T07:00:00.000Z", "completedAt": null}"""

private fun reply(json: String = REPLY): Message = ServerJson.decodeFromString(Message.serializer(), json)

private fun steps(json: String): List<StatusStep> = ServerJson.decodeFromString(ListSerializer(StatusStep.serializer()), json)

class BlocksTest {
    @Test
    fun partsInOrderUnknownOnesSkipped() {
        val blocks = Blocks.of(reply())
        assertEquals(listOf("p0", "p1", "p2", "p3", "p4"), blocks.map { it.key })
        val reasoning = assertIs<Block.Reasoning>(blocks[0])
        assertTrue(reasoning.done)
        assertEquals(2L, reasoning.seconds)
        assertEquals("Alpha [1] and beta [2].", assertIs<Block.Text>(blocks[1]).markdown)
        val tool = assertIs<Block.ToolCall>(blocks[2])
        assertEquals("Search the web", tool.name)
        assertEquals(ToolCallStatus.Succeeded, tool.status)
        assertTrue("\"query\": \"alpha\"" in tool.arguments, tool.arguments)
        assertFalse(tool.failed)
        val run = assertIs<Block.CodeRun>(blocks[3])
        assertEquals("2\n", run.stdout)
        assertEquals("browser", run.executedBy)
        assertFalse(run.running)
        assertTrue(assertIs<Block.File>(blocks[4]).isImage)
    }

    @Test
    fun argumentsBeingWrittenShowTheDraft() {
        val m =
            reply(
                REPLY.replace("\"arguments\": {\"query\": \"alpha\"}, \"status\": \"succeeded\"", "\"arguments\": {}, \"status\": \"running\""),
            )
        val tool = Blocks.of(m, mapOf("c1" to "{\"que")).filterIsInstance<Block.ToolCall>().single()
        assertEquals("{\"que", tool.arguments)
        assertEquals(ToolCallStatus.Running, tool.status)
    }

    @Test
    fun contentWithoutTextPartsStillShows() {
        val m = reply().copy(parts = emptyList(), content = "Imported text")
        assertEquals(listOf("Imported text"), Blocks.of(m).filterIsInstance<Block.Text>().map { it.markdown })
        val empty = reply().copy(parts = emptyList(), content = "")
        assertTrue(Blocks.of(empty).isEmpty())
    }

    @Test
    fun reasoningStillRunningHasNoDuration() {
        val m = reply(REPLY.replace("\"durationMs\": 2300", "\"durationMs\": null"))
        val r = assertIs<Block.Reasoning>(Blocks.of(m).first())
        assertFalse(r.done)
        assertNull(r.seconds)
    }

    @Test
    fun failedToolCalls() {
        val m = reply(REPLY.replace("\"isError\": false", "\"isError\": true"))
        val tool = Blocks.of(m).filterIsInstance<Block.ToolCall>().single()
        assertTrue(tool.failed)
        assertEquals("error", toolCallLabel(tool, active = false).second)
        assertEquals("Search the web failed", toolCallLabel(tool, active = false).first)
        val waiting = tool.copy(status = ToolCallStatus.PendingApproval, failed = false)
        assertEquals("waiting", toolCallLabel(waiting, active = true).second)
        assertEquals("Search the web was declined", toolCallLabel(tool.copy(status = ToolCallStatus.Denied), true).first)
    }

    @Test
    fun jsonHelpers() {
        assertTrue(Blocks.isJson("{\"a\": 1}"))
        assertFalse(Blocks.isJson("{not json"))
        assertEquals("{\n  \"a\": 1\n}", Blocks.prettyJson("{\"a\":1}"))
        assertEquals("plain", Blocks.prettyJson("plain"))
    }

    @Test
    fun reasoningLabels() {
        fun r(s: Long?) = Block.Reasoning("k", "", true, s, false)
        assertEquals("Thought for under a second", reasoningLabel(r(0)))
        assertEquals("Thought for 1 second", reasoningLabel(r(1)))
        assertEquals("Thought for 12 seconds", reasoningLabel(r(12)))
        assertEquals("Thought for 2 min", reasoningLabel(r(120)))
        assertEquals("Thought for 1 min 5 s", reasoningLabel(r(65)))
        assertEquals("Thinking…", reasoningLabel(r(null).copy(done = false)))
    }
}

class CitationsTest {
    @Test
    fun numberedByIndexWithTitlesAndLinks() {
        val sources = Citations.of(reply().citations)
        assertEquals(listOf(1, 2), sources.map { it.n })
        assertEquals("example.org", sources[0].title, "a web source without a title is named after its site")
        assertEquals("https://www.example.org/a", sources[0].url)
        assertEquals(SourceKind.Web, sources[0].kind)
        assertEquals(SourceKind.Knowledge, sources[1].kind)
        assertEquals(3, sources[1].passages.single().page)
        assertEquals("Results > Q3", sources[1].passages.single().location)
        assertEquals("f", sources[1].fileId)
        assertEquals(listOf("example.org", "beta.md"), Citations.titlesByNumber(sources))
    }

    @Test
    fun gapsInTheNumbering() {
        val sources = Citations.of(reply().citations).filter { it.n == 2 }
        assertEquals(listOf(null, "beta.md"), Citations.titlesByNumber(sources))
        assertTrue(Citations.titlesByNumber(emptyList()).isEmpty())
    }

    @Test
    fun markersAndHosts() {
        assertEquals(listOf(1, 3), Citations.markerNumbers("1, 3"))
        assertNull(Citations.markerNumbers("a"))
        assertNull(Citations.markerNumbers("1000"))
        assertEquals("example.org", Citations.host("https://www.example.org/x?y"))
        assertNull(Citations.host("ftp://x"))
        assertEquals(SourceKind.Memory, Citations.kindOf("memory"))
        assertEquals(SourceKind.Other, Citations.kindOf("hologram"))
    }
}

class StatusTest {
    private val now = "2026-10-14T07:00:00.000Z"

    private fun step(
        kind: String,
        done: Boolean,
        text: String = "",
        queries: String = "[]",
        count: String = "null",
        error: Boolean = false,
        hidden: Boolean = false,
    ) = """{"id": "$kind-$done", "kind": "$kind", "text": "$text", "done": $done, "error": $error, "hidden": $hidden, "queries": $queries, "links": [], "count": $count, "startedAt": "$now", "finishedAt": null}"""

    @Test
    fun ourWordsForKnownKinds() {
        val lines =
            Status.lines(
                steps(
                    "[" +
                        listOf(
                            step("query_generation", true, queries = "[\"alpha decay\"]"),
                            step("web_search", false, queries = "[\"alpha\"]"),
                            step("web_search", true, count = "3"),
                            step("knowledge_search", true, count = "1"),
                            step("knowledge_search", true, count = "0"),
                            step("tool", false, text = "Running Stamp"),
                            step("other", true, text = "Found {{count}} rows", count = "4"),
                            step("memory", true, hidden = true),
                        ).joinToString(",") + "]",
                ),
            )
        assertEquals(
            listOf(
                "Searching for “alpha decay”",
                "Searching the web for “alpha”",
                "Searched 3 sites",
                "Found 1 source",
                "No matching sources",
                "Running Stamp",
                "Found 4 rows",
            ),
            lines.map { it.text },
        )
    }

    @Test
    fun errorsUseTheServersWords() {
        val line = Status.lines(steps("[" + step("web_search", true, text = "The search service failed", error = true) + "]")).single()
        assertTrue(line.error)
        assertEquals("The search service failed", line.text)
    }

    @Test
    fun linksFromTheRecordedReply() {
        val line = Status.lines(reply().statusSteps).single()
        assertEquals("Searched 1 site", line.text)
        assertEquals("Alpha page", line.links.single().title)
    }
}

class CodeRunsTest {
    @Test
    fun onlyPythonRuns() {
        assertTrue(CodeRuns.runnable("python"))
        assertTrue(CodeRuns.runnable("Py"))
        assertFalse(CodeRuns.runnable("js"))
        assertFalse(CodeRuns.runnable(""))
    }

    @Test
    fun outputIsEscapedAndImagesAreOurs() {
        val html =
            CodeRuns.outputHtml(
                CodeRunState(
                    running = false,
                    status = "error",
                    stdout = "<script>x</script>",
                    stderr = "Traceback\nZeroDivisionError: division by zero",
                    error = "ZeroDivisionError: division by zero",
                    images = listOf("data:image/png;base64,AAAA", "https://evil.example/x.png", "/api/v1/files/f1/content"),
                    durationMs = 1520,
                ),
            )
        assertFalse("<script>" in html, html)
        assertTrue("&lt;script&gt;" in html, html)
        assertTrue("data-state=\"error\"" in html, html)
        assertTrue("Finished with an error" in html, html)
        assertTrue("1.5 s" in html, html)
        assertEquals(2, Regex("<img").findAll(html).count(), html)
        assertFalse("evil.example" in html, html)
    }

    @Test
    fun statesOfARun() {
        assertTrue("Starting Python" in CodeRuns.outputHtml(CodeRunState(running = true, starting = true)))
        assertTrue("Running" in CodeRuns.outputHtml(CodeRunState(running = true)))
        assertTrue("ran too long" in CodeRuns.outputHtml(CodeRunState(running = false, status = "timeout")))
        assertTrue("12 ms" in CodeRuns.outputHtml(CodeRunState(running = false, status = "ok", result = "4", durationMs = 12)))
    }

    @Test
    fun outputsBelongToTheirBlock() {
        val all = mapOf("m1:p1#0" to CodeRunState(running = true), "m1:p1#2" to CodeRunState(running = false, status = "ok"), "m1:p3#0" to CodeRunState(true))
        assertEquals(setOf(0, 2), CodeRuns.outputsFor("m1:p1", all).keys)
        assertEquals(setOf(0), CodeRuns.outputsFor("m1:p3", all).keys)
    }
}

class ErrorTextTest {
    @Test
    fun plainWordsForKnownCodes() {
        val m = reply(REPLY.replace("\"error\": null", "\"error\": {\"type\": \"x\", \"title\": \"Upstream\", \"status\": 502, \"code\": \"upstream_timeout\", \"detail\": null, \"requestId\": \"r\", \"errors\": []}"))
        assertNotNull(m.error)
        assertEquals("The model did not answer in time.", errorText(m.error))
        assertEquals("The reply failed.", errorText(null))
        val other = m.error.copy(code = "upstream_error", detail = "HTTP 500 from the model")
        assertEquals("HTTP 500 from the model", errorText(other))
    }

    @Test
    fun noCapacityHasItsOwnWordingOtherCodesStayGeneric() {
        val base = reply(
            REPLY.replace(
                "\"error\": null",
                "\"error\": {\"type\": \"x\", \"title\": \"No GPU capacity is available for this model right now.\", \"status\": 503, \"code\": \"no_capacity\", \"detail\": null, \"requestId\": \"r\", \"errors\": []}",
            ),
        )
        assertNotNull(base.error)
        assertEquals(
            "No GPUs are free for this model right now. Try again in a few minutes, or pick another model.",
            errorText(base.error),
            "both arrival forms carry the same code, so one wording covers a 503 problem and a stream error event",
        )
        // The detail (the upstream's own message) never overrides the friendly wording for no_capacity.
        assertEquals(
            "No GPUs are free for this model right now. Try again in a few minutes, or pick another model.",
            errorText(base.error.copy(detail = "No card could be started for this tap: runpod/A40 [SUPPLY_CONSTRAINT]")),
        )
        // Any other code keeps the generic error text.
        val generic = base.error.copy(code = "upstream_error", title = "A service this server depends on failed.", detail = "boom")
        assertEquals("boom", errorText(generic))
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
    fun numbersWithoutASourceStayText() {
        // Sources 1 and 3 exist, 2 does not (streaming.md §5.4: markers with no citation are left as typed).
        val r = Markdown.render("One [1], two [2], three [3].", listOf("A", null, "C"))
        assertEquals(2, Regex("data-mr-cite=").findAll(r.html).count(), r.html)
        assertTrue("two [2]" in r.html, r.html)
    }

    @Test
    fun pythonBlocksGetARunButtonAndTheirOutput() {
        val src = "```python\nprint(1)\n```\n\n```js\nx\n```\n\n```py\n2+2\n```"
        val plain = Markdown.render(src)
        assertFalse("data-mr-action=\"run\"" in plain.html, plain.html)
        val out = CodeRuns.outputHtml(CodeRunState(running = false, status = "ok", stdout = "1\n<b>", durationMs = 12))
        val r = Markdown.render(src, runOutputs = mapOf(0 to out))
        assertEquals(2, Regex("data-mr-action=\"run\"").findAll(r.html).count(), r.html)
        assertTrue("data-mr-fence=\"0\"" in r.html && "data-mr-fence=\"2\"" in r.html, r.html)
        assertTrue("data-testid=\"mr-code-output\"" in r.html, r.html)
        assertTrue("1\n&lt;b&gt;" in r.html, r.html)
        assertEquals(1, Regex("mr-code-output").findAll(r.html).count(), r.html)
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

class SandboxAssetTest {
    private val base = "http://127.0.0.1:8080/pyodide/"

    @Test
    fun onlyPyodideFilesAreServedToTheSandbox() {
        assertEquals("http://127.0.0.1:8080/pyodide/pyodide.asm.wasm", Pyodide.assetUrl("http://127.0.0.1:8080/pyodide/pyodide.asm.wasm", base))
        assertEquals("http://127.0.0.1:8080/pyodide/pkg/numpy.whl", Pyodide.assetUrl("http://127.0.0.1:8080/pyodide/pkg/numpy.whl?x=1", base))
        // The API, other folders and ways out of the folder are refused.
        for (url in listOf(
            "http://127.0.0.1:8080/api/v1/me",
            "http://127.0.0.1:8080/pyodide/../api/v1/me",
            "http://127.0.0.1:8080/pyodide/%2e%2e/api/v1/me",
            "http://127.0.0.1:8080/pyodide/.%2e/api/v1/me",
            "http://127.0.0.1:8080/pyodide/x%2f..%2f..%2fapi",
            "http://127.0.0.1:8080/pyodidex/a.js",
            "http://evil.example/pyodide/pyodide.js",
            "http://user:pw@127.0.0.1:8080/pyodide/pyodide.js",
            "not a url",
        )) {
            assertEquals(null, Pyodide.assetUrl(url, base), url)
        }
    }
}
