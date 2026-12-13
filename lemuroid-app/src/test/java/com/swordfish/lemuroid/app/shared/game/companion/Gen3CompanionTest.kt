package com.swordfish.lemuroid.app.shared.game.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Gen3CompanionTest {
    private val orders =
        listOf(
            "GAEM", "GAME", "GEAM", "GEMA", "GMAE", "GMEA", "AGEM", "AGME", "AEGM", "AEMG", "AMGE", "AMEG",
            "EGAM", "EGMA", "EAGM", "EAMG", "EMGA", "EMAG", "MGAE", "MGEA", "MAGE", "MAEG", "MEGA", "MEAG",
        )

    private fun w32(b: ByteArray, o: Int, v: Long) {
        for (i in 0 until 4) b[o + i] = ((v ushr (8 * i)) and 0xFF).toByte()
    }

    private fun w16(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte(); b[o + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    /** Monta um Pokémon do time como o jogo (criptografado + checksum). */
    private fun putMon(s: ByteArray, o: Int, pid: Long, otId: Long, species: Int, ivs: IntArray, evs: IntArray, moves: IntArray, level: Int) {
        w32(s, o, pid); w32(s, o + 4, otId)
        Gen3Text.encode("ABRA").copyInto(s, o + 8); s[o + 12] = 0xFF.toByte()
        s[o + 0x13] = 0x02
        val blocks = Array(4) { IntArray(3) }
        val ord = orders[(pid % 24).toInt()]
        val g = blocks[ord.indexOf('G')]; val a = blocks[ord.indexOf('A')]; val e = blocks[ord.indexOf('E')]; val m = blocks[ord.indexOf('M')]
        g[0] = species or (13 shl 16); g[1] = 1000; g[2] = (70 shl 8)
        a[0] = moves[0] or (moves[1] shl 16); a[1] = moves[2] or (moves[3] shl 16); a[2] = 0x0A141E23
        e[0] = evs[0] or (evs[1] shl 8) or (evs[2] shl 16) or (evs[3] shl 24); e[1] = evs[4] or (evs[5] shl 8)
        m[0] = (5 shl 16); m[1] = ivs.foldIndexed(0) { i, acc, v -> acc or (v shl (5 * i)) } or (1 shl 31)
        val plain = blocks.flatMap { it.toList() }
        var sum = 0
        plain.forEach { sum += (it and 0xFFFF) + ((it ushr 16) and 0xFFFF) }
        w16(s, o + 0x1C, sum and 0xFFFF)
        val key = (pid xor otId) and 0xFFFFFFFFL
        plain.forEachIndexed { i, v -> w32(s, o + 32 + i * 4, (v.toLong() and 0xFFFFFFFFL) xor key) }
        s[o + 0x54] = level.toByte(); w16(s, o + 0x56, 20); w16(s, o + 0x58, 25)
    }

    @Test
    fun readsPartyMonCompletely() {
        val s = ByteArray(0x61000)
        w32(s, 0, 0x0100000BL); "BPRE".toByteArray().copyInto(s, 0x1C)
        val partyOff = 0x21000 + (0x02024284 - 0x02000000)
        for (pid in listOf(0x12345678L, 0x0000000CL, 0xDEADBEEFL)) {
            putMon(s, partyOff, pid, 0x1234ABCDL, 63, intArrayOf(31, 0, 15, 20, 31, 7), intArrayOf(4, 252, 0, 252, 0, 0), intArrayOf(100, 0, 0, 0), 12)
            val mon = Gen3Save(s).party().first()
            assertEquals(63, mon.species)
            assertEquals("ABRA", mon.nickname)
            assertEquals(13, mon.heldItem)
            assertEquals(31, mon.ivs[0]); assertEquals(15, mon.ivs[2]); assertEquals(7, mon.ivs[5])
            assertEquals(252, mon.evs[1]); assertEquals(252, mon.evs[3])
            assertEquals(100, mon.moves[0])
            assertEquals(1, mon.abilityBit)
            assertEquals(70, mon.friendship)
            assertEquals(5, mon.metLevel)
            assertEquals(12, mon.level)
            assertEquals((pid % 25).toInt(), mon.nature)
        }
    }

    @Test
    fun findsTablesInRom() {
        val rom = ByteArray(0x200000)
        val names = 0x100000
        // nomes das espécies (índice 0 vazio), seguidos dos nomes dos golpes
        listOf("??????????", "BULBASAUR", "IVYSAUR").forEachIndexed { i, n ->
            val b = Gen3Text.encode(n); b.copyInto(rom, names + i * 11); rom[names + i * 11 + b.size] = 0xFF.toByte()
        }
        listOf("-", "POUND", "KARATE CHOP").forEachIndexed { i, n ->
            val b = Gen3Text.encode(n); b.copyInto(rom, names + 412 * 11 + i * 13); rom[names + 412 * 11 + i * 13 + b.size] = 0xFF.toByte()
        }
        val stats = 0x40000
        byteArrayOf(45, 49, 49, 45, 65, 65, 12, 3).copyInto(rom, stats + 28)
        byteArrayOf(60, 62, 63, 60, 80, 80, 12, 3).copyInto(rom, stats + 56)
        rom[stats + 28 + 19] = 3
        val moves = 0x50000
        byteArrayOf(0, 40, 0, 100, 35).copyInto(rom, moves + 12)
        byteArrayOf(43, 50, 1, 100, 25).copyInto(rom, moves + 24)
        val r = Gen3Rom.load(rom)
        assertTrue(r.supported)
        assertEquals("BULBASAUR", r.speciesName(1))
        assertEquals("IVYSAUR", r.speciesName(2))
        assertEquals(12, r.base(1)!!.type1)
        assertEquals(3, r.base(1)!!.growthRate)
        assertEquals("KARATE CHOP", r.moveName(2))
        assertEquals(40, r.move(1)!!.power)
        assertEquals(1, r.move(2)!!.type)
    }

    @Test
    fun typesNaturesAndStats() {
        // Água contra Fogo/Pedra = 4x; Elétrico contra Terra = 0
        assertEquals(4.0, Gen3Types.against(11, 10, 5), 0.0)
        assertEquals(0.0, Gen3Types.against(13, 4, 4), 0.0)
        // Adamant: +Atq -AtqE
        assertEquals(0 to 3, Gen3Natures.effect(3))
        // Garchomp-like conta conhecida: Pikachu nível 50, base 35 HP, IV 31, EV 0 -> 110
        assertEquals(110, Gen3Calc.stats(intArrayOf(35, 55, 30, 90, 50, 40), IntArray(6) { 31 }, IntArray(6), 50, 0)[0])
        assertEquals(125000, Gen3Growth.expFor(0, 50).toInt())
        assertEquals(50, Gen3Growth.levelFor(0, 125000))
    }

    @Test
    fun healRestoresHpStatusAndPp() {
        val s = ByteArray(0x61000)
        w32(s, 0, 0x0100000BL); "BPRE".toByteArray().copyInto(s, 0x1C)
        val partyOff = 0x21000 + (0x02024284 - 0x02000000)
        putMon(s, partyOff, 0x0000000CL, 0x1234ABCDL, 63, IntArray(6) { 10 }, IntArray(6), intArrayOf(100, 33, 0, 0), 12)
        w32(s, partyOff + 0x50, 8) // envenenado
        val party = s.copyOfRange(partyOff, partyOff + 600)
        val ok = Gen3MonEditor.heal(party, 0) { move -> if (move == 100) 20 else 35 }
        assertTrue(ok)
        party.copyInto(s, partyOff)
        val mon = Gen3Save(s).party().first() // só lê se o checksum estiver certo
        assertEquals(25, mon.hp)
        assertEquals(0, mon.status)
        assertEquals(20, mon.pp[0])
        assertEquals(35, mon.pp[1])
        assertEquals(63, mon.species)
    }

    @Test
    fun makeShinyKeepsNatureGenderAndData() {
        val s = ByteArray(0x61000)
        w32(s, 0, 0x0100000BL); "BPRE".toByteArray().copyInto(s, 0x1C)
        val partyOff = 0x21000 + (0x02024284 - 0x02000000)
        val otId = 0x1234ABCDL
        for (pid in listOf(0x12345678L, 0x0000000CL, 0xDEADBEEFL, 0x00ABCDEFL)) {
            putMon(s, partyOff, pid, otId, 63, intArrayOf(31, 0, 15, 20, 31, 7), intArrayOf(4, 252, 0, 252, 0, 0), intArrayOf(100, 0, 0, 0), 12)
            val before = Gen3Save(s).party().first()
            assertTrue(!before.shiny || pid == 0L)
            val newPid = Gen3Crypto.shinyPid(pid, otId)!!
            val bytes = s.copyOfRange(partyOff, partyOff + 600)
            assertTrue(Gen3Crypto.changePid(bytes, 0, newPid))
            assertTrue(Gen3Crypto.perfectIvs(bytes, 0))
            bytes.copyInto(s, partyOff)
            val after = Gen3Save(s).party().first()
            assertTrue(after.shiny)
            assertEquals(before.nature, after.nature)
            assertEquals(pid and 0xFF, after.pid and 0xFF) // mesmo gênero
            assertEquals(63, after.species)
            assertEquals(100, after.moves[0])
            assertEquals(252, after.evs[1])
            assertEquals(186, after.ivTotal)
            assertEquals(1, after.abilityBit)
        }
    }
}
