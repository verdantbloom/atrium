package atrium.core.js

import kotlin.js.Promise

// The browser's fetch API, declared minimally (the core API client is the only caller; see atrium.core.api.Api).

external fun fetch(
    input: String,
    init: dynamic = definedExternally,
): Promise<FetchResponse>

external interface FetchResponse {
    val ok: Boolean
    val status: Int
    val statusText: String
    val headers: FetchHeaders

    /** A `ReadableStream<Uint8Array>` (read it with [atrium.core.streaming.readLines]). */
    val body: dynamic

    fun text(): Promise<String>

    fun blob(): Promise<dynamic>
}

external interface FetchHeaders {
    fun get(name: String): String?
}

/** `new AbortController()`; pass `controller.signal` to [atrium.core.api.Api] calls to cancel them. */
external class AbortController {
    val signal: dynamic

    fun abort()
}

/** `new FormData()` for multipart uploads. */
external class FormData {
    fun append(
        name: String,
        value: dynamic,
        filename: String = definedExternally,
    )
}

/** `new TextDecoder()` for streamed responses. */
external class TextDecoder {
    fun decode(
        input: dynamic = definedExternally,
        options: dynamic = definedExternally,
    ): String
}
