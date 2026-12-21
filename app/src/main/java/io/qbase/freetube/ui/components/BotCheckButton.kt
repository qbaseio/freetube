package io.qbase.freetube.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import io.qbase.freetube.R
import io.qbase.freetube.core.model.AppError
import io.qbase.freetube.ui.botcheck.BotCheckActivity

/**
 * "I'm not a bot" for a bot check the user can solve (a reCAPTCHA): opens [BotCheckActivity], then calls
 * [onSolved] so the caller retries. Draws nothing for other errors, including the sign-in kind of bot check.
 */
@Composable
fun BotCheckButton(error: AppError?, onSolved: () -> Unit) {
    val captchaUrl = (error as? AppError.BotCheck)?.captchaUrl ?: return
    val solved by rememberUpdatedState(onSolved)
    val launcher = rememberLauncherForActivityResult(BotCheckActivity.Solve()) { passed -> if (passed) solved() }
    Button(onClick = { launcher.launch(captchaUrl) }) { Text(stringResource(R.string.action_verify_not_bot)) }
}
