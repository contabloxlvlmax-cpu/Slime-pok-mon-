package com.swordfish.lemuroid.app.mobile.feature.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.LemuroidGameImage
import com.swordfish.lemuroid.app.shared.stats.SlimeStats
import com.swordfish.lemuroid.app.shared.profile.SlimeProfile
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.LocalSlimeSkin
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.SlimeSkin
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.SkinChip
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.SkinContinueCard
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.SkinGameTile
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.SkinLogoRow
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.SkinSectionTitle
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.SkinStatsRow
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.shellDots
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.skinBackground
import com.swordfish.lemuroid.lib.library.GameSystem
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.LemuroidGameCard
import com.swordfish.lemuroid.app.utils.android.ComposableLifecycle
import com.swordfish.lemuroid.common.displayDetailsSettingsScreen
import com.swordfish.lemuroid.lib.library.db.entity.Game

@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel,
    onGameClick: (Game) -> Unit,
    onGameLongClick: (Game) -> Unit,
    onOpenCoreSelection: () -> Unit,
) {
    val context = LocalContext.current
    val applicationContext = context.applicationContext

    // Slime droid: contadores (o jogo grava num arquivo; relê sempre que a tela volta)
    var slimeStats by remember { mutableStateOf(SlimeStats.read(applicationContext)) }

    ComposableLifecycle { _, event ->
        when (event) {
            Lifecycle.Event.ON_RESUME -> {
                viewModel.updatePermissions(applicationContext)
                slimeStats = SlimeStats.read(applicationContext)
            }
            else -> { }
        }
    }

    val permissionsLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { isGranted: Boolean ->
            if (!isGranted) {
                context.displayDetailsSettingsScreen()
            }
        }

    val state = viewModel.getViewStates().collectAsState(HomeViewModel.UIState())
    val profile by SlimeProfile.state(applicationContext).collectAsState()
    HomeScreen(
        modifier,
        state.value,
        slimeStats,
        profile,
        onGameClick,
        onGameLongClick,
        onOpenCoreSelection,
        {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                return@HomeScreen
            }

            permissionsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        },
        { permissionsLauncher.launch(Manifest.permission.RECORD_AUDIO) },
        { viewModel.changeLocalStorageFolder(context) },
    ) // TODO COMPOSE We need to understand what's going to happen here.
}

