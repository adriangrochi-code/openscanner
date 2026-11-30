package com.tisma.kart

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.tisma.kart.ui.KartColors
import com.tisma.kart.ui.KartTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KartTheme {
                // Pantalla vacía: las siguientes tareas añaden la grabación.
                Box(Modifier.fillMaxSize().background(KartColors.Background))
            }
        }
    }
}
