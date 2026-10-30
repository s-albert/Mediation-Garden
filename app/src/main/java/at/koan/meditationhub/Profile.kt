package at.koan.meditationhub;
import org.json.*;
import java.util.UUID;

public final class Profile {
    public static final String[] MODES = {"Duration", "Open end", "Until time"};
    public static final String[] SOUNDS = {"Small singing bowl", "Big singing bowl", "Woodblock", "Mokugyo", "Mokugyo crescendo"};
    public static final String[] FILES = {"BellHigh.wav", "Bell.wav", "Wood.wav", "Mokugyo.wav", "mokugyocres.wav"};
    public String id = UUID.randomUUID().toString(), name = "Meditation", audio = "";
    public int mode = 0, minutes = 30, untilHour = 12, untilMinute = 0, delaySeconds = 0;
    public int intervalMinutes = 5, startSound = 0, endSound = 1, intervalSound = 2;
    public int startCount = 3, endCount = 1, intervalCount = 0, volume = 80;
    public boolean vibration = false, sound = true, loop = false, shake = false;
    public JSONObject json() {
        JSONObject j = new JSONObject();
        try {
            j.put("id",id).put("name",name).put("mode",mode).put("minutes",minutes)
             .put("untilHour",untilHour).put("untilMinute",untilMinute).put("delaySeconds",delaySeconds)
             .put("intervalMinutes",intervalMinutes).put("startSound",startSound).put("endSound",endSound)
             .put("intervalSound",intervalSound).put("startCount",startCount).put("endCount",endCount)
             .put("intervalCount",intervalCount).put("volume",volume).put("vibration",vibration)
             .put("sound",sound).put("loop",loop).put("shake",shake).put("audio",audio);
        } catch (JSONException e) { throw new IllegalStateException(e); }
        return j;
    }
    public static Profile from(JSONObject j) throws JSONException {
        Profile p = new Profile();
        p.id = j.getString("id"); p.name = j.getString("name");
        p.mode = number(j,"mode",0,2,0); p.minutes = number(j,"minutes",1,1440,30);
        p.untilHour = number(j,"untilHour",0,23,12); p.untilMinute = number(j,"untilMinute",0,59,0);
        p.delaySeconds = number(j,"delaySeconds",0,3600,0);
        p.intervalMinutes = number(j,"intervalMinutes",1,1440,5);
        p.startSound = number(j,"startSound",0,4,0); p.endSound = number(j,"endSound",0,4,1);
        p.intervalSound = number(j,"intervalSound",0,4,2);
        p.startCount = number(j,"startCount",0,10,3); p.endCount = number(j,"endCount",0,10,1);
        p.intervalCount = number(j,"intervalCount",0,10,0); p.volume = number(j,"volume",0,100,80);
        p.vibration = j.optBoolean("vibration"); p.sound = j.optBoolean("sound",true);
        p.loop = j.optBoolean("loop"); p.shake = j.optBoolean("shake"); p.audio = j.optString("audio","");
        if (p.name.trim().isEmpty() || p.name.length() > 200 || p.id.isEmpty()) throw new JSONException("Invalid profile name or ID");
        return p;
    }
    private static int number(JSONObject j, String key, int min, int max, int fallback) throws JSONException {
        int n = j.optInt(key,fallback);
        if(n < min || n > max) throw new JSONException("Invalid " + key);
        return n;
    }
    public Profile copy() {
        try { return from(json()); } catch(JSONException e) { throw new IllegalStateException(e); }
    }
    @Override public String toString() { return name; }
}
