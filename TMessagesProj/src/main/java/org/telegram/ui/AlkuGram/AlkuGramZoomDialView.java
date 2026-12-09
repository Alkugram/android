/*
 * AlkuGram for Android — semicircular zoom dial for the story camera, like the one in the system Camera app
 * (iOS AlkuGramZoomDialView). It appears while zooming (pinch, the record button's slide, or dragging the dial),
 * shows the current zoom and an approximate 35 mm equivalent focal length, and fades out after a pause.
 */

package org.telegram.ui.AlkuGram;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.camera.CameraSession;
import org.telegram.messenger.camera.CameraSessionWrapper;

import java.util.ArrayList;
import java.util.Locale;

public class AlkuGramZoomDialView extends View {

    public interface Delegate {
        /** The camera's own zoom value, 0…1 (index in the camera's zoom table). */
        void onZoom(float normalized);
    }

    private static final float DEGREES_PER_DOUBLING = 24f;
    private static final long HIDE_DELAY = 1800;
    private static final int YELLOW = 0xFFFFD60A;

    private Delegate delegate;

    /** Camera zoom table: ratios ×100, one per zoom index. */
    private int[] ratios;
    /** 35 mm equivalent focal length at the first zoom index (0 — unknown). */
    private float baseFocal;

    private float value = 1f;
    private float minimumValue = 1f;
    private float maximumValue = 4f;
    private final ArrayList<Float> presets = new ArrayList<>();

    private boolean shown;
    private boolean touching;
    private float touchStartX;
    private float panStartValue;

    private final Paint discPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint labelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint smallPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint valuePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path markerPath = new Path();

    private final Runnable hideRunnable = () -> hide(true);

