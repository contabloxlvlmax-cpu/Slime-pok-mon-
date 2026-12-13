package com.swordfish.lemuroid.app.shared.game.engine

import com.swordfish.libretrodroid.LibretroDroid
import timber.log.Timber

/**
 * Slime droid — "motor Slime": acesso direto ao jogo pelo mGBA próprio do app.
 * Ler/escrever na memória, remendar a ROM e chamar funções do jogo.
 * Só existe no processo onde o jogo está rodando (cada cópia tem o seu).
 */
object SlimeEngine {
    fun version(): Int = runCatching { LibretroDroid.slimeApiVersion() }.getOrDefault(0)

    val available: Boolean get() = version() >= 1

    fun read(
        address: Long,
        length: Int,
    ): ByteArray? =
        runCatching { LibretroDroid.slimeRead(address, length) }
            .onFailure { Timber.e(it, "SlimeEngine.read") }
            .getOrNull()
            ?.takeIf { it.size == length }

    fun write(
        address: Long,
        data: ByteArray,
    ): Boolean =
        runCatching { LibretroDroid.slimeWrite(address, data) == data.size }
            .onFailure { Timber.e(it, "SlimeEngine.write") }
            .getOrDefault(false)

    /** Chama uma função do jogo (endereço com bit 0 = THUMB). null = não voltou. */
    fun call(
        function: Long,
        vararg args: Int,
        maxSteps: Int = 2_000_000,
    ): Long? =
        runCatching { LibretroDroid.slimeCall(function, args, maxSteps) }
            .onFailure { Timber.e(it, "SlimeEngine.call") }
            .getOrNull()
            ?.takeIf { it >= 0 }
}
