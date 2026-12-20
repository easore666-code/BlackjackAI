package com.example.blackjackai

import android.content.Context

/** Small settings shared by the activity, the capture service and the overlay. */
object Prefs {
    private const val FILE = "blackjack_settings"
    private const val KEY_STAKE_USERNAME = "stake_username"
    const val DEFAULT_STAKE_USERNAME = "easore"

    fun stakeUsername(context: Context): String =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY_STAKE_USERNAME, DEFAULT_STAKE_USERNAME)
            .orEmpty()
            .trim()

    fun setStakeUsername(context: Context, username: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_STAKE_USERNAME, username.trim())
            .apply()
    }
}
