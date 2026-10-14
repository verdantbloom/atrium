// Recorded from atrium-server with owc mock-llm by scripts/capture-streams.mjs. Do not edit by hand.
@file:Suppress("ktlint")

package atrium.core.runs

/** Real SSE bodies and responses, keyed by scenario (see scripts/capture-streams.mjs). */
object RecordedStreams {
    val basic: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":1,"run":{"id":"01a13917-3a9e-719e-b0f2-a991120f0c69","kind":"send","chatId":"01a13917-3a86-7108-be3a-7407b96cf439","status":"queued","messageIds":["01a13917-3a9e-71a0-96ad-d7802cbd4da9"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13917-3a9e-719e-b0f2-a991120f0c69/events","pendingInputs":[],"createdAt":"2026-10-14T06:26:26.078Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a13917-3a9e-719f-9142-f8f266a537a1","chatId":"01a13917-3a86-7108-be3a-7407b96cf439","parentId":null,"role":"user","content":"Hello there","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-14T06:26:26.083Z","updatedAt":"2026-10-14T06:26:26.083Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":2,"chatId":"01a13917-3a86-7108-be3a-7407b96cf439","messageIds":["01a13917-3a9e-71a0-96ad-d7802cbd4da9"],"models":["mock"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":3,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","parentId":"01a13917-3a9e-719f-9142-f8f266a537a1","model":"mock","modelName":"mock"}

id: 4
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":4,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":"Of. Same politely"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":5,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" fully across of text same simple that fine given of every"}

id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":6,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" harness given of replies request. Without simple without tokens here"}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":7,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" fixtures steady replies. Here fixtures mock. Every fine testing is"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":8,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" testing every throughput kotlin prompt stable inference and real stream"}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":9,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" cost. Stable prompt stay stable. Tokens time rust same kotlin"}

id: 10
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":10,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" benchmark measures steady here is quick measures same. A steady"}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":11,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" steady is. Model fully stream inference. Harness the tokens fixtures"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":12,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" under every. Mock configurable load open measures load benchmark seed"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":13,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" benchmark load. First simple. First stable for that inference kotlin"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":14,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" replies fixtures this while open quick deterministic kotlin a the"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":15,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" kotlin real time ports rust and latency kotlin inference stable"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":16,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" prompt server deterministic latency model first prompt and and. Webui"}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":17,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" while measures. Testing. Measures here. Is that deterministic so words."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":18,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" Token mock is model testing. First. Steady of. Steady ports."}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":19,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" Server for answers real measures here webui request open steady"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":20,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" while. Request same seed time configurable request harness simple. The throughput"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":21,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" latency load of without with cost mock runs fully. Runs"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":22,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" answers stay benchmark remains server deterministic given tokens for server"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":23,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" seed steady. Latency that stable load kotlin are token. Testing"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":24,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" fine replies is fine server."}

id: 25
event: usage.updated
data: {"type":"usage.updated","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":25,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1013,"timeToFirstTokenMs":19}}

id: 26
event: message.completed
data: {"type":"message.completed","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":26,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","message":{"id":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","chatId":"01a13917-3a86-7108-be3a-7407b96cf439","parentId":"01a13917-3a9e-719f-9142-f8f266a537a1","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1013,"timeToFirstTokenMs":19},"followUps":[],"rating":null,"runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","edited":false,"createdAt":"2026-10-14T06:26:26.084Z","updatedAt":"2026-10-14T06:26:29.145Z","completedAt":"2026-10-14T06:26:29.144Z"}}

id: 27
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":27,"chatId":"01a13917-3a86-7108-be3a-7407b96cf439","title":"Hello there"}

id: 28
event: run.completed
data: {"type":"run.completed","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":28,"status":"completed","error":null}

"""

    val resumeAfter5: String =
        """id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":6,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" harness given of replies request. Without simple without tokens here"}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":7,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" fixtures steady replies. Here fixtures mock. Every fine testing is"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":8,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" testing every throughput kotlin prompt stable inference and real stream"}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":9,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" cost. Stable prompt stay stable. Tokens time rust same kotlin"}

id: 10
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":10,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" benchmark measures steady here is quick measures same. A steady"}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":11,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" steady is. Model fully stream inference. Harness the tokens fixtures"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":12,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" under every. Mock configurable load open measures load benchmark seed"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":13,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" benchmark load. First simple. First stable for that inference kotlin"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":14,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" replies fixtures this while open quick deterministic kotlin a the"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":15,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" kotlin real time ports rust and latency kotlin inference stable"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":16,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" prompt server deterministic latency model first prompt and and. Webui"}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":17,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" while measures. Testing. Measures here. Is that deterministic so words."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":18,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" Token mock is model testing. First. Steady of. Steady ports."}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":19,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" Server for answers real measures here webui request open steady"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":20,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" while. Request same seed time configurable request harness simple. The throughput"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":21,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" latency load of without with cost mock runs fully. Runs"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":22,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" answers stay benchmark remains server deterministic given tokens for server"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":23,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" seed steady. Latency that stable load kotlin are token. Testing"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":24,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","partIndex":0,"text":" fine replies is fine server."}

