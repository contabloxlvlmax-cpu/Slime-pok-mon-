package com.swordfish.lemuroid.app.shared.game.shiny

import com.swordfish.lemuroid.app.shared.game.rom.SlimeRomProfiles

/**
 * Slime droid: detecta Pokémon shiny lendo a RAM do jogo de dentro de um
 * save state do mGBA (núcleo de GBA usado pelo app).
 *
 * Funciona para a 3ª geração (Ruby, Sapphire, Emerald, FireRed, LeafGreen)
 * e para hacks feitas em cima delas que mantêm os endereços originais
 * (ex.: Radical Red, Unbound — que usam o código BPRE do FireRed).
 *
 * Um Pokémon é shiny quando (TID ^ SID ^ PID_alto ^ PID_baixo) < 8.
 * PID e OTID ficam nos 8 primeiros bytes de cada Pokémon, sem criptografia.
 */
class ShinyDetector {
    data class Shiny(val key: Long, val inEnemyParty: Boolean, val slot: Int)

    /** Um Pokémon válido na memória (seu time ou o time inimigo). */
    /** [species] = número interno da espécie (0 = não deu para ler); [name] = nome/apelido no jogo. */
    data class Mon(
        val key: Long,
        val shiny: Boolean,
        val inEnemyParty: Boolean,
        val species: Int = 0,
        val name: String = "",
    )

    /**
     * [saveBlock1Ptr]: endereço do ponteiro para o SaveBlock1 (FR/LG/Emerald mudam ele de lugar);
     * [saveBlock1Fixed]: endereço fixo (Ruby/Sapphire). A posição do jogador fica no início dele.
     */
    private data class Profile(
        val playerParty: Long,
        val enemyParty: Long,
        val saveBlock1Ptr: Long? = null,
        val saveBlock1Fixed: Long? = null,
        val fishingByMashingA: Boolean = false,
        /** Onde fica, dentro do SaveBlock1, a cópia do time que vai para o save. */
        val savedPartyOffset: Long = 0x238,
    )

    private val acknowledged = HashSet<Long>()
    private var baselineDone = false


    /** false quando o jogo não é um Pokémon de GBA conhecido: aí nem vale a pena continuar lendo. */
    fun isSupported(state: ByteArray): Boolean = profileFor(state) != null

    /**
     * Procura um shiny novo (ainda não confirmado pelo jogador).
     * Na primeira leitura, os shinies que já estão no seu time são ignorados.
     */
    fun scan(state: ByteArray): Shiny? {
        val profile = profileFor(state) ?: return null

        if (!baselineDone) {
            baselineDone = true
            for (i in 0 until PARTY_SIZE) {
                shinyKeyAt(state, profile.playerParty + i * MON_SIZE)?.let { acknowledged.add(it) }
            }
        }

        for (i in 0 until PARTY_SIZE) {
            val key = shinyKeyAt(state, profile.enemyParty + i * MON_SIZE) ?: continue
            if (key !in acknowledged) return Shiny(key, inEnemyParty = true, slot = i)
        }
        // Starters, presentes, ovos chocados: entram direto no time do jogador.
        for (i in 0 until PARTY_SIZE) {
            val key = shinyKeyAt(state, profile.playerParty + i * MON_SIZE) ?: continue
            if (key in acknowledged) continue
            // O FireRed/Emerald carrega o time do save logo na abertura (tela do Charizard).
            // Se o shiny já está gravado no save, ele é seu de antes: não é novidade.
            if (isInSavedParty(state, profile, key)) {
                acknowledged.add(key)
                continue
            }
            return Shiny(key, inEnemyParty = false, slot = i)
        }
        return null
    }

