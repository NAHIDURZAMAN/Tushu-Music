package my.simple.music;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Small song pictures for the list. They load in the background, and only the last few stay in memory. */
final class Thumbs {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final HashSet<Long> NONE = new HashSet<>();
    private static final LruCache<Long, Bitmap> CACHE = new LruCache<Long, Bitmap>(12 * 1024 * 1024) {
        @Override protected int sizeOf(Long id, Bitmap b) { return b.getByteCount(); }
    };

    static void show(ImageView v, Song s) {
        Long id = s == null ? -1L : s.id;
        v.setTag(id);
        Bitmap ready = CACHE.get(id);
        if (ready != null) { set(v, ready); return; }
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setImageResource(R.drawable.ic_note_dim);
        if (s == null || NONE.contains(id) || Build.VERSION.SDK_INT < 29) return;
        ContentResolver files = v.getContext().getApplicationContext().getContentResolver();
        POOL.execute(() -> {
            if (!id.equals(v.getTag())) return; // the row was scrolled away
            Bitmap b = null;
            try { b = files.loadThumbnail(s.uri(), new Size(s.video ? 360 : 160, s.video ? 360 : 160), null); } catch (Exception e) { /* no picture */ }
            Bitmap pic = b;
            MAIN.post(() -> {
                if (pic == null) { NONE.add(id); return; }
                CACHE.put(id, pic);
                if (id.equals(v.getTag())) set(v, pic);
            });
        });
    }

    private static void set(ImageView v, Bitmap b) {
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setImageBitmap(b);
    }
}
