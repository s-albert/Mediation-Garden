package at.koan.meditationhub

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
        prefs = c.getSharedPreferences("meditationhub", Context.MODE_PRIVATE)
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

    fun profiles(): MutableList<Profile> {
        if (!prefs.contains("profiles")) {
            val p = Profile()
            p.name = "Short meditation"
            val q = Profile()
            q.name = "Free meditation"
            q.mode = 1
            saveProfiles(Arrays.asList<Profile>(p, q))
        }
        val list: MutableList<Profile> = ArrayList<Profile>()
        val a = array("profiles")
        try {
            for (i in 0..<a.length()) list.add(Profile.Companion.from(a.getJSONObject(i)))
        } catch (e: JSONException) {
            throw IllegalStateException(e)
        }
        return list
    }

    fun saveProfiles(list: List<Profile>) {
        val a = JSONArray()
        for (p in list) a.put(p.json())
        save("profiles", a)
    }

    fun sequence(): MutableList<Profile> {
        val list: MutableList<Profile> = ArrayList<Profile>()
        val a = array("sequence")
        try {
            for (i in 0..<a.length()) list.add(Profile.Companion.from(a.getJSONObject(i)))
        } catch (ignored: JSONException) {
        }
        return list
    }

    fun saveSequence(list: List<Profile>) {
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
        save("logs", a)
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
        check(
            prefs.edit().putString("logs", a.toString()).remove("pendingName")
                .remove("pendingStart")
                .remove("pendingDuration").commit()
        ) { "Could not save session" }
    }

    @Throws(JSONException::class)
    fun backup(): String {
        profiles()
        return JSONObject().put("format", "MeditationHub Android").put("version", 1)
            .put("profiles", array("profiles")).put("logs", logs()).put("chants", chants())
            .toString(2)
    }

    /** Validate the entire archive before one atomic write; merge by stable IDs.  */
    @Throws(JSONException::class)
    fun restore(json: String) {
        val root = JSONObject(json)
        if ("MeditationHub Android" != root.getString("format") || root.getInt("version") != 1) throw JSONException(
            "Unsupported backup. Select a MeditationHub Android JSON backup."
        )
        val profiles = root.getJSONArray("profiles")
        val logs = root.getJSONArray("logs")
        val chants = root.getJSONArray("chants")
        for (i in 0..<profiles.length()) Profile.Companion.from(profiles.getJSONObject(i))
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
        profiles() // initialize defaults if needed
        val edit = prefs.edit()
        edit.putString("profiles", merge(array("profiles"), profiles).toString())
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
