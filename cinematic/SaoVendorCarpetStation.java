package com.saofulldive.client.compat.cinematic;

import com.mojang.blaze3d.vertex.PoseStack;
import com.saofulldive.common.inventory.SaoVendorCarpetMenu;
import com.saofulldive.core.config.SAOClientConfig;
import dev.dyslexic.cinematic.api.client.AddonMenuStation;
import dev.dyslexic.cinematic.client.Anim;
import dev.dyslexic.cinematic.client.CameraRig;
import dev.dyslexic.cinematic.client.EnchantFx;
import dev.dyslexic.cinematic.client.Fx;
import dev.dyslexic.cinematic.client.Picking;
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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.List;

/**
 * First-person crouching street-merchant scene for Aincrad's Vendor's Carpet
 * ({@code sao_fulldive:vendors_carpet}) with a diegetic 3D Algade Market hologram console.
 * - Player crouches down low in front of the rug.
 * - Owner can physically place/retrieve merchandise onto the carpet medallion, cycle Col price tiers,
 *   and collect offline Col revenue.
 * - Buyers can inspect merchandise up close with full tooltips and purchase directly with Col.
 */
public final class SaoVendorCarpetStation extends AddonMenuStation<SaoVendorCarpetMenu> {

    private static final float PX_SCALE = 0.0024F;
    private static final float CARD_HALF_W = 104.0F;
    private static final float CARD_HALF_H = 56.0F;

    private static final float BTN_MAIN_X0 = -94.0F;
    private static final float BTN_MAIN_X1 = 94.0F;
    private static final float BTN_MAIN_Y0 = 10.0F;
    private static final float BTN_MAIN_Y1 = 30.0F;

    private static final float BTN_COL_X0 = -94.0F;
    private static final float BTN_COL_X1 = 94.0F;
    private static final float BTN_COL_Y0 = 34.0F;
    private static final float BTN_COL_Y1 = 50.0F;

    private enum Target {
        NONE, RUG_SLOT, BTN_PRICE_OR_BUY, BTN_COLLECT
    }

    private final Vec3 rugTop;
    private final SaoCinematicRenderUtil.HoloPlane marketPlane;
    private Target target = Target.NONE;
    private boolean cursorOnCard = false;
    private float hoverPx = 0.0F;
    private float hoverPy = 0.0F;
    private int seenNonce = -1;
    private double openedAt = -1.0D;
    private double clickPulseAt = -10.0D;
    private double flashAt = -10.0D;
    private int flashColor = 0xFDE047;

    public SaoVendorCarpetStation(BlockPos pos, Direction side) {
        super(pos, side, SaoVendorCarpetMenu.class, 0);
        this.rugTop = new Vec3(pos.getX() + 0.5D, pos.getY() + 0.10D, pos.getZ() + 0.5D);
        this.marketPlane = SaoCinematicRenderUtil.HoloPlane.create(
                this.rugTop.add(side().scale(-0.28D)).add(0.0D, 0.52D, 0.0D),
                right(),
                side(),
                0.0D,
                16.0D,
                PX_SCALE
        );
    }

    @Override
    public boolean workable(Vec3 feet) {
        if (!SAOClientConfig.isCinematicInteractionsEnabled()) {
            return false;
        }
        return super.workable(feet);
    }

    @Override
    public boolean crouches() {
        return true;
    }

    @Override
    public boolean showsInventory() {
        SaoVendorCarpetMenu m = menu();
        return m != null && m.isOwnerViewer();
    }

    @Override
    public Vec3 center() {
        return this.rugTop;
    }

    @Override
    public Vec3 workPoint() {
        return this.rugTop.add(0.0D, 0.16D, 0.0D);
    }

    @Override
    public List<Vec3> workSamples() {
        Vec3 c = this.rugTop.add(0.0D, 0.22D, 0.0D);
        Vec3 r = right().scale(0.26D);
        Vec3 s = side().scale(0.24D);
        return List.of(c, c.add(r), c.subtract(r), c.add(s), c.subtract(s));
    }

    @Override
    public SoundEvent touchSound() {
        return SoundEvents.WOOL_STEP;
    }

