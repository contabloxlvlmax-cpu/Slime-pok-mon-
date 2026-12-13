package com.swordfish.lemuroid.app.mobile.feature.settings.saves

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Slime droid: Configurações → Importar / exportar saves. */
@Composable
fun SavesTransferScreen(
    modifier: Modifier = Modifier,
    viewModel: SavesTransferViewModel,
) {
    val context = LocalContext.current
    val games by viewModel.games.collectAsState()
    val busy by viewModel.busy.collectAsState()
    val pendingImport by viewModel.pendingImport.collectAsState()
    var exportTarget by remember { mutableStateOf<SavesTransferViewModel.GameSave?>(null) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }

    val pickSave = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { viewModel.onImportFilePicked(it) }
    val createSave =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            exportTarget?.let { viewModel.exportTo(it.game, uri) }
            exportTarget = null
        }
    val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { viewModel.exportBackup(it) }
    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { viewModel.importBackup(it) }

    val withSave = games.filter { it.hasSave }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
    ) {
        if (busy) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Como funciona", fontWeight = FontWeight.Bold)
                    Text(
                        "• O que passa entre emuladores é o SAVE DO JOGO (arquivo .sav ou .srm), aquele feito no " +
                            "menu do próprio jogo.\n" +
                            "• Save states (.st0, .st1, .ss0…) são do formato de cada emulador e não abrem em outro. " +
                            "Antes de trocar, salve DENTRO do jogo no emulador antigo.\n" +
                            "• No My Boy, o .sav fica na pasta \"save\" dele, junto dos .st0.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }

        item { SectionTitle("Trazer de outro emulador") }
        item {
            ActionCard(
                icon = { Icon(Icons.Filled.Download, null) },
                title = "Importar save (.sav / .srm)",
                text = "Escolha o arquivo e depois o jogo. O save que já existia vai para um backup, não se perde.",
                button = "Escolher arquivo",
                enabled = !busy,
            ) { pickSave.launch(arrayOf("*/*")) }
        }

        item { SectionTitle("Levar para outro emulador") }
        if (withSave.isEmpty()) {
            item {
                Text(
                    "Nenhum jogo tem save ainda. Salve dentro do jogo pelo menos uma vez.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        items(withSave, key = { it.game.id }) { gs ->
            GameSaveRow(gs, enabled = !busy) {
                exportTarget = gs
                createSave.launch(viewModel.exportFileName(gs.game))
            }
        }

        item { SectionTitle("Trocar de celular") }
        item {
            ActionCard(
                icon = { Icon(Icons.Filled.Archive, null) },
                title = "Backup completo (.zip)",
                text = "Todos os saves, save states e os shinies guardados num arquivo só.",
                button = "Criar backup",
                enabled = !busy,
            ) {
                val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                createBackup.launch("Slime droid backup $date.zip")
            }
        }
        item {
            ActionCard(
                icon = { Icon(Icons.Filled.Unarchive, null) },
                title = "Restaurar backup (.zip)",
                text = "Coloca de volta tudo de um backup do Slime droid. Arquivos com o mesmo nome são substituídos.",
                button = "Escolher backup",
                enabled = !busy,
            ) { pickBackup.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) }
        }
    }

    pendingImport?.let { uri ->
        ImportGamePicker(
            fileName = remember(uri) { viewModel.fileNameOf(uri) },
            ordered = viewModel.suggestedOrder(remember(uri) { viewModel.fileNameOf(uri) }),
            onPick = { viewModel.importInto(it.game) },
            onDismiss = { viewModel.cancelImport() },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun ActionCard(
    icon: @Composable () -> Unit,
    title: String,
    text: String,
    button: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Card {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icon()
                Text(title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
            }
            Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
            OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.align(Alignment.End).padding(top = 8.dp)) {
                Text(button)
            }
        }
    }
}

@Composable
private fun GameSaveRow(
    gs: SavesTransferViewModel.GameSave,
    enabled: Boolean,
    onExport: () -> Unit,
) {
    val date = remember(gs.modifiedAt) { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(gs.modifiedAt)) }
    Card {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(gs.game.displayName(), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${gs.sizeBytes / 1024} KB · $date", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onExport, enabled = enabled) {
                Icon(Icons.Filled.Upload, null)
                Text("Exportar", modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

@Composable
private fun ImportGamePicker(
    fileName: String?,
    ordered: List<SavesTransferViewModel.GameSave>,
    onPick: (SavesTransferViewModel.GameSave) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<SavesTransferViewModel.GameSave?>(null) }
    val list =
        if (query.isBlank()) {
            ordered
        } else {
            ordered.filter { it.game.displayName().contains(query, ignoreCase = true) || it.game.fileName.contains(query, true) }
        }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Esse save é de qual jogo?") },
        text = {
            Column {
                if (fileName != null) {
                    Text("Arquivo: $fileName", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text("Buscar jogo") },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                )
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(list, key = { it.game.id }) { gs ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { if (gs.hasSave) confirm = gs else onPick(gs) }
                                .padding(vertical = 10.dp),
                        ) {
                            Text(gs.game.displayName(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                gs.game.fileName + if (gs.hasSave) "  · já tem save" else "",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )

    confirm?.let { gs ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Substituir o save?") },
            text = {
                Text(
                    "${gs.game.displayName()} já tem um save. Ele vai para um backup (pasta saves/backup) " +
                        "e o importado entra no lugar.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    onPick(gs)
                }) { Text("Substituir") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancelar") } },
        )
    }
}
