package com.saofulldive.client.compat.cinematic;

import com.mojang.blaze3d.vertex.PoseStack;
import com.saofulldive.common.inventory.SaoMonumentMenu;
import com.saofulldive.common.network.packet.s2c.OpenMonumentScreenS2CPacket;
import com.saofulldive.core.config.SAOClientConfig;
import dev.dyslexic.cinematic.api.client.AddonMenuStation;
import dev.dyslexic.cinematic.client.Anim;
import dev.dyslexic.cinematic.client.CameraRig;
import dev.dyslexic.cinematic.client.Fx;
import dev.dyslexic.cinematic.client.Scene;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.List;

/**
 * First-person cinematic inspection scene for the Black Iron Palace Monument of Life
 * ({@code sao_fulldive:monument_of_life}).
 * Uses an orthonormal {@link SaoCinematicRenderUtil.HoloPlane} anchored directly on the
 * obsidian stele front face (properly oriented across all 4 cardinal facings) with unified
 * ray-plane hit testing for Living/Fallen & Boss Clear tabs, clickable scroll arrows, and
 * live Cardinal Death Game statistics.
 */
public final class SaoMonumentStation extends AddonMenuStation<SaoMonumentMenu> {

    private static final int VISIBLE_ROWS = 7;
    private static final float PX_SCALE = 0.0030F;
    private static final float HALF_W = 124.0F;
    private static final float HALF_H = 114.0F;

    private static final float TAB_Y0 = -80.0F;
    private static final float TAB_Y1 = -62.0F;
    private static final float TAB0_X0 = -114.0F;
    private static final float TAB0_X1 = -3.0F;
    private static final float TAB1_X0 = 3.0F;
    private static final float TAB1_X1 = 114.0F;

    private static final float ROW_X0 = -114.0F;
    private static final float ROW_X1 = 98.0F;
    private static final float ROW_START_Y = -54.0F;
    private static final float ROW_HEIGHT = 18.0F;
    private static final float ROW_STEP = 20.5F;

    private static final float SCROLL_X0 = 102.0F;
    private static final float SCROLL_X1 = 115.0F;
    private static final float SCROLL_UP_Y0 = -54.0F;
    private static final float SCROLL_UP_Y1 = -40.0F;
    private static final float SCROLL_DN_Y0 = 72.0F;
    private static final float SCROLL_DN_Y1 = 86.0F;

    private enum HoverPart {
        NONE, TAB_PLAYERS, TAB_BOSSES, SCROLL_UP, SCROLL_DOWN
    }

    @Nullable
    private static volatile OpenMonumentScreenS2CPacket cachedLedger;

    private final Vec3 faceCenter;
    private final SaoCinematicRenderUtil.HoloPlane stelePlane;
    private int activeTab = 0; // 0 = Players, 1 = Boss Clears
    private int scrollOffset = 0;
    private HoverPart hoverPart = HoverPart.NONE;
    private float hoverPx = 0.0F;
    private float hoverPy = 0.0F;
    private boolean cursorOnStele = false;
    private double openedAt = -1.0D;
    private double clickPulseAt = -10.0D;
    private int moteTick = 0;

    public SaoMonumentStation(BlockPos pos, Direction side) {
        super(pos, side, SaoMonumentMenu.class, 0);
        // Monument front face sits ~0.41 blocks out from block center; lift slightly to natural eye line
        this.faceCenter = Vec3.atCenterOf(pos).add(side().scale(0.415D)).add(0.0D, 0.14D, 0.0D);
        this.stelePlane = SaoCinematicRenderUtil.HoloPlane.create(this.faceCenter, right(), side(), 0.0D, 0.0D, PX_SCALE);
    }

    public static boolean tryConsumePacket(Object packet) {
        if (!(packet instanceof OpenMonumentScreenS2CPacket msg)) {
            return false;
        }
        cachedLedger = msg;
        return Scene.active() && Scene.station(SaoMonumentStation.class) != null;
    }

