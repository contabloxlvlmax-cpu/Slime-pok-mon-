package com.swordfish.lemuroid.app.shared.game.shiny

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShinyDetectorTest {
    private val stateSize = 0x61000
    private val tid = 12345L
    private val sid = 54321L
    private val otId = (sid shl 16) or tid

    private fun state(code: String): ByteArray {
        val s = ByteArray(stateSize)
        writeU32(s, 0, 0x0100000BL)
        code.toByteArray().copyInto(s, 0x1C)
        return s
    }

    private fun writeU32(b: ByteArray, o: Int, v: Long) {
        for (i in 0 until 4) b[o + i] = ((v ushr (8 * i)) and 0xFF).toByte()
    }

    private fun ewram(addr: Long) = 0x21000 + (addr - 0x02000000L).toInt()
    private fun iwram(addr: Long) = 0x19000 + (addr - 0x03000000L).toInt()

    private fun putMon(s: ByteArray, offset: Int, pid: Long) {
        writeU32(s, offset, pid)
        writeU32(s, offset + 4, otId)
        s[offset + 0x13] = 0x02 // hasSpecies
    }

    // PID shiny: pidHi ^ pidLo == tid ^ sid  -> resultado 0
    private val shinyPid = (0x1234L shl 16) or (0x1234L xor tid xor sid)
    private val normalPid = 0xDEADBEEFL

    @Test
    fun formula() {
        assertTrue(ShinyDetector.isShiny(shinyPid, otId))
        assertFalse(ShinyDetector.isShiny(normalPid, otId))
        // Limite: valor 7 é shiny, 8 não
        assertTrue(ShinyDetector.isShiny(shinyPid xor 7, otId))
        assertFalse(ShinyDetector.isShiny(shinyPid xor 8, otId))
    }

    @Test
    fun detectsWildShinyInFireRed() {
        val s = state("BPRE")
        putMon(s, ewram(0x02024284), normalPid) // nosso time
        putMon(s, ewram(0x0202402C), shinyPid) // selvagem
        val d = ShinyDetector()
        val hit = d.scan(s)
        assertNotNull(hit)
        assertTrue(hit!!.inEnemyParty)
        d.acknowledge(hit.key)
        assertNull(d.scan(s))
    }

    @Test
    fun normalWildIsIgnored() {
        val s = state("BPRE")
        putMon(s, ewram(0x0202402C), normalPid)
        assertNull(ShinyDetector().scan(s))
    }

    @Test
    fun emptySlotsAndEggsAreIgnored() {
        val s = state("BPEE")
        // slot vazio (tudo zero) daria XOR 0 = "shiny" sem a checagem
        assertNull(ShinyDetector().scan(s))
        putMon(s, ewram(0x02024744), shinyPid)
        s[ewram(0x02024744) + 0x13] = 0x01 // ovo ruim
        assertNull(ShinyDetector().scan(s))
    }

    @Test
    fun existingPartyShinyIsBaseline_newStarterIsDetected() {
        val s = state("BPEE")
        putMon(s, ewram(0x020244EC), shinyPid) // já tinha
        val d = ShinyDetector()
        assertNull(d.scan(s))
        putMon(s, ewram(0x020244EC) + 100, shinyPid xor 1) // novo shiny no time
        val hit = d.scan(s)
        assertNotNull(hit)
        assertFalse(hit!!.inEnemyParty)
        assertEquals(1, hit.slot)
    }

    @Test
    fun rubyUsesIwram() {
        val s = state("AXVE")
        putMon(s, iwram(0x030045C0), shinyPid)
        assertNotNull(ShinyDetector().scan(s))
    }

    @Test
    fun leafGreenAddresses() {
        val s = state("BPGE")
        putMon(s, ewram(0x0202402C), shinyPid) // LeafGreen usa a mesma RAM do FireRed
        assertNotNull(ShinyDetector().scan(s))
    }

    @Test
    fun unknownGameOrBadStateIsUnsupported() {
        assertFalse(ShinyDetector().isSupported(state("AMTE")))
        assertFalse(ShinyDetector().isSupported(ByteArray(100)))
        assertTrue(ShinyDetector().isSupported(state("BPRE")))
    }
}

class PlayerPositionTest {
    private fun writeU32(b: ByteArray, o: Int, v: Long) {
        for (i in 0 until 4) b[o + i] = ((v ushr (8 * i)) and 0xFF).toByte()
    }

    private fun state(code: String): ByteArray {
        val s = ByteArray(0x61000)
        writeU32(s, 0, 0x0100000BL)
        code.toByteArray().copyInto(s, 0x1C)
        return s
    }

    @Test
    fun fireRedFollowsSaveBlockPointer() {
        val s = state("BPRE")
        // gSaveBlock1Ptr (IWRAM 0x03005008) -> 0x0202552C ; x=12, y=-3
        writeU32(s, 0x19000 + 0x5008, 0x0202552CL)
        val o = 0x21000 + 0x2552C
        s[o] = 12; s[o + 1] = 0; s[o + 2] = 0xFD.toByte(); s[o + 3] = 0xFF.toByte()
        org.junit.Assert.assertEquals(12 to -3, ShinyDetector().playerPosition(s))
        org.junit.Assert.assertTrue(ShinyDetector().supportsFishing(s))
    }

    @Test
    fun rubyUsesFixedSaveBlockAndNoFishing() {
        val s = state("AXVE")
        val o = 0x21000 + 0x25734
        s[o] = 7; s[o + 2] = 9
        org.junit.Assert.assertEquals(7 to 9, ShinyDetector().playerPosition(s))
        org.junit.Assert.assertFalse(ShinyDetector().supportsFishing(s))
    }

    @Test
    fun invalidPointerGivesNull() {
        val s = state("BPEE")
        writeU32(s, 0x19000 + 0x5D8C, 0x08001234L) // aponta para a ROM: inválido
        org.junit.Assert.assertNull(ShinyDetector().playerPosition(s))
    }
}