id: 25
event: usage.updated
data: {"type":"usage.updated","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":25,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1013,"timeToFirstTokenMs":19}}

id: 26
event: message.completed
data: {"type":"message.completed","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":26,"messageId":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","message":{"id":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","chatId":"01a13917-3a86-7108-be3a-7407b96cf439","parentId":"01a13917-3a9e-719f-9142-f8f266a537a1","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1013,"timeToFirstTokenMs":19},"followUps":[],"rating":null,"runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","edited":false,"createdAt":"2026-10-14T06:26:26.084Z","updatedAt":"2026-10-14T06:26:29.145Z","completedAt":"2026-10-14T06:26:29.144Z"}}

id: 27
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":27,"chatId":"01a13917-3a86-7108-be3a-7407b96cf439","title":"Hello there"}

id: 28
event: run.completed
data: {"type":"run.completed","runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","seq":28,"status":"completed","error":null}

"""

    val runSnapshot: String =
        """{"id":"01a13917-3a9e-719e-b0f2-a991120f0c69","kind":"send","chatId":"01a13917-3a86-7108-be3a-7407b96cf439","status":"completed","messageIds":["01a13917-3a9e-71a0-96ad-d7802cbd4da9"],"models":["mock"],"error":null,"lastEventId":28,"eventsUrl":"/api/v1/runs/01a13917-3a9e-719e-b0f2-a991120f0c69/events","pendingInputs":[],"createdAt":"2026-10-14T06:26:26.078Z","startedAt":"2026-10-14T06:26:26.094Z","finishedAt":"2026-10-14T06:26:31.763Z","snapshot":[{"id":"01a13917-3a9e-71a0-96ad-d7802cbd4da9","chatId":"01a13917-3a86-7108-be3a-7407b96cf439","parentId":"01a13917-3a9e-719f-9142-f8f266a537a1","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1013,"timeToFirstTokenMs":19},"followUps":[],"rating":null,"runId":"01a13917-3a9e-719e-b0f2-a991120f0c69","edited":false,"createdAt":"2026-10-14T06:26:26.084Z","updatedAt":"2026-10-14T06:26:29.145Z","completedAt":"2026-10-14T06:26:29.144Z"}]}"""

    val reasoning: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":1,"run":{"id":"01a13917-50ee-72a5-9263-b0fabe4aca89","kind":"send","chatId":"01a13917-50e8-71fb-8438-f335b40ab34f","status":"queued","messageIds":["01a13917-50ee-72a7-ac6f-1fa7f28dc3c4"],"models":["mock-reasoner"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13917-50ee-72a5-9263-b0fabe4aca89/events","pendingInputs":[],"createdAt":"2026-10-14T06:26:31.790Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a13917-50ee-72a6-b8e8-28c78ac95f7b","chatId":"01a13917-50e8-71fb-8438-f335b40ab34f","parentId":null,"role":"user","content":"Think about it","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-14T06:26:31.791Z","updatedAt":"2026-10-14T06:26:31.791Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":2,"chatId":"01a13917-50e8-71fb-8438-f335b40ab34f","messageIds":["01a13917-50ee-72a7-ac6f-1fa7f28dc3c4"],"models":["mock-reasoner"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":3,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","parentId":"01a13917-50ee-72a6-b8e8-28c78ac95f7b","model":"mock-reasoner","modelName":"mock-reasoner"}

id: 4
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":4,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":0,"text":"Kotlin. While model real measures server real"}

id: 5
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":5,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":0,"text":" remains seed so tokens open here. Every given prompt. Seed mock"}

id: 6
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":6,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":0,"text":" webui real. Tokens a is are same inference the tokens"}

id: 7
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":7,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":0,"text":" quick. Given. Fine rust stay politely ports answers. Request and"}

id: 8
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":8,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":0,"text":" the given remains fully steady. While load a of same."}

id: 9
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":9,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":0,"text":" Here first."}

id: 10
event: reasoning.completed
data: {"type":"reasoning.completed","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":10,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":0,"durationMs":254,"redacted":false}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":11,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":"Under configurable without words cost kotlin seed"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":12,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" stay answers a real that stream for configurable kotlin tokens"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":13,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" replies configurable in every server request across replies simple steady"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":14,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" benchmark cost words for first measures ports under every. Replies"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":15,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" under kotlin webui webui stable. Replies text that simple measures"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":16,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" testing deterministic across testing. A seed measures stay in answers."}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":17,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" Given. Webui text are tokens across stream here fully latency."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":18,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" Replies in here mock without inference testing benchmark so. That"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":19,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" quick tokens harness. Open answers returns token inference every quick"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":20,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" token replies kotlin fixtures and rust seed while. Ports stable"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":21,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" in of time runs kotlin of benchmark rust. Harness inference."}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":22,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" Stay model. Kotlin simple stream. Real testing fine seed this"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":23,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" stay across deterministic here replies. For tokens latency webui fixtures"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":24,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" inference in politely of request and fixtures mock testing a seed"}

