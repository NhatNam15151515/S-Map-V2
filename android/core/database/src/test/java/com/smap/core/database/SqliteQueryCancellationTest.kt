@file:Suppress("MagicNumber")

package com.smap.core.database

import com.smap.core.database.sqlite.SqliteQueryCancellation
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SqliteQueryCancellationTest {
    @Test
    fun cancellationSignalsTheRunningQueryBeforeItReturns() = runTest {
        val queryStarted = CompletableDeferred<Unit>()
        val queryInterrupted = CompletableDeferred<Boolean>()
        val running = launch {
            SqliteQueryCancellation.withCancellableSqlite {
                val latch = CountDownLatch(1)
                checkNotNull(SqliteQueryCancellation.currentSignal()).setOnCancelListener { latch.countDown() }
                queryStarted.complete(Unit)
                queryInterrupted.complete(latch.await(5, TimeUnit.SECONDS))
            }
        }
        queryStarted.await()
        running.cancelAndJoin()
        assertTrue(queryInterrupted.await())
    }
}
