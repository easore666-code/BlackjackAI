package com.example.blackjackai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** JSON-backed persistence for recorded rounds (SharedPreferences). */
object RoundStore {
    private const val FILE = "blackjack_rounds"
    private const val KEY = "rounds"
    private const val MAX_RECORDS = 500
    private val lock = Any()

    fun load(context: Context): List<RoundRecord> = synchronized(lock) { loadLocked(context) }

    fun append(context: Context, record: RoundRecord): Boolean = synchronized(lock) {
        val list = loadLocked(context)
        if (list.any { it.id == record.id }) {
            false
        } else {
            list.add(record)
            saveLocked(context, list)
            true
        }
    }

    fun settle(context: Context, id: Long, outcome: String): Boolean = synchronized(lock) {
        val list = loadLocked(context)
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) {
            false
        } else {
            list[index] = list[index].copy(outcome = outcome)
            saveLocked(context, list)
            true
        }
    }

    fun find(context: Context, id: Long): RoundRecord? = load(context).firstOrNull { it.id == id }

    fun isPending(context: Context, id: Long): Boolean {
        val record = find(context, id) ?: return false
        return record.outcome == null
    }

    fun clear(context: Context) {
        synchronized(lock) {
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().remove(KEY).apply()
        }
    }

    private fun loadLocked(context: Context): MutableList<RoundRecord> {
        val raw = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return mutableListOf()
        return try {
            val array = JSONArray(raw)
            val list = mutableListOf<RoundRecord>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val outcome = obj.optString("outcome", "").takeIf { it.isNotEmpty() }
                list.add(
                    RoundRecord(
                        id = obj.optLong("id"),
                        time = obj.optLong("time"),
                        cards = obj.optString("cards", ""),
                        total = obj.optInt("total"),
                        dealerUp = obj.optInt("dealer"),
                        advice = obj.optString("advice", ""),
                        outcome = outcome,
                        busted = obj.optBoolean("busted", false)
                    )
                )
            }
            list
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    private fun saveLocked(context: Context, list: List<RoundRecord>) {
        val array = JSONArray()
        for (record in list.takeLast(MAX_RECORDS)) {
            array.put(
                JSONObject().apply {
                    put("id", record.id)
                    put("time", record.time)
                    put("cards", record.cards)
                    put("total", record.total)
                    put("dealer", record.dealerUp)
                    put("advice", record.advice)
                    put("outcome", record.outcome ?: "")
                    put("busted", record.busted)
                }
            )
        }
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, array.toString())
            .apply()
    }
}
