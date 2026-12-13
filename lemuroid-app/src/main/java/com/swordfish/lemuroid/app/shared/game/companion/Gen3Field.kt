package com.swordfish.lemuroid.app.shared.game.companion

import java.util.zip.CRC32

/**
 * Ações no jogo pelo motor Slime (FireRed, LeafGreen, Emerald):
 * funções do jogo achadas na ROM pela "impressão digital" (CRC32 dos 32 primeiros bytes),
 * assim funciona na versão 1.0 e 1.1 mesmo que a função mude de lugar.
 * Endereços de referência e impressões: estudo do PokeDaisy (GPL-3.0, "Based on PokeDaisy by Lidor Itzhari").
 */
class Gen3Field private constructor(
    val game: String,
    /** ScriptContext1_SetupScript (roda um script do jogo). */
    val setupScript: Long,
    /** ScriptContext2_IsEnabled (true = o jogador está num menu/script). */
    val controlsLocked: Long,
    /** Número do "special" que abre o PC de Pokémon. */
    val pcSpecial: Int,
    /** Variável de passos do Repel e onde ficam as variáveis no SaveBlock1. */
    val repelVar: Int,
    val varsOffset: Int,
    val sb1Ptr: Long,
    val battleTypeFlags: Long,
    val enemyParty: Long,
) {
    companion object {
        /** Área livre no fim da EWRAM, usada para o mini-script. */
        const val SCRIPT_RAM = 0x0203FF00L

        private data class Ref(val address: Long, val crc: Long)

        private data class Spec(
            val setupScript: List<Ref>,
            val controlsLocked: List<Ref>,
            val pcSpecial: Int,
            val repelVar: Int,
            val varsOffset: Int,
            val sb1Ptr: Long,
            val battleTypeFlags: Long,
            val enemyParty: Long,
        )

        private val FRLG =
            Spec(
                setupScript = listOf(Ref(0x08069AF8, 0x9662F022), Ref(0x08069AF8, 0x5333E53E), Ref(0x08069AE4, 0xAAC00946)),
                controlsLocked = listOf(Ref(0x0806996C, 0x9C26CCA4)),
                pcSpecial = 60,
                repelVar = 0x4020,
                varsOffset = 0x1000,
                sb1Ptr = 0x03005008,
                battleTypeFlags = 0x02022B4C,
                enemyParty = 0x0202402C,
            )

        private val EMERALD =
            Spec(
                setupScript = listOf(Ref(0x08098EF8, 0x81188148)),
                controlsLocked = listOf(Ref(0x08098E6C, 0x2532A407)),
                pcSpecial = 63,
                repelVar = 0x4021,
                varsOffset = 0x139C,
                sb1Ptr = 0x03005D8C,
                battleTypeFlags = 0x02022FEC,
                enemyParty = 0x02024744,
            )

        fun crc32(
            rom: ByteArray,
            offset: Int,
        ): Long {
            if (offset < 0 || offset + 32 > rom.size) return -1
            val c = CRC32()
            c.update(rom, offset, 32)
            return c.value
        }

        /** Procura a função perto do endereço de referência (±16 KB) pela impressão digital. */
        private fun locate(
            rom: ByteArray,
            refs: List<Ref>,
        ): Long? {
            for (ref in refs) {
                val base = ((ref.address and 0x1FFFFFF) and 1L.inv()).toInt()
                if (crc32(rom, base) == ref.crc) return 0x08000000L + base
                var d = 2
                while (d <= 0x4000) {
                    if (crc32(rom, base - d) == ref.crc) return 0x08000000L + base - d
                    if (crc32(rom, base + d) == ref.crc) return 0x08000000L + base + d
                    d += 2
                }
            }
            return null
        }

        /** Confere se a ROM usa o special do PC seguido de "waitstate" (como o script do PC). */
        private fun romUsesSpecial(
            rom: ByteArray,
            special: Int,
        ): Boolean {
            val lo = (special and 0xFF).toByte()
            val hi = ((special ushr 8) and 0xFF).toByte()
            for (i in 0 until rom.size - 4) {
                if (rom[i] == 0x25.toByte() && rom[i + 1] == lo && rom[i + 2] == hi && rom[i + 3] == 0x27.toByte()) return true
            }
            return false
        }

        fun load(
            rom: ByteArray,
            gameCode: String,
        ): Gen3Field? {
            val spec =
                when (gameCode.take(3)) {
                    "BPR", "BPG" -> FRLG
                    "BPE" -> EMERALD
                    else -> return null
                }
            val setup = locate(rom, spec.setupScript) ?: return null
            val locked = locate(rom, spec.controlsLocked) ?: return null
            if (!romUsesSpecial(rom, spec.pcSpecial)) return null
            return Gen3Field(
                gameCode,
                setup or 1L,
                locked or 1L,
                spec.pcSpecial,
                spec.repelVar,
                spec.varsOffset,
                spec.sb1Ptr,
                spec.battleTypeFlags,
                spec.enemyParty,
            )
        }

        /** lockall; special PC; waitstate; releaseall; end */
        fun pcScript(special: Int): ByteArray =
            byteArrayOf(0x69, 0x25, (special and 0xFF).toByte(), ((special ushr 8) and 0xFF).toByte(), 0x27, 0x6B, 0x02)
    }
}

