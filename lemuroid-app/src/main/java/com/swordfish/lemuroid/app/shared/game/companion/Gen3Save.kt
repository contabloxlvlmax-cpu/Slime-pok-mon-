package com.swordfish.lemuroid.app.shared.game.companion

/** Um Pokémon lido da memória (time, inimigo ou PC). */
data class Gen3Mon(
    val pid: Long,
    val otId: Long,
    val species: Int,
    val nickname: String,
    val otName: String,
    val heldItem: Int,
    val exp: Long,
    val friendship: Int,
    val moves: IntArray,
    val pp: IntArray,
    /** HP, Atq, Def, Vel, AtqE, DefE */
    val evs: IntArray,
    val ivs: IntArray,
    val abilityBit: Int,
    val isEgg: Boolean,
    val metLevel: Int,
    // Só no time / inimigo (null no PC)
    val level: Int?,
    val hp: Int?,
    /** HP máx, Atq, Def, Vel, AtqE, DefE (null no PC) */
    val stats: IntArray?,
    val status: Int,
) {
    val nature: Int get() = (pid % 25).toInt()
    val shiny: Boolean
        get() {
            val v = ((otId ushr 16) xor (otId and 0xFFFF) xor (pid ushr 16) xor (pid and 0xFFFF))
            return v < 8
        }
    val ivTotal: Int get() = ivs.sum()

    /** Tipo e poder do Poder Oculto (Hidden Power). */
    val hiddenPowerType: Int
        get() {
            // ordem dos bits: HP, Atq, Def, Vel, AtqE, DefE
            val bits = listOf(0, 1, 2, 3, 4, 5).mapIndexed { i, s -> (ivs[s] and 1) shl i }.sum()
            val t = bits * 15 / 63
            // tipos na ordem Lutador..Sombrio pulando Normal e ???
            val order = listOf(1, 2, 3, 4, 5, 6, 7, 8, 10, 11, 12, 13, 14, 15, 16, 17)
            return order[t]
        }
    val hiddenPowerPower: Int
        get() {
            val bits = listOf(0, 1, 2, 3, 4, 5).mapIndexed { i, s -> ((ivs[s] shr 1) and 1) shl i }.sum()
            return bits * 40 / 63 + 30
        }
}

data class Gen3BagItem(val item: Int, val quantity: Int)

data class Gen3Bag(val pockets: List<Pair<String, List<Gen3BagItem>>>, val money: Long?)

data class Gen3Trainer(val name: String, val tid: Int, val sid: Int, val hours: Int, val minutes: Int)

/** Endereços de cada jogo (versões americanas; as traduções feitas em cima delas usam os mesmos). */
private data class Gen3Layout(
    val playerParty: Long,
    val enemyParty: Long,
    val sb1Ptr: Long?,
    val sb1Fixed: Long?,
    val sb2Ptr: Long?,
    val sb2Fixed: Long?,
    val storagePtr: Long?,
    val storageFixed: Long?,
    val money: Int,
    /** (nome, deslocamento no SaveBlock1, quantidade de espaços) */
    val pockets: List<Triple<String, Int, Int>>,
    /** Chave que embaralha quantidades/dinheiro, dentro do SaveBlock2 (null = sem embaralhar). */
    val encryptionKey: Int?,
    /** gMain (para saber se está em batalha: bit 1 do byte 0x439). */
    val gMain: Long? = null,
)

private val FRLG_POCKETS =
    listOf(
        Triple("Itens", 0x310, 42),
        Triple("Itens-chave", 0x3B8, 30),
        Triple("Poké Bolas", 0x430, 13),
        Triple("TMs e HMs", 0x464, 58),
        Triple("Frutas", 0x54C, 43),
    )

private val FR = Gen3Layout(0x02024284, 0x0202402C, 0x03005008, null, 0x0300500C, null, 0x03005010, null, 0x290, FRLG_POCKETS, 0xF20, 0x030030F0)
private val LG = FR // FireRed e LeafGreen usam a mesma RAM
private val EMERALD =
    Gen3Layout(
        0x020244EC, 0x02024744, 0x03005D8C, null, 0x03005D90, null, 0x03005D94, null, 0x490,
        listOf(
            Triple("Itens", 0x560, 30),
            Triple("Itens-chave", 0x5D8, 30),
            Triple("Poké Bolas", 0x650, 16),
            Triple("TMs e HMs", 0x690, 64),
            Triple("Frutas", 0x790, 46),
        ),
        0xAC,
        0x030022C0,
    )