    private fun isInSavedParty(
        state: ByteArray,
        profile: Profile,
        key: Long,
    ): Boolean {
        val sb1 =
            profile.saveBlock1Fixed
                ?: profile.saveBlock1Ptr?.let { ptr -> stateOffset(ptr)?.let { readU32(state, it) } }
                ?: return false
        if (sb1 ushr 24 != 2L) return false
        for (i in 0 until PARTY_SIZE) {
            val o = stateOffset(sb1 + profile.savedPartyOffset + i * MON_SIZE) ?: return false
            if (o + 8 > state.size) return false
            if (((readU32(state, o) shl 32) or readU32(state, o + 4)) == key) return true
        }
        return false
    }

    /**
     * Todos os Pokémon válidos do seu time e do time inimigo, shiny ou não.
     * null = jogo não suportado. Usado pelo Auto Hunt para perceber "chegou um Pokémon novo".
     */
    fun mons(state: ByteArray): List<Mon>? {
        val profile = profileFor(state) ?: return null
        return readMons(state, profile)
    }

    private fun readMons(
        state: ByteArray,
        profile: Profile,
    ): List<Mon> {
        val result = mutableListOf<Mon>()
        for (enemy in listOf(true, false)) {
            val base = (if (enemy) profile.enemyParty else profile.playerParty)
            for (i in 0 until PARTY_SIZE) {
                val key = monKeyAt(state, base + i * MON_SIZE) ?: continue
                val pid = key ushr 32
                val otId = key and 0xFFFFFFFFL
                val off = stateOffset(base + i * MON_SIZE) ?: continue
                result += Mon(key, isShiny(pid, otId), enemy, speciesAt(state, off), nameAt(state, off))
            }
        }
        return result
    }

    /**
     * Confere se os 100 bytes são um Pokémon de verdade (checksum certo, nível 1..100, HP coerente).
     * Sem isso, lixo na memória durante o reset/tela de título podia virar "Pokémon shiny" falso.
     */
    private fun isRealMon(
        state: ByteArray,
        o: Int,
    ): Boolean {
        val pid = readU32(state, o)
        val otId = readU32(state, o + 4)
        val level = state[o + 0x54].toInt() and 0xFF
        if (level !in 1..100) return false
        val hp = (state[o + 0x56].toInt() and 0xFF) or ((state[o + 0x57].toInt() and 0xFF) shl 8)
        val maxHp = (state[o + 0x58].toInt() and 0xFF) or ((state[o + 0x59].toInt() and 0xFF) shl 8)
        if (maxHp == 0 || hp > maxHp) return false
        val key = (pid xor otId) and 0xFFFFFFFFL
        var sum = 0L
        for (i in 0 until 12) {
            val w = readU32(state, o + 32 + i * 4) xor key
            sum += (w and 0xFFFF) + (w ushr 16)
        }
        val stored = (state[o + 0x1C].toInt() and 0xFF) or ((state[o + 0x1D].toInt() and 0xFF) shl 8)
        if ((sum and 0xFFFF).toInt() != stored) return false
        val growth = SUBSTRUCT_ORDERS[(pid % 24).toInt()].indexOf('G')
        val species = (readU32(state, o + 32 + growth * 12) xor key).toInt() and 0xFFFF
        return species in 1..2047
    }

    /** Posição (x, y) do jogador no mapa, ou null se não der para ler. */
    fun playerPosition(state: ByteArray): Pair<Int, Int>? {
        val profile = profileFor(state) ?: return null
        val base =
            profile.saveBlock1Fixed
                ?: profile.saveBlock1Ptr?.let { ptrAddr ->
                    val off = stateOffset(ptrAddr) ?: return null
                    readU32(state, off)
                }
                ?: return null
        if (base ushr 24 != 0x02L) return null
        val off = stateOffset(base) ?: return null
        if (off + 4 > state.size) return null
        val x = ((state[off].toInt() and 0xFF) or (state[off + 1].toInt() shl 8)).toShort().toInt()
        val y = ((state[off + 2].toInt() and 0xFF) or (state[off + 3].toInt() shl 8)).toShort().toInt()
        return x to y
    }

    /** No FR/LG apertar A durante os pontinhos não atrapalha a pesca (só o A da fisgada conta). */
    fun supportsFishing(state: ByteArray): Boolean = profileFor(state)?.fishingByMashingA == true

