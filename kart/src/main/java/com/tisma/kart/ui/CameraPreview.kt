package com.tisma.kart.ui

import android.view.ViewGroup
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Muestra la [view] de la actividad (ya enlazada con [com.tisma.kart.camera.VideoRecorder.bind]).
 * La vista es una sola para toda la actividad: crear otra obligaría a reenlazar la cámara, y
 * reenlazar corta el video que se está grabando. La actividad la deja siempre en el mismo sitio del
 * árbol (debajo de las pantallas) y sólo cambia su posición y tamaño: al recuadro de la grilla o al
 * centro del HUD. Si alguna vez se compone en otro lugar, [factory] la quita de su padre anterior.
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
