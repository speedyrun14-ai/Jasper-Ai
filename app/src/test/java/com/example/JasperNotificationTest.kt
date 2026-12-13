package com.example

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.notifications.DailyEngagementScheduleLogic
import com.example.notifications.JasperNotificationHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class JasperNotificationTest {

    private lateinit var context: Context
    private val utc = TimeZone.getTimeZone("UTC")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun utcTime(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance(utc).apply {
            set(year, month - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun `daytime window excludes nighttime and permits daytime hours`() {
        assertFalse(DailyEngagementScheduleLogic.isDaytime(utcTime(2026, 12, 1, 2, 15), utc))
        assertFalse(DailyEngagementScheduleLogic.isDaytime(utcTime(2026, 12, 1, 8, 55), utc))
        assertFalse(DailyEngagementScheduleLogic.isDaytime(utcTime(2026, 12, 1, 21, 0), utc))
        assertFalse(DailyEngagementScheduleLogic.isDaytime(utcTime(2026, 12, 1, 23, 45), utc))

        assertTrue(DailyEngagementScheduleLogic.isDaytime(utcTime(2026, 12, 1, 9, 0), utc))
        assertTrue(DailyEngagementScheduleLogic.isDaytime(utcTime(2026, 12, 1, 13, 30), utc))
        assertTrue(DailyEngagementScheduleLogic.isDaytime(utcTime(2026, 12, 1, 20, 30), utc))
    }

    @Test
    fun `shouldSendNow enforces nighttime quiet hours, spacing, and daily limit`() {
        val midday = utcTime(2026, 12, 1, 13, 0)
        val todayKey = DailyEngagementScheduleLogic.formatDateKey(midday, utc)

        // Allowed when never sent today
        assertTrue(
            DailyEngagementScheduleLogic.shouldSendNow(
                nowMillis = midday,
                lastSentAtMillis = 0L,
                dailySentDateKey = "",
                dailySentCount = 0,
                timeZone = utc
            )
        )

        // Blocked if sent 1 hour ago (< 2.5h minimum spacing)
        assertFalse(
            DailyEngagementScheduleLogic.shouldSendNow(
                nowMillis = midday,
                lastSentAtMillis = midday - 60 * 60 * 1000L,
                dailySentDateKey = todayKey,
                dailySentCount = 1,
                timeZone = utc
            )
        )

        // Blocked if daily cap (4) already reached today
        assertFalse(
            DailyEngagementScheduleLogic.shouldSendNow(
                nowMillis = midday,
                lastSentAtMillis = midday - 4 * 60 * 60 * 1000L,
                dailySentDateKey = todayKey,
                dailySentCount = 4,
                timeZone = utc
            )
        )

        // Blocked at night even if 0 sent today
        assertFalse(
            DailyEngagementScheduleLogic.shouldSendNow(
                nowMillis = utcTime(2026, 12, 1, 22, 30),
                lastSentAtMillis = 0L,
                dailySentDateKey = "",
                dailySentCount = 0,
                timeZone = utc
            )
        )
    }

    @Test
    fun `computeNextDelayMillis never schedules in the past and lands inside daytime`() {
        // Test late night: should schedule next morning around 09:30-09:50 UTC
        val lateNight = utcTime(2026, 12, 1, 23, 15)
        val nightDelay = DailyEngagementScheduleLogic.computeNextDelayMillis(
            nowMillis = lateNight,
            lastSentAtMillis = 0L,
            dailySentDateKey = "",
            dailySentCount = 0,
            timeZone = utc
        )
        assertTrue(nightDelay >= DailyEngagementScheduleLogic.MIN_LEAD_MILLIS)
        assertTrue(DailyEngagementScheduleLogic.isDaytime(lateNight + nightDelay, utc))

        // Test morning right after sending one reminder: next slot respects >= 2.5h spacing
        val morning = utcTime(2026, 12, 1, 9, 45)
        val todayKey = DailyEngagementScheduleLogic.formatDateKey(morning, utc)
        val nextDelay = DailyEngagementScheduleLogic.computeNextDelayMillis(
            nowMillis = morning,
            lastSentAtMillis = morning,
            dailySentDateKey = todayKey,
            dailySentCount = 1,
            timeZone = utc
        )
        assertTrue(nextDelay >= DailyEngagementScheduleLogic.MIN_SPACING_MILLIS)
        assertTrue(DailyEngagementScheduleLogic.isDaytime(morning + nextDelay, utc))
    }

    @Test
    fun `pickNextMessage rotates cleanly without immediate repetition`() {
        var lastIndex = -1
        val seen = mutableListOf<Int>()
        repeat(DailyEngagementScheduleLogic.engagementMessages.size) { step ->
            val selection = DailyEngagementScheduleLogic.pickNextMessage(lastIndex, nowMillis = 1000L + step)
            assertNotEquals(lastIndex, selection.index)
            assertTrue(selection.body.isNotBlank())
            seen.add(selection.index)
            lastIndex = selection.index
        }
        assertEquals(DailyEngagementScheduleLogic.engagementMessages.size, seen.distinct().size)
    }

    @Test
    fun `notification helper creates channels, enforces permissions, and deduplicates response alerts`() {
        val app = context as Application
        val shadowApp = Shadows.shadowOf(app)
        val manager = context.getSystemService(NotificationManager::class.java)

        JasperNotificationHelper.createNotificationChannels(context)
        assertNotNull(manager.getNotificationChannel(JasperNotificationHelper.CHANNEL_DAILY_ENGAGEMENT))
        assertNotNull(manager.getNotificationChannel(JasperNotificationHelper.CHANNEL_RESPONSE_READY))

        // Permission denied by default on API 36 in Robolectric
        shadowApp.denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(JasperNotificationHelper.hasNotificationPermission(context))
        assertFalse(
            JasperNotificationHelper.showResponseReadyNotification(
                context = context,
                userId = "u1",
                conversationId = "c1",
                conversationTitle = "Quantum Notes",
                previewText = "Here is the summary.",
                destination = JasperNotificationHelper.DESTINATION_CHAT,
                uniqueKey = "msg_denied_1"
            )
        )

        // Grant permission and verify notification posts once and deduplicates repeat calls
        shadowApp.grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(JasperNotificationHelper.hasNotificationPermission(context))

        val firstPost = JasperNotificationHelper.showResponseReadyNotification(
            context = context,
            userId = "u1",
            conversationId = "c1",
            conversationTitle = "Quantum Notes",
            previewText = "Here is the summary.",
            destination = JasperNotificationHelper.DESTINATION_CHAT,
            uniqueKey = "msg_unique_1"
        )
        val duplicatePost = JasperNotificationHelper.showResponseReadyNotification(
            context = context,
            userId = "u1",
            conversationId = "c1",
            conversationTitle = "Quantum Notes",
            previewText = "Here is the summary.",
            destination = JasperNotificationHelper.DESTINATION_CHAT,
            uniqueKey = "msg_unique_1"
        )

        assertTrue(firstPost)
        assertFalse(duplicatePost)
    }

    @Test
    fun `parseLaunchTarget preserves account and conversation context`() {
        val intent = Intent(JasperNotificationHelper.ACTION_OPEN_JASPER).apply {
            putExtra(JasperNotificationHelper.EXTRA_TARGET_USER_ID, "user_xyz")
            putExtra(JasperNotificationHelper.EXTRA_CONVERSATION_ID, "conv_42")
            putExtra(JasperNotificationHelper.EXTRA_OPEN_DESTINATION, JasperNotificationHelper.DESTINATION_CHAT)
        }
        val parsed = JasperNotificationHelper.parseLaunchTarget(intent)
        assertNotNull(parsed)
        assertEquals("user_xyz", parsed?.userId)
        assertEquals("conv_42", parsed?.conversationId)
        assertEquals(JasperNotificationHelper.DESTINATION_CHAT, parsed?.destination)
    }

    @Test
    fun `all jasper notifications use ic_stat_jasper small icon, brand color, large logo, and post offline ai ready alert`() {
        val app = context as Application
        val shadowApp = Shadows.shadowOf(app)
        shadowApp.grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = context.getSystemService(NotificationManager::class.java)
        val shadowNotificationManager = Shadows.shadowOf(manager)

        JasperNotificationHelper.createNotificationChannels(context)
        assertNotNull(manager.getNotificationChannel(JasperNotificationHelper.CHANNEL_MODEL_READY))
        assertNotNull(manager.getNotificationChannel(JasperNotificationHelper.CHANNEL_MODEL_DOWNLOAD))

        val downloadNotification = JasperNotificationHelper.buildModelDownloadNotification(
            context = context,
            progressPercent = 42,
            downloadedMb = 514L,
            totalMb = 1223L,
            speedMbPerSec = 6.4f
        )
        assertEquals(R.drawable.ic_stat_jasper, downloadNotification.smallIcon.resId)
        assertEquals(JasperNotificationHelper.JASPER_BRAND_COLOR, downloadNotification.color)
        assertNotNull(downloadNotification.getLargeIcon())

        val readyPosted = JasperNotificationHelper.showModelReadyNotification(context, userId = "u1")
        assertTrue(readyPosted)
        val postedReady = shadowNotificationManager.getNotification(JasperNotificationHelper.MODEL_READY_NOTIFICATION_ID)
        assertNotNull(postedReady)
        assertEquals(R.drawable.ic_stat_jasper, postedReady.smallIcon.resId)
        assertEquals(JasperNotificationHelper.JASPER_BRAND_COLOR, postedReady.color)
        assertNotNull(postedReady.getLargeIcon())

        val readyLaunch = Shadows.shadowOf(postedReady.contentIntent).savedIntent
        val parsedTarget = JasperNotificationHelper.parseLaunchTarget(readyLaunch)
        assertEquals(JasperNotificationHelper.DESTINATION_OFFLINE_AI, parsedTarget?.destination)
    }
}
