package com.saofulldive.client.compat.cinematic;

import com.mojang.blaze3d.vertex.PoseStack;
import com.saofulldive.common.block.TeleportGateBlock;
import com.saofulldive.common.block.entity.TeleportGateBlockEntity;
import com.saofulldive.common.capability.SAOPlayerCapability;
import com.saofulldive.common.capability.SAOPlayerStats;
import com.saofulldive.common.inventory.SaoTeleportGateCatalog;
import com.saofulldive.common.inventory.SaoTeleportGateCatalog.FloorTab;
import com.saofulldive.common.inventory.SaoTeleportGateCatalog.GateMeta;
import com.saofulldive.common.inventory.SaoTeleportGateMenu;
import com.saofulldive.core.config.SAOClientConfig;
import dev.dyslexic.cinematic.api.client.AddonMenuStation;
import dev.dyslexic.cinematic.client.Anim;
import dev.dyslexic.cinematic.client.CameraRig;
import dev.dyslexic.cinematic.client.EnchantFx;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * First-person 3D holographic Floor & Town selection console for Aincrad Teleport Gates
 * ({@code sao_fulldive:teleport_gate}).
 *
 * Default interaction: full Aincrad model -> radial floor dial -> discovered gate map.
 * L toggles the original curved 3-wing Cardinal AR display:
 * - Left Wing (+20 deg): Rotating 3D miniature Aincrad floating castle spire with live current/target
 *   floor beams + 6 interactive floor bracket filter tabs.
 * - Center Main Panel: Scrollable 3D glass town cards with Floor pills, live unlock/discovery badges,
 *   3D hover Z-elevation, and clickable scroll track + mouse wheel support.
 * - Right Wing (-20 deg): Destination telemetry (region, canon landmark lore, Safe Zone, unlock rule),
 *   tactile 3D Link-Start activation button with animated charge bar, and exit button.
 * - Unified ray-plane hit testing across all 3 wings with live 3D SAO diamond cursor reticle and
 *   first-person hand tracking.
 */
public final class SaoTeleportGateStation extends AddonMenuStation<SaoTeleportGateMenu> {

    private static final int VISIBLE_ROWS = 6;
    private static final double CHARGE_LEN = 1.25D;
    private static final float PX_SCALE = 0.00255F;

    // Logical pixel geometry of the 3 curved wings (0,0 = panel center)
    private static final float CENTER_HALF_W = 122.0F;
    private static final float CENTER_HALF_H = 108.0F;
    private static final float LEFT_HALF_W = 54.0F;
    private static final float LEFT_HALF_H = 108.0F;
    private static final float RIGHT_HALF_W = 72.0F;
    private static final float RIGHT_HALF_H = 108.0F;

    private static final float ROW_X0 = -114.0F;
    private static final float ROW_X1 = 98.0F;
    private static final float ROW_START_Y = -70.0F;
    private static final float ROW_HEIGHT = 24.0F;
    private static final float ROW_STEP = 26.0F;

    private static final float SCROLL_X0 = 102.0F;
    private static final float SCROLL_X1 = 115.0F;
    private static final float SCROLL_UP_Y0 = -70.0F;
    private static final float SCROLL_UP_Y1 = -56.0F;
    private static final float SCROLL_DN_Y0 = 70.0F;
    private static final float SCROLL_DN_Y1 = 84.0F;

    private static final float TAB_X0 = -47.0F;
    private static final float TAB_X1 = 47.0F;
    private static final float TAB_START_Y = -12.0F;
    private static final float TAB_HEIGHT = 17.0F;
    private static final float TAB_STEP = 19.0F;

    private static final float ACTIVATE_X0 = -64.0F;
    private static final float ACTIVATE_X1 = 64.0F;
    private static final float ACTIVATE_Y0 = 38.0F;
    private static final float ACTIVATE_Y1 = 72.0F;

    private static final float CLOSE_X0 = -64.0F;
    private static final float CLOSE_X1 = 64.0F;
    private static final float CLOSE_Y0 = 78.0F;
    private static final float CLOSE_Y1 = 98.0F;

    private record GateEntry(
            int globalIndex,
            TeleportGateBlockEntity.GateDefinition def,
            SaoTeleportGateCatalog.GateMeta meta
    ) {}

    private enum HoverKind {
        NONE,
        ROW,
        TAB,
        SCROLL_UP,
        SCROLL_DOWN,
        ACTIVATE,
        CLOSE
    }

    private final Vec3 padTop;
    private final Vec3 consoleOrigin;
    private final SaoCinematicRenderUtil.HoloPlane leftPlane;
    private final SaoCinematicRenderUtil.HoloPlane centerPlane;
    private final SaoCinematicRenderUtil.HoloPlane rightPlane;
    private final List<GateEntry> allEntries;
    private final AincradOrbit orbit;
    private final AincradDisplay display;
    private boolean classic;
    private boolean texturesPrepared;
    private final List<GateEntry> filteredEntries = new ArrayList<>();

    private SaoTeleportGateCatalog.FloorTab activeTab = SaoTeleportGateCatalog.FloorTab.ALL;
    private int scrollOffset = 0;
    private int selectedGlobalIndex = 0;
    private int chargingGlobalIndex = -1;

    private HoverKind hoverKind = HoverKind.NONE;
    private int hoverArg = -1; // globalIndex for ROW, tab ordinal for TAB
    private int hoverWing = 0; // -1 left, 0 center, +1 right
    private float hoverPx = 0.0F;
    private float hoverPy = 0.0F;
    private int lastHoverSignature = 0;

    private double openedAt = -1.0D;
    private double clickPulseAt = -10.0D;
    private int clickWing = 0;
    private float clickPx = 0.0F;
    private float clickPy = 0.0F;
    private boolean selectionInitialized = false;
    private boolean chargeChimePlayed = false;
    private int moteTick = 0;

    public SaoTeleportGateStation(BlockPos pos, BlockState state, Direction side) {
        super(pos, side, SaoTeleportGateMenu.class, 0);
        double surfaceY = (state.hasProperty(TeleportGateBlock.SLAB) && state.getValue(TeleportGateBlock.SLAB)) ? 0.50D : 1.00D;
        this.padTop = new Vec3(pos.getX() + 0.5D, pos.getY() + surfaceY, pos.getZ() + 0.5D);
        this.consoleOrigin = this.padTop.add(side().scale(0.18D)).add(0.0D, 1.38D, 0.0D);

        Vec3 r = right();
        Vec3 n = side();
        double wingAngle = Math.toRadians(20.0D);
        double cosW = Math.cos(wingAngle);
        double sinW = Math.sin(wingAngle);
        double wingGap = 0.024D;

        double centerHalfMeters = CENTER_HALF_W * PX_SCALE;
        double leftHalfMeters = LEFT_HALF_W * PX_SCALE;
        double rightHalfMeters = RIGHT_HALF_W * PX_SCALE;

        Vec3 leftOrigin = this.consoleOrigin
                .subtract(r.scale(centerHalfMeters + wingGap + leftHalfMeters * cosW))
                .add(n.scale(leftHalfMeters * sinW));
        Vec3 rightOrigin = this.consoleOrigin
                .add(r.scale(centerHalfMeters + wingGap + rightHalfMeters * cosW))
                .add(n.scale(rightHalfMeters * sinW));

        this.centerPlane = SaoCinematicRenderUtil.HoloPlane.create(this.consoleOrigin, r, n, 0.0D, 5.0D, PX_SCALE);
        this.leftPlane = SaoCinematicRenderUtil.HoloPlane.create(leftOrigin, r, n, 20.0D, 5.0D, PX_SCALE);
        this.rightPlane = SaoCinematicRenderUtil.HoloPlane.create(rightOrigin, r, n, -20.0D, 5.0D, PX_SCALE);

        List<TeleportGateBlockEntity.GateDefinition> raw = TeleportGateBlockEntity.getAllTownGates();
        List<GateEntry> built = new ArrayList<>(raw.size());
        for (int i = 0; i < raw.size(); i++) {
            TeleportGateBlockEntity.GateDefinition g = raw.get(i);
            built.add(new GateEntry(i, g, SaoTeleportGateCatalog.resolveMeta(g)));
        }
        this.allEntries = List.copyOf(built);
        this.orbit = new AincradOrbit(built.stream().map(e -> mapGate(e.def(), e.meta())).toList());
        this.display = new AincradDisplay(this.orbit);
        rebuildFiltered();
    }

