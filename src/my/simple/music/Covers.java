package my.simple.music;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.Size;

/** The square picture for the notification and the lock screen. Without a picture the phone paints the card black. */
final class Covers {
    private static final int SIZE = 512;
    /** Two bright colors for each drawn cover, in the same order as the app backgrounds. */
    private static final int[][] COLORS = {{0xFFFF7A6B, 0xFFB4359B}, {0xFF4FA3FF, 0xFF4A3FD6}, {0xFF2FD0A8, 0xFF1573A8},
            {0xFFFFB04D, 0xFFE0486B}, {0xFFA58BFF, 0xFFD13F9E}};

    /** The song's own picture, or a drawn one. It reads the file, so do not call it on the main thread. */
    static Bitmap load(Context c, Song s) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                Bitmap b = c.getContentResolver().loadThumbnail(s.uri(), new Size(SIZE, SIZE), null);
                int side = Math.min(b.getWidth(), b.getHeight());
                return Bitmap.createBitmap(b, (b.getWidth() - side) / 2, (b.getHeight() - side) / 2, side, side);
            } catch (Exception e) {
                // The song has no picture.
            }
        }
        return draw(c, s.id);
    }

    /** The app's T on a bright color. A song always gets the same color. */
    static Bitmap draw(Context c, long id) {
        int[] colors = COLORS[(int) Math.floorMod(id, (long) COLORS.length)];
        Bitmap out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, SIZE, SIZE, colors[0], colors[1], Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, SIZE, SIZE, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(SIZE * 0.02f);
        p.setColor(0xFFFFFFFF);
        for (int i = 0; i < 3; i++) {
            p.setAlpha(56 - i * 16);
            canvas.drawCircle(SIZE * 0.42f, SIZE * 0.68f, SIZE * (0.27f + i * 0.15f), p);
        }
        Drawable t = c.getDrawable(R.drawable.ic_fg);
        int edge = SIZE * 3 / 10; // the T has a wide empty border
        t.setBounds(-edge, -edge, SIZE + edge, SIZE + edge);
        t.draw(canvas);
        return out;
    }
}
