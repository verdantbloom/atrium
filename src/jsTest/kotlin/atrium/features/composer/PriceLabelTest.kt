package atrium.features.composer

import atrium.core.server.ModelPrice
import kotlin.test.Test
import kotlin.test.assertEquals

class PriceLabelTest {
    @Test
    fun fullRowFromTheFeed() {
        val p = ModelPrice(fromUsdPerMinute = 0.0037, atMostUsdPerMinute = 0.0117, card = "1 x 24 GB GPU", coldStartSeconds = 62)
        assertEquals("from 0.4¢/min, at most 1.2¢/min · 1 x 24 GB GPU · cold start ~62 s", PriceLabel.text(p))
    }

    @Test
    fun missingCardAndColdStartAreLeftOut() {
        assertEquals("from 0.8¢/min, at most 1.4¢/min", PriceLabel.text(ModelPrice(fromUsdPerMinute = 0.0077, atMostUsdPerMinute = 0.014)))
    }

    @Test
    fun dollarsAtTenCentsAndAbove() {
        assertEquals("$0.10/min", PriceLabel.perMinute(0.1))
        assertEquals("$1.25/min", PriceLabel.perMinute(1.2499))
        assertEquals("0.0¢/min", PriceLabel.perMinute(0.0))
    }
}
