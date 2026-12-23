package com.saofulldive.client.combat;

import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** A render-only pose: ModelPart ZYX rotations, pixel offsets, body height positive upwards. */
public final class SkillPoseFrame {
    static final int TORSO = 0, HEAD = 1, RIGHT_ARM = 2, LEFT_ARM = 3,
            RIGHT_LEG = 4, LEFT_LEG = 5, RIGHT_ITEM = 6, LEFT_ITEM = 7;
    final Quaternionf[] rotation = new Quaternionf[8];
    final Quaternionf chestRotation = new Quaternionf();
    final Quaternionf rightShoulderRotation = new Quaternionf();
    final Quaternionf leftShoulderRotation = new Quaternionf();
    boolean hasExplicitChestAndShoulder = false;
    boolean hasExplicitHorizontalSwing = false;
    boolean hasExplicitDualArmSwing = false;
    boolean suppressSupportGrip = false;
    float bodyY, bodyZ, rootRotY, rightElbow, leftElbow, rightKnee, leftKnee, weight, gripSeparation;

    SkillPoseFrame() {
        for (int i = 0; i < rotation.length; i++) rotation[i] = new Quaternionf();
    }

    void set(int bone, float x, float y, float z) {
        // ModelPart and PAL apply roll, then yaw, then pitch.
        rotation[bone].rotationZYX(z, y, x);
    }

    public Vector3f eulerBody() {
        return eulerZYX(rotation[TORSO]);
    }

    public float weight() {
        return weight;
    }

    public float gripSeparation() {
        return gripSeparation;
    }

    public Vector3f eulerRightArm() {
        return eulerZYX(rotation[RIGHT_ARM]);
    }

    public Vector3f eulerLeftArm() {
        return eulerZYX(rotation[LEFT_ARM]);
    }

    public Vector3f eulerRightArmMirrored() {
        Vector3f v = eulerZYX(rotation[RIGHT_ARM]);
        return new Vector3f(v.x, -v.y, -v.z);
    }

    public Vector3f eulerLeftArmMirrored() {
        Vector3f v = eulerZYX(rotation[LEFT_ARM]);
        return new Vector3f(v.x, -v.y, -v.z);
    }

    public boolean isAllFinite() {
        for (Quaternionf q : rotation) {
            if (!Float.isFinite(q.x) || !Float.isFinite(q.y) || !Float.isFinite(q.z) || !Float.isFinite(q.w)) {
                return false;
            }
        }
        return Float.isFinite(bodyY) && Float.isFinite(bodyZ) && Float.isFinite(rootRotY)
                && Float.isFinite(rightElbow) && Float.isFinite(leftElbow)
                && Float.isFinite(rightKnee) && Float.isFinite(leftKnee)
                && Float.isFinite(weight) && Float.isFinite(gripSeparation);
    }

    /** Explicit ZYX extraction; JOML 1.10.5's X-angle denominator has a sign error. */
    static Vector3f eulerZYX(Quaternionf q) {
        float sinY = Mth.clamp(2.0F * (q.w * q.y - q.z * q.x), -1.0F, 1.0F);
        if (Math.abs(sinY) > 0.999999F) {
            return new Vector3f(0.0F, (float) Math.copySign(Math.PI / 2.0, sinY),
                    (float) Math.atan2(2.0F * (q.w * q.z - q.x * q.y), 1.0F - 2.0F * (q.x * q.x + q.z * q.z)));
        }
        return new Vector3f((float) Math.atan2(2.0F * (q.w * q.x + q.y * q.z), 1.0F - 2.0F * (q.x * q.x + q.y * q.y)),
                (float) Math.asin(sinY),
                (float) Math.atan2(2.0F * (q.w * q.z + q.x * q.y), 1.0F - 2.0F * (q.y * q.y + q.z * q.z)));
    }

    SkillPoseFrame copy() {
        return blend(this, this, 0.0F);
    }

