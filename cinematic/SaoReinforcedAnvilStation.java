package com.saofulldive.client.compat.cinematic;

import com.mojang.blaze3d.vertex.PoseStack;
import com.saofulldive.common.block.ReinforcedAnvilBlock;
import com.saofulldive.common.cardinal.SaoAppraisalManager;
import com.saofulldive.common.cardinal.SaoBlacksmithService;
import com.saofulldive.common.cardinal.SaoSmithingAndAppraisalRules;
import com.saofulldive.common.inventory.SaoBlacksmithMenu;
import com.saofulldive.common.item.weapon.base.SAOSwordItem;
import com.saofulldive.core.config.SAOClientConfig;
import dev.dyslexic.cinematic.api.client.AddonMenuStation;
import dev.dyslexic.cinematic.client.Anim;
import dev.dyslexic.cinematic.client.CameraRig;
import dev.dyslexic.cinematic.client.EnchantFx;
import dev.dyslexic.cinematic.client.Fx;
import dev.dyslexic.cinematic.client.ItemPlacer;
import dev.dyslexic.cinematic.client.Picking;
import dev.dyslexic.cinematic.client.Scene;
import net.minecraft.ChatFormatting;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * First-person cinematic blacksmithing scene for Lisbeth's 3-block Reinforced Anvil
 * ({@code sao_fulldive:reinforced_anvil}).
 *
 * Features:
 * - Automatically centers on the multiblock's CENTER forging face regardless of whether LEFT,
 *   CENTER, or RIGHT was right-clicked.
 * - Physical 3D placement of SAO Weapon/Gear (center), Enhancement Catalyst (left tray),
 *   and Smithing Protection Crystal (right tray) directly onto the 0.90-block anvil surface.
 * - Floating SAO Cardinal holographic [S/Q/A/H/D] stat nodes, Enhance/Appraise/Repair/Raid Hone
 *   actions, and 1-click transition to the full 40+ recipe Forge Catalog.
 * - Full 3-strike blacksmith hammer swing with spark bursts, camera kick, outcome-colored flash,
 *   and cyan EnchantFx scan animation for Unidentified weapon Appraisal.
 */
public final class SaoReinforcedAnvilStation extends AddonMenuStation<SaoBlacksmithMenu> {

    private static final double BENCH_TOP_Y = 0.90D;
    private static final double[] BLOWS = {0.62D, 0.98D, 1.36D};
    private static final double HAMMER_PUT_AWAY = 1.66D;
    private static final double FORGE_LEN = 1.98D;
    private static final double APPRAISE_LEN = 1.25D;
    private static final double HONE_LEN = 0.92D;

    private static final int[] STAT_COLORS = {
            0xFFFF7A45, // [S] Sharpness
            0xFF38BDF8, // [Q] Quickness
            0xFF4ADE80, // [A] Accuracy
            0xFFFACC15, // [H] Heaviness
            0xFFA78BFA  // [D] Durability
    };
    private static final String[] STAT_NAMES = {
            "S · Sắc Bén", "Q · Tốc Độ", "A · Chính Xác", "H · Sức Nặng", "D · Độ Bền"
    };

    private enum Target {
        NONE,
        SLOT_WEAPON,
        SLOT_CATALYST,
        SLOT_PROTECTION,
        STAT_S, STAT_Q, STAT_A, STAT_H, STAT_D,
        BTN_PRIMARY,
        BTN_REPAIR,
        BTN_HONE,
        BTN_FORGE_CATALOG
    }

    private enum ActiveAnim {
        NONE, HAMMER_ENHANCE, HAMMER_REPAIR, APPRAISE_SCAN, RAID_HONE
    }

    private record SwingPose(Vec3 grip, double angleDeg) {}

    private static volatile String lastServerFeedback = "";
    private static volatile boolean lastServerFeedbackSuccess = true;
    private static volatile double lastServerFeedbackAt = -10.0D;

    private final BlockPos centerPos;
    private final Vec3 top;
    private final SaoCinematicRenderUtil.HoloPlane telemetryPlane;
    private Target target = Target.NONE;
    private ActiveAnim activeAnim = ActiveAnim.NONE;
    private int blowsDone = 0;
    private int seenNonce = -1;
    private double outcomeFlashAt = -10.0D;
    private int outcomeFlashColor = 0xFFE698;
    private double outcomeKickAt = -10.0D;
    private ItemStack animWeaponSnapshot = ItemStack.EMPTY;

    public SaoReinforcedAnvilStation(BlockPos pos, BlockState state, Direction side) {
        super(pos, side, SaoBlacksmithMenu.class, SaoBlacksmithMenu.INPUT_SLOT_COUNT);
        this.centerPos = ReinforcedAnvilBlock.getCenterPos(pos, state);
        this.top = new Vec3(
                this.centerPos.getX() + 0.5D,
                this.centerPos.getY() + BENCH_TOP_Y,
                this.centerPos.getZ() + 0.5D
        );
        this.telemetryPlane = SaoCinematicRenderUtil.HoloPlane.create(
                this.top.add(side().scale(-0.34D)).add(0.0D, 0.56D, 0.0D),
                right(),
                side(),
                0.0D,
                10.0D,
                0.00235F
        );
    }

    public static void onServerFeedback(String message, boolean success) {
        if (message != null && !message.isBlank()) {
            lastServerFeedback = message;
            lastServerFeedbackSuccess = success;
            lastServerFeedbackAt = Scene.clock();
        }
    }

    @Override
    public boolean workable(Vec3 feet) {
        if (!SAOClientConfig.isCinematicInteractionsEnabled()) {
            return false;
        }
        return super.workable(feet);
    }

    @Override
    public Vec3 center() {
        return this.top;
    }

    @Override
    public Vec3 workPoint() {
        return this.top;
    }

    @Override
    public List<Vec3> workSamples() {
        Vec3 c = this.top.add(0.0D, 0.06D, 0.0D);
        Vec3 r = right().scale(0.32D);
        Vec3 s = side().scale(0.24D);
        return List.of(c, c.add(r), c.subtract(r), c.add(s), c.subtract(s));
    }

    @Override
    public BlockPos lightPos() {
        return this.centerPos.above();
    }

    @Override
    public SoundEvent touchSound() {
        return SoundEvents.METAL_STEP;
    }

    @Override
    public boolean worksAtAnAngle() {
        return true;
    }

    @Override
    public List<Vec3> approach(LocalPlayer player) {
        Vec3 dest = new Vec3(
                this.top.x + this.side.getStepX() * 0.88D,
                player.getY(),
                this.top.z + this.side.getStepZ() * 0.88D
        );
        return Math.hypot(dest.x - player.getX(), dest.z - player.getZ()) > 0.06D
                ? List.of(dest)
                : List.of();
    }

