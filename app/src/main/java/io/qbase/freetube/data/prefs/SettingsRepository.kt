package io.qbase.freetube.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val settings: Flow<Settings> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it.toSettings() }
        .distinctUntilChanged()

    suspend fun update(transform: (Settings) -> Settings) {
        dataStore.edit { prefs -> prefs.write(transform(prefs.toSettings())) }
    }

    private object Keys {
        val qualityWifi = intPreferencesKey("playback.defaultQualityWifi")
        val qualityMobile = intPreferencesKey("playback.defaultQualityMobile")
        val backgroundMode = stringPreferencesKey("playback.backgroundMode")
        val keepPlayingOnTaskRemoved = booleanPreferencesKey("playback.keepPlayingOnTaskRemoved")
        val autoplayRelated = booleanPreferencesKey("playback.autoplayRelated")
        val captionsEnabled = booleanPreferencesKey("playback.captionsEnabled")
        val captionLanguage = stringPreferencesKey("playback.captionLanguage")
        val downloadFolderUri = stringPreferencesKey("download.folderUri")
        val downloadVideoHeight = intPreferencesKey("download.defaultVideoHeight")
        val downloadVideoCodec = stringPreferencesKey("download.preferredVideoCodec")
        val downloadAudioFormat = stringPreferencesKey("download.defaultAudioFormat")
        val downloadMaxConcurrent = intPreferencesKey("download.maxConcurrent")
        val downloadWifiOnly = booleanPreferencesKey("download.wifiOnly")
        val embedThumbnail = booleanPreferencesKey("download.embedThumbnail")
        val embedMetadata = booleanPreferencesKey("download.embedMetadata")
        val downloadLastPlaylist = stringPreferencesKey("download.lastPlaylist")
        val downloadPlaylistSort = stringPreferencesKey("download.playlistSort")
        val sponsorBlockEnabled = booleanPreferencesKey("sponsorblock.enabled")
        val sponsorBlockActions = stringPreferencesKey("sponsorblock.categoryActions")
        val sponsorBlockServer = stringPreferencesKey("sponsorblock.server")
        val theme = stringPreferencesKey("ui.theme")
        val loggingEnabled = booleanPreferencesKey("debug.loggingEnabled")
        val loggingLevel = stringPreferencesKey("debug.loggingLevel")
    }

    private fun Preferences.toSettings(): Settings {
        val d = Settings()
        return Settings(
            defaultQualityWifi = this[Keys.qualityWifi] ?: d.defaultQualityWifi,
            defaultQualityMobile = this[Keys.qualityMobile] ?: d.defaultQualityMobile,
            backgroundMode = enumOrDefault(this[Keys.backgroundMode], d.backgroundMode),
            keepPlayingOnTaskRemoved = this[Keys.keepPlayingOnTaskRemoved] ?: d.keepPlayingOnTaskRemoved,
            autoplayRelated = this[Keys.autoplayRelated] ?: d.autoplayRelated,
            captionsEnabled = this[Keys.captionsEnabled] ?: d.captionsEnabled,
            captionLanguage = this[Keys.captionLanguage] ?: d.captionLanguage,
            downloadFolderUri = this[Keys.downloadFolderUri] ?: d.downloadFolderUri,
            downloadDefaultVideoHeight = this[Keys.downloadVideoHeight] ?: d.downloadDefaultVideoHeight,
            downloadPreferredVideoCodec = enumOrDefault(this[Keys.downloadVideoCodec], d.downloadPreferredVideoCodec),
            downloadDefaultAudioFormat = enumOrDefault(this[Keys.downloadAudioFormat], d.downloadDefaultAudioFormat),
            downloadMaxConcurrent = this[Keys.downloadMaxConcurrent] ?: d.downloadMaxConcurrent,
            downloadWifiOnly = this[Keys.downloadWifiOnly] ?: d.downloadWifiOnly,
            downloadEmbedThumbnail = this[Keys.embedThumbnail] ?: d.downloadEmbedThumbnail,
            downloadEmbedMetadata = this[Keys.embedMetadata] ?: d.downloadEmbedMetadata,
            downloadLastPlaylist = this[Keys.downloadLastPlaylist] ?: d.downloadLastPlaylist,
            downloadPlaylistSort = enumOrDefault(this[Keys.downloadPlaylistSort], d.downloadPlaylistSort),
            sponsorBlockEnabled = this[Keys.sponsorBlockEnabled] ?: d.sponsorBlockEnabled,
            sponsorBlockActions = decodeSegmentActions(this[Keys.sponsorBlockActions]),
            sponsorBlockServer = this[Keys.sponsorBlockServer] ?: d.sponsorBlockServer,
            theme = enumOrDefault(this[Keys.theme], d.theme),
            loggingEnabled = this[Keys.loggingEnabled] ?: d.loggingEnabled,
            loggingLevel = enumOrDefault(this[Keys.loggingLevel], d.loggingLevel),
        )
    }

    private fun MutablePreferences.write(s: Settings) {
        this[Keys.qualityWifi] = s.defaultQualityWifi
        this[Keys.qualityMobile] = s.defaultQualityMobile
        this[Keys.backgroundMode] = s.backgroundMode.name
        this[Keys.keepPlayingOnTaskRemoved] = s.keepPlayingOnTaskRemoved
        this[Keys.autoplayRelated] = s.autoplayRelated
        this[Keys.captionsEnabled] = s.captionsEnabled
        if (s.captionLanguage != null) this[Keys.captionLanguage] = s.captionLanguage else remove(Keys.captionLanguage)
        if (s.downloadFolderUri != null) this[Keys.downloadFolderUri] = s.downloadFolderUri else remove(Keys.downloadFolderUri)
        this[Keys.downloadVideoHeight] = s.downloadDefaultVideoHeight
        this[Keys.downloadVideoCodec] = s.downloadPreferredVideoCodec.name
        this[Keys.downloadAudioFormat] = s.downloadDefaultAudioFormat.name
        this[Keys.downloadMaxConcurrent] = s.downloadMaxConcurrent
        this[Keys.downloadWifiOnly] = s.downloadWifiOnly
        this[Keys.embedThumbnail] = s.downloadEmbedThumbnail
        this[Keys.embedMetadata] = s.downloadEmbedMetadata
        if (s.downloadLastPlaylist != null) this[Keys.downloadLastPlaylist] = s.downloadLastPlaylist else remove(Keys.downloadLastPlaylist)
        this[Keys.downloadPlaylistSort] = s.downloadPlaylistSort.name
        this[Keys.sponsorBlockEnabled] = s.sponsorBlockEnabled
        this[Keys.sponsorBlockActions] = encodeSegmentActions(s.sponsorBlockActions)
        this[Keys.sponsorBlockServer] = s.sponsorBlockServer
        this[Keys.theme] = s.theme.name
        this[Keys.loggingEnabled] = s.loggingEnabled
        this[Keys.loggingLevel] = s.loggingLevel.name
    }

    private inline fun <reified E : Enum<E>> enumOrDefault(name: String?, default: E): E =
        name?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: default
}
