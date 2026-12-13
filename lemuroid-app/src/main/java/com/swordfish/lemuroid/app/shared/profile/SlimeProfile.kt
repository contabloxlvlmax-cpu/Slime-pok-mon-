package com.swordfish.lemuroid.app.shared.profile

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Slime droid: preferências da aba Perfil (visual escolhido, apelido e o que aparece na tela inicial).
 * Guardado em SharedPreferences e exposto como StateFlow para a interface mudar na hora.
 */
object SlimeProfile {
    enum class Skin(val label: String) {
        GAMEBOY("Game Boy clássico"),
        GBC("Game Boy Color"),
        NES("8-bit"),
        NEON("Neon arcade"),
    }

    data class State(
        val skin: Skin = Skin.NEON,
        val nickname: String = "",
        val showStats: Boolean = true,
        val showConsoleFilter: Boolean = true,
        val showDiscover: Boolean = true,
        val verticalList: Boolean = false,
    )

    private const val PREFS = "slime_profile"
    private const val KEY_SKIN = "skin"
    private const val KEY_NICK = "nickname"
    private const val KEY_STATS = "show_stats"
    private const val KEY_FILTER = "show_console_filter"
    private const val KEY_DISCOVER = "show_discover"
    private const val KEY_VERTICAL = "vertical_list"

    private var flow: MutableStateFlow<State>? = null

    @Synchronized
    fun state(context: Context): StateFlow<State> {
        val existing = flow
        if (existing != null) return existing.asStateFlow()
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val loaded =
            State(
                skin = runCatching { Skin.valueOf(prefs.getString(KEY_SKIN, null) ?: "") }.getOrDefault(Skin.NEON),
                nickname = prefs.getString(KEY_NICK, "") ?: "",
                showStats = prefs.getBoolean(KEY_STATS, true),
                showConsoleFilter = prefs.getBoolean(KEY_FILTER, true),
                showDiscover = prefs.getBoolean(KEY_DISCOVER, true),
                verticalList = prefs.getBoolean(KEY_VERTICAL, false),
            )
        return MutableStateFlow(loaded).also { flow = it }.asStateFlow()
    }

    @Synchronized
    fun update(
        context: Context,
        change: (State) -> State,
    ) {
        state(context)
        val target = flow ?: return
        val next = change(target.value)
        target.value = next
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_SKIN, next.skin.name)
            .putString(KEY_NICK, next.nickname)
            .putBoolean(KEY_STATS, next.showStats)
            .putBoolean(KEY_FILTER, next.showConsoleFilter)
            .putBoolean(KEY_DISCOVER, next.showDiscover)
            .putBoolean(KEY_VERTICAL, next.verticalList)
            .apply()
    }
}
