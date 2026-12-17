package com.autolog.app.navigation

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.autolog.app.R
import com.autolog.app.data.SupabaseProvider
import com.autolog.app.ui.screens.AddCarScreen
import com.autolog.app.ui.screens.CarDetailScreen
import com.autolog.app.ui.screens.CarsScreen
import com.autolog.app.ui.screens.HistoryScreen
import com.autolog.app.ui.screens.LoginScreen
import com.autolog.app.ui.screens.SettingsScreen
import com.autolog.app.ui.theme.BluePrimary
import com.autolog.app.ui.theme.BluePrimaryDark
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
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.87f)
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
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "splash",
            modifier = Modifier.padding(top = innerPadding.calculateTopPadding()),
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
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            brush = Brush.linearGradient(listOf(BluePrimary, BluePrimaryDark))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_foreground_img),
                            contentDescription = null,
                            modifier = Modifier.size(120.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "AutoLog",
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(28.dp))
                        CircularProgressIndicator(color = Color.White)
                    }
                }

                LaunchedEffect(Unit) {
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
                    onLoginSuccess = {
                        navController.navigate(BottomNavItem.Cars.route) {
                            popUpTo("login") { inclusive = true }
                        }
                    }
                )
            }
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
