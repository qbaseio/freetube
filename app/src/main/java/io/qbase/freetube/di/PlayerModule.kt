package io.qbase.freetube.di

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.MediaSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.qbase.freetube.core.network.USER_AGENT
import io.qbase.freetube.player.FreeTubeMediaSourceFactory
import io.qbase.freetube.player.PlaybackResolver
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Singleton

@UnstableApi
@Module
@InstallIn(SingletonComponent::class)
object PlayerModule {

    private const val MEDIA_CACHE_BYTES = 250L * 1024 * 1024

    /** Media cache for seeking back (DESIGN.md §7.3). One instance per directory is allowed, hence a singleton. */
    @Provides
    @Singleton
    fun provideMediaCache(@ApplicationContext context: Context): SimpleCache =
        SimpleCache(
            File(context.cacheDir, "media"),
            LeastRecentlyUsedCacheEvictor(MEDIA_CACHE_BYTES),
            StandaloneDatabaseProvider(context),
        )

    @Provides
    fun provideMediaSourceFactory(
        @ApplicationContext context: Context,
        client: OkHttpClient,
        cache: SimpleCache,
        resolver: PlaybackResolver,
    ): MediaSource.Factory {
        // Same client and User-Agent as the extractor that resolved the URLs.
        val http = OkHttpDataSource.Factory(client).setUserAgent(USER_AGENT)
        val cached = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(http)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        // Downloaded files are content:// documents; DefaultDataSource reads those directly and sends http(s) upstream.
        val local = DefaultDataSource.Factory(context, cached)
        return FreeTubeMediaSourceFactory(
            cachedDataSource = cached,
            liveDataSource = http,
            localDataSource = local,
            resolve = { resolver.resolve(it) },
        )
    }
}
