package killua.dev.cleaner.ui.logs

import androidx.compose.runtime.Composable
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import killua.dev.arsenal.material.templates.logger.ArsenalLogViewer
import killua.dev.arsenal.material.templates.logger.rememberLogViewerStrings
import killua.dev.arsenal.navigation.annotation.NavDestination

@NavDestination(route = "logs")
@Composable
fun LogsScreen(navController: NavHostController, backStackEntry: NavBackStackEntry) {
    ArsenalLogViewer(
        strings = rememberLogViewerStrings(),
        onBack = { navController.navigateUp() },
    )
}
