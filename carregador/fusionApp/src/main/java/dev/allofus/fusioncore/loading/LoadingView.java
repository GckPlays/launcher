package dev.allofus.fusioncore.loading;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LightingColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.View;

import java.util.Random;

import dev.allofus.fusioncore.Look;

/**
 * The loading screen drawn by GCK: a window to space with crewmates drifting by, his character walking and the bar.
 * Controls/LoadingScene.cs is the same scene on Windows; a change here belongs there too.
 *
 * Everything comes from the clock of the device, with no state to update. That is why the scene goes on without a jump
 * when Android changes from one screen of the launch to the next.
 */
public final class LoadingView extends View {
    /** "Reduzir animações" in the launcher. */
    public static boolean calm;

    // Measures of the art, made in 1920x1080.
    private static final float ART = 1080;
    private static final float GROUP_SCALE = 0.86f;
    private static final float GROUP_HEIGHT = 920;
    private static final float WALK_SECONDS = 0.92f;
    /** Drawing of each beat of the walk, and where the hat sits in each drawing. */
    private static final int[] BEATS = {0, 1, 2, 1};
    private static final float[] HAT_X = {-145, -154, -144}, HAT_Y = {7, 98, 6};
    private static final int STARS = 44;
    private static final int BACKGROUND = 0xFF000012;

    private final Choreographer.FrameCallback tick = this::onTick;
    private final Paint picture = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint shadow = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint shine = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint star = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint percentPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint statusPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint detailsPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Rect from = new Rect();
    private final RectF to = new RectF();
    private final Crew[] crew = {
            new Crew(0.16f, 0.30f, 26, 9, 0.00), new Crew(0.80f, 0.36f, 31, -12, 0.45), new Crew(0.52f, 0.44f, 38, 14, 0.80),
            new Crew(0.27f, 0.58f, 47, -10, 0.25), new Crew(0.74f, 0.72f, 58, 16, 0.62), new Crew(0.42f, 0.95f, 76, -13, 0.10)
    };
    private final float[] stars = new float[STARS * 4]; // x, y, depth, phase

    private LoadingArt art;
    private boolean running;
    private long lastFrame;
    private float target;
    private float shown;
    private CharSequence status = "";
    private CharSequence details = "";
    private Layout statusLayout;
    private Layout detailsLayout;

    /** One crewmate that crosses the window from right to left, again and again. */
    private static final class Crew {
        final float y, depth, speed, spin;
        final double start;
        final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);

