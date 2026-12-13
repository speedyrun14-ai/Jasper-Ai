package com.example.core

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import java.io.File

enum class ModelTier(
    val wireValue: String,
    val label: String,
    val ramRangeLabel: String
) {
    ULTRA_LIGHTWEIGHT("TIER_1", "Tier 1 • Ultra Lightweight", "< 3 GB RAM"),
    LIGHTWEIGHT("TIER_2", "Tier 2 • Lightweight", "3–4 GB RAM"),
    BALANCED("TIER_3", "Tier 3 • Balanced", "4–6 GB RAM"),
    ADVANCED("TIER_4", "Tier 4 • Advanced", "8 GB+ RAM")
}

enum class MemoryPressureLevel(val label: String) {
    LOW("Low"),
    MODERATE("Moderate"),
    HIGH("High"),
    CRITICAL("Critical")
}

enum class ThermalState(val label: String) {
    NOMINAL("Normal"),
    LIGHT("Warm"),
    MODERATE("Elevated"),
    SEVERE("Throttled"),
    UNAVAILABLE("Unknown")
}

data class DeviceCapabilityReport(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val freeStorageMb: Long,
    val cpuCores: Int,
    val supportedAbis: List<String>,
    val isArm64: Boolean,
    val supportsMediaPipeLocalLlm: Boolean,
    val recommendedMaxModelMb: Long,
    val limitationSummary: String,
    val realisticAvailableRamMb: Long = (availableRamMb - DeviceCapabilityChecker.OS_UI_RAM_RESERVE_MB).coerceAtLeast(0L),
    val lowMemoryFlag: Boolean = false,
    val memoryPressure: MemoryPressureLevel = DeviceCapabilityChecker.classifyMemoryPressure(
        totalRamMb = totalRamMb,
        availableRamMb = availableRamMb,
        lowMemoryFlag = false
    ),
    val thermalState: ThermalState = ThermalState.NOMINAL,
    val androidVersionLabel: String = "Android ${Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT}",
    val sdkInt: Int = Build.VERSION.SDK_INT
)

data class OfflineModelAssessment(
    val compatible: Boolean,
    val canDownload: Boolean,
    val recommendedThreads: Int,
    val recommendedContextSize: Int,
    val reason: String
)

object DeviceCapabilityChecker {

    const val OS_UI_RAM_RESERVE_MB = 650L
    const val STORAGE_HEADROOM_MB = 320L
    const val QWEN3_1_7B_SIZE_MB = 1223L
    const val QWEN3_1_7B_MIN_RAM_MB = 3200L
    const val QWEN3_STORAGE_HEADROOM_MB = 450L

    internal fun classifyMemoryPressure(
        totalRamMb: Long,
        availableRamMb: Long,
        lowMemoryFlag: Boolean
    ): MemoryPressureLevel {
        if (lowMemoryFlag || availableRamMb < 450L) return MemoryPressureLevel.CRITICAL
        val freeRatio = if (totalRamMb > 0L) availableRamMb.toFloat() / totalRamMb.toFloat() else 0f
        return when {
            availableRamMb < 750L || freeRatio < 0.16f -> MemoryPressureLevel.HIGH
            availableRamMb < 1300L || freeRatio < 0.28f -> MemoryPressureLevel.MODERATE
            else -> MemoryPressureLevel.LOW
        }
    }

    private fun readThermalState(context: Context): ThermalState {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ThermalState.UNAVAILABLE
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return ThermalState.UNAVAILABLE
        return runCatching {
            when (pm.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> ThermalState.NOMINAL
                PowerManager.THERMAL_STATUS_LIGHT -> ThermalState.LIGHT
                PowerManager.THERMAL_STATUS_MODERATE -> ThermalState.MODERATE
                PowerManager.THERMAL_STATUS_SEVERE,
                PowerManager.THERMAL_STATUS_CRITICAL,
                PowerManager.THERMAL_STATUS_EMERGENCY,
                PowerManager.THERMAL_STATUS_SHUTDOWN -> ThermalState.SEVERE
                else -> ThermalState.UNAVAILABLE
            }
        }.getOrDefault(ThermalState.UNAVAILABLE)
    }