    static AincradOrbit.Gate mapGate(TeleportGateBlockEntity.GateDefinition gate, GateMeta meta) {
        BlockPos anchor = gate.authoredGateAnchor();
        int floor = gate.floor();
        // The authored .sao regions are centered on X = 0, 4096 and 8192, with Z = 0.
        float extent = floor == 1 ? 2048f : 1024f;
        String tile = switch (gate.gateId()) {
            case TeleportGateBlockEntity.GATE_F1_BEGINNINGS -> "beginnings";
            case TeleportGateBlockEntity.GATE_F1_HORUNKA -> "horunka";
            case TeleportGateBlockEntity.GATE_F1_TOLBANA -> "tolbana";
            case TeleportGateBlockEntity.GATE_F2_URBUS -> "urbus";
            case TeleportGateBlockEntity.GATE_F2_TARAN -> "taran";
            case TeleportGateBlockEntity.GATE_F3_ZUMFUT -> "zumfut";
            case TeleportGateBlockEntity.GATE_F3_DESSEL -> "dessel";
            default -> "";
        };
        return new AincradOrbit.Gate(floor, gate.gateId(), meta.shortName(), meta.region(), tile,
                anchor == null ? 0 : (anchor.getX() - 4096 * (floor - 1)) / extent,
                anchor == null ? 0 : anchor.getZ() / extent);
    }

    private void syncOrbit() {
        var player = Minecraft.getInstance().player;
        if (player == null || menu() == null || moving()) return;
        var stats = player.getData(SAOPlayerCapability.PLAYER_STATS);
        boolean creative = player.isCreative();
        String current = currentGateId();
        this.orbit.sync(currentGateFloor(), current, n -> creative || stats.isSyncedFloorUnlocked(n),
                i -> {
                    String id = this.allEntries.get(i).def().gateId();
                    return creative || current.equalsIgnoreCase(id) || stats.hasDiscoveredGate(id);
                });
    }

    private void rebuildFiltered() {
        this.filteredEntries.clear();
        for (GateEntry e : this.allEntries) {
            if (this.activeTab.matches(e.def().floor())) {
                this.filteredEntries.add(e);
            }
        }
        int maxScroll = Math.max(0, this.filteredEntries.size() - VISIBLE_ROWS);
        this.scrollOffset = Mth.clamp(this.scrollOffset, 0, maxScroll);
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
        // Vertical floating AR hologram console -> uses Reach.FACE_HIGH (1.85) instead of SURFACE_HIGH (1.42)
        return false;
    }

    @Override
    public Vec3 center() {
        return this.padTop;
    }

    @Override
    public Vec3 workPoint() {
        // Stays well inside Reach.inReach [-0.6, +1.85] whether standing ON the pad or 1 block below it
        return this.padTop.add(0.0D, 0.55D, 0.0D);
    }

    @Override
    public List<Vec3> workSamples() {
        Vec3 r = right().scale(0.32D);
        return List.of(
                this.padTop.add(0.0D, 0.45D, 0.0D),
                this.consoleOrigin,
                this.consoleOrigin.add(r),
                this.consoleOrigin.subtract(r),
                this.padTop.add(side().scale(0.24D)).add(0.0D, 0.85D, 0.0D)
        );
    }

    @Override
    public SoundEvent touchSound() {
        return SoundEvents.AMETHYST_BLOCK_CHIME;
    }

    @Override
    public boolean worksAtAnAngle() {
        return true;
    }

    @Override
    public List<Vec3> approach(LocalPlayer player) {
        Vec3 dest = new Vec3(
                this.padTop.x + this.side.getStepX() * 1.12D,
                player.getY(),
                this.padTop.z + this.side.getStepZ() * 1.12D
        );
        return Math.hypot(dest.x - player.getX(), dest.z - player.getZ()) > 0.08D
                ? List.of(dest)
                : List.of();
    }

    @Override
    public CameraRig.Pose lean() {
        Vec3 camPos = this.padTop.add(side().scale(1.04D)).add(0.0D, 1.48D, 0.0D);
        Vec3 lookAt = this.consoleOrigin.add(0.0D, -0.02D, 0.0D);
        return SaoCinematicRenderUtil.lookPose(camPos, lookAt);
    }

    @Override
    public double leanFov() {
        return 62.0D;
    }

    @Override
    public float bodyPitch() {
        return 4.0F;
    }

    @Override
    public Vec3 rest(boolean rightHand) {
        return this.padTop
                .add(side().scale(0.56D))
                .add(right().scale(rightHand ? 0.32D : -0.32D))
                .add(0.0D, 1.04D, 0.0D);
    }

    @Override
    protected Vec3 restPoint(int slotIndex) {
        return this.consoleOrigin;
    }

    private String currentGateId() {
        SaoTeleportGateMenu m = menu();
        return m != null ? m.getCurrentGateId() : "";
    }

    private int currentGateFloor() {
        SaoTeleportGateMenu m = menu();
        return m != null ? m.getGateFloor() : 1;
    }

    private boolean isCurrentGate(TeleportGateBlockEntity.GateDefinition gate) {
        String cur = currentGateId();
        return !cur.isEmpty() && gate.gateId().equalsIgnoreCase(cur);
    }

