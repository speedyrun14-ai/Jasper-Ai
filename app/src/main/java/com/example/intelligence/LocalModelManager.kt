package com.example.intelligence

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.core.DeviceCapabilityChecker
import com.example.core.DeviceCapabilityReport
import com.example.data.local.DownloadedModelDao
import com.example.data.local.DownloadedModelEntity
import com.example.data.remote.KnowledgeApiService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
    val isLiveDiscovered: Boolean = false
) {
    val sizeMb: Long get() = (expectedSizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
}

data class ModelDownloadProgress(
    val modelId: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val statusText: String,
    val isDownloading: Boolean
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

class LocalModelManager(
    private val context: Context,
    private val modelDao: DownloadedModelDao,
    private val apiService: KnowledgeApiService
) {
    private val modelsRootDir: File = File(context.filesDir, "jasper_models").apply { mkdirs() }

    private fun userModelsDir(userId: String): File {
        val safeUid = userId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "default" }
        return File(modelsRootDir, safeUid).apply { mkdirs() }
    }

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile
    private var activeCall: Call? = null

    @Volatile
    private var cancelledByUser = false

    private val _downloadProgress = MutableStateFlow<ModelDownloadProgress?>(null)
    val downloadProgress: StateFlow<ModelDownloadProgress?> = _downloadProgress.asStateFlow()

    private val _discoveredCatalog = MutableStateFlow<List<CatalogModelSpec>>(defaultCuratedCatalog())
    val discoveredCatalog: StateFlow<List<CatalogModelSpec>> = _discoveredCatalog.asStateFlow()

    private val _discoveryStatus = MutableStateFlow<String?>(null)
    val discoveryStatus: StateFlow<String?> = _discoveryStatus.asStateFlow()

    private fun defaultCuratedCatalog(): List<CatalogModelSpec> = listOf(
        CatalogModelSpec(
            modelId = "litert_qwen2_5_0_5b",
            displayName = "Qwen 2.5 0.5B",
            repoId = "litert-community/Qwen2.5-0.5B-Instruct",
            fileName = "Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
            downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/main/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
            expectedSizeBytes = 520L * 1024L * 1024L,
            sha256Hex = "",
            minRamMb = 2400L,
            parameterLabel = "0.5B",
            quantization = "INT8",
            description = "Compact model suitable for everyday offline conversations."
        ),
        CatalogModelSpec(
            modelId = "litert_qwen2_5_1_5b",
            displayName = "Qwen 2.5 1.5B",
            repoId = "litert-community/Qwen2.5-1.5B-Instruct",
            fileName = "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
            downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
            expectedSizeBytes = 1550L * 1024L * 1024L,
            sha256Hex = "",
            minRamMb = 4500L,
            parameterLabel = "1.5B",
            quantization = "INT8",
            description = "Balanced offline reasoning and writing model for devices with more memory."
        ),
        CatalogModelSpec(
            modelId = "litert_smollm_135m",
            displayName = "SmolLM 135M",
            repoId = "litert-community/SmolLM-135M-Instruct",
            fileName = "SmolLM-135M-Instruct_multi-prefill-seq_q8_ekv1280.task",
            downloadUrl = "https://huggingface.co/litert-community/SmolLM-135M-Instruct/resolve/main/SmolLM-135M-Instruct_multi-prefill-seq_q8_ekv1280.task",
            expectedSizeBytes = 155L * 1024L * 1024L,
            sha256Hex = "",
            minRamMb = 2000L,
            parameterLabel = "135M",
            quantization = "INT8",
            description = "Ultra-lightweight model for low-storage or low-memory devices."
        )
    )

    suspend fun refreshHuggingFaceDiscovery(): Result<List<CatalogModelSpec>> {
        _discoveryStatus.value = "Checking available offline models..."
        return apiService.discoverHuggingFaceLiteRtModels().fold(
            onSuccess = { remoteModels ->
                val specs = remoteModels.map { rm ->
                    val sizeMb = rm.sizeBytes / (1024L * 1024L)
                    val inferredRam = when {
                        sizeMb < 350 -> 2000L
                        sizeMb < 900 -> 2800L
                        else -> 4500L
                    }
                    CatalogModelSpec(
                        modelId = "hf_${rm.repoId}_${rm.fileName}".lowercase().replace(Regex("[^a-z0-9_]"), "_").take(80),
                        displayName = rm.displayName,
                        repoId = rm.repoId,
                        fileName = rm.fileName,
                        downloadUrl = rm.downloadUrl,
                        expectedSizeBytes = rm.sizeBytes,
                        sha256Hex = rm.sha256Hex,
                        minRamMb = inferredRam,
                        parameterLabel = if (sizeMb < 350) "Compact" else if (sizeMb < 900) "Small" else "Medium",
                        quantization = "Quantized",
                        description = "${rm.description} • ${rm.downloads} downloads",
                        isLiveDiscovered = true
                    )
                }
                if (specs.isNotEmpty()) {
                    _discoveredCatalog.value = specs
                    _discoveryStatus.value = "Found ${specs.size} downloadable offline model(s)."
                } else {
                    _discoveryStatus.value = "Showing curated offline models."
                }
                Result.success(_discoveredCatalog.value)
            },
            onFailure = { e ->
                _discoveryStatus.value = "Could not refresh list: ${e.localizedMessage ?: "Network unavailable"}"
                Result.failure(e)
            }
        )
    }

    suspend fun downloadModel(
        userId: String,
        spec: CatalogModelSpec,
        capabilities: DeviceCapabilityReport
    ): Result<DownloadedModelEntity> = withContext(Dispatchers.IO) {
        val fit = DeviceCapabilityChecker.checkModelFit(capabilities, spec.sizeMb, spec.minRamMb)
        if (!fit.canDownload) {
            return@withContext Result.failure(IllegalStateException(fit.reason))
        }

        cancelledByUser = false
        val userDir = userModelsDir(userId)
        val partFile = File(userDir, "${spec.modelId}.part")
        val finalFile = File(userDir, "${spec.modelId}_${spec.fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}")
        val existingBytes = if (partFile.exists()) partFile.length() else 0L

        try {
            _downloadProgress.value = ModelDownloadProgress(
                modelId = spec.modelId,
                bytesDownloaded = existingBytes,
                totalBytes = spec.expectedSizeBytes,
                statusText = "Starting download...",
                isDownloading = true
            )

            val reqBuilder = Request.Builder()
                .url(spec.downloadUrl)
                .header("User-Agent", "JasperAssistant/1.0 (Android)")
            if (existingBytes > 0L) {
                reqBuilder.header("Range", "bytes=$existingBytes-")
            }

            val call = downloadClient.newCall(reqBuilder.build())
            activeCall = call

            call.execute().use { response ->
                if (response.code == 416 && partFile.exists()) {
                    partFile.delete()
                }
                if (!response.isSuccessful && response.code != 206) {
                    val hint = if (response.code == 401 || response.code == 403 || response.code == 404) {
                        " (Model URL returned HTTP ${response.code}; use Refresh Discovery or Import Local .task File)"
                    } else ""
                    return@withContext Result.failure(
                        IllegalStateException("Download failed: HTTP ${response.code}$hint")
                    )
                }

                val isResumed = response.code == 206
                val contentLength = response.body?.contentLength() ?: -1L
                val totalBytes = when {
                    isResumed && contentLength > 0L -> existingBytes + contentLength
                    contentLength > 0L -> contentLength
                    else -> spec.expectedSizeBytes
                }

                val input = response.body?.byteStream()
                    ?: return@withContext Result.failure(IllegalStateException("Empty response body"))

                FileOutputStream(partFile, isResumed).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = if (isResumed) existingBytes else 0L
                    var lastEmit = 0L
                    while (true) {
                        if (cancelledByUser) {
                            throw CancellationException("Download cancelled by user")
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit > 250L) {
                            lastEmit = now
                            _downloadProgress.value = ModelDownloadProgress(
                                modelId = spec.modelId,
                                bytesDownloaded = downloaded,
                                totalBytes = totalBytes,
                                statusText = "${downloaded / (1024 * 1024)} MB / ${totalBytes / (1024 * 1024)} MB",
                                isDownloading = true
                            )
                        }
                    }
                    out.flush()
                }
            }

            if (cancelledByUser) {
                return@withContext Result.failure(CancellationException("Download cancelled by user"))
            }

            _downloadProgress.value = ModelDownloadProgress(
                modelId = spec.modelId,
                bytesDownloaded = partFile.length(),
                totalBytes = partFile.length(),
                statusText = "Verifying file integrity...",
                isDownloading = true
            )

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            val actualSize = finalFile.length()
            if (actualSize < 1024L * 1024L) {
                finalFile.delete()
                return@withContext Result.failure(
                    IllegalStateException("Downloaded file is unexpectedly small ($actualSize bytes); aborted.")
                )
            }

            val actualSha = computeSha256(finalFile)
            val verified = if (spec.sha256Hex.isNotBlank()) {
                actualSha.equals(spec.sha256Hex, ignoreCase = true)
            } else {
                true
            }

            if (!verified) {
                finalFile.delete()
                return@withContext Result.failure(
                    IllegalStateException("SHA-256 checksum mismatch after download.")
                )
            }

            val entity = DownloadedModelEntity(
                modelId = spec.modelId,
                userId = userId,
                displayName = spec.displayName,
                repoId = spec.repoId,
                fileName = spec.fileName,
                downloadUrl = spec.downloadUrl,
                localPath = finalFile.absolutePath,
                expectedSizeBytes = spec.expectedSizeBytes,
                actualSizeBytes = actualSize,
                sha256Hex = actualSha,
                verified = verified,
                minRamMb = spec.minRamMb,
                parameterLabel = spec.parameterLabel,
                quantization = spec.quantization,
                engineType = "mediapipe_task",
                downloadedAtMillis = System.currentTimeMillis()
            )
            modelDao.upsert(entity)
            _downloadProgress.value = null
            Result.success(entity)
        } catch (e: CancellationException) {
            _downloadProgress.value = null
            Result.failure(e)
        } catch (e: Exception) {
            _downloadProgress.value = null
            Result.failure(e)
        } finally {
            activeCall = null
        }
    }

    fun cancelActiveDownload() {
        cancelledByUser = true
        activeCall?.cancel()
        _downloadProgress.value = null
    }

    suspend fun importLocalModelUri(userId: String, uri: Uri): Result<DownloadedModelEntity> =
        withContext(Dispatchers.IO) {
            try {
                var fileName = "custom_model.task"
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

                if (!fileName.endsWith(".task", ignoreCase = true) && !fileName.endsWith(".bin", ignoreCase = true)) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Unsupported model file '$fileName'. Please select a compatible .task or .bin model file.")
                    )
                }

                val modelId = "local_${System.currentTimeMillis()}"
                val userDir = userModelsDir(userId)
                val destFile = File(userDir, "${modelId}_${fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                } ?: return@withContext Result.failure(IllegalStateException("Could not open selected model file."))

                val actualSize = destFile.length()
                val sha = computeSha256(destFile)
                val entity = DownloadedModelEntity(
                    modelId = modelId,
                    userId = userId,
                    displayName = fileName.substringBeforeLast('.'),
                    repoId = "local-import",
                    fileName = fileName,
                    downloadUrl = uri.toString(),
                    localPath = destFile.absolutePath,
                    expectedSizeBytes = size.takeIf { it > 0L } ?: actualSize,
                    actualSizeBytes = actualSize,
                    sha256Hex = sha,
                    verified = true,
                    minRamMb = 2400L,
                    parameterLabel = "Local",
                    quantization = "Imported",
                    engineType = "mediapipe_task",
                    downloadedAtMillis = System.currentTimeMillis()
                )
                modelDao.upsert(entity)
                Result.success(entity)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun deleteModel(userId: String, entity: DownloadedModelEntity) {
        withContext(Dispatchers.IO) {
            val otherRefs = modelDao.countOtherUsersReferencingPath(entity.localPath, userId)
            if (otherRefs == 0) {
                runCatching { File(entity.localPath).delete() }
            }
            runCatching { File(userModelsDir(userId), "${entity.modelId}.part").delete() }
            modelDao.deleteById(userId, entity.modelId)
        }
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
}
