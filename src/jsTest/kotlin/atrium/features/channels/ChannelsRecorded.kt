// Recorded from atrium-server (prebuilt, main) with owc mock-llm by e2e/channels/support/record.mjs. Do not edit by hand.
@file:Suppress("ktlint")

package atrium.features.channels

/** Real answers and realtime frames of atrium-server for the channels area. */
object ChannelsRecorded {
    /** Ids: the top-level message, Bea's reply, Bea. */
    const val topId: String = "01a13bb0-f64a-7381-9a96-35aadfc9c765"
    const val replyId: String = "01a13bb0-f69f-71c6-ad26-ad5c482597b4"
    const val beaId: String = "01a13bb0-f3f3-7113-a213-a61c6bb171ba"
    const val adminId: String = "01a13bb0-f103-71b3-a2b1-a528b0cff64c"

    /** `GET /channels/{id}` as the owner (a user grant with `write`). */
    val channel: String = """{"id":"01a13bb0-f44c-718e-ae74-887e93ad312a","name":"release-team","description":"Release coordination.","owner":{"id":"01a13bb0-f103-71b3-a2b1-a528b0cff64c","name":"Admin","avatarUrl":null},"access":{"everyone":"none","grants":[{"principalType":"user","principalId":"01a13bb0-f3f3-7113-a213-a61c6bb171ba","level":"write","principal":{"id":"01a13bb0-f3f3-7113-a213-a61c6bb171ba","name":"Bea Fixture","avatarUrl":null}}]},"myAccess":"owner","archived":false,"archivedAt":null,"lastMessageAt":"2026-10-14T18:33:35.647Z","unreadCount":0,"mentionCount":0,"lastReadMessageId":"01a13bb0-f64a-7381-9a96-35aadfc9c765","version":1,"createdAt":"2026-10-14T18:33:35.052Z","updatedAt":"2026-10-14T18:33:35.052Z"}"""

    /** The same channel as Bea, a writer (writers see `access`; readers get null). */
    val channelAsWriter: String = """{"id":"01a13bb0-f44c-718e-ae74-887e93ad312a","name":"release-team","description":"Release coordination.","owner":{"id":"01a13bb0-f103-71b3-a2b1-a528b0cff64c","name":"Admin","avatarUrl":null},"access":{"everyone":"none","grants":[{"principalType":"user","principalId":"01a13bb0-f3f3-7113-a213-a61c6bb171ba","level":"write","principal":{"id":"01a13bb0-f3f3-7113-a213-a61c6bb171ba","name":"Bea Fixture","avatarUrl":null}}]},"myAccess":"write","archived":false,"archivedAt":null,"lastMessageAt":"2026-10-14T18:33:35.647Z","unreadCount":0,"mentionCount":0,"lastReadMessageId":"01a13bb0-f64a-7381-9a96-35aadfc9c765","version":1,"createdAt":"2026-10-14T18:33:35.052Z","updatedAt":"2026-10-14T18:33:35.052Z"}"""

