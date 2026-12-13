package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.Conciseness
import com.example.data.model.ResponseStyle
import com.example.data.model.UserSettingsRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.jasperDataStore: DataStore<Preferences> by preferencesDataStore(name = "jasper_prefs")

data class NotificationPreferences(
    val notificationsEnabled: Boolean = true,
    val dailyEngagementEnabled: Boolean = true,
    val responseReadyEnabled: Boolean = true,
    val lastEngagementIndex: Int = -1,
    val lastEngagementSentAtMillis: Long = 0L,
    val dailySentDateKey: String = "",
    val dailySentCount: Int = 0,
    val permissionAskedOnce: Boolean = false
)

enum class DownloadPromptDecision(val wireValue: String) {
    NOT_ASKED("NOT_ASKED"),
    CONFIRMED("CONFIRMED"),
    DEFERRED("DEFERRED");

    companion object {
        fun fromWire(value: String?): DownloadPromptDecision =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: NOT_ASKED
    }
}

data class DeviceQwenDownloadPrefs(
    val status: String = "IDLE", // IDLE, DOWNLOADING, PAUSED, VERIFYING, VALIDATING, READY, ERROR, INCOMPATIBLE
    val pausedByUser: Boolean = false,
    val lastError: String = "",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val bannerDismissed: Boolean = false,
    val selectedModelId: String = "",
    val wifiOnlyDownload: Boolean = true,
    val downloadPromptDecision: String = DownloadPromptDecision.NOT_ASKED.wireValue
)

