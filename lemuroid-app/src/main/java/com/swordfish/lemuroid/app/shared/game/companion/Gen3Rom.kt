package com.swordfish.lemuroid.app.shared.game.companion

/**
 * Tabelas do jogo lidas direto da ROM (funciona em qualquer versão/idioma e em várias hacks):
 * cada tabela é achada procurando um padrão conhecido (ex.: os stats do Bulbasaur).
 */
class Gen3Rom private constructor(
    private val rom: ByteArray,
    private val speciesNames: Int,
    private val baseStats: Int,
    private val moveNames: Int,
    private val battleMoves: Int,
    private val items: Int,
    private val abilityNames: Int,
    private val nationalDex: Int,
) {
    data class Move(val type: Int, val power: Int, val accuracy: Int, val pp: Int)

    data class Base(
        val stats: IntArray,
        val type1: Int,
        val type2: Int,
        val growthRate: Int,
        val ability1: Int,
        val ability2: Int,
    )

    private fun u8(o: Int) = rom[o].toInt() and 0xFF

    private fun u16(o: Int) = u8(o) or (u8(o + 1) shl 8)

    private fun u32(o: Int) = u16(o).toLong() or (u16(o + 2).toLong() shl 16)

    fun speciesName(species: Int): String {
        if (speciesNames < 0 || species <= 0) return "#$species"
        val o = speciesNames + species * 11
        return if (o + 11 <= rom.size) Gen3Text.decode(rom, o, 10).ifBlank { "#$species" } else "#$species"
    }

    fun base(species: Int): Base? {
        if (baseStats < 0 || species <= 0) return null
        val o = baseStats + species * 28
        if (o + 28 > rom.size) return null
        return Base(
            intArrayOf(u8(o), u8(o + 1), u8(o + 2), u8(o + 3), u8(o + 4), u8(o + 5)),
            u8(o + 6),
            u8(o + 7),
            u8(o + 19),
            u8(o + 22),
            u8(o + 23),
        )
    }

    fun moveName(move: Int): String {
        if (move <= 0) return "—"
        if (moveNames < 0) return "Golpe $move"
        val o = moveNames + move * 13
        return if (o + 13 <= rom.size) Gen3Text.decode(rom, o, 12).ifBlank { "Golpe $move" } else "Golpe $move"
    }

    fun move(move: Int): Move? {
        if (battleMoves < 0 || move <= 0) return null
        val o = battleMoves + move * 12
        if (o + 12 > rom.size) return null
        return Move(u8(o + 2), u8(o + 1), u8(o + 3), u8(o + 4))
    }

    fun itemName(item: Int): String {
        if (item <= 0) return ""
        if (items < 0) return "Item $item"
        val o = items + item * 44
        if (o + 44 > rom.size) return "Item $item"
        return Gen3Text.decode(rom, o, 14).ifBlank { "Item $item" }
    }

    fun itemDescription(item: Int): String {
        if (items < 0 || item <= 0) return ""
        val o = items + item * 44
        if (o + 44 > rom.size) return ""
        val ptr = u32(o + 20)
        if (ptr ushr 24 != 0x08L && ptr ushr 24 != 0x09L) return ""
        val off = (ptr and 0x1FFFFFF).toInt()
        return if (off < rom.size) Gen3Text.decode(rom, off, 200) else ""
    }

    fun abilityName(ability: Int): String {
        if (ability <= 0) return "—"
        if (abilityNames < 0) return "Habilidade $ability"
        val o = abilityNames + ability * 13
        return if (o + 13 <= rom.size) Gen3Text.decode(rom, o, 12).ifBlank { "Habilidade $ability" } else "Habilidade $ability"
    }

    /** Número na Pokédex nacional (1..386), ou 0. */
    fun nationalNumber(species: Int): Int {
        if (species <= 0) return 0
        if (nationalDex < 0) return if (species <= 251) species else 0
        val o = nationalDex + (species - 1) * 2
        return if (o + 2 <= rom.size) u16(o) else 0
    }

    /** Espécie interna a partir do número nacional. */
    fun speciesForNational(national: Int): Int {
        if (national <= 251 || nationalDex < 0) return national
        for (s in 252..440) if (nationalNumber(s) == national) return s
        return 0
    }

    val supported: Boolean get() = speciesNames >= 0 && baseStats >= 0

    companion object {
        private fun ByteArray.u8(o: Int) = this[o].toInt() and 0xFF

        private fun ByteArray.u16(o: Int) = u8(o) or (u8(o + 1) shl 8)

        private fun find(
            rom: ByteArray,
            pattern: ByteArray,
            step: Int = 1,
            from: Int = 0,
            check: (Int) -> Boolean,
        ): Int {
            if (pattern.isEmpty()) return -1
            val first = pattern[0]
            var i = from
            val end = rom.size - pattern.size
            while (i <= end) {
                if (rom[i] == first) {
                    var ok = true
                    for (j in 1 until pattern.size) {
                        if (rom[i + j] != pattern[j]) {
                            ok = false
                            break
                        }
                    }
                    if (ok && check(i)) return i
                }
                i += step
            }
            return -1
        }

        private fun name(text: String) = Gen3Text.encode(text) + byteArrayOf(0xFF.toByte())

        fun load(rom: ByteArray): Gen3Rom {
            // Nomes: "BULBASAUR" e logo depois "IVYSAUR" (11 bytes cada). Índice 0 = "??????????".
            val bulba = find(rom, name("BULBASAUR")) { p -> p + 11 + 8 <= rom.size && rom.copyOfRange(p + 11, p + 19).contentEquals(name("IVYSAUR")) }
            val speciesNames = if (bulba >= 11) bulba - 11 else -1

            // Stats base: Bulbasaur 45/49/49/45/65/65 Grama/Veneno, depois Ivysaur 60/62/63/60/80/80.
            val bs = byteArrayOf(45, 49, 49, 45, 65, 65, 12, 3)
            val bsHit =
                find(rom, bs) { p ->
                    p + 34 <= rom.size && rom.u8(p + 28) == 60 && rom.u8(p + 29) == 62 && rom.u8(p + 30) == 63
                }
            val baseStats = if (bsHit >= 28) bsHit - 28 else -1

            // Golpes: Pound (40 de poder, Normal, 100%, 35 PP) e Karate Chop (50, Lutador, 100%, 25 PP).
            val pound = byteArrayOf(0, 40, 0, 100, 35)
            val pHit =
                find(rom, pound, step = 4) { p ->
                    p >= 12 && p + 17 <= rom.size && rom.u8(p + 13) == 50 && rom.u8(p + 14) == 1 && rom.u8(p + 16) == 25
                }
            val battleMoves = if (pHit >= 12) pHit - 12 else -1

            // Nomes dos golpes vêm logo depois dos nomes das espécies (412 x 11 bytes).
            val moveNamesGuess = if (speciesNames >= 0) speciesNames + 412 * 11 else -1
            val moveNames =
                if (moveNamesGuess >= 0 && moveNamesGuess + 13 * 3 < rom.size &&
                    Gen3Text.decode(rom, moveNamesGuess + 13, 12).length >= 3
                ) {
                    moveNamesGuess
                } else {
                    // Plano B: procura "POUND" seguido de "KARATE CHOP".
                    val hit = find(rom, name("POUND")) { p -> rom.copyOfRange(p + 13, p + 25).contentEquals(name("KARATE CHOP")) }
                    if (hit >= 13) hit - 13 else -1
                }

            // Itens: 44 bytes cada, com o número do item no byte 14 (0, 1, 2, 3…).
            var items = -1
            run {
                var p = 0
                while (p + 44 * 12 < rom.size) {
                    if (rom.u16(p + 14) == 0 && rom.u16(p + 44 + 14) == 1 && rom.u16(p + 88 + 14) == 2) {
                        var ok = true
                        for (k in 3..10) if (rom.u16(p + 44 * k + 14) != k) ok = false
                        if (ok && Gen3Text.decode(rom, p + 44, 14).length >= 3) {
                            items = p
                            break
                        }
                    }
                    p += 4
                }
            }

            // Habilidades: "STENCH", "DRIZZLE" (13 bytes cada), se o jogo estiver em inglês.
            val stench = find(rom, name("STENCH")) { p -> rom.copyOfRange(p + 13, p + 21).contentEquals(name("DRIZZLE")) }
            val abilityNames = if (stench >= 13) stench - 13 else -1

            // Espécie -> número nacional: 1, 2, 3 … 251 em u16, e o Treecko (espécie 277) = 252.
            var nationalDex = -1
            run {
                var p = 0
                while (p + 900 < rom.size) {
                    if (rom.u16(p) == 1 && rom.u16(p + 2) == 2 && rom.u16(p + 4) == 3 && rom.u16(p + 6) == 4) {
                        if (rom.u16(p + 250 * 2) == 251 && rom.u16(p + 276 * 2) == 252) {
                            nationalDex = p
                            break
                        }
                    }
                    p += 2
                }
            }

            return Gen3Rom(rom, speciesNames, baseStats, moveNames, battleMoves, items, abilityNames, nationalDex)
        }
    }
}
