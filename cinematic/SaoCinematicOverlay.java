package com.saofulldive.client.cinematic;

import com.saofulldive.client.cinematic.ClientCinematicManager.ActiveScene;
import com.saofulldive.common.combat.skill.SwordSkillCutsceneRegistry.CutsceneProfile;
import com.saofulldive.common.network.packet.s2c.PlayCinematicS2CPacket.SceneType;
import com.saofulldive.core.config.SAOClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.util.Mth;

/**
 * Overlay đồ họa phong cách Sword Art Online cho toàn bộ SaoCinematicEngine:
 * - Letterbox 2 viền đen có thanh phát sáng mảnh theo chủ đề cảnh
 * - Title Card SAO (Boss Intro, Boss Phase Transition, Floor Clear / Last Attack Bonus)
 * - Bảng thông báo đa pha & mảnh vỡ ánh sáng cho Aincrad Cleared Ending
 */
public final class SaoCinematicOverlay {

    private record EndingCue(int startTick, int endTick, String header, String body) {}

    private static final EndingCue[] ENDING_CUES = {
            new EndingCue(12, 84, "SYSTEM ANNOUNCEMENT", "« THE GAME HAS BEEN CLEARED »"),
            new EndingCue(84, 152, "KAYABA AKIHIKO", "\"Chúc mừng... Ngươi đã vượt qua hệ thống của ta và phá đảo Sword Art Online.\""),
            new EndingCue(152, 215, "CARDINAL SYSTEM", "Lâu đài bay Aincrad đang tan rã trên bầu trời hoàng hôn..."),
            new EndingCue(215, 280, "LOGOUT UNLOCKED", "Toàn bộ người chơi sống sót đã được mở quyền Đăng Xuất trở về Overworld.")
    };

    private SaoCinematicOverlay() {}

