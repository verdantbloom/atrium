// Recorded from atrium-server with owc mock-llm by scripts/capture-streams.mjs. Do not edit by hand.
@file:Suppress("ktlint")

package atrium.core.runs

/** Real SSE bodies and responses, keyed by scenario (see scripts/capture-streams.mjs). */
object RecordedStreams {
    val basic: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":1,"run":{"id":"01a14760-ed2a-72fe-9542-50687226a363","kind":"send","chatId":"01a14760-ed0a-73c9-b847-e0beccc6bcb4","status":"queued","messageIds":["01a14760-ed2a-7300-a2b9-f8eaf8c803c1"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a14760-ed2a-72fe-9542-50687226a363/events","pendingInputs":[],"createdAt":"2026-10-17T01:01:36.938Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a14760-ed2a-72ff-835a-b41ee01ce32e","chatId":"01a14760-ed0a-73c9-b847-e0beccc6bcb4","parentId":null,"role":"user","content":"Hello there","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-17T01:01:36.945Z","updatedAt":"2026-10-17T01:01:36.945Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":2,"chatId":"01a14760-ed0a-73c9-b847-e0beccc6bcb4","messageIds":["01a14760-ed2a-7300-a2b9-f8eaf8c803c1"],"models":["mock"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":3,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","parentId":"01a14760-ed2a-72ff-835a-b41ee01ce32e","model":"mock","modelName":"mock"}

id: 4
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":4,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":"Of. Same politely fully across of text same simple that"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":5,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" fine given of every harness given of replies request. Without"}

id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":6,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" simple without tokens here fixtures steady replies. Here fixtures mock."}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":7,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" Every fine testing is testing every throughput kotlin prompt stable"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":8,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" inference and real stream cost. Stable prompt stay stable. Tokens"}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":9,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" time rust same kotlin benchmark measures steady here is quick"}

id: 10
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":10,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" measures same. A steady steady is. Model fully stream inference."}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":11,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" Harness the tokens fixtures under every. Mock configurable load open"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":12,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" measures load benchmark seed benchmark load. First simple. First stable"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":13,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" for that inference kotlin replies fixtures this while open quick"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":14,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" deterministic kotlin a the kotlin real time ports rust and"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":15,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" latency kotlin inference stable prompt server deterministic latency model first prompt"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":16,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" and and. Relay while measures. Testing. Measures here. Is that"}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":17,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" deterministic so words. Token mock is model testing. First. Steady"}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":18,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" of. Steady ports. Server for answers real measures here relay"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":19,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" request open steady while. Request same seed time configurable request"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":20,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" harness simple. The throughput latency load of without with cost"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":21,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" mock runs fully. Runs answers stay benchmark remains server deterministic"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":22,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" given tokens for server seed steady. Latency that stable load"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":23,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" kotlin are token. Testing fine replies is fine server."}

id: 24
event: usage.updated
data: {"type":"usage.updated","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":24,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1025,"timeToFirstTokenMs":38,"costMicros":null}}

id: 25
event: message.completed
data: {"type":"message.completed","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":25,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","message":{"id":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","chatId":"01a14760-ed0a-73c9-b847-e0beccc6bcb4","parentId":"01a14760-ed2a-72ff-835a-b41ee01ce32e","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1025,"timeToFirstTokenMs":38,"costMicros":null},"followUps":[],"rating":null,"runId":"01a14760-ed2a-72fe-9542-50687226a363","edited":false,"createdAt":"2026-10-17T01:01:36.946Z","updatedAt":"2026-10-17T01:01:40.031Z","completedAt":"2026-10-17T01:01:40.030Z"}}

id: 26
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":26,"chatId":"01a14760-ed0a-73c9-b847-e0beccc6bcb4","title":"Hello there"}

id: 27
event: run.completed
data: {"type":"run.completed","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":27,"status":"completed","error":null}

"""

    val resumeAfter5: String =
        """id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":6,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" simple without tokens here fixtures steady replies. Here fixtures mock."}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":7,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" Every fine testing is testing every throughput kotlin prompt stable"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":8,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" inference and real stream cost. Stable prompt stay stable. Tokens"}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":9,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" time rust same kotlin benchmark measures steady here is quick"}

id: 10
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":10,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" measures same. A steady steady is. Model fully stream inference."}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":11,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" Harness the tokens fixtures under every. Mock configurable load open"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":12,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" measures load benchmark seed benchmark load. First simple. First stable"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":13,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" for that inference kotlin replies fixtures this while open quick"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":14,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" deterministic kotlin a the kotlin real time ports rust and"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":15,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" latency kotlin inference stable prompt server deterministic latency model first prompt"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":16,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" and and. Relay while measures. Testing. Measures here. Is that"}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":17,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" deterministic so words. Token mock is model testing. First. Steady"}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":18,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" of. Steady ports. Server for answers real measures here relay"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":19,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" request open steady while. Request same seed time configurable request"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":20,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" harness simple. The throughput latency load of without with cost"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":21,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" mock runs fully. Runs answers stay benchmark remains server deterministic"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":22,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" given tokens for server seed steady. Latency that stable load"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":23,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","partIndex":0,"text":" kotlin are token. Testing fine replies is fine server."}

