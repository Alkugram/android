package org.telegram.ui.AlkuGram;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.AlkuGram.AlkuGramLoomScript.Binding;
import org.telegram.ui.AlkuGram.AlkuGramLoomScript.Closure;
import org.telegram.ui.AlkuGram.AlkuGramLoomScript.VNode;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AlkuGram: Loom's statistics charts in the Telegram stats look: Chart (line, area, bars, stackedBars, pie) with a
 * tooltip and zoom events, ChartPreview (the range window under it), ChartLegend and PieChart.
 */
final class AlkuGramLoomCharts {

    private AlkuGramLoomCharts() {
    }

    private static final class Series {
        String id, name;
        int color;
        double[] values;
    }

    private static Object unwrap(Object v) {
        return v instanceof Binding ? ((Binding) v).get() : v;
    }

    private static ArrayList<Series> readSeries(AlkuGramLoomView host, Object raw) {
        final ArrayList<Series> out = new ArrayList<>();
        for (Object o : AlkuGramLoomScript.iterate(unwrap(raw))) {
            if (!(o instanceof Map)) {
                continue;
            }
            final Map<String, Object> m = AlkuGramLoomScript.castMap(o);
            final Series s = new Series();
            s.id = AlkuGramLoomScript.str(m.get("id"));
            s.name = m.get("name") == null ? s.id : AlkuGramLoomScript.str(m.get("name"));
            s.color = host.color(m, host.color("accent"));
            final List<Object> values = AlkuGramLoomScript.iterate(m.get("values"));
            s.values = new double[values.size()];
            for (int i = 0; i < values.size(); i++) {
                s.values[i] = AlkuGramLoomScript.toDouble(values.get(i));
            }
            out.add(s);
        }
        return out;
    }

    private static String compact(double v) {
        final double a = Math.abs(v);
        if (a >= 1_000_000) {
            return trim(v / 1_000_000) + "M";
        }
        if (a >= 10_000) {
            return trim(v / 1_000) + "K";
        }
        return trim(v);
    }

    private static String trim(double v) {
        if (v == Math.rint(v)) {
            return Long.toString((long) v);
        }
        return String.format(Locale.US, "%.1f", v);
    }

    private static double niceStep(double max, int lines) {
        if (max <= 0) {
            return 1;
        }
        final double raw = max / lines;
        final double mag = Math.pow(10, Math.floor(Math.log10(raw)));
        for (double f : new double[]{1, 2, 2.5, 5, 10}) {
            if (f * mag >= raw) {
                return f * mag;
            }
        }
        return 10 * mag;
    }

    static void drawPie(Canvas canvas, RectF box, double[] values, int[] colors, int selected, TextPaint label, Paint paint) {
        double total = 0;
        for (double v : values) {
            total += Math.max(0, v);
        }
        if (total <= 0) {
            return;
        }
        final float cx = box.centerX(), cy = box.centerY(), r = Math.min(box.width(), box.height()) / 2 - AndroidUtilities.dp(8);
        final RectF oval = new RectF();
        float start = -90;
        for (int i = 0; i < values.length; i++) {
            final float sweep = (float) (Math.max(0, values[i]) / total * 360);
            if (sweep <= 0) {
                continue;
            }
            final double mid = Math.toRadians(start + sweep / 2);
            final float push = i == selected ? AndroidUtilities.dp(8) : 0;
            final float ox = (float) Math.cos(mid) * push, oy = (float) Math.sin(mid) * push;
            oval.set(cx - r + ox, cy - r + oy, cx + r + ox, cy + r + oy);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(colors[i]);
            canvas.drawArc(oval, start, sweep, true, paint);
            if (sweep > 18) {
                final String text = Math.round(values[i] / total * 100) + "%";
                label.setColor(0xffffffff);
                label.setTextSize(AndroidUtilities.dp(sweep > 50 ? 16 : 12));
                label.setTypeface(AndroidUtilities.bold());
                final float lx = cx + ox + (float) Math.cos(mid) * r * 0.68f, ly = cy + oy + (float) Math.sin(mid) * r * 0.68f;
                final Paint.FontMetrics fm = label.getFontMetrics();
                canvas.drawText(text, lx, ly - (fm.ascent + fm.descent) / 2, label);
            }
            start += sweep;
        }
    }

    // region Chart and ChartPreview

