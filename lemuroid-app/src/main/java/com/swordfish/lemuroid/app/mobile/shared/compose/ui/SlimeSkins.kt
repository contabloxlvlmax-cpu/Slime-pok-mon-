package com.swordfish.lemuroid.app.mobile.shared.compose.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.shared.profile.SlimeProfile

// -------------------------------------------------------------------------------------------------
// Slime droid: os 4 visuais escolhidos na aba Perfil
// -------------------------------------------------------------------------------------------------

object SlimeFonts {
    val PressStart = FontFamily(Font(R.font.slime_press_start))
    val Silkscreen =
        FontFamily(
            Font(R.font.slime_silkscreen, FontWeight.Normal),
            Font(R.font.slime_silkscreen_bold, FontWeight.Bold),
        )
    val Orbitron =
        FontFamily(
            Font(R.font.slime_orbitron, FontWeight.Normal),
            Font(R.font.slime_orbitron_bold, FontWeight.Bold),
        )
}

/** Caixa estilizada: fundo, borda, sombra dura, brilho neon ou borda dupla de RPG. */
data class SkinPanel(
    val fill: Color = Color.Transparent,
    val border: Color = Color.Transparent,
    val borderWidth: Dp = 0.dp,
    val radius: Dp = 0.dp,
    val shadow: Color? = null,
    val shadowX: Dp = 0.dp,
    val shadowY: Dp = 0.dp,
    val glow: Color? = null,
    val doubleBorder: Color? = null,
)

data class SkinStat(
    val panel: SkinPanel,
    val label: Color,
    val value: Color,
    val valueGlow: Boolean = false,
)

enum class PlayStyle { SQUARE, CIRCLE, CURSOR, RING }

/** Cores do slime em pixel art: contorno, corpo, brilho, sombra. */
data class SlimePalette(val outline: Color, val body: Color, val shine: Color, val dark: Color)

data class SlimeSkin(
    val id: SlimeProfile.Skin,
    val bg: Color,
    val text: Color,
    val muted: Color,
    val headingFont: FontFamily,
    val bodyFont: FontFamily,
    val statFont: FontFamily,
    val upper: Boolean,
    // tamanhos
    val titleSp: TextUnit,
    val taglineSp: TextUnit,
    val labelSp: TextUnit,
    val nameSp: TextUnit,
    val smallSp: TextUnit,
    val statSp: TextUnit,
    val statLabelSp: TextUnit,
    val sectionSp: TextUnit,
    val chipSp: TextUnit,
    val tileSp: TextUnit,
    // título "SLIME DROID"
    val titleColor: Color,
    val titleShadow: Shadow?,
    val tagline: String,
    val taglineColor: Color,
    val taglineRainbow: List<Color>? = null,
    // cabeçalho (só o GBC tem a "carcaça")
    val headerBg: Brush? = null,
    val headerDots: Boolean = false,
    val headerText: Color = text,
    // cartões
    val card: SkinPanel,
    val cardText: Color,
    val cardMuted: Color,
    val continueLabel: String,
    val continueColor: Color,
    val playStyle: PlayStyle,
    val playBg: Color,
    val playFg: Color,
    val playShadow: Color? = null,
    val statA: SkinStat,
    val statB: SkinStat,
    val shinyFormat: (Long) -> String,
    val resetFormat: (Long) -> String,
    val chipOn: SkinPanel,
    val chipOnText: Color,
    val chipOff: SkinPanel,
    val chipOffText: Color,
    val sectionColor: Color,
    val cover: SkinPanel,
    // barras
    val barBg: Color,
    val barText: Color,
    val navOn: Color,
    val navOff: Color,
    val navIndicator: Color,
    val navOnIcon: Color,
    val waBg: Color,
    val waText: Color,
    val waIconBg: Color,
    val waIconFg: Color,
    // efeitos
    val scanlines: Boolean = false,
    val neonGrid: Boolean = false,
    val slime: SlimePalette,
    val isDark: Boolean,
) {
    fun t(s: String) = if (upper) s.uppercase() else s
}

private fun dots(n: Long) = "%,d".format(n).replace(',', '.')

object SlimeSkins {
    private val GbDarkest = Color(0xFF0F380F)
    private val GbDark = Color(0xFF306230)
    private val GbLight = Color(0xFF8BAC0F)
    private val GbLightest = Color(0xFF9BBC0F)

    val GameBoy =
        SlimeSkin(
            id = SlimeProfile.Skin.GAMEBOY,
            bg = GbLightest, text = GbDarkest, muted = GbDark,
            headingFont = SlimeFonts.PressStart, bodyFont = SlimeFonts.PressStart, statFont = SlimeFonts.PressStart,
            upper = true,
            titleSp = 14.sp, taglineSp = 7.sp, labelSp = 8.sp, nameSp = 10.sp, smallSp = 7.sp,
            statSp = 15.sp, statLabelSp = 7.sp, sectionSp = 10.sp, chipSp = 8.sp, tileSp = 7.sp,
            titleColor = GbDarkest, titleShadow = null,
            tagline = "Bora caçar shiny?", taglineColor = GbDark,
            card = SkinPanel(fill = GbLight, border = GbDarkest, borderWidth = 3.dp, shadow = GbDark, shadowX = 4.dp, shadowY = 4.dp),
            cardText = GbDarkest, cardMuted = GbDark,
            continueLabel = "CONTINUAR", continueColor = GbDarkest,
            playStyle = PlayStyle.SQUARE, playBg = GbDarkest, playFg = GbLightest,
            statA = SkinStat(SkinPanel(fill = GbLight, border = GbDarkest, borderWidth = 3.dp, shadow = GbDark, shadowX = 4.dp, shadowY = 4.dp), GbDarkest, GbDarkest),
            statB = SkinStat(SkinPanel(fill = GbLight, border = GbDarkest, borderWidth = 3.dp, shadow = GbDark, shadowX = 4.dp, shadowY = 4.dp), GbDarkest, GbDarkest),
            shinyFormat = { "%03d".format(it) }, resetFormat = { it.toString() },
            chipOn = SkinPanel(fill = GbDarkest, border = GbDarkest, borderWidth = 3.dp), chipOnText = GbLightest,
            chipOff = SkinPanel(border = GbDarkest, borderWidth = 3.dp), chipOffText = GbDarkest,
            sectionColor = GbDarkest,
            cover = SkinPanel(border = GbDarkest, borderWidth = 3.dp),
            barBg = GbLight, barText = GbDarkest,
            navOn = GbDarkest, navOff = GbDark, navIndicator = GbDarkest, navOnIcon = GbLightest,
            waBg = GbDark, waText = GbLightest, waIconBg = GbDarkest, waIconFg = GbLightest,
            scanlines = true,
            slime = SlimePalette(GbDarkest, GbLight, GbLightest, GbDark),
            isDark = false,
        )

    private val GrapeDark = Color(0xFF5B3A9B)
    private val Ink = Color(0xFF2B2140)
    private val Berry = Color(0xFFD3245A)
    private val Lemon = Color(0xFFF7C600)
    private val Lime = Color(0xFF8CC63F)
    private val Teal = Color(0xFF18A3A3)

    val GameBoyColor =
        SlimeSkin(
            id = SlimeProfile.Skin.GBC,
            bg = Color(0xFFEFEAF7), text = Ink, muted = Color(0xFF7A6F8E),
            headingFont = SlimeFonts.Silkscreen, bodyFont = FontFamily.Default, statFont = SlimeFonts.PressStart,
            upper = false,
            titleSp = 22.sp, taglineSp = 12.sp, labelSp = 10.sp, nameSp = 16.sp, smallSp = 11.sp,
            statSp = 20.sp, statLabelSp = 11.sp, sectionSp = 15.sp, chipSp = 11.sp, tileSp = 12.sp,
            titleColor = Color.White, titleShadow = null,
            tagline = "COLOR", taglineColor = Color.White,
            taglineRainbow = listOf(Berry, Lemon, Lime, Teal, Color.White),
            headerBg = Brush.linearGradient(listOf(Color(0xFF6B4EA0), Color(0xFF50348C))),
            headerDots = true, headerText = Color.White,
            card = SkinPanel(fill = Color.White, radius = 22.dp, shadow = Color(0x2E000000), shadowY = 6.dp),
            cardText = Ink, cardMuted = Color(0xFF7A6F8E),
            continueLabel = "CONTINUAR", continueColor = Berry,
            playStyle = PlayStyle.CIRCLE, playBg = Berry, playFg = Color.White, playShadow = Color(0xFF8E1238),
            statA = SkinStat(SkinPanel(fill = Lemon, radius = 20.dp, shadow = Color(0x26000000), shadowY = 5.dp), Ink, Ink),
            statB = SkinStat(SkinPanel(fill = Teal, radius = 20.dp, shadow = Color(0x26000000), shadowY = 5.dp), Color.White, Color.White),
            shinyFormat = { dots(it) }, resetFormat = { dots(it) },
            chipOn = SkinPanel(fill = Teal, radius = 999.dp, shadow = Color(0xFF0E6D6D), shadowY = 3.dp), chipOnText = Color.White,
            chipOff = SkinPanel(fill = Color.White, radius = 999.dp, shadow = Color(0xFFD8D0E8), shadowY = 3.dp), chipOffText = GrapeDark,
            sectionColor = GrapeDark,
            cover = SkinPanel(radius = 14.dp, shadow = Color(0x26000000), shadowY = 4.dp),
            barBg = Color.White, barText = GrapeDark,
            navOn = GrapeDark, navOff = Color(0xFF9A90AD), navIndicator = Berry, navOnIcon = Color.White,
            waBg = Lime, waText = Color.White, waIconBg = Color.White, waIconFg = Lime,
            slime = SlimePalette(Color(0xFF2B1B49), Lime, Color(0xFFE9FFD0), Color(0xFF4F8A1D)),
            isDark = false,
        )

