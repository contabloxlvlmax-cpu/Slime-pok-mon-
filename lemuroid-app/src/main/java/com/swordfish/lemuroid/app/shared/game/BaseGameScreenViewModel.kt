package com.swordfish.lemuroid.app.shared.game

import android.content.Context
import android.content.SharedPreferences
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.unit.Density
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.swordfish.lemuroid.app.mobile.feature.game.GameService
import com.swordfish.lemuroid.app.mobile.feature.settings.SettingsManager
import com.swordfish.lemuroid.app.shared.game.viewmodel.GameViewModelInput
import com.swordfish.lemuroid.app.shared.game.viewmodel.GameViewModelRetroGameView
import com.swordfish.lemuroid.app.shared.game.viewmodel.GameViewModelSaves
import com.swordfish.lemuroid.app.shared.game.viewmodel.GameViewModelSideEffects
import com.swordfish.lemuroid.app.shared.game.viewmodel.GameViewModelTilt
import com.swordfish.lemuroid.app.shared.game.viewmodel.GameViewModelTouchControls
import com.swordfish.lemuroid.app.shared.input.InputDeviceManager
import com.swordfish.lemuroid.app.shared.rumble.RumbleManager
import com.swordfish.lemuroid.app.shared.settings.ControllerConfigsManager
import com.swordfish.lemuroid.app.shared.settings.HapticFeedbackMode
import com.swordfish.lemuroid.common.longAnimationDuration
import com.swordfish.lemuroid.lib.controller.ControllerConfig
import com.swordfish.lemuroid.lib.core.CoreVariablesManager
import com.swordfish.lemuroid.lib.game.GameLoader
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.SystemCoreConfig
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.saves.SavesManager
import com.swordfish.lemuroid.lib.saves.StatesManager
import com.swordfish.lemuroid.lib.saves.StatesPreviewManager
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.touchinput.radial.sensors.TiltConfiguration
import com.swordfish.touchinput.radial.settings.TouchControllerSettingsManager
import gg.padkit.inputevents.InputEvent
import gg.padkit.inputstate.InputState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterIsInstance
import com.swordfish.lemuroid.app.shared.game.cheats.applySlimeCheats
import com.swordfish.lemuroid.lib.library.SystemID
import com.swordfish.lemuroid.common.graphics.takeScreenshot
import timber.log.Timber

