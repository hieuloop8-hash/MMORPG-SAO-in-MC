package com.saofulldive.client.compat.cinematic;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static java.lang.Math.*;
import static net.minecraft.client.renderer.RenderStateShard.*;

/** Orthographic artwork in painter order. Only the opaque sky occludes effects behind the station. */
final class GateCanvas {
    static final int WHITE = 0xffffffff, ICE = 0xff82edff, GOLD = 0xffffd478, PALE = 0xffc0d4e6, NAVY = 0xff071d34;
    static final String PANEL = "panel", STEEL = "steel";
    private static final String BACKING = "backing";
    private static final Map<String, RenderType> TYPES = new HashMap<>();
    private static final float U = 16f / 1024, V = 784f / 896;
    private static final int STEPS = 96;
    private static final float[] COS = new float[STEPS + 1], SIN = new float[STEPS + 1];
    static {
        for (int j = 0; j <= STEPS; j++) {
            COS[j] = (float) cos(j * TAU / STEPS);
            SIN[j] = (float) sin(j * TAU / STEPS);
        }
    }

    private static ResourceLocation texture(String key) {
        return ResourceLocation.fromNamespaceAndPath("sao_fulldive", "textures/gui/aincrad_gate/" + key + ".png");
    }

    static void prepare(List<AincradOrbit.Gate> gates) {
        var textures = Minecraft.getInstance().getTextureManager();
        textures.preload(texture(PANEL), Util.backgroundExecutor());
        textures.preload(texture(STEEL), Util.backgroundExecutor());
        for (var g : gates) if (!g.tile().isEmpty()) textures.preload(texture(g.tile()), Util.backgroundExecutor());
    }

    private static RenderType layer(String key) {
        return RenderType.create("sao_gate_" + key, DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP,
                VertexFormat.Mode.QUADS, 262144, false, false, RenderType.CompositeState.builder()
                        .setShaderState(RenderStateShard.POSITION_COLOR_TEX_LIGHTMAP_SHADER)
                        .setTextureState(new TextureStateShard(texture(BACKING.equals(key) ? PANEL : key), true, false))
                        .setLightmapState(LIGHTMAP).setCullState(NO_CULL)
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setWriteMaskState(BACKING.equals(key) ? COLOR_DEPTH_WRITE : COLOR_WRITE).createCompositeState(false));
    }

    private final Matrix4f pose, textPose = new Matrix4f();
    private final MultiBufferSource buffers;
    private final Font font;
    private String current;
    private VertexConsumer vc;
    float alpha;

    GateCanvas(Matrix4f pose, MultiBufferSource buffers, Font font, float alpha) {
        this.pose = pose;
        this.buffers = buffers;
        this.font = font;
        this.alpha = alpha;
    }

    void use(String tile) {
        if (current == tile) return;
        current = tile;
        vc = buffers.getBuffer(TYPES.computeIfAbsent(tile, GateCanvas::layer));
    }

    static int fade(int color, double opacity) {
        return ((int) ((color >>> 24) * clamp(opacity, 0, 1)) << 24) | (color & 0xffffff);
    }

    void vertex(float x, float y, float u, float v, int color) {
        vc.addVertex(pose, x, y, current == BACKING ? -.5f : 0).setColor(fade(color, alpha)).setUv(u, v).setLight(LightTexture.FULL_BRIGHT);
    }

    void sky(float w, float h) {
        // Keep the depth buffer untouched during the translucent entry and departure.
        use(alpha >= .999f ? BACKING : PANEL);
        image(-w/2, -h/2, w, h, 0, 0, 1, 767f / 896, WHITE);
    }

    void point(float x, float y, int color) { vertex(x, y, U, V, color); }

    void image(float x, float y, float w, float h, float u0, float v0, float u1, float v1, int color) {
        vertex(x, y, u0, v0, color);
        vertex(x + w, y, u1, v0, color);
        vertex(x + w, y + h, u1, v1, color);
        vertex(x, y + h, u0, v1, color);
    }

    void glow(float x, float y, float w, float h, int color) {
        use(PANEL);
        // Inset by a texel so bilinear filtering can't sample the adjacent sky at the sprite edges.
        image(x - w, y - h, 2 * w, 2 * h, 65f / 1024, 769f / 896, 191f / 1024, 895f / 896, color);
    }

    void box(float x, float y, float w, float h, int color) {
        use(PANEL);
        image(x, y, w, h, U, V, U, V, color);
    }

    void shade(float fromY, float toY, int near, int far) {
        use(PANEL);
        point(-AincradOrbit.HALF_W, fromY, near);
        point(AincradOrbit.HALF_W, fromY, near);
        point(AincradOrbit.HALF_W, toY, far);
        point(-AincradOrbit.HALF_W, toY, far);
    }

    void line(float x, float y, float x2, float y2, float width, int color) {
        use(PANEL);
        float a = x2 - x, b = y2 - y, k = width * .5f / (float) sqrt(a * a + b * b + .000001);
        a *= k;
        b *= k;
        point(x - b, y + a, color);
        point(x + b, y - a, color);
        point(x2 + b, y2 - a, color);
        point(x2 - b, y2 + a, color);
    }

    void arc(float x, float y, float rx, float ry, float width, int color, int start, int end) {
        use(PANEL);
        for (int i = start; i < end; i++) {
            int j = i % STEPS;
            float x0 = COS[j], y0 = SIN[j], x1 = COS[j + 1], y1 = SIN[j + 1];
            point(x + x0 * rx, y + y0 * ry, color);
            point(x + x1 * rx, y + y1 * ry, color);
            point(x + x1 * (rx + width), y + y1 * (ry + width), color);
            point(x + x0 * (rx + width), y + y0 * (ry + width), color);
        }
    }

    void ring(float x, float y, float rx, float ry, float width, int color) {
        arc(x, y, rx, ry, width, color, 0, STEPS);
    }

    void polygon(float x, float y, float rx, float ry, int sides, int color) {
        use(PANEL);
        int step = STEPS / sides;
        for (int i = sides == 8 ? 6 : 0; i < STEPS; i += step) {
            int j = (i + step) % STEPS;
            point(x, y, color);
            point(x + COS[i] * rx, y + SIN[i] * ry, color);
            point(x + COS[j] * rx, y + SIN[j] * ry, color);
            point(x, y, color);
        }
    }

    void label(String text, float x, float y, float scale, int maxWidth, int color, boolean centered) {
        color = fade(color, alpha);
        if ((color >>> 24) < 5 || text.isEmpty()) return;
        current = null; // Font can switch the shared buffer, invalidating the previous vertex consumer.
        textPose.set(pose).translate(x, y, .16f).scale(scale, scale, 1);
        if (centered) SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, textPose, text, 0, -4,
                (int) (maxWidth / scale), color);
        else SaoCinematicRenderUtil.drawClippedText(font, buffers, textPose, text, 0, -4,
                (int) (maxWidth / scale), color);
    }
}
