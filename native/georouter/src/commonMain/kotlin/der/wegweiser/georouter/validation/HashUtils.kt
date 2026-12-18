package der.wegweiser.georouter.validation

import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * Kanonische JSON-Darstellung: sortierte Objekt-Keys, keine Whitespaces, stabile Primitive.
 * Muss auf allen Plattformen byte-identisch zum TS-Pendant `canonicalJson` sein, weil der Hash
 * darueber gebildet wird. Zahlen werden wie `JSON.stringify` formatiert (kein ".0", kein
 * fuehrendes "+", Exponentialschreibweise nur ausserhalb [1e-6, 1e21)).
 */
fun canonicalJson(element: JsonElement): String = when (element) {
    is JsonNull -> "null"
    is JsonPrimitive -> canonicalPrimitive(element)
    is JsonArray -> element.joinToString(prefix = "[", postfix = "]", separator = ",") { canonicalJson(it) }
    is JsonObject -> element.entries
        .sortedBy { it.key }
        .joinToString(prefix = "{", postfix = "}", separator = ",") { (k, v) ->
            "${stringLiteral(k)}:${canonicalJson(v)}"
        }
}

private val INTEGER_LITERAL = Regex("^-?(0|[1-9][0-9]*)$")

private fun canonicalPrimitive(p: JsonPrimitive): String = when {
    p is JsonNull -> "null"
    p.isString -> stringLiteral(p.content)
    p.booleanOrNull != null -> p.content
    else -> {
        val raw = p.content
        val d = p.doubleOrNull ?: throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "non-numeric primitive '$raw'")
        if (d.isNaN() || d.isInfinite()) throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "non-finite number")
        // Ganzzahlige Literale bleiben exakt (Timestamps <= MAX_SAFE_INTEGER); alles andere
        // wird wie JSON.stringify formatiert.
        if (INTEGER_LITERAL.matches(raw)) raw.toLongOrNull()?.toString() ?: jsNumberToString(d)
        else jsNumberToString(d)
    }
}

/**
 * Formatiert eine Double wie JavaScript `JSON.stringify(Number)`:
 * kuerzeste Darstellung, dezimal fuer 1e-6 <= |x| < 1e21, sonst `d.ddde+X` / `d.ddde-X`.
 */
internal fun jsNumberToString(value: Double): String {
    if (value.isNaN() || value.isInfinite()) {
        throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "non-finite number")
    }
    if (value == 0.0) return "0"
    val negative = value < 0.0
    val raw = kotlin.math.abs(value).toString()

    val eIndex = raw.indexOfFirst { it == 'E' || it == 'e' }
    val mantissa: String
    val exponent: Int
    if (eIndex >= 0) {
        mantissa = raw.substring(0, eIndex)
        exponent = raw.substring(eIndex + 1).toIntOrNull()
            ?: throw RoutingError(RoutingErrorCode.INVALID_GEOMETRY, "unparsable number '$raw'")
    } else {
        mantissa = raw
        exponent = 0
    }

    val dot = mantissa.indexOf('.')
    var digits: String
    var exp10: Int
    if (dot >= 0) {
        digits = mantissa.removeRange(dot, dot + 1)
        exp10 = exponent - (mantissa.length - dot - 1)
    } else {
        digits = mantissa
        exp10 = exponent
    }
    while (digits.length > 1 && digits[0] == '0') digits = digits.substring(1)
    // Wert = digits * 10^exp10. Nachlaufende Nullen entfernen (z. B. Double 1.0 -> "10").
    while (digits.length > 1 && digits[digits.length - 1] == '0') {
        digits = digits.substring(0, digits.length - 1)
        exp10 += 1
    }

    val k = exp10 + digits.length - 1 // Zehnerpotenz der fuehrenden Ziffer
    val body = when {
        k >= 21 || k <= -7 -> {
            val m = if (digits.length == 1) digits else digits[0] + "." + digits.substring(1)
            val sign = if (k >= 0) "+" else "-"
            "$m" + "e" + sign + kotlin.math.abs(k).toString()
        }
        k >= 0 -> {
            if (digits.length <= k + 1) digits + "0".repeat(k + 1 - digits.length)
            else digits.substring(0, k + 1) + "." + digits.substring(k + 1)
        }
        else -> "0." + "0".repeat(-k - 1) + digits
    }
    return if (negative) "-$body" else body
}

/** JSON-Stringliteral mit denselben Escapes wie `JSON.stringify`. */
fun stringLiteral(s: String): String {
    val sb = StringBuilder(s.length + 2)
    sb.append('"')
    for (c in s) {
        when (c) {
            '\\' -> sb.append("\\\\")
            '"' -> sb.append("\\\"")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '\b' -> sb.append("\\b")
            '\u000C' -> sb.append("\\f")
            else -> if (c < ' ') {
                sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
            } else sb.append(c)
        }
    }
    sb.append('"')
    return sb.toString()
}

/** Prüft Hex-Form eines SHA-256-Hashes (64 lowercase Hex-Zeichen). */
fun isSha256Hex(value: String): Boolean = value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }
