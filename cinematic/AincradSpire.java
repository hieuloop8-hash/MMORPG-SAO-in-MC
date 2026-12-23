package com.saofulldive.client.compat.cinematic;

import java.util.Arrays;
import java.util.Random;
import java.util.TreeSet;

import static com.saofulldive.client.compat.cinematic.GateCanvas.*;
import static java.lang.Math.*;

/** Lathed metal shell, suspended crags, rotating bridges and Ruby Palace in the preview's 1000-unit space. */
final class AincradSpire {
    private static final float BASE = 590, STEP = (BASE - 112) / AincradOrbit.FLOORS;
    private static final int[] PROFILE = {
            111,36,114,43,116,44,129,45,132,54,134,56,149,56,151,63,153,65,159,67,162,70,164,73,
            170,75,173,78,183,83,188,82,191,87,200,91,207,94,214,96,219,96,223,94,229,96,239,97,241,105,
            244,110,257,114,261,113,264,120,272,125,278,128,284,130,297,133,303,133,305,140,320,140,322,138,
            331,142,335,155,344,159,351,158,358,154,366,156,376,158,382,157,387,155,390,161,394,168,413,171,
            417,168,423,167,429,174,434,177,444,179,453,178,457,183,465,186,469,186,473,184,482,189,487,187,
            490,191,496,192,504,191,507,198,519,198,524,193,529,193,536,199,540,201,545,199,553,200,557,202,
            560,201,565,204,569,205,574,201,579,201,581,207,590,207,594,236,627,289,631,297,636,297,639,289,
            652,279,661,264,668,235,670,204
    };
    private static final int COLUMNS = 20;
    private record Vertex(float x, float y, float u, float v, int color) {
        void emit(GateCanvas c, float cx, float top, float scale, float offset) {
            c.vertex(cx + scale * x, top + scale * y, u + offset, v, color);
        }
    }
    private static final Vertex[][] SHELL = buildShell();

    static float height(int n) { return BASE - (n - .5f) * STEP; }
    static float radius(float h) {
        for (int i = 2; i < PROFILE.length; i += 2) {
            if (h <= PROFILE[i]) return PROFILE[i - 1] + (PROFILE[i + 1] - PROFILE[i - 1])
                    * clamp((h - PROFILE[i - 2]) / (PROFILE[i] - PROFILE[i - 2]), 0f, 1f);
        }
        return 204;
    }

    static int pick(float dx, float dy, float size) {
        float x = dx * 1000 / size, y = dy * 1000 / size + 500;
        if (y < 109 || y > BASE + 12) return 0;
        float r = radius(y);
        for (int k = 0; k < 3; k++) {
            float h = y - .035f * (float) sqrt(max(0, r * r - x * x));
            r = radius(h);
        }
        float n = (BASE - y + .035f * (float) sqrt(max(0, r * r - x * x))) / STEP;
        return abs(x) > r + 3 || n < 0 || n >= 100 ? 0 : (int) n + 1;
    }

    private static Vertex[][] buildShell() {
        // Preserve each fixed floor boundary as well as the wider architectural setbacks.
        TreeSet<Float> heights = new TreeSet<>();
        for (int i = 0; i < PROFILE.length; i += 2) heights.add((float) PROFILE[i]);
        for (int i = 0; i <= 100; i++) heights.add(BASE - i * STEP);
        Vertex[][] rows = new Vertex[heights.size()][COLUMNS + 1];
        int row = 0;
        for (float y : heights) {
            float r = radius(y);
            double slope = clamp((radius(y + 1) - radius(y - 1)) * .45, -1, 1);
            for (int j = 0; j <= COLUMNS; j++) {
                double a = PI * (j / (double) COLUMNS - .5), f = sin(a), z = cos(a);
                double light = .345 + .58 * clamp(.39 + .6 * f + .12 * z, 0, 1) + .12 * pow(abs(f), 8);
                double shine = exp(-pow((a - .46 - .09 * sin(y * .038)) / .29, 2)) * .48;
                double k = clamp((light + shine + slope * .155) / 1.38, .12, 1);
                int color = rgb((int) (255 * k + shine * 63), (int) (255 * k + shine * 29), (int) (255 * k));
                rows[row][j] = new Vertex((float) (r * f), (float) (y + z * r * .035),
                        (float) j / COLUMNS, (y - 110) / 565, color);
            }
            row++;
        }
        return rows;
    }

    private static int rgb(int r, int g, int b) { return 0xff000000 | min(255,r) << 16 | min(255,g) << 8 | min(255,b); }
    private static final int CRAGS = 78, SIDES = 6;
    private static final float[] RX = new float[CRAGS], RZ = new float[CRAGS], RH = new float[CRAGS],
            RW = new float[CRAGS], RY = new float[CRAGS];
    private final long[] order = new long[CRAGS];
    private final float[] screenX = new float[CRAGS], depth = new float[CRAGS];
    static {
        Random r = new Random(3467);
        for (int i = 0; i < CRAGS; i++) {
            boolean outer = i < 51;
            double a = i * 2.39996;
            float radius = outer ? 155 + 38 * r.nextFloat() : 88 * r.nextFloat();
            RX[i] = (float) sin(a) * radius;
            RZ[i] = (float) cos(a) * radius;
            RH[i] = outer ? 90 + r.nextFloat() * 155 : 180 + r.nextFloat() * 114;
            RY[i] = outer ? 639 : 678;
            RW[i] = outer ? 23 + r.nextFloat() * 16 : 33 + r.nextFloat() * 31;
        }
        RX[CRAGS - 1] = 12;
        RZ[CRAGS - 1] = -10;
        RH[CRAGS - 1] = 316;
    }

