package io.qbase.freetube

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dagger.hilt.android.HiltAndroidApp
import io.qbase.freetube.core.logging.LogCollector
import io.qbase.freetube.data.extractor.YoutubeExtractor
import io.qbase.freetube.data.prefs.SettingsRepository
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import javax.inject.Inject

@HiltAndroidApp
class FreeTubeApp : Application(), SingletonImageLoader.Factory {

    @Inject lateinit var extractor: YoutubeExtractor
    @Inject lateinit var okHttpClient: OkHttpClient
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var logCollector: LogCollector

    /** Lives as long as the process. */
    private val appScope = MainScope()

    override fun onCreate() {
        super.onCreate()
        extractor.init()
        // In-app logs (DESIGN.md §15.1): read the app's logcat only while the setting is on, from its recording level up.
        appScope.launch {
            settingsRepository.settings.map { it.loggingEnabled to it.loggingLevel }.distinctUntilChanged()
                .collect { (enabled, level) -> if (enabled) logCollector.start(level) else logCollector.stop() }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient })) }
            .crossfade(true)
            .build()
}
