package io.qbase.freetube.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.qbase.freetube.R

/**
 * Top bar of the browsing tabs, laid out like YouTube's: FreeTube's mark and wordmark (or a [title])
 * on the left; [actions], Search (unless [onOpenSearch] is null) and Settings on the right. It keeps the surface color when content
 * scrolls under it, and with an enter-always [scrollBehavior] it hides on scroll down.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrandTopBar(
    /** Null hides the search icon (Home has its own search pill). */
    onOpenSearch: (() -> Unit)?,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            } else {
                Wordmark()
            }
        },
        actions = {
            actions()
            if (onOpenSearch != null) {
                IconButton(onClick = onOpenSearch) {
                    Icon(painterResource(R.drawable.ic_search), contentDescription = stringResource(R.string.nav_search))
                }
            }
            SettingsButton(onOpenSettings)
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surface,
        ),
        scrollBehavior = scrollBehavior,
        modifier = modifier,
    )
}

@Composable
private fun Wordmark() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.6).sp,
        )
    }
}
