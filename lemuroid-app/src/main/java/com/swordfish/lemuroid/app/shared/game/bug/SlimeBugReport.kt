package com.swordfish.lemuroid.app.shared.game.bug

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Slime droid: "Reportar bug". Junta o print do jogo, o print da tela do app (com avisos e janelas)
 * e o log, e salva em Download/Slime droid/Bugs no celular. Depois dá para mandar pelo WhatsApp
 * ou abrir uma issue no GitHub.
 */
object SlimeBugReport {
    /** Repositório dos bugs no GitHub ("dono/nome"). Vazio = botão do GitHub escondido. */
    const val GITHUB_REPO = "contabloxlvlmax-cpu/Slime-pok-mon-"

    data class Report(
        val name: String,
        val shareUris: List<Uri>,
        val savedCount: Int,
        val folderLabel: String,
        val summary: String,
    )

    /** Print da janela do app (botões, avisos, janelas). O jogo em si vem do print do emulador. */
    suspend fun captureWindow(activity: Activity): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val window = activity.window ?: return null
        val view = window.decorView
        if (view.width <= 0 || view.height <= 0) return null
        val bmp =
            runCatching { Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888) }.getOrNull()
                ?: return null
        return suspendCancellableCoroutine { cont ->
            runCatching {
                PixelCopy.request(
                    window,
                    bmp,
                    { res -> if (cont.isActive) cont.resume(if (res == PixelCopy.SUCCESS) bmp else null) },
                    Handler(Looper.getMainLooper()),
                )
            }.onFailure { if (cont.isActive) cont.resume(null) }
        }
    }

    suspend fun create(
        context: Context,
        gameShot: Bitmap?,
        windowShot: Bitmap?,
        userText: String,
        info: Map<String, String>,
    ): Report =
        withContext(Dispatchers.IO) {
            val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
            val name = "bug_$stamp"
            val local = File(context.cacheDir, "bugs/$name").apply { mkdirs() }
            val files = ArrayList<File>()
            gameShot?.let { b -> files += writePng(File(local, "${name}_jogo.png"), b) }
            windowShot?.let { b -> files += writePng(File(local, "${name}_tela.png"), b) }
            files += File(local, "${name}_log.txt").apply { writeText(buildLog(context, userText, info)) }

            val saved = files.count { copyToDownloads(context, it) }
            val authority = context.packageName + ".slimebugs"
            val share = files.mapNotNull { runCatching { FileProvider.getUriForFile(context, authority, it) }.getOrNull() }
            Report(
                name = name,
                shareUris = share,
                savedCount = saved,
                folderLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) "Download/Slime droid/Bugs" else "Android/data/${context.packageName}/files/Bugs",
                summary = (listOf("O que aconteceu" to userText.ifBlank { "(sem descrição)" }) + info.toList())
                    .joinToString("\n") { "${it.first}: ${it.second}" },
            )
        }

    private fun writePng(
        f: File,
        b: Bitmap,
    ): File {
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f
    }

    private fun buildLog(
        context: Context,
        userText: String,
        info: Map<String, String>,
    ): String =
        buildString {
            appendLine("=== Slime droid - relatório de bug ===")
            appendLine("Data: " + SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US).format(Date()))
            val pkg = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
            @Suppress("DEPRECATION")
            val code = if (Build.VERSION.SDK_INT >= 28) pkg?.longVersionCode else pkg?.versionCode?.toLong()
            appendLine("App: ${pkg?.versionName} ($code)")
            appendLine("Celular: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("O que aconteceu: ${userText.ifBlank { "(sem descrição)" }}")
            info.forEach { (k, v) -> appendLine("$k: $v") }
            appendLine()
            appendLine("=== Log (últimas linhas) ===")
            append(readLogcat())
        }

    private fun readLogcat(): String =
        runCatching {
            val p = ProcessBuilder("logcat", "-d", "-v", "time", "-t", "2000").redirectErrorStream(true).start()
            val text = p.inputStream.bufferedReader().use { it.readText() }
            p.waitFor()
            text
        }.getOrElse { "(não consegui ler o log: ${it.message})" }

    private fun copyToDownloads(
        context: Context,
        file: File,
    ): Boolean =
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val mime = if (file.name.endsWith(".png")) "image/png" else "text/plain"
                val values =
                    ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                        put(MediaStore.MediaColumns.MIME_TYPE, mime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Slime droid/Bugs")
                    }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
                context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                true
            } else {
                // Android 9 ou menor: pasta do app, sem precisar de permissão.
                val dir = File(context.getExternalFilesDir(null), "Bugs").apply { mkdirs() }
                file.copyTo(File(dir, file.name), overwrite = true)
                true
            }
        }.getOrDefault(false)

    fun share(
        context: Context,
        report: Report,
    ) {
        val intent =
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(report.shareUris))
                putExtra(Intent.EXTRA_TEXT, "Bug no Slime droid (${report.name})\n${report.summary}")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        context.startActivity(
            Intent.createChooser(intent, "Enviar bug").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }

    /** Abre "Nova issue" no GitHub já com título e resumo. Os prints a pessoa anexa lá. */
    fun openGithubIssue(
        context: Context,
        report: Report,
        userText: String,
    ) {
        if (GITHUB_REPO.isBlank()) return
        val body =
            "**O que aconteceu:**\n${userText.ifBlank { "(sem descrição)" }}\n\n**Dados:**\n```\n${report.summary}\n```\n\n" +
                "Arraste aqui os arquivos `${report.name}_*` da pasta `${report.folderLabel}` (prints e log)."
        val url =
            "https://github.com/$GITHUB_REPO/issues/new?labels=bug&title=" +
                Uri.encode("Bug: " + userText.take(60).ifBlank { report.name }) + "&body=" + Uri.encode(body.take(6000))
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
