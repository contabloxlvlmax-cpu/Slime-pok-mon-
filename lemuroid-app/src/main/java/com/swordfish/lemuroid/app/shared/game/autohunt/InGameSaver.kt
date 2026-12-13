package com.swordfish.lemuroid.app.shared.game.autohunt

import android.view.KeyEvent
import com.swordfish.libretrodroid.GLRetroView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Slime droid: salva DENTRO DO JOGO (menu Start → SAVE do próprio FireRed) depois que o
 * Auto Hunt achou o shiny.
 *
 * Como a posição do cursor no menu Start varia, ele tenta o SAVE em cada posição do menu.
 * Antes de cada tentativa volta para o momento do shiny (estado de segurança), então abrir
 * o item errado não estraga nada. Só considera "salvo" quando o PID do shiny aparece no
 * save do cartucho (SRAM) — ou seja, confere de verdade.
 */
class InGameSaver(
    private val view: GLRetroView,
    private val shinyKey: Long,
    private val isPaused: () -> Boolean,
    private val onProgress: (String) -> Unit,
) {
    suspend fun run(): Boolean {
        val safeState = withContext(Dispatchers.IO) { runCatching { view.serializeState() }.getOrNull() } ?: return false
        val needle = needleFor(shinyKey)

        for (downPresses in 0 until MENU_POSITIONS) {
            if (downPresses > 0) {
                withContext(Dispatchers.IO) { runCatching { view.unserializeState(safeState) } }
                delay(300)
            }
            onProgress("Salvando no jogo… (tentativa ${downPresses + 1}/$MENU_POSITIONS)")

            // 1) Fecha os diálogos. B = "NÃO" no apelido e também passa os textos.
            repeatFor(CLEAR_DIALOG_MS) { press(KeyEvent.KEYCODE_BUTTON_B) }

            // 2) Menu Start → desce até o item → A
            press(KeyEvent.KEYCODE_BUTTON_START)
            waitActive(700)
            repeat(downPresses) {
                pressDown()
                waitActive(250)
            }
            // 3) A = abrir SAVE, A = "SIM, salvar", A = "SIM, sobrescrever"
            repeat(3) {
                press(KeyEvent.KEYCODE_BUTTON_A)
                waitActive(1300)
            }

            // 4) Confere no save do cartucho
            var elapsed = 0L
            while (elapsed < VERIFY_MS) {
                if (sramContains(needle)) {
                    // Fecha a mensagem "salvou o jogo"
                    repeatFor(1500) { press(KeyEvent.KEYCODE_BUTTON_B) }
                    Timber.i("InGameSaver: saved after ${downPresses + 1} tries")
                    return true
                }
                waitActive(400)
                elapsed += 400
            }
        }
        // Não achou o SAVE: volta para o momento do shiny para o jogador salvar na mão.
        withContext(Dispatchers.IO) { runCatching { view.unserializeState(safeState) } }
        return false
    }

    private suspend fun sramContains(needle: ByteArray): Boolean {
        val sram = withContext(Dispatchers.IO) { runCatching { view.serializeSRAM() }.getOrNull() } ?: return false
        return indexOf(sram, needle) >= 0
    }

    private suspend fun press(keyCode: Int) {
        waitWhilePaused()
        view.sendKeyEvent(KeyEvent.ACTION_DOWN, keyCode)
        delay(70)
        view.sendKeyEvent(KeyEvent.ACTION_UP, keyCode)
        delay(110)
    }

    private suspend fun pressDown() {
        waitWhilePaused()
        view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, 0f, 1f)
        delay(80)
        view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, 0f, 0f)
        delay(100)
    }

    private suspend fun repeatFor(
        ms: Long,
        action: suspend () -> Unit,
    ) {
        var elapsed = 0L
        while (elapsed < ms) {
            waitWhilePaused()
            action()
            elapsed += 180
        }
    }

    private suspend fun waitActive(ms: Long) {
        var left = ms
        while (left > 0) {
            delay(50)
            if (!isPaused()) left -= 50
        }
    }

    private suspend fun waitWhilePaused() {
        while (isPaused()) delay(100)
    }

    companion object {
        /** POKéDEX, POKéMON, BOLSA, JOGADOR, SAVE, OPÇÕES, SAIR. */
        private const val MENU_POSITIONS = 7
        private const val CLEAR_DIALOG_MS = 9000L
        private const val VERIFY_MS = 6000L

        /** PID e OTID em little-endian, como ficam gravados no save. */
        fun needleFor(key: Long): ByteArray {
            val pid = key ushr 32
            val otId = key and 0xFFFFFFFFL
            return ByteArray(8) { i ->
                val v = if (i < 4) pid else otId
                ((v ushr (8 * (i % 4))) and 0xFF).toByte()
            }
        }

        fun indexOf(
            haystack: ByteArray,
            needle: ByteArray,
        ): Int {
            if (needle.isEmpty() || haystack.size < needle.size) return -1
            outer@ for (i in 0..haystack.size - needle.size) {
                for (j in needle.indices) {
                    if (haystack[i + j] != needle[j]) continue@outer
                }
                return i
            }
            return -1
        }
    }
}
