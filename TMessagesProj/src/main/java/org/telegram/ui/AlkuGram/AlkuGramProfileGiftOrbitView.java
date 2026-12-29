/*
 * AlkuGram for Android — the iOS header's gift carousel around the profile avatar (the Mac client's orbit, as the iOS
 * build draws it: PeerInfoGiftsCoverComponent / ProfileOrbit / ProfileGiftSparkles). The physics are
 * AlkuGramProfileOrbit; this draws each gift as a glass drop with its model inside and sparkles on a turning globe.
 *
 * ProfileGiftsView (behind the avatar) steps the orbit and draws the far half; this view sits above the avatar, draws
 * the near half and takes the touches: a gift is grabbed the moment it is touched, a sideways drag on empty space
 * spins the carousel.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.Components.AnimatedEmojiDrawable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class AlkuGramProfileGiftOrbitView extends View {

    /** What the orbit needs to know about one gift. */
    public static class Item {
        public final String id;
        public final int color;
        public AnimatedEmojiDrawable emoji;
        public AnimatedEmojiDrawable pattern;
        final Sparkles sparkles;
        Paint fill, rim, specular, glow, bounce;
        RadialGradient light; // the gift's light on the avatar's edge: unit radius at 0,0, placed by a local matrix

        public Item(String id, int color, long seed) {
            this.id = id;
            this.color = color;
            this.sparkles = new Sparkles(14, seed);
        }
    }

    public interface Host {
        /** The avatar's center and radius in this view's coordinates; false when there is no avatar to orbit. */
        boolean getAvatar(float[] out);
        /** 0 = shown in place, 1 = sucked into the avatar (the header is collapsing). */
        float getSuck();
        float getAlpha();
        float getClipBottom();
        void onGiftTap(String id);
        void invalidateBack();
    }

    public final AlkuGramProfileOrbit orbit = new AlkuGramProfileOrbit();
    private final Host host;
    private final HashMap<String, Item> items = new HashMap<>();
    private List<AlkuGramProfileOrbit.Moment> moments = new ArrayList<>();
    private long lastFrame;
    private float time;
    private float baseAvatarRadiusPx = -1f;
    private float ppu = 1f, cx, cy, avatarRadiusPx;
    private float suck;

    public AlkuGramProfileGiftOrbitView(Context context, Host host) {
        super(context);
        this.host = host;
    }

    public void setItems(List<Item> list) {
        ArrayList<String> ids = new ArrayList<>();
        HashMap<String, Item> next = new HashMap<>();
        for (Item item : list) {
            Item existing = items.get(item.id);
            next.put(item.id, existing != null ? existing : item);
            if (existing != null && item.emoji != null) existing.emoji = item.emoji;
            if (existing != null && item.pattern != null) existing.pattern = item.pattern;
            ids.add(item.id);
        }
        // Leaving gifts keep drawing until they are back in the avatar.
        for (Item item : items.values()) {
            if (!next.containsKey(item.id)) next.put(item.id, item);
        }
        items.clear();
        items.putAll(next);
        orbit.setIds(ids);
        invalidate();
        host.invalidateBack();
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    /** The music's pulse (0 at rest … 1 on a loud beat): the gifts dance to it (iOS AlkuGramGiftOrbitsHost). */
    private float musicPulse;

    public void setMusicPulse(float pulse) {
        if (Math.abs(pulse - musicPulse) < 0.0005f && !(pulse == 0f && musicPulse != 0f)) {
            return;
        }
        // the orbit's own frames show it: they never stop while the gifts are on screen
        musicPulse = pulse;
    }

    // region Frame

    private final float[] avatar = new float[3];
    private static final java.util.Comparator<AlkuGramProfileOrbit.Moment> BY_DEPTH = (a, b) -> Float.compare(a.z, b.z);

    /** Steps the orbit; ProfileGiftsView calls it once per frame from its draw. Returns false when nothing shows. */
    public boolean stepFrame(float viewWidth) {
        if (items.isEmpty() || !host.getAvatar(avatar)) {
            lastFrame = 0;
            return false;
        }
        cx = avatar[0];
        cy = avatar[1];
        avatarRadiusPx = avatar[2];
        suck = host.getSuck();
        if (suck >= 1f) {
            lastFrame = 0;
            if (orbit.hasTouch()) orbit.cancelTouch();
            return false;
        }
        if (suck < 0.01f || baseAvatarRadiusPx < 0) {
            baseAvatarRadiusPx = avatarRadiusPx;
        }
        float widthDp = viewWidth / AndroidUtilities.density;
        float baseDp = baseAvatarRadiusPx / AndroidUtilities.density;
        // As on macOS, where the avatar is 120pt wide; a smaller avatar scales the whole carousel down with it.
        float scale = Math.min(1f, Math.max(0.25f, Math.min((widthDp - 16f) / 408f, baseDp / 60f * 1.08f)));
        ppu = AndroidUtilities.density * scale;
        orbit.boundsLeft = -cx / ppu;
        orbit.boundsRight = (viewWidth - cx) / ppu;
        orbit.avatarRadius = baseAvatarRadiusPx / ppu;
        orbit.reduceMotion = !ValueAnimator.areAnimatorsEnabled();
        orbit.cruise = orbit.reduceMotion ? 0f : 0.35f;

        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 0f : Math.min(0.05f, (now - lastFrame) / 1000f);
        lastFrame = now;
        time += dt;
        moments = orbit.step(dt);
        for (AlkuGramProfileOrbit.Moment m : moments) {
            Item item = items.get(m.id);
            if (item != null && !orbit.reduceMotion) {
                item.sparkles.step(dt, m.x * ppu, m.y * ppu, Math.min(1f, Math.max(0f, m.grow)));
            }
        }
        // Gifts that finished leaving.
        if (items.size() != moments.size()) {
            ArrayList<String> alive = new ArrayList<>();
            for (AlkuGramProfileOrbit.Moment m : moments) alive.add(m.id);
            items.keySet().retainAll(alive);
        }
        // no invalidate here: inside a draw it asks for one more frame, and the host invalidates both halves
        return orbit.isMoving() || orbit.hasTouch();
    }

    private final ArrayList<AlkuGramProfileOrbit.Moment> sorted = new ArrayList<>();
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Matrix rimMatrix = new android.graphics.Matrix();

    {
        rimPaint.setStyle(Paint.Style.STROKE);
        haloPaint.setStyle(Paint.Style.STROKE);
        final android.graphics.PorterDuffXfermode screen = new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD);
        rimPaint.setXfermode(screen);
        haloPaint.setXfermode(screen);
    }

    /**
     * As on iOS: every gift lights the avatar's edge on its side in its own color — the near ones fully, the ones
     * behind the avatar at half strength, fading with the distance and as the gifts are drawn into the avatar.
     */
    private void drawAvatarLight(Canvas canvas, float alpha) {
        final float R = avatarRadiusPx;
        if (R <= dp(8) || suck >= 0.95f) return;
        final float fade = alpha * (1f - suck) * (1f - suck);
        rimPaint.setStrokeWidth(dp(2.5f));
        haloPaint.setStrokeWidth(dp(10));
        for (AlkuGramProfileOrbit.Moment m : moments) {
            Item item = items.get(m.id);
            if (item == null) continue;
            final float x = cx + m.x * ppu, y = cy + m.y * ppu;
            final float distance = (float) Math.hypot(x - cx, y - cy);
            // iOS: exp(-gap / 24pt), the gap between the avatar's edge and the drop's.
            final float gap = Math.max(0f, distance - R - m.radius * ppu);
            final float near = (float) Math.exp(-gap / dp(24));
            final float strength = fade * near * (m.z >= 0f ? 1f : 0.5f) * clamp01(m.radius * ppu / dp(10));
            if (strength < 0.02f) continue;
            if (item.light == null) {
                item.light = new RadialGradient(0f, 0f, 1f, new int[]{item.color | 0xFF000000, item.color & 0x00FFFFFF}, null, Shader.TileMode.CLAMP);
            }
            final float reach = Math.max(R * 0.55f, distance - R + R * 0.95f);
            rimMatrix.setScale(reach, reach);
            rimMatrix.postTranslate(x, y);
            item.light.setLocalMatrix(rimMatrix);
            rimPaint.setShader(item.light);
            rimPaint.setAlpha((int) (255 * Math.min(1f, 1.4f * strength)));
            canvas.drawCircle(cx, cy, R - dp(1f), rimPaint);
            // And a wash of it a little inside the avatar.
            haloPaint.setShader(item.light);
            haloPaint.setAlpha((int) (90 * strength));
            canvas.drawCircle(cx, cy, R - dp(6), haloPaint);
        }
        rimPaint.setShader(null);
        haloPaint.setShader(null);
    }

    /** The far half (z < 0) from the view behind the avatar, the near half from this one. */
    public void drawHalf(Canvas canvas, boolean front, float alpha) {
        if (moments.isEmpty() || alpha <= 0f) return;
        if (front) drawAvatarLight(canvas, alpha);
        // Far to near (a reused list: this runs every frame).
        sorted.clear();
        sorted.addAll(moments);
        sorted.sort(BY_DEPTH);
        final float clipBottom = host.getClipBottom();
        for (AlkuGramProfileOrbit.Moment m : sorted) {
            if ((m.z >= 0f) != front) continue;
            Item item = items.get(m.id);
            if (item == null) continue;
            float distance = (float) Math.hypot(m.x, m.y) * ppu;
            // Farther gifts follow the near ones into the avatar a little later.
            float delay = Math.max(0f, Math.min(0.5f, (distance - avatarRadiusPx) / dp(144)));
            float s = clamp01((suck * 1.33f - delay) / (1f - delay * 0.5f));
            s = s * s * (3f - 2f * s);
            float visible = (1f - s) * (1f - s);
            if (visible <= 0.01f) continue;
            float x = cx + m.x * ppu * (1f - s);
            float y = cy + m.y * ppu * (1f - s);
            float r = m.radius * ppu * (1f - 0.7f * s);
            if (musicPulse > 0f && !orbit.reduceMotion && !m.held) {
                // Dancing: each gift swells on the beat and bobs, a little out of step with the others.
                final float step = 0.5f + 0.5f * (float) Math.sin(time * 6f + (m.id.hashCode() & 0xFF) * 0.0246f);
                final float dance = musicPulse * (0.6f + 0.4f * step);
                r *= 1f + 0.16f * dance;
                y -= dance * r * 0.12f;
            }
            if (r <= 0.5f) continue;
            // A drop's top keeps clear of the status bar, easing into the limit.
            float minimumY = AndroidUtilities.statusBarHeight + r * 1.05f;
            float rolloff = dp(8);
            float overlap = Math.max(0f, rolloff - Math.abs(y - minimumY));
            y = Math.max(y, minimumY) + overlap * overlap / (4f * rolloff);
            float dim = m.z < 0 ? 0.12f * Math.min(1f, -m.z / 100f) : 0f;
            // A held or thrown drop flies over the whole screen, the cards below the header included; one resting on
            // its ring stays within the header, so the carousel hides as the header collapses.
            final boolean free = m.held || m.offset > dp(2) / ppu;
            canvas.save();
            if (!free) {
                canvas.clipRect(0, 0, getWidth(), clipBottom);
            }
            drawGift(canvas, item, m, x, y, r, alpha * visible * (1f - dim));
            canvas.restore();
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        drawHalf(canvas, true, host.getAlpha());
    }

    // endregion

    // region Drop

    private static final float U = 100f; // the drop is drawn in a 100-unit radius, then scaled

    private void ensurePaints(Item item) {
        if (item.fill != null) return;
        int tint = item.color;
        item.fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        // A liquid drop as on iOS: a light haze of the gift's color in the middle, where the model shows through,
        // thickening toward the edge (iOS: pow(rim, 1.6) * 0.75 of the haze).
        final int light = blend(tint, Color.WHITE, 0.18f);
        item.fill.setShader(new RadialGradient(-0.06f * U, -0.1f * U, 1.06f * U,
                new int[]{alpha(light, 0.3f), alpha(light, 0.36f), alpha(tint, 0.58f), alpha(blend(tint, Color.BLACK, 0.18f), 0.86f)},
                new float[]{0f, 0.45f, 0.78f, 1f}, Shader.TileMode.CLAMP));
        item.rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        item.rim.setStyle(Paint.Style.STROKE);
        // A thin glass rim lit from the top left (iOS: 0.06 + 0.2 · lit).
        item.rim.setStrokeWidth(0.04f * U);
        item.rim.setShader(new LinearGradient(-0.55f * U, -0.83f * U, 0.55f * U, 0.83f * U,
                new int[]{alpha(Color.WHITE, 0.8f), alpha(blend(tint, Color.WHITE, 0.5f), 0.32f), alpha(Color.WHITE, 0.14f)}, null, Shader.TileMode.CLAMP));
        item.specular = new Paint(Paint.ANTI_ALIAS_FLAG);
        item.specular.setShader(new RadialGradient(0, 0, 0.37f * U,
                new int[]{alpha(Color.WHITE, 0.85f), alpha(Color.WHITE, 0.25f), Color.TRANSPARENT}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        // The bounce: light coming back through the liquid at the bottom right.
        item.bounce = new Paint(Paint.ANTI_ALIAS_FLAG);
        item.bounce.setShader(new RadialGradient(0, 0, 0.3f * U,
                new int[]{alpha(blend(tint, Color.WHITE, 0.6f), 0.45f), Color.TRANSPARENT}, null, Shader.TileMode.CLAMP));
        item.glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        item.glow.setShader(new RadialGradient(0, 0, 1.3f * U,
                new int[]{alpha(tint, 0.0f), alpha(tint, 0.0f), alpha(tint, 0.28f), alpha(tint, 0f)},
                new float[]{0f, 0.62f, 0.78f, 1f}, Shader.TileMode.CLAMP));
    }

    private final Paint starPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path starPath = new Path();
    private final RectF tmpRect = new RectF();

    private void drawGift(Canvas canvas, Item item, AlkuGramProfileOrbit.Moment m, float x, float y, float r, float alpha) {
        ensurePaints(item);
        int a = (int) (0xFF * clamp01(alpha));
        float grow = clamp01(m.grow);
        float t = orbit.reduceMotion ? 0f : time;

        // The drop's deformation: stretched toward its pull, squashed by the jelly, a slow wobble.
        float pull = (float) Math.hypot(m.pullX, m.pullY);
        float angle = pull > 0.01f ? (float) Math.toDegrees(Math.atan2(m.pullY, m.pullX)) : 0f;
        float stretch = 0.28f * (float) Math.tanh(pull / Math.max(m.radius * 0.55f, 1f));
        float wobble = orbit.reduceMotion ? 0f : 0.015f * (float) Math.sin(t * 2f);
        float sx = 1f + stretch - m.squash * 0.15f + wobble;
        float sy = 1f - stretch * 0.4f + m.squash * 0.15f - wobble;

        canvas.save();
        canvas.translate(x, y);

        // Soft light of the gift's color around the drop.
        canvas.save();
        canvas.scale(r / U, r / U);
        item.glow.setAlpha(a);
        canvas.drawCircle(0, 0, 1.3f * U, item.glow);
        canvas.restore();

        canvas.save();
        canvas.rotate(angle);
        canvas.scale(sx, sy);
        canvas.rotate(-angle);
        canvas.scale(r / U, r / U);
        item.fill.setAlpha(a);
        canvas.drawCircle(0, 0, U, item.fill);
        canvas.restore();

        // Sparkles on the far half of the globe, the model, then the near half.
        float[] stars = item.sparkles.packed(r, t, grow);
        drawStars(canvas, stars, false, item, a);

        AnimatedEmojiDrawable emoji = item.emoji;
        if (emoji != null) {
            float side = r * 1.4f * (1f + 0.15f * grow);
            float driftX = orbit.reduceMotion ? 0f : r * 0.07f * (float) Math.sin(t * 0.43f);
            float driftY = orbit.reduceMotion ? 0f : r * (0.06f * (float) Math.sin(t * 0.61f + 1f) + 0.03f * (float) Math.sin(t * 1.1f));
            float lean = orbit.reduceMotion ? 0f : (float) Math.toDegrees(-0.22f * Math.tanh(m.pullX / Math.max(m.radius, 1f)))
                    + 5f * (float) Math.sin(t * 0.5f);
            canvas.save();
            canvas.translate(m.pullX * ppu * 0.45f + driftX, m.pullY * ppu * 0.45f + driftY);
            canvas.rotate(lean);
            emoji.setBounds((int) (-side / 2), (int) (-side / 2), (int) (side / 2), (int) (side / 2));
            emoji.setAlpha(a);
            emoji.draw(canvas);
            canvas.restore();
        }

        drawStars(canvas, stars, true, item, a);


        canvas.save();
        canvas.rotate(angle);
        canvas.scale(sx, sy);
        canvas.rotate(-angle);
        canvas.scale(r / U, r / U);
        item.rim.setAlpha(a);
        canvas.drawCircle(0, 0, U - 0.03f * U, item.rim);
        // The highlight at the top left.
        canvas.save();
        canvas.translate(-0.42f * U, -0.55f * U);
        canvas.rotate(-37f);
        canvas.scale(1f, 0.55f);
        item.specular.setAlpha(a);
        canvas.drawCircle(0, 0, 0.3f * U, item.specular);
        canvas.restore();
        item.bounce.setAlpha(a);
        canvas.drawCircle(0.42f * U, 0.52f * U, 0.3f * U, item.bounce);
        canvas.restore();

        canvas.restore();
    }

    private void drawStars(Canvas canvas, float[] stars, boolean front, Item item, int alpha) {
        final AnimatedEmojiDrawable pattern = item.pattern;
        for (int i = 0; i < stars.length; i += Sparkles.STRIDE) {
            if ((stars[i + 6] > 0.5f) != front) continue;
            float px = stars[i], py = stars[i + 1], size = stars[i + 2], rot = stars[i + 3], glow = stars[i + 4], symbol = stars[i + 5];
            canvas.save();
            canvas.translate(px, py);
            canvas.rotate(rot);
            // While the drop is held the sparkles grow into the gift's pattern symbols.
            if (symbol > 0.02f && pattern != null) {
                final int half = (int) size;
                pattern.setBounds(-half, -half, half, half);
                pattern.setAlpha((int) (alpha * clamp01(symbol)));
                pattern.draw(canvas);
            }
            float star = clamp01(glow) * (front ? 0.85f : 0.5f);
            if (star > 0.02f) {
                // A four-pointed sparkle, white with a hint of the gift's color.
                starPaint.setColor(blend(Color.WHITE, item.color, 0.25f));
                starPaint.setAlpha((int) (alpha * star));
                starPath.rewind();
                float h = pattern != null ? size * (1f - 0.6f * clamp01(symbol)) : size, w = h * 0.28f;
                starPath.moveTo(0, -h);
                starPath.quadTo(w * 0.35f, -w * 0.35f, h, 0);
                starPath.quadTo(w * 0.35f, w * 0.35f, 0, h);
                starPath.quadTo(-w * 0.35f, w * 0.35f, -h, 0);
                starPath.quadTo(-w * 0.35f, -w * 0.35f, 0, -h);
                starPath.close();
                canvas.drawPath(starPath, starPaint);
            }
            canvas.restore();
        }
    }

    // endregion

    // region Touches

    private VelocityTracker velocityTracker;
    private float startX, startY;
    private boolean pending, dragged, grabbing;
    private final int touchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();

    private boolean canInteract() {
        return !moments.isEmpty() && suck < 0.05f && host.getAlpha() > 0.3f;
    }

    private String giftUnder(float x, float y) {
        boolean overAvatar = Math.hypot(x - cx, y - cy) < avatarRadiusPx;
        float ox = (x - cx) / ppu, oy = (y - cy) / ppu;
        String id = orbit.hitTest(ox, oy);
        if (id == null || !overAvatar) return id;
        // Over the avatar only a gift passing in front of it is taken.
        for (AlkuGramProfileOrbit.Moment m : moments) {
            if (m.id.equals(id)) return m.z > 0 ? id : null;
        }
        return null;
    }

    private boolean inSpinArea(float x, float y) {
        float s = ppu / AndroidUtilities.density;
        return Math.abs(x - cx) < 204f * s * AndroidUtilities.density && y < cy + avatarRadiusPx + dp(8)
                && Math.hypot(x - cx, y - cy) > avatarRadiusPx;
    }

    private final int[] location = new int[2];

    /** Whether a touch at these screen coordinates belongs to the orbit (the page must not take it for swipe-back). */
    public boolean claimsTouch(float rawX, float rawY) {
        if (orbit.hasTouch() || pending) return true;
        if (!canInteract() || !isShown() || overKeepClear(rawX, rawY)) return false;
        getLocationOnScreen(location);
        final float x = rawX - location[0], y = rawY - location[1];
        return giftUnder(x, y) != null || inSpinArea(x, y);
    }

    private boolean giftsOnly;
    private View[] keepClear;

    /**
     * For a header inside a list: only gifts take a touch down, so that the list under this view still scrolls and the
     * header keeps its taps; the parent starts a spin with {@link #startSpin}. Touches over {@code keepClear} are left alone.
     */
    public void setGiftsOnly(View... keepClear) {
        giftsOnly = true;
        this.keepClear = keepClear;
    }

    private boolean overKeepClear(float rawX, float rawY) {
        if (keepClear == null) return false;
        for (View view : keepClear) {
            if (!view.isShown()) continue;
            view.getLocationOnScreen(location);
            if (rawX >= location[0] && rawX < location[0] + view.getWidth() && rawY >= location[1] && rawY < location[1] + view.getHeight()) {
                return true;
            }
        }
        return false;
    }

    /** Whether a sideways drag from this touch, in this view's coordinates, may spin the carousel. */
    public boolean canSpinFrom(MotionEvent event) {
        final float x = event.getX(), y = event.getY();
        return canInteract() && isShown() && !orbit.hasTouch() && giftUnder(x, y) == null && inSpinArea(x, y)
                && !overKeepClear(event.getRawX(), event.getRawY());
    }

    /** Spins the carousel from here on: the parent passes the rest of the touch to {@link #onTouchEvent}. */
    public boolean startSpin(MotionEvent event) {
        if (!canInteract() || velocityTracker != null) return false;
        startX = event.getX();
        startY = event.getY();
        pending = grabbing = false;
        dragged = true;
        velocityTracker = VelocityTracker.obtain();
        velocityTracker.addMovement(event);
        getParent().requestDisallowInterceptTouchEvent(true);
        orbit.drag(0, 0, 1e5f, 1e5f);
        host.invalidateBack();
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        final float x = event.getX(), y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (!canInteract() || overKeepClear(event.getRawX(), event.getRawY())) return false;
                String id = giftUnder(x, y);
                if (id == null && (giftsOnly || !inSpinArea(x, y))) return false;
                startX = x;
                startY = y;
                dragged = false;
                grabbing = id != null;
                pending = !grabbing;
                velocityTracker = VelocityTracker.obtain();
                velocityTracker.addMovement(event);
                // Until the drag shows its direction nothing above may take it; a vertical one is given back.
                getParent().requestDisallowInterceptTouchEvent(true);
                if (grabbing) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
                    orbit.drag(0, 0, (x - cx) / ppu, (y - cy) / ppu);
                    host.invalidateBack();
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (velocityTracker == null) return false;
                velocityTracker.addMovement(event);
                float dx = x - startX, dy = y - startY;
                if (pending) {
                    if (Math.abs(dx) < touchSlop && Math.abs(dy) < touchSlop) return true;
                    if (Math.abs(dx) > Math.abs(dy) * 1.2f) {
                        // A sideways drag spins the carousel.
                        pending = false;
                        getParent().requestDisallowInterceptTouchEvent(true);
                        orbit.drag(0, 0, 1e5f, 1e5f);
                        startX = x;
                        startY = y;
                        dx = dy = 0;
                    } else {
                        finishTouch(false, 0, 0);
                        return false;
                    }
                }
                if (Math.hypot(dx, dy) >= dp(8)) dragged = true;
                if (grabbing) {
                    orbit.drag(dx / ppu, dy / ppu, (startX - cx) / ppu, (startY - cy) / ppu);
                } else {
                    orbit.drag(dx / ppu, dy / ppu, 1e5f, 1e5f);
                    dragged = true;
                }
                host.invalidateBack();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (velocityTracker == null) return false;
                velocityTracker.addMovement(event);
                velocityTracker.computeCurrentVelocity(1000);
                boolean ended = event.getActionMasked() == MotionEvent.ACTION_UP;
                String grabbed = orbit.grabbedId();
                int outcome = finishTouch(dragged || !ended, velocityTracker.getXVelocity() / ppu, velocityTracker.getYVelocity() / ppu);
                if (ended && !dragged && outcome == AlkuGramProfileOrbit.OUTCOME_TAPPED && grabbed != null) {
                    host.onGiftTap(grabbed);
                }
                return true;
            }
        }
        return false;
    }

    private int finishTouch(boolean wasDragged, float vx, float vy) {
        int outcome = pending ? AlkuGramProfileOrbit.OUTCOME_NONE : orbit.release(vx, vy, wasDragged);
        pending = false;
        grabbing = false;
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
        getParent().requestDisallowInterceptTouchEvent(false);
        host.invalidateBack();
        return outcome;
    }

    // endregion

    // region Sparkles

    /** Points on a slowly turning globe inside the drop, which slosh when the drop moves (ProfileGiftSparkles). */
    static final class Sparkles {
        static final int STRIDE = 7;
        private final float[] px, py, pz, phase, freq, size, rotation;
        private float spin, lastX = Float.NaN, lastY;
        private float sloshX, sloshY, sloshVX, sloshVY;

        Sparkles(int count, long seed) {
            px = new float[count];
            py = new float[count];
            pz = new float[count];
            phase = new float[count];
            freq = new float[count];
            size = new float[count];
            rotation = new float[count];
            long state = seed + 0x9E3779B97F4A7C15L;
            double golden = Math.PI * (3.0 - Math.sqrt(5.0));
            for (int i = 0; i < count; i++) {
                state = state * 6364136223846793005L + 1442695040888963407L;
                float r1 = ((state >>> 33) & 0xFFFFFF) / (float) 0xFFFFFF;
                state = state * 6364136223846793005L + 1442695040888963407L;
                float r2 = ((state >>> 33) & 0xFFFFFF) / (float) 0xFFFFFF;
                state = state * 6364136223846793005L + 1442695040888963407L;
                float r3 = ((state >>> 33) & 0xFFFFFF) / (float) 0xFFFFFF;
                float y = 1f - (i + 0.5f) / count * 2f;
                float r = (float) Math.sqrt(Math.max(0f, 1f - y * y));
                double theta = golden * i + r1 * 0.6;
                float k = 0.55f + 0.35f * r2;
                px[i] = (float) Math.cos(theta) * r * k;
                py[i] = y * 0.92f * k;
                pz[i] = (float) Math.sin(theta) * r * k;
                phase[i] = r3 * 6.28f;
                freq[i] = 1.2f + r1 * 2.2f;
                size[i] = 0.7f + r2 * 0.6f;
                rotation[i] = r3 * 360f;
            }
        }

        void step(float dt, float x, float y, float grow) {
            spin += dt * (0.45f + 0.5f * grow);
            if (!Float.isNaN(lastX) && dt > 0f) {
                // The contents lag the drop: kicked against its motion, they swing back.
                float d = AndroidUtilities.density;
                sloshVX -= (x - lastX) / d / dt * 0.0009f;
                sloshVY -= (y - lastY) / d / dt * 0.0009f;
            }
            lastX = x;
            lastY = y;
            float omega = 9f;
            sloshVX += (-omega * omega * sloshX - 2f * 0.35f * omega * sloshVX) * dt;
            sloshVY += (-omega * omega * sloshY - 2f * 0.35f * omega * sloshVY) * dt;
            sloshX += sloshVX * dt;
            sloshY += sloshVY * dt;
            float length = (float) Math.hypot(sloshX, sloshY);
            if (length > 0.45f) {
                sloshX *= 0.45f / length;
                sloshY *= 0.45f / length;
            }
        }

        private float[] out;

        /** x, y (px from the drop's center), half size, rotation (degrees), glow, symbol opacity, front (> 0.5). */
        float[] packed(float radius, float time, float grow) {
            int n = px.length;
            if (out == null) out = new float[n * STRIDE];
            float tilt = 0.38f;
            float c = (float) Math.cos(spin), s = (float) Math.sin(spin);
            float ct = (float) Math.cos(tilt), st = (float) Math.sin(tilt);
            for (int i = 0; i < n; i++) {
                float k = 1f + 0.25f * grow;
                float x0 = px[i] * k, y0 = py[i] * k, z0 = pz[i] * k;
                float x1 = x0 * c + z0 * s, z1 = -x0 * s + z0 * c;
                float y2 = y0 * ct - z1 * st, z2 = y0 * st + z1 * ct;
                float depth = (z2 + 1f) * 0.5f;
                float x = x1 * radius * 0.82f + sloshX * radius * (0.4f + 0.6f * depth);
                float y = y2 * radius * 0.82f + sloshY * radius * (0.4f + 0.6f * depth);
                float distance = (float) Math.hypot(x, y);
                float limit = radius * 0.86f;
                if (distance > limit) {
                    x *= limit / distance;
                    y *= limit / distance;
                }
                boolean front = z2 > 0f;
                float twinkle = 0.5f + 0.5f * (float) Math.sin(time * freq[i] + phase[i]);
                float starSize = radius * 0.08f * size[i] * (0.8f + 0.4f * twinkle);
                float symbolSize = radius * 0.34f * (0.75f + 0.25f * size[i]) * (0.85f + 0.3f * depth) * 0.5f;
                int j = i * STRIDE;
                out[j] = x;
                out[j + 1] = y;
                out[j + 2] = starSize + (symbolSize - starSize) * grow;
                out[j + 3] = rotation[i] + time * 17f;
                out[j + 4] = (0.35f + 0.65f * twinkle) * (1f - 0.75f * grow) * (front ? 1f : 0.55f);
                out[j + 5] = grow * (front ? 0.95f : 0.5f);
                out[j + 6] = front ? 1f : 0f;
            }
            return out;
        }
    }

    // endregion

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static int alpha(int color, float a) {
        return (color & 0x00FFFFFF) | ((int) (0xFF * a) << 24);
    }

    private static int blend(int a, int b, float t) {
        int r = (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.rgb(r, g, bl);
    }
}
