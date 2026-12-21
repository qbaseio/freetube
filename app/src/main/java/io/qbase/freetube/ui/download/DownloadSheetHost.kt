package io.qbase.freetube.ui.download

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.qbase.freetube.R
import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.core.model.VideoSummary
import io.qbase.freetube.download.DownloadChoices
import io.qbase.freetube.download.DownloadSpec
import io.qbase.freetube.ui.components.ErrorState
import io.qbase.freetube.ui.components.LoadingState

/**
 * The download flow's events for [controller]: the first-download folder grant, then a snackbar on [snackbar].
 * Keep it composed while the screen shows, not only with the sheet: the folder is asked for after the sheet closes.
 */
@Composable
fun DownloadSheetEvents(controller: DownloadSheetController, snackbar: SnackbarHostState) {
    val folderGrant = rememberFreeTubeFolderGrant(controller::onFolderPicked)
    val queued = stringResource(R.string.download_queued)
    val folderFailed = stringResource(R.string.download_folder_failed)
    val resources = LocalResources.current
    LaunchedEffect(controller) {
        controller.events.collect { event ->
            when (event) {
                is DownloadSheetEvent.NeedFolder -> folderGrant.request(event.folderExists)
                DownloadSheetEvent.WrongFolder -> folderGrant.refused()
                DownloadSheetEvent.DownloadQueued -> snackbar.showSnackbar(queued)
                DownloadSheetEvent.FolderUnusable -> snackbar.showSnackbar(folderFailed)
                is DownloadSheetEvent.BatchQueued -> snackbar.showSnackbar(
                    when {
                        event.requested == 0 -> resources.getString(R.string.download_batch_nothing)
                        event.queued < event.requested ->
                            resources.getString(R.string.download_batch_partly, event.queued, event.requested)
                        else -> resources.getQuantityString(R.plurals.download_batch_queued, event.queued, event.queued)
                    },
                )
            }
        }
    }
}

/**
 * The download sheet for [video], wired to [controller]. [choices] is null while the video's streams load (opened
 * from a ⋮ menu): the sheet then shows a spinner, or [error] with a retry.
 */
@Composable
fun DownloadSheetHost(
    video: VideoSummary,
    choices: DownloadChoices?,
    controller: DownloadSheetController,
    onDismiss: () -> Unit,
    error: AppError? = null,
    onRetry: () -> Unit = {},
) {
    val askNotifications = rememberNotificationPermissionRequest()
    val saveTarget by controller.saveTarget.collectAsStateWithLifecycle()
    val caption by controller.caption.collectAsStateWithLifecycle()
    LaunchedEffect(video.id) { controller.onSheetOpened(video) }
    // The caption to preselect is known once the streams are.
    LaunchedEffect(video.id, choices != null) { choices?.let { controller.onCaptionsKnown(it.captions) } }
    DownloadSheet(
        videoOptions = choices?.videoOptions.orEmpty(),
        audioOptions = choices?.audioOptions.orEmpty(),
        defaultVideo = choices?.defaultVideo,
        defaultAudio = choices?.defaultAudio,
        saveTo = saveTarget,
        onSaveTo = controller::selectSavePlaylist,
        captions = choices?.captions.orEmpty(),
        caption = caption,
        onCaption = controller::selectCaption,
        onVideo = {
            onDismiss()
            askNotifications()
            controller.download(video, it.spec, it.estimatedBytes)
        },
        onAudio = {
            onDismiss()
            askNotifications()
            controller.download(video, it.spec, it.estimatedBytes)
        },
        onDismiss = onDismiss,
        placeholder = when {
            choices != null -> null
            error != null -> ({ ErrorState(error, onRetry) })
            else -> ({ LoadingState() })
        },
    )
}

/**
 * The download sheet for a playlist batch (DESIGN.md §6.2): [videos] in playlist order, one quality for all of them
 * from [choices] ([batchDownloadChoices]). [onDone] runs once a choice is made, to end the selection.
 */
@Composable
fun BatchDownloadSheetHost(
    videos: List<VideoSummary>,
    choices: DownloadChoices,
    controller: DownloadSheetController,
    onDismiss: () -> Unit,
    onDone: () -> Unit,
) {
    val askNotifications = rememberNotificationPermissionRequest()
    val saveTarget by controller.saveTarget.collectAsStateWithLifecycle()
    val caption by controller.caption.collectAsStateWithLifecycle()
    LaunchedEffect(videos) {
        controller.onSheetOpened(videos)
        controller.onCaptionsKnown(choices.captions)
    }
    // Checked once per opening: the system's job limit (§6.5).
    val freeSlots = remember(videos) { controller.freeSlots() }
    val toQueue = videos.size - saveTarget.skipCount
    val blocked = toQueue > freeSlots
    fun pick(spec: DownloadSpec) {
        onDismiss()
        onDone()
        askNotifications()
        controller.downloadAll(videos, spec)
    }
    DownloadSheet(
        videoOptions = choices.videoOptions,
        audioOptions = choices.audioOptions,
        defaultVideo = choices.defaultVideo,
        defaultAudio = choices.defaultAudio,
        saveTo = saveTarget,
        onSaveTo = controller::selectSavePlaylist,
        captions = choices.captions,
        caption = caption,
        onCaption = controller::selectCaption,
        onVideo = { pick(it.spec) },
        onAudio = { pick(it.spec) },
        onDismiss = onDismiss,
        title = pluralStringResource(R.plurals.download_batch_title, videos.size, videos.size),
        note = if (blocked) pluralStringResource(R.plurals.download_batch_too_many, freeSlots, freeSlots) else null,
        blocked = blocked,
        batch = true,
    )
}
