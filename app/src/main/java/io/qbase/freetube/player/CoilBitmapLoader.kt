package io.qbase.freetube.player

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import coil3.ImageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Loads the session's artwork (notification, lock screen, Bluetooth) through the app's Coil [imageLoader], so a
 * thumbnail the app has shown comes from Coil's disk cache: a downloaded file playing offline keeps its artwork
 * (DESIGN.md §7.1). Embedded artwork and non-http(s) Uris go to Media3's own loader.
 */
@UnstableApi
class CoilBitmapLoader(
    private val context: Context,
    private val imageLoader: ImageLoader,
    private val scope: CoroutineScope,
    private val local: BitmapLoader = DataSourceBitmapLoader.Builder(context).build(),
) : BitmapLoader {

    override fun supportsMimeType(mimeType: String): Boolean = local.supportsMimeType(mimeType)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = local.decodeBitmap(data)

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        if (uri.scheme != "http" && uri.scheme != "https") return local.loadBitmap(uri)
        val future = SettableFuture.create<Bitmap>()
        val job = scope.launch {
            try {
                // Notifications are parcelled: a hardware bitmap can't cross into them.
                val request = ImageRequest.Builder(context).data(uri.toString()).allowHardware(false).build()
                when (val result = imageLoader.execute(request)) {
                    is SuccessResult -> future.set(result.image.toBitmap())
                    is ErrorResult -> future.setException(IOException("artwork not loaded", result.throwable))
                }
            } catch (e: CancellationException) {
                future.cancel(false)
                throw e
            }
        }
        future.addListener({ if (future.isCancelled) job.cancel() }, Runnable::run)
        return future
    }
}
