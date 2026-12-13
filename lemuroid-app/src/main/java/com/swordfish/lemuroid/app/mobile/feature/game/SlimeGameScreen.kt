package com.swordfish.lemuroid.app.mobile.feature.game

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterIsInstance
import android.content.Context
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.font.FontFamily
import com.swordfish.lemuroid.app.shared.game.cheats.CheatCodes
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.swordfish.lemuroid.app.shared.game.BaseGameScreenViewModel
import com.swordfish.lemuroid.app.shared.game.clone.CloneProtocol
import com.swordfish.lemuroid.app.shared.settings.HapticFeedbackMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Slime droid: tela de jogo para GB / GBC / GBA no estilo do My Boy!
 * - jogo em cima, controles de contorno cinza embaixo (retrato) ou nas laterais (paisagem)
 * - >> fast forward (toque liga/desliga, segure para escolher a velocidade)
 * - SAVE / LOAD de estado, COPIAR tela (até 4), fechar cópias
 * - tocar numa tela piscando = parar o alerta de shiny; segurar uma cópia = ela vira a principal
 */
@Composable
fun SlimeGameScreen(viewModel: BaseGameScreenViewModel) {
    // Sem fundo próprio: a GLRetroView (SurfaceView) fica por trás e já pinta o preto.
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current

        val screenW = constraints.maxWidth.toFloat()
        val screenH = constraints.maxHeight.toFloat()
        val isLandscape = screenW > screenH

        LaunchedEffect(isLandscape) {
            viewModel.onScreenOrientationChanged(
                if (isLandscape) {
                    com.swordfish.touchinput.radial.settings.TouchControllerSettingsManager.Orientation.LANDSCAPE
                } else {
                    com.swordfish.touchinput.radial.settings.TouchControllerSettingsManager.Orientation.PORTRAIT
                },
            )
        }

        val topInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout)
        val insetTop = topInsets.getTop(density).toFloat()
        val insetBottom = WindowInsets.navigationBars.getBottom(density).toFloat()

        // Slime droid: modo de tela (girar e tamanho da imagem), escolhido no menu.
        var screenMode by remember { mutableStateOf(SlimePadSettings.readScreenMode(context)) }
        var appearance by remember { mutableStateOf(SlimeAppearance.read(context)) }
        var bgVersion by remember { mutableStateOf(0) }
        SlimeAppearanceEffects(viewModel, appearance)
        LaunchedEffect(screenMode.orientation) {
            context.findActivity()?.requestedOrientation = screenMode.orientation.androidValue
        }

        // Tamanho real da tela do console e proporção (altura / largura).
        val nativeW = if (viewModel.isGba()) 240f else 160f
        val nativeH = if (viewModel.isGba()) 160f else 144f
        val aspect = nativeH / nativeW

        val fullRect: Rect
        val controlRect: Rect
        if (!isLandscape) {
            if (screenMode.scaling == SlimeScaling.INTEGER) {
                val k = floor(screenW / nativeW).coerceAtLeast(1f)
                val w = nativeW * k
                val left = (screenW - w) / 2f
                fullRect = Rect(left, insetTop, left + w, insetTop + nativeH * k)
            } else {
                fullRect = Rect(0f, insetTop, screenW, insetTop + screenW * aspect)
            }
            controlRect = Rect(0f, fullRect.bottom, screenW, screenH - insetBottom)
        } else {
            var gameW: Float
            var gameH: Float
            when (screenMode.scaling) {
                SlimeScaling.STRETCH -> {
                    gameW = screenW
                    gameH = screenH
                }
                SlimeScaling.INTEGER -> {
                    val k = min(floor(screenW / nativeW), floor(screenH / nativeH)).coerceAtLeast(1f)
                    gameW = nativeW * k
                    gameH = nativeH * k
                }
                SlimeScaling.ORIGINAL, SlimeScaling.ZOOM -> {
                    gameH = screenH
                    gameW = gameH / aspect
                    if (gameW > screenW) {
                        gameW = screenW
                        gameH = gameW * aspect
                    }
                }
            }
            val left = (screenW - gameW) / 2f
            val top = (screenH - gameH) / 2f
            fullRect = Rect(left, top, left + gameW, top + gameH)
            controlRect = Rect(0f, 0f, screenW, screenH)
        }
        // fullRect pode passar da tela (Zoom); o resto da tela usa só a parte visível.
        val gameRect = fullRect.intersect(Rect(0f, 0f, screenW, screenH))

        // Slime droid: editor de botões (menu → Editar controles)
        val editing = viewModel.isEditControlShown().collectAsState(false).value
        val padKey = SlimePadSettings.padKey(isLandscape, viewModel.isGba())
        var padCustom by remember(padKey) { mutableStateOf(SlimePadSettings.readPad(context, padKey)) }
        var selectedGroup by remember { mutableStateOf<String?>(null) }

        val cloneSlots = viewModel.getCloneSlots().collectAsState().value
        val shinyScreens = viewModel.getShinyScreens().collectAsState().value
        val fastForward = viewModel.isFastForwardActive().collectAsState().value
        val ffSpeed = viewModel.getFastForwardSpeed().collectAsState().value
        val gamepadOff = viewModel.isTouchControllerVisible().collectAsState(true).value
        // Controle físico ligado: botões escondidos; tocou na tela, aparecem; apertou o controle, somem de novo.
        var touchReveal by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { viewModel.getGamepadActivity().collect { touchReveal = false } }
        LaunchedEffect(gamepadOff) { if (gamepadOff) touchReveal = false }
        val touchVisible = gamepadOff || touchReveal
        val hapticMode = viewModel.getTouchHapticFeedbackMode().collectAsState(HapticFeedbackMode.NONE).value

        // Com cópias: grade 2x2 e a principal no quadrante de cima/esquerda.
        val mainCell = if (cloneSlots.isEmpty()) gameRect else quadrant(gameRect, 0, slimeGridCols(cloneSlots))

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewModel.createRetroView(context, lifecycle) },
        )

        // Slime droid: fundo atrás dos botões e moldura em volta do jogo.
        SlimeBackdrop(appearance, gameRect, bgVersion)

        // Tela cheia de verdade: desenha o mapa que existe à esquerda e à direita da tela do GBA.
        if (isLandscape && screenMode.scaling == SlimeScaling.ZOOM && cloneSlots.isEmpty() && viewModel.isGba()) {
            SlimeWideOverlay(gameRect = gameRect, screenW = screenW)
        }

        val viewCell = if (cloneSlots.isEmpty()) fullRect else mainCell
        LaunchedEffect(viewCell, screenW, screenH) {
            val gameView = viewModel.retroGameView.retroGameViewFlow()
            gameView.viewport =
                RectF(
                    viewCell.left / screenW,
                    viewCell.top / screenH,
                    viewCell.right / screenW,
                    viewCell.bottom / screenH,
                )
        }

        if (cloneSlots.isNotEmpty()) {
            with(density) {
                Box(
                    modifier =
                        Modifier
                            .offset { IntOffset(gameRect.left.roundToInt(), gameRect.top.roundToInt()) }
                            .size(gameRect.width.toDp(), gameRect.height.toDp()),
                ) {
                    CloneGrid(viewModel, cloneSlots)
                }
            }
        }

        // Avisos das cópias (caiu, reabrindo, motivo do erro).
        LaunchedEffect(Unit) {
            viewModel.getCloneEvents().collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        }

        // Vibra forte quando aparece um shiny novo em qualquer tela.
        val previousShiny = remember { mutableStateOf(emptySet<Int>()) }
        LaunchedEffect(shinyScreens) {
            if ((shinyScreens - previousShiny.value).isNotEmpty()) vibrateShiny(context)
            previousShiny.value = shinyScreens
        }

        var showSpeedDialog by remember { mutableStateOf(false) }
        var showAutoDialog by remember { mutableStateOf(false) }
        var showCheats by remember { mutableStateOf(false) }
        var showCompanion by remember { mutableStateOf(false) }
        var bugShots by remember { mutableStateOf<BugShots?>(null) }
        val bugScope = rememberCoroutineScope()
        val autoHunt = viewModel.getAutoHunt().collectAsState().value

        // Fim do Auto Hunt: mostra com quantos encontros saiu e deixa escolher se zera o contador.
        var shinyCountDialog by remember { mutableStateOf<Pair<Int, com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode>?>(null) }
        LaunchedEffect(autoHunt.foundOnScreen) {
            if (autoHunt.foundOnScreen == null) return@LaunchedEffect
            shinyCountDialog = autoHunt.total to autoHunt.mode
        }
        shinyCountDialog?.let { (total, mode) ->
            val what = if (mode.isReset) "resets" else "encontros"
            AlertDialog(
                onDismissRequest = { shinyCountDialog = null },
                title = { Text("✨ SHINY!") },
                text = {
                    Text(
                        "$total $what até o shiny.\n\n" +
                            "O contador fica guardado. Quer zerar agora para começar uma caçada nova?",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.resetHuntCount(mode)
                        shinyCountDialog = null
                        Toast.makeText(context, "Contador zerado", Toast.LENGTH_SHORT).show()
                    }) { Text("Zerar contador") }
                },
                dismissButton = { TextButton(onClick = { shinyCountDialog = null }) { Text("Manter") } },
            )
        }
        LaunchedEffect(autoHunt.unsupported) {
            if (autoHunt.unsupported) {
                Toast.makeText(
                    context,
                    autoHunt.unsupportedReason ?: "Auto Hunt só funciona em Pokémon de GBA da 3ª geração",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }

        SlimePad(
            viewModel = viewModel,
            landscape = isLandscape,
            gameRect = gameRect,
            controlRect = controlRect,
            cloneSlots = cloneSlots,
            shinyScreens = shinyScreens,
            fastForward = fastForward,
            padVisible = touchVisible,
            onRevealTouch = { touchReveal = true },
            hasShoulders = viewModel.isGba(),
            haptics = hapticMode != HapticFeedbackMode.NONE,
            onFastForwardLongPress = { showSpeedDialog = true },
            autoHunting = autoHunt.active,
            autoAttempts = autoHunt.attempts,
            autoTotal = autoHunt.total,
            autoStartedAtMs = autoHunt.startedAtMs,
            autoMode = autoHunt.mode,
            custom = padCustom,
            appearance = appearance,
            editing = editing,
            selectedGroup = selectedGroup,
            onSelectGroup = { selectedGroup = it },
            onCustomChange = { padCustom = it },
            onCheatsPressed = { showCheats = true },
            onInfoPressed = { showCompanion = true },
            onBugPressed = {
                if (bugShots == null) {
                    bugScope.launch { bugShots = captureBugShots(context, viewModel) }
                }
            },
            onAutoLongPress = { if (!autoHunt.active) showAutoDialog = true },
            onAutoPressed = {
                if (autoHunt.active) {
                    viewModel.stopAutoHunt()
                    Toast.makeText(context, "Auto Hunt parado", Toast.LENGTH_SHORT).show()
                } else {
                    showAutoDialog = true
                }
            },
        )

        // Controle físico: R3 abre o menu do AUTO; avisa quando um controle conecta.
        LaunchedEffect(Unit) {
            viewModel.getAutoDialogRequests().collect { showAutoDialog = true }
        }
        LaunchedEffect(Unit) {
            var known: Set<String>? = null
            viewModel.getEnabledGamepads().collect { devices ->
                val names = devices.map { it.name }.toSet()
                val prev = known
                if (prev != null) {
                    (names - prev).forEach { name ->
                        Toast.makeText(
                            context,
                            "🎮 $name conectado e configurado!\nL2 = LOAD · R2 = SAVE · L3 = acelerar · R3 = AUTO",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
                known = names
            }
        }

        // Guardando o shiny (trazer tela, backup, salvar no jogo)
        LaunchedEffect(Unit) {
            viewModel.getSlimeMessages().collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        }
        // Shiny guardado nos dois saves: fecha o app (o fechamento normal ainda grava o save do jogo).
        LaunchedEffect(Unit) {
            viewModel.getCloseAppRequests().collect {
                var ctx: Context? = context
                while (ctx is android.content.ContextWrapper && ctx !is android.app.Activity) ctx = ctx.baseContext
                (ctx as? android.app.Activity)?.finishAffinity()
            }
        }
        val secureStatus = viewModel.getShinySecureStatus().collectAsState().value
        if (secureStatus != null) {
            with(density) {
                Box(
                    modifier =
                        Modifier
                            .offset { IntOffset(0, (gameRect.top + 8.dp.toPx()).roundToInt()) }
                            .fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Text(
                        text = secureStatus,
                        color = Color.White,
                        modifier =
                            Modifier
                                .background(Color(0xE6FF8F00), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        if (showCheats) {
            CheatsDialog(viewModel, onDismiss = { showCheats = false })
        }

        bugShots?.let { shots ->
            SlimeBugDialog(viewModel, shots, onDismiss = { bugShots = null })
        }
        if (showCompanion) {
            SlimeCompanionPanel(viewModel, onDismiss = { showCompanion = false })
        }

        if (editing) {
            PadEditorPanel(
                custom = padCustom,
                selectedGroup = selectedGroup,
                landscape = isLandscape,
                topPx = if (isLandscape) insetTop else gameRect.top,
                onChange = { padCustom = it },
                onReset = {
                    padCustom = PadCustom()
                    selectedGroup = null
                },
                onDone = {
                    SlimePadSettings.savePad(context, padKey, padCustom)
                    selectedGroup = null
                    viewModel.showEditControls(false)
                    Toast.makeText(context, "Controles salvos", Toast.LENGTH_SHORT).show()
                },
            )
        }

        // Menu ≡ → Controle físico: mapear
        val showGamepad = viewModel.isGamepadDialogShown().collectAsState().value
        if (showGamepad) {
            val pads = viewModel.getEnabledGamepads().collectAsState(emptyList()).value
            var wizardFor by remember { mutableStateOf<android.view.InputDevice?>(null) }
            val wizardDevice = wizardFor
            if (wizardDevice != null) {
                com.swordfish.lemuroid.app.mobile.shared.compose.ui.SlimeMappingWizard(
                    device = wizardDevice,
                    onDone = { mapping ->
                        viewModel.applyGamepadWizard(wizardDevice, mapping)
                        wizardFor = null
                        viewModel.showGamepadDialog(false)
                        Toast.makeText(context, "🎮 Controle mapeado!", Toast.LENGTH_SHORT).show()
                    },
                    onCancel = { wizardFor = null },
                )
            } else {
                GamepadMapDialog(
                    pads = pads,
                    onWizard = { wizardFor = it },
                    onByPosition = {
                        viewModel.autoMapByPosition(it)
                        Toast.makeText(context, "Mapeado pela posição (direita = A, baixo = B)", Toast.LENGTH_SHORT).show()
                    },
                    onByLabel = {
                        viewModel.autoMapByLabel(it)
                        Toast.makeText(context, "Mapeado pelo nome dos botões", Toast.LENGTH_SHORT).show()
                    },
                    onDismiss = { viewModel.showGamepadDialog(false) },
                )
            }
        }

        val showAppearance = viewModel.isAppearanceDialogShown().collectAsState().value
        if (showAppearance) {
            SlimeAppearanceDialog(
                current = appearance,
                onChange = {
                    appearance = it
                    SlimeAppearance.save(context, it)
                },
                onImagePicked = { bgVersion++ },
                onDismiss = { viewModel.showAppearanceDialog(false) },
            )
        }

        val showScreenMode = viewModel.isScreenModeDialogShown().collectAsState().value
        if (showScreenMode) {
            ScreenModeDialog(
                current = screenMode,
                onChange = {
                    screenMode = it
                    SlimePadSettings.saveScreenMode(context, it)
                },
                onDismiss = { viewModel.showScreenModeDialog(false) },
            )
        }

        if (showAutoDialog) {
            val dialogScope = rememberCoroutineScope()
            var targetName by remember { mutableStateOf(viewModel.getHuntTarget()?.name) }
            AutoModeDialog(
                targetName = targetName,
                onTargetFromBattle = {
                    dialogScope.launch {
                        val name = viewModel.targetBattleMon()
                        if (name == null) {
                            Toast.makeText(
                                context,
                                "Entre numa batalha com o Pokémon que você quer e aperte de novo",
                                Toast.LENGTH_LONG,
                            ).show()
                        } else {
                            targetName = name
                            Toast.makeText(context, "🎯 Alvo: $name", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                onClearTarget = {
                    viewModel.clearHuntTarget()
                    targetName = null
                    Toast.makeText(context, "Alvo removido: vale qualquer shiny", Toast.LENGTH_SHORT).show()
                },
                onEditCount = { mode, value -> viewModel.setHuntCount(mode, value) },
                countOf = { viewModel.huntCount(it) },
                foundOf = { viewModel.huntFoundAt(it) },
                onResetCount = { viewModel.resetHuntCount(it) },
                onTestSave = {
                    showAutoDialog = false
                    viewModel.testShinySave()
                },
                onDismiss = { showAutoDialog = false },
                onStart = { mode, water, box ->
                    showAutoDialog = false
                    if (!viewModel.startAutoHunt(mode, water, box)) {
                        Toast.makeText(context, "Espere o jogo carregar", Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }

        // Slime droid: até o primeiro frame do jogo, mostra a capa + créditos.
        var gameStarted by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            viewModel.retroGameView.retroGameViewFlow()
                .getGLRetroEvents()
                .filterIsInstance<com.swordfish.libretrodroid.GLRetroView.GLRetroEvents.FrameRendered>()
                .first()
            delay(400)
            gameStarted = true
        }
        val isLoading = viewModel.loadingState.collectAsState(true).value
        if (!gameStarted) {
            com.swordfish.lemuroid.app.mobile.shared.compose.ui.SlimeGameLoading(viewModel.slimeGame)
        } else if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
    }
}

/** 2 colunas até 4 telas; 3 colunas quando a 5ª tela (slot 4) existe. Sempre 2 linhas. */
internal fun slimeGridCols(slots: List<Int>): Int = if ((slots.maxOrNull() ?: 0) >= 4) 3 else 2

private fun quadrant(
    r: Rect,
    index: Int,
    cols: Int,
): Rect {
    val w = r.width / cols
    val h = r.height / 2f
    val col = index % cols
    val row = index / cols
    return Rect(r.left + col * w, r.top + row * h, r.left + (col + 1) * w, r.top + (row + 1) * h)
}

private fun vibrateShiny(context: Context) {
    val vibrator =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
    val pattern = longArrayOf(0, 300, 150, 300, 150, 600)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
    } else {
        @Suppress("DEPRECATION")
        vibrator.vibrate(pattern, -1)
    }
}

@Composable
private fun FastForwardSpeedDialog(
    current: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Velocidade do fast forward") },
        text = {
            Column {
                (2..BaseGameScreenViewModel.MAX_FF_SPEED).forEach { speed ->
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(speed) }
                                .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = speed == current, onClick = { onSelect(speed) })
                        Text("${speed}x")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )
}

// ---------------------------------------------------------------------------------------------
// Pad estilo My Boy
// ---------------------------------------------------------------------------------------------

private enum class Shape { ROUND_SQUARE, CIRCLE, PILL, SHOULDER_L, SHOULDER_R }

private enum class Icon { NONE, UP, DOWN, LEFT, RIGHT, FAST_FORWARD, MENU, LOAD, SAVE, COPY, CLOSE, AUTO, CHEAT, INFO, BUG }

private sealed class PadAction {
    data class Key(val keyCode: Int) : PadAction()

    object Dpad : PadAction()

    object FastForward : PadAction()

    object Menu : PadAction()

    object Save : PadAction()

    object Load : PadAction()

    object Copy : PadAction()

    object CloseCopies : PadAction()

    object Auto : PadAction()

    object Cheats : PadAction()

    object Info : PadAction()

    object Bug : PadAction()
}

private data class PadElement(
    val id: String,
    val cx: Float,
    val cy: Float,
    val w: Float,
    val h: Float,
    val shape: Shape,
    val icon: Icon = Icon.NONE,
    val label: String? = null,
    val caption: String? = null,
    val action: PadAction,
    val scale: Float = 1f,
)

private class PadLayout(
    val designW: Float,
    val designH: Float,
    val elements: List<PadElement>,
    val dpadCx: Float,
    val dpadCy: Float,
    val dpadRadius: Float,
    val bottomAligned: Boolean,
)

/** Medidas tiradas da tela do My Boy (1080 px de largura) e convertidas em "unidades de desenho". */
private fun buildPadLayout(
    landscape: Boolean,
    hasShoulders: Boolean,
): PadLayout {
    val e = mutableListOf<PadElement>()
    fun add(el: PadElement) = e.add(el)

    if (!landscape) {
        // Área de controles em retrato: 1080 x 1585
        add(PadElement("save", 110f, 200f, 130f, 115f, Shape.ROUND_SQUARE, Icon.SAVE, caption = "SAVE", action = PadAction.Save))
        add(PadElement("load", 270f, 200f, 130f, 115f, Shape.ROUND_SQUARE, Icon.LOAD, caption = "LOAD", action = PadAction.Load))
        add(PadElement("ff", 365f, 400f, 125f, 125f, Shape.ROUND_SQUARE, Icon.FAST_FORWARD, action = PadAction.FastForward))
        add(PadElement("cheats", 810f, 400f, 130f, 115f, Shape.ROUND_SQUARE, Icon.CHEAT, caption = "CHEATS", action = PadAction.Cheats))
        add(PadElement("info", 587f, 400f, 130f, 115f, Shape.ROUND_SQUARE, Icon.INFO, caption = "INFO", action = PadAction.Info))
        add(PadElement("bug", 130f, 400f, 120f, 105f, Shape.ROUND_SQUARE, Icon.BUG, caption = "BUG", action = PadAction.Bug))
        add(PadElement("auto", 540f, 200f, 150f, 115f, Shape.ROUND_SQUARE, Icon.AUTO, caption = "AUTO", action = PadAction.Auto))
        add(PadElement("close", 810f, 200f, 120f, 115f, Shape.ROUND_SQUARE, Icon.CLOSE, caption = "FECHAR", action = PadAction.CloseCopies))
        add(PadElement("copy", 965f, 200f, 130f, 115f, Shape.ROUND_SQUARE, Icon.COPY, caption = "COPIAR", action = PadAction.Copy))
        if (hasShoulders) {
            add(PadElement("l", 133f, 590f, 205f, 100f, Shape.SHOULDER_L, label = "L", action = PadAction.Key(KeyEvent.KEYCODE_BUTTON_L1)))
            add(PadElement("r", 915f, 590f, 205f, 100f, Shape.SHOULDER_R, label = "R", action = PadAction.Key(KeyEvent.KEYCODE_BUTTON_R1)))
        }
        add(PadElement("menu", 537f, 598f, 95f, 95f, Shape.ROUND_SQUARE, Icon.MENU, action = PadAction.Menu))
        add(PadElement("select", 717f, 840f, 125f, 55f, Shape.PILL, action = PadAction.Key(KeyEvent.KEYCODE_BUTTON_SELECT)))
        add(PadElement("start", 902f, 840f, 125f, 55f, Shape.PILL, action = PadAction.Key(KeyEvent.KEYCODE_BUTTON_START)))
        addDpad(e, 243f, 1195f, 150f, 166f)
        add(PadElement("b", 641f, 1245f, 166f, 166f, Shape.CIRCLE, label = "B", action = PadAction.Key(KeyEvent.KEYCODE_BUTTON_B)))
        add(PadElement("a", 919f, 1245f, 166f, 166f, Shape.CIRCLE, label = "A", action = PadAction.Key(KeyEvent.KEYCODE_BUTTON_A)))
        return PadLayout(1080f, 1585f, e, 243f, 1195f, 260f, bottomAligned = true)
    }

    // Paisagem: tela inteira 2400 x 1080, controles nas laterais por cima do jogo
    if (hasShoulders) {
        add(PadElement("l", 150f, 90f, 230f, 100f, Shape.SHOULDER_L, label = "L", action = PadAction.Key(KeyEvent.KEYCODE_BUTTON_L1)))
        add(PadElement("r", 2250f, 90f, 230f, 100f, Shape.SHOULDER_R, label = "R", action = PadAction.Key(KeyEvent.KEYCODE_BUTTON_R1)))
    }
    add(PadElement("save", 110f, 270f, 120f, 105f, Shape.ROUND_SQUARE, Icon.SAVE, caption = "SAVE", action = PadAction.Save))
    add(PadElement("load", 255f, 270f, 120f, 105f, Shape.ROUND_SQUARE, Icon.LOAD, caption = "LOAD", action = PadAction.Load))
    add(PadElement("ff", 255f, 430f, 115f, 115f, Shape.ROUND_SQUARE, Icon.FAST_FORWARD, action = PadAction.FastForward))
    add(PadElement("cheats", 110f, 430f, 120f, 105f, Shape.ROUND_SQUARE, Icon.CHEAT, caption = "CHEATS", action = PadAction.Cheats))
    add(PadElement("info", 182f, 590f, 120f, 105f, Shape.ROUND_SQUARE, Icon.INFO, caption = "INFO", action = PadAction.Info))
    add(PadElement("close", 2145f, 270f, 120f, 105f, Shape.ROUND_SQUARE, Icon.CLOSE, caption = "FECHAR", action = PadAction.CloseCopies))
    add(PadElement("copy", 2290f, 270f, 120f, 105f, Shape.ROUND_SQUARE, Icon.COPY, caption = "COPIAR", action = PadAction.Copy))
    add(PadElement("menu", 2145f, 430f, 95f, 95f, Shape.ROUND_SQUARE, Icon.MENU, action = PadAction.Menu))
    add(PadElement("auto", 2290f, 430f, 120f, 105f, Shape.ROUND_SQUARE, Icon.AUTO, caption = "AUTO", action = PadAction.Auto))
    add(PadElement("bug", 2217f, 590f, 110f, 100f, Shape.ROUND_SQUARE, Icon.BUG, caption = "BUG", action = PadAction.Bug))
    add(PadElement("select", 1080f, 1030f, 120f, 50f, Shape.PILL, action = PadAction.Key(KeyEvent.KEYCODE_BUTTON_SELECT)))
    add(PadElement("start", 1320f, 1030f, 120f, 50f, Shape.PILL, action = PadAction.Key(KeyEvent.KEYCODE_BUTTON_START)))
    addDpad(e, 250f, 800f, 140f, 160f)
    add(PadElement("b", 2100f, 900f, 150f, 150f, Shape.CIRCLE, label = "B", action = PadAction.Key(KeyEvent.KEYCODE_BUTTON_B)))
    add(PadElement("a", 2280f, 760f, 150f, 150f, Shape.CIRCLE, label = "A", action = PadAction.Key(KeyEvent.KEYCODE_BUTTON_A)))
    return PadLayout(2400f, 1080f, e, 250f, 800f, 245f, bottomAligned = false)
}

/** Quatro quadrados separados, como no My Boy. */
private fun addDpad(
    e: MutableList<PadElement>,
    cx: Float,
    cy: Float,
    size: Float,
    distance: Float,
) {
    e.add(PadElement("up", cx, cy - distance, size, size, Shape.ROUND_SQUARE, Icon.UP, action = PadAction.Dpad))
    e.add(PadElement("left", cx - distance, cy, size, size, Shape.ROUND_SQUARE, Icon.LEFT, action = PadAction.Dpad))
    e.add(PadElement("right", cx + distance, cy, size, size, Shape.ROUND_SQUARE, Icon.RIGHT, action = PadAction.Dpad))
    e.add(PadElement("down", cx, cy + distance, size, size, Shape.ROUND_SQUARE, Icon.DOWN, action = PadAction.Dpad))
}

/** Converte unidades de desenho em pixels dentro da área de controles. */
private class PadTransform(layout: PadLayout, area: Rect) {
    val scale = min(area.width / layout.designW, area.height / layout.designH)
    val originX = area.left + (area.width - layout.designW * scale) / 2f
    val originY =
        if (layout.bottomAligned) {
            area.bottom - layout.designH * scale
        } else {
            area.top + (area.height - layout.designH * scale) / 2f
        }

    fun rect(el: PadElement): Rect {
        val cx = originX + el.cx * scale
        val cy = originY + el.cy * scale
        return Rect(cx - el.w * scale / 2f, cy - el.h * scale / 2f, cx + el.w * scale / 2f, cy + el.h * scale / 2f)
    }

    fun point(
        x: Float,
        y: Float,
    ) = Offset(originX + x * scale, originY + y * scale)
}

private enum class TouchKind { KEY, DPAD, BUTTON, GAME, NONE }

private class TouchTrack(
    val kind: TouchKind,
    val elementId: String?,
    val start: Offset,
    var position: Offset,
    var longPressFired: Boolean = false,
    var longPressJob: Job? = null,
)

@Composable
private fun SlimePad(
    viewModel: BaseGameScreenViewModel,
    landscape: Boolean,
    gameRect: Rect,
    controlRect: Rect,
    cloneSlots: List<Int>,
    shinyScreens: Set<Int>,
    fastForward: Boolean,
    padVisible: Boolean,
    onRevealTouch: () -> Unit,
    hasShoulders: Boolean,
    haptics: Boolean,
    onFastForwardLongPress: () -> Unit,
    autoHunting: Boolean,
    autoAttempts: Int,
    autoTotal: Int,
    autoStartedAtMs: Long,
    autoMode: com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode,
    custom: PadCustom,
    appearance: SlimeAppearanceState,
    editing: Boolean,
    selectedGroup: String?,
    onSelectGroup: (String?) -> Unit,
    onCustomChange: (PadCustom) -> Unit,
    onAutoPressed: () -> Unit,
    onCheatsPressed: () -> Unit,
    onInfoPressed: () -> Unit,
    onBugPressed: () -> Unit,
    onAutoLongPress: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    // A base define a escala; os ajustes do jogador só mudam posição/tamanho dos botões.
    val baseLayout = remember(landscape, hasShoulders) { buildPadLayout(landscape, hasShoulders) }
    val transform = remember(baseLayout, controlRect) { PadTransform(baseLayout, controlRect) }
    val layout =
        remember(baseLayout, custom.tweaks, appearance.buttonSize) {
            applyGlobalSize(applyCustom(baseLayout, custom.tweaks), appearance.buttonSize)
        }
    val elements =
        when {
            editing -> layout.elements
            // Com controle físico: some só o que o controle já faz; SAVE/LOAD/AUTO/COPIAR/CHEATS ficam.
            // Controle físico ligado: TODOS os botões somem; tocar na tela faz eles voltarem.
            !padVisible -> emptyList()
            else -> layout.elements.filter { it.action != PadAction.CloseCopies || cloneSlots.isNotEmpty() }
        }
    val currentLayout by rememberUpdatedState(layout)
    val currentCustom by rememberUpdatedState(custom)
    val currentOnCustom by rememberUpdatedState(onCustomChange)
    val currentOnSelect by rememberUpdatedState(onSelectGroup)
    val currentOnReveal by rememberUpdatedState(onRevealTouch)

    var pressedIds by remember { mutableStateOf(emptySet<String>()) }

    val currentSlots by rememberUpdatedState(cloneSlots)
    val currentShiny by rememberUpdatedState(shinyScreens)
    val currentElements by rememberUpdatedState(elements)
    val currentFfLong by rememberUpdatedState(onFastForwardLongPress)
    val currentAuto by rememberUpdatedState(onAutoPressed)
    val currentAutoLong by rememberUpdatedState(onAutoLongPress)
    val currentCheats by rememberUpdatedState(onCheatsPressed)
    val currentInfo by rememberUpdatedState(onInfoPressed)
    val currentBug by rememberUpdatedState(onBugPressed)
    val currentAutoHunting by rememberUpdatedState(autoHunting)

    fun haptic() {
        if (haptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    fun screenAt(p: Offset): Int? {
        if (!gameRect.contains(p)) return null
        if (currentSlots.isEmpty()) return 0
        val cols = slimeGridCols(currentSlots)
        val col = ((p.x - gameRect.left) / (gameRect.width / cols)).toInt().coerceIn(0, cols - 1)
        val row = if (p.y < gameRect.center.y) 0 else 1
        return row * cols + col
    }

    fun runButton(action: PadAction) {
        when (action) {
            PadAction.FastForward -> viewModel.toggleFastForward()
            PadAction.Menu -> viewModel.openMenu()
            PadAction.Save ->
                scope.launch {
                    viewModel.slimeSaveState()
                    Toast.makeText(context, "Estado salvo", Toast.LENGTH_SHORT).show()
                }
            PadAction.Load ->
                scope.launch {
                    viewModel.slimeLoadState()
                    val msg = if (currentSlots.isEmpty()) "Estado carregado" else "Estado carregado em todas as telas"
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            PadAction.Copy -> {
                if (currentAutoHunting) {
                    Toast.makeText(context, "Pare o Auto Hunt antes de copiar", Toast.LENGTH_SHORT).show()
                } else if (!viewModel.isCloneSupported()) {
                    Toast.makeText(context, "Cópias precisam de Android 11 ou mais novo", Toast.LENGTH_SHORT).show()
                } else if (currentSlots.size + 1 >= CloneProtocol.MAX_SCREENS) {
                    Toast.makeText(context, "Máximo de ${CloneProtocol.MAX_SCREENS} telas", Toast.LENGTH_SHORT).show()
                } else if (!viewModel.addClone()) {
                    Toast.makeText(context, "Não deu para copiar este jogo", Toast.LENGTH_SHORT).show()
                }
            }
            PadAction.CloseCopies -> viewModel.removeAllClones()
            PadAction.Auto -> currentAuto()
            PadAction.Cheats -> currentCheats()
            PadAction.Info -> currentInfo()
            PadAction.Bug -> currentBug()
            else -> Unit
        }
    }

    // Brilho do shiny: pisca forte e rápido.
    val pulse =
        rememberInfiniteTransition(label = "shiny").animateFloat(
            initialValue = 0.2f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(320, easing = LinearEasing), RepeatMode.Reverse),
            label = "shinyPulse",
        )

    val textPaint =
        remember {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
        }

    Canvas(
        modifier =
            Modifier
                .fillMaxSize()
                .pointerInput(transform, gameRect, padVisible, cloneSlots.size, editing) {
                    if (editing) {
                        runPadEditor(
                            transform = transform,
                            base = baseLayout,
                            layoutNow = { currentLayout },
                            customNow = { currentCustom },
                            onSelect = { currentOnSelect(it) },
                            onChange = { currentOnCustom(it) },
                        )
                        return@pointerInput
                    }
                    val tracks = HashMap<PointerId, TouchTrack>()
                    var sentKeys = emptySet<Int>()
                    var sentDpad = Offset.Zero
                    val slop = viewConfiguration.touchSlop * 1.5f

                    fun hit(
                        p: Offset,
                        filter: (PadElement) -> Boolean = { true },
                    ): PadElement? {
                        return currentElements.firstOrNull { el ->
                            el.action != PadAction.Dpad && filter(el) && transform.rect(el).inflate(6f).contains(p)
                        }
                    }

                    fun dpadDirection(p: Offset): Offset {
                        val c = transform.point(currentLayout.dpadCx, currentLayout.dpadCy)
                        val dx = p.x - c.x
                        val dy = p.y - c.y
                        if (hypot(dx, dy) < currentLayout.dpadRadius * transform.scale * 0.18f) return Offset.Zero
                        // 8 direções, setores de 45°
                        val angle = Math.toDegrees(atan2(dy, dx).toDouble())
                        val sector = (((angle + 360.0 + 22.5) % 360.0) / 45.0).toInt()
                        return when (sector) {
                            0 -> Offset(1f, 0f)
                            1 -> Offset(1f, 1f)
                            2 -> Offset(0f, 1f)
                            3 -> Offset(-1f, 1f)
                            4 -> Offset(-1f, 0f)
                            5 -> Offset(-1f, -1f)
                            6 -> Offset(0f, -1f)
                            else -> Offset(1f, -1f)
                        }
                    }

                    fun inDpad(p: Offset): Boolean {
                        if (!padVisible) return false
                        val c = transform.point(currentLayout.dpadCx, currentLayout.dpadCy)
                        return hypot(p.x - c.x, p.y - c.y) <= currentLayout.dpadRadius * transform.scale
                    }

                    fun refreshOutputs() {
                        val keys = mutableSetOf<Int>()
                        val ids = mutableSetOf<String>()
                        var dpad = Offset.Zero
                        tracks.values.forEach { t ->
                            when (t.kind) {
                                TouchKind.KEY -> {
                                    // Pode deslizar o dedo entre A, B, L, R... como no My Boy.
                                    val el = hit(t.position) { it.action is PadAction.Key }
                                    if (el != null) {
                                        keys += (el.action as PadAction.Key).keyCode
                                        ids += el.id
                                    }
                                }
                                TouchKind.DPAD -> {
                                    dpad = dpadDirection(t.position)
                                    if (dpad.y < 0) ids += "up"
                                    if (dpad.y > 0) ids += "down"
                                    if (dpad.x < 0) ids += "left"
                                    if (dpad.x > 0) ids += "right"
                                }
                                TouchKind.BUTTON -> {
                                    val el = t.elementId?.let { id -> currentElements.firstOrNull { it.id == id } }
                                    if (el != null && transform.rect(el).inflate(6f).contains(t.position)) ids += el.id
                                }
                                else -> Unit
                            }
                        }
                        (keys - sentKeys).forEach { viewModel.sendSlimeKey(true, it) }
                        (sentKeys - keys).forEach { viewModel.sendSlimeKey(false, it) }
                        if ((keys - sentKeys).isNotEmpty()) haptic()
                        if (dpad != sentDpad) {
                            if (dpad != Offset.Zero) haptic()
                            viewModel.sendSlimeDpad(dpad.x, dpad.y)
                        }
                        sentKeys = keys
                        sentDpad = dpad
                        pressedIds = ids
                    }

                    try {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                event.changes.forEach { change ->
                                    val id = change.id
                                    val existing = tracks[id]
                                    if (change.pressed && existing == null) {
                                        val p = change.position
                                        if (!padVisible) currentOnReveal()
                                        val el = hit(p)
                                        val track =
                                            when {
                                                el != null && el.action is PadAction.Key -> TouchTrack(TouchKind.KEY, el.id, p, p)
                                                el != null -> TouchTrack(TouchKind.BUTTON, el.id, p, p)
                                                inDpad(p) -> TouchTrack(TouchKind.DPAD, null, p, p)
                                                screenAt(p) != null -> TouchTrack(TouchKind.GAME, null, p, p)
                                                else -> TouchTrack(TouchKind.NONE, null, p, p)
                                            }
                                        tracks[id] = track
                                        if (track.kind == TouchKind.BUTTON) haptic()

                                        // Segurar: >> abre a velocidade; numa cópia, ela vira a principal.
                                        val wantsLongPress =
                                            (track.kind == TouchKind.BUTTON && el?.action == PadAction.FastForward) ||
                                                (track.kind == TouchKind.BUTTON && el?.action == PadAction.Auto) ||
                                                (track.kind == TouchKind.GAME && (screenAt(p) ?: 0) != 0)
                                        if (wantsLongPress) {
                                            track.longPressJob =
                                                scope.launch {
                                                    delay(LONG_PRESS_MS)
                                                    if (tracks[id] !== track) return@launch
                                                    if ((track.position - track.start).getDistance() > slop * 2) return@launch
                                                    track.longPressFired = true
                                                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                                    if (track.kind == TouchKind.BUTTON && track.elementId == "auto") {
                                                        currentAutoLong()
                                                    } else if (track.kind == TouchKind.BUTTON) {
                                                        currentFfLong()
                                                    } else {
                                                        val screen = screenAt(track.start) ?: return@launch
                                                        if (screen in currentSlots) {
                                                            viewModel.swapWithMain(screen)
                                                            Toast.makeText(context, "Tela ${screen + 1} agora é a principal", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                }
                                        }
                                    } else if (change.pressed && existing != null) {
                                        existing.position = change.position
                                    } else if (!change.pressed && existing != null) {
                                        existing.position = change.position
                                        existing.longPressJob?.cancel()
                                        tracks.remove(id)
                                        if (!existing.longPressFired) {
                                            when (existing.kind) {
                                                TouchKind.BUTTON -> {
                                                    val el = currentElements.firstOrNull { it.id == existing.elementId }
                                                    if (el != null && transform.rect(el).inflate(12f).contains(change.position)) {
                                                        runButton(el.action)
                                                    }
                                                }
                                                TouchKind.GAME -> {
                                                    val screen = screenAt(existing.start)
                                                    val moved = (change.position - existing.start).getDistance() > slop * 2
                                                    if (screen != null && !moved && screen in currentShiny) {
                                                        viewModel.dismissShiny(screen)
                                                    }
                                                }
                                                else -> Unit
                                            }
                                        }
                                    }
                                    change.consume()
                                }
                                refreshOutputs()
                            }
                        }
                    } finally {
                        // Gesto cancelado (troca de layout etc.): solta tudo para nada ficar "preso".
                        tracks.values.forEach { it.longPressJob?.cancel() }
                        sentKeys.forEach { viewModel.sendSlimeKey(false, it) }
                        if (sentDpad != Offset.Zero) viewModel.sendSlimeDpad(0f, 0f)
                        pressedIds = emptySet()
                    }
                },
    ) {
        val s = transform.scale
        val stroke = (4.5f * s).coerceAtLeast(2f)
        val lineColor = Color(appearance.buttonColor)
        val activeFill = Color.White.copy(alpha = 0.28f)

        val padAlpha = custom.opacity.coerceIn(0.1f, 1f)
        if (padAlpha < 1f) {
            drawContext.canvas.saveLayer(
                Rect(Offset.Zero, size),
                androidx.compose.ui.graphics.Paint().apply { alpha = padAlpha },
            )
        }
        elements.forEach { el ->
            val r = transform.rect(el)
            val active =
                el.id in pressedIds ||
                    (el.action == PadAction.FastForward && fastForward) ||
                    (el.action == PadAction.Auto && autoHunting)
            drawElement(el, r, s * el.scale, stroke * el.scale.coerceAtMost(1.4f), lineColor, if (active) activeFill else null, textPaint)
            if (el.action == PadAction.Copy) {
                textPaint.color = android.graphics.Color.rgb(0xB0, 0xB0, 0xB0)
                textPaint.textSize = 30f * s
                drawContext.canvas.nativeCanvas.drawText(
                    "${cloneSlots.size + 1}/${CloneProtocol.MAX_SCREENS}",
                    r.center.x,
                    r.center.y + r.height * 0.38f,
                    textPaint,
                )
            }
        }
        if (padAlpha < 1f) drawContext.canvas.restore()

        // Editor: marca o botão escolhido em amarelo.
        if (editing) {
            elements.forEach { el ->
                val r = transform.rect(el).inflate(6.dp.toPx())
                val sel = selectedGroup != null && padGroupOf(el.id) == selectedGroup
                drawRoundRect(
                    if (sel) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.35f),
                    r.topLeft,
                    r.size,
                    CornerRadius(10.dp.toPx()),
                    style = Stroke(width = (if (sel) 3.dp else 1.dp).toPx()),
                )
            }
        }

        // Número de cada tela (quando há cópias), para saber qual é qual.
        if (cloneSlots.isNotEmpty()) {
            textPaint.color = android.graphics.Color.argb(170, 255, 255, 255)
            textPaint.textSize = 15.dp.toPx()
            for (i in 0 until CloneProtocol.MAX_SCREENS) {
                if (i != 0 && i !in cloneSlots) continue
                val q = quadrant(gameRect, i, slimeGridCols(cloneSlots))
                drawContext.canvas.nativeCanvas.drawText(
                    if (i == 0) "1 ★" else "${i + 1}",
                    q.left + 18.dp.toPx(),
                    q.top + 20.dp.toPx(),
                    textPaint,
                )
            }
        }

        // Faixa do Auto Hunt com o total de tentativas de todas as telas.
        if (autoHunting) {
            val minutes = (android.os.SystemClock.elapsedRealtime() - autoStartedAtMs) / 60_000f
            val perMinute = if (minutes > 0.05f) (autoAttempts / minutes).roundToInt() else 0
            val what = if (autoMode.isReset) "resets" else "encontros"
            val label = "AUTO ${autoModeLabel(autoMode)}  •  $autoTotal $what  •  $perMinute/min"
            textPaint.color = android.graphics.Color.WHITE
            textPaint.textSize = 13.dp.toPx()
            val tw = textPaint.measureText(label)
            val bx = gameRect.center.x
            val by = gameRect.bottom - 14.dp.toPx()
            drawRoundRect(
                Color(0xFF7C4DFF).copy(alpha = 0.55f + 0.35f * pulse.value),
                Offset(bx - tw / 2f - 10.dp.toPx(), by - 17.dp.toPx()),
                Size(tw + 20.dp.toPx(), 24.dp.toPx()),
                CornerRadius(12.dp.toPx()),
            )
            drawContext.canvas.nativeCanvas.drawText(label, bx, by, textPaint)
        }

        // Alerta de shiny: a tela inteira brilha em dourado.
        shinyScreens.forEach { screen ->
            val cell = if (cloneSlots.isEmpty()) gameRect else quadrant(gameRect, screen, slimeGridCols(cloneSlots))
            val a = pulse.value
            drawRect(Color(0xFFFFD54F).copy(alpha = 0.55f * a), cell.topLeft, cell.size)
            drawRect(
                Color.White.copy(alpha = a),
                cell.topLeft,
                cell.size,
                style = Stroke(width = 8.dp.toPx() * (0.6f + 0.4f * a)),
            )
            textPaint.color = android.graphics.Color.WHITE
            textPaint.textSize = (cell.height / 6f).coerceAtMost(48.dp.toPx())
            textPaint.setShadowLayer(12f, 0f, 0f, android.graphics.Color.rgb(0xFF, 0x8F, 0x00))
            drawContext.canvas.nativeCanvas.drawText("✨ SHINY! ✨", cell.center.x, cell.center.y, textPaint)
            textPaint.textSize = (cell.height / 16f).coerceAtMost(15.dp.toPx())
            val hint = if (screen == 0) "toque para parar" else "toque para parar · segure para trazer"
            drawContext.canvas.nativeCanvas.drawText(hint, cell.center.x, cell.center.y + textPaint.textSize * 2f, textPaint)
            textPaint.clearShadowLayer()
        }
    }
}

private const val LONG_PRESS_MS = 600L

private fun DrawScope.drawElement(
    el: PadElement,
    r: Rect,
    s: Float,
    stroke: Float,
    color: Color,
    fill: Color?,
    textPaint: Paint,
) {
    val style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (el.shape) {
        Shape.ROUND_SQUARE -> {
            val cr = CornerRadius(18f * s)
            fill?.let { drawRoundRect(it, r.topLeft, r.size, cr) }
            drawRoundRect(color, r.topLeft, r.size, cr, style = style)
        }
        Shape.CIRCLE -> {
            val radius = min(r.width, r.height) / 2f
            fill?.let { drawCircle(it, radius, r.center) }
            drawCircle(color, radius - stroke / 2f, r.center, style = style)
        }
        Shape.PILL -> {
            val cr = CornerRadius(r.height / 2f)
            fill?.let { drawRoundRect(it, r.topLeft, r.size, cr) }
            drawRoundRect(color, r.topLeft, r.size, cr, style = style)
        }
        Shape.SHOULDER_L, Shape.SHOULDER_R -> {
            val path = shoulderPath(r, mirrored = el.shape == Shape.SHOULDER_R)
            fill?.let { drawPath(path, it) }
            drawPath(path, color, style = style)
        }
    }

    el.label?.let { label ->
        textPaint.color = color.toArgb()
        textPaint.textSize = if (el.shape == Shape.CIRCLE) r.height * 0.5f else r.height * 0.5f
        val x =
            when (el.shape) {
                Shape.SHOULDER_L -> r.left + r.width * 0.2f
                Shape.SHOULDER_R -> r.right - r.width * 0.2f
                else -> r.center.x
            }
        val y = if (el.shape == Shape.CIRCLE) r.center.y + textPaint.textSize * 0.36f else r.center.y + textPaint.textSize * 0.2f
        drawContext.canvas.nativeCanvas.drawText(label, x, y, textPaint)
    }

    drawIcon(el.icon, r, color, style, s)

    el.caption?.let { caption ->
        textPaint.color = color.toArgb()
        textPaint.textSize = 22f * s
        drawContext.canvas.nativeCanvas.drawText(caption, r.center.x, r.bottom + 28f * s, textPaint)
    }
}

/** Botão L/R com a borda inclinada, como o do My Boy. */
private fun shoulderPath(
    r: Rect,
    mirrored: Boolean,
): Path {
    val w = r.width
    val h = r.height
    fun x(v: Float) = if (mirrored) r.right - v * w else r.left + v * w
    fun y(v: Float) = r.top + v * h
    return Path().apply {
        moveTo(x(0.12f), y(0.02f))
        lineTo(x(0.80f), y(0.02f))
        quadraticBezierTo(x(1.0f), y(0.02f), x(1.0f), y(0.32f))
        quadraticBezierTo(x(0.98f), y(0.55f), x(0.62f), y(0.72f))
        quadraticBezierTo(x(0.32f), y(0.92f), x(0.12f), y(0.98f))
        quadraticBezierTo(x(0.0f), y(1.0f), x(0.0f), y(0.82f))
        lineTo(x(0.0f), y(0.16f))
        quadraticBezierTo(x(0.0f), y(0.02f), x(0.12f), y(0.02f))
        close()
    }
}

private fun DrawScope.drawIcon(
    icon: Icon,
    r: Rect,
    color: Color,
    style: Stroke,
    s: Float,
) {
    val c = r.center
    val w = r.width
    val h = r.height
    when (icon) {
        Icon.NONE -> Unit
        Icon.UP, Icon.DOWN, Icon.LEFT, Icon.RIGHT -> {
            // Setinha em forma de "casinha" apontando para a direção.
            val degrees =
                when (icon) {
                    Icon.UP -> 0f
                    Icon.RIGHT -> 90f
                    Icon.DOWN -> 180f
                    else -> 270f
                }
            val path =
                Path().apply {
                    moveTo(c.x, c.y - h * 0.33f)
                    lineTo(c.x + w * 0.34f, c.y)
                    lineTo(c.x + w * 0.34f, c.y + h * 0.30f)
                    lineTo(c.x - w * 0.34f, c.y + h * 0.30f)
                    lineTo(c.x - w * 0.34f, c.y)
                    close()
                }
            rotate(degrees, c) { drawPath(path, color, style = style) }
        }
        Icon.FAST_FORWARD -> {
            listOf(-0.16f, 0.12f).forEach { dx ->
                val path =
                    Path().apply {
                        moveTo(c.x + w * (dx - 0.1f), c.y - h * 0.25f)
                        lineTo(c.x + w * (dx + 0.08f), c.y)
                        lineTo(c.x + w * (dx - 0.1f), c.y + h * 0.25f)
                    }
                drawPath(path, color, style = Stroke(width = style.width * 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        Icon.MENU -> {
            listOf(-0.22f, 0f, 0.22f).forEach { dy ->
                drawLine(
                    color,
                    Offset(c.x - w * 0.3f, c.y + h * dy),
                    Offset(c.x + w * 0.3f, c.y + h * dy),
                    strokeWidth = style.width * 1.4f,
                    cap = StrokeCap.Square,
                )
            }
        }
        Icon.LOAD, Icon.SAVE -> {
            // Pastinha com seta (LOAD = sai da pasta, SAVE = entra na pasta).
            val folder =
                Path().apply {
                    moveTo(c.x - w * 0.32f, c.y - h * 0.26f)
                    lineTo(c.x - w * 0.06f, c.y - h * 0.26f)
                    lineTo(c.x + w * 0.0f, c.y - h * 0.18f)
                    lineTo(c.x + w * 0.32f, c.y - h * 0.18f)
                    lineTo(c.x + w * 0.32f, c.y + h * 0.28f)
                    lineTo(c.x - w * 0.32f, c.y + h * 0.28f)
                    close()
                }
            drawPath(folder, color, style = style)
            val arrow =
                if (icon == Icon.LOAD) {
                    Path().apply {
                        moveTo(c.x - w * 0.14f, c.y + h * 0.16f)
                        quadraticBezierTo(c.x - w * 0.10f, c.y - h * 0.06f, c.x + w * 0.16f, c.y - h * 0.04f)
                        moveTo(c.x + w * 0.06f, c.y - h * 0.13f)
                        lineTo(c.x + w * 0.17f, c.y - h * 0.04f)
                        lineTo(c.x + w * 0.06f, c.y + h * 0.05f)
                    }
                } else {
                    Path().apply {
                        moveTo(c.x, c.y - h * 0.08f)
                        lineTo(c.x, c.y + h * 0.18f)
                        moveTo(c.x - w * 0.1f, c.y + h * 0.08f)
                        lineTo(c.x, c.y + h * 0.18f)
                        lineTo(c.x + w * 0.1f, c.y + h * 0.08f)
                    }
                }
            drawPath(arrow, color, style = style)
        }
        Icon.COPY -> {
            val sz = Size(w * 0.30f, h * 0.26f)
            drawRoundRect(color, Offset(c.x - w * 0.22f, c.y - h * 0.36f), sz, CornerRadius(6f * s), style = style)
            drawRoundRect(color, Offset(c.x - w * 0.08f, c.y - h * 0.24f), sz, CornerRadius(6f * s), style = style)
        }
        Icon.AUTO -> {
            // Setas em círculo = "repetir sozinho"
            val rr = min(w, h) * 0.24f
            val arcTop = Offset(c.x - rr, c.y - h * 0.12f - rr)
            drawArc(color, 200f, 290f, false, arcTop, Size(rr * 2, rr * 2), style = style)
            val tip = Offset(c.x + rr * kotlin.math.cos(Math.toRadians(130.0)).toFloat(), c.y - h * 0.12f + rr * kotlin.math.sin(Math.toRadians(130.0)).toFloat())
            drawLine(color, tip, Offset(tip.x - rr * 0.5f, tip.y - rr * 0.05f), strokeWidth = style.width, cap = StrokeCap.Round)
            drawLine(color, tip, Offset(tip.x + rr * 0.05f, tip.y - rr * 0.5f), strokeWidth = style.width, cap = StrokeCap.Round)
        }
        Icon.CHEAT -> {
            // "{ }" de código
            val bw = w * 0.12f
            val bh = h * 0.24f
            val y0 = c.y - h * 0.12f
            listOf(-1f, 1f).forEach { side ->
                val x = c.x + side * w * 0.2f
                val path =
                    Path().apply {
                        moveTo(x, y0 - bh)
                        quadraticBezierTo(x - side * bw, y0 - bh, x - side * bw, y0 - bh * 0.4f)
                        quadraticBezierTo(x - side * bw, y0, x - side * bw * 1.8f, y0)
                        quadraticBezierTo(x - side * bw, y0, x - side * bw, y0 + bh * 0.4f)
                        quadraticBezierTo(x - side * bw, y0 + bh, x, y0 + bh)
                    }
                drawPath(path, color, style = style)
            }
        }
        Icon.INFO -> {
            // Pokébola
            val r = min(w, h) * 0.26f
            drawCircle(color, r, c, style = style)
            drawLine(color, Offset(c.x - r, c.y), Offset(c.x + r, c.y), strokeWidth = style.width)
            drawCircle(color, r * 0.3f, c, style = style)
        }
        Icon.BUG -> {
            // Besouro: corpo oval, cabeça e patinhas
            val r = min(w, h) * 0.2f
            val body = Offset(c.x, c.y - h * 0.08f + r * 0.25f)
            drawOval(color, Offset(body.x - r * 0.8f, body.y - r), Size(r * 1.6f, r * 2f), style = style)
            drawCircle(color, r * 0.38f, Offset(body.x, body.y - r * 1.3f), style = style)
            drawLine(color, Offset(body.x, body.y - r), Offset(body.x, body.y + r), strokeWidth = style.width * 0.8f)
            listOf(-0.45f, 0.1f, 0.6f).forEach { k ->
                val y = body.y + r * k
                drawLine(color, Offset(body.x - r * 0.8f, y), Offset(body.x - r * 1.35f, y - r * 0.15f), strokeWidth = style.width * 0.8f, cap = StrokeCap.Round)
                drawLine(color, Offset(body.x + r * 0.8f, y), Offset(body.x + r * 1.35f, y - r * 0.15f), strokeWidth = style.width * 0.8f, cap = StrokeCap.Round)
            }
        }
        Icon.CLOSE -> {
            val d = min(w, h) * 0.2f
            drawLine(color, Offset(c.x - d, c.y - d), Offset(c.x + d, c.y + d), strokeWidth = style.width * 1.3f, cap = StrokeCap.Round)
            drawLine(color, Offset(c.x + d, c.y - d), Offset(c.x - d, c.y + d), strokeWidth = style.width * 1.3f, cap = StrokeCap.Round)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Cheats (estilo My Boy)
// ---------------------------------------------------------------------------------------------

@Composable
private fun CheatsDialog(
    viewModel: BaseGameScreenViewModel,
    onDismiss: () -> Unit,
) {
    val cheats = viewModel.getCheats().collectAsState().value
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var romInfo by remember { mutableStateOf<com.swordfish.lemuroid.app.shared.game.cheats.RomInfo?>(null) }
    LaunchedEffect(Unit) { romInfo = viewModel.getRomInfo() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cheats") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                romInfo?.let { info ->
                    Text(
                        "Seu jogo: ${info.describe()}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        "Use códigos feitos para a versão 1.${info.version}. Códigos de outra versão não fazem nada.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                if (cheats.isEmpty()) {
                    Text(
                        "Nenhum cheat ainda. Os cheats ligados valem para todas as telas.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                // O cheat continua mesmo depois de apagado? Limpa tudo e reinicia do save do jogo.
                var confirmClean by remember { mutableStateOf(false) }
                OutlinedButton(
                    onClick = { confirmClean = true },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                ) { Text("🧹 Tirar todos os cheats e reiniciar o jogo") }
                if (confirmClean) {
                    AlertDialog(
                        onDismissRequest = { confirmClean = false },
                        title = { Text("Tirar todos os cheats?") },
                        text = {
                            Text(
                                "O jogo volta do último SAVE DO JOGO (o que você fez pelo menu do jogo), com a memória " +
                                    "limpa, sem nenhum cheat.\n\nO que você fez depois desse save se perde. " +
                                    "Se puder, salve no menu do jogo antes.\n\n" +
                                    "Não carregue save states feitos com o cheat ligado: eles trazem o cheat de volta.",
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                confirmClean = false
                                viewModel.removeAllCheatsAndRestart()
                                onDismiss()
                            }) { Text("Tirar e reiniciar") }
                        },
                        dismissButton = { TextButton(onClick = { confirmClean = false }) { Text("Cancelar") } },
                    )
                }
                cheats.forEachIndexed { index, cheat ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = cheat.enabled, onCheckedChange = { viewModel.toggleCheat(index) })
                        Column(modifier = Modifier.weight(1f)) {
                            Text(cheat.name, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                CheatCodes.display(cheat.code),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            )
                        }
                        if (index > 0) {
                            TextButton(onClick = { viewModel.moveCheatUp(index) }) { Text("↑") }
                        }
                        TextButton(onClick = { viewModel.deleteCheat(index) }) { Text("Apagar") }
                    }
                }

                Text(
                    "Adicionar cheat",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome (ex.: Shiny selvagem)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = {
                        code = it
                        error = null
                    },
                    label = { Text("Código (uma linha por parte)") },
                    placeholder = { Text("XXXXXXXX YYYYYYYY") },
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                    minLines = 3,
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Text(
                    "GameShark, Action Replay ou CodeBreaker. O master code tem que ficar EM PRIMEIRO " +
                        "(use ↑ para subir). Cole todas as linhas do código.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
                TextButton(
                    onClick = {
                        val result = viewModel.addCheat(name, code)
                        if (result == null) {
                            name = ""
                            code = ""
                        } else {
                            error = result
                        }
                    },
                    modifier = Modifier.align(Alignment.End),
                ) { Text("Adicionar") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )
}

// ---------------------------------------------------------------------------------------------
// Menu do AUTO (Inicial / Grama / Água)
// ---------------------------------------------------------------------------------------------

private fun autoModeLabel(mode: com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode): String =
    when (mode) {
        com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.STARTER -> "INICIAL"
        com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.GRASS -> "GRAMA"
        com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.FISHING -> "ÁGUA"
        com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.STATIC -> "LENDÁRIO"
        com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.GIFT -> "PRESENTE"
    }

@Composable
private fun AutoModeDialog(
    targetName: String?,
    onTargetFromBattle: () -> Unit,
    onClearTarget: () -> Unit,
    onEditCount: (com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode, Int) -> Unit,
    countOf: (com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode) -> Int,
    foundOf: (com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode) -> Int?,
    onResetCount: (com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode) -> Unit,
    onTestSave: () -> Unit,
    onDismiss: () -> Unit,
    onStart: (com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode, Pair<Int, Int>?, Pair<Int, Int>) -> Unit,
) {
    var water by remember { mutableStateOf(0 to -1) }
    var box by remember { mutableStateOf(1 to 1) }
    // Contador salvo de cada modo (continua de onde parou)
    val counts =
        remember {
            androidx.compose.runtime.mutableStateMapOf<com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode, Int>().apply {
                com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.values().forEach { put(it, countOf(it)) }
            }
        }
    val found =
        remember {
            androidx.compose.runtime.mutableStateMapOf<com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode, Int>().apply {
                com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.values().forEach { m -> foundOf(m)?.let { put(m, it) } }
            }
        }
    var editingMode by remember { mutableStateOf<com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode?>(null) }
    val counter: @Composable (com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode, String) -> Unit = { mode, what ->
        HuntCounterRow(
            count = counts[mode] ?: 0,
            foundAt = found[mode],
            what = what,
            onEdit = { editingMode = mode },
        ) {
            onResetCount(mode)
            counts[mode] = 0
            found.remove(mode)
        }
    }
    editingMode?.let { mode ->
        EditCountDialog(
            initial = counts[mode] ?: 0,
            onDismiss = { editingMode = null },
            onSave = { value ->
                onEditCount(mode, value)
                counts[mode] = value
                found.remove(mode)
                editingMode = null
            },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Auto Hunt") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Abra as cópias ANTES de começar: todas as telas caçam ao mesmo tempo.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp),
                )

                // 🎯 Alvo
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .background(
                                MaterialTheme.colorScheme.secondaryContainer,
                                androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                            )
                            .padding(10.dp),
                ) {
                    Text(
                        if (targetName == null) "🎯 Alvo: qualquer shiny" else "🎯 Alvo: só $targetName",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        if (targetName == null) {
                            "Para caçar um Pokémon só: entre numa batalha com ele e aperte o botão abaixo."
                        } else {
                            "Shiny de outro Pokémon é ignorado: o app foge (ou reinicia) e continua."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = onTargetFromBattle) { Text("Usar o Pokémon da batalha") }
                    if (targetName != null) {
                        OutlinedButton(
                            onClick = onClearTarget,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text("✖ Remover alvo (voltar para qualquer shiny)") }
                    }
                }

                AutoModeCard(
                    title = "Shiny Hunt inicial (reset)",
                    text =
                        "Pare de frente para a Pokébola do inicial e SALVE DENTRO DO JOGO. " +
                            "O app reinicia o jogo e aperta A até receber. Achou: salva no jogo e fecha o app.",
                    onClick = { onStart(com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.STARTER, null, box) },
                ) {
                    counter(com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.STARTER, "resets")
                }
                AutoModeCard(
                    title = "Lendário / parado no mapa (reset)",
                    text =
                        "Mewtwo, Zapdos, Articuno, Moltres, Ho-Oh, Lugia, Deoxys, Electrode da usina… " +
                            "Pare de frente para ele e SALVE DENTRO DO JOGO. O app reinicia e aperta A até a " +
                            "batalha começar. Achou: para na batalha para você capturar.\n" +
                            "Snorlax não dá (precisa da Poké Flute).",
                    onClick = { onStart(com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.STATIC, null, box) },
                ) {
                    counter(com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.STATIC, "resets")
                }
                AutoModeCard(
                    title = "Presente (reset)",
                    text =
                        "Lapras, Eevee, Hitmonlee/Hitmonchan, fósseis, Togepi (ovo), Magikarp do vendedor… " +
                            "Pare de frente para quem dá o Pokémon e SALVE DENTRO DO JOGO (com espaço no time). " +
                            "Achou: salva no jogo e fecha o app.",
                    onClick = { onStart(com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.GIFT, null, box) },
                ) {
                    counter(com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.GIFT, "resets")
                }
                AutoModeCard(
                    title = "Shiny Hunt da grama",
                    text =
                        "Fique no mato. No FireRed o app lê o mapa e anda SÓ nas casas de mato perto de você. " +
                            "Se não der para ler o mapa, anda num quadrado 2x2 (o lado você escolhe abaixo). " +
                            "Pokémon normal = foge. Achou: para na batalha, faz backup (estado 4) e você captura.",
                    onClick = { onStart(com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.GRASS, null, box) },
                ) {
                    counter(com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.GRASS, "encontros")
                    Text("O quadrado de mato vai para:", style = MaterialTheme.typography.bodySmall)
                    Row {
                        listOf("↘" to (1 to 1), "↙" to (-1 to 1), "↗" to (1 to -1), "↖" to (-1 to -1)).forEach { (label, dir) ->
                            TextButton(
                                onClick = { box = dir },
                                modifier =
                                    Modifier.background(
                                        if (box == dir) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else Color.Transparent,
                                        androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                                    ),
                            ) { Text(label) }
                        }
                    }
                }
                AutoModeCard(
                    title = "Shiny Hunt da água (pesca)",
                    text =
                        "Só FireRed/LeafGreen. Registre a vara no SELECT (Bolsa → vara → REGISTRAR) e fique " +
                            "na beira, de frente para a água. Pesca sem parar; normal = foge. Achou: para e faz backup.",
                    onClick = { onStart(com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.FISHING, water, box) },
                ) {
                    counter(com.swordfish.lemuroid.app.shared.game.autohunt.HuntMode.FISHING, "encontros")
                    Text("A água está para:", style = MaterialTheme.typography.bodySmall)
                    Row {
                        listOf("↑" to (0 to -1), "↓" to (0 to 1), "←" to (-1 to 0), "→" to (1 to 0)).forEach { (label, dir) ->
                            TextButton(
                                onClick = { water = dir },
                                modifier =
                                    Modifier.background(
                                        if (water == dir) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else Color.Transparent,
                                        androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                                    ),
                            ) { Text(label) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
        dismissButton = { TextButton(onClick = onTestSave) { Text("Testar salvar shiny") } },
    )
}

@Composable
private fun HuntCounterRow(
    count: Int,
    foundAt: Int?,
    what: String,
    onEdit: () -> Unit,
    onReset: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            when {
                foundAt != null -> "✨ Shiny saiu com $foundAt $what! Zere para começar outra caçada."
                count > 0 -> "Caçada atual: $count $what (continua daqui)"
                else -> "Caçada atual: 0 $what"
            },
            style = MaterialTheme.typography.bodySmall,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onEdit) { Text("Editar") }
        if (count > 0) {
            TextButton(onClick = onReset) { Text("Zerar") }
        }
    }
    if (count > 0 && foundAt == null) {
        val pct = com.swordfish.lemuroid.app.shared.stats.SlimeStats.chanceByNow(count.toLong()) * 100
        Text(
            "Chance de já ter saído até aqui: ${"%.1f".format(pct)}% (1 em 8192 por $what)",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    }
}

@Composable
private fun EditCountDialog(
    initial: Int,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit,
) {
    var text by remember { mutableStateOf(initial.toString()) }
    val value = text.toIntOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Editar contador") },
        text = {
            Column {
                Text(
                    "Digite quantos resets/encontros essa caçada já tem (ex.: o que você fez em outro emulador).",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { new -> text = new.filter { it.isDigit() }.take(7) },
                    singleLine = true,
                    keyboardOptions =
                        androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                        ),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(enabled = value != null, onClick = { value?.let(onSave) }) { Text("Salvar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun AutoModeCard(
    title: String,
    text: String,
    onClick: () -> Unit,
    extra: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant,
                    androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                ).padding(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        extra?.invoke()
        TextButton(onClick = onClick, modifier = Modifier.align(Alignment.End)) { Text("Começar") }
    }
}

// -------------------------------------------------------------------------------------------------
// Slime droid: editor de botões e modo de tela
// -------------------------------------------------------------------------------------------------

private val DPAD_IDS = setOf("up", "down", "left", "right")

/** O direcional anda e cresce inteiro; os outros botões, cada um sozinho. */
private fun padGroupOf(id: String) = if (id in DPAD_IDS) "dpad" else id

private fun padGroupName(group: String): String =
    when (group) {
        "dpad" -> "Direcional"
        "a" -> "A"
        "b" -> "B"
        "l" -> "L"
        "r" -> "R"
        "start" -> "START"
        "select" -> "SELECT"
        "ff" -> "Acelerar"
        "menu" -> "Menu"
        "save" -> "SAVE"
        "load" -> "LOAD"
        "cheats" -> "CHEATS"
        "auto" -> "AUTO"
        "bug" -> "BUG"
        "copy" -> "COPIAR"
        "close" -> "FECHAR"
        else -> group.uppercase()
    }

/** Tamanho geral dos botões (Aparência): cada botão cresce em volta do próprio centro. */
private fun applyGlobalSize(
    base: PadLayout,
    g: Float,
): PadLayout {
    if (g == 1f) return base
    val els =
        base.elements.map { el ->
            if (el.id in DPAD_IDS) {
                el.copy(
                    cx = base.dpadCx + (el.cx - base.dpadCx) * g,
                    cy = base.dpadCy + (el.cy - base.dpadCy) * g,
                    w = el.w * g,
                    h = el.h * g,
                    scale = el.scale * g,
                )
            } else {
                el.copy(w = el.w * g, h = el.h * g, scale = el.scale * g)
            }
        }
    return PadLayout(base.designW, base.designH, els, base.dpadCx, base.dpadCy, base.dpadRadius * g, base.bottomAligned)
}

private fun applyCustom(
    base: PadLayout,
    tweaks: Map<String, PadTweak>,
): PadLayout {
    if (tweaks.isEmpty()) return base
    val d = tweaks["dpad"] ?: PadTweak()
    val ncx = base.dpadCx + d.dx
    val ncy = base.dpadCy + d.dy
    val els =
        base.elements.map { el ->
            if (el.id in DPAD_IDS) {
                el.copy(
                    cx = ncx + (el.cx - base.dpadCx) * d.scale,
                    cy = ncy + (el.cy - base.dpadCy) * d.scale,
                    w = el.w * d.scale,
                    h = el.h * d.scale,
                    scale = d.scale,
                )
            } else {
                val t = tweaks[el.id] ?: return@map el
                el.copy(cx = el.cx + t.dx, cy = el.cy + t.dy, w = el.w * t.scale, h = el.h * t.scale, scale = t.scale)
            }
        }
    return PadLayout(base.designW, base.designH, els, ncx, ncy, base.dpadRadius * d.scale, base.bottomAligned)
}

/** Ponto de referência de cada grupo na posição original (para limitar dentro da tela). */
private fun baseAnchor(
    base: PadLayout,
    group: String,
): Offset? {
    if (group == "dpad") return Offset(base.dpadCx, base.dpadCy)
    val el = base.elements.firstOrNull { it.id == group } ?: return null
    return Offset(el.cx, el.cy)
}

/** Modo edição: tocar escolhe o botão, arrastar move (o direcional vai inteiro). */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.runPadEditor(
    transform: PadTransform,
    base: PadLayout,
    layoutNow: () -> PadLayout,
    customNow: () -> PadCustom,
    onSelect: (String?) -> Unit,
    onChange: (PadCustom) -> Unit,
) {
    awaitPointerEventScope {
        while (true) {
            val down = awaitFirstDown(requireUnconsumed = false)
            val layout = layoutNow()
            val hitEl =
                layout.elements.firstOrNull { transform.rect(it).inflate(10f).contains(down.position) }
            val group =
                hitEl?.let { padGroupOf(it.id) }
                    ?: run {
                        val c = transform.point(layout.dpadCx, layout.dpadCy)
                        if (hypot(down.position.x - c.x, down.position.y - c.y) <= layout.dpadRadius * transform.scale) "dpad" else null
                    }
            onSelect(group)
            down.consume()
            if (group == null) continue
            val anchor = baseAnchor(base, group) ?: continue

            // Limites: o centro do botão fica dentro da tela.
            val minX = (0f - transform.originX) / transform.scale
            val maxX = (size.width - transform.originX) / transform.scale
            val minY = (0f - transform.originY) / transform.scale
            val maxY = (size.height - transform.originY) / transform.scale

            var last = down.position
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    change.consume()
                    break
                }
                val delta = change.position - last
                last = change.position
                change.consume()
                if (delta == Offset.Zero) continue
                val custom = customNow()
                val t = custom.tweaks[group] ?: PadTweak()
                val nx = (anchor.x + t.dx + delta.x / transform.scale).coerceIn(minX, maxX)
                val ny = (anchor.y + t.dy + delta.y / transform.scale).coerceIn(minY, maxY)
                onChange(custom.copy(tweaks = custom.tweaks + (group to t.copy(dx = nx - anchor.x, dy = ny - anchor.y))))
            }
        }
    }
}

@Composable
private fun PadEditorPanel(
    custom: PadCustom,
    selectedGroup: String?,
    landscape: Boolean,
    topPx: Float,
    onChange: (PadCustom) -> Unit,
    onReset: () -> Unit,
    onDone: () -> Unit,
) {
    val density = LocalDensity.current
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, (topPx + with(density) { 8.dp.toPx() }).roundToInt()) },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier =
                Modifier
                    .then(if (landscape) Modifier.width(380.dp) else Modifier.fillMaxWidth().padding(horizontal = 12.dp))
                    .background(Color(0xEE1B1530), androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .padding(14.dp),
        ) {
            Text("Editar botões", color = Color.White, style = MaterialTheme.typography.titleMedium)
            Text(
                if (selectedGroup == null) {
                    "Arraste qualquer botão para onde quiser. Toque num botão para mudar o tamanho dele."
                } else {
                    "Escolhido: ${padGroupName(selectedGroup)}. Arraste para mover."
                },
                color = Color(0xFFCFC8E8),
                style = MaterialTheme.typography.bodySmall,
            )
            if (selectedGroup != null) {
                val t = custom.tweaks[selectedGroup] ?: PadTweak()
                Text(
                    "Tamanho: ${(t.scale * 100).roundToInt()}%",
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Slider(
                    value = t.scale,
                    onValueChange = { v ->
                        onChange(custom.copy(tweaks = custom.tweaks + (selectedGroup to t.copy(scale = v))))
                    },
                    valueRange = 0.5f..2f,
                )
            }
            Text(
                "Transparência dos botões: ${(100 - custom.opacity * 100).roundToInt()}%",
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
            )
            Slider(
                value = 1f - custom.opacity,
                onValueChange = { v -> onChange(custom.copy(opacity = (1f - v).coerceIn(0.1f, 1f))) },
                valueRange = 0f..0.9f,
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onReset) { Text("Restaurar padrão", color = Color(0xFFFFB4C8)) }
                TextButton(onClick = onDone) { Text("Pronto", color = Color(0xFF9CFFB0)) }
            }
        }
    }
}


@Composable
private fun ScreenModeDialog(
    current: SlimeScreenMode,
    onChange: (SlimeScreenMode) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modo de tela") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("Posição do celular", style = MaterialTheme.typography.titleSmall)
                SlimeOrientation.values().forEach { o ->
                    ChoiceRow(o.label, null, current.orientation == o) { onChange(current.copy(orientation = o)) }
                }
                Text(
                    "Tamanho da imagem",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 12.dp),
                )
                SlimeScaling.values().forEach { sc ->
                    ChoiceRow(sc.label, sc.hint, current.scaling == sc) { onChange(current.copy(scaling = sc)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Pronto") } },
    )
}

@Composable
private fun ChoiceRow(
    title: String,
    hint: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal fun Context.findActivity(): android.app.Activity? {
    var ctx: Context? = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is android.app.Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@Composable
private fun GamepadMapDialog(
    pads: List<android.view.InputDevice>,
    onWizard: (android.view.InputDevice) -> Unit,
    onByPosition: (android.view.InputDevice) -> Unit,
    onByLabel: (android.view.InputDevice) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🎮 Controle físico") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (pads.isEmpty()) {
                    Text("Nenhum controle conectado. Ligue o controle por Bluetooth ou cabo e abra de novo.")
                }
                pads.forEach { pad ->
                    Text(pad.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    ChoiceRow("Mapear tudo de uma vez", "Aperte cada botão que o app pedir", false) { onWizard(pad) }
                    ChoiceRow("Automático pela posição", "Direita = A, baixo = B (Xbox, PlayStation, genéricos)", false) { onByPosition(pad) }
                    ChoiceRow("Automático pelo nome", "Botão escrito A = A (estilo Nintendo)", false) { onByLabel(pad) }
                }
                Text(
                    "Atalhos: L2 = LOAD · R2 = SAVE · L3 = acelerar · R3 = AUTO",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )
}
