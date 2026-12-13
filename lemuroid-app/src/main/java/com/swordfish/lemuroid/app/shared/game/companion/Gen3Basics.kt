package com.swordfish.lemuroid.app.shared.game.companion

/**
 * Slime droid — painel companheiro (Gen 3: FireRed, LeafGreen, Emerald, Ruby, Sapphire).
 * Coisas fixas do jogo: alfabeto do GBA, tipos, naturezas e a tabela de fraquezas.
 */
object Gen3Text {
    private val table = arrayOfNulls<String>(256)

    init {
        for (i in 0..25) {
            table[0xBB + i] = ('A' + i).toString()
            table[0xD5 + i] = ('a' + i).toString()
        }
        for (i in 0..9) table[0xA1 + i] = ('0' + i).toString()
        val extra =
            mapOf(
                0x00 to " ", 0x01 to "À", 0x02 to "Á", 0x03 to "Â", 0x04 to "Ç", 0x05 to "È", 0x06 to "É", 0x07 to "Ê",
                0x08 to "Ë", 0x09 to "Ì", 0x0B to "Î", 0x0C to "Ï", 0x0D to "Ò", 0x0E to "Ó", 0x0F to "Ô", 0x10 to "Œ",
                0x11 to "Ù", 0x12 to "Ú", 0x13 to "Û", 0x14 to "Ñ", 0x15 to "ß", 0x16 to "à", 0x17 to "á", 0x19 to "ç",
                0x1A to "è", 0x1B to "é", 0x1C to "ê", 0x1D to "ë", 0x1E to "ì", 0x20 to "î", 0x21 to "ï", 0x22 to "ò",
                0x23 to "ó", 0x24 to "ô", 0x25 to "œ", 0x26 to "ù", 0x27 to "ú", 0x28 to "û", 0x29 to "ñ", 0x2A to "º",
                0x2B to "ª", 0x2D to "&", 0x2E to "+", 0x34 to "Lv", 0x35 to "=", 0x36 to ";", 0x51 to "¿", 0x52 to "¡",
                0x53 to "PK", 0x54 to "MN", 0x5A to "Í", 0x5B to "%", 0x5C to "(", 0x5D to ")", 0x68 to "â", 0x6F to "í",
                0xAB to "!", 0xAC to "?", 0xAD to ".", 0xAE to "-", 0xAF to "·", 0xB0 to "…", 0xB1 to "“", 0xB2 to "”",
                0xB3 to "‘", 0xB4 to "’", 0xB5 to "♂", 0xB6 to "♀", 0xB7 to "$", 0xB8 to ",", 0xB9 to "×", 0xBA to "/",
                0xEF to "►", 0xF0 to ":", 0xF1 to "Ä", 0xF2 to "Ö", 0xF3 to "Ü", 0xF4 to "ä", 0xF5 to "ö", 0xF6 to "ü",
                0xFE to " ",
            )
        extra.forEach { (k, v) -> table[k] = v }
    }

    /** Lê um texto do jogo até 0xFF (ou [max] bytes). Caracteres de controle viram espaço. */
    fun decode(
        bytes: ByteArray,
        offset: Int,
        max: Int,
    ): String {
        val sb = StringBuilder()
        var i = 0
        while (i < max && offset + i < bytes.size) {
            val c = bytes[offset + i].toInt() and 0xFF
            if (c == 0xFF) break
            when (c) {
                // FC/FD: códigos de controle com argumento (cor, nome do jogador…)
                0xFC -> i++
                0xFD -> sb.append("").also { i++ }
                else -> sb.append(table[c] ?: "")
            }
            i++
        }
        return sb.toString().replace(Regex(" {2,}"), " ").trim()
    }

    /** Texto em maiúsculas → bytes do GBA (só letras, números e espaço). */
    fun encode(text: String): ByteArray =
        text.map { ch ->
            when (ch) {
                in 'A'..'Z' -> (0xBB + (ch - 'A')).toByte()
                in 'a'..'z' -> (0xD5 + (ch - 'a')).toByte()
                in '0'..'9' -> (0xA1 + (ch - '0')).toByte()
                '-' -> 0xAE.toByte()
                '.' -> 0xAD.toByte()
                else -> 0x00
            }
        }.toByteArray()
}

object Gen3Types {
    // Ordem interna dos tipos no Gen 3 (o 9 é o "???").
    val NAMES =
        listOf(
            "Normal", "Lutador", "Voador", "Venenoso", "Terrestre", "Pedra", "Inseto", "Fantasma", "Aço", "???",
            "Fogo", "Água", "Grama", "Elétrico", "Psíquico", "Gelo", "Dragão", "Sombrio",
        )