    @Override
    public CameraRig.Pose lean() {
        Vec3 camPos = this.top.add(side().scale(0.72D)).add(0.0D, 0.74D, 0.0D);
        Vec3 lookAt = this.top.add(side().scale(-0.08D)).add(0.0D, 0.16D, 0.0D);
        return SaoCinematicRenderUtil.lookPose(camPos, lookAt);
    }

    @Override
    public double leanFov() {
        return 64.0D;
    }

    @Override
    public float bodyPitch() {
        return 42.0F;
    }

    @Override
    public Vec3 rest(boolean rightHand) {
        return this.top
                .add(side().scale(0.28D))
                .add(right().scale(rightHand ? 0.34D : -0.34D))
                .add(0.0D, 0.07D, 0.0D);
    }

    private Vec3 weaponPoint() {
        return this.top.add(right().scale(denyShake())).add(0.0D, 0.008D, 0.0D);
    }

    private Vec3 catalystPoint() {
        return this.top.add(right().scale(-0.46D + denyShake())).add(side().scale(0.05D)).add(0.0D, 0.008D, 0.0D);
    }

    private Vec3 protectionPoint() {
        return this.top.add(right().scale(0.46D + denyShake())).add(side().scale(0.05D)).add(0.0D, 0.008D, 0.0D);
    }

    @Override
    protected Vec3 restPoint(int slotIndex) {
        return switch (slotIndex) {
            case SaoBlacksmithMenu.SLOT_WEAPON -> weaponPoint();
            case SaoBlacksmithMenu.SLOT_CATALYST -> catalystPoint();
            case SaoBlacksmithMenu.SLOT_PROTECTION -> protectionPoint();
            default -> weaponPoint();
        };
    }

    private Vec3 statNodePos(int idx) {
        double offset = (idx - 2) * 0.145D;
        double arch = (1.0D - Math.abs(idx - 2) * 0.22D) * 0.035D;
        return this.top
                .add(right().scale(offset))
                .add(side().scale(-0.22D))
                .add(0.0D, 0.36D + arch, 0.0D);
    }

    private Vec3 primaryActionPos() {
        return this.top.add(side().scale(-0.18D)).add(0.0D, 0.24D, 0.0D);
    }

    private Vec3 repairActionPos() {
        return this.top.add(right().scale(0.48D)).add(side().scale(-0.16D)).add(0.0D, 0.24D, 0.0D);
    }

    private Vec3 honeActionPos() {
        return this.top.add(right().scale(-0.48D)).add(side().scale(-0.16D)).add(0.0D, 0.24D, 0.0D);
    }

    private Vec3 forgeCatalogPos() {
        return this.top.add(right().scale(0.56D)).add(side().scale(-0.24D)).add(0.0D, 0.42D, 0.0D);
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
    }

    @Override
    public void updateCursor(boolean overPanel) {
        clearCursor();
        if (overPanel || menu() == null || moving()) {
            return;
        }
        ItemStack carried = carriedStack();
        double[] mouse = Picking.mouseGui();
        ItemStack weapon = slot(SaoBlacksmithMenu.SLOT_WEAPON);

        // 1. If hand is empty, check floating 3D holographic controls first
        if (carried.isEmpty() && mouse != null) {
            if (SaoCinematicRenderUtil.isCursorNearWorldPoint(mouse, forgeCatalogPos(), 36.0D, 11.0D)) {
                this.target = Target.BTN_FORGE_CATALOG;
                this.aim = forgeCatalogPos().add(0.0D, -0.06D, 0.0D);
                return;
            }
            if (SaoCinematicRenderUtil.isCursorNearWorldPoint(mouse, honeActionPos(), 34.0D, 11.0D)) {
                this.target = Target.BTN_HONE;
                this.aim = honeActionPos().add(0.0D, -0.06D, 0.0D);
                return;
            }
            if (!weapon.isEmpty() && weapon.isDamageableItem() && weapon.isDamaged()
                    && SaoCinematicRenderUtil.isCursorNearWorldPoint(mouse, repairActionPos(), 36.0D, 11.0D)) {
                this.target = Target.BTN_REPAIR;
                this.aim = repairActionPos().add(0.0D, -0.06D, 0.0D);
                return;
            }
            if (!weapon.isEmpty() && weapon.getItem() instanceof SAOSwordItem) {
                if (SaoCinematicRenderUtil.isCursorNearWorldPoint(mouse, primaryActionPos(), 46.0D, 12.0D)) {
                    this.target = Target.BTN_PRIMARY;
                    this.aim = primaryActionPos().add(0.0D, -0.06D, 0.0D);
                    return;
                }
                if (!SaoAppraisalManager.isUnidentified(weapon)) {
                    for (int i = 0; i < 5; i++) {
                        Vec3 p = statNodePos(i);
                        if (SaoCinematicRenderUtil.isCursorNearWorldPoint(mouse, p, 14.0D, 12.0D)) {
                            this.target = Target.values()[Target.STAT_S.ordinal() + i];
                            this.aim = p.add(0.0D, -0.05D, 0.0D);
                            return;
                        }
                    }
                }
            }
        }

        // 2. Check the 3 physical surface slots on the bench top
        Vec3 hit = Picking.cursorOnPlane(this.top.y);
        if (hit == null) {
            return;
        }
        Vec3 rel = hit.subtract(this.top);
        double alongRight = rel.dot(right());
        double alongSide = rel.dot(side());
        if (Math.abs(alongRight) > 0.78D || Math.abs(alongSide) > 0.42D) {
            return;
        }

        if (alongRight < -0.24D) {
            if (!carried.isEmpty() || !slot(SaoBlacksmithMenu.SLOT_CATALYST).isEmpty()) {
                this.target = Target.SLOT_CATALYST;
                this.aim = catalystPoint();
            }
        } else if (alongRight > 0.24D) {
            if (!carried.isEmpty() || !slot(SaoBlacksmithMenu.SLOT_PROTECTION).isEmpty()) {
                this.target = Target.SLOT_PROTECTION;
                this.aim = protectionPoint();
            }
        } else {
            if (!carried.isEmpty() || !weapon.isEmpty()) {
                this.target = Target.SLOT_WEAPON;
                this.aim = weaponPoint();
            }
        }
    }

    @Override
    public Vec3 handTarget(Vec3 aim, Vec3 shoulder, boolean carrying, double tap) {
        Vec3 dir = new Vec3(aim.x - shoulder.x, 0.0D, aim.z - shoulder.z);
        Vec3 flatDir = dir.lengthSqr() > 1.0E-5D ? dir.normalize() : forward();
        double lift = carrying ? 0.08D : 0.05D;
        return aim.add(0.0D, 0.062D + lift - 0.055D * tap, 0.0D).subtract(flatDir.scale(0.075D));
    }

