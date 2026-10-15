// Recorded from atrium-server with owc mock-llm by scripts/capture-streams.mjs. Do not edit by hand.
@file:Suppress("ktlint")

package atrium.core.runs

/** Real SSE bodies and responses, keyed by scenario (see scripts/capture-streams.mjs). */
object RecordedStreams {
    val basic: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":1,"run":{"id":"01a13f7d-76c7-7066-baa5-3c43283aa219","kind":"send","chatId":"01a13f7d-76b1-735e-84b5-96a5d87bb6c7","status":"queued","messageIds":["01a13f7d-76c7-7068-bc6e-0e8a5900788a"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13f7d-76c7-7066-baa5-3c43283aa219/events","pendingInputs":[],"createdAt":"2026-10-15T12:15:49.447Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a13f7d-76c7-7067-96a7-410b618b3bb6","chatId":"01a13f7d-76b1-735e-84b5-96a5d87bb6c7","parentId":null,"role":"user","content":"Hello there","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-15T12:15:49.451Z","updatedAt":"2026-10-15T12:15:49.451Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":2,"chatId":"01a13f7d-76b1-735e-84b5-96a5d87bb6c7","messageIds":["01a13f7d-76c7-7068-bc6e-0e8a5900788a"],"models":["mock"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":3,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","parentId":"01a13f7d-76c7-7067-96a7-410b618b3bb6","model":"mock","modelName":"mock"}

id: 4
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":4,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":"Of. Same politely"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":5,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" fully across of text same simple that fine given of"}

id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":6,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" every harness given of replies request. Without simple without tokens"}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":7,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" here fixtures steady replies. Here fixtures mock. Every fine testing is"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":8,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" testing every throughput kotlin prompt stable inference and real stream"}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":9,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" cost. Stable prompt stay stable. Tokens time rust same kotlin"}

id: 10
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":10,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" benchmark measures steady here is quick measures same. A steady"}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":11,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" steady is. Model fully stream inference. Harness the tokens fixtures"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":12,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" under every. Mock configurable load open measures load benchmark seed"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":13,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" benchmark load. First simple. First stable for that inference kotlin"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":14,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" replies fixtures this while open quick deterministic kotlin a the"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":15,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" kotlin real time ports rust and latency kotlin inference stable"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":16,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" prompt server deterministic latency model first prompt and and. Relay"}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":17,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" while measures. Testing. Measures here. Is that deterministic so words."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":18,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" Token mock is model testing. First. Steady of. Steady ports."}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":19,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" Server for answers real measures here relay request open steady"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":20,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" while. Request same seed time configurable request harness simple. The"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":21,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" throughput latency load of without with cost mock runs fully."}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":22,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" Runs answers stay benchmark remains server deterministic given tokens for server"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":23,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" seed steady. Latency that stable load kotlin are token. Testing"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":24,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" fine replies is fine server."}

id: 25
event: usage.updated
data: {"type":"usage.updated","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":25,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1013,"timeToFirstTokenMs":19}}

id: 26
event: message.completed
data: {"type":"message.completed","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":26,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","message":{"id":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","chatId":"01a13f7d-76b1-735e-84b5-96a5d87bb6c7","parentId":"01a13f7d-76c7-7067-96a7-410b618b3bb6","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1013,"timeToFirstTokenMs":19},"followUps":[],"rating":null,"runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","edited":false,"createdAt":"2026-10-15T12:15:49.452Z","updatedAt":"2026-10-15T12:15:52.511Z","completedAt":"2026-10-15T12:15:52.510Z"}}

id: 27
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":27,"chatId":"01a13f7d-76b1-735e-84b5-96a5d87bb6c7","title":"Hello there"}

id: 28
event: run.completed
data: {"type":"run.completed","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":28,"status":"completed","error":null}

"""

    val resumeAfter5: String =
        """id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":6,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" every harness given of replies request. Without simple without tokens"}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":7,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" here fixtures steady replies. Here fixtures mock. Every fine testing is"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":8,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" testing every throughput kotlin prompt stable inference and real stream"}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":9,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" cost. Stable prompt stay stable. Tokens time rust same kotlin"}

id: 10
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":10,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" benchmark measures steady here is quick measures same. A steady"}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":11,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" steady is. Model fully stream inference. Harness the tokens fixtures"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":12,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" under every. Mock configurable load open measures load benchmark seed"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":13,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" benchmark load. First simple. First stable for that inference kotlin"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":14,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" replies fixtures this while open quick deterministic kotlin a the"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":15,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" kotlin real time ports rust and latency kotlin inference stable"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":16,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" prompt server deterministic latency model first prompt and and. Relay"}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":17,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" while measures. Testing. Measures here. Is that deterministic so words."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":18,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" Token mock is model testing. First. Steady of. Steady ports."}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":19,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" Server for answers real measures here relay request open steady"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":20,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" while. Request same seed time configurable request harness simple. The"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":21,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" throughput latency load of without with cost mock runs fully."}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":22,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" Runs answers stay benchmark remains server deterministic given tokens for server"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":23,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" seed steady. Latency that stable load kotlin are token. Testing"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":24,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","partIndex":0,"text":" fine replies is fine server."}

id: 25
event: usage.updated
data: {"type":"usage.updated","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":25,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1013,"timeToFirstTokenMs":19}}

