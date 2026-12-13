package com.swordfish.lemuroid.app.shared.game.cheats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CheatCodesTest {
    private fun ok(raw: String) = (CheatCodes.normalize(raw) as CheatCodes.Result.Ok).code

    @Test
    fun singleLine() {
        assertEquals("12345678 9ABCDEF0", ok("12345678 9abcdef0"))
        assertEquals("12345678 9ABCDEF0", ok("123456789ABCDEF0"))
    }

    @Test
    fun multiLinePastedWithBlankLines() {
        assertEquals("AAAAAAAA BBBBBBBB+CCCCCCCC DDDDDDDD", ok("aaaaaaaa bbbbbbbb\n\n  cccccccc dddddddd  \n"))
    }

    @Test
    fun codeBreakerShortLine() {
        assertEquals("82025840 0001", ok("82025840 0001"))
    }

    @Test
    fun errors() {
        assertTrue(CheatCodes.normalize("") is CheatCodes.Result.Error)
        assertTrue(CheatCodes.normalize("XYZ12345 00000000") is CheatCodes.Result.Error)
        assertTrue(CheatCodes.normalize("1234 5678") is CheatCodes.Result.Error)
    }

    @Test
    fun displayIsOneLinePerPart() {
        assertEquals("AAAAAAAA BBBBBBBB\nCCCCCCCC DDDDDDDD", CheatCodes.display("AAAAAAAA BBBBBBBB+CCCCCCCC DDDDDDDD"))
    }
}

class ParV3AndRomInfoTest {
    @Test
    fun decryptMatchesMgba() {
        // Valores conferidos com o código C do próprio mGBA
        assertEquals(0 to 0x18022769, ParV3.decrypt(0x3AF85ACA, 0xC4D18CEC.toInt()))
        assertEquals(0x00002100 to 0, ParV3.decrypt(0x78DA95DF, 0x44018CB4))
    }

    @Test
    fun userShinyCodeWithOneLineIsIncomplete() {
        assertTrue(CheatCodes.normalize("1670047D 04815C68") is CheatCodes.Result.Error)
        assertTrue(CheatCodes.normalize("1670047D 04815C68\n18452A7D DDE55BCC") is CheatCodes.Result.Ok)
        assertTrue(CheatCodes.normalize("509197D3 542975F4\n78DA95DF 44018CB4") is CheatCodes.Result.Ok)
        assertTrue(CheatCodes.normalize("3AF85ACA C4D18CEC\n8E883EFF 92E9660D") is CheatCodes.Result.Ok)
        // CodeBreaker não é afetado
        assertTrue(CheatCodes.normalize("82025840 0044") is CheatCodes.Result.Ok)
    }

    @Test
    fun romHeader() {
        val h = ByteArray(0xC0)
        "POKEMON FIRE".toByteArray().copyInto(h, 0xA0)
        "BPRE".toByteArray().copyInto(h, 0xAC)
        h[0xBC] = 1
        val info = RomInfo.parse(h)!!
        assertEquals("BPRE", info.code)
        assertEquals(1, info.version)
        assertEquals("FireRed (EUA) • código BPRE • versão 1.1", info.describe())
    }
}
