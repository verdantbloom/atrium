// Recorded from atrium-server with owc mock-llm by scripts/capture-streams.mjs. Do not edit by hand.
@file:Suppress("ktlint")

package atrium.core.runs

/** Real SSE bodies and responses, keyed by scenario (see scripts/capture-streams.mjs). */
object RecordedStreams {
    val basic: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":1,"run":{"id":"01a13906-2d23-7174-ba23-0365e34e70f6","kind":"send","chatId":"01a13906-2d16-73fe-9b9c-87b7c819f02b","status":"queued","messageIds":["01a13906-2d23-7176-8532-f5eaf5a5c426"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13906-2d23-7174-ba23-0365e34e70f6/events","pendingInputs":[],"createdAt":"2026-10-14T06:07:48.515Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a13906-2d23-7175-a392-4cdb3cc38f73","chatId":"01a13906-2d16-73fe-9b9c-87b7c819f02b","parentId":null,"role":"user","content":"Hello there","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-14T06:07:48.516Z","updatedAt":"2026-10-14T06:07:48.516Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":2,"chatId":"01a13906-2d16-73fe-9b9c-87b7c819f02b","messageIds":["01a13906-2d23-7176-8532-f5eaf5a5c426"],"models":["mock"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":3,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","parentId":"01a13906-2d23-7175-a392-4cdb3cc38f73","model":"mock","modelName":"mock"}

id: 4
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":4,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":"Of. Same politely fully across of text same"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":5,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" simple that fine given of every harness given of replies"}

id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":6,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" request. Without simple without tokens here fixtures steady replies. Here"}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":7,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" fixtures mock. Every fine testing is testing every throughput kotlin prompt"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":8,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" stable inference and real stream cost. Stable prompt stay stable."}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":9,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" Tokens time rust same kotlin benchmark measures steady here is"}

id: 10
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":10,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" quick measures same. A steady steady is. Model fully stream"}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":11,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" inference. Harness the tokens fixtures under every. Mock configurable load"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":12,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" open measures load benchmark seed benchmark load. First simple. First"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":13,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" stable for that inference kotlin replies fixtures this while open"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":14,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" quick deterministic kotlin a the kotlin real time ports rust"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":15,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" and latency kotlin inference stable prompt server deterministic latency model"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":16,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" first prompt and and. Webui while measures. Testing. Measures here."}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":17,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" Is that deterministic so words. Token mock is model testing."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":18,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" First. Steady of. Steady ports. Server for answers real measures"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":19,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" here webui request open steady while. Request same seed time"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":20,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" configurable request harness simple. The throughput latency load of without"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":21,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" with cost mock runs fully. Runs answers stay benchmark remains"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":22,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" server deterministic given tokens for server seed steady. Latency that"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":23,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" stable load kotlin are token. Testing fine replies is fine"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":24,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" server."}

id: 25
event: usage.updated
data: {"type":"usage.updated","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":25,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1004,"timeToFirstTokenMs":8}}

id: 26
event: message.completed
data: {"type":"message.completed","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":26,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","message":{"id":"01a13906-2d23-7176-8532-f5eaf5a5c426","chatId":"01a13906-2d16-73fe-9b9c-87b7c819f02b","parentId":"01a13906-2d23-7175-a392-4cdb3cc38f73","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1004,"timeToFirstTokenMs":8},"followUps":[],"rating":null,"runId":"01a13906-2d23-7174-ba23-0365e34e70f6","edited":false,"createdAt":"2026-10-14T06:07:48.517Z","updatedAt":"2026-10-14T06:07:51.531Z","completedAt":"2026-10-14T06:07:51.531Z"}}

id: 27
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":27,"chatId":"01a13906-2d16-73fe-9b9c-87b7c819f02b","title":"Hello there"}

id: 28
event: run.completed
data: {"type":"run.completed","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":28,"status":"completed","error":null}

"""

    val resumeAfter5: String =
        """id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":6,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" request. Without simple without tokens here fixtures steady replies. Here"}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":7,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" fixtures mock. Every fine testing is testing every throughput kotlin prompt"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":8,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" stable inference and real stream cost. Stable prompt stay stable."}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":9,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" Tokens time rust same kotlin benchmark measures steady here is"}

id: 10
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":10,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" quick measures same. A steady steady is. Model fully stream"}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":11,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" inference. Harness the tokens fixtures under every. Mock configurable load"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":12,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" open measures load benchmark seed benchmark load. First simple. First"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":13,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" stable for that inference kotlin replies fixtures this while open"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":14,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" quick deterministic kotlin a the kotlin real time ports rust"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":15,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" and latency kotlin inference stable prompt server deterministic latency model"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":16,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" first prompt and and. Webui while measures. Testing. Measures here."}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":17,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" Is that deterministic so words. Token mock is model testing."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":18,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" First. Steady of. Steady ports. Server for answers real measures"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":19,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" here webui request open steady while. Request same seed time"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":20,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" configurable request harness simple. The throughput latency load of without"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":21,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" with cost mock runs fully. Runs answers stay benchmark remains"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":22,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" server deterministic given tokens for server seed steady. Latency that"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":23,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" stable load kotlin are token. Testing fine replies is fine"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":24,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","partIndex":0,"text":" server."}