id: 26
event: message.completed
data: {"type":"message.completed","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":26,"messageId":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","message":{"id":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","chatId":"01a13f7d-76b1-735e-84b5-96a5d87bb6c7","parentId":"01a13f7d-76c7-7067-96a7-410b618b3bb6","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1013,"timeToFirstTokenMs":19},"followUps":[],"rating":null,"runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","edited":false,"createdAt":"2026-10-15T12:15:49.452Z","updatedAt":"2026-10-15T12:15:52.511Z","completedAt":"2026-10-15T12:15:52.510Z"}}

id: 27
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":27,"chatId":"01a13f7d-76b1-735e-84b5-96a5d87bb6c7","title":"Hello there"}

id: 28
event: run.completed
data: {"type":"run.completed","runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","seq":28,"status":"completed","error":null}

"""

    val runSnapshot: String =
        """{"id":"01a13f7d-76c7-7066-baa5-3c43283aa219","kind":"send","chatId":"01a13f7d-76b1-735e-84b5-96a5d87bb6c7","status":"completed","messageIds":["01a13f7d-76c7-7068-bc6e-0e8a5900788a"],"models":["mock"],"error":null,"lastEventId":28,"eventsUrl":"/api/v1/runs/01a13f7d-76c7-7066-baa5-3c43283aa219/events","pendingInputs":[],"createdAt":"2026-10-15T12:15:49.447Z","startedAt":"2026-10-15T12:15:49.461Z","finishedAt":"2026-10-15T12:15:55.135Z","snapshot":[{"id":"01a13f7d-76c7-7068-bc6e-0e8a5900788a","chatId":"01a13f7d-76b1-735e-84b5-96a5d87bb6c7","parentId":"01a13f7d-76c7-7067-96a7-410b618b3bb6","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1013,"timeToFirstTokenMs":19},"followUps":[],"rating":null,"runId":"01a13f7d-76c7-7066-baa5-3c43283aa219","edited":false,"createdAt":"2026-10-15T12:15:49.452Z","updatedAt":"2026-10-15T12:15:52.511Z","completedAt":"2026-10-15T12:15:52.510Z"}]}"""

    val reasoning: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":1,"run":{"id":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","kind":"send","chatId":"01a13f7d-8d14-7218-9cfe-e6d3a43d2238","status":"queued","messageIds":["01a13f7d-8d19-72db-8ded-fa85ab604f71"],"models":["mock-reasoner"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13f7d-8d19-72d9-bb20-1a1ee82c47c3/events","pendingInputs":[],"createdAt":"2026-10-15T12:15:55.161Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a13f7d-8d19-72da-9530-d208800d3da9","chatId":"01a13f7d-8d14-7218-9cfe-e6d3a43d2238","parentId":null,"role":"user","content":"Think about it","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-15T12:15:55.161Z","updatedAt":"2026-10-15T12:15:55.161Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":2,"chatId":"01a13f7d-8d14-7218-9cfe-e6d3a43d2238","messageIds":["01a13f7d-8d19-72db-8ded-fa85ab604f71"],"models":["mock-reasoner"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":3,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","parentId":"01a13f7d-8d19-72da-9530-d208800d3da9","model":"mock-reasoner","modelName":"mock-reasoner"}

id: 4
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":4,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":0,"text":"Kotlin. While model real measures server real remains"}

id: 5
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":5,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":0,"text":" seed so tokens open here. Every given prompt. Seed mock"}

id: 6
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":6,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":0,"text":" relay real. Tokens a is are same inference the tokens"}

id: 7
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":7,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":0,"text":" quick. Given. Fine rust stay politely ports answers. Request and"}

id: 8
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":8,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":0,"text":" the given remains fully steady. While load a of same."}

id: 9
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":9,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":0,"text":" Here first."}

id: 10
event: reasoning.completed
data: {"type":"reasoning.completed","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":10,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":0,"durationMs":255,"redacted":false}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":11,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":"Under configurable without words cost kotlin seed"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":12,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" stay answers a real that stream for configurable kotlin tokens"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":13,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" replies configurable in every server request across replies simple steady"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":14,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" benchmark cost words for first measures ports under every. Replies"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":15,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" under kotlin relay relay stable. Replies text that simple measures"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":16,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" testing deterministic across testing. A seed measures stay in answers."}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":17,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" Given. Relay text are tokens across stream here fully latency."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":18,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" Replies in here mock without inference testing benchmark so. That"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":19,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" quick tokens harness. Open answers returns token inference every quick"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":20,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" token replies kotlin fixtures and rust seed while. Ports stable in"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":21,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" of time runs kotlin of benchmark rust. Harness inference. Stay"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":22,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" model. Kotlin simple stream. Real testing fine seed this stay"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":23,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" across deterministic here replies. For tokens latency relay fixtures inference"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":24,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" in politely of request and fixtures mock testing a seed"}

id: 25
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":25,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" server open the text tokens. Throughput fixtures simple stream that"}

id: 26
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":26,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" every. Real across testing with configurable open throughput inference for"}

id: 27
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":27,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" inference. Tokens tokens are tokens real that server. In real"}

id: 28
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":28,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" so tokens without cost. Benchmark stay testing benchmark this latency"}

id: 29
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":29,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" real load answers time load with real fixtures answers request"}

id: 30
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":30,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" request cost open. This steady inference that fixtures token under"}

id: 31
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":31,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","partIndex":1,"text":" seed this."}

