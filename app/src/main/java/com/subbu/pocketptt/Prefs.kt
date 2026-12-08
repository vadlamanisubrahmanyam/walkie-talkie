package com.subbu.pocketptt

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class SavedChannel(val code: String, val name: String)

/** Small on-device store: who I am and which channels I have joined. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("pocketptt", Context.MODE_PRIVATE)

    val deviceId: String
        get() = sp.getString("deviceId", null) ?: UUID.randomUUID().toString().replace("-", "").take(16).also {
            sp.edit().putString("deviceId", it).apply()
        }

    var userName: String
        get() = sp.getString("userName", "") ?: ""
        set(v) = sp.edit().putString("userName", v.trim()).apply()

    var useInternet: Boolean
        get() = sp.getBoolean("useInternet", true)
        set(v) = sp.edit().putBoolean("useInternet", v).apply()

    var useNearby: Boolean
        get() = sp.getBoolean("useNearby", false)
        set(v) = sp.edit().putBoolean("useNearby", v).apply()

    var tapToTalk: Boolean
        get() = sp.getBoolean("tapToTalk", false)
        set(v) = sp.edit().putBoolean("tapToTalk", v).apply()

    var channels: List<SavedChannel>
        get() {
            val arr = runCatching { JSONArray(sp.getString("channels", "[]")) }.getOrElse { JSONArray() }
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                SavedChannel(o.optString("code"), o.optString("name"))
            }.filter { it.code.length == 6 }
        }
        set(list) {
            val arr = JSONArray()
            list.forEach { arr.put(JSONObject().put("code", it.code).put("name", it.name)) }
            sp.edit().putString("channels", arr.toString()).apply()
        }

    companion object {
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" // no 0/O/1/I confusion

        fun newCode(): String = (1..6).map { ALPHABET.random() }.joinToString("")

        fun normalizeCode(input: String): String =
            input.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.take(6)
    }
}
