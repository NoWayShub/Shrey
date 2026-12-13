package com.shrey.downloader.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.shrey.downloader.domain.model.AudioOutputFormat
import com.shrey.downloader.domain.model.DefaultVideoQuality
import com.shrey.downloader.domain.model.DownloadMode
import com.shrey.downloader.domain.model.GlassEffectMode
import com.shrey.downloader.domain.model.ShreySettings
import com.shrey.downloader.domain.model.ThemeMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

private val Context.shreyPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "shrey_settings"
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val GLASS_MODE = stringPreferencesKey("glass_effect_mode")
        val DEFAULT_VIDEO_QUALITY = stringPreferencesKey("default_video_quality")
        val DEFAULT_AUDIO_FORMAT = stringPreferencesKey("default_audio_format")
        val DEFAULT_DOWNLOAD_MODE = stringPreferencesKey("default_download_mode")
        val CUSTOM_DESTINATION_URI = stringPreferencesKey("custom_destination_uri")
        val CUSTOM_DESTINATION_LABEL = stringPreferencesKey("custom_destination_label")
        val ALLOW_MOBILE_DATA = booleanPreferencesKey("allow_mobile_data")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val NOTIFICATION_PERMISSION_PROMPTED = booleanPreferencesKey("notification_permission_prompted")
    }

    private val _loadedSettings = MutableStateFlow<ShreySettings?>(null)

    /**
     * Emits `null` until the first persisted [ShreySettings] snapshot has been read asynchronously
     * from DataStore, eliminating premature dark-mode startup flashes before preferences load.
     */
    val loadedSettings: StateFlow<ShreySettings?> = _loadedSettings.asStateFlow()

    private val initialLoad = CompletableDeferred<ShreySettings>()
    private val preloadStarted = AtomicBoolean(false)

    val settingsFlow: Flow<ShreySettings> = context.shreyPreferencesDataStore.data
        .catch { err ->
            if (err is IOException) {
                emit(emptyPreferences())
            } else {
                throw err
            }
        }
        .map { prefs -> mapPreferences(prefs) }

    /**
     * Begins eager off-main-thread collection of persisted preferences so startup UI can hold
     * its first frame until real appearance settings are available without blocking the main thread.
     */
    fun preload(scope: CoroutineScope) {
        if (!preloadStarted.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                settingsFlow.collect { settings ->
                    _loadedSettings.value = settings
                    if (!initialLoad.isCompleted) {
                        initialLoad.complete(settings)
                    }
                }
            }.onFailure {
                val fallback = _loadedSettings.value ?: ShreySettings()
                _loadedSettings.value = fallback
                if (!initialLoad.isCompleted) {
                    initialLoad.complete(fallback)
                }
            }
        }
    }

    suspend fun awaitInitialLoad(): ShreySettings {
        if (initialLoad.isCompleted) return initialLoad.await()
        if (!preloadStarted.get()) {
            val loaded = runCatching { settingsFlow.first() }.getOrDefault(ShreySettings())
            _loadedSettings.value = loaded
            if (!initialLoad.isCompleted) {
                initialLoad.complete(loaded)
            }
            return loaded
        }
        return initialLoad.await()
    }

    private fun mapPreferences(prefs: Preferences): ShreySettings = ShreySettings(
        themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.DARK,
        glassEffectMode = prefs[Keys.GLASS_MODE]?.let { runCatching { GlassEffectMode.valueOf(it) }.getOrNull() }
            ?: GlassEffectMode.FULL,
        defaultVideoQuality = prefs[Keys.DEFAULT_VIDEO_QUALITY]?.let {
            runCatching { DefaultVideoQuality.valueOf(it) }.getOrNull()
        } ?: DefaultVideoQuality.BEST,
        defaultAudioFormat = prefs[Keys.DEFAULT_AUDIO_FORMAT]?.let {
            runCatching { AudioOutputFormat.valueOf(it) }.getOrNull()
        } ?: AudioOutputFormat.ORIGINAL,
        defaultDownloadMode = prefs[Keys.DEFAULT_DOWNLOAD_MODE]?.let {
            runCatching { DownloadMode.valueOf(it) }.getOrNull()
        } ?: DownloadMode.VIDEO_AUDIO,
        customDestinationUri = prefs[Keys.CUSTOM_DESTINATION_URI],
        customDestinationLabel = prefs[Keys.CUSTOM_DESTINATION_LABEL],
        allowMobileData = prefs[Keys.ALLOW_MOBILE_DATA] ?: true,
        hapticsEnabled = prefs[Keys.HAPTICS_ENABLED] ?: true,
        notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
        notificationPermissionPrompted = prefs[Keys.NOTIFICATION_PERMISSION_PROMPTED] ?: false
    )

    suspend fun setThemeMode(mode: ThemeMode) {
        context.shreyPreferencesDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setGlassEffectMode(mode: GlassEffectMode) {
        context.shreyPreferencesDataStore.edit { it[Keys.GLASS_MODE] = mode.name }
    }

    suspend fun setDefaultVideoQuality(quality: DefaultVideoQuality) {
        context.shreyPreferencesDataStore.edit { it[Keys.DEFAULT_VIDEO_QUALITY] = quality.name }
    }

    suspend fun setDefaultAudioFormat(format: AudioOutputFormat) {
        context.shreyPreferencesDataStore.edit { it[Keys.DEFAULT_AUDIO_FORMAT] = format.name }
    }

    suspend fun setDefaultDownloadMode(mode: DownloadMode) {
        context.shreyPreferencesDataStore.edit { it[Keys.DEFAULT_DOWNLOAD_MODE] = mode.name }
    }

    suspend fun setCustomDestination(uri: String?, label: String?) {
        context.shreyPreferencesDataStore.edit { prefs ->
            if (uri.isNullOrBlank()) {
                prefs.remove(Keys.CUSTOM_DESTINATION_URI)
                prefs.remove(Keys.CUSTOM_DESTINATION_LABEL)
            } else {
                prefs[Keys.CUSTOM_DESTINATION_URI] = uri
                prefs[Keys.CUSTOM_DESTINATION_LABEL] = label ?: "Custom folder"
            }
        }
    }

    suspend fun setAllowMobileData(allow: Boolean) {
        context.shreyPreferencesDataStore.edit { it[Keys.ALLOW_MOBILE_DATA] = allow }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        context.shreyPreferencesDataStore.edit { it[Keys.HAPTICS_ENABLED] = enabled }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.shreyPreferencesDataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setNotificationPermissionPrompted(prompted: Boolean) {
        context.shreyPreferencesDataStore.edit { it[Keys.NOTIFICATION_PERMISSION_PROMPTED] = prompted }
    }
}
