package com.smap.core.domain.nlu

import com.smap.core.domain.config.NavigationConfig
import kotlin.math.exp
import kotlin.math.round

/**
 * Pure-Kotlin exact Viterbi CRF decoder and BIO post-processor aligned 1-1 with `postprocess.py`.
 */
object QueryNluDecoder {
    private const val ROUND_4_SCALE: Double = 10_000.0

    val SLOT_LABELS: List<String> = listOf(
        "O",
        "B-POI",
        "I-POI",
        "B-HOUSE",
        "I-HOUSE",
        "B-STREET",
        "I-STREET",
        "B-ADMIN",
        "I-ADMIN",
        "B-CAT",
        "I-CAT",
        "B-MOD",
        "I-MOD"
    )

    data class EntitySpan(
        val type: String,
        val start: Int,
        val endExclusive: Int
    )

    class RawModelOutputs(
        val intentLogits: FloatArray,
        val categoryLogits: FloatArray,
        val nearMeLogit: Float,
        val slotLogits: Array<FloatArray>
    )

    fun softmax(logits: FloatArray): DoubleArray {
        if (logits.isEmpty()) return DoubleArray(0)
        var peak = logits[0].toDouble()
        for (idx in 1 until logits.size) {
            if (logits[idx] > peak) peak = logits[idx].toDouble()
        }
        val exps = DoubleArray(logits.size)
        var total = 0.0
        for (idx in logits.indices) {
            val value = exp(logits[idx].toDouble() - peak)
            exps[idx] = value
            total += value
        }
        val denom = if (total == 0.0) 1.0 else total
        return DoubleArray(logits.size) { exps[it] / denom }
    }

    fun sigmoid(value: Double): Double = if (value >= 0.0) {
        val expNeg = exp(-value)
        1.0 / (1.0 + expNeg)
    } else {
        val expPos = exp(value)
        expPos / (1.0 + expPos)
    }

    fun repairBioSequence(labels: List<String>): List<String> {
        val repaired = ArrayList<String>(labels.size)
        var prevType = ""
        for (label in labels) {
            if (label == "O" || '-' !in label) {
                repaired.add("O")
                prevType = ""
                continue
            }
            val dash = label.indexOf('-')
            val prefix = label.substring(0, dash)
            val entType = label.substring(dash + 1)
            repaired.add(if (prefix == "I" && prevType != entType) "B-$entType" else "$prefix-$entType")
            prevType = entType
        }
        return repaired
    }

    fun extractEntities(words: List<String>, slotLabels: List<String>): List<EntitySpan> {
        val spans = mutableListOf<EntitySpan>()
        var activeType = ""
        var start = 0
        val limit = minOf(words.size, slotLabels.size)
        for (idx in 0 until limit) {
            val label = slotLabels[idx]
            if (label == "O" || '-' !in label) {
                if (activeType.isNotEmpty()) {
                    spans.add(EntitySpan(activeType, start, idx))
                    activeType = ""
                }
                continue
            }
            val dash = label.indexOf('-')
            val prefix = label.substring(0, dash)
            val entType = label.substring(dash + 1)
            if (prefix == "B" || entType != activeType) {
                if (activeType.isNotEmpty()) spans.add(EntitySpan(activeType, start, idx))
                activeType = entType
                start = idx
            }
        }
        if (activeType.isNotEmpty()) spans.add(EntitySpan(activeType, start, limit))
        return spans
    }

    fun viterbiDecode(
        emissions: List<FloatArray>,
        crf: CrfParameters
    ): IntArray {
        if (emissions.isEmpty()) return IntArray(0)
        val numTags = emissions[0].size
        var dp = DoubleArray(numTags) { crf.startTransitions[it] + emissions[0][it].toDouble() }
        val backpointers = ArrayList<IntArray>(emissions.size - 1)

        for (step in 1 until emissions.size) {
            val nextDp = DoubleArray(numTags)
            val bp = IntArray(numTags)
            val emit = emissions[step]
            for (curr in 0 until numTags) {
                val (bestPrev, bestScore) = bestTransition(dp, crf.transitions, curr, numTags)
                nextDp[curr] = bestScore + emit[curr].toDouble()
                bp[curr] = bestPrev
            }
            dp = nextDp
            backpointers.add(bp)
        }

        val path = IntArray(emissions.size)
        path[emissions.lastIndex] = bestEndTag(dp, crf.endTransitions, numTags)
        for (step in backpointers.lastIndex downTo 0) {
            path[step] = backpointers[step][path[step + 1]]
        }
        return path
    }

    fun alignWordPredictions(
        numWords: Int,
        wordIds: IntArray,
        slotLogits: Array<FloatArray>,
        crf: CrfParameters?,
        slotLabels: List<String> = SLOT_LABELS
    ): Pair<List<String>, DoubleArray> {
        val labels = MutableList(numWords) { "O" }
        val confs = DoubleArray(numWords) { 1.0 }
        if (numWords == 0) return labels to confs

        val wordEmissions = extractFirstSubwordEmissions(numWords, wordIds, slotLogits)
        if (crf == null) {
            applyGreedyPredictions(wordEmissions, labels, confs, slotLabels)
            return repairBioSequence(labels) to confs
        }

        val validIndices = wordEmissions.indices.filter { wordEmissions[it] != null }
        if (validIndices.isNotEmpty()) {
            val emissions = validIndices.mapNotNull { wordEmissions[it] }
            val bestIds = viterbiDecode(emissions, crf)
            validIndices.forEachIndexed { pos, wordIdx ->
                val logits = emissions[pos]
                val probs = softmax(logits)
                val bestId = bestIds[pos]
                labels[wordIdx] = slotLabels[bestId]
                confs[wordIdx] = probs[bestId]
            }
        }
        return repairBioSequence(labels) to confs
    }