    @Override
    public boolean worksAtAnAngle() {
        return true;
    }

    @Override
    public List<Vec3> approach(LocalPlayer player) {
        Vec3 dest = new Vec3(
                this.rugTop.x + this.side.getStepX() * 0.94D,
                player.getY(),
                this.rugTop.z + this.side.getStepZ() * 0.94D
        );
        return Math.hypot(dest.x - player.getX(), dest.z - player.getZ()) > 0.08D
                ? List.of(dest)
                : List.of();
    }

    @Override
    public CameraRig.Pose lean() {
        Vec3 camPos = this.rugTop.add(side().scale(0.76D)).add(0.0D, 0.88D, 0.0D);
        Vec3 lookAt = this.rugTop.add(side().scale(-0.06D)).add(0.0D, 0.28D, 0.0D);
        return SaoCinematicRenderUtil.lookPose(camPos, lookAt);
    }

    @Override
    public double leanFov() {
        return 64.0D;
    }

    @Override
    public float bodyPitch() {
        return 46.0F;
    }

    @Override
    public Vec3 rest(boolean rightHand) {
        return this.rugTop
                .add(side().scale(0.32D))
                .add(right().scale(rightHand ? 0.30D : -0.30D))
                .add(0.0D, 0.16D, 0.0D);
    }

    @Override
    protected Vec3 restPoint(int slotIndex) {
        return this.rugTop.add(0.0D, 0.20D, 0.0D);
    }

    private ItemStack carriedStack() {
        Minecraft mc = Minecraft.getInstance();
        return (mc.player != null && mc.player.containerMenu != null)
                ? mc.player.containerMenu.getCarried()
                : ItemStack.EMPTY;
    }

    @Override
    public void clearCursor() {
        super.clearCursor();
        this.target = Target.NONE;
        this.cursorOnCard = false;
    }

    @Override
    public void updateCursor(boolean overPanel) {
        clearCursor();
        SaoVendorCarpetMenu m = menu();
        if (overPanel || m == null || moving()) return;

        ItemStack carried = carriedStack();
        boolean owner = m.isOwnerViewer();

        // 1. Check 3D Algade Market hologram buttons via exact ray-plane intersection
        if (carried.isEmpty()) {
            double[] cardHit = this.marketPlane.hitPixels();
            if (cardHit != null && Math.abs(cardHit[0]) <= CARD_HALF_W + 4.0D && Math.abs(cardHit[1]) <= CARD_HALF_H + 4.0D) {
                double px = cardHit[0];
                double py = cardHit[1];
                this.cursorOnCard = true;
                this.hoverPx = (float) Mth.clamp(px, -CARD_HALF_W, CARD_HALF_W);
                this.hoverPy = (float) Mth.clamp(py, -CARD_HALF_H, CARD_HALF_H);
                this.aim = this.marketPlane.worldPoint(this.hoverPx, this.hoverPy, 0.06D);

                if (owner && m.getSyncedEarnedCol() > 0
                        && px >= BTN_COL_X0 && px <= BTN_COL_X1 && py >= BTN_COL_Y0 && py <= BTN_COL_Y1) {
                    this.target = Target.BTN_COLLECT;
                    return;
                }
                if ((owner || !slot(SaoVendorCarpetMenu.SLOT_DISPLAY).isEmpty())
                        && px >= BTN_MAIN_X0 && px <= BTN_MAIN_X1 && py >= BTN_MAIN_Y0 && py <= BTN_MAIN_Y1) {
                    this.target = Target.BTN_PRICE_OR_BUY;
                    return;
                }
                return;
            }
        }

        // 2. Check the physical merchandise medallion on the carpet surface
        Vec3 hit = Picking.cursorOnPlane(this.rugTop.y + 0.14D);
        if (hit == null) return;
        Vec3 rel = hit.subtract(this.rugTop);
        if (Math.abs(rel.dot(right())) <= 0.44D && Math.abs(rel.dot(side())) <= 0.44D) {
            if ((owner && (!carried.isEmpty() || !slot(SaoVendorCarpetMenu.SLOT_DISPLAY).isEmpty()))
                    || (!owner && !slot(SaoVendorCarpetMenu.SLOT_DISPLAY).isEmpty())) {
                this.target = Target.RUG_SLOT;
                this.aim = this.rugTop.add(0.0D, 0.22D, 0.0D);
            }
        }
    }