id: 25
event: usage.updated
data: {"type":"usage.updated","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":25,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1004,"timeToFirstTokenMs":8}}

id: 26
event: message.completed
data: {"type":"message.completed","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":26,"messageId":"01a13906-2d23-7176-8532-f5eaf5a5c426","message":{"id":"01a13906-2d23-7176-8532-f5eaf5a5c426","chatId":"01a13906-2d16-73fe-9b9c-87b7c819f02b","parentId":"01a13906-2d23-7175-a392-4cdb3cc38f73","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1004,"timeToFirstTokenMs":8},"followUps":[],"rating":null,"runId":"01a13906-2d23-7174-ba23-0365e34e70f6","edited":false,"createdAt":"2026-10-14T06:07:48.517Z","updatedAt":"2026-10-14T06:07:51.531Z","completedAt":"2026-10-14T06:07:51.531Z"}}

id: 27
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":27,"chatId":"01a13906-2d16-73fe-9b9c-87b7c819f02b","title":"Hello there"}

id: 28
event: run.completed
data: {"type":"run.completed","runId":"01a13906-2d23-7174-ba23-0365e34e70f6","seq":28,"status":"completed","error":null}

"""

    val runSnapshot: String =
        """{"id":"01a13906-2d23-7174-ba23-0365e34e70f6","kind":"send","chatId":"01a13906-2d16-73fe-9b9c-87b7c819f02b","status":"completed","messageIds":["01a13906-2d23-7176-8532-f5eaf5a5c426"],"models":["mock"],"error":null,"lastEventId":28,"eventsUrl":"/api/v1/runs/01a13906-2d23-7174-ba23-0365e34e70f6/events","pendingInputs":[],"createdAt":"2026-10-14T06:07:48.515Z","startedAt":"2026-10-14T06:07:48.517Z","finishedAt":"2026-10-14T06:07:54.146Z","snapshot":[{"id":"01a13906-2d23-7176-8532-f5eaf5a5c426","chatId":"01a13906-2d16-73fe-9b9c-87b7c819f02b","parentId":"01a13906-2d23-7175-a392-4cdb3cc38f73","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1004,"timeToFirstTokenMs":8},"followUps":[],"rating":null,"runId":"01a13906-2d23-7174-ba23-0365e34e70f6","edited":false,"createdAt":"2026-10-14T06:07:48.517Z","updatedAt":"2026-10-14T06:07:51.531Z","completedAt":"2026-10-14T06:07:51.531Z"}]}"""

    val reasoning: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":1,"run":{"id":"01a13906-433c-73d3-8836-608ba9b785f0","kind":"send","chatId":"01a13906-4336-7110-881b-3ef3981fb1b2","status":"queued","messageIds":["01a13906-433c-73d5-9e66-4088939ba17a"],"models":["mock-reasoner"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13906-433c-73d3-8836-608ba9b785f0/events","pendingInputs":[],"createdAt":"2026-10-14T06:07:54.172Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a13906-433c-73d4-b7b5-7576fc5b6c80","chatId":"01a13906-4336-7110-881b-3ef3981fb1b2","parentId":null,"role":"user","content":"Think about it","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-14T06:07:54.173Z","updatedAt":"2026-10-14T06:07:54.173Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":2,"chatId":"01a13906-4336-7110-881b-3ef3981fb1b2","messageIds":["01a13906-433c-73d5-9e66-4088939ba17a"],"models":["mock-reasoner"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":3,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","parentId":"01a13906-433c-73d4-b7b5-7576fc5b6c80","model":"mock-reasoner","modelName":"mock-reasoner"}

id: 4
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":4,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":0,"text":"Kotlin. While model real measures server real remains"}

id: 5
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":5,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":0,"text":" seed so tokens open here. Every given prompt. Seed mock"}

id: 6
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":6,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":0,"text":" webui real. Tokens a is are same inference the tokens"}

id: 7
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":7,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":0,"text":" quick. Given. Fine rust stay politely ports answers. Request and"}

id: 8
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":8,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":0,"text":" the given remains fully steady. While load a of same."}

id: 9
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":9,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":0,"text":" Here first."}

id: 10
event: reasoning.completed
data: {"type":"reasoning.completed","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":10,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":0,"durationMs":255,"redacted":false}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":11,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":"Under configurable without words cost kotlin seed"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":12,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" stay answers a real that stream for configurable kotlin tokens"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":13,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" replies configurable in every server request across replies simple steady"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":14,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" benchmark cost words for first measures ports under every. Replies"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":15,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" under kotlin webui webui stable. Replies text that simple measures"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":16,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" testing deterministic across testing. A seed measures stay in answers."}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":17,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" Given. Webui text are tokens across stream here fully latency."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":18,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" Replies in here mock without inference testing benchmark so. That"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":19,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" quick tokens harness. Open answers returns token inference every quick"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":20,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" token replies kotlin fixtures and rust seed while. Ports stable"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":21,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" in of time runs kotlin of benchmark rust. Harness inference."}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":22,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" Stay model. Kotlin simple stream. Real testing fine seed this"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":23,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" stay across deterministic here replies. For tokens latency webui fixtures"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":24,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" inference in politely of request and fixtures mock testing a"}

