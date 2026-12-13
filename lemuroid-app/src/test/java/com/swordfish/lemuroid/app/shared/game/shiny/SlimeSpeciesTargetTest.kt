package com.swordfish.lemuroid.app.shared.game.shiny

import com.swordfish.lemuroid.app.shared.game.autohunt.HuntTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Espécie/nome lidos dos dados criptografados do Gen 3 e o filtro de alvo do Auto Hunt. */
class SlimeSpeciesTargetTest {
    private val otId = (54321L shl 16) or 12345L
    private val orders =
        listOf(
            "GAEM", "GAME", "GEAM", "GEMA", "GMAE", "GMEA", "AGEM", "AGME", "AEGM", "AEMG", "AMGE", "AMEG",
            "EGAM", "EGMA", "EAGM", "EAMG", "EMGA", "EMAG", "MGAE", "MGEA", "MAGE", "MAEG", "MEGA", "MEAG",
        )

    private fun writeU32(b: ByteArray, o: Int, v: Long) {
        for (i in 0 until 4) b[o + i] = ((v ushr (8 * i)) and 0xFF).toByte()
    }

    private fun state(): ByteArray {
        val s = ByteArray(0x61000)
        writeU32(s, 0, 0x0100000BL)
        "BPRE".toByteArray().copyInto(s, 0x1C)
        return s
    }

    private fun ewram(addr: Long) = 0x21000 + (addr - 0x02000000L).toInt()

    /** Escreve um Pokémon como o jogo: espécie no bloco Growth, criptografado com PID xor OTID. */
    private fun putMon(s: ByteArray, offset: Int, pid: Long, species: Int, name: String) {
        writeU32(s, offset, pid)
        writeU32(s, offset + 4, otId)
        name.uppercase().forEachIndexed { i, c -> s[offset + 8 + i] = (0xBB + (c - 'A')).toByte() }
        s[offset + 8 + name.length] = 0xFF.toByte()
        s[offset + 0x13] = 0x02
        val key = (pid xor otId) and 0xFFFFFFFFL
        val g = orders[(pid % 24).toInt()].indexOf('G')
        // Os 12 blocos de 4 bytes ficam todos criptografados; o 1º u16 do Growth é a espécie.
        for (w in 0 until 12) writeU32(s, offset + 32 + w * 4, key) // tudo zero depois de decifrar
        writeU32(s, offset + 32 + g * 12, (species.toLong() or (0x0005L shl 16)) xor key)
    }

    private val shinyPid = (0x1234L shl 16) or (0x1234L xor 12345L xor 54321L)

    @Test
    fun readsSpeciesAndNameForEveryOrder() {
        // Testa várias ordens de bloco (PID % 24 diferentes), shiny e normal.
        for (pid in listOf(shinyPid, 0xDEADBEEFL, 0x00000017L, 0x0000000CL, 0x12345678L)) {
            val s = state()
            putMon(s, ewram(0x0202402C), pid, 63, "Abra")
            val mon = ShinyDetector().enemyLead(s)!!
            assertEquals("pid=$pid", 63, mon.species)
            assertEquals("ABRA", mon.name)
        }
    }

    @Test
    fun targetFilterIgnoresOtherShinies() {
        val ignored = mutableListOf<String>()
        val t = HuntTracker(emptySet(), targetSpecies = 63, onIgnoredShiny = { ignored += it })
        val pidgey = ShinyDetector.Mon(key = 1L, shiny = true, inEnemyParty = true, species = 16, name = "PIDGEY")
        assertEquals(HuntTracker.Outcome.NotShiny, t.evaluate(listOf(pidgey)))
        assertEquals(listOf("PIDGEY"), ignored)
        assertNull(t.foundName)

        val abra = ShinyDetector.Mon(key = 2L, shiny = true, inEnemyParty = true, species = 63, name = "ABRA")
        assertTrue(t.evaluate(listOf(abra)) is HuntTracker.Outcome.Shiny)
        assertEquals("ABRA", t.foundName)
    }

    @Test
    fun noTargetStopsOnAnyShiny() {
        val t = HuntTracker(emptySet())
        val pidgey = ShinyDetector.Mon(key = 1L, shiny = true, inEnemyParty = true, species = 16, name = "PIDGEY")
        assertTrue(t.evaluate(listOf(pidgey)) is HuntTracker.Outcome.Shiny)
    }
}
