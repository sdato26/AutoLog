package com.autolog.app

import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import com.autolog.app.ui.theme.AutoLogTheme
import com.autolog.app.ui.theme.ThemeController
import com.autolog.app.navigation.AutoLogNavHost
import com.autolog.app.data.ReminderWorker

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeController.init(this)
        ReminderWorker.schedule(this)
        com.autolog.app.data.MileageReminder.sync(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
        setContent {
            AutoLogTheme {
                AutoLogNavHost()
            }
        }
    }
}