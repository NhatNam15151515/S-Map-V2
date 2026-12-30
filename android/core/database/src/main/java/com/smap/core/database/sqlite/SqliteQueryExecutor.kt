package com.smap.core.database.sqlite

import androidx.core.os.CancellationSignal
import androidx.core.os.OperationCanceledException
import io.requery.android.database.sqlite.SQLiteDatabase
import java.io.Closeable
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

object SqliteQueryCancellation {
    private val activeSignal = ThreadLocal<CancellationSignal?>()

    fun currentSignal(): CancellationSignal? = activeSignal.get()

    suspend fun <T> withCancellableSqlite(
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        block: suspend () -> T
    ): T = coroutineScope {
        val signal = CancellationSignal()
        suspendCancellableCoroutine { continuation ->
            launch(dispatcher + activeSignal.asContextElement(signal)) {
                continuation.resumeWith(runCatching { execute(block) })
            }
            continuation.invokeOnCancellation { signal.cancel() }
        }
    }

    private suspend fun <T> execute(block: suspend () -> T): T = try {
        block()
    } catch (canceled: OperationCanceledException) {
        throw CancellationException("SQLite query cancelled", canceled)
    } catch (canceled: android.os.OperationCanceledException) {
        throw CancellationException("SQLite query cancelled", canceled)
    }
}

interface SqliteRow {
    fun getString(index: Int): String?
    fun getDouble(index: Int): Double
    fun getInt(index: Int): Int
    fun getLong(index: Int): Long
    fun isNull(index: Int): Boolean
}

interface SqliteQueryExecutor : Closeable {
    fun isAvailable(): Boolean
    fun <T> query(sql: String, args: Array<String> = emptyArray(), mapper: (SqliteRow) -> T): List<T>
    fun tableExists(tableName: String): Boolean
}

/**
 * Production Android executor backed by bundled `io.requery:sqlite-android`,
 * guaranteeing full FTS5 and R*Tree support on every Android OEM device.
 */
class RequerySqliteQueryExecutor(
    private val dbFile: File
) : SqliteQueryExecutor {
    private var database: SQLiteDatabase? = null

    override fun isAvailable(): Boolean = dbFile.exists() && dbFile.length() > 0L

    @Synchronized
    private fun openReadOnly(): SQLiteDatabase? {
        if (!isAvailable()) return null
        val existing = database
        if (existing != null && existing.isOpen) return existing
        val opened = SQLiteDatabase.openDatabase(
            dbFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
        database = opened
        return opened
    }

    override fun <T> query(sql: String, args: Array<String>, mapper: (SqliteRow) -> T): List<T> {
        val signal = SqliteQueryCancellation.currentSignal()
        signal?.throwIfCanceled()
        val db = openReadOnly() ?: return emptyList()
        val out = mutableListOf<T>()
        db.rawQuery(sql, args, signal).use { cursor ->
            val row = CursorSqliteRow(cursor)
            while (cursor.moveToNext()) {
                signal?.throwIfCanceled()
                out.add(mapper(row))
            }
        }
        return out
    }

    override fun tableExists(tableName: String): Boolean = query(
        sql = "SELECT 1 FROM sqlite_master WHERE type='table' AND name=? LIMIT 1",
        args = arrayOf(tableName)
    ) { true }.isNotEmpty()

    @Synchronized
    override fun close() {
        database?.close()
        database = null
    }
}

private class CursorSqliteRow(
    private val cursor: android.database.Cursor
) : SqliteRow {
    override fun getString(index: Int): String? = if (cursor.isNull(index)) null else cursor.getString(index)
    override fun getDouble(index: Int): Double = cursor.getDouble(index)
    override fun getInt(index: Int): Int = cursor.getInt(index)
    override fun getLong(index: Int): Long = cursor.getLong(index)
    override fun isNull(index: Int): Boolean = cursor.isNull(index)
}
