package eu.kanade.tachiyomi.ui.category.biometric

import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

data class TimeRange(private val startTime: Duration, private val endTime: Duration) {
    override fun toString(): String {
        val startHour = startTime.inWholeHours
        val startMinute = (startTime - startHour.hours).inWholeMinutes
        val endHour = endTime.inWholeHours
        val endMinute = (endTime - endHour.hours).inWholeMinutes
        return String.format("%02d:%02d - %02d:%02d", startHour, startMinute, endHour, endMinute)
    }

    operator fun contains(other: Duration): Boolean {
        return other in startTime..endTime
    }

    companion object {
        fun fromPreferenceString(timeRange: String): TimeRange? {
            val index = timeRange.indexOf(',')
            return if (index != -1) {
                TimeRange(
                    timeRange.substring(0, index).toDoubleOrNull()?.minutes ?: return null,
                    timeRange.substring(index + 1).toDoubleOrNull()?.minutes ?: return null,
                )
            } else {
                return null
            }
        }
    }
}
