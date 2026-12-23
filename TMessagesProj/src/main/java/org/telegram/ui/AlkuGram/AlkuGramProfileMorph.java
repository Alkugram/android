/*
 * AlkuGram "Дизайн iOS": the chat's title capsule grows into the profile and the profile shrinks back into it.
 *
 * A port of the iPhone app's NavigationExpansionTransition (ExpansionChoreography, ExpansionCurve) and of
 * NavigationExpansionCardPose from its Display module: one clock (0 the chat, 1 the profile, past both on the spring's
 * overshoot) gives every frame, and a pose carries the whole card under the finger while a swipe back holds it.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.RoundedCorner;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.SimpleTextView;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.ChatAvatarContainer;

import java.util.ArrayList;

public class AlkuGramProfileMorph {

    /** What moves with which part of the choreography. */
    public static final int PART_BACKGROUND = 0, PART_LIST = 1, PART_PAGE = 2, PART_BAR = 3, PART_PATTERN = 4, PART_BUTTONS = 5, PART_FLYING = 6, PART_PHOTO_TAIL = 7, PART_AVATAR = 8;

    public interface PartVisitor {
        void part(@Nullable View view, int part);
    }

    /** The profile's side. */
    public interface Host {
        /** The profile's views, each once. */
        void visitParts(PartVisitor visitor);
        /** The photo that flies: the avatar, or the expanded photo. */
        @Nullable View photoView();
        boolean photoExpanded();
        /** The name as drawn, in the coordinates of {@link #labelsParent()}; false if there is none. */
        boolean nameBounds(RectF out);
        void drawName(Canvas canvas);
        @Nullable View statusView();
        View labelsParent();
        void setBackgroundAlpha(float alpha);
        /** The name is drawn by the transition, not by its parent. */
        void setNameFlying(boolean flying);
        int glassColor();
        int profileColor();
    }

    // ---- the spring: SwiftUI's Spring(duration:bounce:), solved exactly, so any frame rate gives the same motion

    private static final class Spring {
        final float response, damping;

        Spring(float duration, float bounce) {
            response = duration;
            damping = 1f - bounce;
        }

        float value(float from, float to, float time) {
            final double omega = 2.0 * Math.PI / response;
            final double omegaD = omega * Math.sqrt(1.0 - damping * damping);
            final double x0 = from - to;
            final double decay = Math.exp(-damping * omega * time);
            return (float) (to + decay * (x0 * Math.cos(omegaD * time) + damping * omega * x0 / omegaD * Math.sin(omegaD * time)));
        }

        /** When what is left of the motion is below {@code rest} of it. */
        float settle(float rest) {
            return (float) (-Math.log(rest * Math.sqrt(1.0 - damping * damping)) / (damping * 2.0 * Math.PI / response));
        }
    }

    private static final Spring OPEN = new Spring(0.44f, 0.28f);
    private static final Spring OPEN_PHOTO = new Spring(0.48f, 0.2f);
    private static final Spring CLOSE = new Spring(0.4f, 0.22f);
    private static final Spring BACK = new Spring(0.4f, 0.12f);
    /** Under half a pixel of the avatar's flight. */
    private static final float REST = 0.0012f;
    private static final float MIN_SCALE = 0.45f;

    // ---- curves

    private static float ramp(float x, float a, float b) {
        return Math.min(Math.max((x - a) / (b - a), 0f), 1f);
    }

    private static float smooth(float x) {
        return x * x * (3f - 2f * x);
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static void mix(RectF a, RectF b, float t, RectF out) {
        out.set(mix(a.left, b.left, t), mix(a.top, b.top, t), mix(a.right, b.right, t), mix(a.bottom, b.bottom, t));
    }

    /** Colours and other stepped things have their own window each way: the way back is not the way in played backwards. */
    private float phase(float time, float openA, float openB, float closeA, float closeB) {
        return opening ? smooth(ramp(time, openA, openB)) : 1f - smooth(ramp(1f - time, closeA, closeB));
    }

    // ---- the sides

    private final ViewGroup stage;
    private final View card;
    private final View page;
    private final Host host;
    private final ActionBar chatBar;
    private final ChatAvatarContainer chatTitle;
    private final View chatAvatarItem;
    private final View chatAvatar;

    private final ArrayList<View> views = new ArrayList<>();
    private final ArrayList<Integer> parts = new ArrayList<>();
    private final ArrayList<Float> alphas = new ArrayList<>();
    private final ArrayList<Float> translations = new ArrayList<>();

    private ViewOutlineProvider savedOutline;
    private Drawable savedBackground;
    private float savedElevation;
    private boolean attached, flying;

    private boolean opening;
    private boolean photoPath;

    // the geometry, in the stage's coordinates
    private final RectF origin = new RectF(), screen = new RectF();
    private final RectF companion = new RectF(), avatar = new RectF(), expandedPhoto = new RectF();
    private boolean hasCompanion, hasAvatar;
    private final RectF nameFrom = new RectF(), nameTo = new RectF(), statusFrom = new RectF(), statusTo = new RectF();
    private float screenRadius;
    private float impact = -1f;

    // the frame
    private final RectF cardRect = new RectF(), photoRect = new RectF(), ringRect = new RectF();
    private float cardRadius, photoRadius, companionContent, glass, tint;
    private boolean photoShown;
    private float nameX, nameY, statusX, statusY, groupScale, labelT, sourceAlpha, destinationAlpha;

    // the pose
    private float anchorX, anchorY, poseX, poseY, poseWeight;

    private ValueAnimator animator;

    public AlkuGramProfileMorph(@NonNull ViewGroup stage, @NonNull View card, @NonNull View page, @NonNull Host host, @Nullable ActionBar chatBar, @Nullable ChatAvatarContainer chatTitle, @Nullable View chatAvatarItem) {
        this.stage = stage;
        this.card = card;
        this.page = page;
        this.host = host;
        this.chatBar = chatBar;
        this.chatTitle = chatTitle;
        this.chatAvatarItem = chatAvatarItem;
        this.chatAvatar = chatAvatarItem instanceof ViewGroup && ((ViewGroup) chatAvatarItem).getChildCount() > 0
            ? ((ViewGroup) chatAvatarItem).getChildAt(((ViewGroup) chatAvatarItem).getChildCount() - 1) : chatAvatarItem;
    }

    // ---- running

    /** Hides the profile at once and grows it from the capsule after its first layout. */
    public void open(boolean fromPhoto, Runnable onEnd) {
        opening = true;
        attach();
        card.setAlpha(0f);
        final Runnable start = () -> {
            if (stopped) return;
            card.setAlpha(1f);
            photoPath = false;
            measure();
            beginFlight();
            run(fromPhoto ? OPEN_PHOTO : OPEN, 0f, 1f, onEnd);
        };
        afterLayout(card, () -> {
            // the profile's first frame is heavy: the card starts growing after it, not jumps over the lost ones
            AndroidUtilities.runOnUIThread(start, 16);
        });
    }

    /** From the resting profile, or from where the finger let the card go. */
    public void close(Runnable onEnd) {
        opening = false;
        attach();
        final Runnable start = () -> {
            if (stopped) return;
            measure();
            beginFlight();
            run(CLOSE, 1f, 0f, onEnd);
        };
        final View chat = chatBar != null && chatBar.getParent() instanceof View ? (View) chatBar.getParent() : null;
        if (chat != null && (chat.isLayoutRequested() || chatBar.getWidth() == 0)) {
            afterLayout(chat, start);
        } else {
            start.run();
        }
    }

    private static void afterLayout(View view, Runnable then) {
        final boolean[] done = new boolean[1];
        final Runnable once = () -> {
            if (!done[0]) {
                done[0] = true;
                then.run();
            }
        };
        view.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (view.getViewTreeObserver().isAlive()) {
                    view.getViewTreeObserver().removeOnPreDrawListener(this);
                }
                once.run();
                return true;
            }
        });
        view.invalidate();
        AndroidUtilities.runOnUIThread(once, 250); // the window may be hidden and draw nothing
    }

    private void run(Spring spring, float from, float to, Runnable onEnd) {
        final float duration = spring.settle(REST);
        apply(from);
        animator = ValueAnimator.ofFloat(0f, duration);
        animator.setInterpolator(new LinearInterpolator());
        animator.setDuration((long) (duration * 1000));
        animator.addUpdateListener(a -> {
            final float time = spring.value(from, to, (float) a.getAnimatedValue());
            if (!opening) {
                // a released pose lets go as the clock falls
                final float t = Math.min(Math.max(time, 0f), 1f);
                poseWeight = t * (2f - t);
            }
            apply(time);
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                animator = null;
                detach(to);
                onEnd.run();
            }
        });
        animator.start();
    }

    // ---- the finger

    /** The finger took the card at this point (in the stage's coordinates). */
    public void hold(float x, float y) {
        opening = false;
        attach();
        anchorX = x;
        anchorY = y;
        poseX = poseY = 0f;
        poseWeight = 1f;
        lend(true);
        applyPose();
    }

    public void moveTo(float dx, float dy, boolean fromRight) {
        poseX = fromRight ? (dx <= 0f ? dx : 0.25f * dx) : (dx >= 0f ? dx : 0.25f * dx);
        poseY = dy;
        applyPose();
    }

    public static boolean commits(float dx, float velocity, float width) {
        final float projected = dx + velocity * 0.998f / (1f - 0.998f) / 1000f;
        return dx > width * 0.3f || projected > width * 0.5f && velocity > dp(300);
    }

    /** Let go too early: the card springs back to the whole screen. */
    public void cancel(Runnable onEnd) {
        final float duration = BACK.settle(REST);
        animator = ValueAnimator.ofFloat(0f, duration);
        animator.setInterpolator(new LinearInterpolator());
        animator.setDuration((long) (duration * 1000));
        animator.addUpdateListener(a -> {
            poseWeight = BACK.value(1f, 0f, (float) a.getAnimatedValue());
            applyPose();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                animator = null;
                detach(1f);
                onEnd.run();
            }
        });
        animator.start();
    }

    private float poseScale() {
        final float s = Math.max(1f - 0.7f * Math.abs(poseX) / Math.max(1f, card.getWidth()), MIN_SCALE);
        return 1f - (1f - s) * poseWeight;
    }

    /** How far the profile has gone into the card. */
    private float poseFade() {
        return Math.min(Math.abs(poseX) / (Math.max(1, card.getWidth()) * 0.35f), 1f) * Math.min(Math.max(poseWeight, 0f), 1f);
    }

    private void applyPose() {
        if (!flying) {
            // the resting profile under the finger: the card is the whole screen
            screenRadius = realScreenRadius();
            cardRect.set(0, 0, card.getWidth(), card.getHeight());
            cardRadius = mix(screenRadius, Math.max(screenRadius, dp(38)), Math.min(1f, poseFade() * 5f));
            card.invalidateOutline();
            if (chatBar != null) chatBar.setAlpha(1f);
        }
        final float s = poseScale();
        card.setPivotX(anchorX - card.getLeft());
        card.setPivotY(anchorY - card.getTop());
        card.setScaleX(s);
        card.setScaleY(s);
        card.setTranslationX(poseX * poseWeight);
        card.setTranslationY(poseY * poseWeight);
        card.setElevation(dpf2(28) * poseFade());
        stage.invalidate();
    }

    // ---- attaching

    private boolean lent, savedNoMenuGlass;

    /** The chat's title and avatar are the card's while it moves: its header shows neither them nor their glass. */
    private void lend(boolean lend) {
        if (lent == lend) return;
        lent = lend;
        final boolean avatarToo = chatAvatarItem != null && chatAvatarItem.getVisibility() == View.VISIBLE;
        if (chatTitle != null) chatTitle.setAlpha(lend ? 0f : 1f);
        if (avatarToo) chatAvatarItem.setAlpha(lend ? 0f : 1f);
        if (chatBar == null) return;
        chatBar.setDrawGlassTitle(!lend);
        if (lend) {
            savedNoMenuGlass = chatBar.doNotDrawGlassMenu;
            // the glass of the buttons beside the avatar stays
            if (avatarToo && chatBar.menu != null && chatBar.menu.getItemsWidth() <= chatAvatarItem.getWidth() + dp(4)) chatBar.doNotDrawGlassMenu = true;
        } else {
            chatBar.doNotDrawGlassMenu = savedNoMenuGlass;
        }
        chatBar.invalidate();
    }

    private void attach() {
        if (attached) return;
        attached = true;
        savedOutline = card.getOutlineProvider();
        savedBackground = card.getBackground();
        savedElevation = card.getElevation();
        card.setOutlineProvider(new ViewOutlineProvider() {
            private final Rect rect = new Rect();

            @Override
            public void getOutline(View view, Outline outline) {
                rect.set(Math.round(cardRect.left), Math.round(cardRect.top), Math.round(cardRect.right), Math.round(cardRect.bottom));
                outline.setRoundRect(rect, cardRadius);
            }
        });
        card.setClipToOutline(true);
    }

    private void beginFlight() {
        if (flying) return;
        flying = true;
        card.setLayerType(View.LAYER_TYPE_NONE, null);
        host.visitParts((view, part) -> {
            if (view == null) return;
            views.add(view);
            parts.add(part);
            alphas.add(view.getAlpha());
            translations.add(view.getTranslationY());
        });
        host.setNameFlying(true);
        card.setBackground(backdrop);
        stage.getOverlay().add(flight);
        flight.setBounds(0, 0, stage.getWidth(), stage.getHeight());
        lend(true);
    }

    private void detach(float end) {
        if (!attached) return;
        attached = false;
        if (flying) {
            flying = false;
            for (int i = 0; i < views.size(); i++) {
                setPartAlpha(i, 1f);
                views.get(i).setTranslationY(translations.get(i));
            }
            views.clear();
            parts.clear();
            alphas.clear();
            translations.clear();
            host.setNameFlying(false);
            host.setBackgroundAlpha(1f);
            card.setBackground(savedBackground);
            stage.getOverlay().remove(flight);
        }
        lend(false);
        card.setClipToOutline(false);
        card.setOutlineProvider(savedOutline);
        card.setElevation(savedElevation);
        card.setScaleX(1f);
        card.setScaleY(1f);
        card.setTranslationX(0f);
        card.setTranslationY(0f);
        card.setPivotX(card.getWidth() / 2f);
        card.setPivotY(card.getHeight() / 2f);
        if (chatBar != null) chatBar.setAlpha(end > 0.5f && opening ? 0f : 1f);
        poseX = poseY = poseWeight = 0f;
        stage.invalidate();
    }

    private boolean stopped;

    /** The layout ended the transition itself (it waits 1.5 s at most): everything in its place, no callback. */
    public void stop() {
        stopped = true;
        if (animator != null) {
            animator.removeAllListeners();
            animator.cancel();
            animator = null;
        }
        card.setAlpha(1f);
        detach(opening ? 1f : 0f);
    }

    private void setPartAlpha(int index, float alpha) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            views.get(index).setTransitionAlpha(alpha); // apart from the alpha the profile itself sets meanwhile
        } else {
            views.get(index).setAlpha(alphas.get(index) * alpha);
        }
    }

    // ---- measuring

    /** Where the view is on the stage at rest: the card's own pose does not count. */
    private boolean toStage(View view, Matrix out) {
        out.reset();
        View v = view;
        while (v != stage) {
            if (v != card) out.postConcat(v.getMatrix());
            out.postTranslate(v.getLeft(), v.getTop());
            final ViewParent parent = v.getParent();
            if (!(parent instanceof View)) return false;
            v = (View) parent;
            out.postTranslate(-v.getScrollX(), -v.getScrollY());
        }
        return true;
    }

    private final Matrix matrix = new Matrix();

    private boolean bounds(View view, RectF out) {
        if (view == null || view.getWidth() <= 0 || view.getHeight() <= 0 || !toStage(view, matrix)) {
            return false;
        }
        out.set(0, 0, view.getWidth(), view.getHeight());
        matrix.mapRect(out);
        return !out.isEmpty();
    }

    /** The text inside its view: two labels cross at a common width, so the width has to be the letters'. */
    private boolean textBounds(View view, RectF out) {
        if (view == null || view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0f || view.getWidth() <= 0 || !toStage(view, matrix)) {
            return false;
        }
        float left = 0, right = view.getWidth(), height = view.getHeight(), top = 0;
        if (view instanceof SimpleTextView) {
            final SimpleTextView text = (SimpleTextView) view;
            if (text.getTextWidth() <= 0) return false;
            left = text.getTextStartX() - (int) text.getX();
            right = left + text.getTextWidth();
        } else if (view instanceof AnimatedTextView) {
            final float width = ((AnimatedTextView) view).getDrawable().getCurrentWidth();
            if (width <= 0) return false;
            left = (view.getWidth() - width) / 2f;
            right = left + width;
        }
        out.set(left, top, right, height);
        matrix.mapRect(out);
        return !out.isEmpty();
    }

    private float realScreenRadius() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            final WindowInsets insets = stage.getRootWindowInsets();
            final RoundedCorner corner = insets == null ? null : insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT);
            if (corner != null) return corner.getRadius();
        }
        return 0f;
    }

    private void measure() {
        screen.set(card.getLeft(), card.getTop(), card.getRight(), card.getBottom());
        screenRadius = realScreenRadius();

        final boolean hasTitle = chatTitle != null && textBounds(chatTitle.getTitleTextView(), nameFrom);
        final boolean hasStatus = chatTitle != null && textBounds(chatTitle.getSubtitleTextView(), statusFrom);
        if (hasTitle) {
            final RectF text = new RectF(nameFrom);
            if (hasStatus) text.union(statusFrom);
            final float width = Math.max(text.width(), chatTitle.getVisualWidth() - dp(28)) + dp(28);
            origin.set(text.centerX() - width / 2f, text.centerY() - dp(22), text.centerX() + width / 2f, text.centerY() + dp(22));
        } else {
            final float width = dp(180), top = AndroidUtilities.statusBarHeight + dp(6);
            origin.set(screen.centerX() - width / 2f, top, screen.centerX() + width / 2f, top + dp(44));
            nameFrom.setEmpty();
        }
        if (!hasStatus) statusFrom.setEmpty();
        // the capsule itself, as its header drew it
        final Rect glassRect = new Rect();
        if (chatBar != null) {
            if (lent) chatBar.setDrawGlassTitle(true);
            if (chatBar.getCenterGlassRect(glassRect) && toStage(chatBar, matrix)) {
                final RectF drawn = new RectF(glassRect);
                matrix.mapRect(drawn);
                if (nameFrom.isEmpty() || drawn.contains(nameFrom.centerX(), nameFrom.centerY())) origin.set(drawn);
            }
            if (lent) chatBar.setDrawGlassTitle(false);
        }

        nameTo.setEmpty();
        statusTo.setEmpty();
        if (host.nameBounds(nameTo) && toStage(host.labelsParent(), matrix)) {
            matrix.mapRect(nameTo);
        } else {
            nameTo.setEmpty();
        }
        if (!textBounds(host.statusView(), statusTo)) statusTo.setEmpty();
        // a label only one side has stays where that side has it
        if (nameFrom.isEmpty()) centered(origin, nameTo, nameFrom);
        if (statusFrom.isEmpty()) centered(origin, statusTo, statusFrom);

        hasCompanion = chatAvatarItem != null && chatAvatarItem.getVisibility() == View.VISIBLE && bounds(chatAvatar, companion);
        photoPath = host.photoExpanded();
        final View photo = host.photoView();
        hasAvatar = photo != null && photo.isAttachedToWindow() && bounds(photo, avatar) && avatar.width() > dp(12) && avatar.bottom > dp(8);
        if (hasAvatar && photoPath) {
            // the photo grows from the circle on its way to where the avatar would rest
            expandedPhoto.set(avatar);
            // under the photo the same view has its blurred continuation, which does not fly
            expandedPhoto.bottom = expandedPhoto.top + Math.min(avatar.width(), avatar.height());
            final float cx = screen.centerX(), top = AndroidUtilities.statusBarHeight + dp(48);
            avatar.set(cx - dp(50), top, cx + dp(50), top + dp(100));
        }
        impact = -1f;
        if (opening && hasCompanion && hasAvatar && !photoPath) {
            for (int i = 0; i <= 200; i++) {
                final float time = i / 200f;
                frame(time, 0f);
                if (ringRect.left - cardRect.right <= dp(6)) {
                    if (ringRect.bottom > cardRect.top && ringRect.top < cardRect.bottom) impact = time;
                    break;
                }
            }
        }
    }

    private static void centered(RectF in, RectF like, RectF out) {
        out.set(in.centerX() - like.width() / 4f, in.centerY() - like.height() / 4f, in.centerX() + like.width() / 4f, in.centerY() + like.height() / 4f);
    }

    // ---- the choreography

    /** The capsule's knock from the flying circle: a damped oscillation, on the way in only. */
    private float wobble(float time) {
        final float tau = (time - impact) * OPEN.response;
        if (!opening || impact < 0f || tau <= 0f) return 0f;
        return -dpf2(7) * (float) (Math.exp(-7.0 * tau) * Math.sin(26.0 * tau));
    }

    private void frame(float time, float wobble) {
        final float t = Math.min(Math.max(time, -0.06f), 1.06f);
        final float fill = Math.max(t, 0f), fillC = Math.min(fill, 1f);
        final float companionSize = hasCompanion ? companion.width() : dp(38);
        final float landing = hasCompanion && hasAvatar ? (avatar.width() - companionSize) / companionSize : 0f;
        final float bounce = 1f + landing * Math.min(t, 0f);
        final float rise = dpf2(140) * Math.min(t, 0f);

        // the card: sides and top lead, the bottom follows
        final float edge = fill + 0.8f * fill * (1f - fill);
        cardRect.set(mix(origin.left, screen.left, edge), mix(origin.top, screen.top, edge), mix(origin.right, screen.right, edge), mix(origin.bottom, screen.bottom, fill));
        final float hit = wobble * (1f - fillC * 0.7f);
        cardRect.offset(hit, 0f);
        cardRect.inset(Math.abs(hit) * 0.35f, -Math.abs(hit) * 0.3f);
        cardRect.inset(cardRect.width() * (1f - bounce) * 0.5f, cardRect.height() * (1f - bounce) * 0.5f);
        cardRect.offset(0f, rise);
        final float roundest = Math.max(screenRadius, dp(38));
        final float held = mix(screenRadius, roundest, Math.min(1f, poseFade() * 5f));
        cardRadius = Math.max(0f, Math.min(Math.min(cardRect.width(), cardRect.height()) * 0.5f, mix(roundest, held, fillC)));

        // the photo path: everything follows the photo, which grows at an even pace to the eye
        float growth = 0f, expand = 0f;
        if (photoPath && hasAvatar) {
            final float gate = opening ? Math.max(0f, (time - 0.05f) / 0.95f) : Math.min(Math.max(time, 0f), 1f);
            expand = Math.min(gate, 1f);
            growth = (float) ((Math.pow(6.0, Math.min(gate, 1.2f)) - 1.0) / 5.0);
        }

        // the labels ride the card's edge
        labelT = photoPath && hasAvatar ? growth : fill;
        final float sway = wobble * (1f - fillC);
        groupScale = bounce;
        final float px = cardRect.centerX(), py = cardRect.centerY();
        nameX = px + (mix(nameFrom.centerX(), nameTo.centerX(), labelT) + sway - px) * groupScale;
        statusX = px + (mix(statusFrom.centerX(), statusTo.centerX(), labelT) + sway - px) * groupScale;
        final float ride = Math.abs(hit) * 0.3f;
        final float y1 = mix(nameFrom.centerY(), nameTo.centerY(), labelT) + ride;
        final float y2 = mix(statusFrom.centerY(), statusTo.centerY(), labelT) + ride;
        nameY = py + (y1 - py) * groupScale + rise;
        statusY = py + (y2 - py) * groupScale + rise;
        // the incoming one is whole before the outgoing one fades: the letters never pale midway
        sourceAlpha = 1f - smooth(ramp(labelT, 0.5f, 0.7f));
        destinationAlpha = smooth(ramp(labelT, 0.3f, 0.5f));

        // the circle, along the arc
        photoShown = hasAvatar;
        if (hasAvatar) {
            if (hasCompanion) {
                final float slide = 1f - (1f - t) * (1f - t), lift = (float) Math.pow(fill, 2.4);
                final float size = mix(companionSize, avatar.width(), t);
                final float cx = mix(companion.centerX(), avatar.centerX(), slide), cy = mix(companion.centerY(), avatar.centerY(), lift);
                photoRect.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f);
                final float ring = dpf2(3) * (1f - fillC);
                ringRect.set(photoRect);
                ringRect.inset(-ring, -ring);
            } else {
                // no avatar in the chat's header (Saved Messages): it rises from just above the name
                final float size = Math.max(0.01f, avatar.width() * fill);
                final float cx = nameX + (avatar.centerX() - nameTo.centerX()) * fill;
                final float cy = nameY + mix(-(nameFrom.height() * 0.5f + dpf2(4)), avatar.centerY() - nameTo.centerY(), fill);
                photoRect.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f);
                ringRect.setEmpty();
            }
            photoRadius = photoRect.width() / 2f;
            if (photoPath) {
                mix(photoRect, expandedPhoto, growth, photoRect);
                photoRadius = photoRect.width() / 2f * (1f - expand);
                ringRect.setEmpty();
            }
        }
        companionContent = 1f - smooth(ramp(fill, 0f, 0.3f));
        glass = 1f - smooth(ramp(fill, 0.75f, 0.97f));
        tint = 0.55f * fillC;
    }

    private void apply(float time) {
        frame(time, wobble(time));
        // the card draws in its own coordinates
        cardRect.offset(-card.getLeft(), -card.getTop());
        card.invalidateOutline();
        backdrop.setColor(ColorUtils.blendARGB(host.glassColor(), ColorUtils.setAlphaComponent(host.profileColor(), 255), Math.min(1f, tint / 0.55f)));
        host.setBackgroundAlpha(phase(time, 0.06f, 0.45f, 0.30f, 0.85f));

        final float ink = phase(time, 0.10f, 0.45f, 0.30f, 0.80f);
        if (chatBar != null) chatBar.setAlpha(Math.max(1f - ink, poseFade()));
        final float list = opening ? smooth(ramp(time, 0.45f, 0.9f)) : 1f - smooth(ramp(1f - time, 0f, 0.25f));
        final float buttons = opening ? smooth(ramp(time, 0.5f, 0.92f)) : 1f - smooth(ramp(1f - time, 0f, 0.3f));
        final float bar = phase(time, 0.25f, 0.60f, 0f, 0.14f);
        final float pattern = smooth(ramp(time, 0.6f, 1f));
        final float tail = photoPath ? smooth(ramp(Math.min(Math.max(time, 0f), 1f), 0.75f, 1f)) : list;
        // (the photo's blurred lower part does not fly with it here, so it comes once the photo is nearly in place)
        // the page stands as far below its place as the status does from its own, overshoot included
        final float pageY = statusTo.isEmpty() ? nameY - nameTo.centerY() : statusY - statusTo.centerY();
        for (int i = 0; i < views.size(); i++) {
            float alpha = list;
            float y = 0f;
            switch (parts.get(i)) {
                case PART_BACKGROUND: alpha = phase(time, 0.06f, 0.45f, 0.30f, 0.85f); break;
                case PART_PAGE: y = pageY; break;
                case PART_BAR: alpha = bar; break;
                case PART_PATTERN: alpha = pattern; break;
                case PART_BUTTONS: alpha = buttons; y = pageY + dpf2(14) * (1f - buttons); break;
                case PART_FLYING: alpha = 0f; break;
                case PART_AVATAR: alpha = photoShown ? 0f : list; break;
                case PART_PHOTO_TAIL: alpha = tail; break;
            }
            setPartAlpha(i, alpha);
            if (parts.get(i) == PART_PAGE || parts.get(i) == PART_BUTTONS) {
                views.get(i).setTranslationY(translations.get(i) + y);
            }
        }
        applyPose();
        flight.invalidateSelf();
    }

    // ---- what flies above the card: the real views, drawn at their size, so the letters stay sharp

    private final ColorDrawable backdrop = new ColorDrawable();

    private final Drawable flight = new Drawable() {
        private final Path clip = new Path();
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);

        @Override
        public void draw(@NonNull Canvas canvas) {
            if (!flying) return;
            canvas.save();
            final float s = poseScale();
            canvas.translate(anchorX + poseX * poseWeight, anchorY + poseY * poseWeight);
            canvas.scale(s, s);
            canvas.translate(-anchorX, -anchorY);

            if (photoShown) {
                if (!ringRect.isEmpty() && glass > 0f && ringRect.width() > photoRect.width()) {
                    final int color = ColorUtils.blendARGB(host.glassColor(), ColorUtils.setAlphaComponent(host.profileColor(), 255), Math.min(1f, tint / 0.55f));
                    ring.setColor(color);
                    ring.setAlpha((int) (((color >>> 24) & 0xFF) * glass));
                    canvas.drawOval(ringRect, ring);
                }
                canvas.save();
                clip.rewind();
                clip.addRoundRect(photoRect, photoRadius, photoRadius, Path.Direction.CW);
                canvas.clipPath(clip);
                drawFilling(canvas, host.photoView(), 1f);
                if (hasCompanion) drawFilling(canvas, chatAvatar, companionContent);
                canvas.restore();
            }

            drawLabel(canvas, nameFrom, nameTo, nameX, nameY, chatTitle == null ? null : chatTitle.getTitleTextView(), true);
            drawLabel(canvas, statusFrom, statusTo, statusX, statusY, chatTitle == null ? null : chatTitle.getSubtitleTextView(), false);
            canvas.restore();
        }

        private void drawFilling(Canvas canvas, View view, float alpha) {
            if (view == null || alpha <= 0f || view.getWidth() <= 0) return;
            canvas.save();
            canvas.translate(photoRect.left, photoRect.top);
            if (alpha < 1f) canvas.saveLayerAlpha(0, 0, photoRect.width(), photoRect.height(), (int) (255 * alpha));
            final float scale = photoRect.width() / view.getWidth();
            canvas.translate((photoRect.width() - view.getWidth() * scale) / 2f, view != chatAvatar && photoPath ? 0f : (photoRect.height() - view.getHeight() * scale) / 2f);
            canvas.scale(scale, scale);
            view.draw(canvas);
            if (alpha < 1f) canvas.restore();
            canvas.restore();
        }

        private void drawLabel(Canvas canvas, RectF from, RectF to, float x, float y, View source, boolean name) {
            final boolean hasSource = source != null && source.getWidth() > 0 && source.getVisibility() == View.VISIBLE;
            // to a common width, so the two layouts read as one text
            final float w1 = from.width(), w2 = to.width();
            float scale1 = 1f, scale2 = 1f;
            if (w1 >= 1f && w2 >= 1f) {
                final float common = mix(w1, w2, labelT);
                scale1 = common / w1;
                scale2 = common / w2;
            }
            if (hasSource && sourceAlpha > 0f && toStage(source, matrix)) {
                final int count = beginLabel(canvas, from, x, y, scale1 * groupScale, sourceAlpha);
                canvas.concat(matrix);
                source.draw(canvas);
                canvas.restoreToCount(count);
            }
            if (!to.isEmpty() && destinationAlpha > 0f) {
                final View view = name ? host.labelsParent() : host.statusView();
                if (view == null || !toStage(view, matrix)) return;
                final int count = beginLabel(canvas, to, x, y, scale2 * groupScale, destinationAlpha);
                canvas.concat(matrix);
                if (name) {
                    host.drawName(canvas);
                } else {
                    view.draw(canvas);
                }
                canvas.restoreToCount(count);
            }
        }

        private int beginLabel(Canvas canvas, RectF rest, float x, float y, float scale, float alpha) {
            final int count = canvas.save();
            canvas.translate(x, y);
            canvas.scale(scale, scale);
            canvas.translate(-rest.centerX(), -rest.centerY());
            {
                // always a layer: a long name's fading edge erases what is under it. Room for the icons beside the text
                canvas.saveLayerAlpha(rest.left - dp(48), rest.top - dp(12), rest.right + dp(72), rest.bottom + dp(12), (int) (255 * Math.max(0f, alpha)));
            }
            return count;
        }

        @Override
        public void setAlpha(int alpha) {}

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {}

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    };
}
