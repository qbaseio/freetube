package io.qbase.freetube.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextOverflow
import io.qbase.freetube.R
import io.qbase.freetube.core.model.RichText

/** Description text, collapsed to a few lines with a show more/less toggle. HTML links are clickable. */
@Composable
fun ExpandableRichText(text: RichText, modifier: Modifier = Modifier, collapsedLines: Int = 3) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var overflows by remember { mutableStateOf(false) }
    val linkColor = MaterialTheme.colorScheme.primary
    val annotated = remember(text, linkColor) {
        when (text.format) {
            RichText.Format.HTML -> AnnotatedString.fromHtml(
                text.content,
                linkStyles = TextLinkStyles(style = SpanStyle(color = linkColor)),
            )
            else -> AnnotatedString(text.content)
        }
    }
    Column(modifier.animateContentSize()) {
        Text(
            annotated,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
        )
        if (expanded || overflows) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.action_show_less else R.string.action_show_more))
            }
        }
    }
}