        Crew(float y, float depth, float speed, float spin, double start) {
            this.y = y;
            this.depth = depth;
            this.speed = speed;
            this.spin = spin;
            this.start = start;
            // Far away is darker, not transparent, so that stars do not show through.
            float light = 0.5f + 0.5f * depth;
            paint.setColorFilter(new ColorMatrixColorFilter(new float[]{
                    light, 0, 0, 0, 0, 0, light, 0, 0, 0, 0, 0, light, 0, 21 * (1 - light), 0, 0, 0, 1, 0}));
        }
    }

    public LoadingView(Context context) {
        this(context, null);
    }

    public LoadingView(Context context, AttributeSet attributes) {
        super(context, attributes);
        shine.setColorFilter(new LightingColorFilter(Color.WHITE, 0x606060));
        percentPaint.setTypeface(Look.text(context)); // in the font of the titles, 7 looks like 1
        percentPaint.setTextAlign(Paint.Align.RIGHT);
        percentPaint.setTextSize(62);
        percentPaint.setStrokeJoin(Paint.Join.ROUND);
        statusPaint.setTypeface(Look.text(context));
        statusPaint.setTextSize(36);
        statusPaint.setColor(Look.TEXT);
        detailsPaint.setTypeface(Look.text(context));
        detailsPaint.setTextSize(30);
        detailsPaint.setColor(Look.MUTED);
        Random random = new Random(7);
        for (int i = 0; i < stars.length; i++) stars[i] = random.nextFloat();
        shown = target = LoadingProgress.current();
        setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    /** From 0 to 1. The bar slides to the new value. */
    public void setProgress(float value) {
        target = value;
        if (!running) shown = value;
        invalidate();
    }

    public void setStatus(CharSequence value) {
        if (value.toString().contentEquals(status)) return;
        status = value;
        statusLayout = null;
        setContentDescription(value);
        invalidate();
    }

    public void setDetails(CharSequence value) {
        if (value.toString().contentEquals(details)) return;
        details = value;
        detailsLayout = null;
        invalidate();
    }

    public CharSequence getStatus() {
        return status;
    }

    public CharSequence getDetails() {
        return details;
    }

    void setArt(LoadingArt value) {
        art = value;
        invalidate();
    }

    @Override
    public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (visible) {
            LoadingArt.acquire(this);
        } else {
            LoadingArt.release(this);
        }
        run(visible && !calm);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        LoadingArt.release(this);
        run(false);
    }

    private void run(boolean value) {
        if (running == value) return;
        running = value;
        if (value) Choreographer.getInstance().postFrameCallback(tick);
        else Choreographer.getInstance().removeFrameCallback(tick);
    }

    private void onTick(long nanos) {
        if (!running) return;
        Choreographer.getInstance().postFrameCallback(tick);
        // 60 frames per second are enough, even on a 120 Hz screen: the rest of the processor prepares the game.
        float seconds = (nanos - lastFrame) / 1e9f;
        if (seconds < 0.015f) return;
        lastFrame = nanos;
        shown += (target - shown) * (1 - (float) Math.exp(-Math.min(seconds, 0.1f) * 5));
        invalidate();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        statusLayout = detailsLayout = null;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        draw(canvas, calm ? 0 : SystemClock.uptimeMillis() / 1000.0);
    }

    void draw(Canvas canvas, double time) {
        float width = getWidth(), height = getHeight();
        float scale = Math.min(width, height) / ART;
        float cameraX = calm ? 0 : (float) (Math.sin(time * 0.34) * 0.6 + Math.sin(time * 0.13 + 1.7) * 0.36);
        float cameraY = calm ? 0 : (float) (Math.cos(time * 0.27) * 0.52 + Math.sin(time * 0.17 + 0.6) * 0.32);
        canvas.drawColor(BACKGROUND);
        if (art != null) {
            drawSpace(canvas, time, width, height, scale, cameraX, cameraY);
            drawWindow(canvas, width, height, scale, cameraX, cameraY);
            cover(canvas, art.glow, width, height, 70 * scale, cameraX * 34 * scale, cameraY * 26 * scale);
        }
        float unit = scale * GROUP_SCALE;
        canvas.save();
        canvas.translate(width / 2, (height - GROUP_HEIGHT * unit) / 2);
        canvas.scale(unit, unit);
        drawGroup(canvas, time, width / unit, cameraX, cameraY);
        canvas.restore();
    }

    /** What is far moves less than what is near, and all of it goes left, because he walks to the right. */
    private void drawSpace(Canvas canvas, double time, float width, float height, float scale, float cameraX, float cameraY) {
        cover(canvas, art.space, width, height, 40 * scale, -cameraX * 10 * scale, -cameraY * 8 * scale);
        float run = width + 40 * scale;
        for (int i = 0; i < stars.length; i += 4) {
            float depth = 0.15f + 0.85f * stars[i + 2];
            double x = wrap(stars[i] * run - time * 16 * depth * scale, run) - 20 * scale - cameraX * 26 * depth * scale;
            float y = stars[i + 1] * height - cameraY * 18 * depth * scale;
            double blink = 0.5 + 0.5 * Math.sin(time * (0.6 + 2 * stars[i + 3]) + stars[i + 3] * 6.3);
            star.setColor(Color.argb((int) (255 * (0.3 + 0.7 * depth * blink)), 255, 255, 255));
            canvas.drawCircle((float) x, y, (0.9f + depth * 1.9f) * scale, star);
        }
        for (int i = 0; i < crew.length; i++) {
            Crew one = crew[i];
            float margin = 170 * scale;
            double laps = time * one.speed * scale / (width + 2 * margin) + one.start;
            long lap = (long) Math.floor(laps);
            int color = i % LoadingArt.CREW.length;
            Bitmap bitmap = art.crew[color];
            // The red one was drawn closer to the camera than the others.
            float size = (color == 0 ? 1 : 1.5f) * (0.28f + 0.72f * one.depth) * scale;
            float x = (float) (width + margin - (laps - lap) * (width + 2 * margin)) - cameraX * 55 * one.depth * scale;
            float y = (one.y + (Math.floorMod(lap * 3 + i, 5L) - 2) * 0.035f) * height + (float) Math.sin(time * 0.8 + i * 1.7) * 12 * scale - cameraY * 38 * one.depth * scale;
            canvas.save();
            canvas.translate(x, y);
            canvas.rotate((float) (time * one.spin % 360) + i * 50);
            canvas.scale(size, size);
            to.set(-bitmap.getWidth() / 2f, -bitmap.getHeight() / 2f, bitmap.getWidth() / 2f, bitmap.getHeight() / 2f);
            canvas.drawBitmap(bitmap, null, to, one.paint);
            canvas.restore();
        }
    }

    /** The corners keep their shape, and only the middle of the frame stretches to the format of the screen. */
    private void drawWindow(Canvas canvas, float width, float height, float scale, float cameraX, float cameraY) {
        Bitmap bitmap = art.window;
        int corner = Math.round(bitmap.getHeight() * 260 / ART);
        float edge = 26 * scale, side = Math.round(260 * scale);
        float w = Math.round(width + 2 * edge), h = Math.round(height + 2 * edge);
        canvas.save();
        canvas.translate(-edge - cameraX * 14 * scale, -edge - cameraY * 11 * scale);
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                from.set(column == 0 ? 0 : column == 1 ? corner : bitmap.getWidth() - corner, row == 0 ? 0 : row == 1 ? corner : bitmap.getHeight() - corner,
                        column == 0 ? corner : column == 1 ? bitmap.getWidth() - corner : bitmap.getWidth(), row == 0 ? corner : row == 1 ? bitmap.getHeight() - corner : bitmap.getHeight());
                to.set(column == 0 ? 0 : column == 1 ? side : w - side, row == 0 ? 0 : row == 1 ? side : h - side,
                        column == 0 ? side : column == 1 ? w - side : w, row == 0 ? side : row == 1 ? h - side : h);
                canvas.drawBitmap(bitmap, from, to, picture);
            }
        }
        canvas.restore();
    }

    /** The character, the bar and the texts. The origin is the top of the character, in the middle of the screen. */
    private void drawGroup(Canvas canvas, double time, float width, float cameraX, float cameraY) {
        canvas.translate(-cameraX * 20, -cameraY * 15);
        if (art != null) {
            float shadowX = 14 + cameraX * 26, shadowY = 28 + cameraY * 18;
            shadow.setAlpha(170);
            put(canvas, art.panelShadow, -412 - 60 + shadowX, 406 - 60 + shadowY, 828 + 120, 320 + 120, shadow);
            put(canvas, art.panel, -412, 406, 828, 320, picture);
            drawBar(canvas, time);
            drawWalk(canvas, time, shadowX, shadowY);
            put(canvas, art.text, -382, 692, 364, 108, picture);
        }
        String percent = Math.round(shown * 100) + "/100%";
        float right = art != null ? 366 : 120;
        percentPaint.setStyle(Paint.Style.STROKE);
        percentPaint.setStrokeWidth(22);
        percentPaint.setColor(0xFF000016);
        canvas.drawText(percent, right, 768, percentPaint);
        percentPaint.setStyle(Paint.Style.FILL_AND_STROKE);
        percentPaint.setStrokeWidth(1.5f);
        percentPaint.setColor(Color.WHITE);
        canvas.drawText(percent, right, 768, percentPaint);

        int room = (int) (width - 330);
        if (room <= 0) return;
        if (statusLayout == null) statusLayout = layout(status, statusPaint, room);
        if (detailsLayout == null) detailsLayout = layout(details, detailsPaint, room);
        canvas.translate(-room / 2f, 826);
        statusLayout.draw(canvas);
        canvas.translate(0, statusLayout.getHeight() + 6);
        detailsLayout.draw(canvas);
    }

    private static Layout layout(CharSequence text, TextPaint paint, int width) {
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, width).setAlignment(Layout.Alignment.ALIGN_CENTER).build();
    }

    private void drawBar(Canvas canvas, double time) {
        float left = -324, top = 508, length = 638, height = 114;
        float filled = length * Math.max(0, Math.min(1, shown));
        canvas.save();
        canvas.clipRect(left, top, left + filled, top + height);
        put(canvas, art.bar, left, top, length, height, picture);
        if (!calm) {
            // A light that crosses the full part shows that the app is alive while a long step stays on one number.
            float at = left - 80 + (float) (time % 1.9 / 1.9) * (length + 160);
            shine.setAlpha(120);
            for (int half = 46; half > 10; half -= 16) {
                canvas.save();
                canvas.clipRect(at - half, top, at + half, top + height);
                put(canvas, art.bar, left, top, length, height, shine);
                canvas.restore();
            }
        }
        canvas.restore();
        put(canvas, art.barOverlay, -338, 494, 670, 142, picture);
    }

    /**
     * The walk of an old Flash cartoon: whole drawings that change at once, on frames 1, 2, 3 and 2, while the body rocks
     * around the feet, squashes and stretches. Frame 2 is lower than the others (78%), so the change happens when one is
     * squashed and the other stretched to the same height, and nothing jumps. The hat is loose and arrives late.
     */
    private void drawWalk(Canvas canvas, double time, float shadowX, float shadowY) {
        double beat = calm ? 0.5 : wrap(time / WALK_SECONDS, 1) * 4;
        int drawing = calm ? 0 : BEATS[(int) beat & 3];
        double push = Math.sin(Math.PI * (beat - Math.floor(beat)));
        float tall = calm ? 1 : (float) (drawing == 1 ? 1.129 - 0.16 * push : 0.885 + 0.155 * push);
        double sway = Math.PI / 2 * (beat - 0.5);
        float angle = calm ? 0 : (float) (2 - 9 * Math.cos(sway));
        float hatAngle = calm ? 0 : (float) (-11 * Math.sin(sway));
        float hatLift = calm ? 0 : (float) Math.max(-3, 27 * (Math.sin(Math.PI * (beat - 0.22)) - Math.sin(Math.PI * beat)));

        canvas.save();
        // Without covering the bar.
        canvas.clipRect(-400, -200, 400, 440);
        canvas.translate(shadowX, shadowY);
        stand(canvas, angle, tall);
        shadow.setAlpha(150);
        cell(canvas, art.walkShadow, 3, drawing, -208, -10, 390, 440, shadow);
        canvas.restore();

        canvas.save();
        stand(canvas, angle, tall);
        drawHat(canvas, 0, drawing, hatAngle, hatLift); // its outline goes behind the body
        cell(canvas, art.walk, 3, drawing, -208, -10, 390, 440, picture);
        drawHat(canvas, 1, drawing, hatAngle, hatLift);
        canvas.restore();
    }

    private static void stand(Canvas canvas, float angle, float tall) {
        canvas.rotate(angle, -13, 421);
        canvas.scale(1 / (float) Math.sqrt(tall), tall, -13, 421);
    }

    private void drawHat(Canvas canvas, int part, int drawing, float angle, float lift) {
        float x = HAT_X[drawing] - 15, y = HAT_Y[drawing] - 15 - lift;
        canvas.save();
        canvas.rotate(angle, x + 86, y + 122);
        cell(canvas, art.hat, 2, part, x, y, 156, 148, picture);
        canvas.restore();
    }

    private void cell(Canvas canvas, Bitmap sheet, int count, int index, float x, float y, float width, float height, Paint paint) {
        int size = sheet.getWidth() / count;
        from.set(index * size, 0, (index + 1) * size, sheet.getHeight());
        to.set(x, y, x + width, y + height);
        canvas.drawBitmap(sheet, from, to, paint);
    }

    private void put(Canvas canvas, Bitmap bitmap, float x, float y, float width, float height, Paint paint) {
        to.set(x, y, x + width, y + height);
        canvas.drawBitmap(bitmap, null, to, paint);
    }

    /** Fills the screen and a margin, so that the camera never shows the border of the drawing. */
    private void cover(Canvas canvas, Bitmap bitmap, float width, float height, float margin, float x, float y) {
        float fill = Math.max((width + 2 * margin) / bitmap.getWidth(), (height + 2 * margin) / bitmap.getHeight());
        float w = bitmap.getWidth() * fill, h = bitmap.getHeight() * fill;
        put(canvas, bitmap, (width - w) / 2 + x, (height - h) / 2 + y, w, h, picture);
    }

    private static double wrap(double value, double length) {
        double rest = value % length;
        return rest < 0 ? rest + length : rest;
    }
}