data class ServerEndpointConfig(
    val enabled: Boolean = false,
    val baseUrl: String = "",
    val modelName: String = "",
    val apiToken: String = ""
) {
    val isConfiguredAndEnabled: Boolean
        get() = enabled && isValidEndpointUrl(baseUrl)

    enum class EndpointProtocol {
        OPENAI_COMPATIBLE,
        GEMINI_NATIVE
    }

    companion object {
        private val SECRET_BEARER_REGEX = Regex("""(?i)\bBearer\s+[A-Za-z0-9._\-+/=]{6,}""")
        private val SECRET_GOOGLE_KEY_REGEX = Regex("""AIza[0-9A-Za-z_\-]{12,}""")
        private val SECRET_OPENAI_KEY_REGEX = Regex("""sk-[A-Za-z0-9_\-]{12,}""")
        private val SECRET_TOKENDANCE_KEY_REGEX = Regex("""td_(?:live|test)_[A-Za-z0-9_\-]{8,}""")
        private val SECRET_QUERY_KEY_REGEX = Regex("""([?&](?:key|api_key|token)=)[^&\s]+""", RegexOption.IGNORE_CASE)
        private val VERSION_PATH_SUFFIX_REGEX = Regex(""".*/v\d+(?:alpha|beta)?$""", RegexOption.IGNORE_CASE)

        fun isUnsetPlaceholder(raw: String): Boolean {
            val trimmed = raw.trim().trim('"', '\'')
            return trimmed.isBlank() ||
                trimmed.equals("AI_API_KEY_DEFAULT_VALUE", ignoreCase = true) ||
                trimmed.equals("AI_API_BASE_URL_DEFAULT_VALUE", ignoreCase = true) ||
                trimmed.equals("AI_MODEL_NAME_DEFAULT_VALUE", ignoreCase = true) ||
                trimmed.endsWith("_DEFAULT_VALUE", ignoreCase = true)
        }

        fun normalizeBaseUrl(raw: String): String {
            if (isUnsetPlaceholder(raw)) return ""
            return raw.trim().trimEnd('/')
        }

        fun sanitizeApiToken(raw: String): String {
            if (isUnsetPlaceholder(raw)) return ""
            var cleaned = raw.trim().trim('"', '\'')
            if (cleaned.startsWith("Bearer ", ignoreCase = true)) {
                cleaned = cleaned.substring(7).trim()
            }
            return if (isUnsetPlaceholder(cleaned)) "" else cleaned
        }

        fun maskedKeyDisplay(token: String): String {
            val clean = sanitizeApiToken(token)
            return when {
                clean.isBlank() -> "Not configured"
                clean.length <= 6 -> "Configured ••••"
                else -> "Configured ••••${clean.takeLast(4)}"
            }
        }

        fun redactSecrets(text: String, extraSecrets: List<String> = emptyList()): String {
            var out = text
            extraSecrets
                .map { sanitizeApiToken(it) }
                .filter { it.length >= 4 }
                .distinct()
                .forEach { secret ->
                    out = out.replace(secret, "[REDACTED]")
                }
            out = SECRET_BEARER_REGEX.replace(out, "Bearer [REDACTED]")
            out = SECRET_GOOGLE_KEY_REGEX.replace(out, "[REDACTED]")
            out = SECRET_OPENAI_KEY_REGEX.replace(out, "[REDACTED]")
            out = SECRET_TOKENDANCE_KEY_REGEX.replace(out, "[REDACTED]")
            out = SECRET_QUERY_KEY_REGEX.replace(out) { "${it.groupValues[1]}[REDACTED]" }
            return out
        }

        fun isValidEndpointUrl(raw: String): Boolean {
            val cleaned = normalizeBaseUrl(raw)
            if (cleaned.isBlank()) return false
            if (cleaned.startsWith("https://", ignoreCase = true)) {
                return cleaned.removePrefix("https://").isNotBlank()
            }
            // Permit localhost / emulator loopback only over plain HTTP for local server development
            val lower = cleaned.lowercase()
            return lower.startsWith("http://localhost") ||
                lower.startsWith("http://127.0.0.1") ||
                lower.startsWith("http://10.0.2.2")
        }

        fun detectProtocol(rawBaseUrl: String): EndpointProtocol {
            val clean = normalizeBaseUrl(rawBaseUrl).lowercase()
            if (clean.contains(":generatecontent") || clean.contains(":streamgeneratecontent")) {
                return EndpointProtocol.GEMINI_NATIVE
            }
            if (clean.contains("generativelanguage.googleapis.com") && !clean.contains("/openai")) {
                return EndpointProtocol.GEMINI_NATIVE
            }
            return EndpointProtocol.OPENAI_COMPATIBLE
        }

        fun resolveEffectiveModel(config: ServerEndpointConfig): String {
            val explicit = config.modelName.trim()
            if (explicit.isNotBlank()) return explicit
            val cleanUrl = normalizeBaseUrl(config.baseUrl).lowercase()
            return when {
                detectProtocol(cleanUrl) == EndpointProtocol.GEMINI_NATIVE -> "gemini-2.5-flash"
                cleanUrl.contains("generativelanguage.googleapis.com") -> "gemini-2.5-flash"
                cleanUrl.contains("api.openai.com") -> "gpt-4o-mini"
                else -> "default"
            }
        }

        fun resolveOpenAiChatCompletionsUrl(rawBaseUrl: String): String {
            val base = normalizeBaseUrl(rawBaseUrl)
            return when {
                base.endsWith("/chat/completions", ignoreCase = true) -> base
                base.endsWith("/openai", ignoreCase = true) -> "$base/chat/completions"
                base.endsWith("/v1beta/openai", ignoreCase = true) -> "$base/chat/completions"
                VERSION_PATH_SUFFIX_REGEX.matches(base) -> "$base/chat/completions"
                else -> "$base/v1/chat/completions"
            }
        }

        fun resolveOpenAiModelsUrl(rawBaseUrl: String): String {
            val base = normalizeBaseUrl(rawBaseUrl)
            return when {
                base.endsWith("/chat/completions", ignoreCase = true) ->
                    base.removeSuffix("/chat/completions") + "/models"
                base.endsWith("/models", ignoreCase = true) -> base
                base.endsWith("/openai", ignoreCase = true) -> "$base/models"
                base.endsWith("/v1beta/openai", ignoreCase = true) -> "$base/models"
                VERSION_PATH_SUFFIX_REGEX.matches(base) -> "$base/models"
                else -> "$base/v1/models"
            }
        }

        private fun resolveGeminiRoot(rawBaseUrl: String): String {
            var root = normalizeBaseUrl(rawBaseUrl)
            val modelsIdx = root.indexOf("/models/", ignoreCase = true)
            if (modelsIdx != -1) {
                root = root.substring(0, modelsIdx)
            }
            val modelsSuffixIdx = root.indexOf("/models", ignoreCase = true)
            if (modelsSuffixIdx != -1 && modelsSuffixIdx + 7 == root.length) {
                root = root.substring(0, modelsSuffixIdx)
            }
            root = root.trimEnd('/')
            return if (VERSION_PATH_SUFFIX_REGEX.matches(root)) root else "$root/v1beta"
        }

        fun resolveGeminiStreamUrl(rawBaseUrl: String, modelName: String): String {
            val root = resolveGeminiRoot(rawBaseUrl)
            val model = modelName.trim().removePrefix("models/").ifBlank { "gemini-2.5-flash" }
            return "$root/models/$model:streamGenerateContent?alt=sse"
        }

        fun resolveGeminiGenerateUrl(rawBaseUrl: String, modelName: String): String {
            val root = resolveGeminiRoot(rawBaseUrl)
            val model = modelName.trim().removePrefix("models/").ifBlank { "gemini-2.5-flash" }
            return "$root/models/$model:generateContent"
        }

        fun resolveGeminiModelsUrl(rawBaseUrl: String): String =
            "${resolveGeminiRoot(rawBaseUrl)}/models"

        fun mergeWithDefaults(
            stored: ServerEndpointConfig,
            userHasCustomOverride: Boolean,
            defaultBaseUrl: String,
            defaultModelName: String,
            defaultApiToken: String
        ): ServerEndpointConfig {
            val cleanDefaultUrl = normalizeBaseUrl(defaultBaseUrl)
            val cleanDefaultToken = sanitizeApiToken(defaultApiToken)
            val cleanDefaultModel = if (isUnsetPlaceholder(defaultModelName)) "" else defaultModelName.trim()

            val inferredUrl = when {
                cleanDefaultUrl.isNotBlank() -> cleanDefaultUrl
                cleanDefaultToken.startsWith("AIza") -> "https://generativelanguage.googleapis.com/v1beta"
                cleanDefaultToken.startsWith("sk-") && !cleanDefaultToken.startsWith("sk-ant-") ->
                    "https://api.openai.com/v1"
                else -> ""
            }

            return if (!userHasCustomOverride) {
                val effUrl = normalizeBaseUrl(stored.baseUrl).ifBlank { inferredUrl }
                val effToken = sanitizeApiToken(stored.apiToken).ifBlank { cleanDefaultToken }
                val effModel = stored.modelName.trim().ifBlank { cleanDefaultModel }
                val effEnabled = stored.enabled || isValidEndpointUrl(effUrl)
                ServerEndpointConfig(
                    enabled = effEnabled,
                    baseUrl = effUrl,
                    modelName = effModel,
                    apiToken = effToken
                )
            } else {
                val effUrl = normalizeBaseUrl(stored.baseUrl).ifBlank { inferredUrl }
                val effToken = sanitizeApiToken(stored.apiToken).ifBlank { cleanDefaultToken }
                val effModel = stored.modelName.trim().ifBlank { cleanDefaultModel }
                ServerEndpointConfig(
                    enabled = stored.enabled,
                    baseUrl = effUrl,
                    modelName = effModel,
                    apiToken = effToken
                )
            }
        }
    }
}