id: 24
event: usage.updated
data: {"type":"usage.updated","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":24,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1025,"timeToFirstTokenMs":38,"costMicros":null}}

id: 25
event: message.completed
data: {"type":"message.completed","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":25,"messageId":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","message":{"id":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","chatId":"01a14760-ed0a-73c9-b847-e0beccc6bcb4","parentId":"01a14760-ed2a-72ff-835a-b41ee01ce32e","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1025,"timeToFirstTokenMs":38,"costMicros":null},"followUps":[],"rating":null,"runId":"01a14760-ed2a-72fe-9542-50687226a363","edited":false,"createdAt":"2026-10-17T01:01:36.946Z","updatedAt":"2026-10-17T01:01:40.031Z","completedAt":"2026-10-17T01:01:40.030Z"}}

id: 26
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":26,"chatId":"01a14760-ed0a-73c9-b847-e0beccc6bcb4","title":"Hello there"}

id: 27
event: run.completed
data: {"type":"run.completed","runId":"01a14760-ed2a-72fe-9542-50687226a363","seq":27,"status":"completed","error":null}

"""

    val runSnapshot: String =
        """{"id":"01a14760-ed2a-72fe-9542-50687226a363","kind":"send","chatId":"01a14760-ed0a-73c9-b847-e0beccc6bcb4","status":"completed","messageIds":["01a14760-ed2a-7300-a2b9-f8eaf8c803c1"],"models":["mock"],"error":null,"lastEventId":27,"eventsUrl":"/api/v1/runs/01a14760-ed2a-72fe-9542-50687226a363/events","pendingInputs":[],"createdAt":"2026-10-17T01:01:36.938Z","startedAt":"2026-10-17T01:01:36.959Z","finishedAt":"2026-10-17T01:01:42.648Z","snapshot":[{"id":"01a14760-ed2a-7300-a2b9-f8eaf8c803c1","chatId":"01a14760-ed0a-73c9-b847-e0beccc6bcb4","parentId":"01a14760-ed2a-72ff-835a-b41ee01ce32e","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1025,"timeToFirstTokenMs":38,"costMicros":null},"followUps":[],"rating":null,"runId":"01a14760-ed2a-72fe-9542-50687226a363","edited":false,"createdAt":"2026-10-17T01:01:36.946Z","updatedAt":"2026-10-17T01:01:40.031Z","completedAt":"2026-10-17T01:01:40.030Z"}]}"""

    val reasoning: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":1,"run":{"id":"01a14761-0396-73eb-894d-fb5916fa5f1f","kind":"send","chatId":"01a14761-0390-7178-b38d-fec9b33f51a0","status":"queued","messageIds":["01a14761-0396-73ed-89a7-6508565c3fad"],"models":["mock-reasoner"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a14761-0396-73eb-894d-fb5916fa5f1f/events","pendingInputs":[],"createdAt":"2026-10-17T01:01:42.678Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a14761-0396-73ec-bde4-fc769f281a3e","chatId":"01a14761-0390-7178-b38d-fec9b33f51a0","parentId":null,"role":"user","content":"Think about it","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-17T01:01:42.679Z","updatedAt":"2026-10-17T01:01:42.679Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":2,"chatId":"01a14761-0390-7178-b38d-fec9b33f51a0","messageIds":["01a14761-0396-73ed-89a7-6508565c3fad"],"models":["mock-reasoner"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":3,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","parentId":"01a14761-0396-73ec-bde4-fc769f281a3e","model":"mock-reasoner","modelName":"mock-reasoner"}

id: 4
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":4,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":0,"text":"Kotlin. While model real measures server real"}

id: 5
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":5,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":0,"text":" remains seed so tokens open here. Every given prompt. Seed"}

id: 6
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":6,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":0,"text":" mock relay real. Tokens a is are same inference the tokens"}

id: 7
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":7,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":0,"text":" quick. Given. Fine rust stay politely ports answers. Request and"}

id: 8
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":8,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":0,"text":" the given remains fully steady. While load a of same."}

id: 9
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":9,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":0,"text":" Here first."}

id: 10
event: reasoning.completed
data: {"type":"reasoning.completed","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":10,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":0,"durationMs":254,"redacted":false}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":11,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":"Under configurable without words cost kotlin seed"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":12,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" stay answers a real that stream for configurable kotlin tokens"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":13,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" replies configurable in every server request across replies simple steady"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":14,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" benchmark cost words for first measures ports under every. Replies"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":15,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" under kotlin relay relay stable. Replies text that simple measures"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":16,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" testing deterministic across testing. A seed measures stay in answers."}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":17,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" Given. Relay text are tokens across stream here fully latency."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":18,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" Replies in here mock without inference testing benchmark so. That"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":19,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" quick tokens harness. Open answers returns token inference every quick"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":20,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" token replies kotlin fixtures and rust seed while. Ports stable"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":21,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" in of time runs kotlin of benchmark rust. Harness inference."}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":22,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" Stay model. Kotlin simple stream. Real testing fine seed this stay"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":23,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" across deterministic here replies. For tokens latency relay fixtures inference"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":24,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" in politely of request and fixtures mock testing a seed"}