    @Override
    public Vec3 heldItemPoint(Vec3 hand, Vec3 shoulder) {
        Vec3 dir = new Vec3(hand.x - shoulder.x, 0.0D, hand.z - shoulder.z);
        Vec3 flatDir = dir.lengthSqr() > 1.0E-5D ? dir.normalize() : forward();
        return hand.add(flatDir.scale(0.075D)).add(0.0D, -0.05D, 0.0D);
    }

    private void sendMenuButton(int buttonId) {
        Minecraft mc = Minecraft.getInstance();
        SaoBlacksmithMenu m = menu();
        if (mc.gameMode != null && m != null) {
            mc.gameMode.handleInventoryButtonClick(m.containerId, buttonId);
        }
    }

    @Override
    protected void act(int button, boolean shift) {
        ItemStack carried = carriedStack();
        switch (this.target) {
            case SLOT_WEAPON -> {
                if (!carried.isEmpty()) {
                    if (SaoBlacksmithMenu.isAcceptedWeaponOrGear(carried)) {
                        slotClick(SaoBlacksmithMenu.SLOT_WEAPON, button, false);
                        SaoCinematicRenderUtil.playLocalSound(weaponPoint(), SoundEvents.CHAIN_PLACE, 0.65F, 0.92F);
                    } else {
                        deny();
                    }
                } else {
                    slotClick(SaoBlacksmithMenu.SLOT_WEAPON, button, shift);
                    SaoCinematicRenderUtil.playLocalSound(weaponPoint(), SoundEvents.ITEM_PICKUP, 0.5F, 1.1F);
                }
            }
            case SLOT_CATALYST -> {
                if (!carried.isEmpty()) {
                    if (SaoBlacksmithMenu.isAnyCatalyst(carried)) {
                        slotClick(SaoBlacksmithMenu.SLOT_CATALYST, button, false);
                        SaoCinematicRenderUtil.playLocalSound(catalystPoint(), SoundEvents.AMETHYST_BLOCK_PLACE, 0.65F, 1.2F);
                    } else {
                        deny();
                    }
                } else {
                    slotClick(SaoBlacksmithMenu.SLOT_CATALYST, button, shift);
                }
            }
            case SLOT_PROTECTION -> {
                if (!carried.isEmpty()) {
                    if (SaoBlacksmithMenu.isProtectionCrystal(carried)) {
                        slotClick(SaoBlacksmithMenu.SLOT_PROTECTION, button, false);
                        SaoCinematicRenderUtil.playLocalSound(protectionPoint(), SoundEvents.AMETHYST_CLUSTER_PLACE, 0.7F, 1.35F);
                    } else {
                        deny();
                    }
                } else {
                    slotClick(SaoBlacksmithMenu.SLOT_PROTECTION, button, shift);
                }
            }
            case STAT_S, STAT_Q, STAT_A, STAT_H, STAT_D -> {
                int statIdx = this.target.ordinal() - Target.STAT_S.ordinal();
                sendMenuButton(SaoBlacksmithMenu.BTN_STAT_S + statIdx);
                SaoCinematicRenderUtil.playLocalSound(statNodePos(statIdx), SoundEvents.UI_BUTTON_CLICK.value(), 0.55F, 1.25F + statIdx * 0.06F);
            }
            case BTN_PRIMARY -> startPrimaryWeaponAction();
            case BTN_REPAIR -> startRepairAction();
            case BTN_HONE -> startRaidHoneAction();
            case BTN_FORGE_CATALOG -> {
                SaoCinematicRenderUtil.playLocalSound(forgeCatalogPos(), SoundEvents.UI_BUTTON_CLICK.value(), 0.7F, 1.1F);
                sendMenuButton(SaoBlacksmithMenu.BTN_OPEN_FORGE_UI);
                Scene.drop();
            }
            case NONE -> {}
        }
    }

    private void startPrimaryWeaponAction() {
        ItemStack weapon = slot(SaoBlacksmithMenu.SLOT_WEAPON);
        if (weapon.isEmpty() || !(weapon.getItem() instanceof SAOSwordItem)) {
            deny();
            return;
        }
        this.animWeaponSnapshot = weapon.copy();
        this.blowsDone = 0;

        if (SaoAppraisalManager.isUnidentified(weapon)) {
            this.activeAnim = ActiveAnim.APPRAISE_SCAN;
            SaoCinematicRenderUtil.playLocalSound(weaponPoint(), SoundEvents.BEACON_ACTIVATE, 0.7F, 1.45F);
            startMove(APPRAISE_LEN, 0.78D, () -> sendMenuButton(SaoBlacksmithMenu.BTN_APPRAISE));
            return;
        }

        this.activeAnim = ActiveAnim.HAMMER_ENHANCE;
        SaoCinematicRenderUtil.playLocalSound(weaponPoint(), SoundEvents.ARMOR_EQUIP_IRON.value(), 0.55F, 0.9F);
        startMove(FORGE_LEN, BLOWS[2], () -> sendMenuButton(SaoBlacksmithMenu.BTN_ENHANCE));
    }

    private void startRepairAction() {
        ItemStack gear = slot(SaoBlacksmithMenu.SLOT_WEAPON);
        if (gear.isEmpty() || !gear.isDamageableItem() || !gear.isDamaged()) {
            deny();
            return;
        }
        this.animWeaponSnapshot = gear.copy();
        this.blowsDone = 0;
        this.activeAnim = ActiveAnim.HAMMER_REPAIR;
        SaoCinematicRenderUtil.playLocalSound(weaponPoint(), SoundEvents.ARMOR_EQUIP_IRON.value(), 0.5F, 1.0F);
        startMove(FORGE_LEN, BLOWS[2], () -> sendMenuButton(SaoBlacksmithMenu.BTN_REPAIR));
    }

    private void startRaidHoneAction() {
        this.blowsDone = 0;
        this.activeAnim = ActiveAnim.RAID_HONE;
        SaoCinematicRenderUtil.playLocalSound(honeActionPos(), SoundEvents.GRINDSTONE_USE, 0.75F, 1.25F);
        startMove(HONE_LEN, 0.55D, () -> sendMenuButton(SaoBlacksmithMenu.BTN_RAID_HONE));
    }

