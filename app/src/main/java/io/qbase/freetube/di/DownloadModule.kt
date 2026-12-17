package io.qbase.freetube.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.qbase.freetube.core.util.IoDispatcher
import io.qbase.freetube.data.db.DownloadDao
import io.qbase.freetube.data.prefs.SettingsRepository
import io.qbase.freetube.data.repository.VideoRepository
import io.qbase.freetube.download.ChunkedHttpDownloader
import io.qbase.freetube.download.DownloadEngine
import io.qbase.freetube.download.DownloadOptions
import io.qbase.freetube.download.ffmpeg.FfmpegRunner
import io.qbase.freetube.download.ffmpeg.ProcessFfmpegRunner
import io.qbase.freetube.download.storage.DownloadFolder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Qualifier
import javax.inject.Singleton

/** `cache/dl`: one folder per download with its part files and processed output (DESIGN.md §6.4). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DownloadWorkDir

@Module
@InstallIn(SingletonComponent::class)
object DownloadModule {

    /** ffmpeg ships as an executable named like a library so the installer extracts it (DESIGN.md §6.3). */
    @Provides
    @Singleton
    fun provideFfmpegRunner(@ApplicationContext context: Context, @IoDispatcher io: CoroutineDispatcher): FfmpegRunner =
        ProcessFfmpegRunner(File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so"), io)

    @Provides
    @DownloadWorkDir
    fun provideWorkDir(@ApplicationContext context: Context): File = File(context.cacheDir, "dl")

    @Provides
    @Singleton
    fun provideChunkedHttpDownloader(client: OkHttpClient, @IoDispatcher io: CoroutineDispatcher) =
        ChunkedHttpDownloader(client, io)

    @Provides
    @Singleton
    fun provideDownloadEngine(
        dao: DownloadDao,
        videos: VideoRepository,
        http: ChunkedHttpDownloader,
        ffmpeg: FfmpegRunner,
        folder: DownloadFolder,
        settings: SettingsRepository,
        @DownloadWorkDir workDir: File,
    ) = DownloadEngine(
        dao = dao,
        resolver = { id, refresh -> videos.getVideoDetail(id, refresh) },
        http = http,
        ffmpeg = ffmpeg,
        exporter = folder,
        options = { settings.settings.first().let { DownloadOptions(it.downloadEmbedThumbnail, it.downloadEmbedMetadata) } },
        workDir = workDir,
    )
}