    static SkillPoseFrame blend(SkillPoseFrame from, SkillPoseFrame to, float alpha) {
        SkillPoseFrame result = new SkillPoseFrame();
        for (int i = 0; i < result.rotation.length; i++) {
            result.rotation[i].set(from.rotation[i]).slerp(to.rotation[i], alpha).normalize();
        }
        result.chestRotation.set(from.chestRotation).slerp(to.chestRotation, alpha).normalize();
        result.rightShoulderRotation.set(from.rightShoulderRotation).slerp(to.rightShoulderRotation, alpha).normalize();
        result.leftShoulderRotation.set(from.leftShoulderRotation).slerp(to.leftShoulderRotation, alpha).normalize();
        result.hasExplicitChestAndShoulder = from.hasExplicitChestAndShoulder || to.hasExplicitChestAndShoulder;
        result.hasExplicitHorizontalSwing = from.hasExplicitHorizontalSwing || to.hasExplicitHorizontalSwing;
        result.hasExplicitDualArmSwing = from.hasExplicitDualArmSwing || to.hasExplicitDualArmSwing;
        result.suppressSupportGrip = from.suppressSupportGrip || to.suppressSupportGrip;
        result.bodyY = Mth.lerp(alpha, from.bodyY, to.bodyY);
        result.bodyZ = Mth.lerp(alpha, from.bodyZ, to.bodyZ);
        result.rootRotY = Mth.lerp(alpha, from.rootRotY, to.rootRotY);
        result.rightElbow = Mth.lerp(alpha, from.rightElbow, to.rightElbow);
        result.leftElbow = Mth.lerp(alpha, from.leftElbow, to.leftElbow);
        result.rightKnee = Mth.lerp(alpha, from.rightKnee, to.rightKnee);
        result.leftKnee = Mth.lerp(alpha, from.leftKnee, to.leftKnee);
        result.weight = Mth.lerp(alpha, from.weight, to.weight);
        result.gripSeparation = Mth.lerp(alpha, from.gripSeparation, to.gripSeparation);
        return result;
    }

    /** Quaternion SQUAD, with shared Catmull-Rom timing for translation and joint bends. */
    static SkillPoseFrame cubic(SkillPoseFrame a, SkillPoseFrame b, SkillPoseFrame c, SkillPoseFrame d, float u) {
        SkillPoseFrame result = new SkillPoseFrame();
        for (int i = 0; i < result.rotation.length; i++) {
            Quaternionf q0 = new Quaternionf(a.rotation[i]);
            Quaternionf q1 = new Quaternionf(b.rotation[i]);
            Quaternionf q2 = new Quaternionf(c.rotation[i]);
            Quaternionf q3 = new Quaternionf(d.rotation[i]);
            align(q0, q1);
            align(q2, q1);
            align(q3, q2);
            Quaternionf tangent1 = tangent(q0, q1, q2);
            Quaternionf tangent2 = tangent(q1, q2, q3);
            result.rotation[i].set(q1).slerp(q2, u)
                    .slerp(tangent1.slerp(tangent2, u), 2.0F * u * (1.0F - u)).normalize();
        }
        result.bodyY = catmull(a.bodyY, b.bodyY, c.bodyY, d.bodyY, u);
        result.bodyZ = catmull(a.bodyZ, b.bodyZ, c.bodyZ, d.bodyZ, u);
        result.rootRotY = catmull(a.rootRotY, b.rootRotY, c.rootRotY, d.rootRotY, u);
        result.rightElbow = Math.max(0.0F, catmull(a.rightElbow, b.rightElbow, c.rightElbow, d.rightElbow, u));
        result.leftElbow = Math.max(0.0F, catmull(a.leftElbow, b.leftElbow, c.leftElbow, d.leftElbow, u));
        result.rightKnee = Math.max(0.0F, catmull(a.rightKnee, b.rightKnee, c.rightKnee, d.rightKnee, u));
        result.leftKnee = Math.max(0.0F, catmull(a.leftKnee, b.leftKnee, c.leftKnee, d.leftKnee, u));
        result.hasExplicitChestAndShoulder = b.hasExplicitChestAndShoulder;
        result.hasExplicitHorizontalSwing = b.hasExplicitHorizontalSwing;
        result.hasExplicitDualArmSwing = b.hasExplicitDualArmSwing;
        result.suppressSupportGrip = b.suppressSupportGrip;
        result.gripSeparation = b.gripSeparation;
        result.weight = 1.0F;
        return result;
    }

    private static float catmull(float a, float b, float c, float d, float t) {
        return 0.5F * ((2.0F * b) + (-a + c) * t + (2.0F * a - 5.0F * b + 4.0F * c - d) * t * t
                + (-a + 3.0F * b - 3.0F * c + d) * t * t * t);
    }

    private static void align(Quaternionf q, Quaternionf reference) {
        if (q.dot(reference) < 0.0F) q.set(-q.x, -q.y, -q.z, -q.w);
    }

    private static Vector3f log(Quaternionf q) {
        float length = (float) Math.sqrt(q.x * q.x + q.y * q.y + q.z * q.z);
        float factor = length < 1.0E-6F ? 1.0F : (float) Math.atan2(length, q.w) / length;
        return new Vector3f(q.x, q.y, q.z).mul(factor);
    }

    private static Quaternionf tangent(Quaternionf before, Quaternionf q, Quaternionf after) {
        Quaternionf inverse = new Quaternionf(q).conjugate();
        Vector3f v = log(new Quaternionf(inverse).mul(before)).add(log(new Quaternionf(inverse).mul(after))).mul(-0.25F);
        float length = v.length();
        float factor = length < 1.0E-6F ? 1.0F : (float) Math.sin(length) / length;
        return new Quaternionf(q).mul(new Quaternionf(v.x * factor, v.y * factor, v.z * factor, (float) Math.cos(length))).normalize();
    }

