// Recorded from atrium-server with owc mock-llm by scripts/capture-streams.mjs. Do not edit by hand.
@file:Suppress("ktlint")

package atrium.core.realtime

/** Server frames of one realtime session, in order (see scripts/capture-streams.mjs). */
val recordedFrames: List<String> =
    listOf(
        """{"type":"ready","connectionId":"c_01M4WHFC7YEEGR2Z390YCXBZEW","userId":"01a13917-39b6-7264-afc9-0194e97ba412","serverTime":"2026-10-14T06:26:56.384Z","heartbeatSeconds":25,"subscriptions":["user:01a13917-39b6-7264-afc9-0194e97ba412","instance","admin"]}""",
        """{"type":"subscribed","topic":"chat:01a13917-3a86-7108-be3a-7407b96cf439","ref":"s1"}""",
        """{"type":"pong","ref":"p1","serverTime":"2026-10-14T06:26:56.388Z"}""",
        """{"type":"error","code":"not_found","message":"Not found.","ref":"s2","topic":"chat:01920000-0000-7000-8000-000000000000"}""",
        """{"type":"event","topic":"user:01a13917-39b6-7264-afc9-0194e97ba412","event":"chat.updated","data":{"chatId":"01a13917-3a86-7108-be3a-7407b96cf439","changes":{"title":"Renamed over HTTP"},"updatedAt":"2026-10-14T06:26:53.991Z"},"ts":"2026-10-14T06:26:56.393Z","seq":1}""",
        """{"type":"error","code":"publish_not_allowed","message":"This event cannot be published.","ref":"x1","topic":"chat:01a13917-3a86-7108-be3a-7407b96cf439"}""",
    )
