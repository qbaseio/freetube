package io.qbase.freetube

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dagger.hilt.android.HiltAndroidApp
import io.qbase.freetube.data.extractor.YoutubeExtractor
import okhttp3.OkHttpClient
import javax.inject.Inject

@HiltAndroidApp
class FreeTubeApp : Application(), SingletonImageLoader.Factory {

    @Inject lateinit var extractor: YoutubeExtractor
    @Inject lateinit var okHttpClient: OkHttpClient

    override fun onCreate() {
        super.onCreate()
        extractor.init()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient })) }
            .crossfade(true)
            .build()
}