    @Override
    public Vec3 handTarget(Vec3 aim, Vec3 shoulder, boolean carrying, double tap) {
        Vec3 dir = new Vec3(aim.x - shoulder.x, 0.0D, aim.z - shoulder.z);
        Vec3 flat = dir.lengthSqr() > 1.0E-5D ? dir.normalize() : forward();
        return aim.add(0.0D, (carrying ? 0.09D : 0.05D) - 0.05D * tap, 0.0D).subtract(flat.scale(0.08D));
    }

    @Override
    public Vec3 heldItemPoint(Vec3 hand, Vec3 shoulder) {
        Vec3 dir = new Vec3(hand.x - shoulder.x, 0.0D, hand.z - shoulder.z);
        Vec3 flat = dir.lengthSqr() > 1.0E-5D ? dir.normalize() : forward();
        return hand.add(flat.scale(0.07D)).add(0.0D, -0.04D, 0.0D);
    }

    private void sendButton(int btn) {
        Minecraft mc = Minecraft.getInstance();
        SaoVendorCarpetMenu m = menu();
        if (mc.gameMode != null && m != null) {
            mc.gameMode.handleInventoryButtonClick(m.containerId, btn);
        }
    }

    @Override
    protected void act(int button, boolean shift) {
        SaoVendorCarpetMenu m = menu();
        if (m == null) return;
        boolean owner = m.isOwnerViewer();

        switch (this.target) {
            case RUG_SLOT -> {
                if (owner) {
                    slotClick(SaoVendorCarpetMenu.SLOT_DISPLAY, button, shift);
                } else if (button == 0 && !slot(SaoVendorCarpetMenu.SLOT_DISPLAY).isEmpty()) {
                    sendButton(SaoVendorCarpetMenu.BTN_BUY);
                }
            }
            case BTN_PRICE_OR_BUY -> {
                if (button == 0) {
                    this.clickPulseAt = Scene.clock();
                    sendButton(owner ? SaoVendorCarpetMenu.BTN_CYCLE_PRICE : SaoVendorCarpetMenu.BTN_BUY);
                    SaoCinematicRenderUtil.playLocalSound(this.rugTop, SoundEvents.UI_BUTTON_CLICK.value(), 0.45F, 1.35F);
                }
            }
            case BTN_COLLECT -> {
                if (button == 0 && owner) {
                    this.clickPulseAt = Scene.clock();
                    sendButton(SaoVendorCarpetMenu.BTN_COLLECT_COL);
                    SaoCinematicRenderUtil.playLocalSound(this.rugTop, SoundEvents.EXPERIENCE_ORB_PICKUP, 0.7F, 1.25F);
                }
            }
            case NONE -> {}
        }
    }

    @Override
    public void beforeFrame() {
        super.beforeFrame();
        if (this.openedAt < 0.0D) {
            this.openedAt = Scene.clock();
        }
        SaoVendorCarpetMenu m = menu();
        if (m == null) return;
        int nonce = m.getActionNonce();
        if (this.seenNonce < 0) {
            this.seenNonce = nonce;
        } else if (nonce != this.seenNonce) {
            this.seenNonce = nonce;
            int out = m.getLastOutcome();
            if (out == SaoVendorCarpetMenu.OUTCOME_BOUGHT || out == SaoVendorCarpetMenu.OUTCOME_COLLECTED) {
                this.flashAt = Scene.clock();
                this.flashColor = 0xFDE047;
                Fx.motes(this.rugTop.add(0.0D, 0.28D, 0.0D), 0.24D, 24, 1.0F, 0.84F, 0.25F, 0.38D);
            } else if (out == SaoVendorCarpetMenu.OUTCOME_NO_COL || out == SaoVendorCarpetMenu.OUTCOME_DENIED) {
                deny();
            }
        }
    }

    @Override
    public double flash() {
        double dt = Scene.clock() - this.flashAt;
        if (dt < 0.0D || dt > 0.5D) return 0.0D;
        return 0.16D * Math.exp(-dt * 8.0D);
    }

