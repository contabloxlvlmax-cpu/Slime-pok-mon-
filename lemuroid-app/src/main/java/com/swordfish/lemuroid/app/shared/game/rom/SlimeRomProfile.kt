package com.swordfish.lemuroid.app.shared.game.rom

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.CRC32

/**
 * Slime droid: resultado da "leitura da ROM". Guarda o que foi descoberto sobre aquele arquivo
 * (versão e onde o jogo guarda o time), para o AUTO e a detecção de shiny usarem.
 */
data class RomProfile(
    val crc: Long,
    val size: Int,
    val title: String,
    val code: String,
    val version: Int,
    val family: String,
    val language: String,
    val knownOriginal: Boolean,
    val playerParty: Long,
    val enemyParty: Long,
    val saveBlock1Ptr: Long,
    /** true = os endereços batem com o jogo original (nada a ajustar). */
    val standardLayout: Boolean,
    /** true = a leitura achou os endereços com segurança. */
    val confident: Boolean,
    val notes: List<String>,
) {
    fun toJson(): JSONObject =
        JSONObject().apply {
            put("crc", crc)
            put("size", size)
            put("title", title)
            put("code", code)
            put("version", version)
            put("family", family)
            put("language", language)
            put("knownOriginal", knownOriginal)
            put("playerParty", playerParty)
            put("enemyParty", enemyParty)
            put("saveBlock1Ptr", saveBlock1Ptr)
            put("standardLayout", standardLayout)
            put("confident", confident)
            put("notes", JSONArray(notes))
        }

    companion object {
        fun fromJson(o: JSONObject): RomProfile =
            RomProfile(
                crc = o.getLong("crc"),
                size = o.getInt("size"),
                title = o.optString("title"),
                code = o.optString("code"),
                version = o.optInt("version"),
                family = o.optString("family"),
                language = o.optString("language"),
                knownOriginal = o.optBoolean("knownOriginal"),
                playerParty = o.optLong("playerParty"),
                enemyParty = o.optLong("enemyParty"),
                saveBlock1Ptr = o.optLong("saveBlock1Ptr"),
                standardLayout = o.optBoolean("standardLayout", true),
                confident = o.optBoolean("confident"),
                notes = o.optJSONArray("notes")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
            )
    }
}

/** Perfis salvos em arquivos (um por ROM). Funciona em qualquer processo do app (jogo e cópias). */
object SlimeRomProfiles {
    @Volatile private var dir: File? = null
    private val cache = HashMap<Long, RomProfile?>()

    fun init(filesDir: File) {
        dir = File(filesDir, "slime_rom_profiles").also { it.mkdirs() }
    }

    private fun fileFor(crc: Long) = dir?.let { File(it, "%08x.json".format(crc)) }

    @Synchronized
    fun find(crc: Long): RomProfile? {
        if (cache.containsKey(crc)) return cache[crc]
        val p = runCatching { fileFor(crc)?.takeIf { it.exists() }?.readText()?.let { RomProfile.fromJson(JSONObject(it)) } }.getOrNull()
        cache[crc] = p
        return p
    }

    @Synchronized
    fun save(profile: RomProfile) {
        runCatching { fileFor(profile.crc)?.writeText(profile.toJson().toString()) }
        cache[profile.crc] = profile
    }
}

/**
 * Lê o arquivo da ROM por inteiro e descobre o que dá para saber sem rodar o jogo:
 * cabeçalho (título, código, versão), assinatura (CRC32) e onde ficam o time do jogador
 * e o ponteiro do SaveBlock1. Os endereços são achados contando quantas vezes o código do
 * jogo aponta para cada posição da RAM: o time é uma das posições mais usadas, e o time inimigo
 * fica sempre 600 bytes (6 Pokémon de 100 bytes) de distância dele.
 */
object RomAnalyzer {
    private data class Std(val player: Long, val enemy: Long, val sb1: Long, val enemyAfter: Boolean)

    private val FRLG = Std(0x02024284, 0x0202402C, 0x03005008, enemyAfter = false)
    private val EMERALD = Std(0x020244EC, 0x02024744, 0x03005D8C, enemyAfter = true)

    /** CRC32 das ROMs americanas originais (só para dizer "original" ou "modificada"). */
    private val ORIGINAL_CRCS =
        setOf(0xDD88761CL, 0x84EE4776L, 0xD69C96CCL, 0xDAFFECECL, 0x1F1C08FBL)