    fun inspect(context: Context): DeviceCapabilityReport {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val availableRamMb = memInfo.availMem / (1024L * 1024L)
        val realisticAvailableRamMb = (availableRamMb - OS_UI_RAM_RESERVE_MB).coerceAtLeast(0L)
        val lowMem = memInfo.lowMemory
        val pressure = classifyMemoryPressure(totalRamMb, availableRamMb, lowMem)
        val thermalState = readThermalState(context)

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

        val supportsLocalLlm = isArm64 && totalRamMb >= 1800L
        val recommendedMaxMb = when {
            !isArm64 -> 0L
            totalRamMb < 1800L -> 0L
            totalRamMb < 2900L -> 520L
            totalRamMb < 3500L -> 950L
            totalRamMb < 6800L -> 1600L
            else -> 2600L
        }

        val androidLabel = "Android ${Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT} (API ${Build.VERSION.SDK_INT})"
        val limitationSummary = buildString {
            if (!isArm64) {
                append("Device ABI (${abis.firstOrNull() ?: "unknown"}) is not 64-bit ARM (arm64-v8a). ")
            } else if (totalRamMb < 1800L) {
                append("Device has $totalRamMb MB RAM, below the 1.8 GB minimum for offline AI. ")
            } else if (totalRamMb < 2900L) {
                append("Device has $totalRamMb MB RAM — Tier 1 Ultra Lightweight models (~380 MB) are recommended for smooth performance. ")
            } else if (totalRamMb < 3500L) {
                append("Device has $totalRamMb MB RAM — Tier 2 Lightweight models (~770 MB) are recommended. ")
            } else if (totalRamMb < 6800L) {
                append("Device has $totalRamMb MB RAM — Tier 3 Balanced models (~1.2 GB) are recommended. ")
            } else {
                append("Device has $totalRamMb MB RAM and $freeStorageMb MB free storage — ready for Tier 4 Advanced offline models. ")
            }
            append("Online AI and local tools remain available anytime.")
        }

        return DeviceCapabilityReport(
            totalRamMb = totalRamMb,
            availableRamMb = availableRamMb,
            freeStorageMb = freeStorageMb,
            cpuCores = cpuCores,
            supportedAbis = abis,
            isArm64 = isArm64,
            supportsMediaPipeLocalLlm = supportsLocalLlm,
            recommendedMaxModelMb = recommendedMaxMb,
            limitationSummary = limitationSummary,
            realisticAvailableRamMb = realisticAvailableRamMb,
            lowMemoryFlag = lowMem,
            memoryPressure = pressure,
            thermalState = thermalState,
            androidVersionLabel = androidLabel,
            sdkInt = Build.VERSION.SDK_INT
        )
    }

    fun recommendedThreads(report: DeviceCapabilityReport): Int {
        val base = if (report.cpuCores >= 6) {
            (report.cpuCores - 2).coerceIn(4, 6)
        } else {
            (report.cpuCores - 1).coerceIn(2, 4)
        }
        val thermalCapped = when (report.thermalState) {
            ThermalState.SEVERE -> base.coerceAtMost(2)
            ThermalState.MODERATE, ThermalState.LIGHT -> base.coerceAtMost(4)
            else -> base
        }
        return when (report.memoryPressure) {
            MemoryPressureLevel.CRITICAL -> thermalCapped.coerceAtMost(2)
            MemoryPressureLevel.HIGH -> thermalCapped.coerceAtMost(3)
            MemoryPressureLevel.MODERATE -> thermalCapped.coerceAtMost(4)
            else -> thermalCapped
        }
    }

    fun recommendedContextSize(report: DeviceCapabilityReport, modelSizeMb: Long): Int = when {
        report.memoryPressure == MemoryPressureLevel.CRITICAL -> 768
        report.memoryPressure == MemoryPressureLevel.HIGH || report.totalRamMb < 4200L -> 1024
        report.totalRamMb < 6500L && modelSizeMb <= 900L -> 1536
        else -> 2048
    }

    fun estimateModelRamMb(modelSizeMb: Long, contextSize: Int): Long {
        val kvOverheadMb = (contextSize / 512L) * 48L + 120L
        return (modelSizeMb + kvOverheadMb).coerceAtLeast(1L)
    }