id: 32
event: usage.updated
data: {"type":"usage.updated","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":32,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","usage":{"inputTokens":69,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1262,"timeToFirstTokenMs":11}}

id: 33
event: message.completed
data: {"type":"message.completed","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":33,"messageId":"01a13f7d-8d19-72db-8ded-fa85ab604f71","message":{"id":"01a13f7d-8d19-72db-8ded-fa85ab604f71","chatId":"01a13f7d-8d14-7218-9cfe-e6d3a43d2238","parentId":"01a13f7d-8d19-72da-9530-d208800d3da9","role":"assistant","content":"Under configurable without words cost kotlin seed stay answers a real that stream for configurable kotlin tokens replies configurable in every server request across replies simple steady benchmark cost words for first measures ports under every. Replies under kotlin relay relay stable. Replies text that simple measures testing deterministic across testing. A seed measures stay in answers. Given. Relay text are tokens across stream here fully latency. Replies in here mock without inference testing benchmark so. That quick tokens harness. Open answers returns token inference every quick token replies kotlin fixtures and rust seed while. Ports stable in of time runs kotlin of benchmark rust. Harness inference. Stay model. Kotlin simple stream. Real testing fine seed this stay across deterministic here replies. For tokens latency relay fixtures inference in politely of request and fixtures mock testing a seed server open the text tokens. Throughput fixtures simple stream that every. Real across testing with configurable open throughput inference for inference. Tokens tokens are tokens real that server. In real so tokens without cost. Benchmark stay testing benchmark this latency real load answers time load with real fixtures answers request request cost open. This steady inference that fixtures token under seed this.","parts":[{"type":"reasoning","text":"Kotlin. While model real measures server real remains seed so tokens open here. Every given prompt. Seed mock relay real. Tokens a is are same inference the tokens quick. Given. Fine rust stay politely ports answers. Request and the given remains fully steady. While load a of same. Here first.","durationMs":255,"redacted":false},{"type":"text","text":"Under configurable without words cost kotlin seed stay answers a real that stream for configurable kotlin tokens replies configurable in every server request across replies simple steady benchmark cost words for first measures ports under every. Replies under kotlin relay relay stable. Replies text that simple measures testing deterministic across testing. A seed measures stay in answers. Given. Relay text are tokens across stream here fully latency. Replies in here mock without inference testing benchmark so. That quick tokens harness. Open answers returns token inference every quick token replies kotlin fixtures and rust seed while. Ports stable in of time runs kotlin of benchmark rust. Harness inference. Stay model. Kotlin simple stream. Real testing fine seed this stay across deterministic here replies. For tokens latency relay fixtures inference in politely of request and fixtures mock testing a seed server open the text tokens. Throughput fixtures simple stream that every. Real across testing with configurable open throughput inference for inference. Tokens tokens are tokens real that server. In real so tokens without cost. Benchmark stay testing benchmark this latency real load answers time load with real fixtures answers request request cost open. This steady inference that fixtures token under seed this."}],"attachments":[],"model":"mock-reasoner","modelName":"mock-reasoner","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":69,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1262,"timeToFirstTokenMs":11},"followUps":[],"rating":null,"runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","edited":false,"createdAt":"2026-10-15T12:15:55.162Z","updatedAt":"2026-10-15T12:15:58.956Z","completedAt":"2026-10-15T12:15:58.956Z"}}

id: 34
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":34,"chatId":"01a13f7d-8d14-7218-9cfe-e6d3a43d2238","title":"Think about it"}

id: 35
event: run.completed
data: {"type":"run.completed","runId":"01a13f7d-8d19-72d9-bb20-1a1ee82c47c3","seq":35,"status":"completed","error":null}

