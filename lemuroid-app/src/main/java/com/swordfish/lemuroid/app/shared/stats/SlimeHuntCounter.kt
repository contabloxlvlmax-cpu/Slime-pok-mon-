package com.swordfish.lemuroid.app.shared.stats

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Slime droid: contador da caçada atual, por jogo e por modo (inicial, grama, água).
 * Não zera quando o AUTO é desligado nem quando o app fecha: só quando sai o shiny
 * ou quando o jogador manda zerar.
 */
object SlimeHuntCounter {
    private fun file(context: Context) = File(context.filesDir, "slime_hunt_counter.json")

    fun key(
        game: String,
        mode: String,
    ) = "$game|$mode"

    @Synchronized
    private fun readAll(context: Context): JSONObject =
        runCatching { JSONObject(file(context).readText()) }.getOrDefault(JSONObject())

    @Synchronized
    fun get(
        context: Context,
        key: String,
    ): Int = readAll(context).optInt(key, 0)

    @Synchronized
    fun set(
        context: Context,
        key: String,
        value: Int,
    ) {
        val json = readAll(context)
        if (value <= 0) json.remove(key) else json.put(key, value)
        runCatching {
            val target = file(context)
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeText(json.toString())
            tmp.renameTo(target)
        }
    }

    fun clear(
        context: Context,
        key: String,
    ) {
        set(context, key, 0)
        clearFound(context, key)
    }

    /** Saiu o shiny com [total] encontros: fica guardado até o jogador zerar. */
    @Synchronized
    fun markFound(
        context: Context,
        key: String,
        total: Int,
    ) {
        set(context, key, total)
        val json = readAll(context).put("$key|found", total)
        writeAll(context, json)
    }

    @Synchronized
    fun foundAt(
        context: Context,
        key: String,
    ): Int? = readAll(context).let { if (it.has("$key|found")) it.optInt("$key|found") else null }

    @Synchronized
    fun clearFound(
        context: Context,
        key: String,
    ) {
        val json = readAll(context)
        if (json.has("$key|found")) {
            json.remove("$key|found")
            writeAll(context, json)
        }
    }

    private fun writeAll(
        context: Context,
        json: JSONObject,
    ) {
        runCatching {
            val target = file(context)
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeText(json.toString())
            tmp.renameTo(target)
        }
    }
}