id: 25
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":25,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" seed server open the text tokens. Throughput fixtures simple stream that"}

id: 26
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":26,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" every. Real across testing with configurable open throughput inference"}

id: 27
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":27,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" for inference. Tokens tokens are tokens real that server. In real"}

id: 28
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":28,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" so tokens without cost. Benchmark stay testing benchmark this latency"}

id: 29
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":29,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" real load answers time load with real fixtures answers request"}

id: 30
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":30,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" request cost open. This steady inference that fixtures token under"}

id: 31
event: message.delta
data: {"type":"message.delta","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":31,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","partIndex":1,"text":" seed this."}

id: 32
event: usage.updated
data: {"type":"usage.updated","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":32,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","usage":{"inputTokens":69,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1262,"timeToFirstTokenMs":11}}

id: 33
event: message.completed
data: {"type":"message.completed","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":33,"messageId":"01a13906-433c-73d5-9e66-4088939ba17a","message":{"id":"01a13906-433c-73d5-9e66-4088939ba17a","chatId":"01a13906-4336-7110-881b-3ef3981fb1b2","parentId":"01a13906-433c-73d4-b7b5-7576fc5b6c80","role":"assistant","content":"Under configurable without words cost kotlin seed stay answers a real that stream for configurable kotlin tokens replies configurable in every server request across replies simple steady benchmark cost words for first measures ports under every. Replies under kotlin webui webui stable. Replies text that simple measures testing deterministic across testing. A seed measures stay in answers. Given. Webui text are tokens across stream here fully latency. Replies in here mock without inference testing benchmark so. That quick tokens harness. Open answers returns token inference every quick token replies kotlin fixtures and rust seed while. Ports stable in of time runs kotlin of benchmark rust. Harness inference. Stay model. Kotlin simple stream. Real testing fine seed this stay across deterministic here replies. For tokens latency webui fixtures inference in politely of request and fixtures mock testing a seed server open the text tokens. Throughput fixtures simple stream that every. Real across testing with configurable open throughput inference for inference. Tokens tokens are tokens real that server. In real so tokens without cost. Benchmark stay testing benchmark this latency real load answers time load with real fixtures answers request request cost open. This steady inference that fixtures token under seed this.","parts":[{"type":"reasoning","text":"Kotlin. While model real measures server real remains seed so tokens open here. Every given prompt. Seed mock webui real. Tokens a is are same inference the tokens quick. Given. Fine rust stay politely ports answers. Request and the given remains fully steady. While load a of same. Here first.","durationMs":255,"redacted":false},{"type":"text","text":"Under configurable without words cost kotlin seed stay answers a real that stream for configurable kotlin tokens replies configurable in every server request across replies simple steady benchmark cost words for first measures ports under every. Replies under kotlin webui webui stable. Replies text that simple measures testing deterministic across testing. A seed measures stay in answers. Given. Webui text are tokens across stream here fully latency. Replies in here mock without inference testing benchmark so. That quick tokens harness. Open answers returns token inference every quick token replies kotlin fixtures and rust seed while. Ports stable in of time runs kotlin of benchmark rust. Harness inference. Stay model. Kotlin simple stream. Real testing fine seed this stay across deterministic here replies. For tokens latency webui fixtures inference in politely of request and fixtures mock testing a seed server open the text tokens. Throughput fixtures simple stream that every. Real across testing with configurable open throughput inference for inference. Tokens tokens are tokens real that server. In real so tokens without cost. Benchmark stay testing benchmark this latency real load answers time load with real fixtures answers request request cost open. This steady inference that fixtures token under seed this."}],"attachments":[],"model":"mock-reasoner","modelName":"mock-reasoner","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":69,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1262,"timeToFirstTokenMs":11},"followUps":[],"rating":null,"runId":"01a13906-433c-73d3-8836-608ba9b785f0","edited":false,"createdAt":"2026-10-14T06:07:54.174Z","updatedAt":"2026-10-14T06:07:57.966Z","completedAt":"2026-10-14T06:07:57.965Z"}}

id: 34
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":34,"chatId":"01a13906-4336-7110-881b-3ef3981fb1b2","title":"Think about it"}

id: 35
event: run.completed
data: {"type":"run.completed","runId":"01a13906-433c-73d3-8836-608ba9b785f0","seq":35,"status":"completed","error":null}

"""

    val tools: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":1,"run":{"id":"01a13906-5f06-72e3-8775-46511d796c02","kind":"send","chatId":"01a13906-5f01-7077-a0d3-3589a26abe22","status":"queued","messageIds":["01a13906-5f06-72e5-b485-635e0b9dcde3"],"models":["mock-tools"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13906-5f06-72e3-8775-46511d796c02/events","pendingInputs":[],"createdAt":"2026-10-14T06:08:01.286Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a13906-5f06-72e4-9361-a1167aec01d2","chatId":"01a13906-5f01-7077-a0d3-3589a26abe22","parentId":null,"role":"user","content":"Use a tool","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-14T06:08:01.286Z","updatedAt":"2026-10-14T06:08:01.286Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":2,"chatId":"01a13906-5f01-7077-a0d3-3589a26abe22","messageIds":["01a13906-5f06-72e5-b485-635e0b9dcde3"],"models":["mock-tools"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":3,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","parentId":"01a13906-5f06-72e4-9361-a1167aec01d2","model":"mock-tools","modelName":"mock-tools"}

id: 4
event: tool_call.started
data: {"type":"tool_call.started","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":4,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":0,"toolCallId":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page"}

id: 5
event: tool_call.arguments_delta
data: {"type":"tool_call.arguments_delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":5,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","toolCallId":"call_fba49a7af5bc","delta":"{\"url\":\""}

id: 6
event: tool_call.arguments_delta
data: {"type":"tool_call.arguments_delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":6,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","toolCallId":"call_fba49a7af5bc","delta":"mock\"}"}

id: 7
event: usage.updated
data: {"type":"usage.updated","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":7,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","usage":{"inputTokens":69,"outputTokens":1,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":12,"timeToFirstTokenMs":1}}

id: 8
event: tool_call.updated
data: {"type":"tool_call.updated","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":8,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","toolCall":{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"running","result":null,"startedAt":"2026-10-14T06:08:01.291Z","finishedAt":null}}

id: 9
event: tool_call.updated
data: {"type":"tool_call.updated","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":9,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","toolCall":{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"running","result":null,"startedAt":"2026-10-14T06:08:01.291Z","finishedAt":null}}

id: 10
event: status.updated
data: {"type":"status.updated","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":10,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","step":{"id":"tool_call_fba49a7af5bc_0","kind":"page_fetch","text":"mock","done":true,"error":false,"hidden":false,"queries":[],"links":[],"count":null,"startedAt":"2026-10-14T06:08:01.303Z","finishedAt":"2026-10-14T06:08:01.303Z"}}

id: 11
event: tool_call.updated
data: {"type":"tool_call.updated","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":11,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","toolCall":{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"failed","result":{"text":"Could not read the page: Only http and https URLs without credentials can be read.","files":[],"isError":true,"truncated":false},"startedAt":"2026-10-14T06:08:01.291Z","finishedAt":"2026-10-14T06:08:01.303Z"}}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":12,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":"Are every mock webui words across"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":13,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" cost returns tokens. Rust so steady here model real quick"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":14,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" fine configurable real runs latency while remains in. Stable testing"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":15,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" stable replies across replies are runs kotlin seed and latency"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":16,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" kotlin token ports deterministic time testing benchmark inference. Request in"}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":17,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" simple. Mock and kotlin of open real mock model across"}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":18,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" same for mock. Fine while with time rust fully under"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":19,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" quick. Runs so replies replies remains. Politely model without while."}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":20,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" Rust open fine fine token this first inference server server"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":21,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" the is model rust every open kotlin fixtures fully measures inference"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":22,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" prompt stable stream text while under this runs are"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":23,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" quick are politely prompt quick answers so words. Measures here"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":24,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" model. Mock is cost. Replies measures rust remains prompt so tokens"}

id: 25
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":25,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" configurable real stable the. This of load without throughput steady"}

id: 26
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":26,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" for mock stay inference of fixtures request simple every open"}

id: 27
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":27,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" politely. Fixtures is. Benchmark load with steady harness stay that"}

id: 28
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":28,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" inference same seed rust text seed politely. The. Time token"}

id: 29
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":29,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" of model ports is stable mock. Same steady stay steady"}

id: 30
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":30,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" harness that here. For. Prompt time time are steady token"}

id: 31
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":31,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" given returns testing are. Without testing. Ports replies text throughput"}

id: 32
event: message.delta
data: {"type":"message.delta","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":32,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","partIndex":1,"text":" returns testing cost."}

id: 33
event: usage.updated
data: {"type":"usage.updated","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":33,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","usage":{"inputTokens":153,"outputTokens":201,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":2,"durationMs":1014,"timeToFirstTokenMs":1}}

id: 34
event: message.completed
data: {"type":"message.completed","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":34,"messageId":"01a13906-5f06-72e5-b485-635e0b9dcde3","message":{"id":"01a13906-5f06-72e5-b485-635e0b9dcde3","chatId":"01a13906-5f01-7077-a0d3-3589a26abe22","parentId":"01a13906-5f06-72e4-9361-a1167aec01d2","role":"assistant","content":"Are every mock webui words across cost returns tokens. Rust so steady here model real quick fine configurable real runs latency while remains in. Stable testing stable replies across replies are runs kotlin seed and latency kotlin token ports deterministic time testing benchmark inference. Request in simple. Mock and kotlin of open real mock model across same for mock. Fine while with time rust fully under quick. Runs so replies replies remains. Politely model without while. Rust open fine fine token this first inference server server the is model rust every open kotlin fixtures fully measures inference prompt stable stream text while under this runs are quick are politely prompt quick answers so words. Measures here model. Mock is cost. Replies measures rust remains prompt so tokens configurable real stable the. This of load without throughput steady for mock stay inference of fixtures request simple every open politely. Fixtures is. Benchmark load with steady harness stay that inference same seed rust text seed politely. The. Time token of model ports is stable mock. Same steady stay steady harness that here. For. Prompt time time are steady token given returns testing are. Without testing. Ports replies text throughput returns testing cost.","parts":[{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"failed","result":{"text":"Could not read the page: Only http and https URLs without credentials can be read.","files":[],"isError":true,"truncated":false},"startedAt":"2026-10-14T06:08:01.291Z","finishedAt":"2026-10-14T06:08:01.303Z"},{"type":"text","text":"Are every mock webui words across cost returns tokens. Rust so steady here model real quick fine configurable real runs latency while remains in. Stable testing stable replies across replies are runs kotlin seed and latency kotlin token ports deterministic time testing benchmark inference. Request in simple. Mock and kotlin of open real mock model across same for mock. Fine while with time rust fully under quick. Runs so replies replies remains. Politely model without while. Rust open fine fine token this first inference server server the is model rust every open kotlin fixtures fully measures inference prompt stable stream text while under this runs are quick are politely prompt quick answers so words. Measures here model. Mock is cost. Replies measures rust remains prompt so tokens configurable real stable the. This of load without throughput steady for mock stay inference of fixtures request simple every open politely. Fixtures is. Benchmark load with steady harness stay that inference same seed rust text seed politely. The. Time token of model ports is stable mock. Same steady stay steady harness that here. For. Prompt time time are steady token given returns testing are. Without testing. Ports replies text throughput returns testing cost."}],"attachments":[],"model":"mock-tools","modelName":"mock-tools","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[{"id":"tool_call_fba49a7af5bc_0","kind":"page_fetch","text":"mock","done":true,"error":false,"hidden":false,"queries":[],"links":[],"count":null,"startedAt":"2026-10-14T06:08:01.303Z","finishedAt":"2026-10-14T06:08:01.303Z"}],"usage":{"inputTokens":153,"outputTokens":201,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":2,"durationMs":1014,"timeToFirstTokenMs":1},"followUps":[],"rating":null,"runId":"01a13906-5f06-72e3-8775-46511d796c02","edited":false,"createdAt":"2026-10-14T06:08:01.287Z","updatedAt":"2026-10-14T06:08:04.312Z","completedAt":"2026-10-14T06:08:04.312Z"}}

id: 35
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":35,"chatId":"01a13906-5f01-7077-a0d3-3589a26abe22","title":"Use a tool"}

id: 36
event: run.completed
data: {"type":"run.completed","runId":"01a13906-5f06-72e3-8775-46511d796c02","seq":36,"status":"completed","error":null}

"""

    val compare: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13906-7515-7131-b642-81b45029407c","seq":1,"run":{"id":"01a13906-7515-7131-b642-81b45029407c","kind":"send","chatId":"01a13906-7510-72da-bf74-49c9f7f4f68c","status":"queued","messageIds":["01a13906-7515-7133-a53a-c02a79e3df74","01a13906-7515-7134-af22-9aee8b8ee30f"],"models":["mock","mock-reasoner"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13906-7515-7131-b642-81b45029407c/events","pendingInputs":[],"createdAt":"2026-10-14T06:08:06.933Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a13906-7515-7132-988c-50591933b2ec","chatId":"01a13906-7510-72da-bf74-49c9f7f4f68c","parentId":null,"role":"user","content":"Compare","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-14T06:08:06.934Z","updatedAt":"2026-10-14T06:08:06.934Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13906-7515-7131-b642-81b45029407c","seq":2,"chatId":"01a13906-7510-72da-bf74-49c9f7f4f68c","messageIds":["01a13906-7515-7133-a53a-c02a79e3df74","01a13906-7515-7134-af22-9aee8b8ee30f"],"models":["mock","mock-reasoner"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13906-7515-7131-b642-81b45029407c","seq":3,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","parentId":"01a13906-7515-7132-988c-50591933b2ec","model":"mock","modelName":"mock"}

id: 4
event: message.started
data: {"type":"message.started","runId":"01a13906-7515-7131-b642-81b45029407c","seq":4,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","parentId":"01a13906-7515-7132-988c-50591933b2ec","model":"mock-reasoner","modelName":"mock-reasoner"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":5,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":"Seed runs load kotlin real steady fully with is"}

id: 6
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":6,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":0,"text":"Deterministic replies the cost fully same. Deterministic"}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":7,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" deterministic. Answers fine same are stream for with model this"}

id: 8
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":8,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":0,"text":" politely. Configurable server runs with stay stream of fine remains. Returns"}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":9,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" inference time so. Rust in here server for here under"}

