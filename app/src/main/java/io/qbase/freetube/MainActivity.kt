package io.qbase.freetube

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import io.qbase.freetube.ui.navigation.FreeTubeNavHost
import io.qbase.freetube.ui.theme.FreeTubeTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FreeTubeTheme {
                FreeTubeNavHost()
            }
        }
    }
}
