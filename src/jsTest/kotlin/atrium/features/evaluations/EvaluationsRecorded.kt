// Recorded from atrium-server (prebuilt, main) with owc mock-llm. Do not edit by hand.
@file:Suppress("ktlint")

package atrium.features.evaluations

/** Real answers of atrium-server for the evaluations area. */
object EvaluationsRecorded {
    /** `GET /chats/{c}/thread`: an arena reply (model `blind`, candidates mock and mock-reasoner) before its rating; content shortened. */
    val message: String = """{"id":"01a13baa-4110-72f3-9785-83cca2856ca1","chatId":"01a13baa-410a-70e4-9194-3124da37cbba","parentId":"01a13baa-4110-72f2-b9c7-72c50da88b0e","role":"assistant","content":"Four.","parts":[{"type":"text","text":"Four."}],"attachments":[],"model":"blind","modelName":null,"arena":{"arenaModelId":"blind","revealed":false,"actualModelId":null},"status":"completed","finishReason":"stop","error":null,"citations":[],"statusSteps":[],"usage":{"inputTokens":69,"outputTokens":250,"reasoningTokens":0,"cachedInputTokens":0,"estimated":false,"modelCalls":1,"durationMs":1262,"timeToFirstTokenMs":11},"followUps":[],"rating":null,"runId":"01a13baa-4110-72f1-94bb-20318a9832be","edited":false,"createdAt":"2026-10-14T18:26:15.954Z","updatedAt":"2026-10-14T18:26:19.744Z","completedAt":"2026-10-14T18:26:19.743Z","siblingIds":["01a13baa-4110-72f3-9785-83cca2856ca1"],"childIds":[]}"""

    /** `PUT …/messages/{m}/rating` of that reply: `{"value":-1,"reasons":["too_short","other"],"tags":["Maths","dates"],"comment":"Explain more."}`. */
    val rating: String = """{"id":"01a13baa-5e1b-7192-baed-a96e14c9860f","chatId":"01a13baa-410a-70e4-9194-3124da37cbba","messageId":"01a13baa-4110-72f3-9785-83cca2856ca1","parentMessageId":"01a13baa-4110-72f2-b9c7-72c50da88b0e","user":{"id":"01a13baa-40c5-72c7-999a-b0564f74a137","name":"Eve","avatarUrl":null},"value":-1,"reasons":["too_short","other"],"tags":["Maths","dates"],"comment":"Explain more.","modelId":"blind","actualModel":{"id":"mock-reasoner","name":"mock-reasoner"},"arena":true,"comparisons":[],"createdAt":"2026-10-14T18:26:23.387Z","updatedAt":"2026-10-14T18:26:23.387Z"}"""

    /** `GET /ratings/{id}` (admin) of that rating; snapshot reply shortened. */
    val detail: String = """{"id":"01a13baa-5e1b-7192-baed-a96e14c9860f","chatId":"01a13baa-410a-70e4-9194-3124da37cbba","messageId":"01a13baa-4110-72f3-9785-83cca2856ca1","parentMessageId":"01a13baa-4110-72f2-b9c7-72c50da88b0e","user":{"id":"01a13baa-40c5-72c7-999a-b0564f74a137","name":"Eve","avatarUrl":null},"value":-1,"reasons":["too_short","other"],"tags":["Maths","dates"],"comment":"Explain more.","modelId":"blind","actualModel":{"id":"mock-reasoner","name":"mock-reasoner"},"arena":true,"comparisons":[],"createdAt":"2026-10-14T18:26:23.387Z","updatedAt":"2026-10-14T18:26:23.387Z","snapshot":{"question":"What is 2+2?","reply":"Four.","questionFiles":[],"capturedAt":"2026-10-14T18:26:23.387Z"}}"""

    /** `GET /evaluations/leaderboard` after a few ratings (no comparisons). */
    val leaderboard: String = """{"items":[{"rank":1,"model":{"id":"mock","name":"mock"},"rating":1000,"comparisons":0,"wins":0,"losses":0,"ties":0,"thumbsUp":7,"thumbsDown":5},{"rank":1,"model":{"id":"mock-reasoner","name":"mock-reasoner"},"rating":1000,"comparisons":0,"wins":0,"losses":0,"ties":0,"thumbsUp":4,"thumbsDown":4}],"comparisonCount":0,"ratingCount":20,"initialRating":1000,"kFactor":32,"computedAt":"2026-10-14T18:26:23.395Z"}"""
}
