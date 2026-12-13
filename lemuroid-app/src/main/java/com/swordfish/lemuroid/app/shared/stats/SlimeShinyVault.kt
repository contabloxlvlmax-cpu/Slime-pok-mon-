package com.swordfish.lemuroid.app.shared.stats

import android.content.Context
import java.io.File

/**
 * Slime droid: cofre do shiny.
 * No instante em que o Auto Hunt acha um shiny, a tela que achou grava o estado aqui
 * ANTES de qualquer outra coisa (trazer a tela, fechar cópias, salvar no jogo).
 * Se o app cair no meio do caminho, na próxima vez que o jogo abrir o estado é recuperado.
 * Também guarda uma cópia de cada shiny achado (os 20 últimos).
 */
object SlimeShinyVault {
    private const val KEEP_ARCHIVED = 20

    private fun dir(context: Context) = File(context.applicationContext.filesDir, "slime_shiny").apply { mkdirs() }

    private fun safe(game: String) = game.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)

    /** Arquivo onde a tela [screen] grava o shiny dela (para o jogo [game]). */
    fun pendingFile(
        context: Context,
        game: String,
        screen: Int,
    ) = File(dir(context), "pending_${safe(game)}_$screen.state")

    /** Grava de forma segura (arquivo temporário + troca de nome). */
    fun write(
        file: File,
        bytes: ByteArray,
    ): Boolean =
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(file)) {
                file.writeBytes(bytes)
                tmp.delete()
            }
            true
        }.getOrDefault(false)

    /** Shinies que ficaram pendentes (o app caiu antes de virar estado 4). */
    fun pendingFor(
        context: Context,
        game: String,
    ): List<File> =
        dir(context).listFiles { f -> f.name.startsWith("pending_${safe(game)}_") && f.name.endsWith(".state") }
            ?.sortedBy { it.lastModified() }
            ?: emptyList()

    /** Já virou estado 4: tira da fila de pendentes e guarda no arquivo de shinies. */
    fun archive(
        context: Context,
        game: String,
        file: File,
    ) {
        runCatching {
            val target = File(dir(context), "shiny_${safe(game)}_${System.currentTimeMillis()}.state")
            if (!file.renameTo(target)) {
                file.copyTo(target, overwrite = true)
                file.delete()
            }
            dir(context).listFiles { f -> f.name.startsWith("shiny_") }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(KEEP_ARCHIVED)
                ?.forEach { it.delete() }
        }
    }
}
