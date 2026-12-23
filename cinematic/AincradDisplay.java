package com.saofulldive.client.compat.cinematic;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;

import static com.saofulldive.client.compat.cinematic.AincradOrbit.*;
import static com.saofulldive.client.compat.cinematic.GateCanvas.*;
import static java.lang.Math.*;

/** The preview's camera, radial picker and iris, composed in a single pickable hologram. */
final class AincradDisplay implements AutoCloseable {
    private final AincradOrbit o;
    private final AincradSpire tower = new AincradSpire();
    private final float[] crystalX = new float[7], crystalY = new float[7];
    private static final int[] CLOUDS = {148, 211, 375, 409, 496, 554, 600, 681, 775, 914};
    private static final int BLUE = 0xff143958;
    private static final float WIDTH = HALF_W * 2, HEIGHT = HALF_H * 2;
    private ByteBufferBuilder storage;
    private MultiBufferSource.BufferSource buffers;

    AincradDisplay(AincradOrbit orbit) { o = orbit; }

    @Override
    public void close() {
        if (storage != null) {
            storage.close();
            storage = null;
            buffers = null;
        }
    }

    void render(PoseStack poses, Vec3 camera, Font font,
                SaoCinematicRenderUtil.HoloPlane plane, float visibility, float opening, double move) {
        // A world buffer may group calls by texture and draw the sky over the dial.
        // One shared stream per open gate preserves painter order across texture and font changes.
        if (buffers == null) {
            storage = new ByteBufferBuilder(512 * 1024);
            buffers = MultiBufferSource.immediate(storage);
        }
        float scale = .94f + .06f * opening;
        plane.pushToPoseAnimated(poses, camera, scale, scale, (1 - opening) * -.035f);
        try {
            GateCanvas c = new GateCanvas(poses.last().pose(), buffers, font, visibility);
            float p = (float) o.dial, q = (float) o.map;
            float size = 267 - 31*p + 12*(float) sin(p*PI);
            float cx = -98*p, cy = -5 + (float) sin(o.now) * 1.4f * (1 - p);
            float sourceY = cy + (AincradSpire.height(o.focus) - 500) * size / 1000;
            float r = AincradSpire.radius(AincradSpire.height(o.focus)) * size / 1000;
            c.sky(WIDTH, HEIGHT);
            c.box(-HALF_W, -HALF_H, WIDTH, HEIGHT, fade(0xff02142b, .12 + .22*p + .52*q));
            c.shade(-HALF_H, -98, 0xd104172d, 0x0004172d);
            c.shade(HALF_H, 87, 0xff031426, 0x00031426);
            // At 96% the opaque iris already covers all four corners of the panel.
            if (q < .96f) {
                if (p > 0) c.glow(DX, DY, 115, 112, fade(0xff00152c, p));
                tower.draw(c, cx, cy, size, o.yaw);
                wisps(c, cx, cy, size / 1000);
                if (p == 0 && o.hover == Target.CASTLE) {
                    c.arc(cx, cy + size*.094f, size*.23f, 3, 1, GOLD, 0, 48);
                    c.glow(cx, cy + size*.094f, size*.27f, 7, 0x99ffda85);
                }
                if (p > 0) {
                    float a = visibility * (float) ease(p * 2.7) * (1 - q);
                    float t = (float) ease((o.now - o.changeAt) / .22);
                    if (t < 1 && o.oldFocus != o.focus)
                        mark(c, o.oldFocus, cx, cy, size, a * (1 - t));
                    mark(c, o.focus, cx, cy, size, a * t);
                    c.alpha = a * (float) (1 - ease(q * 2.8));
                    if (c.alpha > .01f) dial(c, p, cx, sourceY, r);
                }
            }
            c.alpha = visibility;
            if (q > 0) map(c, q, cx, sourceY, r, move);
            if (move >= 0) {
                charge(c, move);
            } else {
                bars(c, p, q);
                if (o.cursor && o.ready()) {
                    c.polygon(o.mx, o.my, 3.8f, 4.6f, 4, NAVY);
                    c.polygon(o.mx, o.my, 3, 3.7f, 4, WHITE);
                    c.polygon(o.mx, o.my, 1.6f, 2.2f, 4, 0xff00bbee);
                }
            }
            c.box(-HALF_W, -HALF_H, WIDTH, .8f, 0x998eeeff);
            c.box(-HALF_W, HALF_H - .8f, WIDTH, .8f, 0x998eeeff);
            buffers.endBatch();
        } finally {
            poses.popPose();
        }
    }

    private void wisps(GateCanvas c, float cx, float cy, float s) {
        for (int i = 0; i < CLOUDS.length; i++) {
            int h = CLOUDS[i];
            float r = h < 670 ? AincradSpire.radius(h) : 240 - (h - 670)*.6f;
            float x = cx + s*((i % 2 == 0 ? r : -r) + (float) sin(o.now*.14 + i)*41);
            float y = cy + (h - 500)*s;
            for (int j = -3; j <= 3; j++) {
                float dx = j * 18*s;
                c.glow(x + dx, y - dx*.13f + ((i+3)*(j+5)%7)*s, (28 + (i+j+4)%3*9)*s,
                        (6 + (i-2*j+9)%5)*s, 0x4eeaf9ff);
            }
        }
    }

    private int color(int n) {
        return n == o.origin ? GOLD : o.state(n) == State.READY ? ICE : PALE;
    }

    private void mark(GateCanvas c, int n, float x, float y, float size, float alpha) {
        if (alpha <= .01f) return;
        c.alpha = alpha;
        float h = AincradSpire.height(n), r = AincradSpire.radius(h) * size / 1000 + 1;
        y += (h - 500) * size / 1000;
        int col = color(n);
        c.glow(x, y + 1, r * 1.5f, 8, fade(col, .62));
        c.arc(x, y, r, .035f*r, 1.3f, col, 0, 48);
        double a = o.now * 1.8 % PI;
        c.glow(x + r * (float) cos(a), y + r * .035f * (float) sin(a), 8, 8, WHITE);
        c.line(x - r, y, x - r - 10, y, .65f, col);
        c.box(x - r - 34, y - 6, 24, 12, NAVY);
        c.box(x - r - 34, y - 6, 1, 12, col);
        c.label(NUMBERS[n], x - r - 22, y, .94f, 23, col, true);
    }

    private void dial(GateCanvas c, float p, float startX, float startY, float sourceR) {
        float t = (float) ease((p - .04) / .91), growth = (float) ease((p - .16) / .84);
        float x = startX + (DX - startX) * t, y = startY + (DY - startY) * t;
        float rx = sourceR + (R - sourceR) * t, ry = rx * (.04f + .897f * growth);
        int tint = o.now - o.denied < .3 ? 0xffff9379 : color(o.focus);
        c.glow(x, y, rx*1.8f, ry*1.8f, 0x88187fbe);
        c.polygon(x, y, rx*1.23f, ry*1.23f, 48, 0xba031933);
        c.ring(x, y, rx*1.23f, ry*1.23f, .5f, 0xcc92edff);
        c.ring(x, y, rx*.74f, ry*.74f, .45f, 0x8891e6ff);
        c.ring(x, y, rx*.67f, ry*.67f, .8f, 0x882acdff);
        int shift = (int) (o.now*5) % 96;
        for (int j = 0; j < 3; j++) {
            int k = j*32 + shift;
            c.arc(x, y, rx*1.26f, ry*1.26f, .8f, ICE, k, k + 12);
            c.arc(x, y, rx*.61f, ry*.61f, 1, fade(tint, .7), 192-k, 205-k);
            c.glow(x + rx*1.26f*(float)cos(k*TAU/96), y + ry*1.26f*(float)sin(k*TAU/96), 4, 4, ICE);
        }
        for (int j = 0; j < 80; j++) {
            double a = (j / 8d - o.turn) * STEP;
            float u = rx*(float) sin(a), v = ry*(float) cos(a), k = j % 8 == 0 ? 1.28f : 1.23f;
            c.line(x + u*1.2f, y - v*1.2f, x + k*u, y - k*v, .56f, 0xb4a5e4fd);
        }
        float keep = c.alpha;
        c.alpha *= (float) ease((p - .43) / .55);
        if (c.alpha > .01f) {
            c.polygon(x, y - ry*1.31f, 5, 3, 4, tint);
            crystal(c, x, y, rx*.60f, tint);
            for (int n = o.first(); n < o.first() + 10; n++) {
                double a = (n - o.turn) * STEP;
                float u = x + rx*(float)sin(a), v = y - ry*(float)cos(a);
                float rad = (n == o.focus ? 16 : n == o.arg ? 15 : 13.7f) * (.97f - .065f*(float)cos(a));
                int col = color(n);
                boolean lit = n == o.focus;
                if (lit || o.arg == n) c.glow(u, v, 26, 26, fade(col, .9));
                c.polygon(u, v + 2, rad + 1, rad, 8, 0xff031122);
                c.polygon(u, v, rad + 1, rad, 8, lit ? WHITE : col);
                c.polygon(u, v, rad, rad - 1, 8, lit ? col : NAVY);
                boolean closed = o.state(n) != State.READY;
                int fg = lit ? NAVY : col;
                if (closed) icon(c, u, v + 5, fg, o.state(n));
                c.label(NUMBERS[n], u, v - (closed ? 3.4f : 0), n == 100 ? .93f : 1.06f, 22, fg, true);
            }
            String label = switch (o.state(o.focus)) {
                case LOCKED -> "Đã khóa";
                case EMPTY -> "Chưa có cổng";
                case UNCHARTED -> "Chưa khám phá";
                case READY -> "Mở bản đồ";
            };
            c.label(NUMBERS[o.focus], x, y - 4, 1.63f, 45, WHITE, true);
            c.label(label, x, y + 10, .81f, 66, WHITE, true);
            arrow(c, DX - 47, 106, -1, o.hover == Target.PREV, o.first() > 1);
            arrow(c, DX + 47, 106, 1, o.hover == Target.NEXT, o.first() < 91);
            c.label(NUMBERS[o.first()] + " - " + NUMBERS[o.first() + 9], DX, 106, 1, 60, WHITE, true);
        }
        c.alpha = keep;
    }

