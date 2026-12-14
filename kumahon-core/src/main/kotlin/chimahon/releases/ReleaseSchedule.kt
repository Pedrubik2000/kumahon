package chimahon.releases

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@Serializable
data class RunLog(val fullAt: Long? = null, val dailyAt: Long? = null, val seen: String? = null, val failedAt: Long? = null, val failures: Int = 0) {
    val seenDay: LocalDate? get() = seen?.let { LocalDate.parse(it) }
}

object ReleaseSchedule {
    const val DAILY_HOUR = 9
    const val WEEKLY_DAYS = 7L

    val BACKOFF_HOURS = listOf(1L, 2L, 4L)

    fun due(log: RunLog, now: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()): String? {
        val at = now.atZone(zone).toInstant()
        val failed = log.failedAt?.takeIf { log.failures > 0 }?.let { Instant.ofEpochMilli(it) }
        if (failed != null) {
            val until = BACKOFF_HOURS.getOrNull(log.failures - 1)?.let { failed.plus(Duration.ofHours(it)) }
                ?: failed.atZone(zone).toLocalDate().let { d -> (if (failed.atZone(zone).hour >= DAILY_HOUR) d.plusDays(1) else d).atTime(DAILY_HOUR, 0).atZone(zone).toInstant() }
            if (at.isBefore(until)) return null
        }
        val full = log.fullAt?.let { Instant.ofEpochMilli(it) }
        if (full == null || Duration.between(full, at).toDays() >= WEEKLY_DAYS) return "weekly"
        val daily = log.dailyAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        if (now.hour >= DAILY_HOUR && (daily == null || daily.isBefore(now.toLocalDate()))) return "daily"
        return null
    }
}

class RunLogStore(private val file: File, private val now: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true }
    private var readOnly = false
    private var log = load()

    private fun load(): RunLog {
        if (!file.exists()) return RunLog()
        return try {
            json.decodeFromString<RunLog>(file.readText())
        } catch (e: SerializationException) {
            if (!file.renameTo(File(file.path + ".bad-" + now()))) readOnly = true
            RunLog()
        } catch (e: IOException) {
            readOnly = true
            RunLog()
        }
    }

    @Synchronized fun get(): RunLog = log

    @Synchronized fun update(change: (RunLog) -> RunLog): RunLog {
        val next = change(log)
        log = next
        if (readOnly) return next
        file.parentFile?.mkdirs()
        val part = File(file.path + ".part")
        part.writeText(json.encodeToString(RunLog.serializer(), next))
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        return next
    }
}