    @Override
    public void beforeFrame() {
        super.beforeFrame();
        SaoBlacksmithMenu m = menu();
        if (m != null) {
            int nonce = m.getActionNonce();
            if (this.seenNonce < 0) {
                this.seenNonce = nonce;
            } else if (nonce != this.seenNonce) {
                this.seenNonce = nonce;
                onOutcomeReceived(m.getLastOutcomeCode());
            }
        }

        double mt = moveTime();
        if (mt < 0.0D) {
            this.activeAnim = ActiveAnim.NONE;
            return;
        }

        if (this.activeAnim == ActiveAnim.HAMMER_ENHANCE || this.activeAnim == ActiveAnim.HAMMER_REPAIR) {
            if (this.blowsDone < BLOWS.length && mt >= BLOWS[this.blowsDone]) {
                int blowIdx = this.blowsDone++;
                triggerHammerBlowFx(blowIdx);
            }
        } else if (this.activeAnim == ActiveAnim.APPRAISE_SCAN && this.blowsDone == 0 && mt >= 0.40D) {
            this.blowsDone = 1;
            Fx.motes(weaponPoint().add(0.0D, 0.08D, 0.0D), 0.18D, 18, 0.25F, 0.85F, 1.0F, 0.35D);
        } else if (this.activeAnim == ActiveAnim.RAID_HONE && this.blowsDone == 0 && mt >= 0.35D) {
            this.blowsDone = 1;
            Fx.hotSparks(weaponPoint().add(0.0D, 0.04D, 0.0D), forward().add(0.0D, 0.6D, 0.0D), 0.45D, 16, 2.2D);
        }
    }

    private void triggerHammerBlowFx(int blowIndex) {
        Vec3 strike = weaponPoint().add(0.0D, 0.03D, 0.0D);
        Fx.blowSparks(strike, 32, 2.4D);
        Fx.hotSparks(strike, forward().add(0.0D, 0.7D, 0.0D), 0.55D, 14, 2.6D);
        SaoCinematicRenderUtil.playLocalSound(strike, SoundEvents.ANVIL_USE, 0.55F, 1.02F + blowIndex * 0.14F);
    }

    private void onOutcomeReceived(int outcomeCode) {
        double now = Scene.clock();
        Vec3 p = weaponPoint().add(0.0D, 0.06D, 0.0D);
        switch (outcomeCode) {
            case SaoBlacksmithMenu.OUTCOME_GREAT_SUCCESS -> {
                this.outcomeFlashAt = now;
                this.outcomeFlashColor = 0xFFE566;
                this.outcomeKickAt = now;
                Fx.motes(p, 0.18D, 32, 1.0F, 0.82F, 0.28F, 0.42D);
                Fx.motes(p, 0.14D, 18, 0.25F, 0.90F, 1.0F, 0.35D);
                SaoCinematicRenderUtil.playLocalSound(p, SoundEvents.AMETHYST_BLOCK_CHIME, 0.9F, 1.35F);
            }
            case SaoBlacksmithMenu.OUTCOME_SUCCESS, SaoBlacksmithMenu.OUTCOME_REPAIRED -> {
                this.outcomeFlashAt = now;
                this.outcomeFlashColor = 0x7CEBFF;
                Fx.motes(p, 0.14D, 20, 0.30F, 0.90F, 1.0F, 0.30D);
                SaoCinematicRenderUtil.playLocalSound(p, SoundEvents.AMETHYST_BLOCK_CHIME, 0.75F, 1.1F);
            }
            case SaoBlacksmithMenu.OUTCOME_APPRAISED -> {
                this.outcomeFlashAt = now;
                this.outcomeFlashColor = 0x60E8FF;
                Fx.motes(p, 0.20D, 28, 0.25F, 0.85F, 1.0F, 0.40D);
                SaoCinematicRenderUtil.playLocalSound(p, SoundEvents.PLAYER_LEVELUP, 0.7F, 1.4F);
            }
            case SaoBlacksmithMenu.OUTCOME_FAIL_PROTECTED -> {
                this.outcomeFlashAt = now;
                this.outcomeFlashColor = 0x67E8F9;
                Fx.motes(p, 0.18D, 24, 0.45F, 0.95F, 1.0F, 0.32D);
            }
            case SaoBlacksmithMenu.OUTCOME_FAIL_SAFE -> {
                this.outcomeFlashAt = now;
                this.outcomeFlashColor = 0xFF9966;
                Fx.steam(p, 0.12D, 14);
            }
            case SaoBlacksmithMenu.OUTCOME_SHATTERED -> {
                this.outcomeFlashAt = now;
                this.outcomeFlashColor = 0xFF3322;
                this.outcomeKickAt = now;
                Fx.blowSparks(p, 48, 3.2D);
                Fx.motes(p, 0.22D, 36, 1.0F, 0.25F, 0.22F, 0.45D);
            }
            case SaoBlacksmithMenu.OUTCOME_HONED -> {
                this.outcomeFlashAt = now;
                this.outcomeFlashColor = 0xFDE047;
                Fx.motes(p, 0.15D, 18, 1.0F, 0.90F, 0.45F, 0.30D);
            }
            case SaoBlacksmithMenu.OUTCOME_DENIED -> deny();
            default -> {}
        }
    }

    // ---- Hammer Swing Kinematics ----

    private Vec3 swingDirection() {
        return side().scale(-0.30D).add(right().scale(-0.12D)).normalize();
    }

    private Vec3 handleDirection(double angleDeg) {
        double rad = Math.toRadians(angleDeg);
        return swingDirection().scale(Math.cos(rad)).add(0.0D, Math.sin(rad), 0.0D);
    }

    private Vec3 headAxis(double angleDeg) {
        double rad = Math.toRadians(angleDeg);
        return new Vec3(0.0D, Math.cos(rad), 0.0D).subtract(swingDirection().scale(Math.sin(rad)));
    }

    private SwingPose impactPose() {
        double ang = -12.0D;
        Vec3 grip = weaponPoint()
                .subtract(handleDirection(ang).scale(SaoCinematicRenderUtil.HAMMER_STRIKE_ALONG))
                .add(headAxis(ang).scale(SaoCinematicRenderUtil.HAMMER_STRIKE_ACROSS));
        return new SwingPose(grip, ang);
    }

    private SwingPose raisedPose() {
        SwingPose imp = impactPose();
        return new SwingPose(imp.grip().add(0.0D, 0.18D, 0.0D).add(side().scale(0.05D)), 95.0D);
    }

    private SwingPose reboundPose() {
        SwingPose imp = impactPose();
        return new SwingPose(imp.grip().add(0.0D, 0.055D, 0.0D).add(side().scale(0.02D)), 28.0D);
    }

    private SwingPose hiddenPose() {
        CameraRig.Pose pose = CameraRig.last() != null ? CameraRig.last() : lean();
        return new SwingPose(SaoCinematicRenderUtil.hiddenRightHandPos(pose, side(), right()), 80.0D);
    }

    private static SwingPose mix(SwingPose a, SwingPose b, double t) {
        return new SwingPose(Anim.lerp(a.grip(), b.grip(), t), a.angleDeg() + (b.angleDeg() - a.angleDeg()) * t);
    }