    private void crystal(GateCanvas c, float x, float y, float r, int col) {
        if (o.hover == Target.CORE) r *= 1.055f;
        for (int i = 0; i <= 6; i++) {
            double a = i * PI / 3 + o.now*.72;
            float z = (float) cos(a), k = 4.8f / (4.8f - z);
            crystalX[i] = x + (float) sin(a) * r * .83f*k;
            crystalY[i] = y + z * r * (.21f + .07f*(float)sin(o.now)) * k;
        }
        for (int i = 0; i < 6; i++) {
            float u = crystalX[i], v = crystalY[i], a = crystalX[i+1], b = crystalY[i+1];
            c.use(PANEL);
            c.point(x, y - r, fade(col,.52)); c.point(u, v, fade(col,.03));
            c.point(x, y + r, fade(col,.32)); c.point(a, b, fade(col,.04));
            c.line(u, v, x, y - r, .49f, fade(col,.72));
            c.line(u, v, x, y + r, .49f, fade(col,.72));
            c.line(u, v, a, b, .45f, fade(col,.4));
        }
        c.glow(x, y, r, r*.79f, 0xff031730);
    }

    private static void icon(GateCanvas c, float x, float y, int col, State state) {
        if (state == State.LOCKED) {
            c.arc(x, y - 1, 1.65f, 2, .85f, col, 48, 96);
            c.box(x - 3, y - 1, 6, 4, col);
        } else {
            c.polygon(x, y, 3.8f, 2, 4, col);
            c.line(x - 3, y - 3, x + 3, y + 3, 1, col);
        }
    }

    private static void arrow(GateCanvas c, float x, float y, int sign, boolean hot, boolean enabled) {
        int col = !enabled ? 0x668fbbcf : hot ? GOLD : ICE;
        c.polygon(x, y, 13, 13, 24, hot ? BLUE : NAVY);
        c.ring(x, y, 13, 13, .58f, col);
        for (int j = 0; j < 2; j++) {
            float k = x + (5 - j*5)*sign;
            c.line(k, y, k - 4*sign, y - 4, 1, col);
            c.line(k, y, k - 4*sign, y + 4, 1, col);
        }
    }

