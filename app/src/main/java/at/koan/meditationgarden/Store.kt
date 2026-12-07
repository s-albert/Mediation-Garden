package at.koan.meditationgarden

import android.content.Context
import org.json.JSONObject
import org.json.JSONException
import android.content.SharedPreferences
import org.json.JSONArray
import java.lang.IllegalStateException
import java.util.ArrayList
import java.util.Arrays
import java.util.HashSet
import java.util.UUID

class Store(c: Context) {
    private val prefs: SharedPreferences

    init {
        prefs = c.getSharedPreferences("meditationgarden", Context.MODE_PRIVATE)
    }

    private fun array(key: String?): JSONArray {
        try {
            return JSONArray(prefs.getString(key, "[]"))
        } catch (e: JSONException) {
            throw IllegalStateException(
                "Cannot read " + key + ". Export your data before resetting.",
                e
            )
        }
    }

    fun routines(): MutableList<Routine> {
        if (!prefs.contains("profiles")) {
            val p = Routine()
            p.name = "Short meditation"
            val q = Routine()
            q.name = "Free meditation"
            q.mode = 1
            saveRoutines(Arrays.asList<Routine>(p, q))
        }
        val list: MutableList<Routine> = ArrayList<Routine>()
        val a = array("profiles")
        try {
            for (i in 0..<a.length()) list.add(Routine.Companion.from(a.getJSONObject(i)))
        } catch (e: JSONException) {
            throw IllegalStateException(e)
        }
        return list
    }

    fun saveRoutines(list: List<Routine>) {
        val a = JSONArray()
        for (p in list) a.put(p.json())
        save("profiles", a)
    }

    fun sequence(): MutableList<Routine> {
        val list: MutableList<Routine> = ArrayList<Routine>()
        val a = array("sequence")
        try {
            for (i in 0..<a.length()) list.add(Routine.Companion.from(a.getJSONObject(i)))
        } catch (ignored: JSONException) {
        }
        return list
    }

    fun saveSequence(list: List<Routine>) {
        val a = JSONArray()
        for (p in list) a.put(p.json())
        save("sequence", a)
    }

    fun logs(): JSONArray {
        return array("logs")
    }

    fun chants(): JSONArray {
        return array("chants")
    }

    fun saveChants(a: JSONArray) {
        save("chants", a)
    }

    fun saveLogs(a: JSONArray) {
        val list = mutableListOf<JSONObject>()
        for (i in 0 until a.length()) {
            val obj = a.optJSONObject(i)
            if (obj != null) list.add(obj)
        }
        list.sortByDescending { it.optLong("start") }
        val sorted = JSONArray()
        for (obj in list) sorted.put(obj)
        save("logs", sorted)
    }

    private fun save(key: String?, a: JSONArray) {
        check(prefs.edit().putString(key, a.toString()).commit()) { "Could not save data" }
    }

    fun addLog(name: String?, start: Long, duration: Long, completed: Boolean) {
        if (duration < 1000) return
        val a = logs()
        try {
            a.put(
                JSONObject().put("id", UUID.randomUUID().toString()).put("name", name)
                    .put("start", start).put("duration", duration).put("completed", completed)
                    .put("notes", "")
            )
        } catch (e: JSONException) {
            throw IllegalStateException(e)
        }
        saveLogs(a)
    }

    fun finishSession(name: String?, start: Long, duration: Long, completed: Boolean) {
        val a = logs()
        if (duration >= 1000) {
            try {
                a.put(
                    JSONObject().put("id", UUID.randomUUID().toString()).put("name", name)
                        .put("start", start).put("duration", duration).put("completed", completed)
                        .put("notes", "")
                )
            } catch (e: JSONException) {
                throw IllegalStateException(e)
            }
        }
        val list = mutableListOf<JSONObject>()
        for (i in 0 until a.length()) {
            val obj = a.optJSONObject(i)
            if (obj != null) list.add(obj)
        }
        list.sortByDescending { it.optLong("start") }
        val sorted = JSONArray()
        for (obj in list) sorted.put(obj)
        check(
            prefs.edit().putString("logs", sorted.toString()).remove("pendingName")
                .remove("pendingStart")
                .remove("pendingDuration").commit()
        ) { "Could not save session" }
    }