id: 10
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":10,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":0,"text":" text the. Runs inference remains words returns time fixtures fully"}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":11,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" seed. Given model words benchmark harness replies mock of load"}

id: 12
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":12,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":0,"text":" steady inference. Are are request. Configurable. Fixtures benchmark so stay"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":13,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" for while webui fixtures so. Under mock and and remains"}

id: 14
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":14,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":0,"text":" in for fully stay quick real every testing fixtures kotlin"}

id: 15
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":15,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":0,"text":" words. Fixtures."}

id: 16
event: reasoning.completed
data: {"type":"reasoning.completed","runId":"01a13906-7515-7131-b642-81b45029407c","seq":16,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":0,"durationMs":254,"redacted":false}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":17,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" kotlin mock that time and with this mock ports for."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":18,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":"Seed runs load kotlin real steady fully"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":19,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" Mock replies fixtures configurable is request seed text stable without"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":20,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" with is deterministic. Answers fine same are stream for with"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":21,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" across open every real deterministic fixtures throughput fine here replies"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":22,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" model this inference time so. Rust in here server for"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":23,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" remains returns fully throughput. Same request replies time seed deterministic"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":24,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" here under seed. Given model words benchmark harness replies mock"}

id: 25
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":25,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" remains mock harness stay fixtures answers answers fixtures a rust"}

