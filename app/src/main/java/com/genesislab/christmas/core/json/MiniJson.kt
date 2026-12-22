package com.genesislab.christmas.core.json

/** Strict JSON for bundled data and local saves. Integers never round-trip through Double. */
object MiniJson {
    fun parse(text: String): Any? = Reader(text).read()

    fun stringify(value: Any?): String = buildString { writeValue(value) }

    private fun StringBuilder.writeValue(value: Any?) {
        when (value) {
            null, is Boolean, is Int, is Long -> append(value)
            is Number -> {
                require(value.toDouble().isFinite())
                append(value)
            }
            is String -> {
                append('"')
                for (c in value) when (c) {
                    '\\', '"' -> append('\\').append(c)
                    '\n' -> append("\\n")
                    '\t' -> append("\\t")
                    '\r' -> append("\\r")
                    in '\u0000'..'\u001f' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
                    else -> append(c)
                }
                append('"')
            }
            is Map<*, *> -> {
                append('{')
                value.entries.forEachIndexed { i, (key, item) ->
                    if (i > 0) append(',')
                    require(key is String)
                    writeValue(key)
                    append(':')
                    writeValue(item)
                }
                append('}')
            }
            is Iterable<*> -> {
                append('[')
                value.forEachIndexed { i, item ->
                    if (i > 0) append(',')
                    writeValue(item)
                }
                append(']')
            }
            else -> error("Unsupported JSON type")
        }
    }

    private class Reader(val input: String) {
        private var at = 0
        private val number = Regex("""-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?""")

        fun read(): Any? {
            val result = value(0)
            whitespace()
            require(at == input.length) { "Trailing JSON at $at" }
            return result
        }

        private fun whitespace() {
            while (at < input.length && input[at] in " \n\r\t") at++
        }

        private fun consume(token: String): Boolean {
            if (!input.startsWith(token, at)) return false
            at += token.length
            return true
        }

        private fun value(depth: Int): Any? {
            require(depth < 64) { "Too many JSON levels" }
            whitespace()
            return when {
                consume("{") -> {
                    val fields = linkedMapOf<String, Any?>()
                    whitespace()
                    if (!consume("}")) {
                        do {
                            whitespace()
                            val key = string()
                            require(key !in fields) { "Duplicate field $key" }
                            whitespace()
                            require(consume(":"))
                            fields[key] = value(depth + 1)
                            whitespace()
                        } while (consume(","))
                        require(consume("}"))
                    }
                    fields
                }
                consume("[") -> {
                    val items = mutableListOf<Any?>()
                    whitespace()
                    if (!consume("]")) {
                        do {
                            items.add(value(depth + 1))
                            whitespace()
                        } while (consume(","))
                        require(consume("]"))
                    }
                    items
                }
                consume("true") -> true
                consume("false") -> false
                consume("null") -> null
                input.getOrNull(at) == '"' -> string()
                else -> {
                    val token = requireNotNull(number.matchAt(input, at)) { "Invalid JSON at $at" }.value
                    at += token.length
                    token.toLongOrNull() ?: token.toDouble().also { require(it.isFinite()) }
                }
            }
        }

        private fun string(): String = buildString {
            require(consume("\""))
            while (!consume("\"")) {
                require(at < input.length) { "Unterminated string" }
                val c = input[at++]
                require(c >= ' ')
                if (c != '\\') append(c) else {
                    require(at < input.length)
                    append(when (val escaped = input[at++]) {
                        '"', '\\', '/' -> escaped
                        'b' -> '\b'
                        'f' -> '\u000c'
                        'n' -> '\n'
                        'r' -> '\r'
                        't' -> '\t'
                        'u' -> {
                            require(at + 4 <= input.length)
                            var code = 0
                            repeat(4) { code = code * 16 + input[at++].digitToInt(16) }
                            code.toChar()
                        }
                        else -> error("Invalid JSON escape at $at")
                    })
                }
            }
        }
    }
}

internal typealias JsonObject = Map<*, *>
internal fun Any?.obj() = this as JsonObject
internal fun JsonObject.array(key: String) = this[key] as List<*>
internal fun JsonObject.string(key: String) = this[key] as String
internal fun JsonObject.bool(key: String) = this[key] as Boolean
internal fun JsonObject.long(key: String) = this[key] as Long
internal fun JsonObject.int(key: String) = Math.toIntExact(long(key))
internal fun JsonObject.float(key: String) = (this[key] as Number).toFloat().also { require(it.isFinite()) }
