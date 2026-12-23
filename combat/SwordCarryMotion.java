package com.saofulldive.client.combat;

import com.saofulldive.common.combat.SwordCarryProfile;
import com.saofulldive.common.combat.SwordSheatheManager;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One torso-local path for the hand, case and sword. +Y is down, +Z is behind the player.
 * Phase always runs from the drawn pose (0) to the seated pose (1), including in reverse.
 */
public final class SwordCarryMotion {
    private SwordCarryMotion() {}

    public static final float EPIC_SCALE = 0.94F;
    public static final float EPIC_ORIGIN = 0.41F;

    static Vector3f toEpicLocal(Vector3f point) {
        return new Vector3f(-point.x, EPIC_ORIGIN - point.y, point.z).mul(EPIC_SCALE);
    }

    public static final float ALIGN = 0.36F;
    private static final float SEAT = 0.705F;

    /** All points are in chest space. The case and blade have separate paths until contact. */
    public record Mount(Vector3f mouth, Quaternionf rotation, float slide, float lift, float phase,
                        Vector3f palm, Quaternionf blade, boolean back, boolean armor,
                        boolean hook) {
        public Vector3f grip(SwordCarryProfile profile) {
            return new Vector3f(palm);
        }

        public Vector3f guide() {
            return rotation.transform(new Vector3f(0, 0.022F, 0)).add(mouth);
        }

        public boolean ownsBlade() {
            return phase >= (back || hook ? SEAT : ALIGN);
        }

        public boolean seated() {
            return phase >= SEAT;
        }

        public float contact() {
            return ease(0.0F, 0.135F, phase) * (1 - ease(0.852F, 1F, phase));
        }

        /** Retract along the hilt before dropping the empty hand clear of the carrying side. */
        public Vector3f handTarget(SwordCarryProfile profile, boolean left) {
            if (phase <= SEAT) return grip(profile);
            float sign = left ? -1 : 1;
            float release = ease(SEAT, 0.908F, phase);
            float arc = 4 * release * (1 - release);
            if (hook && !back) {
                return new Vector3f(palm).lerp(new Vector3f(-sign * .51F, .68F, -.09F), release)
                        .add(-sign * .16F * arc, -.055F * arc, 0);
            }
            if (back) {
                return new Vector3f(palm).lerp(new Vector3f(-sign * 0.79F, 0.245F, -0.055F), release)
                        .add(-sign * 0.049F * arc, -0.092F * arc, 0);
            }
            float offset = profile.gripOffset();
            Vector3f seated = orientation(sign, 22, 30).transform(new Vector3f(0, -offset, 0));
            seated.add(sign * 0.143F, 0.354F, -0.279F - (armor ? 0.027F : 0));
            return seated.lerp(new Vector3f(-sign * 0.431F, 0.462F, -0.34F), release)
                    .add(0, -0.021F * arc, -0.105F * arc);
        }

        public float guideWeight() {
            // The free hand can only reach a front-facing hip case.
            return back || hook ? 0 : ease(0, 0.155F, phase) * (1 - ease(0.83F, 1.0F, phase));
        }
    }

    public static float ease(float from, float to, float x) {
        float t = Float.isFinite(x) ? Math.clamp((x - from) / (to - from), 0F, 1F) : 0F;
        return t * t * (3 - 2 * t);
    }

    public static float phase(SwordCarryProfile profile, float time, boolean trailing) {
        float t = Float.isFinite(time) ? Math.clamp(time, 0F, 1F) : 0F;
        if (trailing) t = Math.max(0, (t - 0.075F) / 0.925F);
        // Long blades spend more of the gesture on the approach. Preserve both endpoints.
        float delay = Math.clamp((profile.length() * profile.scale() - 1.14F) * 0.52F, -0.18F, 0.18F);
        float timing = switch (profile.kind()) {
            case DAGGER -> -.135F;
            case HAMMER, MACE, AXE -> .21F;
            case CLEAVER -> .09F;
            case SCYTHE -> .16F;
            case POLE -> .115F;
            default -> delay;
        };
        return t - timing * t * (1 - t);
    }

