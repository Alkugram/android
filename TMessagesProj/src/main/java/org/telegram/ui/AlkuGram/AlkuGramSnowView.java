/*
 * AlkuGram for Android: the NewYear Interface plugin's falling snow (iOS AlkuGramSnowView + AlkuGramSnowOverlay), a
 * view over the whole window that takes no touches. Three depth layers, sway, gusting wind, fade at the top and bottom
 * edges, twinkling crystals; it stops while the app is in the background or the plugin is off, and, with the area
 * limited, polls which screen is open as the plugin does.
 */

package org.telegram.ui.AlkuGram;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import org.telegram.messenger.AlkuGramFestive;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.LaunchActivity;

import java.util.ArrayList;
import java.util.Random;

@SuppressLint("ViewConstructor")
public class AlkuGramSnowView extends View {

    private static final Random random = new Random();

    private static float rnd(float from, float to) {
        return from + random.nextFloat() * (to - from);
    }

    private static final class Flake {
        float x, y, radius, speedY, swayAmp, swayFreq, phase, phase2, alpha, angle, spin, twinklePhase, twinkleSpeed;
        int layer, variant;
        boolean isCrystal;

        Flake(float width, float height) {
            reset(width, height, true);
        }

        void reset(float width, float height, boolean randomY) {
            final float roll = random.nextFloat();
            if (roll < 0.48f) {
                layer = 0;
                radius = rnd(2.2f, 4.0f);
                speedY = rnd(20f, 36f);
                swayAmp = rnd(5f, 11f);
                swayFreq = rnd(0.6f, 1.2f);
                alpha = 85 + random.nextInt(61);
                isCrystal = false;
            } else if (roll < 0.82f) {
                layer = 1;
                radius = rnd(4.2f, 6.8f);
                speedY = rnd(40f, 66f);
                swayAmp = rnd(10f, 19f);
                swayFreq = rnd(0.8f, 1.55f);
                alpha = 135 + random.nextInt(66);
                isCrystal = random.nextBoolean();
            } else {
                layer = 2;
                radius = rnd(7.5f, 12f);
                speedY = rnd(68f, 102f);
                swayAmp = rnd(15f, 28f);
                swayFreq = rnd(1.0f, 1.8f);
                alpha = 170 + random.nextInt(66);
                isCrystal = true;
            }
            x = rnd(-28f, width + 28f);
            y = randomY ? rnd(0f, Math.max(1f, height)) : rnd(-32f, -6f);
            phase = rnd(0f, (float) (Math.PI * 2));
            phase2 = rnd(0f, (float) (Math.PI * 2));
            angle = rnd(0f, 360f);
            spin = rnd(-38f, 38f);
            twinklePhase = rnd(0f, (float) (Math.PI * 2));
            twinkleSpeed = rnd(1.5f, 3.2f);
            variant = random.nextInt(3);
        }
    }

    private static AlkuGramSnowView current;
    private static final Runnable LISTENER = () -> {
        if (current != null) {
            current.update();
        }
    };
    private static boolean appActive = true;

