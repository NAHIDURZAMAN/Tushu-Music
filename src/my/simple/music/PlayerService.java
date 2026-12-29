package my.simple.music;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.view.SurfaceHolder;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Plays the songs. It runs only while music is playing, or for a few minutes after a pause. */
public class PlayerService extends Service {
    static final String PLAY = "play", TOGGLE = "toggle", NEXT = "next", PREV = "prev", BACK = "back", FORWARD = "forward", STOP = "stop";
    private static final int NOTE_ID = 1;
    private static final long STOP_AFTER_PAUSE_MS = 5 * 60 * 1000;
    private static final int MAX_ERRORS = 5;
    private static final int JUMP_MS = 5000;

    /** The running player, or null. Everything runs on the main thread. */
    static PlayerService running;
    static ArrayList<Song> songs = new ArrayList<>();
    /** The videos of the folder being played. */
    static ArrayList<Song> videos = new ArrayList<>();
    /** Where the video picture goes, or null while no video screen is visible. Then only the sound plays. */
    private static SurfaceHolder screen;
    private boolean video;
    private float speed = 1;
    boolean loop;

    static PlayerService songPlayer() {
        return running != null && running.current() != null && !running.current().video ? running : null;
    }

    static void playVideo(Context c, long id) {
        c.startForegroundService(new Intent(c, PlayerService.class).setAction(PLAY).putExtra("id", id).putExtra("video", true));
    }

    static void showOn(SurfaceHolder h) {
        screen = h;
        if (running == null) return;
        running.attach();
        running.publish(); // starts or stops the timer that closes a paused player
    }

    static SharedPreferences places(Context c) { return c.getSharedPreferences("places", MODE_PRIVATE); }

    private void attach() {
        boolean show = video && screen != null && screen.getSurface().isValid();
        try {
            mp.setSurface(show ? screen.getSurface() : null);
            if (show && prepared && !wantPlay) mp.seekTo(mp.getCurrentPosition(), MediaPlayer.SEEK_CLOSEST); // draws the picture
        } catch (IllegalStateException e) { /* between two videos */ }
    }

    int videoWidth() { return prepared && video ? mp.getVideoWidth() : 0; }
    int videoHeight() { return prepared && video ? mp.getVideoHeight() : 0; }
    int duration() { return prepared ? mp.getDuration() : current() == null ? 0 : current().ms; }
    float speed() { return speed; }

    void setSpeed(float s) {
        speed = s;
        applySpeed();
        publish();
    }

    /** Only while playing: setting a speed on a paused player would start it. */
    private void applySpeed() {
        if (!prepared || !wantPlay) return;
        try {
            mp.setPlaybackParams(mp.getPlaybackParams().setSpeed(video ? speed : 1));
        } catch (Exception e) { /* this file cannot change speed */ }
    }

