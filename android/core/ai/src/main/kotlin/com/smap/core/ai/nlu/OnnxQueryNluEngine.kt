package com.smap.core.ai.nlu

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.nlu.EncodedNluInputs
import com.smap.core.domain.nlu.QueryNluConfig
import com.smap.core.domain.nlu.QueryNluDecoder
import com.smap.core.domain.nlu.QueryNluEngine
import com.smap.core.domain.nlu.QueryNluNormalizer
import com.smap.core.domain.nlu.QueryNluWordPieceTokenizer
import com.smap.core.domain.nlu.StructuredSearchPlan
import java.io.Closeable
import java.io.IOException
import java.nio.LongBuffer

/**
 * Lazy thread-safe ONNX Runtime INT8 engine for Vietnamese Query NLU v4.1.
 * Fails closed to `null` on missing/corrupt assets or inference errors so search falls back safely.
 */
class OnnxQueryNluEngine(
    private val modelSource: QueryNluModelSource,
    private val intraOpThreads: Int = NavigationConfig.QUERY_NLU_INTRA_OP_THREADS
) : QueryNluEngine,
    Closeable {
    private val initLock = Any()

    @Volatile
    private var initAttempted: Boolean = false

    @Volatile
    private var runtime: LoadedRuntime? = null

    override val isAvailable: Boolean
        get() = ensureLoaded() != null

    override val isLoaded: Boolean
        get() = initAttempted

    override fun parse(rawQuery: String): StructuredSearchPlan? {
        val loaded = if (rawQuery.isBlank()) null else ensureLoaded()
        val rich = loaded?.let {
            QueryNluNormalizer.normalizeQueryRich(rawQuery, maxWords = it.config.maxWords)
        }
        return if (loaded != null && rich != null && rich.asciiWords.isNotEmpty()) {
            val featBits = QueryNluNormalizer.computeWordFeatureBits(
                rich.asciiWords,
                rich.displayWords,
                rich.commaBefore
            )
            val encoded = loaded.tokenizer.encodeWordsWithFeatures(
                displayWords = rich.displayWords,
                wordFeatBits = featBits,
                maxSeqLen = loaded.config.maxSeqLen
            )
            runInference(rawQuery, rich.asciiWords, encoded, loaded)
        } else {
            null
        }
    }

    override fun close() {
        synchronized(initLock) {
            runtime?.session?.close()
            runtime = null
            initAttempted = false
        }
    }

    private fun ensureLoaded(): LoadedRuntime? {
        if (initAttempted) return runtime
        synchronized(initLock) {
            if (!initAttempted) {
                runtime = loadRuntimeSafe()
                initAttempted = true
            }
            return runtime
        }
    }

    private fun loadRuntimeSafe(): LoadedRuntime? = try {
        val config = QueryNluConfigParser.parse(modelSource.readConfigText())
        val tokenizer = QueryNluWordPieceTokenizer.fromLines(modelSource.readVocabLines())
        val modelBytes = modelSource.readModelBytes()
        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(intraOpThreads)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val session = options.use { env.createSession(modelBytes, it) }
        LoadedRuntime(env = env, session = session, tokenizer = tokenizer, config = config)
    } catch (_: OrtException) {
        null
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IllegalStateException) {
        null
    } catch (_: UnsatisfiedLinkError) {
        null
    }

    private fun runInference(
        rawQuery: String,
        asciiWords: List<String>,
        encoded: EncodedNluInputs,
        loaded: LoadedRuntime
    ): StructuredSearchPlan? {
        val shape = longArrayOf(1L, encoded.inputIds.size.toLong())
        val tensors = mutableListOf<OnnxTensor>()
        return try {
            val idsTensor = OnnxTensor.createTensor(loaded.env, LongBuffer.wrap(encoded.inputIds), shape)
            tensors.add(idsTensor)
            val maskTensor = OnnxTensor.createTensor(loaded.env, LongBuffer.wrap(encoded.attentionMask), shape)
            tensors.add(maskTensor)
            val featTensor = OnnxTensor.createTensor(loaded.env, LongBuffer.wrap(encoded.featIds), shape)
            tensors.add(featTensor)
            val feeds = mapOf(INPUT_IDS to idsTensor, ATTENTION_MASK to maskTensor, FEAT_IDS to featTensor)
            loaded.session.run(feeds).use { result ->
                decodeSessionResult(rawQuery, asciiWords, encoded.wordIds, result, loaded.config)
            }
        } catch (_: OrtException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        } finally {
            tensors.forEach(OnnxTensor::close)
        }
    }

    private fun decodeSessionResult(
        rawQuery: String,
        asciiWords: List<String>,
        wordIds: IntArray,
        result: OrtSession.Result,
        config: QueryNluConfig
    ): StructuredSearchPlan? = extractOutputs(result)?.let { rawOutputs ->
        QueryNluDecoder.decodePrediction(
            rawQuery = rawQuery,
            words = asciiWords,
            wordIds = wordIds,
            outputs = rawOutputs,
            config = config
        )
    }

    private fun extractOutputs(result: OrtSession.Result): QueryNluDecoder.RawModelOutputs? {
        val intentLogits = firstFloatRow(result, OUT_INTENT)
        val categoryLogits = firstFloatRow(result, OUT_CATEGORY)
        val nearMeLogit = extractScalarFloat(result.get(OUT_NEAR_ME).orElse(null)?.value)
        val slotLogits = firstSlotMatrix(result)
        val missing = listOf<Any?>(intentLogits, categoryLogits, nearMeLogit, slotLogits).any { it == null }
        return if (missing) {
            null
        } else {
            QueryNluDecoder.RawModelOutputs(
                intentLogits = checkNotNull(intentLogits),
                categoryLogits = checkNotNull(categoryLogits),
                nearMeLogit = checkNotNull(nearMeLogit),
                slotLogits = checkNotNull(slotLogits)
            )
        }
    }

    private fun firstFloatRow(result: OrtSession.Result, key: String): FloatArray? {
        val batch = result.get(key).orElse(null)?.value as? Array<*>
        return batch?.firstOrNull() as? FloatArray
    }

    private fun firstSlotMatrix(result: OrtSession.Result): Array<FloatArray>? {
        val batch = result.get(OUT_SLOTS).orElse(null)?.value as? Array<*>
        val seqRaw = batch?.firstOrNull() as? Array<*> ?: return null
        val rows = seqRaw.mapNotNull { it as? FloatArray }
        return if (rows.size == seqRaw.size) rows.toTypedArray() else null
    }

    private fun extractScalarFloat(raw: Any?): Float? = when (raw) {
        is FloatArray -> raw.firstOrNull()
        is Array<*> -> (raw.firstOrNull() as? FloatArray)?.firstOrNull()
        else -> null
    }

    private class LoadedRuntime(
        val env: OrtEnvironment,
        val session: OrtSession,
        val tokenizer: QueryNluWordPieceTokenizer,
        val config: QueryNluConfig
    )

    private companion object {
        const val INPUT_IDS = "input_ids"
        const val ATTENTION_MASK = "attention_mask"
        const val FEAT_IDS = "feat_ids"
        const val OUT_INTENT = "intent_logits"
        const val OUT_CATEGORY = "category_logits"
        const val OUT_NEAR_ME = "near_me_logit"
        const val OUT_SLOTS = "slot_logits"
    }
}