    private void map(GateCanvas c, float q, float cx, float cy, float r, double move) {
        float alpha = c.alpha;
        float x = cx*(1-q), y = cy*(1-q);
        float rx = r + (310 - r)*q*q, ry = rx * (.04f + .96f * (float) ease(q / .66));
        float radius = o.radius(), mx = -o.centerX*radius, my = -o.centerY*radius - 4;
        // The opening also covers undiscovered territory. No silhouette pops out at the last frame.
        c.use(PANEL);
        tile(c, 0, 0, HALF_W, x, y, rx, ry, q, true);
        boolean chart = false;
        for (int i = 0; i < o.gates.size(); i++) {
            Gate g = o.gates.get(i);
            if (!o.onMap(i) || g.tile().isEmpty()) continue;
            chart = true;
            c.use(g.tile());
            tile(c, mx, my, radius, x, y, rx, ry, q, false);
        }
        if (q < 1 && rx < 217 && abs(x) + rx < HALF_W && abs(y) + ry < HALF_H) {
            float inner = alpha;
            c.alpha *= (float) (1 - ease((abs(y) + ry - 125) / 34));
            c.ring(x, y, rx, ry, 1.1f, ICE);
            c.ring(x, y, rx + 3, ry + 3, .5f, ICE);
            c.alpha = inner;
        }
        c.alpha = alpha * (float) ease((q - .53) / .45) * (1 - (float) ease(move/.4));
        if (c.alpha > .01f) {
            if (!chart) {
                c.box(-HALF_W, -HALF_H, WIDTH, HEIGHT, 0xc9081c36);
                c.ring(mx, my, 59, 59, .6f, 0x4788dfff);
                c.ring(mx, my, 95, 95, .6f, 0x4788dfff);
            }
            float step = radius / 4;
            for (float a = mx % step - step * (float)ceil(HALF_W/step); a < HALF_W; a += step)
                if (a > -HALF_W) c.box(a, -HALF_H, .44f, HEIGHT, 0x22ffffee);
            for (float b = my % step - step * (float)ceil(HALF_H/step); b < HALF_H; b += step)
                if (b > -HALF_H) c.box(-HALF_W, b, WIDTH, .44f, 0x22ffffee);
            for (int i = 0; i < o.gates.size(); i++) {
                Gate g = o.gates.get(i);
                if (!o.onMap(i) || !o.shown(g)) continue;
                float u = o.pinX(g), v = o.pinY(g);
                boolean hot = i == o.arg || i == o.selected;
                int col = i == o.here ? GOLD : ICE;
                float halo = hot ? 15 + 1.7f*(float)sin(o.now*4) : 12;
                c.glow(u, v, halo*1.6f, halo*1.6f, col);
                c.ring(u, v, halo, halo, hot ? 1.4f : .65f, col);
                c.polygon(u, v, 8, 12, 4, NAVY);
                c.polygon(u, v, 6, 10, 4, col);
                c.polygon(u, v, 4, 7, 4, NAVY);
                c.polygon(u, v, 2.6f, 5, 4, WHITE);
                if (hot || (abs(u) < 169 && v < 86 && o.zoom > .93f && o.visible[o.focus] < 3)) {
                    float tx = clamp(u, -177f, 177f), ty = v + (v > 85 ? -21 : 21);
                    float hw = min(42, 6 + g.pinName().length()*2.7f);
                    c.box(tx - hw, ty - 6, 2*hw, 12, hot ? col : NAVY);
                    c.label(g.pinName(), tx, ty, .85f, (int)(2*hw-4), hot ? NAVY : col, true);
                }
            }
            if (move < 0) {
                for (int i = 0; i < 2; i++) {
                    float v = -80 + i*33;
                    boolean hot = o.hover == (i == 0 ? Target.PLUS : Target.MINUS);
                    c.polygon(196, v, 13, 13, 24, hot ? BLUE : NAVY);
                    c.label(i == 0 ? "+" : "-", 196, v, 1.5f, 18, ICE, true);
                }
            }
        }
        c.alpha = alpha;
    }

    // Clip each already-discovered tile against both the panel and a growing iris. One quad when settled.
    private static void tile(GateCanvas c, float mx, float my, float r, float x, float y, float rx, float ry, float q, boolean fog) {
        float x0 = max(-HALF_W, mx-r), x1 = min(HALF_W, mx+r);
        float y0 = max(-HALF_H, my-r), y1 = min(HALF_H, my+r);
        if (q >= .96f) {
            if (fog) {
                c.box(-HALF_W, -HALF_H, WIDTH, HEIGHT, NAVY);
                return;
            }
            c.image(x0, y0, x1-x0, y1-y0, (x0-mx+r)/(2*r), (y0-my+r)/(2*r),
                    (x1-mx+r)/(2*r), (y1-my+r)/(2*r), WHITE);
            return;
        }
        float a = max(x0, x-rx), b = min(x1, x+rx);
        if (b <= a) return;
        float left = a, top = 0, bottom = 0;
        for (int i = 0; i <= 64; i++) {
            float right = a + (b-a)*i/64, t = (right-x)/rx;
            float dy = ry * (float) sqrt(max(0, 1 - t*t));
            float hi = clamp(y-dy, y0, y1), lo = clamp(y+dy, y0, y1);
            if (i > 0 && fog) {
                c.point(left, top, NAVY); c.point(right, hi, NAVY);
                c.point(right, lo, NAVY); c.point(left, bottom, NAVY);
            } else if (i > 0 && (bottom > top || lo > hi)) {
                float u = (left-mx+r)/(2*r), v = (right-mx+r)/(2*r);
                c.vertex(left, top, u, (top-my+r)/(2*r), WHITE);
                c.vertex(right, hi, v, (hi-my+r)/(2*r), WHITE);
                c.vertex(right, lo, v, (lo-my+r)/(2*r), WHITE);
                c.vertex(left, bottom, u, (bottom-my+r)/(2*r), WHITE);
            }
            left = right; top = hi; bottom = lo;
        }
    }