    @Override
    public int flashColor() {
        return this.flashColor;
    }

    @Override
    public void renderScene(PoseStack poseStack, MultiBufferSource buffers, Camera camera, int packedLight) {
        Vec3 camPos = camera.getPosition();
        double clk = Scene.clock();
        float glow = this.target == Target.RUG_SLOT
                ? (float) (0.30D + 0.08D * Math.sin(clk * 5.0D))
                : 0.14F;
        EnchantFx.disc(poseStack, buffers, camPos, this.rugTop.add(0.0D, 0.004D, 0.0D),
                0.30D, clk * 0.35D, EnchantFx.GLOW, 1.0F * glow, 0.78F * glow, 0.25F * glow);

        SaoVendorCarpetMenu m = menu();
        if (m == null) return;
        float openT = this.openedAt < 0.0D
                ? 1.0F
                : (float) Anim.outCubic(Anim.window(clk - this.openedAt, 0.0D, 0.26D));
        Font font = Minecraft.getInstance().font;
        boolean owner = m.isOwnerViewer();
        int price = m.getSyncedPriceCol();
        int earned = m.getSyncedEarnedCol();
        ItemStack displayed = slot(SaoVendorCarpetMenu.SLOT_DISPLAY);

        this.marketPlane.pushToPoseAnimated(poseStack, camPos, 0.90F + 0.10F * openT, 0.45F + 0.55F * openT, 0.0F);
        Matrix4f mat = poseStack.last().pose();

        SaoCinematicRenderUtil.drawSaoHoloWindow(
                buffers, mat, -CARD_HALF_W, -CARD_HALF_H, CARD_HALF_W, CARD_HALF_H,
                0xD6141A24, 0xCCF7B02D, 0xFFFDE047, openT, clk
        );

        // Header
        SaoCinematicRenderUtil.fillGlassRect(buffers, mat, -CARD_HALF_W + 2.0F, -CARD_HALF_H + 2.0F, CARD_HALF_W - 2.0F, -37.0F,
                -1.8F, SaoCinematicRenderUtil.scaleAlpha(0xE6D97706, openT));
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                owner ? "✦ GIAN HÀNG ALGADE · CHỦ SẠP ✦" : "✦ GIAN HÀNG CHỢ PHỐ ALGADE ✦",
                0.0F, -50.0F, 198, SaoCinematicRenderUtil.scaleAlpha(0xFFFFFFFF, openT));

