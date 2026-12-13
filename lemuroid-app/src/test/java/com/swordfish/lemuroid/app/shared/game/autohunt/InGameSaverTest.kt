package com.swordfish.lemuroid.app.shared.game.autohunt

import org.junit.Assert.assertEquals
import org.junit.Test

class InGameSaverTest {
    @Test
    fun findsShinyInSaveRam() {
        val pid = 0x1234ABCDL
        val otId = 0xD431_3039L
        val key = (pid shl 32) or otId
        val needle = InGameSaver.needleFor(key)
        // little-endian: CD AB 34 12 39 30 31 D4
        assertEquals(listOf(0xCD, 0xAB, 0x34, 0x12, 0x39, 0x30, 0x31, 0xD4), needle.map { it.toInt() and 0xFF })

        val sram = ByteArray(0x20000)
        assertEquals(-1, InGameSaver.indexOf(sram, needle))
        needle.copyInto(sram, 0x1F00A)
        assertEquals(0x1F00A, InGameSaver.indexOf(sram, needle))
    }
}
