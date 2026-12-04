package org.tasks.caldav.settings

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class CanonicalJsonTest {

    @Test
    fun keysSortedCodePointOrderVersionFirstInEnvelope() {
        val model = buildJsonObject {
            put("zebra", 1)
            put("version", 1)
            put("Apple", 2) // 'A'(65) < 'a'(97) code-point order
            put("apple", 3)
        }
        assertEquals(
            """{"version":1,"Apple":2,"apple":3,"zebra":1}""",
            CanonicalJson.encode(model),
        )
    }

    @Test
    fun nestedObjectsSortedArraysOrderPreserved() {
        val model = buildJsonObject {
            put("version", 1)
            put("b", buildJsonArray { add(Json.parseToJsonElement("""{"y":2,"x":1}""")) })
        }
        assertEquals("""{"version":1,"b":[{"x":1,"y":2}]}""", CanonicalJson.encode(model))
    }

    @Test
    fun escapesMinimalSetOnly() {
        val model = buildJsonObject {
            put("version", 1)
            put("s", "quote:\" back:\\ slash:/ del:\u007F ctrl\u0001 caf\u00e9 \u2615")
        }
        val expected =
            "{\"version\":1,\"s\":\"quote:\\\" back:\\\\ slash:/ del:\u007F" +
                " ctrl\\u0001 caf\u00e9 \u2615\"}"
        assertEquals(expected, CanonicalJson.encode(model))
    }

    @Test
    fun nullsAndFloatsRejected() {
        expectIllegal {
            CanonicalJson.encode(
                buildJsonObject {
                    put("version", 1)
                    put("n", kotlinx.serialization.json.JsonNull)
                },
            )
        }
        expectIllegal {
            CanonicalJson.encode(
                Json.parseToJsonElement("""{"version":1,"f":1.5}""") as JsonObject,
            )
        }
    }

    @Test
    fun canonicalIntegersAccepted() {
        assertEquals(
            """{"version":1,"n":-42}""",
            CanonicalJson.encode(buildJsonObject { put("version", 1); put("n", -42) }),
        )
    }

    @Test
    fun codePointOrderBeatsUtf16CodeUnitOrderForSupplementaryKeys() {
        // '\uD83D\uDE00' (U+1F600, emoji) sorts AFTER '\uFFFF' by code point but BEFORE it in
        // UTF-16 code-unit order. Correct canonical order: \uFFFF first — this test fails on a
        // naive sortedBy/UTF-16 implementation, which is the point.
        val model = buildJsonObject {
            put("version", 1)
            put("\uD83D\uDE00", 1)
            put("\uFFFF", 2)
        }
        val encoded = CanonicalJson.encode(model)
        val expected = "{\"version\":1,\"\uFFFF\":2,\"\uD83D\uDE00\":1}"
        assertEquals(expected, encoded)
    }

    @Test
    fun deterministicAcrossRepeatedEncodes() {
        val model = buildJsonObject {
            put("version", 1)
            put("entries", buildJsonArray {
                add(buildJsonObject { put("b", 2); put("a", 1) })
            })
        }
        assertEquals(CanonicalJson.encode(model), CanonicalJson.encode(model))
    }

    @Test
    fun reEncodingCanonicalBlobIsFixedPoint() {
        val json = Json.parseToJsonElement(
            """{"version":1,"a":{"z":[1,2,{"k":"v"}],"b":true},"m":"x"}""",
        ).jsonObject
        assertEquals(CanonicalJson.encode(json), CanonicalJson.encode(json))
    }

    private inline fun expectIllegal(block: () -> Unit) {
        try {
            block()
            fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            // ok
        }
    }
}