id: 25
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":25,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" server open the text tokens. Throughput fixtures simple stream that"}

id: 26
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":26,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" every. Real across testing with configurable open throughput inference for"}

id: 27
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":27,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" inference. Tokens tokens are tokens real that server. In real"}

id: 28
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":28,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" so tokens without cost. Benchmark stay testing benchmark this latency"}

id: 29
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":29,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" real load answers time load with real fixtures answers request"}

id: 30
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":30,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" request cost open. This steady inference that fixtures token under"}

id: 31
event: message.delta
data: {"type":"message.delta","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":31,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","partIndex":1,"text":" seed this."}

id: 32
event: usage.updated
data: {"type":"usage.updated","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":32,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","usage":{"inputTokens":69,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1262,"timeToFirstTokenMs":12,"costMicros":null}}

id: 33
event: message.completed
data: {"type":"message.completed","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":33,"messageId":"01a14761-0396-73ed-89a7-6508565c3fad","message":{"id":"01a14761-0396-73ed-89a7-6508565c3fad","chatId":"01a14761-0390-7178-b38d-fec9b33f51a0","parentId":"01a14761-0396-73ec-bde4-fc769f281a3e","role":"assistant","content":"Under configurable without words cost kotlin seed stay answers a real that stream for configurable kotlin tokens replies configurable in every server request across replies simple steady benchmark cost words for first measures ports under every. Replies under kotlin relay relay stable. Replies text that simple measures testing deterministic across testing. A seed measures stay in answers. Given. Relay text are tokens across stream here fully latency. Replies in here mock without inference testing benchmark so. That quick tokens harness. Open answers returns token inference every quick token replies kotlin fixtures and rust seed while. Ports stable in of time runs kotlin of benchmark rust. Harness inference. Stay model. Kotlin simple stream. Real testing fine seed this stay across deterministic here replies. For tokens latency relay fixtures inference in politely of request and fixtures mock testing a seed server open the text tokens. Throughput fixtures simple stream that every. Real across testing with configurable open throughput inference for inference. Tokens tokens are tokens real that server. In real so tokens without cost. Benchmark stay testing benchmark this latency real load answers time load with real fixtures answers request request cost open. This steady inference that fixtures token under seed this.","parts":[{"type":"reasoning","text":"Kotlin. While model real measures server real remains seed so tokens open here. Every given prompt. Seed mock relay real. Tokens a is are same inference the tokens quick. Given. Fine rust stay politely ports answers. Request and the given remains fully steady. While load a of same. Here first.","durationMs":254,"redacted":false},{"type":"text","text":"Under configurable without words cost kotlin seed stay answers a real that stream for configurable kotlin tokens replies configurable in every server request across replies simple steady benchmark cost words for first measures ports under every. Replies under kotlin relay relay stable. Replies text that simple measures testing deterministic across testing. A seed measures stay in answers. Given. Relay text are tokens across stream here fully latency. Replies in here mock without inference testing benchmark so. That quick tokens harness. Open answers returns token inference every quick token replies kotlin fixtures and rust seed while. Ports stable in of time runs kotlin of benchmark rust. Harness inference. Stay model. Kotlin simple stream. Real testing fine seed this stay across deterministic here replies. For tokens latency relay fixtures inference in politely of request and fixtures mock testing a seed server open the text tokens. Throughput fixtures simple stream that every. Real across testing with configurable open throughput inference for inference. Tokens tokens are tokens real that server. In real so tokens without cost. Benchmark stay testing benchmark this latency real load answers time load with real fixtures answers request request cost open. This steady inference that fixtures token under seed this."}],"attachments":[],"model":"mock-reasoner","modelName":"mock-reasoner","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":69,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1262,"timeToFirstTokenMs":12,"costMicros":null},"followUps":[],"rating":null,"runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","edited":false,"createdAt":"2026-10-17T01:01:42.680Z","updatedAt":"2026-10-17T01:01:46.477Z","completedAt":"2026-10-17T01:01:46.476Z"}}

id: 34
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":34,"chatId":"01a14761-0390-7178-b38d-fec9b33f51a0","title":"Think about it"}

id: 35
event: run.completed
data: {"type":"run.completed","runId":"01a14761-0396-73eb-894d-fb5916fa5f1f","seq":35,"status":"completed","error":null}

"""

    val tools: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":1,"run":{"id":"01a14761-1f64-73d7-a6b0-51683bae540e","kind":"send","chatId":"01a14761-1f5d-7377-9a8e-c9d647394ba9","status":"queued","messageIds":["01a14761-1f64-73d9-a17b-0853c5cbced5"],"models":["mock-tools"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a14761-1f64-73d7-a6b0-51683bae540e/events","pendingInputs":[],"createdAt":"2026-10-17T01:01:49.796Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a14761-1f64-73d8-9d3c-c75c510957a1","chatId":"01a14761-1f5d-7377-9a8e-c9d647394ba9","parentId":null,"role":"user","content":"Use a tool","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-17T01:01:49.797Z","updatedAt":"2026-10-17T01:01:49.797Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":2,"chatId":"01a14761-1f5d-7377-9a8e-c9d647394ba9","messageIds":["01a14761-1f64-73d9-a17b-0853c5cbced5"],"models":["mock-tools"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":3,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","parentId":"01a14761-1f64-73d8-9d3c-c75c510957a1","model":"mock-tools","modelName":"mock-tools"}

id: 4
event: tool_call.started
data: {"type":"tool_call.started","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":4,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":0,"toolCallId":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page"}

id: 5
event: tool_call.arguments_delta
data: {"type":"tool_call.arguments_delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":5,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","toolCallId":"call_fba49a7af5bc","delta":"{\"url\":\""}

id: 6
event: tool_call.arguments_delta
data: {"type":"tool_call.arguments_delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":6,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","toolCallId":"call_fba49a7af5bc","delta":"mock\"}"}

id: 7
event: usage.updated
data: {"type":"usage.updated","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":7,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","usage":{"inputTokens":69,"outputTokens":1,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":13,"timeToFirstTokenMs":1,"costMicros":null}}

id: 8
event: tool_call.updated
data: {"type":"tool_call.updated","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":8,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","toolCall":{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"running","result":null,"startedAt":"2026-10-17T01:01:49.805Z","finishedAt":null}}

id: 9
event: tool_call.updated
data: {"type":"tool_call.updated","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":9,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","toolCall":{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"running","result":null,"startedAt":"2026-10-17T01:01:49.805Z","finishedAt":null}}

id: 10
event: status.updated
data: {"type":"status.updated","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":10,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","step":{"id":"tool_call_fba49a7af5bc_0","kind":"page_fetch","text":"mock","done":true,"error":false,"hidden":false,"queries":[],"links":[],"count":null,"startedAt":"2026-10-17T01:01:49.821Z","finishedAt":"2026-10-17T01:01:49.821Z"}}

id: 11
event: tool_call.updated
data: {"type":"tool_call.updated","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":11,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","toolCall":{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"failed","result":{"text":"Could not read the page: Only http and https URLs without credentials can be read.","files":[],"isError":true,"truncated":false},"startedAt":"2026-10-17T01:01:49.805Z","finishedAt":"2026-10-17T01:01:49.823Z"}}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":12,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":"Are every mock relay"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":13,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" words across cost returns tokens. Rust so steady here model"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":14,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" real quick fine configurable real runs latency while remains in."}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":15,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" Stable testing stable replies across replies are runs kotlin seed"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":16,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" and latency kotlin token ports deterministic time testing benchmark inference."}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":17,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" Request in simple. Mock and kotlin of open real mock"}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":18,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" model across same for mock. Fine while with time rust"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":19,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" fully under quick. Runs so replies replies remains. Politely model"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":20,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" without while. Rust open fine fine token this first inference"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":21,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" server server the is model rust every open kotlin fixtures"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":22,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" fully measures inference prompt stable stream text while under this"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":23,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" runs are quick are politely prompt quick answers so words. Measures"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":24,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" here model. Mock is cost. Replies measures rust remains prompt"}

id: 25
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":25,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" so tokens configurable real stable the. This of load without"}

id: 26
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":26,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" throughput steady for mock stay inference of fixtures request simple"}

id: 27
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":27,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" every open politely. Fixtures is. Benchmark load with steady harness"}

id: 28
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":28,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" stay that inference same seed rust text seed politely. The."}

id: 29
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":29,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" Time token of model ports is stable mock. Same steady"}

id: 30
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":30,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" stay steady harness that here. For. Prompt time time are"}

id: 31
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":31,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" steady token given returns testing are. Without testing. Ports replies"}

id: 32
event: message.delta
data: {"type":"message.delta","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":32,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","partIndex":1,"text":" text throughput returns testing cost."}

id: 33
event: usage.updated
data: {"type":"usage.updated","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":33,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","usage":{"inputTokens":153,"outputTokens":201,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":2,"durationMs":1017,"timeToFirstTokenMs":1,"costMicros":null}}

id: 34
event: message.completed
data: {"type":"message.completed","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":34,"messageId":"01a14761-1f64-73d9-a17b-0853c5cbced5","message":{"id":"01a14761-1f64-73d9-a17b-0853c5cbced5","chatId":"01a14761-1f5d-7377-9a8e-c9d647394ba9","parentId":"01a14761-1f64-73d8-9d3c-c75c510957a1","role":"assistant","content":"Are every mock relay words across cost returns tokens. Rust so steady here model real quick fine configurable real runs latency while remains in. Stable testing stable replies across replies are runs kotlin seed and latency kotlin token ports deterministic time testing benchmark inference. Request in simple. Mock and kotlin of open real mock model across same for mock. Fine while with time rust fully under quick. Runs so replies replies remains. Politely model without while. Rust open fine fine token this first inference server server the is model rust every open kotlin fixtures fully measures inference prompt stable stream text while under this runs are quick are politely prompt quick answers so words. Measures here model. Mock is cost. Replies measures rust remains prompt so tokens configurable real stable the. This of load without throughput steady for mock stay inference of fixtures request simple every open politely. Fixtures is. Benchmark load with steady harness stay that inference same seed rust text seed politely. The. Time token of model ports is stable mock. Same steady stay steady harness that here. For. Prompt time time are steady token given returns testing are. Without testing. Ports replies text throughput returns testing cost.","parts":[{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"failed","result":{"text":"Could not read the page: Only http and https URLs without credentials can be read.","files":[],"isError":true,"truncated":false},"startedAt":"2026-10-17T01:01:49.805Z","finishedAt":"2026-10-17T01:01:49.823Z"},{"type":"text","text":"Are every mock relay words across cost returns tokens. Rust so steady here model real quick fine configurable real runs latency while remains in. Stable testing stable replies across replies are runs kotlin seed and latency kotlin token ports deterministic time testing benchmark inference. Request in simple. Mock and kotlin of open real mock model across same for mock. Fine while with time rust fully under quick. Runs so replies replies remains. Politely model without while. Rust open fine fine token this first inference server server the is model rust every open kotlin fixtures fully measures inference prompt stable stream text while under this runs are quick are politely prompt quick answers so words. Measures here model. Mock is cost. Replies measures rust remains prompt so tokens configurable real stable the. This of load without throughput steady for mock stay inference of fixtures request simple every open politely. Fixtures is. Benchmark load with steady harness stay that inference same seed rust text seed politely. The. Time token of model ports is stable mock. Same steady stay steady harness that here. For. Prompt time time are steady token given returns testing are. Without testing. Ports replies text throughput returns testing cost."}],"attachments":[],"model":"mock-tools","modelName":"mock-tools","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[{"id":"tool_call_fba49a7af5bc_0","kind":"page_fetch","text":"mock","done":true,"error":false,"hidden":false,"queries":[],"links":[],"count":null,"startedAt":"2026-10-17T01:01:49.821Z","finishedAt":"2026-10-17T01:01:49.821Z"}],"usage":{"inputTokens":153,"outputTokens":201,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":2,"durationMs":1017,"timeToFirstTokenMs":1,"costMicros":null},"followUps":[],"rating":null,"runId":"01a14761-1f64-73d7-a6b0-51683bae540e","edited":false,"createdAt":"2026-10-17T01:01:49.798Z","updatedAt":"2026-10-17T01:01:52.838Z","completedAt":"2026-10-17T01:01:52.837Z"}}

id: 35
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":35,"chatId":"01a14761-1f5d-7377-9a8e-c9d647394ba9","title":"Use a tool"}

id: 36
event: run.completed
data: {"type":"run.completed","runId":"01a14761-1f64-73d7-a6b0-51683bae540e","seq":36,"status":"completed","error":null}

"""

    val compare: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":1,"run":{"id":"01a14761-3586-706d-a7f1-e49f347e327a","kind":"send","chatId":"01a14761-3580-7330-b842-7a7e3aa81599","status":"queued","messageIds":["01a14761-3586-706f-ae67-5af46c119390","01a14761-3586-7070-bbf1-7adadfe8a46d"],"models":["mock","mock-reasoner"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a14761-3586-706d-a7f1-e49f347e327a/events","pendingInputs":[],"createdAt":"2026-10-17T01:01:55.462Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a14761-3586-706e-8729-aabc461738e6","chatId":"01a14761-3580-7330-b842-7a7e3aa81599","parentId":null,"role":"user","content":"Compare","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-17T01:01:55.463Z","updatedAt":"2026-10-17T01:01:55.463Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":2,"chatId":"01a14761-3580-7330-b842-7a7e3aa81599","messageIds":["01a14761-3586-706f-ae67-5af46c119390","01a14761-3586-7070-bbf1-7adadfe8a46d"],"models":["mock","mock-reasoner"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":3,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","parentId":"01a14761-3586-706e-8729-aabc461738e6","model":"mock-reasoner","modelName":"mock-reasoner"}

id: 4
event: message.started
data: {"type":"message.started","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":4,"messageId":"01a14761-3586-706f-ae67-5af46c119390","parentId":"01a14761-3586-706e-8729-aabc461738e6","model":"mock","modelName":"mock"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":5,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":"Seed runs load kotlin real steady fully with"}

id: 6
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":6,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":0,"text":"Deterministic replies the cost fully same. Deterministic politely."}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":7,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" is deterministic. Answers fine same are stream for with model"}