class PreferencesDataStore(private val context: Context) {

    private fun onboardingKey(userId: String) = booleanPreferencesKey("onboarding_done_$userId")
    private fun activeModelKey(userId: String) = stringPreferencesKey("active_model_$userId")
    private fun responseStyleKey(userId: String) = stringPreferencesKey("response_style_$userId")
    private fun concisenessKey(userId: String) = stringPreferencesKey("conciseness_$userId")
    private fun languageKey(userId: String) = stringPreferencesKey("language_$userId")
    private fun customInstructionsKey(userId: String) = stringPreferencesKey("custom_instructions_$userId")
    private fun memoryEnabledKey(userId: String) = booleanPreferencesKey("memory_enabled_$userId")
    private fun webKnowledgeKey(userId: String) = booleanPreferencesKey("web_knowledge_$userId")
    private fun citationsKey(userId: String) = booleanPreferencesKey("citations_$userId")
    private fun confirmActionsKey(userId: String) = booleanPreferencesKey("confirm_actions_$userId")
    private fun animationsKey(userId: String) = booleanPreferencesKey("animations_$userId")
    private fun fontScaleKey(userId: String) = doublePreferencesKey("font_scale_$userId")
    private fun compactLayoutKey(userId: String) = booleanPreferencesKey("compact_layout_$userId")

