package com.swordfish.lemuroid.app.mobile.feature.main

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swordfish.lemuroid.app.shared.game.rom.RomAnalyzer
import com.swordfish.lemuroid.app.shared.game.rom.RomProfile
import com.swordfish.lemuroid.app.shared.game.rom.SlimeRomProfiles
import com.swordfish.lemuroid.lib.library.db.entity.Game
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/** "Fazer leitura da ROM": tela de carregamento enquanto o app lê o arquivo, depois o resultado. */
@Composable
fun RomReadDialog(
    game: Game,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var progress by remember { mutableStateOf(0f) }
    var message by remember { mutableStateOf("Abrindo a ROM…") }
    var result by remember { mutableStateOf<RomProfile?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(game.id) {
        withContext(Dispatchers.IO) {
            runCatching {
                progress = 0.05f
                val raw =
                    context.contentResolver.openInputStream(Uri.parse(game.fileUri))?.use { it.readBytes() }
                        ?: error("Não consegui abrir o arquivo")
                val rom = unzipIfNeeded(raw)
                val profile =
                    RomAnalyzer.analyze(rom) { p, m ->
                        progress = p
                        message = m
                        Thread.sleep(450) // dá tempo de ver cada etapa
                    }
                SlimeRomProfiles.save(profile)
                profile
            }.onSuccess { result = it }
                .onFailure { error = it.message ?: "Não consegui ler esta ROM" }
        }
    }

    val finished = result != null || error != null
    AlertDialog(
        onDismissRequest = { if (finished) onDismiss() },
        title = { Text(if (finished) "Leitura da ROM" else "Lendo a ROM…") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!finished) {
                    Text(game.displayName(), fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text(message, fontSize = 13.sp)
                } else if (error != null) {
                    Text("Não deu certo: $error")
                } else {
                    result?.let { ResultBody(it) }
                }
            }
        },
        confirmButton = { if (finished) TextButton(onClick = onDismiss) { Text("Fechar") } },
    )
}

@Composable
private fun ResultBody(p: RomProfile) {
    val title = if (p.title.isBlank()) "(sem título)" else p.title
    Text("${p.family} · $title", fontWeight = FontWeight.Bold)
    Text("Código ${p.code} · versão ${p.version} · ${p.language}", fontSize = 13.sp)
    Text("Assinatura (CRC32): %08X · %.1f MB".format(p.crc, p.size / 1048576.0), fontSize = 13.sp)
    p.notes.forEach { Text("• $it", fontSize = 13.sp) }
    Spacer(Modifier.height(4.dp))
    if (p.family == "Outro") {
        Text("Recursos de caça: indisponíveis neste jogo.", fontWeight = FontWeight.SemiBold)
    } else {
        val ok = p.standardLayout
        Text("O que deve funcionar:", fontWeight = FontWeight.SemiBold)
        Text("✔ AUTO Inicial e detecção de shiny", fontSize = 13.sp)
        Text(
            (if (ok) "✔" else "⚠") + " Caça na grama e pesca" + if (ok) "" else " (depende de testar)",
            fontSize = 13.sp,
        )
        Text(
            (if (ok) "✔" else "⚠") + " Companheiro, PC em qualquer lugar e tela cheia" +
                if (ok) "" else " (feitos pro FireRed original; podem falhar)",
            fontSize = 13.sp,
        )
        Text("A leitura fica salva. Pode jogar normalmente.", fontSize = 13.sp)
    }
}

private fun unzipIfNeeded(raw: ByteArray): ByteArray {
    if (raw.size < 4 || raw[0] != 'P'.code.toByte() || raw[1] != 'K'.code.toByte()) return raw
    ZipInputStream(ByteArrayInputStream(raw)).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            val n = entry.name.lowercase()
            if (n.endsWith(".gba") || n.endsWith(".gbc") || n.endsWith(".gb")) return zip.readBytes()
        }
    }
    error("Não achei a ROM dentro do .zip")
}