    private SwingPose hammerAt(double mt) {
        if ((this.activeAnim != ActiveAnim.HAMMER_ENHANCE && this.activeAnim != ActiveAnim.HAMMER_REPAIR)
                || mt < 0.25D || mt > HAMMER_PUT_AWAY) {
            return null;
        }
        if (mt < 0.50D) {
            return mix(hiddenPose(), raisedPose(), Anim.outCubic(Anim.window(mt, 0.25D, 0.50D)));
        }
        for (int i = 0; i < BLOWS.length; i++) {
            double blow = BLOWS[i];
            double start = i == 0 ? 0.50D : (BLOWS[i - 1] + 0.11D);
            if (mt < blow - 0.09D) {
                SwingPose from = i == 0 ? raisedPose() : reboundPose();
                return mix(from, raisedPose(), Anim.inOutSine(Anim.window(mt, start, blow - 0.09D)));
            }
            if (mt < blow) {
                return mix(raisedPose(), impactPose(), Anim.inCubic(Anim.window(mt, blow - 0.09D, blow)));
            }
            if (mt < blow + 0.11D || i == BLOWS.length - 1) {
                if (i == BLOWS.length - 1 && mt >= blow + 0.11D) {
                    return mix(reboundPose(), hiddenPose(), Anim.inCubic(Anim.window(mt, blow + 0.11D, HAMMER_PUT_AWAY)));
                }
                return mix(impactPose(), reboundPose(), Anim.outCubic(Anim.window(mt, blow, blow + 0.11D)));
            }
        }
        return null;
    }

    @Override
    public Vec3[] handsOverride() {
        double mt = moveTime();
        if (mt < 0.0D) return null;

        if (this.activeAnim == ActiveAnim.APPRAISE_SCAN) {
            double wave = Math.sin(mt * 5.0D) * 0.04D;
            Vec3 r = weaponPoint().add(right().scale(0.18D)).add(0.0D, 0.16D + wave, 0.0D);
            Vec3 l = weaponPoint().add(right().scale(-0.18D)).add(0.0D, 0.16D - wave, 0.0D);
            return new Vec3[]{r, l};
        }

        if (this.activeAnim == ActiveAnim.RAID_HONE) {
            double sweep = Math.sin(mt * 14.0D) * 0.18D;
            Vec3 r = weaponPoint().add(right().scale(sweep)).add(0.0D, 0.09D, 0.0D);
            Vec3 l = weaponPoint().add(right().scale(-0.22D)).add(0.0D, 0.075D, 0.0D);
            return new Vec3[]{r, l};
        }

        SwingPose sw = hammerAt(mt);
        Vec3 rightPos;
        if (mt < 0.25D) {
            rightPos = Anim.lerp(rest(true), hiddenPose().grip(), Anim.inCubic(Anim.window(mt, 0.0D, 0.25D)));
        } else if (sw != null) {
            rightPos = sw.grip();
        } else {
            rightPos = Anim.lerp(hiddenPose().grip(), rest(true), Anim.inOutCubic(Anim.window(mt, HAMMER_PUT_AWAY, FORGE_LEN)));
        }

        double holdWeight = Anim.inOutCubic(Anim.window(mt, 0.05D, 0.35D))
                * (1.0D - Anim.inOutCubic(Anim.window(mt, BLOWS[2] + 0.10D, BLOWS[2] + 0.38D)));
        Vec3 steadyHilt = weaponPoint().add(right().scale(-0.19D)).add(side().scale(0.06D)).add(0.0D, 0.075D, 0.0D);
        Vec3 leftPos = Anim.lerp(rest(false), steadyHilt, holdWeight);
        return new Vec3[]{rightPos, leftPos};
    }

    @Override
    public double handsStiffness() {
        return moving() ? 52.0D : 20.0D;
    }

    private double sinceLastBlow(double mt) {
        double best = Double.MAX_VALUE;
        for (double b : BLOWS) {
            if (mt >= b) best = mt - b;
        }
        return best;
    }

    @Override
    public double cameraKick() {
        double kick = 0.0D;
        double mt = moveTime();
        if (mt >= 0.0D && (this.activeAnim == ActiveAnim.HAMMER_ENHANCE || this.activeAnim == ActiveAnim.HAMMER_REPAIR)) {
            double sb = sinceLastBlow(mt);
            if (sb < 1.0D) {
                kick = Math.max(kick, 0.52D * Math.exp(-sb * 13.0D));
            }
        }
        double sinceOutcome = Scene.clock() - this.outcomeKickAt;
        if (sinceOutcome >= 0.0D && sinceOutcome < 0.6D) {
            kick = Math.max(kick, 0.68D * Math.exp(-sinceOutcome * 10.0D));
        }
        return kick;
    }

    @Override
    public double flash() {
        double f = 0.0D;
        double mt = moveTime();
        if (mt >= 0.0D && (this.activeAnim == ActiveAnim.HAMMER_ENHANCE || this.activeAnim == ActiveAnim.HAMMER_REPAIR)) {
            double sb = sinceLastBlow(mt);
            if (sb < 0.5D) {
                f = Math.max(f, 0.11D * Math.exp(-sb * 16.0D));
            }
        }
        double sinceOutcome = Scene.clock() - this.outcomeFlashAt;
        if (sinceOutcome >= 0.0D && sinceOutcome < 0.65D) {
            f = Math.max(f, 0.24D * Math.exp(-sinceOutcome * 7.5D));
        }
        return f;
    }

    @Override
    public int flashColor() {
        double sinceOutcome = Scene.clock() - this.outcomeFlashAt;
        if (sinceOutcome >= 0.0D && sinceOutcome < 0.65D) {
            return this.outcomeFlashColor;
        }
        return 0xFFE698;
    }

