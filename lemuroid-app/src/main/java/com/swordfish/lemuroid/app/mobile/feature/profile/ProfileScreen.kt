package com.swordfish.lemuroid.app.mobile.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.CreatorCredit
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.LocalSlimeSkin
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.PixelSlime
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.SkinSectionTitle
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.SkinStatsRow
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.PixDonateDialog
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.SlimeCredits
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.SlimeSkin
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.SlimeSkins
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.shellDots
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.skinBackground
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.skinPanel
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.style
import com.swordfish.lemuroid.app.shared.profile.SlimeProfile
import com.swordfish.lemuroid.app.shared.stats.SlimeStats
import com.swordfish.lemuroid.app.utils.android.ComposableLifecycle

private const val MAX_NICK = 16

/** Slime droid: aba Perfil. Apelido, contadores, escolha do visual e o que aparece na tela inicial. */
@Composable
fun ProfileScreen(
    modifier: Modifier = Modifier,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val skin = LocalSlimeSkin.current
    val profile by SlimeProfile.state(context).collectAsState()
    var stats by remember { mutableStateOf(SlimeStats.read(context)) }
    var history by remember { mutableStateOf(SlimeStats.history(context)) }
    var week by remember { mutableStateOf(SlimeStats.lastDays(context, 7)) }
    var editingNick by remember { mutableStateOf(false) }
    var showPix by remember { mutableStateOf(false) }

    ComposableLifecycle { _, event ->
        if (event == Lifecycle.Event.ON_RESUME) {
            stats = SlimeStats.read(context)
            history = SlimeStats.history(context)
            week = SlimeStats.lastDays(context, 7)
        }
    }

    Box(modifier = modifier.fillMaxSize().skinBackground(skin)) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            ProfileHero(skin, profile.nickname) { editingNick = true }

            SkinStatsRow(skin, stats, Modifier.padding(horizontal = 18.dp))
            if (stats.shinies > 0) {
                val every = stats.attempts / stats.shinies
                Text(
                    skin.t("Média: 1 shiny a cada %,d resets".format(every).replace(',', '.')),
                    style = skin.style(skin.smallSp, skin.muted, heading = false, bold = false),
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
            }

            SkinSectionTitle(skin, "Estatísticas", Modifier.padding(horizontal = 18.dp))
            HuntStatsPanel(skin, week, history)

            SkinSectionTitle(skin, "Visual do app", Modifier.padding(horizontal = 18.dp))
            val skins = SlimeProfile.Skin.values().toList()
            skins.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    pair.forEach { id ->
                        SkinPreviewCard(
                            preview = SlimeSkins.of(id),
                            selected = profile.skin == id,
                            current = skin,
                            modifier = Modifier.weight(1f),
                        ) { SlimeProfile.update(context) { it.copy(skin = id) } }
                    }
                }
            }

            SkinSectionTitle(skin, "Tela inicial", Modifier.padding(horizontal = 18.dp))
            Column(
                modifier = Modifier.padding(horizontal = 18.dp).fillMaxWidth().skinPanel(skin.card).padding(vertical = 4.dp),
            ) {
                ToggleRow(skin, "Mostrar contadores de shiny", profile.showStats) { v ->
                    SlimeProfile.update(context) { it.copy(showStats = v) }
                }
                ToggleRow(skin, "Mostrar filtro por console", profile.showConsoleFilter) { v ->
                    SlimeProfile.update(context) { it.copy(showConsoleFilter = v) }
                }
                ToggleRow(skin, "Mostrar fileira Descobrir", profile.showDiscover) { v ->
                    SlimeProfile.update(context) { it.copy(showDiscover = v) }
                }
                ToggleRow(skin, "Lista de jogos na vertical (grade)", profile.verticalList) { v ->
                    SlimeProfile.update(context) { it.copy(verticalList = v) }
                }
            }

            SkinSectionTitle(skin, "Mais", Modifier.padding(horizontal = 18.dp))
            Column(
                modifier = Modifier.padding(horizontal = 18.dp).fillMaxWidth().skinPanel(skin.card),
            ) {
                ActionRow(skin, Icons.Filled.Settings, "Configurações do emulador", onOpenSettings)
                ActionRow(skin, Icons.Filled.Chat, "Grupo do WhatsApp") { SlimeCredits.openWhatsAppGroup(context) }
                ActionRow(skin, Icons.Filled.Favorite, "Apoiar o projeto (Pix)") { showPix = true }
            }

            CreatorCredit(Modifier.fillMaxWidth().padding(top = 4.dp))
        }
    }

    if (showPix) PixDonateDialog { showPix = false }

    if (editingNick) {
        NicknameDialog(
            initial = profile.nickname,
            onDismiss = { editingNick = false },
            onSave = { nick ->
                SlimeProfile.update(context) { it.copy(nickname = nick.trim().take(MAX_NICK)) }
                editingNick = false
            },
        )
    }
}

