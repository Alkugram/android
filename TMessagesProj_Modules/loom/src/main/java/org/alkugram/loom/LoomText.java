package org.alkugram.loom;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Build;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristic;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.AlignmentSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LineHeightSpan;
import android.text.style.MetricAffectingSpan;
import android.text.style.ReplacementSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.UnderlineSpan;
import android.util.LongSparseArray;

/**
 * Texts of a page laid out with Android's own shaping. Lengths in and out are points; layouts are built in pixels at
 * {@code scale} so text is drawn crisp. A layout is kept under the engine's `layout` id until forgetText.
 */
public final class LoomText {

    interface Images {
        /** Draws an inline image of a run, or nothing. */
        void drawInline(Canvas canvas, String name, float left, float top, float width, float height);
    }

    private static final class Laid {
        StaticLayout layout;
        int widthPx;
        /** The width its widest line needs, from the measure. */
        int needs;
        int signature;
        /** The last measure and its width: the engine may ask the same many times. */
        double maxWidth;
        double[] size;
    }

    private final LongSparseArray<Laid> cache = new LongSparseArray<>();
    private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    float scale = 1;
    int defaultColor = 0xff000000;
    Images images;

    void forget(long layout) {
        cache.remove(layout);
    }

    void forgetAll() {
        cache.clear();
    }

    /** width, height, baseline, last baseline, lines; all but lines in points. */
    double[] measure(LoomFrame.Text text) {
        Laid known = cache.get(text.layout);
        if (known != null && text.layout != 0 && known.size != null && known.maxWidth == text.maxWidth) {
            return known.size;
        }
        CharSequence chars = spans(text);
        int width;
        if (Double.isInfinite(text.maxWidth) || text.maxWidth <= 0) {
            width = (int) Math.ceil(Layout.getDesiredWidth(chars, paint)) + 1;
        } else {
            width = Math.max(1, (int) Math.round(text.maxWidth * scale));
        }
        StaticLayout layout = build(text, chars, width);
        float widest = 0;
        for (int i = 0; i < layout.getLineCount(); i++) {
            widest = Math.max(widest, layout.getLineWidth(i));
        }
        Laid laid = new Laid();
        laid.layout = layout;
        laid.widthPx = width;
        laid.needs = (int) Math.ceil(widest);
        laid.signature = signature(text);
        cache.put(text.layout, laid);
        int lines = layout.getLineCount();
        laid.maxWidth = text.maxWidth;
        laid.size = new double[]{
                Math.ceil(widest) / scale,
                layout.getHeight() / (double) scale,
                layout.getLineBaseline(0) / (double) scale,
                layout.getLineBaseline(lines - 1) / (double) scale,
                lines
        };
        return laid.size;
    }

    /** The index of the run at a point in the text's bounds, or -1. */
    int runAt(LoomFrame.Text text, double widthPt, double x, double y) {
        StaticLayout layout = layoutFor(text, (int) Math.round(widthPt * scale));
        float px = (float) (x * scale);
        float py = (float) (y * scale) - top(text, layout);
        if (py < 0 || py > layout.getHeight()) {
            return -1;
        }
        int line = layout.getLineForVertical((int) py);
        if (px < layout.getLineLeft(line) || px > layout.getLineRight(line)) {
            return -1;
        }
        int offset = layout.getOffsetForHorizontal(line, px);
        int at = 0;
        for (int i = 0; i < text.runs.length; i++) {
            int length = runLength(text.runs[i]);
            if (offset < at + length) {
                return i;
            }
            at += length;
        }
        return -1;
    }

    void draw(Canvas canvas, LoomFrame.Text text, float alpha) {
        // Rounded: pixels to points and back lose a hair, and a pixel less would cut the last letters.
        int width = Math.max(1, (int) Math.round(text.bw * scale));
        StaticLayout layout = layoutFor(text, width);
        canvas.save();
        canvas.translate((float) (text.bx * scale), (float) (text.by * scale) + top(text, layout));
        if (alpha < 1) {
            canvas.saveLayerAlpha(0, 0, layout.getWidth(), layout.getHeight(), (int) (alpha * 255));
        }
        layout.draw(canvas);
        if (alpha < 1) {
            canvas.restore();
        }
        canvas.restore();
    }

