package com.familyconnect.app.core.location

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class SendLogEntry(
    val shareId: String,
    val seq: Int,
    val sentAt: Instant,
    val intervalSeconds: Long,
    val reason: String,
    val speedMps: Float?,
    val batteryPct: Int?,
    val accuracyM: Float?,
)

internal data class SendStats(val sends: Int, val baseline: Int)

internal val BASELINE_INTERVAL: Duration = Duration.ofSeconds(30)

internal fun sendStats(entries: List<SendLogEntry>, shareId: String): SendStats? {
    val sent = entries.filter { it.shareId == shareId }.distinctBy { it.seq }
    if (sent.isEmpty()) return null
    val span = Duration.between(sent.minOf { it.sentAt }, sent.maxOf { it.sentAt })
    return SendStats(sent.size, (span.seconds / BASELINE_INTERVAL.seconds + 1).toInt())
}

internal interface UpdateSendLog {
    fun entries(): Flow<List<SendLogEntry>>
    suspend fun record(entry: SendLogEntry)

    object None : UpdateSendLog {
        override fun entries(): Flow<List<SendLogEntry>> = flow { emit(emptyList()) }
        override suspend fun record(entry: SendLogEntry) = Unit
    }
}

@Singleton
internal class FileUpdateSendLog(
    private val file: File,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val report: (String) -> Unit = {},
) : UpdateSendLog {
    @Inject constructor(@ApplicationContext context: Context) : this(
        File(context.noBackupFilesDir, "f29/send-log.csv"),
        report = { Log.i(TAG, it) },
    )

    private val lock = Mutex()
    private val cache = MutableStateFlow<List<SendLogEntry>?>(null)
    private var needsRewrite = false

    override fun entries(): Flow<List<SendLogEntry>> = flow {
        loaded()
        emitAll(cache.filterNotNull())
    }.flowOn(io)

    override suspend fun record(entry: SendLogEntry) = withContext(io) {
        val stats = lock.withLock {
            val current = loadLocked()
            val updated = (current + entry).takeLast(MAX_ROWS)
            if (needsRewrite || !file.exists() || file.length() == 0L || updated.size <= current.size) {
                file.parentFile?.mkdirs()
                file.writeText((listOf(HEADER) + updated.map { it.toCsv() }).joinToString("\n", postfix = "\n"))
            } else {
                file.appendText(entry.toCsv() + "\n")
            }
            needsRewrite = false
            cache.value = updated
            sendStats(updated, entry.shareId)
        }
        report(
            "send share=${entry.shareId.take(8)} seq=${entry.seq} next=${entry.intervalSeconds}s " +
                "reason=${entry.reason} sends=${stats?.sends} baseline30s=${stats?.baseline}",
        )
    }

    private suspend fun loaded(): List<SendLogEntry> = lock.withLock { loadLocked() }

    private fun loadLocked(): List<SendLogEntry> = cache.value ?: read().also { cache.value = it }

    private fun read(): List<SendLogEntry> = try {
        if (file.exists()) {
            val text = file.readText()
            val lines = text.lines().filter { it.isNotEmpty() }
            val rows = lines.mapNotNull(::parse)
            needsRewrite = text.isNotEmpty() && (!text.endsWith("\n") || lines.firstOrNull() != HEADER || rows.size != lines.size - 1)
            rows.takeLast(MAX_ROWS)
        } else {
            emptyList()
        }
    } catch (_: IOException) {
        emptyList()
    }

    private fun SendLogEntry.toCsv() = listOf(
        shareId, seq, sentAt, intervalSeconds, reason, speedMps ?: "", batteryPct ?: "", accuracyM ?: "",
    ).joinToString(",")

    private fun parse(line: String): SendLogEntry? {
        val cells = line.split(",")
        if (cells.size != HEADER.split(",").size) return null
        return try {
            SendLogEntry(
                shareId = cells[0].takeIf { it.isNotBlank() } ?: return null,
                seq = cells[1].toInt(),
                sentAt = Instant.parse(cells[2]),
                intervalSeconds = cells[3].toLong(),
                reason = cells[4],
                speedMps = cells[5].toFloatOrNull(),
                batteryPct = cells[6].toIntOrNull(),
                accuracyM = cells[7].toFloatOrNull(),
            )
        } catch (_: NumberFormatException) {
            null
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private companion object {
        const val TAG = "F29"
        const val MAX_ROWS = 2_000
        const val HEADER = "shareId,seq,sentAt,intervalSeconds,reason,speedMps,batteryPct,accuracyM"
    }
}
