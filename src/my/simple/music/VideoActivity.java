package my.simple.music;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;

/** The videos on the phone: folders, or all of them, as a list or a grid. */
public class VideoActivity extends Activity {
    private static final String READ = Build.VERSION.SDK_INT >= 33
            ? "android.permission.READ_MEDIA_VIDEO" : Manifest.permission.READ_EXTERNAL_STORAGE;
    private static final String[] SORTS = {"Newest", "Oldest", "Name", "Size", "Length"};
    private static final String[] INFO = {"Length", "Size", "Date", "Resume"};

    private static final class Folder {
        final String path, name;
        int count;
        Folder(String path, String name) { this.path = path; this.name = name; }
    }

    private SharedPreferences prefs;
    private ArrayList<Song> all = new ArrayList<>();
    private final ArrayList<Object> items = new ArrayList<>();
    private final ArrayList<Song> shownVideos = new ArrayList<>();
    private final Rows rows = new Rows();
    private String folder, folderName;
    private boolean loaded;
    private GridView grid;
    private TextView title, count, empty, view;
    private ImageButton back, allButton, gridButton, listButton;
    private View tabs;

    /** Finger left to right: back to the songs. */
    private final Swipe swipe = new Swipe(this, right -> {
        if (!right) return false;
        openSongs();
        return true;
    });

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        return swipe.take(e, super::dispatchTouchEvent) || super.dispatchTouchEvent(e);
    }

    private void openSongs() {
        finish();
        overridePendingTransition(R.anim.in_left, R.anim.out_right);
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("videos", MODE_PRIVATE);
        if (b != null) { folder = b.getString("folder"); folderName = b.getString("name"); }
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);

        FrameLayout root = new FrameLayout(this);
        int color = Math.floorMod(PlayerService.prefs(this).getInt("color", 1) - 1, 1000);
        root.setBackground(new MusicBackground(this, color, true));
        LinearLayout page = column();
        page.setFitsSystemWindows(true);
        root.addView(page);

        // The top looks like the song screen: name and count, the switch, then two round buttons.
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.BOTTOM);
        head.setPadding(dp(18), dp(14), dp(18), 0);
        back = button(R.drawable.v_back, "Back", v -> onBackPressed());
        head.addView(back, new LinearLayout.LayoutParams(dp(40), dp(36)));
        title = text(26, R.color.text);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        count = text(14, R.color.dim);
        count.setPadding(dp(8), 0, 0, dp(4));
        head.addView(count);
        title.setOnClickListener(v -> { if (folder == null || allVideos()) Names.askApp(this, title); });
        page.addView(head);

        LinearLayout pill = new LinearLayout(this);
        pill.setBackgroundResource(R.drawable.round_field);
        TextView songs = text(14, R.color.dim), videos = text(14, R.color.text);
        songs.setText("Songs");
        videos.setText("Videos");
        videos.setTypeface(null, android.graphics.Typeface.BOLD);
        videos.setBackgroundResource(R.drawable.btn_random);
        songs.setGravity(Gravity.CENTER);
        videos.setGravity(Gravity.CENTER);
        songs.setOnClickListener(v -> openSongs());
        pill.addView(songs, new LinearLayout.LayoutParams(0, -1, 1));
        pill.addView(videos, new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, dp(40));
        pp.setMargins(dp(14), dp(10), dp(14), 0);
        page.addView(pill, pp);
        tabs = pill;

        // A small row: the sort on the left; all videos, grid and list on the right.
        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        view = text(13, R.color.dim);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPadding(dp(8), 0, dp(12), 0);
        view.setOnClickListener(v -> viewMenu());
        tools.addView(view, new LinearLayout.LayoutParams(-2, -1));
        tools.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1));
        allButton = small(tools, R.drawable.v_all, v -> { prefs.edit().putBoolean("all", !allVideos()).apply(); folder = null; show(); grid.setSelection(0); });
        gridButton = small(tools, R.drawable.v_grid, v -> { prefs.edit().putBoolean("grid", true).apply(); show(); });
        listButton = small(tools, R.drawable.v_list, v -> { prefs.edit().putBoolean("grid", false).apply(); show(); });
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, dp(40));
        tp.setMargins(dp(14), dp(6), dp(10), 0);
        page.addView(tools, tp);

        FrameLayout body = new FrameLayout(this);
        grid = new GridView(this);
        grid.setClipToPadding(false);
        grid.setPadding(dp(6), dp(6), dp(6), dp(24));
        grid.setVerticalSpacing(dp(4));
        grid.setFastScrollEnabled(true);
        grid.setAdapter(rows);
        grid.setOnItemClickListener((p, v, i, id) -> open(items.get(i)));
        grid.setOnItemLongClickListener((p, v, i, id) -> {
            if (!(items.get(i) instanceof Song)) return false;
            Names.askRename(this, (Song) items.get(i), this::load);
            return true;
        });
        body.addView(grid);
        empty = text(17, R.color.dim);
        empty.setGravity(Gravity.CENTER);
        empty.setOnClickListener(v -> { if (!allowed()) requestPermissions(new String[]{READ}, 1); });
        body.addView(empty);
        page.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        if (!allowed()) requestPermissions(new String[]{READ}, 1);
    }

    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putString("folder", folder);
        b.putString("name", folderName);
    }

    @Override protected void onResume() {
        super.onResume();
        load();
    }

    @Override protected void onActivityResult(int code, int result, Intent data) { Names.answered(this, code, result); }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) { load(); }

    @Override public void onBackPressed() {
        if (folder != null && !allVideos()) { folder = null; show(); grid.setSelection(0); }
        else finish();
    }

    private boolean allowed() { return checkSelfPermission(READ) == PackageManager.PERMISSION_GRANTED; }
    private boolean grid() { return prefs.getBoolean("grid", false); }
    private boolean allVideos() { return prefs.getBoolean("all", false); }

    private void load() {
        if (!allowed()) { show(); return; }
        Context app = getApplicationContext();
        new Thread(() -> {
            ArrayList<Song> found = Song.loadVideos(app);
            runOnUiThread(() -> { all = found; loaded = true; show(); });
        }).start();
    }

    private Comparator<Song> order() {
        Comparator<Song> newest = (a, b) -> a.added != b.added ? Long.compare(b.added, a.added) : Long.compare(b.id, a.id);
        switch (prefs.getInt("sort", 0)) {
            case 1: return newest.reversed();
            case 2: return ((Comparator<Song>) (a, b) -> a.title.compareToIgnoreCase(b.title)).thenComparing(newest);
            case 3: return ((Comparator<Song>) (a, b) -> Long.compare(b.size, a.size)).thenComparing(newest);
            case 4: return ((Comparator<Song>) (a, b) -> Integer.compare(b.ms, a.ms)).thenComparing(newest);
            default: return newest;
        }
    }

    /** Fills the screen for the folder and the view choices. */
    private void show() {
        ArrayList<Song> sorted = new ArrayList<>(all);
        Collections.sort(sorted, order());
        boolean folders = !allVideos() && folder == null;
        items.clear();
        shownVideos.clear();
        if (folders) {
            LinkedHashMap<String, Folder> found = new LinkedHashMap<>();
            for (Song s : sorted) found.computeIfAbsent(s.folder, p -> new Folder(p, s.artist)).count++;
            ArrayList<Folder> list = new ArrayList<>(found.values());
            Collections.sort(list, (a, b) -> b.count - a.count);
            items.addAll(list);
        } else {
            for (Song s : sorted) if (allVideos() || s.folder.equals(folder)) shownVideos.add(s);
            items.addAll(shownVideos);
        }
        boolean inside = !allVideos() && folder != null;
        back.setVisibility(inside ? View.VISIBLE : View.GONE);
        tabs.setVisibility(inside ? View.GONE : View.VISIBLE);
        int total = folders ? all.size() : shownVideos.size();
        title.setText(inside ? folderName : Names.app(this));
        count.setText(!loaded ? "" : total == 1 ? "1 video" : total + " videos");
        mark(allButton, allVideos(), "All videos");
        mark(gridButton, grid(), "Grid view");
        mark(listButton, !grid(), "List view");
        view.setText(new String[]{"Newest first", "Oldest first", "Name A to Z", "Largest first", "Longest first"}[prefs.getInt("sort", 0)] + "  \u25BE");
        grid.setNumColumns(grid() ? 2 : 1);
        rows.notifyDataSetChanged();
        empty.setText(!allowed() ? "Tap here to allow Tushu Music to see your videos" : loaded ? "No videos" : "");
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void open(Object item) {
        if (item instanceof Folder) {
            folder = ((Folder) item).path;
            folderName = ((Folder) item).name;
            show();
            grid.setSelection(0);
            return;
        }
        Song s = (Song) item;
        PlayerService.videos = new ArrayList<>(shownVideos);
        if (PlayerService.running != null && PlayerService.running.current() != null
                && PlayerService.running.current().id == s.id) PlayerService.running.orderChanged();
        startActivity(new Intent(this, VideoPlayerActivity.class).putExtra("id", s.id));
    }

    /** A small icon with a big enough place to press. */
    private ImageButton small(LinearLayout row, int icon, View.OnClickListener click) {
        ImageButton b = new ImageButton(this, null, android.R.attr.borderlessButtonStyle);
        b.setImageResource(icon);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setPadding(dp(15.5f), dp(13.5f), dp(15.5f), dp(13.5f));
        b.setOnClickListener(click);
        row.addView(b, new LinearLayout.LayoutParams(dp(44), dp(40)));
        return b;
    }

    private void mark(ImageButton b, boolean on, String what) {
        b.setImageTintList(ColorStateList.valueOf(getColor(on ? R.color.accent : R.color.dim)));
        b.setSelected(on);
        b.setContentDescription(what);
    }

    // ---- view menu ----

    private void viewMenu() {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout box = column();
        box.setPadding(dp(16), dp(8), dp(16), dp(20));
        fill(box);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(getColor(R.color.panel));
        bg.setCornerRadius(dp(20));
        scroll.setBackground(bg);
        d.setContentView(scroll);
        d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        d.show();
        d.getWindow().setLayout(dp(320), -2);
    }

    private void fill(LinearLayout box) {
        box.removeAllViews();
        section(box, "Layout", new String[]{"List", "Grid"}, i -> (i == 1) == grid(),
                i -> prefs.edit().putBoolean("grid", i == 1).apply());
        section(box, "Show", new String[]{"Folders", "All videos"}, i -> (i == 1) == allVideos(),
                i -> { prefs.edit().putBoolean("all", i == 1).apply(); folder = null; });
        section(box, "Sort by", SORTS, i -> i == prefs.getInt("sort", 0), i -> prefs.edit().putInt("sort", i).apply());
        section(box, "Show under video", INFO, i -> (prefs.getInt("info", 9) & 1 << i) != 0,
                i -> prefs.edit().putInt("info", prefs.getInt("info", 9) ^ 1 << i).apply());
    }

    private interface Is { boolean on(int i); }
    private interface Pick { void pick(int i); }

    private void section(LinearLayout box, String name, String[] choices, Is is, Pick pick) {
        TextView head = text(13, R.color.dim);
        head.setText(name);
        head.setPadding(dp(4), dp(12), 0, dp(2));
        box.addView(head);
        LinearLayout line = null;
        for (int i = 0; i < choices.length; i++) {
            if (i % 2 == 0) box.addView(line = new LinearLayout(this));
            int n = i;
            boolean on = is.on(i);
            TextView chip = text(14, R.color.text);
            chip.setText(choices[i]);
            chip.setGravity(Gravity.CENTER);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(getColor(on ? R.color.accent : R.color.card));
            bg.setCornerRadius(dp(20));
            chip.setBackground(bg);
            chip.setSelected(on);
            chip.setOnClickListener(v -> { pick.pick(n); fill(box); show(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(40), 1);
            p.setMargins(dp(4), dp(4), dp(4), dp(4));
            line.addView(chip, p);
        }
        if (choices.length % 2 == 1) line.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
    }

    // ---- rows ----

    private String about(Song s) {
        int info = prefs.getInt("info", 9);
        ArrayList<String> out = new ArrayList<>();
        if ((info & 1) != 0) out.add(Song.time(s.ms));
        if ((info & 2) != 0) out.add(String.format("%.1f MB", s.size / 1e6));
        if ((info & 4) != 0) out.add(DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(s.added * 1000)));
        int at = PlayerService.places(this).getInt("v" + s.id, 0);
        if ((info & 8) != 0 && at > 0) out.add("Resume " + Song.time(at));
        return TextUtils.join("  -  ", out);
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int i) { return items.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int i, View old, ViewGroup parent) {
            boolean g = grid();
            Object item = items.get(i);
            LinearLayout cell = column();
            cell.setOrientation(g ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            cell.setGravity(g ? Gravity.CENTER_HORIZONTAL : Gravity.CENTER_VERTICAL);
            cell.setPadding(dp(8), dp(7), dp(8), dp(7));
            ImageView pic = new ImageView(VideoActivity.this);
            String name, sub;
            if (item instanceof Folder) {
                Folder f = (Folder) item;
                name = f.name;
                sub = f.count == 1 ? "1 video" : f.count + " videos";
                pic.setImageResource(R.drawable.v_folder);
                pic.setImageTintList(ColorStateList.valueOf(getColor(R.color.accent)));
                pic.setScaleType(ImageView.ScaleType.FIT_CENTER);
                cell.addView(pic, new LinearLayout.LayoutParams(g ? dp(104) : dp(56), g ? dp(92) : dp(52)));
            } else {
                Song s = (Song) item;
                name = s.title;
                // With all videos in one list, the folder is named too.
                sub = allVideos() && !g ? TextUtils.join("  -  ", new String[]{s.artist, about(s)}) : about(s);
                pic.setBackgroundColor(getColor(R.color.card));
                Thumbs.show(pic, s);
                cell.addView(pic, new LinearLayout.LayoutParams(g ? -1 : dp(120), g ? dp(110) : dp(70)));
            }
            LinearLayout words = column();
            words.setPadding(g ? 0 : dp(14), g ? dp(6) : 0, 0, 0);
            TextView t = text(g ? 13 : 15, R.color.text), u = text(12, R.color.dim);
            t.setText(name);
            t.setMaxLines(g && item instanceof Folder ? 1 : 2);
            t.setEllipsize(TextUtils.TruncateAt.END);
            u.setText(sub);
            if (g && item instanceof Folder) { t.setGravity(Gravity.CENTER); u.setGravity(Gravity.CENTER); }
            words.addView(t);
            words.addView(u);
            if (g) t.setLines(item instanceof Folder ? 1 : 2);
            cell.addView(words, new LinearLayout.LayoutParams(g ? -1 : 0, -2, g ? 0 : 1));
            return cell;
        }
    }

    // ---- small helpers ----

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView text(float sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(getColor(color));
        return t;
    }

    private ImageButton button(int icon, String name, View.OnClickListener click) {
        ImageButton b = new ImageButton(this, null, android.R.attr.borderlessButtonStyle);
        b.setImageResource(icon);
        b.setContentDescription(name);
        b.setOnClickListener(click);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        return b;
    }
}
