package leaf.app.agent

/** A very small JSON reader and writer (objects are Map, arrays are List, numbers are Double or Long) so the test driver needs no library. */
object MiniJson {
    fun parse(text: String): Any? { val p = Parser(text); p.ws(); val v = p.value(); p.ws(); require(p.i == text.length) { "Extra text after the JSON value" }; return v }

    private class Parser(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            ws(); require(i < s.length) { "Unexpected end of JSON" }
            return when (val c = s[i]) {
                '{' -> obj(); '[' -> arr(); '"' -> str()
                't' -> lit("true", true); 'f' -> lit("false", false); 'n' -> lit("null", null)
                else -> if (c == '-' || c.isDigit()) num() else error("Unexpected '$c' at $i")
            }
        }
        fun lit(w: String, v: Any?): Any? { require(s.startsWith(w, i)) { "Bad literal at $i" }; i += w.length; return v }
        fun num(): Any { val st = i; if (s[i] == '-') i++; while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++; val t = s.substring(st, i); return t.toLongOrNull() ?: t.toDouble() }
        fun str(): String {
            i++; val sb = StringBuilder()
            while (true) {
                require(i < s.length) { "Unterminated string" }
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> { when (val e = s[i++]) { 'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r'); 'b' -> sb.append('\b'); 'f' -> sb.append('\u000c'); 'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }; else -> sb.append(e) } }
                    else -> sb.append(c)
                }
            }
        }
        fun arr(): List<Any?> { i++; val out = ArrayList<Any?>(); ws(); if (s[i] == ']') { i++; return out }; while (true) { out += value(); ws(); if (s[i] == ',') { i++; continue }; require(s[i] == ']') { "Expected , or ] at $i" }; i++; return out } }
        fun obj(): Map<String, Any?> { i++; val out = LinkedHashMap<String, Any?>(); ws(); if (s[i] == '}') { i++; return out }; while (true) { ws(); val k = str(); ws(); require(s[i] == ':') { "Expected : at $i" }; i++; out[k] = value(); ws(); if (s[i] == ',') { i++; continue }; require(s[i] == '}') { "Expected , or } at $i" }; i++; return out } }
    }

    fun write(v: Any?): String = StringBuilder().also { put(it, v) }.toString()

    private fun put(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is String -> quote(sb, v)
            is Boolean, is Int, is Long -> sb.append(v.toString())
            is Float -> sb.append(if (v.isFinite()) v.toString() else "null")
            is Double -> sb.append(if (v.isFinite()) v.toString() else "null")
            is Map<*, *> -> { sb.append('{'); var first = true; for ((k, x) in v) { if (!first) sb.append(','); first = false; quote(sb, k.toString()); sb.append(':'); put(sb, x) }; sb.append('}') }
            is Iterable<*> -> { sb.append('['); var first = true; for (x in v) { if (!first) sb.append(','); first = false; put(sb, x) }; sb.append(']') }
            else -> quote(sb, v.toString())
        }
    }

    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) when {
            c == '"' -> sb.append("\\\""); c == '\\' -> sb.append("\\\\"); c == '\n' -> sb.append("\\n"); c == '\r' -> sb.append("\\r"); c == '\t' -> sb.append("\\t")
            c < ' ' -> sb.append("\\u%04x".format(c.code))
            else -> sb.append(c)
        }
        sb.append('"')
    }
}

@Suppress("UNCHECKED_CAST") fun Any?.obj(): Map<String, Any?> = this as? Map<String, Any?> ?: emptyMap()
fun Map<String, Any?>.str(k: String): String? = this[k] as? String
fun Map<String, Any?>.int(k: String): Int? = (this[k] as? Number)?.toInt()
fun Map<String, Any?>.dbl(k: String): Double? = (this[k] as? Number)?.toDouble()
fun Map<String, Any?>.bool(k: String): Boolean? = this[k] as? Boolean
