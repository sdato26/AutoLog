package com.autolog.app.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.autolog.app.data.SupabaseProvider
import com.autolog.app.ui.components.BrandLogo
import com.autolog.app.ui.components.BrandPanel
import com.autolog.app.ui.screens.AddCarScreen
import com.autolog.app.ui.screens.CarDetailScreen
import com.autolog.app.ui.screens.CarsScreen
import com.autolog.app.ui.screens.DemoGarageScreen
import com.autolog.app.ui.screens.HistoryScreen
import com.autolog.app.ui.screens.LoginScreen
import com.autolog.app.ui.screens.SettingsScreen
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.flow.first

@Composable
fun AutoLogNavHost() {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    Scaffold(
        bottomBar = {
            if (currentRoute == BottomNavItem.Cars.route ||
                currentRoute == BottomNavItem.History.route ||
                currentRoute == BottomNavItem.Settings.route
            ) {
                val colors = MaterialTheme.colorScheme
                NavigationBar(
                    containerColor = colors.surface,
                    tonalElevation = 0.dp,
                    modifier = Modifier.drawBehind {
                        drawLine(colors.outlineVariant, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
                    }
                ) {
                    BottomNavItem.entries.forEach { item ->
                        NavigationBarItem(
                            selected = currentRoute == item.route,
                            onClick = {
                                navController.navigate(item.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(item.icon, contentDescription = null) },
                            label = { Text(item.label, style = MaterialTheme.typography.labelSmall) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = colors.primary,
                                selectedTextColor = colors.primary,
                                indicatorColor = colors.primaryContainer,
                                unselectedIconColor = colors.onSurfaceVariant,
                                unselectedTextColor = colors.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "splash",
            modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding),
            enterTransition = {
                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(320))
            },
            exitTransition = {
                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(320))
            },
            popEnterTransition = {
                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(320))
            },
            popExitTransition = {
                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(320))
            }
        ) {
            composable("splash") {
                BrandPanel(Modifier.fillMaxSize()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BrandLogo()
                        Spacer(modifier = Modifier.height(28.dp))
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
                    }
                }

                LaunchedEffect(Unit) {
                    if (com.autolog.app.BuildConfig.SUPABASE_URL.isBlank() ||
                        com.autolog.app.BuildConfig.SUPABASE_PUBLISHABLE_KEY.isBlank()
                    ) {
                        navController.navigate("login") {
                            popUpTo("splash") { inclusive = true }
                        }
                        return@LaunchedEffect
                    }
                    val startedAt = System.currentTimeMillis()
                    val status = SupabaseProvider.client.auth.sessionStatus
                        .first { it !is SessionStatus.Initializing }
                    val elapsed = System.currentTimeMillis() - startedAt
                    if (elapsed < 1100) {
                        kotlinx.coroutines.delay(1100 - elapsed)
                    }
                    val authenticated = status is SessionStatus.Authenticated ||
                        SupabaseProvider.client.auth.currentSessionOrNull() != null
                    if (authenticated) {
                        navController.navigate(BottomNavItem.Cars.route) {
                            popUpTo("splash") { inclusive = true }
                        }
                    } else {
                        navController.navigate("login") {
                            popUpTo("splash") { inclusive = true }
                        }
                    }
                }
            }
            composable("login") {
                LoginScreen(
                    onDemoClick = { navController.navigate("demo") },
                    onLoginSuccess = {
                        navController.navigate(BottomNavItem.Cars.route) {
                            popUpTo("login") { inclusive = true }
                        }
                    }
                )
            }
            composable("demo") { DemoGarageScreen(onExit = { navController.popBackStack() }) }
            composable(BottomNavItem.Cars.route) {
                CarsScreen(
                    onAddCarClick = { navController.navigate("add_car") },
                    onCarClick = { carId ->
                        SelectedCar.carId = carId
                        navController.navigate(BottomNavItem.History.route)
                    },
                    onEditCarClick = { carId ->
                        SelectedCar.carId = carId
                        navController.navigate("car_detail/$carId")
                    },
                    onOsagoClick = { carId ->
                        SelectedCar.carId = carId
                        navController.navigate("car_detail/$carId")
                    }
                )
            }
            composable("car_detail/{carId}") { backStackEntry ->
                CarDetailScreen(carId = backStackEntry.arguments?.getString("carId"))
            }
            composable("add_car") {
                AddCarScreen(
                    onSaved = {
                        navController.popBackStack()
                    },
                    onCancel = {
                        navController.popBackStack()
                    }
                )
            }
            composable(BottomNavItem.History.route) {
                HistoryScreen(carId = SelectedCar.carId)
            }
            composable(BottomNavItem.Settings.route) {
                SettingsScreen(
                    onSignOut = {
                        navController.navigate("login") {
                            popUpTo(navController.graph.findStartDestination().id) { inclusive = true }
                        }
                    }
                )
            }
        }
    }
}