id: 8
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":8,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":0,"text":" Configurable server runs with stay stream of fine remains. Returns"}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":9,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" this inference time so. Rust in here server for here"}

id: 10
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":10,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":0,"text":" text the. Runs inference remains words returns time fixtures fully"}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":11,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" under seed. Given model words benchmark harness replies mock of"}

id: 12
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":12,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":0,"text":" steady inference. Are are request. Configurable. Fixtures benchmark so stay"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":13,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" load for while relay fixtures so. Under mock and and"}

id: 14
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":14,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":0,"text":" in for fully stay quick real every testing fixtures kotlin"}

id: 15
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":15,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":0,"text":" words. Fixtures."}

id: 16
event: reasoning.completed
data: {"type":"reasoning.completed","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":16,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":0,"durationMs":254,"redacted":false}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":17,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" remains kotlin mock that time and with this mock ports"}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":18,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":"Seed runs load kotlin real steady fully"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":19,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" for. Mock replies fixtures configurable is request seed text stable"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":20,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" with is deterministic. Answers fine same are stream for with"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":21,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" without across open every real deterministic fixtures throughput fine here replies"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":22,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" model this inference time so. Rust in here server for"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":23,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" remains returns fully throughput. Same request replies time seed deterministic"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":24,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" here under seed. Given model words benchmark harness replies mock"}

