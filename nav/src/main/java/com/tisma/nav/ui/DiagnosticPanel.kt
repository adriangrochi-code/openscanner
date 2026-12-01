package com.tisma.nav.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Interruptor de diagnóstico: etiqueta, estado y acción. */
data class DiagToggle(val label: String, val on: Boolean, val onChange: (Boolean) -> Unit)

/**
 * Panel de diagnóstico TEMPORAL (ocupa la mitad inferior; el mapa queda visible arriba). Se quita
 * junto con DiagnosticText.kt y las funciones diag* de map.js.
 */
@Composable
fun DiagnosticPanel(
    text: String,
    toggles: List<DiagToggle>,
    onRepaint: () -> Unit,
    onCopy: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .fillMaxHeight(0.62f)
            .background(Color(0xEE1E1E22))
            .navigationBarsPadding()
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onCopy) { Text("Copiar") }
            Button(onClick = onRepaint) { Text("Forzar redibujo") }
            Button(onClick = onClose) { Text("Cerrar") }
        }
        toggles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t ->
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = t.on, onCheckedChange = t.onChange)
                        Text(t.label, color = NavColors.Text, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
        }
        SelectionContainer(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(text, color = NavColors.TextDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp)
        }
    }
}
