package com.swordfish.lemuroid.app.mobile.feature.game

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.SlimeSkin
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.SlimeSkins
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.skinBackground
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.skinPanel
import com.swordfish.lemuroid.app.mobile.shared.compose.ui.style
import com.swordfish.lemuroid.app.shared.game.BaseGameScreenViewModel
import com.swordfish.lemuroid.app.shared.game.companion.Gen3Calc
import com.swordfish.lemuroid.app.shared.game.companion.Gen3Mon
import com.swordfish.lemuroid.app.shared.game.companion.Gen3Natures
import com.swordfish.lemuroid.app.shared.game.companion.Gen3Rom
import com.swordfish.lemuroid.app.shared.game.companion.Gen3Save
import com.swordfish.lemuroid.app.shared.game.companion.Gen3Types
import com.swordfish.lemuroid.app.shared.profile.SlimeProfile
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Slime droid — painel companheiro: time, batalha, PC, mochila e Pokédex lidos do jogo. */
@Composable
fun SlimeCompanionPanel(
    viewModel: BaseGameScreenViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val skin = remember { SlimeSkins.of(SlimeProfile.state(context).value.skin) }
    var rom by remember { mutableStateOf<Gen3Rom?>(null) }
    var save by remember { mutableStateOf<Gen3Save?>(null) }
    var loading by remember { mutableStateOf(true) }
    var tab by remember { mutableStateOf(0) }
    var detail by remember { mutableStateOf<Gen3Mon?>(null) }
    var detailEditable by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        rom = viewModel.companionRom()
        loading = false
        while (true) {
            viewModel.companionState()?.let { save = Gen3Save(it) }
            delay(1500)
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier.fillMaxSize().skinBackground(skin)) {
            Column(modifier = Modifier.fillMaxSize().padding(top = 24.dp)) {
                // Cabeçalho
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(skin.t("Companheiro"), style = skin.style(skin.sectionSp, skin.sectionColor), modifier = Modifier.weight(1f))
                    Text(
                        skin.t("Fechar"),
                        style = skin.style(skin.chipSp, skin.chipOnText),
                        modifier = Modifier.skinPanel(skin.chipOn).clickable { onDismiss() }.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                val trainer = save?.trainer()
                if (trainer != null) {
                    Text(
                        skin.t("${trainer.name} · ID ${"%05d".format(trainer.tid)} · ${trainer.hours}h${"%02d".format(trainer.minutes)}"),
                        style = skin.style(skin.smallSp, skin.muted, heading = false, bold = false),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                // Abas
                val tabs = listOf("Time", "Batalha", "Ações", "PC", "Mochila", "Pokédex")
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tabs.forEachIndexed { i, name ->
                        val on = i == tab
                        Text(
                            skin.t(name),
                            style = skin.style(skin.chipSp, if (on) skin.chipOnText else skin.chipOffText),
                            modifier =
                                Modifier
                                    .skinPanel(if (on) skin.chipOn else skin.chipOff)
                                    .clickable { tab = i }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }

                val r = rom
                val s = save
                Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                    when {
                        loading -> Info(skin, "Lendo o jogo…")
                        r == null || !r.supported || s == null || !s.supported ->
                            Info(skin, "O painel funciona nos jogos de GBA da 3ª geração: FireRed, LeafGreen, Emerald, Ruby e Sapphire (e traduções/hacks feitas em cima deles).")
                        else ->
                            when (tab) {
                                0 -> {
                                    HealButton(skin, viewModel)
                                    PartyTab(skin, r, s.party()) {
                                        detail = it
                                        detailEditable = true
                                    }
                                }
                                1 -> BattleTab(skin, r, s.party(), s.enemyParty()) {
                                    detail = it
                                    detailEditable = false
                                }
                                2 -> ActionsTab(skin, viewModel)
                                3 -> BoxesTab(skin, r, s) {
                                    detail = it
                                    detailEditable = false
                                }
                                4 -> BagTab(skin, r, s)
                                else -> DexTab(skin, r, s)
                            }
                    }
                    Spacer(Modifier.height(32.dp))
                }
            }
            val d = detail
            val r = rom
            if (d != null && r != null) MonDetail(skin, r, d, if (detailEditable) viewModel else null) { detail = null }
        }
    }
}

@Composable
private fun HealButton(
    skin: SlimeSkin,
    viewModel: BaseGameScreenViewModel,
) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val engineOn = remember { viewModel.slimeEngineVersion() >= 1 }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp)
                .skinPanel(if (engineOn) skin.chipOn else skin.chipOff)
                .clickable(enabled = !busy && engineOn) {
                    busy = true
                    scope.launch {
                        val msg = viewModel.healParty()
                        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                        busy = false
                    }
                }
                .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            skin.t(if (engineOn) "❤ Centro Pokémon: curar o time" else "Centro Pokémon: precisa do motor Slime"),
            style = skin.style(skin.smallSp, if (engineOn) skin.chipOnText else skin.chipOffText),
            modifier = Modifier.weight(1f),
        )
        Text(
            skin.t(if (engineOn) "motor Slime ✓" else "motor ✗"),
            style = skin.style(skin.smallSp * 0.8f, if (engineOn) skin.chipOnText else skin.chipOffText, heading = false, bold = false),
        )
    }
}