@Composable
private fun ProfileHero(
    skin: SlimeSkin,
    nickname: String,
    onEditNick: () -> Unit,
) {
    val shell = skin.headerBg
    val base =
        if (shell != null) {
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(bottomStart = 30.dp, bottomEnd = 30.dp))
                .background(shell)
                .shellDots()
                .padding(vertical = 24.dp)
        } else {
            Modifier.fillMaxWidth().padding(top = 24.dp)
        }
    val onHeader = if (shell != null) skin.headerText else skin.text
    Column(modifier = base, horizontalAlignment = Alignment.CenterHorizontally) {
        PixelSlime(skin.slime, width = 112.dp)
        Row(
            modifier = Modifier.padding(top = 16.dp).clickable { onEditNick() }.padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                skin.t(nickname.ifBlank { "Seu apelido" }),
                style = skin.style(skin.titleSp, if (nickname.isBlank()) skin.muted else skin.titleColor)
                    .copy(shadow = skin.titleShadow),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Filled.Edit, "Editar apelido", tint = onHeader, modifier = Modifier.padding(start = 8.dp).size(18.dp))
        }
        Text(
            skin.t("Caçador de shiny"),
            style = skin.style(skin.taglineSp, if (shell != null) skin.headerText else skin.taglineColor, glow = skin.neonGrid),
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Miniatura de cada visual, desenhada com as cores e a fonte dele. */
@Composable
private fun SkinPreviewCard(
    preview: SlimeSkin,
    selected: Boolean,
    current: SlimeSkin,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val outline = if (selected) current.chipOn.fill.takeIf { it != Color.Transparent } ?: current.chipOnText else current.muted.copy(alpha = 0.35f)
    Column(
        modifier =
            modifier
                .clip(shape)
                .border(if (selected) 3.dp else 1.dp, outline, shape)
                .clickable { onClick() },
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .skinBackground(preview)
                    .let { m -> preview.headerBg?.let { m.background(it).shellDots() } ?: m },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                PixelSlime(preview.slime, width = 44.dp)
                Spacer(Modifier.height(8.dp))
                Text(
                    "SLIME",
                    style =
                        preview.style(preview.titleSp * 0.75f, preview.titleColor)
                            .copy(shadow = preview.titleShadow),
                )
                Row(modifier = Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(preview.statA.panel.fill, preview.statB.value, preview.continueColor, preview.navOn).forEach { c ->
                        Box(Modifier.size(10.dp).clip(CircleShape).background(c).border(1.dp, Color(0x33000000), CircleShape))
                    }
                }
            }
            if (selected) {
                Box(
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).clip(CircleShape).background(Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Check, "Selecionado", tint = Color(0xFF1B1030), modifier = Modifier.size(16.dp))
                }
            }
        }
        Text(
            current.t(preview.id.label),
            style = current.style(current.smallSp, current.text, heading = false),
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.fillMaxWidth().background(current.bg.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun ToggleRow(
    skin: SlimeSkin,
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            skin.t(label),
            style = skin.style(skin.smallSp, skin.cardText, heading = false, bold = false),
            modifier = Modifier.weight(1f).padding(end = 10.dp),
        )
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors =
                SwitchDefaults.colors(
                    checkedThumbColor = skin.navOnIcon,
                    checkedTrackColor = skin.navIndicator.copy(alpha = 1f),
                    checkedBorderColor = skin.navIndicator.copy(alpha = 1f),
                    uncheckedThumbColor = skin.cardMuted,
                    uncheckedTrackColor = Color.Transparent,
                    uncheckedBorderColor = skin.cardMuted,
                ),
        )
    }
}