    public static final LayeredDraw.Layer HUD_CINEMATIC = (guiGraphics, deltaTracker) -> {
        if (!ClientCinematicManager.isActive()) return;
        ActiveScene scene = ClientCinematicManager.getActiveScene();
        if (scene == null) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;

        float pt = deltaTracker.getGameTimeDeltaPartialTick(true);
        float elapsed = scene.elapsed(pt);
        float env = ClientCinematicManager.computeLetterboxProgress(scene.type, elapsed, scene.durationTicks);
        if (env <= 0.005F) return;

        int sw = guiGraphics.guiWidth();
        int sh = guiGraphics.guiHeight();
        Font font = mc.font;

        if (FloorOneRaidScene.handles(scene)) {
            FloorOneRaidScene.draw(guiGraphics,font,scene,elapsed,env);
            return;
        }
        int accentRgb = resolveAccentRgb(scene);
        float cutCurtain = ClientCinematicManager.computeCutCurtainAlpha(scene.type, elapsed, scene.preDelayTicks());
        if (cutCurtain > 0.01F) {
            int curtainA = (int) (255.0F * cutCurtain);
            guiGraphics.fill(0, 0, sw, sh, (curtainA << 24));
        }

        float sp = scene.showcaseProgress(pt);
        float flash = ClientCinematicManager.computeImpactFlash(scene, elapsed, sp);
        if (flash > 0.01F) {
            float maxAlpha = SAOClientConfig.isReducedFlash() ? 0.30F : 0.62F;
            int flashA = (int) (255.0F * flash * maxAlpha);
            int flashRgb = switch (scene.type) {
                case FLOOR_CLEAR, AINCRAD_ENDING -> 0xFFF4D0;
                case WINTER_BURST -> 0xE6F7FF;
                case SWORD_SKILL_ULTIMATE -> scene.skillProfile != null ? scene.skillProfile.flashRgb() : 0xFFFFFF;
                default -> 0xFF3A3A;
            };
            guiGraphics.fill(0, 0, sw, sh, (flashA << 24) | flashRgb);
        }

        // 1. Letterbox bars trên & dưới + viền sáng SAO
        int maxBarH = switch (scene.type) {
            case BOSS_INTRO -> Math.max(28, (int) (sh * 0.115F));
            case BOSS_PHASE_TRANSITION -> Math.max(20, (int) (sh * 0.085F));
            case FLOOR_CLEAR -> Math.max(24, (int) (sh * 0.095F));
            case AINCRAD_ENDING -> Math.max(32, (int) (sh * 0.130F));
            case WINTER_BURST, SWORD_SKILL_ULTIMATE -> Math.max(16, (int) (sh * 0.068F));
            case STOP -> 0;
        };
        int barH = Math.round(maxBarH * env);
        if (barH > 0) {
            int barBaseRgb = switch (scene.type) {
                case WINTER_BURST -> 0x050C1B;
                case SWORD_SKILL_ULTIMATE -> scene.skillProfile != null ? scene.skillProfile.barBgRgb() : 0x050C1B;
                default -> 0x000000;
            };
            int bgColor = ((int) (228 * env) << 24) | barBaseRgb;
            int lineColor = ((int) (210 * env) << 24) | accentRgb;
            guiGraphics.fill(0, 0, sw, barH, bgColor);
            guiGraphics.fill(0, barH - 1, sw, barH, lineColor);
            guiGraphics.fill(0, sh - barH, sw, sh, bgColor);
            guiGraphics.fill(0, sh - barH, sw, sh - barH + 1, lineColor);
        }

        // 2. Render nội dung riêng cho từng loại cảnh
        switch (scene.type) {
            case BOSS_INTRO -> renderBossIntro(guiGraphics, font, sw, sh, scene, elapsed, env, accentRgb);
            case BOSS_PHASE_TRANSITION -> renderPhaseTransition(guiGraphics, font, sw, sh, scene, elapsed, env, accentRgb);
            case FLOOR_CLEAR -> renderFloorClear(guiGraphics, font, sw, sh, scene, elapsed, env, accentRgb);
            case AINCRAD_ENDING -> renderAincradEnding(guiGraphics, font, sw, sh, scene, elapsed, env, accentRgb);
            case WINTER_BURST -> renderWinterBurst(guiGraphics, font, sw, sh, scene, elapsed, env, accentRgb);
            case SWORD_SKILL_ULTIMATE -> renderSwordSkillUltimate(guiGraphics, font, sw, sh, scene, elapsed, env, accentRgb);
            case STOP -> {}
        }

        // 3. Gợi ý phím Skip gọn ở góc phải thanh dưới (ẩn ở cutscene kỹ năng ngắn)
        if (scene.type != SceneType.WINTER_BURST
                && scene.type != SceneType.SWORD_SKILL_ULTIMATE
                && scene.skippable && scene.elapsedTicks >= 18 && barH >= 14) {
            int hintA = (int) (185 * env);
            String hint = "[SPACE] Bỏ qua";
            int hw = font.width(hint);
            guiGraphics.drawString(font, hint, sw - hw - 12, sh - (barH / 2) - 4, (hintA << 24) | 0xCCCCCC, false);
        }
    };