id: 25
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":25,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" remains mock harness stay fixtures answers answers fixtures a rust"}

id: 26
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":26,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" of load for while relay fixtures so. Under mock and"}

id: 27
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":27,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" and measures load seed prompt prompt is inference a open"}

id: 28
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":28,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" and remains kotlin mock that time and with this mock"}

id: 29
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":29,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" remains first the real. The that replies server configurable without"}

id: 30
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":30,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" ports for. Mock replies fixtures configurable is request seed text"}

id: 31
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":31,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" fine time throughput benchmark relay open inference. Measures benchmark. Server"}

id: 32
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":32,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" stable without across open every real deterministic fixtures throughput fine"}

id: 33
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":33,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" words. Without remains steady text replies this configurable open harness"}

id: 34
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":34,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" here replies remains returns fully throughput. Same request replies time"}

id: 35
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":35,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" that load while politely this. Rust in time stable cost"}

id: 36
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":36,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" seed deterministic remains mock harness stay fixtures answers answers fixtures a"}

id: 37
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":37,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" same a without steady under under stream prompt fine. For"}

id: 38
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":38,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" rust and measures load seed prompt prompt is inference a"}

id: 39
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":39,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" latency inference simple given. Open fixtures while model of across"}

id: 40
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":40,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" open remains first the real. The that replies server configurable"}