    @Override
    public void renderScene(PoseStack poseStack, MultiBufferSource buffers, Camera camera, int packedLight) {
        if (outro()) {
            drawLeaving(poseStack, buffers, camera, packedLight);
            return;
        }

        Vec3 camPos = camera.getPosition();
        double mt = moveTime();
        ItemStack weapon = slot(SaoBlacksmithMenu.SLOT_WEAPON);
        if (weapon.isEmpty() && mt >= 0.0D && mt < BLOWS[2] + 0.06D) {
            weapon = this.animWeaponSnapshot;
        }
        ItemStack catalyst = slot(SaoBlacksmithMenu.SLOT_CATALYST);
        ItemStack protection = slot(SaoBlacksmithMenu.SLOT_PROTECTION);

        // Draw weapon lengthwise across Lisbeth's center forging face
        if (!weapon.isEmpty()) {
            boolean block = ItemPlacer.isBlock(weapon);
            float scale = block ? 0.24F : 0.56F;
            float yaw = ItemPlacer.awayYaw(this.side) + 45.0F;
            Vec3 wp = weaponPoint().add(0.0D, block ? (scale * 0.5D) : 0.004D, 0.0D);
            ItemPlacer.drawOriented(poseStack, buffers, camPos, weapon, wp, ItemPlacer.lying(yaw, 0.0F), scale, packedLight);

            // Arcane cyan Appraisal circle for unidentified weapons or active Appraisal scan
            if (SaoAppraisalManager.isUnidentified(weapon) || this.activeAnim == ActiveAnim.APPRAISE_SCAN) {
                double pulse = 0.24D + 0.03D * Math.sin(Scene.clock() * 4.0D);
                EnchantFx.circle(poseStack, buffers, camPos, weaponPoint().add(0.0D, 0.025D, 0.0D),
                        pulse, Scene.clock() * 0.9D, EnchantFx.CirclePalette.LAPIS, 0.72F);
                if (this.activeAnim == ActiveAnim.APPRAISE_SCAN && mt >= 0.0D) {
                    float beamAlpha = (float) (0.55D * Anim.hump(Anim.window(mt, 0.1D, 1.05D)));
                    EnchantFx.beam(poseStack, buffers, camPos, weaponPoint(), 0.55D, 0.16D, Scene.clock() * 2.0D,
                            0.25F * beamAlpha, 0.85F * beamAlpha, 1.0F * beamAlpha);
                }
            }
        }

        // Draw Catalyst stack on left bench tray
        if (!catalyst.isEmpty()) {
            ItemPlacer.render(poseStack, buffers, camPos, catalyst, catalystPoint(), this.side, 101L, 0.0F, 1.0F, packedLight, 1.15F);
        }

        // Draw Protection Crystal on right bench tray with soft cyan barrier aura
        if (!protection.isEmpty()) {
            ItemPlacer.render(poseStack, buffers, camPos, protection, protectionPoint(), this.side, 202L, 0.0F, 1.0F, packedLight, 1.12F);
            float glow = (float) (0.20D + 0.05D * Math.sin(Scene.clock() * 3.5D));
            EnchantFx.disc(poseStack, buffers, camPos, protectionPoint().add(0.0D, 0.005D, 0.0D),
                    0.15D, Scene.clock() * 0.6D, EnchantFx.GLOW, 0.35F * glow, 0.90F * glow, 1.0F * glow);
        }

        // Draw blacksmith hammer during forging strikes
        if (mt >= 0.0D) {
            SwingPose sw = hammerAt(mt);
            if (sw != null) {
                SaoCinematicRenderUtil.drawHammer(
                        poseStack, buffers, camPos,
                        sw.grip(),
                        handleDirection(sw.angleDeg()),
                        headAxis(sw.angleDeg()),
                        packedLight
                );
            }
        }
    }

    @Override
    public void renderWorld(PoseStack poseStack, MultiBufferSource buffers, Vec3 camPos, int packedLight) {
        Minecraft mc = Minecraft.getInstance();
        Camera camera = mc.gameRenderer.getMainCamera();
        double clk = Scene.clock();

        // Surface glow rings under the 3 physical bench trays
        drawTrayRing(poseStack, buffers, camPos, weaponPoint(), this.target == Target.SLOT_WEAPON, 0.18D, 1.0F, 0.72F, 0.25F, clk);
        drawTrayRing(poseStack, buffers, camPos, catalystPoint(), this.target == Target.SLOT_CATALYST, 0.12D, 0.25F, 0.85F, 1.0F, clk);
        drawTrayRing(poseStack, buffers, camPos, protectionPoint(), this.target == Target.SLOT_PROTECTION, 0.12D, 0.45F, 0.95F, 0.85F, clk);

        // Diegetic 3D SAO Blacksmith Telemetry Holo-Card floating cleanly above the anvil
        renderTelemetryHoloCard(poseStack, buffers, camPos, mc.font, clk);

        if (moving()) {
            return;
        }

        SaoBlacksmithMenu m = menu();
        int selectedStatIdx = m != null ? m.getSelectedStatIndex() : 0;
        ItemStack weapon = slot(SaoBlacksmithMenu.SLOT_WEAPON);

        // Always-available Forge Catalog & Raid Hone holographic buttons
        SaoCinematicRenderUtil.drawHoloBadge(
                poseStack, buffers, camera, forgeCatalogPos(),
                Component.literal("⚒ Xưởng Rèn 40+ CT ↗"),
                0.0046F,
                this.target == Target.BTN_FORGE_CATALOG ? 0xFFFFFFFF : 0xFFE6EDF3,
                this.target == Target.BTN_FORGE_CATALOG ? 0xE6E29012 : 0xCC1B2430,
                this.target == Target.BTN_FORGE_CATALOG ? 0xFFFFE082 : 0xFF64748B
        );

        boolean honed = m != null && m.isSyncedRaidHoned();
        SaoCinematicRenderUtil.drawHoloBadge(
                poseStack, buffers, camera, honeActionPos(),
                Component.literal(honed ? "⚡ Đã Mài Raid" : "⚡ Mài Raid"),
                0.0046F,
                honed ? 0xFFFDE047 : (this.target == Target.BTN_HONE ? 0xFFFFFFFF : 0xFFBAE6FD),
                this.target == Target.BTN_HONE ? 0xE60284C7 : 0xCC16202C,
                honed ? 0xFFFACC15 : 0xFF38BDF8
        );

        if (weapon.isEmpty()) {
            SaoCinematicRenderUtil.drawHoloBadge(
                    poseStack, buffers, camera, primaryActionPos(),
                    Component.literal("✦ Đặt Vũ Khí SAO Lên Mặt Đe ✦"),
                    0.0050F, 0xFFFFF4DC, 0xB818202C, 0xFFF7B02D
            );
            return;
        }

        // Repair emblem if damaged
        if (weapon.isDamageableItem() && weapon.isDamaged()) {
            int repairCost = SaoBlacksmithService.computeRepairCost(weapon, 1.0F, false);
            SaoCinematicRenderUtil.drawHoloBadge(
                    poseStack, buffers, camera, repairActionPos(),
                    Component.literal("🔧 Sửa · " + repairCost + " Col"),
                    0.0046F,
                    this.target == Target.BTN_REPAIR ? 0xFFFFFFFF : 0xFF86EFAC,
                    this.target == Target.BTN_REPAIR ? 0xE616A34A : 0xCC14261E,
                    0xFF4ADE80
            );
        }

        if (!(weapon.getItem() instanceof SAOSwordItem sword)) {
            return;
        }

        // Unidentified weapon -> Appraisal prompt
        if (SaoAppraisalManager.isUnidentified(weapon)) {
            SaoCinematicRenderUtil.drawHoloBadge(
                    poseStack, buffers, camera, primaryActionPos(),
                    Component.literal("✦ GIÁM ĐỊNH VŨ KHÍ (" + SaoSmithingAndAppraisalRules.BASE_NPC_APPRAISAL_COST_COL + " Col) ✦"),
                    0.0054F,
                    0xFFFFFFFF,
                    this.target == Target.BTN_PRIMARY ? 0xEC0284C7 : 0xD4112233,
                    0xFF38BDF8
            );
            return;
        }

        // 5 Holographic [S/Q/A/H/D] stat nodes arched above the sword
        for (int i = 0; i < 5; i++) {
            boolean active = (i == selectedStatIdx);
            boolean hovered = (this.target.ordinal() == Target.STAT_S.ordinal() + i);
            int bg = active ? 0xF0E29012 : (hovered ? 0xDD2C3A4E : 0xBB161D28);
            int border = active ? 0xFFFFFFFF : STAT_COLORS[i];
            int txt = active ? 0xFFFFFFFF : STAT_COLORS[i];
            SaoCinematicRenderUtil.drawHoloBadge(
                    poseStack, buffers, camera, statNodePos(i),
                    Component.literal("[" + SaoBlacksmithMenu.STATS[i] + "]"),
                    active ? 0.0055F : 0.0048F,
                    txt, bg, border
            );
        }

        // Primary Enhance button with live Col cost & rate
        int lvl = SAOSwordItem.getEnhancementLevel(weapon);
        int prof = m != null ? m.getSyncedSmithProf() : 0;
        char statChar = SaoBlacksmithMenu.STATS[selectedStatIdx];
        boolean hasCat = SaoBlacksmithService.matchesCatalystForStat(slot(SaoBlacksmithMenu.SLOT_CATALYST), statChar);
        boolean hasProt = SaoBlacksmithMenu.isProtectionCrystal(slot(SaoBlacksmithMenu.SLOT_PROTECTION));
        float chance = SaoSmithingAndAppraisalRules.computeEnhanceSuccessChance(lvl, prof, hasCat, false);
        float shatter = SaoSmithingAndAppraisalRules.computeShatterChanceOnFail(lvl, hasProt);
        int cost = SAOSwordItem.computeUpgradeCost(lvl, 1.0F, 1.0F);
        int pct = Math.round(chance * 100.0F);

        String label = lvl >= 50
                ? "★ ĐÃ ĐẠT +50 MASTERWORK ★"
                : String.format("⚒ RÈN +%d → +%d [%c] · %d%% · %d Col%s",
                lvl, lvl + 1, statChar, pct, cost, shatter > 0.0F ? " ⚠VỠ" : "");
        int bg = this.target == Target.BTN_PRIMARY
                ? (shatter > 0.0F ? 0xE6B91C1C : 0xECE29012)
                : 0xCC182230;
        int border = shatter > 0.0F ? 0xFFF87171 : 0xFFF7B02D;

        SaoCinematicRenderUtil.drawHoloBadge(
                poseStack, buffers, camera, primaryActionPos(),
                Component.literal(label),
                0.0052F, 0xFFFFFFFF, bg, border
        );
    }

