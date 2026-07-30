package com.omnipost.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.omnipost.app.ui.OmnipostNavHost
import com.omnipost.app.ui.theme.OmnipostTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            OmnipostTheme {
                OmnipostNavHost()
            }
        }
    }
}