    private static void renderBossIntro(
            GuiGraphics g, Font font, int sw, int sh,
            ActiveScene scene, float elapsed, float env, int accentRgb
    ) {
        // Đợi camera cắt hẳn sang Boss + delay ngắn (~0.3s) rồi Title Card mới đập xuống (kiểu Elden Ring / Monster Hunter)
        float cardStart = scene.preDelayTicks() + 6.0F;
        if (elapsed < cardStart) return;
        float wipe = ClientCinematicManager.smoothstep(Mth.clamp((elapsed - cardStart) / 14.0F, 0.0F, 1.0F));
        // Mờ dần trước khi camera bay về người chơi
        float fadeOutStart = Math.max(cardStart + 18.0F, scene.durationTicks - scene.returnTicks() - 4.0F);
        float cardFadeOut = elapsed > fadeOutStart
                ? 1.0F - ClientCinematicManager.smoothstep(Mth.clamp((elapsed - fadeOutStart) / 14.0F, 0.0F, 1.0F))
                : 1.0F;
        float textAlpha = env * wipe * cardFadeOut;
        if (textAlpha <= 0.02F) return;

        // Đặt thấp xuống phần dưới khung hình để con Boss đứng trọn tâm không bị che
        int cy = (int) (sh * 0.74F);
        String floorTag = scene.floorNumber > 0
                ? "« FLOOR " + scene.floorNumber + " BOSS »"
                : "« FLOOR BOSS »";
        String title = scene.title.isEmpty() ? "FLOOR BOSS" : scene.title;
        String sub = scene.subtitle;

        int cardW = Math.min(sw - 36, Math.max(260, Math.max(font.width(title) * 2 + 48, font.width(sub) + 40)));
        int revealW = Math.max(4, Math.round(cardW * wipe));
        int left = (sw - revealW) / 2;
        int cardH = 54;
        int top = cy - cardH / 2;

        // Nền tối bán trong suốt + khung viền đỏ SAO
        int panelBg = ((int) (185 * textAlpha) << 24) | 0x0B090C;
        int borderCol = ((int) (235 * textAlpha) << 24) | accentRgb;
        g.fill(left, top, left + revealW, top + cardH, panelBg);
        g.fill(left, top, left + revealW, top + 2, borderCol);
        g.fill(left, top + cardH - 2, left + revealW, top + cardH, borderCol);

        // Nẹp dọc 2 bên phong cách SAO
        if (wipe > 0.6F) {
            g.fill(left - 5, top + 4, left - 2, top + cardH - 4, borderCol);
            g.fill(left + revealW + 2, top + 4, left + revealW + 5, top + cardH - 4, borderCol);
        }

        int ta = (int) (255 * textAlpha);
        int tagCol = (ta << 24) | 0xFF6B6B;
        int titleCol = (ta << 24) | 0xFFFFFF;
        int subCol = (ta << 24) | 0xE2D5D5;

        g.drawCenteredString(font, floorTag, sw / 2, top + 5, tagCol);

        // Scale 1.35x cho tên Boss nổi bật
        g.pose().pushPose();
        g.pose().translate(sw / 2.0F, top + 19.0F, 0.0F);
        g.pose().scale(1.35F, 1.35F, 1.0F);
        g.drawCenteredString(font, title, 0, 0, titleCol);
        g.pose().popPose();

        if (!sub.isEmpty()) {
            g.drawCenteredString(font, sub, sw / 2, top + 39, subCol);
        }

        // Huy hiệu Anti-Crystal nhấp nháy ở thanh trên để không che mặt Boss
        if (!scene.extraInfo.isEmpty()) {
            float pulse = 0.65F + 0.35F * (float) Math.sin(elapsed * 0.45F);
            int warnA = (int) (240 * textAlpha * pulse);
            String badge = "⚠ " + scene.extraInfo;
            int bw = font.width(badge) + 16;
            int bx = (sw - bw) / 2;
            int by = Math.max(32, (int) (sh * 0.135F));
            g.fill(bx, by, bx + bw, by + 14, ((int) (155 * textAlpha) << 24) | 0x2A0707);
            g.renderOutline(bx, by, bw, 14, (warnA << 24) | 0xFF4242);
            g.drawCenteredString(font, badge, sw / 2, by + 3, (warnA << 24) | 0xFFB8B8);
        }
    }

    private static void renderPhaseTransition(
            GuiGraphics g, Font font, int sw, int sh,
            ActiveScene scene, float elapsed, float env, int accentRgb
    ) {
        // Hiện banner ngay sau nhịp cắt cận cảnh Boss, đặt phía dưới thấp để thấy trọn Boss chuyển thế
        float cardStart = scene.preDelayTicks() + 2.0F;
        if (elapsed < cardStart) return;
        float wipe = ClientCinematicManager.smoothstep(Mth.clamp((elapsed - cardStart) / 8.0F, 0.0F, 1.0F));
        float alpha = env * wipe;
        if (alpha <= 0.02F) return;

        String title = scene.title.isEmpty() ? "« PHASE " + scene.phaseNumber + " »" : scene.title;
        String sub = scene.subtitle;
        int w = Math.min(sw - 32, Math.max(220, Math.max(font.width(title) + 44, font.width(sub) + 32)));
        int rw = Math.max(4, Math.round(w * wipe));
        int x = (sw - rw) / 2;
        int y = (int) (sh * 0.74F);
        int h = 38;

        int bg = ((int) (190 * alpha) << 24) | 0x160709;
        int edge = ((int) (240 * alpha) << 24) | accentRgb;
        g.fill(x, y, x + rw, y + h, bg);
        g.fill(x, y, x + rw, y + 2, edge);
        g.fill(x, y + h - 2, x + rw, y + h, edge);

        int a = (int) (255 * alpha);
        g.drawCenteredString(font, title, sw / 2, y + 7, (a << 24) | 0xFFD166);
        if (!sub.isEmpty()) {
            g.drawCenteredString(font, sub, sw / 2, y + 22, (a << 24) | 0xFFF0F0);
        }
    }