    private val NesRed = Color(0xFFFC3800)
    private val NesGold = Color(0xFFF8B800)
    private val NesGreen = Color(0xFF00B800)
    private val NesBlue = Color(0xFF0000A8)
    private val NesGray = Color(0xFFBCBCBC)

    val EightBit =
        SlimeSkin(
            id = SlimeProfile.Skin.NES,
            bg = Color.Black, text = Color.White, muted = NesGray,
            headingFont = SlimeFonts.PressStart, bodyFont = SlimeFonts.PressStart, statFont = SlimeFonts.PressStart,
            upper = true,
            titleSp = 15.sp, taglineSp = 8.sp, labelSp = 8.sp, nameSp = 10.sp, smallSp = 7.sp,
            statSp = 16.sp, statLabelSp = 7.sp, sectionSp = 10.sp, chipSp = 8.sp, tileSp = 7.sp,
            titleColor = NesGold, titleShadow = Shadow(NesRed, Offset(6f, 6f), 0f),
            tagline = "Press start!", taglineColor = NesGray,
            card = SkinPanel(fill = NesBlue, doubleBorder = Color.White),
            cardText = Color.White, cardMuted = NesGray,
            continueLabel = "► CONTINUAR", continueColor = NesGold,
            playStyle = PlayStyle.CURSOR, playBg = Color.Transparent, playFg = Color.White,
            statA = SkinStat(SkinPanel(fill = Color.Black, doubleBorder = Color.White), NesGray, NesGold),
            statB = SkinStat(SkinPanel(fill = Color.Black, doubleBorder = Color.White), NesGray, NesGreen),
            shinyFormat = { "x%02d".format(it) }, resetFormat = { it.toString() },
            chipOn = SkinPanel(fill = NesRed, border = Color.White, borderWidth = 3.dp, shadow = Color.White, shadowX = 3.dp, shadowY = 3.dp),
            chipOnText = Color.White,
            chipOff = SkinPanel(fill = Color.Black, border = Color.White, borderWidth = 3.dp, shadow = NesRed, shadowX = 3.dp, shadowY = 3.dp),
            chipOffText = Color.White,
            sectionColor = NesGold,
            cover = SkinPanel(border = Color.White, borderWidth = 3.dp),
            barBg = Color.Black, barText = Color.White,
            navOn = NesGold, navOff = NesGray, navIndicator = NesRed, navOnIcon = Color.White,
            waBg = NesGreen, waText = Color.Black, waIconBg = Color.Black, waIconFg = NesGreen,
            slime = SlimePalette(Color(0xFF003000), NesGreen, Color.White, Color(0xFF005800)),
            isDark = true,
        )

    private val Pink = Color(0xFFFF2BD6)
    private val Cyan = Color(0xFF00F0FF)
    private val Yellow = Color(0xFFFFE14D)
    private val Mint = Color(0xFF39FF88)
    private val NeonLine = Color(0xFF3B2E7A)

