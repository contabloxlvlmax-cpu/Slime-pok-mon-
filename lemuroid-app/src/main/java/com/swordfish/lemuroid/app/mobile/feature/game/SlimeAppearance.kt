package com.swordfish.lemuroid.app.mobile.feature.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.swordfish.lemuroid.app.shared.game.BaseGameScreenViewModel
import com.swordfish.libretrodroid.ShaderConfig
import com.swordfish.libretrodroid.Variable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

enum class SlimeBackground(val label: String) { NONE("Preto (padrão)"), COLOR("Cor"), IMAGE("Imagem da galeria") }

enum class SlimeFrame(val label: String) { NONE("Sem moldura"), THIN("Fina"), CONSOLE("Console (grossa e arredondada)") }

enum class SlimeFilter(val label: String, val hint: String) {
    AUTO("Padrão do app", "O que estiver nas configurações do app"),
    NONE("Sem filtro", "Imagem limpa, suavizada"),
    SHARP("Pixels nítidos", "Pixels quadrados e bem definidos"),
    LCD("Tela de LCD", "Grade fininha como a tela do GBA"),
    CRT("TV antiga (CRT)", "Linhas de TV de tubo"),
}

/** Aparência do jogo, igual para todos os jogos e orientações. */
data class SlimeAppearanceState(
    val buttonColor: Int = DEFAULT_BUTTON_COLOR,
    val buttonSize: Float = 1f,
    val background: SlimeBackground = SlimeBackground.NONE,
    val backgroundColor: Int = 0xFF1B1530.toInt(),
    val backgroundDim: Float = 0.35f,
    val frame: SlimeFrame = SlimeFrame.NONE,
    val frameColor: Int = 0xFF5B3FA0.toInt(),
    val filter: SlimeFilter = SlimeFilter.AUTO,
    val gbaColors: Boolean = false,
    val ghosting: Boolean = false,
) {
    companion object {
        const val DEFAULT_BUTTON_COLOR = 0xFF8E8E8E.toInt()
    }
}

object SlimeAppearance {
    private const val PREFS = "slime_appearance"

    val COLORS =
        listOf(
            0xFF8E8E8E, 0xFFFFFFFF, 0xFF2A2A2A, 0xFF9B6BFF, 0xFF4CE07A, 0xFF3FB6FF,
            0xFFFF5C9A, 0xFFFF4C4C, 0xFFFFB13B, 0xFFFFE14C, 0xFF7FFFE6, 0xFFB98A5E,
        ).map { it.toInt() }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun backgroundFile(context: Context) = File(context.filesDir, "slime_background.jpg")

    fun read(context: Context): SlimeAppearanceState {
        val p = prefs(context)
        val d = SlimeAppearanceState()
        return SlimeAppearanceState(
            buttonColor = p.getInt("buttonColor", d.buttonColor),
            buttonSize = p.getFloat("buttonSize", d.buttonSize),
            background = runCatching { SlimeBackground.valueOf(p.getString("background", null)!!) }.getOrDefault(d.background),
            backgroundColor = p.getInt("backgroundColor", d.backgroundColor),
            backgroundDim = p.getFloat("backgroundDim", d.backgroundDim),
            frame = runCatching { SlimeFrame.valueOf(p.getString("frame", null)!!) }.getOrDefault(d.frame),
            frameColor = p.getInt("frameColor", d.frameColor),
            filter = runCatching { SlimeFilter.valueOf(p.getString("filter", null)!!) }.getOrDefault(d.filter),
            gbaColors = p.getBoolean("gbaColors", d.gbaColors),
            ghosting = p.getBoolean("ghosting", d.ghosting),
        )
    }

    fun save(
        context: Context,
        s: SlimeAppearanceState,
    ) {
        prefs(context).edit()
            .putInt("buttonColor", s.buttonColor)
            .putFloat("buttonSize", s.buttonSize)
            .putString("background", s.background.name)
            .putInt("backgroundColor", s.backgroundColor)
            .putFloat("backgroundDim", s.backgroundDim)
            .putString("frame", s.frame.name)
            .putInt("frameColor", s.frameColor)
            .putString("filter", s.filter.name)
            .putBoolean("gbaColors", s.gbaColors)
            .putBoolean("ghosting", s.ghosting)
            .apply()
    }

