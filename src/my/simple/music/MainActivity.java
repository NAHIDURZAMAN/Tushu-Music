package my.simple.music;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Size;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Random;

/** The song list, and the big player that opens when a song is tapped. */
public class MainActivity extends Activity {
    private static final String READ_SONGS = Build.VERSION.SDK_INT >= 33
            ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayList<Song> shown = new ArrayList<>();
    private final Rows rows = new Rows();
    private SharedPreferences prefs;
    private EditText search;
    private ListView list;
    private TextView empty, now, nowArtist, count, sort, title, artist;
    private ImageView art, miniPic;
    private ImageButton miniPlay;
    private ProgressBar miniBar;
    private View player;
    private Controls big;
    private boolean loaded;
    private long artFor = -1;

    private final Runnable load = this::loadSongs;

    /**
     * Song list: finger right to left opens the videos.
     * Current song: right to left is the next song, left to right the previous one, like the two buttons.
     */
    private final Swipe swipe = new Swipe(this, right -> {
        if (playerOpen()) {
            if (right) prev();
            else next();
            return true;
        }
        if (right) return false;
        openVideos();
        return true;
    });

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        return swipe.take(e, super::dispatchTouchEvent) || super.dispatchTouchEvent(e);
    }

    private void openVideos() {
        startActivity(new Intent(this, VideoActivity.class));
        overridePendingTransition(R.anim.in_right, R.anim.out_left); // from the right
    }

    /** A song was added or deleted while the app is open. */
    private final ContentObserver changes = new ContentObserver(handler) {
        @Override public void onChange(boolean self) {
            handler.removeCallbacks(load);
            handler.postDelayed(load, 800);
        }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            int p = PlayerService.songPlayer() == null ? savedPosition(currentSong()) : PlayerService.songPlayer().position();
            miniBar.setProgress(p);
            big.showPosition(p);
            if (playing()) handler.postDelayed(this, 500);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.main);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        // Draw behind the status bar, so the background fills the whole screen.
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        prefs = PlayerService.prefs(this);
        search = findViewById(R.id.search);
        list = findViewById(R.id.list);
        empty = findViewById(R.id.empty);
        now = findViewById(R.id.now);
        sort = findViewById(R.id.sort);
        player = findViewById(R.id.player);
        title = findViewById(R.id.title);
        artist = findViewById(R.id.artist);
        art = findViewById(R.id.art);
        nowArtist = findViewById(R.id.nowArtist);
        count = findViewById(R.id.count);
        miniPic = findViewById(R.id.miniPic);
        miniPlay = findViewById(R.id.miniPlay);
        miniBar = findViewById(R.id.miniBar);
        big = new Controls(findViewById(R.id.bigControls));

        TextView appName = findViewById(R.id.appName);
        appName.setOnClickListener(v -> Names.askApp(this, appName));
        // The first time: which name does the user want?
        if (!prefs.getBoolean("askedName", false)) {
            prefs.edit().putBoolean("askedName", true).apply();
            Names.askApp(this, appName);
        }
        list.setOnItemLongClickListener((parent, v, i, id) -> {
            Names.askRename(this, shown.get(i), this::loadSongs);
            return true;
        });
        swipe.keep = findViewById(R.id.bigControls).findViewById(R.id.seek);
        list.setAdapter(rows);
        list.setOnItemClickListener((parent, v, i, id) -> {
            Song c = currentSong();
            // Tapping the song that is already playing only opens the player.
            if (!(playing() && c != null && c.id == id)) PlayerService.play(this, id);
            openPlayer(true);
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) { }
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) { }
            @Override public void afterTextChanged(Editable s) { filter(); }
        });
        search.setOnEditorActionListener((v, a, e) -> { hideKeyboard(); return true; });
        findViewById(R.id.tabVideos).setOnClickListener(v -> openVideos());
        findViewById(R.id.random).setOnClickListener(v -> playRandom(true));
        findViewById(R.id.sortButton).setOnClickListener(v -> chooseSort());
        findViewById(R.id.mini).setOnClickListener(v -> openPlayer(true));
        miniPlay.setOnClickListener(v -> playOrPause());
        findViewById(R.id.miniNext).setOnClickListener(v -> next());
        findViewById(R.id.miniPrev).setOnClickListener(v -> prev());
        findViewById(R.id.close).setOnClickListener(v -> openPlayer(false));
        empty.setOnClickListener(v -> {
            if (allowed()) return;
            if (shouldShowRequestPermissionRationale(READ_SONGS)) askPermission();
            else startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        });
        if (b != null) openPlayer(b.getBoolean("player"));
        if (!allowed()) askPermission();
    }

    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putBoolean("player", playerOpen());
    }

    @Override protected void onStart() {
        super.onStart();
        int turn = prefs.getInt("color", 0);
        prefs.edit().putInt("color", (turn + 1) % 1000).apply();
        findViewById(R.id.root).setBackground(new MusicBackground(this, turn));
    }

    @Override protected void onResume() {
        super.onResume();
        PlayerService.onChange = this::refresh;
        getContentResolver().registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, changes);
        ((TextView) findViewById(R.id.appName)).setText(Names.app(this));
        refresh();
        loadSongs();
    }

    @Override protected void onPause() {
        super.onPause();
        PlayerService.onChange = null;
        getContentResolver().unregisterContentObserver(changes);
        handler.removeCallbacks(load);
        handler.removeCallbacks(tick);
    }

    @Override public void onBackPressed() {
        if (playerOpen()) openPlayer(false);
        else if (search.length() > 0) search.setText("");
        else super.onBackPressed();
    }

    // ---- songs ----

    @Override protected void onActivityResult(int code, int result, Intent data) { Names.answered(this, code, result); }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) { loadSongs(); }

    private boolean allowed() { return checkSelfPermission(READ_SONGS) == PackageManager.PERMISSION_GRANTED; }

    private void askPermission() { requestPermissions(new String[]{READ_SONGS}, 1); }

    /** Reads the songs off the main thread, so the app opens at once. */
    private void loadSongs() {
        if (!allowed()) { filter(); return; }
        Context app = getApplicationContext();
        int how = prefs.getInt("sort", 0);
        new Thread(() -> {
            ArrayList<Song> all = Song.loadAll(app);
            Song.sort(all, how);
            handler.post(() -> {
                loaded = true;
                boolean same = sameSongs(all, PlayerService.songs);
                PlayerService.songs = all;
                if (!same && PlayerService.running != null) PlayerService.running.orderChanged();
                filter();
                refresh();
            });
        }).start();
    }

    private static boolean sameSongs(ArrayList<Song> a, ArrayList<Song> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (a.get(i).id != b.get(i).id || !a.get(i).title.equals(b.get(i).title)) return false;
        return true;
    }

    private void filter() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown.clear();
        for (Song s : PlayerService.songs)
            if (q.isEmpty() || (s.title + " " + s.artist).toLowerCase(Locale.ROOT).contains(q)) shown.add(s);
        rows.notifyDataSetChanged();
        count.setText(q.isEmpty() ? PlayerService.songs.size() + " songs" : shown.size() + " found");
        sort.setText(Song.SORTS[prefs.getInt("sort", 0)] + "  \u25BE");
        empty.setText(!allowed() ? "Tap here to allow Tushu Music to read your songs"
                : !loaded ? "" : q.isEmpty() ? "No songs on this phone" : "No song found");
        empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void chooseSort() {
        new AlertDialog.Builder(this).setTitle("Sort songs")
                .setSingleChoiceItems(Song.SORTS, prefs.getInt("sort", 0), (d, how) -> {
                    prefs.edit().putInt("sort", how).apply();
                    ArrayList<Song> all = new ArrayList<>(PlayerService.songs);
                    Song.sort(all, how);
                    PlayerService.songs = all;
                    // With random play on, the order of the list does not matter.
                    if (PlayerService.running != null && !random()) PlayerService.running.orderChanged();
                    filter();
                    list.setSelection(0);
                    d.dismiss();
                }).show();
    }

    // ---- playing ----

    private boolean playing() { return PlayerService.songPlayer() != null && PlayerService.songPlayer().isPlaying(); }

    private Song currentSong() {
        if (PlayerService.songPlayer() != null) return PlayerService.songPlayer().current();
        long last = prefs.getLong("last", -1);
        for (Song s : PlayerService.songs) if (s.id == last) return s;
        return PlayerService.songs.isEmpty() ? null : PlayerService.songs.get(0);
    }

    private void playRandom(boolean show) {
        ArrayList<Song> all = PlayerService.songs;
        if (all.isEmpty()) return;
        prefs.edit().putInt("mode", PlayerService.RANDOM).apply();
        PlayerService.play(this, all.get(new Random().nextInt(all.size())).id);
        if (show) openPlayer(true);
    }

    /** Where the last song was paused, or 0. */
    private int savedPosition(Song s) {
        int p = s != null && s.id == prefs.getLong("last", -1) ? prefs.getInt("pos", 0) : 0;
        return s != null && p < s.ms - 3000 ? p : 0;
    }

    /** Starts the last song, from where it was paused, when the player is not running. */
    private boolean startIfStopped() {
        if (PlayerService.songPlayer() != null) return false;
        Song s = currentSong();
        if (s != null) PlayerService.play(this, s.id, savedPosition(s));
        return true;
    }

    private void playOrPause() { if (!startIfStopped()) PlayerService.running.toggle(); }

    private void next() { step(1); }

    private void back() { if (!startIfStopped()) PlayerService.running.back(); }

    private void forward() { if (!startIfStopped()) PlayerService.running.forward(); }

    private void prev() { step(-1); }

    private void step(int by) {
        PlayerService p = PlayerService.songPlayer();
        if (p != null) { if (by > 0) p.next(); else p.prev(); return; }
        Song c = currentSong();
        if (random() && by < 0 && c != null) { PlayerService.playBefore(this, c.id); return; }
        if (random()) { playRandom(false); return; }
        ArrayList<Song> all = PlayerService.songs;
        for (int i = 0; c != null && i < all.size(); i++)
            if (all.get(i).id == c.id) { PlayerService.play(this, all.get((i + by + all.size()) % all.size()).id); return; }
    }

    private boolean random() { return PlayerService.mode(prefs) == PlayerService.RANDOM; }

    private void setMode(int mode) {
        boolean orderChanges = random() != (mode == PlayerService.RANDOM);
        prefs.edit().putInt("mode", mode).apply();
        if (orderChanges && PlayerService.running != null) PlayerService.running.orderChanged();
        refresh();
    }

    // ---- screen ----

    private boolean playerOpen() { return player.getVisibility() == View.VISIBLE; }

    private void openPlayer(boolean open) {
        hideKeyboard();
        player.setVisibility(open ? View.VISIBLE : View.GONE);
        findViewById(R.id.listScreen).setVisibility(open ? View.INVISIBLE : View.VISIBLE);
        refresh();
    }

    private void refresh() {
        Song s = currentSong();
        now.setText(s == null ? "" : s.title);
        title.setText(s == null ? "" : s.title);
        artist.setText(s == null ? "" : s.artist);
        nowArtist.setText(s == null ? "" : s.artist);
        Thumbs.show(miniPic, s);
        miniPlay.setImageResource(playing() ? R.drawable.ic_pause_m : R.drawable.ic_play_m);
        miniPlay.setContentDescription(playing() ? "Pause" : "Play");
        miniBar.setMax(s == null ? 1 : s.ms);
        big.show(s);
        if (playerOpen() && s != null) showArt(s);
        rows.notifyDataSetChanged();
        handler.removeCallbacks(tick);
        tick.run();
    }

    private void showArt(Song s) {
        if (artFor == s.id) return;
        artFor = s.id;
        noArt();
        if (Build.VERSION.SDK_INT < 29) return;
        new Thread(() -> {
            try {
                Bitmap pic = getContentResolver().loadThumbnail(s.uri(), new Size(800, 800), null);
                handler.post(() -> {
                    if (artFor != s.id) return;
                    art.clearColorFilter();
                    art.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    art.setImageBitmap(rounded(pic));
                });
            } catch (Exception e) {
                // The song has no picture: the note stays.
            }
        }).start();
    }

    private static Bitmap rounded(Bitmap b) {
        Bitmap out = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        float r = b.getWidth() * 0.05f;
        new Canvas(out).drawRoundRect(0, 0, b.getWidth(), b.getHeight(), r, r, p);
        return out;
    }

    private void noArt() {
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        art.setColorFilter(getColor(R.color.accent));
        art.setImageResource(R.drawable.ic_note);
    }

    private void hideKeyboard() {
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(search.getWindowToken(), 0);
        search.clearFocus();
    }

    /** Position bar and buttons. The list and the big player each have one. */
    private final class Controls {
        private final TextView pos, len;
        private final SeekBar seek;
        private final ImageButton play;
        private final TextView[] modes = new TextView[4];
        private boolean dragging;

        Controls(View v) {
            pos = v.findViewById(R.id.pos);
            len = v.findViewById(R.id.len);
            seek = v.findViewById(R.id.seek);
            play = v.findViewById(R.id.play);
            play.setOnClickListener(x -> playOrPause());
            v.findViewById(R.id.next).setOnClickListener(x -> next());
            v.findViewById(R.id.prev).setOnClickListener(x -> prev());
            v.findViewById(R.id.back).setOnClickListener(x -> back());
            v.findViewById(R.id.forward).setOnClickListener(x -> forward());
            int[] ids = {R.id.modeAll, R.id.modeOne, R.id.modeRandom, R.id.modeOnce}; // same order as the modes
            for (int i = 0; i < modes.length; i++) {
                int mode = i;
                modes[i] = v.findViewById(ids[i]);
                modes[i].setOnClickListener(x -> setMode(mode));
            }
            seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean byUser) { if (byUser) pos.setText(Song.time(p)); }
                @Override public void onStartTrackingTouch(SeekBar s) { dragging = true; }
                @Override public void onStopTrackingTouch(SeekBar s) {
                    dragging = false;
                    if (PlayerService.songPlayer() != null) PlayerService.songPlayer().seek(s.getProgress());
                }
            });
        }

        void show(Song s) {
            play.setImageResource(playing() ? R.drawable.ic_pause : R.drawable.ic_play);
            play.setContentDescription(playing() ? "Pause" : "Play");
            for (int i = 0; i < modes.length; i++) {
                boolean on = i == PlayerService.mode(prefs);
                int color = getColor(on ? R.color.accent : R.color.dim);
                modes[i].setTextColor(color);
                modes[i].setCompoundDrawableTintList(ColorStateList.valueOf(color));
                modes[i].setBackgroundResource(on ? R.drawable.round_now : 0);
                modes[i].setSelected(on);
            }
            len.setText(Song.time(s == null ? 0 : s.ms));
            seek.setMax(s == null ? 1 : s.ms);
        }

        void showPosition(int p) {
            if (dragging) return;
            seek.setProgress(p);
            pos.setText(Song.time(p));
        }
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Song getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return shown.get(i).id; }
        @Override public boolean hasStableIds() { return true; }
        @Override public View getView(int i, View v, ViewGroup parent) {
            if (v == null) v = getLayoutInflater().inflate(R.layout.row, parent, false);
            Song s = getItem(i), c = currentSong();
            boolean now = c != null && c.id == s.id;
            TextView t = v.findViewById(R.id.t);
            t.setText(s.title);
            t.setTextColor(getColor(now ? R.color.accent : R.color.text));
            ((TextView) v.findViewById(R.id.s)).setText(s.artist.isEmpty() ? "Unknown artist" : s.artist);
            ((TextView) v.findViewById(R.id.d)).setText(Song.time(s.ms));
            v.findViewById(R.id.eq).setVisibility(now && playing() ? View.VISIBLE : View.GONE);
            v.findViewById(R.id.box).setBackgroundResource(now ? R.drawable.round_now : 0);
            Thumbs.show(v.findViewById(R.id.pic), s);
            return v;
        }
    }
}
