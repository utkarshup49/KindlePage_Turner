package com.utkarsh.kindleturner

import android.content.Context
import android.content.SharedPreferences

// All settings are kept in one small SharedPreferences file.
// The service reads them on every key press, so changes apply straight away.
object Prefs {

    // What a key does
    const val ACTION_PREV = "prev"
    const val ACTION_NEXT = "next"
    const val ACTION_NONE = "none"

    // How the volume keys are captured (see ReadingService for details)
    const val METHOD_AUTO = "auto"
    const val METHOD_REMOTE = "remote"
    const val METHOD_COMPAT = "compat"

    const val DEFAULT_PORT = 8080

    private fun prefs(context: Context): SharedPreferences {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    // Kindle address without "http://" and without a trailing slash
    fun host(context: Context): String {
        val raw = prefs(context).getString("host", "") ?: ""
        return raw.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .trimEnd('/')
    }

    fun port(context: Context): Int = prefs(context).getInt("port", DEFAULT_PORT)

    fun upAction(context: Context): String =
        prefs(context).getString("up_action", ACTION_PREV) ?: ACTION_PREV

    fun downAction(context: Context): String =
        prefs(context).getString("down_action", ACTION_NEXT) ?: ACTION_NEXT

    fun method(context: Context): String =
        prefs(context).getString("method", METHOD_AUTO) ?: METHOD_AUTO

    fun vibrateOnError(context: Context): Boolean = prefs(context).getBoolean("vibrate_error", true)

    fun vibrateOnTurn(context: Context): Boolean = prefs(context).getBoolean("vibrate_turn", false)

    // Set to true when Auto mode finds that this phone needs Compatibility mode
    fun learnedCompat(context: Context): Boolean = prefs(context).getBoolean("learned_compat", false)

    fun setLearnedCompat(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("learned_compat", value).apply()
    }

    fun save(
        context: Context,
        host: String,
        port: Int,
        upAction: String,
        downAction: String,
        method: String,
        vibrateOnError: Boolean,
        vibrateOnTurn: Boolean
    ) {
        prefs(context).edit()
            .putString("host", host)
            .putInt("port", port)
            .putString("up_action", upAction)
            .putString("down_action", downAction)
            .putString("method", method)
            .putBoolean("vibrate_error", vibrateOnError)
            .putBoolean("vibrate_turn", vibrateOnTurn)
            .apply()
    }
}
