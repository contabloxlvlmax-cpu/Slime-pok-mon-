package com.swordfish.lemuroid.app.shared.game.clone

import android.app.Service
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import android.view.SurfaceControlViewHost
import androidx.annotation.RequiresApi
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import com.swordfish.lemuroid.app.shared.game.autohunt.AutoHunter
import com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode
import com.swordfish.lemuroid.app.shared.game.cheats.applySlimeCheats
import com.swordfish.lemuroid.app.shared.game.shiny.ShinyDetector
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.Variable
import com.swordfish.libretrodroid.VirtualFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import kotlin.random.Random

/**
 * Slime droid: roda UMA cópia do jogo num processo próprio.
 *
 * O LibretroDroid só suporta um jogo por processo, então cada cópia vive em
 * :clone1, :clone2 ou :clone3. A imagem é embutida na tela principal com
 * SurfaceControlViewHost (Android 11+), e os comandos chegam por Messenger.
 */
@RequiresApi(Build.VERSION_CODES.R)
abstract class CloneService : Service(), LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry

    private var viewHost: SurfaceControlViewHost? = null
    private var retroView: GLRetroView? = null
    private var hostPaused = false
    private var desyncInProgress = false
    private var hostMessenger: Messenger? = null
    private val shinyDetector = ShinyDetector()
    private var alertedShiny: Long? = null
    private var hunter: AutoHunter? = null
    private var gameReady = false
    private var currentFrameSpeed = 1
    private var pendingCheats: List<String>? = null

    private val handler =
        object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                try {
                    handle(msg)
                } catch (e: Throwable) {
                    Timber.e(e, "Clone: error handling message ${msg.what}")
                    if (msg.what == CloneProtocol.MSG_START) sendError(msg.replyTo, e)
                }
            }
        }

    private val messenger = Messenger(handler)

    override fun onCreate() {
        super.onCreate()
        installCrashRecorder()
        registry.currentState = Lifecycle.State.CREATED
    }

    /** Se este processo travar, grava o erro num arquivo para a tela principal mostrar. */
    private fun installCrashRecorder() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val dir = File(cacheDir, "slime_clones").apply { mkdirs() }
                File(dir, "crash_${javaClass.simpleName}.txt").writeText(
                    "${error.javaClass.simpleName}: ${error.message}\n${android.util.Log.getStackTraceString(error)}",
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        runCatching { registry.currentState = Lifecycle.State.DESTROYED }
        runCatching { viewHost?.release() }
        viewHost = null
        retroView = null
        super.onDestroy()
        // O estado nativo do LibretroDroid é global no processo: matar o processo
        // garante que a próxima cópia comece limpa.
        Process.killProcess(Process.myPid())
    }

    private fun handle(msg: Message) {
        when (msg.what) {
            CloneProtocol.MSG_START -> start(msg.data, msg.replyTo)
            CloneProtocol.MSG_KEY -> {
                val port = msg.data?.getInt(CloneProtocol.KEY_PORT) ?: 0
                retroView?.sendKeyEvent(msg.arg1, msg.arg2, port)
            }
            CloneProtocol.MSG_MOTION -> {
                val b = msg.data ?: return
                retroView?.sendMotionEvent(
                    b.getInt(CloneProtocol.KEY_SOURCE),
                    b.getFloat(CloneProtocol.KEY_X),
                    b.getFloat(CloneProtocol.KEY_Y),
                    b.getInt(CloneProtocol.KEY_PORT),
                )
            }
            CloneProtocol.MSG_RESIZE -> {
                if (msg.arg1 > 0 && msg.arg2 > 0) viewHost?.relayout(msg.arg1, msg.arg2)
            }
            CloneProtocol.MSG_PAUSE -> {
                hostPaused = true
                if (registry.currentState.isAtLeast(Lifecycle.State.CREATED)) {
                    registry.currentState = Lifecycle.State.STARTED
                }
            }
            CloneProtocol.MSG_RESUME -> {
                hostPaused = false
                if (retroView != null && !desyncInProgress) {
                    registry.currentState = Lifecycle.State.RESUMED
                }
            }
            CloneProtocol.MSG_FRAME_SPEED -> {
                currentFrameSpeed = msg.arg1.coerceAtLeast(1)
                retroView?.frameSpeed = currentFrameSpeed
            }
            CloneProtocol.MSG_RESET -> retroView?.reset()
            CloneProtocol.MSG_REQUEST_STATE -> {
                val path = msg.data?.getString(CloneProtocol.KEY_STATE_PATH) ?: return
                val view = retroView ?: return
                val replyTo = msg.replyTo ?: hostMessenger
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { File(path).writeBytes(view.serializeState()) }
                    runCatching { replyTo?.send(Message.obtain(null, CloneProtocol.MSG_STATE_SAVED)) }
                }
            }
            CloneProtocol.MSG_LOAD_STATE -> {
                val path = msg.data?.getString(CloneProtocol.KEY_STATE_PATH) ?: return
                val desync = msg.data?.getBoolean(CloneProtocol.KEY_DESYNC) ?: false
                val view = retroView ?: return
                alertedShiny = null
                lifecycleScope.launch { loadState(view, path, desync) }
            }
            CloneProtocol.MSG_AUTO_START -> {
                // Lê TUDO da mensagem agora: depois que handleMessage termina, o Android recicla
                // a Message e msg.data volta vazio (o modo virava "Inicial" e a cópia resetava).
                val startData = msg.data ?: return
                val path = startData.getString(CloneProtocol.KEY_STATE_PATH) ?: return
                val sramPath = startData.getString(CloneProtocol.KEY_SRAM_PATH)
                val shinyPath = startData.getString(CloneProtocol.KEY_SHINY_PATH)
                val mode = HuntMode.values().getOrElse(startData.getInt(CloneProtocol.KEY_HUNT_MODE, 0)) { HuntMode.STARTER }
                val targetSpecies = startData.getInt(CloneProtocol.KEY_TARGET_SPECIES, 0).takeIf { it > 0 }
                val water =
                    if (startData.containsKey(CloneProtocol.KEY_WATER_DX)) {
                        startData.getInt(CloneProtocol.KEY_WATER_DX) to startData.getInt(CloneProtocol.KEY_WATER_DY)
                    } else {
                        null
                    }
                val grassBox = startData.getInt(CloneProtocol.KEY_BOX_DX, 1) to startData.getInt(CloneProtocol.KEY_BOX_DY, 1)
                val encounterMask =
                    startData.getByteArray(CloneProtocol.KEY_MASK)?.let { bytes ->
                        com.swordfish.lemuroid.app.shared.game.autohunt.EncounterMask(
                            startData.getLong(CloneProtocol.KEY_MASK_PTR),
                            startData.getInt(CloneProtocol.KEY_MASK_W),
                            startData.getInt(CloneProtocol.KEY_MASK_H),
                            bytes,
                        )
                    }
                val view = retroView ?: return
                hunter?.stop()
                lifecycleScope.launch {
                    val file = File(path)
                    val base = withContext(Dispatchers.IO) { file.takeIf { it.exists() }?.readBytes().also { file.delete() } }
                    if (base == null) return@launch
                    // Mesmo save DO JOGO da tela principal (o reset carrega o save do cartucho).
                    if (sramPath != null) {
                        withContext(Dispatchers.IO) {
                            val sramFile = File(sramPath)
                            if (sramFile.exists()) {
                                runCatching { view.unserializeSRAM(sramFile.readBytes()) }
                                sramFile.delete()
                            }
                        }
                    }
                    alertedShiny = null
                    // Grama/pesca: começa do mesmo ponto da tela principal (sem reset).
                    if (!mode.isReset) {
                        withContext(Dispatchers.IO) { runCatching { view.unserializeState(base) } }
                    }
                    hunter =
                        AutoHunter(
                            view = view,
                            baselineState = base,
                            isPaused = { hostPaused || desyncInProgress },
                            onAttempt = { n -> sendToHost(Message.obtain(null, CloneProtocol.MSG_AUTO_ATTEMPTS, n, 0)) },
                            onShiny = { key ->
                                alertedShiny = key
                                // PRIMEIRO grava o estado do shiny em arquivo; só depois avisa a principal.
                                lifecycleScope.launch {
                                    val saved =
                                        if (shinyPath == null) {
                                            false
                                        } else {
                                            withContext(Dispatchers.IO) {
                                                val bytes = runCatching { view.serializeState() }.getOrNull()
                                                bytes != null && bytes.isNotEmpty() &&
                                                    com.swordfish.lemuroid.app.shared.stats.SlimeShinyVault.write(File(shinyPath), bytes)
                                            }
                                        }
                                    sendToHost(
                                        Message.obtain(null, CloneProtocol.MSG_SHINY).apply {
                                            data =
                                                Bundle().apply {
                                                    putLong(CloneProtocol.KEY_SHINY_KEY, key)
                                                    if (saved) putString(CloneProtocol.KEY_SHINY_PATH, shinyPath)
                                                    hunter?.foundShinyName?.let { putString(CloneProtocol.KEY_SHINY_NAME, it) }
                                                }
                                        },
                                    )
                                }
                            },
                            onUnsupported = { sendToHost(Message.obtain(null, CloneProtocol.MSG_AUTO_UNSUPPORTED)) },
                            targetSpecies = targetSpecies,
                            onIgnoredShiny = { name ->
                                sendToHost(
                                    Message.obtain(null, CloneProtocol.MSG_IGNORED_SHINY).apply {
                                        data = Bundle().apply { putString(CloneProtocol.KEY_SHINY_NAME, name) }
                                    },
                                )
                            },
                            mode = mode,
                            frameSpeed = { currentFrameSpeed },
                            waterDirection = water,
                            grassBox = grassBox,
                            encounterMask = encounterMask,
                        ).also { it.start(lifecycleScope) }
                }
            }
            CloneProtocol.MSG_SET_CHEATS -> {
                val codes = msg.data?.getStringArrayList(CloneProtocol.KEY_CHEATS) ?: arrayListOf()
                val view = retroView
                if (view != null && gameReady) view.applySlimeCheats(codes) else pendingCheats = codes
            }
            CloneProtocol.MSG_AUTO_STOP -> {
                hunter?.stop()
                hunter = null
            }
            CloneProtocol.MSG_ACK_SHINY -> {
                alertedShiny?.let { shinyDetector.acknowledge(it) }
                alertedShiny = null
            }
        }
    }

    private fun start(
        b: Bundle,
        replyTo: Messenger?,
    ) {
        if (retroView != null) return
        hostMessenger = replyTo

        val displayId = b.getInt(CloneProtocol.KEY_DISPLAY_ID)
        val hostToken = b.getBinder(CloneProtocol.KEY_HOST_TOKEN)
        val width = b.getInt(CloneProtocol.KEY_WIDTH)
        val height = b.getInt(CloneProtocol.KEY_HEIGHT)

        val display = getSystemService(DisplayManager::class.java).getDisplay(displayId)
        val displayContext = createDisplayContext(display)

        val viewData =
            GLRetroViewData(displayContext).apply {
                coreFilePath = b.getString(CloneProtocol.KEY_CORE_PATH)
                gameFilePath = b.getString(CloneProtocol.KEY_GAME_PATH)

                val virtualPaths = b.getStringArrayList(CloneProtocol.KEY_VIRTUAL_PATHS)
                @Suppress("DEPRECATION")
                val virtualFds = b.getParcelableArrayList<ParcelFileDescriptor>(CloneProtocol.KEY_VIRTUAL_FDS)
                if (virtualPaths != null && virtualFds != null) {
                    gameVirtualFiles = virtualPaths.zip(virtualFds).map { VirtualFile(it.first, it.second) }
                }

                systemDirectory = b.getString(CloneProtocol.KEY_SYSTEM_DIR) ?: systemDirectory
                savesDirectory = b.getString(CloneProtocol.KEY_SAVES_DIR) ?: savesDirectory

                val keys = b.getStringArray(CloneProtocol.KEY_VARIABLE_KEYS) ?: emptyArray()
                val values = b.getStringArray(CloneProtocol.KEY_VARIABLE_VALUES) ?: emptyArray()
                variables = keys.zip(values).map { Variable(it.first, it.second) }.toTypedArray()

                saveRAMState =
                    b.getString(CloneProtocol.KEY_SRAM_PATH)
                        ?.let { File(it) }
                        ?.takeIf { it.exists() }
                        ?.readBytes()

                preferLowLatencyAudio = false
                rumbleEventsEnabled = false
                enableMicrophone = false
                skipDuplicateFrames = b.getBoolean(CloneProtocol.KEY_SKIP_DUPLICATE_FRAMES)
            }

        val view =
            GLRetroView(displayContext, viewData).apply {
                isFocusable = false
                isFocusableInTouchMode = false
            }

        // ON_CREATE -> LibretroDroid.create(). O áudio só pode ser desligado depois disso.
        registry.addObserver(view)
        view.audioEnabled = false
        retroView = view
        // Mesmos cheats da tela principal (aplicados depois do primeiro frame).
        pendingCheats = b.getStringArrayList(CloneProtocol.KEY_CHEATS)

        val host = SurfaceControlViewHost(displayContext, display, hostToken)
        host.setView(view, width.coerceAtLeast(1), height.coerceAtLeast(1))
        viewHost = host

        val reply =
            Message.obtain(null, CloneProtocol.MSG_SURFACE_PACKAGE).apply {
                this.data = Bundle().apply { putParcelable(CloneProtocol.KEY_SURFACE_PACKAGE, host.surfacePackage) }
            }
        try {
            replyTo?.send(reply)
        } catch (e: RemoteException) {
            Timber.e(e, "Clone: host is gone")
        }

        registry.currentState = Lifecycle.State.RESUMED

        val statePath = b.getString(CloneProtocol.KEY_STATE_PATH)
        val frameSpeed = b.getInt(CloneProtocol.KEY_FRAME_SPEED, 1)
        lifecycleScope.launch { loadStateAndDesync(view, statePath, frameSpeed) }
    }

    /**
     * Carrega o mesmo save state da tela principal e depois segura a cópia por
     * um tempo aleatório. Sem isso as 4 telas ficariam idênticas frame a frame
     * e o RNG daria o MESMO Pokémon em todas — inútil para shiny hunt.
     */
    private suspend fun loadStateAndDesync(
        view: GLRetroView,
        statePath: String?,
        frameSpeed: Int,
    ) {
        view.getGLRetroEvents()
            .filterIsInstance<GLRetroView.GLRetroEvents.FrameRendered>()
            .first()

        gameReady = true
        pendingCheats?.takeIf { it.isNotEmpty() }?.let { view.applySlimeCheats(it) }
        pendingCheats = null

        currentFrameSpeed = frameSpeed.coerceAtLeast(1)
        view.frameSpeed = currentFrameSpeed
        if (statePath != null) loadState(view, statePath, desync = true)
        lifecycleScope.launch { shinyLoop(view) }
    }

    private suspend fun loadState(
        view: GLRetroView,
        path: String,
        desync: Boolean,
    ) {
        val ok =
            withContext(Dispatchers.IO) {
                val file = File(path)
                if (!file.exists()) return@withContext false
                val bytes = file.readBytes()
                file.delete()
                view.unserializeState(bytes)
            }
        Timber.i("Clone: state loaded=$ok desync=$desync")
        if (!desync) return

        desyncInProgress = true
        registry.currentState = Lifecycle.State.STARTED
        delay(Random.nextLong(DESYNC_MIN_MS, DESYNC_MAX_MS))
        desyncInProgress = false
        if (!hostPaused) registry.currentState = Lifecycle.State.RESUMED
    }

    /** Olha a memória do jogo a cada ~0,7 s procurando um shiny novo. */
    private suspend fun shinyLoop(view: GLRetroView) {
        var supportedChecked = false
        while (retroView === view) {
            delay(SHINY_SCAN_MS)
            // Durante o Auto Hunt quem decide é o próprio robô (senão ele recarregaria o estado do shiny).
            if (hostPaused || desyncInProgress || hunter?.isRunning == true) continue
            val state = withContext(Dispatchers.IO) { runCatching { view.serializeState() }.getOrNull() } ?: continue
            if (!supportedChecked) {
                supportedChecked = true
                if (!shinyDetector.isSupported(state)) {
                    Timber.i("Clone: shiny detection not supported for this game")
                    return
                }
            }
            val hit = shinyDetector.scan(state) ?: continue
            if (alertedShiny == hit.key) continue
            alertedShiny = hit.key
            val msg =
                Message.obtain(null, CloneProtocol.MSG_SHINY).apply {
                    data = Bundle().apply { putLong(CloneProtocol.KEY_SHINY_KEY, hit.key) }
                }
            runCatching { hostMessenger?.send(msg) }
        }
    }

    private fun sendToHost(msg: Message) {
        runCatching { hostMessenger?.send(msg) }
    }

    private fun sendError(
        replyTo: Messenger?,
        error: Throwable,
    ) {
        val msg =
            Message.obtain(null, CloneProtocol.MSG_ERROR).apply {
                data = Bundle().apply { putString(CloneProtocol.KEY_ERROR, "${error.javaClass.simpleName}: ${error.message}".take(160)) }
            }
        runCatching { replyTo?.send(msg) }
    }

    companion object {
        private const val DESYNC_MIN_MS = 150L
        private const val DESYNC_MAX_MS = 1200L
        private const val SHINY_SCAN_MS = 700L
    }
}

@RequiresApi(Build.VERSION_CODES.R)
class CloneService1 : CloneService()

@RequiresApi(Build.VERSION_CODES.R)
class CloneService2 : CloneService()

@RequiresApi(Build.VERSION_CODES.R)
class CloneService3 : CloneService()

@RequiresApi(Build.VERSION_CODES.R)
class CloneService4 : CloneService()