    public AlkuGramZoomDialView(Context context) {
        super(context);
        discPaint.setColor(0x73000000);
        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);
        markerPaint.setColor(YELLOW);
        labelPaint.setTypeface(AndroidUtilities.bold());
        labelPaint.setTextSize(AndroidUtilities.dp(13));
        labelPaint.setColor(0xFFFFFFFF);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        smallPaint.setTypeface(AndroidUtilities.bold());
        smallPaint.setTextSize(AndroidUtilities.dp(9));
        smallPaint.setTextAlign(Paint.Align.CENTER);
        valuePaint.setTypeface(AndroidUtilities.bold());
        valuePaint.setTextSize(AndroidUtilities.dp(15));
        valuePaint.setColor(YELLOW);
        valuePaint.setTextAlign(Paint.Align.CENTER);
        setAlpha(0f);
        setVisibility(GONE);
    }

    public void setDelegate(Delegate delegate) {
        this.delegate = delegate;
    }

    public boolean isTouch() {
        return touching;
    }

    /**
     * Shows the dial for the camera's current zoom (0…1). Returns false when the camera gives no zoom table, so
     * the caller can fall back to Telegram's own zoom slider.
     */
    public boolean show(CameraSessionWrapper wrapper, float normalized) {
        final CameraSession session = wrapper != null ? wrapper.camera1Session : null;
        final int[] r = session != null ? session.alkuZoomRatios : null;
        if (r == null || r.length < 2) {
            return false;
        }
        if (r != ratios) {
            ratios = r;
            minimumValue = Math.max(0.1f, r[0] / 100f);
            maximumValue = Math.max(minimumValue + 0.1f, r[r.length - 1] / 100f);
            final float angle = session.alkuHorizontalViewAngle;
            float focal = 0;
            if (angle > 20 && angle < 150) {
                // 35 mm equivalent from the horizontal field of view of a 4:3 sensor (diagonal 43.3 mm).
                focal = (float) (17.3 / Math.tan(Math.toRadians(angle) / 2));
            }
            baseFocal = focal >= 10 && focal <= 80 ? focal : 0;
            presets.clear();
            for (float p = 1f; p <= maximumValue + 0.01f; p *= 2f) {
                if (p >= minimumValue - 0.01f) {
                    presets.add(p);
                }
            }
            if (presets.isEmpty() || maximumValue > presets.get(presets.size() - 1) * 1.5f) {
                presets.add((float) Math.floor(maximumValue));
            }
        }
        if (!touching) {
            value = ratioFor(normalized);
        }
        invalidate();
        appear();
        return true;
    }

    private void appear() {
        removeCallbacks(hideRunnable);
        if (!shown) {
            shown = true;
            setVisibility(VISIBLE);
            animate().cancel();
            animate().alpha(1f).setDuration(200).setListener(null).start();
        }
        if (!touching) {
            postDelayed(hideRunnable, HIDE_DELAY);
        }
    }

    public void hide(boolean animated) {
        removeCallbacks(hideRunnable);
        touching = false;
        if (!shown) {
            return;
        }
        shown = false;
        animate().cancel();
        if (animated) {
            animate().alpha(0f).setDuration(300).withEndAction(() -> {
                if (!shown) {
                    setVisibility(GONE);
                }
            }).start();
        } else {
            setAlpha(0f);
            setVisibility(GONE);
        }
    }

    private float ratioFor(float normalized) {
        final int[] r = ratios;
        if (r == null) {
            return 1f;
        }
        final int index = Math.max(0, Math.min(r.length - 1, (int) (normalized * (r.length - 1))));
        return r[index] / 100f;
    }

    private float normalizedFor(float ratio) {
        final int[] r = ratios;
        if (r == null || r.length < 2) {
            return 0f;
        }
        final int target = Math.round(ratio * 100);
        int best = 0;
        for (int i = 1; i < r.length; i++) {
            if (Math.abs(r[i] - target) < Math.abs(r[best] - target)) {
                best = i;
            }
        }
        // The camera truncates value × max zoom to an index, so aim at the middle of the step.
        return Math.min(1f, (best + 0.5f) / (r.length - 1));
    }

    private float dialRadius() {
        return getWidth() * 0.78f;
    }

    private float centerY() {
        return AndroidUtilities.dp(14) + dialRadius();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (!shown || getAlpha() < 0.5f || ratios == null) {
                return false;
            }
            final float dx = event.getX() - getWidth() / 2f;
            final float dy = event.getY() - centerY();
            if (dx * dx + dy * dy > dialRadius() * dialRadius()) {
                return false;
            }
            touching = true;
            touchStartX = event.getX();
            panStartValue = value;
            removeCallbacks(hideRunnable);
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            return true;
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (!touching) {
                return false;
            }
            final float angle = (float) Math.toDegrees(-(event.getX() - touchStartX) / dialRadius());
            final float doublings = angle / DEGREES_PER_DOUBLING;
            final float target = Math.max(minimumValue, Math.min(maximumValue, panStartValue * (float) Math.pow(2, doublings)));
            if (Math.abs(target - value) > 0.001f) {
                value = target;
                invalidate();
                if (delegate != null) {
                    delegate.onZoom(normalizedFor(target));
                }
            }
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (!touching) {
                return false;
            }
            touching = false;
            appear();
            return true;
        }
        return touching;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(hideRunnable);
    }

    private static double log2(double v) {
        return Math.log(v) / Math.log(2);
    }

    private float angleFor(float v, double current) {
        // 0 is straight up, positive to the right.
        return (float) Math.toRadians((log2(Math.max(0.01, v)) - current) * DEGREES_PER_DOUBLING);
    }

    private float px(float cx, float angle, float distance) {
        return cx + (float) Math.sin(angle) * distance;
    }

    private float py(float cy, float angle, float distance) {
        return cy - (float) Math.cos(angle) * distance;
    }

    private static String format(float v) {
        if (v < 1f) {
            return String.format(Locale.US, "%.1f", v).replace("0.", ".");
        }
        if (Math.abs(v - Math.round(v)) < 0.05f) {
            return String.valueOf(Math.round(v));
        }
        return String.format(Locale.US, "%.1f", v);
    }

    private String focalText(float v) {
        if (baseFocal <= 0) {
            return null;
        }
        return Math.round(baseFocal * v / minimumValue) + "MM";
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (ratios == null || getWidth() == 0) {
            return;
        }
        final float radius = dialRadius();
        final float cx = getWidth() / 2f;
        final float cy = centerY();

        canvas.drawCircle(cx, cy, radius, discPaint);

        final double current = log2(Math.max(value, 0.01f));
        final float visible = (float) Math.asin(Math.min(1.0, (getWidth() / 2f + AndroidUtilities.dp(20)) / radius));

        // Minor ticks: ten per doubling; longer and brighter at the presets.
        final double lower = log2(minimumValue);
        final double upper = log2(maximumValue);
        for (double step = lower; step <= upper + 0.0001; step += 0.1) {
            final float tickValue = (float) Math.pow(2, step);
            final float a = angleFor(tickValue, current);
            if (Math.abs(a) > visible) {
                continue;
            }
            boolean isPreset = false;
            for (int i = 0; i < presets.size(); i++) {
                if (Math.abs(presets.get(i) - tickValue) < 0.02f * Math.max(1f, tickValue)) {
                    isPreset = true;
                    break;
                }
            }
            final float length = AndroidUtilities.dp(isPreset ? 12 : 7);
            tickPaint.setColor(isPreset ? 0xF2FFFFFF : 0x8CFFFFFF);
            tickPaint.setStrokeWidth(AndroidUtilities.dp(isPreset ? 1.5f : 1f));
            final float outer = radius - AndroidUtilities.dp(4);
            canvas.drawLine(px(cx, a, outer), py(cy, a, outer), px(cx, a, outer - length), py(cy, a, outer - length), tickPaint);
        }

        // Preset labels with approximate focal lengths under them.
        smallPaint.setColor(0x80FFFFFF);
        for (int i = 0; i < presets.size(); i++) {
            final float preset = presets.get(i);
            final float a = angleFor(preset, current);
            // The current value is labelled in yellow at the top instead.
            if (Math.abs(a) > visible || Math.abs(a) < 0.09f) {
                continue;
            }
            final float lx = px(cx, a, radius - AndroidUtilities.dp(32));
            final float ly = py(cy, a, radius - AndroidUtilities.dp(32));
            canvas.drawText(format(preset), lx, ly - (labelPaint.ascent() + labelPaint.descent()) / 2f, labelPaint);
            final String mm = focalText(preset);
            if (mm != null) {
                final float mx = px(cx, a, radius - AndroidUtilities.dp(48));
                final float my = py(cy, a, radius - AndroidUtilities.dp(48));
                canvas.drawText(mm, mx, my - (smallPaint.ascent() + smallPaint.descent()) / 2f, smallPaint);
            }
        }

        // Yellow marker and the current value at the top.
        final float top = cy - radius;
        markerPath.reset();
        markerPath.moveTo(cx - AndroidUtilities.dp(4), top + AndroidUtilities.dp(2));
        markerPath.lineTo(cx + AndroidUtilities.dp(4), top + AndroidUtilities.dp(2));
        markerPath.lineTo(cx, top + AndroidUtilities.dp(9));
        markerPath.close();
        canvas.drawPath(markerPath, markerPaint);

        final float valueBaseline = top + AndroidUtilities.dp(22) - valuePaint.ascent();
        canvas.drawText(format(value) + "×", cx, valueBaseline, valuePaint);
        final String mm = focalText(value);
        if (mm != null) {
            smallPaint.setColor(YELLOW);
            canvas.drawText((baseFocal > 0 ? "≈" : "") + mm, cx, valueBaseline + valuePaint.descent() - smallPaint.ascent(), smallPaint);
        }
    }
}
