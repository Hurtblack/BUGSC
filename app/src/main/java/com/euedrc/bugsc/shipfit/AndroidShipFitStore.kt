package com.euedrc.bugsc.shipfit

import android.content.Context
import android.content.SharedPreferences

internal class AndroidShipFitStore(private val preferences: SharedPreferences) : ShipFitStore {
    companion object {
        fun open(context: Context) =
            AndroidShipFitStore(context.applicationContext.getSharedPreferences("shipfit_loadouts", Context.MODE_PRIVATE))
    }

    override fun read(ship: String): String? = synchronized(preferences) { preferences.getString(ship, null) }

    override fun conditionalReplace(ship: String, expectedRaw: String?, nextRaw: String?): Boolean = synchronized(preferences) {
        val previous = preferences.getString(ship, null)
        if (previous != expectedRaw) return@synchronized false
        try {
            check(commit(ship, nextRaw)) { "配装写入失败" }
        } catch (error: Exception) {
            // A failed disk commit may already have published nextRaw in the preference memory map.
            try { commit(ship, previous) } catch (_: Exception) { }
            throw error
        }
        true
    }

    private fun commit(ship: String, raw: String?): Boolean {
        val editor = preferences.edit()
        if (raw == null) editor.remove(ship) else editor.putString(ship, raw)
        return editor.commit()
    }
}