    // Device-local, account-scoped notification preferences & schedule state
    private fun notificationsEnabledKey(userId: String) = booleanPreferencesKey("notif_enabled_$userId")
    private fun dailyEngagementEnabledKey(userId: String) = booleanPreferencesKey("notif_daily_enabled_$userId")
    private fun responseReadyEnabledKey(userId: String) = booleanPreferencesKey("notif_response_enabled_$userId")
    private fun lastEngagementIndexKey(userId: String) = intPreferencesKey("notif_last_idx_$userId")
    private fun lastEngagementSentAtKey(userId: String) = longPreferencesKey("notif_last_sent_at_$userId")
    private fun dailySentDateKey(userId: String) = stringPreferencesKey("notif_daily_date_$userId")
    private fun dailySentCountKey(userId: String) = intPreferencesKey("notif_daily_count_$userId")
    private fun permissionAskedOnceKey(userId: String) = booleanPreferencesKey("notif_perm_asked_$userId")

    // Device-local, account-scoped online AI API endpoint settings
    private fun serverEnabledKey(userId: String) = booleanPreferencesKey("srv_enabled_$userId")
    private fun serverBaseUrlKey(userId: String) = stringPreferencesKey("srv_url_$userId")
    private fun serverModelNameKey(userId: String) = stringPreferencesKey("srv_model_$userId")
    private fun serverApiTokenKey(userId: String) = stringPreferencesKey("srv_token_$userId")
    private fun serverUserOverriddenKey(userId: String) = booleanPreferencesKey("srv_user_override_$userId")
    private fun imageGatewayUrlKey(userId: String) = stringPreferencesKey("img_gateway_url_$userId")

    // Device-level (account-independent) offline model download & selection persistence
    private val qwen3StatusKey = stringPreferencesKey("device_qwen3_status")
    private val qwen3PausedByUserKey = booleanPreferencesKey("device_qwen3_paused_by_user")
    private val qwen3LastErrorKey = stringPreferencesKey("device_qwen3_last_error")
    private val qwen3DownloadedBytesKey = longPreferencesKey("device_qwen3_downloaded_bytes")
    private val qwen3TotalBytesKey = longPreferencesKey("device_qwen3_total_bytes")
    private val qwen3BannerDismissedKey = booleanPreferencesKey("device_qwen3_banner_dismissed")
    private val offlineSelectedModelIdKey = stringPreferencesKey("device_offline_selected_model_id")
    private val offlineWifiOnlyKey = booleanPreferencesKey("device_offline_wifi_only")
    private val offlinePromptDecisionKey = stringPreferencesKey("device_offline_prompt_decision")

    fun observeOnboardingDone(userId: String): Flow<Boolean> =
        context.jasperDataStore.data.map { prefs -> prefs[onboardingKey(userId)] ?: false }

    suspend fun setOnboardingDone(userId: String, done: Boolean) {
        context.jasperDataStore.edit { prefs -> prefs[onboardingKey(userId)] = done }
    }

