package com.autolog.app.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector

enum class BottomNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    Cars("cars", "Мои авто", Icons.Filled.DirectionsCar),
    History("history", "История", Icons.Filled.History),
    Settings("settings", "Настройки", Icons.Filled.Settings)
}