    fun assessModelCompatibility(
        report: DeviceCapabilityReport,
        modelSizeMb: Long,
        minRamMb: Long,
        modelDisplayName: String = "this model",
        storageHeadroomMb: Long = STORAGE_HEADROOM_MB
    ): OfflineModelAssessment {
        val threads = recommendedThreads(report)
        val ctx = recommendedContextSize(report, modelSizeMb)
        val requiredStorageMb = modelSizeMb + storageHeadroomMb

        if (!report.isArm64) {
            return OfflineModelAssessment(
                compatible = false,
                canDownload = false,
                recommendedThreads = threads,
                recommendedContextSize = ctx,
                reason = "Requires an arm64-v8a Android device (detected: ${report.supportedAbis.firstOrNull() ?: "unknown"})."
            )
        }
        if (report.freeStorageMb < requiredStorageMb) {
            return OfflineModelAssessment(
                compatible = false,
                canDownload = false,
                recommendedThreads = threads,
                recommendedContextSize = ctx,
                reason = "Insufficient storage for $modelDisplayName: needs ~$requiredStorageMb MB free, only ${report.freeStorageMb} MB available."
            )
        }
        if (report.totalRamMb < minRamMb) {
            return OfflineModelAssessment(
                compatible = false,
                canDownload = false,
                recommendedThreads = threads,
                recommendedContextSize = ctx,
                reason = "Needs ~$minRamMb MB total RAM for stable offline runs (device reports ${report.totalRamMb} MB)."
            )
        }
        val headroomWarning = report.memoryPressure == MemoryPressureLevel.CRITICAL && modelSizeMb > 650L
        if (headroomWarning) {
            return OfflineModelAssessment(
                compatible = false,
                canDownload = false,
                recommendedThreads = threads,
                recommendedContextSize = ctx,
                reason = "Memory pressure is critical (${report.availableRamMb} MB free). Use a Tier 1 ultra-lightweight model or free RAM first."
            )
        }

        return OfflineModelAssessment(
            compatible = true,
            canDownload = true,
            recommendedThreads = threads,
            recommendedContextSize = ctx,
            reason = "Compatible with ${report.totalRamMb} MB RAM (~${report.realisticAvailableRamMb} MB usable headroom) and ${report.freeStorageMb} MB free storage."
        )
    }

    fun <T> selectBestCompatibleSpec(
        report: DeviceCapabilityReport,
        specs: List<T>,
        sizeMbOf: (T) -> Long,
        minRamMbOf: (T) -> Long,
        tierOrderOf: (T) -> Int,
        displayNameOf: (T) -> String
    ): T? {
        if (!report.isArm64) return null
        val compatible = specs.filter { spec ->
            assessModelCompatibility(
                report = report,
                modelSizeMb = sizeMbOf(spec),
                minRamMb = minRamMbOf(spec),
                modelDisplayName = displayNameOf(spec)
            ).compatible
        }
        return compatible.maxWithOrNull(
            compareBy<T> { tierOrderOf(it) }.thenBy { minRamMbOf(it) }
        )
    }

    fun checkModelFit(
        report: DeviceCapabilityReport,
        modelSizeMb: Long,
        minRamMb: Long
    ): ModelCompatibilityResult {
        val assessment = assessModelCompatibility(
            report = report,
            modelSizeMb = modelSizeMb,
            minRamMb = minRamMb,
            storageHeadroomMb = 250L
        )
        return ModelCompatibilityResult(
            compatible = assessment.compatible,
            canDownload = assessment.canDownload,
            reason = assessment.reason
        )
    }

    fun checkQwen3Fit(
        report: DeviceCapabilityReport,
        modelSizeMb: Long = QWEN3_1_7B_SIZE_MB,
        minRamMb: Long = QWEN3_1_7B_MIN_RAM_MB,
        requiredFreeStorageMb: Long = modelSizeMb + QWEN3_STORAGE_HEADROOM_MB
    ): Qwen3CapabilityStatus {
        val assessment = assessModelCompatibility(
            report = report,
            modelSizeMb = modelSizeMb,
            minRamMb = minRamMb,
            modelDisplayName = "Offline Assistant",
            storageHeadroomMb = (requiredFreeStorageMb - modelSizeMb).coerceAtLeast(0L)
        )
        val updatedReason = if (assessment.compatible) {
            "Device ready for offline AI (${report.totalRamMb} MB RAM, ${report.freeStorageMb} MB free storage)."
        } else {
            assessment.reason
        }
        return Qwen3CapabilityStatus(
            compatible = assessment.compatible,
            canAutoDownload = assessment.compatible,
            recommendedThreads = assessment.recommendedThreads,
            recommendedContextSize = assessment.recommendedContextSize,
            reason = updatedReason
        )
    }
}

data class ModelCompatibilityResult(
    val compatible: Boolean,
    val canDownload: Boolean,
    val reason: String
)

data class Qwen3CapabilityStatus(
    val compatible: Boolean,
    val canAutoDownload: Boolean,
    val recommendedThreads: Int,
    val recommendedContextSize: Int,
    val reason: String
)