    /** Primeiro Pokémon do time inimigo (o da batalha), ou null se não tiver batalha. */
    fun enemyLead(state: ByteArray): Mon? = mons(state)?.firstOrNull { it.inEnemyParty && it.species > 0 }

    /**
     * Espécie: fica no bloco "Growth" dos 48 bytes criptografados (chave = PID xor OTID);
     * a ordem dos 4 blocos depende de PID % 24.
     */
    private fun speciesAt(
        state: ByteArray,
        offset: Int,
    ): Int {
        if (offset + 80 > state.size) return 0
        val pid = readU32(state, offset)
        val otId = readU32(state, offset + 4)
        val key = (pid xor otId) and 0xFFFFFFFFL
        val growthIndex = SUBSTRUCT_ORDERS[(pid % 24).toInt()].indexOf('G')
        val word = readU32(state, offset + 32 + growthIndex * 12) xor key
        val species = (word and 0xFFFF).toInt()
        return if (species in 1..450) species else 0
    }

    /** Apelido (10 letras na tabela de caracteres do GBA). Selvagem = nome da espécie. */
    private fun nameAt(
        state: ByteArray,
        offset: Int,
    ): String {
        val sb = StringBuilder()
        for (i in 0 until 10) {
            val c = state[offset + 8 + i].toInt() and 0xFF
            if (c == 0xFF) break
            sb.append(gbaChar(c))
        }
        return sb.toString().trim()
    }

    private fun gbaChar(c: Int): Char =
        when (c) {
            in 0xBB..0xD4 -> 'A' + (c - 0xBB)
            in 0xD5..0xEE -> 'a' + (c - 0xD5)
            in 0xA1..0xAA -> '0' + (c - 0xA1)
            0x00 -> ' '
            0xAB -> '!'
            0xAC -> '?'
            0xAD -> '.'
            0xAE -> '-'
            0xB4 -> '\''
            0xB5 -> '♂'
            0xB6 -> '♀'
            0xBA -> '/'
            0xF0 -> ':'
            0x1B -> 'é'
            else -> '?'
        }

    fun acknowledge(key: Long) {
        acknowledged.add(key)
    }

    private fun shinyKeyAt(
        state: ByteArray,
        address: Long,
    ): Long? {
        val key = monKeyAt(state, address) ?: return null
        return if (isShiny(key ushr 32, key and 0xFFFFFFFFL)) key else null
    }

    /** Chave (PID << 32 | OTID) de um Pokémon válido, ou null se o espaço estiver vazio. */
    private fun monKeyAt(
        state: ByteArray,
        address: Long,
    ): Long? {
        val offset = stateOffset(address) ?: return null
        if (offset < 0 || offset + MON_SIZE > state.size) return null

        val pid = readU32(state, offset)
        val otId = readU32(state, offset + 4)
        if (pid == 0L && otId == 0L) return null

        // Byte 0x13: bit0 = ovo ruim, bit1 = tem espécie, bit2 = é ovo.
        val flags = state[offset + 0x13].toInt() and 0xFF
        if (flags and 0x02 == 0 || flags and 0x01 != 0) return null
        if (!isRealMon(state, offset)) return null

        return (pid shl 32) or otId
    }

    private fun profileFor(state: ByteArray): Profile? {
        if (state.size < STATE_EWRAM_OFFSET + EWRAM_SIZE) return null
        val magic = readU32(state, 0)
        if (magic and 0xFF000000L != 0x01000000L) return null
        val code = String(state, GAME_CODE_OFFSET, 4, Charsets.US_ASCII)
        val base = PROFILES[code] ?: profileByFamily(code) ?: return null
        // "Fazer leitura da ROM": se o jogador leu esta ROM e ela guarda o time em outro lugar, usa o que foi achado.
        val crc = readU32(state, ROM_CRC_OFFSET)
        val read = SlimeRomProfiles.find(crc)
        if (read != null && read.confident && !read.standardLayout && read.playerParty != 0L) {
            return base.copy(playerParty = read.playerParty, enemyParty = read.enemyParty, saveBlock1Ptr = read.saveBlock1Ptr)
        }
        return base
    }

