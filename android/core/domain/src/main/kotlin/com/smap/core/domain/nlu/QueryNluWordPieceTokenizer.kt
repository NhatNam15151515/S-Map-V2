package com.smap.core.domain.nlu

import com.smap.core.domain.config.NavigationConfig

/**
 * Pure-Kotlin greedy longest-match WordPiece tokenizer aligned 1-1 with Python `wordpiece.py`.
 */
class QueryNluWordPieceTokenizer(
    private val vocab: Map<String, Int>,
    private val maxInputCharsPerWord: Int = NavigationConfig.QUERY_NLU_MAX_WORD_CHARS
) {
    val vocabSize: Int get() = vocab.size

    fun tokenizeWord(word: String): List<Int> = when {
        word.isEmpty() -> emptyList()
        word.length > maxInputCharsPerWord -> listOf(UNK_ID)
        else -> vocab[word]?.let(::listOf) ?: tokenizeSubwords(word)
    }

    private fun tokenizeSubwords(word: String): List<Int> {
        val subIds = mutableListOf<Int>()
        var start = 0
        while (start < word.length) {
            val match = findLongestPiece(word, start) ?: return listOf(UNK_ID)
            subIds.add(match.first)
            start = match.second
        }
        return subIds
    }

    fun encodeWordsWithFeatures(
        displayWords: List<String>,
        wordFeatBits: List<Int>,
        maxSeqLen: Int = NavigationConfig.QUERY_NLU_MAX_SEQ_LEN
    ): EncodedNluInputs {
        val inputIds = mutableListOf(CLS_ID)
        val wordIds = mutableListOf(NO_WORD_ID)
        val featIds = mutableListOf(0)
        val limit = maxSeqLen - 1

        for ((wordIdx, word) in displayWords.withIndex()) {
            val remaining = limit - inputIds.size
            if (remaining <= 0) break
            val rawPieces = tokenizeWord(word)
            val pieces = if (rawPieces.size > remaining) rawPieces.subList(0, remaining) else rawPieces
            val baseBits = if (wordIdx < wordFeatBits.size) {
                wordFeatBits[wordIdx] and WORD_FEAT_BITS_MASK
            } else {
                0
            }
            for ((pieceIdx, pieceId) in pieces.withIndex()) {
                inputIds.add(pieceId)
                wordIds.add(wordIdx)
                featIds.add(if (pieceIdx == 0) baseBits or FIRST_SUBWORD_BIT else baseBits)
            }
        }

        inputIds.add(SEP_ID)
        wordIds.add(NO_WORD_ID)
        featIds.add(0)
        val mask = LongArray(inputIds.size) { 1L }
        return EncodedNluInputs(
            inputIds = LongArray(inputIds.size) { inputIds[it].toLong() },
            attentionMask = mask,
            featIds = LongArray(featIds.size) { featIds[it].toLong() },
            wordIds = wordIds.toIntArray()
        )
    }

    private fun findLongestPiece(word: String, start: Int): Pair<Int, Int>? {
        var end = word.length
        while (end > start) {
            val piece = if (start == 0) word.substring(start, end) else "##" + word.substring(start, end)
            val candidate = vocab[piece]
            if (candidate != null) return candidate to end
            end -= 1
        }
        return null
    }

    companion object {
        const val PAD_ID: Int = 0
        const val UNK_ID: Int = 1
        const val CLS_ID: Int = 2
        const val SEP_ID: Int = 3
        const val NO_WORD_ID: Int = -1
        private const val WORD_FEAT_BITS_MASK: Int = 127
        private const val FIRST_SUBWORD_BIT: Int = 128

        private val SPECIAL_TOKENS = listOf("[PAD]", "[UNK]", "[CLS]", "[SEP]")

        fun fromLines(lines: List<String>): QueryNluWordPieceTokenizer {
            val vocab = HashMap<String, Int>(lines.size)
            lines.forEachIndexed { idx, token ->
                if (token.isNotEmpty()) vocab[token] = idx
            }
            SPECIAL_TOKENS.forEachIndexed { expectedId, special ->
                require(vocab[special] == expectedId) {
                    "Expected special token $special at id $expectedId, got ${vocab[special]}"
                }
            }
            return QueryNluWordPieceTokenizer(vocab)
        }
    }
}