private val RUBY_SAPPHIRE =
    Gen3Layout(
        0x03004360, 0x030045C0, null, 0x02025734, null, 0x02024EA4, null, 0x020300A4, 0x490,
        listOf(
            Triple("Itens", 0x560, 20),
            Triple("Itens-chave", 0x5B0, 20),
            Triple("Poké Bolas", 0x600, 16),
            Triple("TMs e HMs", 0x640, 64),
            Triple("Frutas", 0x740, 46),
        ),
        null,
    )

/**
 * Lê o estado do mGBA (save state) como a memória do GBA: time, PC, mochila, Pokédex.
 * Layout do estado: EWRAM em 0x21000, IWRAM em 0x19000, código do jogo em 0x1C.
 */
class Gen3Save(private val state: ByteArray) {
    private val layout: Gen3Layout? =
        run {
            if (state.size < 0x61000) return@run null
            val code = String(state, 0x1C, 4, Charsets.US_ASCII)
            when (code.take(3)) {
                "BPR" -> FR
                "BPG" -> LG
                "BPE" -> EMERALD
                "AXV", "AXP" -> RUBY_SAPPHIRE
                else -> null
            }
        }

    val supported: Boolean get() = layout != null

    private fun off(address: Long): Int? =
        when (address ushr 24) {
            0x02L -> 0x21000 + ((address - 0x02000000L) and 0x3FFFF).toInt()
            0x03L -> 0x19000 + ((address - 0x03000000L) and 0x7FFF).toInt()
            else -> null
        }

    private fun u8(o: Int) = state[o].toInt() and 0xFF

    private fun u16(o: Int) = u8(o) or (u8(o + 1) shl 8)

    private fun u32(o: Int) = u16(o).toLong() or (u16(o + 2).toLong() shl 16)

    private fun ptrOrFixed(
        ptr: Long?,
        fixed: Long?,
    ): Int? {
        if (fixed != null) return off(fixed)
        val p = ptr?.let { off(it) } ?: return null
        val target = u32(p)
        if (target ushr 24 != 0x02L) return null
        return off(target)
    }

    private val sb1: Int? get() = layout?.let { ptrOrFixed(it.sb1Ptr, it.sb1Fixed) }
    private val sb2: Int? get() = layout?.let { ptrOrFixed(it.sb2Ptr, it.sb2Fixed) }
    private val storage: Int? get() = layout?.let { ptrOrFixed(it.storagePtr, it.storageFixed) }

    /** Lê um Pokémon (80 bytes de PC; 100 bytes se [party]). null = espaço vazio ou dados estragados. */
    private fun readMon(
        o: Int,
        party: Boolean,
    ): Gen3Mon? {
        if (o < 0 || o + (if (party) 100 else 80) > state.size) return null
        val pid = u32(o)
        val otId = u32(o + 4)
        if (pid == 0L && otId == 0L) return null
        val flags = u8(o + 0x13)
        if (flags and 0x02 == 0) return null // não tem espécie

        val key = (pid xor otId) and 0xFFFFFFFFL
        val data = IntArray(12) { ((u32(o + 32 + it * 4) xor key) and 0xFFFFFFFFL).toInt() }
        // Conferir o checksum: soma das 24 metades de 16 bits.
        var sum = 0
        for (w in data) sum += (w and 0xFFFF) + ((w ushr 16) and 0xFFFF)
        if ((sum and 0xFFFF) != u16(o + 0x1C)) return null

        val order = ORDERS[(pid % 24).toInt()]
        fun block(c: Char) = order.indexOf(c) * 3

        val g = block('G')
        val a = block('A')
        val e = block('E')
        val m = block('M')
        val species = data[g] and 0xFFFF
        val item = (data[g] ushr 16) and 0xFFFF
        val exp = data[g + 1].toLong() and 0xFFFFFFFFL
        val friendship = (data[g + 2] ushr 8) and 0xFF
        val moves = intArrayOf(data[a] and 0xFFFF, (data[a] ushr 16) and 0xFFFF, data[a + 1] and 0xFFFF, (data[a + 1] ushr 16) and 0xFFFF)
        val pp = IntArray(4) { (data[a + 2] ushr (8 * it)) and 0xFF }
        val evs = IntArray(6) { (data[e + it / 4] ushr (8 * (it % 4))) and 0xFF }
        val origins = (data[m] ushr 16) and 0xFFFF
        val ivWord = data[m + 1]
        val ivs = IntArray(6) { (ivWord ushr (5 * it)) and 0x1F }
        val isEgg = (ivWord ushr 30) and 1 == 1
        val abilityBit = (ivWord ushr 31) and 1

        return Gen3Mon(
            pid = pid,
            otId = otId,
            species = species,
            nickname = Gen3Text.decode(state, o + 8, 10),
            otName = Gen3Text.decode(state, o + 0x14, 7),
            heldItem = item,
            exp = exp,
            friendship = friendship,
            moves = moves,
            pp = pp,
            evs = evs,
            ivs = ivs,
            abilityBit = abilityBit,
            isEgg = isEgg,
            metLevel = origins and 0x7F,
            level = if (party) u8(o + 0x54) else null,
            hp = if (party) u16(o + 0x56) else null,
            stats = if (party) intArrayOf(u16(o + 0x58), u16(o + 0x5A), u16(o + 0x5C), u16(o + 0x5E), u16(o + 0x60), u16(o + 0x62)) else null,
            status = if (party) u32(o + 0x50).toInt() else 0,
        )
    }

