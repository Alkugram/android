/*
 * AlkuGram for Android: the NewYear Interface decorations (iOS AlkuGramFestiveDecorationView) over a rounded shape: a
 * frost rim, a puffy snow cap, a garland with bulbs, icicles and twinkling sparkles, depending on the style; and a
 * frost ring with a snow crescent and bulbs around a profile avatar. Drawn in dp as on iOS (points), baked into a
 * bitmap per shape and style; the sparkles twinkle on top. The drawing reaches outside the shape (the cap above, the
 * icicles below).
 */

package org.telegram.ui.AlkuGram;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import org.telegram.messenger.AlkuGramFestive;
import org.telegram.messenger.AndroidUtilities;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

public final class AlkuGramFestiveDecor {

    private static final float PAD_X = 10f;
    private static final float PAD_TOP = 10f;
    private static final float PAD_BOTTOM = 14f;

    private static final class Sparkle {
        final float x, y, size, baseAlpha;

        Sparkle(float x, float y, float size, float baseAlpha) {
            this.x = x;
            this.y = y;
            this.size = size;
            this.baseAlpha = baseAlpha;
        }
    }

    private static final class Rendered {
        final Bitmap bitmap;
        final ArrayList<Sparkle> sparkles;

        Rendered(Bitmap bitmap, ArrayList<Sparkle> sparkles) {
            this.bitmap = bitmap;
            this.sparkles = sparkles;
        }
    }