    fun observeLocalSettings(userId: String): Flow<UserSettingsRecord> =
        context.jasperDataStore.data.map { prefs ->
            UserSettingsRecord(
                id = "settings",
                userId = userId,
                responseStyle = prefs[responseStyleKey(userId)] ?: ResponseStyle.BALANCED.wireValue,
                conciseness = prefs[concisenessKey(userId)] ?: Conciseness.DETAILED.wireValue,
                language = prefs[languageKey(userId)] ?: "English",
                customInstructions = prefs[customInstructionsKey(userId)] ?: "",
                memoryEnabled = prefs[memoryEnabledKey(userId)] ?: true,
                webKnowledgeEnabled = prefs[webKnowledgeKey(userId)] ?: true,
                citationsEnabled = prefs[citationsKey(userId)] ?: true,
                confirmActionsEnabled = prefs[confirmActionsKey(userId)] ?: true,
                animationsEnabled = prefs[animationsKey(userId)] ?: true,
                fontScale = prefs[fontScaleKey(userId)] ?: 1.0,
                compactChatLayout = prefs[compactLayoutKey(userId)] ?: false,
                activeModelId = prefs[activeModelKey(userId)] ?: ""
            )
        }

    suspend fun saveLocalSettings(userId: String, settings: UserSettingsRecord) {
        context.jasperDataStore.edit { prefs ->
            prefs[responseStyleKey(userId)] = settings.responseStyle
            prefs[concisenessKey(userId)] = settings.conciseness
            prefs[languageKey(userId)] = settings.language
            prefs[customInstructionsKey(userId)] = settings.customInstructions
            prefs[memoryEnabledKey(userId)] = settings.memoryEnabled
            prefs[webKnowledgeKey(userId)] = settings.webKnowledgeEnabled
            prefs[citationsKey(userId)] = settings.citationsEnabled
            prefs[confirmActionsKey(userId)] = settings.confirmActionsEnabled
            prefs[animationsKey(userId)] = settings.animationsEnabled
            prefs[fontScaleKey(userId)] = settings.fontScale
            prefs[compactLayoutKey(userId)] = settings.compactChatLayout
            prefs[activeModelKey(userId)] = settings.activeModelId
        }
    }

    private fun mapEffectiveServerConfig(userId: String, prefs: Preferences): ServerEndpointConfig {
        val defaultUrl = com.example.BuildConfig.AI_API_BASE_URL
        val defaultModel = com.example.BuildConfig.AI_MODEL_NAME
        val defaultKey = com.example.BuildConfig.AI_API_KEY
        val hasBuildTimeSecrets = !ServerEndpointConfig.isUnsetPlaceholder(defaultKey) ||
            !ServerEndpointConfig.isUnsetPlaceholder(defaultUrl)
        if (hasBuildTimeSecrets) {
            return ServerEndpointConfig.mergeWithDefaults(
                stored = ServerEndpointConfig(),
                userHasCustomOverride = false,
                defaultBaseUrl = defaultUrl,
                defaultModelName = defaultModel,
                defaultApiToken = defaultKey
            )
        }
        val stored = ServerEndpointConfig(
            enabled = prefs[serverEnabledKey(userId)] ?: false,
            baseUrl = prefs[serverBaseUrlKey(userId)] ?: "",
            modelName = prefs[serverModelNameKey(userId)] ?: "",
            apiToken = prefs[serverApiTokenKey(userId)] ?: ""
        )
        val userOverridden = prefs[serverUserOverriddenKey(userId)] ?: false
        return ServerEndpointConfig.mergeWithDefaults(
            stored = stored,
            userHasCustomOverride = userOverridden,
            defaultBaseUrl = defaultUrl,
            defaultModelName = defaultModel,
            defaultApiToken = defaultKey
        )
    }

    fun observeServerConfig(userId: String): Flow<ServerEndpointConfig> =
        context.jasperDataStore.data.map { prefs -> mapEffectiveServerConfig(userId, prefs) }

    suspend fun getEffectiveServerConfigOnce(userId: String): ServerEndpointConfig =
        mapEffectiveServerConfig(userId, context.jasperDataStore.data.first())

    suspend fun saveServerConfig(userId: String, config: ServerEndpointConfig) {
        context.jasperDataStore.edit { prefs ->
            prefs[serverUserOverriddenKey(userId)] = true
            prefs[serverEnabledKey(userId)] = config.enabled
            prefs[serverBaseUrlKey(userId)] = ServerEndpointConfig.normalizeBaseUrl(config.baseUrl)
            prefs[serverModelNameKey(userId)] = config.modelName.trim()
            val cleanedToken = ServerEndpointConfig.sanitizeApiToken(config.apiToken)
            if (cleanedToken.isNotBlank()) {
                prefs[serverApiTokenKey(userId)] = cleanedToken
            }
        }
    }

