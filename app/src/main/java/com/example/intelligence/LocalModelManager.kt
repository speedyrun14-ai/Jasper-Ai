package com.example.intelligence

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.core.DeviceCapabilityChecker
import com.example.core.DeviceCapabilityReport
import com.example.core.ModelTier
import com.example.core.NetworkMonitor
import com.example.data.local.DeviceQwenDownloadPrefs
import com.example.data.local.DownloadPromptDecision
import com.example.data.local.DownloadedModelDao
import com.example.data.local.DownloadedModelEntity
import com.example.data.local.PreferencesDataStore
import com.example.data.remote.KnowledgeApiService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

enum class ModelDownloadState(val wireValue: String, val label: String) {
    IDLE("IDLE", "Not downloaded"),
    WAITING_FOR_WIFI("WAITING_FOR_WIFI", "Waiting for Wi-Fi"),
    DOWNLOADING("DOWNLOADING", "Downloading"),
    PAUSED("PAUSED", "Paused"),
    VERIFYING("VERIFYING", "Verifying files"),
    VALIDATING("VALIDATING", "Preparing assistant"),
    READY("READY", "Ready"),
    ERROR("ERROR", "Paused with error"),
    INCOMPATIBLE("INCOMPATIBLE", "Not supported on this device");

    companion object {
        fun fromWire(value: String?): ModelDownloadState =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: IDLE
    }
}

