package com.example.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.JasperApplication
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

class DailyEngagementWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val uid = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
        if (uid.isNullOrBlank()) {
            DailyNotificationScheduler.cancelDailyEngagement(applicationContext)
            return Result.success()
        }

        val app = applicationContext as? JasperApplication ?: return Result.success()
        val prefs = app.preferencesDataStore.getNotificationPreferencesOnce(uid)

        if (!prefs.notificationsEnabled || !prefs.dailyEngagementEnabled) {
            DailyNotificationScheduler.cancelDailyEngagement(applicationContext)
            return Result.success()
        }

        if (!JasperNotificationHelper.hasNotificationPermission(applicationContext)) {
            return Result.success()
        }

        val now = System.currentTimeMillis()
        val shouldSend = DailyEngagementScheduleLogic.shouldSendNow(
            nowMillis = now,
            lastSentAtMillis = prefs.lastEngagementSentAtMillis,
            dailySentDateKey = prefs.dailySentDateKey,
            dailySentCount = prefs.dailySentCount
        )

        var updatedLastSent = prefs.lastEngagementSentAtMillis
        var updatedDateKey = prefs.dailySentDateKey
        var updatedCount = prefs.dailySentCount

        if (shouldSend) {
            val selection = DailyEngagementScheduleLogic.pickNextMessage(
                lastIndex = prefs.lastEngagementIndex,
                nowMillis = now
            )
            val posted = JasperNotificationHelper.showDailyEngagementNotification(
                context = applicationContext,
                userId = uid,
                title = selection.title,
                body = selection.body
            )
            if (posted) {
                val todayKey = DailyEngagementScheduleLogic.formatDateKey(now)
                app.preferencesDataStore.recordEngagementNotificationSent(
                    userId = uid,
                    messageIndex = selection.index,
                    sentAtMillis = now,
                    dateKey = todayKey
                )
                updatedCount = if (prefs.dailySentDateKey == todayKey) prefs.dailySentCount + 1 else 1
                updatedDateKey = todayKey
                updatedLastSent = now
            }
        }

        // Schedule the next upcoming daytime reminder
        val nextDelay = DailyEngagementScheduleLogic.computeNextDelayMillis(
            nowMillis = now,
            lastSentAtMillis = updatedLastSent,
            dailySentDateKey = updatedDateKey,
            dailySentCount = updatedCount
        )
        DailyNotificationScheduler.enqueueNextOneTime(
            context = applicationContext,
            delayMillis = nextDelay,
            replaceExisting = true
        )

        return Result.success()
    }
}
