package com.example.intelligence

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.JasperApplication
import com.example.core.DeviceCapabilityChecker
import com.example.notifications.JasperNotificationHelper
import kotlinx.coroutines.CancellationException

class QwenModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? JasperApplication
            ?: return Result.failure(workDataOf(KEY_ERROR to "Application context unavailable."))
        val manager = app.localModelManager
        val prefs = app.preferencesDataStore.getDeviceQwenDownloadPrefsOnce()

        if (prefs.pausedByUser) {
            return Result.success()
        }

        val caps = DeviceCapabilityChecker.inspect(applicationContext)
        val requestedModelId = inputData.getString(KEY_MODEL_ID).orEmpty()
        val targetSpec = requestedModelId
            .takeIf { it.isNotBlank() }
            ?.let { manager.findCatalogSpec(it) }
            ?: manager.resolveTargetModelSpec(caps, prefs)

        if (manager.getReadyModel(targetSpec.modelId) != null) {
            return Result.success()
        }

        val fit = DeviceCapabilityChecker.assessModelCompatibility(
            report = caps,
            modelSizeMb = targetSpec.sizeMb,
            minRamMb = targetSpec.minRamMb,
            modelDisplayName = targetSpec.displayName
        )
        if (!fit.canDownload) {
            app.preferencesDataStore.updateDeviceQwenDownloadPrefs {
                it.copy(
                    selectedModelId = targetSpec.modelId,
                    status = ModelDownloadState.INCOMPATIBLE.wireValue,
                    lastError = fit.reason
                )
            }
            return Result.failure(workDataOf(KEY_ERROR to fit.reason))
        }

        val initialPartBytes = manager.partFileBytes(targetSpec.modelId)
        val initialPercent = if (targetSpec.expectedSizeBytes > 0L && initialPartBytes > 0L) {
            ((initialPartBytes * 100L) / targetSpec.expectedSizeBytes).toInt().coerceIn(0, 99)
        } else 0
        val initialDownloadedMb = initialPartBytes / (1024L * 1024L)
        updateForegroundProgress(
            percent = initialPercent,
            downloadedMb = initialDownloadedMb,
            totalMb = targetSpec.sizeMb,
            speedMbPerSec = 0f,
            statusOverride = if (initialPartBytes > 0L) {
                "Resuming offline assistant download ($initialPercent%)..."
            } else {
                "Starting offline assistant download..."
            },
            indeterminate = initialPartBytes <= 0L,
            modelDisplayName = targetSpec.displayName
        )
        runCatching {
            setProgress(
                workDataOf(
                    KEY_PERCENT to initialPercent,
                    KEY_BYTES_DOWNLOADED to initialPartBytes,
                    KEY_TOTAL_BYTES to targetSpec.expectedSizeBytes,
                    KEY_STATE to ModelDownloadState.DOWNLOADING.wireValue,
                    KEY_MODEL_ID to targetSpec.modelId
                )
            )
        }

        var lastNotifMs = 0L
        val downloadResult = manager.downloadModel(
            userId = LocalModelManager.DEVICE_SHARED_USER_ID,
            spec = targetSpec,
            capabilities = caps,
            onProgress = { progress ->
                val now = System.currentTimeMillis()
                if (lastNotifMs == 0L || now - lastNotifMs >= 650L || progress.state != ModelDownloadState.DOWNLOADING) {
                    lastNotifMs = now
                    val statusOverride = when (progress.state) {
                        ModelDownloadState.VERIFYING -> "Verifying offline files..."
                        ModelDownloadState.VALIDATING -> "Preparing offline assistant..."
                        else -> null
                    }
                    updateForegroundProgress(
                        percent = progress.percent,
                        downloadedMb = progress.downloadedMb,
                        totalMb = progress.totalMb,
                        speedMbPerSec = progress.speedMbPerSec,
                        statusOverride = statusOverride,
                        indeterminate = progress.state != ModelDownloadState.DOWNLOADING,
                        modelDisplayName = targetSpec.displayName
                    )
                    setProgress(
                        workDataOf(
                            KEY_PERCENT to progress.percent,
                            KEY_BYTES_DOWNLOADED to progress.bytesDownloaded,
                            KEY_TOTAL_BYTES to progress.totalBytes,
                            KEY_STATE to progress.state.wireValue,
                            KEY_MODEL_ID to targetSpec.modelId
                        )
                    )
                }
            }
        )

        return downloadResult.fold(
            onSuccess = { installed ->
                JasperNotificationHelper.showModelReadyNotification(
                    context = applicationContext,
                    modelDisplayName = installed.displayName
                )
                Result.success(
                    workDataOf(
                        KEY_STATE to ModelDownloadState.READY.wireValue,
                        KEY_MODEL_ID to installed.modelId
                    )
                )
            },
            onFailure = { error ->
                JasperNotificationHelper.cancelModelDownloadNotification(applicationContext)
                if (error is CancellationException || isStopped) {
                    Result.success()
                } else {
                    Log.w(TAG, "${targetSpec.displayName} download failed (attempt $runAttemptCount): ${error.message}")
                    if (runAttemptCount < MAX_TRANSIENT_RETRIES && isRetryableError(error)) {
                        Result.retry()
                    } else {
                        Result.failure(
                            workDataOf(
                                KEY_ERROR to (error.localizedMessage ?: "Download failed.")
                            )
                        )
                    }
                }
            }
        )
    }

    private suspend fun updateForegroundProgress(
        percent: Int,
        downloadedMb: Long,
        totalMb: Long,
        speedMbPerSec: Float,
        statusOverride: String?,
        indeterminate: Boolean,
        modelDisplayName: String
    ) {
        val notification = JasperNotificationHelper.buildModelDownloadNotification(
            context = applicationContext,
            progressPercent = percent,
            downloadedMb = downloadedMb,
            totalMb = totalMb,
            speedMbPerSec = speedMbPerSec,
            statusOverride = statusOverride,
            indeterminate = indeterminate,
            modelDisplayName = modelDisplayName
        )
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                JasperNotificationHelper.MODEL_DOWNLOAD_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(
                JasperNotificationHelper.MODEL_DOWNLOAD_NOTIFICATION_ID,
                notification
            )
        }
        runCatching { setForeground(info) }
    }

    private fun isRetryableError(error: Throwable): Boolean {
        val msg = error.message.orEmpty().lowercase()
        return !msg.contains("insufficient storage") &&
            !msg.contains("arm64") &&
            !msg.contains("total ram") &&
            !msg.contains("sha-256")
    }

    companion object {
        private const val TAG = "QwenModelDownloadWorker"
        private const val MAX_TRANSIENT_RETRIES = 4
        const val KEY_MODEL_ID = "model_id"
        const val KEY_PERCENT = "percent"
        const val KEY_BYTES_DOWNLOADED = "bytes_downloaded"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_STATE = "state"
        const val KEY_ERROR = "error"
    }
}