    private fun readParty(address: Long): List<Gen3Mon> {
        val base = off(address) ?: return emptyList()
        return (0 until 6).mapNotNull { readMon(base + it * 100, party = true) }
    }

    fun party(): List<Gen3Mon> = layout?.let { readParty(it.playerParty) } ?: emptyList()

    /** Endereço do time do jogador na memória do GBA. */
    val playerPartyAddress: Long? get() = layout?.playerParty

    /** true/false se der para saber; null se o jogo não tiver esse dado. */
    fun inBattle(): Boolean? {
        val g = layout?.gMain ?: return null
        val o = off(g + 0x439) ?: return null
        return (u8(o) ushr 1) and 1 == 1
    }

    fun enemyParty(): List<Gen3Mon> = layout?.let { readParty(it.enemyParty) } ?: emptyList()

    /** Caixas do PC: (nome da caixa, 30 espaços). */
    fun boxes(): List<Pair<String, List<Gen3Mon?>>> {
        val s = storage ?: return emptyList()
        val names = s + 4 + 14 * 30 * 80
        return (0 until 14).map { b ->
            val name = Gen3Text.decode(state, names + b * 9, 8).ifBlank { "CAIXA ${b + 1}" }
            name to (0 until 30).map { i -> readMon(s + 4 + (b * 30 + i) * 80, party = false) }
        }
    }

    fun currentBox(): Int = storage?.let { u8(it) } ?: 0

    private fun key16(): Int {
        val l = layout ?: return 0
        val k = l.encryptionKey ?: return 0
        val s2 = sb2 ?: return 0
        return (u32(s2 + k) and 0xFFFF).toInt()
    }

    fun bag(): Gen3Bag? {
        val l = layout ?: return null
        val s1 = sb1 ?: return null
        val k = key16()
        val pockets =
            l.pockets.map { (name, o, slots) ->
                name to
                    (0 until slots).mapNotNull { i ->
                        val p = s1 + o + i * 4
                        if (p + 4 > state.size) return@mapNotNull null
                        val item = u16(p)
                        val qty = u16(p + 2) xor k
                        if (item == 0 || item > 900) null else Gen3BagItem(item, qty)
                    }
            }
        val money =
            if (l.encryptionKey != null) {
                val s2 = sb2
                if (s2 != null) (u32(s1 + l.money) xor u32(s2 + l.encryptionKey)) else null
            } else {
                u32(s1 + l.money)
            }
        return Gen3Bag(pockets, money?.takeIf { it in 0..999999 })
    }

    /** (vistos, capturados) como conjuntos de números nacionais. */
    fun pokedex(): Pair<Set<Int>, Set<Int>> {
        val s2 = sb2 ?: return emptySet<Int>() to emptySet()
        fun flags(o: Int): Set<Int> {
            val set = mutableSetOf<Int>()
            for (i in 0 until 386) {
                if ((u8(s2 + o + i / 8) ushr (i % 8)) and 1 == 1) set += i + 1
            }
            return set
        }
        return flags(0x5C) to flags(0x28)
    }

    fun trainer(): Gen3Trainer? {
        val s2 = sb2 ?: return null
        val name = Gen3Text.decode(state, s2, 7)
        val id = u32(s2 + 0x0A)
        return Gen3Trainer(name, (id and 0xFFFF).toInt(), ((id ushr 16) and 0xFFFF).toInt(), u16(s2 + 0x0E), u8(s2 + 0x10))
    }

    companion object {
        private val ORDERS =
            listOf(
                "GAEM", "GAME", "GEAM", "GEMA", "GMAE", "GMEA", "AGEM", "AGME", "AEGM", "AEMG", "AMGE", "AMEG",
                "EGAM", "EGMA", "EAGM", "EAMG", "EMGA", "EMAG", "MGAE", "MGEA", "MAGE", "MAEG", "MEGA", "MEAG",
            )
    }
}