    /** Copia a imagem escolhida, já reduzida, para dentro do app. */
    suspend fun importBackground(
        context: Context,
        uri: Uri,
    ): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (max(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
                val bmp =
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                    } ?: return@runCatching false
                backgroundFile(context).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                true
            }.getOrDefault(false)
        }

    fun loadBackground(context: Context): ImageBitmap? =
        runCatching { BitmapFactory.decodeFile(backgroundFile(context).absolutePath)?.asImageBitmap() }.getOrNull()
}

/** Aplica filtro e opções de cor do núcleo na tela do jogo. */
@Composable
fun SlimeAppearanceEffects(
    viewModel: BaseGameScreenViewModel,
    appearance: SlimeAppearanceState,
) {
    LaunchedEffect(appearance.filter, appearance.gbaColors, appearance.ghosting) {
        val view = viewModel.retroGameView.retroGameViewFlow()
        val shader =
            when (appearance.filter) {
                SlimeFilter.AUTO -> null
                SlimeFilter.NONE -> ShaderConfig.Default
                SlimeFilter.SHARP -> ShaderConfig.Sharp
                SlimeFilter.LCD -> ShaderConfig.LCD
                SlimeFilter.CRT -> ShaderConfig.CRT
            }
        val vars =
            arrayOf(
                Variable("mgba_color_correction", if (appearance.gbaColors) "Auto" else "OFF"),
                Variable("mgba_interframe_blending", if (appearance.ghosting) "lcd_ghosting_fast" else "OFF"),
            )
        // O app aplica as próprias opções logo depois de abrir o jogo; repete para a nossa ficar valendo.
        repeat(3) { i ->
            shader?.let { runCatching { view.shader = it } }
            if (viewModel.isGba() || appearance.gbaColors || appearance.ghosting || i == 0) runCatching { view.updateVariables(*vars) }
            delay(if (i == 0) 1500L else 3000L)
        }
    }
}

/** Fundo atrás dos botões e moldura em volta do jogo. Fica por cima do preto da tela do emulador. */
@Composable
fun SlimeBackdrop(
    appearance: SlimeAppearanceState,
    gameRect: Rect,
    imageVersion: Int,
) {
    val context = LocalContext.current
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(appearance.background, imageVersion) {
        image =
            if (appearance.background == SlimeBackground.IMAGE) withContext(Dispatchers.IO) { SlimeAppearance.loadBackground(context) } else null
    }
    if (appearance.background == SlimeBackground.NONE && appearance.frame == SlimeFrame.NONE) return

    Canvas(modifier = Modifier.fillMaxSize()) {
        val hole = gameRect
        if (appearance.background != SlimeBackground.NONE) {
            clipRect(hole.left, hole.top, hole.right, hole.bottom, clipOp = ClipOp.Difference) {
                val img = image
                if (appearance.background == SlimeBackground.IMAGE && img != null) {
                    // "Cobrir": preenche a tela sem distorcer, cortando o que sobra.
                    val k = max(size.width / img.width, size.height / img.height)
                    val w = img.width * k
                    val h = img.height * k
                    drawImage(
                        img,
                        dstOffset = IntOffset(((size.width - w) / 2f).roundToInt(), ((size.height - h) / 2f).roundToInt()),
                        dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                    )
                    drawRect(Color.Black.copy(alpha = appearance.backgroundDim))
                } else {
                    drawRect(Color(appearance.backgroundColor))
                }
            }
        }
        if (appearance.frame != SlimeFrame.NONE && hole.width > 0f) {
            val thick = if (appearance.frame == SlimeFrame.THIN) 3.dp.toPx() else 12.dp.toPx()
            val radius = if (appearance.frame == SlimeFrame.THIN) 4.dp.toPx() else 18.dp.toPx()
            val r = Rect(hole.left - thick / 2f, hole.top - thick / 2f, hole.right + thick / 2f, hole.bottom + thick / 2f)
            drawRoundRect(
                Color(appearance.frameColor),
                topLeft = Offset(r.left, r.top),
                size = Size(r.width, r.height),
                cornerRadius = CornerRadius(radius, radius),
                style = Stroke(thick),
            )
        }
    }
}