    /** Cor de cada tipo (ARGB), para as etiquetas. */
    val COLORS =
        longArrayOf(
            0xFFA8A878, 0xFFC03028, 0xFFA890F0, 0xFFA040A0, 0xFFE0C068, 0xFFB8A038, 0xFFA8B820, 0xFF705898,
            0xFFB8B8D0, 0xFF68A090, 0xFFF08030, 0xFF6890F0, 0xFF78C850, 0xFFF8D030, 0xFFF85888, 0xFF98D8D8,
            0xFF7038F8, 0xFF705848,
        )

    // Golpes desses tipos são especiais no Gen 3 (a categoria é pelo tipo).
    private val SPECIAL = setOf(10, 11, 12, 13, 14, 15, 16, 17)

    fun isSpecial(type: Int) = type in SPECIAL

    fun name(type: Int) = NAMES.getOrElse(type) { "?" }

    private const val NO = 0
    private const val HALF = 1
    private const val SUPER = 3

    // (atacante, defensor) -> efetividade; o resto é 1x.
    private val chart: Map<Pair<Int, Int>, Int> =
        buildMap {
            fun e(
                a: Int,
                d: Int,
                v: Int,
            ) = put(a to d, v)
            val NOR = 0; val FIG = 1; val FLY = 2; val POI = 3; val GRO = 4; val ROC = 5; val BUG = 6; val GHO = 7
            val STE = 8; val FIR = 10; val WAT = 11; val GRA = 12; val ELE = 13; val PSY = 14; val ICE = 15
            val DRA = 16; val DAR = 17
            e(NOR, ROC, HALF); e(NOR, STE, HALF); e(NOR, GHO, NO)
            e(FIG, NOR, SUPER); e(FIG, ICE, SUPER); e(FIG, ROC, SUPER); e(FIG, DAR, SUPER); e(FIG, STE, SUPER)
            e(FIG, POI, HALF); e(FIG, FLY, HALF); e(FIG, PSY, HALF); e(FIG, BUG, HALF); e(FIG, GHO, NO)
            e(FLY, GRA, SUPER); e(FLY, FIG, SUPER); e(FLY, BUG, SUPER); e(FLY, ELE, HALF); e(FLY, ROC, HALF); e(FLY, STE, HALF)
            e(POI, GRA, SUPER); e(POI, POI, HALF); e(POI, GRO, HALF); e(POI, ROC, HALF); e(POI, GHO, HALF); e(POI, STE, NO)
            e(GRO, FIR, SUPER); e(GRO, ELE, SUPER); e(GRO, POI, SUPER); e(GRO, ROC, SUPER); e(GRO, STE, SUPER)
            e(GRO, GRA, HALF); e(GRO, BUG, HALF); e(GRO, FLY, NO)
            e(ROC, FIR, SUPER); e(ROC, ICE, SUPER); e(ROC, FLY, SUPER); e(ROC, BUG, SUPER)
            e(ROC, FIG, HALF); e(ROC, GRO, HALF); e(ROC, STE, HALF)
            e(BUG, GRA, SUPER); e(BUG, PSY, SUPER); e(BUG, DAR, SUPER)
            e(BUG, FIR, HALF); e(BUG, FIG, HALF); e(BUG, POI, HALF); e(BUG, FLY, HALF); e(BUG, GHO, HALF); e(BUG, STE, HALF)
            e(GHO, PSY, SUPER); e(GHO, GHO, SUPER); e(GHO, DAR, HALF); e(GHO, STE, HALF); e(GHO, NOR, NO)
            e(STE, ICE, SUPER); e(STE, ROC, SUPER); e(STE, FIR, HALF); e(STE, WAT, HALF); e(STE, ELE, HALF); e(STE, STE, HALF)
            e(FIR, GRA, SUPER); e(FIR, ICE, SUPER); e(FIR, BUG, SUPER); e(FIR, STE, SUPER)
            e(FIR, FIR, HALF); e(FIR, WAT, HALF); e(FIR, ROC, HALF); e(FIR, DRA, HALF)
            e(WAT, FIR, SUPER); e(WAT, GRO, SUPER); e(WAT, ROC, SUPER); e(WAT, WAT, HALF); e(WAT, GRA, HALF); e(WAT, DRA, HALF)
            e(GRA, WAT, SUPER); e(GRA, GRO, SUPER); e(GRA, ROC, SUPER)
            e(GRA, FIR, HALF); e(GRA, GRA, HALF); e(GRA, POI, HALF); e(GRA, FLY, HALF); e(GRA, BUG, HALF); e(GRA, DRA, HALF); e(GRA, STE, HALF)
            e(ELE, WAT, SUPER); e(ELE, FLY, SUPER); e(ELE, ELE, HALF); e(ELE, GRA, HALF); e(ELE, DRA, HALF); e(ELE, GRO, NO)
            e(PSY, FIG, SUPER); e(PSY, POI, SUPER); e(PSY, PSY, HALF); e(PSY, STE, HALF); e(PSY, DAR, NO)
            e(ICE, GRA, SUPER); e(ICE, GRO, SUPER); e(ICE, FLY, SUPER); e(ICE, DRA, SUPER)
            e(ICE, FIR, HALF); e(ICE, WAT, HALF); e(ICE, ICE, HALF); e(ICE, STE, HALF)
            e(DRA, DRA, SUPER); e(DRA, STE, HALF)
            e(DAR, PSY, SUPER); e(DAR, GHO, SUPER); e(DAR, FIG, HALF); e(DAR, DAR, HALF); e(DAR, STE, HALF)
        }