    @Override
    public boolean workable(Vec3 feet) {
        if (!SAOClientConfig.isCinematicInteractionsEnabled()) {
            return false;
        }
        return super.workable(feet);
    }

    @Override
    public boolean showsInventory() {
        return false;
    }

    @Override
    public boolean workOnTop() {
        return false;
    }

    @Override
    public Vec3 center() {
        return this.faceCenter;
    }

    @Override
    public Vec3 workPoint() {
        return this.faceCenter;
    }

    @Override
    public List<Vec3> workSamples() {
        Vec3 c = this.faceCenter.add(side().scale(0.06D));
        Vec3 r = right().scale(0.28D);
        return List.of(c, c.add(r), c.subtract(r), c.add(0.0D, 0.22D, 0.0D), c.add(0.0D, -0.22D, 0.0D));
    }

    @Override
    public SoundEvent touchSound() {
        return SoundEvents.POLISHED_DEEPSLATE_STEP;
    }

    @Override
    public List<Vec3> approach(LocalPlayer player) {
        Vec3 dest = new Vec3(
                this.faceCenter.x + this.side.getStepX() * 0.96D,
                player.getY(),
                this.faceCenter.z + this.side.getStepZ() * 0.96D
        );
        return Math.hypot(dest.x - player.getX(), dest.z - player.getZ()) > 0.06D
                ? List.of(dest)
                : List.of();
    }

    @Override
    public CameraRig.Pose lean() {
        Vec3 camPos = this.faceCenter.add(side().scale(0.84D)).add(0.0D, 0.06D, 0.0D);
        Vec3 lookAt = this.faceCenter;
        return SaoCinematicRenderUtil.lookPose(camPos, lookAt);
    }

    @Override
    public double leanFov() {
        return 58.0D;
    }

    @Override
    public float bodyPitch() {
        return 6.0F;
    }

    @Override
    public Vec3 rest(boolean rightHand) {
        return this.faceCenter
                .add(side().scale(0.36D))
                .add(right().scale(rightHand ? 0.30D : -0.30D))
                .add(0.0D, -0.30D, 0.0D);
    }

    @Override
    protected Vec3 restPoint(int slotIndex) {
        return this.faceCenter;
    }

    @Override
    public void beforeFrame() {
        super.beforeFrame();
        if (this.openedAt < 0.0D) {
            this.openedAt = Scene.clock();
        }
    }

    @Override
    public void clearCursor() {
        super.clearCursor();
        this.hoverPart = HoverPart.NONE;
        this.cursorOnStele = false;
    }

    @Override
    public void updateCursor(boolean overPanel) {
        clearCursor();
        if (overPanel || menu() == null) return;

        double[] hit = this.stelePlane.hitPixels();
        if (hit == null || Math.abs(hit[0]) > HALF_W + 4.0D || Math.abs(hit[1]) > HALF_H + 4.0D) {
            return;
        }
        double px = hit[0];
        double py = hit[1];
        this.cursorOnStele = true;
        this.hoverPx = (float) Mth.clamp(px, -HALF_W, HALF_W);
        this.hoverPy = (float) Mth.clamp(py, -HALF_H, HALF_H);
        this.aim = this.stelePlane.worldPoint(this.hoverPx, this.hoverPy, 0.08D);

        if (py >= TAB_Y0 && py <= TAB_Y1) {
            if (px >= TAB0_X0 && px <= TAB0_X1) {
                this.hoverPart = HoverPart.TAB_PLAYERS;
                return;
            }
            if (px >= TAB1_X0 && px <= TAB1_X1) {
                this.hoverPart = HoverPart.TAB_BOSSES;
                return;
            }
        }
        if (px >= SCROLL_X0 - 2.0D && px <= SCROLL_X1 + 2.0D) {
            if (py >= SCROLL_UP_Y0 && py <= SCROLL_UP_Y1) {
                this.hoverPart = HoverPart.SCROLL_UP;
                return;
            }
            if (py >= SCROLL_DN_Y0 && py <= SCROLL_DN_Y1) {
                this.hoverPart = HoverPart.SCROLL_DOWN;
            }
        }
    }

