package org.json

/** Implementare minimală de org.json pentru testele JVM (nu intră în APK). */
class JSONObject {
    private val map = LinkedHashMap<String, Any?>()

    constructor()
    constructor(source: String) {
        val parser = Parser(source)
        val parsed = parser.parseObject()
        parsed.map.forEach { (k, v) -> map[k] = v }
    }

    fun put(key: String, value: Any?): JSONObject {
        map[key] = value
        return this
    }

    fun opt(key: String): Any? = map[key]

    fun has(key: String): Boolean = map.containsKey(key)

    fun optString(key: String): String {
        val value = map[key]
        return if (value is String) value else if (value == null) "" else value.toString()
    }

    fun optString(key: String, fallback: String): String {
        val value = map[key]
        return if (value is String) value else fallback
    }

    fun optInt(key: String): Int = optInt(key, 0)

    fun optInt(key: String, fallback: Int): Int {
        val value = map[key] ?: return fallback
        return when (value) {
            is Number -> value.toInt()
            is String -> value.toIntOrNull() ?: fallback
            else -> fallback
        }
    }

    fun optLong(key: String, fallback: Long): Long {
        val value = map[key] ?: return fallback
        return when (value) {
            is Number -> value.toLong()
            is String -> value.toLongOrNull() ?: fallback
            else -> fallback
        }
    }

    fun optJSONObject(key: String): JSONObject? = map[key] as? JSONObject

    fun optJSONArray(key: String): JSONArray? = map[key] as? JSONArray

    fun keys(): Iterator<String> = map.keys.iterator()

    override fun toString(): String = buildString {
        append('{')
        map.entries.forEachIndexed { index, (k, v) ->
            if (index > 0) append(',')
            append('"').append(k).append("\":")
            append(render(v))
        }
        append('}')
    }

    private fun render(value: Any?): String = when (value) {
        null -> "null"
        is JSONObject -> value.toString()
        is JSONArray -> value.toString()
        is String -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        else -> value.toString()
    }
}

class JSONArray {
    private val values = mutableListOf<Any?>()

    constructor()
    constructor(source: String) {
        val parsed = Parser(source).parseArray()
        values.addAll(parsed.values)
    }

    fun length(): Int = values.size

    fun put(value: Any?) {
        values.add(value)
    }

    fun opt(index: Int): Any? = values.getOrNull(index)

    fun optString(index: Int): String {
        val value = values.getOrNull(index)
        return if (value is String) value else if (value == null) "" else value.toString()
    }

    fun optString(index: Int, fallback: String): String = values.getOrNull(index) as? String ?: fallback

    fun optJSONObject(index: Int): JSONObject? = values.getOrNull(index) as? JSONObject

    fun optJSONArray(index: Int): JSONArray? = values.getOrNull(index) as? JSONArray

    override fun toString(): String = values.joinToString(",", "[", "]") { value ->
        when (value) {
            null -> "null"
            is JSONObject -> value.toString()
            is JSONArray -> value.toString()
            is String -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
            else -> value.toString()
        }
    }
}

private class Parser(private val text: String) {
    private var pos = 0

    fun parseObject(): JSONObject {
        skipWhitespace()
        val result = JSONObject()
        expect('{')
        skipWhitespace()
        if (peek() == '}') {
            pos++
            return result
        }
        while (true) {
            skipWhitespace()
            val key = parseString()
            skipWhitespace()
            expect(':')
            result.put(key, parseValue())
            skipWhitespace()
            when (next()) {
                ',' -> continue
                '}' -> return result
                else -> error("JSON invalid la poziția $pos")
            }
        }
    }

    fun parseArray(): JSONArray {
        skipWhitespace()
        val result = JSONArray()
        expect('[')
        skipWhitespace()
        if (peek() == ']') {
            pos++
            return result
        }
        while (true) {
            result.put(parseValue())
            skipWhitespace()
            when (next()) {
                ',' -> continue
                ']' -> return result
                else -> error("JSON invalid la poziția $pos")
            }
        }
    }

    private fun parseValue(): Any? {
        skipWhitespace()
        return when (peek()) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> { expectKeyword("true"); true }
            'f' -> { expectKeyword("false"); false }
            'n' -> { expectKeyword("null"); null }
            else -> parseNumber()
        }
    }

    private fun parseNumber(): Number {
        val start = pos
        if (peek() == '-' || peek() == '+') pos++
        while (pos < text.length && (text[pos].isDigit() || text[pos] in ".eE+-")) pos++
        val raw = text.substring(start, pos)
        return raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: error("Număr invalid: $raw")
    }

    private fun parseString(): String {
        expect('"')
        val out = StringBuilder()
        while (pos < text.length) {
            val c = text[pos++]
            when (c) {
                '"' -> return out.toString()
                '\\' -> {
                    val escaped = text[pos++]
                    out.append(
                        when (escaped) {
                            'n' -> '\n'
                            't' -> '\t'
                            'r' -> '\r'
                            'b' -> '\b'
                            'f' -> '\u000C'
                            'u' -> {
                                val hex = text.substring(pos, pos + 4)
                                pos += 4
                                hex.toInt(16).toChar()
                            }
                            else -> escaped
                        },
                    )
                }
                else -> out.append(c)
            }
        }
        error("String neterminat")
    }

    private fun expectKeyword(keyword: String) {
        if (!text.startsWith(keyword, pos)) error("Cuvânt cheie așteptat: $keyword")
        pos += keyword.length
    }

    private fun skipWhitespace() {
        while (pos < text.length && text[pos].isWhitespace()) pos++
    }

    private fun peek(): Char {
        if (pos >= text.length) error("JSON trunchiat")
        return text[pos]
    }

    private fun next(): Char {
        if (pos >= text.length) error("JSON trunchiat")
        return text[pos++]
    }

    private fun expect(c: Char) {
        if (next() != c) error("Caracter așteptat '$c' la poziția $pos")
    }
}
