package atrium.core.server

import kotlin.js.Date
import kotlin.random.Random

/** Client-side ids in the server's format (README §5.1). */
object Ids {
    private const val HEX = "0123456789abcdef"

    /**
     * A new UUIDv7 (time-ordered): for ids the client may choose, such as a sent message's `id` (shown at once,
     * before the server answers) or a chat created with a known id.
     */
    fun uuid7(nowMs: Double = Date.now()): String {
        val ms = nowMs.toLong()
        val sb = StringBuilder(36)
        // 48-bit timestamp
        for (shift in 44 downTo 0 step 4) sb.append(HEX[((ms shr shift) and 0xF).toInt()])
        val rand = Random.Default
        val hex = { n: Int -> HEX[n and 0xF] }
        // version 7 + 12 random bits
        val tail = StringBuilder()
        tail.append('7')
        repeat(3) { tail.append(hex(rand.nextInt(16))) }
        // variant 10xx + 62 random bits
        tail.append(HEX[8 + rand.nextInt(4)])
        repeat(15) { tail.append(hex(rand.nextInt(16))) }
        val all = sb.toString() + tail.toString()
        return "${all.substring(0, 8)}-${all.substring(8, 12)}-${all.substring(12, 16)}-${all.substring(16, 20)}-${all.substring(20, 32)}"
    }

    private val UUID7 = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

    fun isUuid7(s: String): Boolean = UUID7.matches(s)
}
