package com.tisma.kart.ui

import android.view.ViewGroup
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Muestra la [view] de la actividad (ya enlazada con [com.tisma.kart.camera.VideoRecorder.bind]).
 * La vista es una sola para toda la actividad: crear otra obligaría a reenlazar la cámara, y
 * reenlazar corta el video que se está grabando.
 */
@Composable
fun CameraPreview(view: PreviewView, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = {
            (view.parent as? ViewGroup)?.removeView(view)
            view
        },
    )
}