    private static final LinkedHashMap<String, Rendered> cache = new LinkedHashMap<String, Rendered>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Rendered> eldest) {
            // Not recycled: a display list recorded earlier may still draw it.
            return size() > 48;
        }
    };

    private static final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final RectF rect = new RectF();

    /**
     * Draws the decoration of a glass shape of {@code role} at ({@code left}, {@code top}, w, h) in pixels.
     *
     * @param cornerRadius in pixels, negative for a capsule (half the height)
     */
    public static void draw(View host, Canvas canvas, int role, float left, float top, float width, float height, float cornerRadius, float alpha) {
        if (!AlkuGramFestive.isActive(role) || alpha <= 0.02f) {
            return;
        }
        final float density = AndroidUtilities.density;
        final float w = width / density;
        final float h = height / density;
        if (w < 16f || h < 16f) {
            return;
        }
        AlkuGramFestive.registerHost(host);
        final AlkuGramFestive.Settings s = AlkuGramFestive.settings();
        final boolean drawSparkles;
        switch (role) {
            case AlkuGramFestive.ROLE_NAVBAR:
                drawSparkles = s.decorStyle == 3;
                break;
            case AlkuGramFestive.ROLE_AVATAR:
                drawSparkles = s.decorStyle == 3;
                break;
            default:
                drawSparkles = s.decorStyle == 3 || s.activeGlow;
                break;
        }
        final int style = Math.max(0, Math.min(3, s.decorStyle));
        final int palette = Math.max(0, Math.min(2, s.garlandPalette));
        final boolean dark = AlkuGramFestive.isDarkTheme();
        final float radius = cornerRadius < 0 ? -1f : cornerRadius / density;
        final String key = role + ":" + Math.round(w * 2) + "x" + Math.round(h * 2) + ":" + (radius < 0 ? -1 : Math.round(radius * 2)) + ":" + dark + ":" + style + ":" + palette + ":" + drawSparkles;
        Rendered rendered = cache.get(key);
        if (rendered == null) {
            rendered = render(role, w, h, radius, dark, style, AlkuGramFestive.GARLAND_PALETTES[palette], drawSparkles, density);
            cache.put(key, rendered);
        }
        canvas.save();
        canvas.translate(left, top);
        canvas.scale(density, density);
        rect.set(-PAD_X, -PAD_TOP, w + PAD_X, h + PAD_BOTTOM);
        bitmapPaint.setAlpha((int) (255 * Math.min(1f, alpha)));
        canvas.drawBitmap(rendered.bitmap, null, rect, bitmapPaint);
        if (!rendered.sparkles.isEmpty()) {
            // The plugin's twinkle: 0.35 + 0.65 * (0.5 + 0.5 * sin(t * 2.5 + i * 2.1)).
            final AlkuGramFestiveSprites sprites = AlkuGramFestiveSprites.get();
            final Paint paint = sprites.tint(0xFFDCF4FF);
            final double t = SystemClock.elapsedRealtime() / 1000.0;
            for (int i = 0; i < rendered.sparkles.size(); i++) {
                final Sparkle sp = rendered.sparkles.get(i);
                final double twinkle = 0.35 + 0.65 * (0.5 + 0.5 * Math.sin(t * 2.5 + i * 2.1));
                final float half = sp.size * 1.19f;
                rect.set(sp.x - half, sp.y - half, sp.x + half, sp.y + half);
                paint.setAlpha((int) (255 * Math.min(1f, alpha) * sp.baseAlpha * twinkle));
                canvas.drawBitmap(sprites.sparkle, null, rect, paint);
            }
            // AlkuGram (iOS AlkuGramFestivePower): slower twinkle on battery saver, none while the phone is hot.
            final int power = AlkuGramFestive.powerLevel();
            if (host != null && power != AlkuGramFestive.POWER_PAUSED) {
                // One pending redraw per host: every pill of a bar draws here, and each used to post its own.
                final long now = SystemClock.uptimeMillis();
                final Long last = lastPosted.get(host);
                if (last == null || now - last >= 50) {
                    lastPosted.put(host, now);
                    host.postInvalidateDelayed(power == AlkuGramFestive.POWER_REDUCED ? 200 : 100);
                }
            }
        }
        canvas.restore();
    }

    private static final java.util.WeakHashMap<android.view.View, Long> lastPosted = new java.util.WeakHashMap<>();

    // Drawing

    private static Rendered render(int role, float w, float h, float radius, boolean dark, int style, int[] palette, boolean drawSparkles, float density) {
        final float cw = w + PAD_X * 2;
        final float ch = h + PAD_TOP + PAD_BOTTOM;
        final Bitmap bitmap = Bitmap.createBitmap(Math.max(1, (int) Math.ceil(cw * density)), Math.max(1, (int) Math.ceil(ch * density)), Bitmap.Config.ARGB_8888);
        final Canvas c = new Canvas(bitmap);
        c.scale(density, density);
        c.translate(PAD_X, PAD_TOP);
        final ArrayList<Sparkle> sparkles;
        if (role == AlkuGramFestive.ROLE_AVATAR) {
            sparkles = drawAvatar(c, w, h, style, palette, drawSparkles);
        } else {
            sparkles = drawPill(c, w, h, radius, role == AlkuGramFestive.ROLE_NAVBAR, dark, style, palette, drawSparkles);
        }
        return new Rendered(bitmap, sparkles);
    }

    private static int rgb(int r, int g, int b, int a) {
        return Color.argb(Math.max(0, Math.min(255, a)), r, g, b);
    }

    private static int white(int a) {
        return rgb(255, 255, 255, a);
    }

    private static int withAlpha(int color, int a) {
        return (color & 0xFFFFFF) | (Math.max(0, Math.min(255, a)) << 24);
    }

    private static final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private static void fillGradient(Canvas c, Path path, float from, float to, int[] colors, float[] positions) {
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setShader(new LinearGradient(0, from, 0, to, colors, positions, Shader.TileMode.CLAMP));
        c.drawPath(path, fillPaint);
        fillPaint.setShader(null);
    }

    private static void strokeGradient(Canvas c, Path path, float width, float from, float to, int top, int bottom) {
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(width);
        strokePaint.setStrokeCap(Paint.Cap.BUTT);
        strokePaint.setStrokeJoin(Paint.Join.MITER);
        strokePaint.setShader(new LinearGradient(0, from, 0, to, top, bottom, Shader.TileMode.CLAMP));
        c.drawPath(path, strokePaint);
        strokePaint.setShader(null);
    }

    private static void stroke(Canvas c, Path path, int color, float width) {
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setShader(null);
        strokePaint.setColor(color);
        strokePaint.setStrokeWidth(width);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        c.drawPath(path, strokePaint);
    }

    private static void drawBulbs(Canvas c, Path wire, float[][] bulbs, float auraRadius, int[] palette, float wireWidth) {
        if (wire != null) {
            stroke(c, wire, rgb(62, 92, 118, 120), wireWidth);
        }
        final AlkuGramFestiveSprites sprites = AlkuGramFestiveSprites.get();
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setAlpha(225);
        final RectF r = new RectF();
        for (int i = 0; i < bulbs.length; i++) {
            final Bitmap sprite = sprites.bulb(palette[i % palette.length]);
            r.set(bulbs[i][0] - auraRadius, bulbs[i][1] - auraRadius, bulbs[i][0] + auraRadius, bulbs[i][1] + auraRadius);
            c.drawBitmap(sprite, null, r, paint);
        }
    }

    private static float pillTopY(float x, float width, float radius) {
        if (x < radius) {
            final float dx = radius - x;
            return radius - (float) Math.sqrt(Math.max(0f, radius * radius - dx * dx));
        }
        if (x > width - radius) {
            final float dx = x - (width - radius);
            return radius - (float) Math.sqrt(Math.max(0f, radius * radius - dx * dx));
        }
        return 0f;
    }

    /** `_build_pill_geometry` + `_draw_pill_festive_overlay` of the plugin, with the pill at (0, 0, w, h). */
    private static ArrayList<Sparkle> drawPill(Canvas c, float width, float height, float cornerRadius, boolean isNavbar, boolean isDark, int style, int[] palette, boolean drawSparkles) {
        final float pw = Math.max(10f, width);
        final float ph = Math.max(10f, height);
        final float rad = cornerRadius >= 0 ? Math.max(0f, Math.min(Math.min(pw * 0.5f, ph * 0.5f), cornerRadius)) : Math.min(pw, ph) * 0.5f;
        final boolean isCircle = !isNavbar && cornerRadius < 0 && pw <= ph * 1.28f && pw < 110f;
        final boolean isCompact = !isNavbar && !isCircle && pw < 145f;

        float edgeInset = 0.24f;
        int steps = 40;
        float puffScale = 0.74f;
        float thickScale = 0.74f;
        int bulbCount = 5;
        float gxInset = 0.34f;
        float sag = 1.75f;
        float wireY = 0.75f;
        float bulbY = 1.35f;
        float auraR = 5.4f;
        float[] icicleSpecs;
        float[] icicleLengths;
        float icicleInset = 0.65f;
        float icicleHalfWidth = 1.10f;
        if (isNavbar) {
            edgeInset = 0.22f; steps = 44; puffScale = 1f; thickScale = 1f; bulbCount = 11; gxInset = 0.36f;
            sag = 2.3f; wireY = 0.6f; bulbY = 1.4f; auraR = 7.2f;
            icicleSpecs = new float[]{0.04f, 0.12f, 0.21f, 0.31f, 0.40f, 0.50f, 0.60f, 0.69f, 0.78f, 0.87f, 0.96f};
            icicleLengths = new float[]{4.2f, 6.8f, 3.6f, 7.6f, 4.8f, 8.2f, 4.4f, 7.2f, 3.9f, 6.4f, 4.5f};
            icicleInset = 0.65f; icicleHalfWidth = 1.35f;
        } else if (isCircle) {
            edgeInset = 0.22f; steps = 24; puffScale = 0.50f; thickScale = 0.58f; bulbCount = 3; gxInset = 0.30f;
            sag = 1.0f; wireY = 0.8f; bulbY = 1.25f; auraR = 4.6f;
            icicleSpecs = new float[]{0.28f, 0.50f, 0.72f};
            icicleLengths = new float[]{2.2f, 3.0f, 2.2f};
            icicleInset = 0.62f; icicleHalfWidth = 0.95f;
        } else if (isCompact) {
            edgeInset = 0.24f; steps = 28; puffScale = 0.65f; thickScale = 0.68f;
            bulbCount = Math.max(3, Math.min(5, (int) (pw / 26f))); gxInset = 0.34f;
            sag = 1.45f; wireY = 0.75f; bulbY = 1.3f; auraR = 5.2f;
            icicleSpecs = new float[]{0.14f, 0.38f, 0.62f, 0.86f};
            icicleLengths = new float[]{2.6f, 3.9f, 3.2f, 2.7f};
            icicleInset = 0.60f; icicleHalfWidth = 1.05f;
        } else {
            bulbCount = Math.max(5, Math.min(10, (int) (pw / 36f) + 1));
            final int count = Math.max(5, Math.min(11, (int) (pw / 24f)));
            icicleSpecs = new float[count];
            icicleLengths = new float[count];
            final float[] baseLengths = {2.8f, 4.4f, 3.1f, 4.9f, 3.4f, 4.1f};
            for (int i = 0; i < count; i++) {
                icicleSpecs[i] = (i + 0.5f) / count;
                icicleLengths[i] = baseLengths[i % baseLengths.length];
            }
        }

        final boolean needSnow = style == 0 || style == 1;
        final boolean needWire = style == 0 || style == 2;
        final boolean needIcicles = style == 1;
        final boolean needRim = style == 0 || style == 1 || style == 3;
        final Path pillPath = new Path();
        pillPath.addRoundRect(new RectF(0, 0, pw, ph), rad, rad, Path.Direction.CW);

        // 0. A faint frost wash inside the tab bar.
        if (isNavbar) {
            fillGradient(c, pillPath, 0f, ph * 0.65f, new int[]{rgb(165, 218, 255, isDark ? 30 : 38), rgb(180, 225, 255, 0)}, new float[]{0f, 1f});
        }

        // 1. Frost rim.
        if (needRim) {
            final int rimTop = isDark ? rgb(210, 236, 255, 145) : rgb(130, 195, 245, 170);
            final int rimBottom = isDark ? rgb(130, 185, 235, 45) : rgb(100, 165, 225, 60);
            strokeGradient(c, pillPath, 1.15f, 0f, ph, rimTop, rimBottom);
        }

        // 2. Icicles along the bottom edge.
        if (needIcicles) {
            final float ix0 = rad * icicleInset;
            final float ix1 = pw - rad * icicleInset;
            if (ix1 > ix0 + 4f) {
                final Path icicles = new Path();
                final Path highlights = new Path();
                float maxLength = 0f;
                for (int i = 0; i < Math.min(icicleSpecs.length, icicleLengths.length); i++) {
                    final float length = icicleLengths[i];
                    maxLength = Math.max(maxLength, length);
                    final float cx = ix0 + (ix1 - ix0) * icicleSpecs[i];
                    final float topY = ph - 0.8f;
                    final float tipY = ph + length;
                    final float hw = icicleHalfWidth + length * 0.09f;
                    icicles.moveTo(cx - hw, topY);
                    icicles.quadTo(cx - hw * 0.35f, (topY + tipY) * 0.55f, cx, tipY);
                    icicles.quadTo(cx + hw * 0.35f, (topY + tipY) * 0.55f, cx + hw, topY);
                    icicles.close();
                    highlights.moveTo(cx - hw * 0.35f, topY + 0.7f);
                    highlights.lineTo(cx - hw * 0.08f, tipY - 1f);
                }
                fillGradient(c, icicles, ph - 1f, ph + maxLength + 0.5f, new int[]{rgb(235, 248, 255, 195), rgb(175, 220, 255, 115)}, new float[]{0f, 1f});
                stroke(c, highlights, white(145), 0.7f);
            }
        }

        // 3. Puffy snow cap on top.
        if (needSnow) {
            float x0 = rad * edgeInset;
            float x1 = pw - rad * edgeInset;
            if (x1 <= x0 + 4f) {
                x0 = rad * 0.15f;
                x1 = pw - rad * 0.15f;
            }
            final float[] topX = new float[steps + 1];
            final float[] topY = new float[steps + 1];
            final float[] bottomY = new float[steps + 1];
            for (int i = 0; i <= steps; i++) {
                final double u = (double) i / steps;
                final float x = (float) (x0 + (x1 - x0) * u);
                final float baseY = pillTopY(x, pw, rad);
                final double taper = Math.pow(Math.sin(Math.PI * u), 0.55);
                final double puff = (0.75 + 0.55 * Math.sin(u * Math.PI * 5.0 + 0.4) + 0.30 * Math.cos(u * Math.PI * 9.0)) * taper * puffScale;
                final double thick = (3.1 + 1.35 * Math.sin(u * Math.PI * 6.0 - 0.3) + 0.65 * Math.cos(u * Math.PI * 11.0)) * taper * thickScale;
                topX[i] = x;
                topY[i] = (float) (baseY - puff * 0.55);
                bottomY[i] = (float) (baseY + thick);
            }
            final Path snow = new Path();
            final Path crest = new Path();
            for (int i = 0; i <= steps; i++) {
                if (i == 0) {
                    snow.moveTo(topX[i], topY[i]);
                    crest.moveTo(topX[i], topY[i]);
                } else {
                    snow.lineTo(topX[i], topY[i]);
                    crest.lineTo(topX[i], topY[i]);
                }
            }
            for (int i = steps; i >= 0; i--) {
                snow.lineTo(topX[i], bottomY[i]);
            }
            snow.close();
            fillGradient(c, snow, -1.8f, 5.8f * thickScale, new int[]{white(242), rgb(232, 245, 255, 215), rgb(185, 218, 250, 145)}, new float[]{0f, 0.58f, 1f});
            stroke(c, crest, white(190), 0.85f);
        }

        // 4. Garland.
        if (needWire) {
            final float gx0 = rad * gxInset;
            final float gx1 = pw - rad * gxInset;
            if (gx1 > gx0 + 4f) {
                final int wireSteps = pw > 120f ? 54 : 28;
                final Path wire = new Path();
                final double waves = Math.max(1, bulbCount - 1) * 0.5;
                for (int i = 0; i <= wireSteps; i++) {
                    final double u = (double) i / wireSteps;
                    final float x = (float) (gx0 + (gx1 - gx0) * u);
                    final float y = (float) (pillTopY(x, pw, rad) + wireY + Math.abs(Math.sin(u * Math.PI * waves)) * sag);
                    if (i == 0) {
                        wire.moveTo(x, y);
                    } else {
                        wire.lineTo(x, y);
                    }
                }
                final float[][] bulbs = new float[bulbCount][2];
                for (int i = 0; i < bulbCount; i++) {
                    final double u = bulbCount == 1 ? 0.5 : (double) i / (bulbCount - 1);
                    final float x = (float) (gx0 + (gx1 - gx0) * u);
                    bulbs[i][0] = x;
                    bulbs[i][1] = (float) (pillTopY(x, pw, rad) + bulbY + Math.abs(Math.sin(u * Math.PI * waves)) * sag);
                }
                drawBulbs(c, wire, bulbs, auraR, palette, 0.95f);
            }
        }

        // 5. Sparkles (northern lights style, or the glow option on buttons).
        final ArrayList<Sparkle> sparkles = new ArrayList<>();
        if (!drawSparkles) {
            return sparkles;
        }
        final float baseAlpha = style == 3 ? 215f / 255f : 155f / 255f;
        if (isCircle) {
            sparkles.add(new Sparkle(pw * 0.80f, ph * 0.22f, 2.3f, baseAlpha));
            sparkles.add(new Sparkle(pw * 0.20f, ph * 0.78f, 1.9f, baseAlpha));
        } else {
            sparkles.add(new Sparkle(rad * 0.62f, 7.5f, isNavbar ? 2.8f : 2.2f, baseAlpha));
            sparkles.add(new Sparkle(pw - rad * 0.62f, 8.0f, isNavbar ? 2.8f : 2.2f, baseAlpha));
            sparkles.add(new Sparkle(pw * 0.5f, ph - (isNavbar ? 5.5f : 4.2f), isNavbar ? 2.9f : 2.1f, baseAlpha));
        }
        return sparkles;
    }

    /**
     * `_get_avatar_geometry` + `_draw_avatar_festive_ring` of the plugin: a frost ring, a snow crescent on the top arc,
     * garland bulbs around the ring.
     */
    private static ArrayList<Sparkle> drawAvatar(Canvas c, float width, float height, int style, int[] palette, boolean drawSparkles) {
        // The plugin draws at a 96 dp reference and scales; the strokes keep that proportion.
        final float side = Math.min(width, height);
        final float k = side / 96f;
        final float cx = width * 0.5f;
        final float cy = height * 0.5f;
        final float outerR = side * 0.5f;
        final float rimR = Math.max(12f * k, outerR - 1.35f * k);

        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setShader(null);
        strokePaint.setColor(rgb(170, 224, 255, 85));
        strokePaint.setStrokeWidth(3.4f * k);
        c.drawCircle(cx, cy, rimR, strokePaint);
        final Path ring = new Path();
        ring.addCircle(cx, cy, rimR, Path.Direction.CW);
        strokeGradient(c, ring, 1.65f * k, cy - rimR, cy + rimR, rgb(224, 244, 255, 235), rgb(145, 206, 250, 120));

        if (style == 0 || style == 1 || style == 3) {
            final float arcR = rimR - 1.2f * k;
            final Path arc = new Path();
            arc.addArc(new RectF(cx - arcR, cy - arcR, cx + arcR, cy + arcR), -162f, 144f);
            stroke(c, arc, rgb(245, 252, 255, 175), 0.9f * k);
        }
        if (style == 0 || style == 1) {
            final double start = -142.0;
            final double end = -38.0;
            final int steps = 28;
            final float snowOuterR = outerR - 0.5f * k;
            final float[] ox = new float[steps + 1], oy = new float[steps + 1], ix = new float[steps + 1], iy = new float[steps + 1];
            for (int i = 0; i <= steps; i++) {
                final double u = (double) i / steps;
                final double angle = Math.toRadians(start + (end - start) * u);
                final double taper = Math.pow(Math.sin(Math.PI * u), 0.55);
                final double thick = (2.1 + 0.85 * Math.sin(u * Math.PI * 5.0 + 0.3)) * k * taper;
                ox[i] = cx + (float) Math.cos(angle) * snowOuterR;
                oy[i] = cy + (float) Math.sin(angle) * snowOuterR;
                final float innerR = (float) Math.max(8f * k, snowOuterR - thick);
                ix[i] = cx + (float) Math.cos(angle) * innerR;
                iy[i] = cy + (float) Math.sin(angle) * innerR;
            }
            final Path snow = new Path();
            final Path crest = new Path();
            for (int i = 0; i <= steps; i++) {
                if (i == 0) {
                    snow.moveTo(ox[i], oy[i]);
                    crest.moveTo(ox[i], oy[i]);
                } else {
                    snow.lineTo(ox[i], oy[i]);
                    crest.lineTo(ox[i], oy[i]);
                }
            }
            for (int i = steps; i >= 0; i--) {
                snow.lineTo(ix[i], iy[i]);
            }
            snow.close();
            fillGradient(c, snow, cy - outerR, cy - outerR * 0.45f, new int[]{white(245), rgb(214, 238, 255, 175)}, new float[]{0f, 1f});
            stroke(c, crest, white(195), 0.75f * k);
        }
        if (style == 0 || style == 2) {
            final int bulbCount = outerR >= 44f ? 14 : 10;
            final float wireR = rimR - 2.3f * k;
            final int fullSteps = bulbCount * 5;
            final Path wire = new Path();
            for (int i = 0; i < fullSteps; i++) {
                final double u = (double) i / fullSteps;
                final double angle = Math.PI * 2.0 * u - Math.PI * 0.5;
                final double r = wireR - Math.abs(Math.sin(u * Math.PI * bulbCount)) * 1.25 * k;
                final float x = cx + (float) (Math.cos(angle) * r);
                final float y = cy + (float) (Math.sin(angle) * r);
                if (i == 0) {
                    wire.moveTo(x, y);
                } else {
                    wire.lineTo(x, y);
                }
            }
            wire.close();
            final float[][] bulbs = new float[bulbCount][2];
            for (int i = 0; i < bulbCount; i++) {
                final double u = (i + 0.5) / bulbCount;
                final double angle = Math.PI * 2.0 * u - Math.PI * 0.5;
                final float r = wireR - 1.8f * k;
                bulbs[i][0] = cx + (float) Math.cos(angle) * r;
                bulbs[i][1] = cy + (float) Math.sin(angle) * r;
            }
            drawBulbs(c, wire, bulbs, 4.2f * k, palette, 0.85f * k);
        }
        final ArrayList<Sparkle> sparkles = new ArrayList<>();
        if (!drawSparkles) {
            return sparkles;
        }
        final float sparkleR = rimR - 1.6f * k;
        final float[][] points = {{-138f, 2.3f}, {-42f, 2.3f}, {48f, 2.1f}, {138f, 2.1f}};
        for (float[] p : points) {
            final double a = Math.toRadians(p[0]);
            sparkles.add(new Sparkle(cx + (float) Math.cos(a) * sparkleR, cy + (float) Math.sin(a) * sparkleR, p[1] * k, 225f / 255f));
        }
        return sparkles;
    }

    private AlkuGramFestiveDecor() {
    }
}
