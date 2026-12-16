package io.qbase.freetube.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.qbase.freetube.ui.screen.debug.ExtractorDebugScreen
import io.qbase.freetube.ui.screen.home.HomeScreen
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object ExtractorDebugRoute

@Composable
fun FreeTubeNavHost(modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = HomeRoute, modifier = modifier) {
        composable<HomeRoute> {
            HomeScreen(onOpenExtractorDebug = { navController.navigate(ExtractorDebugRoute) })
        }
        composable<ExtractorDebugRoute> {
            ExtractorDebugScreen(onBack = navController::popBackStack)
        }
    }
}
