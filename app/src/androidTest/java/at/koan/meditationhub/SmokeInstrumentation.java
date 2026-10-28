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
            for(String tab:new String[]{"Profiles","Chants","Zen Garden","Logbook","Backup","Timer"}) {
                runOnMainSync(()-> {
                    View button=find(activity.getWindow().getDecorView(),tab);
                    require(button!=null,"Missing navigation: "+tab); button.performClick();
                }); waitForIdleSync();
            }
            runOnMainSync(()->checkGarden(c));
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
    private void checkGarden(Context c) {
        android.content.SharedPreferences prefs=c.getSharedPreferences("zen_garden",Context.MODE_PRIVATE);
        Map<String,?> before=prefs.getAll();
        try {
            ZenGardenView garden=new ZenGardenView(c); garden.layout(0,0,600,800); garden.clear();
            for(String tool:new String[]{"Rake","Stone","Grass"}) {
                garden.setTool(tool);
                long now=SystemClock.uptimeMillis();
                int[] types={MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP};
                float[] xs={100,200,250,100}, ys={100,100,250,100};
                for(int i=0;i<types.length;i++) {
                    MotionEvent event=MotionEvent.obtain(now,now+i*20,types[i],xs[i],ys[i],0);
                    garden.onTouchEvent(event); event.recycle();
                }
            }
            android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(600,800,android.graphics.Bitmap.Config.ARGB_8888);
            garden.draw(new android.graphics.Canvas(image)); image.recycle();
            require(garden.canUndo(),"Garden gestures were not recorded");
            garden.undo(); require(garden.canRedo(),"Garden undo failed"); garden.redo();
            garden.configure(12,7,90);
            ZenGardenView restored=new ZenGardenView(c);
            require(restored.canUndo() && restored.getTeeth()==12 && restored.getSpacing()==7 && restored.getAngle()==90,
                "Garden did not survive view recreation");
            restored.undo(); restored.undo(); restored.undo();
            require(!restored.canUndo() && restored.canRedo(),"Garden history does not contain three gestures");
            restored.clear(); require(!restored.canUndo() && !restored.canRedo(),"New garden retained history");
            restored.layout(0,0,600,800); restored.setTool("Rake");
            touch(restored,MotionEvent.ACTION_DOWN,new int[]{7},new float[]{100,100});
            touch(restored,MotionEvent.ACTION_POINTER_DOWN | (1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                new int[]{7,12},new float[]{100,100,200,100});
            // Reorder pointer indices: IDs must still identify the drawing finger.
            touch(restored,MotionEvent.ACTION_MOVE,new int[]{12,7},new float[]{210,300,110,100});
            touch(restored,MotionEvent.ACTION_POINTER_UP | (1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                new int[]{12,7},new float[]{210,300,110,100});
            touch(restored,MotionEvent.ACTION_UP,new int[]{12},new float[]{220,310});
            try {
                JSONObject stroke=new JSONArray(prefs.getString("drawing","[]")).getJSONObject(0);
                JSONArray dirs=stroke.getJSONArray("directions");
                require(Math.abs(dirs.getDouble(1))<.001,"Two-finger horizontal alignment failed");
                double diagonal=Math.atan2(200.0/800,100.0/600);
                require(Math.abs(dirs.getDouble(2)-diagonal)<.001,"Rake did not follow fingers in a rectangular view");
                require(Math.abs(dirs.getDouble(1))<.001,"Rotation changed earlier grooves");
                require(stroke.getJSONArray("breaks").getBoolean(4),"Primary finger handoff joined distant positions");
                require(stroke.getJSONArray("points").getInt(4)==183,"Pointer reordering changed the drawing finger");
            } catch(JSONException error) { throw new AssertionError(error); }
            restored.undo(); require(!restored.canUndo() && restored.canRedo(),"Two-finger stroke was not one undo action");
            restored.redo();
        } finally {
            android.content.SharedPreferences.Editor editor=prefs.edit().clear();
            for(Map.Entry<String,?> entry:before.entrySet()) {
                Object value=entry.getValue();
                if(value instanceof String) editor.putString(entry.getKey(),(String)value);
                else if(value instanceof Integer) editor.putInt(entry.getKey(),(Integer)value);
            }
            editor.commit();
        }
    }    private void touch(ZenGardenView garden,int action,int[] ids,float[] xy) {
        MotionEvent.PointerProperties[] properties=new MotionEvent.PointerProperties[ids.length];
        MotionEvent.PointerCoords[] coordinates=new MotionEvent.PointerCoords[ids.length];
        for(int i=0;i<ids.length;i++) {
            properties[i]=new MotionEvent.PointerProperties(); properties[i].id=ids[i];
            properties[i].toolType=MotionEvent.TOOL_TYPE_FINGER;
            coordinates[i]=new MotionEvent.PointerCoords(); coordinates[i].x=xy[i*2]; coordinates[i].y=xy[i*2+1];
            coordinates[i].pressure=1; coordinates[i].size=1;
        }
        long now=SystemClock.uptimeMillis();
        MotionEvent event=MotionEvent.obtain(now,now,action,ids.length,properties,coordinates,0,0,1,1,0,0,
            InputDevice.SOURCE_TOUCHSCREEN,0);
        require(garden.onTouchEvent(event),"Garden rejected touch event"); event.recycle();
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