@Composable
private fun Info(
    skin: SlimeSkin,
    text: String,
) {
    Text(
        skin.t(text),
        style = skin.style(skin.smallSp, skin.text, heading = false, bold = false),
        modifier = Modifier.fillMaxWidth().skinPanel(skin.card).padding(14.dp),
    )
}

@Composable
private fun TypeChip(
    skin: SlimeSkin,
    type: Int,
) {
    Text(
        skin.t(Gen3Types.name(type)),
        style = skin.style(skin.smallSp * 0.85f, Color.White, heading = false),
        modifier =
            Modifier
                .clip(RoundedCornerShape(if (skin.upper) 0.dp else 8.dp))
                .background(Color(Gen3Types.COLORS.getOrElse(type) { 0xFF888888 }))
                .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

private fun displayName(
    rom: Gen3Rom,
    mon: Gen3Mon,
): String = if (mon.isEgg) "Ovo" else mon.nickname.ifBlank { rom.speciesName(mon.species) }

private fun levelOf(
    rom: Gen3Rom,
    mon: Gen3Mon,
): Int = mon.level ?: rom.base(mon.species)?.let { com.swordfish.lemuroid.app.shared.game.companion.Gen3Growth.levelFor(it.growthRate, mon.exp) } ?: 1

/** Linha de um Pokémon: nome, nível, tipos, HP. */
@Composable
private fun MonRow(
    skin: SlimeSkin,
    rom: Gen3Rom,
    mon: Gen3Mon,
    onClick: () -> Unit,
) {
    val base = rom.base(mon.species)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 5.dp)
                .skinPanel(skin.card)
                .clickable { onClick() }
                .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                skin.t((if (mon.shiny) "✨ " else "") + displayName(rom, mon)),
                style = skin.style(skin.nameSp * 0.85f, skin.cardText),
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(skin.t("Nv ${levelOf(rom, mon)}"), style = skin.style(skin.smallSp, skin.cardMuted, heading = false))
        }
        Row(modifier = Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (base != null && !mon.isEgg) {
                TypeChip(skin, base.type1)
                if (base.type2 != base.type1) TypeChip(skin, base.type2)
            }
            Spacer(Modifier.weight(1f))
            Text(
                skin.t("IVs ${mon.ivTotal}/186"),
                style = skin.style(skin.smallSp * 0.9f, skin.continueColor, heading = false),
            )
        }
        val hp = mon.hp
        val maxHp = mon.stats?.get(0)
        if (hp != null && maxHp != null && maxHp > 0) {
            val f = (hp.toFloat() / maxHp).coerceIn(0f, 1f)
            Box(modifier = Modifier.padding(top = 8.dp).fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(skin.cardMuted.copy(alpha = 0.25f))) {
                Box(
                    Modifier.fillMaxWidth(f).height(8.dp).background(
                        when {
                            f > 0.5f -> Color(0xFF4CD964)
                            f > 0.2f -> Color(0xFFFFCC00)
                            else -> Color(0xFFFF3B30)
                        },
                    ),
                )
            }
            Text(skin.t("HP $hp/$maxHp"), style = skin.style(skin.smallSp * 0.85f, skin.cardMuted, heading = false, bold = false))
        }
    }
}

