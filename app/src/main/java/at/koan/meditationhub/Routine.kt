package at.koan.meditationhub

import org.json.JSONObject
import org.json.JSONException
import android.content.SharedPreferences
import org.json.JSONArray
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import java.lang.IllegalStateException
import java.util.UUID

class Routine {
    var id: String = UUID.randomUUID().toString()
    @JvmField
    var name: String = "Meditation"
    var audio: String = ""
    @JvmField
    var mode: Int = 0
    var minutes: Int = 30
    var untilHour: Int = 12
    var untilMinute: Int = 0
    var delaySeconds: Int = 0
    var intervalMinutes: Int = 5
    var startSound: Int = 0
    var endSound: Int = 1
    var intervalSound: Int = 2
    @JvmField
    var startCount: Int = 3
    @JvmField
    var endCount: Int = 1
    var intervalCount: Int = 0
    var volume: Int = 80
    var vibration: Boolean = false
    @JvmField
    var sound: Boolean = true
    var loop: Boolean = false
    var shake: Boolean = false
    fun json(): JSONObject {
        val j = JSONObject()
        try {
            j.put("id", id).put("name", name).put("mode", mode).put("minutes", minutes)
                .put("untilHour", untilHour).put("untilMinute", untilMinute)
                .put("delaySeconds", delaySeconds)
                .put("intervalMinutes", intervalMinutes).put("startSound", startSound)
                .put("endSound", endSound)
                .put("intervalSound", intervalSound).put("startCount", startCount)
                .put("endCount", endCount)
                .put("intervalCount", intervalCount).put("volume", volume)
                .put("vibration", vibration)
                .put("sound", sound).put("loop", loop).put("shake", shake).put("audio", audio)
        } catch (e: JSONException) {
            throw IllegalStateException(e)
        }
        return j
    }

    fun copy(): Routine {
        try {
            return from(json())
        } catch (e: JSONException) {
            throw IllegalStateException(e)
        }
    }

    override fun toString(): String {
        return name
    }

    companion object {
        val MODES: Array<String> = arrayOf("Duration", "Open end", "Until time")
        val SOUNDS: Array<String> = arrayOf(
            "Small singing bowl",
            "Big singing bowl",
            "Woodblock",
            "Mokugyo single-beat",
            "Mokugyo crescendo"
        )
        @JvmField
        val FILES: Array<String> = arrayOf(
            "BellHigh.wav",
            "Bell.wav",
            "Wood.wav",
            "Mokugyo.wav",
            "mokugyocres.wav"
        )

        @Throws(JSONException::class)
        fun from(j: JSONObject): Routine {
            val p = Routine()
            p.id = j.getString("id")
            p.name = j.getString("name")
            p.mode = number(j, "mode", 0, 2, 0)
            p.minutes = number(j, "minutes", 1, 1440, 30)
            p.untilHour = number(j, "untilHour", 0, 23, 12)
            p.untilMinute = number(j, "untilMinute", 0, 59, 0)
            p.delaySeconds = number(j, "delaySeconds", 0, 3600, 0)
            p.intervalMinutes = number(j, "intervalMinutes", 1, 1440, 5)
            p.startSound = number(j, "startSound", 0, 4, 0)
            p.endSound = number(j, "endSound", 0, 4, 1)
            p.intervalSound = number(j, "intervalSound", 0, 4, 2)
            p.startCount = number(j, "startCount", 0, 10, 3)
            p.endCount = number(j, "endCount", 0, 10, 1)
            p.intervalCount = number(j, "intervalCount", 0, 10, 0)
            p.volume = number(j, "volume", 0, 100, 80)
            p.vibration = j.optBoolean("vibration")
            p.sound = j.optBoolean("sound", true)
            p.loop = j.optBoolean("loop")
            p.shake = j.optBoolean("shake")
            p.audio = j.optString("audio", "")
            if (p.name.trim { it <= ' ' }
                    .isEmpty() || p.name.length > 200 || p.id.isEmpty()) throw JSONException("Invalid routine name or ID")
            return p
        }

        @Throws(JSONException::class)
        private fun number(j: JSONObject, key: String?, min: Int, max: Int, fallback: Int): Int {
            val n = j.optInt(key, fallback)
            if (n < min || n > max) throw JSONException("Invalid " + key)
            return n
        }
    }
}
