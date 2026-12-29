package my.simple.music;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.text.InputFilter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Collections;

/** The names the user can change: the title of the app, and the name of a song or video. */
final class Names {
    static final int ALLOW = 7;

    /** The rename that waits until the user allows the change. */
    private static Uri uri;
    private static String file, newName;
    private static long songId;
    private static Runnable done;

    /** The name under the icon, as this copy of the app was built. */
    private static String label(Context c) { return c.getApplicationInfo().loadLabel(c.getPackageManager()).toString(); }

    static String app(Context c) {
        String name = PlayerService.prefs(c).getString("appName", null);
        // "MyVibe" was the app's name for a short time, not a name the user chose.
        return name == null || name.equals("MyVibe") ? label(c) : name;
    }

    static void askApp(Activity a, TextView title) {
        ask(a, "App name", app(a), 24, name -> {
            if (name.isEmpty()) PlayerService.prefs(a).edit().remove("appName").apply(); // back to the first name
            else PlayerService.prefs(a).edit().putString("appName", name).apply();
            title.setText(app(a));
            if (!name.isEmpty() && !name.equals(label(a))) homeIcon(a, name);
        });
    }

    /** The icon's own name is fixed by Android. A home screen shortcut can have any name; the phone asks first. */
    private static void homeIcon(Activity a, String name) {
        ShortcutManager m = a.getSystemService(ShortcutManager.class);
        if (m == null || !m.isRequestPinShortcutSupported()) return;
        m.requestPinShortcut(new ShortcutInfo.Builder(a, "name-" + name.hashCode()).setShortLabel(name)
                .setIcon(Icon.createWithResource(a, R.mipmap.ic_launcher))
                .setIntent(new Intent(Intent.ACTION_MAIN).setClass(a, MainActivity.class)).build(), null);
    }

    static void askRename(Activity a, Song s, Runnable after) {
        ask(a, s.video ? "Rename video" : "Rename song", s.title, 100, typed -> {
            String name = typed.replaceAll("[\\\\/:*?\"<>|]", " ").trim();
            if (name.isEmpty() || name.equals(s.title)) return;
            String old = null;
            try (Cursor q = a.getContentResolver().query(s.uri(), new String[]{"_display_name"}, null, null, null)) {
                if (q != null && q.moveToFirst()) old = q.getString(0);
            }
            if (old == null) { failed(a); return; }
            int dot = old.lastIndexOf('.');
            uri = s.uri();
            file = dot < 0 ? name : name + old.substring(dot);
            newName = name;
            songId = s.video ? -1 : s.id;
            done = after;
            if (Build.VERSION.SDK_INT < 30) { change(a); return; }
            try {
                a.startIntentSenderForResult(MediaStore.createWriteRequest(a.getContentResolver(),
                        Collections.singletonList(uri)).getIntentSender(), ALLOW, null, 0, 0, 0);
            } catch (Exception e) {
                failed(a);
            }
        });
    }

    /** The user answered the phone's "allow this app to change the file" question. */
    static void answered(Activity a, int code, int result) {
        if (code == ALLOW && result == Activity.RESULT_OK && uri != null) change(a);
    }

    private static void change(Activity a) {
        try {
            ContentValues v = new ContentValues();
            v.put("_display_name", file);
            if (a.getContentResolver().update(uri, v, null, null) < 1) { failed(a); return; }
            // A song shows the title written inside the file, so the app remembers the new one.
            if (songId >= 0) a.getSharedPreferences("names", Context.MODE_PRIVATE).edit().putString("" + songId, newName).apply();
            done.run();
        } catch (Exception e) {
            failed(a);
        }
    }

    private static void failed(Context c) {
        Toast.makeText(c, "Could not rename this file. Is the name already used?", Toast.LENGTH_LONG).show();
    }

    private interface Typed { void name(String text); }

    private static void ask(Activity a, String title, String now, int most, Typed typed) {
        EditText e = new EditText(a);
        e.setSingleLine();
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(most)});
        e.setText(now);
        e.setSelectAllOnFocus(true);
        FrameLayout box = new FrameLayout(a);
        int edge = Math.round(20 * a.getResources().getDisplayMetrics().density);
        box.setPadding(edge, 0, edge, 0);
        box.addView(e);
        AlertDialog d = new AlertDialog.Builder(a).setTitle(title).setView(box)
                .setPositiveButton("Save", (x, w) -> typed.name(e.getText().toString().trim()))
                .setNegativeButton("Cancel", null).create();
        d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        // The keyboard closes with the box.
        d.setOnDismissListener(x -> a.getWindow().getDecorView().postDelayed(() -> {
            if (Build.VERSION.SDK_INT >= 30) a.getWindow().getInsetsController().hide(android.view.WindowInsets.Type.ime());
        }, 100));
        d.show();
        e.requestFocus();
    }
}