        // Merchandise info
        String itemTitle = displayed.isEmpty()
                ? "Chưa bày vật phẩm trên thảm"
                : (displayed.getHoverName().getString() + (displayed.getCount() > 1 ? (" ×" + displayed.getCount()) : ""));
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                itemTitle, 0.0F, -29.0F, 194,
                SaoCinematicRenderUtil.scaleAlpha(displayed.isEmpty() ? 0xFF94A3B8 : 0xFFFFF4DC, openT));
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                "❄ Bảo vệ chống trộm Cardinal · Đóng băng độ tươi",
                0.0F, -15.0F, 196, SaoCinematicRenderUtil.scaleAlpha(0xFF7DD3FC, openT));
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                "Giá niêm yết: " + price + " Col",
                0.0F, -3.0F, 196, SaoCinematicRenderUtil.scaleAlpha(0xFFFDE047, openT));

        // Main Button (Cycle Price for owner, Buy for buyer)
        boolean hovMain = (this.target == Target.BTN_PRICE_OR_BUY);
        boolean mainActive = owner || !displayed.isEmpty();
        int mainBg = mainActive
                ? (hovMain ? (owner ? 0xF0E29012 : 0xF016A34A) : (owner ? 0xDC1E293B : 0xDC14532D))
                : 0xAA1E2430;
        int mainBorder = mainActive ? (owner ? 0xFFF7B02D : 0xFF4ADE80) : 0x66475569;
        SaoCinematicRenderUtil.fillGlassRect(buffers, mat, BTN_MAIN_X0, BTN_MAIN_Y0, BTN_MAIN_X1, BTN_MAIN_Y1,
                -1.4F, SaoCinematicRenderUtil.scaleAlpha(mainBg, openT));
        SaoCinematicRenderUtil.drawBorder(buffers, mat, BTN_MAIN_X0, BTN_MAIN_Y0, BTN_MAIN_X1, BTN_MAIN_Y1,
                -0.8F, 1.0F, SaoCinematicRenderUtil.scaleAlpha(mainBorder, openT), true);
        String mainText = owner
                ? ("↻ ĐỔI GIÁ NIÊM YẾT (" + price + " Col)")
                : (displayed.isEmpty() ? "GIAN HÀNG ĐANG TRỐNG" : ("✦ MUA NGAY · " + price + " Col"));
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                mainText, 0.0F, BTN_MAIN_Y0 + 6.0F, 180,
                SaoCinematicRenderUtil.scaleAlpha(mainActive ? 0xFFFFFFFF : 0xFF94A3B8, openT));

        // Secondary Collect Col button (Owner with revenue > 0)
        if (owner && earned > 0) {
            boolean hovCol = (this.target == Target.BTN_COLLECT);
            SaoCinematicRenderUtil.fillGlassRect(buffers, mat, BTN_COL_X0, BTN_COL_Y0, BTN_COL_X1, BTN_COL_Y1,
                    -1.4F, SaoCinematicRenderUtil.scaleAlpha(hovCol ? 0xF016A34A : 0xD8143826, openT));
            SaoCinematicRenderUtil.drawBorder(buffers, mat, BTN_COL_X0, BTN_COL_Y0, BTN_COL_X1, BTN_COL_Y1,
                    -0.8F, 0.9F, SaoCinematicRenderUtil.scaleAlpha(0xFF4ADE80, openT), true);
            SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                    "💰 THU DOANH THU: +" + earned + " Col", 0.0F, BTN_COL_Y0 + 4.0F, 180,
                    SaoCinematicRenderUtil.scaleAlpha(0xFFFFFFFF, openT));
        }

        if (this.cursorOnCard) {
            float pulse = 0.0F;
            double dt = clk - this.clickPulseAt;
            if (dt >= 0.0D && dt < 0.25D) {
                pulse = (float) (1.0D - dt / 0.25D);
            }
            SaoCinematicRenderUtil.drawHoloCursor(buffers, mat, this.hoverPx, this.hoverPy, 2.5F, pulse, openT);
        }

        poseStack.popPose();
    }

    @Override
    public void renderWorld(PoseStack poseStack, MultiBufferSource buffers, Vec3 camPos, int packedLight) {
        // Rendered persistently in renderScene()
    }

    @Override
    public void renderScreen(GuiGraphics g, Font font, float presence) {
        // All market telemetry rendered on the 3D Algade hologram card.
    }

    @Override
    public List<Component> tooltip(ItemStack carried) {
        if (!carried.isEmpty() || this.target != Target.RUG_SLOT) {
            return List.of();
        }
        ItemStack displayed = slot(SaoVendorCarpetMenu.SLOT_DISPLAY);
        if (displayed.isEmpty()) return List.of();
        Minecraft mc = Minecraft.getInstance();
        return displayed.getTooltipLines(Item.TooltipContext.of(mc.level), mc.player, TooltipFlag.NORMAL);
    }

    @Override
    public Component hint() {
        SaoVendorCarpetMenu m = menu();
        boolean owner = m != null && m.isOwnerViewer();
        return switch (this.target) {
            case RUG_SLOT -> Component.literal(owner
                    ? "Click: Bày vật phẩm lên thảm / Thu hồi vật phẩm"
                    : "Click: Mua vật phẩm này bằng Col");
            case BTN_PRICE_OR_BUY -> Component.literal(owner
                    ? "Click: Đổi mức giá Col niêm yết"
                    : "Click: Xác nhận mua bằng Col");
            case BTN_COLLECT -> Component.literal("Click: Thu toàn bộ Col doanh thu từ gian hàng");
            case NONE -> Component.literal(owner
                    ? "Đặt hàng lên thảm · Chỉnh giá Col trên bảng 3D · ESC đứng dậy"
                    : "Kiểm tra hàng hóa trên thảm · Bấm bảng 3D để mua · ESC đứng dậy");
        };
    }
}
