package io.qbase.freetube.ui.screen.debug

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.qbase.freetube.R
import io.qbase.freetube.core.account.AccountState
import io.qbase.freetube.core.model.AudioStream
import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.core.model.VideoStream
import io.qbase.freetube.ui.account.SignInActivity
import io.qbase.freetube.ui.components.message

/** Debug-only screen: resolve a video id or URL through NewPipeExtractor and list its streams (M0 exit criterion). */
@Composable
fun ExtractorDebugScreen(
    onBack: () -> Unit,
    viewModel: ExtractorDebugViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    val signIn = rememberLauncherForActivityResult(SignInActivity.Contract()) {}
    ExtractorDebugContent(
        state = state,
        account = account,
        onInputChange = viewModel::onInputChange,
        onResolve = viewModel::resolve,
        onSignIn = { signIn.launch(Unit) },
        onSignOut = viewModel::signOut,
        onProbe = viewModel::probe,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExtractorDebugContent(
    state: ExtractorDebugUiState,
    account: AccountState,
    onInputChange: (String) -> Unit,
    onResolve: () -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onProbe: () -> Unit,
    onBack: () -> Unit,
) {
    val accountText = stringResource(R.string.debug_signed_in_account, account.name)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.debug_extractor_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.input,
                        onValueChange = onInputChange,
                        label = { Text(stringResource(R.string.debug_extractor_input_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { onResolve() }),
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = onResolve, enabled = !state.loading && state.input.isNotBlank()) {
                        Text(stringResource(R.string.debug_extractor_resolve))
                    }
                }
            }
            // Temporary signed-in probe (plan step 0 of the sign-in fallback).
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(accountText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    if (account == AccountState.SignedIn) {
                        OutlinedButton(onClick = onSignOut) { Text(stringResource(R.string.debug_sign_out)) }
                    } else {
                        OutlinedButton(onClick = onSignIn) { Text(stringResource(R.string.debug_sign_in)) }
                    }
                    OutlinedButton(onClick = onProbe, enabled = !state.probing && state.input.isNotBlank()) {
                        Text(stringResource(R.string.debug_signed_in_probe))
                    }
                }
            }
            if (state.probing) item { CircularProgressIndicator() }
            state.probe?.let { lines ->
                items(lines) { Text(it, style = MaterialTheme.typography.bodySmall) }
                item { HorizontalDivider() }
            }
            if (state.loading) item { CircularProgressIndicator() }
            state.error?.let { error ->
                item { Text(error.message(), color = MaterialTheme.colorScheme.error) }
            }
            state.detail?.let { detailItems(it) }
        }
    }
}

private fun LazyListScope.detailItems(detail: VideoDetail) {
    val summary = detail.summary
    item {
        AsyncImage(
            model = summary.thumbnailUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
        )
    }
    item { Text(summary.title, style = MaterialTheme.typography.titleMedium) }
    item {
        Text(
            listOfNotNull(
                summary.channelName,
                summary.durationSec?.let { "%d:%02d".format(it / 60, it % 60) },
                summary.viewCount?.let { "$it views" },
                summary.uploadedText,
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    item { HorizontalDivider() }
    item { Text("Video only (${detail.streams.videoOnly.size})", style = MaterialTheme.typography.titleSmall) }
    items(detail.streams.videoOnly) { Text(it.describe(), style = MaterialTheme.typography.bodySmall) }
    item { Text("Audio only (${detail.streams.audioOnly.size})", style = MaterialTheme.typography.titleSmall) }
    items(detail.streams.audioOnly) { Text(it.describe(), style = MaterialTheme.typography.bodySmall) }
    item { Text("Muxed (${detail.streams.muxed.size})", style = MaterialTheme.typography.titleSmall) }
    items(detail.streams.muxed) { Text(it.describe(), style = MaterialTheme.typography.bodySmall) }
    item {
        Text(
            "DASH: ${detail.streams.dashManifestUrl != null} · HLS: ${detail.streams.hlsUrl != null} · " +
                "related: ${detail.related.size} · chapters: ${detail.chapters.size}",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun VideoStream.describe() =
    "itag $itag · ${height}p$fps · ${container.extension} · $codec · ${bitrate / 1000} kbps" +
        (contentLength?.let { " · %.1f MB".format(it / 1_000_000.0) } ?: "")

private fun AudioStream.describe() =
    "itag $itag · ${container.extension} · $codec · ${bitrate / 1000} kbps" +
        (language?.let { " · $it" } ?: "") +
        (contentLength?.let { " · %.1f MB".format(it / 1_000_000.0) } ?: "")