    suspend fun resetServerConfigToDefaults(userId: String) {
        context.jasperDataStore.edit { prefs ->
            prefs.remove(serverUserOverriddenKey(userId))
            prefs.remove(serverEnabledKey(userId))
            prefs.remove(serverBaseUrlKey(userId))
            prefs.remove(serverModelNameKey(userId))
            prefs.remove(serverApiTokenKey(userId))
        }
    }

    private fun resolveEffectiveImageGatewayUrl(userId: String, prefs: Preferences): String {
        val savedOverride = ServerEndpointConfig.normalizeBaseUrl(prefs[imageGatewayUrlKey(userId)] ?: "")
        if (ServerEndpointConfig.isValidEndpointUrl(savedOverride)) {
            return savedOverride
        }
        val buildTimeGateway = ServerEndpointConfig.normalizeBaseUrl(com.example.BuildConfig.JASPER_BACKEND_URL)
        if (ServerEndpointConfig.isValidEndpointUrl(buildTimeGateway)) {
            return buildTimeGateway
        }
        val effectiveServer = mapEffectiveServerConfig(userId, prefs)
        val candidate = ServerEndpointConfig.normalizeBaseUrl(effectiveServer.baseUrl)
        if (effectiveServer.enabled && ServerEndpointConfig.isValidEndpointUrl(candidate) && isLikelyJasperGatewayUrl(candidate)) {
            return candidate
        }
        return ""
    }

    private fun isLikelyJasperGatewayUrl(url: String): Boolean {
        val lower = url.lowercase()
        return !lower.contains("api.openai.com") &&
            !lower.contains("generativelanguage.googleapis.com") &&
            !lower.contains("api.anthropic.com") &&
            !lower.contains("openrouter.ai")
    }

    fun observeImageGatewayUrl(userId: String): Flow<String> =
        context.jasperDataStore.data.map { prefs -> resolveEffectiveImageGatewayUrl(userId, prefs) }

    suspend fun getEffectiveImageGatewayUrlOnce(userId: String): String =
        resolveEffectiveImageGatewayUrl(userId, context.jasperDataStore.data.first())

    suspend fun saveImageGatewayUrl(userId: String, rawUrl: String) {
        val normalized = ServerEndpointConfig.normalizeBaseUrl(rawUrl)
        context.jasperDataStore.edit { prefs ->
            if (normalized.isBlank()) {
                prefs.remove(imageGatewayUrlKey(userId))
            } else {
                prefs[imageGatewayUrlKey(userId)] = normalized
            }
        }
    }

    fun observeNotificationPreferences(userId: String): Flow<NotificationPreferences> =
        context.jasperDataStore.data.map { prefs ->
            mapNotificationPrefs(userId, prefs)
        }

    suspend fun getNotificationPreferencesOnce(userId: String): NotificationPreferences =
        mapNotificationPrefs(userId, context.jasperDataStore.data.first())

    suspend fun saveNotificationPreferences(userId: String, updated: NotificationPreferences) {
        context.jasperDataStore.edit { prefs ->
            prefs[notificationsEnabledKey(userId)] = updated.notificationsEnabled
            prefs[dailyEngagementEnabledKey(userId)] = updated.dailyEngagementEnabled
            prefs[responseReadyEnabledKey(userId)] = updated.responseReadyEnabled
            prefs[lastEngagementIndexKey(userId)] = updated.lastEngagementIndex
            prefs[lastEngagementSentAtKey(userId)] = updated.lastEngagementSentAtMillis
            prefs[dailySentDateKey(userId)] = updated.dailySentDateKey
            prefs[dailySentCountKey(userId)] = updated.dailySentCount
            prefs[permissionAskedOnceKey(userId)] = updated.permissionAskedOnce
        }
    }

