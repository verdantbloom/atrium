package atrium.app

import atrium.app.pages.ThirdParty
import kotlin.test.Test
import kotlin.test.assertEquals

class LicencesTest {
    @Test
    fun theBuildsListIsRead() {
        val list =
            ThirdParty.parse(
                """{"kotlin":[{"name":"org.jetbrains.kotlin:kotlin-stdlib","version":"2.4.21","licence":"Apache-2.0","homepage":""}],
                   "npm":[{"name":"katex","version":"0.19.0","licence":"MIT","homepage":"https://katex.org"}],
                   "runtime":[{"name":"pyodide","version":"314.0.7","licence":"MPL-2.0","homepage":"https://github.com/pyodide/pyodide",
                               "use":"Python in the browser","extra":1}]}""",
            )
        assertEquals("katex", list.npm.single().name)
        assertEquals("MPL-2.0", list.runtime.single().licence)
        assertEquals("Python in the browser", list.runtime.single().use)
        assertEquals(null, list.kotlin.single().use)
    }
}