id: 25
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":25,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" server open the text tokens. Throughput fixtures simple stream that"}

id: 26
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":26,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" every. Real across testing with configurable open throughput inference for"}

id: 27
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":27,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" inference. Tokens tokens are tokens real that server. In real"}

id: 28
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":28,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" so tokens without cost. Benchmark stay testing benchmark this latency"}

id: 29
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":29,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" real load answers time load with real fixtures answers request"}

id: 30
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":30,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" request cost open. This steady inference that fixtures token under"}

id: 31
event: message.delta
data: {"type":"message.delta","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":31,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","partIndex":1,"text":" seed this."}

id: 32
event: usage.updated
data: {"type":"usage.updated","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":32,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","usage":{"inputTokens":69,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1262,"timeToFirstTokenMs":12}}

id: 33
event: message.completed
data: {"type":"message.completed","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":33,"messageId":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","message":{"id":"01a13917-50ee-72a7-ac6f-1fa7f28dc3c4","chatId":"01a13917-50e8-71fb-8438-f335b40ab34f","parentId":"01a13917-50ee-72a6-b8e8-28c78ac95f7b","role":"assistant","content":"Under configurable without words cost kotlin seed stay answers a real that stream for configurable kotlin tokens replies configurable in every server request across replies simple steady benchmark cost words for first measures ports under every. Replies under kotlin webui webui stable. Replies text that simple measures testing deterministic across testing. A seed measures stay in answers. Given. Webui text are tokens across stream here fully latency. Replies in here mock without inference testing benchmark so. That quick tokens harness. Open answers returns token inference every quick token replies kotlin fixtures and rust seed while. Ports stable in of time runs kotlin of benchmark rust. Harness inference. Stay model. Kotlin simple stream. Real testing fine seed this stay across deterministic here replies. For tokens latency webui fixtures inference in politely of request and fixtures mock testing a seed server open the text tokens. Throughput fixtures simple stream that every. Real across testing with configurable open throughput inference for inference. Tokens tokens are tokens real that server. In real so tokens without cost. Benchmark stay testing benchmark this latency real load answers time load with real fixtures answers request request cost open. This steady inference that fixtures token under seed this.","parts":[{"type":"reasoning","text":"Kotlin. While model real measures server real remains seed so tokens open here. Every given prompt. Seed mock webui real. Tokens a is are same inference the tokens quick. Given. Fine rust stay politely ports answers. Request and the given remains fully steady. While load a of same. Here first.","durationMs":254,"redacted":false},{"type":"text","text":"Under configurable without words cost kotlin seed stay answers a real that stream for configurable kotlin tokens replies configurable in every server request across replies simple steady benchmark cost words for first measures ports under every. Replies under kotlin webui webui stable. Replies text that simple measures testing deterministic across testing. A seed measures stay in answers. Given. Webui text are tokens across stream here fully latency. Replies in here mock without inference testing benchmark so. That quick tokens harness. Open answers returns token inference every quick token replies kotlin fixtures and rust seed while. Ports stable in of time runs kotlin of benchmark rust. Harness inference. Stay model. Kotlin simple stream. Real testing fine seed this stay across deterministic here replies. For tokens latency webui fixtures inference in politely of request and fixtures mock testing a seed server open the text tokens. Throughput fixtures simple stream that every. Real across testing with configurable open throughput inference for inference. Tokens tokens are tokens real that server. In real so tokens without cost. Benchmark stay testing benchmark this latency real load answers time load with real fixtures answers request request cost open. This steady inference that fixtures token under seed this."}],"attachments":[],"model":"mock-reasoner","modelName":"mock-reasoner","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":69,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1262,"timeToFirstTokenMs":12},"followUps":[],"rating":null,"runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","edited":false,"createdAt":"2026-10-14T06:26:31.792Z","updatedAt":"2026-10-14T06:26:35.587Z","completedAt":"2026-10-14T06:26:35.587Z"}}

id: 34
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":34,"chatId":"01a13917-50e8-71fb-8438-f335b40ab34f","title":"Think about it"}

id: 35
event: run.completed
data: {"type":"run.completed","runId":"01a13917-50ee-72a5-9263-b0fabe4aca89","seq":35,"status":"completed","error":null}

"""

    val tools: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":1,"run":{"id":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","kind":"send","chatId":"01a13917-6cb0-709d-a333-8f6e15122efc","status":"queued","messageIds":["01a13917-6cb6-7250-a338-06c183486a7b"],"models":["mock-tools"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13917-6cb6-724e-8cbe-6c5cd9a3c44b/events","pendingInputs":[],"createdAt":"2026-10-14T06:26:38.902Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a13917-6cb6-724f-9826-295e6e871b56","chatId":"01a13917-6cb0-709d-a333-8f6e15122efc","parentId":null,"role":"user","content":"Use a tool","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-14T06:26:38.903Z","updatedAt":"2026-10-14T06:26:38.903Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":2,"chatId":"01a13917-6cb0-709d-a333-8f6e15122efc","messageIds":["01a13917-6cb6-7250-a338-06c183486a7b"],"models":["mock-tools"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":3,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","parentId":"01a13917-6cb6-724f-9826-295e6e871b56","model":"mock-tools","modelName":"mock-tools"}

id: 4
event: tool_call.started
data: {"type":"tool_call.started","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":4,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":0,"toolCallId":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page"}

id: 5
event: tool_call.arguments_delta
data: {"type":"tool_call.arguments_delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":5,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","toolCallId":"call_fba49a7af5bc","delta":"{\"url\":\""}

id: 6
event: tool_call.arguments_delta
data: {"type":"tool_call.arguments_delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":6,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","toolCallId":"call_fba49a7af5bc","delta":"mock\"}"}

id: 7
event: usage.updated
data: {"type":"usage.updated","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":7,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","usage":{"inputTokens":69,"outputTokens":1,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":12,"timeToFirstTokenMs":1}}

id: 8
event: tool_call.updated
data: {"type":"tool_call.updated","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":8,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","toolCall":{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"running","result":null,"startedAt":"2026-10-14T06:26:38.908Z","finishedAt":null}}

id: 9
event: tool_call.updated
data: {"type":"tool_call.updated","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":9,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","toolCall":{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"running","result":null,"startedAt":"2026-10-14T06:26:38.908Z","finishedAt":null}}

id: 10
event: status.updated
data: {"type":"status.updated","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":10,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","step":{"id":"tool_call_fba49a7af5bc_0","kind":"page_fetch","text":"mock","done":true,"error":false,"hidden":false,"queries":[],"links":[],"count":null,"startedAt":"2026-10-14T06:26:38.924Z","finishedAt":"2026-10-14T06:26:38.924Z"}}

id: 11
event: tool_call.updated
data: {"type":"tool_call.updated","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":11,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","toolCall":{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"failed","result":{"text":"Could not read the page: Only http and https URLs without credentials can be read.","files":[],"isError":true,"truncated":false},"startedAt":"2026-10-14T06:26:38.908Z","finishedAt":"2026-10-14T06:26:38.925Z"}}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":12,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":"Are every mock webui words"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":13,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" across cost returns tokens. Rust so steady here model real"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":14,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" quick fine configurable real runs latency while remains in. Stable"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":15,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" testing stable replies across replies are runs kotlin seed and"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":16,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" latency kotlin token ports deterministic time testing benchmark inference. Request"}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":17,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" in simple. Mock and kotlin of open real mock model"}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":18,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" across same for mock. Fine while with time rust fully"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":19,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" under quick. Runs so replies replies remains. Politely model without"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":20,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" while. Rust open fine fine token this first inference server"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":21,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" server the is model rust every open kotlin fixtures fully"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":22,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" measures inference prompt stable stream text while under this runs"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":23,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" are quick are politely prompt quick answers so words. Measures"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":24,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" here model. Mock is cost. Replies measures rust remains prompt"}

id: 25
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":25,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" so tokens configurable real stable the. This of load without"}

id: 26
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":26,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" throughput steady for mock stay inference of fixtures request simple"}

id: 27
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":27,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" every open politely. Fixtures is. Benchmark load with steady harness stay"}

id: 28
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":28,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" that inference same seed rust text seed politely. The. Time"}

id: 29
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":29,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" token of model ports is stable mock. Same steady stay"}

id: 30
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":30,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" steady harness that here. For. Prompt time time are steady"}

id: 31
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":31,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" token given returns testing are. Without testing. Ports replies text"}

id: 32
event: message.delta
data: {"type":"message.delta","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":32,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","partIndex":1,"text":" throughput returns testing cost."}

id: 33
event: usage.updated
data: {"type":"usage.updated","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":33,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","usage":{"inputTokens":153,"outputTokens":201,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":2,"durationMs":1016,"timeToFirstTokenMs":1}}

id: 34
event: message.completed
data: {"type":"message.completed","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":34,"messageId":"01a13917-6cb6-7250-a338-06c183486a7b","message":{"id":"01a13917-6cb6-7250-a338-06c183486a7b","chatId":"01a13917-6cb0-709d-a333-8f6e15122efc","parentId":"01a13917-6cb6-724f-9826-295e6e871b56","role":"assistant","content":"Are every mock webui words across cost returns tokens. Rust so steady here model real quick fine configurable real runs latency while remains in. Stable testing stable replies across replies are runs kotlin seed and latency kotlin token ports deterministic time testing benchmark inference. Request in simple. Mock and kotlin of open real mock model across same for mock. Fine while with time rust fully under quick. Runs so replies replies remains. Politely model without while. Rust open fine fine token this first inference server server the is model rust every open kotlin fixtures fully measures inference prompt stable stream text while under this runs are quick are politely prompt quick answers so words. Measures here model. Mock is cost. Replies measures rust remains prompt so tokens configurable real stable the. This of load without throughput steady for mock stay inference of fixtures request simple every open politely. Fixtures is. Benchmark load with steady harness stay that inference same seed rust text seed politely. The. Time token of model ports is stable mock. Same steady stay steady harness that here. For. Prompt time time are steady token given returns testing are. Without testing. Ports replies text throughput returns testing cost.","parts":[{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"failed","result":{"text":"Could not read the page: Only http and https URLs without credentials can be read.","files":[],"isError":true,"truncated":false},"startedAt":"2026-10-14T06:26:38.908Z","finishedAt":"2026-10-14T06:26:38.925Z"},{"type":"text","text":"Are every mock webui words across cost returns tokens. Rust so steady here model real quick fine configurable real runs latency while remains in. Stable testing stable replies across replies are runs kotlin seed and latency kotlin token ports deterministic time testing benchmark inference. Request in simple. Mock and kotlin of open real mock model across same for mock. Fine while with time rust fully under quick. Runs so replies replies remains. Politely model without while. Rust open fine fine token this first inference server server the is model rust every open kotlin fixtures fully measures inference prompt stable stream text while under this runs are quick are politely prompt quick answers so words. Measures here model. Mock is cost. Replies measures rust remains prompt so tokens configurable real stable the. This of load without throughput steady for mock stay inference of fixtures request simple every open politely. Fixtures is. Benchmark load with steady harness stay that inference same seed rust text seed politely. The. Time token of model ports is stable mock. Same steady stay steady harness that here. For. Prompt time time are steady token given returns testing are. Without testing. Ports replies text throughput returns testing cost."}],"attachments":[],"model":"mock-tools","modelName":"mock-tools","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[{"id":"tool_call_fba49a7af5bc_0","kind":"page_fetch","text":"mock","done":true,"error":false,"hidden":false,"queries":[],"links":[],"count":null,"startedAt":"2026-10-14T06:26:38.924Z","finishedAt":"2026-10-14T06:26:38.924Z"}],"usage":{"inputTokens":153,"outputTokens":201,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":2,"durationMs":1016,"timeToFirstTokenMs":1},"followUps":[],"rating":null,"runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","edited":false,"createdAt":"2026-10-14T06:26:38.904Z","updatedAt":"2026-10-14T06:26:41.937Z","completedAt":"2026-10-14T06:26:41.936Z"}}

id: 35
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":35,"chatId":"01a13917-6cb0-709d-a333-8f6e15122efc","title":"Use a tool"}

id: 36
event: run.completed
data: {"type":"run.completed","runId":"01a13917-6cb6-724e-8cbe-6c5cd9a3c44b","seq":36,"status":"completed","error":null}

"""

    val compare: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":1,"run":{"id":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","kind":"send","chatId":"01a13917-82cb-70fc-b057-484a83769581","status":"queued","messageIds":["01a13917-82d2-7089-97d1-d28b63c71eae","01a13917-82d2-708a-9275-a548ec2ddc77"],"models":["mock","mock-reasoner"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13917-82d2-7087-b3c4-f1a4b27cbd01/events","pendingInputs":[],"createdAt":"2026-10-14T06:26:44.562Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a13917-82d2-7088-8c5b-0ac4ecdbfefb","chatId":"01a13917-82cb-70fc-b057-484a83769581","parentId":null,"role":"user","content":"Compare","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-14T06:26:44.563Z","updatedAt":"2026-10-14T06:26:44.563Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":2,"chatId":"01a13917-82cb-70fc-b057-484a83769581","messageIds":["01a13917-82d2-7089-97d1-d28b63c71eae","01a13917-82d2-708a-9275-a548ec2ddc77"],"models":["mock","mock-reasoner"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":3,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","parentId":"01a13917-82d2-7088-8c5b-0ac4ecdbfefb","model":"mock-reasoner","modelName":"mock-reasoner"}

id: 4
event: message.started
data: {"type":"message.started","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":4,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","parentId":"01a13917-82d2-7088-8c5b-0ac4ecdbfefb","model":"mock","modelName":"mock"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":5,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":"Seed runs load kotlin real steady fully with"}

id: 6
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":6,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":0,"text":"Deterministic replies the cost fully same. Deterministic politely."}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":7,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" is deterministic. Answers fine same are stream for with model"}

id: 8
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":8,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":0,"text":" Configurable server runs with stay stream of fine remains. Returns"}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":9,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" this inference time so. Rust in here server for here"}

id: 10
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":10,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":0,"text":" text the. Runs inference remains words returns time fixtures fully"}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":11,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" under seed. Given model words benchmark harness replies mock of"}

id: 12
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":12,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":0,"text":" steady inference. Are are request. Configurable. Fixtures benchmark so stay"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":13,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" load for while webui fixtures so. Under mock and and remains"}

id: 14
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":14,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":0,"text":" in for fully stay quick real every testing fixtures kotlin"}

id: 15
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":15,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":0,"text":" words. Fixtures."}