@Composable
fun SlimeAppearanceDialog(
    current: SlimeAppearanceState,
    onChange: (SlimeAppearanceState) -> Unit,
    onImagePicked: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                scope.launch {
                    if (SlimeAppearance.importBackground(context, uri)) {
                        onChange(current.copy(background = SlimeBackground.IMAGE))
                        onImagePicked()
                    } else {
                        Toast.makeText(context, "Não consegui abrir essa imagem", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Aparência") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Section("Cor dos botões")
                ColorRow(SlimeAppearance.COLORS, current.buttonColor) { onChange(current.copy(buttonColor = it)) }

                Section("Tamanho de todos os botões: ${(current.buttonSize * 100).roundToInt()}%")
                Slider(value = current.buttonSize, onValueChange = { onChange(current.copy(buttonSize = it)) }, valueRange = 0.7f..1.4f)
                Text(
                    "Transparência e tamanho de cada botão: menu → Editar controles.",
                    style = MaterialTheme.typography.bodySmall,
                )

                Section("Fundo")
                SlimeBackground.values().forEach { b ->
                    Choice(b.label, null, current.background == b) {
                        if (b == SlimeBackground.IMAGE && !SlimeAppearance.backgroundFile(context).exists()) {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        } else {
                            onChange(current.copy(background = b))
                        }
                    }
                }
                when (current.background) {
                    SlimeBackground.COLOR -> {
                        ColorRow(BACKGROUND_COLORS, current.backgroundColor) { onChange(current.copy(backgroundColor = it)) }
                    }
                    SlimeBackground.IMAGE -> {
                        TextButton(onClick = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }) { Text("Trocar imagem") }
                        Text("Escurecer a imagem: ${(current.backgroundDim * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
                        Slider(value = current.backgroundDim, onValueChange = { onChange(current.copy(backgroundDim = it)) }, valueRange = 0f..0.8f)
                    }
                    SlimeBackground.NONE -> Unit
                }

                Section("Moldura em volta do jogo")
                SlimeFrame.values().forEach { f ->
                    Choice(f.label, null, current.frame == f) { onChange(current.copy(frame = f)) }
                }
                if (current.frame != SlimeFrame.NONE) {
                    ColorRow(SlimeAppearance.COLORS, current.frameColor) { onChange(current.copy(frameColor = it)) }
                }

                Section("Filtro de tela")
                SlimeFilter.values().forEach { f ->
                    Choice(f.label, f.hint, current.filter == f) { onChange(current.copy(filter = f)) }
                }
                Choice("Cores do GBA de verdade", "Cores menos saturadas, como na tela original", current.gbaColors, checkbox = true) {
                    onChange(current.copy(gbaColors = !current.gbaColors))
                }
                Choice("Rastro de LCD", "Imita o leve borrão da tela antiga", current.ghosting, checkbox = true) {
                    onChange(current.copy(ghosting = !current.ghosting))
                }

                TextButton(onClick = { onChange(SlimeAppearanceState()) }, modifier = Modifier.padding(top = 8.dp)) {
                    Text("Voltar tudo ao padrão")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Pronto") } },
    )
}

private val BACKGROUND_COLORS =
    listOf(
        0xFF1B1530, 0xFF0E2A1A, 0xFF0D1B33, 0xFF2B0E1E, 0xFF33230C, 0xFF202020,
        0xFF5B3FA0, 0xFF2E8B57, 0xFF1F6FB2, 0xFFB03A6B, 0xFFC0782A, 0xFF8BAC0F,
    ).map { it.toInt() }

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
}

@Composable
private fun ColorRow(
    colors: List<Int>,
    selected: Int,
    onPick: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        colors.forEach { c ->
            val isSel = c == selected
            Box(
                modifier =
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(c))
                        .border(if (isSel) 3.dp else 1.dp, if (isSel) MaterialTheme.colorScheme.primary else Color(0x55FFFFFF), CircleShape)
                        .clickable { onPick(c) },
                contentAlignment = Alignment.Center,
            ) {
                if (isSel) Text("✓", color = if (Color(c).luminanceSimple() > 0.6f) Color.Black else Color.White)
            }
        }
    }
}

private fun Color.luminanceSimple(): Float = 0.299f * red + 0.587f * green + 0.114f * blue

@Composable
private fun Choice(
    title: String,
    hint: String?,
    selected: Boolean,
    checkbox: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (checkbox) {
            androidx.compose.material3.Checkbox(checked = selected, onCheckedChange = { onClick() })
        } else {
            RadioButton(selected = selected, onClick = onClick)
        }
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Cor do texto dos botões combinando com a cor escolhida. */
internal fun SlimeAppearanceState.buttonColorInt(): Int = buttonColor

@Suppress("unused")
private fun Color.argb(): Int = toArgb()
