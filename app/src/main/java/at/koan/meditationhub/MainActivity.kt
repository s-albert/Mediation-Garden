package at.koan.meditationhub;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class MainActivity extends Activity {
    private static final int BG=0xff101b18, CARD=0xff1c2c25, INK=0xffedf2e8, MUTED=0xffafbeb2, ACCENT=0xffb8d4ad;
    private static final int EXPORT=10, IMPORT=11, AUDIO=12, CHANT_IMPORT=13, CHANT_EXPORT=14, NOTIFY=15;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private Store store;
    private LinearLayout root, content;
    private TextView timer, status;
    private Button pause, stop;
    private String page="Timer", exportChant="", pendingStart;
    private Profile editing;
    private MediaPlayer preview;
    private boolean chanting;
    private int chantTempo=60;
    private final Runnable refresh=new Runnable() {
        public void run() {
            if(timer!=null) {
                MeditationService s=MeditationService.current;
                timer.setText(s==null?"00:00:00":MeditationService.format(s.displayedTime()));
                status.setText(s==null?"Ready when you are":s.status());
                pause.setEnabled(s!=null && s.active()); stop.setEnabled(s!=null && s.active());
                pause.setText(s!=null && s.state()==SessionEngine.State.PAUSED?"Resume":"Pause");
            }
            handler.postDelayed(this,400);
        }
    };
    private final Runnable beat=new Runnable() {
        public void run() {
            if(!chanting) return;
            preview(3);
            handler.postDelayed(this,60000/chantTempo);
        }
    };
    @Override public void onCreate(Bundle state) {
        super.onCreate(state); store=new Store(this);
        if(MeditationService.current==null) store.recover();
        if(state!=null) {
            page=state.getString("page","Timer"); exportChant=state.getString("exportChant","");
            pendingStart=state.getString("pendingStart");
            try {
                String editJson=state.getString("editing");
                if(editJson!=null) editing=Profile.from(new JSONObject(editJson));
            } catch(JSONException ignored) { editing=null; }
        }
        show(page);
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out); out.putString("page",page); out.putString("exportChant",exportChant);
        out.putString("pendingStart",pendingStart);
        if(editing!=null) out.putString("editing",editing.json().toString());
    }
    @Override protected void onResume() { super.onResume(); handler.post(refresh); }
    @Override protected void onPause() {
        super.onPause(); handler.removeCallbacks(refresh); chanting=false; handler.removeCallbacks(beat);
        if(preview!=null) { preview.release(); preview=null; }
    }
    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private GradientDrawable panel(int color) {
        GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(18)); return d;
    }
    private TextView text(String value,int size,int color) {
        TextView t=new TextView(this); t.setText(value); t.setTextColor(color); t.setTextSize(size);
        t.setPadding(0,dp(7),0,dp(7)); return t;
    }
    private void title(String value) { TextView t=text(value,27,INK); t.setTypeface(null,Typeface.BOLD); content.addView(t); }
    private void note(String value) { content.addView(text(value,15,MUTED)); }
    private Button button(String value,Runnable action) {
        Button b=new Button(this); b.setText(value); b.setTextColor(INK); b.setAllCaps(false);
        b.setOnClickListener(v->action.run()); b.setMinHeight(dp(48)); return b;
    }
    private void command(String value,Runnable action) { content.addView(button(value,action)); }
    private LinearLayout card() {
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16),dp(10),dp(16),dp(10)); box.setBackground(panel(CARD));
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.setMargins(0,dp(8),0,dp(8)); content.addView(box,params); return box;
    }
    @SuppressWarnings("deprecation")
    private void show(String name) {
        page=name; timer=null; status=null;
        root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(BG);
        if(Build.VERSION.SDK_INT>=30) root.setOnApplyWindowInsetsListener((v,insets)-> {
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom); return insets;
        });
        // API 26-29 use the legacy stable insets; API 30+ uses the edge-to-edge listener above.
        if(Build.VERSION.SDK_INT<30) {
            root.setOnApplyWindowInsetsListener((v,i)-> {
                v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom()); return i;
            });
        }
        TextView brand=text("  MeditationHub",20,ACCENT); brand.setPadding(dp(12),dp(14),dp(12),dp(10)); root.addView(brand);
        HorizontalScrollView navScroll=new HorizontalScrollView(this); navScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout nav=new LinearLayout(this);
        for(String tab:new String[]{"Timer","Profiles","Chants","Logbook","Zen Garden","Backup"}) {
            Button b=button(tab,()->show(tab)); if(tab.equals(name)) b.setTextColor(ACCENT); nav.addView(b);
        }
        navScroll.addView(nav); root.addView(navScroll);
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true);
        content=new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20),dp(10),dp(20),dp(30));
        scroll.addView(content); root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root); root.requestApplyInsets();
        try {
            switch(name) {
                case "Zen Garden": zenGarden(); break;
                case "Profiles": profiles(); break;
                case "Chants": chants(); break;
                case "Logbook": logs(); break;
                case "Backup": backup(); break;
                default: timer();
            }
        } catch(Exception e) { message("Could not open data",e.getMessage()); }
    }
    private void zenGarden() {
        title("Zen Garden");
        note("Drag to rake, outline a stone, or plant grass. Use two fingers to align the rake. Your garden saves automatically.");
        ZenGardenView garden=new ZenGardenView(this);
        Spinner tool=select(content,"Garden tool",new String[]{"Rake","Stone","Grass"},0);
        tool.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent,View view,int position,long id) {
                garden.setTool(new String[]{"Rake","Stone","Grass"}[position]);
            }
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        LinearLayout tools=new LinearLayout(this);
        Button undo=button("Undo",garden::undo), redo=button("Redo",garden::redo);
        tools.addView(undo,new LinearLayout.LayoutParams(0,-2,1));
        tools.addView(redo,new LinearLayout.LayoutParams(0,-2,1));
        tools.addView(button("New",()->new AlertDialog.Builder(this).setTitle("Start a new garden?")
            .setMessage("This clears the sand, stones and grass.").setNegativeButton("Cancel",null)
            .setPositiveButton("Clear",(d,w)->garden.clear()).show()),new LinearLayout.LayoutParams(0,-2,1));
        garden.setOnChanged(()-> { undo.setEnabled(garden.canUndo()); redo.setEnabled(garden.canRedo()); });
        undo.setEnabled(garden.canUndo()); redo.setEnabled(garden.canRedo()); content.addView(tools);
        command("Rake options",()-> {
            LinearLayout b=form();
            EditText teeth=number(b,"Teeth (1–20)",garden.getTeeth());
            EditText spacing=number(b,"Tooth spacing (2–15)",garden.getSpacing());
            EditText angle=number(b,"Rake angle (0–180 degrees)",garden.getAngle());
            AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Rake options").setView(scroll(b))
                .setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();
            dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v-> {
                try {
                    garden.configure(read(teeth,1,20,"Teeth"),read(spacing,2,15,"Spacing"),read(angle,0,180,"Angle"));
                    dialog.dismiss();
                } catch(Exception e) { toast(e.getMessage()); }
            })); dialog.show();
        });
        content.addView(garden,new LinearLayout.LayoutParams(-1,dp(480)));
    }
    private void timer() {
        //title("A little space to be.");
        //note("Choose your practice. Let the bells hold the time.");
        LinearLayout box=card();
        status=text("Ready when you are",16,MUTED); box.addView(status);
        timer=text("00:00:00",46,INK); timer.setTypeface(Typeface.MONOSPACE); timer.setGravity(Gravity.CENTER);
        box.addView(timer);
        LinearLayout controls=new LinearLayout(this);
        pause=button("Pause",()->control(MeditationService.PAUSE));
        stop=button("Stop & save",()->new AlertDialog.Builder(this).setTitle("End this practice?")
            .setMessage("Time already meditated will be saved to your logbook.")
            .setNegativeButton("Continue",null).setPositiveButton("End", (d,w)->control(MeditationService.STOP)).show());
        controls.addView(pause,new LinearLayout.LayoutParams(0,-2,1)); controls.addView(stop,new LinearLayout.LayoutParams(0,-2,1));
        box.addView(controls);
        List<Profile> list=store.profiles();
        if(list.isEmpty()) note("Create your first profile in Profiles.");
        for(Profile p:list) command(p.name+"  ·  "+description(p),()->start(Collections.singletonList(p)));
        command("Build / start a sequence",this::sequence);
        LinearLayout bells=card(); bells.addView(text("Sound instruments",18,INK));
        if(Profile.SOUNDS.length>0) bells.addView(button(Profile.SOUNDS[0],()->triggerSound(0)));
        LinearLayout row=null;
        for(int i=1;i<Profile.SOUNDS.length;i++) {
            if((i-1)%2==0) { row=new LinearLayout(this); bells.addView(row); }
            final int sound=i;
            row.addView(button(Profile.SOUNDS[sound],()->triggerSound(sound)),new LinearLayout.LayoutParams(0,-2,1));
        }
        note("Sessions keep running when the screen locks. Pause or end them from the ongoing notification.");
    }
    private void triggerSound(int sound) {
        MeditationService s=MeditationService.current;
        if(s!=null && s.active()) startService(new Intent(this,MeditationService.class).setAction(MeditationService.BELL).putExtra("sound",sound));
        else preview(sound);
    }
    private String description(Profile p) {
        if(p.mode==1) return "Open end";
        if(p.mode==2) return String.format(Locale.getDefault(),"Until %02d:%02d",p.untilHour,p.untilMinute);
        return p.minutes+" min";
    }
    private void profiles() {
        title("Your practices");
        note("Save a rhythm for each kind of day.");
        command("New profile",()->editProfile(new Profile(),true));
        for(Profile p:store.profiles()) {
            LinearLayout b=card(); b.addView(text(p.name,21,INK)); b.addView(text(description(p)+" · "+p.delaySeconds+" sec preparation",15,MUTED));
            b.addView(button("Start",()->start(Collections.singletonList(p))));
            b.addView(button("Edit",()->editProfile(p.copy(),false)));
            b.addView(button("Delete",()->new AlertDialog.Builder(this).setTitle("Delete "+p.name+"?")
                .setMessage("Recorded meditations will stay in the logbook.").setNegativeButton("Cancel",null)
                .setPositiveButton("Delete",(d,w)-> {
                    List<Profile> all=store.profiles(); all.removeIf(x->x.id.equals(p.id)); store.saveProfiles(all); show("Profiles");
                }).show()));
        }
    }
    private EditText field(LinearLayout box,String label,String value,int input) {
        box.addView(text(label,14,MUTED));
        EditText e=new EditText(this); e.setTextColor(INK); e.setText(value); e.setInputType(input);
        e.setSingleLine(input!= (InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE));
        box.addView(e); return e;
    }
    private EditText number(LinearLayout box,String label,int value) { return field(box,label,String.valueOf(value),InputType.TYPE_CLASS_NUMBER); }
    private CheckBox check(LinearLayout box,String label,boolean value) {
        CheckBox c=new CheckBox(this); c.setText(label); c.setTextColor(INK); c.setChecked(value); box.addView(c); return c;
    }
    private Spinner select(LinearLayout box,String label,String[] values,int selected) {
        box.addView(text(label,14,MUTED)); Spinner s=new Spinner(this);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,values);
        s.setAdapter(adapter); s.setSelection(selected); box.addView(s); return s;
    }
    private LinearLayout form() {
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20),dp(10),dp(20),dp(16)); return box;
    }
    private ScrollView scroll(LinearLayout box) { ScrollView scroll=new ScrollView(this); scroll.addView(box); return scroll; }
    private int read(EditText e,int min,int max,String label) {
        try { int n=Integer.parseInt(e.getText().toString().trim()); if(n>=min && n<=max) return n; } catch(NumberFormatException ignored) {}
        throw new IllegalArgumentException(label+" must be between "+min+" and "+max+".");
    }
    private void editProfile(Profile p,boolean isNew) {
        editing=p; LinearLayout b=form();
        EditText name=field(b,"Profile name",p.name,InputType.TYPE_CLASS_TEXT);
        Spinner mode=select(b,"Meditation mode",Profile.MODES,p.mode);
        EditText minutes=number(b,"Duration in minutes (1–1440)",p.minutes);
        Button until=button(String.format(Locale.getDefault(),"Until %02d:%02d",p.untilHour,p.untilMinute),()->{});
        until.setOnClickListener(v->new TimePickerDialog(this,(view,h,m)-> {
            p.untilHour=h; p.untilMinute=m; until.setText(String.format(Locale.getDefault(),"Until %02d:%02d",h,m));
        },p.untilHour,p.untilMinute,true).show()); b.addView(until);
        EditText delay=number(b,"Preparation in seconds (0–3600)",p.delaySeconds);
        EditText interval=number(b,"Interval in minutes (1–1440)",p.intervalMinutes);
        Spinner startSound=select(b,"Start signal",Profile.SOUNDS,p.startSound);
        EditText startCount=number(b,"Start strikes (0–10)",p.startCount);
        Spinner endSound=select(b,"End signal",Profile.SOUNDS,p.endSound);
        EditText endCount=number(b,"End strikes (0–10)",p.endCount);
        Spinner intervalSound=select(b,"Interval signal",Profile.SOUNDS,p.intervalSound);
        EditText intervalCount=number(b,"Interval strikes (0 disables interval)",p.intervalCount);
        EditText volume=number(b,"Volume percent (0–100)",p.volume);
        CheckBox sound=check(b,"Enable sounds",p.sound), vibration=check(b,"Vibrate on signals",p.vibration);
        CheckBox shake=check(b,"Shake to play mokugyo",p.shake), loop=check(b,"Repeat background audio",p.loop);
        TextView audio=text(p.audio.isEmpty()?"No background audio selected":"Background audio selected",14,MUTED); b.addView(audio);
        Runnable collect=()-> {
            p.name=name.getText().toString().trim();
            if(p.name.isEmpty() || p.name.length()>200) throw new IllegalArgumentException("Enter a name of 1–200 characters.");
            p.mode=mode.getSelectedItemPosition(); p.minutes=read(minutes,1,1440,"Duration");
            p.delaySeconds=read(delay,0,3600,"Preparation"); p.intervalMinutes=read(interval,1,1440,"Interval");
            p.startSound=startSound.getSelectedItemPosition(); p.endSound=endSound.getSelectedItemPosition(); p.intervalSound=intervalSound.getSelectedItemPosition();
            p.startCount=read(startCount,0,10,"Start strikes"); p.endCount=read(endCount,0,10,"End strikes");
            p.intervalCount=read(intervalCount,0,10,"Interval strikes"); p.volume=read(volume,0,100,"Volume");
            p.sound=sound.isChecked(); p.vibration=vibration.isChecked(); p.shake=shake.isChecked(); p.loop=loop.isChecked();
        };
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(isNew?"New profile":"Edit profile").setView(scroll(b))
            .setNegativeButton("Cancel",(d,w)->editing=null).setPositiveButton("Save",null).create();
        b.addView(button("Choose background audio",()-> {
            try { collect.run(); dialog.dismiss(); openDocument(AUDIO,"audio/*"); } catch(Exception e) { toast(e.getMessage()); }
        }));
        b.addView(button("Remove background audio",()-> { p.audio=""; audio.setText("No background audio selected"); }));
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v-> {
            try {
                collect.run(); List<Profile> all=store.profiles(); all.removeIf(x->x.id.equals(p.id)); all.add(p.copy());
                store.saveProfiles(all); editing=null; dialog.dismiss(); show("Profiles");
            } catch(Exception e) { toast(e.getMessage()); }
        })); dialog.show();
    }
    private void sequence() {
        List<Profile> available=new ArrayList<>();
        for(Profile p:store.profiles()) if(p.mode==0) available.add(p);
        if(available.isEmpty()) { message("Create a duration profile","Sequences combine saved duration profiles in the order you choose."); return; }
        LinearLayout b=form(); List<Profile> chosen=new ArrayList<>(store.sequence());
        Spinner picker=new Spinner(this); picker.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,available)); b.addView(picker);
        TextView steps=text("No steps yet",16,INK); b.addView(steps);
        Runnable redraw=()-> {
            StringBuilder t=new StringBuilder(); for(int i=0;i<chosen.size();i++) t.append(i+1).append(". ").append(chosen.get(i).name).append("\n");
            steps.setText(t.length()==0?"No steps yet":t.toString());
        };
        redraw.run();
        b.addView(button("Add step",()-> {
            if(chosen.size()>=20) { toast("A sequence can contain up to 20 steps."); return; }
            chosen.add(available.get(picker.getSelectedItemPosition()).copy());
            store.saveSequence(chosen); redraw.run();
        }));
        b.addView(button("Remove last step",()-> {
            if(!chosen.isEmpty()) { chosen.remove(chosen.size()-1); store.saveSequence(chosen); redraw.run(); }
        }));
        b.addView(button("Clear sequence",()-> {
            if(!chosen.isEmpty()) { chosen.clear(); store.saveSequence(chosen); redraw.run(); }
        }));
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Sequence").setView(scroll(b)).setNegativeButton("Cancel",null).setPositiveButton("Start",null).create();
        d.setOnShowListener(v->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w-> {
            if(chosen.isEmpty()) { toast("Add a step first."); return; }
            store.saveSequence(chosen); start(chosen); d.dismiss();
        })); d.show();
    }
    private void start(List<Profile> profiles) {
        if(MeditationService.current!=null) { toast("End the current session before starting another."); show("Timer"); return; }
        JSONArray a=new JSONArray(); for(Profile p:profiles) a.put(p.json()); pendingStart=a.toString();
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFY);
        else launch();
    }
    private void launch() {
        if(pendingStart==null) return;
        startForegroundService(new Intent(this,MeditationService.class).setAction(MeditationService.START).putExtra("profiles",pendingStart));
        pendingStart=null; show("Timer");
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==NOTIFY) {
            if(results.length==0 || results[0]!=PackageManager.PERMISSION_GRANTED) toast("Notifications are off. Use the app to pause or stop.");
            launch();
        }
    }
    private void control(String action) {
        if(MeditationService.current!=null) startService(new Intent(this,MeditationService.class).setAction(action));
    }
    private void preview(int sound) {
        try {
            if(preview!=null) preview.release();
            preview=new MediaPlayer();
            try(AssetFileDescriptor a=getAssets().openFd(Profile.FILES[sound])) {
                preview.setDataSource(a.getFileDescriptor(),a.getStartOffset(),a.getLength());
            }
            preview.setOnCompletionListener(p->{ p.release(); if(preview==p) preview=null; });
            preview.prepare(); preview.start();
        } catch(Exception e) { toast("Cannot play sound: "+e.getMessage()); }
    }
    private void chants() throws JSONException {
        title("Words for your practice"); note("Keep chants here, or import a UTF-8 text file.");
        command("New chant",()->editChant(null));
        command("Import text file",()->openDocument(CHANT_IMPORT,"text/*"));
        JSONArray all=store.chants();
        for(int i=0;i<all.length();i++) {
            JSONObject chant=all.getJSONObject(i); LinearLayout b=card();
            b.addView(text(chant.getString("name"),21,INK));
            b.addView(button("Read",()->readChant(chant)));
            b.addView(button("Edit",()->editChant(chant)));
            b.addView(button("Export text",()-> {
                exportChant=chant.optString("text"); createDocument(CHANT_EXPORT,"text/plain",safeName(chant.optString("name"))+".txt");
            }));
            b.addView(button("Delete",()->new AlertDialog.Builder(this).setTitle("Delete this chant?").setNegativeButton("Cancel",null)
                .setPositiveButton("Delete",(d,w)-> { remove("chant",chant.optString("id")); show("Chants"); }).show()));
        }
    }
    private void editChant(JSONObject existing) {
        LinearLayout b=form(); EditText name=field(b,"Name",existing==null?"":existing.optString("name"),InputType.TYPE_CLASS_TEXT);
        EditText words=field(b,"Text",existing==null?"":existing.optString("text"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE); words.setMinLines(8); words.setGravity(Gravity.TOP);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Chant").setView(scroll(b)).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();
        d.setOnShowListener(v->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w-> {
            try {
                if(name.getText().toString().trim().isEmpty()) { toast("Enter a chant name."); return; }
                String id=existing==null?UUID.randomUUID().toString():existing.getString("id");
                JSONArray a=without(store.chants(),id);
                a.put(new JSONObject().put("id",id).put("name",name.getText().toString().trim()).put("text",words.getText().toString()));
                store.saveChants(a); d.dismiss(); show("Chants");
            } catch(Exception e) { toast(e.getMessage()); }
        })); d.show();
    }
    private void readChant(JSONObject chant) {
        LinearLayout b=form(); b.addView(text(chant.optString("text"),23,INK));
        EditText tempo=number(b,"Mokugyo beats per minute (10–180)",chantTempo);
        b.addView(button("Single beat",()->preview(3)));
        Button auto=button("Start rhythm",()->{}); b.addView(auto);
        auto.setOnClickListener(v-> {
            if(chanting) { chanting=false; handler.removeCallbacks(beat); auto.setText("Start rhythm"); }
            else try { chantTempo=read(tempo,10,180,"Tempo"); chanting=true; auto.setText("Stop rhythm"); handler.post(beat); }
            catch(Exception e) { toast(e.getMessage()); }
        });
        AlertDialog d=new AlertDialog.Builder(this).setTitle(chant.optString("name")).setView(scroll(b)).setPositiveButton("Close",null).create();
        d.setOnDismissListener(v->{ chanting=false; handler.removeCallbacks(beat); }); d.show();
    }
    private void logs() throws JSONException {
        title("Your practice, remembered");
        JSONArray a=store.logs(); long total=0,today=0,week=0;
        LocalDate date=LocalDate.now(); Set<LocalDate> practiced=new HashSet<>();
        Map<LocalDate,Long> daily=new HashMap<>();
        for(int i=0;i<a.length();i++) {
            JSONObject e=a.getJSONObject(i); long duration=e.getLong("duration"); total+=duration;
            LocalDate day=Instant.ofEpochMilli(e.getLong("start")).atZone(ZoneId.systemDefault()).toLocalDate();
            practiced.add(day); Long prev=daily.get(day); daily.put(day,(prev!=null?prev:0L)+duration);
            if(day.equals(date)) today+=duration;
            if(!day.isBefore(date.minusDays(6)) && !day.isAfter(date)) week+=duration;
        }
        int streak=0; LocalDate cursor=practiced.contains(date)?date:date.minusDays(1);
        while(practiced.contains(cursor)) { streak++; cursor=cursor.minusDays(1); }
        LinearLayout stats=card(); stats.addView(text("Today  "+today/60000+" min     Last 7 days  "+week/60000+" min",17,INK));
        stats.addView(text(a.length()+" sessions · "+total/60000+" total min · "+streak+" day streak",15,MUTED));
        long maximum=60000; for(int i=0;i<7;i++) { Long val=daily.get(date.minusDays(i)); if(val!=null) maximum=Math.max(maximum,val); }
        for(int i=6;i>=0;i--) {
            LocalDate day=date.minusDays(i); Long val=daily.get(day); long amount=val!=null?val:0L;
            LinearLayout row=new LinearLayout(this); TextView label=text(day.getDayOfWeek().toString().substring(0,3),12,MUTED);
            row.addView(label,new LinearLayout.LayoutParams(dp(42),dp(28)));
            LinearLayout track=new LinearLayout(this); View bar=new View(this); bar.setBackground(panel(ACCENT));
            track.addView(bar,new LinearLayout.LayoutParams(0,dp(8),(float)amount/maximum));
            track.addView(new View(this),new LinearLayout.LayoutParams(0,dp(8),1f-(float)amount/maximum));
            row.addView(track,new LinearLayout.LayoutParams(0,dp(28),1)); row.addView(text(amount/60000+" m",12,MUTED)); stats.addView(row);
        }
        command("Add a past meditation",this::manualLog);
        List<JSONObject> entries=new ArrayList<>(); for(int i=0;i<a.length();i++) entries.add(a.getJSONObject(i));
        entries.sort((x,y)->Long.compare(y.optLong("start"),x.optLong("start")));
        if(entries.isEmpty()) note("Your first session will appear here.");
        for(JSONObject e:entries) {
            LinearLayout b=card(); b.addView(text(e.optString("name"),20,INK));
            String when=Instant.ofEpochMilli(e.optLong("start")).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy · HH:mm"));
            b.addView(text(when+"\n"+MeditationService.format(e.optLong("duration"))+" · "+(e.optBoolean("completed")?"Completed":"Ended early / open end"),15,MUTED));
            if(!e.optString("notes").isEmpty()) b.addView(text(e.optString("notes"),16,INK));
            b.addView(button("Notes",()-> {
                LinearLayout form=form(); EditText notes=field(form,"Notes",e.optString("notes"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                new AlertDialog.Builder(this).setTitle("Session notes").setView(scroll(form)).setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)-> {
                    try {
                        JSONArray fresh=store.logs();
                        for(int k=0;k<fresh.length();k++) if(fresh.getJSONObject(k).getString("id").equals(e.getString("id")))
                            fresh.getJSONObject(k).put("notes",notes.getText().toString());
                        store.saveLogs(fresh); show("Logbook");
                    } catch(Exception ex) { toast(ex.getMessage()); }
                }).show();
            }));
            b.addView(button("Delete",()->new AlertDialog.Builder(this).setTitle("Delete this log entry?").setNegativeButton("Cancel",null)
                .setPositiveButton("Delete",(d,w)-> { remove("log",e.optString("id")); show("Logbook"); }).show()));
        }
    }
    private void manualLog() {
        LinearLayout b=form(); EditText name=field(b,"Practice name","Meditation",InputType.TYPE_CLASS_TEXT);
        EditText minutes=number(b,"Minutes (1–1440)",30);
        final LocalDateTime[] date={LocalDateTime.now().withSecond(0).withNano(0)};
        Button pick=button(date[0].toString(),()->{});
        pick.setOnClickListener(v->new DatePickerDialog(this,(dp,y,m,d)-> {
            LocalDate selected=LocalDate.of(y,m+1,d);
            new TimePickerDialog(this,(tp,h,min)-> { date[0]=selected.atTime(h,min); pick.setText(date[0].toString()); },date[0].getHour(),date[0].getMinute(),true).show();
        },date[0].getYear(),date[0].getMonthValue()-1,date[0].getDayOfMonth()).show()); b.addView(pick);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Past meditation").setView(scroll(b)).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();
        dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w-> {
            try {
                long duration=read(minutes,1,1440,"Minutes")*60000L; long start=date[0].atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                if(start>System.currentTimeMillis()) throw new IllegalArgumentException("Choose a date in the past.");
                if(name.getText().toString().trim().isEmpty()) throw new IllegalArgumentException("Enter a practice name.");
                store.addLog(name.getText().toString().trim(),start,duration,true); dialog.dismiss(); show("Logbook");
            } catch(Exception e) { toast(e.getMessage()); }
        })); dialog.show();
    }
    private JSONArray without(JSONArray all,String id) throws JSONException {
        JSONArray result=new JSONArray(); for(int i=0;i<all.length();i++) if(!all.getJSONObject(i).getString("id").equals(id)) result.put(all.getJSONObject(i)); return result;
    }
    private void remove(String kind,String id) {
        try { if(kind.equals("log")) store.saveLogs(without(store.logs(),id)); else store.saveChants(without(store.chants(),id)); }
        catch(Exception e) { toast(e.getMessage()); }
    }
    private void backup() {
        title("Keep your practice close.");
        note("Export profiles, chants, and your logbook as one JSON file. Restore merges new entries by ID and keeps existing entries.");
        command("Export backup",()->createDocument(EXPORT,"application/json","MeditationHub-"+LocalDate.now()+".json"));
        command("Restore backup",()-> {
            MeditationService s=MeditationService.current;
            if(s!=null) { toast("End the session before restoring a backup."); return; }
            openDocument(IMPORT,"*/*");
        });
        note("The system file picker can save to OneDrive, Google Drive, or another installed document provider. Background audio files must be selected again on a new device.");
        command("About this Android port",()->message("MeditationHub",
            "Native Android port of s-albert/MeditationHub. Original bell recordings are reused.\n\nIncludes duration, open end, until-time and profile sequences; preparation and interval signals; background audio; profiles; chants; logbook and statistics.\n\nDirect Microsoft Live/OneDrive login, Windows live tiles, random intervals, and legacy Windows Phone backup import are not included. Android JSON backups and the system file picker are supported.\n\nUntil-time targets are fixed when you start; a time that has already passed is scheduled for tomorrow. Sequences use duration profiles only."));
    }
    private void createDocument(int request,String mime,String name) {
        try { startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mime).addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name),request); }
        catch(ActivityNotFoundException e) { toast("No document provider is available on this device."); }
    }
    private void openDocument(int request,String mime) {
        try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(mime).addCategory(Intent.CATEGORY_OPENABLE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),request); }
        catch(ActivityNotFoundException e) { toast("No document provider is available on this device."); }
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK || data==null || data.getData()==null) {
            if(request==AUDIO && editing!=null) editProfile(editing,!hasProfile(editing.id)); return;
        }
        Uri uri=data.getData();
        try {
            if(request==AUDIO) {
                try { getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                catch(SecurityException e) { toast("This provider cannot keep access to audio. Choose a local file if playback later fails."); }
                if(editing!=null) { editing.audio=uri.toString(); editProfile(editing,!hasProfile(editing.id)); }
            } else if(request==EXPORT || request==CHANT_EXPORT) {
                String value=request==EXPORT?store.backup():exportChant;
                try(OutputStream output=getContentResolver().openOutputStream(uri,"wt")) {
                    if(output==null) throw new IOException("Cannot open destination");
                    output.write(value.getBytes(StandardCharsets.UTF_8));
                }
                toast("Export saved.");
            } else if(request==IMPORT) {
                if(MeditationService.current!=null) throw new IOException("End the session before restoring.");
                store.restore(readText(uri,5*1024*1024)); toast("Backup restored."); show(page);
            } else if(request==CHANT_IMPORT) {
                JSONObject chant=new JSONObject().put("id",UUID.randomUUID().toString()).put("name","Imported chant").put("text",readText(uri,1024*1024));
                editChant(chant);
            }
        } catch(Exception e) { message("Could not complete this action",e.getMessage()); }
    }
    private boolean hasProfile(String id) { for(Profile p:store.profiles()) if(p.id.equals(id)) return true; return false; }
    private String readText(Uri uri,int limit) throws IOException {
        try(InputStream in=getContentResolver().openInputStream(uri); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            if(in==null) throw new IOException("Cannot read file");
            byte[] buffer=new byte[8192]; int n;
            while((n=in.read(buffer))!=-1) { if(out.size()+n>limit) throw new IOException("File is too large"); out.write(buffer,0,n); }
            return out.toString("UTF-8").replaceFirst("^\\uFEFF","");
        }
    }
    private String safeName(String name) { return name.replaceAll("[^a-zA-Z0-9 _-]","_"); }
    private void message(String title,String detail) { new AlertDialog.Builder(this).setTitle(title).setMessage(detail).setPositiveButton("OK",null).show(); }
    private void toast(String value) { Toast.makeText(this,Objects.requireNonNullElse(value,"Action failed"),Toast.LENGTH_LONG).show(); }
}
