package com.smap.core.ai.nlu

import android.content.res.AssetManager
import java.io.File

interface QueryNluModelSource {
    fun readModelBytes(): ByteArray
    fun readVocabLines(): List<String>
    fun readConfigText(): String
}

class AssetQueryNluModelSource(
    private val assets: AssetManager,
    private val assetDir: String = DEFAULT_ASSET_DIR
) : QueryNluModelSource {
    override fun readModelBytes(): ByteArray = assets.open("$assetDir/$MODEL_FILE").use { it.readBytes() }

    override fun readVocabLines(): List<String> = assets.open("$assetDir/$VOCAB_FILE").bufferedReader(Charsets.UTF_8)
        .use { it.readLines() }

    override fun readConfigText(): String = assets.open("$assetDir/$CONFIG_FILE").bufferedReader(Charsets.UTF_8)
        .use { it.readText() }

    companion object {
        const val DEFAULT_ASSET_DIR: String = "query_nlu"
        const val MODEL_FILE: String = "query_nlu_int8.onnx"
        const val VOCAB_FILE: String = "vocab_v4.txt"
        const val CONFIG_FILE: String = "model_config.json"
    }
}

class FileQueryNluModelSource(
    private val directory: File
) : QueryNluModelSource {
    override fun readModelBytes(): ByteArray = File(directory, AssetQueryNluModelSource.MODEL_FILE).readBytes()

    override fun readVocabLines(): List<String> = File(directory, AssetQueryNluModelSource.VOCAB_FILE)
        .readLines(Charsets.UTF_8)

    override fun readConfigText(): String = File(directory, AssetQueryNluModelSource.CONFIG_FILE)
        .readText(Charsets.UTF_8)
}
