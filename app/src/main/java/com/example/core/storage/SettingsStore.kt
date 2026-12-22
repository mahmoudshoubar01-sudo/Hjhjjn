package com.example.core.storage

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.model.AppSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.codeForgeDataStore by preferencesDataStore(name = "codeforge_preferences")

class SettingsStore(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val EDITOR_THEME = stringPreferencesKey("editor_theme_id")
        val FONT_SIZE = intPreferencesKey("editor_font_size_sp")
        val AUTO_SAVE = booleanPreferencesKey("auto_save")
        val WORD_WRAP = booleanPreferencesKey("word_wrap")
        val LANGUAGE = stringPreferencesKey("language_code")
        val AI_PROVIDER = stringPreferencesKey("ai_provider")
        val AI_MODEL = stringPreferencesKey("ai_model")
        val AI_BASE_URL = stringPreferencesKey("ai_base_url")
        val AI_CONSENT = booleanPreferencesKey("ai_consent_external")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val ACCEPTED_LICENSES = stringSetPreferencesKey("accepted_sdk_licenses")
        val LAST_OPEN_TABS = stringPreferencesKey("last_open_tabs")
        val LAST_ACTIVE_PROJECT = stringPreferencesKey("last_active_project")
        val CONTINUOUS_TESTING = booleanPreferencesKey("continuous_testing_enabled")
        val AGENT_MODE = stringPreferencesKey("agent_control_mode")
        val OFFLINE_MODE = booleanPreferencesKey("offline_mode_enabled")
    }

    val settingsFlow: Flow<AppSettings> = context.codeForgeDataStore.data.map { p ->
        AppSettings(
            themeMode = p[Keys.THEME_MODE] ?: "dark",
            editorThemeId = p[Keys.EDITOR_THEME] ?: "kodo_dark",
            editorFontSizeSp = (p[Keys.FONT_SIZE] ?: 13).coerceIn(10, 24),
            autoSave = p[Keys.AUTO_SAVE] ?: true,
            wordWrap = p[Keys.WORD_WRAP] ?: false,
            languageCode = p[Keys.LANGUAGE] ?: "en",
            aiProvider = p[Keys.AI_PROVIDER] ?: "local_planner",
            aiModel = p[Keys.AI_MODEL] ?: "gemini-2.5-flash",
            aiBaseUrl = p[Keys.AI_BASE_URL] ?: "https://api.openai.com/v1",
            aiConsentExternalSend = p[Keys.AI_CONSENT] ?: false,
            onboardingCompleted = p[Keys.ONBOARDING_DONE] ?: false,
            continuousTestingEnabled = p[Keys.CONTINUOUS_TESTING] ?: false,
            agentControlMode = p[Keys.AGENT_MODE] ?: "ASSISTED",
            offlineModeEnabled = p[Keys.OFFLINE_MODE] ?: true,
        )
    }

    val acceptedLicensesFlow: Flow<Set<String>> = context.codeForgeDataStore.data.map { p ->
        p[Keys.ACCEPTED_LICENSES] ?: emptySet()
    }

    val lastActiveProjectFlow: Flow<String?> = context.codeForgeDataStore.data.map { p ->
        p[Keys.LAST_ACTIVE_PROJECT]
    }

    suspend fun setThemeMode(mode: String) {
        context.codeForgeDataStore.edit { it[Keys.THEME_MODE] = mode }
    }

    suspend fun setEditorTheme(id: String) {
        context.codeForgeDataStore.edit { it[Keys.EDITOR_THEME] = id }
    }

    suspend fun setEditorFontSize(sizeSp: Int) {
        context.codeForgeDataStore.edit { it[Keys.FONT_SIZE] = sizeSp.coerceIn(10, 24) }
    }

    suspend fun setAutoSave(enabled: Boolean) {
        context.codeForgeDataStore.edit { it[Keys.AUTO_SAVE] = enabled }
    }

    suspend fun setWordWrap(enabled: Boolean) {
        context.codeForgeDataStore.edit { it[Keys.WORD_WRAP] = enabled }
    }

    suspend fun setLanguage(code: String) {
        context.codeForgeDataStore.edit { it[Keys.LANGUAGE] = code }
    }

    suspend fun setAiProvider(provider: String) {
        context.codeForgeDataStore.edit { it[Keys.AI_PROVIDER] = provider }
    }

    suspend fun setAiModel(model: String) {
        context.codeForgeDataStore.edit { it[Keys.AI_MODEL] = model }
    }

    suspend fun setAiBaseUrl(url: String) {
        context.codeForgeDataStore.edit { it[Keys.AI_BASE_URL] = url }
    }

    suspend fun setAiConsent(granted: Boolean) {
        context.codeForgeDataStore.edit { it[Keys.AI_CONSENT] = granted }
    }

    suspend fun setOnboardingDone() {
        context.codeForgeDataStore.edit { it[Keys.ONBOARDING_DONE] = true }
    }

    suspend fun acceptLicense(licenseName: String) {
        context.codeForgeDataStore.edit {
            it[Keys.ACCEPTED_LICENSES] = (it[Keys.ACCEPTED_LICENSES] ?: emptySet()) + licenseName
        }
    }

    suspend fun setLastActiveProject(projectId: String?) {
        context.codeForgeDataStore.edit {
            if (projectId == null) it.remove(Keys.LAST_ACTIVE_PROJECT)
            else it[Keys.LAST_ACTIVE_PROJECT] = projectId
        }
    }

    suspend fun saveSessionTabs(paths: List<String>) {
        context.codeForgeDataStore.edit {
            it[Keys.LAST_OPEN_TABS] = paths.joinToString("\n")
        }
    }

    suspend fun setContinuousTesting(enabled: Boolean) {
        context.codeForgeDataStore.edit { it[Keys.CONTINUOUS_TESTING] = enabled }
    }

    suspend fun setAgentMode(mode: String) {
        context.codeForgeDataStore.edit { it[Keys.AGENT_MODE] = mode }
    }

    suspend fun setOfflineMode(enabled: Boolean) {
        context.codeForgeDataStore.edit { it[Keys.OFFLINE_MODE] = enabled }
    }
}