    public static Mount forEntry(Player player, SwordSheatheManager.BackRenderPlan plan,
                                 SwordSheatheManager.RenderEntry entry) {
        float time = entry.held() ? ClientSheatheAnimator.stowTime(player, entry.sheathed()) : 1;
        return forEntry(player, plan, entry, SwordSheatheManager.usesBackMount(player, plan), time);
    }

    public static Mount forEntry(LivingEntity player, SwordSheatheManager.BackRenderPlan plan,
                                 SwordSheatheManager.RenderEntry entry, boolean back, float time) {
        boolean mirrored = entry.offHand() ^ (player.getMainArm() == HumanoidArm.LEFT);
        boolean second = plan.isDual() && entry.offHand();
        float phase = phase(entry.profile(), time, second);
        boolean armor = !player.getItemBySlot(EquipmentSlot.CHEST).isEmpty();
        return sample(entry.profile(), phase, back, mirrored, second, armor, plan.isDual());
    }

    public static Mount sample(SwordCarryProfile profile, float phase, boolean back,
                               boolean mirrored, boolean second, boolean armor) {
        return sample(profile, phase, back, mirrored, second, armor, second);
    }

    static Mount sample(SwordCarryProfile profile, float phase, boolean back,
                        boolean mirrored, boolean second, boolean armor, boolean dual) {
        float t = Float.isFinite(phase) ? Math.clamp(phase, 0F, 1F) : 0F;
        float sign = mirrored ? -1 : 1;
        if (!back) return profile.beltHook() ? belt(profile, t, sign, armor) : hip(profile, t, sign, armor);
        if (profile.fullCase()) return shoulderCase(profile, t, sign, second, armor, dual);
        return rear(profile, t, sign, second, armor, dual && !second);
    }

    private static float mix(float a, float b, float u) {
        return a + (b - a) * u;
    }

    // Heading turns the blade in the horizontal plane. Inclination is positive downwards.
    private static Quaternionf orientation(float sign, float heading, float inclination) {
        return new Quaternionf().rotationY(rad(-sign * heading)).rotateZ(rad(sign * (inclination - 90)));
    }

    private static Mount hip(SwordCarryProfile p, float t, float sign, boolean armor) {
        float length = p.length() * p.scale();
        float offset = p.gripOffset();
        float align = ease(0.095F, ALIGN, t);
        float prepare = ease(0.105F, 0.304F, t);
        float insert = ease(ALIGN, SEAT, t);
        float turn = ease(0.52F, SEAT, t);
        float settle = ease(SEAT + 0.005F, 0.97F, t);
        float ready = prepare * (1 - settle);
        float gap = armor ? 0.027F : 0;
        float span = (length + offset) * 0.5F;
        float startX = span * (float) Math.cos(rad(6));
        float startY = 0.24F + span * (float) Math.sin(rad(6));
        float startZ = -0.353F - gap;

        // Bring the mouth out with the support hand. Move the case back only after the guard seats.
        float hip = armor ? 0.434F : 0.396F;
        float endX = 0.143F;
        float endY = 0.354F;
        float endZ = -0.279F - gap;
        float x = mix(hip, mix(startX, endX, insert), ready);
        float y = mix(0.755F, mix(startY, endY, insert), ready);
        float z = mix(-0.245F, mix(startZ, endZ, insert), ready);
        float sweep = 4 * settle * (1 - settle);
        Vector3f mouth = new Vector3f(sign * (x + 0.083F * sweep), y, z - 0.055F * sweep);
        float heading = mix(p.kind() == SwordCarryProfile.Kind.DAGGER ? 96 : 70, 22 * turn, ready);
        // Rest below the wrist. Keep the chape off the ground even on long cases.
        float rest = Math.min(90 - p.hipAngle(), (float) Math.toDegrees(Math.asin(Math.min(0.68F / length, 1F))));
        float incline = mix(rest, 6 + 24 * turn, ready);
        Quaternionf rotation = orientation(sign, heading, incline);
        // Length includes a small clearance ahead of the mesh tip. Slide the entire blade.
        float slide = length * (1 - insert);
        Vector3f palm = rotation.transform(new Vector3f(0, -slide - offset, 0)).add(mouth);
        Quaternionf blade = new Quaternionf(rotation);
        if (t < ALIGN) {
            float swing = ease(0.095F, 0.323F, t);
            float lift = ease(0, 0.205F, t);
            float reach = ease(0.17F, ALIGN, t);
            float rightX = mix(0.422F, 0.611F, lift);
            float rightY = mix(0.704F, 0.324F, lift);
            float rightZ = mix(0.025F, startZ, lift);
            palm.set(-sign * mix(rightX, startX, reach),
                    mix(rightY, 0.24F - span * (float) Math.sin(rad(6)), reach), rightZ);
            float liftArc = p.kind() == SwordCarryProfile.Kind.DAGGER ? 4 : 12;
            blade = orientation(sign, -90 * (1 - swing), 6 * swing - liftArc * 4 * align * (1 - align));
        }
        return new Mount(mouth, rotation, slide, 0, t, palm, blade, false, armor, false);
    }

