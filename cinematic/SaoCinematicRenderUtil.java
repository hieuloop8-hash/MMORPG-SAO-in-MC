package com.saofulldive.client.compat.cinematic;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.dyslexic.cinematic.client.CameraRig;
import dev.dyslexic.cinematic.client.HammerModel;
import dev.dyslexic.cinematic.client.Picking;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * Shared client-side 3D hologram engine, ray-plane hit testing, camera pose math,
 * and blacksmith hammer mesh rendering for SAO Cinematic Interactions scenes.
 * Uses only public APIs from Minecraft and Cinematic Interactions 0.18.30, and strictly uses
 * shader-safe world RenderTypes ({@link RenderType#textBackground()} + {@link RenderType#lightning()}).
 */
public final class SaoCinematicRenderUtil {

    private static final float HAMMER_SCALE = 0.30F;
    private static final Vec3 HAMMER_GRIP = new Vec3(0.5D, 0.18D, 0.5D);
    public static final double HAMMER_STRIKE_ALONG = (1.125D - 0.18D) * HAMMER_SCALE;
    public static final double HAMMER_STRIKE_ACROSS = 0.1125D;

    private SaoCinematicRenderUtil() {}

    /**
     * Orthonormal 3D holographic panel plane supporting unified ray-plane hit testing
     * and pixel-accurate world rendering at any yaw angle or ergonomic tilt.
     *
     * Coordinate convention inside pixel space ({@link #pushToPose(PoseStack, Vec3)}):
     * - {@code (0, 0)} is the panel center ({@link #origin}).
     * - {@code +px} goes along {@link #right} (viewer's right).
     * - {@code +py} goes along {@code -up} (downward on screen, matching Minecraft {@link Font}).
     * - {@code +pz} goes along {@link #normal} (toward the viewer; negative Z is behind text).
     */
    public record HoloPlane(
            Vec3 origin,
            Vec3 right,
            Vec3 up,
            Vec3 normal,
            Quaternionf orientation,
            float pxScale
    ) {
        /**
         * Creates an oriented 3D hologram plane from a station's horizontal {@code baseRight}
         * and outward {@code baseNormal} (pointing toward the player).
         *
         * @param yawDeg       Positive turns a left wing inward toward the viewer; negative turns a right wing inward.
         * @param pitchBackDeg Positive tilts the top slightly away so the normal points slightly upward toward eyes.
         * @param pxScale      World meters per logical UI pixel (e.g. {@code 0.0026F}).
         */
        public static HoloPlane create(
                Vec3 origin,
                Vec3 baseRight,
                Vec3 baseNormal,
                double yawDeg,
                double pitchBackDeg,
                float pxScale
        ) {
            Vec3 r0 = baseRight.normalize();
            Vec3 n0 = baseNormal.normalize();
            Vec3 u0 = new Vec3(0.0D, 1.0D, 0.0D);

            double yr = Math.toRadians(yawDeg);
            double cy = Math.cos(yr);
            double sy = Math.sin(yr);
            Vec3 r1 = r0.scale(cy).subtract(n0.scale(sy)).normalize();
            Vec3 n1 = n0.scale(cy).add(r0.scale(sy)).normalize();

            double pr = Math.toRadians(pitchBackDeg);
            double cp = Math.cos(pr);
            double sp = Math.sin(pr);
            Vec3 u2 = u0.scale(cp).subtract(n1.scale(sp)).normalize();
            Vec3 n2 = n1.scale(cp).add(u0.scale(sp)).normalize();

            // JOML Matrix3f constructor is column-major: col0=r1 (+X), col1=u2 (+Y), col2=n2 (+Z toward viewer)
            Matrix3f basis = new Matrix3f(
                    (float) r1.x, (float) r1.y, (float) r1.z,
                    (float) u2.x, (float) u2.y, (float) u2.z,
                    (float) n2.x, (float) n2.y, (float) n2.z
            );
            Quaternionf rot = basis.getNormalizedRotation(new Quaternionf());
            return new HoloPlane(origin, r1, u2, n2, rot, pxScale);
        }

        /**
         * Intersects the current mouse ray with this 3D plane and returns {@code {px, py}}
         * in logical panel pixels, or {@code null} if parallel/behind camera.
         */
        @Nullable
        public double[] hitPixels() {
            Vec3 hit = Picking.cursorOnPlane(this.origin, this.normal);
            if (hit == null) return null;
            Vec3 rel = hit.subtract(this.origin);
            double uMeters = rel.dot(this.right);
            double vMeters = rel.dot(this.up);
            return new double[]{uMeters / this.pxScale, -vMeters / this.pxScale};
        }

        /**
         * Projects logical panel pixels {@code (px, py)} + normal offset {@code zMeters} into 3D world space.
         */
        public Vec3 worldPoint(double px, double py, double zMeters) {
            return this.origin
                    .add(this.right.scale(px * this.pxScale))
                    .add(this.up.scale(-py * this.pxScale))
                    .add(this.normal.scale(zMeters));
        }

        /**
         * Pushes a PoseStack transform mapped directly to this plane's pixel coordinate space.
         */
        public void pushToPose(PoseStack poseStack, Vec3 camPos) {
            poseStack.pushPose();
            poseStack.translate(this.origin.x - camPos.x, this.origin.y - camPos.y, this.origin.z - camPos.z);
            poseStack.mulPose(this.orientation);
            poseStack.scale(this.pxScale, -this.pxScale, this.pxScale);
        }

        /**
         * Pushes a PoseStack transform mapped to this plane's pixel space with animated scale (unfurl/dissolve).
         */
        public void pushToPoseAnimated(PoseStack poseStack, Vec3 camPos, float scaleX, float scaleY, float slideYMeters) {
            poseStack.pushPose();
            poseStack.translate(
                    this.origin.x - camPos.x + this.up.x * slideYMeters,
                    this.origin.y - camPos.y + this.up.y * slideYMeters,
                    this.origin.z - camPos.z + this.up.z * slideYMeters
            );
            poseStack.mulPose(this.orientation);
            poseStack.scale(this.pxScale * scaleX, -this.pxScale * scaleY, this.pxScale);
        }
    }

    public static CameraRig.Pose lookPose(Vec3 camPos, Vec3 lookTarget) {
        Vec3 delta = lookTarget.subtract(camPos);
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z)));
        return new CameraRig.Pose(camPos, yaw, pitch, 0.0F);
    }

    public static Vec3 hiddenRightHandPos(CameraRig.Pose pose, Vec3 side, Vec3 right) {
        Vec3 cam = pose != null ? pose.pos() : Picking.camera();
        if (cam == null) return Vec3.ZERO;
        return cam.add(right.scale(0.32D)).add(side.scale(-0.08D)).add(0.0D, -0.42D, 0.0D);
    }

    public static boolean isCursorNearWorldPoint(double[] mouseGui, Vec3 worldPos, double radiusPxX, double radiusPxY) {
        if (mouseGui == null || worldPos == null) return false;
        double[] projected = Picking.toGui(worldPos);
        if (projected == null) return false;
        return Math.abs(mouseGui[0] - projected[0]) <= radiusPxX
                && Math.abs(mouseGui[1] - projected[1]) <= radiusPxY;
    }

    public static double cursorDistSqGui(double[] mouseGui, Vec3 worldPos) {
        if (mouseGui == null || worldPos == null) return Double.MAX_VALUE;
        double[] projected = Picking.toGui(worldPos);
        if (projected == null) return Double.MAX_VALUE;
        double dx = mouseGui[0] - projected[0];
        double dy = mouseGui[1] - projected[1];
        return dx * dx + dy * dy;
    }

    public static int scaleAlpha(int argb, float factor) {
        int a = Mth.clamp(Math.round(((argb >>> 24) & 0xFF) * factor), 0, 255);
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    /**
     * Standard alpha-blended, double-sided, non-depth-writing glass rectangle using
     * {@link RenderType#textBackground()} (100% Vanilla, Sodium, and Iris shader safe).
     */
    public static void fillGlassRect(MultiBufferSource buffers, Matrix4f mat,
                                     float x0, float y0, float x1, float y1, float z, int argb) {
        int a = (argb >>> 24) & 0xFF;
        if (a <= 1) return;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        VertexConsumer vc = buffers.getBuffer(RenderType.textBackground());
        vc.addVertex(mat, x0, y1, z).setColor(r, g, b, a).setLight(LightTexture.FULL_BRIGHT);
        vc.addVertex(mat, x1, y1, z).setColor(r, g, b, a).setLight(LightTexture.FULL_BRIGHT);
        vc.addVertex(mat, x1, y0, z).setColor(r, g, b, a).setLight(LightTexture.FULL_BRIGHT);
        vc.addVertex(mat, x0, y0, z).setColor(r, g, b, a).setLight(LightTexture.FULL_BRIGHT);

        vc.addVertex(mat, x0, y0, z).setColor(r, g, b, a).setLight(LightTexture.FULL_BRIGHT);
        vc.addVertex(mat, x1, y0, z).setColor(r, g, b, a).setLight(LightTexture.FULL_BRIGHT);
        vc.addVertex(mat, x1, y1, z).setColor(r, g, b, a).setLight(LightTexture.FULL_BRIGHT);
        vc.addVertex(mat, x0, y1, z).setColor(r, g, b, a).setLight(LightTexture.FULL_BRIGHT);
    }

    /**
     * Additive luminous holographic rectangle using {@link RenderType#lightning()}.
     * Ideal for glowing SAO frames, corner brackets, scanlines, cursor reticles, and progress accents.
     */
    public static void fillGlowRect(MultiBufferSource buffers, Matrix4f mat,
                                    float x0, float y0, float x1, float y1, float z, int argb) {
        int a = (argb >>> 24) & 0xFF;
        if (a <= 1) return;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        VertexConsumer vc = buffers.getBuffer(RenderType.lightning());
        vc.addVertex(mat, x0, y1, z).setColor(r, g, b, a);
        vc.addVertex(mat, x1, y1, z).setColor(r, g, b, a);
        vc.addVertex(mat, x1, y0, z).setColor(r, g, b, a);
        vc.addVertex(mat, x0, y0, z).setColor(r, g, b, a);

        vc.addVertex(mat, x0, y0, z).setColor(r, g, b, a);
        vc.addVertex(mat, x1, y0, z).setColor(r, g, b, a);
        vc.addVertex(mat, x1, y1, z).setColor(r, g, b, a);
        vc.addVertex(mat, x0, y1, z).setColor(r, g, b, a);
    }

    /**
     * Draws a crisp border outline in either glass or additive glow mode.
     */
    public static void drawBorder(MultiBufferSource buffers, Matrix4f mat,
                                  float x0, float y0, float x1, float y1, float z,
                                  float thickness, int argb, boolean additiveGlow) {
        if (((argb >>> 24) & 0xFF) <= 1) return;
        if (additiveGlow) {
            fillGlowRect(buffers, mat, x0, y0, x1, y0 + thickness, z, argb);
            fillGlowRect(buffers, mat, x0, y1 - thickness, x1, y1, z, argb);
            fillGlowRect(buffers, mat, x0, y0 + thickness, x0 + thickness, y1 - thickness, z, argb);
            fillGlowRect(buffers, mat, x1 - thickness, y0 + thickness, x1, y1 - thickness, z, argb);
        } else {
            fillGlassRect(buffers, mat, x0, y0, x1, y0 + thickness, z, argb);
            fillGlassRect(buffers, mat, x0, y1 - thickness, x1, y1, z, argb);
            fillGlassRect(buffers, mat, x0, y0 + thickness, x0 + thickness, y1 - thickness, z, argb);
            fillGlassRect(buffers, mat, x1 - thickness, y0 + thickness, x1, y1 - thickness, z, argb);
        }
    }

    /**
     * Draws a signature Sword Art Online Cardinal translucent glass window with luminous AR corner brackets,
     * subtle top projection rail, and drifting horizontal scanline.
     */
    public static void drawSaoHoloWindow(
            MultiBufferSource buffers,
            Matrix4f mat,
            float x0, float y0, float x1, float y1,
            int glassBgArgb,
            int borderArgb,
            int accentArgb,
            float alphaFactor,
            double clockSec
    ) {
        int bg = scaleAlpha(glassBgArgb, alphaFactor);
        int border = scaleAlpha(borderArgb, alphaFactor);
        int accent = scaleAlpha(accentArgb, alphaFactor);

        // Translucent backing behind text (negative Z = farther from viewer)
        fillGlassRect(buffers, mat, x0, y0, x1, y1, -2.5F, bg);

        // Crisp glowing outer frame
        drawBorder(buffers, mat, x0, y0, x1, y1, -1.5F, 1.0F, border, true);

        // 4 iconic SAO FullDive luminous corner brackets slightly outside the glass frame
        float bLen = Math.min(14.0F, Math.min((x1 - x0) * 0.16F, (y1 - y0) * 0.16F));
        float bt = 1.6F;
        float pad = 2.2F;
        drawCornerBracket(buffers, mat, x0 - pad, y0 - pad, -1.0F, +1.0F, +1.0F, bLen, bt, accent);
        drawCornerBracket(buffers, mat, x1 + pad, y0 - pad, -1.0F, -1.0F, +1.0F, bLen, bt, accent);
        drawCornerBracket(buffers, mat, x0 - pad, y1 + pad, -1.0F, +1.0F, -1.0F, bLen, bt, accent);
        drawCornerBracket(buffers, mat, x1 + pad, y1 + pad, -1.0F, -1.0F, -1.0F, bLen, bt, accent);

        // Soft drifting horizontal scanline across the glass
        float phase = (float) ((clockSec * 0.36D) % 1.0D);
        float scanY = Mth.lerp(phase, y0 + 2.0F, y1 - 2.0F);
        float edgeFade = (float) Math.sin(phase * Math.PI);
        int scanArgb = scaleAlpha(accentArgb, alphaFactor * 0.22F * edgeFade);
        fillGlowRect(buffers, mat, x0 + 1.5F, scanY - 1.4F, x1 - 1.5F, scanY + 1.4F, -1.8F, scanArgb);
    }

    private static void drawCornerBracket(MultiBufferSource buffers, Matrix4f mat,
                                          float x, float y, float z, float dirX, float dirY,
                                          float len, float thick, int argb) {
        float xA = Math.min(x, x + dirX * len);
        float xB = Math.max(x, x + dirX * len);
        float yT0 = Math.min(y, y + dirY * thick);
        float yT1 = Math.max(y, y + dirY * thick);
        fillGlowRect(buffers, mat, xA, yT0, xB, yT1, z, argb);

        float xT0 = Math.min(x, x + dirX * thick);
        float xT1 = Math.max(x, x + dirX * thick);
        float yA = Math.min(y, y + dirY * len);
        float yB = Math.max(y, y + dirY * len);
        fillGlowRect(buffers, mat, xT0, yA, xT1, yB, z, argb);
    }

    /**
     * Draws a glowing SAO diamond cursor reticle + optional click pulse ring directly on a 3D hologram plane.
     */
    public static void drawHoloCursor(MultiBufferSource buffers, Matrix4f mat,
                                      float px, float py, float z, float clickPulse, float alpha) {
        float coreR = 2.6F + 1.1F * clickPulse;
        int coreColor = clickPulse > 0.1F
                ? scaleAlpha(0xFFFFCA3A, alpha)
                : scaleAlpha(0xFFE0F7FF, alpha);
        drawDiamondGlow(buffers, mat, px, py, z, coreR, coreColor);

        if (clickPulse > 0.04F) {
            float ringR = 3.2F + 6.8F * clickPulse;
            int ringColor = scaleAlpha(0xFFFFC13B, alpha * (1.0F - clickPulse * 0.72F));
            drawDiamondGlow(buffers, mat, px, py, z + 0.3F, ringR, ringColor);
        }
    }

    public static void drawDiamondGlow(MultiBufferSource buffers, Matrix4f mat,
                                       float cx, float cy, float z, float r, int argb) {
        int a = (argb >>> 24) & 0xFF;
        if (a <= 1) return;
        int cr = (argb >>> 16) & 0xFF;
        int cg = (argb >>> 8) & 0xFF;
        int cb = argb & 0xFF;
        VertexConsumer vc = buffers.getBuffer(RenderType.lightning());
        vc.addVertex(mat, cx, cy - r, z).setColor(cr, cg, cb, a);
        vc.addVertex(mat, cx + r, cy, z).setColor(cr, cg, cb, a);
        vc.addVertex(mat, cx, cy + r, z).setColor(cr, cg, cb, a);
        vc.addVertex(mat, cx - r, cy, z).setColor(cr, cg, cb, a);

        vc.addVertex(mat, cx - r, cy, z).setColor(cr, cg, cb, a);
        vc.addVertex(mat, cx, cy + r, z).setColor(cr, cg, cb, a);
        vc.addVertex(mat, cx + r, cy, z).setColor(cr, cg, cb, a);
        vc.addVertex(mat, cx, cy - r, z).setColor(cr, cg, cb, a);
    }

    /**
     * Draws a glowing 3D horizontal ring in world space (used by the miniature 3D Aincrad spire & forge rings).
     */
    public static void drawWorldGlowRing(
            PoseStack poseStack,
            MultiBufferSource buffers,
            Vec3 camPos,
            Vec3 center,
            float radius,
            float halfThick,
            int segments,
            float r, float g, float b, float alpha
    ) {
        float ca = Mth.clamp(alpha, 0.0F, 1.0F);
        if (ca <= 0.01F) return;
        poseStack.pushPose();
        poseStack.translate(center.x - camPos.x, center.y - camPos.y, center.z - camPos.z);
        Matrix4f mat = poseStack.last().pose();
        VertexConsumer vc = buffers.getBuffer(RenderType.lightning());
        float inR = Math.max(0.002F, radius - halfThick);
        float outR = radius + halfThick;
        for (int i = 0; i < segments; i++) {
            double a0 = (Math.PI * 2.0D * i) / segments;
            double a1 = (Math.PI * 2.0D * (i + 1)) / segments;
            float c0 = (float) Math.cos(a0);
            float s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1);
            float s1 = (float) Math.sin(a1);

            vc.addVertex(mat, c0 * inR, 0.0F, s0 * inR).setColor(r, g, b, ca);
            vc.addVertex(mat, c0 * outR, 0.0F, s0 * outR).setColor(r, g, b, ca * 0.65F);
            vc.addVertex(mat, c1 * outR, 0.0F, s1 * outR).setColor(r, g, b, ca * 0.65F);
            vc.addVertex(mat, c1 * inR, 0.0F, s1 * inR).setColor(r, g, b, ca);

            vc.addVertex(mat, c1 * inR, 0.0F, s1 * inR).setColor(r, g, b, ca);
            vc.addVertex(mat, c1 * outR, 0.0F, s1 * outR).setColor(r, g, b, ca * 0.65F);
            vc.addVertex(mat, c0 * outR, 0.0F, s0 * outR).setColor(r, g, b, ca * 0.65F);
            vc.addVertex(mat, c0 * inR, 0.0F, s0 * inR).setColor(r, g, b, ca);
        }
        poseStack.popPose();
    }

    /**
     * Draws a glowing 3D tapered ribbon/beam segment between two world points (used for Aincrad spire ribs & beams).
     */
    public static void drawWorldGlowBeam(
            PoseStack poseStack,
            MultiBufferSource buffers,
            Vec3 camPos,
            Vec3 p0,
            Vec3 p1,
            float halfWidth,
            float r, float g, float b, float alpha
    ) {
        float ca = Mth.clamp(alpha, 0.0F, 1.0F);
        if (ca <= 0.01F) return;
        Vec3 dir = p1.subtract(p0);
        if (dir.lengthSqr() < 1.0E-6D) return;
        Vec3 toCam = camPos.subtract(p0.add(p1).scale(0.5D));
        Vec3 side = dir.cross(toCam);
        if (side.lengthSqr() < 1.0E-6D) {
            side = new Vec3(1.0D, 0.0D, 0.0D);
        } else {
            side = side.normalize().scale(halfWidth);
        }

        Matrix4f mat = poseStack.last().pose();
        VertexConsumer vc = buffers.getBuffer(RenderType.lightning());
        float x0 = (float) (p0.x - camPos.x);
        float y0 = (float) (p0.y - camPos.y);
        float z0 = (float) (p0.z - camPos.z);
        float x1 = (float) (p1.x - camPos.x);
        float y1 = (float) (p1.y - camPos.y);
        float z1 = (float) (p1.z - camPos.z);
        float sx = (float) side.x;
        float sy = (float) side.y;
        float sz = (float) side.z;

        vc.addVertex(mat, x0 - sx, y0 - sy, z0 - sz).setColor(r, g, b, ca);
        vc.addVertex(mat, x0 + sx, y0 + sy, z0 + sz).setColor(r, g, b, ca);
        vc.addVertex(mat, x1 + sx, y1 + sy, z1 + sz).setColor(r, g, b, ca);
        vc.addVertex(mat, x1 - sx, y1 - sy, z1 - sz).setColor(r, g, b, ca);

        vc.addVertex(mat, x1 - sx, y1 - sy, z1 - sz).setColor(r, g, b, ca);
        vc.addVertex(mat, x1 + sx, y1 + sy, z1 + sz).setColor(r, g, b, ca);
        vc.addVertex(mat, x0 + sx, y0 + sy, z0 + sz).setColor(r, g, b, ca);
        vc.addVertex(mat, x0 - sx, y0 - sy, z0 - sz).setColor(r, g, b, ca);
    }

    public static void drawClippedText(Font font, MultiBufferSource buffers, Matrix4f mat,
                                       String text, float x, float y, int maxWidthPx, int argb) {
        if (text == null || text.isEmpty() || ((argb >>> 24) & 0xFF) <= 3) return;
        String clipped = font.width(text) > maxWidthPx
                ? font.plainSubstrByWidth(text, Math.max(8, maxWidthPx - 6)) + "…"
                : text;
        font.drawInBatch(clipped, x, y, argb, false, mat, buffers, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
    }

    public static void drawCenteredClippedText(Font font, MultiBufferSource buffers, Matrix4f mat,
                                               String text, float centerX, float y, int maxWidthPx, int argb) {
        if (text == null || text.isEmpty() || ((argb >>> 24) & 0xFF) <= 3) return;
        String clipped = font.width(text) > maxWidthPx
                ? font.plainSubstrByWidth(text, Math.max(8, maxWidthPx - 6)) + "…"
                : text;
        float w = font.width(clipped);
        font.drawInBatch(clipped, centerX - w * 0.5F, y, argb, false, mat, buffers, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
    }

    public static void drawRightClippedText(Font font, MultiBufferSource buffers, Matrix4f mat,
                                            String text, float rightX, float y, int maxWidthPx, int argb) {
        if (text == null || text.isEmpty() || ((argb >>> 24) & 0xFF) <= 3) return;
        String clipped = font.width(text) > maxWidthPx
                ? font.plainSubstrByWidth(text, Math.max(8, maxWidthPx - 6)) + "…"
                : text;
        float w = font.width(clipped);
        font.drawInBatch(clipped, rightX - w, y, argb, false, mat, buffers, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
    }

    /**
     * Draws a crisp SAO Aincrad holographic label floating in 3D world space facing the camera.
     * Uses negative Z for background/border so text at Z=0 is never occluded.
     */
    public static void drawHoloBadge(
            PoseStack poseStack,
            MultiBufferSource buffers,
            Camera camera,
            Vec3 worldPos,
            Component text,
            float scale,
            int textArgb,
            int bgArgb,
            int borderArgb
    ) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        Vec3 camPos = camera.getPosition();

        poseStack.pushPose();
        poseStack.translate(worldPos.x - camPos.x, worldPos.y - camPos.y, worldPos.z - camPos.z);
        poseStack.mulPose(camera.rotation());
        poseStack.scale(scale, -scale, scale);

        int textW = font.width(text);
        float halfW = textW * 0.5F;
        float padX = 4.5F;
        float padY = 2.5F;
        float left = -halfW - padX;
        float right = halfW + padX;
        float top = -4.0F - padY;
        float bottom = 5.0F + padY;

        Matrix4f mat = poseStack.last().pose();
        if (((bgArgb >>> 24) & 0xFF) > 0) {
            fillGlassRect(buffers, mat, left, top, right, bottom, -1.6F, bgArgb);
        }
        if (((borderArgb >>> 24) & 0xFF) > 0) {
            drawBorder(buffers, mat, left, top, right, bottom, -0.8F, 0.8F, borderArgb, true);
        }

        font.drawInBatch(
                text,
                -halfW,
                -4.0F,
                textArgb,
                false,
                mat,
                buffers,
                Font.DisplayMode.NORMAL,
                0,
                LightTexture.FULL_BRIGHT
        );
        poseStack.popPose();
    }

    /**
     * Draws an engraved text line directly on a vertical stone surface oriented along a fixed normal.
     */
    public static void drawSurfaceBadge(
            PoseStack poseStack,
            MultiBufferSource buffers,
            Vec3 camPos,
            Vec3 worldPos,
            Quaternionf orientation,
            Component text,
            float scale,
            int textArgb,
            int bgArgb,
            int borderArgb,
            float fixedHalfWidthPx
    ) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;

        poseStack.pushPose();
        poseStack.translate(worldPos.x - camPos.x, worldPos.y - camPos.y, worldPos.z - camPos.z);
        poseStack.mulPose(orientation);
        poseStack.scale(scale, -scale, scale);

        int textW = font.width(text);
        float halfW = fixedHalfWidthPx > 0.0F ? fixedHalfWidthPx : (textW * 0.5F + 4.5F);
        float left = -halfW;
        float right = halfW;
        float top = -5.5F;
        float bottom = 5.5F;

        Matrix4f mat = poseStack.last().pose();
        if (((bgArgb >>> 24) & 0xFF) > 0) {
            fillGlassRect(buffers, mat, left, top, right, bottom, -1.5F, bgArgb);
        }
        if (((borderArgb >>> 24) & 0xFF) > 0) {
            drawBorder(buffers, mat, left, top, right, bottom, -0.8F, 0.75F, borderArgb, true);
        }

        float textX = fixedHalfWidthPx > 0.0F ? (-halfW + 4.0F) : (-textW * 0.5F);
        font.drawInBatch(
                text,
                textX,
                -4.0F,
                textArgb,
                false,
                mat,
                buffers,
                Font.DisplayMode.NORMAL,
                0,
                LightTexture.FULL_BRIGHT
        );
        poseStack.popPose();
    }

    /**
     * Renders Cinematic Interactions' standalone 3D blacksmith hammer model at the player's right hand grip.
     */
    public static void drawHammer(
            PoseStack poseStack,
            MultiBufferSource buffers,
            Vec3 camPos,
            Vec3 gripWorldPos,
            Vec3 handleDir,
            Vec3 headAxis,
            int packedLight
    ) {
        Minecraft mc = Minecraft.getInstance();
        BakedModel model = mc.getModelManager().getModel(HammerModel.LOCATION);
        if (model == null) return;

        Vec3 sideAxis = headAxis.cross(handleDir).normalize();
        Matrix3f basis = new Matrix3f(
                (float) headAxis.x, (float) headAxis.y, (float) headAxis.z,
                (float) handleDir.x, (float) handleDir.y, (float) handleDir.z,
                (float) sideAxis.x, (float) sideAxis.y, (float) sideAxis.z
        );
        Quaternionf rot = basis.getNormalizedRotation(new Quaternionf());

        poseStack.pushPose();
        poseStack.translate(gripWorldPos.x - camPos.x, gripWorldPos.y - camPos.y, gripWorldPos.z - camPos.z);
        poseStack.mulPose(rot);
        poseStack.scale(HAMMER_SCALE, HAMMER_SCALE, HAMMER_SCALE);
        poseStack.translate(-HAMMER_GRIP.x, -HAMMER_GRIP.y, -HAMMER_GRIP.z);
        mc.getBlockRenderer().getModelRenderer().renderModel(
                poseStack.last(),
                buffers.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS)),
                null,
                model,
                1.0F, 1.0F, 1.0F,
                packedLight,
                OverlayTexture.NO_OVERLAY,
                ModelData.EMPTY,
                null
        );
        poseStack.popPose();
    }

    public static void playLocalSound(Vec3 pos, SoundEvent sound, float volume, float pitch) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && pos != null && sound != null) {
            mc.level.playLocalSound(pos.x, pos.y, pos.z, sound, SoundSource.BLOCKS, volume, pitch, false);
        }
    }
}
