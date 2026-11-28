package com.example

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.OverviewScreen
import com.example.ui.screens.RulesScreen
import com.example.ui.screens.SessionsScreen
import com.example.ui.screens.VaultScreen
import com.example.ui.theme.ScrollGuardTheme
import com.example.ui.viewmodel.MainViewModel

private data class NavDestinationItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val navItems = listOf(
    NavDestinationItem("overview", "Overview", Icons.Filled.BarChart, Icons.Outlined.BarChart),
    NavDestinationItem("sessions", "Sessions", Icons.Filled.History, Icons.Outlined.History),
    NavDestinationItem("rules", "Limits", Icons.Filled.Lock, Icons.Outlined.Lock),
    NavDestinationItem("vault", "Vault", Icons.Filled.Shield, Icons.Outlined.Shield),
)

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ScrollGuardTheme {
                ScrollGuardRoot()
            }
        }
    }
}

@Composable
private fun ScrollGuardRoot(
    viewModel: MainViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshEnvironmentStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (!state.onboardingCompleted) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            modifier = Modifier.fillMaxSize(),
        ) { innerPadding ->
            OnboardingScreen(
                state = state,
                onCompleteOnboarding = viewModel::configurePinAndFinishOnboarding,
                modifier = Modifier.padding(innerPadding),
            )
        }
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: "overview"

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        navItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label,
                                    )
                                },
                                label = { Text(item.label) },
                                modifier = Modifier.testTag("nav_${item.route}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail {
                        navItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label,
                                    )
                                },
                                label = { Text(item.label) },
                                modifier = Modifier.testTag("rail_${item.route}"),
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = "overview",
                    modifier = Modifier.weight(1f),
                ) {
                    composable("overview") {
                        OverviewScreen(
                            state = state,
                            onSelectTimeframe = viewModel::selectTimeframe,
                            onNavigateToSessions = { navigateTo("sessions") },
                            onNavigateToVault = { navigateTo("vault") },
                        )
                    }
                    composable("sessions") {
                        SessionsScreen(state = state)
                    }
                    composable("rules") {
                        RulesScreen(
                            state = state,
                            onSaveRule = viewModel::saveRule,
                            onClearLock = viewModel::clearLock,
                            onVerifyPin = viewModel::verifyPin,
                        )
                    }
                    composable("vault") {
                        VaultScreen(
                            state = state,
                            onExportBackup = viewModel::exportEncryptedBackup,
                            onImportBackup = viewModel::importEncryptedBackup,
                            onClearBackupStatus = viewModel::clearBackupStatus,
                            onUpdatePin = viewModel::updatePin,
                            onSetBiometricEnabled = viewModel::setBiometricEnabled,
                            onSetSettingsLockEnabled = viewModel::setSettingsLockEnabled,
                            onVerifyPin = viewModel::verifyPin,
                            onClearUsageHistory = viewModel::clearUsageHistory,
                            onRefreshStatus = viewModel::refreshEnvironmentStatus,
                        )
                    }
                }
            }
        }
    }
}