    val Neon =
        SlimeSkin(
            id = SlimeProfile.Skin.NEON,
            bg = Color(0xFF07021A), text = Color(0xFFE9E6FF), muted = Color(0xFF9D97C7),
            headingFont = SlimeFonts.Orbitron, bodyFont = SlimeFonts.Orbitron, statFont = SlimeFonts.Orbitron,
            upper = false,
            titleSp = 22.sp, taglineSp = 11.sp, labelSp = 10.sp, nameSp = 15.sp, smallSp = 11.sp,
            statSp = 26.sp, statLabelSp = 10.sp, sectionSp = 14.sp, chipSp = 10.sp, tileSp = 11.sp,
            titleColor = Color.White, titleShadow = Shadow(Pink, Offset.Zero, 22f),
            tagline = "SHINY HUNT MODE", taglineColor = Cyan,
            card = SkinPanel(fill = Color(0x0AFFFFFF), border = Pink, borderWidth = 1.5.dp, radius = 18.dp, glow = Pink),
            cardText = Color.White, cardMuted = Color(0xFF9D97C7),
            continueLabel = "CONTINUAR", continueColor = Cyan,
            playStyle = PlayStyle.RING, playBg = Color.Transparent, playFg = Cyan,
            statA = SkinStat(SkinPanel(fill = Color(0x0AFFFFFF), border = Yellow, borderWidth = 1.5.dp, radius = 16.dp, glow = Yellow), Color(0xFF9D97C7), Yellow, true),
            statB = SkinStat(SkinPanel(fill = Color(0x0AFFFFFF), border = Mint, borderWidth = 1.5.dp, radius = 16.dp, glow = Mint), Color(0xFF9D97C7), Mint, true),
            shinyFormat = { dots(it) }, resetFormat = { dots(it) },
            chipOn = SkinPanel(border = Cyan, borderWidth = 1.5.dp, radius = 999.dp, glow = Cyan), chipOnText = Cyan,
            chipOff = SkinPanel(border = NeonLine, borderWidth = 1.5.dp, radius = 999.dp), chipOffText = Color(0xFF9D97C7),
            sectionColor = Color.White,
            cover = SkinPanel(border = NeonLine, borderWidth = 1.dp, radius = 12.dp),
            barBg = Color(0xFF0D0626), barText = Color.White,
            navOn = Pink, navOff = Color(0xFF7B74A6), navIndicator = Color(0x33FF2BD6), navOnIcon = Pink,
            waBg = Color(0xFF0B2A22), waText = Mint, waIconBg = Mint, waIconFg = Color(0xFF07021A),
            neonGrid = true,
            slime = SlimePalette(Pink, Mint, Color(0xFFEAFFF1), Color(0xFF00B85C)),
            isDark = true,
        )

    fun of(skin: SlimeProfile.Skin): SlimeSkin =
        when (skin) {
            SlimeProfile.Skin.GAMEBOY -> GameBoy
            SlimeProfile.Skin.GBC -> GameBoyColor
            SlimeProfile.Skin.NES -> EightBit
            SlimeProfile.Skin.NEON -> Neon
        }
}

val LocalSlimeSkin = staticCompositionLocalOf { SlimeSkins.Neon }

// -------------------------------------------------------------------------------------------------
// Modificadores
// -------------------------------------------------------------------------------------------------

fun Modifier.skinPanel(p: SkinPanel): Modifier {
    val shape = RoundedCornerShape(p.radius)
    var m = this
    if (p.shadow != null) {
        val c = p.shadow
        m =
            m.drawBehind {
                val r = p.radius.toPx().coerceAtMost(size.minDimension / 2f)
                drawRoundRect(c, Offset(p.shadowX.toPx(), p.shadowY.toPx()), size, CornerRadius(r))
            }
    }
    if (p.glow != null) m = m.neonGlow(p.glow, p.radius)
    m = m.clip(shape)
    if (p.doubleBorder != null) {
        m =
            m.background(p.doubleBorder).padding3()
                .background(Color.Black).padding3()
                .background(p.doubleBorder).padding3()
    }
    m = m.background(p.fill)
    if (p.borderWidth > 0.dp) m = m.border(p.borderWidth, p.border, shape)
    return m
}

private fun Modifier.padding3() = this.padding(3.dp)