/** Contas de stats (para os Pokémon do PC, que não guardam os stats prontos). */
object Gen3Calc {
    fun stats(
        base: IntArray,
        ivs: IntArray,
        evs: IntArray,
        level: Int,
        nature: Int,
    ): IntArray =
        IntArray(6) { i ->
            val core = (2 * base[i] + ivs[i] + evs[i] / 4) * level / 100
            if (i == 0) {
                if (base[0] == 1) 1 else core + level + 10
            } else {
                // stats 1..5 = Atq, Def, Vel, AtqE, DefE -> índice da natureza 0..4
                ((core + 5) * Gen3Natures.multiplier(nature, i - 1)).toInt()
            }
        }
}


/** Edição de Pokémon na memória (descriptografa, muda, recalcula o checksum e criptografa de novo). */
object Gen3MonEditor {
    private val ORDERS =
        listOf(
            "GAEM", "GAME", "GEAM", "GEMA", "GMAE", "GMEA", "AGEM", "AGME", "AEGM", "AEMG", "AMGE", "AMEG",
            "EGAM", "EGMA", "EAGM", "EAMG", "EMGA", "EMAG", "MGAE", "MGEA", "MAGE", "MAEG", "MEGA", "MEAG",
        )

    private fun u8(b: ByteArray, o: Int) = b[o].toInt() and 0xFF

    private fun u16(b: ByteArray, o: Int) = u8(b, o) or (u8(b, o + 1) shl 8)

    private fun u32(b: ByteArray, o: Int) = u16(b, o).toLong() or (u16(b, o + 2).toLong() shl 16)

    private fun w16(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun w32(b: ByteArray, o: Int, v: Long) {
        for (i in 0 until 4) b[o + i] = ((v ushr (8 * i)) and 0xFF).toByte()
    }

    /**
     * Cura um Pokémon do time (100 bytes a partir de [o]): HP cheio, sem status, PP cheio.
     * [basePp] = PP base de cada golpe (da ROM). Retorna false se o espaço estiver vazio/estragado.
     */
    fun heal(
        b: ByteArray,
        o: Int,
        basePp: (Int) -> Int?,
    ): Boolean {
        val pid = u32(b, o)
        val otId = u32(b, o + 4)
        if (pid == 0L && otId == 0L) return false
        if (u8(b, o + 0x13) and 0x02 == 0) return false
        val key = (pid xor otId) and 0xFFFFFFFFL
        val data = LongArray(12) { (u32(b, o + 32 + it * 4) xor key) and 0xFFFFFFFFL }
        var sum = 0L
        data.forEach { sum += (it and 0xFFFF) + ((it ushr 16) and 0xFFFF) }
        if ((sum and 0xFFFF).toInt() != u16(b, o + 0x1C)) return false
        val order = ORDERS[(pid % 24).toInt()]
        val g = order.indexOf('G') * 3
        val a = order.indexOf('A') * 3
        val isEgg = ((data[order.indexOf('M') * 3 + 1] ushr 30) and 1L) == 1L
        if (isEgg) return true

        // PP: golpes no bloco A, PP no 3º word; bônus de PP no byte 0 do 3º word do bloco G.
        val ppBonuses = (data[g + 2] and 0xFF).toInt()
        val moves = intArrayOf((data[a] and 0xFFFF).toInt(), ((data[a] ushr 16) and 0xFFFF).toInt(), (data[a + 1] and 0xFFFF).toInt(), ((data[a + 1] ushr 16) and 0xFFFF).toInt())
        var ppWord = 0L
        for (i in 0 until 4) {
            val base = if (moves[i] > 0) basePp(moves[i]) ?: 0 else 0
            val bonus = (ppBonuses ushr (2 * i)) and 3
            val max = (base + base * bonus / 5).coerceIn(0, 255)
            ppWord = ppWord or (max.toLong() shl (8 * i))
        }
        data[a + 2] = ppWord
        var newSum = 0L
        data.forEach { newSum += (it and 0xFFFF) + ((it ushr 16) and 0xFFFF) }
        w16(b, o + 0x1C, (newSum and 0xFFFF).toInt())
        data.forEachIndexed { i, v -> w32(b, o + 32 + i * 4, v xor key) }

        // Fora da parte criptografada: status e HP.
        w32(b, o + 0x50, 0)
        w16(b, o + 0x56, u16(b, o + 0x58))
        return true
    }
}
