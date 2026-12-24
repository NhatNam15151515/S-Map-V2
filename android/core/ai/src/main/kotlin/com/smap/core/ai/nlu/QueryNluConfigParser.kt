package com.smap.core.ai.nlu

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.nlu.CrfParameters
import com.smap.core.domain.nlu.QueryNluConfig

/**
 * Minimal pure-Kotlin JSON parser for `model_config.json` so `:core:ai` unit tests
 * run on plain JVM without `org.json` or Robolectric.
 */
object QueryNluConfigParser {
    private const val UNICODE_HEX_LEN: Int = 4
    private const val HEX_RADIX: Int = 16

    fun parse(jsonText: String): QueryNluConfig {
        val root = JsonReader(jsonText).parseRootObject()
        val crfObj = root["crf"] as? Map<*, *>
        val crf = crfObj?.let {
            CrfParameters(
                transitions = readDoubleMatrix(it["transitions"]),
                startTransitions = readDoubleList(it["start_transitions"]),
                endTransitions = readDoubleList(it["end_transitions"])
            )
        }
        return QueryNluConfig(
            schemaVersion = (root["schema_version"] as? Number)?.toInt() ?: 1,
            vocabSize = requireNotNull((root["vocab_size"] as? Number)?.toInt()) { "Missing vocab_size" },
            maxSeqLen = (root["max_seq_len"] as? Number)?.toInt() ?: NavigationConfig.QUERY_NLU_MAX_SEQ_LEN,
            maxWords = (root["max_words"] as? Number)?.toInt() ?: NavigationConfig.QUERY_NLU_MAX_WORDS,
            confidenceThreshold = (root["confidence_threshold"] as? Number)?.toDouble()
                ?: NavigationConfig.QUERY_NLU_CONFIDENCE_THRESHOLD,
            padId = (root["pad_id"] as? Number)?.toInt() ?: 0,
            unkId = (root["unk_id"] as? Number)?.toInt() ?: 1,
            clsId = (root["cls_id"] as? Number)?.toInt() ?: 2,
            sepId = (root["sep_id"] as? Number)?.toInt() ?: DEFAULT_SEP_ID,
            intents = readStringList(root["intents"]),
            categories = readStringList(root["categories"]),
            slotLabels = readStringList(root["slot_labels"]),
            inputMode = root["input_mode"] as? String ?: "rich_accent_v4",
            crf = crf
        )
    }

    private fun readStringList(raw: Any?): List<String> = (raw as? List<*>)
        ?.map { it as? String ?: error("Expected string array element, got $it") }
        ?: emptyList()

    private fun readDoubleList(raw: Any?): List<Double> = (raw as? List<*>)
        ?.map { (it as? Number)?.toDouble() ?: error("Expected numeric array element, got $it") }
        ?: emptyList()

    private fun readDoubleMatrix(raw: Any?): List<List<Double>> = (raw as? List<*>)
        ?.map { readDoubleList(it) }
        ?: emptyList()

    private const val DEFAULT_SEP_ID: Int = 3
    private val JSON_NUMBER_RE = Regex("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?")

    private class JsonReader(private val input: String) {
        private var pos: Int = 0

        fun parseRootObject(): Map<String, Any?> {
            skipWhitespace()
            val value = parseObject()
            skipWhitespace()
            return value
        }

        private fun parseValue(): Any? {
            skipWhitespace()
            require(pos < input.length) { "Unexpected end of JSON at $pos" }
            return when (val ch = input[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> consumeLiteral("true", true)
                'f' -> consumeLiteral("false", false)
                'n' -> consumeLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected character '$ch' at $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            require(nextChar() == '{') { "Expected '{' at ${pos - 1}" }
            skipWhitespace()
            var done = pos < input.length && input[pos] == '}'
            if (done) pos += 1
            while (!done) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                require(nextChar() == ':') { "Expected ':' at ${pos - 1}" }
                map[key] = parseValue()
                skipWhitespace()
                when (val sep = nextChar()) {
                    ',' -> Unit
                    '}' -> done = true
                    else -> throw IllegalArgumentException("Expected ',' or '}' at ${pos - 1}, got '$sep'")
                }
            }
            return map
        }

        private fun parseArray(): List<Any?> {
            val list = mutableListOf<Any?>()
            require(nextChar() == '[') { "Expected '[' at ${pos - 1}" }
            skipWhitespace()
            var done = pos < input.length && input[pos] == ']'
            if (done) pos += 1
            while (!done) {
                list.add(parseValue())
                skipWhitespace()
                when (val sep = nextChar()) {
                    ',' -> Unit
                    ']' -> done = true
                    else -> throw IllegalArgumentException("Expected ',' or ']' at ${pos - 1}, got '$sep'")
                }
            }
            return list
        }

        private fun parseString(): String {
            require(nextChar() == '"') { "Expected '\"' at ${pos - 1}" }
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> sb.append(parseEscape())
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        private fun parseEscape(): Char {
            require(pos < input.length) { "Unterminated escape sequence" }
            return when (val esc = input[pos++]) {
                '"', '\\', '/' -> esc
                'b' -> '\b'
                'f' -> '\u000C'
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> {
                    require(pos + UNICODE_HEX_LEN <= input.length) { "Incomplete unicode escape" }
                    val hex = input.substring(pos, pos + UNICODE_HEX_LEN)
                    pos += UNICODE_HEX_LEN
                    hex.toInt(HEX_RADIX).toChar()
                }
                else -> throw IllegalArgumentException("Invalid escape '\\$esc'")
            }
        }

        private fun parseNumber(): Number {
            val match = requireNotNull(JSON_NUMBER_RE.matchAt(input, pos)) { "Invalid JSON number at $pos" }
            val token = match.value
            pos = match.range.last + 1
            val isFloating = '.' in token || 'e' in token || 'E' in token
            return if (isFloating) token.toDouble() else token.toLong()
        }

        private fun consumeLiteral(literal: String, value: Any?): Any? {
            require(input.startsWith(literal, pos)) { "Expected '$literal' at $pos" }
            pos += literal.length
            return value
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) pos += 1
        }

        private fun nextChar(): Char {
            require(pos < input.length) { "Unexpected end of JSON at $pos" }
            return input[pos++]
        }
    }
}
