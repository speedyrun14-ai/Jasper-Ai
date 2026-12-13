package com.example.notifications

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import java.util.Collections

data class NotificationLaunchTarget(
    val userId: String,
    val conversationId: String,
    val destination: String // "chat", "agent", or "offline_ai"
)

object JasperNotificationHelper {

    const val CHANNEL_DAILY_ENGAGEMENT = "jasper_daily_suggestions"
    const val CHANNEL_RESPONSE_READY = "jasper_response_ready"
    const val CHANNEL_MODEL_DOWNLOAD = "jasper_model_download"
    const val CHANNEL_MODEL_READY = "jasper_model_ready"

    const val EXTRA_TARGET_USER_ID = "extra_jasper_target_user_id"
    const val EXTRA_CONVERSATION_ID = "extra_jasper_conversation_id"
    const val EXTRA_OPEN_DESTINATION = "extra_jasper_open_destination"
    const val ACTION_OPEN_JASPER = "com.example.action.OPEN_JASPER"

    const val DESTINATION_CHAT = "chat"
    const val DESTINATION_AGENT = "agent"
    const val DESTINATION_OFFLINE_AI = "offline_ai"

    const val JASPER_BRAND_COLOR = 0xFF131315.toInt()

    private const val DAILY_NOTIFICATION_ID = 4101
    const val MODEL_DOWNLOAD_NOTIFICATION_ID = 4201
    const val MODEL_READY_NOTIFICATION_ID = 4202
    private val notifiedResponseKeys: MutableSet<String> =
        Collections.synchronizedSet(linkedSetOf())

    @Volatile
    private var cachedLargeIconBitmap: Bitmap? = null

