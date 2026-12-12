package com.cyclecount.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.cyclecount.app.ui.CycleCountApp
import com.cyclecount.app.ui.theme.CycleCountTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CycleCountTheme {
                CycleCountApp()
            }
        }
    }
}
