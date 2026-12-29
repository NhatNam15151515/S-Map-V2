package com.smap.core.data.util

import android.util.Log

private const val SMAP_PERF_TAG = "SMapPerf"
internal const val NANOS_PER_MILLISECOND = 1_000_000L

internal fun logSMapPerf(message: () -> String) {
    runCatching {
        if (Log.isLoggable(SMAP_PERF_TAG, Log.DEBUG)) {
            Log.d(SMAP_PERF_TAG, message())
        }
    }
}
