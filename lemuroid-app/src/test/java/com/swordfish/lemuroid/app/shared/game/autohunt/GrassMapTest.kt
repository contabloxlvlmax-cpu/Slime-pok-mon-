package com.swordfish.lemuroid.app.shared.game.autohunt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GrassMapTest {
    private fun w32(b: ByteArray, o: Int, v: Long) {
        for (i in 0 until 4) b[o + i] = ((v ushr (8 * i)) and 0xFF).toByte()
    }

    private fun w16(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private val layoutPtr = 0x08001000L

    /** Mapa 5x4: "G" = mato (bloco 1 primário ou 643 secundário), "." = chão (bloco 0). */
    private val rows = listOf(
        ".....",
        ".GGG.",
        ".GsG.",
        ".....",
    )

    private fun rom(): ByteArray {
        val r = ByteArray(0x6000)
        "BPRE".toByteArray().copyInto(r, 0xAC)
        // MapLayout
        w32(r, 0x1000, 5) // width
        w32(r, 0x1004, 4) // height
        w32(r, 0x100C, 0x08002000) // map
        w32(r, 0x1010, 0x08003000) // primary tileset
        w32(r, 0x1014, 0x08003100) // secondary tileset
        w32(r, 0x3000 + 0x14, 0x08004000) // primary attrs
        w32(r, 0x3100 + 0x14, 0x08005000) // secondary attrs
        // atributos: bloco primário 1 = encontro em terra (bits 24-26 = 1), comportamento 0x02 (mato)
        w32(r, 0x4000 + 1 * 4, (1L shl 24) or 0x02)
        // bloco secundário 643 -> índice 3: encontro em terra
        w32(r, 0x5000 + 3 * 4, (1L shl 24) or 0x02)
        // grade (com bits de colisão nos bits altos, que devem ser ignorados)
        rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, c ->
                val id = when (c) { 'G' -> 1; 's' -> 643; else -> 0 }
                w16(r, 0x2000 + (x + y * 5) * 2, id or 0x0C00)
            }
        }
        return r
    }

    private fun state(code: String = "BPRE"): ByteArray {
        val s = ByteArray(0x61000)
        w32(s, 0, 0x0100000BL)
        code.toByteArray().copyInto(s, 0x1C)
        w32(s, 0x21000 + 0x36DFC, layoutPtr)
        return s
    }

    @Test
    fun readsEncounterTilesFromRom() {
        assertEquals(layoutPtr, GrassMapReader.currentLayoutPtr(state()))
        val mask = GrassMapReader.build(rom(), layoutPtr)
        assertNotNull(mask)
        mask!!
        rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, c -> assertEquals("($x,$y)", c != '.', mask.isEncounter(x, y)) }
        }
        assertFalse(mask.isEncounter(-1, 0))
        assertFalse(mask.isEncounter(5, 0))
    }

    @Test
    fun onlyFireRed() {
        assertNull(GrassMapReader.currentLayoutPtr(state("BPEE")))
        val wrong = rom().also { "BPEE".toByteArray().copyInto(it, 0xAC) }
        assertNull(GrassMapReader.build(wrong, layoutPtr))
        assertNull(GrassMapReader.build(rom(), 0x02001000)) // ponteiro que não é da ROM
    }

    @Test
    fun walkerStaysOnGrass() {
        val mask = GrassMapReader.build(rom(), layoutPtr)!!
        val walker = GrassWalker(mask, anchor = 2 to 1)
        assertTrue(walker.usable)
        val random = Random(42)
        var pos = 2 to 1
        var prev: Pair<Int, Int>? = null
        repeat(200) {
            val next = walker.nextTarget(pos, prev, random)!!
            assertTrue("passo para fora do mato: $next", mask.isEncounter(next.first, next.second))
            assertEquals(1, kotlin.math.abs(next.first - pos.first) + kotlin.math.abs(next.second - pos.second))
            prev = pos
            pos = next
        }
    }

    @Test
    fun walkerComesBackWhenOutside() {
        val mask = GrassMapReader.build(rom(), layoutPtr)!!
        val walker = GrassWalker(mask, anchor = 2 to 1)
        // Fugiu para o chão em (0,0): o alvo é a casa de mato mais perto
        val back = walker.nextTarget(0 to 0, null)!!
        assertEquals(1 to 1, back)
    }

    @Test
    fun anchorNotOnGrassIsNotUsable() {
        val mask = GrassMapReader.build(rom(), layoutPtr)!!
        assertFalse(GrassWalker(mask, anchor = 0 to 0).usable)
    }
}