    /** Puts the snow over the window of the app's main activity; harmless to call again. */
    public static void attach(Activity activity) {
        if (activity == null || activity.getWindow() == null) {
            return;
        }
        final View decor = activity.getWindow().getDecorView();
        if (!(decor instanceof ViewGroup)) {
            return;
        }
        final ViewGroup group = (ViewGroup) decor;
        if (current != null && current.getParent() == group) {
            return;
        }
        if (current != null && current.getParent() instanceof ViewGroup) {
            ((ViewGroup) current.getParent()).removeView(current);
        }
        current = new AlkuGramSnowView(activity);
        group.addView(current, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** The app went to or came back from the background. */
    public static void setAppActive(boolean active) {
        appActive = active;
        if (current != null) {
            current.update();
        }
    }

    private final ArrayList<Flake> flakes = new ArrayList<>();
    private long lastFrame;
    private float elapsed;
    private float lastWidth, lastHeight;
    private boolean running;
    private final RectF rect = new RectF();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Runnable areaPoll = this::update;
    private static final long REDUCED_FRAME_MS = 50;
    private int powerLevel = AlkuGramFestive.POWER_FULL;

    private AlkuGramSnowView(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setWillNotDraw(false);
        AlkuGramFestive.addListener(LISTENER);
        update();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return false;
    }

    /** 0 another screen, 1 a chat, 2 the chat list. */
    private static int currentScreen() {
        final BaseFragment fragment = LaunchActivity.getLastFragmentIncludeMainTabs();
        if (fragment instanceof ChatActivity) {
            return 1;
        }
        if (fragment instanceof DialogsActivity) {
            return 2;
        }
        return 0;
    }

    private void update() {
        final AlkuGramFestive.Settings s = AlkuGramFestive.settings();
        boolean visible = s.showsSnow() && appActive;
        if (visible && s.snowArea != 0) {
            final int screen = currentScreen();
            visible = s.snowArea == 1 ? screen == 1 : (screen == 1 || screen == 2);
        }
        removeCallbacks(areaPoll);
        if (s.showsSnow() && s.snowArea != 0 && appActive) {
            postDelayed(areaPoll, 250);
        }
        if (visible != running) {
            running = visible;
            lastFrame = 0;
            setVisibility(visible ? VISIBLE : GONE);
            if (visible) {
                bringToFront();
                invalidate();
            }
        } else if (visible) {
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!running) {
            return;
        }
        // AlkuGram (iOS AlkuGramFestivePower): hot phone — the flakes stand still; battery saver — ~20 fps, half of them.
        final int power = AlkuGramFestive.powerLevel();
        final long now = System.nanoTime();
        float dt = lastFrame == 0 || power == AlkuGramFestive.POWER_PAUSED ? 0f : (now - lastFrame) / 1e9f;
        lastFrame = power == AlkuGramFestive.POWER_PAUSED ? 0 : now;
        dt = Math.max(0f, Math.min(0.07f, dt));
        elapsed += dt;
        powerLevel = power;
        final float density = AndroidUtilities.density;
        canvas.save();
        canvas.scale(density, density);
        step(canvas, getWidth() / density, getHeight() / density, dt);
        canvas.restore();
        if (power == AlkuGramFestive.POWER_FULL) {
            postInvalidateOnAnimation();
        } else if (power == AlkuGramFestive.POWER_REDUCED) {
            postInvalidateDelayed(REDUCED_FRAME_MS);
        }
        // Paused: no next frame; AlkuGramFestive wakes the view (update) once the phone cools down.
    }

    private void syncFlakes(float width, float height) {
        final AlkuGramFestive.Settings s = AlkuGramFestive.settings();
        final int target = Math.max(1, Math.round(AlkuGramFestive.DENSITY_COUNTS[AlkuGramFestive.clampIndex(AlkuGramFestive.DENSITY_COUNTS.length, s.density)] * AlkuGramFestive.particleFactor(powerLevel)));
        if (flakes.isEmpty() || Math.abs(width - lastWidth) > 80f || Math.abs(height - lastHeight) > 80f) {
            flakes.clear();
            for (int i = 0; i < target; i++) {
                flakes.add(new Flake(width, height));
            }
        } else {
            while (flakes.size() < target) {
                flakes.add(new Flake(width, height));
            }
            while (flakes.size() > target) {
                flakes.remove(flakes.size() - 1);
            }
        }
        lastWidth = width;
        lastHeight = height;
    }

    private void step(Canvas canvas, float width, float height, float dt) {
        if (width <= 10f || height <= 10f) {
            return;
        }
        syncFlakes(width, height);
        final AlkuGramFestive.Settings s = AlkuGramFestive.settings();
        final int styleIndex = s.snowStyle;
        final float sizeMul = AlkuGramFestive.SIZE_MULTIPLIERS[AlkuGramFestive.clampIndex(5, s.snowSize)];
        final float opacityMul = AlkuGramFestive.OPACITY_MULTIPLIERS[AlkuGramFestive.clampIndex(5, s.snowOpacity)];
        final float speedMul = AlkuGramFestive.SPEED_MULTIPLIERS[AlkuGramFestive.clampIndex(3, s.speed)];
        final float windBase = AlkuGramFestive.WIND_STRENGTHS[AlkuGramFestive.clampIndex(3, s.wind)];
        int color = AlkuGramFestive.COLOR_PRESETS[AlkuGramFestive.clampIndex(AlkuGramFestive.COLOR_PRESETS.length, s.snowColor)];
        if (color == 0) {
            color = AlkuGramFestive.isDarkTheme() ? AlkuGramFestive.COLOR_DARK_AUTO : AlkuGramFestive.COLOR_LIGHT_AUTO;
        }
        final float t = elapsed;
        float windGust = 0f;
        if (windBase > 0f) {
            windGust = (float) (windBase * (0.65 + 0.35 * Math.sin(t * 0.45) + 0.15 * Math.sin(t * 1.15)));
        }
        final float topFade = height * 0.07f;
        final float bottomFadeStart = height * 0.88f;
        final float bottomFadeLength = Math.max(1f, height - bottomFadeStart);
        final float margin = 30f;
        final boolean hasCrystals = styleIndex == 1 || styleIndex == 2;

        final AlkuGramFestiveSprites sprites = AlkuGramFestiveSprites.get();
        paint.setColorFilter(sprites.tint(color).getColorFilter());

        for (int i = 0; i < flakes.size(); i++) {
            final Flake f = flakes.get(i);
            final float layerWind = windGust * (0.42f + 0.34f * f.layer);
            final float sway = (float) ((Math.sin(t * f.swayFreq + f.phase) + 0.42 * Math.sin(t * f.swayFreq * 1.7 + f.phase2)) * f.swayAmp);
            f.y += f.speedY * speedMul * dt;
            f.x += (layerWind + sway * 0.45f) * dt;
            if (hasCrystals) {
                f.angle = (f.angle + f.spin * dt) % 60f;
            }
            if (f.y > height + margin) {
                f.reset(width, height, false);
            } else if (f.x > width + margin) {
                f.x = -margin;
            } else if (f.x < -margin) {
                f.x = width + margin;
            }

            float edgeFactor = 1f;
            if (f.y < topFade) {
                edgeFactor = f.y > 0f ? f.y / topFade : 0f;
            } else if (f.y > bottomFadeStart) {
                edgeFactor = Math.max(0f, 1f - (f.y - bottomFadeStart) / bottomFadeLength);
            }
            float alpha = f.alpha * edgeFactor * opacityMul;
            if (f.layer > 0) {
                alpha *= (float) (0.86 + 0.14 * Math.sin(t * f.twinkleSpeed + f.twinklePhase));
            }
            alpha = Math.min(255f, alpha);
            if (alpha <= 3f) {
                continue;
            }

            final boolean drawCrystal = hasCrystals && ((styleIndex == 1 && f.layer >= 1) || (styleIndex == 2 && f.isCrystal));
            final Bitmap image;
            final float radius;
            if (drawCrystal) {
                radius = f.radius * 1.35f * sizeMul;
                image = sprites.crystals[f.variant];
            } else if (styleIndex == 0 && f.layer >= 1) {
                radius = f.radius * 1.25f * sizeMul;
                image = sprites.bokeh;
            } else {
                radius = f.radius * 0.95f * sizeMul;
                image = sprites.grain;
            }
            paint.setAlpha((int) alpha);
            rect.set(f.x - radius, f.y - radius, f.x + radius, f.y + radius);
            if (drawCrystal) {
                canvas.save();
                canvas.rotate(f.angle, f.x, f.y);
                canvas.drawBitmap(image, null, rect, paint);
                canvas.restore();
            } else {
                canvas.drawBitmap(image, null, rect, paint);
            }
        }
    }
}
