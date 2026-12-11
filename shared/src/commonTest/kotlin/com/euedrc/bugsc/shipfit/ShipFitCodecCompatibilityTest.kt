package com.euedrc.bugsc.shipfit

import kotlin.io.encoding.Base64
import kotlin.test.*

class ShipFitCodecCompatibilityTest {
    private val oldCode = "BUGFIT:v1:eyJzIjp7Imd1bi0xIjoiY2YzMzciLCLnm74iOiLkv53nlZkifSwic2hpcCI6ImFlZ3NfZ2xhZGl1cyJ9"
    private val oldPayload = ShipFitPayload("aegs_gladius", linkedMapOf("gun-1" to "cf337", "盾" to "保留"))

    private fun code(json: String) = "BUGFIT:v1:" + Base64.UrlSafe.encode(json.encodeToByteArray()).trimEnd('=')
    private fun success(raw: String) = assertIs<DecodeResult.Success>(ShipFitCodec.decode(raw)).payload
    private fun expectError(expected: String, raw: String) {
        assertEquals(expected, assertIs<DecodeResult.Error>(ShipFitCodec.decode(raw)).code)
    }

    @Test fun oldCodesReadWithReorderedFieldsUnicodeAndZeroOneOrTwoPaddingCharacters() {
        assertEquals(oldPayload, success(oldCode))
        val padded = listOf("a" to "eyJzaGlwIjoiYSIsInMiOnt9fQ==", "ab" to "eyJzaGlwIjoiYWIiLCJzIjp7fX0=",
            "abc" to "eyJzaGlwIjoiYWJjIiwicyI6e319")
        for ((ship, base64) in padded) {
            for (variant in listOf(base64, base64.trimEnd('='))) {
                assertEquals(ShipFitPayload(ship, emptyMap()), success("BUGFIT:v1:$variant"))
            }
        }
    }

    @Test fun oldEnvelopeExtractionHonorsFirstQueryParamNaturalTextAndUrlDecoding() {
        assertEquals(oldPayload, success("分享： " + oldCode.replace("BUGFIT:v1:", "bUgFiT ： V1 ： ") + "\n已复制"))
        for (param in listOf("?code=", "&CoDe=", "?FIT=", "&fit=")) {
            val encoded = oldCode.replace(":", "%EF%BC%9A")
            assertEquals(oldPayload, success("https://example.test/x${param}${encoded}&next=1#hash"))
        }
        // A malformed percent sequence preserves the entire original parameter.
        expectError("INVALID_PREFIX", "x?code=BUGFIT%3Av1%3A%ZZ&fit=$oldCode")
        // URLDecoder turns '+' into a space even in a parameter containing a BUGFIT prefix.
        expectError("INVALID_BASE64", "x?code=BUGFIT%3Av1%3A+QQ")
    }

    @Test fun errorCategoriesRetainLegacyOrderAndBlankFieldsAreRejected() {
        expectError("INVALID_PREFIX", "OTHER:v7:%%%")
        expectError("UNSUPPORTED_VERSION", "BUGFIT:v7:%%%")
        expectError("INVALID_BASE64", "BUGFIT:v1:%%%")
        expectError("INVALID_JSON", code("{"))
        expectError("INVALID_JSON", code("[]"))
        for (json in listOf("{}", """{"ship":"","s":{}}""", """{"ship":"abc","s":[]}""",
                """{"ship":"abc","s":{" ":"x"}}""", """{"ship":"abc","s":{"x":" "}}""")) {
            expectError("INVALID_SHAPE", code(json))
        }
    }

    @Test fun historicalOptStringValuesAndTextDelimitersSurviveRoundTrip() {
        val history = success(code("""{"ship":17,"s":{" A=B ":"  一\n二  ","literal":"one\\ntwo","null":null,"flag":false,"n":27,"a":[true,2],"o":{"key":"值"}}}"""))
        val expected = ShipFitPayload("17", mapOf(" A=B " to "  一\n二  ", "literal" to "one\\ntwo", "null" to "null", "flag" to "false", "n" to "27",
            "a" to "[true,2]", "o" to """{"key":"值"}"""))
        assertEquals(expected, history)
        assertEquals(expected, success(ShipFitCodec.encode(history)))
    }

