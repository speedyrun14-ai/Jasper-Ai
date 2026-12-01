package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.Conciseness
import com.example.data.model.ResponseStyle
import com.example.data.model.UserSettingsRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.jasperDataStore: DataStore<Preferences> by preferencesDataStore(name = "jasper_prefs")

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
}