    void mirror() {
        swap(RIGHT_ARM, LEFT_ARM);
        swap(RIGHT_LEG, LEFT_LEG);
        swap(RIGHT_ITEM, LEFT_ITEM);
        for (Quaternionf q : rotation) q.set(q.x, -q.y, -q.z, q.w);
        chestRotation.set(chestRotation.x, -chestRotation.y, -chestRotation.z, chestRotation.w);
        Quaternionf tmpShoulder = new Quaternionf(rightShoulderRotation);
        rightShoulderRotation.set(leftShoulderRotation.x, -leftShoulderRotation.y, -leftShoulderRotation.z, leftShoulderRotation.w);
        leftShoulderRotation.set(tmpShoulder.x, -tmpShoulder.y, -tmpShoulder.z, tmpShoulder.w);
        rootRotY = -rootRotY;
        float elbow = rightElbow;
        rightElbow = leftElbow;
        leftElbow = elbow;
        float knee = rightKnee;
        rightKnee = leftKnee;
        leftKnee = knee;
    }

    private void swap(int a, int b) {
        Quaternionf tmp = rotation[a];
        rotation[a] = rotation[b];
        rotation[b] = tmp;
    }

    /** Palm positions used by the two-link support-arm solver, in pixels relative to the torso. */
    static Vector3f palm(Quaternionf upper, float bend, boolean left) {
        Vector3f result = new Vector3f(left ? 5.0F : -5.0F, 2.0F, 0.0F);
        result.add(upper.transform(new Vector3f(0.0F, 6.0F, 0.0F)));
        return result.add(new Quaternionf(upper).rotateX(-bend).transform(new Vector3f(0.0F, 6.0F, 0.0F)));
    }

    /** Solve both links together; preserve the grip without stretching either limb. */
    void solveSupportGrip(float separation) {
        Quaternionf grip = new Quaternionf(rotation[RIGHT_ARM]).rotateX(-rightElbow).mul(rotation[RIGHT_ITEM]);
        Vector3f offset = grip.transform(new Vector3f(0.0F, separation, 0.0F));
        Vector3f target = palm(rotation[RIGHT_ARM], rightElbow, false);
        // Project into BOTH reach spheres so a wide swing cannot pull the support hand off the hilt.
        Vector3f rightShoulder = new Vector3f(-5.0F, 2.0F, 0.0F);
        Vector3f leftReachCenter = new Vector3f(5.0F, 2.0F, 0.0F).sub(offset);
        for (int i = 0; i < 16; i++) {
            projectReach(target, leftReachCenter);
            projectReach(target, rightShoulder);
        }
        solveArm(new Vector3f(target), false);
        solveArm(new Vector3f(target).add(offset), true);
        rotation[RIGHT_ITEM].set(new Quaternionf(rotation[RIGHT_ARM]).rotateX(-rightElbow)).invert().mul(grip).normalize();
        rotation[LEFT_ITEM].set(new Quaternionf(rotation[LEFT_ARM]).rotateX(-leftElbow)).invert().mul(grip).normalize();
    }

    private static void projectReach(Vector3f point, Vector3f center) {
        Vector3f delta = new Vector3f(point).sub(center);
        if (delta.lengthSquared() > 11.8F * 11.8F) point.set(center).add(delta.normalize().mul(11.8F));
    }

    private void solveArm(Vector3f target, boolean left) {
        Vector3f shoulder = new Vector3f(left ? 5.0F : -5.0F, 2.0F, 0.0F);
        Vector3f delta = target.sub(shoulder);
        float distance = Mth.clamp(delta.length(), 0.5F, 11.8F);
        Vector3f direction = delta.normalize();
        float halfBend = (float) Math.acos(distance / 12.0F);
        // The elbow pole stays below/outside the chest, including overhead cuts.
        Vector3f pole = new Vector3f(left ? 0.35F : -0.35F, 1.0F, 0.15F);
        pole.fma(-pole.dot(direction), direction);
        if (pole.lengthSquared() < 1.0E-5F) pole.set(1.0F, 0.0F, 0.0F);
        pole.normalize();
        Vector3f upperDirection = new Vector3f(direction).mul((float) Math.cos(halfBend))
                .fma((float) Math.sin(halfBend), pole).normalize();
        Vector3f lowerDirection = new Vector3f(direction).mul(distance)
                .fma(-6.0F, upperDirection).normalize();
        Quaternionf aim = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), upperDirection);
        Vector3f localLower = new Quaternionf(aim).invert().transform(new Vector3f(lowerDirection));
        // R_x(-bend) maps +Y towards -Z; twist around the upper link to align its bend plane.
        float twist = (float) Math.atan2(-localLower.x, -localLower.z);
        rotation[left ? LEFT_ARM : RIGHT_ARM].set(aim).rotateY(twist).normalize();
        if (left) leftElbow = 2.0F * halfBend;
        else rightElbow = 2.0F * halfBend;
    }
}
