package com.swordfish.lemuroid.app.shared.stats

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.pow

/**
 * Slime droid: contadores da tela inicial ("Shinies achados" e "Resets no total"),
 * resets por dia e o histórico de cada shiny achado pelo AUTO.
 * O jogo roda em outro processo, por isso é um arquivo (lido de novo toda vez que a tela volta).
 */
object SlimeStats {
    data class Stats(val shinies: Int = 0, val attempts: Long = 0)

    /** Um shiny achado pelo AUTO. */
    data class ShinyRecord(
        val name: String,
        val game: String,
        val mode: String,
        val encounters: Int,
        val at: Long,
    )

    private const val KEEP_DAYS = 60
    private const val KEEP_HISTORY = 300

    /** Chance de um shiny em cada encontro (Gen 3). */
    const val SHINY_ODDS = 8192.0

    private fun file(context: Context) = File(context.filesDir, "slime_stats.json")

    private fun day(at: Long = System.currentTimeMillis()) = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(at))

    @Synchronized
    private fun readJson(context: Context): JSONObject = runCatching { JSONObject(file(context).readText()) }.getOrDefault(JSONObject())

    @Synchronized
    private fun writeJson(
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

    @Synchronized
    fun read(context: Context): Stats =
        readJson(context).let { Stats(it.optInt("shinies", 0), it.optLong("attempts", 0)) }

    @Synchronized
    fun add(
        context: Context,
        shinies: Int = 0,
        attempts: Long = 0,
    ) {
        if (shinies == 0 && attempts == 0L) return
        val json = readJson(context)
        json.put("shinies", json.optInt("shinies", 0) + shinies)
        json.put("attempts", json.optLong("attempts", 0) + attempts)
        if (attempts > 0) {
            val daily = json.optJSONObject("daily") ?: JSONObject()
            val today = day()
            daily.put(today, daily.optLong(today, 0) + attempts)
            // Só os últimos 60 dias.
            val keys = daily.keys().asSequence().toList().sortedDescending()
            keys.drop(KEEP_DAYS).forEach { daily.remove(it) }
            json.put("daily", daily)
        }
        writeJson(context, json)
    }

    @Synchronized
    fun addShinyRecord(
        context: Context,
        game: String,
        mode: String,
        encounters: Int,
        name: String?,
    ) {
        val json = readJson(context)
        val history = json.optJSONArray("history") ?: JSONArray()
        history.put(
            JSONObject()
                .put("name", name ?: "Shiny")
                .put("game", game)
                .put("mode", mode)
                .put("encounters", encounters)
                .put("at", System.currentTimeMillis()),
        )
        while (history.length() > KEEP_HISTORY) history.remove(0)
        json.put("history", history)
        writeJson(context, json)
    }

    /** Histórico, do mais novo para o mais velho. */
    @Synchronized
    fun history(context: Context): List<ShinyRecord> {
        val arr = readJson(context).optJSONArray("history") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            ShinyRecord(
                o.optString("name", "Shiny"),
                o.optString("game", ""),
                o.optString("mode", ""),
                o.optInt("encounters", 0),
                o.optLong("at", 0),
            )
        }.reversed()
    }

    /** Resets/encontros dos últimos [days] dias (do mais velho para hoje). */
    @Synchronized
    fun lastDays(
        context: Context,
        days: Int = 7,
    ): List<Pair<String, Long>> {
        val daily = readJson(context).optJSONObject("daily") ?: JSONObject()
        val now = System.currentTimeMillis()
        return (days - 1 downTo 0).map { back ->
            val d = day(now - back * 24L * 60 * 60 * 1000)
            d to daily.optLong(d, 0)
        }
    }

    /** Chance de já ter achado um shiny depois de [encounters] tentativas (0..1). */
    fun chanceByNow(encounters: Long): Double = 1.0 - (1.0 - 1.0 / SHINY_ODDS).pow(encounters.toDouble())
}
