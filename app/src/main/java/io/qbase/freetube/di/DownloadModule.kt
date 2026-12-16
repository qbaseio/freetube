package io.qbase.freetube.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.qbase.freetube.core.util.IoDispatcher
import io.qbase.freetube.download.ffmpeg.FfmpegRunner
import io.qbase.freetube.download.ffmpeg.ProcessFfmpegRunner
import kotlinx.coroutines.CoroutineDispatcher
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DownloadModule {

    /** ffmpeg ships as an executable named like a library so the installer extracts it (DESIGN.md §6.3). */
    @Provides
    @Singleton
    fun provideFfmpegRunner(@ApplicationContext context: Context, @IoDispatcher io: CoroutineDispatcher): FfmpegRunner =
        ProcessFfmpegRunner(File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so"), io)
}
