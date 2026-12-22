package io.qbase.freetube.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.qbase.freetube.core.logging.LogSource
import io.qbase.freetube.core.logging.LogcatSource
import io.qbase.freetube.core.network.OkHttpNewPipeDownloader
import io.qbase.freetube.core.util.IoDispatcher
import io.qbase.freetube.data.db.AppDatabase
import io.qbase.freetube.data.db.DownloadDao
import io.qbase.freetube.data.db.FeedDao
import io.qbase.freetube.data.db.HistoryDao
import io.qbase.freetube.data.db.LocalPlaylistDao
import io.qbase.freetube.data.db.PlaybackSessionDao
import io.qbase.freetube.data.db.SubscriptionDao
import io.qbase.freetube.data.extractor.YoutubeExtractor
import io.qbase.freetube.data.repository.ChannelUploadsSource
import io.qbase.freetube.data.db.SearchHistoryDao
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import okhttp3.Cache
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.downloader.Downloader
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    /** The one OkHttp client of the app: extractor, image loading, and later player and downloader. */
    @Provides
    @Singleton
    fun provideOkHttpClient(@ApplicationContext context: Context): OkHttpClient =
        OkHttpClient.Builder()
            .cache(Cache(File(context.cacheDir, "http"), HTTP_CACHE_BYTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME).build()

    @Provides
    fun provideSearchHistoryDao(db: AppDatabase): SearchHistoryDao = db.searchHistoryDao()

    @Provides
    fun provideDownloadDao(db: AppDatabase): DownloadDao = db.downloadDao()

    @Provides
    fun provideSubscriptionDao(db: AppDatabase): SubscriptionDao = db.subscriptionDao()

    @Provides
    fun provideFeedDao(db: AppDatabase): FeedDao = db.feedDao()

    @Provides
    fun provideHistoryDao(db: AppDatabase): HistoryDao = db.historyDao()

    @Provides
    fun provideLocalPlaylistDao(db: AppDatabase): LocalPlaylistDao = db.localPlaylistDao()

    @Provides
    fun providePlaybackSessionDao(db: AppDatabase): PlaybackSessionDao = db.playbackSessionDao()

    @Provides
    @Singleton
    fun providePreferencesDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("settings") }

    private const val HTTP_CACHE_BYTES = 50L * 1024 * 1024
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {
    @Binds
    abstract fun bindNewPipeDownloader(impl: OkHttpNewPipeDownloader): Downloader

    @Binds
    abstract fun bindLogSource(impl: LogcatSource): LogSource

    companion object {
        @Provides
        fun provideChannelUploadsSource(extractor: YoutubeExtractor): ChannelUploadsSource =
            ChannelUploadsSource(extractor::channelUploads)
    }
}