    private static void renderFloorClear(
            GuiGraphics g, Font font, int sw, int sh,
            ActiveScene scene, float elapsed, float env, int accentRgb
    ) {
        float cardStart = scene.preDelayTicks();
        if (elapsed < cardStart) return;
        float wipe = ClientCinematicManager.smoothstep(Mth.clamp((elapsed - cardStart) / 14.0F, 0.0F, 1.0F));
        float alpha = env * wipe;
        if (alpha <= 0.02F) return;

        int cy = (int) (sh * 0.34F);
        String header = scene.title.isEmpty() ? "CONGRATULATIONS" : scene.title;
        String floorLabel = scene.floorNumber > 0 ? "« FLOOR " + scene.floorNumber + " CLEARED »" : "« BOSS CLEARED »";
        String sub = scene.subtitle;
        String la = scene.extraInfo;

        int cardW = Math.min(sw - 32, Math.max(280, Math.max(font.width(sub) + 36, font.width(la) + 40)));
        int rw = Math.max(4, Math.round(cardW * wipe));
        int left = (sw - rw) / 2;
        int cardH = la.isEmpty() ? 56 : 74;
        int top = cy - cardH / 2;

        // Khung trắng-vàng-lam chuẩn HUD SAO
        int panelBg = ((int) (185 * alpha) << 24) | 0x0C131A;
        int goldBorder = ((int) (240 * alpha) << 24) | accentRgb;
        int cyanGlow = ((int) (215 * alpha) << 24) | 0x6BE5FF;

        g.fill(left, top, left + rw, top + cardH, panelBg);
        g.fill(left, top, left + rw, top + 2, goldBorder);
        g.fill(left, top + cardH - 2, left + rw, top + cardH, cyanGlow);

        int a = (int) (255 * alpha);
        g.drawCenteredString(font, floorLabel, sw / 2, top + 6, (a << 24) | 0x7CEBFF);

        g.pose().pushPose();
        g.pose().translate(sw / 2.0F, top + 19.0F, 0.0F);
        g.pose().scale(1.45F, 1.45F, 1.0F);
        g.drawCenteredString(font, header, 0, 0, (a << 24) | 0xFFE27A);
        g.pose().popPose();

        if (!sub.isEmpty()) {
            g.drawCenteredString(font, sub, sw / 2, top + 38, (a << 24) | 0xF0F6FA);
        }
        if (!la.isEmpty()) {
            int laW = Math.min(rw - 12, font.width(la) + 20);
            int laX = (sw - laW) / 2;
            int laY = top + 53;
            g.fill(laX, laY, laX + laW, laY + 15, ((int) (175 * alpha) << 24) | 0x261B05);
            g.renderOutline(laX, laY, laW, 15, (a << 24) | 0xF5C542);
            g.drawCenteredString(font, "★ " + la + " ★", sw / 2, laY + 4, (a << 24) | 0xFFE996);
        }
    }

