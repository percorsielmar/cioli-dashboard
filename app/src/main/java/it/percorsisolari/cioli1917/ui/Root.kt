package it.percorsisolari.cioli1917.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SolarPower
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import it.percorsisolari.cioli1917.AppContainer
import it.percorsisolari.cioli1917.data.repository.SessionState

private enum class Tab(val label: String, val icon: ImageVector) {
    PLANT("Impianto", Icons.Default.SolarPower),
    REPORT("Report", Icons.Default.Assessment),
    ALERTS("Avvisi", Icons.Default.Warning),
    SETTINGS("Impostazioni", Icons.Default.Settings)
}

@Composable
private inline fun <reified T : ViewModel> containerViewModel(crossinline create: () -> T): T =
    viewModel(factory = viewModelFactory { initializer { create() } })

@Composable
fun CioliRoot(container: AppContainer) = CioliTheme {
    val session by container.session.state.collectAsStateWithLifecycle()
    if (session == SessionState.SIGNED_IN) {
        MainScreen(container)
    } else {
        LoginScreen(containerViewModel { LoginViewModel(container) }, expired = session == SessionState.EXPIRED)
    }
}

@Composable
private fun MainScreen(container: AppContainer) {
    AskNotificationPermission()
    val navigation = rememberNavController()
    val route = navigation.currentBackStackEntryAsState().value?.destination?.route
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = route == tab.name,
                        onClick = {
                            navigation.navigate(tab.name) {
                                popUpTo(navigation.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { padding ->
        NavHost(navigation, startDestination = Tab.PLANT.name, Modifier.padding(padding)) {
            composable(Tab.PLANT.name) { DashboardScreen(containerViewModel { DashboardViewModel(container) }) }
            composable(Tab.REPORT.name) { ReportScreen(containerViewModel { ReportViewModel(container) }) }
            composable(Tab.ALERTS.name) { AlertsScreen(containerViewModel { AlertsViewModel(container) }) }
            composable(Tab.SETTINGS.name) { SettingsScreen(containerViewModel { SettingsViewModel(container) }) }
        }
    }
}

@Composable
private fun AskNotificationPermission() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
}
