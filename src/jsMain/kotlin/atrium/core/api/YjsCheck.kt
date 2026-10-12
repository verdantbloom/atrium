package atrium.core.api

import atrium.core.js.YjsModule
import atrium.core.js.newDoc

/** A Yjs round trip (insert in one doc, apply the update to another): used by the dev kit's library check. */
object YjsCheck {
    fun roundTrip(y: YjsModule): Boolean {
        val a = y.newDoc()
        a.getText("t").insert(0, "hello")
        val b = y.newDoc()
        y.applyUpdate(b, y.encodeStateAsUpdate(a))
        val ok = b.getText("t").toString() == "hello"
        a.destroy()
        b.destroy()
        return ok
    }
}
