package com.gxdevs.mindmint.Views;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Draws the brain in a 200 x 200 space, without any pictures.
 * <p>
 * To stay light, the detailed body (folds, mold, cracks, slime) is drawn once into a bitmap by
 * {@link #bakeBody}. Each frame, {@link #drawFrame} only bends that bitmap a little and draws the few
 * small things that move. It creates no objects, so it causes no memory clean-up pauses.
 */
final class BrainPainter {

    /** How much of the 200 x 200 space the brain fills. The rest is room for mushrooms, steam and flies. */
    private static final float FILL = 0.9f;
    private static final float TAU = (float) (Math.PI * 2);

    // One column per stage, from fresh to liquefied. Values in between are mixed.
    private static final int CRACK = 0, MOLD = 1, BUGS = 2, DRIP = 3, WOUND = 4, BUBBLE = 5, MELT = 6, FLY = 7,
            STEAM = 8, LID = 9, EYE = 10, SHINE = 11, MOUTH = 12, OPEN = 13, BROW = 14, BLUSH = 15, SLEEPY = 16,
            CHIP = 17, STINK = 18, SHROOM = 19, WORM = 20, SLIME = 21, EYE_OUT = 22, SPEED = 23;
    private static final float[][] TABLE = {
            {0, 0, .62f, 1, .9f, .8f, .6f, .6f, .3f},
            {0, 0, 0, .12f, .5f, .85f, 1, 1, 1},
            {0, 0, 0, 0, 0, 1, 1, 1, 0},
            {0, 0, 0, 0, 0, .75f, 1, 1, 0},
            {0, 0, 0, 0, 0, 0, 1, 1, 1},
            {0, 0, 0, 0, 0, .15f, 1, .6f, 1},
            {0, 0, 0, 0, 0, 0, .06f, .14f, 1},
            {0, 0, 0, 0, 0, 0, 0, .6f, 1},
            {0, 0, 0, 0, 0, 0, 0, 0, 1},
            {0, .22f, .16f, .2f, .38f, .4f, .42f, .62f, .42f},
            {1, .84f, .86f, .8f, .8f, .82f, .92f, .95f, .92f},
            {1, .55f, .45f, .35f, .25f, .2f, .1f, .06f, .05f},
            {1, -.6f, -.8f, -.75f, -.8f, -.9f, -.9f, -.5f, -1},
            {1, 0, 0, 0, 0, 0, 0, .5f, .9f},
            {0, 1, 1, 1, 1, 1, .5f, .25f, .6f},
            {.6f, .8f, .8f, .5f, .45f, 0, 0, 0, 0},
            {0, 1, .2f, 0, 0, 0, 0, 0, 0},
            {0, 0, 1, .5f, .2f, 0, 0, 0, 0},
            {0, 0, 0, 1, .7f, .6f, .5f, .4f, 0},
            {0, 0, 0, 0, 1, 1, .95f, .9f, .6f},
            {0, 0, 0, 0, 0, 1, 1, 0, 0},
            {0, 0, 0, 0, 0, 0, .55f, .8f, 1},
            {0, 0, 0, 0, 0, 0, 0, 1, 1},
            {1, .7f, .75f, .8f, .75f, .7f, .65f, .5f, .55f}};
    // Light, base and dark colour of each stage
    private static final int[][] PALETTE = {
            {0xFFA3A5, 0xFF7580, 0xB52A44}, {0xF8B4B1, 0xEB9694, 0xA14F57}, {0xE3AAA3, 0xCF8B86, 0x84474A},
            {0x9DB07E, 0x778D5E, 0x3F5239}, {0x93A66C, 0x697F4F, 0x37482D}, {0x8D9C4C, 0x647837, 0x313F1D},
            {0x87923F, 0x5D6B31, 0x2B3619}, {0x838538, 0x5A602A, 0x282E15}, {0x857B31, 0x625C26, 0x2C2710}};
    private static final int LIGHT = 0, BASE = 1, DARK = 2;

    private static final float[][] LOBES = {{44, 92, 25}, {50, 66, 24}, {76, 47, 26}, {110, 43, 27}, {141, 55, 25},
            {161, 80, 23}, {157, 106, 22}, {60, 113, 24}, {93, 117, 23}, {126, 115, 25}};
    /** Thickness, start point, then curves of six numbers each. */
    private static final float[][] FOLDS = {
            {5, 97, 18, 88, 30, 104, 40, 95, 53, 92, 58, 88, 58, 86, 62},
            {4.4f, 50, 50, 54, 35, 74, 34, 79, 47, 80, 52, 77, 55, 74, 54},
            {3.4f, 66, 24, 70, 30, 78, 30, 82, 27},
            {4.4f, 118, 32, 133, 27, 144, 41, 135, 52, 128, 60, 115, 55, 118, 47, 120, 42, 126, 43, 126, 47},
            {3.4f, 110, 60, 114, 66, 123, 66, 127, 62},
            {4.2f, 26, 74, 36, 65, 49, 71, 47, 82},
            {3.2f, 33, 58, 38, 53, 45, 55, 47, 60},
            {4.4f, 157, 58, 145, 60, 143, 74, 152, 78, 158, 80, 162, 76, 161, 71},
            {4.6f, 129, 72, 143, 70, 149, 86, 140, 98, 137, 102, 132, 102, 130, 99},
            {4.4f, 173, 88, 159, 86, 150, 99, 158, 110, 162, 114, 168, 113, 169, 108},
            {4.2f, 121, 113, 124, 102, 140, 102, 143, 114, 144, 119, 140, 122, 137, 120},
            {3.8f, 26, 104, 34, 97, 44, 102, 43, 111},
            {3.8f, 100, 129, 105, 119, 118, 120, 119, 130},
            {3.8f, 42, 124, 48, 115, 59, 117, 60, 127},
            {3.2f, 76, 134, 80, 128, 88, 128, 91, 133},
            {3.4f, 148, 124, 153, 120, 160, 121, 163, 126},
            {3.2f, 165, 58, 170, 62, 170, 68, 167, 71},
            {3.2f, 100, 36, 106, 32, 112, 35, 112, 41}};
    private static final float[][] CRACKS = {{117, 20, 112, 31, 121, 39, 114, 50, 119, 58}, {121, 39, 132, 43, 135, 50},
            {152, 46, 143, 56, 151, 64, 145, 74}, {37, 58, 46, 65, 42, 75, 49, 80}, {172, 90, 159, 96, 161, 106, 150, 113},
            {74, 28, 79, 39, 72, 46}, {62, 133, 66, 122, 60, 116}, {104, 136, 108, 125, 102, 119}};
    private static final float[][] MOLD_SPOTS = {{47, 50, 10}, {146, 50, 13}, {160, 104, 9}, {83, 33, 7}, {132, 103, 7},
            {32, 88, 6}, {69, 119, 6}, {121, 30, 6}, {109, 64, 4}, {143, 84, 5}};
    private static final float[][] DRIPS = {{56, 133, 5, 0}, {70, 137, 3.6f, .42f}, {143, 143, 4.4f, .71f}};
    private static final float[][] BUBBLES = {{92, 30, 6}, {36, 72, 5}, {126, 64, 5}, {150, 120, 6}, {80, 126, 5}};
    private static final float[][] SHROOMS = {{57, 45, -31, 1, 0}, {70, 30, -14, .72f, .15f}, {172, 70, 54, .85f, .3f}, {43, 58, -49, .6f, .4f}};
    private static final float[][] GOO = {{30, 18}, {42, 34}, {54, 14}, {66, 24}, {79, 40}, {90, 12}, {102, 22}, {114, 30}, {126, 10}};
    private static final float[][] FLESH = {{-10, -9, 11}, {7, -12, 10}, {-12, 8, 10}, {6, 4, 11}, {14, 14, 9}};

    private static final int MESH = 6;
    private static final PorterDuffXfermode INSIDE = new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final float[] mesh = new float[(MESH + 1) * (MESH + 1) * 2];
    private final float[] lines = new float[60];
    private final float[] q = new float[TABLE.length];
    private final int[] colors = new int[3];
    private Canvas c;
    private float decay = -1f;
    private int glowKey = -1;

    BrainPainter() {
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    void setDecay(float value) {
        value = clamp(value, 0, 8);
        if (value == decay) return;
        decay = value;
        int from = (int) value, to = Math.min(8, from + 1);
        float part = value - from;
        for (int i = 0; i < q.length; i++) q[i] = mix(TABLE[i][from], TABLE[i][to], part);
        for (int i = 0; i < 3; i++) colors[i] = blend(PALETTE[from][i], PALETTE[to][i], part);
    }

    /** How fast {@link Frame#slowTime} passes. */
    float speed() {
        return q[SPEED];
    }

    // ---------------------------------------------------------------- the body, drawn once

    /** Draws everything that keeps its shape. Slow enough to be kept off the frame loop. */
    @NonNull
    static Bitmap bakeBody(int viewSize, float decay) {
        int size = Math.max(1, Math.round(viewSize * FILL));
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        BrainPainter painter = new BrainPainter();
        painter.setDecay(decay);
        painter.c = new Canvas(bitmap);
        painter.c.scale(size / 200f, size / 200f);
        painter.drawBody();
        return bitmap;
    }

    private void drawBody() {
        float melt = q[MELT];
        // Stem and the small brain behind it
        path.reset();
        path.moveTo(108, 130);
        path.quadTo(122, 144, 126, 163 - melt * 26);
        strokePath(17, rgb(DARK, 1, 0));
        strokePath(11, rgb(BASE, 1, -.12f));
        c.save();
        c.rotate(-14, 139, 130);
        oval(139, 130, 31, 20, rgb(DARK, 1, 0));
        oval(139, 130, 27.5f, 16.5f, rgb(BASE, 1, -.14f));
        c.restore();
        for (int i = 0; i < 4; i++) {
            path.reset();
            path.moveTo(118 + i * 3, 134 + i * 3.6f);
            path.quadTo(140, 143 + i * 2.4f, 163 - i * 3, 124 + i * 5);
            strokePath(2, rgb(DARK, .55f, 0));
        }
        lobes(3.4f, rgb(DARK, 1, 0));

        // From here on, colour only lands on the body itself
        c.saveLayer(0, 0, 200, 200, null);
        lobes(0, rgb(BASE, 1, 0));
        paint.setXfermode(INSIDE);
        for (int i = 0; i < LOBES.length; i++) {
            float x = LOBES[i][0], y = lobeY(i), r = LOBES[i][2];
            glow(x - r * .15f, y - r * .25f, r * 1.1f, rgb(LIGHT, .95f, 0));
        }
        glow(78, 84, 58, rgb(LIGHT, .8f, 0));
        paint.setColor(0xFF000000);
        paint.setShader(new LinearGradient(80, 50, 170, 150,
                new int[]{rgb(DARK, 0, 0), rgb(DARK, 0, 0), rgb(DARK, .42f, 0), rgb(DARK, .85f, 0)},
                new float[]{0, .3f, .75f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 200, 200, paint);
        paint.setShader(null);

        Path[] folds = new Path[FOLDS.length];
        for (int i = 0; i < FOLDS.length; i++) folds[i] = taperedFold(FOLDS[i]);
        c.save();
        c.translate(1.3f, 2.2f);
        for (Path fold : folds) fill(fold, rgb(LIGHT, .7f, .22f));
        c.restore();
        for (Path fold : folds) fill(fold, rgb(DARK, .8f, 0));
        rimLight();
        moldAndCracks();
        if (q[SLIME] > .02f) slimeCap(ease(q[SLIME]));
        shine(64, 37, 8, 3.6f, -34);
        shine(38, 58, 5.5f, 2.8f, -57);
        shine(27, 84, 3.6f, 2, -74);
        if (q[WOUND] > .01f) wound(ease(q[WOUND]));
        if (q[WORM] > .02f) {
            oval(113, 135.8f, 9.4f * q[WORM], 6.6f * q[WORM], rgb(DARK, 1, 0));
            oval(113, 135, 8 * q[WORM], 5.4f * q[WORM], rgb(DARK, 1, -.5f));
        }
        paint.setXfermode(null);
        c.restore();
    }

    private float lobeY(int i) {
        return LOBES[i][1] + (LOBES[i][1] > 100 ? q[MELT] * 8 : 0);
    }

    private void lobes(float extra, int color) {
        for (int i = 0; i < LOBES.length; i++) oval(LOBES[i][0], lobeY(i), LOBES[i][2] + extra, LOBES[i][2] + extra, color);
        oval(100, 84, 62 + extra, 44 + extra, color);
    }

    private void glow(float x, float y, float radius, int color) {
        paint.setColor(0xFF000000);
        paint.setShader(new RadialGradient(x, y, radius, color, color & 0xFFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, radius, paint);
        paint.setShader(null);
    }

    private void shine(float x, float y, float rx, float ry, float degrees) {
        c.save();
        c.rotate(degrees, x, y);
        oval(x, y, rx, ry, argb(q[SHINE] * .75f, 0xFFFFFF));
        c.restore();
    }

    /** Light along the top left edge, and a weaker one bouncing back from the lower right. */
    private void rimLight() {
        for (int i = 0; i < LOBES.length; i++) {
            float x = LOBES[i][0], y = lobeY(i), r = LOBES[i][2] - 3.4f;
            float angle = (float) Math.atan2(y - 84, x - 100);
            float up = -(cos(angle) * .6f + sin(angle) * .8f);
            stroke(up > 0 ? 3.2f : 2.6f, up > 0 ? rgb(LIGHT, .2f + .6f * q[SHINE] * up, .55f) : rgb(LIGHT, .16f, 0));
            rect.set(x - r, y - r, x + r, y + r);
            c.drawArc(rect, (float) Math.toDegrees(angle) - 35, 70, false, paint);
        }
    }

    private void moldAndCracks() {
        for (int i = 0; i < MOLD_SPOTS.length; i++) {
            float size = ease(clamp(q[MOLD] * 1.75f - i * .085f, 0, 1));
            if (size <= 0) continue;
            float x = MOLD_SPOTS[i][0], y = MOLD_SPOTS[i][1], r = MOLD_SPOTS[i][2] * size;
            path.reset();
            for (int j = 0; j < 22; j++) {
                float a = j / 22f * TAU, l = r * (1.1f + .18f * sin(j * 5 + i) + .1f * sin(j));
                path.moveTo(x + cos(a) * r * .7f, y + sin(a) * r * .7f);
                path.lineTo(x + cos(a) * l, y + sin(a) * l);
            }
            strokePath(1.4f, rgb(LIGHT, .55f, 0));
            oval(x, y, r, r * .92f, rgb(DARK, .62f, 0));
            oval(x - r * .2f, y - r * .22f, r * .6f, r * .5f, argb(.75f, i % 3 == 0 ? 0x8C9848 : 0x5C7028));
            for (int j = 0; j < 3; j++) {
                float a = i + j * 2.1f;
                oval(x + cos(a) * r * 1.6f, y + sin(a) * r * 1.45f, r * .16f, r * .16f, rgb(DARK, .6f, 0));
            }
        }
        for (int i = 0; i < CRACKS.length; i++) {
            float shown = clamp(q[CRACK] * 1.5f - i * .07f, 0, 1);
            if (shown <= 0) continue;
            float[] p = CRACKS[i];
            float left = 0;
            for (int j = 2; j < p.length; j += 2) left += Math.hypot(p[j] - p[j - 2], p[j + 1] - p[j - 1]);
            left *= shown;
            path.reset();
            path.moveTo(p[0], p[1]);
            for (int j = 2; j < p.length && left > 0; j += 2) {
                float length = (float) Math.hypot(p[j] - p[j - 2], p[j + 1] - p[j - 1]), part = Math.min(1, left / length);
                path.lineTo(mix(p[j - 2], p[j], part), mix(p[j - 1], p[j + 1], part));
                left -= length;
            }
            c.save();
            c.translate(1, 1.1f);
            strokePath(2.2f, rgb(LIGHT, .6f, .1f));
            c.restore();
            strokePath(2.3f, rgb(DARK, 1, -.35f));
        }
    }

    private float gooY(int i, float k) {
        return (26 + Math.abs(GOO[i][0] - 78) * .32f) * k + GOO[i][1] * k;
    }

    private void slimeCap(float k) {
        for (int pass = 0; pass < 2; pass++) {
            float extra = pass == 0 ? 3 : 0, py = 52 * k + 6;
            path.reset();
            path.moveTo(10, 0);
            path.lineTo(10, 40 * k);
            path.lineTo(22, py);
            for (int i = 0; i < GOO.length; i++) {
                float x = GOO[i][0], l = GOO[i][1] * k, y = gooY(i, k) + extra;
                path.cubicTo(x - 5, py - 6 * k, x - 5.2f, y, x, y);
                path.cubicTo(x + 5.2f, y, x + 5, y - l * .75f, x + 6.5f, y - l * .8f);
                py = y - l * .8f;
            }
            path.lineTo(136, 0);
            path.close();
            fill(path, pass == 0 ? rgb(DARK, .8f, 0) : slime(1));
        }
        for (int i = 0; i < GOO.length; i++) oval(GOO[i][0] - 1.6f, gooY(i, k) - 5 * k, 1.1f, 3.2f * k, argb(.75f, 0xF4FABE));
    }

    private void woundEdge(float extra) {
        path.reset();
        for (int i = 0; i < 40; i++) {
            float a = i / 40f * TAU, l = 22 + 3 * sin(a * 5 + 1) + 1.6f * sin(a * 9) + extra;
            if (i == 0) path.moveTo(cos(a) * l, sin(a) * l * 1.08f);
            else path.lineTo(cos(a) * l, sin(a) * l * 1.08f);
        }
        path.close();
    }

    private void wound(float k) {
        c.save();
        c.translate(147, 58);
        c.scale(k, k);
        woundEdge(3.5f);
        fill(path, rgb(DARK, 1, -.3f));
        c.save();
        woundEdge(0);
        fill(path, 0xFFB4665C);
        c.clipPath(path);
        for (float[] f : FLESH) {
            oval(f[0], f[1], f[2] + 1.1f, f[2] + 1.1f, 0xFF7C3A38);
            oval(f[0], f[1], f[2] - 1.1f, f[2] - 1.1f, 0xFFC97C6E);
            oval(f[0] - f[2] * .3f, f[1] - f[2] * .35f, f[2] * .35f, f[2] * .25f, argb(.5f, 0xFFCDBE));
        }
        c.restore();
        c.restore();
    }

    /** A fold that is thick in the middle and thin at both ends. */
    private static Path taperedFold(float[] f) {
        Path line = new Path();
        line.moveTo(f[1], f[2]);
        for (int i = 3; i + 5 < f.length; i += 6) line.cubicTo(f[i], f[i + 1], f[i + 2], f[i + 3], f[i + 4], f[i + 5]);
        PathMeasure measure = new PathMeasure(line, false);
        final int steps = 18;
        float[] at = new float[2], direction = new float[2], back = new float[(steps + 1) * 2];
        Path shape = new Path();
        for (int i = 0; i <= steps; i++) {
            measure.getPosTan(measure.getLength() * i / steps, at, direction);
            float half = f[0] / 2 * (.22f + .78f * (float) Math.pow(Math.max(0, Math.sin(Math.PI * i / steps)), .7));
            float x = at[0] - direction[1] * half, y = at[1] + direction[0] * half;
            if (i == 0) shape.moveTo(x, y);
            else shape.lineTo(x, y);
            back[i * 2] = at[0] + direction[1] * half;
            back[i * 2 + 1] = at[1] - direction[0] * half;
        }
        for (int i = steps; i >= 0; i--) shape.lineTo(back[i * 2], back[i * 2 + 1]);
        shape.close();
        return shape;
    }

    // ---------------------------------------------------------------- one frame

    /** What is going on in the frame being drawn. */
    static final class Frame {
        /** Seconds since the brain appeared. */
        float time;
        /** The same, but passing slower the more rotten the brain is. */
        float slowTime;
        /** Extra squash from a poke, a new scroll or a new stage. */
        float squash;
        /** 1 to 0 while the brain changes stage. */
        float burst;
        /** Where it looks, -1 to 1 each way. Only used when {@code looking}. */
        float lookX, lookY;
        boolean looking;
        boolean angry;
        /** Leaves out what is too small to see, such as bugs, when the brain is tiny. */
        boolean simple;
        /** 0 to 1 while a new body fades in over the old one. */
        float fade = 1;
    }

    void drawFrame(@NonNull Canvas canvas, float size, @NonNull Frame f, @NonNull Bitmap body, @Nullable Bitmap oldBody) {
        c = canvas;
        float t = f.time, tt = f.slowTime, melt = q[MELT];
        boolean angry = f.angry, simple = f.simple;
        c.save();
        c.scale(size / 200, size / 200);
        if (simple) c.translate(2, 6);
        else c.translate(9, 16);
        c.scale(simple ? .98f : FILL, simple ? .98f : FILL);

        float beat = sin(TAU * tt / 2.6f), fresh = angry ? 0 : clamp(1 - decay, 0, 1);
        float hop = burstOf(t, 5, .7f);
        hop = hop > 0 ? sin((float) Math.PI * hop) * fresh : 0;
        float shiver = t % 4.5f > 4 ? sin(t * 55) * clamp(decay - 6, 0, 1) * 1.3f : 0;
        float no = angry ? burstOf(t, 2.8f, .8f) : 0;
        no = no > 0 ? sin(no * (float) Math.PI * 5) * (1 - no) : 0;
        float squash = .02f * beat * (angry ? 1.6f : 1) + f.squash - hop * .03f;

        drawGlow(angry, .85f + .15f * beat);
        if (!simple) {
            oval(100, 184, mix(52, 30, hop / 2) + melt * 20, 5, 0x47000000);
            drawPuddles(t, melt);
        }

        c.save();
        c.translate(100 + shiver, mix(170, 189, melt) - hop * 12);
        c.rotate(sin(TAU * tt / 5.2f) * mix(1.6f, 2.6f, clamp(decay / 6, 0, 1)) * (1 - melt) + no * 7);
        c.scale((1 + squash) * (1 + melt * .1f), (1 - squash) * (1 - melt * .27f));
        c.translate(-100, -170);
        if (q[SHROOM] > .02f) drawMushrooms(t);
        drawBentBody(tt, body, oldBody, f.fade);
        if (q[SLIME] > .3f) drawRunningSlime(t);
        if (q[BUBBLE] > .02f) drawBubbles(t);
        if (!simple && q[WORM] > .3f) drawWorm(t);
        drawFace(f, t, tt, melt);
        if (!simple && !angry) {
            float wet = clamp(1.4f - Math.abs(decay - 1.8f), 0, 1);
            if (wet > .05f) drawTear(t, wet);
            if (q[CHIP] > .02f) drawChips(t);
        }
        if (q[DRIP] > .01f) drawDrips(t);
        if (!simple && q[BUGS] > .01f) {
            drawBeetle(t, 0, .8f * q[BUGS]);
            drawBeetle(t, 1, .7f * q[BUGS]);
        }
        c.restore();

        if (melt > .2f) drawMeltedFront(t, melt);
        if (!simple) drawAir(t, angry);
        if (angry) drawAngrySteam(t);
        if (f.burst > 0) drawBurst(f.burst);
        if (fresh > .02f || angry) drawSparkles(t, fresh, angry);
        c.restore();
    }

    /** Pink glow while the brain is healthy. There is none once it turns green: green light looks muddy on the app's reds. */
    private void drawGlow(boolean angry, float strength) {
        float health = clamp(1 - decay * .4f, 0, 1);
        if (!angry && health == 0) return;
        int key = angry ? 999 : Math.round(decay * 5);
        if (key != glowKey) {
            glowKey = key;
            int color = angry ? 0xFF4646 : 0xFF7680;
            float alpha = .33f * (angry ? .42f : health);
            glowPaint.setShader(new RadialGradient(100, 95, 100,
                    new int[]{argb(alpha, color), argb(alpha, color), argb(alpha * .6f, color), color & 0xFFFFFF},
                    new float[]{0, .2f, .64f, 1}, Shader.TileMode.CLAMP));
        }
        glowPaint.setAlpha((int) (255 * strength));
        c.drawCircle(100, 95, 100, glowPaint);
    }

    private void drawPuddles(float t, float melt) {
        if (q[DRIP] > .01f) {
            float k = ease(q[DRIP]);
            oval(76 + sin(t * .7f), 186, (30 + sin(t * .9f) * 1.2f) * k, 5 * k, slime(1));
            oval(92, 187.4f, (17 + sin(t * .8f + 2) * 1.5f) * k, 4 * k, slime(1));
            oval(68, 184.5f, 12 * k, 1.3f * k, argb(.45f, 0xE6F096));
            oval(143, 187, (13 + sin(t + 1)) * k, 3.4f * k, slime(1));
        }
        if (melt > .2f) {
            float spread = (float) Math.sqrt(ease((melt - .2f) / .8f));
            oval(100, 180, (89 + sin(t * .8f) * 1.5f) * spread, 15 * spread, rgb(DARK, 1, 0));
            oval(100, 179, (86 + sin(t * .8f) * 1.5f) * spread, 12.5f * spread, slime(1));
        }
    }

    private void drawMushrooms(float t) {
        for (int i = 0; i < SHROOMS.length; i++) {
            float[] s = SHROOMS[i];
            float k = ease(clamp(q[SHROOM] * 1.45f - s[4], 0, 1)) * s[3];
            if (k <= .02f) continue;
            c.save();
            c.translate(s[0], s[1]);
            c.rotate(s[2] + sin(t * 1.6f + i * 2) * 4);
            c.scale(k, k * (1 + .05f * sin(t * 2.4f + i)));
            line(-1, 5, 0, -19, 11, rgb(DARK, 1, 0));
            line(-1, 5, 0, -19, 7, 0xFFD9CFA6);
            path.rewind();
            path.moveTo(-15, -17);
            path.cubicTo(-14, -37, 14, -37, 15, -17);
            path.quadTo(0, -11, -15, -17);
            path.close();
            strokePath(4.5f, rgb(DARK, 1, 0));
            fill(path, i % 2 == 0 ? 0xFFC0563F : 0xFFA65A8E);
            oval(-5, -25, 3.2f, 2.5f, 0xFFF3E6C2);
            oval(5, -22, 2.4f, 1.8f, 0xFFF3E6C2);
            oval(2, -29, 1.7f, 1.3f, 0xFFF3E6C2);
            c.restore();
        }
    }

    /** Bends the finished body like jelly. This is one cheap call, however detailed the body is. */
    private void drawBentBody(float tt, Bitmap body, @Nullable Bitmap oldBody, float fade) {
        int i = 0;
        for (int row = 0; row <= MESH; row++) {
            float y = row * 200f / MESH;
            float stem = y > 134 ? (y - 134) / 33f * sin(TAU * tt / 3.1f) * 2.5f * (1 - q[MELT]) : 0;
            for (int column = 0; column <= MESH; column++) {
                float x = column * 200f / MESH;
                mesh[i++] = x + sin(tt * 1.7f + row * 1.1f + column * .5f) * .9f + stem;
                mesh[i++] = y + cos(tt * 1.4f + column * 1.2f + row * .4f) * .9f;
            }
        }
        if (oldBody != null && fade < 1) {
            bitmapPaint.setAlpha(255);
            c.drawBitmapMesh(oldBody, MESH, MESH, mesh, 0, null, 0, bitmapPaint);
        }
        bitmapPaint.setAlpha((int) (255 * clamp(fade, 0, 1)));
        c.drawBitmapMesh(body, MESH, MESH, mesh, 0, null, 0, bitmapPaint);
    }

    /** Beads that slide down the slime on the crown. */
    private void drawRunningSlime(float t) {
        float k = ease(q[SLIME]);
        for (int i = 1; i < GOO.length; i += 3) {
            float y = gooY(i, k), stretch = 5 + 5 * sin(t * .9f + i * 1.7f);
            line(GOO[i][0], y - 5, GOO[i][0], y - 3 + stretch, 6.4f, slime(1));
            oval(GOO[i][0] - 1.2f, y - 3 + stretch, .9f, 2, argb(.75f, 0xF4FABE));
        }
    }

    private void drawBubbles(float t) {
        for (int i = 0; i < BUBBLES.length; i++) {
            float x = BUBBLES[i][0], y = BUBBLES[i][1], r = BUBBLES[i][2], p = (t / 2.6f + i * .23f) % 1;
            if (p < .82f) {
                float size = r * ease(p / .82f) * q[BUBBLE];
                if (size < .3f) continue;
                oval(x, y, size + .7f, size + .7f, rgb(DARK, .8f, 0));
                oval(x, y, size, size, slime(1));
                oval(x - size * .3f, y - size * .35f, size * .28f, size * .2f, argb(.85f, 0xF5FABE));
            } else if (q[BUBBLE] > .1f) {
                float z = (p - .82f) / .18f;
                for (int j = 0; j < 7; j++) {
                    float a = j / 7f * TAU;
                    lines[j * 4] = x + cos(a) * r * (.7f + z);
                    lines[j * 4 + 1] = y + sin(a) * r * (.7f + z);
                    lines[j * 4 + 2] = x + cos(a) * r * (1 + z);
                    lines[j * 4 + 3] = y + sin(a) * r * (1 + z);
                }
                stroke(1.6f, slime((1 - z) * q[BUBBLE]));
                c.drawLines(lines, 0, 28, paint);
            }
        }
    }

    private void drawWorm(float t) {
        float p = (t % 6) / 6, up = ease(clamp(p * 5, 0, 1)) * ease(clamp((.82f - p) * 7, 0, 1)) * q[WORM];
        if (up <= .03f) return;
        float x = 113, y = 134, height = 25 * up, bend = sin(t * 2.2f) * 7 * up;
        path.rewind();
        path.moveTo(x, y);
        path.cubicTo(x + bend * .2f, y - height * .4f, x + bend * 1.4f, y - height * .6f, x + bend, y - height);
        strokePath(11 * Math.min(1, up * 2), 0xFF5B2233);
        strokePath(8 * Math.min(1, up * 2), 0xFFE58C93);
        for (int i = 1; i < 5; i++) {
            float z = i / 5f;
            oval(x + bend * z * z * 1.1f, y - height * z * .95f + 2, 3.4f * Math.min(1, up * 2), .8f, 0x80782D3E);
        }
        if (up < .4f) return;
        for (int side = -1; side < 2; side += 2) {
            oval(x + bend + side * 2.4f, y - height - .6f, 1.9f, 2.2f, 0xFFFFFFFF);
            oval(x + bend + side * 2.4f + sin(t) * .6f, y - height - .4f, 1, 1.2f, 0xFF1A0A0D);
        }
    }

    private void drawFace(Frame f, float t, float tt, float melt) {
        boolean angry = f.angry;
        float yawn = angry ? 0 : burstOf(t, 7, 2);
        yawn = yawn > 0 ? sin((float) Math.PI * yawn) * clamp(1 - Math.abs(decay - 1.2f) * 1.3f, 0, 1) : 0;
        float blink = ((t + .6f) % 3.7f) / .2f;
        blink = blink < 1 ? sin((float) Math.PI * blink) : 0;
        float twitch = decay > 6.5f && t % 2.9f < .5f ? .25f * Math.abs(sin(t * 22)) : 0;
        float lookX = f.looking ? f.lookX * 3.4f : sin(t * .9f) * sin(t * .37f) * 3.2f;
        float lookY = f.looking ? f.lookY * 2.4f : cos(t * .7f) * 1.2f + (1 - q[SHINE]) * 1.2f;
        float eyeY = 88 + melt * 6, fallen = angry ? 0 : ease(q[EYE_OUT]);
        float bigger = (1 + f.burst * .16f) * (f.simple ? 1.12f : 1);

        for (int side = -1; side < 2; side += 2) {
            float x = 83 + side * 25, r = 14.4f * q[EYE] * bigger, rx = r * .94f;
            if (q[BLUSH] > .02f) oval(x + side * 8, eyeY + 18, 8.5f, 5, argb(q[BLUSH] * .55f, angry ? 0xFF466E : 0xFF786E));
            if (decay > 5.3f) oval(x, eyeY + 7, r + 3, r * .8f, rgb(DARK, .4f * clamp(decay - 5.3f, 0, 1), 0));
            if (side > 0 && fallen > .5f) { // An empty socket
                oval(x, eyeY, r + 1.5f, r * .86f, rgb(DARK, 1, -.25f));
                oval(x, eyeY + 1.5f, r * .86f, r * .68f, 0xFF1A0709);
                oval(x + 2, eyeY + 5, r * .5f, r * .24f, 0x8C963C3C);
                continue;
            }
            float lid = Math.max(clamp((angry ? 0 : q[LID]) + twitch + yawn * .6f, 0, 1), blink);
            float tilt = angry ? 0 : q[BROW] * 11 * (1 - blink) * side;
            oval(x, eyeY, rx, r, 0xFF22070B);
            if (lid < .97f) {
                oval(x + lookX * .4f, eyeY + r * .56f, r * .54f, r * .38f, decay < 3 ? 0xCCB03442 : 0x99707C32);
                oval(x + lookX * .8f, eyeY + lookY * .8f, r * .48f, r * .54f, 0xFF120305);
                float gloss = clamp(q[SHINE] * 1.5f, 0, 1);
                oval(x - r * .24f + lookX, eyeY - r * .32f + lookY, r * .32f, r * .35f, argb(gloss, 0xFFFFFF));
                oval(x + r * .32f + lookX * .8f, eyeY + r * .34f + lookY * .8f, r * .13f, r * .13f, argb(gloss, 0xFFFFFF));
            }
            if (lid > .01f) { // The lid is a slice cut off the top of the eye, so nothing needs clipping
                float half = (float) Math.acos(clamp(1 - 2 * lid, -1, 1)), degrees = (float) Math.toDegrees(half);
                rect.set(x - rx - .7f, eyeY - r - .7f, x + rx + .7f, eyeY + r + .7f);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(rgb(LIGHT, 1, -.06f));
                c.drawArc(rect, -90 + tilt - degrees, degrees * 2, false, paint);
                float a = (float) Math.toRadians(-90 + tilt - degrees), b = (float) Math.toRadians(-90 + tilt + degrees);
                line(x + cos(a) * rx * .97f, eyeY + sin(a) * r * .97f, x + cos(b) * rx * .97f, eyeY + sin(b) * r * .97f, 2.8f, rgb(DARK, 1, 0));
                if (lid > .8f) { // Closed: a soft curved lash line
                    path.rewind();
                    path.moveTo(x - rx * .9f, eyeY + r * .3f);
                    path.quadTo(x, eyeY + r * .8f, x + rx * .9f, eyeY + r * .3f);
                    strokePath(3, rgb(DARK, clamp((lid - .8f) * 6, 0, 1), 0));
                }
            }
            if (angry) {
                line(x + side * 15, eyeY - 20, x - side * 11, eyeY - 9 + sin(t * 7) * .6f, 5.5f, 0xFF3A0A14);
            } else if (q[BROW] > .05f) {
                float lift = sin(tt * 1.6f) * .9f;
                path.rewind();
                path.moveTo(x - side * 8, eyeY - r - 9 + lift);
                path.quadTo(x + side * 3, eyeY - r - 8 + lift, x + side * 9, eyeY - r - 2 + lift);
                strokePath(4.6f, rgb(DARK, q[BROW], 0));
            }
        }
        drawMouth(t, eyeY, yawn, angry);
        if (fallen > .5f && melt < .6f && !f.simple) {
            float k = (fallen - .5f) * 2 * clamp((.6f - melt) * 4, 0, 1), swing = sin(t * 1.9f) * .3f, length = 30 * k;
            float x = 109 + sin(swing) * length, y = eyeY + 3 + cos(swing) * length;
            path.rewind();
            path.moveTo(109, eyeY + 3);
            path.quadTo(109 + sin(swing * .4f) * length * .6f, eyeY + length * .6f, x, y - 5);
            strokePath(5.4f, 0xFF3A1518);
            strokePath(3, 0xFFC2605C);
            drawEyeball(x, y, 8.6f * k, TAU / 4 - swing);
        }
    }

    private void drawMouth(float t, float eyeY, float yawn, boolean angry) {
        float mood = angry ? -1 : q[MOUTH];
        float open = angry ? 0 : clamp(q[OPEN] * (decay > 6 ? .72f + .28f * sin(t * 1.5f) : .88f + .12f * sin(t * 2.2f)) + yawn * .9f, 0, 1);
        float half = mix(mood > 0 ? 12 : 10.5f, 8.5f, yawn), y = eyeY + mix(20, 14, clamp(mood, 0, 1));
        float up = mood > 0 ? mood * 3.5f : mood * 13 - open * 3;
        float down = mood > 0 ? up + open * 21 + (1 - open) * 5 : up + open * (decay > 6 ? 22 : 26);
        float wobble = mood < 0 ? sin(t * 5) * .5f * clamp(2 - Math.abs(decay - 2), 0, 1) : 0, corner = mood > 0 ? .95f : .55f;
        path.rewind();
        path.moveTo(83 - half, y);
        path.cubicTo(83 - half * .5f + wobble, y + up * .78f, 83 + half * .5f + wobble, y + up * .78f, 83 + half, y);
        path.cubicTo(83 + half * corner, y + down * .78f, 83 - half * corner, y + down * .78f, 83 - half, y);
        path.close();
        if (open > .04f) {
            fill(path, 0xFF3A0A14);
            float middle = y + (up + down) * .29f, gap = (down - up) * .58f;
            if (gap > 5) oval(83, middle + gap * .27f, 5.4f, gap * .2f, decay > 5 ? 0xFF6D7A33 : 0xFFFF6D7C);
        }
        strokePath(3.2f, decay > 5 ? rgb(DARK, 1, -.4f) : 0xFF4A0D1B);
        if (open > .3f && decay > 5.5f) { // Two crooked teeth
            line(79, y + up * .58f + 1.5f, 79, y + up * .58f + 4, 3.4f, 0xFFD8CF92);
            line(87, y + up * .58f + 1.5f, 87, y + up * .58f + 3, 3, 0xFFD8CF92);
        } else if (open > .4f && mood > .5f) {
            path.rewind();
            path.moveTo(74.5f, y + 1.9f);
            path.quadTo(83, y + up + 1.2f, 91.5f, y + 1.9f);
            path.lineTo(90, y + up + 3);
            path.quadTo(83, y + up + 4.4f, 76, y + up + 3);
            path.close();
            fill(path, 0xFFFFFFFF);
        }
    }

    private void drawEyeball(float x, float y, float r, float direction) {
        oval(x, y, r + 1.6f, r + 1.6f, 0xFF3A1518);
        oval(x, y, r, r, 0xFFF1EBCB);
        for (int i = 0; i < 4; i++) {
            float a = direction + 2.2f + i * .6f;
            lines[i * 4] = x + cos(a) * r * .95f;
            lines[i * 4 + 1] = y + sin(a) * r * .95f;
            lines[i * 4 + 2] = x + cos(a + .15f) * r * .6f;
            lines[i * 4 + 3] = y + sin(a + .15f) * r * .6f;
        }
        stroke(.9f, 0xFFC2514E);
        c.drawLines(lines, 0, 16, paint);
        oval(x + cos(direction) * r * .35f, y + sin(direction) * r * .35f, r * .52f, r * .52f, 0xFF7E8C2E);
        oval(x + cos(direction) * r * .4f, y + sin(direction) * r * .4f, r * .27f, r * .27f, 0xFF120305);
        oval(x - r * .35f, y - r * .4f, r * .22f, r * .16f, 0xFFFFFFFF);
    }

    private void drawTear(float t, float wet) {
        float p = (t % 3.4f) / 3.4f, y = mix(100, 128, p * p), alpha = wet * clamp(p * 6, 0, 1) * clamp((1 - p) * 5, 0, 1);
        path.rewind();
        path.moveTo(47, y - 6);
        path.quadTo(53, y + 3, 47, y + 4);
        path.quadTo(41, y + 3, 47, y - 6);
        fill(path, argb(alpha, 0x9ED8FF));
        oval(45.8f, y + .5f, 1, 1.6f, argb(alpha, 0xFFFFFF));
    }

    private void drawChips(float t) {
        for (int i = 0; i < 3; i++) {
            float z = (t / 2.8f + i * .35f) % 1 / .75f;
            if (z >= 1) continue;
            float alpha = q[CHIP] * clamp((1 - z) * 5, 0, 1);
            c.save();
            c.translate((i == 0 ? 118 : i == 1 ? 150 : 47) + (i - 1) * z * -14, (i == 0 ? 54 : i == 1 ? 72 : 78) + z * z * 108);
            c.rotate((z * 7 + i) * 57);
            path.rewind();
            path.moveTo(-5.6f, 2.2f);
            path.lineTo(-1.4f, -4.8f);
            path.lineTo(6.2f, -.5f);
            path.lineTo(.6f, 4.6f);
            path.close();
            strokePath(3, rgb(DARK, alpha, -.2f));
            fill(path, rgb(BASE, alpha, .12f));
            c.restore();
        }
    }

    private void drawDrips(float t) {
        float k = ease(q[DRIP]);
        for (float[] d : DRIPS) {
            float x = d[0], y = d[1], w = d[2] * k, p = (t / 3.4f + d[3]) % 1;
            float length = (p < .6f ? mix(7, 22, ease(p / .6f)) : mix(8, 7, (p - .6f) / .4f)) * k;
            path.rewind();
            path.moveTo(x - w * 1.9f, y - 7);
            path.quadTo(x - w * .6f, y - 4, x - w * .55f, y + length * .45f);
            path.quadTo(x - w * 1.15f, y + length, x, y + length + w * .4f);
            path.quadTo(x + w * 1.15f, y + length, x + w * .55f, y + length * .45f);
            path.quadTo(x + w * .6f, y - 4, x + w * 1.9f, y - 7);
            path.quadTo(x + w * 1.2f, y - 14, x, y - 11);
            path.quadTo(x - w * 1.2f, y - 14, x - w * 1.9f, y - 7);
            path.close();
            strokePath(2.4f, rgb(DARK, .8f, 0));
            fill(path, slime(1));
            oval(x - w * .25f, y + length * .75f, w * .18f, w * .5f, argb(.7f, 0xF0F8AA));
            if (p >= .6f && p < .84f) {
                float z = (p - .6f) / .24f;
                oval(x, mix(y + 20, 185, z * z), w * .62f, w * (.75f + z * .5f), slime(1));
            } else if (p >= .84f) {
                float z = (p - .84f) / .16f;
                stroke(1.4f, argb(1 - z, 0xE1EE82));
                rect.set(x - w * (1 + z * 3), 185 - w * .35f * (1 + z * 2), x + w * (1 + z * 3), 185 + w * .35f * (1 + z * 2));
                c.drawOval(rect, paint);
            }
        }
    }

    private float beetleX(int which, float u) {
        return which == 0 ? 92 + 46 * sin(u * .45f) : 150 + 15 * sin(u * .8f);
    }

    private float beetleY(int which, float u) {
        return which == 0 ? 24 + (float) Math.pow(Math.abs(sin(u * .45f)), 2.2) * 22 : 100 + 18 * sin(u * 1.1f + 1);
    }

    private void drawBeetle(float t, int which, float scale) {
        float u = t + sin(t * 1.5f) * .6f + which * 3, x = beetleX(which, u), y = beetleY(which, u);
        c.save();
        c.translate(x, y);
        c.rotate((float) Math.toDegrees(Math.atan2(beetleY(which, u + .05f) - y, beetleX(which, u + .05f) - x)));
        c.scale(scale, scale);
        int i = 0;
        for (int side = -1; side < 2; side += 2) {
            for (int leg = -1; leg < 2; leg++) {
                float step = sin(t * 16 + leg * 2 + side) * 2.4f;
                float kneeX = leg * 6.5f + step, kneeY = side * 9;
                lines[i++] = leg * 5;
                lines[i++] = side * 4;
                lines[i++] = kneeX;
                lines[i++] = kneeY;
                lines[i++] = kneeX;
                lines[i++] = kneeY;
                lines[i++] = leg * 8 + step * 1.4f;
                lines[i++] = side * 12.5f;
            }
            lines[i++] = 12;
            lines[i++] = side * 2;
            lines[i++] = 18 + sin(t * 9 + side);
            lines[i++] = side * 6;
        }
        stroke(1.7f, 0xFF1D120A);
        c.drawLines(lines, 0, i, paint);
        oval(0, 0, 11.4f, 7.9f, 0xFF1D120A);
        oval(0, 0, 9.6f, 6.1f, 0xFF6B3F1C);
        oval(-2, -2.6f, 5, 1.6f, 0x73FFCD8C);
        line(-9.5f, 0, 7, 0, 1.3f, 0xFF1D120A);
        oval(10, 0, 4, 4.4f, 0xFF2A190D);
        c.restore();
    }

    private void drawMeltedFront(float t, float melt) {
        float k = ease((melt - .2f) / .8f), spread = (float) Math.sqrt(k);
        c.save();
        c.scale(spread, spread, 100, 186); // The puddle grows from the middle
        path.rewind();
        path.moveTo(16, 182);
        for (int i = 0; i <= 32; i++) {
            float z = i / 32f, edge = (float) Math.pow(Math.max(0, Math.sin(Math.PI * z)), .45);
            path.lineTo(mix(18, 182, z), 182 - k * edge * (13 + 4 * sin(z * 17 + t * .9f) + 3 * sin(z * 27 - t * .6f)));
        }
        path.quadTo(188, 185, 150, 188);
        path.quadTo(100, 194, 50, 188);
        path.close();
        fill(path, slime(1));
        oval(74, 176, 20, 2.2f, argb(.35f * k, 0xF0EC96));
        for (int i = 0; i < 3; i++) {
            float p = (t / 2.2f + i * .35f) % 1, r = 5.5f * k * (p < .85f ? ease(p / .85f) : 0), x = i == 0 ? 60 : i == 1 ? 104 : 128, y = 184 + i;
            if (r < .3f) continue;
            oval(x, y, r + .7f, r * .85f + .7f, rgb(DARK, .7f, 0));
            oval(x, y, r, r * .85f, 0xFFBAB44A);
            oval(x - r * .3f, y - r * .3f, r * .28f, r * .2f, 0xCCFFFFDC);
        }
        if (melt > .6f) { // The lost eye floats in the puddle
            float shown = (melt - .6f) / .4f, x = 150 + sin(t * .6f) * 5;
            drawEyeball(x, 176 + sin(t * 1.7f) * 1.4f, 8.4f * shown, -1.1f + sin(t * .8f) * .5f);
            oval(x, 183, 12 * shown, 3.4f * shown, slime(1));
        }
        c.restore();
    }

    private void wavyLine(float x, float top, float height, float waves, float shift, float width, int color) {
        path.rewind();
        for (int i = 0; i <= 10; i++) {
            float z = i / 10f, px = x + sin(z * waves + shift) * width * (.45f + z * .55f), py = top - z * height;
            if (i == 0) path.moveTo(px, py);
            else path.lineTo(px, py);
        }
        stroke(width > 5 ? 5 : 3.2f, color);
        c.drawPath(path, paint);
    }

    /** Everything that floats around the brain. */
    private void drawAir(float t, boolean angry) {
        if (angry) return;
        if (q[SLEEPY] > .02f) for (int i = 0; i < 3; i++) {
            float p = (t / 3.6f + i / 3f) % 1, s = (3.5f + p * 6.5f) / 2, x = 158 + p * 20 + sin(p * 9) * 3, y = 40 - p * 26;
            path.rewind();
            path.moveTo(x - s, y - s);
            path.lineTo(x + s, y - s);
            path.lineTo(x - s, y + s);
            path.lineTo(x + s, y + s);
            strokePath(2.6f, argb(q[SLEEPY] * sin((float) Math.PI * p), 0xFFE3DE));
        }
        if (q[STINK] > .02f) for (int i = 0; i < 3; i++) {
            float p = (t / 2.7f + i * .35f) % 1;
            wavyLine(i == 0 ? 40 : i == 1 ? 100 : 166, (i == 0 ? 46 : i == 1 ? 16 : 48) - p * 13, 17, 7, t * 3 + i * 3.1f, 4,
                    argb(q[STINK] * .8f * sin((float) Math.PI * p), 0xACCC54));
        }
        if (q[STEAM] > .02f) for (int i = 0; i < 2; i++) {
            float p = (t / 3 + i * .5f) % 1;
            wavyLine(74 + i * 54, 70 - p * 26, 32, 8, t * 2.4f + i * 3, 7, argb(q[STEAM] * .75f * sin((float) Math.PI * p), 0xE2E0CD));
        }
        if (q[SHROOM] > .02f) for (int i = 0; i < 6; i++) {
            float p = (t / 4.5f + i * .167f) % 1;
            int from = i % 3;
            oval((from == 0 ? 52 : from == 1 ? 66 : 180) + sin(p * 6 + i) * 9 + (from - 1) * p * 8,
                    (from == 0 ? 34 : from == 1 ? 18 : 52) - p * 30, 1.5f, 1.5f, argb(q[SHROOM] * .9f * sin((float) Math.PI * p), 0xF0E2A0));
        }
        if (q[FLY] > .02f) for (int i = 0; i < 3; i++) {
            float a = t * (1.7f + i * .35f) + i * 2.2f, x = 100 + cos(a) * (78 + 8 * sin(a * 2.3f)), y = 68 + sin(a * 1.6f) * 28 + i * 10;
            float wing = 2 * (.4f + Math.abs(sin(t * 38)));
            oval(x - 3, y - 3.4f, 4, wing, argb(q[FLY] * .75f, 0xE1E6E1));
            oval(x + 3, y - 3.4f, 4, wing, argb(q[FLY] * .75f, 0xE1E6E1));
            oval(x, y, 3.9f, 3, argb(q[FLY], 0x77775E));
            oval(x, y, 3.1f, 2.2f, argb(q[FLY], 0x17170F));
        }
    }

    private void drawAngrySteam(float t) {
        for (int i = 0; i < 3; i++) {
            float p = ((t + .9f) % 2.8f - i * .13f) / .9f;
            if (p <= 0 || p >= 1) continue;
            for (int side = -1; side < 2; side += 2)
                oval(100 + side * (76 + p * 13), 66 - p * 13 - i * 2, 3 + p * 5.5f, 3 + p * 5, argb(.8f * (1 - p), 0xFFEBEB));
        }
    }

    private void drawBurst(float burst) {
        float z = 1 - burst;
        stroke(6 * burst, decay < 2.5f ? argb(burst * .8f, 0xFFBEBE) : slime(burst * .8f));
        rect.set(18 - z * 22, 22 - z * 22, 182 + z * 22, 162 + z * 22);
        c.drawOval(rect, paint);
        for (int i = 0; i < 14; i++) {
            float a = i / 14f * TAU + .2f, l = 76 + z * (20 + i % 3 * 6), r = (3.6f + i % 3) * burst;
            oval(100 + cos(a) * l, 92 + sin(a) * l * .92f + z * z * 14, r, r, decay < 2.5f ? 0xFFFF9DA6 : slime(1));
        }
    }

    private void drawSparkles(float t, float fresh, boolean angry) {
        for (int i = 0; i < (angry ? 1 : 3); i++) {
            float x = i == 0 ? 58 : i == 1 ? 176 : 24, y = i == 0 ? 50 : i == 1 ? 38 : 40;
            float r = (i == 0 ? 11 : i == 1 ? 7 : 6) * (.72f + .28f * sin(t * 2.6f + i * 4)) * (angry ? 1 : fresh);
            path.rewind();
            for (int j = 0; j < 8; j++) {
                float a = j * TAU / 8 + sin(t + i * .4f) * .12f, l = j % 2 == 0 ? r : r * .27f;
                if (j == 0) path.moveTo(x + cos(a) * l, y + sin(a) * l);
                else path.lineTo(x + cos(a) * l, y + sin(a) * l);
            }
            path.close();
            fill(path, 0xFFFFF3D6);
        }
    }

    // ---------------------------------------------------------------- small helpers

    private void oval(float x, float y, float rx, float ry, int color) {
        if (rx <= 0 || ry <= 0) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        rect.set(x - rx, y - ry, x + rx, y + ry);
        c.drawOval(rect, paint);
    }

    private void line(float x1, float y1, float x2, float y2, float width, int color) {
        stroke(width, color);
        c.drawLine(x1, y1, x2, y2, paint);
    }

    private void stroke(float width, int color) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(color);
    }

    private void strokePath(float width, int color) {
        stroke(width, color);
        c.drawPath(path, paint);
    }

    private void fill(Path shape, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawPath(shape, paint);
    }

    /** @param shade above 0 mixes in white, below 0 mixes in black */
    private int rgb(int which, float alpha, float shade) {
        int color = colors[which];
        if (shade != 0) color = blend(color, shade > 0 ? 0xFFFFFF : 0, Math.abs(shade));
        return argb(alpha, color);
    }

    private int slime(float alpha) {
        return argb(alpha, blend(0xA0B62E, 0x8C842E, q[MELT]));
    }

    private static int argb(float alpha, int color) {
        return (int) (255 * clamp(alpha, 0, 1)) << 24 | color & 0xFFFFFF;
    }

    private static int blend(int a, int b, float k) {
        int red = (int) mix(a >> 16 & 255, b >> 16 & 255, k), green = (int) mix(a >> 8 & 255, b >> 8 & 255, k);
        return red << 16 | green << 8 | (int) mix(a & 255, b & 255, k);
    }

    /** @return 0 to 1 during the last {@code length} seconds of every {@code period}, otherwise 0 or less */
    private static float burstOf(float time, float period, float length) {
        return (time % period - (period - length)) / length;
    }

    private static float ease(float k) {
        k = clamp(k, 0, 1);
        return k * k * (3 - 2 * k);
    }

    private static float mix(float a, float b, float k) {
        return a + (b - a) * k;
    }

    private static float clamp(float v, float low, float high) {
        return Math.max(low, Math.min(high, v));
    }

    private static float sin(float v) {
        return (float) Math.sin(v);
    }

    private static float cos(float v) {
        return (float) Math.cos(v);
    }
}
