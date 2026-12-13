package com.swordfish.lemuroid.app.shared.game.autohunt

/**
 * Slime droid: descobre em quais casas do mapa atual pode aparecer Pokémon ("encontro em terra":
 * mato alto, mato comprido, chão de caverna…). Só FireRed (código BPRE, inclui traduções).
 *
 * Caminho (estruturas do pokefirered):
 *   RAM  gMapHeader (0x02036DFC) → .mapLayout (ponteiro para a ROM)
 *   ROM  MapLayout { width, height, border, map, primaryTileset, secondaryTileset }
 *   ROM  map[x + y*width] & 0x3FF = número do bloco (<640 = conjunto primário)
 *   ROM  Tileset.metatileAttributes (+0x14) → u32 por bloco; bits 24-26 = tipo de encontro (1 = terra)
 */
class EncounterMask(
    val layoutPtr: Long,
    val width: Int,
    val height: Int,
    /** 1 = dá encontro em terra; 0 = não. Índice x + y * width (coordenadas do mapa). */
    val mask: ByteArray,
) {
    fun isEncounter(
        x: Int,
        y: Int,
    ): Boolean {
        if (x < 0 || y < 0 || x >= width || y >= height) return false
        return mask[x + y * width].toInt() == 1
    }
}

object GrassMapReader {
    private const val ROM_BASE = 0x08000000L
    private const val MAP_HEADER_FIRERED = 0x02036DFCL
    private const val STATE_EWRAM_OFFSET = 0x21000
    private const val EWRAM_SIZE = 0x40000
    private const val GAME_CODE_OFFSET = 0x1C
    private const val NUM_METATILES_IN_PRIMARY = 640
    private const val METATILE_ID_MASK = 0x3FF
    private const val TILESET_ATTRIBUTES_OFFSET = 0x14
    private const val TILE_ENCOUNTER_LAND = 1
    private const val MAX_MAP_SIDE = 512

    /** Ponteiro (na ROM) para o layout do mapa onde o jogador está, ou null. */
    fun currentLayoutPtr(state: ByteArray): Long? {
        if (state.size < STATE_EWRAM_OFFSET + EWRAM_SIZE) return null
        val code = String(state, GAME_CODE_OFFSET, 4, Charsets.US_ASCII)
        if (code != "BPRE") return null
        val off = STATE_EWRAM_OFFSET + (MAP_HEADER_FIRERED - 0x02000000L).toInt()
        val ptr = u32(state, off)
        return ptr.takeIf { it ushr 24 == 0x08L }
    }

    /** Monta a máscara de encontros do layout [layoutPtr] lendo a ROM. null = algo não bate. */
    fun build(
        rom: ByteArray,
        layoutPtr: Long,
    ): EncounterMask? {
        return runCatching {
            if (rom.size < 0xC0 || String(rom, 0xAC, 4, Charsets.US_ASCII) != "BPRE") return null
            val layout = romOffset(rom, layoutPtr, 0x1C) ?: return null
            val width = s32(rom, layout)
            val height = s32(rom, layout + 4)
            if (width !in 1..MAX_MAP_SIDE || height !in 1..MAX_MAP_SIDE) return null
            val map = romOffset(rom, u32(rom, layout + 0x0C), width * height * 2) ?: return null
            val primary = romOffset(rom, u32(rom, layout + 0x10), 0x18) ?: return null
            val secondary = romOffset(rom, u32(rom, layout + 0x14), 0x18) ?: return null
            val primaryAttrs = u32(rom, primary + TILESET_ATTRIBUTES_OFFSET)
            val secondaryAttrs = u32(rom, secondary + TILESET_ATTRIBUTES_OFFSET)

            val mask = ByteArray(width * height)
            for (i in 0 until width * height) {
                val block = u16(rom, map + i * 2)
                val id = block and METATILE_ID_MASK
                val (attrsPtr, index) =
                    if (id < NUM_METATILES_IN_PRIMARY) primaryAttrs to id else secondaryAttrs to (id - NUM_METATILES_IN_PRIMARY)
                val attrOff = romOffset(rom, attrsPtr + index * 4L, 4) ?: continue
                val attr = u32(rom, attrOff)
                val encounterType = ((attr ushr 24) and 0x7).toInt()
                if (encounterType == TILE_ENCOUNTER_LAND) mask[i] = 1
            }
            EncounterMask(layoutPtr, width, height, mask)
        }.getOrNull()
    }

    private fun romOffset(
        rom: ByteArray,
        ptr: Long,
        length: Int,
    ): Int? {
        if (ptr ushr 24 != 0x08L && ptr ushr 24 != 0x09L) return null
        val off = ptr - ROM_BASE
        if (off < 0 || off + length > rom.size) return null
        return off.toInt()
    }

    private fun u16(
        b: ByteArray,
        o: Int,
    ): Int = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun u32(
        b: ByteArray,
        o: Int,
    ): Long =
        (b[o].toLong() and 0xFF) or
            ((b[o + 1].toLong() and 0xFF) shl 8) or
            ((b[o + 2].toLong() and 0xFF) shl 16) or
            ((b[o + 3].toLong() and 0xFF) shl 24)

    private fun s32(
        b: ByteArray,
        o: Int,
    ): Int = u32(b, o).toInt()
}

/** Escolhe os passos só entre casas de encontro perto da âncora (separado para testar). */
class GrassWalker(
    private val mask: EncounterMask,
    private val anchor: Pair<Int, Int>,
    private val radius: Int = 3,
) {
    private val blocked = mutableSetOf<Pair<Int, Int>>()

    /** Casas de encontro a até [radius] passos da âncora. */
    val allowed: List<Pair<Int, Int>> =
        (-radius..radius).flatMap { dx ->
            (-radius..radius).mapNotNull { dy ->
                val t = (anchor.first + dx) to (anchor.second + dy)
                t.takeIf { kotlin.math.abs(dx) + kotlin.math.abs(dy) <= radius && mask.isEncounter(t.first, t.second) }
            }
        }

    /** Serve para andar: a âncora é de encontro e tem pelo menos uma vizinha de encontro. */
    val usable: Boolean get() = anchor in allowed && neighbors(anchor).isNotEmpty()

    fun markBlocked(tile: Pair<Int, Int>) {
        blocked += tile
    }

    private fun isFree(t: Pair<Int, Int>) = t in allowed && t !in blocked

    private fun neighbors(p: Pair<Int, Int>): List<Pair<Int, Int>> =
        listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
            .map { (dx, dy) -> (p.first + dx) to (p.second + dy) }
            .filter { isFree(it) }

    /** Próxima casa para onde ir saindo de [pos] (sem voltar para [previous] se der). */
    fun nextTarget(
        pos: Pair<Int, Int>,
        previous: Pair<Int, Int>?,
        random: kotlin.random.Random = kotlin.random.Random,
    ): Pair<Int, Int>? {
        if (!isFree(pos)) {
            // Fora do mato (ou longe demais): volta para a casa de encontro mais perto.
            return allowed.filter { it !in blocked }
                .minByOrNull { kotlin.math.abs(it.first - pos.first) + kotlin.math.abs(it.second - pos.second) }
        }
        val options = neighbors(pos)
        if (options.isEmpty()) return null
        val forward = options.filter { it != previous }
        return (forward.ifEmpty { options }).random(random)
    }
}