    @Throws(JSONException::class)
    fun backup(): String {
        routines()
        return JSONObject().put("format", "Meditation Garden Android").put("version", 1)
            .put("profiles", array("profiles")).put("logs", logs()).put("chants", chants())
            .toString(2)
    }

    /** Validate the entire archive before one atomic write; merge by stable IDs.  */
    @Throws(JSONException::class)
    fun restore(json: String) {
        val root = JSONObject(json)
        if ("Meditation Garden Android" != root.getString("format") || root.getInt("version") != 1) throw JSONException(
            "Unsupported backup. Select a Meditation Garden Android JSON backup."
        )
        val routines = root.getJSONArray("profiles")
        val logs = root.getJSONArray("logs")
        val chants = root.getJSONArray("chants")
        for (i in 0..<routines.length()) Routine.Companion.from(routines.getJSONObject(i))
        for (i in 0..<logs.length()) {
            val e = logs.getJSONObject(i)
            e.getString("id")
            e.getString("name")
            if (e.getLong("start") <= 0 || e.getLong("duration") <= 0 || e.getLong("duration") > 604800000L) throw JSONException(
                "Invalid log entry"
            )
        }
        for (i in 0..<chants.length()) {
            val c = chants.getJSONObject(i)
            c.getString("id")
            c.getString("name")
            c.getString("text")
        }
        routines() // initialize defaults if needed
        val edit = prefs.edit()
        edit.putString("profiles", merge(array("profiles"), routines).toString())
        edit.putString("logs", merge(logs(), logs).toString())
        edit.putString("chants", merge(chants(), chants).toString())
        check(edit.commit()) { "Could not save restored data" }
    }

    @Throws(JSONException::class)
    private fun merge(old: JSONArray, incoming: JSONArray): JSONArray {
        val ids: MutableSet<String?> = HashSet<String?>()
        val result = JSONArray()
        for (i in 0..<old.length()) {
            val o = old.getJSONObject(i)
            ids.add(o.getString("id"))
            result.put(o)
        }
        for (i in 0..<incoming.length()) {
            val o = incoming.getJSONObject(i)
            if (ids.add(o.getString("id"))) result.put(o)
        }
        return result
    }

    fun checkpoint(name: String?, start: Long, duration: Long) {
        prefs.edit().putString("pendingName", name).putLong("pendingStart", start)
            .putLong("pendingDuration", duration).apply()
    }

    fun imageGenCount(): Int = prefs.getInt("imageGenCount", 0)

    fun incrementImageGenCount(): Int {
        val newCount = prefs.getInt("imageGenCount", 0) + 1
        prefs.edit().putInt("imageGenCount", newCount).apply()
        return newCount
    }

    fun isRatingPrompted(): Boolean = prefs.getBoolean("ratingPrompted", false)

    fun setRatingPrompted(prompted: Boolean) {
        prefs.edit().putBoolean("ratingPrompted", prompted).apply()
    }

    fun shouldPromptRating(): Boolean {
        if (isRatingPrompted()) return false
        val sessionCount = logs().length()
        val imageCount = imageGenCount()
        return sessionCount >= 3 || imageCount >= 2
    }

    fun clearCheckpoint() {
        prefs.edit().remove("pendingName").remove("pendingStart").remove("pendingDuration").apply()
    }

    fun recover() {
        if (prefs.contains("pendingName")) {
            finishSession(
                prefs.getString("pendingName", "Interrupted session"),
                prefs.getLong("pendingStart", 0),
                prefs.getLong("pendingDuration", 0),
                false
            )
        }
    }
}
