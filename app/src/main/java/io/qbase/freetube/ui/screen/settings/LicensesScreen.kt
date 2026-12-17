package io.qbase.freetube.ui.screen.settings

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.qbase.freetube.R

/** A component shipped in the app and its license. */
data class OpenSourceComponent(val name: String, val license: String, val url: String)

/**
 * Everything the APK contains, with its license (DESIGN.md §1.3). Keep this in sync with
 * `gradle/libs.versions.toml` and `tools/ffmpeg/build.sh`.
 */
val OPEN_SOURCE_COMPONENTS = listOf(
    OpenSourceComponent("NewPipe Extractor", "GPL-3.0", "https://github.com/TeamNewPipe/NewPipeExtractor"),
    OpenSourceComponent("FFmpeg (built from source, see tools/ffmpeg)", "LGPL-2.1-or-later", "https://ffmpeg.org/legal.html"),
    OpenSourceComponent("LAME MP3 encoder", "LGPL-2.0-or-later", "https://lame.sourceforge.io"),
    OpenSourceComponent("Opus codec", "BSD-3-Clause", "https://opus-codec.org/license/"),
    OpenSourceComponent("AndroidX: Compose, Media3, Room, Paging, Navigation, DataStore, Lifecycle", "Apache-2.0", "https://developer.android.com/jetpack/androidx"),
    OpenSourceComponent("Dagger / Hilt", "Apache-2.0", "https://dagger.dev"),
    OpenSourceComponent("Kotlin, kotlinx.coroutines, kotlinx.serialization", "Apache-2.0", "https://kotlinlang.org"),
    OpenSourceComponent("OkHttp", "Apache-2.0", "https://square.github.io/okhttp/"),
    OpenSourceComponent("Coil", "Apache-2.0", "https://coil-kt.github.io/coil/"),
    OpenSourceComponent("Guava (via Media3)", "Apache-2.0", "https://github.com/google/guava"),
    OpenSourceComponent("Protocol Buffers (lite)", "BSD-3-Clause", "https://github.com/protocolbuffers/protobuf"),
    OpenSourceComponent("Mozilla Rhino", "MPL-2.0", "https://github.com/mozilla/rhino"),
    OpenSourceComponent("jsoup", "MIT", "https://jsoup.org"),
    OpenSourceComponent("nanojson", "Apache-2.0", "https://github.com/TeamNewPipe/nanojson"),
    OpenSourceComponent("JSR-305 annotations", "BSD-3-Clause", "https://github.com/amaembo/jsr-305"),
    OpenSourceComponent("Material Symbols icons", "Apache-2.0", "https://fonts.google.com/icons"),
    // Not in the APK: fetched at runtime when SponsorBlock is on. Its license requires this credit.
    OpenSourceComponent("SponsorBlock segment data, by Ajay Ramachandran and contributors", "CC BY-NC-SA 4.0", "https://sponsor.ajay.app"),
)

private const val APP_LICENSE_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    fun open(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_licenses)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Text(
                    stringResource(R.string.licenses_app),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.clickable { open(APP_LICENSE_URL) }.padding(16.dp),
                )
            }
            items(OPEN_SOURCE_COMPONENTS, key = { it.name }) { component ->
                ListItem(
                    headlineContent = { Text(component.name) },
                    supportingContent = { Text(component.license) },
                    modifier = Modifier.clickable { open(component.url) },
                )
            }
        }
    }
}
