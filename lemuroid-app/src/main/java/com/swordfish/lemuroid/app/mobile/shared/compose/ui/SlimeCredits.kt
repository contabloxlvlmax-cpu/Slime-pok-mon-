package com.swordfish.lemuroid.app.mobile.shared.compose.ui

import androidx.compose.ui.graphics.RectangleShape

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.lib.library.db.entity.Game
import kotlinx.coroutines.delay

/**
 * Slime droid: créditos do criador e link do grupo de WhatsApp.
 */
object SlimeCredits {
    const val CREATOR = "Alexandre Gabriel"
    const val PIX_KEY = "81996143997"
    const val PIX_KEY_PRETTY = "(81) 99614-3997"

    /** Meta de apoio para o desenvolvimento (em reais). */
    const val GOAL_REAIS = 110
    const val WHATSAPP_GROUP_URL = "https://chat.whatsapp.com/JUOqemLLGQn4ylQvd0G46z"

    val WhatsAppGreen = Color(0xFF25D366)
    val SlimeGreen = Color(0xFF5BE37A)
    val SlimePurple = Color(0xFF24133F)
    val SlimePurpleLight = Color(0xFF4B2A82)

    val PixPink = Color(0xFFE91E8C)

    fun copyPixKey(context: Context) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Chave Pix", PIX_KEY))
        Toast.makeText(context, "Chave Pix copiada!", Toast.LENGTH_SHORT).show()
    }

    fun openWhatsAppGroup(context: Context) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(WHATSAPP_GROUP_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { Toast.makeText(context, "Não consegui abrir o link do grupo", Toast.LENGTH_SHORT).show() }
    }
}

/** Botão verde do grupo (ícone de conversa + texto). */
@Composable
fun WhatsAppGroupButton(
    text: String = "Grupo no WhatsApp",
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Row(
        modifier =
            modifier
                .clip(RoundedCornerShape(50))
                .background(SlimeCredits.WhatsAppGreen)
                .clickable { SlimeCredits.openWhatsAppGroup(context) }
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Chat, contentDescription = "WhatsApp", tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

/** Janela de doação: explica, mostra a chave Pix e copia com um toque. */
@Composable
fun PixDonateDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Apoie o Slime droid") },
        text = {
            Column {
                Text(
                    "O app é grátis e feito por uma pessoa só. Se quiser ajudar o projeto a continuar, " +
                        "qualquer valor via Pix é bem-vindo. Obrigado!",
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Meta: R$ ${SlimeCredits.GOAL_REAIS} para o desenvolvimento",
                    fontWeight = FontWeight.Bold,
                    color = SlimeCredits.PixPink,
                )
                Spacer(Modifier.height(14.dp))
                Text("Chave Pix (celular):", fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(SlimeCredits.PixPink.copy(alpha = 0.14f))
                            .clickable { SlimeCredits.copyPixKey(context) }
                            .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        SlimeCredits.PIX_KEY_PRETTY,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = SlimeCredits.PixPink,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text("Toque na chave para copiar.", fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { SlimeCredits.copyPixKey(context) }) { Text("Copiar chave") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )
}

/** Botão rosa "Apoiar com Pix" que abre a janela de doação. */
@Composable
fun PixDonateButton(
    text: String = "Apoiar com Pix",
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Row(
        modifier =
            modifier
                .clip(RoundedCornerShape(50))
                .background(SlimeCredits.PixPink)
                .clickable { open = true }
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Favorite, contentDescription = "Pix", tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
    if (open) PixDonateDialog { open = false }
}

/** "Criado por Alexandre Gabriel" + botão do grupo. */
@Composable
fun CreatorCredit(modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "Criado por ${SlimeCredits.CREATOR}",
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        WhatsAppGroupButton()
        Spacer(Modifier.height(8.dp))
        PixDonateButton()
    }
}

/** Faixa fixa embaixo do app: "Entre no grupo para novas atualizações". */
@Composable
fun WhatsAppGroupBar(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val skin = LocalSlimeSkin.current
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .background(skin.waBg)
                .clickable { SlimeCredits.openWhatsAppGroup(context) }
                .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(26.dp)
                    .clip(if (skin.upper) RectangleShape else CircleShape)
                    .background(skin.waIconBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Chat, contentDescription = "WhatsApp", tint = skin.waIconFg, modifier = Modifier.size(15.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(
            skin.t(if (skin.upper) "Entre no grupo p/ atualizações" else "Entre no grupo para novas atualizações"),
            style = skin.style(if (skin.upper) 8.sp else 12.sp, skin.waText),
            maxLines = 1,
        )
    }
}

/** Abertura do app: logo do slime + créditos. Some sozinha (ou com um toque). */
@Composable
fun SlimeSplash(onFinished: () -> Unit) {
    LaunchedEffect(Unit) {
        delay(SPLASH_MS)
        onFinished()
    }
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(SlimeCredits.SlimePurpleLight, SlimeCredits.SlimePurple)))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { onFinished() },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(modifier = Modifier.size(168.dp).clip(RoundedCornerShape(36.dp))) {
                Image(
                    painter = painterResource(R.drawable.slime_launcher_background),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
                Image(
                    painter = painterResource(R.drawable.lemuroid_launcher_foreground),
                    contentDescription = "Slime droid",
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.height(20.dp))
            Text("Slime droid", color = SlimeCredits.SlimeGreen, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(28.dp))
            CreatorCredit()
        }
    }
}

/** Tela enquanto o jogo carrega: capa do jogo + créditos. */
@Composable
fun SlimeGameLoading(game: Game) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(SlimeCredits.SlimePurpleLight, SlimeCredits.SlimePurple)))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp),
        ) {
            LemuroidGameImage(
                modifier = Modifier.width(190.dp).clip(RoundedCornerShape(20.dp)),
                game = game,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                game.displayName(),
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            CircularProgressIndicator(color = SlimeCredits.SlimeGreen)
            Spacer(Modifier.height(28.dp))
            CreatorCredit()
        }
    }
}

private const val SPLASH_MS = 2500L