    /** `GET …/messages/{id}/replies`: the model reply (complete) and a reply by Bea, oldest first. */
    val replies: String = """{"items":[{"id":"01a13bb0-f64b-7373-bad5-cc86dc3b1502","channelId":"01a13bb0-f44c-718e-ae74-887e93ad312a","parentId":"01a13bb0-f64a-7381-9a96-35aadfc9c765","author":{"type":"model","id":"mock","name":"mock","avatarUrl":null},"content":"Rust fixtures replies stay runs first are steady first every. Load cost tokens across here deterministic token. Are stable. Ports returns. Benchmark and answers.","attachments":[],"mentions":{"users":[],"models":[]},"reactions":[],"replyCount":0,"lastReplyAt":null,"pinned":false,"pinnedAt":null,"pinnedBy":null,"deleted":false,"status":"complete","error":null,"inReplyToMessageId":"01a13bb0-f64a-7381-9a96-35aadfc9c765","triggeredBy":{"id":"01a13bb0-f103-71b3-a2b1-a528b0cff64c","name":"Admin","avatarUrl":null},"runId":"01a13bb0-f681-71a6-8fd7-02db2b46c4e5","editedAt":null,"createdAt":"2026-10-14T18:33:35.562Z","updatedAt":"2026-10-14T18:33:35.858Z"},{"id":"01a13bb0-f69f-71c6-ad26-ad5c482597b4","channelId":"01a13bb0-f44c-718e-ae74-887e93ad312a","parentId":"01a13bb0-f64a-7381-9a96-35aadfc9c765","author":{"type":"user","id":"01a13bb0-f3f3-7113-a213-a61c6bb171ba","name":"Bea Fixture","avatarUrl":null},"content":"A reply in the thread.","attachments":[],"mentions":{"users":[],"models":[]},"reactions":[],"replyCount":0,"lastReplyAt":null,"pinned":false,"pinnedAt":null,"pinnedBy":null,"deleted":false,"status":"complete","error":null,"inReplyToMessageId":null,"triggeredBy":null,"runId":null,"editedAt":null,"createdAt":"2026-10-14T18:33:35.647Z","updatedAt":"2026-10-14T18:33:35.647Z"}],"nextCursor":null}"""

    /** `PUT …/reactions/👍` as Bea. */
    val reactions: String = """{"messageId":"01a13bb0-f64a-7381-9a96-35aadfc9c765","items":[{"emoji":"👍","count":1,"reactedByMe":true,"userIds":["01a13bb0-f3f3-7113-a213-a61c6bb171ba"]}]}"""

    /** `PUT /channels/{id}/read` as Bea. */
    val readState: String = """{"channelId":"01a13bb0-f44c-718e-ae74-887e93ad312a","lastReadMessageId":"01a13bb0-f64a-7381-9a96-35aadfc9c765","lastReadAt":"2026-10-14T18:33:36.980Z","unreadCount":0,"mentionCount":0}"""

    /** `channel.message_created` of the top-level message (mentions Bea and `mock`). */
    val created: String = """{"type":"event","topic":"channel:01a13bb0-f44c-718e-ae74-887e93ad312a","event":"channel.message_created","data":{"channelId":"01a13bb0-f44c-718e-ae74-887e93ad312a","message":{"id":"01a13bb0-f64a-7381-9a96-35aadfc9c765","channelId":"01a13bb0-f44c-718e-ae74-887e93ad312a","parentId":null,"author":{"type":"user","id":"01a13bb0-f103-71b3-a2b1-a528b0cff64c","name":"Admin","avatarUrl":null},"content":"Hello <@user:01a13bb0-f3f3-7113-a213-a61c6bb171ba>, <@model:mock> please summarise.","attachments":[],"mentions":{"users":[{"id":"01a13bb0-f3f3-7113-a213-a61c6bb171ba","name":"Bea Fixture","avatarUrl":null}],"models":[{"id":"mock","name":"mock"}]},"reactions":[],"replyCount":1,"lastReplyAt":"2026-10-14T18:33:35.562Z","pinned":false,"pinnedAt":null,"pinnedBy":null,"deleted":false,"status":"complete","error":null,"inReplyToMessageId":null,"triggeredBy":null,"runId":null,"editedAt":null,"createdAt":"2026-10-14T18:33:35.562Z","updatedAt":"2026-10-14T18:33:35.562Z"}},"ts":"2026-10-14T18:33:35.580Z","seq":1}"""

