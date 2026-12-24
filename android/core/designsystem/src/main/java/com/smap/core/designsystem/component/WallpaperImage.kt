package com.smap.core.designsystem.component

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.util.LruCache
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_CACHE_KB = 32 * 1024
private const val BYTES_PER_PIXEL_ARGB8888 = 4
private const val BYTES_PER_KB = 1024
private const val MIN_DECODE_DIMENSION_PX = 1

private object WallpaperBitmapCache {
    private val cache = object : LruCache<String, ImageBitmap>(MAX_CACHE_KB) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            val bytes = value.width * value.height * BYTES_PER_PIXEL_ARGB8888
            return max(1, bytes / BYTES_PER_KB)
        }
    }

    fun get(key: String): ImageBitmap? = cache.get(key)

    fun put(key: String, bitmap: ImageBitmap) {
        cache.put(key, bitmap)
    }
}

/**
 * Asynchronously decodes a local wallpaper file preserving full aspect ratio and EXIF orientation
 * with downscale-only sampling (never upscaling) and software allocation for safe Haze blur compositing.
 */
@Composable
fun rememberDecodedWallpaper(
    file: File?,
    targetWidthPx: Int,
    targetHeightPx: Int
): ImageBitmap? {
    val safeW = max(MIN_DECODE_DIMENSION_PX, targetWidthPx)
    val safeH = max(MIN_DECODE_DIMENSION_PX, targetHeightPx)
    val cacheKey = file?.let { "${it.absolutePath}:${it.lastModified()}:${safeW}x$safeH" }
    val cached = cacheKey?.let(WallpaperBitmapCache::get)
    val image by produceState(initialValue = cached, key1 = cacheKey) {
        value = if (file == null || cacheKey == null || !file.isFile) {
            null
        } else {
            WallpaperBitmapCache.get(cacheKey) ?: withContext(Dispatchers.IO) {
                decodeWallpaperFile(file, safeW, safeH)?.asImageBitmap()?.also {
                    WallpaperBitmapCache.put(cacheKey, it)
                }
            }
        }
    }
    return image
}

private fun decodeWallpaperFile(file: File, targetWidthPx: Int, targetHeightPx: Int): Bitmap? = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        decodeWithImageDecoder(file, targetWidthPx, targetHeightPx)
    } else {
        decodeWithBitmapFactory(file, targetWidthPx, targetHeightPx)
    }
} catch (_: IOException) {
    null
} catch (_: IllegalArgumentException) {
    null
} catch (_: IllegalStateException) {
    null
}

@RequiresApi(Build.VERSION_CODES.P)
private fun decodeWithImageDecoder(file: File, targetWidthPx: Int, targetHeightPx: Int): Bitmap {
    val source = ImageDecoder.createSource(file)
    return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.isMutableRequired = false
        val srcW = info.size.width
        val srcH = info.size.height
        if (srcW > 0 && srcH > 0) {
            val scale = computeDownscaleRatio(srcW, srcH, targetWidthPx, targetHeightPx)
            if (scale < 1f) {
                val outW = max(MIN_DECODE_DIMENSION_PX, (srcW * scale).roundToInt())
                val outH = max(MIN_DECODE_DIMENSION_PX, (srcH * scale).roundToInt())
                decoder.setTargetSize(outW, outH)
            }
        }
    }
}

private fun decodeWithBitmapFactory(file: File, targetWidthPx: Int, targetHeightPx: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, targetWidthPx, targetHeightPx)
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return BitmapFactory.decodeFile(file.absolutePath, options)
}

private fun computeDownscaleRatio(
    srcW: Int,
    srcH: Int,
    targetW: Int,
    targetH: Int
): Float {
    val widthScale = targetW.toFloat() / srcW.toFloat()
    val heightScale = targetH.toFloat() / srcH.toFloat()
    // Match ContentScale.Crop: scale down only while keeping both dimensions >= target when possible.
    val coverScale = max(widthScale, heightScale)
    return min(1f, coverScale)
}

private fun computeInSampleSize(
    srcW: Int,
    srcH: Int,
    targetW: Int,
    targetH: Int
): Int {
    var sample = 1
    while (srcW / (sample * 2) >= targetW && srcH / (sample * 2) >= targetH) {
        sample *= 2
    }
    return sample
}