    private static void renderAincradEnding(
            GuiGraphics g, Font font, int sw, int sh,
            ActiveScene scene, float elapsed, float env, int accentRgb
    ) {
        // Phủ ánh hoàng hôn ấm nhẹ
        int tintA = (int) (52 * env);
        g.fill(0, 0, sw, sh, (tintA << 24) | 0xD46A28);

        // Vẽ mảnh đa giác sáng trôi lên trên nền HUD (Aincrad tan rã)
        for (int i = 0; i < 18; i++) {
            float seed = i * 37.3F;
            float speed = 0.55F + (i % 5) * 0.18F;
            int px = (int) ((Math.sin(seed + elapsed * 0.015F) * 0.45F + 0.5F) * sw);
            int py = sh - (int) (((elapsed * speed * 2.2F + seed * 11.0F) % (sh + 24)) - 12);
            int size = 2 + (i % 3);
            int pAlpha = (int) ((110 + (i % 4) * 30) * env);
            int pColor = (i % 2 == 0) ? 0xFFE29A : 0x8DE8FF;
            g.fill(px, py, px + size, py + size, (pAlpha << 24) | pColor);
        }

        // Xác định cue hiện tại theo timeline
        EndingCue activeCue = null;
        for (EndingCue cue : ENDING_CUES) {
            if (elapsed >= cue.startTick() && elapsed < cue.endTick()) {
                activeCue = cue;
                break;
            }
        }

        // Tiêu đề trung tâm ở 85 tick đầu: THE GAME HAS BEEN CLEARED
        if (elapsed >= 8.0F && elapsed <= 96.0F) {
            float localFade = Math.min(
                    ClientCinematicManager.smoothstep(Mth.clamp((elapsed - 8.0F) / 14.0F, 0.0F, 1.0F)),
                    ClientCinematicManager.smoothstep(Mth.clamp((96.0F - elapsed) / 14.0F, 0.0F, 1.0F))
            );
            int a = (int) (255 * localFade);
            if (a > 6) {
                int cy = (int) (sh * 0.36F);
                int w = Math.min(sw - 36, Math.max(300, font.width(scene.subtitle) + 44));
                int x = (sw - w) / 2;
                g.fill(x, cy - 26, x + w, cy + 30, ((int) (180 * localFade) << 24) | 0x120B08);
                g.fill(x, cy - 26, x + w, cy - 24, (a << 24) | accentRgb);
                g.fill(x, cy + 28, x + w, cy + 30, (a << 24) | 0x8DE8FF);

                g.pose().pushPose();
                g.pose().translate(sw / 2.0F, cy - 14.0F, 0.0F);
                g.pose().scale(1.5F, 1.5F, 1.0F);
                g.drawCenteredString(font, scene.title, 0, 0, (a << 24) | 0xFFE696);
                g.pose().popPose();

                g.drawCenteredString(font, scene.subtitle, sw / 2, cy + 12, (a << 24) | 0xFFFFFF);
            }
        }

        // Thanh phụ đề / diễn biến phía dưới
        if (activeCue != null) {
            float cueFade = Math.min(
                    ClientCinematicManager.smoothstep(Mth.clamp((elapsed - activeCue.startTick()) / 10.0F, 0.0F, 1.0F)),
                    ClientCinematicManager.smoothstep(Mth.clamp((activeCue.endTick() - elapsed) / 10.0F, 0.0F, 1.0F))
            );
            int a = (int) (255 * cueFade * env);
            if (a > 6) {
                int subW = Math.min(sw - 32, Math.max(240, font.width(activeCue.body()) + 34));
                int subX = (sw - subW) / 2;
                int subY = (int) (sh * 0.74F);
                g.fill(subX, subY, subX + subW, subY + 34, ((int) (175 * cueFade * env) << 24) | 0x0E0A09);
                g.renderOutline(subX, subY, subW, 34, (a << 24) | accentRgb);
                g.drawCenteredString(font, "« " + activeCue.header() + " »", sw / 2, subY + 5, (a << 24) | 0xFFD97D);
                g.drawCenteredString(font, activeCue.body(), sw / 2, subY + 19, (a << 24) | 0xFFFFFF);
            }
        }
    }