    // The text is centred down its bounds.
    private float top(LoomFrame.Text text, StaticLayout layout) {
        return Math.max(0, ((float) (text.bh * scale) - layout.getHeight()) / 2);
    }

    private StaticLayout layoutFor(LoomFrame.Text text, int width) {
        Laid laid = cache.get(text.layout);
        int signature = signature(text);
        // Bounds snapped to pixels may be one or two narrower than the measure.
        int needs = laid != null ? laid.needs : 0;
        if (width < needs && needs - width <= 2) {
            width = needs;
        }
        if (laid == null || laid.widthPx != width || laid.signature != signature) {
            if (laid == null) {
                laid = new Laid();
                cache.put(text.layout, laid);
            }
            laid.layout = build(text, spans(text), width);
            laid.widthPx = width;
            laid.signature = signature;
        }
        return laid.layout;
    }

    // Colors change without a new layout id, so the cache checks them.
    private static int signature(LoomFrame.Text text) {
        int h = 17;
        for (LoomFrame.Run run : text.runs) {
            h = h * 31 + run.color;
            h = h * 31 + run.flags;
        }
        return h * 31 + text.align;
    }

    private StaticLayout build(LoomFrame.Text text, CharSequence chars, int width) {
        Layout.Alignment alignment = text.align == 1 ? Layout.Alignment.ALIGN_CENTER
                : text.align == 2 ? Layout.Alignment.ALIGN_OPPOSITE : Layout.Alignment.ALIGN_NORMAL;
        paint.setTextSize(text.runs.length > 0 ? (float) (text.runs[0].font.size * scale) : 17 * scale);
        StaticLayout.Builder builder = StaticLayout.Builder.obtain(chars, 0, chars.length(), paint, width)
                .setAlignment(alignment)
                .setTextDirection(direction(text))
                .setIncludePad(false)
                .setLineSpacing(0, 1);
        if (text.maxLines > 0) {
            builder.setMaxLines(text.maxLines);
            builder.setEllipsize(text.truncation == 1 ? TextUtils.TruncateAt.MIDDLE
                    : text.truncation == 2 ? TextUtils.TruncateAt.START : TextUtils.TruncateAt.END);
            builder.setEllipsizedWidth(width);
        } else if (Double.isInfinite(text.maxWidth)) {
            builder.setMaxLines(1);
        }
        if (Build.VERSION.SDK_INT >= 28) {
            builder.setUseLineSpacingFromFallbacks(true);
        }
        return builder.build();
    }

    private static TextDirectionHeuristic direction(LoomFrame.Text text) {
        return text.rightToLeft ? TextDirectionHeuristics.FIRSTSTRONG_RTL : TextDirectionHeuristics.FIRSTSTRONG_LTR;
    }

    // Android aligns each paragraph to the side it starts from, which is the engine's "natural". Its start and end are
    // sides of the item, so a paragraph that reads the other way gets the opposite alignment.
    private static void keepSides(SpannableStringBuilder sb, LoomFrame.Text text) {
        if (text.align != 0 && text.align != 2) {
            return;
        }
        TextDirectionHeuristic direction = direction(text);
        int length = sb.length();
        for (int start = 0; start < length; ) {
            int end = TextUtils.indexOf(sb, '\n', start);
            end = end < 0 ? length : end + 1;
            if (direction.isRtl(sb, start, end - start) != text.rightToLeft) {
                sb.setSpan(new AlignmentSpan.Standard(text.align == 0 ? Layout.Alignment.ALIGN_OPPOSITE
                        : Layout.Alignment.ALIGN_NORMAL), start, end, Spanned.SPAN_PARAGRAPH);
            }
            start = end;
        }
    }

    private static int runLength(LoomFrame.Run run) {
        return run.image.isEmpty() ? run.text.length() : 1;
    }

