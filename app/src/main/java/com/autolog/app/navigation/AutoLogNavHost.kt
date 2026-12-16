package com.autolog.app.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.autolog.app.ui.screens.AddCarScreen
import com.autolog.app.ui.screens.CarDetailScreen
import com.autolog.app.ui.screens.CarsScreen
import com.autolog.app.ui.screens.HistoryScreen
import com.autolog.app.navigation.SelectedCar
import com.autolog.app.ui.screens.LoginScreen
import com.autolog.app.ui.screens.SettingsScreen

@Composable
fun AutoLogNavHost() {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    Scaffold(
        bottomBar = {
            if (currentRoute != "login") {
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
            startDestination = "login",
            modifier = Modifier.padding(top = innerPadding.calculateTopPadding())
        ) {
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