    private void drawTrayRing(PoseStack poseStack, MultiBufferSource buffers, Vec3 camPos, Vec3 point,
                              boolean hovered, double radius, float r, float g, float b, double clk) {
        float intensity = hovered
                ? (float) (0.28D + 0.07D * Math.sin(clk * 6.0D))
                : 0.08F;
        EnchantFx.disc(poseStack, buffers, camPos, point.add(0.0D, 0.003D, 0.0D),
                hovered ? radius * 1.12D : radius, clk * 0.4D, EnchantFx.GLOW,
                r * intensity, g * intensity, b * intensity);
    }

    private void renderTelemetryHoloCard(PoseStack poseStack, MultiBufferSource buffers, Vec3 camPos, Font font, double clk) {
        SaoBlacksmithMenu m = menu();
        if (m == null) return;

        float hw = 136.0F;
        float hh = 36.0F;
        this.telemetryPlane.pushToPose(poseStack, camPos);
        Matrix4f mat = poseStack.last().pose();

        SaoCinematicRenderUtil.drawSaoHoloWindow(
                buffers, mat, -hw, -hh, hw, hh,
                0xCF111824, 0xBBF7B02D, 0xFFFDE047, 0.96F, clk
        );

        // Header line: Lisbeth Forge · Col · Smith Proficiency
        SaoCinematicRenderUtil.fillGlassRect(buffers, mat, -hw + 2.0F, -hh + 2.0F, hw - 2.0F, -19.0F,
                -1.8F, 0xDCE29012);
        int col = m.getSyncedCol();
        int prof = m.getSyncedSmithProf();
        int statIdx = m.getSelectedStatIndex();
        String head = String.format("⚒ ĐE RÈN LISBETH  ·  %d Col  ·  Thông Thạo: %d  ·  [%c]",
                col, prof, SaoBlacksmithMenu.STATS[statIdx]);
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat, head, 0.0F, -31.0F, 264, 0xFFFFFFFF);