@Composable
private fun ActionRow(
    skin: SlimeSkin,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 14.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = skin.continueColor, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(skin.t(label), style = skin.style(skin.smallSp, skin.cardText, heading = false))
    }
}

@Composable
private fun NicknameDialog(
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Seu apelido") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(MAX_NICK) },
                singleLine = true,
                label = { Text("Até $MAX_NICK letras") },
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Salvar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

private fun modeLabel(mode: String) =
    when (mode) {
        "STARTER" -> "inicial"
        "GRASS" -> "grama"
        "FISHING" -> "pesca"
        "STATIC" -> "lendário"
        "GIFT" -> "presente"
        else -> mode.lowercase()
    }

@Composable
private fun HuntStatsPanel(
    skin: SlimeSkin,
    week: List<Pair<String, Long>>,
    history: List<SlimeStats.ShinyRecord>,
) {
    var showAll by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.padding(horizontal = 18.dp).fillMaxWidth().skinPanel(skin.card).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Resets / encontros por dia (barras)
        Text(skin.t("Resets e encontros por dia"), style = skin.style(skin.smallSp, skin.cardText))
        val max = (week.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)
        Row(
            modifier = Modifier.fillMaxWidth().height(110.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            week.forEach { (day, n) ->
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    if (n > 0) {
                        Text(
                            if (n >= 1000) "${n / 1000}k" else n.toString(),
                            style = skin.style(skin.smallSp * 0.8f, skin.cardMuted, heading = false, bold = false),
                            maxLines = 1,
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height((70f * n / max).coerceAtLeast(if (n > 0) 4f else 2f).dp)
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(if (n > 0) skin.continueColor else skin.cardMuted.copy(alpha = 0.3f)),
                    )
                    Text(
                        day.takeLast(2),
                        style = skin.style(skin.smallSp * 0.8f, skin.cardMuted, heading = false, bold = false),
                    )
                }
            }
        }

        if (history.isEmpty()) {
            Text(
                skin.t("Nenhum shiny achado pelo AUTO ainda. Quando sair, ele aparece aqui."),
                style = skin.style(skin.smallSp, skin.cardMuted, heading = false, bold = false),
            )
            return@Column
        }

        // Recordes
        val fastest = history.minByOrNull { it.encounters }
        val slowest = history.maxByOrNull { it.encounters }
        val avg = history.map { it.encounters }.average().toInt()
        fastest?.let {
            Text(
                skin.t("⚡ Mais rápido: ${it.name} com ${it.encounters}"),
                style = skin.style(skin.smallSp, skin.cardText, heading = false),
            )
        }
        slowest?.let {
            Text(
                skin.t("🐢 Mais demorado: ${it.name} com ${it.encounters}"),
                style = skin.style(skin.smallSp, skin.cardText, heading = false),
            )
        }
        Text(
            skin.t("📊 Média: $avg por shiny (o normal é 8192)"),
            style = skin.style(skin.smallSp, skin.cardText, heading = false),
        )

        // Histórico
        Text(skin.t("Shinies achados pelo AUTO"), style = skin.style(skin.smallSp, skin.cardText))
        val fmt = remember { java.text.SimpleDateFormat("dd/MM/yy", java.util.Locale.getDefault()) }
        val shown = if (showAll) history else history.take(5)
        shown.forEach { r ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("✨", style = skin.style(skin.smallSp, skin.cardText, heading = false))
                Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(
                        skin.t(r.name),
                        style = skin.style(skin.smallSp, skin.cardText),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        skin.t("${r.encounters} · ${modeLabel(r.mode)} · ${fmt.format(java.util.Date(r.at))}"),
                        style = skin.style(skin.smallSp * 0.85f, skin.cardMuted, heading = false, bold = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (history.size > 5) {
            Text(
                skin.t(if (showAll) "Mostrar menos" else "Ver todos (${history.size})"),
                style = skin.style(skin.smallSp, skin.continueColor),
                modifier = Modifier.clickable { showAll = !showAll }.padding(vertical = 4.dp),
            )
        }
    }
}