    /** Remembers where this song or video was. */
    private void keepPlace() {
        Song s = current();
        if (s == null || !prepared) return;
        int p = mp.getCurrentPosition();
        if (!s.video) prefs.edit().putInt("pos", p).apply();
        else if (p > 3000 && p < s.ms - 5000) places(this).edit().putInt("v" + s.id, p).apply();
        else places(this).edit().remove("v" + s.id).apply();
    }
    static Runnable onChange;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable stopLater = this::stopSelf;
    private final Runnable skipBad = this::next;
    private final Runnable showAgain = () -> { describe(1); foreground(); };
    private final PlayOrder order = new PlayOrder();
    private int errors;
    private int startAt;
    private boolean prepared, wantPlay, resumeOnFocus, haveFocus;
    private MediaPlayer mp;
    private MediaSession session;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private PowerManager.WakeLock gapLock;
    private SharedPreferences prefs;
    private final ExecutorService pictures = Executors.newSingleThreadExecutor();
    private Bitmap cover;
    /** The song on the notification. It changes only when the picture is ready, see loadCover. */
    private Song shown;
    private volatile long coverFor = -1;

    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { pause(false); }
    };

    /** What happens when a song ends. The numbers are saved, so do not change them. */
    static final int REPEAT_ALL = 0, REPEAT_ONE = 1, RANDOM = 2, ONCE = 3;

    static int mode(SharedPreferences p) {
        // Versions before 2.0 saved two switches instead of one mode.
        int old = p.getBoolean("repeat1", false) ? REPEAT_ONE : p.getBoolean("shuffle", false) ? RANDOM : REPEAT_ALL;
        return p.getInt("mode", old);
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("player", MODE_PRIVATE); }

    static void play(Context c, long id) { play(c, id, 0); }

    static void play(Context c, long id, int from) {
        c.startForegroundService(new Intent(c, PlayerService.class).setAction(PLAY).putExtra("id", id).putExtra("from", from));
    }

    /** Plays the song that was heard before the song id. */
    static void playBefore(Context c, long id) {
        c.startForegroundService(new Intent(c, PlayerService.class).setAction(PLAY).putExtra("id", id).putExtra("before", true));
    }

    @Override public void onCreate() {
        running = this;
        prefs = prefs(this);
        audio = getSystemService(AudioManager.class);
        AudioAttributes attrs = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(this::onFocus, handler).build();
        gapLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SimpleMusic:gap");
        gapLock.setReferenceCounted(false);

        mp = new MediaPlayer();
        mp.setAudioAttributes(attrs);
        mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
        mp.setOnPreparedListener(p -> {
            prepared = true;
            errors = 0;
            if (startAt > 0) p.seekTo(startAt, MediaPlayer.SEEK_CLOSEST);
            if (wantPlay) { p.start(); applySpeed(); }
            gapLock.release();
            publish();
        });
        mp.setOnCompletionListener(p -> { if (prepared) songEnded(); });
        mp.setOnErrorListener((p, what, extra) -> { failed(); return true; });

        session = new MediaSession(this, "SimpleMusic");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resume(); }
            @Override public void onPause() { pause(false); }
            @Override public void onStop() { stopSelf(); }
            @Override public void onSkipToNext() { next(); }
            @Override public void onSkipToPrevious() { prev(); }
            @Override public void onSeekTo(long p) { seek((int) p); }
        }, handler);
        session.setActive(true);

        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("playing", "Now playing", NotificationManager.IMPORTANCE_LOW));
        registerReceiver(unplugged, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        String a = i == null ? null : i.getAction();
        if (PLAY.equals(a)) {
            keepPlace();
            video = i.getBooleanExtra("video", false);
            playId(i.getLongExtra("id", -1), i.getIntExtra("from", 0), i.getBooleanExtra("before", false));
        }
        else if (current() == null || STOP.equals(a)) stopSelf();
        else if (TOGGLE.equals(a)) toggle();
        else if (NEXT.equals(a)) next();
        else if (PREV.equals(a)) prev();
        else if (BACK.equals(a)) back();
        else if (FORWARD.equals(a)) forward();
        return START_NOT_STICKY;
    }

    // ---- what the screen and the notification call ----

    Song current() { return order.current(); }
    boolean isPlaying() { return wantPlay; }
    int position() { return prepared ? mp.getCurrentPosition() : 0; }

    void toggle() { if (wantPlay) pause(false); else resume(); }

    void leave() { pause(false); }

    void next() {
        if (current() == null) return;
        keepPlace();
        order.next();
        load(0);
    }

    /** Random play goes straight to the song heard before. In list order it first goes to the start of this song. */
    void prev() {
        boolean restart = !video && mode(prefs) != RANDOM && position() > 4000;
        keepPlace();
        if (!restart && order.previous()) load(0); else seek(0);
    }

    void back() { if (prepared) seek(Math.max(0, position() - JUMP_MS)); }

    /** Near the end it stops just before it, so the song ends in the normal way. */
    void forward() {
        if (prepared) seek(Math.max(position(), Math.min(position() + JUMP_MS, current().ms - 500)));
    }

    void seek(int ms) {
        if (!prepared) return;
        mp.seekTo(ms, MediaPlayer.SEEK_CLOSEST);
        if (!video) prefs.edit().putInt("pos", ms).apply();
        publish();
    }

    /** Rebuilds the play order and keeps the current song. */
    void orderChanged() {
        Song now = current();
        for (Song s : songs) if (now != null && s.id == now.id) { order(s.id); return; }
    }

    // ---- playing ----

    private void playId(long id, int from, boolean before) {
        order(id);
        if (before) order.previous();
        errors = 0;
        // Android needs a notification after startForegroundService, even if there is nothing to play.
        foreground();
        if (current() != null) { load(from); return; }
        stopForeground(true);
        stopSelf();
    }

    private void order(long id) {
        order.start(video ? videos : songs, id, !video && mode(prefs) == RANDOM, prefs.getString("heard", ""));
    }

    private void songEnded() {
        int mode = !video ? mode(prefs) : loop ? REPEAT_ONE : order.last() ? ONCE : REPEAT_ALL;
        if (video) places(this).edit().remove("v" + current().id).apply();
        if (mode == REPEAT_ONE) {
            mp.seekTo(0);
            mp.start();
            applySpeed();
            publish();
        } else if (mode == ONCE) {
            wantPlay = false;
            mp.seekTo(0);
            if (!video) prefs.edit().putInt("pos", 0).apply();
            publish();
        } else {
            prepared = false; // a finished video must not be remembered as "stopped at the end"
            next();
        }
    }

    private void load(int from) {
        startAt = from;
        handler.removeCallbacks(skipBad);
        prepared = false;
        resumeOnFocus = false;
        wantPlay = takeFocus();
        gapLock.acquire(10_000);
        Song s = current();
        if (s.video) startAt = places(this).getInt("v" + s.id, 0);
        else prefs.edit().putLong("last", s.id).putInt("pos", from).putString("heard", order.heard()).apply();
        loadCover(s);
        publish();
        try {
            mp.reset();
            attach();
            mp.setDataSource(this, s.uri());
            mp.prepareAsync();
        } catch (Exception e) {
            failed();
        }
    }

    /** A song that cannot be played is skipped. After a few in a row the player stops, so it never loops. */
    private void failed() {
        prepared = false;
        if (++errors >= Math.min(MAX_ERRORS, order.size())) {
            Toast.makeText(this, "Cannot play these songs", Toast.LENGTH_LONG).show();
            stopSelf();
        } else {
            handler.postDelayed(skipBad, 300);
        }
    }

    private void resume() {
        if (current() == null || wantPlay || !takeFocus()) return;
        wantPlay = true;
        resumeOnFocus = false;
        if (prepared) { mp.start(); applySpeed(); }
        publish();
    }

    private void pause(boolean forShortTime) {
        if (!wantPlay) { if (!forShortTime) resumeOnFocus = false; return; }
        wantPlay = false;
        resumeOnFocus = forShortTime;
        if (prepared) {
            mp.pause();
            keepPlace(); // to go on from here later
        }
        publish();
    }

    private boolean takeFocus() {
        if (!haveFocus) haveFocus = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        return haveFocus;
    }

    private void onFocus(int change) {
        if (change == AudioManager.AUDIOFOCUS_GAIN) {
            haveFocus = true;
            if (resumeOnFocus) resume();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS) {
            haveFocus = false;
            pause(false);
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            pause(true); // a phone call, for example: the song goes on after it
        }
    }

    // ---- notification and lock screen ----

    /**
     * Reads the picture in the background, then shows the new name and picture together.
     * The media card of MIUI 13 loads a picture only when the song length changes. So the old picture must not be
     * sent with a new song, and one more update with a length of 1 ms more makes sure that the right one is loaded.
     */
    private void loadCover(Song s) {
        if (coverFor == s.id) return; // it is shown or loading already
        coverFor = s.id;
        if (shown != null && shown.id == s.id) return;
        if (cover == null) cover = Covers.draw(this, s.id);
        pictures.execute(() -> {
            if (coverFor != s.id) return; // skipped already
            Bitmap b = Covers.load(this, s);
            handler.post(() -> {
                if (running != this || coverFor != s.id) return;
                shown = s;
                cover = b;
                describe(0);
                foreground();
                handler.removeCallbacks(showAgain);
                handler.postDelayed(showAgain, 800);
            });
        });
    }

    private void describe(int extraMs) {
        session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, shown.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, shown.artist)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, shown.ms + extraMs).build());
    }

    /** It stays in the foreground during a pause too: Android closes a background player after one minute. */
    private void foreground() {
        try {
            startForeground(NOTE_ID, notification());
        } catch (IllegalStateException e) { // Android 12+ can refuse this while the app is in the background
            getSystemService(NotificationManager.class).notify(NOTE_ID, notification());
        }
    }

    private void publish() {
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                        | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_STOP)
                .setState(wantPlay ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, position(), wantPlay ? (video ? speed : 1f) : 0f)
                .build());
        handler.removeCallbacks(stopLater);
        Song s = current();
        if (s != null && shown != null && shown.id == s.id) foreground(); // if not, loadCover does it soon
        if (!wantPlay && !resumeOnFocus && !(video && screen != null)) handler.postDelayed(stopLater, STOP_AFTER_PAUSE_MS);
        if (onChange != null) onChange.run();
    }

    private PendingIntent action(String a) {
        return PendingIntent.getService(this, a.hashCode(), new Intent(this, PlayerService.class).setAction(a),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification.Action button(int icon, String name, String a) {
        return new Notification.Action.Builder(Icon.createWithResource(this, icon), name, action(a)).build();
    }

    private Notification notification() {
        Song s = shown;
        return new Notification.Builder(this, "playing")
                .setSmallIcon(R.drawable.ic_note)
                .setLargeIcon(cover)
                .setColor(getColor(R.color.accent))
                .setContentTitle(s == null ? "Tushu Music" : s.title)
                .setContentText(s == null ? "" : s.artist)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, video ? VideoPlayerActivity.class : MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        PendingIntent.FLAG_IMMUTABLE))
                .setDeleteIntent(action(STOP))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setShowWhen(false)
                .addAction(button(R.drawable.note_back5, "Back 5 seconds", BACK))
                .addAction(button(R.drawable.note_prev, "Previous", PREV))
                .addAction(wantPlay ? button(R.drawable.note_pause, "Pause", TOGGLE) : button(R.drawable.note_play, "Play", TOGGLE))
                .addAction(button(R.drawable.note_next, "Next", NEXT))
                .addAction(button(R.drawable.note_fwd5, "Forward 5 seconds", FORWARD))
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(1, 2, 3))
                .build();
    }

    @Override public void onTaskRemoved(Intent i) { if (!wantPlay) stopSelf(); }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        keepPlace();
        unregisterReceiver(unplugged);
        wantPlay = false;
        prepared = false;
        mp.release();
        audio.abandonAudioFocusRequest(focus);
        session.release();
        if (gapLock.isHeld()) gapLock.release();
        stopForeground(true);
        running = null;
        pictures.shutdownNow();
        if (onChange != null) onChange.run();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
