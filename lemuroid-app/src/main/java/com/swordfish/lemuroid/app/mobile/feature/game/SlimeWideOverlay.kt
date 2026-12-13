package com.swordfish.lemuroid.app.mobile.feature.game

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.swordfish.lemuroid.app.shared.game.companion.Gen3Wide
import com.swordfish.lemuroid.app.shared.game.companion.Gen3WideRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Faixas laterais do modo "Tela cheia": o mapa de verdade à esquerda e à direita da imagem do GBA.
 * O centro fica transparente (é o próprio jogo, desenhado por baixo).
 */
@Composable
fun SlimeWideOverlay(
    gameRect: Rect,
    screenW: Float,
) {
    val context = LocalContext.current
    val scale = gameRect.height / 160f
    if (scale <= 0f) return
    val extra = ceil((gameRect.left.coerceAtLeast(0f)) / scale).toInt().coerceIn(0, 160)
    if (extra < 4) return

    // Dois quadros alternados: um sendo desenhado na tela, o outro sendo preenchido.
    val bitmaps =
        remember(extra) {
            Array(2) { Bitmap.createBitmap(240 + 2 * extra, 160, Bitmap.Config.ARGB_8888) }
        }
    val images = remember(bitmaps) { bitmaps.map { it.asImageBitmap() } }
    var shown by remember(extra) { mutableIntStateOf(-1) }
    var tick by remember { mutableIntStateOf(0) }
    var warned by remember { mutableStateOf(false) }

    LaunchedEffect(extra) {
        val layout = withContext(Dispatchers.IO) { Gen3Wide.supported() }
        if (layout == null) {
            if (!warned) {
                warned = true
                Toast.makeText(
                    context,
                    "Mapa expandido: só no FireRed, LeafGreen e Emerald (com o motor Slime). Aqui fica só a imagem normal.",
                    Toast.LENGTH_LONG,
                ).show()
            }
            return@LaunchedEffect
        }
        val renderer = Gen3WideRenderer(layout, extra)
        var next = 0
        withContext(Dispatchers.Default) {
            while (isActive) {
                val start = System.nanoTime()
                renderer.render()
                bitmaps[next].setPixels(renderer.pixels, 0, renderer.width, 0, 0, renderer.width, renderer.height)
                val done = next
                withContext(Dispatchers.Main) {
                    shown = done
                    tick++
                }
                next = 1 - next
                val spent = (System.nanoTime() - start) / 1_000_000
                delay((16 - spent).coerceAtLeast(4))
            }
        }
    }

    val idx = shown
    if (idx < 0) return
    val image: ImageBitmap = images[idx]
    Canvas(modifier = Modifier.fillMaxSize()) {
        @Suppress("UNUSED_EXPRESSION")
        tick
        val w = image.width * scale
        val left = gameRect.left - extra * scale
        drawImage(
            image = image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(image.width, image.height),
            dstOffset = IntOffset(left.roundToInt(), gameRect.top.roundToInt()),
            dstSize = IntSize(w.roundToInt(), gameRect.height.roundToInt()),
            filterQuality = FilterQuality.None,
        )
    }
}
