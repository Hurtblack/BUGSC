package com.euedrc.bugsc.auth

import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RsiHangarDetailTest {
    @Test fun sourceImagesDatesAndEverySubItemSurviveParsing() {
        val row = """
          <div class="row"><input class="js-pledge-id" value="opaque-42">
            <input class="js-pledge-name" value="Starter Contains extras">
            <input class="js-pledge-value" value="${'$'}123.45">
            <div class="image" style="background-image: url('/media/ship.webp?sig=a&amp;b=2')"></div>
            <div class="date-col">Created: November 27, 2026</div>
            <div class="with-images">
              <div class="item"><div class="image" data-src="//media.robertsspaceindustries.com/ship.png"></div>
                <div class="title">Avenger <b>Titan</b></div><span class="kind">Ship</span><span class="liner">Flight Ready</span></div>
              <div class="item"><div class="title">120 Month Insurance</div></div>
            </div>
            <input class="js-upgrade-data" value="{&quot;fixture&quot;:true}">
            <span class="availability">Available</span>
          </div><a href="?page=1">1</a>
        """.trimIndent()
        val item = RsiHangarParser.decodeResponse(200, row, 1).items.single()
        assertEquals("Starter", item.name)
        assertEquals(12345, item.priceCents)
        assertTrue(item.priceAvailable)
        assertEquals("https://robertsspaceindustries.com/media/ship.webp?sig=a&b=2", item.imageUrl)
        assertEquals("November 27, 2026", item.date)
        assertEquals(listOf("Avenger Titan", "120 Month Insurance"), item.subItems.map { it.title })
        assertEquals("Ship", item.subItems[0].kind)
        assertEquals("Flight Ready", item.subItems[0].subtitle)
        assertEquals("https://media.robertsspaceindustries.com/ship.png", item.subItems[0].imageUrl)
        assertEquals("", item.subItems[1].imageUrl)
        assertEquals("{\"fixture\":true}", item.upgradeData)
        assertTrue(item.canUpgrade)
    }

    @Test fun exactCentsDoNotUseFloatingPointAndUnknownIsDistinctFromZero() {
        fun item(value: String) = RsiHangarParser.parse("""<div class="row"><input class="js-pledge-id" value="id"><input class="js-pledge-value" value="$value"></div>""", 1).single()
        assertEquals(29, item("${'$'}0.29").priceCents)
        assertEquals(123456, item("USD 1,234.56").priceCents)
        assertEquals("USD 123.45", rsiHangarMoney(item("${'$'}123.45")))
        assertEquals("USD 0.00", rsiHangarMoney(item("${'$'}0.00")))
        assertFalse(item("").priceAvailable)
        assertFalse(item("1,000 UEC").priceAvailable)
        assertEquals("--", rsiHangarMoney(item("1,000 UEC")))
        assertEquals("USD 21474836.47", rsiHangarMoney(item("21474836.47")))
        assertFalse(item("21474836.48").priceAvailable)
    }

    @Test fun inactiveOrForeignMediaDoesNotBecomeAnOfficialImage() {
        val row = """<div class="row"><input class="js-pledge-id" value="id">
          <script><div class="image" src="/media/fake.png"></div><div class="title">Fake</div></script>
          <div class="image" src="https://robertsspaceindustries.com.evil.test/media/a.png"></div>
          <div class="with-images"><div class="item"><div class="title">Real &amp; retained</div></div></div>
        </div>"""
        val item = RsiHangarParser.parse(row, 1).single()
        assertEquals("", item.imageUrl)
        assertEquals(listOf("Real & retained"), item.subItems.map { it.title })
    }

    @Test fun oldCacheRecordsRemainReadableAndNewSourceFieldsRoundTrip() {
        val legacy = """{"id":"old","name":"Legacy","priceCents":12345,"status":"Available","insurance":"LTI","page":1,"canGift":true,"canReclaim":false,"canUpgrade":false}"""
        val item = Json.decodeFromString<RsiHangarItem>(legacy)
        assertTrue(item.priceAvailable)
        assertEquals("USD 123.45", rsiHangarMoney(item))
        assertEquals("", item.imageUrl)
        assertEquals(emptyList(), item.subItems)
        val complete = item.copy(imageUrl = "https://robertsspaceindustries.com/media/a.webp?signature=x",
            date = "November 27, 2026", subItems = listOf(RsiHangarSubItem("Child", "Ship", "Subtitle", "/media/child.png")),
            upgradeData = "{\"fixture\":true}")
        assertEquals(complete, Json.decodeFromString<RsiHangarItem>(Json.encodeToString(complete)))
    }
}