    @Test fun androidNumericScalarsAndNestedJsonMatchAospOptString() {
        // JSONTokener.readLiteral tries Long then Double; JSONStringer uses JSONObject.numberToString for children.
        val json = """{"ship":1e2,"s":{"i":-0,"d":-0.0,"p":1e2,"nested":{"a/b":[1e2,-0,-0.0,12.50,"a/b"]},"text":"1e2 / -0"}}"""
        assertEquals(ShipFitPayload("100.0", mapOf("i" to "0", "d" to "-0.0", "p" to "100.0",
            "nested" to """{"a\/b":[100,0,-0,12.5,"a\/b"]}""", "text" to "1e2 / -0")), success(code(json)))
    }

    @Test fun overflowingNumbersInObjectMembersFailDuringParsingEvenInIgnoredSubtrees() {
        for (json in listOf("""{"ship":1e400,"s":{}}""", """{"ship":"a","s":{"gun":-1e400}}""",
                """{"ship":"a","s":{},"ignored":1e400}""", """{"ship":"a","s":{},"ignored":[{"n":-1e400}]}""",
                """{"ship":"a","s":{},"ignored":1e400,"ignored":"overwritten"}""")) {
            expectError("INVALID_JSON", code(json))
        }
    }

    @Test fun arrayOverflowFailsOnlyWhenAndroidOptStringMustSerializeTheArray() {
        for (json in listOf("""{"ship":[1e400],"s":{}}""", """{"ship":"a","s":{"gun":[-1e400]}}""",
                """{"ship":"a","s":{"gun":{"inner":[[1e400]]}}}""")) {
            expectError("INVALID_SHAPE", code(json))
        }
        val raw = code("""{"ship":"Infinity","s":{"gun":"-Infinity","other":"1e400"},"unused":[1e400]}""")
        assertEquals(ShipFitPayload("Infinity", mapOf("gun" to "-Infinity", "other" to "1e400")), success(raw))
    }

    @Test fun rejectsExcessiveTextDecodedBytesSlotCountIdLengthAndNesting() {
        expectError("LIMIT_EXCEEDED", " ".repeat(256 * 1024) + oldCode)
        fun sizedJson(length: Int) = """{"ship":"a","s":{},"extra":"""" + "x".repeat(length) + "\"}"
        expectError("LIMIT_EXCEEDED", code(sizedJson(64 * 1024)))
        val count = (1..257).joinToString(",") { """"k$it":"v"""" }
        expectError("LIMIT_EXCEEDED", code("""{"ship":"x","s":{$count}}"""))
        val tooLong = "x".repeat(257)
        for (json in listOf("""{"ship":"$tooLong","s":{}}""", """{"ship":"x","s":{"$tooLong":"v"}}""",
                """{"ship":"x","s":{"k":"$tooLong"}}""")) expectError("LIMIT_EXCEEDED", code(json))
        val nested = "[".repeat(32) + "0" + "]".repeat(32)
        expectError("LIMIT_EXCEEDED", code("""{"ship":"x","s":{},"extra":$nested}"""))
        val escaped = ShipFitPayload("x", mapOf("k" to ("{\"[".repeat(60))))
        assertEquals(escaped, success(ShipFitCodec.encode(escaped)))
    }

    @Test fun acceptsInclusiveSlotIdDepthJsonAndRawLimits() {
        val payload = ShipFitPayload("a".repeat(256), (1..256).associate { "k$it" to "v" })
        assertEquals(payload, success(ShipFitCodec.encode(payload)))
        val depth16 = "[".repeat(15) + "0" + "]".repeat(15)
        val header = """{"ship":"a","s":{},"ignored":$depth16,"pad":" """
        val tail = "\"}"
        val json = header + "x".repeat(65536 - header.length - tail.length) + tail
        val wrapped = code(json).padStart(256 * 1024)
        assertEquals(ShipFitPayload("a", emptyMap()), success(wrapped))
    }
}