id: 41
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":41,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" that throughput configurable. In fully with returns harness load are"}

id: 42
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":42,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" without fine time throughput benchmark relay open inference. Measures benchmark."}

id: 43
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":43,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" runs rust harness inference benchmark so tokens. Politely cost testing"}

id: 44
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":44,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" Server words. Without remains steady text replies this configurable open"}

id: 45
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":45,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" this testing so time model fine fully same tokens first"}

id: 46
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":46,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" harness that load while politely this. Rust in time stable"}

id: 47
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":47,"messageId":"01a14761-3586-706f-ae67-5af46c119390","partIndex":0,"text":" fixtures."}

id: 48
event: usage.updated
data: {"type":"usage.updated","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":48,"messageId":"01a14761-3586-706f-ae67-5af46c119390","usage":{"inputTokens":67,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1004,"timeToFirstTokenMs":8,"costMicros":null}}

id: 49
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":49,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" cost same a without steady under under stream prompt fine."}

id: 50
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":50,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" For latency inference simple given. Open fixtures while model of"}

id: 51
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":51,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" across that throughput configurable. In fully with returns harness load"}

id: 52
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":52,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" are runs rust harness inference benchmark so tokens. Politely cost"}

id: 53
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":53,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" testing this testing so time model fine fully same tokens"}

id: 54
event: message.delta
data: {"type":"message.delta","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":54,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","partIndex":1,"text":" first fixtures."}

id: 55
event: usage.updated
data: {"type":"usage.updated","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":55,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","usage":{"inputTokens":67,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1263,"timeToFirstTokenMs":12,"costMicros":null}}

id: 56
event: message.completed
data: {"type":"message.completed","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":56,"messageId":"01a14761-3586-706f-ae67-5af46c119390","message":{"id":"01a14761-3586-706f-ae67-5af46c119390","chatId":"01a14761-3580-7330-b842-7a7e3aa81599","parentId":"01a14761-3586-706e-8729-aabc461738e6","role":"assistant","content":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while relay fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark relay open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures.","parts":[{"type":"text","text":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while relay fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark relay open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":67,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1004,"timeToFirstTokenMs":8,"costMicros":null},"followUps":[],"rating":null,"runId":"01a14761-3586-706d-a7f1-e49f347e327a","edited":false,"createdAt":"2026-10-17T01:01:55.464Z","updatedAt":"2026-10-17T01:01:58.482Z","completedAt":"2026-10-17T01:01:58.482Z"}}

id: 57
event: message.completed
data: {"type":"message.completed","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":57,"messageId":"01a14761-3586-7070-bbf1-7adadfe8a46d","message":{"id":"01a14761-3586-7070-bbf1-7adadfe8a46d","chatId":"01a14761-3580-7330-b842-7a7e3aa81599","parentId":"01a14761-3586-706e-8729-aabc461738e6","role":"assistant","content":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while relay fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark relay open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures.","parts":[{"type":"reasoning","text":"Deterministic replies the cost fully same. Deterministic politely. Configurable server runs with stay stream of fine remains. Returns text the. Runs inference remains words returns time fixtures fully steady inference. Are are request. Configurable. Fixtures benchmark so stay in for fully stay quick real every testing fixtures kotlin words. Fixtures.","durationMs":254,"redacted":false},{"type":"text","text":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while relay fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark relay open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures."}],"attachments":[],"model":"mock-reasoner","modelName":"mock-reasoner","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":67,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1263,"timeToFirstTokenMs":12,"costMicros":null},"followUps":[],"rating":null,"runId":"01a14761-3586-706d-a7f1-e49f347e327a","edited":false,"createdAt":"2026-10-17T01:01:55.464Z","updatedAt":"2026-10-17T01:01:59.260Z","completedAt":"2026-10-17T01:01:59.259Z"}}

