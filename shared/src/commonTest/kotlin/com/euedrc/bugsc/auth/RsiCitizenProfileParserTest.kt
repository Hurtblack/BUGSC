package com.euedrc.bugsc.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RsiCitizenProfileParserTest {
    @Test fun accountFieldsAndCitizenFieldsMergeWithoutInventingMissingValues() {
        val account = RsiCitizenProfileParser.parseAccount("""{"data":{"account":{"displayname":"Pilot","nickname":"fixture","avatar":"/media/avatar.webp?sig=1","referral_code":"STAR-FIXTURE"}}}""")
        val citizen = RsiCitizenProfileParser.parseCitizen("""<div class="left-col"><img src="/media/backup.png"></div>
          <p><span class="label">Enlisted</span><strong class="value">November 27, 2026</strong></p>
          <p><span class="label">Location</span><strong class="value">Earth &amp; Moon</strong></p>
          <p><span class="label">Fluency</span><strong class="value">English <br> 中文</strong></p>""")
        val merged = RsiCitizenProfileParser.merge(account, citizen)
        assertEquals("Pilot", merged.displayName)
        assertEquals("fixture", merged.handle)
        assertEquals("https://robertsspaceindustries.com/media/avatar.webp?sig=1", merged.avatarUrl)
        assertEquals("STAR-FIXTURE", merged.referralCode)
        assertEquals("November 27, 2026", merged.enlistedAt)
        assertEquals("Earth & Moon", merged.location)
        assertEquals("English 中文", merged.fluency)
    }

    @Test fun invalidAccountDataFailsAndMissingOptionalFieldsStayEmpty() {
        assertFailsWith<IllegalArgumentException> { RsiCitizenProfileParser.parseAccount("""{"errors":[{"message":"secret-body"}]}""") }
        assertFailsWith<IllegalArgumentException> { RsiCitizenProfileParser.parseAccount("""{"data":{"account":{"nickname":42}}}""") }
        assertEquals(RsiCitizenProfile(), RsiCitizenProfileParser.parseAccount("""{"data":{"account":{}}}"""))
    }

    @Test fun optionalCitizenPageIgnoresInactiveFieldsAndInvalidAvatarTargets() {
        val citizen = RsiCitizenProfileParser.parseCitizen("""<script><span class="label">Location</span><strong class="value">Fake</strong></script>
          <div class="left-col"><img src="https://user:pass@robertsspaceindustries.com/avatar.png"></div>
          <span class="label">Location</span><strong class="value">Real</strong>""")
        assertEquals("Real", citizen.location)
        assertEquals("", citizen.avatarUrl)
        assertEquals("", citizen.enlistedAt)
    }

    @Test fun mediaNormalizationPreservesSignedPathsAndRejectsForeignAuthorities() {
        val signed = "https://media.robertsspaceindustries.com/i/resize(100,100)/source.webp?signature=keep%2Bthis&x=1"
        assertEquals(signed, normalizeRsiMediaUrl(signed))
        for (url in listOf("http://robertsspaceindustries.com/a.png", "https://robertsspaceindustries.com:444/a.png",
            "https://robertsspaceindustries.com.evil.test/a.png", "https://user@robertsspaceindustries.com/a.png",
            "https://robertsspaceindustries.com\\@evil.test/a.png", "https://robertsspaceindustries.com/a\n.png")) {
            assertEquals("", normalizeRsiMediaUrl(url), url)
        }
    }

    @Test fun explicitCitizenDenialCannotBeReportedAsAnEmptySuccessfulProfile() {
        for (body in listOf("<html><head><title>Access denied - RSI</title></head></html>",
            "<html><script data-sub-category='denied'></script></html>")) {
            assertFailsWith<IllegalArgumentException> { RsiCitizenProfileParser.parseCitizen(body) }
        }
    }
}
