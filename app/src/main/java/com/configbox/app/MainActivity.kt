package com.configbox.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.ui.graphics.toArgb
import com.configbox.app.ui.ConfigBoxApp
import com.configbox.app.ui.ConfigBoxViewModel
import com.configbox.app.ui.theme.ConfigBoxTheme
import com.configbox.app.ui.theme.JadeChrome

class MainActivity : ComponentActivity() {

    private val viewModel: ConfigBoxViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val chromeArgb = JadeChrome.toArgb()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(chromeArgb, chromeArgb),
            navigationBarStyle = SystemBarStyle.light(chromeArgb, chromeArgb)
        )
        setContent {
            ConfigBoxTheme {
                ConfigBoxApp(viewModel = viewModel)
            }
        }
    }
}
