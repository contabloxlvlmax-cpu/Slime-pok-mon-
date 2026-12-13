package com.swordfish.lemuroid.app.shared.game.autohunt

import android.view.KeyEvent
import com.swordfish.lemuroid.app.shared.game.shiny.ShinyDetector
import com.swordfish.libretrodroid.GLRetroView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.coroutines.coroutineContext
import kotlin.random.Random

/**
 * Slime droid: Auto Hunt para UMA tela, do jeito "de verdade" (soft reset):
 *
 *  1. REINICIA o jogo (abertura, tela de título, tudo de novo);
 *  2. espera um tempo aleatório e vai apertando A com ritmo irregular
 *     (pula a abertura -> título -> CONTINUAR -> carrega o save -> fala com a Pokébola -> SIM);
 *     o momento exato dos apertos muda o sorteio do jogo, como no reset feito na mão;
 *  3. quando um Pokémon novo entra no seu time (ou aparece numa batalha), checa se é shiny;
 *  4. shiny: para e avisa. Normal: volta ao passo 1.
 *
 * Antes de começar o jogador precisa SALVAR DENTRO DO JOGO na frente do Pokémon.
 */
enum class HuntMode {
    /** Reset (inicial, lendário, presente): reinicia o jogo e aperta A. */
    STARTER,

    /** Anda em quadrado no mato; foge de quem não é shiny. */
    GRASS,

    /** Pesca com a vara registrada no SELECT; foge de quem não é shiny. */
    FISHING,

    /** Lendário / Pokémon parado no mapa: reset + A até a batalha começar. */
    STATIC,

    /** Presente (Lapras, Eevee, fóssil…): reset + A até ele entrar no time. */
    GIFT,
    ;

    /** Modos que reiniciam o jogo a cada tentativa. */
    val isReset: Boolean get() = this == STARTER || this == STATIC || this == GIFT

    /** Modos em que o shiny aparece numa batalha (não dá para salvar no jogo, o jogador captura). */
    val endsInBattle: Boolean get() = this == GRASS || this == FISHING || this == STATIC
}

