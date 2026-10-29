package at.koan.meditationhub;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.util.*;

public final class Store {
    private final SharedPreferences prefs;
    public Store(Context c) { prefs = c.getSharedPreferences("meditationhub",Context.MODE_PRIVATE); }
    private JSONArray array(String key) {
        try { return new JSONArray(prefs.getString(key,"[]")); }
        catch(JSONException e) { throw new IllegalStateException("Cannot read " + key + ". Export your data before resetting.",e); }
    }
    public List<Profile> profiles() {
        if (!prefs.contains("profiles")) {
            Profile p = new Profile(); p.name = "30 minute meditation";
            Profile q = new Profile(); q.name = "Open end"; q.mode = 1;
            saveProfiles(Arrays.asList(p,q));
        }
        List<Profile> list = new ArrayList<>();
        JSONArray a = array("profiles");
        try { for(int i=0;i<a.length();i++) list.add(Profile.from(a.getJSONObject(i))); }
        catch(JSONException e) { throw new IllegalStateException(e); }
        return list;
    }
    public void saveProfiles(List<Profile> list) {
        JSONArray a = new JSONArray(); for(Profile p:list) a.put(p.json());
        save("profiles",a);
    }
    public List<Profile> sequence() {
        List<Profile> list = new ArrayList<>();
        JSONArray a = array("sequence");
        try { for(int i=0;i<a.length();i++) list.add(Profile.from(a.getJSONObject(i))); }
        catch(JSONException ignored) {}
        return list;
    }
    public void saveSequence(List<Profile> list) {
        JSONArray a = new JSONArray(); for(Profile p:list) a.put(p.json());
        save("sequence",a);
    }
    public JSONArray logs() { return array("logs"); }
    public JSONArray chants() { return array("chants"); }
    public void saveChants(JSONArray a) { save("chants",a); }
    public void saveLogs(JSONArray a) { save("logs",a); }
    private void save(String key, JSONArray a) {
        if(!prefs.edit().putString(key,a.toString()).commit()) throw new IllegalStateException("Could not save data");
    }
    public void addLog(String name,long start,long duration,boolean completed) {
        if(duration < 1000) return;
        JSONArray a = logs();
        try { a.put(new JSONObject().put("id",UUID.randomUUID().toString()).put("name",name)
            .put("start",start).put("duration",duration).put("completed",completed).put("notes","")); }
        catch(JSONException e) { throw new IllegalStateException(e); }
        saveLogs(a);
    }
    public void finishSession(String name,long start,long duration,boolean completed) {
        JSONArray a=logs();
        if(duration>=1000) {
            try { a.put(new JSONObject().put("id",UUID.randomUUID().toString()).put("name",name)
                .put("start",start).put("duration",duration).put("completed",completed).put("notes","")); }
            catch(JSONException e) { throw new IllegalStateException(e); }
        }
        if(!prefs.edit().putString("logs",a.toString()).remove("pendingName").remove("pendingStart")
            .remove("pendingDuration").commit()) throw new IllegalStateException("Could not save session");
    }
    public String backup() throws JSONException {
        profiles();
        return new JSONObject().put("format","MeditationHub Android").put("version",1)
            .put("profiles",array("profiles")).put("logs",logs()).put("chants",chants()).toString(2);
    }
    /** Validate the entire archive before one atomic write; merge by stable IDs. */
    public void restore(String json) throws JSONException {
        JSONObject root = new JSONObject(json);
        if(!"MeditationHub Android".equals(root.getString("format")) || root.getInt("version")!=1)
            throw new JSONException("Unsupported backup. Select a MeditationHub Android JSON backup.");
        JSONArray profiles = root.getJSONArray("profiles"), logs = root.getJSONArray("logs"), chants = root.getJSONArray("chants");
        for(int i=0;i<profiles.length();i++) Profile.from(profiles.getJSONObject(i));
        for(int i=0;i<logs.length();i++) {
            JSONObject e = logs.getJSONObject(i); e.getString("id"); e.getString("name");
            if(e.getLong("start") <= 0 || e.getLong("duration") <= 0 || e.getLong("duration") > 604800000L)
                throw new JSONException("Invalid log entry");
        }
        for(int i=0;i<chants.length();i++) {
            JSONObject c = chants.getJSONObject(i); c.getString("id"); c.getString("name"); c.getString("text");
        }
        profiles(); // initialize defaults if needed
        SharedPreferences.Editor edit = prefs.edit();
        edit.putString("profiles",merge(array("profiles"),profiles).toString());
        edit.putString("logs",merge(logs(),logs).toString());
        edit.putString("chants",merge(chants(),chants).toString());
        if(!edit.commit()) throw new IllegalStateException("Could not save restored data");
    }
    private JSONArray merge(JSONArray old, JSONArray incoming) throws JSONException {
        Set<String> ids = new HashSet<>(); JSONArray result = new JSONArray();
        for(int i=0;i<old.length();i++) { JSONObject o = old.getJSONObject(i); ids.add(o.getString("id")); result.put(o); }
        for(int i=0;i<incoming.length();i++) {
            JSONObject o = incoming.getJSONObject(i);
            if(ids.add(o.getString("id"))) result.put(o);
        }
        return result;
    }
    public void checkpoint(String name,long start,long duration) {
        prefs.edit().putString("pendingName",name).putLong("pendingStart",start).putLong("pendingDuration",duration).apply();
    }
    public void clearCheckpoint() { prefs.edit().remove("pendingName").remove("pendingStart").remove("pendingDuration").apply(); }
    public void recover() {
        if(prefs.contains("pendingName")) {
            finishSession(prefs.getString("pendingName","Interrupted session"),prefs.getLong("pendingStart",0),prefs.getLong("pendingDuration",0),false);
        }
    }
}