id: 58
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":58,"chatId":"01a14761-3580-7330-b842-7a7e3aa81599","title":"Compare"}

id: 59
event: run.completed
data: {"type":"run.completed","runId":"01a14761-3586-706d-a7f1-e49f347e327a","seq":59,"status":"completed","error":null}

"""

    val regenerate: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":1,"run":{"id":"01a14761-4e9a-711f-b7fb-c07d64602b55","kind":"regenerate","chatId":"01a14760-ed0a-73c9-b847-e0beccc6bcb4","status":"queued","messageIds":["01a14761-4e9a-7120-9aa5-84e2c73edfed"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a14761-4e9a-711f-b7fb-c07d64602b55/events","pendingInputs":[],"createdAt":"2026-10-17T01:02:01.882Z","startedAt":null,"finishedAt":null},"userMessage":null}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":2,"chatId":"01a14760-ed0a-73c9-b847-e0beccc6bcb4","messageIds":["01a14761-4e9a-7120-9aa5-84e2c73edfed"],"models":["mock"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":3,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","parentId":"01a14760-ed2a-72ff-835a-b41ee01ce32e","model":"mock","modelName":"mock"}

id: 4
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":4,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":"Of. Same politely fully across of text same"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":5,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" simple that fine given of every harness given of replies"}

id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":6,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" request. Without simple without tokens here fixtures steady replies. Here"}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":7,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" fixtures mock. Every fine testing is testing every throughput kotlin prompt"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":8,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" stable inference and real stream cost. Stable prompt stay stable."}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":9,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" Tokens time rust same kotlin benchmark measures steady here is"}

id: 10
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":10,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" quick measures same. A steady steady is. Model fully stream"}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":11,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" inference. Harness the tokens fixtures under every. Mock configurable load"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":12,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" open measures load benchmark seed benchmark load. First simple. First"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":13,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" stable for that inference kotlin replies fixtures this while open"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":14,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" quick deterministic kotlin a the kotlin real time ports rust"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":15,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" and latency kotlin inference stable prompt server deterministic latency model"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":16,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" first prompt and and. Relay while measures. Testing. Measures here."}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":17,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" Is that deterministic so words. Token mock is model testing."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":18,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" First. Steady of. Steady ports. Server for answers real measures"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":19,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" here relay request open steady while. Request same seed time"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":20,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" configurable request harness simple. The throughput latency load of without"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":21,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" with cost mock runs fully. Runs answers stay benchmark remains"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":22,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" server deterministic given tokens for server seed steady. Latency that"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":23,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" stable load kotlin are token. Testing fine replies is fine"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":24,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","partIndex":0,"text":" server."}

id: 25
event: usage.updated
data: {"type":"usage.updated","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":25,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1002,"timeToFirstTokenMs":7,"costMicros":null}}

id: 26
event: message.completed
data: {"type":"message.completed","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":26,"messageId":"01a14761-4e9a-7120-9aa5-84e2c73edfed","message":{"id":"01a14761-4e9a-7120-9aa5-84e2c73edfed","chatId":"01a14760-ed0a-73c9-b847-e0beccc6bcb4","parentId":"01a14760-ed2a-72ff-835a-b41ee01ce32e","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1002,"timeToFirstTokenMs":7,"costMicros":null},"followUps":[],"rating":null,"runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","edited":false,"createdAt":"2026-10-17T01:02:01.883Z","updatedAt":"2026-10-17T01:02:04.897Z","completedAt":"2026-10-17T01:02:04.897Z"}}

id: 27
event: run.completed
data: {"type":"run.completed","runId":"01a14761-4e9a-711f-b7fb-c07d64602b55","seq":27,"status":"completed","error":null}

"""

    val cancelled: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a14761-6242-72b9-ad13-1fc80953e8fe","seq":1,"run":{"id":"01a14761-6242-72b9-ad13-1fc80953e8fe","kind":"send","chatId":"01a14761-623b-71ff-91ef-76359318bb5d","status":"queued","messageIds":["01a14761-6242-72bb-8301-240a144c2813"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a14761-6242-72b9-ad13-1fc80953e8fe/events","pendingInputs":[],"createdAt":"2026-10-17T01:02:06.914Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a14761-6242-72ba-951c-7f7a3f85c95f","chatId":"01a14761-623b-71ff-91ef-76359318bb5d","parentId":null,"role":"user","content":"Write a lot","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-17T01:02:06.915Z","updatedAt":"2026-10-17T01:02:06.915Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a14761-6242-72b9-ad13-1fc80953e8fe","seq":2,"chatId":"01a14761-623b-71ff-91ef-76359318bb5d","messageIds":["01a14761-6242-72bb-8301-240a144c2813"],"models":["mock"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a14761-6242-72b9-ad13-1fc80953e8fe","seq":3,"messageId":"01a14761-6242-72bb-8301-240a144c2813","parentId":"01a14761-6242-72ba-951c-7f7a3f85c95f","model":"mock","modelName":"mock"}

id: 4
event: message.delta
data: {"type":"message.delta","runId":"01a14761-6242-72b9-ad13-1fc80953e8fe","seq":4,"messageId":"01a14761-6242-72bb-8301-240a144c2813","partIndex":0,"text":"Every deterministic token while remains cost harness while"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a14761-6242-72b9-ad13-1fc80953e8fe","seq":5,"messageId":"01a14761-6242-72bb-8301-240a144c2813","partIndex":0,"text":" prompt ports given measures stream politely relay without request text"}

id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a14761-6242-72b9-ad13-1fc80953e8fe","seq":6,"messageId":"01a14761-6242-72bb-8301-240a144c2813","partIndex":0,"text":" throughput. Relay this with a fully runs so. Remains throughput stay"}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a14761-6242-72b9-ad13-1fc80953e8fe","seq":7,"messageId":"01a14761-6242-72bb-8301-240a144c2813","partIndex":0,"text":" deterministic first token every with the given cost while here"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a14761-6242-72b9-ad13-1fc80953e8fe","seq":8,"messageId":"01a14761-6242-72bb-8301-240a144c2813","partIndex":0,"text":" ports in. Relay latency throughput are seed server fixtures seed."}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a14761-6242-72b9-ad13-1fc80953e8fe","seq":9,"messageId":"01a14761-6242-72bb-8301-240a144c2813","partIndex":0,"text":" With stream fine latency that are stream token stream tokens."}

id: 10
event: usage.updated
data: {"type":"usage.updated","runId":"01a14761-6242-72b9-ad13-1fc80953e8fe","seq":10,"messageId":"01a14761-6242-72bb-8301-240a144c2813","usage":{"inputTokens":96,"outputTokens":98,"reasoningTokens":0,"cachedInputTokens":0,"estimated":true,"modelCalls":1,"durationMs":303,"timeToFirstTokenMs":8,"costMicros":null}}

id: 11
event: message.completed
data: {"type":"message.completed","runId":"01a14761-6242-72b9-ad13-1fc80953e8fe","seq":11,"messageId":"01a14761-6242-72bb-8301-240a144c2813","message":{"id":"01a14761-6242-72bb-8301-240a144c2813","chatId":"01a14761-623b-71ff-91ef-76359318bb5d","parentId":"01a14761-6242-72ba-951c-7f7a3f85c95f","role":"assistant","content":"Every deterministic token while remains cost harness while prompt ports given measures stream politely relay without request text throughput. Relay this with a fully runs so. Remains throughput stay deterministic first token every with the given cost while here ports in. Relay latency throughput are seed server fixtures seed. With stream fine latency that are stream token stream tokens.","parts":[{"type":"text","text":"Every deterministic token while remains cost harness while prompt ports given measures stream politely relay without request text throughput. Relay this with a fully runs so. Remains throughput stay deterministic first token every with the given cost while here ports in. Relay latency throughput are seed server fixtures seed. With stream fine latency that are stream token stream tokens."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"cancelled","finishReason":"cancelled","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":96,"outputTokens":98,"reasoningTokens":0,"cachedInputTokens":0,"estimated":true,"modelCalls":1,"durationMs":303,"timeToFirstTokenMs":8,"costMicros":null},"followUps":[],"rating":null,"runId":"01a14761-6242-72b9-ad13-1fc80953e8fe","edited":false,"createdAt":"2026-10-17T01:02:06.916Z","updatedAt":"2026-10-17T01:02:07.224Z","completedAt":"2026-10-17T01:02:07.224Z"}}

id: 12
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a14761-6242-72b9-ad13-1fc80953e8fe","seq":12,"chatId":"01a14761-623b-71ff-91ef-76359318bb5d","title":"Write a lot"}

id: 13
event: run.completed
data: {"type":"run.completed","runId":"01a14761-6242-72b9-ad13-1fc80953e8fe","seq":13,"status":"cancelled","error":null}

"""

    val sendResponse: String =
        """{"userMessage":{"id":"01a14761-6242-72ba-951c-7f7a3f85c95f","chatId":"01a14761-623b-71ff-91ef-76359318bb5d","parentId":null,"role":"user","content":"Write a lot","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-17T01:02:06.915Z","updatedAt":"2026-10-17T01:02:06.915Z","completedAt":null},"run":{"id":"01a14761-6242-72b9-ad13-1fc80953e8fe","kind":"send","chatId":"01a14761-623b-71ff-91ef-76359318bb5d","status":"queued","messageIds":["01a14761-6242-72bb-8301-240a144c2813"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a14761-6242-72b9-ad13-1fc80953e8fe/events","pendingInputs":[],"createdAt":"2026-10-17T01:02:06.914Z","startedAt":null,"finishedAt":null}}"""
}
