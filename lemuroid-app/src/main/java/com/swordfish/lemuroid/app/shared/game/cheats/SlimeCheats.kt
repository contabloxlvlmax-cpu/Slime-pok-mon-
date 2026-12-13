package com.swordfish.lemuroid.app.shared.game.cheats

import android.content.Context
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.LibretroDroid
import org.json.JSONArray
import org.json.JSONObject

/**
 * Slime droid: cheats no estilo My Boy (GameShark / Action Replay / CodeBreaker).
 * Cada jogo tem a sua lista, salva no celular. Os cheats ligados valem para TODAS as telas.
 */
data class Cheat(
    val name: String,
    val code: String,
    val enabled: Boolean = true,
)

object CheatCodes {
    sealed class Result {
        data class Ok(val code: String) : Result()

        data class Error(val message: String) : Result()
    }

    /**
     * Aceita o código como a pessoa cola (várias linhas, espaços, minúsculas) e devolve
     * no formato que o mGBA entende: linhas "XXXXXXXX YYYYYYYY" (ou "XXXXXXXX YYYY") unidas por "+".
     */
    fun normalize(raw: String): Result {
        val lines =
            raw.split('\n', '+', ';')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        if (lines.isEmpty()) return Result.Error("Digite o código")

        val out = mutableListOf<String>()
        lines.forEachIndexed { i, line ->
            val hex = line.replace(" ", "").replace("\t", "").replace(":", "").uppercase()
            if (!hex.all { it in '0'..'9' || it in 'A'..'F' }) {
                return Result.Error("Linha ${i + 1}: só pode ter 0-9 e A-F")
            }
            when (hex.length) {
                16 -> out += "${hex.substring(0, 8)} ${hex.substring(8)}"
                12 -> out += "${hex.substring(0, 8)} ${hex.substring(8)}"
                else -> return Result.Error("Linha ${i + 1}: tamanho inválido (use XXXXXXXX YYYYYYYY)")
            }
        }
        // Action Replay v3 / GameShark v3: um "patch" ocupa 2 linhas. Se a última linha for o
        // começo de um patch, faltou colar a linha do valor (o cheat não faria nada).
        val last = out.last()
        if (last.length == 17 && ParV3.isPatchHeader(last)) {
            return Result.Error("Código incompleto: falta a linha de baixo (esse tipo de código tem 2 linhas)")
        }
        return Result.Ok(out.joinToString("+"))
    }

    /** Linhas para mostrar na lista (uma por linha). */
    fun display(code: String): String = code.replace("+", "\n")
}

/** Decodificação do Action Replay v3 (a mesma que o mGBA usa) só para checar códigos. */
object ParV3 {
    private val SEEDS = intArrayOf(0x7AA9648F, 0x7FAE6994, 0xC0EFAAD5.toInt(), 0x42712C57)

    fun decrypt(
        op1: Int,
        op2: Int,
    ): Pair<Int, Int> {
        var a = op1
        var b = op2
        var sum = 0xC6EF3720.toInt()
        repeat(32) {
            b -= ((a shl 4) + SEEDS[2]) xor (a + sum) xor ((a ushr 5) + SEEDS[3])
            a -= ((b shl 4) + SEEDS[0]) xor (b + sum) xor ((b ushr 5) + SEEDS[1])
            sum -= 0x9E3779B9.toInt()
        }
        return a to b
    }

    /** "00000000 18xxxxxx"... depois de decodificado = começo de um patch de ROM. */
    fun isPatchHeader(line: String): Boolean {
        val op1 = line.substring(0, 8).toLong(16).toInt()
        val op2 = line.substring(9, 17).toLong(16).toInt()
        val (a, b) = decrypt(op1, op2)
        val type = b and 0xFE000000.toInt()
        return a == 0 && type in PATCH_TYPES
    }

    private val PATCH_TYPES = setOf(0x18000000, 0x1A000000, 0x1C000000, 0x1E000000)
}

/** Cabeçalho do ROM de GBA: nome, código do jogo e versão (0 = v1.0, 1 = v1.1). */
data class RomInfo(val title: String, val code: String, val version: Int) {
    fun describe(): String {
        val game =
            when (code) {
                "BPRE" -> "FireRed (EUA)"
                "BPGE" -> "LeafGreen (EUA)"
                "BPEE" -> "Emerald (EUA)"
                "AXVE" -> "Ruby (EUA)"
                "AXPE" -> "Sapphire (EUA)"
                else -> title.ifBlank { "Jogo" }
            }
        return "$game • código $code • versão 1.$version"
    }

    companion object {
        fun parse(header: ByteArray): RomInfo? {
            if (header.size < 0xBD) return null
            val title = String(header, 0xA0, 12, Charsets.US_ASCII).trim { it <= ' ' }
            val code = String(header, 0xAC, 4, Charsets.US_ASCII)
            if (!code.all { it.isLetterOrDigit() }) return null
            return RomInfo(title, code, header[0xBC].toInt() and 0xFF)
        }
    }
}

class CheatStore(context: Context) {
    private val prefs = context.getSharedPreferences("slime_cheats", Context.MODE_PRIVATE)

    fun load(gameKey: String): List<Cheat> {
        val json = prefs.getString(gameKey, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(json)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                Cheat(o.getString("name"), o.getString("code"), o.optBoolean("enabled", true))
            }
        }.getOrDefault(emptyList())
    }

    fun save(
        gameKey: String,
        cheats: List<Cheat>,
    ) {
        val array = JSONArray()
        cheats.forEach {
            array.put(
                JSONObject()
                    .put("name", it.name)
                    .put("code", it.code)
                    .put("enabled", it.enabled),
            )
        }
        prefs.edit().putString(gameKey, array.toString()).apply()
    }
}

/**
 * Aplica a lista no emulador desta tela. O mGBA ignora o "desligado" de cheats individuais,
 * então limpamos tudo e colocamos de volta só os ligados.
 */
fun GLRetroView.applySlimeCheats(codes: List<String>) {
    queueEvent {
        runCatching {
            LibretroDroid.resetCheat()
            codes.forEachIndexed { index, code -> LibretroDroid.setCheat(index, true, code) }
        }
    }
}