@Composable
private fun PartyTab(
    skin: SlimeSkin,
    rom: Gen3Rom,
    party: List<Gen3Mon>,
    onOpen: (Gen3Mon) -> Unit,
) {
    if (party.isEmpty()) {
        Info(skin, "Nenhum Pokémon no time ainda.")
        return
    }
    party.forEach { MonRow(skin, rom, it) { onOpen(it) } }
    Text(
        skin.t("Toque num Pokémon para ver IVs, EVs, natureza e golpes."),
        style = skin.style(skin.smallSp, skin.muted, heading = false, bold = false),
        modifier = Modifier.padding(top = 6.dp),
    )
}

// ---------------------------------------------------------------------------------------------
// Batalha
// ---------------------------------------------------------------------------------------------

private data class MoveScore(val move: Int, val score: Double, val eff: Double)

private fun bestMove(
    rom: Gen3Rom,
    attacker: Gen3Mon,
    t1: Int,
    t2: Int,
): MoveScore? {
    val base = rom.base(attacker.species) ?: return null
    return attacker.moves.filter { it > 0 }.mapNotNull { m ->
        val info = rom.move(m) ?: return@mapNotNull null
        if (info.power <= 1) return@mapNotNull null
        val type = if (m == 237) attacker.hiddenPowerType else info.type
        val power = if (m == 237) attacker.hiddenPowerPower else info.power
        val eff = Gen3Types.against(type, t1, t2)
        val stab = if (type == base.type1 || type == base.type2) 1.5 else 1.0
        MoveScore(m, power * eff * stab * (info.accuracy.coerceAtLeast(1) / 100.0).coerceAtMost(1.0), eff)
    }.maxByOrNull { it.score }
}

private fun effText(eff: Double) =
    when {
        eff == 0.0 -> "não afeta"
        eff >= 4.0 -> "4x super efetivo"
        eff >= 2.0 -> "super efetivo"
        eff < 1.0 -> "pouco efetivo"
        else -> "normal"
    }