    private CharSequence spans(LoomFrame.Text text) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (LoomFrame.Run run : text.runs) {
            int start = sb.length();
            if (!run.image.isEmpty()) {
                sb.append('\uFFFC');
                sb.setSpan(new InlineImage(run, scale, images), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }
            sb.append(run.text);
            int end = sb.length();
            if (end == start) {
                continue;
            }
            sb.setSpan(new AbsoluteSizeSpan(Math.round((float) (run.font.size * scale))), start, end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new FontSpan(typeface(run.font)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int color = run.color != 0 ? run.color : defaultColor;
            sb.setSpan(new ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if ((run.flags & 1) != 0) {
                sb.setSpan(new UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if ((run.flags & 2) != 0) {
                sb.setSpan(new StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        if (text.lineHeight > 0 && sb.length() > 0) {
            sb.setSpan(new FixedLineHeight((int) Math.round(text.lineHeight * scale)), 0, sb.length(),
                    Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        }
        keepSides(sb, text);
        return sb;
    }

    /** The app's own typefaces for text whose page names no family; null keeps the system's. */
    public interface Fonts {
        Typeface typeface(int weight);

        /** Room between letters for these typefaces, in ems. */
        default float letterSpacing() {
            return 0;
        }
    }

    /** Set once by the app; pages and fields of every view use it. */
    public static Fonts fonts;

    static Typeface typeface(LoomFrame.Font font) {
        boolean italic = (font.flags & 1) != 0;
        if (fonts != null && !italic && (font.flags & 2) == 0 && font.family.isEmpty()) {
            Typeface own = fonts.typeface(font.weight > 0 ? font.weight : 400);
            if (own != null) {
                return own;
            }
        }
        Typeface family = (font.flags & 2) != 0 ? Typeface.MONOSPACE
                : font.family.isEmpty() ? Typeface.DEFAULT : Typeface.create(font.family, Typeface.NORMAL);
        int weight = font.weight > 0 ? font.weight : 400;
        if (Build.VERSION.SDK_INT >= 28) {
            return Typeface.create(family, weight, italic);
        }
        int style = (weight >= 600 ? Typeface.BOLD : 0) | (italic ? Typeface.ITALIC : 0);
        return Typeface.create(family, style);
    }

    private static final class FontSpan extends MetricAffectingSpan {
        private final Typeface typeface;

        FontSpan(Typeface typeface) {
            this.typeface = typeface;
        }

        @Override
        public void updateMeasureState(TextPaint paint) {
            paint.setTypeface(typeface);
            paint.setLetterSpacing(fonts != null ? fonts.letterSpacing() : 0);
        }

        @Override
        public void updateDrawState(TextPaint paint) {
            paint.setTypeface(typeface);
            paint.setLetterSpacing(fonts != null ? fonts.letterSpacing() : 0);
        }
    }

    private static final class FixedLineHeight implements LineHeightSpan {
        private final int height;

        FixedLineHeight(int height) {
            this.height = height;
        }

        @Override
        public void chooseHeight(CharSequence text, int start, int end, int spanstartv, int lineHeight,
                                 Paint.FontMetricsInt fm) {
            int original = fm.descent - fm.ascent;
            if (original <= 0) {
                return;
            }
            int extra = height - original;
            fm.descent += extra / 2;
            fm.ascent = fm.descent - height;
            fm.top = fm.ascent;
            fm.bottom = fm.descent;
        }
    }

    private static final class InlineImage extends ReplacementSpan {
        private final LoomFrame.Run run;
        private final float scale;
        private final Images images;

        InlineImage(LoomFrame.Run run, float scale, Images images) {
            this.run = run;
            this.scale = scale;
            this.images = images;
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            return Math.round((float) (run.imageWidth * scale));
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom,
                         Paint paint) {
            if (images == null) {
                return;
            }
            float w = (float) (run.imageWidth * scale);
            float h = (float) (run.imageHeight * scale);
            Paint.FontMetrics m = paint.getFontMetrics();
            float centre = y + (m.ascent + m.descent) / 2;
            images.drawInline(canvas, run.image, x, centre - h / 2, w, h);
        }
    }
}
