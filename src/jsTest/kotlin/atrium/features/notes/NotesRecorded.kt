// Recorded from atrium-server (prebuilt, main) with owc mock-llm. Do not edit by hand.
@file:Suppress("ktlint")

package atrium.features.notes

/** Real answers of atrium-server for the notes area. */
object NotesRecorded {
    /** `PATCH /notes/{id}` with everyone `read`, a user grant (`write`) and a group grant (`read`), as the owner. */
    val note: String = """{"id":"01a1397f-0c85-7361-891d-085259fa3cbf","title":"Weekly sync","content":"# Hello\n\n**World**","preview":"Hello World","owner":{"id":"01a1397d-59d8-70fb-b8f6-9553552c6969","name":"Admin","avatarUrl":null},"access":{"everyone":"read","grants":[{"principalType":"user","principalId":"01a1397f-0c51-7052-a229-f3f5f82d9a4b","level":"write","principal":{"id":"01a1397f-0c51-7052-a229-f3f5f82d9a4b","name":"Bea Fixture","avatarUrl":null}},{"principalType":"group","principalId":"01a1397f-0c79-705d-8c63-f1d358ac4f02","level":"read","principal":{"id":"01a1397f-0c79-705d-8c63-f1d358ac4f02","name":"Crew","memberCount":2}}]},"myAccess":"owner","everyoneAccess":"read","shared":true,"pinned":false,"version":2,"yjsStateVector":"AY6zprQLEg==","docSizeBytes":38,"createdAt":"2026-10-14T08:19:50.021Z","updatedAt":"2026-10-14T08:19:50.025Z","lastEditedBy":null,"lastEditedAt":null}"""

    /** `GET /notes?limit=5`. */
    val page: String = """{"items":[{"id":"01a1397f-0c85-7361-891d-085259fa3cbf","title":"Weekly sync","preview":"Hello World","owner":{"id":"01a1397d-59d8-70fb-b8f6-9553552c6969","name":"Admin","avatarUrl":null},"myAccess":"owner","everyoneAccess":"read","shared":true,"pinned":false,"version":2,"createdAt":"2026-10-14T08:19:50.021Z","updatedAt":"2026-10-14T08:19:50.025Z","lastEditedBy":null,"lastEditedAt":null},{"id":"01a1397d-5c82-72cc-9732-f95ce3715b01","title":"Trip plan u7tis (v2)","preview":"Day one: beach walk Beta from Bea Alpha from the owner Day three: ferry Day five: owner Day four: offline Day six: over HTTP Day seven: after Bea","owner":{"id":"01a1397d-59d8-70fb-b8f6-9553552c6969","name":"Admin","avatarUrl":null},"myAccess":"owner","everyoneAccess":"none","shared":false,"pinned":false,"version":7,"createdAt":"2026-10-14T08:17:59.426Z","updatedAt":"2026-10-14T08:18:41.311Z","lastEditedBy":{"id":"01a1397d-59d8-70fb-b8f6-9553552c6969","name":"Admin","avatarUrl":null},"lastEditedAt":"2026-10-14T08:18:40.310Z"}],"nextCursor":null}"""

    /** `GET /notes/{id}/yjs` of the note above (base64) and its `Atrium-Yjs-State-Vector`. */
    const val yjsState: String = "AQGOs6a0CwAEAQdjb250ZW50EiMgSGVsbG8KCioqV29ybGQqKgA="
    const val stateVector: String = "AY6zprQLEg=="

    /** `POST /notes/{id}/yjs` with bytes the server already had. */
    val applied: String = """{"noteId":"01a1397f-0c85-7361-891d-085259fa3cbf","changed":false,"stateVector":"AY6zprQLEg==","docSizeBytes":38}"""

    /** `PATCH /notes/{id}` with a grant to a user that does not exist. */
    val badGrant: String = """{"type":"https://atrium.dev/problems/validation_failed","title":"Some fields are not valid.","status":422,"code":"validation_failed","detail":"access.grants[0]: no such user.","requestId":"01M4WQY35ZE2W8JA3RW7PC2XMS","errors":[{"field":"access.grants[0]","code":"not_found","message":"no such user."}]}"""

    /** `POST /notes/{id}/assist` (`summarize`, model `mock`): the first and last events (the completed text cut to its first sentence). */
    val assist: String = """event: assist.started
data: {"modelId":"mock","action":"summarize"}

event: assist.delta
data: {"text":"Stay"}

event: assist.delta
data: {"text":" token"}

event: assist.delta
data: {"text":" stay"}

event: assist.completed
data: {"text":"Stay token stay returns model inference replies.","usage":{"inputTokens":57,"outputTokens":200}}

"""
}
