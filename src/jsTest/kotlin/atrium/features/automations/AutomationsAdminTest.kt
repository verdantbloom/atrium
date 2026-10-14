package atrium.features.automations

import atrium.core.server.AutomationsSettings
import atrium.core.server.AutomationsSettingsUpdate
import atrium.core.server.ServerJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Recorded `GET /admin/settings/automations` of a fresh server, with one field pinned by the environment. */
private const val SETTINGS_JSON =
    """{"maxPerUser":20,"minIntervalMinutes":15,"pauseAfterFailures":3,"runTimeoutMinutes":15,"runRetentionDays":90,"onceGraceHours":24,"maxConcurrentRuns":4,"version":0,"updatedAt":null,"updatedBy":null,"lockedFields":["maxConcurrentRuns"]}"""

class AutomationsAdminTest {
    private val stored = ServerJson.decodeFromString(AutomationsSettings.serializer(), SETTINGS_JSON)

    @Test
    fun onlyChangedUnlockedValuesAreSent() {
        val values = AutomationsAdmin.values(stored)
        assertEquals("20", values["maxPerUser"])
        assertNull(AutomationsAdmin.patch(stored, values))
        val edited = values + ("maxPerUser" to " 2 ") + ("maxConcurrentRuns" to "9")
        assertEquals(AutomationsSettingsUpdate(maxPerUser = 2), AutomationsAdmin.patch(stored, edited))
    }

    @Test
    fun rangesAreChecked() {
        val values = AutomationsAdmin.values(stored) + ("onceGraceHours" to "0") + ("minIntervalMinutes" to "0") + ("runRetentionDays" to "x")
        assertEquals(setOf("minIntervalMinutes", "runRetentionDays"), AutomationsAdmin.validate(values).keys)
        assertEquals("A whole number from 1 to 10080.", AutomationsAdmin.validate(values)["minIntervalMinutes"])
    }
}