    fun decodePrediction(
        rawQuery: String,
        words: List<String>,
        wordIds: IntArray,
        outputs: RawModelOutputs,
        config: QueryNluConfig
    ): StructuredSearchPlan {
        val intentProbs = softmax(outputs.intentLogits)
        val intentId = argmax(intentProbs)
        val intent = QueryIntent.fromWireName(config.intents[intentId])
        val intentConf = intentProbs[intentId]

        val categoryProbs = softmax(outputs.categoryLogits)
        val categoryId = argmax(categoryProbs)
        val category = QueryNluCategory.fromWireName(config.categories[categoryId])

        val nearMeProb = sigmoid(outputs.nearMeLogit.toDouble())
        val (slotLabels, slotConfs) = alignWordPredictions(
            numWords = words.size,
            wordIds = wordIds,
            slotLogits = outputs.slotLogits,
            crf = config.crf,
            slotLabels = config.slotLabels
        )
        val slotConf = if (slotConfs.isNotEmpty()) slotConfs.average() else 1.0
        val spans = extractEntities(words, slotLabels)

        val poiName = joinSpans(words, spans, "POI")
        val houseNumber = joinSpans(words, spans, "HOUSE")
        val street = joinSpans(words, spans, "STREET")
        val adminArea = joinSpans(words, spans, "ADMIN")
        val catText = joinSpans(words, spans, "CAT")
        val modText = joinSpans(words, spans, "MOD")

        val preferNearby = nearMeProb >= NavigationConfig.QUERY_NLU_NEARBY_PROB_THRESHOLD || modText.isNotEmpty()
        val ftsKeywords = buildFtsKeywords(
            intent = intent,
            slots = DecodedSlots(poiName, houseNumber, street, adminArea, catText)
        )
        val confidence = minOf(intentConf, slotConf)

        return StructuredSearchPlan(
            rawQuery = rawQuery,
            normalizedQuery = words.joinToString(" "),
            intent = intent,
            category = category,
            preferNearby = preferNearby,
            poiName = poiName,
            houseNumber = houseNumber,
            street = street,
            adminArea = adminArea,
            ftsKeywords = ftsKeywords,
            confidence = round4(confidence),
            intentConfidence = round4(intentConf),
            slotConfidence = round4(slotConf),
            fallbackRecommended = confidence < config.confidenceThreshold
        )
    }
}

private data class DecodedSlots(
    val poiName: String,
    val houseNumber: String,
    val street: String,
    val adminArea: String,
    val catText: String
)

private const val ROUND_4_SCALE: Double = 10_000.0

private fun buildFtsKeywords(intent: QueryIntent, slots: DecodedSlots): String {
    val parts = if (intent == QueryIntent.NEARBY_CATEGORY) {
        listOf(slots.poiName, slots.street, slots.adminArea)
    } else {
        val core = listOf(slots.poiName, slots.houseNumber, slots.street, slots.adminArea)
        if (core.any { it.isNotEmpty() }) core else listOf(slots.catText)
    }
    return parts.filter { it.isNotEmpty() }.joinToString(" ").trim()
}

private fun extractFirstSubwordEmissions(
    numWords: Int,
    wordIds: IntArray,
    slotLogits: Array<FloatArray>
): Array<FloatArray?> {
    val emissions = arrayOfNulls<FloatArray>(numWords)
    val seen = BooleanArray(numWords)
    val limit = minOf(wordIds.size, slotLogits.size)
    for (pos in 0 until limit) {
        val wordIdx = wordIds[pos]
        if (wordIdx in 0 until numWords && !seen[wordIdx]) {
            seen[wordIdx] = true
            emissions[wordIdx] = slotLogits[pos]
        }
    }
    return emissions
}

private fun applyGreedyPredictions(
    wordEmissions: Array<FloatArray?>,
    labels: MutableList<String>,
    confs: DoubleArray,
    slotLabels: List<String>
) {
    wordEmissions.forEachIndexed { wordIdx, logits ->
        if (logits == null) return@forEachIndexed
        val probs = QueryNluDecoder.softmax(logits)
        val bestId = argmax(probs)
        labels[wordIdx] = slotLabels[bestId]
        confs[wordIdx] = probs[bestId]
    }
}

private fun bestTransition(
    dp: DoubleArray,
    transitions: List<List<Double>>,
    curr: Int,
    numTags: Int
): Pair<Int, Double> {
    var bestScore = dp[0] + transitions[0][curr]
    var bestPrev = 0
    for (prev in 1 until numTags) {
        val score = dp[prev] + transitions[prev][curr]
        if (score > bestScore) {
            bestScore = score
            bestPrev = prev
        }
    }
    return bestPrev to bestScore
}

private fun bestEndTag(dp: DoubleArray, endTransitions: List<Double>, numTags: Int): Int {
    var bestLast = 0
    var bestTotal = dp[0] + endTransitions[0]
    for (tag in 1 until numTags) {
        val total = dp[tag] + endTransitions[tag]
        if (total > bestTotal) {
            bestTotal = total
            bestLast = tag
        }
    }
    return bestLast
}

private fun argmax(values: DoubleArray): Int {
    var bestIdx = 0
    var bestVal = values[0]
    for (idx in 1 until values.size) {
        if (values[idx] > bestVal) {
            bestVal = values[idx]
            bestIdx = idx
        }
    }
    return bestIdx
}

private fun joinSpans(words: List<String>, spans: List<QueryNluDecoder.EntitySpan>, entType: String): String = spans
    .filter { it.type == entType }
    .joinToString(" ") { words.subList(it.start, it.endExclusive).joinToString(" ") }
    .trim()

private fun round4(value: Double): Double = round(value * ROUND_4_SCALE) / ROUND_4_SCALE
