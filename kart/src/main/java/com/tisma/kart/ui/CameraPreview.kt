package com.tisma.kart.ui

import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.tisma.kart.camera.VideoRecorder

/** Vista previa de la cámara; enlaza el [recorder] al crearse la vista. */
@Composable
fun CameraPreview(recorder: VideoRecorder, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PreviewView(ctx).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                scaleType = PreviewView.ScaleType.FILL_CENTER
                recorder.bind(this)
            }
        },
    )
}
