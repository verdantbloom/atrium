package atrium.features.composer

import atrium.core.server.ModelPrice
import kotlin.math.roundToInt

/** The model picker's price line for a model the verdantbloom catalogue feed prices (server `Model.price`). */
object PriceLabel {
    /** "from 0.4¢/min, at most 1.2¢/min · 1 x 24 GB GPU · cold start ~62 s". */
    fun text(p: ModelPrice): String =
        buildList {
            add("from ${perMinute(p.fromUsdPerMinute)}, at most ${perMinute(p.atMostUsdPerMinute)}")
            p.card?.takeIf { it.isNotBlank() }?.let { add(it) }
            p.coldStartSeconds?.takeIf { it > 0 }?.let { add("cold start ~$it s") }
        }.joinToString(" · ")

    /** Cents with one decimal below 10¢ a minute, else dollars with two decimals. */
    fun perMinute(usd: Double): String {
        if (usd >= 0.10) {
            val cents = (usd * 100).roundToInt()
            return "$" + (cents / 100) + "." + (cents % 100).toString().padStart(2, '0') + "/min"
        }
        val tenths = (usd * 1000).roundToInt()
        return "" + (tenths / 10) + "." + (tenths % 10) + "¢/min"
    }
}
