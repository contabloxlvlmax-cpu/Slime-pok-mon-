package com.swordfish.lemuroid.app.mobile.feature.settings.saves

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.swordfish.lemuroid.lib.library.db.RetrogradeDatabase
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.storage.DirectoriesManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Slime droid: importar / exportar saves de jogo (.sav / .srm) e backup completo (.zip).
 * Tudo feito dentro do app, usando o seletor de arquivos do Android.
 */
class SavesTransferViewModel(
    application: Application,
    private val retrogradeDb: RetrogradeDatabase,
) : AndroidViewModel(application) {
    data class GameSave(
        val game: Game,
        val hasSave: Boolean,
        val sizeBytes: Long,
        val modifiedAt: Long,
    )

    private val directories = DirectoriesManager(application)
    private val app get() = getApplication<Application>()

    private val gamesFlow = MutableStateFlow<List<GameSave>>(emptyList())
    val games: StateFlow<List<GameSave>> = gamesFlow

    private val busyFlow = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = busyFlow

    private val messagesFlow = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = messagesFlow

    /** Arquivo escolhido para importar, esperando o jogador escolher o jogo. */
    private val pendingImportFlow = MutableStateFlow<Uri?>(null)
    val pendingImport: StateFlow<Uri?> = pendingImportFlow

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            gamesFlow.value =
                withContext(Dispatchers.IO) {
                    retrogradeDb.gameDao().selectAllSorted().map { game ->
                        val f = saveFileOf(game)
                        GameSave(game, f.exists() && f.length() > 0, f.length(), f.lastModified())
                    }
                }
        }
    }

    /** Mesmo nome que o app usa ao carregar o jogo (compatível com RetroArch). */
    private fun saveFileOf(game: Game) = File(directories.getSavesDirectory(), "${game.fileName.substringBeforeLast(".")}.srm")

    fun exportFileName(game: Game) = "${game.fileName.substringBeforeLast(".")}.sav"

    fun fileNameOf(uri: Uri): String? =
        runCatching {
            app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()

    // ---------------------------------------------------------------------------------------------
    // Importar .sav / .srm
    // ---------------------------------------------------------------------------------------------

    fun onImportFilePicked(uri: Uri?) {
        pendingImportFlow.value = uri
    }

    fun cancelImport() {
        pendingImportFlow.value = null
    }

    /** Jogos ordenados pelo quanto o nome parece com o nome do arquivo escolhido. */
    fun suggestedOrder(fileName: String?): List<GameSave> {
        val all = gamesFlow.value
        if (fileName.isNullOrBlank()) return all
        val target = words(fileName.substringBeforeLast("."))
        return all.sortedByDescending { gs ->
            val w = words(gs.game.fileName.substringBeforeLast(".")) + words(gs.game.title)
            target.count { it in w }
        }
    }

    private fun words(s: String) =
        s.lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .split(" ")
            .filter { it.length >= 2 && it != "pokemon" && it != "version" }
            .toSet()

    fun importInto(game: Game) {
        val uri = pendingImportFlow.value ?: return
        pendingImportFlow.value = null
        viewModelScope.launch {
            busyFlow.value = true
            val result =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes =
                            app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                ?: error("não deu para ler o arquivo")
                        require(bytes.isNotEmpty()) { "o arquivo está vazio" }
                        require(bytes.size <= MAX_SAVE_BYTES) { "arquivo grande demais para ser um save (${bytes.size / 1024} KB)" }
                        val target = saveFileOf(game)
                        // O save antigo não se perde: vai para a pasta de backup.
                        if (target.exists() && target.length() > 0) {
                            val backupDir = File(directories.getSavesDirectory(), "backup").apply { mkdirs() }
                            target.copyTo(File(backupDir, "${target.nameWithoutExtension}_${System.currentTimeMillis()}.srm"), true)
                        }
                        val tmp = File(target.parentFile, target.name + ".tmp")
                        tmp.writeBytes(bytes)
                        if (!tmp.renameTo(target)) {
                            target.writeBytes(bytes)
                            tmp.delete()
                        }
                        bytes.size
                    }
                }
            busyFlow.value = false
            result
                .onSuccess { size ->
                    messagesFlow.tryEmit("✅ Save importado em ${game.title} (${size / 1024} KB). Abra o jogo e escolha CONTINUAR no menu do jogo.")
                }
                .onFailure { messagesFlow.tryEmit("Não deu para importar: ${it.message}") }
            refresh()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Exportar .sav
    // ---------------------------------------------------------------------------------------------

    fun exportTo(
        game: Game,
        uri: Uri?,
    ) {
        if (uri == null) return
        viewModelScope.launch {
            busyFlow.value = true
            val result =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = saveFileOf(game).readBytes()
                        app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                            ?: error("não deu para criar o arquivo")
                    }
                }
            busyFlow.value = false
            result
                .onSuccess { messagesFlow.tryEmit("✅ Save de ${game.title} exportado") }
                .onFailure { messagesFlow.tryEmit("Não deu para exportar: ${it.message}") }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Backup completo (.zip): saves, save states, fotos dos states e o cofre de shinies
    // ---------------------------------------------------------------------------------------------

    private fun backupRoots(): List<Pair<String, File>> =
        listOf(
            "saves" to directories.getSavesDirectory(),
            "states" to directories.getStatesDirectory(),
            "state-previews" to directories.getStatesPreviewDirectory(),
            "slime/slime_shiny" to File(app.filesDir, "slime_shiny"),
        )

    private fun backupSingleFiles(): List<Pair<String, File>> =
        listOf(
            "slime/slime_stats.json" to File(app.filesDir, "slime_stats.json"),
            "slime/slime_hunt_counter.json" to File(app.filesDir, "slime_hunt_counter.json"),
        )

    fun exportBackup(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            busyFlow.value = true
            val result =
                withContext(Dispatchers.IO) {
                    runCatching {
                        var count = 0
                        app.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                            ZipOutputStream(out.buffered()).use { zip ->
                                backupRoots().forEach { (prefix, root) ->
                                    if (!root.exists()) return@forEach
                                    root.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") }.forEach { f ->
                                        zip.putNextEntry(ZipEntry("$prefix/${f.relativeTo(root).invariantSeparatorsPath}"))
                                        f.inputStream().use { it.copyTo(zip) }
                                        zip.closeEntry()
                                        count++
                                    }
                                }
                                backupSingleFiles().forEach { (name, f) ->
                                    if (!f.exists()) return@forEach
                                    zip.putNextEntry(ZipEntry(name))
                                    f.inputStream().use { it.copyTo(zip) }
                                    zip.closeEntry()
                                    count++
                                }
                            }
                        } ?: error("não deu para criar o arquivo")
                        count
                    }
                }
            busyFlow.value = false
            result
                .onSuccess { messagesFlow.tryEmit("✅ Backup criado com $it arquivos") }
                .onFailure { messagesFlow.tryEmit("Não deu para criar o backup: ${it.message}") }
        }
    }

    fun importBackup(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            busyFlow.value = true
            val result =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val roots = backupRoots().toMap()
                        val singles = backupSingleFiles().toMap()
                        var count = 0
                        app.contentResolver.openInputStream(uri)?.use { input ->
                            ZipInputStream(input.buffered()).use { zip ->
                                while (true) {
                                    val entry = zip.nextEntry ?: break
                                    if (entry.isDirectory) continue
                                    val name = entry.name.replace('\\', '/')
                                    val target: File? =
                                        singles[name]
                                            ?: roots.entries.firstOrNull { name.startsWith(it.key + "/") }?.let { (prefix, root) ->
                                                val f = File(root, name.removePrefix("$prefix/"))
                                                // Proteção: nada fora das pastas do app.
                                                f.takeIf { it.canonicalPath.startsWith(root.canonicalPath + File.separator) }
                                            }
                                    if (target == null) continue
                                    target.parentFile?.mkdirs()
                                    target.outputStream().use { zip.copyTo(it) }
                                    count++
                                }
                            }
                        } ?: error("não deu para ler o arquivo")
                        require(count > 0) { "esse .zip não é um backup do Slime droid" }
                        count
                    }
                }
            busyFlow.value = false
            result
                .onSuccess { messagesFlow.tryEmit("✅ Backup restaurado ($it arquivos)") }
                .onFailure { messagesFlow.tryEmit("Não deu para restaurar: ${it.message}") }
            refresh()
        }
    }

    class Factory(
        private val application: Application,
        private val retrogradeDb: RetrogradeDatabase,
    ) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            @Suppress("UNCHECKED_CAST")
            return SavesTransferViewModel(application, retrogradeDb) as T
        }
    }

    companion object {
        // Maior save de GBA/GB é 128 KB (+ relógio). 2 MB dá folga e barra arquivos errados (ROM etc.).
        private const val MAX_SAVE_BYTES = 2 * 1024 * 1024
    }
}