id: 16
event: reasoning.completed
data: {"type":"reasoning.completed","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":16,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":0,"durationMs":255,"redacted":false}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":17,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" kotlin mock that time and with this mock ports"}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":18,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":"Seed runs load kotlin real steady fully"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":19,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" for. Mock replies fixtures configurable is request seed text stable without"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":20,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" with is deterministic. Answers fine same are stream for with"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":21,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" across open every real deterministic fixtures throughput fine here"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":22,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" model this inference time so. Rust in here server for"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":23,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" replies remains returns fully throughput. Same request replies time seed deterministic"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":24,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" here under seed. Given model words benchmark harness replies mock"}

id: 25
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":25,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" remains mock harness stay fixtures answers answers fixtures a rust"}

id: 26
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":26,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" of load for while webui fixtures so. Under mock and"}

id: 27
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":27,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" and measures load seed prompt prompt is inference a open"}

id: 28
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":28,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" and remains kotlin mock that time and with this mock"}

id: 29
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":29,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" remains first the real. The that replies server configurable without"}

id: 30
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":30,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" ports for. Mock replies fixtures configurable is request seed text"}

id: 31
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":31,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" stable without across open every real deterministic fixtures throughput fine here"}

id: 32
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":32,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" fine time throughput benchmark webui open inference. Measures benchmark. Server"}

