package atrium.core.js

/**
 * Types for the parts of Yjs Atrium uses. Yjs is loaded lazily with [Lazy.yjs] (it is only needed by notes), so these
 * are plain external interfaces, not `@JsModule` declarations. Add members here only if several features need them;
 * a feature-local `external interface` is fine otherwise.
 */
external interface YjsModule {
    fun encodeStateAsUpdate(
        doc: YDoc,
        encodedTargetStateVector: dynamic = definedExternally,
    ): dynamic

    fun applyUpdate(
        doc: YDoc,
        update: dynamic,
        transactionOrigin: Any? = definedExternally,
    )

    fun encodeStateVector(doc: YDoc): dynamic
}

/** `new Y.Doc()`. */
fun YjsModule.newDoc(): YDoc {
    val ctor = asDynamic().Doc
    return js("new ctor()").unsafeCast<YDoc>()
}

external interface YDoc {
    val clientID: Double

    fun getText(name: String = definedExternally): YText

    fun on(
        event: String,
        handler: Function<Unit>,
    )

    fun off(
        event: String,
        handler: Function<Unit>,
    )

    fun destroy()
}

external interface YText {
    val length: Int

    override fun toString(): String

    fun insert(
        index: Int,
        text: String,
    )

    fun delete(
        index: Int,
        length: Int,
    )
}

/** A Yjs round trip (insert in one doc, apply the update to another): the dev kit's library check. */
fun yjsRoundTrip(y: YjsModule): Boolean {
    val a = y.newDoc()
    a.getText("t").insert(0, "hello")
    val b = y.newDoc()
    y.applyUpdate(b, y.encodeStateAsUpdate(a))
    val ok = b.getText("t").toString() == "hello"
    a.destroy()
    b.destroy()
    return ok
}
