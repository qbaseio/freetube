package io.qbase.freetube.ui.download

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.qbase.freetube.R

/** Opens the system folder picker (DESIGN.md §6.7), starting in Download/. [onPicked] gets the tree Uri. */
@Composable
fun rememberFolderPicker(onPicked: (Uri) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(onPicked)
    }
    return { launcher.launch(DownloadsRoot) }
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

/** Explains why the folder picker is about to open, before the first download. */
@Composable
fun FolderExplanationDialog(onChoose: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.download_folder_title)) },
        text = { Text(stringResource(R.string.download_folder_explanation)) },
        confirmButton = { TextButton(onClick = onChoose) { Text(stringResource(R.string.download_folder_choose)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** The shared Download/ folder of primary storage, where the picker opens. */
private val DownloadsRoot: Uri =
    DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download")