    private boolean isFloorUnlocked(int floor) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return floor == 1;
        SAOPlayerStats stats = mc.player.getData(SAOPlayerCapability.PLAYER_STATS);
        return stats.isSyncedFloorUnlocked(floor);
    }

    private boolean isGateDiscovered(TeleportGateBlockEntity.GateDefinition gate) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        SAOPlayerStats stats = mc.player.getData(SAOPlayerCapability.PLAYER_STATS);
        return stats.hasDiscoveredGate(gate.gateId()) || isCurrentGate(gate);
    }

    private boolean isCreativeBypass() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.player.isCreative();
    }

    private boolean canTravelTo(TeleportGateBlockEntity.GateDefinition gate) {
        if (isCreativeBypass()) return true;
        return isFloorUnlocked(gate.floor()) && isGateDiscovered(gate);
    }

    private int countTravelableInTab(FloorTab tab) {
        int count = 0;
        for (GateEntry e : this.allEntries) {
            if (tab.matches(e.def().floor()) && canTravelTo(e.def())) {
                count++;
            }
        }
        return count;
    }

    private int countTotalInTab(FloorTab tab) {
        int count = 0;
        for (GateEntry e : this.allEntries) {
            if (tab.matches(e.def().floor())) {
                count++;
            }
        }
        return count;
    }

    @Nullable
    private GateEntry previewEntry() {
        if (this.hoverKind == HoverKind.ROW && this.hoverArg >= 0 && this.hoverArg < this.allEntries.size()) {
            return this.allEntries.get(this.hoverArg);
        }
        if (this.selectedGlobalIndex >= 0 && this.selectedGlobalIndex < this.allEntries.size()) {
            return this.allEntries.get(this.selectedGlobalIndex);
        }
        return this.allEntries.isEmpty() ? null : this.allEntries.get(0);
    }

    @Override
    public void beforeFrame() {
        super.beforeFrame();
        double clk = Scene.clock();
        if (!this.texturesPrepared) {
            this.texturesPrepared = true;
            GateCanvas.prepare(this.orbit.gates);
        }
        this.orbit.advance(clk);
        if (this.openedAt < 0.0D) {
            this.openedAt = clk;
            SaoCinematicRenderUtil.playLocalSound(this.consoleOrigin, SoundEvents.AMETHYST_BLOCK_CHIME, 0.55F, 1.45F);
        }
        if (!this.selectionInitialized && menu() != null) {
            this.selectionInitialized = true;
            syncOrbit();
            // Auto-select first travelable destination different from current gate (fallback to current gate)
            int fallbackCurrent = 0;
            int bestOther = -1;
            for (GateEntry e : this.allEntries) {
                if (isCurrentGate(e.def())) {
                    fallbackCurrent = e.globalIndex();
                } else if (bestOther < 0 && canTravelTo(e.def())) {
                    bestOther = e.globalIndex();
                }
            }
            this.selectedGlobalIndex = bestOther >= 0 ? bestOther : fallbackCurrent;
        }

        double mt = moveTime();
        if (mt >= 0.0D && !this.chargeChimePlayed && mt >= 0.55D) {
            this.chargeChimePlayed = true;
            SaoCinematicRenderUtil.playLocalSound(this.padTop, SoundEvents.AMETHYST_BLOCK_CHIME, 0.9F, 1.65F);
            Fx.motes(this.consoleOrigin, 0.45D, 36, 0.20F, 0.92F, 1.0F, 0.65D);
        } else if (mt < 0.0D) {
            this.chargeChimePlayed = false;
        }
    }

    @Override
    public void clearCursor() {
        super.clearCursor();
        this.orbit.cursor = false;
        this.orbit.hover = AincradOrbit.Target.NONE;
        this.orbit.arg = -1;
        this.hoverKind = HoverKind.NONE;
        this.hoverArg = -1;
    }

    @Override
    public void updateCursor(boolean overPanel) {
        clearCursor();
        if (overPanel || menu() == null || moving()) {
            this.lastHoverSignature = 0;
            return;
        }

        if (!this.classic) {
            double[] hit = this.centerPlane.hitPixels();
            if (hit == null) return;
            this.orbit.hit((float) hit[0], (float) hit[1]);
            if (this.orbit.cursor) {
                this.aim = this.centerPlane.worldPoint(this.orbit.mx, this.orbit.my, .04);
            }
            return;
        }

        // 1. Check Center Main Panel first (Town rows + 3D Scroll arrows)
        double[] cHit = this.centerPlane.hitPixels();
        if (cHit != null && Math.abs(cHit[0]) <= CENTER_HALF_W + 4.0D && Math.abs(cHit[1]) <= CENTER_HALF_H + 4.0D) {
            double px = cHit[0];
            double py = cHit[1];
            this.hoverWing = 0;
            this.hoverPx = (float) Mth.clamp(px, -CENTER_HALF_W, CENTER_HALF_W);
            this.hoverPy = (float) Mth.clamp(py, -CENTER_HALF_H, CENTER_HALF_H);
            this.aim = this.centerPlane.worldPoint(this.hoverPx, this.hoverPy, 0.08D);

            if (px >= SCROLL_X0 - 2.0D && px <= SCROLL_X1 + 2.0D) {
                if (py >= SCROLL_UP_Y0 && py <= SCROLL_UP_Y1) {
                    setHover(HoverKind.SCROLL_UP, 0);
                    return;
                }
                if (py >= SCROLL_DN_Y0 && py <= SCROLL_DN_Y1) {
                    setHover(HoverKind.SCROLL_DOWN, 0);
                    return;
                }
            }
            if (px >= ROW_X0 && px <= ROW_X1) {
                int maxVisible = Math.min(VISIBLE_ROWS, this.filteredEntries.size() - this.scrollOffset);
                for (int r = 0; r < maxVisible; r++) {
                    float ry0 = ROW_START_Y + r * ROW_STEP;
                    if (py >= ry0 && py <= ry0 + ROW_HEIGHT) {
                        GateEntry entry = this.filteredEntries.get(this.scrollOffset + r);
                        setHover(HoverKind.ROW, entry.globalIndex());
                        return;
                    }
                }
            }
            this.lastHoverSignature = 0;
            return;
        }

        // 2. Check Left Wing (Floor Filter Tabs)
        double[] lHit = this.leftPlane.hitPixels();
        if (lHit != null && Math.abs(lHit[0]) <= LEFT_HALF_W + 4.0D && Math.abs(lHit[1]) <= LEFT_HALF_H + 4.0D) {
            double px = lHit[0];
            double py = lHit[1];
            this.hoverWing = -1;
            this.hoverPx = (float) Mth.clamp(px, -LEFT_HALF_W, LEFT_HALF_W);
            this.hoverPy = (float) Mth.clamp(py, -LEFT_HALF_H, LEFT_HALF_H);
            this.aim = this.leftPlane.worldPoint(this.hoverPx, this.hoverPy, 0.08D);

            if (px >= TAB_X0 && px <= TAB_X1) {
                FloorTab[] tabs = FloorTab.values();
                for (int i = 0; i < tabs.length; i++) {
                    float ty0 = TAB_START_Y + i * TAB_STEP;
                    if (py >= ty0 && py <= ty0 + TAB_HEIGHT) {
                        setHover(HoverKind.TAB, i);
                        return;
                    }
                }
            }
            this.lastHoverSignature = 0;
            return;
        }

        // 3. Check Right Wing (Activate Teleport & Close buttons)
        double[] rHit = this.rightPlane.hitPixels();
        if (rHit != null && Math.abs(rHit[0]) <= RIGHT_HALF_W + 4.0D && Math.abs(rHit[1]) <= RIGHT_HALF_H + 4.0D) {
            double px = rHit[0];
            double py = rHit[1];
            this.hoverWing = 1;
            this.hoverPx = (float) Mth.clamp(px, -RIGHT_HALF_W, RIGHT_HALF_W);
            this.hoverPy = (float) Mth.clamp(py, -RIGHT_HALF_H, RIGHT_HALF_H);
            this.aim = this.rightPlane.worldPoint(this.hoverPx, this.hoverPy, 0.08D);

            if (px >= ACTIVATE_X0 && px <= ACTIVATE_X1 && py >= ACTIVATE_Y0 && py <= ACTIVATE_Y1) {
                setHover(HoverKind.ACTIVATE, this.selectedGlobalIndex);
                return;
            }
            if (px >= CLOSE_X0 && px <= CLOSE_X1 && py >= CLOSE_Y0 && py <= CLOSE_Y1) {
                setHover(HoverKind.CLOSE, 0);
                return;
            }
            this.lastHoverSignature = 0;
            return;
        }

        this.lastHoverSignature = 0;
    }

    private void setHover(HoverKind kind, int arg) {
        this.hoverKind = kind;
        this.hoverArg = arg;
        int sig = (kind.ordinal() + 1) * 1000 + arg;
        if (sig != this.lastHoverSignature) {
            this.lastHoverSignature = sig;
            SaoCinematicRenderUtil.playLocalSound(this.consoleOrigin, SoundEvents.UI_BUTTON_CLICK.value(), 0.16F, 1.72F);
        }
    }

    private void recordClickPulse() {
        this.clickPulseAt = Scene.clock();
        this.clickWing = this.hoverWing;
        this.clickPx = this.hoverPx;
        this.clickPy = this.hoverPy;
    }

    @Override
    public void scroll(double delta) {
        if (moving()) return;
        if (!this.classic) {
            if (delta != 0) this.orbit.scroll(delta > 0 ? 1 : -1);
            return;
        }
        int maxScroll = Math.max(0, this.filteredEntries.size() - VISIBLE_ROWS);
        if (delta < 0.0D) {
            this.scrollOffset = Math.min(maxScroll, this.scrollOffset + 1);
        } else if (delta > 0.0D) {
            this.scrollOffset = Math.max(0, this.scrollOffset - 1);
        }
    }

    @Override
    public Vec3 handTarget(Vec3 aim, Vec3 shoulder, boolean carrying, double tap) {
        if (!this.classic) {
            // Keep the first-person hand below the selected number / pin.
            return aim.add(side().scale(.045 - .02 * tap)).add(0, -.14 + .035 * tap, 0);
        }
        Vec3 dir = new Vec3(aim.x - shoulder.x, 0.0D, aim.z - shoulder.z);
        Vec3 flat = dir.lengthSqr() > 1.0E-5D ? dir.normalize() : forward();
        return aim.subtract(flat.scale(0.10D - 0.045D * tap)).add(0.0D, -0.025D, 0.0D);
    }

    @Override
    public Vec3 heldItemPoint(Vec3 hand, Vec3 shoulder) {
        return hand;
    }

    @Override
    protected void act(int button, boolean shift) {
        if (!this.classic && !moving()) {
            if (button == 1) {
                if (this.orbit.page != AincradOrbit.Page.TOWER) this.orbit.back();
            } else if (button == 0) {
                if (this.orbit.hover == AincradOrbit.Target.EXIT) Scene.leave();
                else this.orbit.press(shift);
            }
            return;
        }
        if (button != 0 || moving()) {
            return;
        }
        switch (this.hoverKind) {
            case TAB -> {
                FloorTab[] tabs = FloorTab.values();
                if (this.hoverArg >= 0 && this.hoverArg < tabs.length) {
                    recordClickPulse();
                    this.activeTab = tabs[this.hoverArg];
                    this.scrollOffset = 0;
                    rebuildFiltered();
                    if (!this.filteredEntries.isEmpty()) {
                        boolean selectedVisible = this.filteredEntries.stream()
                                .anyMatch(e -> e.globalIndex() == this.selectedGlobalIndex);
                        if (!selectedVisible) {
                            this.selectedGlobalIndex = this.filteredEntries.get(0).globalIndex();
                        }
                    }
                    SaoCinematicRenderUtil.playLocalSound(this.leftPlane.origin(), SoundEvents.UI_BUTTON_CLICK.value(), 0.45F, 1.35F);
                }
            }
            case SCROLL_UP -> {
                recordClickPulse();
                this.scrollOffset = Math.max(0, this.scrollOffset - 1);
                SaoCinematicRenderUtil.playLocalSound(this.consoleOrigin, SoundEvents.UI_BUTTON_CLICK.value(), 0.30F, 1.45F);
            }
            case SCROLL_DOWN -> {
                recordClickPulse();
                int maxScroll = Math.max(0, this.filteredEntries.size() - VISIBLE_ROWS);
                this.scrollOffset = Math.min(maxScroll, this.scrollOffset + 1);
                SaoCinematicRenderUtil.playLocalSound(this.consoleOrigin, SoundEvents.UI_BUTTON_CLICK.value(), 0.30F, 1.25F);
            }
            case ROW -> {
                if (this.hoverArg < 0 || this.hoverArg >= this.allEntries.size()) return;
                recordClickPulse();
                boolean alreadySelected = (this.selectedGlobalIndex == this.hoverArg);
                this.selectedGlobalIndex = this.hoverArg;
                if (alreadySelected || shift) {
                    launchTeleport(this.hoverArg);
                } else {
                    SaoCinematicRenderUtil.playLocalSound(this.consoleOrigin, SoundEvents.AMETHYST_BLOCK_STEP, 0.55F, 1.45F);
                }
            }
            case ACTIVATE -> {
                recordClickPulse();
                launchTeleport(this.selectedGlobalIndex);
            }
            case CLOSE -> {
                recordClickPulse();
                SaoCinematicRenderUtil.playLocalSound(this.consoleOrigin, SoundEvents.UI_BUTTON_CLICK.value(), 0.40F, 0.85F);
                Scene.leave();
            }
            case NONE -> {}
        }
    }

    @Override
    public void drag(int button) {
        if (button != 0 || this.classic || moving()) return;
        double[] hit = this.centerPlane.hitPixels();
        if (hit != null) this.orbit.drag((float) hit[0], (float) hit[1]);
    }

    @Override
    public void release(int button) {
        if (button != 0 || this.classic || moving() || menu() == null) return;
        var before = this.orbit.page;
        double deniedAt = this.orbit.denied;
        int target = this.orbit.release();
        if (target >= 0) {
            launchTeleport(target);
        } else if (this.orbit.denied != deniedAt) {
            SaoCinematicRenderUtil.playLocalSound(this.consoleOrigin, SoundEvents.BEACON_DEACTIVATE, .34f, 1.2f);
        } else if (before != this.orbit.page || this.orbit.selected >= 0) {
            SaoCinematicRenderUtil.playLocalSound(this.consoleOrigin, SoundEvents.AMETHYST_BLOCK_STEP, .47f, 1.4f);
        }
    }

    @Override
    public boolean keyPressed(int key) {
        if (moving() || menu() == null) return false;
        if (key == GLFW.GLFW_KEY_L) {
            this.classic = !this.classic;
            this.orbit.back();
            clearCursor();
            return true;
        }
        if (this.classic) return super.keyPressed(key);
        if (key == GLFW.GLFW_KEY_LEFT && this.orbit.page != AincradOrbit.Page.TOWER) {
            this.orbit.back();
            return true;
        }
        if (this.orbit.page != AincradOrbit.Page.DIAL || !this.orbit.ready()) return false;
        if (key >= GLFW.GLFW_KEY_KP_0 && key <= GLFW.GLFW_KEY_KP_9) {
            key = GLFW.GLFW_KEY_0 + key - GLFW.GLFW_KEY_KP_0;
        }
        if (key >= GLFW.GLFW_KEY_0 && key <= GLFW.GLFW_KEY_9) {
            this.orbit.digit(key - GLFW.GLFW_KEY_0);
            return true;
        }
        switch (key) {
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> this.orbit.submit();
            case GLFW.GLFW_KEY_BACKSPACE -> this.orbit.erase();
            case GLFW.GLFW_KEY_UP -> this.orbit.scroll(1);
            case GLFW.GLFW_KEY_DOWN -> this.orbit.scroll(-1);
            case GLFW.GLFW_KEY_PAGE_UP -> this.orbit.scroll(10);
            case GLFW.GLFW_KEY_PAGE_DOWN -> this.orbit.scroll(-10);
            default -> { return false; }
        }
        return true;
    }

    private void launchTeleport(int targetGlobalIndex) {
        if (targetGlobalIndex < 0 || targetGlobalIndex >= this.allEntries.size()) {
            deny();
            return;
        }
        GateEntry dest = this.allEntries.get(targetGlobalIndex);
        if (!canTravelTo(dest.def())) {
            deny();
            SaoCinematicRenderUtil.playLocalSound(this.consoleOrigin, SoundEvents.BEACON_DEACTIVATE, 0.55F, 0.75F);
            return;
        }
        this.chargingGlobalIndex = targetGlobalIndex;
        this.chargeChimePlayed = false;
        SaoCinematicRenderUtil.playLocalSound(this.padTop, SoundEvents.BEACON_ACTIVATE, 0.90F, 1.30F);
        Fx.motes(this.padTop.add(0.0D, 0.25D, 0.0D), 0.45D, 34, 0.18F, 0.88F, 1.0F, 0.65D);
        Fx.motes(this.consoleOrigin, 0.35D, 22, 0.35F, 0.95F, 1.0F, 0.45D);

        startMove(CHARGE_LEN, 0.96D, () -> {
            Minecraft mc = Minecraft.getInstance();
            SaoTeleportGateMenu m = menu();
            if (mc.gameMode != null && m != null) {
                mc.gameMode.handleInventoryButtonClick(m.containerId, targetGlobalIndex);
            }
            Scene.leave();
        });
    }

    @Override
    public Vec3[] handsOverride() {
        double mt = moveTime();
        if (mt < 0.0D) return null;
        double lift = Anim.outCubic(Anim.window(mt, 0.0D, 0.60D));
        Vec3 r = Anim.lerp(rest(true), this.padTop.add(side().scale(0.30D)).add(right().scale(0.24D)).add(0.0D, 1.36D, 0.0D), lift);
        Vec3 l = Anim.lerp(rest(false), this.padTop.add(side().scale(0.34D)).add(right().scale(-0.24D)).add(0.0D, 1.24D, 0.0D), lift);
        return new Vec3[]{r, l};
    }

    @Override
    public double cameraKick() {
        double mt = moveTime();
        if (mt < 0.0D) return 0.0D;
        return 0.24D * Anim.inCubic(Anim.window(mt, 0.72D, 1.12D));
    }

    @Override
    public double flash() {
        double mt = moveTime();
        if (mt < 0.0D) return 0.0D;
        return 0.42D * Anim.inCubic(Anim.window(mt, 0.60D, 1.15D));
    }

    @Override
    public int flashColor() {
        return 0x5CE8FF;
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.classic) syncOrbit();
        this.moteTick++;
        if (this.moteTick % 5 == 0) {
            Fx.motes(this.padTop.add(0.0D, 0.12D, 0.0D), 0.55D, 4, 0.18F, 0.88F, 1.0F, 0.50D);
        }
        if (moving() && this.moteTick % 2 == 0) {
            Fx.motes(this.padTop.add(0.0D, 0.65D, 0.0D), 0.42D, 8, 0.30F, 0.94F, 1.0F, 0.72D);
        }
    }

    @Override
    public void onEnd() {
        try {
            super.onEnd();
        } finally {
            this.display.close();
        }
    }

    @Override
    public void renderScene(PoseStack poseStack, MultiBufferSource buffers, Camera camera, int packedLight) {
        Vec3 camPos = camera.getPosition();
        double clk = Scene.clock();
        double mt = moveTime();
        double chargeBoost = mt >= 0.0D ? Anim.inOutCubic(Anim.window(mt, 0.0D, 0.90D)) : 0.0D;

        // Dual counter-rotating cyan Cardinal ground rings under the player & console
        EnchantFx.circle(poseStack, buffers, camPos, this.padTop.add(0.0D, 0.035D, 0.0D),
                0.62D + 0.16D * chargeBoost, clk * (0.55D + chargeBoost * 1.9D),
                EnchantFx.CirclePalette.LAPIS, 0.82F);
        EnchantFx.circle(poseStack, buffers, camPos, this.padTop.add(0.0D, 0.10D, 0.0D),
                0.38D + 0.08D * chargeBoost, -clk * (1.05D + chargeBoost * 2.2D),
                EnchantFx.CirclePalette.LAPIS, 0.72F);

        // Triple-layer ascending Link-Start cyan teleport light pillar during activation
        if (chargeBoost > 0.02D) {
            float b = (float) (0.85D * chargeBoost);
            EnchantFx.beam(poseStack, buffers, camPos, this.padTop, 2.35D, 0.42D + 0.16D * chargeBoost,
                    clk * 2.8D, 0.16F * b, 0.88F * b, 1.0F * b);
            EnchantFx.beam(poseStack, buffers, camPos, this.padTop, 2.55D, 0.20D + 0.08D * chargeBoost,
                    -clk * 4.2D, 0.72F * b, 0.96F * b, 1.0F * b);
            SaoCinematicRenderUtil.drawWorldGlowRing(poseStack, buffers, camPos,
                    this.padTop.add(0.0D, 0.25D + 1.85D * chargeBoost, 0.0D),
                    (float) (0.48D + 0.25D * chargeBoost), 0.025F, 36, 0.38F, 0.94F, 1.0F, b);
        }

        // Render the 3-wing curved SAO Hologram Console persistently in renderScene so it unfurls smoothly on enter
        float openT = this.openedAt < 0.0D
                ? 0.0F
                : (float) Anim.outCubic(Anim.window(clk - this.openedAt, 0.0D, 0.34D));
        float dissolve = mt >= 0.0D ? (float) Anim.inCubic(Anim.window(mt, 0.38D, 0.95D)) : 0.0F;
        float visibility = Mth.clamp(openT * (1.0F - dissolve), 0.0F, 1.0F);
        if (visibility <= 0.02F) {
            return;
        }

        if (!this.classic) {
            if (Scene.phase == Scene.Phase.OUTRO && this.chargingGlobalIndex >= 0) return;
            this.display.render(poseStack, camPos, Minecraft.getInstance().font,
                    this.centerPlane, visibility, openT, mt);
            return;
        }

        float scaleX = 0.88F + 0.12F * openT + 0.08F * dissolve;
        float scaleY = (0.24F + 0.76F * openT) * (1.0F - 0.35F * dissolve);
        float slideY = (1.0F - openT) * 0.08F + dissolve * 0.18F + (float) (Math.sin(clk * 2.1D) * 0.005D);

        Font font = Minecraft.getInstance().font;
        renderCenterPanel(poseStack, buffers, camPos, font, visibility, scaleX, scaleY, slideY, clk);
        renderLeftWing(poseStack, buffers, camPos, font, visibility, scaleX, scaleY, slideY, clk);
        renderRightWing(poseStack, buffers, camPos, font, visibility, scaleX, scaleY, slideY, clk, mt);

        // Render the rotating 3D miniature Aincrad floating castle spire inside the Left Wing's upper bay
        renderMiniAincradSpire(poseStack, buffers, camPos, visibility, slideY, clk);
    }

    private void renderCenterPanel(PoseStack poseStack, MultiBufferSource buffers, Vec3 camPos, Font font,
                                   float alpha, float scaleX, float scaleY, float slideY, double clk) {
        this.centerPlane.pushToPoseAnimated(poseStack, camPos, scaleX, scaleY, slideY);
        Matrix4f mat = poseStack.last().pose();

        SaoCinematicRenderUtil.drawSaoHoloWindow(
                buffers, mat, -CENTER_HALF_W, -CENTER_HALF_H, CENTER_HALF_W, CENTER_HALF_H,
                0xD60B1522, 0xCC38BDF8, 0xFF7DD3FC, alpha, clk
        );

        // Header bar
        SaoCinematicRenderUtil.fillGlassRect(buffers, mat,
                -CENTER_HALF_W + 2.0F, -CENTER_HALF_H + 2.0F, CENTER_HALF_W - 2.0F, -77.0F,
                -1.8F, SaoCinematicRenderUtil.scaleAlpha(0xE80284C7, alpha));
        SaoCinematicRenderUtil.fillGlowRect(buffers, mat,
                -CENTER_HALF_W + 2.0F, -77.5F, CENTER_HALF_W - 2.0F, -76.3F,
                -1.2F, SaoCinematicRenderUtil.scaleAlpha(0xFF7DD3FC, alpha));

        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                "« MẠNG LƯỚI CỔNG DỊCH CHUYỂN AINCRAD »",
                0.0F, -102.0F, 234, SaoCinematicRenderUtil.scaleAlpha(0xFFFFFFFF, alpha));

        int unlockedCount = countTravelableInTab(FloorTab.ALL);
        String subHeader = String.format("Vị trí: Tầng %d  ·  Đã kết nối: %d/%d Cổng  ·  [%s]",
                currentGateFloor(), unlockedCount, this.allEntries.size(), this.activeTab.label);
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                subHeader, 0.0F, -89.0F, 232, SaoCinematicRenderUtil.scaleAlpha(0xFFE0F2FE, alpha));

        // Scrollable 6 Town Cards
        if (this.filteredEntries.isEmpty()) {
            SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                    "Không có cổng dịch chuyển nào trong mục này.",
                    -8.0F, 0.0F, 200, SaoCinematicRenderUtil.scaleAlpha(0xFF94A3B8, alpha));
        } else {
            int maxVisible = Math.min(VISIBLE_ROWS, this.filteredEntries.size() - this.scrollOffset);
            for (int r = 0; r < maxVisible; r++) {
                GateEntry entry = this.filteredEntries.get(this.scrollOffset + r);
                TeleportGateBlockEntity.GateDefinition gate = entry.def();
                float y0 = ROW_START_Y + r * ROW_STEP;
                float y1 = y0 + ROW_HEIGHT;

                boolean current = isCurrentGate(gate);
                boolean unlocked = isFloorUnlocked(gate.floor());
                boolean discovered = isGateDiscovered(gate);
                boolean creative = isCreativeBypass();
                boolean travelable = canTravelTo(gate);
                boolean hovered = (this.hoverKind == HoverKind.ROW && this.hoverArg == entry.globalIndex());
                boolean selected = (this.selectedGlobalIndex == entry.globalIndex());
                boolean charging = (this.chargingGlobalIndex == entry.globalIndex() && moving());

                // 3D parallax Z-pop toward viewer when hovered or selected
                float zPop = charging ? 3.2F : (hovered ? 2.2F : (selected ? 1.2F : 0.0F));
                poseStack.pushPose();
                poseStack.translate(0.0F, 0.0F, zPop);
                Matrix4f rowMat = poseStack.last().pose();

                int cardBg;
                int borderColor;
                if (charging) {
                    cardBg = 0xEC0284C7;
                    borderColor = 0xFFFFFFFF;
                } else if (hovered) {
                    cardBg = travelable ? 0xE60C4A6E : 0xD8334155;
                    borderColor = travelable ? 0xFF7DD3FC : 0xFF94A3B8;
                } else if (selected) {
                    cardBg = travelable ? 0xDD11334D : 0xCC242F3F;
                    borderColor = travelable ? 0xFFF7B02D : 0xFF64748B;
                } else {
                    cardBg = travelable ? 0xBA111C2C : 0xA4121822;
                    borderColor = travelable ? 0x7738BDF8 : 0x55475569;
                }

                SaoCinematicRenderUtil.fillGlassRect(buffers, rowMat, ROW_X0, y0, ROW_X1, y1,
                        -1.5F, SaoCinematicRenderUtil.scaleAlpha(cardBg, alpha));
                SaoCinematicRenderUtil.drawBorder(buffers, rowMat, ROW_X0, y0, ROW_X1, y1,
                        -0.9F, (hovered || selected) ? 1.1F : 0.7F, SaoCinematicRenderUtil.scaleAlpha(borderColor, alpha), true);

                // Glowing left accent strip when selected or hovered
                if (selected || hovered || charging) {
                    int stripCol = charging ? 0xFFFFFFFF : (selected ? 0xFFF7B02D : 0xFF38BDF8);
                    SaoCinematicRenderUtil.fillGlowRect(buffers, rowMat, ROW_X0 + 1.0F, y0 + 2.0F, ROW_X0 + 3.8F, y1 - 2.0F,
                            -0.6F, SaoCinematicRenderUtil.scaleAlpha(stripCol, alpha));
                }

                // Floor pill badge [F01]
                int pillBg = current ? 0xE8D97706 : (travelable ? 0xD80369A1 : (unlocked ? 0xC8475569 : 0xB827272A));
                int pillTxt = current ? 0xFFFFFBEB : (travelable ? 0xFFFFFFFF : 0xFFCBD5E1);
                SaoCinematicRenderUtil.fillGlassRect(buffers, rowMat, ROW_X0 + 6.0F, y0 + 4.0F, ROW_X0 + 32.0F, y1 - 4.0F,
                        -1.0F, SaoCinematicRenderUtil.scaleAlpha(pillBg, alpha));
                SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, rowMat,
                        String.format("F%02d", gate.floor()),
                        ROW_X0 + 19.0F, y0 + 8.0F, 24, SaoCinematicRenderUtil.scaleAlpha(pillTxt, alpha));

                // Short Town Name
                int nameCol = charging ? 0xFFFFFFFF : (travelable ? (hovered || selected ? 0xFFFFFFFF : 0xFFE2F1FF) : 0xFF94A3B8);
                SaoCinematicRenderUtil.drawClippedText(font, buffers, rowMat,
                        entry.meta().shortName(),
                        ROW_X0 + 36.0F, y0 + 4.0F, 126, SaoCinematicRenderUtil.scaleAlpha(nameCol, alpha));

                // Region subtitle line (compact dimmer)
                int regCol = travelable ? 0xFF7DD3FC : 0xFF64748B;
                SaoCinematicRenderUtil.drawClippedText(font, buffers, rowMat,
                        entry.meta().region(),
                        ROW_X0 + 36.0F, y0 + 14.0F, 118, SaoCinematicRenderUtil.scaleAlpha(regCol, alpha * 0.85F));

                // Right status pill
                String badge;
                int badgeCol;
                if (charging) {
                    badge = "✦ NẠP...";
                    badgeCol = 0xFFFFFFFF;
                } else if (current) {
                    badge = "★ TẠI ĐÂY";
                    badgeCol = 0xFFFDE047;
                } else if (unlocked && discovered) {
                    badge = "❖ SẴN SÀNG";
                    badgeCol = 0xFF38BDF8;
                } else if (creative) {
                    badge = "★ CREATIVE";
                    badgeCol = 0xFF67E8F9;
                } else if (unlocked) {
                    badge = "◌ CHƯA ĐẾN";
                    badgeCol = 0xFFFBBF24;
                } else {
                    badge = "🔒 KHÓA";
                    badgeCol = 0xFFF87171;
                }
                SaoCinematicRenderUtil.drawRightClippedText(font, buffers, rowMat,
                        badge, ROW_X1 - 5.0F, y0 + 8.0F, 56, SaoCinematicRenderUtil.scaleAlpha(badgeCol, alpha));

                poseStack.popPose();
            }
        }

        // Right-edge 3D Scrollbar + clickable ▲ / ▼ buttons
        int totalRows = this.filteredEntries.size();
        boolean canScrollUp = this.scrollOffset > 0;
        boolean canScrollDn = this.scrollOffset + VISIBLE_ROWS < totalRows;

        drawScrollBtn(buffers, mat, font, SCROLL_UP_Y0, SCROLL_UP_Y1, "▲",
                canScrollUp, this.hoverKind == HoverKind.SCROLL_UP, alpha);
        drawScrollBtn(buffers, mat, font, SCROLL_DN_Y0, SCROLL_DN_Y1, "▼",
                canScrollDn, this.hoverKind == HoverKind.SCROLL_DOWN, alpha);

        float trackY0 = SCROLL_UP_Y1 + 3.0F;
        float trackY1 = SCROLL_DN_Y0 - 3.0F;
        SaoCinematicRenderUtil.fillGlassRect(buffers, mat, SCROLL_X0 + 3.0F, trackY0, SCROLL_X1 - 3.0F, trackY1,
                -1.6F, SaoCinematicRenderUtil.scaleAlpha(0xAA0F172A, alpha));
        if (totalRows > VISIBLE_ROWS) {
            float trackH = trackY1 - trackY0;
            float thumbH = Math.max(16.0F, trackH * (VISIBLE_ROWS / (float) totalRows));
            float ratio = this.scrollOffset / (float) (totalRows - VISIBLE_ROWS);
            float ty0 = trackY0 + (trackH - thumbH) * ratio;
            SaoCinematicRenderUtil.fillGlowRect(buffers, mat, SCROLL_X0 + 2.5F, ty0, SCROLL_X1 - 2.5F, ty0 + thumbH,
                    -0.9F, SaoCinematicRenderUtil.scaleAlpha(0xEE38BDF8, alpha));
        } else {
            SaoCinematicRenderUtil.fillGlowRect(buffers, mat, SCROLL_X0 + 3.5F, trackY0 + 2.0F, SCROLL_X1 - 3.5F, trackY1 - 2.0F,
                    -0.9F, SaoCinematicRenderUtil.scaleAlpha(0x6638BDF8, alpha));
        }

        // Footer bar
        SaoCinematicRenderUtil.fillGlassRect(buffers, mat,
                -CENTER_HALF_W + 2.0F, 90.0F, CENTER_HALF_W - 2.0F, CENTER_HALF_H - 2.0F,
                -1.8F, SaoCinematicRenderUtil.scaleAlpha(0xCC0D1827, alpha));
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                "Click: Chọn · Click lại / Shift+Click: Dịch chuyển · Lăn chuột cuộn",
                0.0F, 95.0F, 232, SaoCinematicRenderUtil.scaleAlpha(0xFFBAE6FD, alpha * 0.92F));

        // 3D SAO diamond cursor reticle on Center Panel
        drawWingCursorIfActive(buffers, mat, 0, alpha, clk);
        poseStack.popPose();
    }

    private void drawScrollBtn(MultiBufferSource buffers, Matrix4f mat, Font font,
                               float y0, float y1, String arrow, boolean enabled, boolean hovered, float alpha) {
        int bg = hovered && enabled ? 0xE60284C7 : (enabled ? 0xCC162538 : 0x88101824);
        int border = hovered && enabled ? 0xFF7DD3FC : (enabled ? 0xAA38BDF8 : 0x44475569);
        int txt = enabled ? 0xFFFFFFFF : 0xFF475569;
        SaoCinematicRenderUtil.fillGlassRect(buffers, mat, SCROLL_X0, y0, SCROLL_X1, y1,
                -1.5F, SaoCinematicRenderUtil.scaleAlpha(bg, alpha));
        SaoCinematicRenderUtil.drawBorder(buffers, mat, SCROLL_X0, y0, SCROLL_X1, y1,
                -0.9F, 0.8F, SaoCinematicRenderUtil.scaleAlpha(border, alpha), true);
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat, arrow,
                (SCROLL_X0 + SCROLL_X1) * 0.5F, y0 + 3.5F, 12, SaoCinematicRenderUtil.scaleAlpha(txt, alpha));
    }

    private void renderLeftWing(PoseStack poseStack, MultiBufferSource buffers, Vec3 camPos, Font font,
                                float alpha, float scaleX, float scaleY, float slideY, double clk) {
        this.leftPlane.pushToPoseAnimated(poseStack, camPos, scaleX, scaleY, slideY);
        Matrix4f mat = poseStack.last().pose();

        SaoCinematicRenderUtil.drawSaoHoloWindow(
                buffers, mat, -LEFT_HALF_W, -LEFT_HALF_H, LEFT_HALF_W, LEFT_HALF_H,
                0xCF0A1320, 0xBB38BDF8, 0xFF7DD3FC, alpha, clk + 0.35D
        );

        // Upper bay header framing the 3D miniature Aincrad spire
        SaoCinematicRenderUtil.fillGlassRect(buffers, mat, -LEFT_HALF_W + 4.0F, -104.0F, LEFT_HALF_W - 4.0F, -18.0F,
                -1.8F, SaoCinematicRenderUtil.scaleAlpha(0xA8050B14, alpha));
        SaoCinematicRenderUtil.drawBorder(buffers, mat, -LEFT_HALF_W + 4.0F, -104.0F, LEFT_HALF_W - 4.0F, -18.0F,
                -1.2F, 0.7F, SaoCinematicRenderUtil.scaleAlpha(0x7738BDF8, alpha), true);

        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                "✦ THÁP AINCRAD ✦", 0.0F, -100.0F, 94, SaoCinematicRenderUtil.scaleAlpha(0xFF7DD3FC, alpha));

        GateEntry preview = previewEntry();
        int previewFloor = preview != null ? preview.def().floor() : currentGateFloor();
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                String.format("Mục tiêu: Tầng %02d/100", previewFloor),
                0.0F, -29.0F, 96, SaoCinematicRenderUtil.scaleAlpha(0xFFFDE047, alpha));

        // 6 interactive Floor Filter Tabs
        FloorTab[] tabs = FloorTab.values();
        int curFloor = currentGateFloor();
        for (int i = 0; i < tabs.length; i++) {
            FloorTab tab = tabs[i];
            float y0 = TAB_START_Y + i * TAB_STEP;
            float y1 = y0 + TAB_HEIGHT;
            boolean active = (this.activeTab == tab);
            boolean hovered = (this.hoverKind == HoverKind.TAB && this.hoverArg == i);
            int ready = countTravelableInTab(tab);
            int total = countTotalInTab(tab);
            boolean hasCurrent = tab.matches(curFloor);

            int bg = active ? 0xEC0284C7 : (hovered ? 0xDD15334C : 0xB8111C2C);
            int border = active ? 0xFFFFFFFF : (hovered ? 0xFF7DD3FC : 0x6638BDF8);
            SaoCinematicRenderUtil.fillGlassRect(buffers, mat, TAB_X0, y0, TAB_X1, y1,
                    -1.4F, SaoCinematicRenderUtil.scaleAlpha(bg, alpha));
            SaoCinematicRenderUtil.drawBorder(buffers, mat, TAB_X0, y0, TAB_X1, y1,
                    -0.8F, active ? 1.1F : 0.7F, SaoCinematicRenderUtil.scaleAlpha(border, alpha), true);

            // Status diamond dot on left of tab
            int dotColor = hasCurrent ? 0xFFFDE047 : (ready > 0 ? 0xFF38BDF8 : 0xFF64748B);
            SaoCinematicRenderUtil.drawDiamondGlow(buffers, mat, TAB_X0 + 7.5F, (y0 + y1) * 0.5F, -0.5F, 2.3F,
                    SaoCinematicRenderUtil.scaleAlpha(dotColor, alpha));

            SaoCinematicRenderUtil.drawClippedText(font, buffers, mat,
                    tab.label, TAB_X0 + 14.0F, y0 + 4.5F, 54,
                    SaoCinematicRenderUtil.scaleAlpha(active ? 0xFFFFFFFF : 0xFFE2E8F0, alpha));
            SaoCinematicRenderUtil.drawRightClippedText(font, buffers, mat,
                    ready + "/" + total, TAB_X1 - 4.0F, y0 + 4.5F, 26,
                    SaoCinematicRenderUtil.scaleAlpha(ready > 0 ? 0xFFBAE6FD : 0xFF64748B, alpha));
        }

        drawWingCursorIfActive(buffers, mat, -1, alpha, clk);
        poseStack.popPose();
    }

    private void renderRightWing(PoseStack poseStack, MultiBufferSource buffers, Vec3 camPos, Font font,
                                 float alpha, float scaleX, float scaleY, float slideY, double clk, double mt) {
        this.rightPlane.pushToPoseAnimated(poseStack, camPos, scaleX, scaleY, slideY);
        Matrix4f mat = poseStack.last().pose();

        SaoCinematicRenderUtil.drawSaoHoloWindow(
                buffers, mat, -RIGHT_HALF_W, -RIGHT_HALF_H, RIGHT_HALF_W, RIGHT_HALF_H,
                0xD40A1320, 0xBB38BDF8, 0xFF7DD3FC, alpha, clk + 0.70D
        );

        GateEntry preview = previewEntry();
        if (preview != null) {
            TeleportGateBlockEntity.GateDefinition gate = preview.def();
            GateMeta meta = preview.meta();
            boolean current = isCurrentGate(gate);
            boolean unlocked = isFloorUnlocked(gate.floor());
            boolean discovered = isGateDiscovered(gate);
            boolean creative = isCreativeBypass();
            boolean travelable = canTravelTo(gate);

            // Top Floor & Safe Zone Banner
            int headBg = current ? 0xE6B45309 : (travelable ? 0xE60369A1 : 0xCC334155);
            SaoCinematicRenderUtil.fillGlassRect(buffers, mat, -RIGHT_HALF_W + 3.0F, -105.0F, RIGHT_HALF_W - 3.0F, -64.0F,
                    -1.7F, SaoCinematicRenderUtil.scaleAlpha(headBg, alpha));
            SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                    String.format("« TẦNG %02d · SAFE ZONE »", gate.floor()),
                    0.0F, -100.0F, 132, SaoCinematicRenderUtil.scaleAlpha(0xFFFDE047, alpha));
            SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                    meta.shortName(), 0.0F, -87.0F, 132, SaoCinematicRenderUtil.scaleAlpha(0xFFFFFFFF, alpha));
            SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                    meta.region(), 0.0F, -75.0F, 132, SaoCinematicRenderUtil.scaleAlpha(0xFFBAE6FD, alpha));

            // Middle Canon Lore & Telemetry Card
            SaoCinematicRenderUtil.fillGlassRect(buffers, mat, -RIGHT_HALF_W + 5.0F, -58.0F, RIGHT_HALF_W - 5.0F, 31.0F,
                    -1.6F, SaoCinematicRenderUtil.scaleAlpha(0xBB0D1827, alpha));
            SaoCinematicRenderUtil.drawBorder(buffers, mat, -RIGHT_HALF_W + 5.0F, -58.0F, RIGHT_HALF_W - 5.0F, 31.0F,
                    -1.0F, 0.7F, SaoCinematicRenderUtil.scaleAlpha(0x7738BDF8, alpha), true);

            SaoCinematicRenderUtil.drawClippedText(font, buffers, mat,
                    "❖ " + meta.loreLine1(), -63.0F, -52.0F, 126, SaoCinematicRenderUtil.scaleAlpha(0xFFE2F1FF, alpha));
            SaoCinematicRenderUtil.drawClippedText(font, buffers, mat,
                    "  " + meta.loreLine2(), -63.0F, -41.0F, 126, SaoCinematicRenderUtil.scaleAlpha(0xFFCBD5E1, alpha));

            // Glowing separator
            SaoCinematicRenderUtil.fillGlowRect(buffers, mat, -62.0F, -28.0F, 62.0F, -27.2F,
                    -0.9F, SaoCinematicRenderUtil.scaleAlpha(0x8838BDF8, alpha));

            // Live connection & requirement status
            String statusLine;
            int statusCol;
            if (current) {
                statusLine = "★ Bạn đang ở cổng này";
                statusCol = 0xFFFDE047;
            } else if (unlocked && discovered) {
                statusLine = "❖ Đã kết nối mạng Cardinal";
                statusCol = 0xFF4ADE80;
            } else if (creative) {
                statusLine = "★ Creative: Mở mọi tầng";
                statusCol = 0xFF67E8F9;
            } else if (!unlocked) {
                statusLine = "🔒 Tầng " + gate.floor() + " đang bị phong ấn";
                statusCol = 0xFFF87171;
            } else {
                statusLine = "◌ Chưa đặt chân tới quảng trường";
                statusCol = 0xFFFBBF24;
            }
            SaoCinematicRenderUtil.drawClippedText(font, buffers, mat,
                    statusLine, -63.0F, -22.0F, 126, SaoCinematicRenderUtil.scaleAlpha(statusCol, alpha));

            String feeLine = creative && !(unlocked && discovered)
                    ? "✦ Phí: 0 Col (Creative)"
                    : "✦ Phí: Miễn phí qua Cổng";
            SaoCinematicRenderUtil.drawClippedText(font, buffers, mat,
                    feeLine, -63.0F, -10.0F, 126, SaoCinematicRenderUtil.scaleAlpha(0xFF7DD3FC, alpha));

            SaoCinematicRenderUtil.drawClippedText(font, buffers, mat,
                    travelable ? "✦ Điểm đáp: Quảng trường An Toàn" : ("▸ " + meta.unlockBossHint()),
                    -63.0F, 3.0F, 126, SaoCinematicRenderUtil.scaleAlpha(travelable ? 0xFFBAE6FD : 0xFFFCA5A5, alpha));

            SaoCinematicRenderUtil.drawClippedText(font, buffers, mat,
                    "✦ Chế độ: Link-Start 3D Gate",
                    -63.0F, 16.0F, 126, SaoCinematicRenderUtil.scaleAlpha(0xFF94A3B8, alpha));

            // Big tactile 3D Activate Teleport button
            boolean hovAct = (this.hoverKind == HoverKind.ACTIVATE);
            boolean charging = moving();
            float pulse = 0.85F + 0.15F * (float) Math.sin(clk * 4.5D);
            int actBg;
            int actBorder;
            if (charging) {
                actBg = 0xF00284C7;
                actBorder = 0xFFFFFFFF;
            } else if (travelable) {
                actBg = hovAct ? 0xF2E29012 : 0xE20284C7;
                actBorder = hovAct ? 0xFFFFE58F : 0xFF7DD3FC;
            } else {
                actBg = 0xB8291B22;
                actBorder = 0x88EF4444;
            }

            poseStack.pushPose();
            poseStack.translate(0.0F, 0.0F, (hovAct && travelable) || charging ? 2.4F : 0.6F);
            Matrix4f actMat = poseStack.last().pose();
            SaoCinematicRenderUtil.fillGlassRect(buffers, actMat, ACTIVATE_X0, ACTIVATE_Y0, ACTIVATE_X1, ACTIVATE_Y1,
                    -1.4F, SaoCinematicRenderUtil.scaleAlpha(actBg, alpha));
            SaoCinematicRenderUtil.drawBorder(buffers, actMat, ACTIVATE_X0, ACTIVATE_Y0, ACTIVATE_X1, ACTIVATE_Y1,
                    -0.7F, 1.25F, SaoCinematicRenderUtil.scaleAlpha(actBorder, alpha * pulse), true);

            if (charging && mt >= 0.0D) {
                float frac = (float) Mth.clamp(mt / 0.96D, 0.0D, 1.0D);
                SaoCinematicRenderUtil.fillGlowRect(buffers, actMat,
                        ACTIVATE_X0 + 2.0F, ACTIVATE_Y0 + 2.0F,
                        Mth.lerp(frac, ACTIVATE_X0 + 2.0F, ACTIVATE_X1 - 2.0F), ACTIVATE_Y1 - 2.0F,
                        -0.9F, SaoCinematicRenderUtil.scaleAlpha(0xAA7DD3FC, alpha));
                SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, actMat,
                        String.format("✦ LINK START · %d%% ✦", Math.round(frac * 100.0F)),
                        0.0F, ACTIVATE_Y0 + 12.0F, 122, SaoCinematicRenderUtil.scaleAlpha(0xFFFFFFFF, alpha));
            } else if (travelable) {
                SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, actMat,
                        "✦ KÍCH HOẠT DỊCH CHUYỂN ✦",
                        0.0F, ACTIVATE_Y0 + 7.0F, 122, SaoCinematicRenderUtil.scaleAlpha(0xFFFFFFFF, alpha));
                SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, actMat,
                        "→ Tầng " + gate.floor() + " · " + meta.shortName(),
                        0.0F, ACTIVATE_Y0 + 19.0F, 122, SaoCinematicRenderUtil.scaleAlpha(0xFFFFF4DC, alpha));
            } else {
                SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, actMat,
                        "🔒 CHƯA MỞ KHÓA CỔNG",
                        0.0F, ACTIVATE_Y0 + 12.0F, 122, SaoCinematicRenderUtil.scaleAlpha(0xFFFCA5A5, alpha));
            }
            poseStack.popPose();
        }

        // Close / Exit 3D button
        boolean hovClose = (this.hoverKind == HoverKind.CLOSE);
        SaoCinematicRenderUtil.fillGlassRect(buffers, mat, CLOSE_X0, CLOSE_Y0, CLOSE_X1, CLOSE_Y1,
                -1.4F, SaoCinematicRenderUtil.scaleAlpha(hovClose ? 0xDC7F1D1D : 0xB8182230, alpha));
        SaoCinematicRenderUtil.drawBorder(buffers, mat, CLOSE_X0, CLOSE_Y0, CLOSE_X1, CLOSE_Y1,
                -0.8F, 0.9F, SaoCinematicRenderUtil.scaleAlpha(hovClose ? 0xFFFCA5A5 : 0x8864748B, alpha), true);
        SaoCinematicRenderUtil.drawCenteredClippedText(font, buffers, mat,
                "✕ RỜI CỔNG (ESC)", 0.0F, CLOSE_Y0 + 6.0F, 120,
                SaoCinematicRenderUtil.scaleAlpha(hovClose ? 0xFFFFFFFF : 0xFFCBD5E1, alpha));

        drawWingCursorIfActive(buffers, mat, 1, alpha, clk);
        poseStack.popPose();
    }

    /**
     * Renders a live rotating 3D miniature holographic Aincrad floating castle floating directly
     * in front of the Left Wing's upper bay, highlighting both the player's current Floor (Gold)
     * and the previewed destination Floor (Electric Cyan) with a connecting vertical energy beam.
     */
    private void renderMiniAincradSpire(PoseStack poseStack, MultiBufferSource buffers, Vec3 camPos,
                                        float alpha, float slideY, double clk) {
        Vec3 spireBase = this.leftPlane.worldPoint(0.0D, -38.0D, 0.055D).add(0.0D, slideY, 0.0D);
        double totalHeight = 0.135D;
        double maxRadius = 0.056D;

        int curFloor = Mth.clamp(currentGateFloor(), 1, 100);
        GateEntry preview = previewEntry();
        int dstFloor = preview != null ? Mth.clamp(preview.def().floor(), 1, 100) : curFloor;

        // 8 stacked tapered glowing Aincrad floor discs (conical floating castle silhouette)
        int tiers = 8;
        for (int t = 0; t < tiers; t++) {
            float frac = t / (float) (tiers - 1);
            double y = frac * totalHeight;
            // Iconic Aincrad silhouette: slightly widest around Floor 1-10, tapering to slender Floor 100 spire
            float radius = (float) (maxRadius * Math.pow(1.0D - frac * 0.84D, 1.15D));
            float ringAlpha = (0.30F + 0.14F * (1.0F - frac)) * alpha;
            SaoCinematicRenderUtil.drawWorldGlowRing(
                    poseStack, buffers, camPos, spireBase.add(0.0D, y, 0.0D),
                    radius, 0.0022F, 24, 0.20F, 0.82F, 1.0F, ringAlpha
            );
        }

        // 4 rotating wireframe ribs forming Aincrad's floating cone + inverted lower base crystal
        Vec3 apex = spireBase.add(0.0D, totalHeight + 0.016D, 0.0D);
        Vec3 bottomTip = spireBase.add(0.0D, -0.022D, 0.0D);
        double spin = clk * 0.55D;
        for (int i = 0; i < 4; i++) {
            double ang = spin + i * (Math.PI * 0.5D);
            Vec3 rim = spireBase.add(Math.cos(ang) * maxRadius, 0.0D, Math.sin(ang) * maxRadius);
            SaoCinematicRenderUtil.drawWorldGlowBeam(poseStack, buffers, camPos, rim, apex, 0.0018F,
                    0.28F, 0.86F, 1.0F, 0.34F * alpha);
            SaoCinematicRenderUtil.drawWorldGlowBeam(poseStack, buffers, camPos, rim, bottomTip, 0.0016F,
                    0.18F, 0.72F, 1.0F, 0.26F * alpha);
        }

        // Current Floor Ring (Bright pulsing Gold)
        double curFrac = (curFloor - 1) / 99.0D;
        Vec3 curPos = spireBase.add(0.0D, curFrac * totalHeight, 0.0D);
        float curR = (float) (maxRadius * Math.pow(1.0D - curFrac * 0.84D, 1.15D) + 0.008D);
        SaoCinematicRenderUtil.drawWorldGlowRing(poseStack, buffers, camPos, curPos,
                curR, 0.0038F, 28, 1.0F, 0.82F, 0.22F, 0.92F * alpha);

        // Previewed Destination Floor Ring (Electric Cyan-White pulsing ring + vertical transfer beam)
        double dstFrac = (dstFloor - 1) / 99.0D;
        Vec3 dstPos = spireBase.add(0.0D, dstFrac * totalHeight, 0.0D);
        float pulse = 0.75F + 0.25F * (float) Math.sin(clk * 6.0D);
        float dstR = (float) (maxRadius * Math.pow(1.0D - dstFrac * 0.84D, 1.15D) + 0.010D + 0.003D * pulse);
        SaoCinematicRenderUtil.drawWorldGlowRing(poseStack, buffers, camPos, dstPos,
                dstR, 0.0044F, 28, 0.45F, 0.98F, 1.0F, 0.96F * alpha * pulse);

        if (curFloor != dstFloor) {
            SaoCinematicRenderUtil.drawWorldGlowBeam(poseStack, buffers, camPos, curPos, dstPos, 0.0034F,
                    0.45F, 0.95F, 1.0F, 0.72F * alpha * pulse);
        }
    }

    private void drawWingCursorIfActive(MultiBufferSource buffers, Matrix4f mat, int wingId, float alpha, double clk) {
        if (!moving() && this.aim != null && this.hoverWing == wingId) {
            float clickPulse = 0.0F;
            if (this.clickWing == wingId) {
                double dt = clk - this.clickPulseAt;
                if (dt >= 0.0D && dt < 0.28D) {
                    clickPulse = (float) (1.0D - dt / 0.28D);
                }
            }
            SaoCinematicRenderUtil.drawHoloCursor(buffers, mat, this.hoverPx, this.hoverPy, 3.8F, clickPulse, alpha);
        }
    }

    @Override
    public void renderWorld(PoseStack poseStack, MultiBufferSource buffers, Vec3 camPos, int packedLight) {
        // Rendered seamlessly across INTRO/ACTIVE/OUTRO inside renderScene()
    }

    @Override
    public void renderScreen(GuiGraphics g, Font font, float presence) {
        // Diegetic 3D console carries all telemetry cleanly — no blocking 2D overlay bar needed.
    }

    @Override
    public Component hint() {
        if (!this.classic) {
            return Component.literal(switch (this.orbit.page) {
                case TOWER -> "L · Danh sách cổng     Esc · Rời cổng";
                case DIAL -> "Kéo vòng hoặc lăn chuột  ·  Nhập 1–100 rồi Enter  ·  Chuột phải để quay lại";
                case MAP -> "Kéo bản đồ  ·  Lăn chuột để thu phóng  ·  Chuột phải để quay lại";
            });
        }
        return switch (this.hoverKind) {
            case ROW -> {
                GateEntry e = (this.hoverArg >= 0 && this.hoverArg < this.allEntries.size())
                        ? this.allEntries.get(this.hoverArg) : null;
                if (e == null) yield Component.literal("Chọn thị trấn Aincrad");
                if (!canTravelTo(e.def())) {
                    yield Component.literal("🔒 " + e.meta().unlockBossHint());
                }
                yield (this.selectedGlobalIndex == e.globalIndex())
                        ? Component.literal("Click lần nữa: Kích hoạt Cổng Dịch Chuyển → Tầng " + e.def().floor() + " (" + e.meta().shortName() + ")")
                        : Component.literal("Click: Xem thông tin · Shift+Click: Dịch chuyển ngay → " + e.meta().shortName());
            }
            case TAB -> Component.literal("Click: Lọc danh sách thị trấn theo cụm Tầng Aincrad");
            case SCROLL_UP, SCROLL_DOWN -> Component.literal("Click hoặc lăn con lăn chuột để cuộn danh sách");
            case ACTIVATE -> {
                GateEntry sel = previewEntry();
                if (sel != null && canTravelTo(sel.def())) {
                    yield Component.literal("Click: LINK START → " + sel.def().townName());
                }
                yield Component.literal("Điểm đến này chưa được mở khóa!");
            }
            case CLOSE -> Component.literal("Click hoặc nhấn ESC để rời Cổng Dịch Chuyển");
            case NONE -> Component.literal("L · Mô hình Aincrad    Lăn chuột · Cuộn danh sách    Esc · Rời cổng");
        };
    }
}
