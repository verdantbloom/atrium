package atrium.features.settingsaccount

import atrium.core.server.GatewayKeyList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GatewayKeysTest {
    @Test
    fun labels() {
        assertTrue(GatewayKeys.validLabel("laptop"))
        assertFalse(GatewayKeys.validLabel("  "))
        assertFalse(GatewayKeys.validLabel("x".repeat(41)))
        assertFalse(GatewayKeys.validLabel("a\nb"))
    }

    @Test
    fun states() {
        assertEquals("loading", GatewayKeys.state(null))
        assertEquals("off", GatewayKeys.state(GatewayKeyList(enabled = false, linked = false, items = emptyList())))
        assertEquals("unlinked", GatewayKeys.state(GatewayKeyList(enabled = true, linked = false, items = emptyList())))
        assertNull(GatewayKeys.state(GatewayKeyList(enabled = true, linked = true, items = emptyList())))
    }
}
