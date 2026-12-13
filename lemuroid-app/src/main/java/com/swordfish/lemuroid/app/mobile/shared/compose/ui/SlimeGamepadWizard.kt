package com.swordfish.lemuroid.app.mobile.shared.compose.ui

import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp

// Slime droid: assistente "aperte o botão que vai ser o A…" (Configurações e menu ≡ do jogo)

private val WIZARD_STEPS =
    listOf(
        KeyEvent.KEYCODE_BUTTON_A to "A",
        KeyEvent.KEYCODE_BUTTON_B to "B",
        KeyEvent.KEYCODE_BUTTON_L1 to "L",
        KeyEvent.KEYCODE_BUTTON_R1 to "R",
        KeyEvent.KEYCODE_BUTTON_START to "START",
        KeyEvent.KEYCODE_BUTTON_SELECT to "SELECT",
    )

@Composable
fun SlimeMappingWizard(
    device: InputDevice,
    onDone: (Map<Int, Int>) -> Unit,
    onCancel: () -> Unit,
) {
    var step by remember { mutableStateOf(0) }
    val mapping = remember { mutableStateMapOf<Int, Int>() }
    var warning by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }

    fun next() {
        warning = null
        if (step + 1 >= WIZARD_STEPS.size) onDone(mapping.toMap()) else step++
    }

    LaunchedEffect(step) { runCatching { focus.requestFocus() } }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Mapear ${device.name}") },
        text = {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .focusRequester(focus)
                        .focusable()
                        .onPreviewKeyEvent { e ->
                            val native = e.nativeKeyEvent
                            if (native.device?.descriptor != device.descriptor) return@onPreviewKeyEvent false
                            if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                                val code = native.keyCode
                                val usedBy = mapping.entries.firstOrNull { it.value == code && it.key != WIZARD_STEPS[step].first }
                                if (usedBy != null) {
                                    val name = WIZARD_STEPS.first { it.first == usedBy.key }.second
                                    warning = "Esse botão já virou o $name. Aperte outro."
                                } else {
                                    mapping[WIZARD_STEPS[step].first] = code
                                    next()
                                }
                            }
                            true
                        },
            ) {
                Column {
                    Text(
                        "Passo ${step + 1} de ${WIZARD_STEPS.size}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "Aperte no controle o botão que vai ser o ${WIZARD_STEPS[step].second}",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                    warning?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Text(
                        "O direcional (setas) é reconhecido sozinho.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { next() }) { Text("Pular") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } },
    )
}
