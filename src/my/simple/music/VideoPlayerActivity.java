package my.simple.music;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PictureInPictureParams;
import android.content.res.Configuration;
import android.net.Uri;
import android.util.Rational;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * The video screen. The sound and picture come from PlayerService, so the sound goes on when the screen is off.
 * Swipe up and down: left brightness, right volume. Sideways: move. Double tap: 5 seconds. Hold: 2x speed.
 */
public class VideoPlayerActivity extends Activity implements SurfaceHolder.Callback {
    private static final long HIDE_MS = 3500;
    private static final String[] FITS = {"Fit", "Crop to fill", "Stretch"};
    private static final float[] SPEEDS = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f};
    private static final int PICK_SUBTITLE = 8;
    private static final int NONE = 0, BRIGHT = 1, VOLUME = 2, SEEK = 3, HOLD = 4, IGNORE = 5;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private SurfaceView picture;
    private LinearLayout controls, level;
    private TextView name, pos, len, speedText, message, levelText, levelName;
    private ImageView levelIcon;
    private View levelFill, levelTrack;
    private SeekBar seek;
    private ImageButton play, lock, locked, loopButton, headButton, prevButton, nextButton, fitButton, fullButton;
    private boolean placedWide;
    private AudioManager audio;
    private long id = -1;
    private int fit, gesture, startVolume, seekStart, seekTo;
    private float downX, downY, startBright, holdSpeed;
    private long lastTap;
    private int lastSide;
    private boolean isLocked, dragging, turned;
    private String sizeKey = "";
    private boolean stopped, playAfterPick;
    private TextView subtitle;
    private Subtitles subs;
    private long subsFor = -1, pickFor = -1;

    private final Runnable hide = () -> controls.setVisibility(View.GONE);
    private final Runnable hideMessage = () -> { message.setVisibility(View.GONE); level.setVisibility(View.GONE); };
    private final Runnable hideLock = () -> locked.setVisibility(View.GONE);
    private final Runnable singleTap = () -> showControls(controls.getVisibility() != View.VISIBLE);
    private final Runnable hold = () -> {
        PlayerService p = player();
        if (gesture != NONE || p == null || !p.isPlaying()) return;
        gesture = HOLD;
        holdSpeed = p.speed();
        p.setSpeed(2f);
        say("2x speed", false);
    };
    private final Runnable subtitleTick = new Runnable() {
        @Override public void run() {
            showSubtitle();
            handler.postDelayed(this, 100);
        }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            update();
            handler.postDelayed(this, 300);
        }
    };

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private PlayerService player() {
        PlayerService p = PlayerService.running;
        return p != null && p.current() != null && p.current().video ? p : null;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        getWindow().setAttributes(lp);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        audio = getSystemService(AudioManager.class);
        build();
        if (b != null) { id = b.getLong("id", -1); pickFor = b.getLong("pickFor", -1); playAfterPick = b.getBoolean("playAfterPick"); }
        else start(getIntent());
        picture.getHolder().addCallback(this);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        start(i);
    }

    /** Starts the tapped video. From the notification there is no id: the running one is shown. */
    private void start(Intent i) {
        long want = i.getLongExtra("id", -1);
        PlayerService p = player();
        if (want >= 0 && (p == null || p.current().id != want)) PlayerService.playVideo(this, want);
        id = want >= 0 ? want : p != null ? p.current().id : -1;
        if (id < 0) finish();
    }

    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putLong("id", id);
        b.putLong("pickFor", pickFor);
        b.putBoolean("playAfterPick", playAfterPick);
    }

    @Override protected void onStart() {
        super.onStart();
        stopped = false;
        tick.run();
        subtitleTick.run();
        showControls(!isInPictureInPictureMode());
    }

    @Override protected void onStop() {
        super.onStop();
        stopped = true;
        // Without background play the video waits when the screen goes off or another app is opened.
        if (!background() && !isChangingConfigurations() && player() != null) player().leave();
        handler.removeCallbacksAndMessages(null);
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    // ---- pop-up window ----

    private void popUp() {
        PlayerService p = player();
        if (p == null) return;
        int w = Math.max(1, p.videoWidth()), h = Math.max(1, p.videoHeight());
        // Android only takes shapes between 2.39:1 and 1:2.39.
        Rational shape = w > h * 2.35f ? new Rational(235, 100) : h > w * 2.35f ? new Rational(100, 235) : new Rational(w, h);
        boolean open = false;
        try {
            open = enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(shape).build());
        } catch (RuntimeException e) {
            // the phone does not have it, or it is switched off for this app
        }
        if (!open) Toast.makeText(this, "Allow \"Picture-in-picture\" for this app in the phone settings", Toast.LENGTH_LONG).show();
    }

    @Override public void onPictureInPictureModeChanged(boolean small, Configuration c) {
        super.onPictureInPictureModeChanged(small, c);
        if (small) {
            showControls(false);
            hideMessage.run();
            locked.setVisibility(View.GONE);
            isLocked = false;
        } else if (stopped) { // the small window was closed with its X
            if (player() != null) player().leave();
            finish();
        }
        showSubtitle();
    }

    // ---- subtitles ----

    private android.content.SharedPreferences subtitleFiles() { return getSharedPreferences("subtitles", MODE_PRIVATE); }

    private void subtitleMenu() {
        String saved = subtitleFiles().getString("v" + id, null);
        if (saved == null) { pickSubtitle(); return; }
        new AlertDialog.Builder(this).setTitle("Subtitles").setItems(new String[]{"Choose another file", "Turn off"}, (d, i) -> {
            if (i == 0) pickSubtitle();
            else {
                subtitleFiles().edit().remove("v" + id).apply();
                subs = null;
                say("Subtitles off", true);
            }
        }).show();
    }

    private void pickSubtitle() {
        PlayerService p = player();
        playAfterPick = p != null && p.isPlaying();
        if (playAfterPick) p.toggle();
        pickFor = id;
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_SUBTITLE);
        } catch (RuntimeException e) {
            say("No file chooser on this phone", true);
        }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (code != PICK_SUBTITLE) return;
        PlayerService p = player();
        if (playAfterPick && p != null && !p.isPlaying()) p.toggle();
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        try {
            getContentResolver().takePersistableUriPermission(data.getData(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException e) {
            // it can still be read now
        }
        loadSubtitle(pickFor, data.getData(), true);
    }

    private void loadSubtitle(long video, Uri file, boolean chosenNow) {
        subsFor = video;
        subs = null;
        new Thread(() -> {
            Subtitles read = null;
            try (InputStream in = getContentResolver().openInputStream(file)) {
                ByteArrayOutputStream all = new ByteArrayOutputStream();
                byte[] part = new byte[8192];
                for (int n; (n = in.read(part)) > 0 && all.size() < 3_000_000; ) all.write(part, 0, n);
                read = Subtitles.read(all.toByteArray());
            } catch (Exception e) {
                // moved or deleted
            }
            Subtitles done = read;
            runOnUiThread(() -> {
                if (subsFor != video) return;
                if (done == null || done.size() == 0) {
                    if (chosenNow) say("Not a subtitle file (.srt or .vtt)", true);
                    return;
                }
                subs = done;
                if (chosenNow) {
                    subtitleFiles().edit().putString("v" + video, file.toString()).apply();
                    say("Subtitles on", true);
                }
            });
        }).start();
    }

    private void showSubtitle() {
        PlayerService p = player();
        if (p != null && subsFor != p.current().id) {
            String saved = subtitleFiles().getString("v" + p.current().id, null);
            subsFor = p.current().id;
            subs = null;
            if (saved != null) loadSubtitle(subsFor, Uri.parse(saved), false);
        }
        String now = subs == null || p == null ? "" : subs.at(p.position());
        subtitle.setVisibility(now.isEmpty() ? View.GONE : View.VISIBLE);
        if (now.isEmpty()) return;
        boolean small = isInPictureInPictureMode();
        float size = small ? 9 : sideways() ? 20 : 17;
        subtitle.setTextSize(size);
        // above the buttons when they are on the screen
        int under = dp(small ? 4 : controls.getVisibility() == View.VISIBLE ? 130 : 32);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) subtitle.getLayoutParams();
        if (lp.bottomMargin != under) { lp.bottomMargin = under; subtitle.setLayoutParams(lp); }
        if (!now.contentEquals(subtitle.getText())) subtitle.setText(now);
    }

    @Override public void surfaceCreated(SurfaceHolder h) { PlayerService.showOn(h); }
    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int t) { }
    @Override public void surfaceDestroyed(SurfaceHolder h) { PlayerService.showOn(null); }

    /** Back closes the video. The place is kept. */
    @Override public void onBackPressed() {
        if (isLocked) { showLock(); return; }
        if (player() != null) stopService(new Intent(this, PlayerService.class));
        finish();
    }

    // ---- what is shown ----

    private void update() {
        headButton.setColorFilter(background() ? getColor(R.color.accent) : Color.WHITE);
        headButton.setSelected(background());
        PlayerService p = player();
        boolean playing = p != null && p.isPlaying();
        root.setKeepScreenOn(playing);
        play.setImageResource(playing ? R.drawable.p_pause : R.drawable.p_play);
        if (placedWide != sideways() && root.getWidth() > 0) place(sideways());
        play.setContentDescription(playing ? "Pause" : "Play");
        if (p == null) return;
        Song s = p.current();
        id = s.id;
        name.setText(s.title);
        int duration = p.duration(), at = p.position();
        len.setText(Song.time(duration));
        seek.setMax(Math.max(1, duration));
        if (!dragging) { seek.setProgress(at); pos.setText(Song.time(at)); }
        speedText.setText((p.speed() == 1f ? "1" : p.speed() == 2f ? "2" : String.valueOf(p.speed())) + "X");
        loopButton.setColorFilter(p.loop ? getColor(R.color.accent) : Color.WHITE);
        size(p.videoWidth(), p.videoHeight());
    }

    /** Gives the picture the shape of the video, and turns the screen for a new video. */
    private void size(int w, int h) {
        int sw = root.getWidth(), sh = root.getHeight();
        if (w == 0 || h == 0 || sw == 0) return;
        String key = id + " " + w + " " + h + " " + sw + " " + sh + " " + fit;
        if (key.equals(sizeKey)) return;
        boolean newVideo = !sizeKey.startsWith(id + " ");
        sizeKey = key;
        float scale = fit == 1 ? Math.max(sw / (float) w, sh / (float) h) : Math.min(sw / (float) w, sh / (float) h);
        FrameLayout.LayoutParams lp = fit == 2 ? new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER)
                : new FrameLayout.LayoutParams(Math.round(w * scale), Math.round(h * scale), Gravity.CENTER);
        picture.setLayoutParams(lp);
        if (newVideo && !turned) setRequestedOrientation(w > h ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
    }

    private void showControls(boolean show) {
        handler.removeCallbacks(hide);
        controls.setVisibility(show && !isLocked ? View.VISIBLE : View.GONE);
        if (show) handler.postDelayed(hide, HIDE_MS);
    }

    private void keepControls() {
        handler.removeCallbacks(hide);
        handler.postDelayed(hide, HIDE_MS);
    }

    private void showLock() {
        locked.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideLock);
        handler.postDelayed(hideLock, HIDE_MS);
    }

    private void setLocked(boolean on) {
        isLocked = on;
        if (on) { showControls(false); showLock(); }
        else { locked.setVisibility(View.GONE); showControls(true); }
    }

    private void say(String text, boolean briefly) {
        message.setText(text);
        message.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideMessage);
        if (briefly) handler.postDelayed(hideMessage, 900);
    }

    /** The bar is on the other side of the finger, so the hand does not hide it. */
    private void showLevel(String what, int percent, boolean onRight) {
        ((FrameLayout.LayoutParams) level.getLayoutParams()).gravity = Gravity.CENTER_VERTICAL | (onRight ? Gravity.RIGHT : Gravity.LEFT);
        level.setVisibility(View.VISIBLE);
        levelName.setText(what);
        levelText.setText(percent + "%");
        int high = Math.min(dp(170), root.getHeight() / 2);
        levelTrack.getLayoutParams().height = high;
        levelFill.getLayoutParams().height = high * percent / 100;
        levelTrack.requestLayout();
        levelFill.requestLayout(); // without this the number changes but the bar does not
        boolean sound = what.equals("Volume");
        levelIcon.setImageResource(sound ? percent == 0 ? R.drawable.v_vol0 : percent < 50 ? R.drawable.v_vol1 : R.drawable.v_vol2
                : percent < 35 ? R.drawable.v_sun1 : percent < 70 ? R.drawable.v_sun2 : R.drawable.v_sun3);
        handler.removeCallbacks(hideMessage);
    }

    // ---- touch ----

    private float brightness() {
        float b = getWindow().getAttributes().screenBrightness;
        if (b >= 0) return b;
        return Math.min(1f, Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128) / 255f);
    }

    private boolean touch(MotionEvent e) {
        if (isLocked) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP) showLock();
            return true;
        }
        float x = e.getX(), y = e.getY();
        PlayerService p = player();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                // The very edges belong to the phone's own swipes.
                gesture = y < dp(36) || y > root.getHeight() - dp(36) ? IGNORE : NONE;
                handler.postDelayed(hold, 600);
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = x - downX, dy = y - downY;
                if (gesture == NONE && Math.max(Math.abs(dx), Math.abs(dy)) > dp(18)) {
                    handler.removeCallbacks(hold);
                    if (Math.abs(dx) > Math.abs(dy)) {
                        gesture = p == null ? IGNORE : SEEK;
                        seekStart = p == null ? 0 : p.position();
                    } else {
                        gesture = downX < root.getWidth() / 2f ? BRIGHT : VOLUME;
                        startBright = brightness();
                        startVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
                    }
                }
                float part = -dy / (root.getHeight() * 0.6f);
                if (gesture == BRIGHT) {
                    float b = Math.max(0.01f, Math.min(1f, startBright + part));
                    WindowManager.LayoutParams lp = getWindow().getAttributes();
                    lp.screenBrightness = b;
                    getWindow().setAttributes(lp);
                    showLevel("Brightness", Math.round(b * 100), true);
                } else if (gesture == VOLUME) {
                    int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    int v = Math.max(0, Math.min(max, Math.round(startVolume + part * max)));
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
                    showLevel("Volume", Math.round(v * 100f / max), false);
                } else if (gesture == SEEK && p != null) {
                    seekTo = Math.max(0, Math.min(p.duration() - 500, seekStart + Math.round(dx / root.getWidth() * 90000)));
                    int by = seekTo - seekStart;
                    say(Song.time(seekTo) + "\n[" + (by < 0 ? "-" : "+") + Song.time(Math.abs(by)) + "]", false);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(hold);
                boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                if (gesture == HOLD) { if (p != null) p.setSpeed(holdSpeed); hideMessage.run(); }
                else if (gesture == SEEK) { if (up && p != null) p.seek(seekTo); handler.postDelayed(hideMessage, 400); }
                else if (gesture == BRIGHT || gesture == VOLUME) handler.postDelayed(hideMessage, 700);
                else if (gesture == NONE && up) tap(x);
                return true;
        }
        return true;
    }

    private void tap(float x) {
        long now = android.os.SystemClock.uptimeMillis();
        int side = x < root.getWidth() / 3f ? -1 : x > root.getWidth() * 2 / 3f ? 1 : 0;
        if (now - lastTap < 300 && side == lastSide) {
            handler.removeCallbacks(singleTap);
            PlayerService p = player();
            if (side == 0) playOrPause();
            else if (p != null) {
                if (side < 0) p.back(); else p.forward();
                say(side < 0 ? "- 5 sec" : "+ 5 sec", true);
            }
            lastTap = now; // one more tap jumps again
            return;
        }
        lastTap = now;
        lastSide = side;
        handler.postDelayed(singleTap, 300);
    }

    // ---- buttons ----

    private void playOrPause() {
        PlayerService p = player();
        if (p != null) p.toggle();
        else if (PlayerService.videos.isEmpty()) finish();
        else PlayerService.playVideo(this, id);
        update();
    }

    private void chooseSpeed() {
        PlayerService p = player();
        if (p == null) return;
        String[] names = new String[SPEEDS.length];
        int now = 2;
        for (int i = 0; i < SPEEDS.length; i++) {
            names[i] = SPEEDS[i] + "x";
            if (SPEEDS[i] == p.speed()) now = i;
        }
        new AlertDialog.Builder(this).setTitle("Speed").setSingleChoiceItems(names, now, (d, i) -> {
            p.setSpeed(SPEEDS[i]);
            update();
            d.dismiss();
        }).show();
    }

    /** The headphone switch, as in MX Player: the sound goes on when the video is not on the screen. */
    private boolean background() { return getSharedPreferences("videos", MODE_PRIVATE).getBoolean("background", false); }

    private void info() {
        PlayerService p = player();
        if (p == null) return;
        Song s = p.current();
        new AlertDialog.Builder(this).setTitle(s.title).setMessage("Folder: " + s.folder.replace("/storage/emulated/0", "Phone storage")
                + "\nLength: " + Song.time(s.ms) + "\nSize: " + String.format("%.1f MB", s.size / 1e6)
                + "\nPicture: " + p.videoWidth() + " x " + p.videoHeight()).setPositiveButton("OK", null).show();
    }

    private void turn(boolean sideways) {
        turned = true;
        setRequestedOrientation(sideways ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
    }

    private boolean sideways() { return root.getWidth() > root.getHeight(); }

    // ---- building the screen ----

    private void build() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        picture = new SurfaceView(this);
        root.addView(picture, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        View touch = new View(this);
        touch.setContentDescription("Video");
        touch.setOnTouchListener((v, e) -> touch(e));
        root.addView(touch, -1, -1);

        subtitle = text(17);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.getPaint().setFakeBoldText(true);
        subtitle.setShadowLayer(6, 1, 1, Color.BLACK);
        subtitle.setPadding(dp(12), 0, dp(12), 0);
        subtitle.setVisibility(View.GONE);
        root.addView(subtitle, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);

        // Places and sizes are the ones MX Player has on this phone.
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setBackground(shade(true));
        top.setPadding(dp(4), dp(37), dp(4), dp(20));
        LinearLayout head = row();
        head.addView(button(R.drawable.p_back, "Back", v -> onBackPressed()), size48());
        name = text(15);
        name.getPaint().setFakeBoldText(true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(dp(20), 0, dp(8), 0);
        head.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(button(R.drawable.v_more, "Information", v -> info()), size48());
        top.addView(head, new LinearLayout.LayoutParams(-1, dp(48)));
        LinearLayout tools = row();
        speedText = text(16);
        speedText.getPaint().setFakeBoldText(true);
        speedText.setGravity(Gravity.CENTER);
        speedText.setContentDescription("Speed");
        speedText.setOnClickListener(v -> chooseSpeed());
        tools.addView(speedText, tool());
        headButton = button(R.drawable.p_head, "Background play", v -> {
            boolean on = !background();
            getSharedPreferences("videos", MODE_PRIVATE).edit().putBoolean("background", on).apply();
            say(on ? "Background play on" : "Background play off", true);
            update();
        });
        tools.addView(headButton, tool());
        tools.addView(button(R.drawable.p_rotate, "Rotate", v -> turn(!sideways())), tool());
        loopButton = button(R.drawable.p_loop, "Loop", v -> {
            PlayerService p = player();
            if (p == null) return;
            p.loop = !p.loop;
            say(p.loop ? "Loop on" : "Loop off", true);
            update();
        });
        tools.addView(loopButton, tool());
        tools.addView(button(R.drawable.p_sub, "Subtitles", v -> subtitleMenu()), tool());
        tools.addView(button(R.drawable.p_pop, "Pop-up window", v -> popUp()), tool());
        LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-1, dp(48));
        under.topMargin = dp(10);
        top.addView(tools, under);
        controls.addView(top);
        controls.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setBackground(shade(false));
        bottom.setPadding(0, dp(24), 0, dp(14.5f));
        LinearLayout bar = row();
        bar.setPadding(dp(17), 0, dp(17), 0);
        pos = text(13);
        len = text(13);
        len.setGravity(Gravity.RIGHT);
        seek = new SeekBar(this);
        seek.setContentDescription("Time");
        seek.setProgressDrawable(getDrawable(R.drawable.thin_bar));
        seek.setMinimumHeight(dp(36));
        if (android.os.Build.VERSION.SDK_INT >= 29) { seek.setMinHeight(dp(3)); seek.setMaxHeight(dp(3)); }
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(getColor(R.color.accent));
        dot.setSize(dp(15), dp(15));
        seek.setThumb(dot);
        seek.setSplitTrack(false);
        seek.setPadding(dp(8), 0, dp(8), 0);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) { if (user) pos.setText(Song.time(p)); }
            @Override public void onStartTrackingTouch(SeekBar s) { dragging = true; handler.removeCallbacks(hide); }
            @Override public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                if (player() != null) player().seek(s.getProgress());
                keepControls();
            }
        });
        bar.addView(pos, new LinearLayout.LayoutParams(dp(51), -2));
        bar.addView(seek, new LinearLayout.LayoutParams(0, dp(36), 1));
        bar.addView(len, new LinearLayout.LayoutParams(dp(51), -2));
        bottom.addView(bar);
        FrameLayout buttons = new FrameLayout(this);
        lock = button(R.drawable.p_unlock, "Lock", v -> setLocked(true));
        prevButton = button(R.drawable.p_prev, "Previous video", v -> { if (player() != null) player().prev(); });
        play = button(R.drawable.p_pause, "Pause", v -> playOrPause());
        nextButton = button(R.drawable.p_next, "Next video", v -> { if (player() != null) player().next(); });
        fitButton = button(R.drawable.p_fit, "Screen fit", v -> {
            fit = (fit + 1) % FITS.length;
            say(FITS[fit], true);
            update();
        });
        fullButton = button(R.drawable.p_full, "Full screen", v -> {
            boolean on = !(sideways() && fit == 1);
            fit = on ? 1 : 0;
            turn(on);
            update();
        });
        for (View v : new View[]{lock, prevButton, play, nextButton, fitButton, fullButton})
            buttons.addView(v, new FrameLayout.LayoutParams(dp(48), dp(48)));
        bottom.addView(buttons, new LinearLayout.LayoutParams(-1, dp(48)));
        place(false);
        controls.addView(bottom);
        root.addView(controls, -1, -1);

        message = text(26);
        message.setGravity(Gravity.CENTER);
        message.getPaint().setFakeBoldText(true);
        message.setShadowLayer(8, 0, 0, Color.BLACK);
        message.setVisibility(View.GONE);
        root.addView(message, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        level = new LinearLayout(this);
        level.setOrientation(LinearLayout.VERTICAL);
        level.setGravity(Gravity.CENTER_HORIZONTAL);
        level.setPadding(dp(8), dp(10), dp(8), dp(10));
        level.setBackground(box(0xB0000000, 18));
        levelText = text(16);
        levelText.getPaint().setFakeBoldText(true);
        level.addView(levelText);
        FrameLayout track = new FrameLayout(this);
        track.setBackground(box(0x40FFFFFF, 4));
        View fill = new View(this);
        fill.setBackground(box(getColor(R.color.accent), 4));
        track.addView(fill, new FrameLayout.LayoutParams(-1, 0, Gravity.BOTTOM));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(8), dp(170));
        tp.setMargins(0, dp(8), 0, dp(8));
        level.addView(track, tp);
        levelIcon = new ImageView(this);
        level.addView(levelIcon, new LinearLayout.LayoutParams(dp(28), dp(28)));
        levelName = text(11);
        level.addView(levelName);
        levelFill = fill;
        levelTrack = track;
        level.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(84), -2, Gravity.CENTER_VERTICAL);
        lp.setMargins(dp(20), 0, dp(20), 0);
        root.addView(level, lp);

        locked = button(R.drawable.v_lock, "Unlock", v -> setLocked(false));
        locked.setBackground(box(0x99000000, 24));
        locked.setVisibility(View.GONE);
        FrameLayout.LayoutParams kp = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.LEFT);
        kp.setMargins(dp(24), dp(48), 0, 0);
        root.addView(locked, kp);
        setContentView(root);
    }

    /** Puts the middle of a bottom button at this distance from the left, the middle or the right. */
    private void at(View v, int from, float distance) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
        lp.gravity = from;
        if (from == Gravity.CENTER_HORIZONTAL) v.setTranslationX(dp(distance));
        else if (from == Gravity.LEFT) lp.leftMargin = dp(distance - 24);
        else lp.rightMargin = dp(distance - 24);
        v.setLayoutParams(lp);
    }

    private void place(boolean wide) {
        placedWide = wide;
        float step = wide ? 98 : 54.5f;
        at(lock, Gravity.LEFT, wide ? 77 : 27);
        at(prevButton, Gravity.CENTER_HORIZONTAL, -step);
        at(play, Gravity.CENTER_HORIZONTAL, 0);
        at(nextButton, Gravity.CENTER_HORIZONTAL, step);
        at(fitButton, Gravity.RIGHT, wide ? 107 : 91);
        at(fullButton, Gravity.RIGHT, wide ? 52 : 36);
    }

    private LinearLayout.LayoutParams tool() { return new LinearLayout.LayoutParams(dp(61), dp(48)); }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams size48() { return new LinearLayout.LayoutParams(dp(48), dp(48)); }

    private TextView text(float sp) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(Color.WHITE);
        return t;
    }

    private ImageButton button(int icon, String what, View.OnClickListener click) {
        ImageButton b = new ImageButton(this, null, android.R.attr.borderlessButtonStyle);
        b.setImageResource(icon);
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setPadding(0, 0, 0, 0);
        b.setMinimumWidth(0);
        b.setMinimumHeight(0);
        b.setContentDescription(what);
        b.setOnClickListener(v -> { click.onClick(v); if (controls.getVisibility() == View.VISIBLE) keepControls(); });
        return b;
    }

    private GradientDrawable box(int color, int round) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(round));
        return d;
    }

    private GradientDrawable shade(boolean top) {
        return new GradientDrawable(top ? GradientDrawable.Orientation.TOP_BOTTOM : GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xB0000000, 0x00000000});
    }
}