    void draw(GateCanvas c, float x, float y, float size, double angle) {
        float s = size / 1000, top = y - size / 2;
        rim(c, x, top, s, angle, false);
        stone(c, x, top, s, angle);
        c.glow(x, top + 58*s, 57*s, 99*s, 0x88ff835b);
        for (int j = 0; j < 23; j++) {
            float dx = (float) sin(j * 2.4 + angle) * (j < 16 ? 33 : 18);
            pillar(c, x + s * dx, top + 116*s, 4*s, s * (17 + j % 5 * 6 + (j < 16 ? 0 : 27)), true);
        }
        pillar(c, x, top + 111*s, 6*s, 109*s, true);
        pillar(c, x + 8*s, top + 110*s, 4*s, 74*s, true);
        for (int j = 0; j < 4; j++) {
            float w = (21 + j * 5) * s;
            c.box(x - w, top + (80 + j * 8)*s, w*2, 9*s, 0xff93495a);
            c.box(x - w, top + (80 + j * 8)*s, w*2, 1.7f*s, 0xffff9967);
        }
        c.use(STEEL);
        float offset = (float) (.5 - angle / PI % 1);
        for (int i = 1; i < SHELL.length; i++) {
            Vertex[] a = SHELL[i - 1], b = SHELL[i];
            for (int j = 0; j < COLUMNS; j++) {
                a[j].emit(c, x, top, s, offset);
                a[j + 1].emit(c, x, top, s, offset);
                b[j + 1].emit(c, x, top, s, offset);
                b[j].emit(c, x, top, s, offset);
            }
        }
        c.glow(x + 72*s, top + 254*s, 37*s, 37*s, 0xdcffcf99);
        c.glow(x + 72*s, top + 254*s, 88*s, 3*s, 0xdffff2cc);
        c.glow(x + 82*s, top + 480*s, 46*s, 11*s, 0xaafff3d4);
        rim(c, x, top, s, angle, true);
    }

    private void stone(GateCanvas c, float x, float y, float s, double yaw) {
        float a = (float) sin(yaw), b = (float) cos(yaw);
        for (int i = 0; i < CRAGS; i++) {
            depth[i] = b * RZ[i] - a * RX[i];
            screenX[i] = b * RX[i] + a * RZ[i];
            order[i] = ((long) (depth[i] * 1000) << 32) | i;
        }
        Arrays.sort(order);
        c.use(PANEL);
        for (long key : order) {
            int i = (int) key;
            float cx = x + s * screenX[i], cy = y + s * (RY[i] + depth[i] * .038f), w = s * RW[i], h = s * RH[i];
            float end = cx - screenX[i] * .23f * s;
            for (int j = 0; j < SIDES; j++) {
                float left = (2f * j / SIDES - 1) * w, right = left + 2*w/SIDES;
                int v = 8 + j * 5 + (i * 17 + j * 5) % 13;
                int col = rgb(v, v + 9, v + 25), tip = rgb(v / 2, v / 2 + 6, v / 2 + 17);
                c.point(cx + left, cy, tip);
                c.point(cx + right, cy, tip);
                c.point(cx + right * .76f, cy + h * .54f, col);
                c.point(cx + left * .76f, cy + h * .54f, col);
                c.point(cx + left * .76f, cy + h * .54f, col);
                c.point(cx + right * .76f, cy + h * .54f, col);
                c.point(end, cy + h, tip);
                c.point(end, cy + h, tip);
            }
        }
    }

    private static void pillar(GateCanvas c, float x, float y, float w, float h, boolean red) {
        int dark = red ? 0xff783b52 : 0xff66859f, light = red ? 0xffff9667 : 0xfffff3cf;
        c.use(PANEL);
        c.point(x - w, y, dark); c.point(x - w*.75f, y - h*.8f, dark);
        c.point(x + w*.75f, y - h*.8f, light); c.point(x + w, y, light);
        c.point(x - w*.75f, y - h*.8f, light); c.point(x, y - h, light);
        c.point(x, y - h, light); c.point(x + w*.75f, y - h*.8f, light);
    }

    private static void rim(GateCanvas c, float x, float y, float s, double yaw, boolean front) {
        int start = front ? 0 : 48;
        c.arc(x, y + 619*s, 490*s, 21*s, 7*s, 0xff1e3049, start, start+48);
        c.arc(x, y + 616*s, 491*s, 21*s, 3.6f*s, 0xffafc4d0, start, start+48);
        for (int j = 0; j < 16; j++) {
            double a = yaw + j * PI / 8;
            float dx = (float) sin(a), z = (float) cos(a);
            if (z >= 0 != front) continue;
            float px = x + dx * 491*s, py = y + (619 + 21*z)*s;
            if (!front || abs(dx) > .55f)
                c.line(px, py, x + dx * 285*s, y + (616 + z*11)*s, 6*s, 0xff607692);
            c.line(px, py, px, py + s*(48 + j%3*29), max(.38f, 2*s), 0xff233852);
            c.polygon(px, py + s*8, 7*s, 15*s, 4, 0xff1b2a49);
            pillar(c, px, py, 6*s, s*(65 + j%3*14), false);
        }
    }
}
