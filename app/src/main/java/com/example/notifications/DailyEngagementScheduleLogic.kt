package com.example.notifications

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs

data class EngagementMessageSelection(
    val index: Int,
    val title: String,
    val body: String
)

object DailyEngagementScheduleLogic {

    const val DAY_START_MINUTES = 9 * 60           // 09:00 local time
    const val DAY_END_MINUTES = 20 * 60 + 30       // 20:30 local time (no nighttime notifications)
    const val MAX_DAILY_NOTIFICATIONS = 4
    const val MIN_SPACING_MILLIS = 150L * 60L * 1000L // 2.5 hours minimum gap between reminders
    const val MIN_LEAD_MILLIS = 15L * 60L * 1000L     // Never schedule in the past or immediate burst

    // Four naturally spaced daytime slots (~09:40, ~12:50, ~16:15, ~19:10)
    private val baseDaySlotsMinutes = listOf(
        9 * 60 + 40,
        12 * 60 + 50,
        16 * 60 + 15,
        19 * 60 + 10
    )

    val engagementMessages = listOf(
        "It's a good time to explore something new with Jasper.",
        "Have a question? Jasper is ready to help.",
        "Take a moment to discover something useful today.",
        "Need help with anything? Open Jasper whenever you need it.",
        "Got a question, draft, or idea in mind? Let's work through it.",
        "Curious about something today? Ask Jasper for a clear overview.",
        "Organize notes, summarize a file, or explore a topic with Jasper.",
        "Whenever you're ready for a quick answer or brainstorming, Jasper is here."
    )

    fun formatDateKey(
        timeMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = timeMillis }
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        return "%04d-%02d-%02d".format(year, month, day)
    }

    fun isDaytime(
        timeMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = timeMillis }
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return minuteOfDay in DAY_START_MINUTES..DAY_END_MINUTES
    }

    fun shouldSendNow(
        nowMillis: Long,
        lastSentAtMillis: Long,
        dailySentDateKey: String,
        dailySentCount: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        if (!isDaytime(nowMillis, timeZone)) return false

        val todayKey = formatDateKey(nowMillis, timeZone)
        val countToday = if (dailySentDateKey == todayKey) dailySentCount else 0
        if (countToday >= MAX_DAILY_NOTIFICATIONS) return false

        if (lastSentAtMillis > 0L) {
            val elapsed = nowMillis - lastSentAtMillis
            if (elapsed < MIN_SPACING_MILLIS) return false
        }
        return true
    }

    /**
     * Computes a strictly future delay (in milliseconds) to the next valid daytime slot.
     * Respects:
     * - Never schedules in the past (>= MIN_LEAD_MILLIS)
     * - Never schedules during nighttime (20:31 - 08:59)
     * - Enforces MIN_SPACING_MILLIS after the last delivered reminder
     * - Caps at MAX_DAILY_NOTIFICATIONS (4) per local calendar day
     */
    fun computeNextDelayMillis(
        nowMillis: Long,
        lastSentAtMillis: Long,
        dailySentDateKey: String,
        dailySentCount: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val earliestAllowedMillis = maxOf(
            nowMillis + MIN_LEAD_MILLIS,
            if (lastSentAtMillis > 0L) lastSentAtMillis + MIN_SPACING_MILLIS else 0L
        )
        val todayKey = formatDateKey(nowMillis, timeZone)
        val countToday = if (dailySentDateKey == todayKey) dailySentCount else 0

        val startDayOffset = if (countToday >= MAX_DAILY_NOTIFICATIONS) 1 else 0

        for (dayOffset in startDayOffset..2) {
            val baseCal = Calendar.getInstance(timeZone).apply {
                timeInMillis = nowMillis
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                add(Calendar.DAY_OF_YEAR, dayOffset)
            }
            val daySeed = baseCal.get(Calendar.YEAR) * 1000 + baseCal.get(Calendar.DAY_OF_YEAR)

            for ((slotIdx, baseMinute) in baseDaySlotsMinutes.withIndex()) {
                // Small deterministic variation (-8..+8 minutes) so reminders feel natural
                val jitter = ((abs(daySeed * 31 + slotIdx * 17) % 17) - 8)
                val targetMinute = (baseMinute + jitter).coerceIn(DAY_START_MINUTES + 5, DAY_END_MINUTES - 10)

                val candidateCal = (baseCal.clone() as Calendar).apply {
                    set(Calendar.HOUR_OF_DAY, targetMinute / 60)
                    set(Calendar.MINUTE, targetMinute % 60)
                }
                val candidateMillis = candidateCal.timeInMillis
                if (candidateMillis >= earliestAllowedMillis) {
                    return (candidateMillis - nowMillis).coerceAtLeast(MIN_LEAD_MILLIS)
                }
            }
        }

        // Safe fallback: tomorrow morning slot
        return 12L * 60L * 60L * 1000L
    }

    fun pickNextMessage(
        lastIndex: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): EngagementMessageSelection {
        val total = engagementMessages.size
        val nextIndex = if (lastIndex in 0 until total) {
            (lastIndex + 1) % total
        } else {
            abs((nowMillis / 60_000L).toInt()) % total
        }
        return EngagementMessageSelection(
            index = nextIndex,
            title = "Jasper",
            body = engagementMessages[nextIndex]
        )
    }
}