id: 26
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":26,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" of load for while webui fixtures so. Under mock and"}

id: 27
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":27,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" and measures load seed prompt prompt is inference a open"}

id: 28
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":28,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" and remains kotlin mock that time and with this mock"}

id: 29
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":29,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" remains first the real. The that replies server configurable without"}

id: 30
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":30,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" ports for. Mock replies fixtures configurable is request seed text"}

id: 31
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":31,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" fine time throughput benchmark webui open inference. Measures benchmark. Server"}

id: 32
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":32,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" stable without across open every real deterministic fixtures throughput fine"}

id: 33
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":33,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" words. Without remains steady text replies this configurable open harness"}

id: 34
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":34,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" here replies remains returns fully throughput. Same request replies time"}

id: 35
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":35,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" that load while politely this. Rust in time stable cost same"}

id: 36
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":36,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" seed deterministic remains mock harness stay fixtures answers answers fixtures"}

id: 37
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":37,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" a without steady under under stream prompt fine. For latency"}

id: 38
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":38,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" a rust and measures load seed prompt prompt is inference"}

id: 39
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":39,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" inference simple given. Open fixtures while model of across that"}

id: 40
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":40,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" a open remains first the real. The that replies server configurable"}

id: 41
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":41,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" throughput configurable. In fully with returns harness load are runs"}

