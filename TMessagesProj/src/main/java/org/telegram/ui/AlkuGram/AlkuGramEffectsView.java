/*
 * AlkuGram for Android: the effects plugins draw over the whole interface (iOS AlkuGramSnowOverlay's flow, screen
 * filter and particles views): alkugram_ui.set_flow / set_screen_filter / set_particles and JavaScript's
 * AlkuGram.ui.setFlow / setFilter / setParticles. A view over the window that takes no touches; it is hidden while
 * nothing is on, stops while the app is in the background, slows down with the festive power levels, and, with a
 * particle area set, polls which screen is open as the snow does. Settings: AlkuGramUIEffects.
 */

package org.telegram.ui.AlkuGram;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import org.telegram.messenger.AlkuGramFestive;
import org.telegram.messenger.AlkuGramUIEffects;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.LaunchActivity;

import java.util.ArrayList;
import java.util.Random;

@SuppressLint("ViewConstructor")
public class AlkuGramEffectsView extends View {

    private static final Random random = new Random();
    private static final long REDUCED_FRAME_MS = 50;

    private static float rnd(float from, float to) {
        return from + random.nextFloat() * (to - from);
    }

    private static final class Particle {
        float x, y, size, speed, swayAmp, swayFreq, phase, angle, spin, alpha, flutter;
        int sprite;
    }

    private static AlkuGramEffectsView current;
    private static boolean appActive = true;
    private static final Runnable LISTENER = () -> {
        if (current != null) {
            current.update();
        }
    };

