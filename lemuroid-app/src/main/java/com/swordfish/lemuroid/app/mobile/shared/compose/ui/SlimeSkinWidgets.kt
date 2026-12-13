package com.swordfish.lemuroid.app.mobile.shared.compose.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.swordfish.lemuroid.app.shared.stats.SlimeStats
import com.swordfish.lemuroid.lib.library.db.entity.Game

/** Slime + "SLIME DROID" + frase do tema (ou o apelido do caçador). */
@Composable
fun SkinLogoRow(
    skin: SlimeSkin,
    nickname: String,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        PixelSlime(skin.slime, width = 52.dp)
        Column(modifier = Modifier.padding(start = 12.dp)) {
            Text(
                "SLIME DROID",
                style = skin.style(skin.titleSp, skin.titleColor).copy(shadow = skin.titleShadow, letterSpacing = skin.titleSp * 0.06f),
            )
            val nick = nickname.trim()
            val rainbow = skin.taglineRainbow
            val tagline =
                buildAnnotatedString {
                    if (rainbow != null) {
                        skin.tagline.forEachIndexed { i, c ->
                            withStyle(SpanStyle(color = rainbow[i % rainbow.size])) { append(c) }
                        }
                        if (nick.isNotEmpty()) append("  ·  ${skin.t(nick)}")
                    } else {
                        append(if (nick.isNotEmpty()) skin.t("Caçador: $nick") else skin.t(skin.tagline))
                    }
                }
            Text(
                tagline,
                style = skin.style(skin.taglineSp, skin.taglineColor, glow = skin.neonGrid),
                modifier = Modifier.padding(top = 5.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun SkinPlayButton(skin: SlimeSkin) {
    when (skin.playStyle) {
        PlayStyle.CURSOR ->
            Text("▶", style = skin.style(skin.titleSp, skin.playFg), modifier = Modifier.padding(horizontal = 6.dp))
        PlayStyle.SQUARE ->
            Box(Modifier.size(44.dp).background(skin.playBg), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.PlayArrow, "Jogar", tint = skin.playFg, modifier = Modifier.size(26.dp))
            }
        PlayStyle.CIRCLE ->
            Box(
                Modifier
                    .size(50.dp)
                    .drawBehind { skin.playShadow?.let { drawCircle(it, size.minDimension / 2, center + Offset(0f, 4.dp.toPx())) } }
                    .clip(CircleShape)
                    .background(skin.playBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, "Jogar", tint = skin.playFg, modifier = Modifier.size(30.dp))
            }
        PlayStyle.RING ->
            Box(
                Modifier
                    .size(48.dp)
                    .neonGlow(skin.playFg, 24.dp)
                    .clip(CircleShape)
                    .border(2.dp, skin.playFg, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, "Jogar", tint = skin.playFg, modifier = Modifier.size(28.dp))
            }
    }
}

/** Cartão "Continuar" com o último jogo. */
@Composable
fun SkinContinueCard(
    skin: SlimeSkin,
    game: Game,
    systemName: String?,
    onPlay: (Game) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .skinPanel(skin.card)
                .clickable { onPlay(game) }
                .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LemuroidGameImage(modifier = Modifier.size(68.dp).skinPanel(skin.cover), game = game)
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(skin.continueLabel, style = skin.style(skin.labelSp, skin.continueColor).copy(letterSpacing = skin.labelSp * 0.1f))
            Text(
                skin.t(game.displayName()),
                style = skin.style(skin.nameSp, skin.cardText, heading = false),
                modifier = Modifier.padding(vertical = 5.dp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (systemName != null) {
                Text(skin.t(systemName), style = skin.style(skin.smallSp, skin.cardMuted, heading = false, bold = false))
            }
        }
        SkinPlayButton(skin)
    }
}

@Composable
fun SkinStatCard(
    skin: SlimeSkin,
    stat: SkinStat,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.skinPanel(stat.panel).padding(12.dp)) {
        Text(skin.t(label), style = skin.style(skin.statLabelSp, stat.label, bold = false))
        Text(
            value,
            style = skin.style(skin.statSp, stat.value, glow = stat.valueGlow).copy(fontFamily = skin.statFont),
            modifier = Modifier.padding(top = 8.dp),
            maxLines = 1,
        )
    }
}

@Composable
fun SkinStatsRow(
    skin: SlimeSkin,
    stats: SlimeStats.Stats,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        SkinStatCard(skin, skin.statA, "Shinies achados", skin.shinyFormat(stats.shinies.toLong()), Modifier.weight(1f))
        SkinStatCard(skin, skin.statB, "Resets no total", skin.resetFormat(stats.attempts), Modifier.weight(1f))
    }
}

@Composable
fun SkinChip(
    skin: SlimeSkin,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .skinPanel(if (selected) skin.chipOn else skin.chipOff)
                .clickable { onClick() }
                .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(skin.t(label), style = skin.style(skin.chipSp, if (selected) skin.chipOnText else skin.chipOffText))
    }
}

@Composable
fun SkinSectionTitle(
    skin: SlimeSkin,
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        skin.t(title),
        style = skin.style(skin.sectionSp, skin.sectionColor).copy(letterSpacing = skin.sectionSp * 0.08f),
        modifier = modifier,
    )
}

/** Capa do jogo com o nome embaixo, no estilo do tema. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SkinGameTile(
    skin: SlimeSkin,
    game: Game,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    fill: Boolean = false,
) {
    Column(modifier = if (fill) modifier else modifier.width(112.dp)) {
        LemuroidGameImage(
            modifier =
                (if (fill) Modifier.fillMaxWidth().aspectRatio(1f) else Modifier.size(112.dp))
                    .skinPanel(skin.cover)
                    .combinedClickable(onClick = onClick, onLongClick = onLongClick),
            game = game,
        )
        Text(
            skin.t(game.displayName()),
            style = skin.style(skin.tileSp, skin.text, heading = false, bold = false),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}