data class CatalogModelSpec(
    val modelId: String,
    val displayName: String,
    val repoId: String,
    val fileName: String,
    val downloadUrl: String,
    val expectedSizeBytes: Long,
    val sha256Hex: String,
    val minRamMb: Long,
    val parameterLabel: String,
    val quantization: String,
    val description: String,
    val tier: ModelTier = ModelTier.BALANCED,
    val isLiveDiscovered: Boolean = false,
    val mirrorUrls: List<String> = emptyList()
) {
    val sizeMb: Long get() = (expectedSizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
}

data class ModelDownloadProgress(
    val modelId: String,
    val state: ModelDownloadState = ModelDownloadState.IDLE,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val statusText: String = "",
    val errorMessage: String = "",
    val isDownloading: Boolean = false
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f

    val percent: Int
        get() = (fraction * 100f).roundToInt().coerceIn(0, 100)

    val downloadedMb: Long
        get() = bytesDownloaded / (1024L * 1024L)

    val totalMb: Long
        get() = totalBytes / (1024L * 1024L)

    val remainingMb: Long
        get() = ((totalBytes - bytesDownloaded).coerceAtLeast(0L)) / (1024L * 1024L)

    val speedMbPerSec: Float
        get() = speedBytesPerSec.toFloat() / (1024f * 1024f)
}

class LocalModelManager(
    private val context: Context,
    private val modelDao: DownloadedModelDao,
    private val apiService: KnowledgeApiService,
    private val prefsStore: PreferencesDataStore = PreferencesDataStore(context),
    private val localLlmEngine: LocalLlmEngine? = null,
    private val networkMonitor: NetworkMonitor = NetworkMonitor(context)
) {
    private val modelsRootDir: File = File(context.filesDir, "jasper_models").apply { mkdirs() }

    private fun modelsDirForScope(scopeId: String): File {
        val safeScope = scopeId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "shared" }
        return File(modelsRootDir, safeScope).apply { mkdirs() }
    }

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile
    private var activeCall: Call? = null

    @Volatile
    private var pausedOrCancelledByUser = false

    private val _downloadProgress = MutableStateFlow<ModelDownloadProgress?>(null)
    val downloadProgress: StateFlow<ModelDownloadProgress?> = _downloadProgress.asStateFlow()

    private val _discoveredCatalog = MutableStateFlow(defaultCuratedCatalog())
    val discoveredCatalog: StateFlow<List<CatalogModelSpec>> = _discoveredCatalog.asStateFlow()

    private val _discoveryStatus = MutableStateFlow<String?>(null)
    val discoveryStatus: StateFlow<String?> = _discoveryStatus.asStateFlow()

    fun observeSharedQwen3Model(): Flow<DownloadedModelEntity?> =
        modelDao.observeModel(DEVICE_SHARED_USER_ID, QWEN3_MODEL_ID)

    fun observeSharedModels(): Flow<List<DownloadedModelEntity>> =
        modelDao.observeModels(DEVICE_SHARED_USER_ID)

    fun observeDeviceQwenPrefs(): Flow<DeviceQwenDownloadPrefs> =
        prefsStore.observeDeviceQwenDownloadPrefs()

    fun findCatalogSpec(modelId: String): CatalogModelSpec? =
        _discoveredCatalog.value.firstOrNull { it.modelId == modelId }
            ?: defaultCuratedCatalog().firstOrNull { it.modelId == modelId }

    fun recommendedModelSpec(report: DeviceCapabilityReport): CatalogModelSpec? =
        DeviceCapabilityChecker.selectBestCompatibleSpec(
            report = report,
            specs = defaultCuratedCatalog(),
            sizeMbOf = { it.sizeMb },
            minRamMbOf = { it.minRamMb },
            tierOrderOf = { it.tier.ordinal },
            displayNameOf = { it.displayName }
        )

    fun resolveTargetModelSpec(
        report: DeviceCapabilityReport,
        prefs: DeviceQwenDownloadPrefs? = null
    ): CatalogModelSpec {
        val selected = prefs?.selectedModelId?.takeIf { it.isNotBlank() }?.let { findCatalogSpec(it) }
        if (selected != null) return selected
        return recommendedModelSpec(report) ?: QWEN3_0_6B_SPEC
    }

    suspend fun getReadyModel(modelId: String): DownloadedModelEntity? = withContext(Dispatchers.IO) {
        val entity = modelDao.getModel(DEVICE_SHARED_USER_ID, modelId) ?: return@withContext null
        val file = File(entity.localPath)
        if (!entity.verified || !LocalLlmEngine.validateGgufFile(file)) {
            return@withContext null
        }
        entity
    }

    suspend fun getReadySharedModelsOrdered(preferredModelId: String = ""): List<DownloadedModelEntity> =
        withContext(Dispatchers.IO) {
            val prefsSelected = preferredModelId.ifBlank {
                prefsStore.getDeviceQwenDownloadPrefsOnce().selectedModelId
            }
            val valid = modelDao.getModelsOnce(DEVICE_SHARED_USER_ID)
                .filter { it.verified && LocalLlmEngine.validateGgufFile(File(it.localPath)) }
            if (valid.isEmpty()) return@withContext emptyList()

            val primary = if (prefsSelected.isNotBlank()) {
                valid.firstOrNull { it.modelId == prefsSelected }
            } else null

            val rest = valid
                .filter { it.modelId != primary?.modelId }
                .sortedBy { it.minRamMb }

            if (primary != null) listOf(primary) + rest else valid.sortedByDescending { it.minRamMb }
        }

    suspend fun getReadySharedQwen3Model(): DownloadedModelEntity? = withContext(Dispatchers.IO) {
        val prefs = prefsStore.getDeviceQwenDownloadPrefsOnce()
        if (prefs.selectedModelId.isNotBlank()) {
            getReadyModel(prefs.selectedModelId)?.let { return@withContext it }
        }
        getReadyModel(QWEN3_MODEL_ID)?.let { return@withContext it }
        getReadySharedModelsOrdered().firstOrNull()
    }

    fun partFileBytes(modelId: String): Long {
        val targetId = modelId.ifBlank { QWEN3_MODEL_ID }
        val part = File(modelsDirForScope(SHARED_DIR_NAME), "$targetId.part")
        return if (part.exists()) part.length() else 0L
    }

    fun sharedQwen3PartFileBytes(): Long = partFileBytes(QWEN3_MODEL_ID)

    suspend fun startConfirmedDownload(
        spec: CatalogModelSpec,
        wifiOnly: Boolean,
        replaceExisting: Boolean = true
    ) {
        pausedOrCancelledByUser = false
        val ready = getReadyModel(spec.modelId)
        if (ready != null) {
            prefsStore.updateDeviceQwenDownloadPrefs {
                it.copy(
                    selectedModelId = spec.modelId,
                    wifiOnlyDownload = wifiOnly,
                    downloadPromptDecision = DownloadPromptDecision.CONFIRMED.wireValue,
                    status = ModelDownloadState.READY.wireValue,
                    pausedByUser = false,
                    lastError = "",
                    downloadedBytes = ready.actualSizeBytes,
                    totalBytes = ready.expectedSizeBytes
                )
            }
            return
        }

        val caps = DeviceCapabilityChecker.inspect(context)
        val fit = DeviceCapabilityChecker.assessModelCompatibility(
            report = caps,
            modelSizeMb = spec.sizeMb,
            minRamMb = spec.minRamMb,
            modelDisplayName = spec.displayName
        )
        if (!fit.canDownload) {
            prefsStore.updateDeviceQwenDownloadPrefs {
                it.copy(
                    selectedModelId = spec.modelId,
                    wifiOnlyDownload = wifiOnly,
                    downloadPromptDecision = DownloadPromptDecision.CONFIRMED.wireValue,
                    status = ModelDownloadState.INCOMPATIBLE.wireValue,
                    lastError = fit.reason
                )
            }
            return
        }

        prefsStore.updateDeviceQwenDownloadPrefs {
            it.copy(
                selectedModelId = spec.modelId,
                wifiOnlyDownload = wifiOnly,
                downloadPromptDecision = DownloadPromptDecision.CONFIRMED.wireValue,
                pausedByUser = false,
                lastError = "",
                bannerDismissed = false
            )
        }
        enqueueModelWorker(spec = spec, wifiOnly = wifiOnly, replaceExisting = replaceExisting)
    }

    suspend fun setWifiOnlyDownload(enabled: Boolean) {
        prefsStore.updateDeviceQwenDownloadPrefs {
            it.copy(wifiOnlyDownload = enabled)
        }
    }

    suspend fun deferDownloadPrompt() {
        prefsStore.updateDeviceQwenDownloadPrefs {
            it.copy(downloadPromptDecision = DownloadPromptDecision.DEFERRED.wireValue)
        }
    }

    suspend fun selectOfflineModel(modelId: String) {
        val ready = getReadyModel(modelId)
        val spec = findCatalogSpec(modelId)
        val activeForTarget = _downloadProgress.value?.takeIf { it.modelId == modelId && it.isDownloading }
        val partBytes = partFileBytes(modelId)
        prefsStore.updateDeviceQwenDownloadPrefs { current ->
            if (ready != null) {
                current.copy(
                    selectedModelId = modelId,
                    status = ModelDownloadState.READY.wireValue,
                    pausedByUser = false,
                    lastError = "",
                    downloadedBytes = ready.actualSizeBytes,
                    totalBytes = ready.expectedSizeBytes
                )
            } else if (activeForTarget != null) {
                current.copy(
                    selectedModelId = modelId,
                    status = activeForTarget.state.wireValue,
                    downloadedBytes = activeForTarget.bytesDownloaded,
                    totalBytes = spec?.expectedSizeBytes ?: activeForTarget.totalBytes
                )
            } else {
                current.copy(
                    selectedModelId = modelId,
                    status = if (partBytes > 0L) ModelDownloadState.PAUSED.wireValue else ModelDownloadState.IDLE.wireValue,
                    pausedByUser = false,
                    lastError = "",
                    downloadedBytes = partBytes,
                    totalBytes = spec?.expectedSizeBytes ?: 0L
                )
            }
        }
    }

    suspend fun prepareOfflineRecommendationOnly() {
        val prefs = prefsStore.getDeviceQwenDownloadPrefsOnce()
        val caps = DeviceCapabilityChecker.inspect(context)
        val targetSpec = if (prefs.selectedModelId.isNotBlank()) {
            findCatalogSpec(prefs.selectedModelId) ?: recommendedModelSpec(caps) ?: QWEN3_SPEC
        } else {
            recommendedModelSpec(caps) ?: QWEN3_SPEC
        }

        val existingReady = getReadyModel(targetSpec.modelId) ?: getReadySharedQwen3Model()
        if (existingReady != null) {
            prefsStore.updateDeviceQwenDownloadPrefs {
                it.copy(
                    selectedModelId = existingReady.modelId,
                    status = ModelDownloadState.READY.wireValue,
                    pausedByUser = false,
                    lastError = "",
                    downloadedBytes = existingReady.actualSizeBytes,
                    totalBytes = existingReady.expectedSizeBytes
                )
            }
            return
        }

        val fit = DeviceCapabilityChecker.assessModelCompatibility(
            report = caps,
            modelSizeMb = targetSpec.sizeMb,
            minRamMb = targetSpec.minRamMb,
            modelDisplayName = targetSpec.displayName
        )
        if (!fit.canDownload && DownloadPromptDecision.fromWire(prefs.downloadPromptDecision) != DownloadPromptDecision.CONFIRMED) {
            prefsStore.updateDeviceQwenDownloadPrefs {
                it.copy(
                    selectedModelId = targetSpec.modelId,
                    status = ModelDownloadState.INCOMPATIBLE.wireValue,
                    lastError = fit.reason,
                    totalBytes = targetSpec.expectedSizeBytes
                )
            }
            return
        }

        // Preserve any already active/paused progress if user previously initiated a download
        val currentState = ModelDownloadState.fromWire(prefs.status)
        if (DownloadPromptDecision.fromWire(prefs.downloadPromptDecision) == DownloadPromptDecision.CONFIRMED) {
            if (currentState == ModelDownloadState.DOWNLOADING ||
                currentState == ModelDownloadState.WAITING_FOR_WIFI
            ) {
                syncWorkManagerStatus()
            }
            return
        }

        val partLen = partFileBytes(targetSpec.modelId)
        prefsStore.updateDeviceQwenDownloadPrefs {
            it.copy(
                selectedModelId = targetSpec.modelId,
                status = if (partLen > 0L) ModelDownloadState.PAUSED.wireValue else ModelDownloadState.IDLE.wireValue,
                lastError = "",
                downloadedBytes = partLen,
                totalBytes = targetSpec.expectedSizeBytes
            )
        }
    }

    suspend fun evaluateAndScheduleQwen3AutoDownload(forceResume: Boolean = false) {
        val prefs = prefsStore.getDeviceQwenDownloadPrefsOnce()
        val decision = DownloadPromptDecision.fromWire(prefs.downloadPromptDecision)
        if (!forceResume && decision != DownloadPromptDecision.CONFIRMED) {
            prepareOfflineRecommendationOnly()
            return
        }

        val caps = DeviceCapabilityChecker.inspect(context)
        val targetSpec = if (prefs.selectedModelId.isNotBlank()) {
            findCatalogSpec(prefs.selectedModelId) ?: recommendedModelSpec(caps) ?: QWEN3_SPEC
        } else {
            recommendedModelSpec(caps) ?: QWEN3_SPEC
        }

        val existingReady = getReadyModel(targetSpec.modelId) ?: getReadySharedQwen3Model()
        if (existingReady != null) {
            prefsStore.updateDeviceQwenDownloadPrefs {
                it.copy(
                    selectedModelId = existingReady.modelId,
                    status = ModelDownloadState.READY.wireValue,
                    pausedByUser = false,
                    lastError = "",
                    downloadedBytes = existingReady.actualSizeBytes,
                    totalBytes = existingReady.expectedSizeBytes
                )
            }
            return
        }

        val fit = DeviceCapabilityChecker.assessModelCompatibility(
            report = caps,
            modelSizeMb = targetSpec.sizeMb,
            minRamMb = targetSpec.minRamMb,
            modelDisplayName = targetSpec.displayName
        )
        if (!fit.canDownload) {
            prefsStore.updateDeviceQwenDownloadPrefs {
                it.copy(
                    selectedModelId = targetSpec.modelId,
                    status = ModelDownloadState.INCOMPATIBLE.wireValue,
                    lastError = fit.reason
                )
            }
            return
        }

        if (prefs.pausedByUser && !forceResume) {
            val partLen = partFileBytes(targetSpec.modelId)
            prefsStore.updateDeviceQwenDownloadPrefs {
                val sameModel = it.selectedModelId == targetSpec.modelId
                it.copy(
                    selectedModelId = targetSpec.modelId,
                    status = ModelDownloadState.PAUSED.wireValue,
                    downloadedBytes = if (sameModel) maxOf(it.downloadedBytes, partLen) else partLen,
                    totalBytes = targetSpec.expectedSizeBytes
                )
            }
            return
        }

        enqueueModelWorker(
            spec = targetSpec,
            wifiOnly = prefs.wifiOnlyDownload,
            replaceExisting = forceResume
        )
    }

    suspend fun enqueueQwen3Worker(replaceExisting: Boolean = false) {
        val prefs = prefsStore.getDeviceQwenDownloadPrefsOnce()
        val caps = DeviceCapabilityChecker.inspect(context)
        val spec = resolveTargetModelSpec(caps, prefs)
        enqueueModelWorker(spec = spec, wifiOnly = prefs.wifiOnlyDownload, replaceExisting = replaceExisting)
    }

    suspend fun enqueueModelWorker(
        spec: CatalogModelSpec,
        wifiOnly: Boolean = false,
        replaceExisting: Boolean = false
    ) {
        val partLen = partFileBytes(spec.modelId)
        val online = networkMonitor.refreshConnectivity()
        val unmetered = networkMonitor.checkUnmetered()
        val initialStatus = when {
            wifiOnly && (!online || !unmetered) -> ModelDownloadState.WAITING_FOR_WIFI.wireValue
            !online -> ModelDownloadState.PAUSED.wireValue
            else -> ModelDownloadState.DOWNLOADING.wireValue
        }
        val initialError = if (!online) "Waiting for internet connection to download." else ""

        prefsStore.updateDeviceQwenDownloadPrefs {
            val sameModel = it.selectedModelId == spec.modelId
            it.copy(
                selectedModelId = spec.modelId,
                wifiOnlyDownload = wifiOnly,
                status = initialStatus,
                pausedByUser = false,
                lastError = initialError,
                bannerDismissed = false,
                downloadedBytes = if (sameModel) maxOf(it.downloadedBytes, partLen) else partLen,
                totalBytes = spec.expectedSizeBytes
            )
        }
        _downloadProgress.value = ModelDownloadProgress(
            modelId = spec.modelId,
            state = ModelDownloadState.fromWire(initialStatus),
            bytesDownloaded = partLen,
            totalBytes = spec.expectedSizeBytes,
            statusText = when {
                initialStatus == ModelDownloadState.WAITING_FOR_WIFI.wireValue -> "Waiting for Wi-Fi connection..."
                initialStatus == ModelDownloadState.PAUSED.wireValue -> "Waiting for internet connection..."
                partLen > 0L -> "Resuming download from ${partLen / (1024L * 1024L)} MB..."
                else -> "Starting offline download..."
            },
            isDownloading = initialStatus == ModelDownloadState.DOWNLOADING.wireValue
        )

        val workManager = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        val requiredNetwork = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(requiredNetwork)
            .build()

        val request = OneTimeWorkRequestBuilder<QwenModelDownloadWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.SECONDS)
            .setInputData(workDataOf(QwenModelDownloadWorker.KEY_MODEL_ID to spec.modelId))
            .build()

        workManager.enqueueUniqueWork(
            QWEN3_DOWNLOAD_WORK_NAME,
            if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request
        )
    }

    suspend fun switchToMobileDataAndResume() {
        pausedOrCancelledByUser = false
        val prefs = prefsStore.getDeviceQwenDownloadPrefsOnce()
        val caps = DeviceCapabilityChecker.inspect(context)
        val targetSpec = resolveTargetModelSpec(caps, prefs)
        val ready = getReadyModel(targetSpec.modelId)
        if (ready != null) {
            prefsStore.updateDeviceQwenDownloadPrefs {
                it.copy(
                    selectedModelId = ready.modelId,
                    wifiOnlyDownload = false,
                    status = ModelDownloadState.READY.wireValue,
                    pausedByUser = false,
                    lastError = "",
                    downloadedBytes = ready.actualSizeBytes,
                    totalBytes = ready.expectedSizeBytes
                )
            }
            return
        }
        startConfirmedDownload(spec = targetSpec, wifiOnly = false, replaceExisting = true)
    }

    suspend fun syncWorkManagerStatus() {
        val prefs = prefsStore.getDeviceQwenDownloadPrefsOnce()
        if (prefs.pausedByUser || prefs.status == ModelDownloadState.READY.wireValue) return
        val activeProgress = _downloadProgress.value
        if (activeProgress != null && activeProgress.isDownloading) return

        val wm = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        val workInfos = runCatching {
            withContext(Dispatchers.IO) {
                wm.getWorkInfosForUniqueWork(QWEN3_DOWNLOAD_WORK_NAME).get(2, TimeUnit.SECONDS)
            }
        }.getOrNull() ?: return

        val info = workInfos.firstOrNull() ?: return
        val online = networkMonitor.refreshConnectivity()
        val unmetered = networkMonitor.checkUnmetered()
        when (info.state) {
            androidx.work.WorkInfo.State.ENQUEUED,
            androidx.work.WorkInfo.State.BLOCKED -> {
                val targetState = when {
                    prefs.wifiOnlyDownload && (!online || !unmetered) -> ModelDownloadState.WAITING_FOR_WIFI
                    !online -> ModelDownloadState.PAUSED
                    else -> null
                }
                if (targetState != null && prefs.status != targetState.wireValue) {
                    prefsStore.updateDeviceQwenDownloadPrefs {
                        it.copy(
                            status = targetState.wireValue,
                            lastError = if (!online) "Waiting for internet connection." else ""
                        )
                    }
                }
            }
            androidx.work.WorkInfo.State.FAILED -> {
                val workerErr = info.outputData.getString(QwenModelDownloadWorker.KEY_ERROR).orEmpty()
                if (prefs.status == ModelDownloadState.DOWNLOADING.wireValue) {
                    prefsStore.updateDeviceQwenDownloadPrefs {
                        it.copy(
                            status = ModelDownloadState.ERROR.wireValue,
                            lastError = workerErr.ifBlank { "Offline setup could not finish. Tap Retry." }
                        )
                    }
                }
            }
            androidx.work.WorkInfo.State.CANCELLED -> {
                if (prefs.status == ModelDownloadState.DOWNLOADING.wireValue ||
                    prefs.status == ModelDownloadState.WAITING_FOR_WIFI.wireValue
                ) {
                    val activeId = prefs.selectedModelId.ifBlank { QWEN3_MODEL_ID }
                    val partLen = partFileBytes(activeId)
                    prefsStore.updateDeviceQwenDownloadPrefs {
                        it.copy(
                            status = if (partLen > 0L) ModelDownloadState.PAUSED.wireValue else ModelDownloadState.IDLE.wireValue,
                            downloadedBytes = partLen
                        )
                    }
                }
            }
            else -> Unit
        }
    }

    suspend fun pauseQwen3Download() {
        pausedOrCancelledByUser = true
        activeCall?.cancel()
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(QWEN3_DOWNLOAD_WORK_NAME) }
        val prefs = prefsStore.getDeviceQwenDownloadPrefsOnce()
        val activeModelId = _downloadProgress.value?.modelId
            ?: prefs.selectedModelId.ifBlank { QWEN3_MODEL_ID }
        val spec = findCatalogSpec(activeModelId) ?: QWEN3_SPEC
        val current = _downloadProgress.value
        val partBytes = partFileBytes(activeModelId)
        val persistedBytes = maxOf(current?.bytesDownloaded ?: 0L, partBytes)
        _downloadProgress.value = ModelDownloadProgress(
            modelId = activeModelId,
            state = ModelDownloadState.PAUSED,
            bytesDownloaded = persistedBytes,
            totalBytes = spec.expectedSizeBytes,
            speedBytesPerSec = 0L,
            statusText = "Paused at ${persistedBytes / (1024L * 1024L)} MB",
            isDownloading = false
        )
        prefsStore.updateDeviceQwenDownloadPrefs {
            it.copy(
                selectedModelId = activeModelId,
                status = ModelDownloadState.PAUSED.wireValue,
                pausedByUser = true,
                downloadedBytes = persistedBytes,
                totalBytes = spec.expectedSizeBytes
            )
        }
    }

    suspend fun cancelDownload(modelId: String = "") {
        pausedOrCancelledByUser = true
        activeCall?.cancel()
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(QWEN3_DOWNLOAD_WORK_NAME) }
        val prefs = prefsStore.getDeviceQwenDownloadPrefsOnce()
        val targetId = modelId.ifBlank {
            _downloadProgress.value?.modelId ?: prefs.selectedModelId.ifBlank { QWEN3_MODEL_ID }
        }
        runCatching { File(modelsDirForScope(SHARED_DIR_NAME), "$targetId.part").delete() }
        _downloadProgress.value = null
        prefsStore.updateDeviceQwenDownloadPrefs {
            it.copy(
                status = ModelDownloadState.IDLE.wireValue,
                pausedByUser = false,
                lastError = "",
                downloadedBytes = 0L,
                totalBytes = findCatalogSpec(targetId)?.expectedSizeBytes ?: 0L
            )
        }
    }

    suspend fun resumeOrRetryQwen3Download() {
        pausedOrCancelledByUser = false
        val prefs = prefsStore.getDeviceQwenDownloadPrefsOnce()
        val caps = DeviceCapabilityChecker.inspect(context)
        val targetSpec = resolveTargetModelSpec(caps, prefs)
        val ready = getReadyModel(targetSpec.modelId)
        if (ready != null) {
            prefsStore.updateDeviceQwenDownloadPrefs {
                it.copy(
                    selectedModelId = ready.modelId,
                    status = ModelDownloadState.READY.wireValue,
                    pausedByUser = false,
                    lastError = "",
                    downloadedBytes = ready.actualSizeBytes,
                    totalBytes = ready.expectedSizeBytes
                )
            }
            return
        }
        prefsStore.updateDeviceQwenDownloadPrefs {
            it.copy(selectedModelId = targetSpec.modelId, pausedByUser = false, lastError = "")
        }
        evaluateAndScheduleQwen3AutoDownload(forceResume = true)
    }

    suspend fun dismissDownloadBanner() {
        prefsStore.updateDeviceQwenDownloadPrefs {
            it.copy(bannerDismissed = true)
        }
    }

    suspend fun verifyInstalledQwen3Model(modelId: String = ""): Result<DownloadedModelEntity> = withContext(Dispatchers.IO) {
        val prefs = prefsStore.getDeviceQwenDownloadPrefsOnce()
        val targetId = modelId.ifBlank {
            prefs.selectedModelId.ifBlank { QWEN3_MODEL_ID }
        }
        val entity = modelDao.getModel(DEVICE_SHARED_USER_ID, targetId)
            ?: getReadySharedQwen3Model()
            ?: return@withContext Result.failure(IllegalStateException("Offline model is not downloaded yet."))

        val file = File(entity.localPath)
        if (!file.exists()) {
            modelDao.deleteById(DEVICE_SHARED_USER_ID, entity.modelId)
            prefsStore.updateDeviceQwenDownloadPrefs {
                it.copy(status = ModelDownloadState.ERROR.wireValue, lastError = "Model file missing from storage.")
            }
            return@withContext Result.failure(IllegalStateException("Model file missing from storage."))
        }

        prefsStore.updateDeviceQwenDownloadPrefs {
            it.copy(status = ModelDownloadState.VERIFYING.wireValue, lastError = "")
        }

        if (!LocalLlmEngine.validateGgufFile(file)) {
            file.delete()
            modelDao.deleteById(DEVICE_SHARED_USER_ID, entity.modelId)
            prefsStore.updateDeviceQwenDownloadPrefs {
                it.copy(status = ModelDownloadState.ERROR.wireValue, lastError = "Invalid GGUF file header.")
            }
            return@withContext Result.failure(IllegalStateException("Invalid GGUF file header."))
        }

        val sha = computeSha256(file)
        val expectedCatalogSha = findCatalogSpec(entity.modelId)?.sha256Hex.orEmpty()
        val referenceSha = expectedCatalogSha.ifBlank { entity.sha256Hex }
        if (referenceSha.isNotBlank() && !sha.equals(referenceSha, ignoreCase = true)) {
            file.delete()
            modelDao.deleteById(DEVICE_SHARED_USER_ID, entity.modelId)
            val msg = "SHA-256 verification failed. Deleted corrupted weights; please retry."
            prefsStore.updateDeviceQwenDownloadPrefs {
                it.copy(status = ModelDownloadState.ERROR.wireValue, lastError = msg)
            }
            return@withContext Result.failure(IllegalStateException(msg))
        }

        val caps = DeviceCapabilityChecker.inspect(context)
        if (caps.isArm64 && localLlmEngine != null) {
            prefsStore.updateDeviceQwenDownloadPrefs {
                it.copy(status = ModelDownloadState.VALIDATING.wireValue)
            }
            val loadRes = localLlmEngine.validateModelLoadable(file.absolutePath, runInferenceProbe = true)
            if (loadRes.isFailure) {
                val msg = loadRes.exceptionOrNull()?.localizedMessage ?: "Model failed runtime check."
                prefsStore.updateDeviceQwenDownloadPrefs {
                    it.copy(status = ModelDownloadState.ERROR.wireValue, lastError = msg)
                }
                return@withContext Result.failure(IllegalStateException(msg))
            }
        }

        val refreshed = entity.copy(
            actualSizeBytes = file.length(),
            sha256Hex = sha,
            verified = true
        )
        modelDao.upsert(refreshed)
        prefsStore.updateDeviceQwenDownloadPrefs {
            it.copy(
                selectedModelId = refreshed.modelId,
                status = ModelDownloadState.READY.wireValue,
                pausedByUser = false,
                lastError = "",
                downloadedBytes = refreshed.actualSizeBytes,
                totalBytes = refreshed.expectedSizeBytes
            )
        }
        Result.success(refreshed)
    }

    suspend fun downloadModel(
        userId: String,
        spec: CatalogModelSpec,
        capabilities: DeviceCapabilityReport,
        clientOverride: OkHttpClient? = null,
        skipNativeLoadValidation: Boolean = false,
        onProgress: (suspend (ModelDownloadProgress) -> Unit)? = null
    ): Result<DownloadedModelEntity> = withContext(Dispatchers.IO) {
        val isSharedModel = userId == DEVICE_SHARED_USER_ID || findCatalogSpec(spec.modelId) != null
        val targetUserId = if (isSharedModel) DEVICE_SHARED_USER_ID else userId
        val targetDir = modelsDirForScope(if (isSharedModel) SHARED_DIR_NAME else userId)

        val assessment = DeviceCapabilityChecker.assessModelCompatibility(
            report = capabilities,
            modelSizeMb = spec.sizeMb,
            minRamMb = spec.minRamMb,
            modelDisplayName = spec.displayName
        )
        if (!assessment.canDownload) {
            if (isSharedModel) {
                prefsStore.updateDeviceQwenDownloadPrefs {
                    it.copy(
                        selectedModelId = spec.modelId,
                        status = ModelDownloadState.INCOMPATIBLE.wireValue,
                        lastError = assessment.reason
                    )
                }
            }
            return@withContext Result.failure(IllegalStateException(assessment.reason))
        }

        pausedOrCancelledByUser = false
        val partFile = File(targetDir, "${spec.modelId}.part")
        val finalFile = File(targetDir, "${spec.modelId}_${spec.fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}")
        var existingBytes = if (partFile.exists()) partFile.length() else 0L
        if (spec.expectedSizeBytes > 0L && existingBytes > spec.expectedSizeBytes) {
            partFile.delete()
            existingBytes = 0L
        }

        val httpClient = clientOverride ?: downloadClient

        suspend fun publishProgress(progress: ModelDownloadProgress) {
            _downloadProgress.value = progress
            if (isSharedModel) {
                prefsStore.updateDeviceQwenDownloadPrefs {
                    it.copy(
                        selectedModelId = spec.modelId,
                        status = progress.state.wireValue,
                        downloadedBytes = progress.bytesDownloaded,
                        totalBytes = progress.totalBytes,
                        lastError = progress.errorMessage
                    )
                }
            }
            onProgress?.invoke(progress)
        }

        try {
            publishProgress(
                ModelDownloadProgress(
                    modelId = spec.modelId,
                    state = ModelDownloadState.DOWNLOADING,
                    bytesDownloaded = existingBytes,
                    totalBytes = spec.expectedSizeBytes,
                    statusText = if (existingBytes > 0L) {
                        "Resuming download from ${existingBytes / (1024L * 1024L)} MB..."
                    } else {
                        "Preparing offline download..."
                    },
                    isDownloading = true
                )
            )

            val candidateUrls = resolveCandidateUrls(spec)
            var totalBytesExpected = spec.expectedSizeBytes
            var transferCompleted = false
            var lastHttpOrIoError: Throwable? = null

            for ((urlIdx, url) in candidateUrls.withIndex()) {
                var attemptsForUrl = 0
                while (attemptsForUrl < 2 && !transferCompleted) {
                    attemptsForUrl++
                    if (pausedOrCancelledByUser) {
                        throw CancellationException("Download paused by user")
                    }
                    try {
                        val reqBuilder = Request.Builder()
                            .url(url)
                            .header("User-Agent", "JasperAssistant/1.0 (Android)")
                        if (existingBytes > 0L) {
                            reqBuilder.header("Range", "bytes=$existingBytes-")
                        }

                        val call = httpClient.newCall(reqBuilder.build())
                        activeCall = call

                        call.execute().use { response ->
                            if (response.code == 416 && partFile.exists()) {
                                partFile.delete()
                                existingBytes = 0L
                                return@use
                            }
                            if (!response.isSuccessful && response.code != 206) {
                                val errMsg = "Download failed (HTTP ${response.code})"
                                lastHttpOrIoError = IllegalStateException(errMsg)
                                if (response.code in setOf(408, 429, 500, 502, 503, 504)) {
                                    delay(500L)
                                    return@use
                                } else {
                                    attemptsForUrl = 2
                                    return@use
                                }
                            }

                            val isResumed = response.code == 206 && existingBytes > 0L
                            val contentLength = response.body?.contentLength() ?: -1L
                            val rangeTotal = parseTotalBytesFromContentRange(response.header("Content-Range"))
                            totalBytesExpected = when {
                                rangeTotal > 0L -> rangeTotal
                                isResumed && contentLength > 0L -> existingBytes + contentLength
                                contentLength > 0L -> contentLength
                                else -> spec.expectedSizeBytes
                            }

                            val input = response.body?.byteStream()
                                ?: throw IllegalStateException("Empty response body")

                            FileOutputStream(partFile, isResumed).use { out ->
                                val buffer = ByteArray(64 * 1024)
                                var downloaded = if (isResumed) existingBytes else 0L
                                var lastEmitMs = System.currentTimeMillis()
                                var bytesSinceLastEmit = 0L
                                var smoothedSpeed = 0L
                                var emittedFirstByte = false

                                while (true) {
                                    if (pausedOrCancelledByUser) {
                                        throw CancellationException("Download paused by user")
                                    }
                                    val read = input.read(buffer)
                                    if (read == -1) break
                                    out.write(buffer, 0, read)
                                    downloaded += read
                                    existingBytes = downloaded
                                    bytesSinceLastEmit += read

                                    val now = System.currentTimeMillis()
                                    val elapsedMs = now - lastEmitMs
                                    if (!emittedFirstByte || elapsedMs >= 300L) {
                                        val instantBps = if (elapsedMs > 0L) {
                                            (bytesSinceLastEmit * 1000L) / elapsedMs
                                        } else 0L
                                        smoothedSpeed = when {
                                            instantBps <= 0L -> smoothedSpeed
                                            smoothedSpeed == 0L -> instantBps
                                            else -> ((smoothedSpeed * 6L + instantBps * 4L) / 10L)
                                        }
                                        lastEmitMs = now
                                        bytesSinceLastEmit = 0L
                                        emittedFirstByte = true

                                        publishProgress(
                                            ModelDownloadProgress(
                                                modelId = spec.modelId,
                                                state = ModelDownloadState.DOWNLOADING,
                                                bytesDownloaded = downloaded,
                                                totalBytes = totalBytesExpected,
                                                speedBytesPerSec = smoothedSpeed,
                                                statusText = "${downloaded / (1024L * 1024L)} / ${totalBytesExpected / (1024L * 1024L)} MB",
                                                isDownloading = true
                                            )
                                        )
                                    }
                                }
                                out.flush()
                                transferCompleted = true
                                publishProgress(
                                    ModelDownloadProgress(
                                        modelId = spec.modelId,
                                        state = ModelDownloadState.DOWNLOADING,
                                        bytesDownloaded = downloaded,
                                        totalBytes = totalBytesExpected,
                                        speedBytesPerSec = smoothedSpeed,
                                        statusText = "${downloaded / (1024L * 1024L)} / ${totalBytesExpected / (1024L * 1024L)} MB",
                                        isDownloading = true
                                    )
                                )
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastHttpOrIoError = e
                        existingBytes = if (partFile.exists()) partFile.length() else 0L
                        if (attemptsForUrl < 2) delay(450L)
                    }
                }
                if (transferCompleted) break
                if (urlIdx < candidateUrls.lastIndex) {
                    delay(300L)
                }
            }

            if (!transferCompleted) {
                val errMsg = lastHttpOrIoError?.localizedMessage ?: "Download interrupted. Check your connection and tap Retry."
                publishProgress(
                    ModelDownloadProgress(
                        modelId = spec.modelId,
                        state = ModelDownloadState.ERROR,
                        bytesDownloaded = existingBytes,
                        totalBytes = spec.expectedSizeBytes,
                        statusText = errMsg,
                        errorMessage = errMsg,
                        isDownloading = false
                    )
                )
                return@withContext Result.failure(lastHttpOrIoError ?: IllegalStateException(errMsg))
            }

            if (pausedOrCancelledByUser) {
                return@withContext Result.failure(CancellationException("Download paused by user"))
            }

            val finalByteLength = partFile.length()
            publishProgress(
                ModelDownloadProgress(
                    modelId = spec.modelId,
                    state = ModelDownloadState.VERIFYING,
                    bytesDownloaded = finalByteLength,
                    totalBytes = finalByteLength,
                    statusText = "Verifying GGUF header & SHA-256 checksum...",
                    isDownloading = true
                )
            )

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            val actualSize = finalFile.length()
            if (actualSize < 64L || (spec.expectedSizeBytes >= 1024L * 1024L && actualSize < spec.expectedSizeBytes / 2L)) {
                finalFile.delete()
                val err = "Downloaded model file is incomplete ($actualSize bytes)."
                publishProgress(
                    ModelDownloadProgress(
                        modelId = spec.modelId,
                        state = ModelDownloadState.ERROR,
                        bytesDownloaded = 0L,
                        totalBytes = spec.expectedSizeBytes,
                        statusText = err,
                        errorMessage = err,
                        isDownloading = false
                    )
                )
                return@withContext Result.failure(IllegalStateException(err))
            }

            if (!LocalLlmEngine.validateGgufFile(finalFile)) {
                finalFile.delete()
                val err = "Downloaded file failed GGUF format verification."
                publishProgress(
                    ModelDownloadProgress(
                        modelId = spec.modelId,
                        state = ModelDownloadState.ERROR,
                        statusText = err,
                        errorMessage = err,
                        isDownloading = false
                    )
                )
                return@withContext Result.failure(IllegalStateException(err))
            }

            val actualSha = computeSha256(finalFile)
            val shaOk = if (spec.sha256Hex.isNotBlank()) {
                actualSha.equals(spec.sha256Hex, ignoreCase = true)
            } else {
                true
            }
            if (!shaOk) {
                finalFile.delete()
                val err = "SHA-256 checksum mismatch; deleted corrupted download."
                publishProgress(
                    ModelDownloadProgress(
                        modelId = spec.modelId,
                        state = ModelDownloadState.ERROR,
                        statusText = err,
                        errorMessage = err,
                        isDownloading = false
                    )
                )
                return@withContext Result.failure(IllegalStateException(err))
            }

            if (!skipNativeLoadValidation && capabilities.isArm64 && localLlmEngine != null) {
                publishProgress(
                    ModelDownloadProgress(
                        modelId = spec.modelId,
                        state = ModelDownloadState.VALIDATING,
                        bytesDownloaded = actualSize,
                        totalBytes = actualSize,
                        statusText = "Running local inference verification...",
                        isDownloading = true
                    )
                )
                val loadRes = localLlmEngine.validateModelLoadable(
                    modelPath = finalFile.absolutePath,
                    runInferenceProbe = true
                )
                if (loadRes.isFailure) {
                    finalFile.delete()
                    val err = loadRes.exceptionOrNull()?.localizedMessage ?: "Model failed local runtime check."
                    publishProgress(
                        ModelDownloadProgress(
                            modelId = spec.modelId,
                            state = ModelDownloadState.ERROR,
                            bytesDownloaded = 0L,
                            totalBytes = spec.expectedSizeBytes,
                            statusText = err,
                            errorMessage = err,
                            isDownloading = false
                        )
                    )
                    return@withContext Result.failure(IllegalStateException(err))
                }
            }

            val entity = DownloadedModelEntity(
                modelId = spec.modelId,
                userId = targetUserId,
                displayName = spec.displayName,
                repoId = spec.repoId,
                fileName = spec.fileName,
                downloadUrl = spec.downloadUrl,
                localPath = finalFile.absolutePath,
                expectedSizeBytes = spec.expectedSizeBytes,
                actualSizeBytes = actualSize,
                sha256Hex = actualSha,
                verified = true,
                minRamMb = spec.minRamMb,
                parameterLabel = spec.parameterLabel,
                quantization = spec.quantization,
                engineType = ENGINE_TYPE_GGUF_LLAMA,
                downloadedAtMillis = System.currentTimeMillis()
            )
            modelDao.upsert(entity)
            if (isSharedModel) {
                prefsStore.updateDeviceQwenDownloadPrefs {
                    it.copy(
                        selectedModelId = entity.modelId,
                        status = ModelDownloadState.READY.wireValue,
                        pausedByUser = false,
                        lastError = "",
                        downloadedBytes = actualSize,
                        totalBytes = entity.expectedSizeBytes
                    )
                }
            }
            _downloadProgress.value = null
            Result.success(entity)
        } catch (e: CancellationException) {
            if (pausedOrCancelledByUser && isSharedModel) {
                val pBytes = if (partFile.exists()) partFile.length() else 0L
                prefsStore.updateDeviceQwenDownloadPrefs {
                    it.copy(
                        selectedModelId = spec.modelId,
                        status = if (pBytes > 0L) ModelDownloadState.PAUSED.wireValue else ModelDownloadState.IDLE.wireValue,
                        pausedByUser = pBytes > 0L,
                        downloadedBytes = pBytes,
                        totalBytes = spec.expectedSizeBytes
                    )
                }
            }
            _downloadProgress.value = null
            Result.failure(e)
        } catch (e: Exception) {
            val err = e.localizedMessage ?: "Download interrupted"
            if (isSharedModel) {
                val pBytes = if (partFile.exists()) partFile.length() else existingBytes
                prefsStore.updateDeviceQwenDownloadPrefs {
                    it.copy(
                        selectedModelId = spec.modelId,
                        status = ModelDownloadState.ERROR.wireValue,
                        lastError = err,
                        downloadedBytes = pBytes,
                        totalBytes = spec.expectedSizeBytes
                    )
                }
            }
            _downloadProgress.value = null
            Result.failure(e)
        } finally {
            activeCall = null
        }
    }

    fun cancelActiveDownload() {
        pausedOrCancelledByUser = true
        activeCall?.cancel()
        _downloadProgress.value = null
    }

    suspend fun refreshHuggingFaceDiscovery(): Result<List<CatalogModelSpec>> {
        _discoveryStatus.value = "4-tier verified offline catalog ready"
        _discoveredCatalog.value = defaultCuratedCatalog()
        return Result.success(_discoveredCatalog.value)
    }

    suspend fun importLocalModelUri(userId: String, uri: Uri): Result<DownloadedModelEntity> =
        withContext(Dispatchers.IO) {
            try {
                var fileName = "custom_model.gguf"
                var size = 0L
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nIdx >= 0) fileName = cursor.getString(nIdx) ?: fileName
                        if (sIdx >= 0) size = cursor.getLong(sIdx)
                    }
                }

                if (!fileName.endsWith(".gguf", ignoreCase = true)) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Unsupported file '$fileName'. Please select a valid .gguf model file.")
                    )
                }

                val targetDir = modelsDirForScope(SHARED_DIR_NAME)
                val destFile = File(targetDir, "${QWEN3_MODEL_ID}_imported.gguf")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                } ?: return@withContext Result.failure(IllegalStateException("Could not open selected model file."))

                if (!LocalLlmEngine.validateGgufFile(destFile)) {
                    destFile.delete()
                    return@withContext Result.failure(IllegalArgumentException("Selected file does not have a valid GGUF header."))
                }

                val actualSize = destFile.length()
                val sha = computeSha256(destFile)
                val entity = DownloadedModelEntity(
                    modelId = QWEN3_MODEL_ID,
                    userId = DEVICE_SHARED_USER_ID,
                    displayName = fileName.substringBeforeLast('.'),
                    repoId = "local-import",
                    fileName = fileName,
                    downloadUrl = uri.toString(),
                    localPath = destFile.absolutePath,
                    expectedSizeBytes = size.takeIf { it > 0L } ?: actualSize,
                    actualSizeBytes = actualSize,
                    sha256Hex = sha,
                    verified = true,
                    minRamMb = DeviceCapabilityChecker.QWEN3_1_7B_MIN_RAM_MB,
                    parameterLabel = "Custom",
                    quantization = "GGUF",
                    engineType = ENGINE_TYPE_GGUF_LLAMA,
                    downloadedAtMillis = System.currentTimeMillis()
                )
                modelDao.upsert(entity)
                prefsStore.updateDeviceQwenDownloadPrefs {
                    it.copy(
                        selectedModelId = entity.modelId,
                        status = ModelDownloadState.READY.wireValue,
                        pausedByUser = false,
                        lastError = "",
                        downloadedBytes = actualSize,
                        totalBytes = entity.expectedSizeBytes
                    )
                }
                Result.success(entity)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun deleteModel(userId: String, entity: DownloadedModelEntity) {
        withContext(Dispatchers.IO) {
            val scopeId = if (entity.userId == DEVICE_SHARED_USER_ID) DEVICE_SHARED_USER_ID else userId
            val otherRefs = modelDao.countOtherUsersReferencingPath(entity.localPath, scopeId)
            if (otherRefs == 0) {
                runCatching { File(entity.localPath).delete() }
            }
            val dir = modelsDirForScope(if (scopeId == DEVICE_SHARED_USER_ID) SHARED_DIR_NAME else scopeId)
            runCatching { File(dir, "${entity.modelId}.part").delete() }
            modelDao.deleteById(scopeId, entity.modelId)

            val remainingReady = getReadySharedModelsOrdered()
            val fallback = remainingReady.firstOrNull()
            prefsStore.updateDeviceQwenDownloadPrefs { current ->
                if (fallback != null) {
                    current.copy(
                        selectedModelId = fallback.modelId,
                        status = ModelDownloadState.READY.wireValue,
                        pausedByUser = false,
                        lastError = "",
                        downloadedBytes = fallback.actualSizeBytes,
                        totalBytes = fallback.expectedSizeBytes
                    )
                } else {
                    current.copy(
                        selectedModelId = "",
                        status = ModelDownloadState.IDLE.wireValue,
                        pausedByUser = false,
                        lastError = "",
                        downloadedBytes = 0L,
                        totalBytes = 0L
                    )
                }
            }
        }
    }

    internal fun resolveCandidateUrls(spec: CatalogModelSpec): List<String> = buildList {
        add(spec.downloadUrl)
        spec.mirrorUrls.forEach { m ->
            if (m.isNotBlank() && m != spec.downloadUrl) add(m)
        }
        if (spec.downloadUrl.startsWith("https://huggingface.co/", ignoreCase = true)) {
            val withoutQuery = spec.downloadUrl.substringBefore("?download=true")
            if (withoutQuery != spec.downloadUrl) add(withoutQuery)
            val hfMirror = spec.downloadUrl.replaceFirst("https://huggingface.co/", "https://hf-mirror.com/", ignoreCase = true)
            if (hfMirror != spec.downloadUrl) add(hfMirror)
        }
    }.distinct()

    private fun parseTotalBytesFromContentRange(header: String?): Long {
        if (header.isNullOrBlank()) return -1L
        val slash = header.lastIndexOf('/')
        if (slash < 0 || slash == header.lastIndex) return -1L
        return header.substring(slash + 1).trim().toLongOrNull() ?: -1L
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val DEVICE_SHARED_USER_ID = "__device_shared__"
        private const val SHARED_DIR_NAME = "shared"
        const val QWEN3_DOWNLOAD_WORK_NAME = "jasper_qwen3_1_7b_download"
        const val ENGINE_TYPE_GGUF_LLAMA = "gguf_llama"

        // Tier 1: Ultra Lightweight (< 3 GB RAM)
        const val SMOLLM2_360M_MODEL_ID = "smollm2_360m_instruct_q4_k_m"
        val SMOLLM2_360M_SPEC = CatalogModelSpec(
            modelId = SMOLLM2_360M_MODEL_ID,
            displayName = "SmolLM2 360M Instruct",
            repoId = "bartowski/SmolLM2-360M-Instruct-GGUF",
            fileName = "SmolLM2-360M-Instruct-Q4_K_M.gguf",
            downloadUrl = "https://huggingface.co/bartowski/SmolLM2-360M-Instruct-GGUF/resolve/main/SmolLM2-360M-Instruct-Q4_K_M.gguf?download=true",
            expectedSizeBytes = 270590880L,
            sha256Hex = "2fa3f013dcdd7b99f9b237717fa0b12d75bbb89984cc1274be1471a465bac9c2",
            minRamMb = 1400L,
            parameterLabel = "360M",
            quantization = "Q4_K_M GGUF",
            description = "Minimal-footprint offline model built for tight storage and low-memory devices.",
            tier = ModelTier.ULTRA_LIGHTWEIGHT
        )

        const val QWEN3_0_6B_MODEL_ID = "qwen3_0_6b_instruct_q4_k_m"
        val QWEN3_0_6B_SPEC = CatalogModelSpec(
            modelId = QWEN3_0_6B_MODEL_ID,
            displayName = "Qwen3 0.6B Instruct",
            repoId = "unsloth/Qwen3-0.6B-GGUF",
            fileName = "Qwen3-0.6B-Q4_K_M.gguf",
            downloadUrl = "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_K_M.gguf?download=true",
            expectedSizeBytes = 396705472L,
            sha256Hex = "ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a",
            minRamMb = 1800L,
            parameterLabel = "0.6B",
            quantization = "Q4_K_M GGUF",
            description = "Ultra-lightweight model designed for 2–3 GB RAM phones for fast, reliable offline replies.",
            tier = ModelTier.ULTRA_LIGHTWEIGHT
        )

        // Tier 2: Lightweight (3–4 GB RAM)
        const val GEMMA3_1B_MODEL_ID = "gemma_3_1b_it_q4_k_m"
        val GEMMA3_1B_SPEC = CatalogModelSpec(
            modelId = GEMMA3_1B_MODEL_ID,
            displayName = "Gemma 3 1B Instruct",
            repoId = "bartowski/google_gemma-3-1b-it-GGUF",
            fileName = "google_gemma-3-1b-it-Q4_K_M.gguf",
            downloadUrl = "https://huggingface.co/bartowski/google_gemma-3-1b-it-GGUF/resolve/main/google_gemma-3-1b-it-Q4_K_M.gguf?download=true",
            expectedSizeBytes = 806058496L,
            sha256Hex = "12bf0fff8815d5f73a3c9b586bd8fee8e7b248c935de70dec367679873d0f29d",
            minRamMb = 2800L,
            parameterLabel = "1B",
            quantization = "Q4_K_M GGUF",
            description = "Compact Gemma 3 model offering clear everyday phrasing on 3–4 GB RAM phones.",
            tier = ModelTier.LIGHTWEIGHT
        )

        const val LLAMA_3_2_1B_MODEL_ID = "llama_3_2_1b_instruct_q4_k_m"
        val LLAMA_3_2_1B_SPEC = CatalogModelSpec(
            modelId = LLAMA_3_2_1B_MODEL_ID,
            displayName = "Llama 3.2 1B Instruct",
            repoId = "bartowski/Llama-3.2-1B-Instruct-GGUF",
            fileName = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            downloadUrl = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf?download=true",
            expectedSizeBytes = 807694464L,
            sha256Hex = "6f85a640a97cf2bf5b8e764087b1e83da0fdb51d7c9fab7d0fece9385611df83",
            minRamMb = 2850L,
            parameterLabel = "1B",
            quantization = "Q4_K_M GGUF",
            description = "Compact 1B instruction model balancing speed and reasoning on 3–4 GB RAM devices.",
            tier = ModelTier.LIGHTWEIGHT
        )

        // Tier 3: Balanced (4–6 GB RAM)
        const val SMOLLM2_1_7B_MODEL_ID = "smollm2_1_7b_instruct_q4_k_m"
        val SMOLLM2_1_7B_SPEC = CatalogModelSpec(
            modelId = SMOLLM2_1_7B_MODEL_ID,
            displayName = "SmolLM2 1.7B Instruct",
            repoId = "bartowski/SmolLM2-1.7B-Instruct-GGUF",
            fileName = "SmolLM2-1.7B-Instruct-Q4_K_M.gguf",
            downloadUrl = "https://huggingface.co/bartowski/SmolLM2-1.7B-Instruct-GGUF/resolve/main/SmolLM2-1.7B-Instruct-Q4_K_M.gguf?download=true",
            expectedSizeBytes = 1055609824L,
            sha256Hex = "77665ea4815999596525c636fbeb56ba8b080b46ae85efef4f0d986a139834d7",
            minRamMb = 3100L,
            parameterLabel = "1.7B",
            quantization = "Q4_K_M GGUF",
            description = "Efficient 1.7B offline model with strong summarization and lower storage footprint.",
            tier = ModelTier.BALANCED
        )

        const val QWEN3_MODEL_ID = "qwen3_1_7b_instruct_q4_k_m"
        const val QWEN3_REPO_ID = "ggml-org/Qwen3-1.7B-GGUF"
        const val QWEN3_FILE_NAME = "Qwen3-1.7B-Q4_K_M.gguf"
        const val QWEN3_URL = "https://huggingface.co/ggml-org/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q4_K_M.gguf?download=true"
        const val QWEN3_SIZE_BYTES = 1282439264L
        const val QWEN3_SHA256 = "d2387ca2dbfee2ffabce7120d3770dadca0b293052bc2f0e138fdc940d9bc7b5"

        val QWEN3_SPEC = CatalogModelSpec(
            modelId = QWEN3_MODEL_ID,
            displayName = "Qwen3 1.7B Instruct",
            repoId = QWEN3_REPO_ID,
            fileName = QWEN3_FILE_NAME,
            downloadUrl = QWEN3_URL,
            expectedSizeBytes = QWEN3_SIZE_BYTES,
            sha256Hex = QWEN3_SHA256,
            minRamMb = DeviceCapabilityChecker.QWEN3_1_7B_MIN_RAM_MB,
            parameterLabel = "1.7B",
            quantization = "Q4_K_M GGUF",
            description = "Balanced general-purpose offline model for 4–6 GB RAM smartphones.",
            tier = ModelTier.BALANCED
        )

        // Tier 4: Advanced (8 GB+ RAM)
        const val QWEN2_5_3B_MODEL_ID = "qwen2_5_3b_instruct_q4_k_m"
        val QWEN2_5_3B_SPEC = CatalogModelSpec(
            modelId = QWEN2_5_3B_MODEL_ID,
            displayName = "Qwen2.5 3B Instruct",
            repoId = "Qwen/Qwen2.5-3B-Instruct-GGUF",
            fileName = "qwen2.5-3b-instruct-q4_k_m.gguf",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf?download=true",
            expectedSizeBytes = 2104932768L,
            sha256Hex = "626b4a6678b86442240e33df819e00132d3ba7dddfe1cdc4fbb18e0a9615c62d",
            minRamMb = 6800L,
            parameterLabel = "3B",
            quantization = "Q4_K_M GGUF",
            description = "High-capability 3B offline model for flagship 8 GB+ RAM devices.",
            tier = ModelTier.ADVANCED
        )

        fun defaultCuratedCatalog(): List<CatalogModelSpec> = listOf(
            SMOLLM2_360M_SPEC,
            QWEN3_0_6B_SPEC,
            GEMMA3_1B_SPEC,
            LLAMA_3_2_1B_SPEC,
            SMOLLM2_1_7B_SPEC,
            QWEN3_SPEC,
            QWEN2_5_3B_SPEC
        )
    }
}
