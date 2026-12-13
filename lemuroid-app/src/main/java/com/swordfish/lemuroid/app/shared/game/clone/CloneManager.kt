package com.swordfish.lemuroid.app.shared.game.clone

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.view.SurfaceControlViewHost
import android.view.SurfaceView
import com.swordfish.lemuroid.app.shared.game.autohunt.AutoHunter
import com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode
import com.swordfish.lemuroid.app.shared.game.shiny.ShinyDetector
import com.swordfish.lemuroid.lib.game.GameLoader
import com.swordfish.lemuroid.lib.storage.RomFiles
import com.swordfish.libretrodroid.GLRetroView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File

/**
 * Slime droid: cria e controla as cópias da tela de jogo.
 *
 * Tudo aqui roda na thread principal do processo :game (exceto a serialização
 * do estado, que vai para Dispatchers.IO).
 */
class CloneManager(
    private val appContext: Context,
    private val scope: CoroutineScope,
) {
    /** Slots ocupados (1..3). A tela principal é sempre o slot 0. */
    private val activeSlots = MutableStateFlow<List<Int>>(emptyList())
    val slots: StateFlow<List<Int>> = activeSlots

    val isSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    private val clones = mutableMapOf<Int, Clone>()
    private var creating = false
    private var frameSpeed = 1
    private var hostPaused = false

    // Telas com shiny na tela agora (0 = principal).
    private val shinyScreensFlow = MutableStateFlow<Set<Int>>(emptySet())
    val shinyScreens: StateFlow<Set<Int>> = shinyScreensFlow

    private var mainView: GLRetroView? = null
    private val mainDetector = ShinyDetector()
    private var mainAlertKey: Long? = null
    private var mainShinyJob: Job? = null
    private var swapInProgress = false

    // Auto Hunt
    data class AutoHuntStatus(
        val active: Boolean = false,
        val attempts: Int = 0,
        val foundOnScreen: Int? = null,
        val unsupported: Boolean = false,
        val startedAtMs: Long = 0L,
        val mode: HuntMode = HuntMode.STARTER,
        val unsupportedReason: String? = null,
        // Tentativas de antes (caçada continuada): o total na tela é carried + attempts.
        val carried: Int = 0,
    ) {
        val total: Int get() = carried + attempts
    }

    /** Jogo atual (nome do arquivo): o contador da caçada é guardado por jogo e por modo. */
    var huntGameKey: String = "?"
    private var lastCounterSaveMs = 0L

    private fun counterKey(mode: HuntMode) =
        com.swordfish.lemuroid.app.shared.stats.SlimeHuntCounter.key(huntGameKey, mode.name)

    fun huntCount(mode: HuntMode): Int =
        com.swordfish.lemuroid.app.shared.stats.SlimeHuntCounter.get(appContext, counterKey(mode))

    /** Se a última caçada deste modo terminou em shiny: com quantos encontros. */
    fun huntFoundAt(mode: HuntMode): Int? =
        com.swordfish.lemuroid.app.shared.stats.SlimeHuntCounter.foundAt(appContext, counterKey(mode))

    /** O jogador digitou o número do contador (ex.: caçada começada em outro emulador). */
    fun setHuntCount(
        mode: HuntMode,
        value: Int,
    ) {
        val key = counterKey(mode)
        com.swordfish.lemuroid.app.shared.stats.SlimeHuntCounter.set(appContext, key, value.coerceAtLeast(0))
        com.swordfish.lemuroid.app.shared.stats.SlimeHuntCounter.clearFound(appContext, key)
    }

    fun resetHuntCount(mode: HuntMode) {
        com.swordfish.lemuroid.app.shared.stats.SlimeHuntCounter.clear(appContext, counterKey(mode))
    }

    /** Grava o total da caçada atual (para continuar dali na próxima vez). */
    private fun saveHuntCounter() {
        val status = autoHuntFlow.value
        if (status.unsupported) return
        lastCounterSaveMs = android.os.SystemClock.elapsedRealtime()
        com.swordfish.lemuroid.app.shared.stats.SlimeHuntCounter.set(appContext, counterKey(status.mode), status.total)
    }

    private val autoHuntFlow = MutableStateFlow(AutoHuntStatus())
    val autoHunt: StateFlow<AutoHuntStatus> = autoHuntFlow
    private var mainHunter: AutoHunter? = null
    private val attemptsByScreen = mutableMapOf<Int, Int>()
    private var swapTimeoutJob: Job? = null
    private val stateDir: File get() = File(appContext.cacheDir, "slime_clones").apply { mkdirs() }

    private fun handleReply(
        slot: Int,
        msg: Message,
    ) {
        val clone = clones[slot] ?: return
        when (msg.what) {
            CloneProtocol.MSG_SURFACE_PACKAGE -> {
                clone.onSurfacePackage(msg.data)
                restartsBySlot.remove(slot) // abriu direitinho: zera o contador de reaberturas
            }
            CloneProtocol.MSG_SHINY -> {
                setShiny(slot, true)
                val key = msg.data?.getLong(CloneProtocol.KEY_SHINY_KEY) ?: 0L
                val shinyPath = msg.data?.getString(CloneProtocol.KEY_SHINY_PATH)
                lastShinyName = msg.data?.getString(CloneProtocol.KEY_SHINY_NAME)
                if (autoHuntFlow.value.active) {
                    finishAutoHunt(foundOn = slot, key = key, statePath = shinyPath)
                } else {
                    com.swordfish.lemuroid.app.shared.stats.SlimeStats.add(appContext, shinies = 1)
                    onManualShiny?.invoke(slot)
                }
            }
            CloneProtocol.MSG_AUTO_ATTEMPTS -> addAttempts(slot, msg.arg1)
            CloneProtocol.MSG_AUTO_UNSUPPORTED -> Timber.w("AutoHunt unsupported on clone $slot")
            CloneProtocol.MSG_IGNORED_SHINY -> {
                val name = msg.data?.getString(CloneProtocol.KEY_SHINY_NAME) ?: "Pokémon"
                reportIgnoredShiny(slot, name)
            }
            CloneProtocol.MSG_STATE_SAVED -> {
                val fetch = pendingFetch
                if (fetch != null && fetch.first == slot) {
                    pendingFetch = null
                    fetch.second.complete(Unit)
                    return
                }
                val promote = pendingPromote
                if (promote != null && promote.first == slot) {
                    pendingPromote = null
                    completePromote(clone, promote.second)
                } else {
                    completeSwap(clone)
                }
            }
            CloneProtocol.MSG_ERROR -> {
                val reason = msg.data?.getString(CloneProtocol.KEY_ERROR) ?: "erro ao abrir"
                Timber.e("Clone $slot failed to start: $reason")
                onCloneLost(slot, "erro ao abrir: $reason")
            }
        }
    }

    // Avisos para a tela ("Cópia 3 fechou: ...")
    private val cloneEventsFlow = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val cloneEvents: SharedFlow<String> = cloneEventsFlow
    private val restartsBySlot = mutableMapOf<Int, Int>()
    private var lastGameData: GameLoader.GameData? = null
    private var currentCheats: List<String> = emptyList()

    /** Cheats ligados: aplica nas cópias abertas e nas que abrirem depois. */
    fun setCheats(codes: List<String>) {
        currentCheats = codes
        broadcast {
            Message.obtain(null, CloneProtocol.MSG_SET_CHEATS).apply {
                data = Bundle().apply { putStringArrayList(CloneProtocol.KEY_CHEATS, ArrayList(codes)) }
            }
        }
    }

    fun canAddMore(): Boolean =
        isSupported && !creating && !autoHuntFlow.value.active && activeSlots.value.size < CloneProtocol.MAX_SCREENS - 1

    /**
     * Gera uma nova tela a partir do estado ATUAL da tela principal.
     * Retorna false quando não dá (limite, Android antigo, jogo sem suporte).
     */
    fun addClone(
        mainView: GLRetroView,
        gameData: GameLoader.GameData,
    ): Boolean {
        if (!canAddMore()) return false
        val slot = (1 until CloneProtocol.MAX_SCREENS).firstOrNull { it !in clones } ?: return false
        lastGameData = gameData
        return createClone(slot, mainView, gameData, reuseSurface = null)
    }

    private fun createClone(
        slot: Int,
        mainView: GLRetroView,
        gameData: GameLoader.GameData,
        reuseSurface: SurfaceView?,
    ): Boolean {
        val baseBundle = buildBaseBundle(gameData) ?: return false

        creating = true
        scope.launch {
            try {
                val dir = stateDir
                val stateFile = File(dir, "clone_$slot.state")
                val sramFile = File(dir, "clone_$slot.srm")
                crashFile(slot).delete()

                withContext(Dispatchers.IO) {
                    stateFile.writeBytes(mainView.serializeState())
                    val sram = mainView.serializeSRAM()
                    if (sram.isNotEmpty()) sramFile.writeBytes(sram) else sramFile.delete()

                    // Usa as opções do core que estão valendo AGORA na tela principal.
                    val current =
                        runCatching { mainView.getVariables() }.getOrNull()
                            ?.filter { it.key != null && it.value != null }
                            ?.associate { it.key!! to it.value!! }
                            ?: emptyMap()
                    // Cópias: pulam o DESENHO de 3 a cada 4 frames e removem os loops de espera.
                    // A lógica do jogo (e o RNG) continua rodando frame a frame.
                    val vars = current + CLONE_SPEED_VARIABLES
                    baseBundle.putStringArray(CloneProtocol.KEY_VARIABLE_KEYS, vars.keys.toTypedArray())
                    baseBundle.putStringArray(CloneProtocol.KEY_VARIABLE_VALUES, vars.values.toTypedArray())
                }

                baseBundle.putString(CloneProtocol.KEY_STATE_PATH, stateFile.absolutePath)
                if (sramFile.exists()) baseBundle.putString(CloneProtocol.KEY_SRAM_PATH, sramFile.absolutePath)
                baseBundle.putInt(CloneProtocol.KEY_FRAME_SPEED, frameSpeed)
                baseBundle.putStringArrayList(CloneProtocol.KEY_CHEATS, ArrayList(currentCheats))

                val clone = Clone(slot, baseBundle)
                clones[slot] = clone
                clone.bind()
                if (reuseSurface != null) clone.onSurfaceLaidOut(reuseSurface)
                if (slot !in activeSlots.value) activeSlots.value = (activeSlots.value + slot).sorted()
            } catch (e: Throwable) {
                Timber.e(e, "Unable to create clone")
                cloneEventsFlow.tryEmit("Cópia ${slot + 1} não abriu: ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                creating = false
            }
        }
        return true
    }

    /** Arquivo onde o processo da cópia grava o erro, se travar. */
    private fun crashFile(slot: Int) = File(stateDir, "crash_${SERVICES[slot - 1].simpleName}.txt")

    /**
     * A cópia caiu sem a gente mandar. Mostra o motivo e tenta reabrir no mesmo lugar
     * (com o estado atual da principal), até 2 vezes seguidas.
     */
    private fun onCloneLost(
        slot: Int,
        fallbackReason: String,
    ) {
        val clone = clones[slot] ?: return
        val crash =
            crashFile(slot).takeIf { it.exists() }?.readText()?.lineSequence()
                ?.firstOrNull { it.isNotBlank() }?.take(160)
        val reason = crash ?: fallbackReason
        val surface = clone.currentSurface()

        clones.remove(slot)
        clone.unbind()
        setShiny(slot, false)

        val restarts = restartsBySlot.getOrDefault(slot, 0)
        val main = mainView
        val data = lastGameData
        if (restarts < MAX_RESTARTS && main != null && data != null && !autoHuntFlow.value.active) {
            restartsBySlot[slot] = restarts + 1
            cloneEventsFlow.tryEmit("Cópia ${slot + 1} caiu ($reason). Reabrindo…")
            scope.launch {
                delay(400)
                if (!createClone(slot, main, data, surface)) {
                    activeSlots.value = activeSlots.value - slot
                }
            }
        } else {
            activeSlots.value = activeSlots.value - slot
            cloneEventsFlow.tryEmit("Cópia ${slot + 1} fechou: $reason")
        }
    }

    /** Chamado pela UI sempre que a SurfaceView de um slot ganha/troca de tamanho. */
    fun onSurfaceLaidOut(
        slot: Int,
        surfaceView: SurfaceView,
    ) {
        clones[slot]?.onSurfaceLaidOut(surfaceView)
    }

    /** Liga a tela principal: começa a procurar shiny nela também. */
    fun attachMain(view: GLRetroView) {
        if (mainView === view) return
        mainView = view
        mainShinyJob?.cancel()
        mainShinyJob =
            scope.launch {
                var supportedChecked = false
                while (isActive && mainView === view) {
                    delay(SHINY_SCAN_MS)
                    if (hostPaused || swapInProgress || mainHunter?.isRunning == true) continue
                    val state =
                        withContext(Dispatchers.IO) { runCatching { view.serializeState() }.getOrNull() }
                            ?: continue
                    if (!supportedChecked) {
                        supportedChecked = true
                        if (!mainDetector.isSupported(state)) return@launch
                    }
                    val hit = mainDetector.scan(state) ?: continue
                    if (hit.key == mainAlertKey) continue
                    mainAlertKey = hit.key
                    setShiny(0, true)
                    com.swordfish.lemuroid.app.shared.stats.SlimeStats.add(appContext, shinies = 1)
                    onManualShiny?.invoke(0)
                }
            }
    }

    /** Toque na tela que está piscando: o jogador já viu o shiny. */
    fun dismissShiny(screen: Int) {
        if (screen == 0) {
            mainAlertKey?.let { mainDetector.acknowledge(it) }
        } else {
            clones[screen]?.send(Message.obtain(null, CloneProtocol.MSG_ACK_SHINY))
        }
        setShiny(screen, false)
    }

    private fun setShiny(
        screen: Int,
        on: Boolean,
    ) {
        shinyScreensFlow.value = if (on) shinyScreensFlow.value + screen else shinyScreensFlow.value - screen
    }

    /**
     * Segurar uma cópia: ela vira a tela principal (e a principal vai para o lugar dela).
     * Passo 1: pede para a cópia salvar o estado dela.
     */
    fun swapWithMain(slot: Int) {
        val clone = clones[slot] ?: return
        if (!clone.started || swapInProgress || mainView == null || autoHuntFlow.value.active) return
        swapInProgress = true
        val path = File(stateDir, "swap_from_$slot.state").absolutePath
        clone.send(
            Message.obtain(null, CloneProtocol.MSG_REQUEST_STATE).apply {
                data = Bundle().apply { putString(CloneProtocol.KEY_STATE_PATH, path) }
                replyTo = clone.replyMessenger
            },
        )
        // Se a cópia não responder, libera para tentar de novo.
        swapTimeoutJob?.cancel()
        swapTimeoutJob =
            scope.launch {
                delay(5000)
                swapInProgress = false
            }
    }

    /** Passo 2: troca os estados entre a principal e a cópia. */
    private fun completeSwap(clone: Clone) {
        swapTimeoutJob?.cancel()
        val view = mainView ?: return
        scope.launch {
            try {
                val fromClone = File(stateDir, "swap_from_${clone.slot}.state")
                val toClone = File(stateDir, "swap_to_${clone.slot}.state")
                withContext(Dispatchers.IO) {
                    if (!fromClone.exists()) return@withContext
                    toClone.writeBytes(view.serializeState())
                    view.unserializeState(fromClone.readBytes())
                    fromClone.delete()
                }
                clone.send(
                    Message.obtain(null, CloneProtocol.MSG_LOAD_STATE).apply {
                        data =
                            Bundle().apply {
                                putString(CloneProtocol.KEY_STATE_PATH, toClone.absolutePath)
                                putBoolean(CloneProtocol.KEY_DESYNC, false)
                            }
                    },
                )
                // Os detectores das duas telas reavaliam o que está na tela agora.
                mainAlertKey = null
                setShiny(0, false)
                setShiny(clone.slot, false)
            } catch (e: Throwable) {
                Timber.e(e, "Swap failed")
            } finally {
                swapInProgress = false
            }
        }
    }

    /**
     * A tela principal acabou de carregar um save state: manda o mesmo estado
     * para todas as cópias, cada uma com um atraso aleatório (RNG diferente).
     */
    fun propagateMainState() {
        if (autoHuntFlow.value.active) stopAutoHunt()
        val view = mainView ?: return
        if (clones.isEmpty()) return
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching { view.serializeState() }.getOrNull() } ?: return@launch
            mainAlertKey = null
            setShiny(0, false)
            clones.values.filter { it.started }.forEach { clone ->
                val file = File(stateDir, "load_${clone.slot}.state")
                withContext(Dispatchers.IO) { file.writeBytes(bytes) }
                setShiny(clone.slot, false)
                clone.send(
                    Message.obtain(null, CloneProtocol.MSG_LOAD_STATE).apply {
                        data =
                            Bundle().apply {
                                putString(CloneProtocol.KEY_STATE_PATH, file.absolutePath)
                                putBoolean(CloneProtocol.KEY_DESYNC, true)
                            }
                    },
                )
            }
        }
    }

    /**
     * Começa o Auto Hunt em TODAS as telas a partir do ponto atual da principal.
     * Retorna false se o jogo não é suportado pelo detector.
     */
    fun startAutoHunt(
        mode: HuntMode = HuntMode.STARTER,
        waterDirection: Pair<Int, Int>? = null,
        grassBox: Pair<Int, Int> = 1 to 1,
        encounterMask: com.swordfish.lemuroid.app.shared.game.autohunt.EncounterMask? = null,
    ): Boolean {
        val view = mainView ?: return false
        if (autoHuntFlow.value.active) return true
        autoHuntFlow.value =
            AutoHuntStatus(
                active = true,
                startedAtMs = android.os.SystemClock.elapsedRealtime(),
                mode = mode,
                carried = huntCount(mode),
            )
        // Começou de novo sem zerar: continua contando, e deixa de ser "até o shiny".
        com.swordfish.lemuroid.app.shared.stats.SlimeHuntCounter.clearFound(appContext, counterKey(mode))
        attemptsByScreen.clear()

        scope.launch {
            val base = withContext(Dispatchers.IO) { runCatching { view.serializeState() }.getOrNull() }
            if (base == null || !ShinyDetector().isSupported(base)) {
                autoHuntFlow.value = AutoHuntStatus(unsupported = true)
                return@launch
            }
            if (mode == HuntMode.FISHING && !ShinyDetector().supportsFishing(base)) {
                autoHuntFlow.value =
                    AutoHuntStatus(unsupported = true, unsupportedReason = "A pesca automática só funciona no FireRed/LeafGreen")
                return@launch
            }
            // Limpa alertas antigos: agora quem avisa é o robô.
            shinyScreensFlow.value = emptySet()
            mainAlertKey = null

            // O save DO JOGO (cartucho) da principal vai para todas as cópias,
            // porque cada reset carrega esse save.
            val sram = withContext(Dispatchers.IO) { runCatching { view.serializeSRAM() }.getOrNull() }

            clones.values.filter { it.started }.forEach { clone ->
                val file = File(stateDir, "auto_${clone.slot}.state")
                val sramFile = File(stateDir, "auto_${clone.slot}.srm")
                withContext(Dispatchers.IO) {
                    file.writeBytes(base)
                    if (sram != null && sram.isNotEmpty()) sramFile.writeBytes(sram)
                }
                clone.send(
                    Message.obtain(null, CloneProtocol.MSG_AUTO_START).apply {
                        data =
                            Bundle().apply {
                                putString(CloneProtocol.KEY_STATE_PATH, file.absolutePath)
                                if (sramFile.exists()) putString(CloneProtocol.KEY_SRAM_PATH, sramFile.absolutePath)
                                putInt(CloneProtocol.KEY_HUNT_MODE, mode.ordinal)
                                putInt(CloneProtocol.KEY_TARGET_SPECIES, huntTarget?.species ?: 0)
                                putString(
                                    CloneProtocol.KEY_SHINY_PATH,
                                    com.swordfish.lemuroid.app.shared.stats.SlimeShinyVault
                                        .pendingFile(appContext, huntGameKey, clone.slot).absolutePath,
                                )
                                waterDirection?.let { (dx, dy) ->
                                    putInt(CloneProtocol.KEY_WATER_DX, dx)
                                    putInt(CloneProtocol.KEY_WATER_DY, dy)
                                }
                                putInt(CloneProtocol.KEY_BOX_DX, grassBox.first)
                                putInt(CloneProtocol.KEY_BOX_DY, grassBox.second)
                                encounterMask?.let { m ->
                                    putLong(CloneProtocol.KEY_MASK_PTR, m.layoutPtr)
                                    putInt(CloneProtocol.KEY_MASK_W, m.width)
                                    putInt(CloneProtocol.KEY_MASK_H, m.height)
                                    putByteArray(CloneProtocol.KEY_MASK, m.mask)
                                }
                            }
                    },
                )
            }

            mainHunter =
                AutoHunter(
                    view = view,
                    baselineState = base,
                    isPaused = { hostPaused },
                    onAttempt = { n -> addAttempts(0, n) },
                    onShiny = { key ->
                        lastShinyName = mainHunter?.foundShinyName
                        mainAlertKey = key
                        setShiny(0, true)
                        finishAutoHunt(foundOn = 0, key = key)
                    },
                    mode = mode,
                    frameSpeed = { frameSpeed },
                    waterDirection = waterDirection,
                    grassBox = grassBox,
                    encounterMask = encounterMask,
                    targetSpecies = huntTarget?.species,
                    onIgnoredShiny = { name -> scope.launch { reportIgnoredShiny(0, name) } },
                ).also { it.start(scope) }
        }
        return true
    }

    /** Parada manual (botão AUTO de novo). */
    fun stopAutoHunt() {
        if (autoHuntFlow.value.active) {
            com.swordfish.lemuroid.app.shared.stats.SlimeStats.add(appContext, attempts = autoHuntFlow.value.attempts.toLong())
            saveHuntCounter()
        }
        stopAllHunters()
        autoHuntFlow.value = autoHuntFlow.value.copy(active = false)
    }

    /** Achou! Para TODAS as telas; a do shiny fica parada exatamente no shiny. */
    /** Chamado quando o Auto Hunt achou o shiny (tela, chave PID/OTID). O ViewModel cuida do resto. */
    var onAutoHuntShiny: ((screen: Int, key: Long, statePath: String?) -> Unit)? = null

    private var pendingPromote: Pair<Int, CompletableDeferred<Boolean>>? = null

    /** Alvo do Auto Hunt: só para no shiny desta espécie. Fica salvo por jogo. */
    data class HuntTarget(val species: Int, val name: String)

    var huntTarget: HuntTarget? = null
        private set

    private var lastShinyName: String? = null

    private fun targetPrefs() = appContext.getSharedPreferences("slime_hunt_target", android.content.Context.MODE_PRIVATE)

    fun loadHuntTarget() {
        val p = targetPrefs()
        val species = p.getInt("${huntGameKey}_species", 0)
        huntTarget = if (species > 0) HuntTarget(species, p.getString("${huntGameKey}_name", "") ?: "") else null
    }

    fun setHuntTarget(target: HuntTarget?) {
        huntTarget = target
        targetPrefs().edit().apply {
            if (target == null) {
                remove("${huntGameKey}_species")
                remove("${huntGameKey}_name")
            } else {
                putInt("${huntGameKey}_species", target.species)
                putString("${huntGameKey}_name", target.name)
            }
        }.apply()
    }

    /** Lê o Pokémon da batalha que está na tela principal agora (para virar o alvo). */
    suspend fun readBattleMon(): HuntTarget? {
        val view = mainView ?: return null
        val state = withContext(Dispatchers.IO) { runCatching { view.serializeState() }.getOrNull() } ?: return null
        val mon = ShinyDetector().enemyLead(state) ?: return null
        return HuntTarget(mon.species, mon.name.ifBlank { "Pokémon #${mon.species}" })
    }

    private var ignoredCount = 0

    private fun reportIgnoredShiny(
        screen: Int,
        name: String,
    ) {
        ignoredCount++
        cloneEventsFlow.tryEmit("✨ Shiny de $name na tela ${screen + 1} ignorado (não é o alvo). Seguindo…")
    }

    /** Shiny achado jogando na mão (sem AUTO) na tela [screen]. */
    var onManualShiny: ((screen: Int) -> Unit)? = null

    private var pendingFetch: Pair<Int, CompletableDeferred<Unit>>? = null

    /** Pega o estado atual de uma cópia (sem trocar telas). null se ela não responder. */
    suspend fun fetchCloneState(slot: Int): ByteArray? {
        val clone = clones[slot] ?: return null
        val done = CompletableDeferred<Unit>()
        pendingFetch = slot to done
        val file = File(stateDir, "fetch_$slot.state")
        file.delete()
        clone.send(
            Message.obtain(null, CloneProtocol.MSG_REQUEST_STATE).apply {
                data = Bundle().apply { putString(CloneProtocol.KEY_STATE_PATH, file.absolutePath) }
                replyTo = clone.replyMessenger
            },
        )
        val ok = withTimeoutOrNull(8000) { done.await() } != null
        pendingFetch = null
        if (!ok) return null
        return withContext(Dispatchers.IO) { runCatching { file.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() } }
    }

    /**
     * A tela [slot] vira a principal (o estado dela vai para a principal) e TODAS as cópias fecham.
     * Retorna true quando a principal já está com o estado da tela escolhida.
     */
    suspend fun promoteToMainAndCloseOthers(slot: Int): Boolean {
        if (slot == 0) {
            removeAll()
            return true
        }
        val clone = clones[slot] ?: return false
        val done = CompletableDeferred<Boolean>()
        pendingPromote = slot to done
        val path = File(stateDir, "promote_$slot.state").absolutePath
        clone.send(
            Message.obtain(null, CloneProtocol.MSG_REQUEST_STATE).apply {
                data = Bundle().apply { putString(CloneProtocol.KEY_STATE_PATH, path) }
                replyTo = clone.replyMessenger
            },
        )
        val ok = withTimeoutOrNull(8000) { done.await() } ?: false
        pendingPromote = null
        return ok
    }

    private fun completePromote(
        clone: Clone,
        done: CompletableDeferred<Boolean>,
    ) {
        val view = mainView
        if (view == null) {
            done.complete(false)
            return
        }
        scope.launch {
            val file = File(stateDir, "promote_${clone.slot}.state")
            val ok =
                withContext(Dispatchers.IO) {
                    if (!file.exists()) return@withContext false
                    val loaded = runCatching { view.unserializeState(file.readBytes()) }.getOrDefault(false)
                    file.delete()
                    loaded
                }
            if (ok) {
                // O shiny agora está na principal: as cópias podem fechar.
                mainAlertKey = null
                removeAll()
                setShiny(0, true)
            }
            done.complete(ok)
        }
    }

    private fun finishAutoHunt(
        foundOn: Int,
        key: Long,
        statePath: String? = null,
    ) {
        com.swordfish.lemuroid.app.shared.stats.SlimeStats.add(
            appContext,
            shinies = 1,
            attempts = autoHuntFlow.value.attempts.toLong(),
        )
        com.swordfish.lemuroid.app.shared.stats.SlimeStats.addShinyRecord(
            appContext,
            game = huntGameKey,
            mode = autoHuntFlow.value.mode.name,
            encounters = autoHuntFlow.value.total,
            name = lastShinyName,
        )
        // Saiu o shiny: o contador NÃO zera; fica marcado "X encontros até o shiny".
        com.swordfish.lemuroid.app.shared.stats.SlimeHuntCounter.markFound(
            appContext,
            counterKey(autoHuntFlow.value.mode),
            autoHuntFlow.value.total,
        )
        finishAutoHuntInternal(foundOn)
        onAutoHuntShiny?.invoke(foundOn, key, statePath)
    }

    private fun finishAutoHuntInternal(foundOn: Int) {
        stopAllHunters()
        autoHuntFlow.value = autoHuntFlow.value.copy(active = false, foundOnScreen = foundOn)
    }

    private fun stopAllHunters() {
        mainHunter?.stop()
        mainHunter = null
        broadcast { Message.obtain(null, CloneProtocol.MSG_AUTO_STOP) }
    }

    private fun addAttempts(
        screen: Int,
        count: Int,
    ) {
        attemptsByScreen[screen] = count
        if (autoHuntFlow.value.active) {
            autoHuntFlow.value = autoHuntFlow.value.copy(attempts = attemptsByScreen.values.sum())
            if (android.os.SystemClock.elapsedRealtime() - lastCounterSaveMs > 3000) saveHuntCounter()
        }
    }

    fun removeAll() {
        if (autoHuntFlow.value.active) stopAutoHunt()
        clones.keys.toList().forEach { removeSlot(it) }
    }

    fun sendKeyEvent(
        action: Int,
        keyCode: Int,
        port: Int,
    ) {
        if (clones.isEmpty()) return
        broadcast {
            Message.obtain(null, CloneProtocol.MSG_KEY, action, keyCode).apply {
                data = Bundle().apply { putInt(CloneProtocol.KEY_PORT, port) }
            }
        }
    }

    fun sendMotionEvent(
        source: Int,
        x: Float,
        y: Float,
        port: Int,
    ) {
        if (clones.isEmpty()) return
        broadcast {
            Message.obtain(null, CloneProtocol.MSG_MOTION).apply {
                data =
                    Bundle().apply {
                        putInt(CloneProtocol.KEY_SOURCE, source)
                        putFloat(CloneProtocol.KEY_X, x)
                        putFloat(CloneProtocol.KEY_Y, y)
                        putInt(CloneProtocol.KEY_PORT, port)
                    }
            }
        }
    }

    fun setFrameSpeed(speed: Int) {
        frameSpeed = speed
        broadcast { Message.obtain(null, CloneProtocol.MSG_FRAME_SPEED, speed, 0) }
    }

    fun reset() {
        broadcast { Message.obtain(null, CloneProtocol.MSG_RESET) }
    }

    fun onHostPause() {
        hostPaused = true
        if (autoHuntFlow.value.active) saveHuntCounter()
        broadcast { Message.obtain(null, CloneProtocol.MSG_PAUSE) }
    }

    fun onHostResume() {
        hostPaused = false
        broadcast { Message.obtain(null, CloneProtocol.MSG_RESUME) }
    }

    private fun removeSlot(slot: Int) {
        restartsBySlot.remove(slot)
        val clone = clones.remove(slot) ?: return
        clone.unbind()
        activeSlots.value = activeSlots.value - slot
        setShiny(slot, false)
    }

    private inline fun broadcast(buildMessage: () -> Message) {
        clones.values.forEach { clone ->
            if (clone.started) clone.send(buildMessage())
        }
    }

    private fun buildBaseBundle(gameData: GameLoader.GameData): Bundle? {
        val bundle = Bundle()
        bundle.putString(CloneProtocol.KEY_CORE_PATH, gameData.coreLibrary)
        bundle.putString(CloneProtocol.KEY_SYSTEM_DIR, gameData.systemDirectory.absolutePath)
        bundle.putString(CloneProtocol.KEY_SAVES_DIR, gameData.savesDirectory.absolutePath)
        bundle.putStringArray(CloneProtocol.KEY_VARIABLE_KEYS, gameData.coreVariables.map { it.key }.toTypedArray())
        bundle.putStringArray(CloneProtocol.KEY_VARIABLE_VALUES, gameData.coreVariables.map { it.value }.toTypedArray())

        when (val files = gameData.gameFiles) {
            is RomFiles.Standard -> {
                bundle.putString(CloneProtocol.KEY_GAME_PATH, files.files.first().absolutePath)
            }
            is RomFiles.Virtual -> {
                // O descritor original já foi consumido pela tela principal: reabre a ROM.
                // Jogos com arquivos extras (multi-disco etc.) ficam de fora deste teste.
                if (files.files.size != 1) return null
                val fd =
                    runCatching {
                        appContext.contentResolver.openFileDescriptor(Uri.parse(gameData.game.fileUri), "r")
                    }.getOrNull() ?: return null
                bundle.putStringArrayList(CloneProtocol.KEY_VIRTUAL_PATHS, arrayListOf(files.files.first().filePath))
                bundle.putParcelableArrayList(CloneProtocol.KEY_VIRTUAL_FDS, arrayListOf<ParcelFileDescriptor>(fd))
            }
        }
        return bundle
    }

    private inner class Clone(
        val slot: Int,
        private val startBundle: Bundle,
    ) : ServiceConnection {
        private var messenger: Messenger? = null
        private var surfaceView: SurfaceView? = null
        private var bound = false
        var started = false
            private set
        val replyMessenger = Messenger(SlotReplyHandler(slot))
        private var lastWidth = 0
        private var lastHeight = 0

        fun bind() {
            val intent = Intent(appContext, SERVICES[slot - 1])
            bound = appContext.bindService(intent, this, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
            if (!bound) Timber.e("Unable to bind clone service $slot")
        }

        fun unbind() {
            started = false
            messenger = null
            if (bound) runCatching { appContext.unbindService(this) }
            bound = false
            surfaceView = null
        }

        fun send(msg: Message) {
            try {
                messenger?.send(msg)
            } catch (e: RemoteException) {
                Timber.e(e, "Clone $slot died")
                scope.launch { onCloneLost(slot, DIED_REASON) }
            }
        }

        override fun onServiceConnected(
            name: ComponentName?,
            service: IBinder?,
        ) {
            messenger = Messenger(service)
            tryStart()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            Timber.e("Clone $slot disconnected")
            scope.launch { if (clones[slot] === this@Clone) onCloneLost(slot, DIED_REASON) }
        }

        fun currentSurface(): SurfaceView? = surfaceView

        private var surfacePackage: Any? = null

        fun onSurfaceLaidOut(view: SurfaceView) {
            // SurfaceView nova (layout mudou): reencaixa a imagem da cópia nela.
            if (view !== surfaceView && started && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                (surfacePackage as? SurfaceControlViewHost.SurfacePackage)?.let { pkg ->
                    runCatching { view.setChildSurfacePackage(pkg) }
                }
            }
            surfaceView = view
            if (!started) {
                tryStart()
                return
            }
            if (view.width != lastWidth || view.height != lastHeight) {
                lastWidth = view.width
                lastHeight = view.height
                send(Message.obtain(null, CloneProtocol.MSG_RESIZE, view.width, view.height))
            }
        }

        private fun tryStart() {
            val view = surfaceView ?: return
            val m = messenger ?: return
            if (started || view.width == 0 || view.height == 0) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            val hostToken = view.hostToken ?: return
            val display = view.display ?: return

            lastWidth = view.width
            lastHeight = view.height

            val bundle =
                Bundle(startBundle).apply {
                    putBinder(CloneProtocol.KEY_HOST_TOKEN, hostToken)
                    putInt(CloneProtocol.KEY_DISPLAY_ID, display.displayId)
                    putInt(CloneProtocol.KEY_WIDTH, view.width)
                    putInt(CloneProtocol.KEY_HEIGHT, view.height)
                }

            val msg =
                Message.obtain(null, CloneProtocol.MSG_START).apply {
                    data = bundle
                    replyTo = replyMessenger
                }
            try {
                m.send(msg)
                started = true
                if (hostPaused) send(Message.obtain(null, CloneProtocol.MSG_PAUSE))
            } catch (e: RemoteException) {
                Timber.e(e, "Clone $slot died before start")
                scope.launch { onCloneLost(slot, DIED_REASON) }
            }
        }

        fun onSurfacePackage(data: Bundle?) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            data?.classLoader = SurfaceControlViewHost.SurfacePackage::class.java.classLoader
            @Suppress("DEPRECATION")
            val pkg = data?.getParcelable<SurfaceControlViewHost.SurfacePackage>(CloneProtocol.KEY_SURFACE_PACKAGE)
            val view = surfaceView
            if (pkg == null) return
            surfacePackage = pkg
            view?.setChildSurfacePackage(pkg)
        }
    }

    /** Encaminha as respostas de um slot para o replyHandler, marcando de qual slot vieram. */
    private inner class SlotReplyHandler(private val slot: Int) : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            handleReply(slot, msg)
        }
    }

    companion object {
        private const val SHINY_SCAN_MS = 700L
        private const val MAX_RESTARTS = 2

        /** Opções do mGBA só para as cópias (a tela principal fica normal). */
        private val CLONE_SPEED_VARIABLES =
            mapOf(
                "mgba_frameskip" to "fixed_interval",
                "mgba_frameskip_interval" to "3",
                "mgba_idle_optimization" to "Detect and Remove",
            )
        private const val DIED_REASON = "o Android fechou o processo (memória ou economia de bateria)"
        private val SERVICES =
            listOf(
                CloneService1::class.java,
                CloneService2::class.java,
                CloneService3::class.java,
                CloneService4::class.java,
            )
    }
}