    private int totalEntries() {
        OpenMonumentScreenS2CPacket data = cachedLedger;
        if (data == null) return 0;
        return this.activeTab == 0 ? data.players().size() : data.bosses().size();
    }

    @Override
    public void scroll(double delta) {
        int maxScroll = Math.max(0, totalEntries() - VISIBLE_ROWS);
        if (delta < 0.0D) {
            this.scrollOffset = Math.min(maxScroll, this.scrollOffset + 1);
        } else if (delta > 0.0D) {
            this.scrollOffset = Math.max(0, this.scrollOffset - 1);
        }
    }

    @Override
    public Vec3 handTarget(Vec3 aim, Vec3 shoulder, boolean carrying, double tap) {
        return aim.add(side().scale(0.06D - 0.04D * tap));
    }

    @Override
    public Vec3 heldItemPoint(Vec3 hand, Vec3 shoulder) {
        return hand;
    }

    @Override
    protected void act(int button, boolean shift) {
        if (button != 0) return;
        switch (this.hoverPart) {
            case TAB_PLAYERS -> {
                this.clickPulseAt = Scene.clock();
                if (this.activeTab != 0) {
                    this.activeTab = 0;
                    this.scrollOffset = 0;
                    SaoCinematicRenderUtil.playLocalSound(this.faceCenter, SoundEvents.AMETHYST_BLOCK_CHIME, 0.55F, 1.35F);
                }
            }
            case TAB_BOSSES -> {
                this.clickPulseAt = Scene.clock();
                if (this.activeTab != 1) {
                    this.activeTab = 1;
                    this.scrollOffset = 0;
                    SaoCinematicRenderUtil.playLocalSound(this.faceCenter, SoundEvents.AMETHYST_BLOCK_CHIME, 0.55F, 1.20F);
                }
            }
            case SCROLL_UP -> {
                this.clickPulseAt = Scene.clock();
                this.scrollOffset = Math.max(0, this.scrollOffset - 1);
                SaoCinematicRenderUtil.playLocalSound(this.faceCenter, SoundEvents.UI_BUTTON_CLICK.value(), 0.30F, 1.4F);
            }
            case SCROLL_DOWN -> {
                this.clickPulseAt = Scene.clock();
                int maxScroll = Math.max(0, totalEntries() - VISIBLE_ROWS);
                this.scrollOffset = Math.min(maxScroll, this.scrollOffset + 1);
                SaoCinematicRenderUtil.playLocalSound(this.faceCenter, SoundEvents.UI_BUTTON_CLICK.value(), 0.30F, 1.2F);
            }
            case NONE -> {}
        }
    }

    @Override
    public void tick() {
        super.tick();
        this.moteTick++;
        if (this.moteTick % 8 == 0) {
            Fx.motes(this.faceCenter.add(0.0D, -0.20D, 0.0D), 0.36D, 2, 0.28F, 0.80F, 1.0F, 0.22D);
        }
    }

    @Override
    public void renderScene(PoseStack poseStack, MultiBufferSource buffers, Camera camera, int packedLight) {
        Vec3 camPos = camera.getPosition();
        double clk = Scene.clock();
        float openT = this.openedAt < 0.0D
                ? 1.0F
                : (float) Anim.outCubic(Anim.window(clk - this.openedAt, 0.0D, 0.28D));
        Font font = Minecraft.getInstance().font;
        OpenMonumentScreenS2CPacket data = cachedLedger;

        this.stelePlane.pushToPoseAnimated(poseStack, camPos, 0.92F + 0.08F * openT, 0.45F + 0.55F * openT, 0.0F);
        Matrix4f mat = poseStack.last().pose();

        SaoCinematicRenderUtil.drawSaoHoloWindow(
                buffers, mat, -HALF_W, -HALF_H, HALF_W, HALF_H,
                0xDC090D15, 0xBB38BDF8, 0xFF7DD3FC, openT, clk
        );

        // Engraved obsidian header
        SaoCinematicRenderUtil.fillGlassRect(buffers, mat, -HALF_W + 2.0F, -HALF_H + 2.0F, HALF_W - 2.0F, -86.0F,
                -1.8F, SaoCinematicRenderUtil.scaleAlpha(0xE00F1B2B, openT));
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                "✦ ĐÀI TƯỞNG NIỆM SINH MỆNH · CUNG ĐIỆN SẮT ĐEN ✦",
                0.0F, -108.0F, 236, SaoCinematicRenderUtil.scaleAlpha(0xFF7DD3FC, openT));

