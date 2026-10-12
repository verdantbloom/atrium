package atrium.core.js

/** `io(uri, opts)` from socket.io-client v4 (Engine.IO v4). Use [atrium.core.socket.SocketClient], not this directly. */
@JsModule("socket.io-client")
@JsNonModule
external fun io(
    uri: String,
    opts: dynamic,
): IoSocket

external interface IoSocket {
    val id: String?
    val connected: Boolean
    var auth: dynamic
    val io: IoManager

    fun on(
        event: String,
        listener: Function<Unit>,
    ): IoSocket

    fun off(
        event: String,
        listener: Function<Unit>,
    ): IoSocket

    fun emit(
        event: String,
        vararg args: Any?,
    ): IoSocket

    fun connect(): IoSocket

    fun disconnect(): IoSocket
}

external interface IoManager {
    fun on(
        event: String,
        listener: Function<Unit>,
    ): IoManager

    fun off(
        event: String,
        listener: Function<Unit>,
    ): IoManager
}
