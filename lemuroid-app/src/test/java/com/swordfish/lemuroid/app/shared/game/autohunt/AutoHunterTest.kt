package com.swordfish.lemuroid.app.shared.game.autohunt

import com.swordfish.lemuroid.app.shared.game.shiny.ShinyDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoHunterTest {
    private val tid = 12345L
    private val sid = 54321L
    private val otId = (sid shl 16) or tid
    private val shinyPid = (0x1234L shl 16) or (0x1234L xor tid xor sid)
    private val normalPid = 0xDEADBEEFL
    private val normalPid2 = 0xCAFEBABEL

    private fun writeU32(b: ByteArray, o: Int, v: Long) {
        for (i in 0 until 4) b[o + i] = ((v ushr (8 * i)) and 0xFF).toByte()
    }

    private fun fireRedState(vararg partyPids: Long): ByteArray {
        val s = ByteArray(0x61000)
        writeU32(s, 0, 0x0100000BL)
        "BPRE".toByteArray().copyInto(s, 0x1C)
        partyPids.forEachIndexed { slot, pid ->
            val o = 0x21000 + (0x02024284 - 0x02000000) + slot * 100
            writeU32(s, o, pid)
            writeU32(s, o + 4, otId)
            s[o + 0x13] = 0x02
        }
        return s
    }

    private fun key(pid: Long) = (pid shl 32) or otId

    private fun mons(state: ByteArray) = ShinyDetector().mons(state)!!

    @Test
    fun charmanderSoftResetLoop() {
        val tracker = HuntTracker(mons(fireRedState()).map { it.key }.toSet())
        // Abertura / título / RAM zerada: nada ainda
        assertEquals(HuntTracker.Outcome.Waiting, tracker.evaluate(mons(fireRedState())))
        // Tentativa 1: Charmander normal -> reinicia
        assertEquals(HuntTracker.Outcome.NotShiny, tracker.evaluate(mons(fireRedState(normalPid))))
        // Tentativa 2: outro Charmander normal -> reinicia
        assertEquals(HuntTracker.Outcome.NotShiny, tracker.evaluate(mons(fireRedState(normalPid2))))
        // Tentativa 3: shiny -> para
        assertEquals(HuntTracker.Outcome.Shiny(key(shinyPid)), tracker.evaluate(mons(fireRedState(shinyPid))))
    }

    @Test
    fun pokemonFromTheSaveIsLearnedAndIgnored() {
        // Jogador apertou AUTO com o time vazio, mas o save do jogo já tinha um Pokémon (normalPid).
        val tracker = HuntTracker(emptySet())
        // 1ª tentativa: o Pokémon do save parece "novo" -> reinicia (custa uma tentativa)
        assertEquals(HuntTracker.Outcome.NotShiny, tracker.evaluate(mons(fireRedState(normalPid))))
        // 2ª tentativa: ele aparece de novo igualzinho -> é do save, ignora e continua esperando
        assertEquals(HuntTracker.Outcome.Waiting, tracker.evaluate(mons(fireRedState(normalPid))))
        // Quando chega o sorteado, decide por ele
        assertEquals(HuntTracker.Outcome.Shiny(key(shinyPid)), tracker.evaluate(mons(fireRedState(normalPid, shinyPid))))
    }

    @Test
    fun shinyAlreadyInTeamDoesNotStop() {
        val start = fireRedState(shinyPid)
        val tracker = HuntTracker(mons(start).map { it.key }.toSet())
        assertEquals(HuntTracker.Outcome.Waiting, tracker.evaluate(mons(start)))
        assertEquals(HuntTracker.Outcome.NotShiny, tracker.evaluate(mons(fireRedState(shinyPid, normalPid))))
    }

    @Test
    fun unsupportedGame() {
        val s = ByteArray(0x61000)
        writeU32(s, 0, 0x0100000BL)
        "AMTE".toByteArray().copyInto(s, 0x1C)
        assertNull(ShinyDetector().mons(s))
    }
}

class GrassBoxTest {
    @Test
    fun boxStaysAroundAnchor() {
        val tiles = GrassBox.tiles(10 to 20, -1 to 1)
        assertEquals(listOf(10 to 20, 9 to 20, 9 to 21, 10 to 21), tiles)
    }

    @Test
    fun walksBackWhenOutside() {
        val tiles = GrassBox.tiles(10 to 20, 1 to 1)
        // Saiu 3 casas para a esquerda: o mais perto é a âncora, e o passo é para a direita
        val near = GrassBox.nearest(7 to 20, tiles)
        assertEquals(10 to 20, near)
        assertEquals(1 to 0, GrassBox.stepToward(7 to 20, near))
        // Saiu para baixo: volta para cima
        assertEquals(0 to -1, GrassBox.stepToward(11 to 25, GrassBox.nearest(11 to 25, tiles)))
    }
}
