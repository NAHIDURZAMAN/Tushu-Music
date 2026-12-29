package my.simple.music;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** A dark background with soft music icons. There are five colors, one for each time the app is opened. */
final class MusicBackground extends Drawable {
    private static final int[] ICONS = {R.drawable.bg_note, R.drawable.bg_headphones, R.drawable.bg_notes,
            R.drawable.bg_disc, R.drawable.bg_mic, R.drawable.bg_bars};
    /** The color at the top of the screen, and the color of the icons. */
    private static final int[][] COLORS = {{0xFF4A2150, 0xFFFF5C93}, {0xFF16305E, 0xFF5CA8FF}, {0xFF0F4144, 0xFF3FE0C0},
            {0xFF4F2A1C, 0xFFFF9A5C}, {0xFF33246B, 0xFFA58BFF}};
    private static final int ICON_ALPHA = 42;

    private final Drawable[] icons;
    private final Paint paint = new Paint();
    private final float dp;
    private final int top;

    private static final int[] FILM = {R.drawable.bg_reel, R.drawable.bg_clap, R.drawable.bg_camera,
            R.drawable.bg_playc, R.drawable.bg_film};

    MusicBackground(Context c, int turn) { this(c, turn, false); }

    MusicBackground(Context c, int turn, boolean videos) {
        int[] colors = COLORS[Math.floorMod(turn, COLORS.length)];
        top = colors[0];
        dp = c.getResources().getDisplayMetrics().density;
        int[] ids = videos ? FILM : ICONS;
        icons = new Drawable[ids.length];
        for (int i = 0; i < ids.length; i++) {
            icons[i] = c.getDrawable(ids[i]).mutate();
            icons[i].setTint(colors[1]);
            icons[i].setAlpha(ICON_ALPHA);
        }
    }

    @Override protected void onBoundsChange(Rect b) {
        paint.setShader(new LinearGradient(0, 0, 0, Math.max(1, b.height()), new int[]{top, 0xFF1B1522, 0xFF121017},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override public void draw(Canvas canvas) {
        Rect b = getBounds();
        canvas.drawRect(b, paint);
        float cell = 86 * dp;
        for (int r = 0; r * cell < b.height() + cell; r++) {
            for (int c = 0; c * cell < b.width() + cell; c++) {
                int half = Math.round((26 + (r * 7 + c * 11) % 3 * 7) * dp / 2);
                Drawable icon = icons[(r * 2 + c * 5 + r / 3) % icons.length];
                icon.setBounds(-half, -half, half, half);
                canvas.save();
                canvas.translate((c + (r % 2) * 0.5f) * cell, (r + 0.3f) * cell);
                canvas.rotate((r * 37 + c * 53) % 50 - 25);
                icon.draw(canvas);
                canvas.restore();
            }
        }
    }

    @Override public void setAlpha(int a) { }
    @Override public void setColorFilter(ColorFilter f) { }
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