    fun loadJasperLargeIcon(context: Context): Bitmap? {
        val existing = cachedLargeIconBitmap
        if (existing != null && !existing.isRecycled) return existing

        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(context.resources, R.drawable.ic_jasper_logo, opts)
            val targetPx = 192
            var sampleSize = 1
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                while (opts.outWidth / sampleSize > targetPx * 2 && opts.outHeight / sampleSize > targetPx * 2) {
                    sampleSize *= 2
                }
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val src = BitmapFactory.decodeResource(context.resources, R.drawable.ic_jasper_logo, decodeOpts)
                ?: return null
            val circular = createCircularLargeIcon(src, targetPx)
            if (src != circular) {
                src.recycle()
            }
            cachedLargeIconBitmap = circular
            circular
        }.getOrNull()
    }

    private fun createCircularLargeIcon(source: Bitmap, sizePx: Int): Bitmap {
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val scale = maxOf(sizePx.toFloat() / source.width.coerceAtLeast(1), sizePx.toFloat() / source.height.coerceAtLeast(1))
        val dx = (sizePx - source.width * scale) / 2f
        val dy = (sizePx - source.height * scale) / 2f
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        shader.setLocalMatrix(matrix)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.shader = shader
        }
        val radius = sizePx / 2f
        canvas.drawCircle(radius, radius, radius, paint)
        return out
    }

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val dailyChannel = NotificationChannel(
            CHANNEL_DAILY_ENGAGEMENT,
            "Daily Suggestions",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Friendly daytime reminders from Jasper"
        }

        val responseChannel = NotificationChannel(
            CHANNEL_RESPONSE_READY,
            "Response Ready",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts when Jasper finishes a reply or task while you're away"
        }

        val downloadChannel = NotificationChannel(
            CHANNEL_MODEL_DOWNLOAD,
            "Offline AI Setup",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Background progress while preparing Jasper Offline AI"
            setShowBadge(false)
        }

        val modelReadyChannel = NotificationChannel(
            CHANNEL_MODEL_READY,
            "Offline AI Ready",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notification when Jasper Offline AI is ready to use"
        }

        manager.createNotificationChannel(dailyChannel)
        manager.createNotificationChannel(responseChannel)
        manager.createNotificationChannel(downloadChannel)
        manager.createNotificationChannel(modelReadyChannel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        val managerEnabled = runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(false)
        if (!managerEnabled) return false

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun shouldShowPermissionRationale(activity: Activity): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        return ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.POST_NOTIFICATIONS
        )
    }

    fun openAppNotificationSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = android.net.Uri.fromParts("package", context.packageName, null)
            }
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun parseLaunchTarget(intent: Intent?): NotificationLaunchTarget? {
        if (intent == null) return null
        val userId = intent.getStringExtra(EXTRA_TARGET_USER_ID).orEmpty()
        val destination = intent.getStringExtra(EXTRA_OPEN_DESTINATION).orEmpty()
        val conversationId = intent.getStringExtra(EXTRA_CONVERSATION_ID).orEmpty()
        if (userId.isBlank() && destination.isBlank() && conversationId.isBlank()) return null
        return NotificationLaunchTarget(
            userId = userId,
            conversationId = conversationId,
            destination = destination.ifBlank { DESTINATION_CHAT }
        )
    }

    fun showDailyEngagementNotification(
        context: Context,
        userId: String,
        title: String,
        body: String
    ): Boolean {
        if (!hasNotificationPermission(context)) return false
        createNotificationChannels(context)

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_JASPER
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_TARGET_USER_ID, userId)
            putExtra(EXTRA_OPEN_DESTINATION, DESTINATION_CHAT)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            DAILY_NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_DAILY_ENGAGEMENT)
            .setSmallIcon(R.drawable.ic_stat_jasper)
            .setColor(JASPER_BRAND_COLOR)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)

        loadJasperLargeIcon(context)?.let { builder.setLargeIcon(it) }

        return runCatching {
            NotificationManagerCompat.from(context).notify(DAILY_NOTIFICATION_ID, builder.build())
            true
        }.getOrDefault(false)
    }

    fun showResponseReadyNotification(
        context: Context,
        userId: String,
        conversationId: String,
        conversationTitle: String,
        previewText: String,
        destination: String,
        uniqueKey: String,
        titleOverride: String? = null
    ): Boolean {
        if (!hasNotificationPermission(context)) return false
        if (uniqueKey.isBlank()) return false

        // Prevent duplicate notifications for the exact same response
        if (!notifiedResponseKeys.add(uniqueKey)) return false
        if (notifiedResponseKeys.size > 120) {
            val first = notifiedResponseKeys.firstOrNull()
            if (first != null) notifiedResponseKeys.remove(first)
        }

        createNotificationChannels(context)

        val notificationId = responseNotificationId(conversationId.ifBlank { uniqueKey })
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_JASPER
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_TARGET_USER_ID, userId)
            putExtra(EXTRA_CONVERSATION_ID, conversationId)
            putExtra(EXTRA_OPEN_DESTINATION, destination)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cleanTitle = conversationTitle.trim()
        val body = buildString {
            if (cleanTitle.isNotBlank() && cleanTitle != "New conversation" && cleanTitle != "Conversation") {
                append(cleanTitle)
                val cleanPreview = previewText.replace(Regex("[#*_`]"), "").trim()
                if (cleanPreview.isNotBlank()) {
                    append(": ")
                    append(cleanPreview.take(90))
                }
            } else {
                val cleanPreview = previewText.replace(Regex("[#*_`]"), "").trim()
                if (cleanPreview.isNotBlank()) {
                    append(cleanPreview.take(110))
                } else {
                    append("Tap to open your conversation in Jasper.")
                }
            }
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_RESPONSE_READY)
            .setSmallIcon(R.drawable.ic_stat_jasper)
            .setColor(JASPER_BRAND_COLOR)
            .setContentTitle(titleOverride?.takeIf { it.isNotBlank() } ?: "Jasper — Your response is ready.")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)

        loadJasperLargeIcon(context)?.let { builder.setLargeIcon(it) }

        return runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
            true
        }.getOrDefault(false)
    }

    fun showModelReadyNotification(
        context: Context,
        userId: String = "",
        modelDisplayName: String = "Offline AI"
    ): Boolean {
        cancelModelDownloadNotification(context)
        if (!hasNotificationPermission(context)) return false
        createNotificationChannels(context)

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_JASPER
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (userId.isNotBlank()) {
                putExtra(EXTRA_TARGET_USER_ID, userId)
            }
            putExtra(EXTRA_OPEN_DESTINATION, DESTINATION_OFFLINE_AI)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            MODEL_READY_NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = "$modelDisplayName is verified and ready. Jasper will now reply automatically even without internet."
        val builder = NotificationCompat.Builder(context, CHANNEL_MODEL_READY)
            .setSmallIcon(R.drawable.ic_stat_jasper)
            .setColor(JASPER_BRAND_COLOR)
            .setContentTitle("Jasper Offline AI Ready")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)

        loadJasperLargeIcon(context)?.let { builder.setLargeIcon(it) }

        return runCatching {
            NotificationManagerCompat.from(context).notify(MODEL_READY_NOTIFICATION_ID, builder.build())
            true
        }.getOrDefault(false)
    }

    fun cancelModelDownloadNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(MODEL_DOWNLOAD_NOTIFICATION_ID)
        }
    }

    fun cancelResponseReadyNotification(context: Context, conversationOrRunId: String) {
        if (conversationOrRunId.isBlank()) return
        runCatching {
            NotificationManagerCompat.from(context)
                .cancel(responseNotificationId(conversationOrRunId))
        }
    }

    fun cancelDailyEngagementNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(DAILY_NOTIFICATION_ID)
        }
    }

    fun buildModelDownloadNotification(
        context: Context,
        progressPercent: Int,
        downloadedMb: Long,
        totalMb: Long,
        speedMbPerSec: Float,
        statusOverride: String? = null,
        indeterminate: Boolean = false,
        modelDisplayName: String = "Offline AI"
    ): android.app.Notification {
        createNotificationChannels(context)
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_JASPER
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DESTINATION, DESTINATION_OFFLINE_AI)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            MODEL_DOWNLOAD_NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = statusOverride ?: buildString {
            append("${progressPercent.coerceIn(0, 100)}%")
            if (totalMb > 0L) {
                append(" • ${downloadedMb}/${totalMb} MB")
            }
            if (speedMbPerSec >= 0.05f) {
                append(String.format(java.util.Locale.US, " • %.1f MB/s", speedMbPerSec))
            }
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_MODEL_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_stat_jasper)
            .setColor(JASPER_BRAND_COLOR)
            .setContentTitle("Preparing $modelDisplayName")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, progressPercent.coerceIn(0, 100), indeterminate)
            .setContentIntent(pendingIntent)

        loadJasperLargeIcon(context)?.let { builder.setLargeIcon(it) }

        return builder.build()
    }

    private fun responseNotificationId(key: String): Int {
        return 5000 + (key.hashCode() and 0x7FFF)
    }
}