"""

    val tools: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":1,"run":{"id":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","kind":"send","chatId":"01a13f7d-a8da-735e-ac82-9e9dc46107eb","status":"queued","messageIds":["01a13f7d-a8df-71d0-abb5-a914f1323efd"],"models":["mock-tools"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13f7d-a8df-71ce-a28d-4bf6223d8a7f/events","pendingInputs":[],"createdAt":"2026-10-15T12:16:02.271Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a13f7d-a8df-71cf-ad92-86c4f2c2174a","chatId":"01a13f7d-a8da-735e-ac82-9e9dc46107eb","parentId":null,"role":"user","content":"Use a tool","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-15T12:16:02.272Z","updatedAt":"2026-10-15T12:16:02.272Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":2,"chatId":"01a13f7d-a8da-735e-ac82-9e9dc46107eb","messageIds":["01a13f7d-a8df-71d0-abb5-a914f1323efd"],"models":["mock-tools"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":3,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","parentId":"01a13f7d-a8df-71cf-ad92-86c4f2c2174a","model":"mock-tools","modelName":"mock-tools"}

id: 4
event: tool_call.started
data: {"type":"tool_call.started","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":4,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":0,"toolCallId":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page"}

id: 5
event: tool_call.arguments_delta
data: {"type":"tool_call.arguments_delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":5,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","toolCallId":"call_fba49a7af5bc","delta":"{\"url\":\""}

id: 6
event: tool_call.arguments_delta
data: {"type":"tool_call.arguments_delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":6,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","toolCallId":"call_fba49a7af5bc","delta":"mock\"}"}

id: 7
event: usage.updated
data: {"type":"usage.updated","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":7,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","usage":{"inputTokens":69,"outputTokens":1,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":12,"timeToFirstTokenMs":1}}

id: 8
event: tool_call.updated
data: {"type":"tool_call.updated","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":8,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","toolCall":{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"running","result":null,"startedAt":"2026-10-15T12:16:02.278Z","finishedAt":null}}

id: 9
event: tool_call.updated
data: {"type":"tool_call.updated","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":9,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","toolCall":{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"running","result":null,"startedAt":"2026-10-15T12:16:02.278Z","finishedAt":null}}

id: 10
event: status.updated
data: {"type":"status.updated","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":10,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","step":{"id":"tool_call_fba49a7af5bc_0","kind":"page_fetch","text":"mock","done":true,"error":false,"hidden":false,"queries":[],"links":[],"count":null,"startedAt":"2026-10-15T12:16:02.293Z","finishedAt":"2026-10-15T12:16:02.293Z"}}

id: 11
event: tool_call.updated
data: {"type":"tool_call.updated","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":11,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","toolCall":{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"failed","result":{"text":"Could not read the page: Only http and https URLs without credentials can be read.","files":[],"isError":true,"truncated":false},"startedAt":"2026-10-15T12:16:02.278Z","finishedAt":"2026-10-15T12:16:02.294Z"}}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":12,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":"Are every mock relay words"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":13,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" across cost returns tokens. Rust so steady here model real"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":14,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" quick fine configurable real runs latency while remains in. Stable"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":15,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" testing stable replies across replies are runs kotlin seed and"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":16,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" latency kotlin token ports deterministic time testing benchmark inference. Request"}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":17,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" in simple. Mock and kotlin of open real mock model"}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":18,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" across same for mock. Fine while with time rust fully"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":19,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" under quick. Runs so replies replies remains. Politely model without"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":20,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" while. Rust open fine fine token this first inference server"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":21,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" server the is model rust every open kotlin fixtures fully"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":22,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" measures inference prompt stable stream text while under this runs"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":23,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" are quick are politely prompt quick answers so words. Measures here"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":24,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" model. Mock is cost. Replies measures rust remains prompt so"}

id: 25
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":25,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" tokens configurable real stable the. This of load without throughput"}

id: 26
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":26,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" steady for mock stay inference of fixtures request simple every"}

id: 27
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":27,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" open politely. Fixtures is. Benchmark load with steady harness stay"}

id: 28
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":28,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" that inference same seed rust text seed politely. The. Time"}

id: 29
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":29,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" token of model ports is stable mock. Same steady stay"}

id: 30
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":30,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" steady harness that here. For. Prompt time time are steady"}

id: 31
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":31,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" token given returns testing are. Without testing. Ports replies text"}

id: 32
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":32,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","partIndex":1,"text":" throughput returns testing cost."}

id: 33
event: usage.updated
data: {"type":"usage.updated","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":33,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","usage":{"inputTokens":153,"outputTokens":201,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":2,"durationMs":1015,"timeToFirstTokenMs":1}}

id: 34
event: message.completed
data: {"type":"message.completed","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":34,"messageId":"01a13f7d-a8df-71d0-abb5-a914f1323efd","message":{"id":"01a13f7d-a8df-71d0-abb5-a914f1323efd","chatId":"01a13f7d-a8da-735e-ac82-9e9dc46107eb","parentId":"01a13f7d-a8df-71cf-ad92-86c4f2c2174a","role":"assistant","content":"Are every mock relay words across cost returns tokens. Rust so steady here model real quick fine configurable real runs latency while remains in. Stable testing stable replies across replies are runs kotlin seed and latency kotlin token ports deterministic time testing benchmark inference. Request in simple. Mock and kotlin of open real mock model across same for mock. Fine while with time rust fully under quick. Runs so replies replies remains. Politely model without while. Rust open fine fine token this first inference server server the is model rust every open kotlin fixtures fully measures inference prompt stable stream text while under this runs are quick are politely prompt quick answers so words. Measures here model. Mock is cost. Replies measures rust remains prompt so tokens configurable real stable the. This of load without throughput steady for mock stay inference of fixtures request simple every open politely. Fixtures is. Benchmark load with steady harness stay that inference same seed rust text seed politely. The. Time token of model ports is stable mock. Same steady stay steady harness that here. For. Prompt time time are steady token given returns testing are. Without testing. Ports replies text throughput returns testing cost.","parts":[{"type":"tool_call","id":"call_fba49a7af5bc","toolId":"builtin:fetch_url","name":"fetch_url","displayName":"Read web page","arguments":{"url":"mock"},"status":"failed","result":{"text":"Could not read the page: Only http and https URLs without credentials can be read.","files":[],"isError":true,"truncated":false},"startedAt":"2026-10-15T12:16:02.278Z","finishedAt":"2026-10-15T12:16:02.294Z"},{"type":"text","text":"Are every mock relay words across cost returns tokens. Rust so steady here model real quick fine configurable real runs latency while remains in. Stable testing stable replies across replies are runs kotlin seed and latency kotlin token ports deterministic time testing benchmark inference. Request in simple. Mock and kotlin of open real mock model across same for mock. Fine while with time rust fully under quick. Runs so replies replies remains. Politely model without while. Rust open fine fine token this first inference server server the is model rust every open kotlin fixtures fully measures inference prompt stable stream text while under this runs are quick are politely prompt quick answers so words. Measures here model. Mock is cost. Replies measures rust remains prompt so tokens configurable real stable the. This of load without throughput steady for mock stay inference of fixtures request simple every open politely. Fixtures is. Benchmark load with steady harness stay that inference same seed rust text seed politely. The. Time token of model ports is stable mock. Same steady stay steady harness that here. For. Prompt time time are steady token given returns testing are. Without testing. Ports replies text throughput returns testing cost."}],"attachments":[],"model":"mock-tools","modelName":"mock-tools","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[{"id":"tool_call_fba49a7af5bc_0","kind":"page_fetch","text":"mock","done":true,"error":false,"hidden":false,"queries":[],"links":[],"count":null,"startedAt":"2026-10-15T12:16:02.293Z","finishedAt":"2026-10-15T12:16:02.293Z"}],"usage":{"inputTokens":153,"outputTokens":201,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":2,"durationMs":1015,"timeToFirstTokenMs":1},"followUps":[],"rating":null,"runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","edited":false,"createdAt":"2026-10-15T12:16:02.273Z","updatedAt":"2026-10-15T12:16:05.305Z","completedAt":"2026-10-15T12:16:05.304Z"}}

id: 35
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":35,"chatId":"01a13f7d-a8da-735e-ac82-9e9dc46107eb","title":"Use a tool"}

id: 36
event: run.completed
data: {"type":"run.completed","runId":"01a13f7d-a8df-71ce-a28d-4bf6223d8a7f","seq":36,"status":"completed","error":null}

"""

    val compare: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":1,"run":{"id":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","kind":"send","chatId":"01a13f7d-bef4-70ef-a9f1-05fe5d1ba837","status":"queued","messageIds":["01a13f7d-befa-73a8-8249-ffaaa597a5d4","01a13f7d-befa-73a9-84de-f7f4c533b02d"],"models":["mock","mock-reasoner"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13f7d-befa-73a6-a778-8da7d2ffeb57/events","pendingInputs":[],"createdAt":"2026-10-15T12:16:07.930Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a13f7d-befa-73a7-9493-47036c723a18","chatId":"01a13f7d-bef4-70ef-a9f1-05fe5d1ba837","parentId":null,"role":"user","content":"Compare","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-15T12:16:07.931Z","updatedAt":"2026-10-15T12:16:07.931Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":2,"chatId":"01a13f7d-bef4-70ef-a9f1-05fe5d1ba837","messageIds":["01a13f7d-befa-73a8-8249-ffaaa597a5d4","01a13f7d-befa-73a9-84de-f7f4c533b02d"],"models":["mock","mock-reasoner"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":3,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","parentId":"01a13f7d-befa-73a7-9493-47036c723a18","model":"mock","modelName":"mock"}

id: 4
event: message.started
data: {"type":"message.started","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":4,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","parentId":"01a13f7d-befa-73a7-9493-47036c723a18","model":"mock-reasoner","modelName":"mock-reasoner"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":5,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":"Seed runs load kotlin real steady fully with is"}

id: 6
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":6,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":0,"text":"Deterministic replies the cost fully same. Deterministic politely."}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":7,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" deterministic. Answers fine same are stream for with model this"}

id: 8
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":8,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":0,"text":" Configurable server runs with stay stream of fine remains. Returns"}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":9,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" inference time so. Rust in here server for here under"}