    // The belt socket stays at the waist. Release the haft outwards before rotating the head.
    private static Mount belt(SwordCarryProfile p, float t, float sign, boolean armor) {
        float load = ease(.18F, .63F, t);
        float seat = ease(.48F, SEAT, t);
        float angle = p.kind() == SwordCarryProfile.Kind.CLEAVER ? 106 : 114;
        float inclination = p.kind() == SwordCarryProfile.Kind.HAMMER ? 47
                : p.kind() == SwordCarryProfile.Kind.MACE ? 54 : 58;
        Quaternionf rotation = orientation(sign, angle, inclination);
        float side = armor ? .506F : .474F;
        Vector3f home = new Vector3f(-sign * side, .545F, -.064F);
        Vector3f mouth = rotation.transform(new Vector3f(0, p.gripOffset(), 0)).add(home);
        float clear = 4 * load * (1 - load);
        float drift = 4 * seat * (1 - seat);
        Vector3f palm = new Vector3f(-sign * (mix(.423F, side, load) + .236F * clear + .077F * drift),
                mix(.697F, home.y, load) - .155F * clear - .042F * drift,
                mix(.03F, home.z, load) - .064F * clear);
        float turn = ease(.09F, .615F, t);
        Quaternionf blade = orientation(sign, mix(270, angle, turn), mix(6, inclination, turn));
        return new Mount(mouth, rotation, 0, 0, t, palm, blade, false, armor, true);
    }

    // Slide the sheath down its diagonal strap to meet the tip. From contact to seating
    // the blade and sheath share an axis, splitting travel between the wrist and carrier.
    private static Mount shoulderCase(SwordCarryProfile p, float t, float sign, boolean second,
                                      boolean armor, boolean dual) {
        float length = p.length() * p.scale();
        float offset = p.gripOffset();
        float depth = (armor ? .353F : .317F) + (second ? .153F : .019F);
        float rest = Math.clamp(31 + (length - 1.02F) * 14, 28, 40);
        float approach = .49F;
        float feed = ease(approach, SEAT, t);
        float lower = ease(.085F, approach, t) * (1 - feed);
        float angle = 90 - mix(rest, 54, lower);
        Quaternionf rotation = orientation(sign, 0, angle);
        Vector3f parked = new Vector3f(-sign * .44F, -.059F + .18F * (offset - .25F), depth);
        Vector3f extended = new Vector3f(-sign * (second ? .482F : .679F), second ? -.083F : -.194F, depth);
        Vector3f grip = new Vector3f(parked).lerp(extended, lower);
        float slide = length * lower;
        Vector3f mouth = rotation.transform(new Vector3f(0, offset + slide, 0)).add(grip);
        Quaternionf blade = new Quaternionf(rotation);
        if (t < approach) {
            float u = t / approach;
            Mount arc = rear(p, u * (.588F + .117F * u), sign, second, armor, dual && !second);
            float arrive = ease(.57F, .995F, u);
            grip = new Vector3f(arc.palm()).lerp(extended, arrive);
            grip.x -= sign * (second ? .006F : .036F) * 4 * arrive * (1 - arrive);
            grip.z += (second ? -.009F : .025F) * 4 * arrive * (1 - arrive);
            blade.set(arc.blade()).slerp(orientation(sign, 0, 36), ease(.77F, 1, u));
        }
        return new Mount(mouth, rotation, slide, 0, t, grip, blade, true, armor, false);
    }

