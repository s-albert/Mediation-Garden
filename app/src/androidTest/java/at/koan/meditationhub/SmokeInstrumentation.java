package at.koan.meditationhub;

import android.app.*;
import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.media.MediaPlayer;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

/** Device checks without a third-party test runner. Run with connectedDebugAndroidTest. */
public final class SmokeInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            Context c=getTargetContext();
            Intent launch=new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            Activity activity=startActivitySync(launch); waitForIdleSync();
            for(String tab:new String[]{"Profiles","Chants","Logbook","Backup","Timer"}) {
                runOnMainSync(()-> {
                    View button=find(activity.getWindow().getDecorView(),tab);
                    require(button!=null,"Missing navigation: "+tab); button.performClick();
                }); waitForIdleSync();
            }
            for(String sound:Profile.FILES) {
                MediaPlayer player=new MediaPlayer();
                try(AssetFileDescriptor asset=c.getAssets().openFd(sound)) {
                    player.setDataSource(asset.getFileDescriptor(),asset.getStartOffset(),asset.getLength());
                    player.prepare(); require(player.getDuration()>0,"Empty audio: "+sound);
                } finally { player.release(); }
            }
            Store store=new Store(c); String before=store.backup(); int count=store.logs().length();
            store.restore(before); require(before.equals(store.backup()),"Restore should be idempotent");
            try { store.restore("{\"format\":\"wrong\"}"); throw new AssertionError("Invalid archive accepted"); }
            catch(JSONException expected) { require(before.equals(store.backup()),"Invalid archive changed data"); }
            Profile p=new Profile(); p.name="Device smoke test"; p.mode=1; p.sound=false; p.startCount=0; p.endCount=0;
            String profiles=new JSONArray().put(p.json()).toString();
            runOnMainSync(()->c.startForegroundService(new Intent(c,MeditationService.class).setAction(MeditationService.START).putExtra("profiles",profiles)));
            SystemClock.sleep(1300);
            runOnMainSync(()-> {
                require(MeditationService.current!=null && MeditationService.current.active(),"Service did not start");
                c.startService(new Intent(c,MeditationService.class).setAction(MeditationService.PAUSE));
            }); waitForIdleSync(); SystemClock.sleep(200);
            long paused=MeditationService.current.elapsed(); SystemClock.sleep(1100);
            require(Math.abs(MeditationService.current.elapsed()-paused)<100,"Paused time was counted");
            runOnMainSync(activity::recreate); waitForIdleSync(); SystemClock.sleep(400);
            require(MeditationService.current!=null && MeditationService.current.active(),"Activity recreation stopped the session");
            runOnMainSync(()->c.startService(new Intent(c,MeditationService.class).setAction(MeditationService.PAUSE)));
            SystemClock.sleep(1200);
            runOnMainSync(()->c.startService(new Intent(c,MeditationService.class).setAction(MeditationService.STOP)));
            waitForIdleSync(); SystemClock.sleep(400);
            require(store.logs().length()==count+1,"Stopped session was not logged exactly once");
            require(MeditationService.current==null,"Service did not release after stopping");
            // Remove the test's own entry without changing the rest of the app's data.
            JSONArray entries=store.logs(), keep=new JSONArray();
            for(int i=0;i<entries.length();i++) if(!"Device smoke test".equals(entries.getJSONObject(i).optString("name"))) keep.put(entries.getJSONObject(i));
            store.saveLogs(keep);
            result.putString("stream","PASS: navigation, five original audio files, atomic backup validation, pause/resume, Activity recreation, single logging, service cleanup\n");
            finish(Activity.RESULT_OK,result);
        } catch(Throwable error) {
            result.putString("stream","FAIL: "+android.util.Log.getStackTraceString(error)); finish(Activity.RESULT_CANCELED,result);
        }
    }
    private static void require(boolean condition,String message) { if(!condition) throw new AssertionError(message); }
    private View find(View view,String text) {
        if(view instanceof Button && ((Button)view).getText().toString().equals(text)) return view;
        if(view instanceof ViewGroup) for(int i=0;i<((ViewGroup)view).getChildCount();i++) {
            View child=find(((ViewGroup)view).getChildAt(i),text); if(child!=null) return child;
        }
        return null;
    }
}