    fun analyze(
        rom: ByteArray,
        progress: (Float, String) -> Unit,
    ): RomProfile {
        require(rom.size >= 0xC0) { "Arquivo pequeno demais para ser uma ROM de GBA" }
        progress(0.15f, "Lendo o cabeçalho da ROM…")
        val title = String(rom, 0xA0, 12, Charsets.US_ASCII).trim { it == '\u0000' || it == ' ' }
        val code = String(rom, 0xAC, 4, Charsets.US_ASCII)
        val version = rom[0xBC].toInt() and 0xFF

        progress(0.30f, "Calculando a assinatura (CRC32)…")
        val crc = CRC32().also { it.update(rom) }.value

        progress(0.45f, "Identificando o jogo…")
        val family =
            when (code.take(3)) {
                "BPR" -> "FireRed"
                "BPG" -> "LeafGreen"
                "BPE" -> "Emerald"
                "AXV" -> "Ruby"
                "AXP" -> "Sapphire"
                else -> "Outro"
            }
        val language =
            when (code.getOrNull(3)) {
                'E' -> "Inglês (EUA)"
                'S' -> "Espanhol"
                'F' -> "Francês"
                'D' -> "Alemão"
                'I' -> "Italiano"
                'J' -> "Japonês"
                'P' -> "Europa"
                else -> "Desconhecido"
            }
        val notes = ArrayList<String>()
        val original = crc in ORIGINAL_CRCS
        notes += if (original) "ROM original conhecida." else "ROM traduzida ou modificada (assinatura diferente da original)."

        val std =
            when (family) {
                "FireRed", "LeafGreen" -> FRLG
                "Emerald" -> EMERALD
                else -> null
            }
        if (std == null) {
            notes += if (family == "Outro") "Não é um Pokémon de GBA reconhecido: o app roda o jogo normalmente, sem os recursos de caça." else "Ruby/Sapphire: usa os endereços padrão."
            progress(1f, "Pronto")
            return RomProfile(crc, rom.size, title, code, version, family, language, original, 0, 0, 0, true, true, notes)
        }

        progress(0.60f, "Procurando onde o jogo guarda o time…")
        val ewram = IntArray(0x40000 / 4)
        val iwram = IntArray(0x8000 / 4)
        var i = 0
        val end = rom.size - 4
        while (i <= end) {
            val v =
                (rom[i].toInt() and 0xFF) or ((rom[i + 1].toInt() and 0xFF) shl 8) or
                    ((rom[i + 2].toInt() and 0xFF) shl 16) or ((rom[i + 3].toInt() and 0xFF) shl 24)
            when (v ushr 24) {
                2 -> if (v and 3 == 0 && v < 0x02040000) ewram[(v - 0x02000000) ushr 2]++
                3 -> if (v and 3 == 0 && v < 0x03008000) iwram[(v - 0x03000000) ushr 2]++
            }
            i += 4
        }

        fun e(a: Long): Int = if (a in 0x02000000L until 0x02040000L && a and 3L == 0L) ewram[((a - 0x02000000L) ushr 2).toInt()] else 0

        fun w(a: Long): Int = if (a in 0x03000000L until 0x03008000L && a and 3L == 0L) iwram[((a - 0x03000000L) ushr 2).toInt()] else 0

        // Time do jogador: A muito usado e o time inimigo a 600 bytes dele.
        val delta = if (std.enemyAfter) 600L else -600L
        fun partyScore(a: Long) = minOf(e(a), e(a + delta))

        var bestPlayer = 0L
        var bestScore = 0
        var a = 0x02000000L
        while (a < 0x02040000L - 600) {
            val s = partyScore(a)
            if (s > bestScore) {
                bestScore = s
                bestPlayer = a
            }
            a += 4
        }
        val stdScore = partyScore(std.player)
        val partyConfident = bestScore >= 20
        val player: Long
        if (stdScore >= 20 && stdScore * 2 >= bestScore) {
            player = std.player // o endereço do jogo original também é muito usado: fica nele
        } else if (partyConfident) {
            player = bestPlayer
        } else {
            player = std.player
            notes += "Não consegui confirmar onde fica o time; usando o endereço padrão."
        }
        val enemy = player + delta

        progress(0.80f, "Procurando o ponteiro do save…")
        // SaveBlock1Ptr e SaveBlock2Ptr ficam um do lado do outro na IWRAM e são muito usados.
        fun sbScore(b: Long) = minOf(w(b), w(b + 4))
        var bestSb = 0L
        var bestSbScore = 0
        var b = 0x03000000L
        while (b < 0x03008000L - 4) {
            val s = sbScore(b)
            if (s > bestSbScore) {
                bestSbScore = s
                bestSb = b
            }
            b += 4
        }
        val stdSb = sbScore(std.sb1)
        val sb1 =
            when {
                stdSb >= 20 && stdSb * 2 >= bestSbScore -> std.sb1
                bestSbScore >= 20 -> bestSb
                else -> std.sb1
            }

        val standard = player == std.player && sb1 == std.sb1
        notes +=
            if (standard) {
                "Os endereços do time batem com o jogo original."
            } else {
                "Esta ROM guarda o time em outro endereço (0x%08X no lugar de 0x%08X). Já ajustei.".format(player, std.player)
            }

        progress(1f, "Pronto")
        return RomProfile(
            crc, rom.size, title, code, version, family, language, original,
            player, enemy, sb1, standard, partyConfident || standard, notes,
        )
    }
}
