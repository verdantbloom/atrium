package atrium

import atrium.app.App
import atrium.app.Boot
import atrium.core.ui.loadFonts
import react.create
import react.dom.client.createRoot
import web.dom.ElementId
import web.dom.document

fun main() {
    loadFonts()
    Boot.start()
    val root = document.getElementById(ElementId("root")) ?: error("missing #root")
    createRoot(root).render(App.create())
}