    private static void renderWinterBurst(
            GuiGraphics g, Font font, int sw, int sh,
            ActiveScene scene, float elapsed, float env, int accentRgb
    ) {
        if (scene.phaseNumber == com.saofulldive.common.combat.winter.WinterCadenceTiming.VERDICT) return;
        int barH = Math.round(Math.max(16, (int) (sh * 0.068F)) * env);
        String title = net.minecraft.client.resources.language.I18n.get("hud.sao_fulldive.winter."
                + (scene.phaseNumber == 2 ? "celestial" : "aurora"));
        renderMinimalAnimeCallout(
                g, font, sw, sh, barH, scene, elapsed, env,
                scene.extraInfo.isEmpty() ? "WINTER CADENCE" : scene.extraInfo,
                title,
                accentRgb, 0xBAE6FD
        );
    }

    private static void renderSwordSkillUltimate(
            GuiGraphics g, Font font, int sw, int sh,
            ActiveScene scene, float elapsed, float env, int accentRgb
    ) {
        CutsceneProfile profile = scene.skillProfile;
        int flashRgb = profile != null ? profile.flashRgb() : 0xFFFFFF;
        int barH = Math.round(Math.max(16, (int) (sh * 0.068F)) * env);

        String tag = scene.extraInfo.isEmpty() ? "SYSTEM CALL · ENHANCE ARMAMENT" : scene.extraInfo;
        String title = scene.title.isEmpty() ? "ARMAMENT FULL CONTROL ART" : scene.title;
        renderMinimalAnimeCallout(g, font, sw, sh, barH, scene, elapsed, env, tag, title, accentRgb, flashRgb);
    }

    /**
     * Minimalist SAO:LR / Genshin Finish Art typography tucked cleanly above the bottom letterbox bar
     * (no heavy bordered dark box covering the action).
     */
    private static void renderMinimalAnimeCallout(
            GuiGraphics g, Font font, int sw, int sh, int barH,
            ActiveScene scene, float elapsed, float env,
            String tag, String title, int accentRgb, int highlightRgb
    ) {
        float fadeIn = ClientCinematicManager.smoothstep(Mth.clamp((elapsed - 1.5F) / 5.5F, 0.0F, 1.0F));
        float fadeOutStart = Math.max(12.0F, scene.durationTicks - scene.returnTicks() - 3.0F);
        float fadeOut = elapsed > fadeOutStart
                ? 1.0F - ClientCinematicManager.smoothstep(Mth.clamp((elapsed - fadeOutStart) / 7.0F, 0.0F, 1.0F))
                : 1.0F;
        float alpha = env * fadeIn * fadeOut;
        if (alpha <= 0.03F) return;

        int ta = Mth.clamp((int) (255.0F * alpha), 0, 255);
        int lineW = Math.min(sw - 64, Math.max(140, font.width(title) + 48));
        int revealW = Math.max(4, Math.round(lineW * fadeIn));
        int cx = sw / 2;
        int baseY = sh - barH - 25;

        // Soft feathered bottom scrim (no sharp border box)
        g.fillGradient(cx - revealW / 2 - 16, baseY - 3, cx + revealW / 2 + 16, baseY + 23,
                0x00000000, ((int) (95 * alpha) << 24) | 0x040712);
        // Razor thin luminous accent rule
        g.fill(cx - revealW / 2, baseY + 11, cx + revealW / 2, baseY + 12, ((int) (220 * alpha) << 24) | accentRgb);

        g.drawCenteredString(font, "« " + tag + " »", cx, baseY, (ta << 24) | highlightRgb);
        g.drawCenteredString(font, title, cx, baseY + 14, (ta << 24) | 0xFFFFFF);
    }

    private static int resolveAccentRgb(ActiveScene scene) {
        if (scene.type == SceneType.SWORD_SKILL_ULTIMATE && scene.skillProfile != null) {
            return scene.skillProfile.accentRgb();
        }
        return switch (scene.type) {
            case BOSS_INTRO -> 0xE53935;
            case BOSS_PHASE_TRANSITION -> 0xFF7043;
            case FLOOR_CLEAR -> 0xF5C542;
            case AINCRAD_ENDING -> 0xFFA73B;
            case WINTER_BURST -> 0x7DD3FC;
            case SWORD_SKILL_ULTIMATE -> 0xFFD700;
            case STOP -> 0xFFFFFF;
        };
    }
}
