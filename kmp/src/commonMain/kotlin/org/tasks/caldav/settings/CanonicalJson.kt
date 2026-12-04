package org.tasks.caldav.settings

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Canonical JSON encoder for settings-lane blobs (G3 tripwire basis).
 *
 * Binding rules: canonical-json-rules.md (research/tasks-org/). Golden vectors:
 * canonical-json/fixtures — this encoder must reproduce fixture bytes on every platform,
 * byte for byte. Divergence in output between platforms silently kills the DD4 hash gate.
 *
 * Rules implemented:
 *  - UTF-8, compact, zero insignificant whitespace
 *  - object keys sorted ascending by Unicode code point (NOT UTF-16 code-unit order —
 *    platform-independent: Kotlin's default String.compareTo is code-unit and would diverge
 *    from Python/reference for keys mixing supplementary-plane chars; codePointOrder fixes it)
 *  - envelope exception: "version" emitted first when [versionFirst]
 *  - integers verbatim; NO floats/decimals; NO nulls (absent = key omitted)
 *  - strings: escape only backslash, double-quote, and control chars < U+0020 as lowercase
 *    \u00xx; '/' unescaped; everything else raw UTF-8
 *  - arrays: order preserved verbatim (payload semantics)
 */
object CanonicalJson {

    fun encode(root: JsonObject, versionFirst: Boolean = true): String =
        buildString(256) { encodeObject(root, this, versionFirst) }

    private fun encodeObject(obj: JsonObject, out: StringBuilder, versionFirst: Boolean) {
        val keys = if (versionFirst && obj.containsKey(VERSION_KEY)) {
            listOf(VERSION_KEY) + (obj.keys - VERSION_KEY).sortedWith(CODE_POINT_ORDER)
        } else {
            obj.keys.sortedWith(CODE_POINT_ORDER)
        }
        out.append('{')
        keys.forEachIndexed { index, key ->
            if (index > 0) out.append(',')
            encodeString(key, out)
            out.append(':')
            encodeValue(obj.getValue(key), out)
        }
        out.append('}')
    }

    private fun encodeValue(value: JsonElement, out: StringBuilder) {
        when (value) {
            is JsonNull -> throw IllegalArgumentException(
                "canonical-json rule 3: nulls not allowed, omit the key instead",
            )
            is JsonObject -> encodeObject(value, out, versionFirst = false)
            is JsonArray -> {
                out.append('[')
                value.forEachIndexed { index, element ->
                    if (index > 0) out.append(',')
                    encodeValue(element, out)
                }
                out.append(']')
            }
            is JsonPrimitive -> encodePrimitive(value, out)
        }
    }

    private fun encodePrimitive(value: JsonPrimitive, out: StringBuilder) {
        if (value.isString) {
            encodeString(value.content, out)
            return
        }
        val content = value.contentOrNull
            ?: throw IllegalArgumentException("canonical-json: primitive without content")
        // non-string primitive with literal true/false content is a JSON boolean
        // (strings short-circuit above; no number spells out as "true"/"false")
        if (content == "true" || content == "false") {
            out.append(content)
            return
        }
        if (content.any { it == '.' || it == 'e' || it == 'E' }) {
            throw IllegalArgumentException(
                "canonical-json rule 3: floating point forbidden in lane payloads: $content",
            )
        }
        if (!isCanonicalInteger(content)) {
            throw IllegalArgumentException(
                "canonical-json rule 3: non-canonical number '$content' " +
                    "(no leading +, no leading zeros unless single 0, no locale marks)",
            )
        }
        out.append(content)
    }

    private fun isCanonicalInteger(content: String): Boolean {
        if (content.isEmpty()) return false
        val digits = if (content.startsWith('-')) content.substring(1) else content
        if (digits.isEmpty() || digits.any { it < '0' || it > '9' }) return false
        if (digits.length > 1 && digits[0] == '0') return false
        return true
    }

    private fun encodeString(s: String, out: StringBuilder) {
        out.append('"')
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            when {
                ch == '"' -> out.append("\\\"")
                ch == '\\' -> out.append("\\\\")
                ch.code < 0x20 -> {
                    out.append("\\u")
                    out.append(HEX[(ch.code shr 12) and 0xF])
                    out.append(HEX[(ch.code shr 8) and 0xF])
                    out.append(HEX[(ch.code shr 4) and 0xF])
                    out.append(HEX[ch.code and 0xF])
                }
                else -> out.append(ch)
            }
            i++
        }
        out.append('"')
    }

    /** Code-point lexicographic order: total, locale-free, identical across platforms. */
    val CODE_POINT_ORDER: Comparator<String> = Comparator { a, b ->
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = codePointAt(a, i)
            val cb = codePointAt(b, j)
            if (ca != cb) return@Comparator ca - cb
            i += charCount(ca)
            j += charCount(cb)
        }
        (a.length - i) - (b.length - j)
    }

    private fun codePointAt(s: String, index: Int): Int {
        val high = s[index]
        if (high.isHighSurrogate() && index + 1 < s.length) {
            val low = s[index + 1]
            if (low.isLowSurrogate()) {
                return ((high.code - 0xD800) shl 10) + (low.code - 0xDC00) + 0x10000
            }
        }
        return high.code
    }

    private fun charCount(codePoint: Int): Int = if (codePoint >= 0x10000) 2 else 1

    private const val VERSION_KEY = "version"
    private val HEX = "0123456789abcdef".toCharArray()
}