    /** `channel.message_created` of the model reply placeholder (streaming, in the thread). */
    val modelCreated: String = """{"type":"event","topic":"channel:01a13bb0-f44c-718e-ae74-887e93ad312a","event":"channel.message_created","data":{"channelId":"01a13bb0-f44c-718e-ae74-887e93ad312a","message":{"id":"01a13bb0-f64b-7373-bad5-cc86dc3b1502","channelId":"01a13bb0-f44c-718e-ae74-887e93ad312a","parentId":"01a13bb0-f64a-7381-9a96-35aadfc9c765","author":{"type":"model","id":"mock","name":"mock","avatarUrl":null},"content":"","attachments":[],"mentions":{"users":[],"models":[]},"reactions":[],"replyCount":0,"lastReplyAt":null,"pinned":false,"pinnedAt":null,"pinnedBy":null,"deleted":false,"status":"streaming","error":null,"inReplyToMessageId":"01a13bb0-f64a-7381-9a96-35aadfc9c765","triggeredBy":{"id":"01a13bb0-f103-71b3-a2b1-a528b0cff64c","name":"Admin","avatarUrl":null},"runId":null,"editedAt":null,"createdAt":"2026-10-14T18:33:35.562Z","updatedAt":"2026-10-14T18:33:35.562Z"}},"ts":"2026-10-14T18:33:35.581Z","seq":2}"""

    /** The first `channel.message_delta`. */
    val delta: String = """{"type":"event","topic":"channel:01a13bb0-f44c-718e-ae74-887e93ad312a","event":"channel.message_delta","data":{"channelId":"01a13bb0-f44c-718e-ae74-887e93ad312a","messageId":"01a13bb0-f64b-7373-bad5-cc86dc3b1502","parentId":"01a13bb0-f64a-7381-9a96-35aadfc9c765","delta":"Rust fixtures replies stay"},"ts":"2026-10-14T18:33:35.744Z","seq":8}"""

    /** `channel.message_updated` of the finished model reply. */
    val modelDone: String = """{"type":"event","topic":"channel:01a13bb0-f44c-718e-ae74-887e93ad312a","event":"channel.message_updated","data":{"channelId":"01a13bb0-f44c-718e-ae74-887e93ad312a","message":{"id":"01a13bb0-f64b-7373-bad5-cc86dc3b1502","channelId":"01a13bb0-f44c-718e-ae74-887e93ad312a","parentId":"01a13bb0-f64a-7381-9a96-35aadfc9c765","author":{"type":"model","id":"mock","name":"mock","avatarUrl":null},"content":"Rust fixtures replies stay runs first are steady first every. Load cost tokens across here deterministic token. Are stable. Ports returns. Benchmark and answers.","attachments":[],"mentions":{"users":[],"models":[]},"reactions":[],"replyCount":0,"lastReplyAt":null,"pinned":false,"pinnedAt":null,"pinnedBy":null,"deleted":false,"status":"complete","error":null,"inReplyToMessageId":"01a13bb0-f64a-7381-9a96-35aadfc9c765","triggeredBy":{"id":"01a13bb0-f103-71b3-a2b1-a528b0cff64c","name":"Admin","avatarUrl":null},"runId":"01a13bb0-f681-71a6-8fd7-02db2b46c4e5","editedAt":null,"createdAt":"2026-10-14T18:33:35.562Z","updatedAt":"2026-10-14T18:33:35.858Z"}},"ts":"2026-10-14T18:33:35.863Z","seq":11}"""

    /** `channel.reaction_changed` (Bea added 👍). */
    val reactionChanged: String = """{"type":"event","topic":"channel:01a13bb0-f44c-718e-ae74-887e93ad312a","event":"channel.reaction_changed","data":{"channelId":"01a13bb0-f44c-718e-ae74-887e93ad312a","messageId":"01a13bb0-f64a-7381-9a96-35aadfc9c765","userId":"01a13bb0-f3f3-7113-a213-a61c6bb171ba","emoji":"👍","added":true,"reactions":[{"emoji":"👍","count":1,"userIds":["01a13bb0-f3f3-7113-a213-a61c6bb171ba"]}]},"ts":"2026-10-14T18:33:36.523Z","seq":13}"""

    /** `channel.typing` relayed from Bea. */
    val typing: String = """{"type":"event","topic":"channel:01a13bb0-f44c-718e-ae74-887e93ad312a","event":"channel.typing","data":{"channelId":"01a13bb0-f44c-718e-ae74-887e93ad312a","parentId":null,"user":{"id":"01a13bb0-f3f3-7113-a213-a61c6bb171ba","name":"Bea Fixture"}},"ts":"2026-10-14T18:33:36.531Z","seq":14}"""
}
