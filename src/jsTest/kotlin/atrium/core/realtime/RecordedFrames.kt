// Recorded from atrium-server with owc mock-llm by scripts/capture-streams.mjs. Do not edit by hand.
@file:Suppress("ktlint")

package atrium.core.realtime

/** Server frames of one realtime session, in order (see scripts/capture-streams.mjs). */
val recordedFrames: List<String> =
    listOf(
        """{"type":"ready","connectionId":"c_01M4WGD8RDE84SEC5VJ1GT4CJJ","userId":"01a13905-24de-73fb-aa5b-53027c3801aa","serverTime":"2026-10-14T06:08:18.702Z","heartbeatSeconds":25,"subscriptions":["user:01a13905-24de-73fb-aa5b-53027c3801aa","instance","admin"]}""",
        """{"type":"subscribed","topic":"chat:01a13906-2d16-73fe-9b9c-87b7c819f02b","ref":"s1"}""",
        """{"type":"pong","ref":"p1","serverTime":"2026-10-14T06:08:18.706Z"}""",
        """{"type":"error","code":"not_found","message":"Not found.","ref":"s2","topic":"chat:01920000-0000-7000-8000-000000000000"}""",
        """{"type":"event","topic":"user:01a13905-24de-73fb-aa5b-53027c3801aa","event":"chat.updated","data":{"chatId":"01a13906-2d16-73fe-9b9c-87b7c819f02b","changes":{"title":"Renamed over HTTP"},"updatedAt":"2026-10-14T06:08:16.358Z"},"ts":"2026-10-14T06:08:18.712Z","seq":1}""",
        """{"type":"error","code":"publish_not_allowed","message":"This event cannot be published.","ref":"x1","topic":"chat:01a13906-2d16-73fe-9b9c-87b7c819f02b"}""",
    )