id: 10
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":10,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":0,"text":" text the. Runs inference remains words returns time fixtures fully"}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":11,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" seed. Given model words benchmark harness replies mock of load"}

id: 12
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":12,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":0,"text":" steady inference. Are are request. Configurable. Fixtures benchmark so stay"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":13,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" for while relay fixtures so. Under mock and and remains"}

id: 14
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":14,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":0,"text":" in for fully stay quick real every testing fixtures kotlin"}

id: 15
event: reasoning.delta
data: {"type":"reasoning.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":15,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":0,"text":" words. Fixtures."}

id: 16
event: reasoning.completed
data: {"type":"reasoning.completed","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":16,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":0,"durationMs":255,"redacted":false}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":17,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" kotlin mock that time and with this mock ports for."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":18,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":"Seed runs load kotlin real steady fully"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":19,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" Mock replies fixtures configurable is request seed text stable without"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":20,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" with is deterministic. Answers fine same are stream for with"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":21,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" across open every real deterministic fixtures throughput fine here replies"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":22,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" model this inference time so. Rust in here server for"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":23,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" remains returns fully throughput. Same request replies time seed deterministic"}

id: 24
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":24,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" here under seed. Given model words benchmark harness replies mock"}

id: 25
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":25,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" remains mock harness stay fixtures answers answers fixtures a rust"}

id: 26
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":26,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" of load for while relay fixtures so. Under mock and"}

id: 27
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":27,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" and measures load seed prompt prompt is inference a open"}

id: 28
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":28,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" and remains kotlin mock that time and with this mock"}

id: 29
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":29,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" remains first the real. The that replies server configurable without"}

id: 30
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":30,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" ports for. Mock replies fixtures configurable is request seed text"}

id: 31
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":31,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" fine time throughput benchmark relay open inference. Measures benchmark. Server"}

id: 32
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":32,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" stable without across open every real deterministic fixtures throughput fine"}

id: 33
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":33,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" words. Without remains steady text replies this configurable open harness that"}

id: 34
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":34,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" here replies remains returns fully throughput. Same request replies time"}

id: 35
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":35,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" load while politely this. Rust in time stable cost"}

id: 36
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":36,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" seed deterministic remains mock harness stay fixtures answers answers fixtures"}

id: 37
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":37,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" same a without steady under under stream prompt fine. For latency"}

id: 38
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":38,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" a rust and measures load seed prompt prompt is inference a"}

id: 39
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":39,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" inference simple given. Open fixtures while model of across that"}

id: 40
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":40,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" open remains first the real. The that replies server configurable"}

id: 41
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":41,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" throughput configurable. In fully with returns harness load are runs"}

id: 42
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":42,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" without fine time throughput benchmark relay open inference. Measures benchmark."}

id: 43
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":43,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" rust harness inference benchmark so tokens. Politely cost testing this"}

id: 44
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":44,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" Server words. Without remains steady text replies this configurable open"}

id: 45
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":45,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","partIndex":0,"text":" testing so time model fine fully same tokens first fixtures."}

id: 46
event: usage.updated
data: {"type":"usage.updated","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":46,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","usage":{"inputTokens":67,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1002,"timeToFirstTokenMs":7}}

id: 47
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":47,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" harness that load while politely this. Rust in time stable"}

id: 48
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":48,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" cost same a without steady under under stream prompt fine."}

id: 49
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":49,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" For latency inference simple given. Open fixtures while model of"}

id: 50
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":50,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" across that throughput configurable. In fully with returns harness load"}

id: 51
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":51,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" are runs rust harness inference benchmark so tokens. Politely cost"}

id: 52
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":52,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" testing this testing so time model fine fully same tokens"}

id: 53
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":53,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","partIndex":1,"text":" first fixtures."}

id: 54
event: usage.updated
data: {"type":"usage.updated","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":54,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","usage":{"inputTokens":67,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1262,"timeToFirstTokenMs":11}}

id: 55
event: message.completed
data: {"type":"message.completed","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":55,"messageId":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","message":{"id":"01a13f7d-befa-73a8-8249-ffaaa597a5d4","chatId":"01a13f7d-bef4-70ef-a9f1-05fe5d1ba837","parentId":"01a13f7d-befa-73a7-9493-47036c723a18","role":"assistant","content":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while relay fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark relay open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures.","parts":[{"type":"text","text":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while relay fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark relay open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":67,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1002,"timeToFirstTokenMs":7},"followUps":[],"rating":null,"runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","edited":false,"createdAt":"2026-10-15T12:16:07.932Z","updatedAt":"2026-10-15T12:16:10.944Z","completedAt":"2026-10-15T12:16:10.943Z"}}

id: 56
event: message.completed
data: {"type":"message.completed","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":56,"messageId":"01a13f7d-befa-73a9-84de-f7f4c533b02d","message":{"id":"01a13f7d-befa-73a9-84de-f7f4c533b02d","chatId":"01a13f7d-bef4-70ef-a9f1-05fe5d1ba837","parentId":"01a13f7d-befa-73a7-9493-47036c723a18","role":"assistant","content":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while relay fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark relay open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures.","parts":[{"type":"reasoning","text":"Deterministic replies the cost fully same. Deterministic politely. Configurable server runs with stay stream of fine remains. Returns text the. Runs inference remains words returns time fixtures fully steady inference. Are are request. Configurable. Fixtures benchmark so stay in for fully stay quick real every testing fixtures kotlin words. Fixtures.","durationMs":255,"redacted":false},{"type":"text","text":"Seed runs load kotlin real steady fully with is deterministic. Answers fine same are stream for with model this inference time so. Rust in here server for here under seed. Given model words benchmark harness replies mock of load for while relay fixtures so. Under mock and and remains kotlin mock that time and with this mock ports for. Mock replies fixtures configurable is request seed text stable without across open every real deterministic fixtures throughput fine here replies remains returns fully throughput. Same request replies time seed deterministic remains mock harness stay fixtures answers answers fixtures a rust and measures load seed prompt prompt is inference a open remains first the real. The that replies server configurable without fine time throughput benchmark relay open inference. Measures benchmark. Server words. Without remains steady text replies this configurable open harness that load while politely this. Rust in time stable cost same a without steady under under stream prompt fine. For latency inference simple given. Open fixtures while model of across that throughput configurable. In fully with returns harness load are runs rust harness inference benchmark so tokens. Politely cost testing this testing so time model fine fully same tokens first fixtures."}],"attachments":[],"model":"mock-reasoner","modelName":"mock-reasoner","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":67,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1262,"timeToFirstTokenMs":11},"followUps":[],"rating":null,"runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","edited":false,"createdAt":"2026-10-15T12:16:07.932Z","updatedAt":"2026-10-15T12:16:11.726Z","completedAt":"2026-10-15T12:16:11.725Z"}}

id: 57
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":57,"chatId":"01a13f7d-bef4-70ef-a9f1-05fe5d1ba837","title":"Compare"}

id: 58
event: run.completed
data: {"type":"run.completed","runId":"01a13f7d-befa-73a6-a778-8da7d2ffeb57","seq":58,"status":"completed","error":null}

"""

    val regenerate: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":1,"run":{"id":"01a13f7d-d809-70f8-9a18-e8aade4703f9","kind":"regenerate","chatId":"01a13f7d-76b1-735e-84b5-96a5d87bb6c7","status":"queued","messageIds":["01a13f7d-d809-70f9-a81d-4d70a9accda7"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13f7d-d809-70f8-9a18-e8aade4703f9/events","pendingInputs":[],"createdAt":"2026-10-15T12:16:14.345Z","startedAt":null,"finishedAt":null},"userMessage":null}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":2,"chatId":"01a13f7d-76b1-735e-84b5-96a5d87bb6c7","messageIds":["01a13f7d-d809-70f9-a81d-4d70a9accda7"],"models":["mock"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":3,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","parentId":"01a13f7d-76c7-7067-96a7-410b618b3bb6","model":"mock","modelName":"mock"}

id: 4
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":4,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":"Of. Same politely fully across of text same simple"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":5,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" that fine given of every harness given of replies request."}

id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":6,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" Without simple without tokens here fixtures steady replies. Here fixtures"}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":7,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" mock. Every fine testing is testing every throughput kotlin prompt"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":8,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" stable inference and real stream cost. Stable prompt stay stable."}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":9,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" Tokens time rust same kotlin benchmark measures steady here is"}

id: 10
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":10,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" quick measures same. A steady steady is. Model fully stream"}

id: 11
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":11,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" inference. Harness the tokens fixtures under every. Mock configurable load"}

id: 12
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":12,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" open measures load benchmark seed benchmark load. First simple. First"}

id: 13
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":13,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" stable for that inference kotlin replies fixtures this while open"}

id: 14
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":14,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" quick deterministic kotlin a the kotlin real time ports rust"}

id: 15
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":15,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" and latency kotlin inference stable prompt server deterministic latency model"}

id: 16
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":16,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" first prompt and and. Relay while measures. Testing. Measures here."}

id: 17
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":17,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" Is that deterministic so words. Token mock is model testing."}

id: 18
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":18,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" First. Steady of. Steady ports. Server for answers real measures"}

id: 19
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":19,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" here relay request open steady while. Request same seed time configurable"}

id: 20
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":20,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" request harness simple. The throughput latency load of without with"}

id: 21
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":21,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" cost mock runs fully. Runs answers stay benchmark remains server"}

id: 22
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":22,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" deterministic given tokens for server seed steady. Latency that stable"}

id: 23
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":23,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","partIndex":0,"text":" load kotlin are token. Testing fine replies is fine server."}

id: 24
event: usage.updated
data: {"type":"usage.updated","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":24,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1002,"timeToFirstTokenMs":6}}

id: 25
event: message.completed
data: {"type":"message.completed","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":25,"messageId":"01a13f7d-d809-70f9-a81d-4d70a9accda7","message":{"id":"01a13f7d-d809-70f9-a81d-4d70a9accda7","chatId":"01a13f7d-76b1-735e-84b5-96a5d87bb6c7","parentId":"01a13f7d-76c7-7067-96a7-410b618b3bb6","role":"assistant","content":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server.","parts":[{"type":"text","text":"Of. Same politely fully across of text same simple that fine given of every harness given of replies request. Without simple without tokens here fixtures steady replies. Here fixtures mock. Every fine testing is testing every throughput kotlin prompt stable inference and real stream cost. Stable prompt stay stable. Tokens time rust same kotlin benchmark measures steady here is quick measures same. A steady steady is. Model fully stream inference. Harness the tokens fixtures under every. Mock configurable load open measures load benchmark seed benchmark load. First simple. First stable for that inference kotlin replies fixtures this while open quick deterministic kotlin a the kotlin real time ports rust and latency kotlin inference stable prompt server deterministic latency model first prompt and and. Relay while measures. Testing. Measures here. Is that deterministic so words. Token mock is model testing. First. Steady of. Steady ports. Server for answers real measures here relay request open steady while. Request same seed time configurable request harness simple. The throughput latency load of without with cost mock runs fully. Runs answers stay benchmark remains server deterministic given tokens for server seed steady. Latency that stable load kotlin are token. Testing fine replies is fine server."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":68,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1002,"timeToFirstTokenMs":6},"followUps":[],"rating":null,"runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","edited":false,"createdAt":"2026-10-15T12:16:14.346Z","updatedAt":"2026-10-15T12:16:17.358Z","completedAt":"2026-10-15T12:16:17.358Z"}}

id: 26
event: run.completed
data: {"type":"run.completed","runId":"01a13f7d-d809-70f8-9a18-e8aade4703f9","seq":26,"status":"completed","error":null}

"""

    val cancelled: String =
        """id: 1
event: run.created
data: {"type":"run.created","runId":"01a13f7d-ebad-721e-a23c-3ff2791e2276","seq":1,"run":{"id":"01a13f7d-ebad-721e-a23c-3ff2791e2276","kind":"send","chatId":"01a13f7d-eba8-7048-b9a0-0ff51752739d","status":"queued","messageIds":["01a13f7d-ebad-7220-ad13-ccf7a04af86c"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13f7d-ebad-721e-a23c-3ff2791e2276/events","pendingInputs":[],"createdAt":"2026-10-15T12:16:19.373Z","startedAt":null,"finishedAt":null},"userMessage":{"id":"01a13f7d-ebad-721f-945e-35df41ac951a","chatId":"01a13f7d-eba8-7048-b9a0-0ff51752739d","parentId":null,"role":"user","content":"Write a lot","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-15T12:16:19.374Z","updatedAt":"2026-10-15T12:16:19.374Z","completedAt":null}}

id: 2
event: run.started
data: {"type":"run.started","runId":"01a13f7d-ebad-721e-a23c-3ff2791e2276","seq":2,"chatId":"01a13f7d-eba8-7048-b9a0-0ff51752739d","messageIds":["01a13f7d-ebad-7220-ad13-ccf7a04af86c"],"models":["mock"]}

id: 3
event: message.started
data: {"type":"message.started","runId":"01a13f7d-ebad-721e-a23c-3ff2791e2276","seq":3,"messageId":"01a13f7d-ebad-7220-ad13-ccf7a04af86c","parentId":"01a13f7d-ebad-721f-945e-35df41ac951a","model":"mock","modelName":"mock"}

id: 4
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-ebad-721e-a23c-3ff2791e2276","seq":4,"messageId":"01a13f7d-ebad-7220-ad13-ccf7a04af86c","partIndex":0,"text":"Every deterministic token while remains cost harness while prompt"}

id: 5
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-ebad-721e-a23c-3ff2791e2276","seq":5,"messageId":"01a13f7d-ebad-7220-ad13-ccf7a04af86c","partIndex":0,"text":" ports given measures stream politely relay without request text throughput."}

id: 6
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-ebad-721e-a23c-3ff2791e2276","seq":6,"messageId":"01a13f7d-ebad-7220-ad13-ccf7a04af86c","partIndex":0,"text":" Relay this with a fully runs so. Remains throughput stay"}

id: 7
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-ebad-721e-a23c-3ff2791e2276","seq":7,"messageId":"01a13f7d-ebad-7220-ad13-ccf7a04af86c","partIndex":0,"text":" deterministic first token every with the given cost while here"}

id: 8
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-ebad-721e-a23c-3ff2791e2276","seq":8,"messageId":"01a13f7d-ebad-7220-ad13-ccf7a04af86c","partIndex":0,"text":" ports in. Relay latency throughput are seed server fixtures seed."}

id: 9
event: message.delta
data: {"type":"message.delta","runId":"01a13f7d-ebad-721e-a23c-3ff2791e2276","seq":9,"messageId":"01a13f7d-ebad-7220-ad13-ccf7a04af86c","partIndex":0,"text":" With stream fine latency that are stream token stream tokens."}

id: 10
event: usage.updated
data: {"type":"usage.updated","runId":"01a13f7d-ebad-721e-a23c-3ff2791e2276","seq":10,"messageId":"01a13f7d-ebad-7220-ad13-ccf7a04af86c","usage":{"inputTokens":96,"outputTokens":98,"reasoningTokens":0,"cachedInputTokens":0,"estimated":true,"modelCalls":1,"durationMs":303,"timeToFirstTokenMs":7}}

id: 11
event: message.completed
data: {"type":"message.completed","runId":"01a13f7d-ebad-721e-a23c-3ff2791e2276","seq":11,"messageId":"01a13f7d-ebad-7220-ad13-ccf7a04af86c","message":{"id":"01a13f7d-ebad-7220-ad13-ccf7a04af86c","chatId":"01a13f7d-eba8-7048-b9a0-0ff51752739d","parentId":"01a13f7d-ebad-721f-945e-35df41ac951a","role":"assistant","content":"Every deterministic token while remains cost harness while prompt ports given measures stream politely relay without request text throughput. Relay this with a fully runs so. Remains throughput stay deterministic first token every with the given cost while here ports in. Relay latency throughput are seed server fixtures seed. With stream fine latency that are stream token stream tokens.","parts":[{"type":"text","text":"Every deterministic token while remains cost harness while prompt ports given measures stream politely relay without request text throughput. Relay this with a fully runs so. Remains throughput stay deterministic first token every with the given cost while here ports in. Relay latency throughput are seed server fixtures seed. With stream fine latency that are stream token stream tokens."}],"attachments":[],"model":"mock","modelName":"mock","arena":null,"status":"cancelled","finishReason":"cancelled","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":96,"outputTokens":98,"reasoningTokens":0,"cachedInputTokens":0,"estimated":true,"modelCalls":1,"durationMs":303,"timeToFirstTokenMs":7},"followUps":[],"rating":null,"runId":"01a13f7d-ebad-721e-a23c-3ff2791e2276","edited":false,"createdAt":"2026-10-15T12:16:19.375Z","updatedAt":"2026-10-15T12:16:19.681Z","completedAt":"2026-10-15T12:16:19.681Z"}}

id: 12
event: chat.title_updated
data: {"type":"chat.title_updated","runId":"01a13f7d-ebad-721e-a23c-3ff2791e2276","seq":12,"chatId":"01a13f7d-eba8-7048-b9a0-0ff51752739d","title":"Write a lot"}

id: 13
event: run.completed
data: {"type":"run.completed","runId":"01a13f7d-ebad-721e-a23c-3ff2791e2276","seq":13,"status":"cancelled","error":null}

"""

    val sendResponse: String =
        """{"userMessage":{"id":"01a13f7d-ebad-721f-945e-35df41ac951a","chatId":"01a13f7d-eba8-7048-b9a0-0ff51752739d","parentId":null,"role":"user","content":"Write a lot","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-15T12:16:19.374Z","updatedAt":"2026-10-15T12:16:19.374Z","completedAt":null},"run":{"id":"01a13f7d-ebad-721e-a23c-3ff2791e2276","kind":"send","chatId":"01a13f7d-eba8-7048-b9a0-0ff51752739d","status":"queued","messageIds":["01a13f7d-ebad-7220-ad13-ccf7a04af86c"],"models":["mock"],"error":null,"lastEventId":0,"eventsUrl":"/api/v1/runs/01a13f7d-ebad-721e-a23c-3ff2791e2276/events","pendingInputs":[],"createdAt":"2026-10-15T12:16:19.373Z","startedAt":null,"finishedAt":null}}"""
}
