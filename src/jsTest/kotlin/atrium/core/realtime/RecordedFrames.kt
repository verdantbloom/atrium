// Recorded from atrium-server with owc mock-llm by scripts/capture-streams.mjs. Do not edit by hand.
@file:Suppress("ktlint")

package atrium.core.realtime

/** Server frames of one realtime session, in order (see scripts/capture-streams.mjs). */
val recordedFrames: List<String> =
    listOf(
        """{"type":"ready","connectionId":"c_01M4ZQVV98E6ZRS9M0J2RHM4E9","userId":"01a13f7d-6559-72d8-9d24-9f0f3b266566","serverTime":"2026-10-15T12:16:19.754Z","heartbeatSeconds":25,"subscriptions":["user:01a13f7d-6559-72d8-9d24-9f0f3b266566","instance","admin"]}""",
        """{"type":"subscribed","topic":"chat:01a13f7d-76b1-735e-84b5-96a5d87bb6c7","ref":"s1"}""",
        """{"type":"pong","ref":"p1","serverTime":"2026-10-15T12:16:19.758Z"}""",
        """{"type":"error","code":"not_found","message":"Not found.","ref":"s2","topic":"chat:01920000-0000-7000-8000-000000000000"}""",
        """{"type":"event","topic":"user:01a13f7d-6559-72d8-9d24-9f0f3b266566","event":"chat.updated","data":{"chatId":"01a13f7d-76b1-735e-84b5-96a5d87bb6c7","changes":{"title":"Renamed over HTTP"},"updatedAt":"2026-10-15T12:16:17.358Z"},"ts":"2026-10-15T12:16:19.764Z","seq":1}""",
        """{"type":"error","code":"publish_not_allowed","message":"This event cannot be published.","ref":"x1","topic":"chat:01a13f7d-76b1-735e-84b5-96a5d87bb6c7"}""",
    )