    /** Multiplicador de um tipo de golpe contra um tipo de defesa (0, 0.5, 1, 2). */
    fun single(
        attack: Int,
        defend: Int,
    ): Double =
        when (chart[attack to defend]) {
            NO -> 0.0
            HALF -> 0.5
            SUPER -> 2.0
            else -> 1.0
        }

    /** Multiplicador contra um Pokémon de um ou dois tipos. */
    fun against(
        attack: Int,
        t1: Int,
        t2: Int,
    ): Double = single(attack, t1) * (if (t2 != t1) single(attack, t2) else 1.0)

    /** Todos os tipos de ataque e o multiplicador contra esse Pokémon (sem o "???"). */
    fun defensiveProfile(
        t1: Int,
        t2: Int,
    ): List<Pair<Int, Double>> = NAMES.indices.filter { it != 9 }.map { it to against(it, t1, t2) }
}

object Gen3Natures {
    val NAMES =
        listOf(
            "Hardy", "Lonely", "Brave", "Adamant", "Naughty", "Bold", "Docile", "Relaxed", "Impish", "Lax",
            "Timid", "Hasty", "Serious", "Jolly", "Naive", "Modest", "Mild", "Quiet", "Bashful", "Rash",
            "Calm", "Gentle", "Sassy", "Careful", "Quirky",
        )

    /** Nomes em português (como nas versões brasileiras). */
    val NAMES_PT =
        listOf(
            "Destemida", "Solitária", "Corajosa", "Firme", "Travessa", "Ousada", "Dócil", "Relaxada", "Inquieta",
            "Frouxa", "Tímida", "Apressada", "Séria", "Alegre", "Ingênua", "Modesta", "Suave", "Quieta",
            "Acanhada", "Impetuosa", "Calma", "Gentil", "Atrevida", "Cuidadosa", "Peculiar",
        )

    // Índices dos stats: 0 Ataque, 1 Defesa, 2 Velocidade, 3 Atq. Especial, 4 Def. Especial
    /** (stat que sobe, stat que desce), ou null se for neutra. */
    fun effect(nature: Int): Pair<Int, Int>? {
        val up = nature / 5
        val down = nature % 5
        return if (up == down) null else up to down
    }

    /** Multiplicador da natureza para o stat [statIndex] (0 = Ataque … 4 = Def. Especial). */
    fun multiplier(
        nature: Int,
        statIndex: Int,
    ): Double {
        val e = effect(nature) ?: return 1.0
        return when (statIndex) {
            e.first -> 1.1
            e.second -> 0.9
            else -> 1.0
        }
    }
}

object Gen3Growth {
    /** Experiência total para chegar no nível [n] (curvas do Gen 3). */
    fun expFor(
        rate: Int,
        n: Int,
    ): Long {
        if (n <= 1) return 0
        val n3 = n.toLong() * n * n
        return when (rate) {
            0 -> n3 // Médio rápido
            1 ->
                when {
                    // Errático
                    n <= 50 -> n3 * (100 - n) / 50
                    n <= 68 -> n3 * (150 - n) / 100
                    n <= 98 -> n3 * ((1911 - 10 * n) / 3) / 500
                    else -> n3 * (160 - n) / 100
                }
            2 ->
                when {
                    // Flutuante
                    n <= 15 -> n3 * ((n + 1) / 3 + 24) / 50
                    n <= 36 -> n3 * (n + 14) / 50
                    else -> n3 * (n / 2 + 32) / 50
                }
            3 -> (6 * n3) / 5 - 15L * n * n + 100L * n - 140 // Médio lento
            4 -> (4 * n3) / 5 // Rápido
            5 -> (5 * n3) / 4 // Lento
            else -> n3
        }
    }

    fun levelFor(
        rate: Int,
        exp: Long,
    ): Int {
        var level = 1
        while (level < 100 && expFor(rate, level + 1) <= exp) level++
        return level
    }
}
