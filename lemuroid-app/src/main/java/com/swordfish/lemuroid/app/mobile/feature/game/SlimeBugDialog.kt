package com.swordfish.lemuroid.app.mobile.feature.game

import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swordfish.lemuroid.app.shared.game.BaseGameScreenViewModel
import com.swordfish.lemuroid.app.shared.game.bug.SlimeBugReport
import kotlinx.coroutines.launch

/** Prints tirados no instante em que o botão BUG foi apertado (antes de abrir a janela). */
data class BugShots(val game: Bitmap?, val window: Bitmap?)

/** Tira os dois prints na hora do toque. */
internal suspend fun captureBugShots(
    context: Context,
    viewModel: BaseGameScreenViewModel,
): BugShots {
    val window = context.findActivity()?.let { SlimeBugReport.captureWindow(it) }
    val game = viewModel.bugGameShot()
    return BugShots(game, window)
}

@Composable
fun SlimeBugDialog(
    viewModel: BaseGameScreenViewModel,
    shots: BugShots,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<SlimeBugReport.Report?>(null) }

    val done = report
    if (done == null) {
        AlertDialog(
            onDismissRequest = { if (!saving) onDismiss() },
            title = { Text("Reportar bug") },
            text = {
                Column {
                    (shots.window ?: shots.game)?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Print",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 160.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    Text("O print e o log já foram tirados. Conte o que aconteceu (opcional):", fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.take(500) },
                        placeholder = { Text("Ex.: deu SHINY na tela de título") },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving,
                    )
                    if (saving) {
                        Spacer(Modifier.height(10.dp))
                        CircularProgressIndicator()
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !saving, onClick = {
                    saving = true
                    scope.launch {
                        val r =
                            runCatching {
                                SlimeBugReport.create(context, shots.game, shots.window, text, viewModel.bugInfo())
                            }.getOrNull()
                        saving = false
                        if (r == null) {
                            Toast.makeText(context, "Não consegui salvar o bug", Toast.LENGTH_LONG).show()
                            onDismiss()
                        } else {
                            report = r
                        }
                    }
                }) { Text("Salvar bug") }
            },
            dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("Cancelar") } },
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Bug registrado") },
            text = {
                Text(
                    "Salvei ${done.savedCount} arquivo(s) em ${done.folderLabel} (${done.name}).\n\n" +
                        "Toque em Enviar para mandar no grupo do WhatsApp ou para quem quiser." +
                        if (SlimeBugReport.GITHUB_REPO.isNotBlank()) " Ou abra no GitHub para ficar registrado lá." else "",
                )
            },
            confirmButton = {
                TextButton(onClick = { SlimeBugReport.share(context, done) }) { Text("Enviar") }
            },
            dismissButton = {
                if (SlimeBugReport.GITHUB_REPO.isNotBlank()) {
                    TextButton(onClick = { SlimeBugReport.openGithubIssue(context, done, text) }) { Text("GitHub") }
                } else {
                    TextButton(onClick = onDismiss) { Text("Fechar") }
                }
            },
        )
    }
}