class BaseGameScreenViewModel(
    private val appContext: Context,
    private val game: Game,
    settingsManager: SettingsManager,
    private val inputDeviceManager: InputDeviceManager,
    controllerConfigsManager: ControllerConfigsManager,
    private val system: GameSystem,
    systemCoreConfig: SystemCoreConfig,
    sharedPreferences: SharedPreferences,
    savesManager: SavesManager,
    statesManager: StatesManager,
    statesPreviewManager: StatesPreviewManager,
    coreVariablesManager: CoreVariablesManager,
    rumbleManager: RumbleManager,
) : ViewModel(), DefaultLifecycleObserver {
    class Factory(
        private val appContext: Context,
        private val game: Game,
        private val settingsManager: SettingsManager,
        private val inputDeviceManager: InputDeviceManager,
        private val controllerConfigsManager: ControllerConfigsManager,
        private val system: GameSystem,
        private val systemCoreConfig: SystemCoreConfig,
        private val sharedPreferences: SharedPreferences,
        private val savesManager: SavesManager,
        private val statesManager: StatesManager,
        private val statesPreviewManager: StatesPreviewManager,
        private val coreVariablesManager: CoreVariablesManager,
        private val rumbleManager: RumbleManager,
    ) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BaseGameScreenViewModel(
                appContext,
                game,
                settingsManager,
                inputDeviceManager,
                controllerConfigsManager,
                system,
                systemCoreConfig,
                sharedPreferences,
                savesManager,
                statesManager,
                statesPreviewManager,
                coreVariablesManager,
                rumbleManager,
            ) as T
        }
    }

    private val sideEffects = GameViewModelSideEffects(viewModelScope)
    val retroGameView =
        GameViewModelRetroGameView(
            appContext,
            system,
            systemCoreConfig,
            settingsManager,
            coreVariablesManager,
            sideEffects,
            rumbleManager,
            viewModelScope,
        )
    private val tilt = GameViewModelTilt(appContext, settingsManager)
    private val inputs =
        GameViewModelInput(
            appContext,
            system,
            systemCoreConfig,
            inputDeviceManager,
            controllerConfigsManager,
            retroGameView,
            tilt,
            sideEffects,
            viewModelScope,
        )
    private val touchControls =
        GameViewModelTouchControls(
            settingsManager,
            TouchControllerSettingsManager(sharedPreferences),
            retroGameView,
            inputs,
            tilt,
            sideEffects,
            viewModelScope,
        )
    private val saves =
        GameViewModelSaves(
            appContext,
            system,
            game,
            systemCoreConfig,
            retroGameView,
            settingsManager,
            savesManager,
            statesManager,
            statesPreviewManager,
            sideEffects,
        )

    val loadingState = MutableStateFlow(false)

    private inline fun withLoading(block: () -> Unit) {
        loadingState.value = true
        block()
        loadingState.value = false
    }

    fun getGameState(): Flow<GameViewModelRetroGameView.GameState> {
        return retroGameView.getGameState()
    }

    fun getSideEffects(): Flow<GameViewModelSideEffects.UiEffect> {
        return sideEffects.getUiEffects()
    }

    fun getTiltConfiguration(): Flow<TiltConfiguration> {
        return tilt.getTiltConfiguration()
    }

    fun getSimulatedTiltEvents(): Flow<InputState> {
        return tilt.getSimulatedTiltEvents()
    }

    fun getTouchControlsSettings(
        density: Density,
        insets: WindowInsets,
    ): Flow<TouchControllerSettingsManager.Settings?> {
        return touchControls.getTouchControlsSettings(density, insets)
    }

    fun getTouchHapticFeedbackMode(): Flow<HapticFeedbackMode> {
        return touchControls.getTouchHapticFeedbackMode()
    }

    fun createRetroView(
        context: Context,
        lifecycle: LifecycleOwner,
    ): GLRetroView {
        val (gameData, result) = retroGameView.createRetroView(context, lifecycle)
        viewModelScope.launch {
            gameData.quickSaveData?.let {
                saves.restoreAutoSaveAsync(it)
            }
        }
        return result
    }

    suspend fun loadGame(
        applicationContext: Context,
        game: Game,
        systemCoreConfig: SystemCoreConfig,
        gameLoader: GameLoader,
        requestLoadSave: Boolean,
    ) {
        Timber.i("Calling load game: $game")
        retroGameView.initialize(applicationContext, game, systemCoreConfig, gameLoader, requestLoadSave)
    }

    fun showEditControls(show: Boolean) {
        touchControls.showEditControls(show)
    }

    // Slime droid: janela "Modo de tela"
    private val appearanceDialogFlow = MutableStateFlow(false)

    fun isAppearanceDialogShown(): kotlinx.coroutines.flow.StateFlow<Boolean> = appearanceDialogFlow

    fun showAppearanceDialog(show: Boolean) {
        appearanceDialogFlow.value = show
    }

    private val screenModeDialogFlow = MutableStateFlow(false)

    fun isScreenModeDialogShown(): kotlinx.coroutines.flow.StateFlow<Boolean> = screenModeDialogFlow

    fun showScreenModeDialog(show: Boolean) {
        screenModeDialogFlow.value = show
    }

    fun isEditControlShown(): Flow<Boolean> {
        return touchControls.isEditControlsShown()
    }

    fun updateTouchControllerSettings(touchControllerSettings: TouchControllerSettingsManager.Settings) {
        touchControls.updateTouchControllerSettings(touchControllerSettings)
    }

    fun resetTouchControls() {
        touchControls.resetTouchControls()
    }

    fun onScreenOrientationChanged(orientation: TouchControllerSettingsManager.Orientation) {
        touchControls.updateScreenOrientation(orientation)
    }

    fun isTouchControllerVisible(): Flow<Boolean> {
        return touchControls.isTouchControllerVisible()
    }

    fun getTouchControllerConfig(): Flow<ControllerConfig> {
        return touchControls.getTouchControllerConfig()
    }

    fun changeTiltConfiguration(tiltConfig: TiltConfiguration) {
        tilt.changeTiltConfiguration(tiltConfig)
    }

    fun isMenuPressed(): Flow<Boolean> {
        return touchControls.isMenuPressed()
    }

    suspend fun saveSlot(index: Int) {
        if (loadingState.value) return
        withLoading {
            saves.saveSlot(index)
        }
    }

    suspend fun loadSlot(index: Int) {
        if (loadingState.value) return
        withLoading {
            saves.loadSlot(index)
        }
        // Slime droid: todas as telas voltam para o mesmo save (cada uma com RNG diferente).
        retroGameView.cloneManager.propagateMainState()
    }

    fun saveQuickSave() {
        Timber.d("Saving quick save")
        if (loadingState.value) return
        withLoading {
            saves.saveQuickSave()
        }
    }

    fun loadQuickSave() {
        Timber.d("Loading quick save")
        if (loadingState.value) return
        withLoading {
            saves.loadQuickSave()
        }
        retroGameView.cloneManager.propagateMainState()
    }

    // Slime droid: fast forward no estilo My Boy (liga/desliga + velocidade escolhida).
    private val slimePrefs = appContext.getSharedPreferences("slime_droid", Context.MODE_PRIVATE)
    private val fastForwardActiveFlow = MutableStateFlow(false)
    private val fastForwardSpeedFlow = MutableStateFlow(slimePrefs.getInt(PREF_FF_SPEED, DEFAULT_FF_SPEED))

    fun isFastForwardActive(): kotlinx.coroutines.flow.StateFlow<Boolean> = fastForwardActiveFlow

    fun getFastForwardSpeed(): kotlinx.coroutines.flow.StateFlow<Int> = fastForwardSpeedFlow

    fun toggleFastForward() {
        setFastForward(!fastForwardActiveFlow.value)
    }

    fun setFastForward(active: Boolean) {
        fastForwardActiveFlow.value = active
        applyFrameSpeed()
    }

    fun setFastForwardSpeed(speed: Int) {
        val clamped = speed.coerceIn(2, MAX_FF_SPEED)
        fastForwardSpeedFlow.value = clamped
        slimePrefs.edit().putInt(PREF_FF_SPEED, clamped).apply()
        applyFrameSpeed()
    }

    private fun applyFrameSpeed() {
        val speed = if (fastForwardActiveFlow.value) fastForwardSpeedFlow.value else 1
        retroGameView.retroGameView?.frameSpeed = speed
        retroGameView.cloneManager.setFrameSpeed(speed)
    }

    suspend fun reset() =
        withLoading {
            try {
                delay(appContext.longAnimationDuration().toLong())
                retroGameView.retroGameViewFlow().reset()
                retroGameView.cloneManager.reset()
            } catch (e: Throwable) {
                Timber.e(e, "Error in reset")
            }
        }

    fun requestFinish() {
        if (loadingState.value) return
        viewModelScope.launch {
            withLoading {
                val snapshot = saves.captureSaveSnapshot(true) ?: return@launch
                saves.writeSaveSnapshot(snapshot)
                sideEffects.requestSuccessfulFinish()
            }
        }
    }

    fun requestBackgroundSave() {
        if (loadingState.value) return
        GameService.schedule {
            val snapshot = saves.captureSaveSnapshot(false)
            saves.writeSaveSnapshot(snapshot)
        }
    }

    // Slime droid: layout de controles estilo My Boy para GB / GBC / GBA
    fun useSlimeLayout(): Boolean = system.id in setOf(SystemID.GB, SystemID.GBC, SystemID.GBA)

    fun isGba(): Boolean = system.id == SystemID.GBA

    /** Slime droid: print só do jogo, para o "Reportar bug". */
    suspend fun bugGameShot(): android.graphics.Bitmap? =
        runCatching { retroGameView.retroGameView?.takeScreenshot(1024, 3) }.getOrNull()

    /** Slime droid: dados do jogo e do AUTO para o "Reportar bug". */
    suspend fun bugInfo(): Map<String, String> {
        val info = LinkedHashMap<String, String>()
        info["Jogo"] = game.title
        info["Arquivo"] = game.fileName
        info["Sistema"] = system.id.dbname
        val state =
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { retroGameView.retroGameView?.serializeState() }.getOrNull()
            }
        if (state != null && state.size > 0x20) {
            val crc =
                (state[8].toLong() and 0xFF) or ((state[9].toLong() and 0xFF) shl 8) or
                    ((state[10].toLong() and 0xFF) shl 16) or ((state[11].toLong() and 0xFF) shl 24)
            info["ROM"] = "código " + String(state, 0x1C, 4, Charsets.US_ASCII) + " · CRC32 %08X".format(crc)
            com.swordfish.lemuroid.app.shared.game.rom.SlimeRomProfiles.find(crc)?.let { p ->
                info["Leitura da ROM"] = "feita · " + (if (p.standardLayout) "endereços padrão" else "time em 0x%08X".format(p.playerParty))
            } ?: run { info["Leitura da ROM"] = "não feita" }
        }
        val auto = retroGameView.cloneManager.autoHunt.value
        info["AUTO"] =
            if (auto.active || auto.attempts > 0) {
                "${auto.mode} · ativo=${auto.active} · tentativas=${auto.carried + auto.attempts} · shiny na tela=${auto.foundOnScreen?.plus(1) ?: "-"}"
            } else {
                "desligado"
            }
        info["Telas clone"] = retroGameView.cloneManager.slots.value.size.toString()
        return info
    }

    fun openMenu() = touchControls.openMenu()

    /** Botão do pad Slime: vai para a tela principal e para todas as cópias. */
    fun sendSlimeKey(
        pressed: Boolean,
        keyCode: Int,
    ) {
        // Turbo A: segurar A vira apertar A sem parar.
        if (keyCode == KeyEvent.KEYCODE_BUTTON_A && turboAFlow.value) {
            turboJob?.cancel()
            turboJob = null
            if (pressed) {
                turboJob =
                    viewModelScope.launch {
                        while (true) {
                            retroGameView.sendKeyEvent(KeyEvent.ACTION_DOWN, keyCode)
                            delay(50)
                            retroGameView.sendKeyEvent(KeyEvent.ACTION_UP, keyCode)
                            delay(50)
                        }
                    }
            } else {
                retroGameView.sendKeyEvent(KeyEvent.ACTION_UP, keyCode)
            }
            return
        }
        val action = if (pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
        retroGameView.sendKeyEvent(action, keyCode)
    }

    // Turbo A (anel de atalhos)
    private val turboAFlow = MutableStateFlow(false)
    private var turboJob: kotlinx.coroutines.Job? = null

    fun isTurboA(): kotlinx.coroutines.flow.StateFlow<Boolean> = turboAFlow

    fun setTurboA(on: Boolean) {
        turboAFlow.value = on
        if (!on) {
            turboJob?.cancel()
            turboJob = null
        }
    }

    // Anel de atalhos (aberto pelo botão de menu)
    private val quickRingFlow = MutableStateFlow(false)

    fun isQuickRingShown(): kotlinx.coroutines.flow.StateFlow<Boolean> = quickRingFlow

    fun showQuickRing(show: Boolean) {
        quickRingFlow.value = show
    }

    /** Reset suave: reinicia o jogo (como A+B+START+SELECT). */
    fun softReset() {
        viewModelScope.launch { reset() }
    }

    /** Direcional do pad Slime: x/y em -1, 0 ou 1 (y = 1 é para baixo). */
    fun sendSlimeDpad(
        x: Float,
        y: Float,
    ) {
        retroGameView.sendMotionEvent(com.swordfish.libretrodroid.GLRetroView.MOTION_SOURCE_DPAD, x, y)
    }

    /** Botões SAVE / LOAD da tela: usam o slot 1 do menu de estados. */
    suspend fun slimeSaveState() = saveSlot(SLIME_STATE_SLOT)

    suspend fun slimeLoadState() = loadSlot(SLIME_STATE_SLOT)

    fun getShinyScreens() = retroGameView.cloneManager.shinyScreens

    fun getCloneEvents() = retroGameView.cloneManager.cloneEvents

    /** Jogo aberto (para a tela de carregamento com a capa). */
    val slimeGame: Game get() = game

    // Slime droid: cheats (GameShark / Action Replay / CodeBreaker) por jogo
    private val cheatStore = com.swordfish.lemuroid.app.shared.game.cheats.CheatStore(appContext)
    private val cheatsFlow = MutableStateFlow<List<com.swordfish.lemuroid.app.shared.game.cheats.Cheat>>(emptyList())

    init {
        initCheats()
    }

    suspend fun getRomInfo() = retroGameView.romInfo()

    /** Sobe um cheat na lista (o master code precisa ficar em primeiro). */
    fun moveCheatUp(index: Int) {
        val list = cheatsFlow.value.toMutableList()
        if (index <= 0 || index !in list.indices) return
        val item = list.removeAt(index)
        list.add(index - 1, item)
        updateCheats(list)
    }

    fun getCheats(): kotlinx.coroutines.flow.StateFlow<List<com.swordfish.lemuroid.app.shared.game.cheats.Cheat>> = cheatsFlow

    /** Carrega os cheats salvos do jogo e aplica, assim que o jogo estiver pronto. */
    // Só dá para mexer em cheats depois que o jogo está carregado no emulador
    // (antes do primeiro frame o mGBA ainda não tem jogo e fecharia o app).
    private var cheatsReady = false

    private fun initCheats() {
        viewModelScope.launch {
            val view = retroGameView.retroGameViewFlow()
            val key = retroGameView.gameKey() ?: return@launch
            cheatsFlow.value = cheatStore.load(key)
            view.getGLRetroEvents()
                .filterIsInstance<com.swordfish.libretrodroid.GLRetroView.GLRetroEvents.FrameRendered>()
                .first()
            cheatsReady = true
            applyCheats(view)
        }
    }

    /** null = ok; senão, a mensagem de erro do código. */
    fun addCheat(
        name: String,
        rawCode: String,
    ): String? {
        val result = com.swordfish.lemuroid.app.shared.game.cheats.CheatCodes.normalize(rawCode)
        if (result is com.swordfish.lemuroid.app.shared.game.cheats.CheatCodes.Result.Error) return result.message
        val code = (result as com.swordfish.lemuroid.app.shared.game.cheats.CheatCodes.Result.Ok).code
        val label = name.trim().ifEmpty { "Cheat ${cheatsFlow.value.size + 1}" }
        updateCheats(cheatsFlow.value + com.swordfish.lemuroid.app.shared.game.cheats.Cheat(label, code, true))
        return null
    }

    fun toggleCheat(index: Int) {
        val list = cheatsFlow.value.toMutableList()
        if (index !in list.indices) return
        list[index] = list[index].copy(enabled = !list[index].enabled)
        updateCheats(list)
    }

    fun deleteCheat(index: Int) {
        val list = cheatsFlow.value.toMutableList()
        if (index !in list.indices) return
        list.removeAt(index)
        updateCheats(list)
    }

    private fun updateCheats(list: List<com.swordfish.lemuroid.app.shared.game.cheats.Cheat>) {
        cheatsFlow.value = list
        retroGameView.gameKey()?.let { cheatStore.save(it, list) }
        retroGameView.retroGameView?.let { applyCheats(it) }
    }

    private fun applyCheats(view: com.swordfish.libretrodroid.GLRetroView) {
        val codes = cheatsFlow.value.filter { it.enabled }.map { it.code }
        retroGameView.cloneManager.setCheats(codes)
        if (!cheatsReady) return
        // Sem cheats e nada aplicado ainda: não precisa nem tocar no emulador.
        if (codes.isEmpty() && !cheatsTouched) return
        cheatsTouched = true
        view.applySlimeCheats(codes)
    }

    private var cheatsTouched = false

    /**
     * Tira TODOS os cheats (lista, emulador e cópias) e reinicia o jogo a partir do save do jogo.
     * Reiniciar limpa a memória: alguns cheats deixam valores na memória que continuam mesmo depois de apagados.
     */
    fun removeAllCheatsAndRestart() {
        cheatsFlow.value = emptyList()
        retroGameView.gameKey()?.let { cheatStore.save(it, emptyList()) }
        retroGameView.cloneManager.setCheats(emptyList())
        if (cheatsReady) retroGameView.retroGameView?.applySlimeCheats(emptyList())
        cheatsTouched = true
        viewModelScope.launch {
            delay(300)
            reset()
            slimeMessagesFlow.tryEmit("🧹 Cheats removidos e jogo reiniciado do último save do jogo")
        }
    }

    // Slime droid: Auto Hunt (o próprio app reseta até sair shiny)
    fun getAutoHunt() = retroGameView.cloneManager.autoHunt

    fun startAutoHunt(
        mode: com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode =
            com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.STARTER,
        waterDirection: Pair<Int, Int>? = null,
        grassBox: Pair<Int, Int> = 1 to 1,
    ): Boolean {
        if (mode == com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.GRASS) {
            val view = retroGameView.retroGameView ?: return false
            // Grama: antes de começar, lê na ROM quais casas do mapa atual dão encontro.
            viewModelScope.launch {
                val mask =
                    withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            val state = view.serializeState()
                            val ptr = com.swordfish.lemuroid.app.shared.game.autohunt.GrassMapReader.currentLayoutPtr(state)
                                ?: return@runCatching null
                            val rom = retroGameView.readRomBytes() ?: return@runCatching null
                            com.swordfish.lemuroid.app.shared.game.autohunt.GrassMapReader.build(rom, ptr)
                        }.getOrNull()
                    }
                slimeMessagesFlow.tryEmit(
                    if (mask != null) "Mapa lido: andando só no mato" else "Não deu para ler o mapa: usando o quadrado 2x2",
                )
                if (retroGameView.cloneManager.startAutoHunt(mode, waterDirection, grassBox, mask)) setFastForward(true)
            }
            return true
        }
        val ok = retroGameView.cloneManager.startAutoHunt(mode, waterDirection, grassBox)
        if (ok) setFastForward(true)
        return ok
    }

    fun stopAutoHunt() = retroGameView.cloneManager.stopAutoHunt()

    fun huntCount(mode: com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode) =
        retroGameView.cloneManager.huntCount(mode)

    fun huntFoundAt(mode: com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode) =
        retroGameView.cloneManager.huntFoundAt(mode)

    fun setHuntCount(
        mode: com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode,
        value: Int,
    ) = retroGameView.cloneManager.setHuntCount(mode, value)

    // ---- Alvo do Auto Hunt ----
    fun getHuntTarget() = retroGameView.cloneManager.huntTarget

    /** Usa o Pokémon da batalha atual como alvo. Retorna o nome, ou null se não tiver batalha. */
    suspend fun targetBattleMon(): String? {
        val mon = retroGameView.cloneManager.readBattleMon() ?: return null
        retroGameView.cloneManager.setHuntTarget(mon)
        return mon.name
    }

    fun clearHuntTarget() = retroGameView.cloneManager.setHuntTarget(null)

    // ---- Painel companheiro ----
    private var companionRomCache: com.swordfish.lemuroid.app.shared.game.companion.Gen3Rom? = null

    /** Tabelas do jogo achadas na ROM (lidas uma vez). */
    suspend fun companionRom(): com.swordfish.lemuroid.app.shared.game.companion.Gen3Rom? {
        companionRomCache?.let { return it }
        val bytes = retroGameView.readRomBytes() ?: return null
        val rom =
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                runCatching { com.swordfish.lemuroid.app.shared.game.companion.Gen3Rom.load(bytes) }.getOrNull()
            }
        companionRomCache = rom
        return rom
    }

    /** Motor Slime ativo (mGBA do app com acesso direto ao jogo)? */
    fun slimeEngineVersion(): Int = com.swordfish.lemuroid.app.shared.game.engine.SlimeEngine.version()

    /** Centro Pokémon em qualquer lugar: HP, status e PP do time no máximo. Retorna a mensagem. */
    suspend fun healParty(): String {
        val engine = com.swordfish.lemuroid.app.shared.game.engine.SlimeEngine
        if (!engine.available) return "O motor Slime não está ativo neste jogo."
        val rom = companionRom() ?: return "Não deu para ler o jogo."
        val state = companionState() ?: return "Não deu para ler o jogo."
        val save = com.swordfish.lemuroid.app.shared.game.companion.Gen3Save(state)
        if (save.inBattle() == true) return "Saia da batalha primeiro."
        val address = save.playerPartyAddress ?: return "Esse jogo ainda não tem o Centro Pokémon."
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val bytes = engine.read(address, 600) ?: return@withContext "Não deu para ler o time."
            var healed = 0
            for (i in 0 until 6) {
                val ok =
                    com.swordfish.lemuroid.app.shared.game.companion.Gen3MonEditor.heal(bytes, i * 100) { move ->
                        rom.move(move)?.pp
                    }
                if (ok) healed++
            }
            if (healed == 0) return@withContext "Nenhum Pokémon no time."
            if (!engine.write(address, bytes)) return@withContext "Não deu para curar."
            "❤ Time curado! ($healed Pokémon)"
        }
    }

    // ---- Ações do motor Slime (PC, Repel, chance de shiny, editor) ----
    private var fieldCache: com.swordfish.lemuroid.app.shared.game.companion.Gen3Field? = null
    private var fieldLoaded = false
    private val engine get() = com.swordfish.lemuroid.app.shared.game.engine.SlimeEngine
    private val slimeActionPrefs by lazy { appContext.getSharedPreferences("slime_actions", Context.MODE_PRIVATE) }

    private suspend fun field(): com.swordfish.lemuroid.app.shared.game.companion.Gen3Field? {
        if (fieldLoaded) return fieldCache
        val bytes = retroGameView.readRomBytes() ?: return null
        val code = if (bytes.size > 0xB0) String(bytes, 0xAC, 4, Charsets.US_ASCII) else ""
        fieldCache =
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                runCatching { com.swordfish.lemuroid.app.shared.game.companion.Gen3Field.load(bytes, code) }.getOrNull()
            }
        fieldLoaded = true
        return fieldCache
    }

    private fun read32(address: Long): Long? = engine.read(address, 4)?.let { com.swordfish.lemuroid.app.shared.game.companion.Gen3Crypto.u32(it, 0) }

    /** PC de Pokémon em qualquer lugar (roda um mini-script do próprio jogo). */
    suspend fun openPcAnywhere(): String {
        if (!engine.available) return "Precisa do motor Slime."
        val f = field() ?: return "Esse jogo ainda não tem PC em qualquer lugar (FireRed, LeafGreen e Emerald têm)."
        val state = companionState()
        if (state != null && com.swordfish.lemuroid.app.shared.game.companion.Gen3Save(state).inBattle() == true) {
            return "Saia da batalha primeiro."
        }
        val locked = engine.call(f.controlsLocked) ?: return "Não deu para falar com o jogo."
        if ((locked and 0xFF) != 0L) return "Feche os menus e ande um passo antes de abrir o PC."
        val script = com.swordfish.lemuroid.app.shared.game.companion.Gen3Field.pcScript(f.pcSpecial)
        if (!engine.write(com.swordfish.lemuroid.app.shared.game.companion.Gen3Field.SCRIPT_RAM, script)) return "Não deu para abrir o PC."
        engine.call(f.setupScript, com.swordfish.lemuroid.app.shared.game.companion.Gen3Field.SCRIPT_RAM.toInt())
            ?: return "Não deu para abrir o PC."
        return "💻 Abrindo o PC…"
    }

    // Repel infinito
    private val repelFlow = MutableStateFlow(false)

    fun isInfiniteRepel(): kotlinx.coroutines.flow.StateFlow<Boolean> = repelFlow

    fun setInfiniteRepel(on: Boolean) {
        repelFlow.value = on
        slimeActionPrefs.edit().putBoolean("repel_${game.fileName}", on).apply()
    }

    /** Passos de Repel que faltam (null = não deu para ler). */
    suspend fun repelSteps(): Int? {
        val f = field() ?: return null
        val sb1 = read32(f.sb1Ptr) ?: return null
        if (sb1 ushr 24 != 0x02L) return null
        val b = engine.read(sb1 + f.varsOffset + (f.repelVar - 0x4000) * 2, 2) ?: return null
        return (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8)
    }

    private suspend fun keepRepel() {
        val f = field() ?: return
        val sb1 = read32(f.sb1Ptr) ?: return
        if (sb1 ushr 24 != 0x02L) return
        engine.write(sb1 + f.varsOffset + (f.repelVar - 0x4000) * 2, byteArrayOf(250.toByte(), 0))
    }

    // Chance de shiny nos selvagens (1 em N; 8192 = normal)
    private val shinyOddsFlow = MutableStateFlow(8192)

    fun getShinyOdds(): kotlinx.coroutines.flow.StateFlow<Int> = shinyOddsFlow

    fun setShinyOdds(n: Int) {
        shinyOddsFlow.value = n
        slimeActionPrefs.edit().putInt("shiny_odds_${game.fileName}", n).apply()
    }

    private val seenFoes = mutableSetOf<Long>()

    private suspend fun rollShinyOdds() {
        val n = shinyOddsFlow.value
        if (n >= 8192) return
        val f = field() ?: return
        val flags = read32(f.battleTypeFlags) ?: return
        val party = engine.read(f.enemyParty, 600) ?: return
        var changed = false
        for (i in 0 until 6) {
            val o = i * 100
            val pid = com.swordfish.lemuroid.app.shared.game.companion.Gen3Crypto.u32(party, o)
            val otId = com.swordfish.lemuroid.app.shared.game.companion.Gen3Crypto.u32(party, o + 4)
            if (pid == 0L && otId == 0L) continue
            val key = (pid shl 32) or otId
            if (!seenFoes.add(key)) continue
            if (seenFoes.size > 500) seenFoes.clear()
            if (flags and 0x8L != 0L) continue // treinador
            val v = ((otId ushr 16) xor (otId and 0xFFFF) xor (pid ushr 16) xor (pid and 0xFFFF))
            if (v < 8) continue // já é shiny
            // chance extra para chegar em 1/n no total
            val p = (1.0 / n - 1.0 / 8192) / (1.0 - 1.0 / 8192)
            if (kotlin.random.Random.nextDouble() >= p) continue
            val newPid = com.swordfish.lemuroid.app.shared.game.companion.Gen3Crypto.shinyPid(pid, otId) ?: continue
            if (com.swordfish.lemuroid.app.shared.game.companion.Gen3Crypto.changePid(party, o, newPid)) {
                seenFoes.add((newPid shl 32) or otId)
                changed = true
            }
        }
        if (changed) engine.write(f.enemyParty, party)
    }

    private fun startSlimeActionsLoop() {
        repelFlow.value = slimeActionPrefs.getBoolean("repel_${game.fileName}", false)
        shinyOddsFlow.value = slimeActionPrefs.getInt("shiny_odds_${game.fileName}", 8192)
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            delay(3000)
            // Aviso rápido ao abrir o jogo: o motor Slime está funcionando?
            if (useSlimeLayout() && system.id == com.swordfish.lemuroid.lib.library.SystemID.GBA) {
                slimeMessagesFlow.tryEmit(if (engine.available) "Motor Slime ativo ✓" else "Motor Slime desligado ✗")
            }
            if (!engine.available) return@launch
            var tick = 0
            while (true) {
                runCatching {
                    if (shinyOddsFlow.value < 8192) rollShinyOdds()
                    if (repelFlow.value && tick % 10 == 0) keepRepel()
                }
                tick++
                delay(150)
            }
        }
    }

    /** Editor: deixa o Pokémon do time (pelo PID) shiny e/ou com IVs perfeitos. */
    suspend fun editPartyMon(
        pid: Long,
        makeShiny: Boolean,
        perfectIvs: Boolean,
    ): String {
        if (!engine.available) return "Precisa do motor Slime."
        val rom = companionRom() ?: return "Não deu para ler o jogo."
        val state = companionState() ?: return "Não deu para ler o jogo."
        val save = com.swordfish.lemuroid.app.shared.game.companion.Gen3Save(state)
        if (save.inBattle() == true) return "Saia da batalha primeiro."
        val address = save.playerPartyAddress ?: return "Esse jogo ainda não tem o editor."
        val crypto = com.swordfish.lemuroid.app.shared.game.companion.Gen3Crypto
        val bytes = engine.read(address, 600) ?: return "Não deu para ler o time."
        val slot = (0 until 6).firstOrNull { crypto.u32(bytes, it * 100) == pid } ?: return "Esse Pokémon não está no time."
        val o = slot * 100
        val otId = crypto.u32(bytes, o + 4)
        if (makeShiny) {
            val newPid = crypto.shinyPid(pid, otId) ?: return "Não deu."
            if (!crypto.changePid(bytes, o, newPid)) return "Dados do Pokémon estragados."
        }
        if (perfectIvs) {
            if (!crypto.perfectIvs(bytes, o)) return "Dados do Pokémon estragados."
            // Recalcula os stats com os IVs novos.
            val mon = com.swordfish.lemuroid.app.shared.game.companion.Gen3Save(state).party().getOrNull(slot)
            val base = mon?.let { rom.base(it.species) }
            if (mon != null && base != null && mon.level != null) {
                val st = com.swordfish.lemuroid.app.shared.game.companion.Gen3Calc.stats(base.stats, IntArray(6) { 31 }, mon.evs, mon.level, mon.nature)
                val offs = intArrayOf(0x58, 0x5A, 0x5C, 0x5E, 0x60, 0x62)
                offs.forEachIndexed { i, off ->
                    bytes[o + off] = (st[i] and 0xFF).toByte()
                    bytes[o + off + 1] = ((st[i] ushr 8) and 0xFF).toByte()
                }
                bytes[o + 0x56] = (st[0] and 0xFF).toByte()
                bytes[o + 0x57] = ((st[0] ushr 8) and 0xFF).toByte()
            }
        }
        if (!engine.write(address, bytes)) return "Não deu para gravar."
        return when {
            makeShiny && perfectIvs -> "✨ Agora é shiny e com IVs perfeitos!"
            makeShiny -> "✨ Agora é shiny!"
            else -> "💪 IVs perfeitos!"
        }
    }

    /** Memória atual da tela principal. */
    suspend fun companionState(): ByteArray? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { saves.currentStateBytes() }

    fun resetHuntCount(mode: com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode) =
        retroGameView.cloneManager.resetHuntCount(mode)

    // Slime droid: o que acontece quando o Auto Hunt acha o shiny
    private val shinySecureFlow = MutableStateFlow<String?>(null)

    /** Texto da faixa enquanto o app guarda o shiny (null = nada acontecendo). */
    fun getShinySecureStatus(): kotlinx.coroutines.flow.StateFlow<String?> = shinySecureFlow

    private val slimeMessagesFlow = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 8)

    fun getSlimeMessages(): kotlinx.coroutines.flow.SharedFlow<String> = slimeMessagesFlow

    // Shiny guardado nos dois saves: a tela fecha o app.
    private val closeAppFlow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(replay = 1)

    fun getCloseAppRequests(): kotlinx.coroutines.flow.SharedFlow<Unit> = closeAppFlow

    init {
        retroGameView.cloneManager.onAutoHuntShiny = { screen, key, path -> secureShiny(screen, key, path) }
        retroGameView.cloneManager.huntGameKey = game.fileName
        retroGameView.cloneManager.loadHuntTarget()
        recoverPendingShiny()
        startSlimeActionsLoop()
        inputs.slimeHotkey = { keyCode, action ->
            if (action == android.view.KeyEvent.ACTION_DOWN) gamepadActivityFlow.tryEmit(Unit)
            handleSlimeHotkey(keyCode, action)
        }
        retroGameView.cloneManager.onManualShiny = { screen -> saveManualShiny(screen) }
    }

    /**
     * 1. A tela do shiny vira a principal e as outras fecham.
     * 2. Save state de segurança (estado 4).
     * 3. Salva DENTRO do jogo (menu Start → SAVE), conferindo no save do cartucho.
     */
    // Slime droid: atalhos do controle físico (só GB/GBC/GBA, que não usam L2/R2/L3/R3)
    private val autoDialogRequestsFlow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 2)

    /** O R3 pede para abrir o menu do AUTO. */
    fun getAutoDialogRequests(): kotlinx.coroutines.flow.SharedFlow<Unit> = autoDialogRequestsFlow

    /** Controles físicos ligados agora. */
    fun getEnabledGamepads() = inputs.getEnabledInputDevices()

    // Apertou um botão do controle físico (para esconder de novo os botões da tela).
    private val gamepadActivityFlow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 8)

    fun getGamepadActivity(): kotlinx.coroutines.flow.SharedFlow<Unit> = gamepadActivityFlow

    // ---- Mapear controle pelo menu ≡ do jogo ----
    private val gamepadDialogFlow = MutableStateFlow(false)

    fun isGamepadDialogShown(): kotlinx.coroutines.flow.StateFlow<Boolean> = gamepadDialogFlow

    fun showGamepadDialog(show: Boolean) {
        gamepadDialogFlow.value = show
    }

    fun autoMapByPosition(device: android.view.InputDevice) {
        viewModelScope.launch { inputDeviceManager.resetBindings(device) }
    }

    fun autoMapByLabel(device: android.view.InputDevice) {
        viewModelScope.launch { inputDeviceManager.setBindings(device, inputDeviceManager.labelBindings(device)) }
    }

    /** [mapping] = tecla do console -> botão físico. */
    fun applyGamepadWizard(
        device: android.view.InputDevice,
        mapping: Map<Int, Int>,
    ) {
        viewModelScope.launch {
            val physical = mapping.values.map { com.swordfish.lemuroid.app.shared.input.InputKey(it) }.toSet()
            val retro = mapping.keys.map { com.swordfish.lemuroid.app.shared.input.RetroKey(it) }.toSet()
            val current =
                inputDeviceManager.getCurrentBindings(device)
                    .filter { (input, out) -> input !in physical && out !in retro }
            val added =
                mapping.entries.associate { (r, i) ->
                    com.swordfish.lemuroid.app.shared.input.InputKey(i) to com.swordfish.lemuroid.app.shared.input.RetroKey(r)
                }
            inputDeviceManager.setBindings(device, current + added)
        }
    }

    // ---- Shiny achado jogando na mão (sem AUTO) ----
    private var manualShinyJob: kotlinx.coroutines.Job? = null

    /**
     * 1) Na hora: guarda o estado no estado 4 (garantia, a batalha ainda está entrando).
     * 2) Quando a batalha aparece: faz o mesmo que o botão SAVE (LOAD volta nele) e atualiza o estado 4.
     */
    fun saveManualShiny(screen: Int) {
        if (retroGameView.cloneManager.autoHunt.value.active) return
        if (manualShinyJob?.isActive == true) return
        manualShinyJob =
            viewModelScope.launch {
                try {
                    shinySecureFlow.value = "✨ SHINY na tela ${screen + 1}! Não fuja: salvando quando a batalha aparecer…"
                    stateOf(screen)?.let { saves.saveSlotBytes(SHINY_BACKUP_SLOT, it) }
                    delay(BATTLE_SETTLE_MS)
                    if (screen == 0) {
                        saves.saveSlot(SLIME_STATE_SLOT)
                        saves.saveSlot(SHINY_BACKUP_SLOT)
                    } else {
                        val bytes = stateOf(screen) ?: error("a tela ${screen + 1} não respondeu")
                        saves.saveSlotBytes(SLIME_STATE_SLOT, bytes)
                        saves.saveSlotBytes(SHINY_BACKUP_SLOT, bytes)
                    }
                    slimeMessagesFlow.tryEmit(
                        "✨ Shiny salvo! Aperte LOAD para voltar nele (cópia também no estado ${SHINY_BACKUP_SLOT + 1}).",
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Timber.e(e, "Manual shiny save failed")
                    slimeMessagesFlow.tryEmit("Não deu para salvar o shiny sozinho: ${e.message}. Aperte SAVE agora!")
                } finally {
                    shinySecureFlow.value = null
                }
            }
    }

    private suspend fun stateOf(screen: Int): ByteArray? =
        if (screen == 0) saves.currentStateBytes() else retroGameView.cloneManager.fetchCloneState(screen)

    /** Botão de teste: faz o salvamento do shiny agora, sem precisar de shiny. */
    fun testShinySave() = saveManualShiny(0)

    private fun handleSlimeHotkey(
        keyCode: Int,
        action: Int,
    ): Boolean {
        if (!useSlimeLayout()) return false
        val hotkeys =
            setOf(
                android.view.KeyEvent.KEYCODE_BUTTON_L2,
                android.view.KeyEvent.KEYCODE_BUTTON_R2,
                android.view.KeyEvent.KEYCODE_BUTTON_THUMBL,
                android.view.KeyEvent.KEYCODE_BUTTON_THUMBR,
            )
        if (keyCode !in hotkeys) return false
        if (action != android.view.KeyEvent.ACTION_DOWN) return true
        when (keyCode) {
            android.view.KeyEvent.KEYCODE_BUTTON_L2 ->
                viewModelScope.launch {
                    slimeLoadState()
                    slimeMessagesFlow.tryEmit("Estado carregado")
                }
            android.view.KeyEvent.KEYCODE_BUTTON_R2 ->
                viewModelScope.launch {
                    slimeSaveState()
                    slimeMessagesFlow.tryEmit("Estado salvo")
                }
            android.view.KeyEvent.KEYCODE_BUTTON_THUMBL -> toggleFastForward()
            android.view.KeyEvent.KEYCODE_BUTTON_THUMBR -> {
                if (retroGameView.cloneManager.autoHunt.value.active) {
                    stopAutoHunt()
                    slimeMessagesFlow.tryEmit("Auto Hunt parado")
                } else {
                    autoDialogRequestsFlow.tryEmit(Unit)
                }
            }
        }
        return true
    }

    /**
     * O app caiu depois de achar um shiny e antes de guardar? O arquivo do cofre ainda existe:
     * vira o estado 4 agora.
     */
    private fun recoverPendingShiny() {
        viewModelScope.launch {
            val ctx = appContext
            val pending =
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.swordfish.lemuroid.app.shared.stats.SlimeShinyVault.pendingFor(ctx, game.fileName)
                }
            val file = pending.lastOrNull() ?: return@launch
            val ok =
                runCatching {
                    val bytes = withContext(kotlinx.coroutines.Dispatchers.IO) { file.readBytes() }
                    saves.saveSlotBytes(SHINY_BACKUP_SLOT, bytes)
                }.isSuccess
            if (ok) {
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    pending.forEach { com.swordfish.lemuroid.app.shared.stats.SlimeShinyVault.archive(ctx, game.fileName, it) }
                }
                delay(2500)
                slimeMessagesFlow.tryEmit(
                    "⚠️ Achei um SHINY que não foi guardado da última vez! Ele está no estado ${SHINY_BACKUP_SLOT + 1} (menu → Carregar).",
                )
            }
        }
    }

    /** PASSO 1 de tudo: o shiny vira estado 4 antes de trazer tela, fechar cópias ou salvar no jogo. */
    private suspend fun emergencyShinySave(
        screen: Int,
        statePath: String?,
    ): Boolean {
        val ctx = appContext
        return runCatching {
            if (screen == 0) {
                val bytes = saves.currentStateBytes() ?: return@runCatching false
                val pending = com.swordfish.lemuroid.app.shared.stats.SlimeShinyVault.pendingFile(ctx, game.fileName, 0)
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.swordfish.lemuroid.app.shared.stats.SlimeShinyVault.write(pending, bytes)
                }
                saves.saveSlotBytes(SHINY_BACKUP_SLOT, bytes)
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.swordfish.lemuroid.app.shared.stats.SlimeShinyVault.archive(ctx, game.fileName, pending)
                }
                true
            } else {
                val file = statePath?.let { java.io.File(it) }?.takeIf { it.exists() } ?: return@runCatching false
                val bytes = withContext(kotlinx.coroutines.Dispatchers.IO) { file.readBytes() }
                saves.saveSlotBytes(SHINY_BACKUP_SLOT, bytes)
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.swordfish.lemuroid.app.shared.stats.SlimeShinyVault.archive(ctx, game.fileName, file)
                }
                true
            }
        }.getOrDefault(false)
    }

    private fun secureShiny(
        screen: Int,
        key: Long,
        statePath: String? = null,
    ) {
        viewModelScope.launch {
            try {
                shinySecureFlow.value = "✨ SHINY! Salvando a tela ${screen + 1} no estado ${SHINY_BACKUP_SLOT + 1}…"
                if (emergencyShinySave(screen, statePath)) {
                    slimeMessagesFlow.tryEmit("✨ Shiny garantido no estado ${SHINY_BACKUP_SLOT + 1} (menu → Carregar)")
                }
                // Grama / pesca: o shiny é detectado assim que o jogo sorteia o Pokémon, ANTES da
                // animação de entrada. Espera a batalha aparecer na tela para o save state (e a foto
                // dele) ficar com o Pokémon na tela.
                val huntMode = retroGameView.cloneManager.autoHunt.value.mode
                if (huntMode.endsInBattle) {
                    shinySecureFlow.value = "✨ SHINY! Esperando a batalha aparecer para salvar…"
                    delay(BATTLE_SETTLE_MS)
                }
                shinySecureFlow.value = "Shiny! Trazendo a tela ${screen + 1} para a principal…"
                if (!retroGameView.cloneManager.promoteToMainAndCloseOthers(screen)) {
                    slimeMessagesFlow.tryEmit("Não consegui trazer a tela ${screen + 1}. Segure ela para trazer e salve na mão.")
                    return@launch
                }

                shinySecureFlow.value = "Fazendo save state de segurança…"
                val backupOk = runCatching { saves.saveSlot(SHINY_BACKUP_SLOT) }.isSuccess
                if (backupOk) {
                    slimeMessagesFlow.tryEmit("Backup do shiny salvo no estado ${SHINY_BACKUP_SLOT + 1} (menu → Carregar)")
                } else {
                    slimeMessagesFlow.tryEmit("Não consegui fazer o save state de segurança")
                }

                // Grama / pesca: o shiny está numa BATALHA. Não dá para salvar no jogo no meio
                // da luta, e fugir perderia o shiny. Para aqui para o jogador capturar.
                val mode = retroGameView.cloneManager.autoHunt.value.mode
                if (mode.endsInBattle) {
                    retroGameView.retroGameView?.let { if (it.frameSpeed > 1) setFastForward(false) }
                    slimeMessagesFlow.tryEmit(
                        "✨ Shiny na batalha! Capture ele e depois salve no jogo. " +
                            "Se der ruim, carregue o estado ${SHINY_BACKUP_SLOT + 1}.",
                    )
                    return@launch
                }

                val view = retroGameView.retroGameView ?: return@launch
                if (key == 0L) return@launch
                val saved =
                    com.swordfish.lemuroid.app.shared.game.autohunt.InGameSaver(
                        view = view,
                        shinyKey = key,
                        isPaused = { false },
                        onProgress = { shinySecureFlow.value = "$it  • não mexa nos botões" },
                    ).run()
                if (saved) {
                    saves.persistSaveRam()
                    if (backupOk) {
                        // Os dois saves deram certo: avisa e fecha o app.
                        slimeMessagesFlow.tryEmit("✨ Shiny salvo no jogo e no estado ${SHINY_BACKUP_SLOT + 1}! Fechando o app…")
                        shinySecureFlow.value = "✨ Shiny guardado! Fechando o app…"
                        delay(CLOSE_DELAY_MS)
                        closeAppFlow.tryEmit(Unit)
                    } else {
                        slimeMessagesFlow.tryEmit("✨ Shiny salvo DENTRO do jogo!")
                    }
                } else {
                    slimeMessagesFlow.tryEmit(
                        "Não achei o SAVE do menu sozinho. Salve na mão (o backup está no estado ${SHINY_BACKUP_SLOT + 1}).",
                    )
                }
            } catch (e: Throwable) {
                Timber.e(e, "secureShiny failed")
                slimeMessagesFlow.tryEmit("Erro ao guardar o shiny: ${e.message}. Use o backup no estado ${SHINY_BACKUP_SLOT + 1}.")
            } finally {
                shinySecureFlow.value = null
            }
        }
    }

    fun dismissShiny(screen: Int) = retroGameView.cloneManager.dismissShiny(screen)

    fun swapWithMain(slot: Int) = retroGameView.cloneManager.swapWithMain(slot)

    // Slime droid: cópias de tela
    fun getCloneSlots() = retroGameView.cloneManager.slots

    fun isCloneSupported() = retroGameView.cloneManager.isSupported

    fun addClone(): Boolean = retroGameView.addClone()

    fun removeAllClones() = retroGameView.cloneManager.removeAll()

    fun onCloneSurfaceLaidOut(
        slot: Int,
        view: android.view.SurfaceView,
    ) = retroGameView.cloneManager.onSurfaceLaidOut(slot, view)

    fun handleVirtualInputEvent(events: List<InputEvent>) {
        touchControls.handleVirtualInputEvent(events)
    }

    override fun onCreate(owner: LifecycleOwner) {
        super.onCreate(owner)

        owner.lifecycle.addObserver(tilt)
        owner.lifecycle.addObserver(inputs)
        owner.lifecycle.addObserver(retroGameView)
        owner.lifecycle.addObserver(touchControls)
    }

    fun sendKeyEvent(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        return inputs.sendKeyEvent(keyCode, event)
    }

    fun sendMotionEvent(event: MotionEvent): Boolean {
        return inputs.sendMotionEvent(event)
    }

    companion object {
        private const val PREF_FF_SPEED = "fast_forward_speed"
        private const val DEFAULT_FF_SPEED = 3
        const val MAX_FF_SPEED = 8
        private const val SLIME_STATE_SLOT = 0
        private const val SHINY_BACKUP_SLOT = 3
        private const val CLOSE_DELAY_MS = 3000L
        private const val BATTLE_SETTLE_MS = 5000L
    }
}