    suspend fun markNotificationPermissionAsked(userId: String) {
        context.jasperDataStore.edit { prefs ->
            prefs[permissionAskedOnceKey(userId)] = true
        }
    }

    suspend fun recordEngagementNotificationSent(
        userId: String,
        messageIndex: Int,
        sentAtMillis: Long,
        dateKey: String
    ) {
        context.jasperDataStore.edit { prefs ->
            val currentDate = prefs[dailySentDateKey(userId)] ?: ""
            val currentCount = if (currentDate == dateKey) (prefs[dailySentCountKey(userId)] ?: 0) else 0
            prefs[lastEngagementIndexKey(userId)] = messageIndex
            prefs[lastEngagementSentAtKey(userId)] = sentAtMillis
            prefs[dailySentDateKey(userId)] = dateKey
            prefs[dailySentCountKey(userId)] = currentCount + 1
        }
    }

    private fun mapNotificationPrefs(userId: String, prefs: Preferences): NotificationPreferences =
        NotificationPreferences(
            notificationsEnabled = prefs[notificationsEnabledKey(userId)] ?: true,
            dailyEngagementEnabled = prefs[dailyEngagementEnabledKey(userId)] ?: true,
            responseReadyEnabled = prefs[responseReadyEnabledKey(userId)] ?: true,
            lastEngagementIndex = prefs[lastEngagementIndexKey(userId)] ?: -1,
            lastEngagementSentAtMillis = prefs[lastEngagementSentAtKey(userId)] ?: 0L,
            dailySentDateKey = prefs[dailySentDateKey(userId)] ?: "",
            dailySentCount = prefs[dailySentCountKey(userId)] ?: 0,
            permissionAskedOnce = prefs[permissionAskedOnceKey(userId)] ?: false
        )

    fun observeDeviceQwenDownloadPrefs(): Flow<DeviceQwenDownloadPrefs> =
        context.jasperDataStore.data.map { prefs -> mapDeviceQwenDownloadPrefs(prefs) }

    suspend fun getDeviceQwenDownloadPrefsOnce(): DeviceQwenDownloadPrefs =
        mapDeviceQwenDownloadPrefs(context.jasperDataStore.data.first())

    suspend fun updateDeviceQwenDownloadPrefs(
        transform: (DeviceQwenDownloadPrefs) -> DeviceQwenDownloadPrefs
    ) {
        context.jasperDataStore.edit { prefs ->
            val current = mapDeviceQwenDownloadPrefs(prefs)
            val updated = transform(current)
            prefs[qwen3StatusKey] = updated.status
            prefs[qwen3PausedByUserKey] = updated.pausedByUser
            prefs[qwen3LastErrorKey] = updated.lastError
            prefs[qwen3DownloadedBytesKey] = updated.downloadedBytes
            prefs[qwen3TotalBytesKey] = updated.totalBytes
            prefs[qwen3BannerDismissedKey] = updated.bannerDismissed
            prefs[offlineSelectedModelIdKey] = updated.selectedModelId
            prefs[offlineWifiOnlyKey] = updated.wifiOnlyDownload
            prefs[offlinePromptDecisionKey] = updated.downloadPromptDecision
        }
    }

    private fun mapDeviceQwenDownloadPrefs(prefs: Preferences): DeviceQwenDownloadPrefs =
        DeviceQwenDownloadPrefs(
            status = prefs[qwen3StatusKey] ?: "IDLE",
            pausedByUser = prefs[qwen3PausedByUserKey] ?: false,
            lastError = prefs[qwen3LastErrorKey] ?: "",
            downloadedBytes = prefs[qwen3DownloadedBytesKey] ?: 0L,
            totalBytes = prefs[qwen3TotalBytesKey] ?: 0L,
            bannerDismissed = prefs[qwen3BannerDismissedKey] ?: false,
            selectedModelId = prefs[offlineSelectedModelIdKey] ?: "",
            wifiOnlyDownload = prefs[offlineWifiOnlyKey] ?: true,
            downloadPromptDecision = prefs[offlinePromptDecisionKey] ?: DownloadPromptDecision.NOT_ASKED.wireValue
        )
}
