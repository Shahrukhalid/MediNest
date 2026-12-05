package com.medinest.professional.ui

import androidx.annotation.StringRes
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.GradientBackground
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.feature.dashboard.DashboardScreen
import com.medinest.professional.feature.settings.SettingsScreen
import com.medinest.professional.ui.common.PendingFeatureScreen

enum class TopLevelDestination(val route: String, @StringRes val label: Int, val icon: ImageVector, val plannedPhase: Int?) {
    DASHBOARD("dashboard", R.string.nav_dashboard, Icons.Filled.Home, null),
    PATIENTS("patients", R.string.nav_patients, Icons.Filled.Person, 3),
    CALENDAR("calendar", R.string.nav_calendar, Icons.Filled.DateRange, 8),
    ASSISTANT("assistant", R.string.nav_assistant, Icons.Filled.Star, 10),
    SETTINGS("settings", R.string.nav_settings, Icons.Filled.Settings, null),
}

@Composable
fun MediNestAppShell() {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination
    val reduced = MediNestTheme.reducedMotion

    GradientBackground {
        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = {
                NavigationBar(containerColor = MediNestTheme.colors.glassFill) {
                    TopLevelDestination.entries.forEach { dest ->
                        val selected = current?.hierarchy?.any { it.route == dest.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                nav.navigate(dest.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(dest.icon, contentDescription = null) },
                            label = { Text(stringResource(dest.label)) },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = MediNestTheme.scheme.primaryContainer,
                                selectedIconColor = MediNestTheme.scheme.onPrimaryContainer,
                            ),
                        )
                    }
                }
            },
        ) { padding ->
            NavHost(
                navController = nav,
                startDestination = TopLevelDestination.DASHBOARD.route,
                modifier = Modifier.padding(padding),
                enterTransition = { if (reduced) fadeIn(snapSpec()) else fadeIn() },
                exitTransition = { if (reduced) fadeOut(snapSpec()) else fadeOut() },
            ) {
                composable(TopLevelDestination.DASHBOARD.route) { DashboardScreen() }
                composable(TopLevelDestination.SETTINGS.route) { SettingsScreen() }
                TopLevelDestination.entries.filter { it.plannedPhase != null }.forEach { dest ->
                    composable(dest.route) {
                        PendingFeatureScreen(title = stringResource(dest.label), phase = dest.plannedPhase!!)
                    }
                }
            }
        }
    }
}

private fun snapSpec() = androidx.compose.animation.core.snap<Float>()