        if (data != null) {
            long alive = data.players().stream().filter(OpenMonumentScreenS2CPacket.PlayerEntry::alive).count();
            long fallen = data.players().size() - alive;
            String statLine = String.format("Sống sót: %d  ·  Đã ngã xuống: %d  ·  Boss đã diệt: %d",
                    alive, fallen, data.bosses().size());
            SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                    statLine, 0.0F, -96.0F, 232, SaoCinematicRenderUtil.scaleAlpha(0xFFCBD5E1, openT));
        } else {
            SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                    "Đang đồng bộ sổ sinh mệnh Cardinal...",
                    0.0F, -96.0F, 232, SaoCinematicRenderUtil.scaleAlpha(0xFF94A3B8, openT));
        }

        // Two carved tabs
        drawTab(buffers, mat, font, TAB0_X0, TAB0_X1, "✦ Danh Sách Sinh Mệnh",
                this.activeTab == 0, this.hoverPart == HoverPart.TAB_PLAYERS, openT);
        drawTab(buffers, mat, font, TAB1_X0, TAB1_X1, "★ Vinh Danh Diệt Boss",
                this.activeTab == 1, this.hoverPart == HoverPart.TAB_BOSSES, openT);

        // Rows
        int total = totalEntries();
        if (data == null) {
            SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                    "Đang chờ dữ liệu từ máy chủ...", -8.0F, 10.0F, 200,
                    SaoCinematicRenderUtil.scaleAlpha(0xFF94A3B8, openT));
        } else if (this.activeTab == 0) {
            List<OpenMonumentScreenS2CPacket.PlayerEntry> list = data.players();
            if (list.isEmpty()) {
                SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                        "Chưa ghi nhận người chơi nào.", -8.0F, 10.0F, 200,
                        SaoCinematicRenderUtil.scaleAlpha(0xFF94A3B8, openT));
            } else {
                int end = Math.min(list.size(), this.scrollOffset + VISIBLE_ROWS);
                for (int i = this.scrollOffset; i < end; i++) {
                    var pe = list.get(i);
                    float y0 = ROW_START_Y + (i - this.scrollOffset) * ROW_STEP;
                    float y1 = y0 + ROW_HEIGHT;
                    int bg = pe.alive() ? 0xC40D1826 : 0xC8240E12;
                    int border = pe.alive() ? 0x7738BDF8 : 0x88F87171;
                    SaoCinematicRenderUtil.fillGlassRect(buffers, mat, ROW_X0, y0, ROW_X1, y1,
                            -1.4F, SaoCinematicRenderUtil.scaleAlpha(bg, openT));
                    SaoCinematicRenderUtil.drawBorder(buffers, mat, ROW_X0, y0, ROW_X1, y1,
                            -0.8F, 0.7F, SaoCinematicRenderUtil.scaleAlpha(border, openT), true);
                    String line = pe.alive()
                            ? ("§a● §f" + pe.name())
                            : ("§4✖ §c§m" + pe.name() + "§r §7(" + pe.deathCause() + ")");
                    SaoCinematicRenderUtil.drawClippedText(font, buffers, mat, line,
                            ROW_X0 + 5.0F, y0 + 5.0F, 148, SaoCinematicRenderUtil.scaleAlpha(0xFFFFFFFF, openT));
                    SaoCinematicRenderUtil.drawRightClippedText(font, buffers, mat,
                            pe.alive() ? "CÒN SỐNG" : "ĐÃ MẤT", ROW_X1 - 5.0F, y0 + 5.0F, 52,
                            SaoCinematicRenderUtil.scaleAlpha(pe.alive() ? 0xFF4ADE80 : 0xFFF87171, openT));
                }
            }
        } else {
            List<OpenMonumentScreenS2CPacket.BossEntry> list = data.bosses();
            if (list.isEmpty()) {
                SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                        "Chưa có Boss Tầng nào bị chinh phục.", -8.0F, 10.0F, 200,
                        SaoCinematicRenderUtil.scaleAlpha(0xFF94A3B8, openT));
            } else {
                int end = Math.min(list.size(), this.scrollOffset + VISIBLE_ROWS);
                for (int i = this.scrollOffset; i < end; i++) {
                    var be = list.get(i);
                    float y0 = ROW_START_Y + (i - this.scrollOffset) * ROW_STEP;
                    float y1 = y0 + ROW_HEIGHT;
                    SaoCinematicRenderUtil.fillGlassRect(buffers, mat, ROW_X0, y0, ROW_X1, y1,
                            -1.4F, SaoCinematicRenderUtil.scaleAlpha(0xC61A1610, openT));
                    SaoCinematicRenderUtil.drawBorder(buffers, mat, ROW_X0, y0, ROW_X1, y1,
                            -0.8F, 0.7F, SaoCinematicRenderUtil.scaleAlpha(0x88F7B02D, openT), true);
                    String left = "§6[T" + be.floor() + "] §f" + be.bossName();
                    SaoCinematicRenderUtil.drawClippedText(font, buffers, mat, left,
                            ROW_X0 + 5.0F, y0 + 5.0F, 134, SaoCinematicRenderUtil.scaleAlpha(0xFFFFFFFF, openT));
                    SaoCinematicRenderUtil.drawRightClippedText(font, buffers, mat,
                            "★ " + be.killerName(), ROW_X1 - 5.0F, y0 + 5.0F, 68,
                            SaoCinematicRenderUtil.scaleAlpha(0xFF4ADE80, openT));
                }
            }
        }

        // Scrollbar + arrows
        drawScrollBtn(buffers, mat, font, SCROLL_UP_Y0, SCROLL_UP_Y1, "▲",
                this.scrollOffset > 0, this.hoverPart == HoverPart.SCROLL_UP, openT);
        drawScrollBtn(buffers, mat, font, SCROLL_DN_Y0, SCROLL_DN_Y1, "▼",
                this.scrollOffset + VISIBLE_ROWS < total, this.hoverPart == HoverPart.SCROLL_DOWN, openT);

        float trackY0 = SCROLL_UP_Y1 + 3.0F;
        float trackY1 = SCROLL_DN_Y0 - 3.0F;
        SaoCinematicRenderUtil.fillGlassRect(buffers, mat, SCROLL_X0 + 3.0F, trackY0, SCROLL_X1 - 3.0F, trackY1,
                -1.6F, SaoCinematicRenderUtil.scaleAlpha(0xAA0F172A, openT));
        if (total > VISIBLE_ROWS) {
            float trackH = trackY1 - trackY0;
            float thumbH = Math.max(14.0F, trackH * (VISIBLE_ROWS / (float) total));
            float ratio = this.scrollOffset / (float) (total - VISIBLE_ROWS);
            float ty0 = trackY0 + (trackH - thumbH) * ratio;
            SaoCinematicRenderUtil.fillGlowRect(buffers, mat, SCROLL_X0 + 2.5F, ty0, SCROLL_X1 - 2.5F, ty0 + thumbH,
                    -0.9F, SaoCinematicRenderUtil.scaleAlpha(0xEE38BDF8, openT));
        }

        // Footer
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                "Click Tab để đổi mục · Lăn chuột hoặc bấm ▲/▼ để cuộn · ESC thoát",
                0.0F, 97.0F, 232, SaoCinematicRenderUtil.scaleAlpha(0xFF94A3B8, openT));

        if (this.cursorOnStele) {
            float pulse = 0.0F;
            double dt = clk - this.clickPulseAt;
            if (dt >= 0.0D && dt < 0.25D) {
                pulse = (float) (1.0D - dt / 0.25D);
            }
            SaoCinematicRenderUtil.drawHoloCursor(buffers, mat, this.hoverPx, this.hoverPy, 2.5F, pulse, openT);
        }

        poseStack.popPose();
    }

    private void drawTab(MultiBufferSource buffers, Matrix4f mat, Font font,
                         float x0, float x1, String label, boolean active, boolean hovered, float alpha) {
        int bg = active ? 0xEC0369A1 : (hovered ? 0xDC1E293B : 0xBA0F172A);
        int border = active ? 0xFF7DD3FC : (hovered ? 0xFF38BDF8 : 0x66475569);
        SaoCinematicRenderUtil.fillGlassRect(buffers, mat, x0, TAB_Y0, x1, TAB_Y1,
                -1.4F, SaoCinematicRenderUtil.scaleAlpha(bg, alpha));
        SaoCinematicRenderUtil.drawBorder(buffers, mat, x0, TAB_Y0, x1, TAB_Y1,
                -0.8F, active ? 1.1F : 0.75F, SaoCinematicRenderUtil.scaleAlpha(border, alpha), true);
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat, label,
                (x0 + x1) * 0.5F, TAB_Y0 + 5.0F, (int) (x1 - x0 - 6.0F),
                SaoCinematicRenderUtil.scaleAlpha(active ? 0xFFFFFFFF : 0xFFCBD5E1, alpha));
    }

    private void drawScrollBtn(MultiBufferSource buffers, Matrix4f mat, Font font,
                               float y0, float y1, String arrow, boolean enabled, boolean hovered, float alpha) {
        int bg = hovered && enabled ? 0xE60284C7 : (enabled ? 0xCC162538 : 0x88101824);
        int border = hovered && enabled ? 0xFF7DD3FC : (enabled ? 0xAA38BDF8 : 0x44475569);
        SaoCinematicRenderUtil.fillGlassRect(buffers, mat, SCROLL_X0, y0, SCROLL_X1, y1,
                -1.4F, SaoCinematicRenderUtil.scaleAlpha(bg, alpha));
        SaoCinematicRenderUtil.drawBorder(buffers, mat, SCROLL_X0, y0, SCROLL_X1, y1,
                -0.8F, 0.75F, SaoCinematicRenderUtil.scaleAlpha(border, alpha), true);
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat, arrow,
                (SCROLL_X0 + SCROLL_X1) * 0.5F, y0 + 3.5F, 12,
                SaoCinematicRenderUtil.scaleAlpha(enabled ? 0xFFFFFFFF : 0xFF475569, alpha));
    }

    @Override
    public void renderWorld(PoseStack poseStack, MultiBufferSource buffers, Vec3 camPos, int packedLight) {
        // Rendered persistently in renderScene()
    }

    @Override
    public void renderScreen(GuiGraphics g, Font font, float presence) {
        // All telemetry is engraved directly on the 3D stele face.
    }

    @Override
    public Component hint() {
        return switch (this.hoverPart) {
            case TAB_PLAYERS -> Component.literal("Click: Xem danh sách Sinh Mệnh (Sống / Đã mất)");
            case TAB_BOSSES -> Component.literal("Click: Xem Bảng Vàng Chiến Công Diệt Boss Tầng");
            case SCROLL_UP, SCROLL_DOWN -> Component.literal("Click hoặc lăn chuột để cuộn danh sách bia đá");
            case NONE -> Component.literal("Click Tab để đổi mục · Lăn chuột để cuộn bia đá · ESC để rời");
        };
    }
}
