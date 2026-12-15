package com.autolog.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.autolog.app.data.SupabaseProvider
import com.autolog.app.ui.theme.ThemeController
import com.autolog.app.ui.theme.ThemeMode
import io.github.jan.supabase.auth.auth

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    onSignOut: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var email by remember { mutableStateOf<String?>(null) }
    var isSigningOut by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        email = SupabaseProvider.client.auth.currentUserOrNull()?.email
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = "Настройки")

            Spacer(modifier = Modifier.height(16.dp))

            Text(text = email ?: "Email не найден")

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "Тема",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = ThemeController.mode == ThemeMode.SYSTEM,
                    onClick = { ThemeController.setMode(ThemeMode.SYSTEM, context) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3)
                ) {
                    Text("Системная")
                }
                SegmentedButton(
                    selected = ThemeController.mode == ThemeMode.LIGHT,
                    onClick = { ThemeController.setMode(ThemeMode.LIGHT, context) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3)
                ) {
                    Text("Светлая")
                }
                SegmentedButton(
                    selected = ThemeController.mode == ThemeMode.DARK,
                    onClick = { ThemeController.setMode(ThemeMode.DARK, context) },
                    shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3)
                ) {
                    Text("Темная")
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = {
                    isSigningOut = true
                },
                enabled = !isSigningOut,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Выйти")
            }
        }
    }

    if (isSigningOut) {
        LaunchedEffect(Unit) {
            try {
                SupabaseProvider.client.auth.signOut()
            } finally {
                onSignOut()
            }
        }
    }
}
