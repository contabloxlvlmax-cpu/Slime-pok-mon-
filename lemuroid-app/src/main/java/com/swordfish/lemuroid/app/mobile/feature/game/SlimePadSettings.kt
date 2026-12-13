package com.swordfish.lemuroid.app.mobile.feature.game

import android.content.Context
import android.content.pm.ActivityInfo
import org.json.JSONObject

/** Ajuste de um botão (ou do direcional inteiro): deslocamento em unidades de desenho e tamanho. */
data class PadTweak(val dx: Float = 0f, val dy: Float = 0f, val scale: Float = 1f)

/** Personalização do controle My Boy para uma orientação/console. */
data class PadCustom(
    val tweaks: Map<String, PadTweak> = emptyMap(),
    val opacity: Float = 1f,
)

enum class SlimeOrientation(val label: String, val androidValue: Int) {
    AUTO("Seguir o celular (trava de rotação vale)", ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED),
    SENSOR("Girar sozinho (ignora a trava)", ActivityInfo.SCREEN_ORIENTATION_SENSOR),
    PORTRAIT("Em pé", ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT),
    LANDSCAPE("Deitado", ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE),
}

enum class SlimeScaling(val label: String, val hint: String) {
    ORIGINAL("Proporção original", "Maior possível sem distorcer"),
    STRETCH("Esticar", "Enche a tela inteira (deitado)"),
    INTEGER("Pixel perfeito", "Pixels todos do mesmo tamanho, imagem mais nítida"),
    ZOOM("Tela cheia (mapa expandido)", "Deitado: mostra mais mapa dos lados sem cortar nada (FireRed, LeafGreen, Emerald)"),
}

data class SlimeScreenMode(
    val orientation: SlimeOrientation = SlimeOrientation.AUTO,
    val scaling: SlimeScaling = SlimeScaling.ORIGINAL,
)

/** Guarda modo de tela e controles personalizados (o jogo roda no processo :game, por isso SharedPreferences). */
object SlimePadSettings {
    private const val PREFS = "slime_pad"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun padKey(
        landscape: Boolean,
        gba: Boolean,
    ) = (if (landscape) "land" else "port") + "_" + (if (gba) "gba" else "gb")

    fun readPad(
        context: Context,
        key: String,
    ): PadCustom =
        runCatching {
            val raw = prefs(context).getString("pad_$key", null) ?: return PadCustom()
            val json = JSONObject(raw)
            val tweaks = mutableMapOf<String, PadTweak>()
            val t = json.optJSONObject("tweaks") ?: JSONObject()
            t.keys().forEach { id ->
                val o = t.getJSONObject(id)
                tweaks[id] = PadTweak(o.optDouble("dx", 0.0).toFloat(), o.optDouble("dy", 0.0).toFloat(), o.optDouble("s", 1.0).toFloat())
            }
            PadCustom(tweaks, json.optDouble("opacity", 1.0).toFloat())
        }.getOrDefault(PadCustom())

    fun savePad(
        context: Context,
        key: String,
        custom: PadCustom,
    ) {
        val t = JSONObject()
        custom.tweaks.forEach { (id, tw) ->
            t.put(id, JSONObject().put("dx", tw.dx.toDouble()).put("dy", tw.dy.toDouble()).put("s", tw.scale.toDouble()))
        }
        val json = JSONObject().put("tweaks", t).put("opacity", custom.opacity.toDouble())
        prefs(context).edit().putString("pad_$key", json.toString()).apply()
    }

    /** Tamanho usado antes de ligar o Zoom pelo anel, para voltar a ele ao desligar. */
    fun readPrevScaling(context: Context): SlimeScaling {
        val v = prefs(context).getString("prev_scaling", null)
        return runCatching { SlimeScaling.valueOf(v ?: "") }.getOrDefault(SlimeScaling.ORIGINAL)
            .takeIf { it != SlimeScaling.ZOOM } ?: SlimeScaling.ORIGINAL
    }

    fun savePrevScaling(
        context: Context,
        scaling: SlimeScaling,
    ) {
        prefs(context).edit().putString("prev_scaling", scaling.name).apply()
    }

    fun readScreenMode(context: Context): SlimeScreenMode {
        val p = prefs(context)
        return SlimeScreenMode(
            orientation = runCatching { SlimeOrientation.valueOf(p.getString("orientation", null) ?: "") }.getOrDefault(SlimeOrientation.AUTO),
            scaling = runCatching { SlimeScaling.valueOf(p.getString("scaling", null) ?: "") }.getOrDefault(SlimeScaling.ORIGINAL),
        )
    }

    fun saveScreenMode(
        context: Context,
        mode: SlimeScreenMode,
    ) {
        prefs(context).edit()
            .putString("orientation", mode.orientation.name)
            .putString("scaling", mode.scaling.name)
            .apply()
    }
}