    /** FireRed/LeafGreen/Emerald em espanhol, francês, alemão ou italiano usam a mesma RAM da versão americana. */
    private fun profileByFamily(code: String): Profile? {
        if (code.length < 4 || code[3] !in "SFDI") return null
        return when (code.take(3)) {
            "BPR" -> PROFILES["BPRE"]
            "BPG" -> PROFILES["BPGE"]
            "BPE" -> PROFILES["BPEE"]
            else -> null
        }
    }

    companion object {
        private val SUBSTRUCT_ORDERS =
            listOf(
                "GAEM", "GAME", "GEAM", "GEMA", "GMAE", "GMEA",
                "AGEM", "AGME", "AEGM", "AEMG", "AMGE", "AMEG",
                "EGAM", "EGMA", "EAGM", "EAMG", "EMGA", "EMAG",
                "MGAE", "MGEA", "MAGE", "MAEG", "MEGA", "MEAG",
            )
        private const val PARTY_SIZE = 6
        private const val MON_SIZE = 100

        // Layout do GBASerializedState do mGBA (include/mgba/internal/gba/serialize.h).
        private const val ROM_CRC_OFFSET = 0x08
        private const val GAME_CODE_OFFSET = 0x1C
        private const val STATE_IWRAM_OFFSET = 0x19000
        private const val STATE_EWRAM_OFFSET = 0x21000
        private const val IWRAM_SIZE = 0x8000
        private const val EWRAM_SIZE = 0x40000

        // Endereços de gPlayerParty / gEnemyParty (versões americanas). FireRed e LeafGreen usam a mesma RAM.
        // O time inimigo fica 600 bytes (6 x 100) antes do time do jogador no FR/LG,
        // e logo depois no Emerald.
        private val FIRERED =
            Profile(playerParty = 0x02024284, enemyParty = 0x0202402C, saveBlock1Ptr = 0x03005008, fishingByMashingA = true, savedPartyOffset = 0x38)
        private val LEAFGREEN =
            Profile(playerParty = 0x02024284, enemyParty = 0x0202402C, saveBlock1Ptr = 0x03005008, fishingByMashingA = true, savedPartyOffset = 0x38)
        private val EMERALD = Profile(playerParty = 0x020244EC, enemyParty = 0x02024744, saveBlock1Ptr = 0x03005D8C)
        private val RUSA = Profile(playerParty = 0x03004360, enemyParty = 0x030045C0, saveBlock1Fixed = 0x02025734)

        private val PROFILES =
            mapOf(
                "BPRE" to FIRERED, // FireRed (e Radical Red, Unbound...)
                "BPGE" to LEAFGREEN, // LeafGreen
                "BPEE" to EMERALD, // Emerald
                "AXVE" to RUSA, // Ruby
                "AXPE" to RUSA, // Sapphire
            )

        fun isShiny(
            pid: Long,
            otId: Long,
        ): Boolean {
            val value = (otId ushr 16) xor (otId and 0xFFFF) xor (pid ushr 16) xor (pid and 0xFFFF)
            return value < 8
        }

        private fun stateOffset(address: Long): Int? {
            return when (address ushr 24) {
                0x02L -> STATE_EWRAM_OFFSET + ((address - 0x02000000L) and (EWRAM_SIZE - 1).toLong()).toInt()
                0x03L -> STATE_IWRAM_OFFSET + ((address - 0x03000000L) and (IWRAM_SIZE - 1).toLong()).toInt()
                else -> null
            }
        }

        private fun readU32(
            b: ByteArray,
            o: Int,
        ): Long {
            return (b[o].toLong() and 0xFF) or
                ((b[o + 1].toLong() and 0xFF) shl 8) or
                ((b[o + 2].toLong() and 0xFF) shl 16) or
                ((b[o + 3].toLong() and 0xFF) shl 24)
        }
    }
}
