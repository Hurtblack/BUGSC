package com.euedrc.bugsc.wb

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.euedrc.bugsc.databinding.ItemWbOfferBinding
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WbOfferPriceTest {
    @Test fun cardRebindingKeepsCentsCurrencyAndUnavailableSavings() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val theme = ContextThemeWrapper(context, context.applicationInfo.theme)
            val row = ItemWbOfferBinding.inflate(LayoutInflater.from(theme))
            val offer = WbItem("Ship", warbondPrice = 160.11, standardPrice = 175.42, currency = "EUR")
            row.bindPrices(offer)
            assertEquals("EUR 160.11", row.warbond.text)
            assertEquals("原价 EUR 175.42", row.standard.text)
            assertEquals("节省", row.differenceLabel.text)
            assertEquals("EUR 15.31", row.difference.text)

            row.bindPrices(offer.copy(warbondPrice = 175.42))
            assertEquals("EUR 0.00", row.difference.text)
            row.bindPrices(offer.copy(warbondPrice = 180.62))
            assertEquals("高于原价", row.differenceLabel.text)
            assertEquals("EUR 5.20", row.difference.text)

            row.bindPrices(offer.copy(warbondPrice = null))
            assertEquals("暂无", row.warbond.text)
            assertEquals("节省", row.differenceLabel.text)
            assertEquals("暂无", row.difference.text)
            row.bindPrices(offer.copy(standardPrice = null))
            assertEquals("原价 暂无", row.standard.text)
            assertEquals("暂无", row.difference.text)
        }
    }
}