class AutoHunter(
    private val view: GLRetroView,
    baselineState: ByteArray,
    private val isPaused: () -> Boolean,
    private val onAttempt: (Int) -> Unit,
    private val onShiny: (Long) -> Unit,
    private val onUnsupported: () -> Unit = {},
    private val mode: HuntMode = HuntMode.STARTER,
    private val frameSpeed: () -> Int = { 1 },
    /** Pesca: direção da água (dx, dy), para voltar a ficar de frente para ela. */
    private val waterDirection: Pair<Int, Int>? = null,
    /** Grama: para que lado fica o quadrado 2x2 a partir de onde o jogador começou (±1, ±1). */
    private val grassBox: Pair<Int, Int> = 1 to 1,
    /** Grama (FireRed): quais casas do mapa dão encontro. null = usa só o quadrado 2x2. */
    private val encounterMask: EncounterMask? = null,
    /** Alvo: só para no shiny desta espécie (null = qualquer shiny). */
    private val targetSpecies: Int? = null,
    /** Saiu shiny, mas não é o alvo (nome dele). */
    private val onIgnoredShiny: (String) -> Unit = {},
) {
    private var job: Job? = null
    private val detector = ShinyDetector()
    private val tracker: HuntTracker? =
        detector.mons(baselineState)?.let { mons ->
            HuntTracker(mons.map { it.key }.toSet(), targetSpecies, onIgnoredShiny)
        }

    /** Nome do shiny achado (para o histórico). */
    val foundShinyName: String? get() = tracker?.foundName

    val isRunning: Boolean get() = job?.isActive == true

    fun start(scope: CoroutineScope) {
        if (isRunning) return
        job = scope.launch { run() }
    }

    fun stop() {
        job?.cancel()
        job = null
        runCatching { view.sendKeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A) }
        runCatching { view.sendKeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_START) }
        runCatching { view.sendKeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_B) }
        runCatching { view.sendKeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_SELECT) }
        runCatching { view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, 0f, 0f) }
    }

    private suspend fun run() {
        val tracker = tracker
        if (tracker == null) {
            onUnsupported()
            return
        }
        when (mode) {
            HuntMode.GRASS -> {
                runGrass(tracker)
                return
            }
            HuntMode.FISHING -> {
                runFishing(tracker)
                return
            }
            HuntMode.STARTER, HuntMode.STATIC, HuntMode.GIFT -> Unit
        }
        var attempts = 0

        while (coroutineContext.isActive) {
            waitWhilePaused()
            // Reinício de verdade: o jogo liga de novo e passa pela abertura.
            withContext(Dispatchers.IO) { runCatching { view.reset() } }
            attempts++
            onAttempt(attempts)
            Timber.i("AutoHunt: reset, tentativa %d (modo %s)", attempts, mode)

            // Pula a abertura da Game Freak com Start, como no reset feito na mão.
            skipIntro()

            // Tempo aleatório (na tela de título) antes de começar a apertar A.
            activeDelay(Random.nextLong(RANDOM_WAIT_MIN_MS, RANDOM_WAIT_MAX_MS))

            when (val outcome = pressUntilNewPokemon(tracker)) {
                is HuntTracker.Outcome.Shiny -> {
                    Timber.i("AutoHunt: SHINY after $attempts attempts")
                    onShiny(outcome.key)
                    return
                }
                else -> Unit // normal ou demorou demais: reinicia de novo
            }
        }
    }

    private suspend fun pressUntilNewPokemon(tracker: HuntTracker): HuntTracker.Outcome {
        var activeMs = 0L
        var presses = 0
        while (activeMs < ATTEMPT_TIMEOUT_MS) {
            waitWhilePaused()
            // Ritmo irregular: cada tentativa aperta em frames diferentes.
            val down = Random.nextLong(PRESS_DOWN_MIN_MS, PRESS_DOWN_MAX_MS)
            val up = Random.nextLong(PRESS_UP_MIN_MS, PRESS_UP_MAX_MS)
            view.sendKeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A)
            delay(down)
            view.sendKeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A)
            delay(up)
            activeMs += down + up
            presses++

            if (presses % PRESSES_PER_CHECK == 0) {
                val state = withContext(Dispatchers.IO) { runCatching { view.serializeState() }.getOrNull() } ?: continue
                val mons = detector.mons(state) ?: continue
                val outcome = tracker.evaluate(mons)
                if (outcome != HuntTracker.Outcome.Waiting) {
                    Timber.i(
                        "AutoHunt: outcome=%s após %d toques (%.1fs) mons=%s",
                        outcome.javaClass.simpleName, presses, activeMs / 1000f,
                        mons.joinToString { "#%d %s pid=%08X%s".format(it.species, it.name, it.key ushr 32, if (it.shiny) " SHINY" else "") },
                    )
                    return outcome
                }
            }
        }
        return HuntTracker.Outcome.Waiting
    }

    /**
     * Alguns toques de Start logo depois do reset. Start só pula a abertura/título:
     * para CONTINUAR é preciso A, então isso nunca passa do menu principal.
     */
    private suspend fun skipIntro() {
        activeDelay(INTRO_FIRST_PRESS_MS)
        repeat(INTRO_START_PRESSES) {
            waitWhilePaused()
            view.sendKeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_START)
            delay(Random.nextLong(PRESS_DOWN_MIN_MS, PRESS_DOWN_MAX_MS))
            view.sendKeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_START)
            activeDelay(Random.nextLong(INTRO_GAP_MIN_MS, INTRO_GAP_MAX_MS))
        }
    }

    // ------------------------------------------------------------------------------------------
    // Grama
    // ------------------------------------------------------------------------------------------

    /**
     * Grama. 1ª opção (FireRed): anda só por casas onde dá encontro (lidas do mapa do jogo),
     * perto de onde começou. Se não der para ler o mapa: quadrado 2x2 fixo, lendo a posição.
     * A cada batalha: shiny para, normal foge.
     */
    private suspend fun runGrass(tracker: HuntTracker) {
        // Cada tela começa num momento diferente: os encontros (e o RNG) ficam diferentes.
        activeDelay(Random.nextLong(100, 1800))

        val start = snapshot()
        val anchor = start?.let { detector.playerPosition(it) }
        if (anchor == null) {
            runGrassBlind(tracker)
            return
        }
        val mask = encounterMask
        if (mask != null && GrassMapReader.currentLayoutPtr(start) == mask.layoutPtr) {
            val walker = GrassWalker(mask, anchor)
            if (walker.usable) {
                Timber.i("AutoHunt: walking on ${walker.allowed.size} encounter tiles")
                if (runGrassOnMap(tracker, walker, mask)) return
                // Mudou de mapa: o quadrado de reserva usa a posição NOVA.
                val here = snapshot()?.let { detector.playerPosition(it) } ?: anchor
                runGrassBox(tracker, here)
                return
            }
        }
        runGrassBox(tracker, anchor)
    }

    /** Anda só pelas casas de encontro. Retorna true se terminou (shiny); false = trocou de mapa. */
    private suspend fun runGrassOnMap(
        tracker: HuntTracker,
        walker: GrassWalker,
        mask: EncounterMask,
    ): Boolean {
        var target: Pair<Int, Int>? = null
        var previous: Pair<Int, Int>? = null
        var tries = 0
        while (coroutineContext.isActive) {
            waitWhilePaused()
            val before = snapshot() ?: continue
            if (GrassMapReader.currentLayoutPtr(before) != mask.layoutPtr) return false
            val pos = detector.playerPosition(before) ?: return false

            if (target == null || pos == target) {
                target = walker.nextTarget(pos, previous)
                tries = 0
            }
            val goal = target
            if (goal != null) {
                val (dx, dy) = GrassBox.stepToward(pos, goal)
                holdDpad(dx, dy, STEP_FRAMES + Random.nextInt(0, 6))
            } else {
                activeDelay(framesToMs(20))
            }

            val after = snapshot() ?: continue
            val newPos = detector.playerPosition(after)
            if (goal != null && newPos == pos) {
                // Só virou ou bateu em algo: depois de 3 tentativas, desiste dessa casa.
                tries++
                if (tries >= 3) {
                    walker.markBlocked(goal)
                    target = null
                }
            } else if (newPos != null && newPos != pos) {
                previous = pos
            }

            if (!handleEncounter(tracker, after)) return true
        }
        return true
    }

    /** Quadrado 2x2 fixo ancorado onde o jogador começou. */
    private suspend fun runGrassBox(
        tracker: HuntTracker,
        anchor: Pair<Int, Int>,
    ) {
        val tiles = GrassBox.tiles(anchor, grassBox)
        var targetIndex = 1
        var blocked = 0

        while (coroutineContext.isActive) {
            waitWhilePaused()
            val before = snapshot() ?: continue
            val pos = detector.playerPosition(before)
            if (pos == null) {
                holdDpad(1, 0, STEP_FRAMES)
            } else {
                if (pos == tiles[targetIndex]) {
                    targetIndex = (targetIndex + 1) % tiles.size
                    blocked = 0
                }
                val target = if (pos in tiles) tiles[targetIndex] else GrassBox.nearest(pos, tiles)
                val (dx, dy) = GrassBox.stepToward(pos, target)
                holdDpad(dx, dy, STEP_FRAMES + Random.nextInt(0, 6))
            }

            val after = snapshot() ?: continue
            val newPos = detector.playerPosition(after)
            if (pos != null && newPos == pos) {
                blocked++
                if (blocked >= 3) {
                    targetIndex = (targetIndex + 1) % tiles.size
                    blocked = 0
                }
            }
            if (!handleEncounter(tracker, after)) return
        }
    }

    private var grassEncounters = 0

    /** Checa batalha no estado. false = achou shiny (parar). */
    private suspend fun handleEncounter(
        tracker: HuntTracker,
        state: ByteArray,
    ): Boolean {
        val mons = detector.mons(state) ?: return true
        when (val outcome = tracker.evaluate(mons)) {
            is HuntTracker.Outcome.Shiny -> {
                onShiny(outcome.key)
                return false
            }
            HuntTracker.Outcome.NotShiny -> {
                grassEncounters++
                onAttempt(grassEncounters)
                flee()
            }
            HuntTracker.Outcome.Waiting -> Unit
        }
        return true
    }

    /** Sem leitura de posição: anda em quadrado às cegas (comportamento antigo). */
    private suspend fun runGrassBlind(tracker: HuntTracker) {
        val square = listOf(grassBox.first to 0, 0 to grassBox.second, -grassBox.first to 0, 0 to -grassBox.second)
        var encounters = 0
        var step = 0
        while (coroutineContext.isActive) {
            waitWhilePaused()
            val (dx, dy) = square[step % square.size]
            step++
            holdDpad(dx, dy, STEP_FRAMES + Random.nextInt(0, 6))
            val state = snapshot() ?: continue
            val mons = detector.mons(state) ?: continue
            when (val outcome = tracker.evaluate(mons)) {
                is HuntTracker.Outcome.Shiny -> {
                    onShiny(outcome.key)
                    return
                }
                HuntTracker.Outcome.NotShiny -> {
                    encounters++
                    onAttempt(encounters)
                    flee()
                }
                HuntTracker.Outcome.Waiting -> Unit
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // Pesca (FireRed / LeafGreen)
    // ------------------------------------------------------------------------------------------

    /**
     * SELECT = joga a vara registrada. Depois aperta A num ritmo rápido: no FR/LG o jogo só
     * olha o A depois que o peixe morde (janela de ~30 frames), então apertar antes não estraga.
     * O mesmo A fecha "Nem uma beliscada…" / "Ele fugiu…".
     */
    private suspend fun runFishing(tracker: HuntTracker) {
        activeDelay(Random.nextLong(100, 1500))
        var encounters = 0
        var presses = 0
        pressKey(KeyEvent.KEYCODE_BUTTON_SELECT, 4)
        while (coroutineContext.isActive) {
            waitWhilePaused()
            // Padrão A A A A A SELECT: o SELECT só tem efeito quando o jogador está livre
            // (joga a vara de novo); pescando ou na batalha ele é ignorado.
            val key = if (presses % 6 == 5) KeyEvent.KEYCODE_BUTTON_SELECT else KeyEvent.KEYCODE_BUTTON_A
            view.sendKeyEvent(KeyEvent.ACTION_DOWN, key)
            delay(framesToMs(3))
            view.sendKeyEvent(KeyEvent.ACTION_UP, key)
            delay(framesToMs(7))
            presses++
            if (presses % 4 != 0) continue

            // Checa a batalha a cada ~40 frames: bem antes do texto "Um X selvagem apareceu!".
            val state = snapshot() ?: continue
            val mons = detector.mons(state) ?: continue
            when (val outcome = tracker.evaluate(mons)) {
                is HuntTracker.Outcome.Shiny -> {
                    onShiny(outcome.key)
                    return
                }
                HuntTracker.Outcome.NotShiny -> {
                    encounters++
                    onAttempt(encounters)
                    flee()
                    pressKey(KeyEvent.KEYCODE_BUTTON_SELECT, 4) // joga a vara de novo
                }
                HuntTracker.Outcome.Waiting -> Unit
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // Batalha
    // ------------------------------------------------------------------------------------------

    /**
     * Foge da batalha: B passa os textos (no menu de ações o B não faz nada), cursor vai de
     * LUTAR para FUGIR (direita + baixo) e A. Repete até conseguir andar de novo.
     */
    private suspend fun flee() {
        repeat(MAX_FLEE_TRIES) {
            repeatForMs(framesToMs(150)) { pressKey(KeyEvent.KEYCODE_BUTTON_B, 3) }
            // Direita, direita, baixo, baixo: de qualquer posição do menu 2x2 o cursor termina
            // em FUGIR (no canto, apertar de novo não faz nada). Toques de 8 frames para não perder.
            repeat(2) {
                holdDpad(1, 0, 8)
                activeDelay(framesToMs(8))
            }
            repeat(2) {
                holdDpad(0, 1, 8)
                activeDelay(framesToMs(8))
            }
            pressKey(KeyEvent.KEYCODE_BUTTON_A, 6)
            repeatForMs(framesToMs(160)) { pressKey(KeyEvent.KEYCODE_BUTTON_B, 3) }
            if (canWalk()) return
        }
    }

    /**
     * Fora da batalha o jogador consegue se mexer. Testa um passo para um lado (na pesca,
     * de lado em relação à água), volta para o mesmo lugar e, na pesca, vira para a água de novo.
     */
    private suspend fun canWalk(): Boolean {
        val water = waterDirection
        val probes =
            if (water == null) {
                listOf(1 to 0, -1 to 0)
            } else {
                // perpendicular à água
                listOf(water.second to water.first, -water.second to -water.first)
            }
        val before = snapshot()?.let { detector.playerPosition(it) } ?: return true
        for ((dx, dy) in probes) {
            holdDpad(dx, dy, STEP_FRAMES)
            val after = snapshot()?.let { detector.playerPosition(it) } ?: return true
            if (after != before) {
                holdDpad(-dx, -dy, STEP_FRAMES) // volta para o mesmo lugar
                water?.let { (wx, wy) -> holdDpad(wx, wy, 4) } // toque curto: só vira para a água
                return true
            }
        }
        return false
    }

    // ------------------------------------------------------------------------------------------
    // Entrada
    // ------------------------------------------------------------------------------------------

    private fun framesToMs(frames: Int): Long {
        val speed = frameSpeed().coerceAtLeast(1)
        return (frames * 1000L / (60L * speed)).coerceAtLeast(MIN_INPUT_MS)
    }

    private suspend fun pressKey(
        keyCode: Int,
        frames: Int,
    ) {
        waitWhilePaused()
        view.sendKeyEvent(KeyEvent.ACTION_DOWN, keyCode)
        delay(framesToMs(frames))
        view.sendKeyEvent(KeyEvent.ACTION_UP, keyCode)
        delay(framesToMs(4))
    }

    private suspend fun holdDpad(
        dx: Int,
        dy: Int,
        frames: Int,
    ) {
        waitWhilePaused()
        view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, dx.toFloat(), dy.toFloat())
        delay(framesToMs(frames))
        view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, 0f, 0f)
        delay(framesToMs(2))
    }

    private suspend fun repeatForMs(
        ms: Long,
        action: suspend () -> Unit,
    ) {
        val end = android.os.SystemClock.uptimeMillis() + ms
        while (android.os.SystemClock.uptimeMillis() < end) action()
    }

    private suspend fun snapshot(): ByteArray? =
        withContext(Dispatchers.IO) { runCatching { view.serializeState() }.getOrNull() }

    private suspend fun waitWhilePaused() {
        while (isPaused()) delay(100)
    }

    /** Espera contando só o tempo em que o jogo está rodando. */
    private suspend fun activeDelay(ms: Long) {
        var left = ms
        while (left > 0) {
            val step = minOf(50L, left)
            delay(step)
            if (!isPaused()) left -= step
        }
    }

    companion object {
        private const val INTRO_FIRST_PRESS_MS = 250L
        private const val INTRO_START_PRESSES = 2
        private const val INTRO_GAP_MIN_MS = 180L
        private const val INTRO_GAP_MAX_MS = 320L
        private const val RANDOM_WAIT_MIN_MS = 300L
        private const val RANDOM_WAIT_MAX_MS = 3000L
        private const val PRESS_DOWN_MIN_MS = 45L
        private const val PRESS_DOWN_MAX_MS = 95L
        private const val PRESS_UP_MIN_MS = 80L
        private const val PRESS_UP_MAX_MS = 210L
        private const val PRESSES_PER_CHECK = 3

        // Grama / pesca
        private const val STEP_FRAMES = 22 // segurar ~22 frames = virar + dar 1 passo
        private const val MAX_FLEE_TRIES = 12
        private const val MIN_INPUT_MS = 34L // ~2 quadros da tela: o toque sempre é visto

        // Abertura + título + "Anteriormente na sua jornada..." + diálogo cabem com folga.
        private const val ATTEMPT_TIMEOUT_MS = 75_000L
    }
}

/**
 * Decide o resultado de cada checagem.
 *
 * "Novo" = não estava no time quando o Auto Hunt começou. Se um Pokémon aparece igualzinho
 * em duas tentativas seguidas, ele veio do save (não foi sorteado agora) e passa a ser ignorado —
 * isso protege quando o save do jogo não bate exatamente com o momento em que o AUTO foi apertado.
 */
class HuntTracker(
    initialBaseline: Set<Long>,
    private val targetSpecies: Int? = null,
    private val onIgnoredShiny: (String) -> Unit = {},
) {
    var foundName: String? = null
        private set

    sealed class Outcome {
        object Waiting : Outcome()

        object NotShiny : Outcome()

        data class Shiny(val key: Long) : Outcome()
    }

    private val baseline = initialBaseline.toMutableSet()
    private val seenInPreviousAttempts = mutableSetOf<Long>()

    fun evaluate(mons: List<ShinyDetector.Mon>): Outcome {
        val fresh = mons.filter { it.key !in baseline }
        val fromSave = fresh.filter { it.key in seenInPreviousAttempts }
        baseline += fromSave.map { it.key }

        val newOnes = fresh.filter { it.key !in baseline }
        if (newOnes.isEmpty()) return Outcome.Waiting

        val shinies = newOnes.filter { it.shiny }
        val shiny = shinies.firstOrNull { targetSpecies == null || it.species == targetSpecies }
        if (shiny != null) {
            foundName = shiny.name.ifBlank { null }
            return Outcome.Shiny(shiny.key)
        }
        // Shiny que não é o alvo: conta como normal (foge / reinicia), mas avisa.
        shinies.forEach { onIgnoredShiny(it.name.ifBlank { "Pokémon" }) }

        seenInPreviousAttempts += newOnes.map { it.key }
        return Outcome.NotShiny
    }
}

/** Geometria do quadrado 2x2 da grama (separada para dar para testar). */
object GrassBox {
    /** Âncora, lado, diagonal, outro lado: dá a volta no quadrado. */
    fun tiles(
        anchor: Pair<Int, Int>,
        box: Pair<Int, Int>,
    ): List<Pair<Int, Int>> {
        val (x, y) = anchor
        val (bx, by) = box
        return listOf(x to y, (x + bx) to y, (x + bx) to (y + by), x to (y + by))
    }

    fun nearest(
        pos: Pair<Int, Int>,
        tiles: List<Pair<Int, Int>>,
    ): Pair<Int, Int> = tiles.minBy { kotlin.math.abs(it.first - pos.first) + kotlin.math.abs(it.second - pos.second) }

    /** Um passo em direção ao alvo (primeiro no eixo X). */
    fun stepToward(
        pos: Pair<Int, Int>,
        target: Pair<Int, Int>,
    ): Pair<Int, Int> =
        when {
            target.first != pos.first -> Integer.signum(target.first - pos.first) to 0
            target.second != pos.second -> 0 to Integer.signum(target.second - pos.second)
            else -> 0 to 0
        }
}