    static final class LineChart extends View {
        private final AlkuGramLoomView host;
        private final boolean preview;
        private String type = "line", xFormat = "day", title;
        private ArrayList<Series> series = new ArrayList<>();
        private double[] xs = new double[0];
        private float rangeA = 0, rangeB = 1;
        private List<Object> visible;
        private boolean zoomable, zoomed;
        private int selected = -1;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF tooltip = new RectF(), zoomOut = new RectF(), plot = new RectF();
        private float downX, downY;
        private int dragMode;
        private float dragA, dragB;

        LineChart(Context context, AlkuGramLoomView host, boolean preview) {
            super(context);
            this.host = host;
            this.preview = preview;
        }

        void set(VNode n, AlkuGramLoomView.Style s) {
            type = n.named("type") == null ? "line" : AlkuGramLoomScript.str(n.named("type"));
            series = readSeries(host, n.named("series"));
            final List<Object> x = AlkuGramLoomScript.iterate(unwrap(n.named("x")));
            xs = new double[x.size()];
            for (int i = 0; i < xs.length; i++) {
                xs[i] = AlkuGramLoomScript.toDouble(x.get(i));
            }
            final List<Object> range = AlkuGramLoomScript.iterate(unwrap(n.named("range")));
            if (range.size() >= 2 && dragMode == 0) {
                rangeA = (float) Math.max(0, Math.min(1, AlkuGramLoomScript.toDouble(range.get(0))));
                rangeB = (float) Math.max(rangeA, Math.min(1, AlkuGramLoomScript.toDouble(range.get(1))));
            } else if (range.size() < 2) {
                rangeA = 0;
                rangeB = 1;
            }
            final Object vis = unwrap(n.named("visible"));
            visible = vis == null ? null : AlkuGramLoomScript.iterate(vis);
            xFormat = n.named("xFormat") == null ? "day" : AlkuGramLoomScript.str(n.named("xFormat"));
            title = n.named("title") == null ? null : AlkuGramLoomScript.str(n.named("title"));
            zoomable = AlkuGramLoomScript.truthy(n.named("zoomable"));
            zoomed = AlkuGramLoomScript.truthy(n.named("zoomed"));
            if (selected >= xs.length) {
                selected = -1;
            }
            requestLayout();
            invalidate();
        }

        private boolean isVisible(Series s) {
            if (visible == null) {
                return true;
            }
            for (Object o : visible) {
                if (s.id.equals(AlkuGramLoomScript.str(o))) {
                    return true;
                }
            }
            return false;
        }

        private int headerHeight() {
            return !preview && (title != null || zoomed) ? AndroidUtilities.dp(30) : 0;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int h = preview ? AndroidUtilities.dp(44) : headerHeight() + AndroidUtilities.dp(type.equals("pie") ? 240 : 206);
            setMeasuredDimension(resolveSize(AndroidUtilities.dp(300), widthMeasureSpec), resolveSize(h + getPaddingTop() + getPaddingBottom(), heightMeasureSpec));
        }

        private int lo() {
            return xs.length < 2 ? 0 : (int) Math.floor(rangeA * (xs.length - 1));
        }

        private int hi() {
            if (xs.length < 2) {
                return Math.max(0, xs.length - 1);
            }
            return Math.max(lo() + 1, (int) Math.ceil(rangeB * (xs.length - 1)));
        }

