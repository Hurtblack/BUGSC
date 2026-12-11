package com.euedrc.bugsc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RsiBillingTotalTest {
    @Test fun readsFinalBillingSummaryInMinorUnits() {
        val html = """
            <p class="spent-line"><span>$40.00 USD</span></p>
            <div class="other spent-line"><strong>$1,235.<i>40</i>&nbsp;USD</strong> Total Spent</div>
            <p>$8.00 store credit</p>
        """.trimIndent()
        assertEquals(123540L, RsiBillingTotal.cents(html))
        assertEquals(0L, RsiBillingTotal.cents("""<p class="spent-line"><b>$0 USD</b></p>"""))
    }

    @Test fun malformedMissingAndForeignFiguresRemainUnknown() {
        for (text in listOf("€39.50 EUR", "$20 CAD", "$1,23", "Unavailable")) {
            assertNull(RsiBillingTotal.cents("""<p class="spent-line"><span>$text</span></p>"""))
        }
        assertNull(RsiBillingTotal.cents("""<p class="order-total"><b>$14.00</b></p>"""))
        assertNull(RsiBillingTotal.cents("""<p class="spent-line"><b>$19.00</b></p><p class="spent-line"></p>"""))
    }
}
