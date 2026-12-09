/*
 * AlkuGram for Android — the profile's gift carousel, as in the Mac client and the iOS build (ProfileOrbit.swift).
 *
 * The gifts pinned to the top of a profile circle the avatar on two tilted rings seen from slightly above: on the near
 * half a gift passes in front of the avatar, on the far half behind it. The carousel cruises slowly; a sideways drag on
 * empty space spins it, a drag on a gift pulls that gift off its place, and letting go throws it: it joins the nearest
 * ring where it was let go and glides along it, springing back across the ring.
 *
 * Everything here is in orbit units (1 unit = 1 dp at scale 1), with the avatar's center at the origin.
 */

package org.telegram.ui.AlkuGram;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class AlkuGramProfileOrbit {

    public static final float BASE_RADIUS = 27.5f;

    /** One gift at one frame. `z` runs from -100 (far side, behind the avatar) to 140 (held, in front). */
    public static class Moment {
        public String id;
        public float x, y, z, radius;
        public float pullX, pullY;
        public float squash;
        public float grow;
        public float speed;
        /** How far the drop is off its place on the ring (held, or still springing back from a throw). */
        public float offset;
        public boolean held;
    }

    private static class Satellite {
        final String id;
        int ringIndex;
        float angle, targetAngle;
        float presence, presenceVelocity;
        boolean leaving;
        float offsetX, offsetY, offsetVX, offsetVY;
        float grow, growVelocity;
        float pullX, pullY, pullVX, pullVY;
        float jelly, jellyVelocity;
        boolean held;
        float lastX, lastY, lastZ, lastRadius;
        float crowdX, crowdY;
        float spin;
        float settle = 1f;

        Satellite(String id) {
            this.id = id;
        }
    }

    public static final int OUTCOME_NONE = 0, OUTCOME_TAPPED = 1, OUTCOME_THROWN = 2, OUTCOME_SPUN = 3;

    private final ArrayList<Satellite> satellites = new ArrayList<>();

    public boolean reduceMotion;
    public float cruise = 0.35f;
    public float direction = 1f;
    public float maxSpeed = 14f;
    /** The visible area, in orbit units. */
    public float boundsLeft, boundsRight;
    public float avatarRadius = 60f;

    private float phase;
    private float angularVelocity = 0.35f;
    private int touch; // 0 none, 1 spin, 2 grab
    private float spinStartPhase;
    private String grabId;
    private float grabOffsetX, grabOffsetY;
    private float touchX, touchY;

    private final ArrayList<Moment> moments = new ArrayList<>();

    public boolean hasTouch() {
        return touch != 0;
    }

    public String grabbedId() {
        return touch == 2 ? grabId : null;
    }

    public boolean isMoving() {
        if (satellites.isEmpty()) return false;
        if (!reduceMotion || touch != 0) return true;
        for (Satellite s : satellites) {
            if (s.leaving || Math.abs(s.presence - 1f) > 0.001f || Math.abs(s.presenceVelocity) > 0.001f) return true;
            if (Math.hypot(s.offsetX, s.offsetY) > 0.05 || Math.hypot(s.offsetVX, s.offsetVY) > 0.5) return true;
            if (s.grow > 0.001f || Math.abs(s.jelly) > 0.001f || Math.abs(s.spin) > 0.001f || s.settle > 0f) return true;
        }
        return false;
    }

    public void setIds(List<String> ids) {
        HashMap<String, Satellite> existing = new HashMap<>();
        int alive = 0;
        for (Satellite s : satellites) {
            existing.put(s.id, s);
            if (!s.leaving) alive++;
        }
        boolean relayout = ids.size() != alive;
        int[] rings = new int[ids.size()];
        float[] angles = new float[ids.size()];
        ringLayout(ids.size(), rings, angles);
        ArrayList<Satellite> result = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            Satellite previous = existing.remove(ids.get(i));
            Satellite s = previous != null ? previous : new Satellite(ids.get(i));
            s.ringIndex = rings[i];
            s.targetAngle = angles[i];
            if (previous == null) s.angle = angles[i];
            if (relayout) s.settle = 1.2f;
            s.leaving = false;
            result.add(s);
        }
        for (Satellite s : existing.values()) {
            s.leaving = true;
            s.held = false;
            result.add(s);
        }
        satellites.clear();
        satellites.addAll(result);
        if (touch == 2 && !ids.contains(grabId)) {
            touch = 0;
        }
    }

    /** Up to five gifts on the inner ring and the rest on the outer one, alternating, spread evenly on each. */
    private static void ringLayout(int count, int[] rings, float[] angles) {
        if (count == 0) return;
        int innerCount = count <= 3 ? count : Math.max(2, Math.min(5, (count + 1) / 2));
        int outerCount = count - innerCount;
        int inner = 0, outer = 0;
        for (int i = 0; i < count; i++) {
            boolean useInner;
            if (outer >= outerCount) useInner = true;
            else if (inner >= innerCount) useInner = false;
            else useInner = i % 2 == 0;
            if (useInner) {
                rings[i] = 0;
                angles[i] = (float) (-Math.PI / 2 + (float) inner / innerCount * 2 * Math.PI + 0.35);
                inner++;
            } else {
                rings[i] = 1;
                angles[i] = (float) (-Math.PI / 2 + (outer + 0.5f) / Math.max(1, outerCount) * 2 * Math.PI - 0.2);
                outer++;
            }
        }
    }

    // ring geometry: rx, ry, tilt, lift
    private final float[] geo = new float[4];

    private float[] ringGeometry(int ringIndex) {
        float r = avatarRadius;
        float base = ringIndex == 0 ? r + 46f : r + 96f;
        float maxHorizontal = base;
        if (boundsRight > boundsLeft) {
            maxHorizontal = Math.min(-boundsLeft, boundsRight) - BASE_RADIUS * 1.15f - 6f;
        }
        float rx = Math.max(r + 20f, Math.min(base, maxHorizontal));
        float tilt = ringIndex == 0 ? 0.12f : -0.11f;
        // The near point stays above the name under the avatar.
        float maxDown = r + 10f - BASE_RADIUS * 0.55f;
        float ry = (float) Math.max(rx * 0.1f, Math.min(rx * 0.34f, (maxDown - Math.abs(Math.sin(tilt)) * rx) / Math.max(0.5f, Math.cos(tilt))));
        geo[0] = rx;
        geo[1] = ry;
        geo[2] = tilt;
        geo[3] = ringIndex == 0 ? -2f : -6f;
        return geo;
    }

    // slot result: x, y, z
    private final float[] slot = new float[3];

    private float[] slotPosition(int ringIndex, float angle) {
        float[] g = ringGeometry(ringIndex);
        float x = g[0] * (float) Math.cos(angle);
        float y = g[1] * (float) Math.sin(angle);
        float ct = (float) Math.cos(g[2]), st = (float) Math.sin(g[2]);
        slot[0] = x * ct - y * st;
        slot[1] = x * st + y * ct + g[3];
        slot[2] = 100f * (float) Math.sin(angle);
        return slot;
    }

    private static float ringFactor(int ringIndex) {
        return ringIndex == 0 ? 1f : 0.82f;
    }

    /** The ring angle a point projects to [0], and its distance from the ring [1]. */
    private float[] projectOnRing(int ringIndex, float px, float py) {
        float[] g = ringGeometry(ringIndex);
        float rx = g[0], ry = g[1], tilt = g[2], lift = g[3];
        float qy = py - lift;
        float ct = (float) Math.cos(tilt), st = (float) Math.sin(tilt);
        float x = px * ct + qy * st;
        float y = -px * st + qy * ct;
        float angle = (float) Math.atan2(y / Math.max(1f, ry), x / Math.max(1f, rx));
        float[] on = slotPosition(ringIndex, angle);
        return new float[]{angle, (float) Math.hypot(px - on[0], py - on[1])};
    }

    private float[] ringTangent(int ringIndex, float angle) {
        float[] g = ringGeometry(ringIndex);
        float x = -g[0] * (float) Math.sin(angle);
        float y = g[1] * (float) Math.cos(angle);
        float ct = (float) Math.cos(g[2]), st = (float) Math.sin(g[2]);
        return new float[]{x * ct - y * st, x * st + y * ct};
    }

    public String hitTest(float x, float y) {
        String result = null;
        float resultZ = -Float.MAX_VALUE;
        for (Satellite s : satellites) {
            if (s.leaving || s.presence <= 0.3f) continue;
            float d = (float) Math.hypot(x - s.lastX, y - s.lastY);
            if (d <= Math.max(s.lastRadius, BASE_RADIUS * 0.6f) * 1.15f && s.lastZ > resultZ) {
                result = s.id;
                resultZ = s.lastZ;
            }
        }
        return result;
    }

    private Satellite find(String id) {
        for (Satellite s : satellites) if (s.id.equals(id)) return s;
        return null;
    }

    /** A touch: the first call (zero translation) picks what it moves, a gift under `from` or the carousel. */
    public void drag(float tx, float ty, float fromX, float fromY) {
        if (touch == 0) {
            String id = hitTest(fromX, fromY);
            Satellite s = id != null ? find(id) : null;
            if (s != null) {
                touch = 2;
                grabId = id;
                grabOffsetX = s.lastX - fromX;
                grabOffsetY = s.lastY - fromY;
                s.held = true;
                s.jellyVelocity += 5f;
            } else {
                touch = 1;
                spinStartPhase = phase;
            }
        }
        touchX = fromX + tx;
        touchY = fromY + ty;
        if (touch == 1) {
            phase = spinStartPhase - tx / (avatarRadius + 70f);
            angularVelocity = 0f;
        }
    }

    public int release(float vx, float vy, boolean wasDragged) {
        int t = touch;
        touch = 0;
        if (t == 1) {
            if (!wasDragged) return OUTCOME_NONE;
            float speed = -vx / (avatarRadius + 70f);
            speed = Math.max(-maxSpeed, Math.min(maxSpeed, speed));
            angularVelocity = speed;
            if (Math.abs(speed) > 0.05f) direction = speed > 0 ? 1f : -1f;
            return OUTCOME_SPUN;
        }
        if (t != 2) return OUTCOME_NONE;
        Satellite s = find(grabId);
        if (s == null) return OUTCOME_NONE;
        s.held = false;
        if (!wasDragged) {
            s.jellyVelocity -= 4f;
            return OUTCOME_TAPPED;
        }
        float speed = (float) Math.hypot(vx, vy);
        float maxThrow = 2200f;
        if (speed > maxThrow) {
            vx = vx / speed * maxThrow;
            vy = vy / speed * maxThrow;
        }
        float[] inner = projectOnRing(0, s.lastX, s.lastY);
        float[] outer = projectOnRing(1, s.lastX, s.lastY);
        int ringIndex = outer[1] < inner[1] * 0.8f ? 1 : 0;
        float[] projected = ringIndex == 0 ? inner : outer;
        float factor = ringFactor(ringIndex);
        s.ringIndex = ringIndex;
        s.angle = projected[0] - phase * factor;
        s.settle = 0f;
        float[] p = slotPosition(ringIndex, projected[0]);
        s.offsetX = s.lastX - p[0];
        s.offsetY = s.lastY - p[1];
        s.crowdX = s.crowdY = 0f;
        float[] tangent = ringTangent(ringIndex, projected[0]);
        float tl2 = Math.max(1f, tangent[0] * tangent[0] + tangent[1] * tangent[1]);
        float spin = (vx * tangent[0] + vy * tangent[1]) / tl2;
        // A throw sends the gift gliding, not racing.
        spin *= 0.55f;
        spin = Math.max(-4.5f, Math.min(4.5f, spin));
        spin -= angularVelocity * factor;
        s.spin = spin;
        float along = spin + angularVelocity * factor;
        s.offsetVX = (vx - tangent[0] * along) * 0.6f;
        s.offsetVY = (vy - tangent[1] * along) * 0.6f;
        s.jellyVelocity -= 6f;
        return OUTCOME_THROWN;
    }

    public void cancelTouch() {
        if (touch == 2) {
            Satellite s = find(grabId);
            if (s != null) s.held = false;
        }
        touch = 0;
    }

    private static float decay(float dt, float tau) {
        return 1f - (float) Math.exp(-dt / tau);
    }

    /**
     * Advances the carousel. The springs here are stiff (the held drop's is 32 rad/s), and a single explicit step of a
     * 30 Hz frame makes them blow up and fling the drop off screen, so a frame is integrated in short substeps.
     */
    public List<Moment> step(float dt) {
        dt = Math.min(Math.max(dt, 0f), 0.05f);
        if (dt <= 0f) {
            return stepOnce(0f);
        }
        int count = (int) Math.ceil(dt / 0.004f);
        List<Moment> result = null;
        for (int i = 0; i < count; i++) {
            result = stepOnce(dt / count);
        }
        return result;
    }

    private List<Moment> stepOnce(float dt) {

        if (reduceMotion) {
            angularVelocity = 0f;
        } else if (touch != 1) {
            // A flick keeps the carousel turning for a few revolutions, and friction slows it to the cruise.
            float target = direction * cruise;
            float difference = target - angularVelocity;
            float friction = 2.4f * dt;
            if (Math.abs(difference) > friction) angularVelocity += difference > 0 ? friction : -friction;
            else angularVelocity = target;
            phase += angularVelocity * dt;
        }

        int n = satellites.size();
        // Neighbours that would cover each other part a little.
        float[] crowdX = new float[n], crowdY = new float[n];
        for (int i = 0; i < n; i++) {
            Satellite a = satellites.get(i);
            if (a.leaving || a.held || Math.abs(a.spin) > 0.6f) continue;
            for (int j = 0; j < n; j++) {
                Satellite b = satellites.get(j);
                if (j == i || b.leaving) continue;
                float dx = a.lastX - b.lastX, dy = a.lastY - b.lastY;
                float d = Math.max(0.001f, (float) Math.hypot(dx, dy));
                float minimum = (a.lastRadius + b.lastRadius) * 1.1f;
                if (d < minimum && minimum > 0) {
                    float push = (minimum - d) * 0.5f;
                    crowdX[i] += dx / d * push;
                    crowdY[i] += dy / d * push;
                }
            }
        }
        // Gifts on one ring keep some room between them.
        float[] spacing = new float[n];
        for (int ring = 0; ring < 2; ring++) {
            int members = 0;
            for (Satellite s : satellites) if (s.ringIndex == ring && !s.leaving) members++;
            if (members < 2) continue;
            float minimumGap = (float) (2 * Math.PI / members * 0.7);
            for (int i = 0; i < n; i++) {
                Satellite a = satellites.get(i);
                if (a.ringIndex != ring || a.leaving) continue;
                for (int j = 0; j < n; j++) {
                    Satellite b = satellites.get(j);
                    if (j == i || b.ringIndex != ring || b.leaving) continue;
                    float delta = wrap(a.angle - b.angle);
                    if (Math.abs(delta) < minimumGap) {
                        spacing[i] += (delta >= 0 ? 1f : -1f) * (minimumGap - Math.abs(delta)) * 1.6f;
                    }
                }
            }
        }

        moments.clear();
        ArrayList<Satellite> removed = null;
        for (int index = 0; index < n; index++) {
            Satellite s = satellites.get(index);
            s.crowdX += (crowdX[index] - s.crowdX) * decay(dt, 0.3f);
            s.crowdY += (crowdY[index] - s.crowdY) * decay(dt, 0.3f);

            // Presence: out of the avatar with an overshoot, back into it when leaving.
            float presenceTarget = s.leaving ? 0f : 1f;
            float po = s.leaving ? 14f : 9f;
            s.presenceVelocity += (po * po * (presenceTarget - s.presence) - 2f * 0.55f * po * s.presenceVelocity) * dt;
            s.presence += s.presenceVelocity * dt;
            if (reduceMotion) {
                s.presence = presenceTarget;
                s.presenceVelocity = 0f;
            }
            if (s.leaving && s.presence < 0.02f) {
                if (removed == null) removed = new ArrayList<>();
                removed.add(s);
                continue;
            }

            if (s.settle > 0f) {
                s.angle += wrap(s.targetAngle - s.angle) * decay(dt, 0.35f);
                s.settle -= dt;
            } else if (!s.held) {
                // A thrown gift coasts along its ring, and friction gives it back to the carousel.
                s.angle += s.spin * dt;
                s.spin *= (float) Math.exp(-dt / 1.1f);
                float friction = 0.3f * dt;
                s.spin = Math.abs(s.spin) > friction ? s.spin - (s.spin > 0 ? friction : -friction) : 0f;
                // While it still coasts it passes its neighbours; spacing takes over once it has slowed down.
                s.angle += spacing[index] * dt * Math.max(0f, 1f - Math.abs(s.spin) / 1.2f);
            }

            float angle = s.angle + phase * ringFactor(s.ringIndex);
            float[] p = slotPosition(s.ringIndex, angle);
            float slotZ = p[2];
            float presence = Math.max(0f, s.presence);
            float slotX = p[0] * Math.min(1f, presence);
            float slotY = p[1] * Math.min(1f, presence);

            boolean isHeld = touch == 2 && s.id.equals(grabId) && s.held;
            if (isHeld) {
                // The gift slides under the finger over the first moments of the hold.
                float settle = Math.min(1f, s.grow * 1.4f);
                float targetX = touchX + grabOffsetX * (1f - settle);
                float targetY = touchY + grabOffsetY * (1f - settle);
                float desiredX = targetX - slotX, desiredY = targetY - slotY;
                float omega = 32f;
                s.offsetVX += (omega * omega * (desiredX - s.offsetX) - 2f * omega * s.offsetVX) * dt;
                s.offsetVY += (omega * omega * (desiredY - s.offsetY) - 2f * omega * s.offsetVY) * dt;
            } else {
                // Back to the slot: an underdamped spring, so a throw overshoots once.
                float omega = 6.5f, zeta = 0.62f;
                s.offsetVX += (-omega * omega * s.offsetX - 2f * zeta * omega * s.offsetVX) * dt;
                s.offsetVY += (-omega * omega * s.offsetY - 2f * zeta * omega * s.offsetVY) * dt;
            }
            s.offsetX += s.offsetVX * dt;
            s.offsetY += s.offsetVY * dt;
            if (!isHeld && Math.hypot(s.offsetX, s.offsetY) < 0.05 && Math.hypot(s.offsetVX, s.offsetVY) < 0.5) {
                s.offsetX = s.offsetY = s.offsetVX = s.offsetVY = 0f;
            }

            // Swell while held.
            float growTarget = isHeld ? 1f : 0f;
            float go = isHeld ? 11f : 8f;
            s.growVelocity += (go * go * (growTarget - s.grow) - 2f * 0.6f * go * s.growVelocity) * dt;
            s.grow += s.growVelocity * dt;
            if (!isHeld && s.grow < 0.001f && Math.abs(s.growVelocity) < 0.001f) {
                s.grow = 0f;
                s.growVelocity = 0f;
            }

            // The drop stretches against its motion and lags behind it.
            float ptx = -s.offsetVX * 0.045f, pty = -s.offsetVY * 0.045f;
            float pullOmega = 22f;
            s.pullVX += (pullOmega * pullOmega * (ptx - s.pullX) - 2f * 0.5f * pullOmega * s.pullVX) * dt;
            s.pullVY += (pullOmega * pullOmega * (pty - s.pullY) - 2f * 0.5f * pullOmega * s.pullVY) * dt;
            s.pullX += s.pullVX * dt;
            s.pullY += s.pullVY * dt;

            // Jelly: kicked by grabs and throws.
            s.jellyVelocity += (-170f * s.jelly - 7f * s.jellyVelocity) * dt;
            s.jelly = Math.max(-1.2f, Math.min(1.2f, s.jelly + s.jellyVelocity * dt));

            float crowdWeight = 1f - Math.max(0f, Math.min(1f, s.grow));
            float x = slotX + s.offsetX + s.crowdX * crowdWeight;
            float y = slotY + s.offsetY + s.crowdY * crowdWeight;
            float g = Math.max(0f, Math.min(1f, s.grow));
            // A held gift comes to the front and swells to about the avatar's size.
            float z = slotZ + (140f - slotZ) * g;
            float perspective = 1f + 0.16f * slotZ / 100f;
            float resting = BASE_RADIUS * perspective;
            float heldRadius = Math.max(resting * 1.22f, avatarRadius * 0.95f);
            float radius = (resting + (heldRadius - resting) * s.grow) * presence;

            s.lastX = x;
            s.lastY = y;
            s.lastZ = z;
            s.lastRadius = radius;

            Moment m = new Moment();
            m.id = s.id;
            m.x = x;
            m.y = y;
            m.z = z;
            m.radius = radius;
            m.pullX = s.pullX;
            m.pullY = s.pullY;
            m.squash = s.jelly;
            m.grow = s.grow;
            m.speed = (float) Math.hypot(s.offsetVX, s.offsetVY);
            m.offset = (float) Math.hypot(s.offsetX, s.offsetY);
            m.held = isHeld;
            moments.add(m);
        }
        if (removed != null) satellites.removeAll(removed);
        return moments;
    }

    private static float wrap(float delta) {
        while (delta > Math.PI) delta -= 2 * Math.PI;
        while (delta < -Math.PI) delta += 2 * Math.PI;
        return delta;
    }
}
