package com.example.core

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import java.io.File

data class DeviceCapabilityReport(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val freeStorageMb: Long,
    val cpuCores: Int,
    val supportedAbis: List<String>,
    val isArm64: Boolean,
    val supportsMediaPipeLocalLlm: Boolean,
    val recommendedMaxModelMb: Long,
    val limitationSummary: String
)

object DeviceCapabilityChecker {

    fun inspect(context: Context): DeviceCapabilityReport {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val availableRamMb = memInfo.availMem / (1024L * 1024L)

        val modelsDir = File(context.filesDir, "jasper_models").apply { mkdirs() }
        val freeStorageMb = try {
            val stat = StatFs(modelsDir.absolutePath)
            (stat.availableBlocksLong * stat.blockSizeLong) / (1024L * 1024L)
        } catch (_: Exception) {
            0L
        }

        val abis = Build.SUPPORTED_ABIS?.toList() ?: emptyList()
        val isArm64 = abis.any { it.contains("arm64", ignoreCase = true) }
        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        // MediaPipe GenAI native C++ inference kernels require arm64-v8a on physical Android devices
        // and sufficient RAM (at least ~2.5 GB total RAM for tiny quantized models).
        val supportsMediaPipe = isArm64 && totalRamMb >= 2400L

        val recommendedMaxMb = when {
            !isArm64 -> 0L
            totalRamMb < 2400L -> 0L
            totalRamMb < 4200L -> 600L
            totalRamMb < 6500L -> 1600L
            else -> 3200L
        }

        val limitationSummary = buildString {
            if (!isArm64) {
                append("Device ABI (${abis.firstOrNull() ?: "unknown"}) is not arm64-v8a; MediaPipe on-device LLM native execution requires an arm64 Android device. ")
            } else if (totalRamMb < 2400L) {
                append("Device has ${totalRamMb} MB RAM, which is below the ~2.4 GB minimum for stable on-device LLM weights. ")
            } else if (totalRamMb < 4200L) {
                append("Device has ${totalRamMb} MB RAM — compact models under 600 MB are recommended. ")
            } else {
                append("Device is arm64-v8a with ${totalRamMb} MB RAM and ${freeStorageMb} MB free storage — compatible with quantized local models. ")
            }
            append("Intelligent Fallback Engine, offline tools, and public knowledge retrieval work on all devices.")
        }

        return DeviceCapabilityReport(
            totalRamMb = totalRamMb,
            availableRamMb = availableRamMb,
            freeStorageMb = freeStorageMb,
            cpuCores = cpuCores,
            supportedAbis = abis,
            isArm64 = isArm64,
            supportsMediaPipeLocalLlm = supportsMediaPipe,
            recommendedMaxModelMb = recommendedMaxMb,
            limitationSummary = limitationSummary
        )
    }

    fun checkModelFit(
        report: DeviceCapabilityReport,
        modelSizeMb: Long,
        minRamMb: Long
    ): ModelCompatibilityResult {
        if (!report.isArm64) {
            return ModelCompatibilityResult(
                compatible = false,
                canDownload = true,
                reason = "Requires arm64-v8a hardware for MediaPipe native execution (current ABI: ${report.supportedAbis.firstOrNull() ?: "unknown"})."
            )
        }
        if (report.freeStorageMb < modelSizeMb + 250L) {
            return ModelCompatibilityResult(
                compatible = false,
                canDownload = false,
                reason = "Insufficient storage: needs ~${modelSizeMb + 250} MB free, only ${report.freeStorageMb} MB available."
            )
        }
        if (report.totalRamMb < minRamMb) {
            return ModelCompatibilityResult(
                compatible = false,
                canDownload = true,
                reason = "Low RAM warning: requires ~${minRamMb} MB total RAM, device reports ${report.totalRamMb} MB."
            )
        }
        return ModelCompatibilityResult(
            compatible = true,
            canDownload = true,
            reason = "Compatible (${report.availableRamMb} MB RAM free, ${report.freeStorageMb} MB storage free)."
        )
    }
}

data class ModelCompatibilityResult(
    val compatible: Boolean,
    val canDownload: Boolean,
    val reason: String
)