id: 33
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":33,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" words. Without remains steady text replies this configurable open harness"}

id: 34
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":34,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" replies remains returns fully throughput. Same request replies time seed"}

id: 35
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":35,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" that load while politely this. Rust in time stable cost"}

id: 36
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":36,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" deterministic remains mock harness stay fixtures answers answers fixtures a"}

id: 37
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":37,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" same a without steady under under stream prompt fine. For"}

id: 38
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":38,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" rust and measures load seed prompt prompt is inference a"}

id: 39
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":39,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" latency inference simple given. Open fixtures while model of across"}

id: 40
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":40,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" open remains first the real. The that replies server configurable"}

id: 41
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":41,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" that throughput configurable. In fully with returns harness load are"}

id: 42
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":42,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" without fine time throughput benchmark webui open inference. Measures benchmark."}

id: 43
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":43,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" runs rust harness inference benchmark so tokens. Politely cost testing"}

id: 44
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":44,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" Server words. Without remains steady text replies this configurable open"}

id: 45
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":45,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" this testing so time model fine fully same tokens first"}

id: 46
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":46,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" harness that load while politely this. Rust in time stable"}

id: 47
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":47,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","partIndex":0,"text":" fixtures."}

id: 48
event: usage.updated
data: {"type":"usage.updated","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":48,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","usage":{"inputTokens":67,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1003,"timeToFirstTokenMs":7}}

id: 49
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":49,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" cost same a without steady under under stream prompt fine."}

id: 50
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":50,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" For latency inference simple given. Open fixtures while model of"}

id: 51
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":51,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" across that throughput configurable. In fully with returns harness load"}

id: 52
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":52,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" are runs rust harness inference benchmark so tokens. Politely cost"}

id: 53
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":53,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" testing this testing so time model fine fully same tokens"}

id: 54
event: message.delta
data: {"type":"message.delta","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":54,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","partIndex":1,"text":" first fixtures."}

id: 55
event: usage.updated
data: {"type":"usage.updated","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":55,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","usage":{"inputTokens":67,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1262,"timeToFirstTokenMs":11}}

id: 56
event: message.completed
data: {"type":"message.completed","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":56,"messageId":"01a13917-82d2-7089-97d1-d28b63c71eae","message":{"id":"01a13917-82d2-7089-97d1-d28b63c71eae","chatId":"01a13917-82cb-70fc-b057-484a83769581","parentId":"01a13917-82d2-7088-8c5b-0ac4ecdbfefb","role":"assistant","content":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while webui fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark webui open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures.","parts":[{"type":"text","text":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while webui fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark webui open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":67,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1003,"timeToFirstTokenMs":7},"followUps":[],"rating":null,"runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","edited":false,"createdAt":"2026-10-14T06:26:44.564Z","updatedAt":"2026-10-14T06:26:47.580Z","completedAt":"2026-10-14T06:26:47.579Z"}}

id: 57
event: message.completed
data: {"type":"message.completed","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":57,"messageId":"01a13917-82d2-708a-9275-a548ec2ddc77","message":{"id":"01a13917-82d2-708a-9275-a548ec2ddc77","chatId":"01a13917-82cb-70fc-b057-484a83769581","parentId":"01a13917-82d2-7088-8c5b-0ac4ecdbfefb","role":"assistant","content":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while webui fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark webui open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures.","parts":[{"type":"reasoning","text":"Deterministic replies the cost fully same. Deterministic politely. Configurable server runs with stay stream of fine remains. Returns text the. Runs inference remains words returns time fixtures fully steady inference. Are are request. Configurable. Fixtures benchmark so stay in for fully stay quick real every testing fixtures kotlin words. Fixtures.","durationMs":255,"redacted":false},{"type":"text","text":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while webui fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark webui open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures."}],"attachments":[],"model":"mock-reasoner","modelName":"mock-reasoner","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":67,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1262,"timeToFirstTokenMs":11},"followUps":[],"rating":null,"runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","edited":false,"createdAt":"2026-10-14T06:26:44.564Z","updatedAt":"2026-10-14T06:26:48.357Z","completedAt":"2026-10-14T06:26:48.356Z"}}

