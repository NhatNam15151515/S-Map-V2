package com.smap.core.domain.nlu

import com.smap.core.domain.config.NavigationConfig

enum class QueryIntent(val wireName: String) {
    ADDRESS("ADDRESS"),
    POI("POI"),
    NEARBY_CATEGORY("NEARBY_CATEGORY"),
    HYBRID("HYBRID");

    companion object {
        fun fromWireName(value: String): QueryIntent = entries.firstOrNull {
            it.wireName.equals(value, ignoreCase = true)
        } ?: POI
    }
}

enum class QueryNluCategory(val wireName: String) {
    NONE("none"),
    FOOD("food"),
    COFFEE("coffee"),
    GAS("gas"),
    ATM("atm"),
    HOSPITAL("hospital"),
    HOTEL("hotel"),
    OTHER("other");

    fun toDbCategories(): Set<String> = when (this) {
        FOOD -> setOf("food")
        COFFEE -> setOf("coffee", "cafe")
        GAS -> setOf("gas")
        ATM -> setOf("atm")
        HOSPITAL -> setOf("hospital", "healthcare", "emergency")
        HOTEL -> setOf("hotel")
        NONE, OTHER -> emptySet()
    }

    companion object {
        fun fromWireName(value: String): QueryNluCategory = entries.firstOrNull {
            it.wireName.equals(value, ignoreCase = true)
        } ?: NONE
    }
}

data class CrfParameters(
    val transitions: List<List<Double>>,
    val startTransitions: List<Double>,
    val endTransitions: List<Double>
)

data class QueryNluConfig(
    val schemaVersion: Int = 1,
    val vocabSize: Int,
    val maxSeqLen: Int = NavigationConfig.QUERY_NLU_MAX_SEQ_LEN,
    val maxWords: Int = NavigationConfig.QUERY_NLU_MAX_WORDS,
    val confidenceThreshold: Double = NavigationConfig.QUERY_NLU_CONFIDENCE_THRESHOLD,
    val padId: Int = 0,
    val unkId: Int = 1,
    val clsId: Int = 2,
    val sepId: Int = 3,
    val intents: List<String>,
    val categories: List<String>,
    val slotLabels: List<String>,
    val inputMode: String = "rich_accent_v4",
    val crf: CrfParameters? = null
)

data class NormalizedRichQuery(
    val asciiWords: List<String>,
    val displayWords: List<String>,
    val commaBefore: List<Int>
)

class EncodedNluInputs(
    val inputIds: LongArray,
    val attentionMask: LongArray,
    val featIds: LongArray,
    val wordIds: IntArray
)

data class StructuredSearchPlan(
    val rawQuery: String,
    val normalizedQuery: String,
    val intent: QueryIntent,
    val category: QueryNluCategory,
    val preferNearby: Boolean,
    val poiName: String,
    val houseNumber: String,
    val street: String,
    val adminArea: String,
    val ftsKeywords: String,
    val confidence: Double,
    val intentConfidence: Double,
    val slotConfidence: Double,
    val fallbackRecommended: Boolean
)

interface QueryNluEngine {
    val isAvailable: Boolean
    val isLoaded: Boolean
        get() = true

    fun warmUp() {
        isAvailable
    }

    fun parse(rawQuery: String): StructuredSearchPlan?
}

object NoOpQueryNluEngine : QueryNluEngine {
    override val isAvailable: Boolean = false

    override fun parse(rawQuery: String): StructuredSearchPlan? = null
}