        private String formatX(double seconds, boolean longForm) {
            final Date date = new Date((long) (seconds * 1000));
            final String pattern;
            switch (xFormat) {
                case "hour":
                case "time":
                    pattern = longForm ? "d MMM, HH:mm" : "HH:mm";
                    break;
                case "month":
                    pattern = longForm ? "LLLL yyyy" : "MMM";
                    break;
                case "number":
                    return trim(seconds);
                default:
                    pattern = longForm ? "EEE, d MMM yyyy" : "d MMM";
            }
            return new SimpleDateFormat(pattern, Locale.getDefault()).format(date);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final float l = getPaddingLeft(), r = getWidth() - getPaddingRight();
            final float top = getPaddingTop(), bottom = getHeight() - getPaddingBottom();
            final int secondary = host.color("secondary"), textColor = host.color("text"), separator = host.color("separator");
            if (preview) {
                drawPreview(canvas, l, top, r, bottom);
                return;
            }
            final int header = headerHeight();
            if (header > 0) {
                text.setTextSize(AndroidUtilities.dp(15));
                text.setTypeface(AndroidUtilities.bold());
                text.setTextAlign(Paint.Align.LEFT);
                float x = l;
                if (zoomed) {
                    text.setColor(host.color("accent"));
                    final String back = "‹ " + org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.Back);
                    canvas.drawText(back, x, top + AndroidUtilities.dp(20), text);
                    final float bw = text.measureText(back);
                    zoomOut.set(x - AndroidUtilities.dp(8), top, x + bw + AndroidUtilities.dp(8), top + header);
                    x += bw + AndroidUtilities.dp(12);
                } else {
                    zoomOut.setEmpty();
                }
                if (title != null) {
                    text.setColor(textColor);
                    canvas.drawText(android.text.TextUtils.ellipsize(title, text, r - x - AndroidUtilities.dp(110), android.text.TextUtils.TruncateAt.END).toString(), x, top + AndroidUtilities.dp(20), text);
                }
                if (xs.length > 0 && !type.equals("pie")) {
                    text.setTypeface(null);
                    text.setTextSize(AndroidUtilities.dp(12));
                    text.setColor(secondary);
                    text.setTextAlign(Paint.Align.RIGHT);
                    final String span = formatX(xs[lo()], false) + (hi() != lo() ? " – " + formatX(xs[Math.min(hi(), xs.length - 1)], false) : "");
                    canvas.drawText(span, r, top + AndroidUtilities.dp(20), text);
                    text.setTextAlign(Paint.Align.LEFT);
                }
            }
            plot.set(l, top + header + AndroidUtilities.dp(14), r, bottom - AndroidUtilities.dp(22));
            if (xs.length == 0) {
                return;
            }
            final int lo = lo(), hi = Math.min(hi(), xs.length - 1);
            final ArrayList<Series> shown = new ArrayList<>();
            for (Series s : series) {
                if (isVisible(s)) {
                    shown.add(s);
                }
            }
            if (type.equals("pie")) {
                final double[] sums = new double[shown.size()];
                final int[] colors = new int[shown.size()];
                for (int i = 0; i < shown.size(); i++) {
                    for (int k = lo; k <= hi && k < shown.get(i).values.length; k++) {
                        sums[i] += shown.get(i).values[k];
                    }
                    colors[i] = shown.get(i).color;
                }
                drawPie(canvas, new RectF(l, top + header, r, bottom), sums, colors, selected, text, paint);
                text.setTextAlign(Paint.Align.LEFT);
                return;
            }
            final boolean stacked = type.equals("stackedBars") || type.equals("stackedArea");
            final boolean bars = type.contains("ars");
            double max = 0;
            for (int k = lo; k <= hi; k++) {
                double sum = 0;
                for (Series s : shown) {
                    final double v = k < s.values.length ? s.values[k] : 0;
                    sum += v;
                    max = Math.max(max, v);
                }
                if (stacked) {
                    max = Math.max(max, sum);
                }
            }
            final int lines = 4;
            final double step = niceStep(max, lines);
            final double maxY = step * lines;
            // Grid
            text.setTypeface(null);
            text.setTextSize(AndroidUtilities.dp(11));
            text.setColor(secondary);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1, AndroidUtilities.dp(0.5f)));
            for (int i = 0; i <= lines; i++) {
                final float y = plot.bottom - (float) (i * step / maxY) * plot.height();
                paint.setColor(separator);
                canvas.drawLine(plot.left, y, plot.right, y, paint);
                canvas.drawText(compact(i * step), plot.left, y - AndroidUtilities.dp(4), text);
            }
            final int count = hi - lo + 1;
            final float slot = plot.width() / Math.max(1, bars ? count : count - 1);
            // X labels
            final int labels = Math.min(count, 5);
            for (int i = 0; i < labels; i++) {
                final int k = lo + (labels == 1 ? 0 : Math.round(i * (count - 1) / (float) (labels - 1)));
                final float x = bars ? plot.left + (k - lo + 0.5f) * slot : plot.left + (k - lo) * slot;
                text.setTextAlign(i == 0 ? Paint.Align.LEFT : i == labels - 1 ? Paint.Align.RIGHT : Paint.Align.CENTER);
                canvas.drawText(formatX(xs[k], false), i == 0 ? Math.max(plot.left, x - (bars ? slot / 2 : 0)) : i == labels - 1 ? Math.min(plot.right, x + (bars ? slot / 2 : 0)) : x, plot.bottom + AndroidUtilities.dp(16), text);
            }
            text.setTextAlign(Paint.Align.LEFT);
            canvas.save();
            canvas.clipRect(plot.left, plot.top - AndroidUtilities.dp(4), plot.right, plot.bottom + 1);
            if (bars) {
                paint.setStyle(Paint.Style.FILL);
                final double[] base = new double[count];
                for (int si = 0; si < shown.size(); si++) {
                    final Series s = shown.get(si);
                    paint.setColor(s.color);
                    for (int k = lo; k <= hi; k++) {
                        final double v = k < s.values.length ? s.values[k] : 0;
                        final float x0, x1;
                        float yTop, yBottom;
                        if (stacked || shown.size() == 1) {
                            x0 = plot.left + (k - lo) * slot + slot * 0.08f;
                            x1 = x0 + slot * 0.84f;
                            yBottom = plot.bottom - (float) (base[k - lo] / maxY) * plot.height();
                            yTop = plot.bottom - (float) ((base[k - lo] + v) / maxY) * plot.height();
                            if (stacked) {
                                base[k - lo] += v;
                            }
                        } else {
                            final float w = slot * 0.84f / shown.size();
                            x0 = plot.left + (k - lo) * slot + slot * 0.08f + si * w;
                            x1 = x0 + w;
                            yBottom = plot.bottom;
                            yTop = plot.bottom - (float) (v / maxY) * plot.height();
                        }
                        if (selected >= 0 && selected != k) {
                            paint.setAlpha(110);
                        } else {
                            paint.setAlpha(255);
                        }
                        canvas.drawRect(x0, yTop, x1, yBottom, paint);
                    }
                }
                paint.setAlpha(255);
            } else {
                final boolean area = type.equals("area") || type.equals("stackedArea");
                final double[] base = new double[count];
                for (Series s : shown) {
                    path.reset();
                    for (int k = lo; k <= hi; k++) {
                        final double v = (k < s.values.length ? s.values[k] : 0) + (stacked ? base[k - lo] : 0);
                        final float x = plot.left + (k - lo) * slot, y = plot.bottom - (float) (v / maxY) * plot.height();
                        if (k == lo) {
                            path.moveTo(x, y);
                        } else {
                            path.lineTo(x, y);
                        }
                    }
                    if (area) {
                        final Path fill = new Path(path);
                        fill.lineTo(plot.left + (hi - lo) * slot, plot.bottom);
                        fill.lineTo(plot.left, plot.bottom);
                        fill.close();
                        paint.setStyle(Paint.Style.FILL);
                        paint.setColor((s.color & 0x00ffffff) | 0x30000000);
                        canvas.drawPath(fill, paint);
                    }
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(AndroidUtilities.dp(2));
                    paint.setStrokeJoin(Paint.Join.ROUND);
                    paint.setStrokeCap(Paint.Cap.ROUND);
                    paint.setColor(s.color);
                    canvas.drawPath(path, paint);
                    if (stacked) {
                        for (int k = lo; k <= hi; k++) {
                            base[k - lo] += k < s.values.length ? s.values[k] : 0;
                        }
                    }
                }
            }
            canvas.restore();
            // Selection and tooltip
            tooltip.setEmpty();
            if (selected >= lo && selected <= hi) {
                final float x = bars ? plot.left + (selected - lo + 0.5f) * slot : plot.left + (selected - lo) * slot;
                if (!bars) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Math.max(1, AndroidUtilities.dp(1)));
                    paint.setColor(separator);
                    canvas.drawLine(x, plot.top, x, plot.bottom, paint);
                    double acc = 0;
                    for (Series s : shown) {
                        final double v = selected < s.values.length ? s.values[selected] : 0;
                        acc += v;
                        final float y = plot.bottom - (float) ((stacked ? acc : v) / maxY) * plot.height();
                        paint.setStyle(Paint.Style.FILL);
                        paint.setColor(host.color("card"));
                        canvas.drawCircle(x, y, AndroidUtilities.dp(5), paint);
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeWidth(AndroidUtilities.dp(2));
                        paint.setColor(s.color);
                        canvas.drawCircle(x, y, AndroidUtilities.dp(4), paint);
                    }
                }
                drawTooltip(canvas, x, shown, textColor, secondary);
            }
        }

        private void drawTooltip(Canvas canvas, float x, ArrayList<Series> shown, int textColor, int secondary) {
            text.setTextSize(AndroidUtilities.dp(13));
            text.setTypeface(AndroidUtilities.bold());
            final String header = formatX(xs[selected], true) + (zoomable && !zoomed ? "  ›" : "");
            float width = text.measureText(header);
            text.setTypeface(null);
            for (Series s : shown) {
                width = Math.max(width, text.measureText(s.name) + AndroidUtilities.dp(16) + text.measureText(compact(selected < s.values.length ? s.values[selected] : 0)) + AndroidUtilities.dp(14));
            }
            final float pad = AndroidUtilities.dp(10), lineH = AndroidUtilities.dp(19);
            final float w = width + pad * 2, h = pad * 2 + lineH * (1 + shown.size());
            float left = x + AndroidUtilities.dp(12);
            if (left + w > plot.right) {
                left = x - AndroidUtilities.dp(12) - w;
            }
            left = Math.max(plot.left, left);
            tooltip.set(left, plot.top, left + w, plot.top + h);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(host.color("card"));
            paint.setShadowLayer(AndroidUtilities.dp(3), 0, AndroidUtilities.dp(1), 0x33000000);
            canvas.drawRoundRect(tooltip, AndroidUtilities.dp(8), AndroidUtilities.dp(8), paint);
            paint.clearShadowLayer();
            float y = tooltip.top + pad + AndroidUtilities.dp(13);
            text.setTypeface(AndroidUtilities.bold());
            text.setColor(textColor);
            text.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(header, tooltip.left + pad, y, text);
            for (Series s : shown) {
                y += lineH;
                text.setTypeface(null);
                text.setColor(textColor);
                text.setTextAlign(Paint.Align.LEFT);
                canvas.drawText(s.name, tooltip.left + pad, y, text);
                text.setTypeface(AndroidUtilities.bold());
                text.setColor(s.color);
                text.setTextAlign(Paint.Align.RIGHT);
                canvas.drawText(compact(selected < s.values.length ? s.values[selected] : 0), tooltip.right - pad, y, text);
            }
            text.setTextAlign(Paint.Align.LEFT);
            text.setTypeface(null);
        }

        private void drawPreview(Canvas canvas, float l, float top, float r, float bottom) {
            final RectF box = new RectF(l, top + AndroidUtilities.dp(4), r, bottom - AndroidUtilities.dp(4));
            if (xs.length >= 2) {
                double max = 0;
                final boolean stacked = type.startsWith("stacked");
                for (int k = 0; k < xs.length; k++) {
                    double sum = 0;
                    for (Series s : series) {
                        if (isVisible(s) && k < s.values.length) {
                            sum += s.values[k];
                            max = Math.max(max, s.values[k]);
                        }
                    }
                    if (stacked) {
                        max = Math.max(max, sum);
                    }
                }
                if (max <= 0) {
                    max = 1;
                }
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(AndroidUtilities.dp(1.2f));
                final float slot = box.width() / (xs.length - 1);
                for (Series s : series) {
                    if (!isVisible(s)) {
                        continue;
                    }
                    path.reset();
                    for (int k = 0; k < xs.length; k++) {
                        final double v = k < s.values.length ? s.values[k] : 0;
                        final float x = box.left + k * slot, y = box.bottom - (float) (v / max) * box.height();
                        if (k == 0) {
                            path.moveTo(x, y);
                        } else {
                            path.lineTo(x, y);
                        }
                    }
                    paint.setColor(s.color);
                    canvas.drawPath(path, paint);
                }
            }
            final float a = box.left + rangeA * box.width(), b = box.left + rangeB * box.width();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((host.color("groupedBackground") & 0x00ffffff) | 0x99000000);
            canvas.drawRect(box.left, box.top, a, box.bottom, paint);
            canvas.drawRect(b, box.top, box.right, box.bottom, paint);
            final int frame = (host.color("accent") & 0x00ffffff) | 0x66000000;
            paint.setColor(frame);
            final float handle = AndroidUtilities.dp(8), border = AndroidUtilities.dp(1.5f);
            final RectF h = new RectF(a, box.top - AndroidUtilities.dp(4), a + handle, box.bottom + AndroidUtilities.dp(4));
            canvas.drawRoundRect(h, AndroidUtilities.dp(4), AndroidUtilities.dp(4), paint);
            h.set(b - handle, box.top - AndroidUtilities.dp(4), b, box.bottom + AndroidUtilities.dp(4));
            canvas.drawRoundRect(h, AndroidUtilities.dp(4), AndroidUtilities.dp(4), paint);
            canvas.drawRect(a + handle, box.top - AndroidUtilities.dp(4), b - handle, box.top - AndroidUtilities.dp(4) + border, paint);
            canvas.drawRect(a + handle, box.bottom + AndroidUtilities.dp(4) - border, b - handle, box.bottom + AndroidUtilities.dp(4), paint);
            paint.setColor(0xffffffff);
            final float cy = box.centerY();
            canvas.drawRoundRect(new RectF(a + handle / 2 - AndroidUtilities.dp(1), cy - AndroidUtilities.dp(5), a + handle / 2 + AndroidUtilities.dp(1), cy + AndroidUtilities.dp(5)), AndroidUtilities.dp(1), AndroidUtilities.dp(1), paint);
            canvas.drawRoundRect(new RectF(b - handle / 2 - AndroidUtilities.dp(1), cy - AndroidUtilities.dp(5), b - handle / 2 + AndroidUtilities.dp(1), cy + AndroidUtilities.dp(5)), AndroidUtilities.dp(1), AndroidUtilities.dp(1), paint);
        }

        private void setRange(float a, float b) {
            rangeA = a;
            rangeB = b;
            invalidate();
            final AlkuGramLoomView.Holder h = AlkuGramLoomView.holder(this);
            if (h == null) {
                return;
            }
            final Object bound = h.node.named("range");
            final ArrayList<Object> value = new ArrayList<>();
            value.add((double) a);
            value.add((double) b);
            if (bound instanceof Binding) {
                ((Binding) bound).set(value);
            }
            host.fireChange(h, value);
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            final float x = e.getX(), y = e.getY();
            if (preview) {
                final float l = getPaddingLeft(), w = getWidth() - l - getPaddingRight();
                if (w <= 0) {
                    return false;
                }
                final float p = (x - l) / w;
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN: {
                        final float slop = AndroidUtilities.dp(18) / w;
                        dragMode = Math.abs(p - rangeA) < slop ? 1 : Math.abs(p - rangeB) < slop ? 2 : 3;
                        if (dragMode == 3 && (p < rangeA || p > rangeB)) {
                            final float half = (rangeB - rangeA) / 2;
                            final float c = Math.max(half, Math.min(1 - half, p));
                            setRange(c - half, c + half);
                        }
                        downX = p;
                        dragA = rangeA;
                        dragB = rangeB;
                        getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                    case MotionEvent.ACTION_MOVE: {
                        final float d = p - downX, min = 0.1f;
                        if (dragMode == 1) {
                            setRange(Math.max(0, Math.min(dragB - min, dragA + d)), dragB);
                        } else if (dragMode == 2) {
                            setRange(dragA, Math.min(1, Math.max(dragA + min, dragB + d)));
                        } else {
                            final float span = dragB - dragA;
                            final float a = Math.max(0, Math.min(1 - span, dragA + d));
                            setRange(a, a + span);
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        dragMode = 0;
                        return true;
                }
                return true;
            }
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    downX = x;
                    downY = y;
                    if (plot.contains(x, y)) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(y - downY) > AndroidUtilities.dp(12) && Math.abs(y - downY) > Math.abs(x - downX)) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                        return false;
                    }
                    if (Math.abs(x - downX) > AndroidUtilities.dp(6) && !type.equals("pie")) {
                        select(x);
                    }
                    return true;
                case MotionEvent.ACTION_UP: {
                    final AlkuGramLoomView.Holder h = AlkuGramLoomView.holder(this);
                    if (Math.abs(x - downX) < AndroidUtilities.dp(8) && Math.abs(y - downY) < AndroidUtilities.dp(8)) {
                        if (zoomed && zoomOut.contains(x, y)) {
                            if (h != null && h.style.onZoomOut != null) {
                                host.doc.run(h.style.onZoomOut, null);
                            }
                            selected = -1;
                            return true;
                        }
                        if (!tooltip.isEmpty() && tooltip.contains(x, y) && zoomable && !zoomed && selected >= 0 && selected < xs.length) {
                            if (h != null && h.style.onZoom != null) {
                                final HashMap<String, Object> implicit = new HashMap<>();
                                implicit.put("x", AlkuGramLoomScript.number(xs[selected]));
                                implicit.put("index", (long) selected);
                                host.doc.run(h.style.onZoom, implicit);
                            }
                            selected = -1;
                            invalidate();
                            return true;
                        }
                        if (type.equals("pie")) {
                            selected = selected >= 0 ? -1 : 0;
                            invalidate();
                        } else if (plot.contains(x, y)) {
                            if (selected >= 0 && !tooltip.isEmpty() && !tooltip.contains(x, y) && Math.abs(xOf(selected) - x) < AndroidUtilities.dp(10)) {
                                selected = -1;
                                invalidate();
                            } else {
                                select(x);
                            }
                        }
                    }
                    return true;
                }
            }
            return true;
        }

        private float xOf(int index) {
            final int lo = lo(), hi = Math.min(hi(), xs.length - 1), count = hi - lo + 1;
            final boolean bars = type.contains("ars");
            final float slot = plot.width() / Math.max(1, bars ? count : count - 1);
            return bars ? plot.left + (index - lo + 0.5f) * slot : plot.left + (index - lo) * slot;
        }

        private void select(float x) {
            if (xs.length == 0) {
                return;
            }
            final int lo = lo(), hi = Math.min(hi(), xs.length - 1), count = hi - lo + 1;
            final boolean bars = type.contains("ars");
            final float slot = plot.width() / Math.max(1, bars ? count : count - 1);
            int index = bars ? (int) ((x - plot.left) / slot) + lo : Math.round((x - plot.left) / slot) + lo;
            index = Math.max(lo, Math.min(hi, index));
            if (index != selected) {
                selected = index;
                invalidate();
            }
        }
    }

    // endregion

    // region Legend

    static void legend(AlkuGramLoomView host, AlkuGramLoomWidgets.Flow flow, VNode n) {
        final ArrayList<Series> series = readSeries(host, n.named("series"));
        final Object raw = n.named("visible");
        final Object current = unwrap(raw);
        final List<Object> visible = current == null ? null : AlkuGramLoomScript.iterate(current);
        while (flow.getChildCount() > series.size()) {
            flow.removeViewAt(flow.getChildCount() - 1);
        }
        while (flow.getChildCount() < series.size()) {
            final TextView chip = new TextView(flow.getContext());
            chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            chip.setTypeface(AndroidUtilities.bold());
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(6), AndroidUtilities.dp(14), AndroidUtilities.dp(6));
            flow.addView(chip);
        }
        for (int i = 0; i < series.size(); i++) {
            final Series s = series.get(i);
            final TextView chip = (TextView) flow.getChildAt(i);
            boolean on = visible == null;
            if (visible != null) {
                for (Object o : visible) {
                    on |= s.id.equals(AlkuGramLoomScript.str(o));
                }
            }
            chip.setText((on ? "✓ " : "") + s.name);
            chip.setTextColor(on ? 0xffffffff : s.color);
            final GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(AndroidUtilities.dp(16));
            d.setColor(on ? s.color : 0);
            d.setStroke(AndroidUtilities.dp(1.5f), s.color);
            chip.setBackground(d);
            final boolean wasOn = on;
            chip.setOnClickListener(v -> {
                if (!(raw instanceof Binding)) {
                    return;
                }
                final ArrayList<Object> next = new ArrayList<>();
                final Object now = ((Binding) raw).get();
                final List<Object> ids = now == null ? new ArrayList<>() : AlkuGramLoomScript.iterate(now);
                if (now == null) {
                    for (Series x : series) {
                        next.add(x.id);
                    }
                } else {
                    next.addAll(ids);
                }
                if (wasOn) {
                    if (next.size() <= 1) {
                        AndroidUtilities.shakeViewSpring(v, 4);
                        return;
                    }
                    next.removeIf(o -> s.id.equals(AlkuGramLoomScript.str(o)));
                } else {
                    next.add(s.id);
                }
                ((Binding) raw).set(next);
            });
        }
    }

    // endregion

    // region PieChart

    static final class Pie extends View {
        private final AlkuGramLoomView host;
        private double[] values = new double[0];
        private int[] colors = new int[0];
        private Object[] ids = new Object[0];
        private String center = "";
        private int selected = -1;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private static final int[] PALETTE = {0xff3497ed, 0xff4bd964, 0xfffac737, 0xffaf52de, 0xffff6b6b, 0xff8e8e93};

        Pie(Context context, AlkuGramLoomView host) {
            super(context);
            this.host = host;
            text.setTextAlign(Paint.Align.CENTER);
        }

        void set(VNode n, AlkuGramLoomView.Style s) {
            final List<Object> items = AlkuGramLoomScript.iterate(unwrap(n.arg(0) != null ? n.arg(0) : n.named("items")));
            values = new double[items.size()];
            colors = new int[items.size()];
            ids = new Object[items.size()];
            for (int i = 0; i < items.size(); i++) {
                final Object o = items.get(i);
                if (o instanceof Map) {
                    final Map<String, Object> m = AlkuGramLoomScript.castMap(o);
                    values[i] = AlkuGramLoomScript.toDouble(m.get("count") != null ? m.get("count") : m.get("value"));
                    colors[i] = host.color(m.get("color"), PALETTE[i % PALETTE.length]);
                    ids[i] = m.get("id");
                } else {
                    values[i] = AlkuGramLoomScript.toDouble(o);
                    colors[i] = PALETTE[i % PALETTE.length];
                    ids[i] = (long) i;
                }
            }
            if (selected >= values.length) {
                selected = -1;
            }
            center = n.named("text") == null ? "" : AlkuGramLoomScript.str(n.named("text"));
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            setMeasuredDimension(resolveSize(AndroidUtilities.dp(240), widthMeasureSpec), resolveSize(AndroidUtilities.dp(230) + getPaddingTop() + getPaddingBottom(), heightMeasureSpec));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            box.set(getPaddingLeft(), getPaddingTop(), getWidth() - getPaddingRight(), getHeight() - getPaddingBottom());
            drawPie(canvas, box, values, colors, selected, text, paint);
            // A donut: the hole carries the text.
            final float r = Math.min(box.width(), box.height()) / 2 - AndroidUtilities.dp(8);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(host.color("card"));
            boolean any = false;
            for (double v : values) {
                any |= v > 0;
            }
            if (any) {
                canvas.drawCircle(box.centerX(), box.centerY(), r * 0.42f, paint);
            }
            if (!center.isEmpty()) {
                text.setTypeface(AndroidUtilities.bold());
                text.setTextSize(AndroidUtilities.dp(center.length() > 8 ? 15 : 21));
                text.setColor(host.color("text"));
                final Paint.FontMetrics fm = text.getFontMetrics();
                final String shown = android.text.TextUtils.ellipsize(center, text, r * 0.8f, android.text.TextUtils.TruncateAt.END).toString();
                canvas.drawText(shown, box.centerX(), box.centerY() - (fm.ascent + fm.descent) / 2, text);
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                return true;
            }
            if (e.getAction() != MotionEvent.ACTION_UP) {
                return true;
            }
            final float dx = e.getX() - box.centerX(), dy = e.getY() - box.centerY();
            final float r = Math.min(box.width(), box.height()) / 2 - AndroidUtilities.dp(8);
            final double dist = Math.sqrt(dx * dx + dy * dy);
            if (dist > r + AndroidUtilities.dp(10) || dist < r * 0.42f) {
                return true;
            }
            double angle = Math.toDegrees(Math.atan2(dy, dx)) + 90;
            if (angle < 0) {
                angle += 360;
            }
            double total = 0;
            for (double v : values) {
                total += Math.max(0, v);
            }
            if (total <= 0) {
                return true;
            }
            double start = 0;
            for (int i = 0; i < values.length; i++) {
                final double sweep = Math.max(0, values[i]) / total * 360;
                if (angle >= start && angle < start + sweep) {
                    selected = selected == i ? -1 : i;
                    invalidate();
                    final AlkuGramLoomView.Holder h = AlkuGramLoomView.holder(this);
                    if (h != null) {
                        host.fireChange(h, ids[i]);
                    }
                    break;
                }
                start += sweep;
            }
            return true;
        }
    }

    // endregion
}