    /** Puts the effects over the window of the app's main activity, below the snow; harmless to call again. */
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
        current = new AlkuGramEffectsView(activity);
        group.addView(current, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    public static void setAppActive(boolean active) {
        appActive = active;
        if (current != null) {
            current.update();
        }
    }

    private final AlkuGramFlowDrawer flowDrawer = new AlkuGramFlowDrawer();
    private final ArrayList<Particle> particles = new ArrayList<>();
    private final ArrayList<Bitmap> sprites = new ArrayList<>();
    private String spriteKey;
    private String particleKey;
    private float lastWidth, lastHeight;
    private final Paint spritePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint tintPaint = new Paint();
    private final Paint vignettePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grainPaint = new Paint();
    private final RectF rect = new RectF();
    private final Matrix matrix = new Matrix();
    private static Bitmap grainBitmap;
    private final Runnable areaPoll = this::update;
    private final Runnable powerPoll = this::invalidate;

    private boolean flowVisible, particlesVisible, filterVisible;
    private long lastFrame;
    private float elapsed;
    private int powerLevel = AlkuGramFestive.POWER_FULL;

    private AlkuGramEffectsView(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setWillNotDraw(false);
        AlkuGramUIEffects.addListener(LISTENER);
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
        final AlkuGramUIEffects.Particles p = AlkuGramUIEffects.particles();
        boolean particlesOn = p.enabled && appActive;
        removeCallbacks(areaPoll);
        if (particlesOn && p.area != 0) {
            final int screen = currentScreen();
            particlesOn = p.area == 1 ? screen == 1 : (screen == 1 || screen == 2);
        }
        if (p.enabled && p.area != 0 && appActive) {
            postDelayed(areaPoll, 250);
        }
        final String key = p.spriteKey();
        if (!key.equals(spriteKey)) {
            spriteKey = key;
            makeSprites(p);
            particles.clear();
        }
        final String pKey = p.count + "|" + p.rises;
        if (!pKey.equals(particleKey)) {
            particleKey = pKey;
            particles.clear();
        }
        particlesVisible = particlesOn;
        flowVisible = AlkuGramUIEffects.flow().isActive() && appActive;
        filterVisible = AlkuGramUIEffects.filter().isActive();
        final boolean visible = particlesVisible || flowVisible || filterVisible;
        if (!visible) {
            lastFrame = 0;
        }
        if ((getVisibility() == VISIBLE) != visible) {
            setVisibility(visible ? VISIBLE : GONE);
        }
        if (visible) {
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final boolean animating = flowVisible || particlesVisible;
        final int power = AlkuGramFestive.powerLevel();
        final long now = System.nanoTime();
        float dt = lastFrame == 0 || power == AlkuGramFestive.POWER_PAUSED ? 0f : (now - lastFrame) / 1e9f;
        lastFrame = power == AlkuGramFestive.POWER_PAUSED || !animating ? 0 : now;
        dt = Math.max(0f, Math.min(0.05f, dt));
        elapsed += dt;
        if (power != powerLevel) {
            powerLevel = power;
            particles.clear();
        }
        final float density = AndroidUtilities.density;
        final float width = getWidth() / density;
        final float height = getHeight() / density;
        canvas.save();
        canvas.scale(density, density);
        if (flowVisible) {
            final AlkuGramUIEffects.Flow flow = AlkuGramUIEffects.flow();
            flowDrawer.draw(canvas, width, height, elapsed, flow.colors, flow.speed, flow.alpha);
        }
        if (filterVisible) {
            drawFilter(canvas, width, height);
        }
        if (particlesVisible) {
            stepParticles(canvas, width, height, dt);
        }
        canvas.restore();
        if (!animating) {
            return;
        }
        if (power == AlkuGramFestive.POWER_FULL) {
            postInvalidateOnAnimation();
        } else if (power == AlkuGramFestive.POWER_REDUCED) {
            postInvalidateDelayed(REDUCED_FRAME_MS);
        } else {
            // Hot phone: everything stands still; look again once it may have cooled down.
            removeCallbacks(powerPoll);
            postDelayed(powerPoll, 2100);
        }
    }

    // region Screen filter

    private void drawFilter(Canvas canvas, float width, float height) {
        final AlkuGramUIEffects.Filter filter = AlkuGramUIEffects.filter();
        if (filter.tint != null && filter.tintAlpha > 0.001f) {
            final int tint = filter.tint;
            tintPaint.setColor(Color.argb((int) (255 * Math.min(0.8f, filter.tintAlpha) * Color.alpha(tint) / 255f), Color.red(tint), Color.green(tint), Color.blue(tint)));
            canvas.drawRect(0, 0, width, height, tintPaint);
        }
        if (filter.vignette > 0.001f) {
            // iOS: a radial gradient from the centre (0.5) to 1.15 in unit coordinates, i.e. 0.65 of the width and the
            // height: clear until 0.55 of the way, then up to 0.75 black.
            final float radius = 0.65f;
            vignettePaint.setShader(new RadialGradient(0, 0, 1f,
                new int[]{0, 0, Color.argb((int) (255 * 0.75f * filter.vignette), 0, 0, 0)},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            matrix.reset();
            matrix.setScale(width * radius, height * radius);
            matrix.postTranslate(width / 2f, height / 2f);
            vignettePaint.getShader().setLocalMatrix(matrix);
            canvas.drawRect(0, 0, width, height, vignettePaint);
        }
        if (filter.grain > 0.001f) {
            if (grainBitmap == null) {
                grainBitmap = makeGrain();
            }
            if (grainPaint.getShader() == null) {
                grainPaint.setShader(new BitmapShader(grainBitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
            }
            grainPaint.setAlpha((int) (255 * 0.35f * filter.grain));
            canvas.drawRect(0, 0, width, height, grainPaint);
        }
    }

    private static Bitmap makeGrain() {
        final int side = 256;
        final int[] pixels = new int[side * side];
        for (int i = 0; i < pixels.length; i++) {
            final int v = random.nextInt(256);
            final int a = random.nextInt(121);
            pixels[i] = Color.argb(a, v, v, v);
        }
        return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888);
    }

    // endregion

    // region Particles (iOS AlkuGramParticlesView)

    private Particle makeParticle(float width, float height, boolean anywhere) {
        final AlkuGramUIEffects.Particles s = AlkuGramUIEffects.particles();
        final Particle p = new Particle();
        final float depth = random.nextFloat();
        final float base;
        switch (s.kind) {
            case "confetti":
            case "snow":
            case "sparkles":
                base = 9f;
                break;
            case "bubbles":
                base = 16f;
                break;
            case "emoji":
                base = 22f;
                break;
            default:
                base = 18f;
                break;
        }
        p.size = base * (0.6f + 0.8f * depth) * s.size;
        p.speed = (34f + 70f * depth) * s.speed;
        p.swayAmp = rnd(6f, 22f);
        p.swayFreq = rnd(0.6f, 1.6f);
        p.phase = rnd(0f, (float) (Math.PI * 2));
        p.angle = rnd(0f, (float) (Math.PI * 2));
        p.spin = s.spins ? rnd(-2.2f, 2.2f) : 0f;
        p.alpha = (0.55f + 0.45f * depth) * s.opacity;
        p.sprite = sprites.isEmpty() ? 0 : random.nextInt(sprites.size());
        p.flutter = rnd(2f, 6f);
        p.x = rnd(-20f, width + 20f);
        if (anywhere) {
            p.y = rnd(0f, Math.max(1f, height));
        } else {
            p.y = s.rises ? height + rnd(10f, 40f) : -rnd(10f, 40f);
        }
        return p;
    }

    private void stepParticles(Canvas canvas, float width, float height, float dt) {
        if (width <= 10f || height <= 10f || sprites.isEmpty()) {
            return;
        }
        final AlkuGramUIEffects.Particles s = AlkuGramUIEffects.particles();
        final int target = Math.round(Math.max(0, Math.min(200, s.count)) * AlkuGramFestive.particleFactor(powerLevel));
        if (particles.isEmpty() || Math.abs(width - lastWidth) > 80f || Math.abs(height - lastHeight) > 80f) {
            particles.clear();
            for (int i = 0; i < target; i++) {
                particles.add(makeParticle(width, height, true));
            }
        }
        lastWidth = width;
        lastHeight = height;
        final float t = elapsed;
        final float gust = s.wind * (0.7f + 0.3f * (float) Math.sin(t * 0.5f));
        final float margin = 44f;
        final float fade = height * 0.08f;
        final boolean twinkles = "sparkles".equals(s.kind) || "stars".equals(s.kind);
        final boolean flutters = "confetti".equals(s.kind) || "leaves".equals(s.kind) || "petals".equals(s.kind);
        for (int i = 0; i < particles.size(); i++) {
            Particle p = particles.get(i);
            final float sway = (float) Math.sin(t * p.swayFreq + p.phase) * p.swayAmp;
            p.y += (s.rises ? -p.speed : p.speed) * dt;
            p.x += (gust + sway * 0.5f) * dt;
            p.angle += p.spin * dt;
            final boolean gone = s.rises ? p.y < -margin : p.y > height + margin;
            if (gone) {
                p = makeParticle(width, height, false);
                particles.set(i, p);
            } else if (p.x > width + margin) {
                p.x = -margin;
            } else if (p.x < -margin) {
                p.x = width + margin;
            }
            float edge = 1f;
            if (p.y < fade) {
                edge = Math.max(0f, p.y / fade);
            } else if (p.y > height - fade) {
                edge = Math.max(0f, (height - p.y) / fade);
            }
            float alpha = p.alpha * edge;
            if (twinkles) {
                alpha *= 0.65f + 0.35f * (float) Math.sin(t * 3f + p.phase);
            }
            if (alpha <= 0.01f) {
                continue;
            }
            final Bitmap sprite = sprites.get(Math.min(p.sprite, sprites.size() - 1));
            final float aspect = sprite.getWidth() / (float) Math.max(1, sprite.getHeight());
            final float w = p.size * aspect;
            final float h = p.size;
            canvas.save();
            canvas.translate(p.x, p.y);
            canvas.rotate((float) Math.toDegrees(p.angle));
            if (flutters) {
                canvas.scale(1f, Math.max(0.15f, Math.abs((float) Math.cos(t * p.flutter + p.phase))));
            }
            rect.set(-w / 2f, -h / 2f, w / 2f, h / 2f);
            spritePaint.setAlpha((int) (255 * Math.min(1f, alpha)));
            canvas.drawBitmap(sprite, null, rect, spritePaint);
            canvas.restore();
        }
    }

    private static int[] defaultColors(String kind) {
        switch (kind) {
            case "hearts":
                return new int[]{Color.rgb(255, 82, 120), Color.rgb(255, 130, 170), Color.rgb(235, 50, 80)};
            case "stars":
            case "sparkles":
                return new int[]{Color.rgb(255, 222, 120), Color.rgb(255, 245, 200)};
            case "confetti":
                return new int[]{Color.rgb(255, 92, 92), Color.rgb(255, 200, 60), Color.rgb(80, 210, 140), Color.rgb(90, 170, 255), Color.rgb(200, 120, 255)};
            case "leaves":
                return new int[]{Color.rgb(230, 120, 40), Color.rgb(205, 70, 40), Color.rgb(240, 180, 50), Color.rgb(160, 110, 50)};
            case "petals":
                return new int[]{Color.rgb(255, 190, 210), Color.rgb(255, 160, 190), Color.rgb(255, 220, 230)};
            case "bubbles":
                return new int[]{Color.rgb(180, 225, 255)};
            default:
                return new int[]{Color.WHITE};
        }
    }

    private interface SpritePainter {
        void paint(Canvas c, float w, float h, Paint paint);
    }

    /** A sprite of {@code w × h} points, drawn at twice the screen density for sharp edges when scaled up. */
    private static Bitmap render(float w, float h, SpritePainter painter) {
        final float scale = AndroidUtilities.density * 2f;
        final Bitmap bitmap = Bitmap.createBitmap(Math.max(1, (int) Math.ceil(w * scale)), Math.max(1, (int) Math.ceil(h * scale)), Bitmap.Config.ARGB_8888);
        final Canvas c = new Canvas(bitmap);
        c.scale(scale, scale);
        painter.paint(c, w, h, new Paint(Paint.ANTI_ALIAS_FLAG));
        return bitmap;
    }

    private static int withAlpha(int color, float alpha) {
        return Color.argb((int) (Color.alpha(color) * alpha), Color.red(color), Color.green(color), Color.blue(color));
    }

    private void makeSprites(AlkuGramUIEffects.Particles s) {
        for (Bitmap b : sprites) {
            b.recycle();
        }
        sprites.clear();
        if (!s.enabled) {
            return;
        }
        if ("emoji".equals(s.kind)) {
            final ArrayList<String> characters = new ArrayList<>(s.emoji);
            if (characters.isEmpty()) {
                characters.add("✨");
            }
            final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            textPaint.setTextSize(44f);
            for (int i = 0; i < Math.min(12, characters.size()); i++) {
                final String text = characters.get(i);
                final float tw = textPaint.measureText(text);
                final Paint.FontMetrics fm = textPaint.getFontMetrics();
                final float th = fm.descent - fm.ascent;
                final float side = (float) Math.ceil(Math.max(Math.max(tw, th), 10f));
                sprites.add(render(side, side, (c, w, h, paint) -> c.drawText(text, (w - tw) / 2f, (h - th) / 2f - fm.ascent, textPaint)));
            }
            return;
        }
        final int[] colors = s.colors.length == 0 ? defaultColors(s.kind) : s.colors;
        for (int i = 0; i < Math.min(8, colors.length); i++) {
            final int color = colors[i];
            switch (s.kind) {
                case "hearts":
                    sprites.add(render(48f, 44f, (c, w, h, paint) -> {
                        final Path path = new Path();
                        path.moveTo(w * 0.5f, h * 0.95f);
                        path.cubicTo(w * 0.18f, h * 0.75f, w * 0.02f, h * 0.55f, w * 0.02f, h * 0.32f);
                        final float r = w * 0.245f;
                        path.arcTo(new RectF(w * 0.26f - r, h * 0.28f - r, w * 0.26f + r, h * 0.28f + r), 180f, 180f, false);
                        path.arcTo(new RectF(w * 0.74f - r, h * 0.28f - r, w * 0.74f + r, h * 0.28f + r), 180f, 180f, false);
                        path.cubicTo(w * 0.98f, h * 0.55f, w * 0.82f, h * 0.75f, w * 0.5f, h * 0.95f);
                        path.close();
                        paint.setColor(color);
                        c.drawPath(path, paint);
                    }));
                    break;
                case "stars":
                    sprites.add(render(48f, 48f, (c, w, h, paint) -> {
                        final Path path = new Path();
                        final float cx = w * 0.5f, cy = h * 0.52f, outer = w * 0.48f, inner = outer * 0.45f;
                        for (int k = 0; k < 10; k++) {
                            final float r = k % 2 == 0 ? outer : inner;
                            final double a = -Math.PI / 2 + k * Math.PI / 5;
                            final float x = cx + (float) Math.cos(a) * r, y = cy + (float) Math.sin(a) * r;
                            if (k == 0) {
                                path.moveTo(x, y);
                            } else {
                                path.lineTo(x, y);
                            }
                        }
                        path.close();
                        paint.setColor(color);
                        c.drawPath(path, paint);
                    }));
                    break;
                case "sparkles":
                    sprites.add(render(40f, 40f, (c, w, h, paint) -> {
                        final float m = w * 0.5f;
                        final Path path = new Path();
                        path.moveTo(m, 0);
                        path.quadTo(m, m, w, m);
                        path.quadTo(m, m, m, h);
                        path.quadTo(m, m, 0, m);
                        path.quadTo(m, m, m, 0);
                        path.close();
                        paint.setColor(color);
                        c.drawPath(path, paint);
                    }));
                    break;
                case "confetti":
                    sprites.add(render(24f, 12f, (c, w, h, paint) -> {
                        paint.setColor(color);
                        c.drawRoundRect(new RectF(0, 0, w, h), 2f, 2f, paint);
                    }));
                    break;
                case "leaves":
                    sprites.add(render(44f, 30f, (c, w, h, paint) -> {
                        final Path path = new Path();
                        path.moveTo(0, h * 0.5f);
                        path.quadTo(w * 0.5f, -h * 0.35f, w, h * 0.5f);
                        path.quadTo(w * 0.5f, h * 1.35f, 0, h * 0.5f);
                        path.close();
                        paint.setColor(color);
                        c.drawPath(path, paint);
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeWidth(1.2f);
                        paint.setColor(Color.argb((int) (255 * 0.18f), 0, 0, 0));
                        c.drawLine(2f, h * 0.5f, w - 2f, h * 0.5f, paint);
                    }));
                    break;
                case "petals":
                    sprites.add(render(34f, 26f, (c, w, h, paint) -> {
                        paint.setColor(color);
                        c.drawOval(new RectF(0, 0, w, h), paint);
                        paint.setColor(Color.argb((int) (255 * 0.35f), 255, 255, 255));
                        c.drawOval(new RectF(w * 0.2f, h * 0.15f, w * 0.55f, h * 0.45f), paint);
                    }));
                    break;
                case "bubbles":
                    sprites.add(render(48f, 48f, (c, w, h, paint) -> {
                        final RectF r = new RectF(2f, 2f, w - 2f, h - 2f);
                        paint.setColor(withAlpha(color, 0.18f));
                        c.drawOval(r, paint);
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeWidth(2f);
                        paint.setColor(withAlpha(color, 0.85f));
                        c.drawOval(r, paint);
                        paint.setStyle(Paint.Style.FILL);
                        paint.setColor(Color.argb((int) (255 * 0.75f), 255, 255, 255));
                        c.drawOval(new RectF(w * 0.26f, h * 0.2f, w * 0.46f, h * 0.34f), paint);
                    }));
                    break;
                default:
                    // "snow": a soft dot.
                    sprites.add(render(32f, 32f, (c, w, h, paint) -> {
                        paint.setShader(new RadialGradient(w / 2f, h / 2f, w / 2f, new int[]{color, color, withAlpha(color, 0f)}, new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
                        c.drawCircle(w / 2f, h / 2f, w / 2f, paint);
                    }));
                    break;
            }
        }
    }

    // endregion
}
