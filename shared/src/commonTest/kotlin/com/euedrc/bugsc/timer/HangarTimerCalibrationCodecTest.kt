package com.euedrc.bugsc.timer

import kotlin.io.encoding.Base64
import kotlin.test.*

class HangarTimerCalibrationCodecTest {
    private fun code(fields: String) = "CAL|" + Base64.encode(fields.encodeToByteArray())
    private val rule = """"rule":{"redToGreen":24,"greenToGray":12,"grayHold":5}"""
    private val green = """"lights":["green","green","green","green","green"]"""
    @Test fun legacyV1AndMissingVersionRemainReadableWithoutExpiry() {
        for (version in listOf("", "\"version\":1,")) {
            val decoded = HangarTimerCalibrationCodec.decode(code("{$version$rule,$green,\"confirmedAt\":1}"), 2000000000)
            assertEquals(1L, decoded.anchorAtSeconds)
        }
    }
    @Test fun malformedVersionsRulesColorsAndTimingAreRejected() {
        val invalid = listOf(
            "{\"version\":3,$rule,$green,\"confirmedAt\":100}",
            "{$rule,$green,\"confirmedAt\":0}",
            "{$rule,$green,\"confirmedAt\":9223372036854775808}",
            "{\"rule\":{\"redToGreen\":25},$green,\"confirmedAt\":100}",
            "{$rule,\"lights\":[\"red\",\"gray\",\"red\",\"red\",\"red\"],\"confirmedAt\":100}",
            "{\"version\":2,$rule,$green,\"confirmedAt\":100}",
            "{\"version\":2,$rule,$green,\"confirmedAt\":100,\"sharedAt\":1000,\"phaseElapsedSeconds\":-1}",
            "{\"version\":2,$rule,$green,\"confirmedAt\":100,\"sharedAt\":1000,\"phaseElapsedSeconds\":3900}",
            "{\"version\":2,$rule,$green,\"confirmedAt\":100,\"sharedAt\":10,\"phaseElapsedSeconds\":10}",
        )
        invalid.forEach { json -> assertFailsWith<IllegalArgumentException>(json) { HangarTimerCalibrationCodec.decode(code(json), 100000) } }
        assertFailsWith<IllegalArgumentException> { HangarTimerCalibrationCodec.decode("BUG|abc", 100000) }
        assertFailsWith<IllegalArgumentException> { HangarTimerCalibrationCodec.decode("CAL|"+"A".repeat(16384), 100000) }
    }
    @Test fun futureToleranceIsBoundedAndHasClockHint() {
        assertEquals(100300L, HangarTimerCalibrationCodec.decode(code("{$rule,$green,\"confirmedAt\":100300}"), 100000).anchorAtSeconds)
        val failure = assertFailsWith<IllegalArgumentException> {
            HangarTimerCalibrationCodec.decode(code("{$rule,$green,\"confirmedAt\":100301}"), 100000)
        }
        assertTrue(failure.message.orEmpty().contains("系统时间"))
    }
}
