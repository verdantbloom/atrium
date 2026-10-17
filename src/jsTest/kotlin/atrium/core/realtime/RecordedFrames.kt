// Recorded from atrium-server with owc mock-llm by scripts/capture-streams.mjs. Do not edit by hand.
@file:Suppress("ktlint")

package atrium.core.realtime

/** Server frames of one realtime session, in order (see scripts/capture-streams.mjs). */
val recordedFrames: List<String> =
    listOf(
        """{"type":"ready","connectionId":"c_01M53P2RYGE078WHED8V1F1HX3","userId":"01a14760-ec0a-7267-bf9b-ae8e04bc1c37","serverTime":"2026-10-17T01:02:07.314Z","heartbeatSeconds":25,"subscriptions":["user:01a14760-ec0a-7267-bf9b-ae8e04bc1c37","instance","admin"]}""",
        """{"type":"subscribed","topic":"chat:01a14760-ed0a-73c9-b847-e0beccc6bcb4","ref":"s1"}""",
        """{"type":"pong","ref":"p1","serverTime":"2026-10-17T01:02:07.319Z"}""",
        """{"type":"error","code":"not_found","message":"Not found.","ref":"s2","topic":"chat:01920000-0000-7000-8000-000000000000"}""",
        """{"type":"event","topic":"user:01a14760-ec0a-7267-bf9b-ae8e04bc1c37","event":"chat.updated","data":{"chatId":"01a14760-ed0a-73c9-b847-e0beccc6bcb4","changes":{"title":"Renamed over HTTP"},"updatedAt":"2026-10-17T01:02:04.897Z"},"ts":"2026-10-17T01:02:07.327Z","seq":1}""",
        """{"type":"error","code":"publish_not_allowed","message":"This event cannot be published.","ref":"x1","topic":"chat:01a14760-ed0a-73c9-b847-e0beccc6bcb4"}""",
    )