id: 42
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":42,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" without fine time throughput benchmark webui open inference. Measures"}

id: 43
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":43,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" rust harness inference benchmark so tokens. Politely cost testing this"}

id: 44
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":44,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" benchmark. Server words. Without remains steady text replies this configurable open"}

id: 45
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":45,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","partIndex":0,"text":" testing so time model fine fully same tokens first fixtures."}

id: 46
event: usage.updated
data: {"type":"usage.updated","runId":"01a13906-7515-7131-b642-81b45029407c","seq":46,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","usage":{"inputTokens":67,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1002,"timeToFirstTokenMs":7}}

id: 47
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":47,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" harness that load while politely this. Rust in time stable"}

id: 48
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":48,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" cost same a without steady under under stream prompt fine."}

id: 49
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":49,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" For latency inference simple given. Open fixtures while model of"}

id: 50
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":50,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" across that throughput configurable. In fully with returns harness load"}

id: 51
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":51,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" are runs rust harness inference benchmark so tokens. Politely cost"}

id: 52
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":52,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" testing this testing so time model fine fully same tokens"}

id: 53
event: message.delta
data: {"type":"message.delta","runId":"01a13906-7515-7131-b642-81b45029407c","seq":53,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","partIndex":1,"text":" first fixtures."}

id: 54
event: usage.updated
data: {"type":"usage.updated","runId":"01a13906-7515-7131-b642-81b45029407c","seq":54,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","usage":{"inputTokens":67,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1262,"timeToFirstTokenMs":12}}

id: 55
event: message.completed
data: {"type":"message.completed","runId":"01a13906-7515-7131-b642-81b45029407c","seq":55,"messageId":"01a13906-7515-7133-a53a-c02a79e3df74","message":{"id":"01a13906-7515-7133-a53a-c02a79e3df74","chatId":"01a13906-7510-72da-bf74-49c9f7f4f68c","parentId":"01a13906-7515-7132-988c-50591933b2ec","role":"assistant","content":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while webui fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark webui open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures.","parts":[{"type":"text","text":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while webui fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark webui open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":67,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1002,"timeToFirstTokenMs":7},"followUps":[],"rating":null,"runId":"01a13906-7515-7131-b642-81b45029407c","edited":false,"createdAt":"2026-10-14T06:08:06.935Z","updatedAt":"2026-10-14T06:08:09.946Z","completedAt":"2026-10-14T06:08:09.945Z"}}

id: 56
event: message.completed
data: {"type":"message.completed","runId":"01a13906-7515-7131-b642-81b45029407c","seq":56,"messageId":"01a13906-7515-7134-af22-9aee8b8ee30f","message":{"id":"01a13906-7515-7134-af22-9aee8b8ee30f","chatId":"01a13906-7510-72da-bf74-49c9f7f4f68c","parentId":"01a13906-7515-7132-988c-50591933b2ec","role":"assistant","content":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while webui fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark webui open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures.","parts":[{"type":"reasoning","text":"Deterministic replies the cost fully same. Deterministic politely. Configurable server runs with stay stream of fine remains. Returns text the. Runs inference remains words returns time fixtures fully steady inference. Are are request. Configurable. Fixtures benchmark so stay in for fully stay quick real every testing fixtures kotlin words. Fixtures.","durationMs":254,"redacted":false},{"type":"text","text":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while webui fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark webui open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures."}],"attachments":[],"model":"mock-reasoner","modelName":"mock-reasoner","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":67,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1262,"timeToFirstTokenMs":12},"followUps":[],"rating":null,"runId":"01a13906-7515-7131-b642-81b45029407c","edited":false,"createdAt":"2026-10-14T06:08:06.935Z","updatedAt":"2026-10-14T06:08:10.727Z","completedAt":"2026-10-14T06:08:10.727Z"}}