    private void bars(GateCanvas c, float p, float q) {
        if (q > 0) {
            c.shade(-HALF_H, -95, fade(0xff04172d,q), fade(0x0004172d,q));
            c.shade(HALF_H, 89, fade(0xff04172d,q), fade(0x0004172d,q));
        }
        c.ring(-198, -141, 12, 12, .75f, o.hover == Target.BACK || o.hover == Target.EXIT ? GOLD : ICE);
        if (o.page == Page.TOWER) {
            c.line(-202,-145,-194,-137,1,ICE); c.line(-202,-137,-194,-145,1,ICE);
        } else {
            c.line(-203,-141,-193,-141,1,ICE);
            c.line(-203,-141,-199,-145,1,ICE); c.line(-203,-141,-199,-137,1,ICE);
        }
        c.label("A I N C R A D", -176, -147, 1.26f, 145, WHITE, false);
        c.label(q > .5 ? "TẦNG " + NUMBERS[o.focus] + "  /  BẢN ĐỒ" : p > .5 ? "MẠNG LƯỚI CỔNG" : "CỔNG DỊCH CHUYỂN",
                -176, -134, .89f, 177, ICE, false);
        float alpha = c.alpha;
        c.alpha *= p*(1-q);
        if (c.alpha > .01f) {
            c.label("TẦNG", 103, -141, 1, 42, PALE, true);
            c.box(122, -152, 33, 22, BLUE);
            c.box(122, -131, 33, 1, ICE);
            c.label(o.input.isEmpty() ? NUMBERS[o.focus] : o.input, 139, -141, 1.18f, 32, ICE, true);
            c.label("/ 100", 170, -141, .8f, 28, PALE, true);
            arrow(c, 199, -141, 1, o.hover == Target.GO, true);
        }
        c.alpha = alpha;
        int n = o.page == Page.TOWER ? o.origin : o.focus;
        String title = "TẦNG " + NUMBERS[n] + "  ·  ";
        String line;
        if (o.page == Page.MAP) {
            int id = o.arg >= 0 && o.hover == Target.PIN ? o.arg : o.selected;
            if (o.onMap(id)) {
                Gate g = o.gates.get(id);
                title += id == o.here ? "VỊ TRÍ HIỆN TẠI" : "ĐIỂM ĐẾN";
                line = g.name() + "  ·  " + g.region();
            } else {
                title += "BẢN ĐỒ";
                line = n > 3 ? "Sơ đồ cổng · Chưa có bản đồ địa hình" : "Đã khám phá " + o.visible[n] + " vùng";
            }
            if (o.onMap(o.selected) && o.selected != o.here) {
                c.box(89, 126, 121, 27, o.hover == Target.TRAVEL ? WHITE : ICE);
                c.label("DỊCH CHUYỂN", 149, 140, 1.13f, 116, NAVY, true);
            }
        } else if (o.origin == n) {
            title += "VỊ TRÍ HIỆN TẠI";
            line = o.here < 0 ? "Aincrad" : o.gates.get(o.here).name();
        } else {
            title += switch (o.state(n)) {
                case LOCKED -> "ĐANG KHÓA";
                case UNCHARTED -> "CHƯA KHÁM PHÁ";
                case EMPTY -> "CHƯA CÓ CỔNG";
                case READY -> "ĐÃ MỞ";
            };
            line = switch (o.state(n)) {
                case LOCKED -> "Tầng này chưa mở khóa";
                case UNCHARTED -> "Đến cổng đầu tiên để mở bản đồ";
                case EMPTY -> "Chưa có điểm dịch chuyển";
                case READY -> o.visible[n] + " cổng đã kết nối";
            };
        }
        c.label(title, -207, 132, .91f, 286, GOLD, false);
        c.label(line, -207, 147, 1, o.page == Page.MAP ? 286 : 410, WHITE, false);
    }

    private void charge(GateCanvas c, double move) {
        float p = (float) ease(move / .92);
        Gate g = o.gates.get(o.selected);
        float x = o.pinX(g) * (1-p), y = o.pinY(g) * (1-p);
        c.box(-HALF_W, -HALF_H, WIDTH, HEIGHT, fade(NAVY, p));
        for (int i = 0; i < 3; i++) {
            float r = 10 + 126 * (float) ease((move - i * .09) / .8);
            c.ring(x, y, r, r * (1 - .76f*p), 1.1f, fade(ICE, 1-p*.6));
        }
        c.glow(x, y, 18 + p*170, 150, fade(ICE, .45 + p*.5));
        c.box(x - p*13, -HALF_H, p*26, HEIGHT, fade(WHITE,p));
    }
}