    private static Mount rear(SwordCarryProfile p, float t, float sign, boolean second,
                              boolean armor, boolean inner) {
        float length = p.length() * p.scale();
        float tilt = p.shaftClips() ? p.hipAngle() : Math.clamp(31 + (length - 1.02F) * 14, 28, 40);
        float depth = (armor ? .344F : .31F) + (second ? .153F : 0);
        if (!second && (p.shaftClips() || p.beltHook())) depth += .04F;
        float height = -0.059F + 0.18F * (p.gripOffset() - 0.25F);
        Vector3f seat = new Vector3f(-sign * 0.44F, height, depth);
        Quaternionf rotation = orientation(sign, 0, 90 - tilt);
        Vector3f mouth = rotation.transform(new Vector3f(0, p.gripOffset(), 0)).add(seat);

        // Sweep outside the shoulder before rotating across the back. The open catches are
        // approached from behind. No part of this motion feeds a long blade through a tube.
        float open = ease(0, 0.30F, t);
        float round = ease(0.17F, 0.545F, t);
        float close = ease(0.39F, 0.655F, t);
        float lock = ease(inner ? 0.668F : 0.59F, SEAT, t);
        float sweep = ease(0.09F, 0.435F, t);
        float pitch = ease(0.35F, 0.573F, t);
        // Keep the inner blade alongside its shoulder until it is parallel to the back.
        // Turning it diagonally too early sweeps the tip through the opposite clips.
        float cross = inner ? ease(0.403F, 0.572F, t) : ease(0.458F, 0.655F, t);
        float upright = inner ? ease(0.316F, 0.526F, t) * (1 - ease(0.53F, 0.680F, t)) : 0;
        float lift = (1 - lock) * (second ? 0.004F : inner ? 0.043F : 0.082F);
        float out = mix(0.423F, 0.84F, open) - 0.174F * round;
        float up = mix(0.697F, 0.123F, open) - 0.201F * round;
        float behind = mix(0.03F - 0.209F * open, depth + lift, round);
        Vector3f palm = new Vector3f(-sign * mix(out, 0.44F, close), mix(up, height, close), behind);
        palm.y -= upright * Math.clamp(length + p.gripOffset() - 1.40F, 0F, 0.15F);
        float swing = 4 * sweep * (1 - sweep);
        float weight = switch (p.kind()) {
            case POLE -> .048F;
            case AXE, HAMMER, MACE -> .075F;
            case SCYTHE -> .12F;
            default -> 0;
        };
        palm.x -= sign * weight * swing;
        palm.y -= weight * swing;
        float angle = -90 - 180 * sweep - 90 * cross;
        float inclination = (90 - tilt) * pitch - 22 * 4 * sweep * (1 - sweep);
        inclination = mix(inclination, 98, upright);
        Quaternionf blade = t >= (inner ? 0.680F : 0.655F)
                ? new Quaternionf(rotation) : orientation(sign, angle, inclination);
        return new Mount(mouth, rotation, 0, lift, t, palm, blade, true, armor, false);
    }

    private static float rad(float degrees) {
        return (float) Math.toRadians(degrees);
    }
}