id: 58
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":58,"chatId":"01a13917-82cb-70fc-b057-484a83769581","title":"Compare"}

id: 59
event: run.completed
data: {"type":"run.completed","runId":"01a13917-82d2-7087-b3c4-f1a4b27cbd01","seq":59,"status":"completed","error":null}

"""

    val regenerate: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":1,"run":{"id":"01a13917-9be1-7339-9b14-10e88bf82256","kind":"regenerate","chatId":"01a13917-3a86-7108-be3a-7407b96cf439","status":"queued","messageIds":["01a13917-9be1-733a-9367-4310b32c0717"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13917-9be1-7339-9b14-10e88bf82256/events","pendingInputs":[],"createdAt":"2026-10-14T06:26:50.977Z","startedAt":null,"finishedAt":null},"userMessage":null}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":2,"chatId":"01a13917-3a86-7108-be3a-7407b96cf439","messageIds":["01a13917-9be1-733a-9367-4310b32c0717"],"models":["mock"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":3,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","parentId":"01a13917-3a9e-719f-9142-f8f266a537a1","model":"mock","modelName":"mock"}

id: 4
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":4,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":"Of. Same politely fully across of text same simple"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":5,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" that fine given of every harness given of replies request."}

id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":6,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" Without simple without tokens here fixtures steady replies. Here fixtures"}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":7,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" mock. Every fine testing is testing every throughput kotlin prompt"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":8,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" stable inference and real stream cost. Stable prompt stay stable."}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":9,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" Tokens time rust same kotlin benchmark measures steady here is"}

id: 10
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":10,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" quick measures same. A steady steady is. Model fully stream"}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":11,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" inference. Harness the tokens fixtures under every. Mock configurable load"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":12,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" open measures load benchmark seed benchmark load. First simple. First"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":13,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" stable for that inference kotlin replies fixtures this while open"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":14,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" quick deterministic kotlin a the kotlin real time ports rust"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":15,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" and latency kotlin inference stable prompt server deterministic latency model"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":16,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" first prompt and and. Webui while measures. Testing. Measures here."}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":17,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" Is that deterministic so words. Token mock is model testing."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":18,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" First. Steady of. Steady ports. Server for answers real measures"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":19,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" here webui request open steady while. Request same seed time"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":20,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" configurable request harness simple. The throughput latency load of without"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":21,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" with cost mock runs fully. Runs answers stay benchmark remains"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":22,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" server deterministic given tokens for server seed steady. Latency that"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":23,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" stable load kotlin are token. Testing fine replies is fine"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":24,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","partIndex":0,"text":" server."}

id: 25
event: usage.updated
data: {"type":"usage.updated","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":25,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1002,"timeToFirstTokenMs":6}}

id: 26
event: message.completed
data: {"type":"message.completed","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":26,"messageId":"01a13917-9be1-733a-9367-4310b32c0717","message":{"id":"01a13917-9be1-733a-9367-4310b32c0717","chatId":"01a13917-3a86-7108-be3a-7407b96cf439","parentId":"01a13917-3a9e-719f-9142-f8f266a537a1","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Webui while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here webui request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1002,"timeToFirstTokenMs":6},"followUps":[],"rating":null,"runId":"01a13917-9be1-7339-9b14-10e88bf82256","edited":false,"createdAt":"2026-10-14T06:26:50.978Z","updatedAt":"2026-10-14T06:26:53.991Z","completedAt":"2026-10-14T06:26:53.991Z"}}

id: 27
event: run.completed
data: {"type":"run.completed","runId":"01a13917-9be1-7339-9b14-10e88bf82256","seq":27,"status":"completed","error":null}

"""

    val cancelled: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13917-af87-711c-ac37-76a365b498e9","seq":1,"run":{"id":"01a13917-af87-711c-ac37-76a365b498e9","kind":"send","chatId":"01a13917-af82-7202-bfc1-77551c32442f","status":"queued","messageIds":["01a13917-af87-711e-8584-f3df95328852"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13917-af87-711c-ac37-76a365b498e9/events","pendingInputs":[],"createdAt":"2026-10-14T06:26:56.007Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a13917-af87-711d-997e-f5fbcb824a5a","chatId":"01a13917-af82-7202-bfc1-77551c32442f","parentId":null,"role":"user","content":"Write a lot","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-14T06:26:56.007Z","updatedAt":"2026-10-14T06:26:56.007Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13917-af87-711c-ac37-76a365b498e9","seq":2,"chatId":"01a13917-af82-7202-bfc1-77551c32442f","messageIds":["01a13917-af87-711e-8584-f3df95328852"],"models":["mock"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13917-af87-711c-ac37-76a365b498e9","seq":3,"messageId":"01a13917-af87-711e-8584-f3df95328852","parentId":"01a13917-af87-711d-997e-f5fbcb824a5a","model":"mock","modelName":"mock"}

id: 4
event: message.delta
data: {"type":"message.delta","runId":"01a13917-af87-711c-ac37-76a365b498e9","seq":4,"messageId":"01a13917-af87-711e-8584-f3df95328852","partIndex":0,"text":"Every deterministic token while remains cost harness while prompt"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a13917-af87-711c-ac37-76a365b498e9","seq":5,"messageId":"01a13917-af87-711e-8584-f3df95328852","partIndex":0,"text":" ports given measures stream politely webui without request text throughput."}

id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a13917-af87-711c-ac37-76a365b498e9","seq":6,"messageId":"01a13917-af87-711e-8584-f3df95328852","partIndex":0,"text":" Webui this with a fully runs so. Remains throughput stay"}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a13917-af87-711c-ac37-76a365b498e9","seq":7,"messageId":"01a13917-af87-711e-8584-f3df95328852","partIndex":0,"text":" deterministic first token every with the given cost while here"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a13917-af87-711c-ac37-76a365b498e9","seq":8,"messageId":"01a13917-af87-711e-8584-f3df95328852","partIndex":0,"text":" ports in. Webui latency throughput are seed server fixtures seed."}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a13917-af87-711c-ac37-76a365b498e9","seq":9,"messageId":"01a13917-af87-711e-8584-f3df95328852","partIndex":0,"text":" With stream fine latency that are stream token stream tokens."}

id: 10
event: usage.updated
data: {"type":"usage.updated","runId":"01a13917-af87-711c-ac37-76a365b498e9","seq":10,"messageId":"01a13917-af87-711e-8584-f3df95328852","usage":{"inputTokens":96,"outputTokens":99,"reasoningTokens":0,"cachedInputTokens":0,"estimated":true,"modelCalls":1,"durationMs":302,"timeToFirstTokenMs":7}}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13917-af87-711c-ac37-76a365b498e9","seq":11,"messageId":"01a13917-af87-711e-8584-f3df95328852","partIndex":0,"text":" Open"}

id: 12
event: message.completed
data: {"type":"message.completed","runId":"01a13917-af87-711c-ac37-76a365b498e9","seq":12,"messageId":"01a13917-af87-711e-8584-f3df95328852","message":{"id":"01a13917-af87-711e-8584-f3df95328852","chatId":"01a13917-af82-7202-bfc1-77551c32442f","parentId":"01a13917-af87-711d-997e-f5fbcb824a5a","role":"assistant","content":"Every deterministic token while remains cost harness while prompt ports given measures stream politely webui without request text throughput. Webui this with a fully runs so. Remains throughput stay deterministic first token every with the given cost while here ports in. Webui latency throughput are seed server fixtures seed. With stream fine latency that are stream token stream tokens. Open","parts":[{"type":"text","text":"Every deterministic token while remains cost harness while prompt ports given measures stream politely webui without request text throughput. Webui this with a fully runs so. Remains throughput stay deterministic first token every with the given cost while here ports in. Webui latency throughput are seed server fixtures seed. With stream fine latency that are stream token stream tokens. Open"}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"cancelled","finishReason":"cancelled","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":96,"outputTokens":99,"reasoningTokens":0,"cachedInputTokens":0,"estimated":true,"modelCalls":1,"durationMs":302,"timeToFirstTokenMs":7},"followUps":[],"rating":null,"runId":"01a13917-af87-711c-ac37-76a365b498e9","edited":false,"createdAt":"2026-10-14T06:26:56.008Z","updatedAt":"2026-10-14T06:26:56.315Z","completedAt":"2026-10-14T06:26:56.314Z"}}

id: 13
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13917-af87-711c-ac37-76a365b498e9","seq":13,"chatId":"01a13917-af82-7202-bfc1-77551c32442f","title":"Write a lot"}

id: 14
event: run.completed
data: {"type":"run.completed","runId":"01a13917-af87-711c-ac37-76a365b498e9","seq":14,"status":"cancelled","error":null}

"""

    val sendResponse: String =
        """{"userMessage":{"id":"01a13917-af87-711d-997e-f5fbcb824a5a","chatId":"01a13917-af82-7202-bfc1-77551c32442f","parentId":null,"role":"user","content":"Write a lot","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-14T06:26:56.007Z","updatedAt":"2026-10-14T06:26:56.007Z","completedAt":null},"run":{"id":"01a13917-af87-711c-ac37-76a365b498e9","kind":"send","chatId":"01a13917-af82-7202-bfc1-77551c32442f","status":"queued","messageIds":["01a13917-af87-711e-8584-f3df95328852"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13917-af87-711c-ac37-76a365b498e9/events","pendingInputs":[],"createdAt":"2026-10-14T06:26:56.007Z","startedAt":null,"finishedAt":null}}"""
}