/** Criptografia dos Pokémon do Gen 3: trocar o PID (ex.: virar shiny) mantendo os dados. */
object Gen3Crypto {
    private val ORDERS =
        listOf(
            "GAEM", "GAME", "GEAM", "GEMA", "GMAE", "GMEA", "AGEM", "AGME", "AEGM", "AEMG", "AMGE", "AMEG",
            "EGAM", "EGMA", "EAGM", "EAMG", "EMGA", "EMAG", "MGAE", "MGEA", "MAGE", "MAEG", "MEGA", "MEAG",
        )

    private fun u8(b: ByteArray, o: Int) = b[o].toInt() and 0xFF

    private fun u16(b: ByteArray, o: Int) = u8(b, o) or (u8(b, o + 1) shl 8)

    fun u32(b: ByteArray, o: Int) = u16(b, o).toLong() or (u16(b, o + 2).toLong() shl 16)

    fun w32(b: ByteArray, o: Int, v: Long) {
        for (i in 0 until 4) b[o + i] = ((v ushr (8 * i)) and 0xFF).toByte()
    }

    private fun w16(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    /** Os 4 blocos já descriptografados, na ordem G, A, E, M (3 words cada). null se o checksum falhar. */
    fun decrypt(
        b: ByteArray,
        o: Int,
    ): Array<LongArray>? {
        val pid = u32(b, o)
        val otId = u32(b, o + 4)
        if (pid == 0L && otId == 0L) return null
        if (u8(b, o + 0x13) and 0x02 == 0) return null
        val key = (pid xor otId) and 0xFFFFFFFFL
        val data = LongArray(12) { (u32(b, o + 32 + it * 4) xor key) and 0xFFFFFFFFL }
        var sum = 0L
        data.forEach { sum += (it and 0xFFFF) + ((it ushr 16) and 0xFFFF) }
        if ((sum and 0xFFFF).toInt() != u16(b, o + 0x1C)) return null
        val order = ORDERS[(pid % 24).toInt()]
        return Array(4) { idx ->
            val pos = order.indexOf("GAEM"[idx])
            LongArray(3) { data[pos * 3 + it] }
        }
    }

    /** Grava os blocos (G, A, E, M) com o PID e o OTID do Pokémon, recalculando o checksum. */
    fun encrypt(
        b: ByteArray,
        o: Int,
        blocks: Array<LongArray>,
    ) {
        val pid = u32(b, o)
        val otId = u32(b, o + 4)
        val key = (pid xor otId) and 0xFFFFFFFFL
        val order = ORDERS[(pid % 24).toInt()]
        val data = LongArray(12)
        for (idx in 0 until 4) {
            val pos = order.indexOf("GAEM"[idx])
            for (k in 0 until 3) data[pos * 3 + k] = blocks[idx][k] and 0xFFFFFFFFL
        }
        var sum = 0L
        data.forEach { sum += (it and 0xFFFF) + ((it ushr 16) and 0xFFFF) }
        w16(b, o + 0x1C, (sum and 0xFFFF).toInt())
        data.forEachIndexed { i, v -> w32(b, o + 32 + i * 4, v xor key) }
    }

    /**
     * Novo PID shiny com a mesma natureza e o mesmo byte baixo (mesmo gênero).
     * null se não achar (não acontece na prática).
     */
    fun shinyPid(
        pid: Long,
        otId: Long,
    ): Long? {
        val nature = pid % 25
        val tid = otId and 0xFFFF
        val sid = (otId ushr 16) and 0xFFFF
        val low8 = pid and 0xFF
        for (mid in 0 until 256) {
            val lo = (mid.toLong() shl 8) or low8
            for (k in 0 until 8) {
                val hi = (lo xor tid xor sid xor k.toLong()) and 0xFFFF
                val cand = (hi shl 16) or lo
                if (cand % 25 == nature) return cand
            }
        }
        return null
    }

    /** Troca o PID do Pokémon em [o] (mantém todos os dados). false se estiver vazio/estragado. */
    fun changePid(
        b: ByteArray,
        o: Int,
        newPid: Long,
    ): Boolean {
        val blocks = decrypt(b, o) ?: return false
        w32(b, o, newPid)
        encrypt(b, o, blocks)
        return true
    }

    /** IVs 31 em tudo (mantém ovo/habilidade). */
    fun perfectIvs(
        b: ByteArray,
        o: Int,
    ): Boolean {
        val blocks = decrypt(b, o) ?: return false
        val m = blocks[3]
        m[1] = (m[1] and 0xC0000000L) or 0x3FFFFFFFL
        encrypt(b, o, blocks)
        return true
    }
}
