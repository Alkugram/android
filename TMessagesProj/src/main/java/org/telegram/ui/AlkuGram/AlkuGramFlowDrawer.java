/*
 * AlkuGram for Android: a slowly flowing, shimmering gradient (iOS AlkuGramFlowingGradientView), drawn by
 * alkugram_ui.set_flow over the interface and by the music player's background="flow". A large linear gradient that
 * turns and cycles its colours, and a soft radial glow that drifts around an ellipse and breathes. Stateless apart
 * from cached paints: the caller passes the time, so one drawer can serve any view.
 */

package org.telegram.ui.AlkuGram;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;

import org.telegram.messenger.AlkuGramUIEffects;

public final class AlkuGramFlowDrawer {

    private final Paint axialPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private int[] stops = new int[0];
    private RadialGradient glowShader;
    private int glowShaderColor;
    private float glowShaderRadius;

    private static int lerp(int a, int b, float t) {
        return Color.argb(
            (int) (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t),
            (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t),
            (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t),
            (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    /**
     * Draws the flow over {@code width × height} at {@code seconds} of its own clock. {@code colors}: 1–6 colours
     * (null or empty: the defaults), {@code speed} 0.1–5, {@code alpha} 0–1 for the whole drawing.
     */
    public void draw(Canvas canvas, float width, float height, float seconds, int[] colors, float speed, float alpha) {
        if (width <= 0 || height <= 0 || alpha <= 0.001f) {
            return;
        }
        final int[] palette = AlkuGramUIEffects.flowPalette(colors);
        final int n = palette.length;
        final float s = Math.max(0.1f, Math.min(5f, speed));

        // Each step of the cycle shifts the palette by one, so the colours flow into each other (iOS "colors" keyframes).
        final float cycle = n * 3f / s;
        final float position = (seconds % cycle) / cycle * n;
        final int shift = (int) Math.floor(position);
        final float fraction = position - shift;
        if (stops.length != n + 1) {
            stops = new int[n + 1];
        }
        for (int i = 0; i < n; i++) {
            stops[i] = lerp(palette[(i + shift) % n], palette[(i + shift + 1) % n], fraction);
        }
        stops[n] = stops[0];

        // A square larger than the diagonal, so turning it never shows a corner.
        final float side = (float) Math.ceil(Math.sqrt(width * width + height * height)) * 1.1f;
        final float half = side / 2f;
        final float degrees = (float) ((seconds / (24f / s)) % 1f * 360f);
        axialPaint.setShader(new LinearGradient(-half, -half, half, half, stops, null, Shader.TileMode.CLAMP));
        axialPaint.setAlpha((int) (255 * Math.min(1f, alpha)));
        canvas.save();
        canvas.translate(width / 2f, height / 2f);
        canvas.rotate(degrees);
        canvas.drawRect(-half, -half, half, half, axialPaint);
        canvas.restore();

        // The glow: drifts around an ellipse and breathes between 0.35 and 0.85.
        final int glowColor = palette[n / 2];
        final float radius = Math.max(width, height) * 1.1f / 2f;
        if (glowShader == null || glowShaderColor != glowColor || glowShaderRadius != radius) {
            glowShaderColor = glowColor;
            glowShaderRadius = radius;
            glowShader = new RadialGradient(0, 0, radius,
                new int[]{Color.argb((int) (Color.alpha(glowColor) * 0.9f), Color.red(glowColor), Color.green(glowColor), Color.blue(glowColor)), Color.argb(0, Color.red(glowColor), Color.green(glowColor), Color.blue(glowColor))},
                null, Shader.TileMode.CLAMP);
        }
        final double drift = seconds / (14f / s) * Math.PI * 2;
        final float cx = width / 2f + (float) Math.cos(drift) * width * 0.35f;
        final float cy = height / 2f + (float) Math.sin(drift) * height * 0.3f;
        final float breathe = 0.6f - 0.25f * (float) Math.cos(seconds * Math.PI / (4f / s));
        glowPaint.setShader(glowShader);
        glowPaint.setAlpha((int) (255 * Math.min(1f, alpha * breathe)));
        canvas.save();
        canvas.translate(cx, cy);
        canvas.drawCircle(0, 0, radius, glowPaint);
        canvas.restore();
    }
}
