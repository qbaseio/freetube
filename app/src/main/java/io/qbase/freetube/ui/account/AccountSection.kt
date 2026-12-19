package io.qbase.freetube.ui.account

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.qbase.freetube.R
import io.qbase.freetube.core.account.AccountState

/**
 * Starts the optional YouTube sign-in (DESIGN.md §5.3): first the risk warning, then [SignInActivity].
 * Returns the action that starts it; [onSignedIn] runs once a login is stored.
 */
@Composable
fun rememberYoutubeSignIn(onSignedIn: () -> Unit = {}): () -> Unit {
    val signedIn by rememberUpdatedState(onSignedIn)
    var warning by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(SignInActivity.Contract()) { if (it) signedIn() }
    if (warning) {
        AlertDialog(
            onDismissRequest = { warning = false },
            title = { Text(stringResource(R.string.sign_in_warning_title)) },
            text = { Text(stringResource(R.string.sign_in_warning_text)) },
            confirmButton = {
                TextButton(onClick = {
                    warning = false
                    launcher.launch(Unit)
                }) { Text(stringResource(R.string.action_continue)) }
            },
            dismissButton = { TextButton(onClick = { warning = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    return { warning = true }
}

/** The You tab's YouTube account row: what the login is for, and Sign in / Sign out. */
@Composable
fun YoutubeAccountRow(state: AccountState, onSignOut: () -> Unit, modifier: Modifier = Modifier) {
    val signIn = rememberYoutubeSignIn()
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(if (state == AccountState.SignedIn) R.drawable.ic_account_circle_filled else R.drawable.ic_account_circle),
            contentDescription = null,
            modifier = Modifier.size(40.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.account_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(
                    when (state) {
                        AccountState.SignedOut -> R.string.account_signed_out
                        AccountState.SignedIn -> R.string.account_signed_in
                        AccountState.Expired -> R.string.account_expired
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = if (state == AccountState.Expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state == AccountState.SignedIn) {
            TextButton(onClick = onSignOut) { Text(stringResource(R.string.action_sign_out)) }
        } else {
            OutlinedButton(onClick = signIn) { Text(stringResource(R.string.action_sign_in)) }
        }
    }
}