@Composable
private fun BattleTab(
    skin: SlimeSkin,
    rom: Gen3Rom,
    party: List<Gen3Mon>,
    enemies: List<Gen3Mon>,
    onOpen: (Gen3Mon) -> Unit,
) {
    val foe = enemies.firstOrNull { (it.hp ?: 0) > 0 } ?: enemies.firstOrNull()
    if (foe == null) {
        Info(skin, "Entre numa batalha: aqui aparecem o Pokémon inimigo, as fraquezas dele e o melhor golpe para usar.")
        return
    }
    val base = rom.base(foe.species)
    MonRow(skin, rom, foe) { onOpen(foe) }
    if (foe.shiny) Info(skin, "✨ ESSE É SHINY!")

    if (base != null) {
        val profile = Gen3Types.defensiveProfile(base.type1, base.type2)
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).skinPanel(skin.card).padding(12.dp)) {
            Text(skin.t("Fraquezas e resistências"), style = skin.style(skin.smallSp, skin.cardText))
            listOf(
                "4x" to profile.filter { it.second >= 4.0 },
                "2x" to profile.filter { it.second == 2.0 },
                "½x" to profile.filter { it.second in 0.01..0.5 && it.second > 0.25 },
                "¼x" to profile.filter { it.second in 0.01..0.25 },
                "0x" to profile.filter { it.second == 0.0 },
            ).filter { it.second.isNotEmpty() }.forEach { (label, list) ->
                Row(modifier = Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(skin.t(label), style = skin.style(skin.smallSp, skin.continueColor), modifier = Modifier.width(40.dp))
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        list.forEach { TypeChip(skin, it.first) }
                    }
                }
            }
        }

        // Sugestão: melhor Pokémon do time e melhor golpe
        val options =
            party.filter { (it.hp ?: 0) > 0 && !it.isEgg }.mapNotNull { mon ->
                bestMove(rom, mon, base.type1, base.type2)?.let { mon to it }
            }.sortedByDescending { it.second.score }
        val lead = party.firstOrNull { (it.hp ?: 0) > 0 && !it.isEgg }
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).skinPanel(skin.card).padding(12.dp)) {
            Text(skin.t("Sugestão"), style = skin.style(skin.smallSp, skin.cardText))
            if (lead != null) {
                val bm = bestMove(rom, lead, base.type1, base.type2)
                Text(
                    skin.t(
                        if (bm != null) {
                            "Com ${displayName(rom, lead)}: use ${rom.moveName(bm.move)} (${effText(bm.eff)})"
                        } else {
                            "${displayName(rom, lead)} não tem golpe de dano."
                        },
                    ),
                    style = skin.style(skin.smallSp, skin.cardText, heading = false, bold = false),
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            options.firstOrNull()?.let { (mon, ms) ->
                if (mon !== lead) {
                    Text(
                        skin.t("Melhor do time: ${displayName(rom, mon)} com ${rom.moveName(ms.move)} (${effText(ms.eff)})"),
                        style = skin.style(skin.smallSp, skin.continueColor, heading = false),
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }

    if (enemies.size > 1) {
        Text(skin.t("Time do adversário"), style = skin.style(skin.sectionSp * 0.8f, skin.sectionColor), modifier = Modifier.padding(top = 10.dp))
        enemies.forEach { MonRow(skin, rom, it) { onOpen(it) } }
    }
}

// ---------------------------------------------------------------------------------------------
// PC, mochila, Pokédex
// ---------------------------------------------------------------------------------------------

@Composable
private fun BoxesTab(
    skin: SlimeSkin,
    rom: Gen3Rom,
    save: Gen3Save,
    onOpen: (Gen3Mon) -> Unit,
) {
    val boxes = remember(save) { save.boxes() }
    if (boxes.isEmpty()) {
        Info(skin, "Não deu para ler o PC.")
        return
    }
    var box by remember { mutableStateOf(save.currentBox().coerceIn(0, boxes.size - 1)) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
        Text(
            skin.t("◀"),
            style = skin.style(skin.chipSp, skin.chipOffText),
            modifier = Modifier.skinPanel(skin.chipOff).clickable { box = (box + boxes.size - 1) % boxes.size }.padding(10.dp),
        )
        Text(
            skin.t("${boxes[box].first} (${boxes[box].second.count { it != null }}/30)"),
            style = skin.style(skin.smallSp, skin.text),
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
        )
        Text(
            skin.t("▶"),
            style = skin.style(skin.chipSp, skin.chipOffText),
            modifier = Modifier.skinPanel(skin.chipOff).clickable { box = (box + 1) % boxes.size }.padding(10.dp),
        )
    }
    val mons = boxes[box].second
    mons.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            row.forEach { mon ->
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(64.dp)
                            .skinPanel(skin.card)
                            .let { if (mon != null) it.clickable { onOpen(mon) } else it }
                            .padding(6.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (mon != null) {
                        Text(
                            skin.t((if (mon.shiny) "✨" else "") + displayName(rom, mon)),
                            style = skin.style(skin.smallSp * 0.9f, skin.cardText),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            skin.t("Nv ${levelOf(rom, mon)} · IV ${mon.ivTotal}"),
                            style = skin.style(skin.smallSp * 0.8f, skin.cardMuted, heading = false, bold = false),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
    val shinies = boxes.flatMap { b -> b.second.filterNotNull().filter { it.shiny }.map { b.first to it } }
    if (shinies.isNotEmpty()) {
        Text(skin.t("✨ Shinies no PC: ${shinies.size}"), style = skin.style(skin.smallSp, skin.continueColor), modifier = Modifier.padding(top = 12.dp))
        shinies.forEach { (boxName, mon) ->
            Text(
                skin.t("${displayName(rom, mon)} · $boxName"),
                style = skin.style(skin.smallSp, skin.text, heading = false, bold = false),
                modifier = Modifier.clickable { onOpen(mon) }.padding(vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun BagTab(
    skin: SlimeSkin,
    rom: Gen3Rom,
    save: Gen3Save,
) {
    val bag = save.bag()
    if (bag == null) {
        Info(skin, "Não deu para ler a mochila.")
        return
    }
    bag.money?.let { Info(skin, "Dinheiro: ₽$it") }
    var open by remember { mutableStateOf<Int?>(null) }
    bag.pockets.forEach { (name, items) ->
        Text(skin.t("$name (${items.size})"), style = skin.style(skin.sectionSp * 0.8f, skin.sectionColor), modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
        if (items.isEmpty()) {
            Text(skin.t("vazio"), style = skin.style(skin.smallSp, skin.muted, heading = false, bold = false))
        }
        items.forEach { it ->
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .skinPanel(skin.card)
                        .clickable { open = if (open == it.item) null else it.item }
                        .padding(10.dp),
            ) {
                Row {
                    Text(skin.t(rom.itemName(it.item)), style = skin.style(skin.smallSp, skin.cardText), modifier = Modifier.weight(1f))
                    Text(skin.t("x${it.quantity}"), style = skin.style(skin.smallSp, skin.cardMuted, heading = false))
                }
                if (open == it.item) {
                    Text(
                        rom.itemDescription(it.item),
                        style = skin.style(skin.smallSp * 0.9f, skin.cardMuted, heading = false, bold = false),
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DexTab(
    skin: SlimeSkin,
    rom: Gen3Rom,
    save: Gen3Save,
) {
    val (seen, caught) = remember(save) { save.pokedex() }
    var filter by remember { mutableStateOf(0) }
    Info(skin, "Vistos: ${seen.size} · Capturados: ${caught.size} (de 386)")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
        listOf("Todos", "Capturados", "Faltam").forEachIndexed { i, n ->
            Text(
                skin.t(n),
                style = skin.style(skin.chipSp, if (filter == i) skin.chipOnText else skin.chipOffText),
                modifier = Modifier.skinPanel(if (filter == i) skin.chipOn else skin.chipOff).clickable { filter = i }.padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
    val list =
        (1..386).filter {
            when (filter) {
                1 -> it in caught
                2 -> it !in caught
                else -> true
            }
        }
    list.forEach { n ->
        val species = rom.speciesForNational(n)
        val mark =
            when (n) {
                in caught -> "●"
                in seen -> "○"
                else -> " "
            }
        val name = if (n in seen || n in caught) rom.speciesName(species) else "?????"
        Text(
            skin.t("$mark ${"%03d".format(n)} $name"),
            style = skin.style(skin.smallSp, if (n in caught) skin.text else skin.muted, heading = false, bold = n in caught),
            modifier = Modifier.padding(vertical = 2.dp),
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Detalhe de um Pokémon
// ---------------------------------------------------------------------------------------------

@Composable
private fun MonDetail(
    skin: SlimeSkin,
    rom: Gen3Rom,
    mon: Gen3Mon,
    editor: BaseGameScreenViewModel?,
    onClose: () -> Unit,
) {
    val base = rom.base(mon.species)
    val level = levelOf(rom, mon)
    val stats = mon.stats ?: base?.let { Gen3Calc.stats(it.stats, mon.ivs, mon.evs, level, mon.nature) }
    val labels = listOf("HP", "Ataque", "Defesa", "Velocidade", "Atq. Esp.", "Def. Esp.")
    val effect = Gen3Natures.effect(mon.nature)

    Box(modifier = Modifier.fillMaxSize().background(Color(0x99000000)).clickable { onClose() }, contentAlignment = Alignment.BottomCenter) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(10.dp)
                    .skinPanel(skin.card)
                    .clickable(enabled = false) {}
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    skin.t((if (mon.shiny) "✨ " else "") + displayName(rom, mon)),
                    style = skin.style(skin.nameSp, skin.cardText),
                    modifier = Modifier.weight(1f),
                )
                Text(skin.t("✖"), style = skin.style(skin.nameSp, skin.cardMuted), modifier = Modifier.clickable { onClose() }.padding(6.dp))
            }
            Text(
                skin.t("${rom.speciesName(mon.species)} · Nv $level" + if (mon.heldItem > 0) " · segura ${rom.itemName(mon.heldItem)}" else ""),
                style = skin.style(skin.smallSp, skin.cardMuted, heading = false, bold = false),
            )
            if (base != null) {
                Row(modifier = Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TypeChip(skin, base.type1)
                    if (base.type2 != base.type1) TypeChip(skin, base.type2)
                }
                val ability = if (mon.abilityBit == 1 && base.ability2 != 0) base.ability2 else base.ability1
                Text(skin.t("Habilidade: ${rom.abilityName(ability)}"), style = skin.style(skin.smallSp, skin.cardText, heading = false, bold = false))
            }
            Text(
                skin.t(
                    "Natureza: ${Gen3Natures.NAMES_PT[mon.nature]} (${Gen3Natures.NAMES[mon.nature]})" +
                        (effect?.let { " +${labels[it.first + 1]} -${labels[it.second + 1]}" } ?: " neutra"),
                ),
                style = skin.style(skin.smallSp, skin.cardText, heading = false, bold = false),
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                skin.t("Poder Oculto: ${Gen3Types.name(mon.hiddenPowerType)} ${mon.hiddenPowerPower} · Amizade ${mon.friendship}"),
                style = skin.style(skin.smallSp, skin.cardText, heading = false, bold = false),
                modifier = Modifier.padding(top = 4.dp),
            )

            // Tabela de stats / IVs / EVs
            Row(modifier = Modifier.padding(top = 12.dp)) {
                listOf("" to 1.6f, "Stat" to 1f, "IV" to 1f, "EV" to 1f).forEach { (h, w) ->
                    Text(skin.t(h), style = skin.style(skin.smallSp * 0.9f, skin.cardMuted), modifier = Modifier.weight(w))
                }
            }
            labels.forEachIndexed { i, l ->
                val iv = mon.ivs[i]
                val color =
                    when {
                        effect != null && i > 0 && effect.first == i - 1 -> Color(0xFFFF5A5A)
                        effect != null && i > 0 && effect.second == i - 1 -> Color(0xFF5A8CFF)
                        else -> skin.cardText
                    }
                Row(modifier = Modifier.padding(vertical = 2.dp)) {
                    Text(skin.t(l), style = skin.style(skin.smallSp * 0.9f, color, heading = false), modifier = Modifier.weight(1.6f))
                    Text("${stats?.get(i) ?: "-"}", style = skin.style(skin.smallSp * 0.9f, skin.cardText, heading = false), modifier = Modifier.weight(1f))
                    Text(
                        if (iv == 31) "31★" else "$iv",
                        style = skin.style(skin.smallSp * 0.9f, if (iv >= 25) skin.continueColor else skin.cardText, heading = false),
                        modifier = Modifier.weight(1f),
                    )
                    Text("${mon.evs[i]}", style = skin.style(skin.smallSp * 0.9f, skin.cardText, heading = false, bold = false), modifier = Modifier.weight(1f))
                }
            }
            Text(
                skin.t("IVs: ${mon.ivTotal}/186 (${mon.ivTotal * 100 / 186}%) · EVs: ${mon.evs.sum()}/510"),
                style = skin.style(skin.smallSp, skin.continueColor),
                modifier = Modifier.padding(top = 6.dp),
            )

            // Golpes
            Text(skin.t("Golpes"), style = skin.style(skin.smallSp, skin.cardText), modifier = Modifier.padding(top = 12.dp))
            mon.moves.forEachIndexed { i, m ->
                if (m <= 0) return@forEachIndexed
                val info = rom.move(m)
                Row(modifier = Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(skin.t(rom.moveName(m)), style = skin.style(skin.smallSp, skin.cardText, heading = false), modifier = Modifier.weight(1f))
                    if (info != null) {
                        TypeChip(skin, if (m == 237) mon.hiddenPowerType else info.type)
                        Text(
                            skin.t(" ${if (info.power > 1) info.power else "-"} · ${mon.pp[i]}PP"),
                            style = skin.style(skin.smallSp * 0.85f, skin.cardMuted, heading = false, bold = false),
                        )
                    }
                }
            }
            if (editor != null && !mon.isEgg) {
                val context = LocalContext.current
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                Row(modifier = Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!mon.shiny) {
                        ActionChip(skin, "✨ Tornar shiny") {
                            scope.launch {
                                val msg = editor.editPartyMon(mon.pid, makeShiny = true, perfectIvs = false)
                                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                                onClose()
                            }
                        }
                    }
                    if (mon.ivTotal < 186) {
                        ActionChip(skin, "💪 IVs perfeitos") {
                            scope.launch {
                                val msg = editor.editPartyMon(mon.pid, makeShiny = false, perfectIvs = true)
                                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                                onClose()
                            }
                        }
                    }
                }
            }
            Text(
                skin.t("Treinador original: ${mon.otName} · ID ${"%05d".format(mon.otId and 0xFFFF)} · nível de captura ${mon.metLevel}"),
                style = skin.style(skin.smallSp * 0.85f, skin.cardMuted, heading = false, bold = false),
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

@Composable
private fun ActionChip(
    skin: SlimeSkin,
    label: String,
    onClick: () -> Unit,
) {
    Text(
        skin.t(label),
        style = skin.style(skin.chipSp, skin.chipOnText),
        modifier = Modifier.skinPanel(skin.chipOn).clickable { onClick() }.padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** Ações do motor Slime: PC em qualquer lugar, Repel infinito, chance de shiny. */
@Composable
private fun ActionsTab(
    skin: SlimeSkin,
    viewModel: BaseGameScreenViewModel,
) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val engineOn = remember { viewModel.slimeEngineVersion() >= 1 }
    if (!engineOn) {
        Info(skin, "As ações precisam do motor Slime, que vem dentro do app. Se aparecer isso, me avise.")
        return
    }
    fun toast(msg: String) = android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()

    // PC
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).skinPanel(skin.card).padding(12.dp)) {
        Text(skin.t("💻 PC em qualquer lugar"), style = skin.style(skin.smallSp, skin.cardText))
        Text(
            skin.t("Abre o PC de Pokémon de onde você estiver (fora de batalha e de menus)."),
            style = skin.style(skin.smallSp * 0.9f, skin.cardMuted, heading = false, bold = false),
            modifier = Modifier.padding(vertical = 6.dp),
        )
        ActionChip(skin, "Abrir o PC") { scope.launch { toast(viewModel.openPcAnywhere()) } }
    }

    // Repel
    val repel = viewModel.isInfiniteRepel().collectAsState().value
    var steps by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(repel) {
        while (true) {
            steps = viewModel.repelSteps()
            delay(1000)
        }
    }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).skinPanel(skin.card).padding(12.dp)) {
        Text(skin.t("🛡 Repel infinito"), style = skin.style(skin.smallSp, skin.cardText))
        Text(
            skin.t("Afasta Pokémon mais fracos que o primeiro do time, sem gastar Repel. Passos de Repel agora: ${steps ?: "-"}"),
            style = skin.style(skin.smallSp * 0.9f, skin.cardMuted, heading = false, bold = false),
            modifier = Modifier.padding(vertical = 6.dp),
        )
        ActionChip(skin, if (repel) "Ligado ✓ (toque para desligar)" else "Ligar") {
            viewModel.setInfiniteRepel(!repel)
            toast(if (!repel) "Repel infinito ligado" else "Repel infinito desligado")
        }
    }

    // Chance de shiny
    val odds = viewModel.getShinyOdds().collectAsState().value
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).skinPanel(skin.card).padding(12.dp)) {
        Text(skin.t("✨ Chance de shiny (selvagens)"), style = skin.style(skin.smallSp, skin.cardText))
        Text(
            skin.t("Quantos Pokémon selvagens até sair um shiny, em média. 8192 é o normal do jogo. Vale na tela principal."),
            style = skin.style(skin.smallSp * 0.9f, skin.cardMuted, heading = false, bold = false),
            modifier = Modifier.padding(vertical = 6.dp),
        )
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(8192, 4096, 1024, 512, 128).forEach { n ->
                val on = n == odds
                Text(
                    skin.t("1/$n"),
                    style = skin.style(skin.chipSp, if (on) skin.chipOnText else skin.chipOffText),
                    modifier =
                        Modifier
                            .skinPanel(if (on) skin.chipOn else skin.chipOff)
                            .clickable {
                                viewModel.setShinyOdds(n)
                                toast(if (n == 8192) "Chance normal" else "Chance de shiny: 1 em $n")
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
    Text(
        skin.t("Também no Time: toque num Pokémon para curar, tornar shiny ou deixar IVs perfeitos."),
        style = skin.style(skin.smallSp * 0.9f, skin.muted, heading = false, bold = false),
        modifier = Modifier.padding(top = 8.dp),
    )
}