        // Active forging / appraisal progress meter during hammer animation
        double mt = moveTime();
        if (mt >= 0.0D && (this.activeAnim == ActiveAnim.HAMMER_ENHANCE || this.activeAnim == ActiveAnim.HAMMER_REPAIR)) {
            int strikeNum = Math.min(3, this.blowsDone);
            float frac = (float) Math.min(1.0D, mt / BLOWS[2]);
            SaoCinematicRenderUtil.fillGlassRect(buffers, mat, -118.0F, -10.0F, 118.0F, 4.0F, -1.5F, 0xCC0F172A);
            SaoCinematicRenderUtil.fillGlowRect(buffers, mat, -116.0F, -8.5F, -116.0F + 232.0F * frac, 2.5F, -0.9F, 0xFFF7B02D);
            SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                    String.format("⚒ ĐANG RÈN · NHỊP BÚA %d / 3 ⚒", Math.max(1, strikeNum)),
                    0.0F, 11.0F, 256, 0xFFFDE047);
            poseStack.popPose();
            return;
        }
        if (mt >= 0.0D && this.activeAnim == ActiveAnim.APPRAISE_SCAN) {
            float frac = (float) Math.min(1.0D, mt / APPRAISE_LEN);
            SaoCinematicRenderUtil.fillGlassRect(buffers, mat, -118.0F, -10.0F, 118.0F, 4.0F, -1.5F, 0xCC0F172A);
            SaoCinematicRenderUtil.fillGlowRect(buffers, mat, -116.0F, -8.5F, -116.0F + 232.0F * frac, 2.5F, -0.9F, 0xFF38BDF8);
            SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                    "✦ ĐANG QUÉT GIÁM ĐỊNH CARDINAL... ✦", 0.0F, 11.0F, 256, 0xFF7DD3FC);
            poseStack.popPose();
            return;
        }

        ItemStack weapon = slot(SaoBlacksmithMenu.SLOT_WEAPON);
        double sinceFeedback = clk - lastServerFeedbackAt;
        if (!lastServerFeedback.isBlank() && sinceFeedback >= 0.0D && sinceFeedback < 4.5D) {
            int msgColor = lastServerFeedbackSuccess ? 0xFF4ADE80 : 0xFFF87171;
            SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                    lastServerFeedback, 0.0F, -11.0F, 260, msgColor);
        } else if (!weapon.isEmpty() && weapon.getItem() instanceof SAOSwordItem swItem) {
            int lvl = SAOSwordItem.getEnhancementLevel(weapon);
            int att = SAOSwordItem.getEnhancementAttemptsUsed(weapon);
            int maxAtt = swItem.getMaxEnhancementAttempts();
            String line1 = String.format("%s +%d  ·  Lượt: %d/%d  ·  [S:%d Q:%d A:%d H:%d D:%d]",
                    weapon.getHoverName().getString(), lvl, att, maxAtt,
                    SAOSwordItem.getSharpness(weapon), SAOSwordItem.getQuickness(weapon),
                    SAOSwordItem.getAccuracy(weapon), SAOSwordItem.getHeaviness(weapon),
                    SAOSwordItem.getDurabilityUp(weapon));
            SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat, line1, 0.0F, -12.0F, 262, 0xFFFFF4DC);
        } else if (!weapon.isEmpty()) {
            String line1 = weapon.getHoverName().getString()
                    + (weapon.isDamaged() ? (" · Độ bền: " + (weapon.getMaxDamage() - weapon.getDamageValue()) + "/" + weapon.getMaxDamage()) : " · Nguyên vẹn");
            SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat, line1, 0.0F, -12.0F, 262, 0xFFE2E8F0);
        } else {
            SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                    "Trái: Quặng Xúc Tác [S/Q/A/H/D]  ·  Giữa: Vũ Khí  ·  Phải: Tinh Thể Bảo Hộ",
                    0.0F, -12.0F, 262, 0xFFCBD5E1);
        }

        // Bottom tray readiness readout
        char statChar = SaoBlacksmithMenu.STATS[statIdx];
        boolean hasCat = SaoBlacksmithService.matchesCatalystForStat(slot(SaoBlacksmithMenu.SLOT_CATALYST), statChar);
        boolean hasProt = SaoBlacksmithMenu.isProtectionCrystal(slot(SaoBlacksmithMenu.SLOT_PROTECTION));
        String catTxt = hasCat ? ("✓ Xúc tác [" + statChar + "] (+10%)") : ("○ Khay trái: Xúc tác [" + statChar + "]");
        String protTxt = hasProt ? "🛡 Bảo Hộ Chống Vỡ: BẬT" : "○ Khay phải: Bảo Hộ (+6+)";
        SaoCinematicRenderUtil.drawClippedText(font, buffers, mat, catTxt, -128.0F, 8.0F, 128,
                hasCat ? 0xFF38BDF8 : 0xFF94A3B8);
        SaoCinematicRenderUtil.drawRightClippedText(font, buffers, mat, protTxt, 128.0F, 8.0F, 128,
                hasProt ? 0xFF4ADE80 : 0xFF94A3B8);

        // Quick tip
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                "Nhánh đang chọn: " + STAT_NAMES[statIdx] + "  ·  Shift+Chuột phải vào đe để mở GUI cũ",
                0.0F, 22.0F, 262, 0xFF94A3B8);

        poseStack.popPose();
    }

    @Override
    public void renderScreen(GuiGraphics g, Font font, float presence) {
        // Diegetic 3D telemetry panel above Lisbeth's anvil displays all blacksmith stats & server toasts.
    }

    @Override
    public List<Component> tooltip(ItemStack carried) {
        if (!carried.isEmpty() || moving()) {
            return List.of();
        }
        ItemStack s = switch (this.target) {
            case SLOT_WEAPON -> slot(SaoBlacksmithMenu.SLOT_WEAPON);
            case SLOT_CATALYST -> slot(SaoBlacksmithMenu.SLOT_CATALYST);
            case SLOT_PROTECTION -> slot(SaoBlacksmithMenu.SLOT_PROTECTION);
            default -> ItemStack.EMPTY;
        };
        if (!s.isEmpty()) {
            Minecraft mc = Minecraft.getInstance();
            return s.getTooltipLines(net.minecraft.world.item.Item.TooltipContext.of(mc.level), mc.player,
                    net.minecraft.world.item.TooltipFlag.NORMAL);
        }
        if (this.target.ordinal() >= Target.STAT_S.ordinal() && this.target.ordinal() <= Target.STAT_D.ordinal()) {
            int idx = this.target.ordinal() - Target.STAT_S.ordinal();
            List<Component> lines = new ArrayList<>();
            lines.add(Component.literal("✦ Cường Hóa Thông Số: " + STAT_NAMES[idx]).withStyle(ChatFormatting.GOLD));
            lines.add(Component.literal("Đặt quặng xúc tác vào khay trái để +10% Tỷ lệ & +25% Đại Thành Công.")
                    .withStyle(ChatFormatting.GRAY));
            return lines;
        }
        return List.of();
    }

    @Override
    public Component hint() {
        return switch (this.target) {
            case SLOT_WEAPON -> Component.literal("Click: Đặt/Lấy Vũ Khí · Shift+Click từ túi đồ để đặt nhanh");
            case SLOT_CATALYST -> Component.literal("Click: Đặt/Lấy Quặng Xúc Tác [S/Q/A/H/D]");
            case SLOT_PROTECTION -> Component.literal("Click: Đặt/Lấy Tinh Thể Bảo Hộ Chống Vỡ (+6 trở lên)");
            case BTN_PRIMARY -> Component.literal("Click: Bắt đầu Rèn Cường Hóa / Giám Định trên Đe Lisbeth");
            case BTN_REPAIR -> Component.literal("Click: Rèn phục hồi 100% độ bền trang bị");
            case BTN_HONE -> Component.literal("Click: Mài sắc lưỡi kiếm chuẩn bị Raid Boss (10 phút)");
            case BTN_FORGE_CATALOG -> Component.literal("Click: Mở giao diện Xưởng Rèn đầy đủ (40+ công thức vũ khí & giáp)");
            case STAT_S, STAT_Q, STAT_A, STAT_H, STAT_D -> Component.literal("Click: Chọn nhánh cường hóa Lisbeth");
            default -> Component.literal("Đặt kiếm vào giữa đe · Chọn [S/Q/A/H/D] · Shift+Chuột phải vào đe để mở GUI cũ");
        };
    }
}
