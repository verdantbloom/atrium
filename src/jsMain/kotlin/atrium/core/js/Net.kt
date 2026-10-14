package atrium.core.js

// Browser networking APIs the new core uses (atrium.core.server, atrium.core.realtime), declared minimally.

/** The browser `WebSocket` (text frames only; Atrium's realtime protocol never sends binary frames). */
@JsName("WebSocket")
external class BrowserWebSocket(
    url: String,
    protocols: String,
) {
    /** 0 connecting, 1 open, 2 closing, 3 closed. */
    val readyState: Int

    /** The subprotocol the server chose. */
    val protocol: String
    var onopen: ((dynamic) -> Unit)?
    var onmessage: ((dynamic) -> Unit)?
    var onclose: ((dynamic) -> Unit)?
    var onerror: ((dynamic) -> Unit)?

    fun send(data: String)

    fun close(
        code: Int = definedExternally,
        reason: String = definedExternally,
    )
}

/** `XMLHttpRequest`, used only for uploads with progress (fetch cannot report upload progress). */
@JsName("XMLHttpRequest")
external class BrowserXhr {
    val status: Int
    val statusText: String
    val responseText: String
    val upload: dynamic
    var withCredentials: Boolean
    var onload: ((dynamic) -> Unit)?
    var onerror: ((dynamic) -> Unit)?
    var onabort: ((dynamic) -> Unit)?

    fun open(
        method: String,
        url: String,
    )

    fun setRequestHeader(
        name: String,
        value: String,
    )

    fun getResponseHeader(name: String): String?

    fun send(body: dynamic = definedExternally)

    fun abort()
}

/** A random UUID (version 4) from `crypto.randomUUID()`, with a fallback for non-secure contexts. */
fun randomUuid(): String {
    val crypto = browser.crypto
    if (crypto != null && crypto != undefined && jsTypeOf(crypto.randomUUID) == "function") return crypto.randomUUID().unsafeCast<String>()
    val hex = "0123456789abcdef"
    val chars = CharArray(36)
    for (i in 0 until 36) {
        chars[i] =
            when (i) {
                8, 13, 18, 23 -> '-'
                14 -> '4'
                19 -> hex[8 + (js("Math.random()").unsafeCast<Double>() * 4).toInt()]
                else -> hex[(js("Math.random()").unsafeCast<Double>() * 16).toInt()]
            }
    }
    return chars.concatToString()
}