@Composable
private fun HomeScreen(
    modifier: Modifier = Modifier,
    state: HomeViewModel.UIState,
    stats: SlimeStats.Stats,
    profile: SlimeProfile.State,
    onGameClicked: (Game) -> Unit,
    onGameLongClick: (Game) -> Unit,
    onOpenCoreSelection: () -> Unit,
    onEnableNotificationsClicked: () -> Unit,
    onEnableMicrophoneClicked: () -> Unit,
    onSetDirectoryClicked: () -> Unit,
) {
    val skin = LocalSlimeSkin.current

    // Filtro por console (null = todos)
    var selectedSystem by rememberSaveable { mutableStateOf<String?>(null) }
    val allGames = state.recentGames + state.favoritesGames + state.discoveryGames
    val systems = allGames.map { it.systemId }.distinct()
    val activeSystem = if (profile.showConsoleFilter) selectedSystem else null
    fun filter(games: List<Game>) = if (activeSystem == null) games else games.filter { it.systemId == activeSystem }

    Box(modifier = modifier.fillMaxSize().skinBackground(skin)) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            SlimeHomeHeader(skin, profile.nickname, state.recentGames.firstOrNull(), onGameClicked)
            if (profile.showStats) {
                SkinStatsRow(skin, stats, Modifier.padding(horizontal = 18.dp))
            }
            if (profile.showConsoleFilter && systems.size > 1) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SkinChip(skin, "Todos", selectedSystem == null) { selectedSystem = null }
                    systems.forEach { id ->
                        SkinChip(skin, systemName(id) ?: id.uppercase(), selectedSystem == id) { selectedSystem = id }
                    }
                }
            }
            AnimatedVisibility(state.showNoNotificationPermissionCard) {
                HomeNotification(
                    titleId = R.string.home_notification_title,
                    messageId = R.string.home_notification_message,
                    actionId = R.string.home_notification_action,
                    onAction = onEnableNotificationsClicked,
                )
            }
            AnimatedVisibility(state.showNoGamesCard) {
                HomeNotification(
                    titleId = R.string.home_empty_title,
                    messageId = R.string.home_empty_message,
                    actionId = R.string.home_empty_action,
                    onAction = onSetDirectoryClicked,
                    enabled = !state.indexInProgress,
                )
            }
            AnimatedVisibility(state.showNoMicrophonePermissionCard) {
                HomeNotification(
                    titleId = R.string.home_microphone_title,
                    messageId = R.string.home_microphone_message,
                    actionId = R.string.home_microphone_action,
                    onAction = onEnableMicrophoneClicked,
                )
            }
            AnimatedVisibility(state.showDesmumeDeprecatedCard) {
                HomeNotification(
                    titleId = R.string.home_notification_desmume_deprecated_title,
                    messageId = R.string.home_notification_desmume_deprecated_message,
                    actionId = R.string.home_notification_desmume_deprecated_action,
                    onAction = onOpenCoreSelection,
                )
            }
            val vertical = profile.verticalList
            HomeRow(skin, "Recentes", filter(state.recentGames), vertical, onGameClicked, onGameLongClick)
            HomeRow(skin, "Favoritos", filter(state.favoritesGames), vertical, onGameClicked, onGameLongClick)
            if (profile.showDiscover) {
                HomeRow(skin, "Descobrir", filter(state.discoveryGames), vertical, onGameClicked, onGameLongClick)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeRow(
    skin: SlimeSkin,
    title: String,
    games: List<Game>,
    vertical: Boolean,
    onGameClicked: (Game) -> Unit,
    onGameLongClick: (Game) -> Unit,
) {
    if (games.isEmpty()) {
        return
    }

    if (vertical) {
        // Grade de 3 colunas que rola junto com a tela.
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            SkinSectionTitle(skin, title)
            games.chunked(3).forEach { rowGames ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    rowGames.forEach { game ->
                        SkinGameTile(
                            skin = skin,
                            game = game,
                            onClick = { onGameClicked(game) },
                            onLongClick = { onGameLongClick(game) },
                            modifier = Modifier.weight(1f),
                            fill = true,
                        )
                    }
                    repeat(3 - rowGames.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        SkinSectionTitle(skin, title, Modifier.padding(horizontal = 18.dp))
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 6.dp),
        ) {
            items(games.size, key = { games[it].id }) { index ->
                val game = games[index]
                SkinGameTile(
                    skin = skin,
                    game = game,
                    onClick = { onGameClicked(game) },
                    onLongClick = { onGameLongClick(game) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun HomeNotification(
    titleId: Int,
    messageId: Int,
    actionId: Int,
    enabled: Boolean = true,
    onAction: () -> Unit = { },
) {
    ElevatedCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(titleId),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(messageId),
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(
                modifier = Modifier.align(Alignment.End),
                onClick = onAction,
                enabled = enabled,
            ) {
                Text(stringResource(id = actionId))
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Slime droid: cabeçalho no estilo escolhido na aba Perfil
// ---------------------------------------------------------------------------------------------

@Composable
private fun SlimeHomeHeader(
    skin: SlimeSkin,
    nickname: String,
    lastGame: Game?,
    onPlay: (Game) -> Unit,
) {
    val shell = skin.headerBg
    val base =
        if (shell != null) {
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(bottomStart = 30.dp, bottomEnd = 30.dp))
                .background(shell)
                .shellDots()
                .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 22.dp)
        } else {
            Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 18.dp)
        }
    Column(modifier = base) {
        SkinLogoRow(skin, nickname)
        if (lastGame != null) {
            SkinContinueCard(
                skin = skin,
                game = lastGame,
                systemName = systemName(lastGame.systemId),
                onPlay = onPlay,
                modifier = Modifier.padding(top = 18.dp, start = 4.dp, end = 4.dp),
            )
        }
    }
}

@Composable
private fun systemName(systemId: String): String? {
    val resId = remember(systemId) { runCatching { GameSystem.findById(systemId).shortTitleResId }.getOrNull() }
    return resId?.let { stringResource(it) }
}
