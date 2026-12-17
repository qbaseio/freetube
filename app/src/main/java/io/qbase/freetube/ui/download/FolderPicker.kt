package io.qbase.freetube.ui.download

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.qbase.freetube.download.storage.DownloadFolder
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.qbase.freetube.R

/**
 * The grant flow for the one download folder, `Download/FreeTube` (DESIGN.md §6.7): an explanation, then the
 * system folder picker opened inside that folder (or at `Download/` if the app couldn't create it), and a refusal
 * that offers to pick again when another folder came back. [onPicked] gets the tree Uri, for the view model to
 * pass to `DownloadFolder.grant`. Call it from a screen; it shows its own dialogs.
 */
@Composable
fun rememberFreeTubeFolderGrant(onPicked: (Uri) -> Unit): FolderGrant {
    val grant = remember { FolderGrant() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(onPicked)
    }
    fun pick() {
        grant.dialog = null
        launcher.launch(DownloadFolder.pickerStart(grant.folderExists))
    }
    when (grant.dialog) {
        FolderGrant.Dialog.EXPLAIN -> AlertDialog(
            onDismissRequest = { grant.dialog = null },
            title = { Text(stringResource(R.string.download_folder_title)) },
            text = {
                Text(
                    stringResource(
                        if (grant.folderExists) R.string.download_folder_explanation else R.string.download_folder_explanation_create,
                    ),
                )
            },
            confirmButton = { TextButton(onClick = ::pick) { Text(stringResource(R.string.download_folder_choose)) } },
            dismissButton = { TextButton(onClick = { grant.dialog = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
        FolderGrant.Dialog.REFUSED -> AlertDialog(
            onDismissRequest = { grant.dialog = null },
            title = { Text(stringResource(R.string.download_folder_title)) },
            text = { Text(stringResource(R.string.download_folder_refused)) },
            confirmButton = { TextButton(onClick = ::pick) { Text(stringResource(R.string.download_folder_choose)) } },
            dismissButton = { TextButton(onClick = { grant.dialog = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
        null -> Unit
    }
    return grant
}

/** State of [rememberFreeTubeFolderGrant]. The view model decides; the screen calls these on its events. */
@Stable
class FolderGrant internal constructor() {
    internal enum class Dialog { EXPLAIN, REFUSED }

    internal var dialog by mutableStateOf<Dialog?>(null)
    internal var folderExists by mutableStateOf(true)

    /** Explains, then opens the picker. [folderExists]: `DownloadFolder.prepare()` made `Download/FreeTube`. */
    fun request(folderExists: Boolean) {
        this.folderExists = folderExists
        dialog = Dialog.EXPLAIN
    }

    /** The user picked another folder: say so and offer to pick again. */
    fun refused() {
        dialog = Dialog.REFUSED
    }
}

/** Asks for POST_NOTIFICATIONS so download progress and results show; downloads work either way. */
@Composable
fun rememberNotificationPermissionRequest(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return {
        if (!context.hasNotificationPermission()) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

private fun Context.hasNotificationPermission() =
    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
