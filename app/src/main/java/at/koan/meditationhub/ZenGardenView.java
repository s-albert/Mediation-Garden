package at.koan.meditationhub;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.view.*;
import org.json.*;
import java.util.*;

/** Touch adaptation of WebMoment ZenGarden's sand, rake, stones and grass. */
public final class ZenGardenView extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArrayList<JSONObject> actions=new ArrayList<>(), undone=new ArrayList<>();
    private final SharedPreferences prefs;
    private JSONObject current;
    private JSONArray points;
    private String tool="Rake";
    private int teeth=9, spacing=5, angle=0;
    private Runnable changed=()->{};
    public ZenGardenView(Context context) {
        super(context); setContentDescription("Zen Garden. Drag to rake, outline a stone, or plant grass.");
        prefs=context.getSharedPreferences("zen_garden",Context.MODE_PRIVATE);
        teeth=prefs.getInt("teeth",9); spacing=prefs.getInt("spacing",5); angle=prefs.getInt("angle",0);
        try {
            JSONArray saved=new JSONArray(prefs.getString("drawing","[]"));
            for(int i=0;i<saved.length();i++) actions.add(saved.getJSONObject(i));
            JSONArray redo=new JSONArray(prefs.getString("undone","[]"));
            for(int i=0;i<redo.length();i++) undone.add(redo.getJSONObject(i));
        } catch(JSONException ignored) { actions.clear(); undone.clear(); }
    }
    public void setOnChanged(Runnable listener) { changed=listener; }
    public boolean canUndo() { return !actions.isEmpty(); }
    public boolean canRedo() { return !undone.isEmpty(); }
    public int getTeeth() { return teeth; }
    public int getSpacing() { return spacing; }
    public int getAngle() { return angle; }
    public void configure(int count,int gap,int degrees) { teeth=count; spacing=gap; angle=degrees; save(); }
    public void setTool(String value) { tool=value; }
    public void undo() { if(canUndo()) { undone.add(actions.remove(actions.size()-1)); save(); } }
    public void redo() { if(canRedo()) { actions.add(undone.remove(undone.size()-1)); save(); } }
    public void clear() { actions.clear(); undone.clear(); current=null; save(); }
    private void save() {
        prefs.edit().putString("drawing",new JSONArray(actions).toString())
            .putString("undone",new JSONArray(undone).toString()).putInt("teeth",teeth)
            .putInt("spacing",spacing).putInt("angle",angle).apply();
        invalidate(); changed.run();
    }
    private Path path(JSONObject action) {
        Path p=new Path(); JSONArray a=action.optJSONArray("points");
        if(a!=null) for(int i=0;i+1<a.length();i+=2) {
            float x=(float)a.optDouble(i), y=(float)a.optDouble(i+1);
            if(i==0) p.moveTo(x,y); else p.lineTo(x,y);
        }
        return p;
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas); canvas.drawColor(0xffd9c9a5);
        canvas.save(); canvas.scale(getWidth()/1000f,getHeight()/1000f);
        // A stable grain pattern avoids flicker while drawing.
        Random grain=new Random(41); paint.setStyle(Paint.Style.FILL); paint.setColor(0x28908364);
        for(int i=0;i<6000;i++) canvas.drawCircle(grain.nextInt(1000),grain.nextInt(1000),.7f,paint);
        ArrayList<JSONObject> visible=new ArrayList<>(actions); if(current!=null) visible.add(current);
        // Stones mask the rake: grooves cannot cross their surface.
        for(JSONObject a:visible) if("Rake".equals(a.optString("tool"))) {
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2); paint.setStrokeCap(Paint.Cap.ROUND);
            Path p=path(a); double rad=Math.toRadians(a.optInt("angle"));
            for(int t=0;t<a.optInt("teeth",9);t++) {
                float offset=(t-(a.optInt("teeth",9)-1)/2f)*a.optInt("spacing",5)*2;
                canvas.save(); canvas.translate((float)Math.cos(rad)*offset,(float)Math.sin(rad)*offset);
                paint.setColor(0xffa39374); canvas.drawPath(p,paint); canvas.translate(2,2);
                paint.setColor(0xffeee0bd); canvas.drawPath(p,paint); canvas.restore();
            }
        }
        for(JSONObject a:visible) if("Stone".equals(a.optString("tool"))) {
            Path p=path(a); p.close(); RectF bounds=new RectF(); p.computeBounds(bounds,true);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(bounds.left,bounds.top,bounds.right+1,bounds.bottom+1,
                0xff989d8d,0xff444c44,Shader.TileMode.CLAMP));
            canvas.drawPath(p,paint); paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3); paint.setColor(0xff555d50); canvas.drawPath(p,paint);
        }
        for(JSONObject a:visible) if("Grass".equals(a.optString("tool"))) {
            JSONArray pts=a.optJSONArray("points"); if(pts==null || pts.length()<4) continue;
            float x=(float)pts.optDouble(0), y=(float)pts.optDouble(1);
            float radius=Math.max(12,(float)Math.hypot(pts.optDouble(pts.length()-2)-x,pts.optDouble(pts.length()-1)-y));
            radius=Math.min(radius,150); Random grass=new Random(pts.toString().hashCode());
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2);
            for(int i=0;i<100;i++) {
                float gx=x+(grass.nextFloat()-.5f)*radius*2, gy=y+(grass.nextFloat()-.5f)*radius;
                paint.setColor(i%2==0?0xff526a3d:0xff819553);
                canvas.drawLine(gx,gy,gx+(grass.nextFloat()-.5f)*20,gy-10-grass.nextFloat()*35,paint);
            }
        }
        canvas.restore();
    }
    private void point(float x,float y) {
        points.put(Math.round(Math.max(0,Math.min(1000,x*1000/Math.max(1,getWidth())))));
        points.put(Math.round(Math.max(0,Math.min(1000,y*1000/Math.max(1,getHeight())))));
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        switch(event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if(getParent()!=null) getParent().requestDisallowInterceptTouchEvent(true);
                points=new JSONArray(); current=new JSONObject();
                try { current.put("tool",tool).put("teeth",teeth).put("spacing",spacing).put("angle",angle).put("points",points); }
                catch(JSONException impossible) { throw new IllegalStateException(impossible); }
                point(event.getX(),event.getY()); break;
            case MotionEvent.ACTION_MOVE:
                if(current!=null) {
                    for(int i=0;i<event.getHistorySize();i++) point(event.getHistoricalX(i),event.getHistoricalY(i));
                    point(event.getX(),event.getY());
                } break;
            case MotionEvent.ACTION_UP:
                if(current!=null) {
                    point(event.getX(),event.getY());
                    if(!"Stone".equals(tool) || points.length()>=6) { actions.add(current); undone.clear(); }
                    current=null; save();
                }
                if(getParent()!=null) getParent().requestDisallowInterceptTouchEvent(false);
                performClick(); break;
            case MotionEvent.ACTION_CANCEL:
                current=null;
                if(getParent()!=null) getParent().requestDisallowInterceptTouchEvent(false);
                break;
            default: return false;
        }
        invalidate(); return true;
    }
    @Override public boolean performClick() { super.performClick(); return true; }
}