id: 57
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13906-7515-7131-b642-81b45029407c","seq":57,"chatId":"01a13906-7510-72da-bf74-49c9f7f4f68c","title":"Compare"}

id: 58
event: run.completed
data: {"type":"run.completed","runId":"01a13906-7515-7131-b642-81b45029407c","seq":58,"status":"completed","error":null}

"""

    val regenerate: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":1,"run":{"id":"01a13906-8e21-73c3-b1ed-e006f201173b","kind":"regenerate","chatId":"01a13906-2d16-73fe-9b9c-87b7c819f02b","status":"queued","messageIds":["01a13906-8e21-73c4-99cb-775846784db5"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13906-8e21-73c3-b1ed-e006f201173b/events","pendingInputs":[],"createdAt":"2026-10-14T06:08:13.345Z","startedAt":null,"finishedAt":null},"userMessage":null}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":2,"chatId":"01a13906-2d16-73fe-9b9c-87b7c819f02b","messageIds":["01a13906-8e21-73c4-99cb-775846784db5"],"models":["mock"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":3,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","parentId":"01a13906-2d23-7175-a392-4cdb3cc38f73","model":"mock","modelName":"mock"}

id: 4
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":4,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":"Of. Same politely fully across of text same simple"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":5,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" that fine given of every harness given of replies request."}

id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":6,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" Without simple without tokens here fixtures steady replies. Here fixtures"}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":7,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" mock. Every fine testing is testing every throughput kotlin prompt"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":8,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" stable inference and real stream cost. Stable prompt stay stable."}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":9,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" Tokens time rust same kotlin benchmark measures steady here is"}

id: 10
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":10,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" quick measures same. A steady steady is. Model fully stream"}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":11,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" inference. Harness the tokens fixtures under every. Mock configurable load"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":12,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" open measures load benchmark seed benchmark load. First simple. First"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":13,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" stable for that inference kotlin replies fixtures this while open"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":14,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" quick deterministic kotlin a the kotlin real time ports rust"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":15,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" and latency kotlin inference stable prompt server deterministic latency model"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":16,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" first prompt and and. Webui while measures. Testing. Measures here."}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":17,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" Is that deterministic so words. Token mock is model testing."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":18,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" First. Steady of. Steady ports. Server for answers real measures"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":19,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" here webui request open steady while. Request same seed time"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":20,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" configurable request harness simple. The throughput latency load of without with"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":21,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" cost mock runs fully. Runs answers stay benchmark remains"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":22,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" server deterministic given tokens for server seed steady. Latency that stable"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":23,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","partIndex":0,"text":" load kotlin are token. Testing fine replies is fine server."}

id: 24
event: usage.updated
data: {"type":"usage.updated","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":24,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1002,"timeToFirstTokenMs":7}}

id: 25
event: message.completed
data: {"type":"message.completed","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":25,"messageId":"01a13906-8e21-73c4-99cb-775846784db5","message":{"id":"01a13906-8e21-73c4-99cb-775846784db5","chatId":"01a13906-2d16-73fe-9b9c-87b7c819f02b","parentId":"01a13906-2d23-7175-a392-4cdb3cc38f73","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1002,"timeToFirstTokenMs":7},"followUps":[],"rating":null,"runId":"01a13906-8e21-73c3-b1ed-e006f201173b","edited":false,"createdAt":"2026-10-14T06:08:13.346Z","updatedAt":"2026-10-14T06:08:16.358Z","completedAt":"2026-10-14T06:08:16.358Z"}}

id: 26
event: run.completed
data: {"type":"run.completed","runId":"01a13906-8e21-73c3-b1ed-e006f201173b","seq":26,"status":"completed","error":null}

"""

    val cancelled: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13906-a1c5-7260-b894-605b13fd4b46","seq":1,"run":{"id":"01a13906-a1c5-7260-b894-605b13fd4b46","kind":"send","chatId":"01a13906-a1c0-7001-9efb-0447043b1d7f","status":"queued","messageIds":["01a13906-a1c5-7262-aad2-1d10bea15606"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13906-a1c5-7260-b894-605b13fd4b46/events","pendingInputs":[],"createdAt":"2026-10-14T06:08:18.373Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a13906-a1c5-7261-bdc9-2d5e27534b53","chatId":"01a13906-a1c0-7001-9efb-0447043b1d7f","parentId":null,"role":"user","content":"Write a lot","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-14T06:08:18.374Z","updatedAt":"2026-10-14T06:08:18.374Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13906-a1c5-7260-b894-605b13fd4b46","seq":2,"chatId":"01a13906-a1c0-7001-9efb-0447043b1d7f","messageIds":["01a13906-a1c5-7262-aad2-1d10bea15606"],"models":["mock"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13906-a1c5-7260-b894-605b13fd4b46","seq":3,"messageId":"01a13906-a1c5-7262-aad2-1d10bea15606","parentId":"01a13906-a1c5-7261-bdc9-2d5e27534b53","model":"mock","modelName":"mock"}

id: 4
event: message.delta
data: {"type":"message.delta","runId":"01a13906-a1c5-7260-b894-605b13fd4b46","seq":4,"messageId":"01a13906-a1c5-7262-aad2-1d10bea15606","partIndex":0,"text":"Every deterministic token while remains cost harness while prompt"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a13906-a1c5-7260-b894-605b13fd4b46","seq":5,"messageId":"01a13906-a1c5-7262-aad2-1d10bea15606","partIndex":0,"text":" ports given measures stream politely webui without request text throughput."}

id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a13906-a1c5-7260-b894-605b13fd4b46","seq":6,"messageId":"01a13906-a1c5-7262-aad2-1d10bea15606","partIndex":0,"text":" Webui this with a fully runs so. Remains throughput stay"}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a13906-a1c5-7260-b894-605b13fd4b46","seq":7,"messageId":"01a13906-a1c5-7262-aad2-1d10bea15606","partIndex":0,"text":" deterministic first token every with the given cost while here"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a13906-a1c5-7260-b894-605b13fd4b46","seq":8,"messageId":"01a13906-a1c5-7262-aad2-1d10bea15606","partIndex":0,"text":" ports in. Webui latency throughput are seed server fixtures seed."}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a13906-a1c5-7260-b894-605b13fd4b46","seq":9,"messageId":"01a13906-a1c5-7262-aad2-1d10bea15606","partIndex":0,"text":" With stream fine latency that are stream token stream tokens."}

id: 10
event: usage.updated
data: {"type":"usage.updated","runId":"01a13906-a1c5-7260-b894-605b13fd4b46","seq":10,"messageId":"01a13906-a1c5-7262-aad2-1d10bea15606","usage":{"inputTokens":96,"outputTokens":99,"reasoningTokens":0,"cachedInputTokens":0,"estimated":true,"modelCalls":1,"durationMs":303,"timeToFirstTokenMs":7}}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13906-a1c5-7260-b894-605b13fd4b46","seq":11,"messageId":"01a13906-a1c5-7262-aad2-1d10bea15606","partIndex":0,"text":" Open"}

id: 12
event: message.completed
data: {"type":"message.completed","runId":"01a13906-a1c5-7260-b894-605b13fd4b46","seq":12,"messageId":"01a13906-a1c5-7262-aad2-1d10bea15606","message":{"id":"01a13906-a1c5-7262-aad2-1d10bea15606","chatId":"01a13906-a1c0-7001-9efb-0447043b1d7f","parentId":"01a13906-a1c5-7261-bdc9-2d5e27534b53","role":"assistant","content":"Every deterministic token while remains cost harness while prompt ports given measures stream politely webui without request text throughput. Webui this with a fully runs so. Remains throughput stay deterministic first token every with the given cost while here ports in. Webui latency throughput are seed server fixtures seed. With stream fine latency that are stream token stream tokens. Open","parts":[{"type":"text","text":"Every deterministic token while remains cost harness while prompt ports given measures stream politely webui without request text throughput. Webui this with a fully runs so. Remains throughput stay deterministic first token every with the given cost while here ports in. Webui latency throughput are seed server fixtures seed. With stream fine latency that are stream token stream tokens. Open"}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"cancelled","finishReason":"cancelled","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":96,"outputTokens":99,"reasoningTokens":0,"cachedInputTokens":0,"estimated":true,"modelCalls":1,"durationMs":303,"timeToFirstTokenMs":7},"followUps":[],"rating":null,"runId":"01a13906-a1c5-7260-b894-605b13fd4b46","edited":false,"createdAt":"2026-10-14T06:08:18.375Z","updatedAt":"2026-10-14T06:08:18.681Z","completedAt":"2026-10-14T06:08:18.681Z"}}

id: 13
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13906-a1c5-7260-b894-605b13fd4b46","seq":13,"chatId":"01a13906-a1c0-7001-9efb-0447043b1d7f","title":"Write a lot"}

id: 14
event: run.completed
data: {"type":"run.completed","runId":"01a13906-a1c5-7260-b894-605b13fd4b46","seq":14,"status":"cancelled","error":null}

"""

    val sendResponse: String =
        """{"userMessage":{"id":"01a13906-a1c5-7261-bdc9-2d5e27534b53","chatId":"01a13906-a1c0-7001-9efb-0447043b1d7f","parentId":null,"role":"user","content":"Write a lot","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-14T06:08:18.374Z","updatedAt":"2026-10-14T06:08:18.374Z","completedAt":null},"run":{"id":"01a13906-a1c5-7260-b894-605b13fd4b46","kind":"send","chatId":"01a13906-a1c0-7001-9efb-0447043b1d7f","status":"queued","messageIds":["01a13906-a1c5-7262-aad2-1d10bea15606"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13906-a1c5-7260-b894-605b13fd4b46/events","pendingInputs":[],"createdAt":"2026-10-14T06:08:18.373Z","startedAt":null,"finishedAt":null}}"""
}
