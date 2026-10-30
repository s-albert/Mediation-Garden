package at.koan.meditationhub;

import android.app.*;
import android.Manifest;
import android.content.pm.PackageManager;
import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.hardware.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import java.time.*;
import java.util.*;

/** Owns sessions independently of Activity recreation, navigation, and screen locking. */
public final class MeditationService extends Service implements SensorEventListener {
    public static final String START="start", PAUSE="pause", STOP="stop", BELL="bell";
    public static MeditationService current;
    private static final String CHANNEL="meditation";
    private static final int NOTIFICATION=1;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Integer> bells = new ArrayDeque<>();
    private final List<Profile> profiles = new ArrayList<>();
    private SessionEngine engine;
    private Store store;
    private PowerManager.WakeLock wakeLock;
    private MediaPlayer bellPlayer, background;
    private AudioManager audioManager;
    private AudioFocusRequest focus;
    private SensorManager sensors;
    private long stepStart, checkpointAt, lastShake, lastWakeRenew;
    private boolean closing, playingBell, backgroundReady, hasFocus = true;
    private String error = "";
    private final Runnable pulse = new Runnable() {
        @Override public void run() {
            if(engine == null || closing) return;
            engine.tick();
            if(engine.active()) {
                long now = SystemClock.elapsedRealtime();
                if(engine.state()!=SessionEngine.State.PAUSED && (now-lastWakeRenew>=300000 || !wakeLock.isHeld())) {
                    wakeLock.acquire(600000); lastWakeRenew=now;
                }
                if(now - checkpointAt >= 15000 && engine.elapsed()>0) {
                    store.checkpoint(profile().name,stepStart,engine.elapsed()); checkpointAt=now;
                }
                updateNotification();
                handler.postDelayed(this,500);
            } else finishWhenQuiet();
        }
    };
    @Override public void onCreate() {
        super.onCreate(); current=this; store = new Store(this); store.recover();
        NotificationChannel channel = new NotificationChannel(CHANNEL,"Meditation timer",NotificationManager.IMPORTANCE_LOW);
        channel.setSound(null,null); channel.enableVibration(false);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        audioManager = getSystemService(AudioManager.class);
        sensors = getSystemService(SensorManager.class);
        wakeLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"MeditationHub:session");
        wakeLock.setReferenceCounted(false);
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if(intent == null) { stopSelf(); return START_NOT_STICKY; }
        String action = intent.getAction();
        if(START.equals(action) && engine == null) {
            startForeground(NOTIFICATION,notification());
            try {
                org.json.JSONArray array = new org.json.JSONArray(intent.getStringExtra("profiles"));
                for(int i=0;i<array.length();i++) profiles.add(Profile.from(array.getJSONObject(i)));
                if(profiles.isEmpty()) throw new IllegalArgumentException("No profiles selected");
                List<SessionEngine.Step> steps=new ArrayList<>();
                for(Profile p:profiles) {
                    long duration = p.mode==1 ? 0 : p.minutes*60000L;
                    if(p.mode==2) {
                        ZonedDateTime now=ZonedDateTime.now();
                        ZonedDateTime until=now.withHour(p.untilHour).withMinute(p.untilMinute).withSecond(0).withNano(0);
                        if(!until.isAfter(now.plusSeconds(p.delaySeconds))) until=until.plusDays(1);
                        duration=Duration.between(now,until).toMillis()-p.delaySeconds*1000L;
                    }
                    if(profiles.size()>1 && p.mode!=0) throw new IllegalArgumentException("Sequences require duration profiles");
                    steps.add(new SessionEngine.Step(duration,p.delaySeconds*1000L,p.intervalCount>0?p.intervalMinutes*60000L:0));
                }
                wakeLock.acquire(600000); lastWakeRenew=SystemClock.elapsedRealtime();
                requestFocus();
                Sensor sensor=sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                if(sensor!=null) sensors.registerListener(this,sensor,SensorManager.SENSOR_DELAY_NORMAL);
                engine=new SessionEngine(steps,SystemClock::elapsedRealtime,new SessionEngine.Listener() {
                    public void onStart(int index) {
                        stepStart=System.currentTimeMillis(); checkpointAt=0;
                        Profile p=profiles.get(index); signal(p,p.startSound,p.startCount); startBackground(p);
                    }
                    public void onInterval(int index) {
                        Profile p=profiles.get(index); signal(p,p.intervalSound,p.intervalCount);
                    }
                    public void onEnd(int index,long elapsed,boolean completed) {
                        Profile p=profiles.get(index);
                        store.finishSession(p.name,stepStart,elapsed,completed);
                        signal(p,p.endSound,p.endCount); releaseBackground();
                    }
                });
                engine.start(); handler.post(pulse);
            } catch(Exception e) {
                error="Cannot start: "+e.getMessage();
                android.widget.Toast.makeText(this,error,android.widget.Toast.LENGTH_LONG).show();
                stopSelf();
            }
        } else if(PAUSE.equals(action) && engine!=null && engine.active()) {
            if(engine.state()==SessionEngine.State.PAUSED) {
                requestFocus();
                engine.resume();
                wakeLock.acquire(600000); lastWakeRenew=SystemClock.elapsedRealtime();
                if(background!=null && backgroundReady && hasFocus) background.start();
            } else {
                engine.pause();
                if(wakeLock.isHeld()) wakeLock.release();
                if(background!=null && backgroundReady && background.isPlaying()) background.pause();
            }
            updateNotification();
        } else if(STOP.equals(action)) {
            if(engine!=null) engine.stop();
            finishWhenQuiet();
        } else if(BELL.equals(action) && engine!=null && engine.active()) {
            signal(profile(),intent.getIntExtra("sound",0),1);
        } else if(engine==null) stopSelf();
        return START_NOT_STICKY;
    }
    private void requestFocus() {
        if(focus!=null) audioManager.abandonAudioFocusRequest(focus);
        focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes()).setOnAudioFocusChangeListener(change -> {
                hasFocus=change==AudioManager.AUDIOFOCUS_GAIN;
                if(!hasFocus && engine!=null && engine.active()) {
                    engine.pause();
                    if(wakeLock.isHeld()) wakeLock.release();
                    if(background!=null && backgroundReady && background.isPlaying()) background.pause();
                    bells.clear();
                    if(bellPlayer!=null) { bellPlayer.release(); bellPlayer=null; }
                    playingBell=false;
                    if(closing) stopSelf();
                }
                // Resume is deliberate, so calls or another player's audio cannot restart a session.
            }).build();
        hasFocus=audioManager.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }
    private AudioAttributes attributes() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    }
    public Profile profile() { return profiles.get(engine==null?0:engine.index()); }
    public SessionEngine.State state() { return engine==null?SessionEngine.State.IDLE:engine.state(); }
    public boolean active() { return engine!=null && engine.active(); }
    public long elapsed() { return engine==null?0:engine.elapsed(); }
    public long displayedTime() {
        if(engine==null) return 0;
        if(engine.delayRemaining()>0) return engine.delayRemaining();
        return profile().mode==1?engine.elapsed():engine.remaining();
    }
    public String status() {
        if(!error.isEmpty()) return error;
        if(engine==null) return "Preparing";
        if(closing) return "Finishing";
        if(state()==SessionEngine.State.PAUSED) return "Paused";
        if(engine.delayRemaining()>0) return "Settling in";
        return "Step "+(engine.index()+1)+" of "+profiles.size()+" · "+profile().name;
    }
    private void signal(Profile p,int sound,int count) {
        if(count<=0) return;
        if(p.vibration) {
            Vibrator vibrator=getSystemService(Vibrator.class);
            if(vibrator!=null && vibrator.hasVibrator()) vibrator.vibrate(VibrationEffect.createOneShot(500,VibrationEffect.DEFAULT_AMPLITUDE));
        }
        if(p.sound && hasFocus) {
            // A bounded queue prevents shake gestures from accumulating minutes of sound.
            for(int i=0;i<count && bells.size()<20;i++) bells.add(Math.max(0,Math.min(4,sound)));
            if(!playingBell) playNext();
        }
    }
    private void playNext() {
        if(bellPlayer!=null) { bellPlayer.release(); bellPlayer=null; }
        if(bells.isEmpty()) {
            playingBell=false;
            if(closing) stopSelf();
            return;
        }
        playingBell=true; int sound=bells.removeFirst();
        try {
            bellPlayer=new MediaPlayer(); bellPlayer.setAudioAttributes(attributes());
            try(AssetFileDescriptor asset=getAssets().openFd(Profile.FILES[sound])) {
                bellPlayer.setDataSource(asset.getFileDescriptor(),asset.getStartOffset(),asset.getLength());
            }
            float v=profiles.isEmpty()?0.8f:profile().volume/100f;
            bellPlayer.setVolume(v,v);
            bellPlayer.setOnCompletionListener(player -> handler.postDelayed(this::playNext,500));
            bellPlayer.setOnErrorListener((player,what,extra) -> { handler.post(this::playNext); return true; });
            bellPlayer.prepare(); bellPlayer.start();
        } catch(Exception e) { error="Sound unavailable: "+e.getMessage(); handler.post(this::playNext); }
    }
    private void startBackground(Profile p) {
        releaseBackground();
        if(p.audio.isEmpty() || !hasFocus) return;
        try {
            background=new MediaPlayer(); background.setAudioAttributes(attributes());
            background.setDataSource(this,Uri.parse(p.audio)); background.setLooping(p.loop);
            background.setVolume(p.volume/100f,p.volume/100f);
            background.setOnPreparedListener(player -> {
                backgroundReady=true;
                if(engine!=null && engine.state()==SessionEngine.State.RUNNING && hasFocus) player.start();
            });
            background.setOnErrorListener((player,what,extra) -> {
                error="Background audio unavailable. Select the file again in the profile."; releaseBackground(); return true;
            });
            background.prepareAsync();
        } catch(Exception e) {
            error="Background audio unavailable. Select the file again in the profile.";
            releaseBackground();
        }
    }
    private void releaseBackground() {
        backgroundReady=false;
        if(background!=null) { background.release(); background=null; }
    }
    private void finishWhenQuiet() {
        if(closing) return;
        closing=true; handler.removeCallbacks(pulse); releaseBackground(); store.clearCheckpoint();
        updateNotification();
        if(!playingBell && bells.isEmpty()) stopSelf();
    }
    private void updateNotification() {
        if(Build.VERSION.SDK_INT<33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)
            getSystemService(NotificationManager.class).notify(NOTIFICATION,notification());
    }
    private Notification notification() {
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_meditation)
            .setContentTitle("MeditationHub").setContentText(engine==null?"Starting meditation":status()+" · "+format(displayedTime()))
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_PROGRESS);
        if(!closing) {
            b.addAction(new Notification.Action.Builder(null,state()==SessionEngine.State.PAUSED?"Resume":"Pause",action(PAUSE,1)).build());
            b.addAction(new Notification.Action.Builder(null,"Stop",action(STOP,2)).build());
        }
        return b.build();
    }
    private PendingIntent action(String action,int request) {
        return PendingIntent.getService(this,request,new Intent(this,MeditationService.class).setAction(action),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    }
    public static String format(long millis) {
        long seconds=Math.max(0,millis)/1000;
        return String.format(Locale.getDefault(),"%02d:%02d:%02d",seconds/3600,(seconds/60)%60,seconds%60);
    }
    @Override public void onSensorChanged(SensorEvent event) {
        if(engine==null || state()!=SessionEngine.State.RUNNING || !profile().shake) return;
        double magnitude=Math.sqrt(event.values[0]*event.values[0]+event.values[1]*event.values[1]+event.values[2]*event.values[2]);
        long now=SystemClock.elapsedRealtime();
        if(magnitude>24 && now-lastShake>1500) { lastShake=now; signal(profile(),3,1); }
    }
    @Override public void onAccuracyChanged(Sensor sensor,int accuracy) {}
    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onDestroy() {
        if(engine!=null && engine.active()) engine.stop();
        handler.removeCallbacksAndMessages(null);
        if(bellPlayer!=null) bellPlayer.release();
        releaseBackground();
        if(focus!=null) audioManager.abandonAudioFocusRequest(focus);
        if(sensors!=null) sensors.unregisterListener(this);
        if(wakeLock!=null && wakeLock.isHeld()) wakeLock.release();
        current=null; super.onDestroy();
    }
}
