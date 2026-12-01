package com.example.notifications

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.local.NotificationPreferences
import java.util.concurrent.TimeUnit

object DailyNotificationScheduler {

    private const val UNIQUE_NEXT_WORK = "jasper_daily_engagement_next"
    private const val UNIQUE_PERIODIC_BACKUP_WORK = "jasper_daily_engagement_periodic"

    fun syncSchedule(
        context: Context,
        userId: String?,
        prefs: NotificationPreferences,
        forceReschedule: Boolean = false
    ) {
        if (userId.isNullOrBlank() ||
            !prefs.notificationsEnabled ||
            !prefs.dailyEngagementEnabled ||
            !JasperNotificationHelper.hasNotificationPermission(context)
        ) {
            cancelDailyEngagement(context)
            return
        }

        val now = System.currentTimeMillis()
        val nextDelay = DailyEngagementScheduleLogic.computeNextDelayMillis(
            nowMillis = now,
            lastSentAtMillis = prefs.lastEngagementSentAtMillis,
            dailySentDateKey = prefs.dailySentDateKey,
            dailySentCount = prefs.dailySentCount
        )
        enqueueNextOneTime(
            context = context,
            delayMillis = nextDelay,
            replaceExisting = forceReschedule
        )
        ensurePeriodicBackup(context)
    }

    internal fun enqueueNextOneTime(
        context: Context,
        delayMillis: Long,
        replaceExisting: Boolean
    ) {
        val safeDelay = delayMillis.coerceAtLeast(DailyEngagementScheduleLogic.MIN_LEAD_MILLIS)
        val request = OneTimeWorkRequestBuilder<DailyEngagementWorker>()
            .setInitialDelay(safeDelay, TimeUnit.MILLISECONDS)
            .addTag(UNIQUE_NEXT_WORK)
            .build()

        runCatching {
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_NEXT_WORK,
                if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request
            )
        }
    }

    private fun ensurePeriodicBackup(context: Context) {
        val request = PeriodicWorkRequestBuilder<DailyEngagementWorker>(
            6, TimeUnit.HOURS,
            30, TimeUnit.MINUTES
        )
            .setInitialDelay(6, TimeUnit.HOURS)
            .addTag(UNIQUE_PERIODIC_BACKUP_WORK)
            .build()

        runCatching {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_BACKUP_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }

    fun cancelDailyEngagement(context: Context) {
        runCatching {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(UNIQUE_NEXT_WORK)
            wm.cancelUniqueWork(UNIQUE_PERIODIC_BACKUP_WORK)
        }
        JasperNotificationHelper.cancelDailyEngagementNotification(context)
    }
}
