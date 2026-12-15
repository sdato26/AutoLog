package com.autolog.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import com.autolog.app.ui.theme.AutoLogTheme
import com.autolog.app.ui.theme.ThemeController
import com.autolog.app.navigation.AutoLogNavHost

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeController.init(this)
        setContent {
            AutoLogTheme {
                AutoLogNavHost()
            }
        }
    }
}