fun Modifier.neonGlow(
    color: Color,
    radius: Dp,
): Modifier =
    drawBehind {
        val r = radius.toPx().coerceAtMost(size.minDimension / 2f)
        drawIntoCanvas { canvas ->
            val paint =
                Paint().asFrameworkPaint().apply {
                    isAntiAlias = true
                    style = android.graphics.Paint.Style.STROKE
                    strokeWidth = 2.dp.toPx()
                    this.color = color.toArgb()
                    setShadowLayer(12.dp.toPx(), 0f, 0f, color.copy(alpha = 0.8f).toArgb())
                }
            canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r, r, paint)
        }
    }

/** Fundo da tela inteira com os efeitos do tema (linhas de LCD, chão neon). */
fun Modifier.skinBackground(skin: SlimeSkin): Modifier {
    var m = this.background(skin.bg)
    if (skin.neonGrid) {
        m =
            m.drawBehind {
                val horizon = size.height * 0.55f
                val line = Color(0x4000F0FF)
                val stroke = 1.dp.toPx()
                // linhas horizontais cada vez mais espaçadas (perspectiva)
                var y = horizon
                var gap = 6.dp.toPx()
                while (y < size.height) {
                    drawLine(line, Offset(0f, y), Offset(size.width, y), stroke)
                    y += gap
                    gap *= 1.25f
                }
                // linhas que convergem para o centro do horizonte
                val cx = size.width / 2f
                for (i in -12..12) {
                    val bottomX = cx + i * size.width / 6f
                    drawLine(line, Offset(cx + i * 10.dp.toPx(), horizon), Offset(bottomX, size.height), stroke)
                }
                drawRect(
                    Brush.verticalGradient(listOf(Color.Transparent, Color(0x1FFF2BD6)), startY = horizon, endY = size.height),
                    Offset(0f, horizon),
                    Size(size.width, size.height - horizon),
                )
            }
    }
    if (skin.scanlines) {
        m =
            m.drawWithContent {
                drawContent()
                val step = 3.dp.toPx()
                val line = Color(0x0F0F380F)
                var y = 0f
                while (y < size.height) {
                    drawRect(line, Offset(0f, y), Size(size.width, step / 2f))
                    y += step
                }
            }
    }
    return m
}

/** Pontinhos da carcaça transparente do Game Boy Color. */
fun Modifier.shellDots(): Modifier =
    drawBehind {
        val step = 9.dp.toPx()
        val r = 1.dp.toPx()
        val c = Color(0x2EFFFFFF)
        var y = step / 2
        while (y < size.height) {
            var x = step / 2
            while (x < size.width) {
                drawCircle(c, r, Offset(x, y))
                x += step
            }
            y += step
        }
    }

// -------------------------------------------------------------------------------------------------
// Slime em pixel art (desenho próprio do Slime droid)
// -------------------------------------------------------------------------------------------------

private val SLIME_PIXELS =
    listOf(
        "....KKKKKKKK....",
        "..KKggggggggKK..",
        ".KggggggggwwggK.",
        "KggggggggggwwggK",
        "KggKKggggggKKggK",
        "KggKwggggggKwggK",
        "KggKKggggggKKggK",
        "KggggggKKggggggK",
        "KgggggggggggggdK",
        ".KddggggggggddK.",
        "..KKddddddddKK..",
        "....KKKKKKKK....",
    )

@Composable
fun PixelSlime(
    palette: SlimePalette,
    modifier: Modifier = Modifier,
    width: Dp = 48.dp,
) {
    Canvas(modifier = modifier.size(width, width * 12f / 16f)) {
        val px = size.width / 16f
        SLIME_PIXELS.forEachIndexed { y, row ->
            row.forEachIndexed { x, c ->
                val color =
                    when (c) {
                        'K' -> palette.outline
                        'g' -> palette.body
                        'w' -> palette.shine
                        'd' -> palette.dark
                        else -> null
                    }
                if (color != null) {
                    // +0.5px evita frestas entre os "pixels"
                    drawRect(color, Offset(x * px, y * px), Size(px + 0.5f, px + 0.5f))
                }
            }
        }
    }
}

fun SlimeSkin.style(
    size: TextUnit,
    color: Color,
    heading: Boolean = true,
    bold: Boolean = true,
    glow: Boolean = false,
): TextStyle =
    TextStyle(
        fontFamily = if (heading) headingFont else bodyFont,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        fontSize = size,
        color = color,
        lineHeight = size * 1.35f,
        shadow = if (glow) Shadow(color, Offset.Zero, 18f) else null,
    )
