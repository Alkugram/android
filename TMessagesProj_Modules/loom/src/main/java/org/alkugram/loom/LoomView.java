package org.alkugram.loom;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.util.LongSparseArray;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.OverScroller;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws a loom-rs page with Android's Canvas, text and input. The engine lays out and animates; this view plays what
 * each update says, scrolls the lists, runs the app's own controls (switches, sliders, segments, check boxes) and puts
 * a real EditText where the page has a field, so the keyboard and IME are Android's own.
 *
 * <p>Lengths from the engine are points; one point is {@code density} pixels.
 */
public class LoomView extends FrameLayout implements LoomHost.Drawing, LoomText.Images {

    private static final String TAG = "AlkuLoom";

    /** Images, inline images and the app's own content, by the name a page gives them. */
    public interface Resources {
        default Drawable image(String name) {
            return null;
        }

        /** One of the app's own views for a `Media`/content item, or null to draw nothing. */
        default View content(String name) {
            return null;
        }

        /** The size in points that content would like, or null for no wish. */
        default double[] contentSize(String name) {
            return null;
        }
    }

    /** Told when the page fails for good, so the screen can fall back to its Java version. */
    public interface Failure {
        void onPageFailed(String error);
    }

    private final float density;
    private final LoomText text = new LoomText();
    private LoomHost host;
    private LoomFrame frame;
    private Resources resources = new Resources() {
    };
    private Failure failure;
    private final Map<String, Integer> colors = new HashMap<>();
    private boolean dark;
    private int accent = 0xff3390ec;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private final float[] radii = new float[8];

    private final LongSparseArray<Double> scrolls = new LongSparseArray<>();
    private final LongSparseArray<LoomFrame.Item> byId = new LongSparseArray<>();
    private final LongSparseArray<EditText> fields = new LongSparseArray<>();
    private final LongSparseArray<View> contents = new LongSparseArray<>();
    private final HashMap<String, Drawable> drawables = new HashMap<>();

    private boolean frameQueued;
    private double now;
    private boolean ownsUpdate;

    public LoomView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        text.scale = density;
        text.images = this;
        setWillNotDraw(false);
        setClipChildren(true);
        ViewConfiguration config = ViewConfiguration.get(context);
        touchSlop = config.getScaledTouchSlop();
        maxFling = config.getScaledMaximumFlingVelocity();
        scroller = new OverScroller(context);
    }

    // ---- Setting it up ----

    public void setResources(Resources resources) {
        this.resources = resources;
        drawables.clear();
    }

    public void setFailure(Failure failure) {
        this.failure = failure;
    }

    /** Opens a page. Throws when the page can't run with this app (a missing function, another interface). */
    public LoomHost open(LoomHost.Page page, LoomHost.App app) throws LoomHost.LoomException {
        close();
        host = new LoomHost(page, app, this);
        applyTheme();
        if (getWidth() > 0) {
            host.check(LoomHost.nativeResize(host.handle, getWidth() / density, getHeight() / density, density), "resize");
        }
        wake();
        return host;
    }

    public LoomHost host() {
        return host;
    }

    public void close() {
        if (host != null) {
            host.free();
            host = null;
        }
        frame = null;
        byId.clear();
        scrolls.clear();
        for (int i = 0; i < fields.size(); i++) {
            removeView(fields.valueAt(i));
        }
        fields.clear();
        for (int i = 0; i < contents.size(); i++) {
            removeView(contents.valueAt(i));
        }
        contents.clear();
        text.forgetAll();
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        Choreographer.getInstance().removeFrameCallback(frameCallback);
        frameQueued = false;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (host != null) {
            wake();
        }
    }

    /**
     * Colors by name (the page's `.color(.name)`), ARGB. It must have `text`. `accent` tints the controls unless a
     * control has a tint of its own.
     */
    public void setTheme(Map<String, Integer> named, boolean dark) {
        colors.clear();
        colors.putAll(named);
        this.dark = dark;
        Integer a = named.get("accent");
        if (a != null) {
            accent = a;
        }
        Integer t = named.get("text");
        text.defaultColor = t != null ? t : (dark ? Color.WHITE : Color.BLACK);
        text.forgetAll();
        applyTheme();
    }

    private void applyTheme() {
        if (host == null) {
            return;
        }
        if (!colors.containsKey("text")) {
            colors.put("text", dark ? Color.WHITE : Color.BLACK);
        }
        String[] names = colors.keySet().toArray(new String[0]);
        int[] values = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            values[i] = colors.get(names[i]);
        }
        ViewConfiguration config = ViewConfiguration.get(getContext());
        double hold = ViewConfiguration.getLongPressTimeout() / 1000.0;
        double drag = config.getScaledTouchSlop() / density;
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        host.check(LoomHost.nativeTheme(host.handle, LoomHost.utf8All(names), values, new byte[0][], new double[0],
                new int[0], new double[0], dark, rtl, false, hold, drag), "theme");
        wake();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (host != null && w > 0 && h > 0) {
            host.check(LoomHost.nativeResize(host.handle, w / density, h / density, density), "resize");
            wake();
        }
    }

    // ---- Frames ----

    private final Choreographer.FrameCallback frameCallback = frameTimeNanos -> {
        frameQueued = false;
        runFrame(frameTimeNanos / 1e9);
    };

    @Override
    public void wake() {
        if (!frameQueued && host != null && !ownsUpdate) {
            frameQueued = true;
            Choreographer.getInstance().postFrameCallback(frameCallback);
        }
    }

    private final Runnable delayedWake = this::wake;

    private void runFrame(double time) {
        if (host == null || host.handle == 0) {
            return;
        }
        stepScroll(time);
        ownsUpdate = true;
        ByteBuffer buffer = LoomHost.nativeUpdate(host.handle, time, System.currentTimeMillis() / 1000.0);
        ownsUpdate = false;
        if (buffer == null) {
            fail("update");
            return;
        }
        now = time;
        frame = LoomFrame.read(buffer);
        byId.clear();
        for (LoomFrame.Item item : frame.items) {
            byId.put(item.id, item);
        }
        takeEvents();
        syncChildren();
        invalidate();
        boolean moving = frame.movingUntil >= time || flinging != 0 || hasSpinner;
        if (moving || (frame.next != Double.POSITIVE_INFINITY && frame.next <= time + 0.020)) {
            wake();
        } else if (frame.next != Double.POSITIVE_INFINITY) {
            long delay = (long) ((frame.next - LoomHost.now()) * 1000);
            removeCallbacks(delayedWake);
            postDelayed(delayedWake, Math.max(0, delay));
        }
    }

    private void fail(String what) {
        String error = LoomHost.nativeError();
        Log.e(TAG, "page failed in " + what + ": " + error);
        LoomHost failed = host;
        close();
        if (failure != null) {
            failure.onPageFailed(error);
        } else if (failed != null) {
            Log.e(TAG, "no fallback for a failed page");
        }
    }

    /** Takes every waiting event. Called after each call that can run the page. */
    public void takeEvents() {
        if (host == null || host.handle == 0) {
            return;
        }
        ByteBuffer buffer = LoomHost.nativeEvents(host.handle);
        if (buffer == null) {
            return;
        }
        List<LoomFrame.Event> events = LoomFrame.Event.readAll(buffer);
        for (LoomFrame.Event event : events) {
            switch (event.kind) {
                case LoomFrame.Event.SCROLL:
                    scrollTo(event.item, event.to, event.duration);
                    break;
                case LoomFrame.Event.FOCUS:
                    focusField(event.item);
                    break;
                case LoomFrame.Event.FAILED:
                    Log.e(TAG, "page await failed: " + event.arguments);
                    break;
                default:
                    break;
            }
            if (host == null) {
                return;
            }
            host.app.onEvent(host, event);
            if (host == null) {
                return; // the app closed the page from an event
            }
        }
    }

    // ---- Animations: the item always has its final value, the keys say how to get there ----

    private static double[] play(LoomFrame.Animation a, double time) {
        if (a.at.length == 0 || a.duration <= 0) {
            return null;
        }
        double elapsed = time - a.start;
        if (elapsed >= a.duration * a.times) {
            return null;
        }
        double part;
        if (elapsed <= 0) {
            part = 0;
        } else {
            double round = Math.floor(elapsed / a.duration);
            part = (elapsed - round * a.duration) / a.duration;
            if (a.reverses && ((long) round & 1) == 1) {
                part = 1 - part;
            }
        }
        int k = 0;
        while (k + 1 < a.at.length && a.at[k + 1] <= part) {
            k++;
        }
        if (k + 1 >= a.at.length) {
            return a.values[a.at.length - 1].clone();
        }
        double span = a.at[k + 1] - a.at[k];
        double x = span <= 0 ? 1 : (part - a.at[k]) / span;
        double[] c = a.curve[k];
        double y = a.curveKind[k] == 0 ? x : LoomHost.nativeCurveAt(a.curveKind[k], c[0], c[1], c[2], c[3], x);
        double[] out = new double[4];
        for (int i = 0; i < 4; i++) {
            out[i] = a.values[k][i] + (a.values[k + 1][i] - a.values[k][i]) * y;
        }
        return out;
    }

    /** What an item looks like now: its own values with its animations played over them. */
    private static final class Now {
        double x, y, w, h;
        double opacity = 1, fade = 1, offsetX, offsetY, shiftX, shiftY, scaleX = 1, scaleY = 1, growX = 1, growY = 1,
                rotation;
        int background;
        final double[] corners = new double[4];
        double value = Double.NaN;
    }

    private final Now nowItem = new Now();

    private Now animated(LoomFrame.Item it) {
        Now n = nowItem;
        n.x = it.x;
        n.y = it.y;
        n.w = it.width;
        n.h = it.height;
        LoomFrame.Style s = it.style;
        if (s != null) {
            n.opacity = s.opacity;
            n.fade = s.fade;
            n.offsetX = s.offsetX;
            n.offsetY = s.offsetY;
            n.shiftX = s.shiftX;
            n.shiftY = s.shiftY;
            n.scaleX = s.scaleX;
            n.scaleY = s.scaleY;
            n.growX = s.growX;
            n.growY = s.growY;
            n.rotation = s.rotation;
            n.background = s.background;
            System.arraycopy(s.corners, 0, n.corners, 0, 4);
        } else {
            n.opacity = n.fade = n.scaleX = n.scaleY = n.growX = n.growY = 1;
            n.offsetX = n.offsetY = n.shiftX = n.shiftY = n.rotation = 0;
            n.background = 0;
            n.corners[0] = n.corners[1] = n.corners[2] = n.corners[3] = 0;
        }
        n.value = Double.NaN;
        for (LoomFrame.Animation a : it.animations) {
            double[] v = play(a, now);
            if (v == null) {
                continue;
            }
            int m = a.components;
            switch (a.property) {
                case LoomFrame.P_FRAME:
                    if ((m & 1) != 0) n.x += v[0];
                    if ((m & 2) != 0) n.y += v[1];
                    if ((m & 4) != 0) n.w += v[2];
                    if ((m & 8) != 0) n.h += v[3];
                    break;
                case LoomFrame.P_OPACITY:
                    n.opacity = v[0];
                    break;
                case LoomFrame.P_FADE:
                    n.fade = v[0];
                    break;
                case LoomFrame.P_OFFSET:
                    if ((m & 1) != 0) n.offsetX = v[0];
                    if ((m & 2) != 0) n.offsetY = v[1];
                    break;
                case LoomFrame.P_SHIFT:
                    if ((m & 1) != 0) n.shiftX = v[0];
                    if ((m & 2) != 0) n.shiftY = v[1];
                    break;
                case LoomFrame.P_SCALE:
                    if ((m & 1) != 0) n.scaleX = v[0];
                    if ((m & 2) != 0) n.scaleY = v[1];
                    break;
                case LoomFrame.P_GROW:
                    if ((m & 1) != 0) n.growX = v[0];
                    if ((m & 2) != 0) n.growY = v[1];
                    break;
                case LoomFrame.P_ROTATION:
                    n.rotation = v[0];
                    break;
                case LoomFrame.P_CORNERS:
                    for (int i = 0; i < 4; i++) {
                        if ((m & (1 << i)) != 0) n.corners[i] = v[i];
                    }
                    break;
                case LoomFrame.P_BACKGROUND:
                    n.background = Color.argb(clamp255(v[0]), clamp255(v[1]), clamp255(v[2]), clamp255(v[3]));
                    break;
                case LoomFrame.P_VALUE:
                    n.value = v[0];
                    break;
                default:
                    break;
            }
        }
        return n;
    }

    private static int clamp255(double v) {
        return (int) Math.round(Math.max(0, Math.min(1, v)) * 255);
    }

    // ---- Drawing ----

    private boolean hasSpinner;

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        hasSpinner = false;
        if (frame == null || frame.items.length == 0) {
            return;
        }
        drawRange(canvas, 0, frame.items.length, 1);
    }

    private void drawRange(Canvas canvas, int from, int to, float alpha) {
        int i = from;
        while (i < to) {
            LoomFrame.Item it = frame.items[i];
            drawItem(canvas, i, it, alpha);
            i = Math.max(i + 1, it.end);
        }
    }

    private void drawItem(Canvas canvas, int index, LoomFrame.Item it, float parentAlpha) {
        Now n = animated(it);
        float x = px(n.x), y = px(n.y), w = px(n.w), h = px(n.h);
        if (it.stickyScroll != 0) {
            Double at = scrolls.get(it.stickyScroll);
            if (at != null) {
                float stuck = px(Math.min(Math.max(n.y, at + it.stickyInset), it.stickyLimit));
                y = Math.max(y, stuck);
            }
        }
        double opacity = n.opacity * n.fade;
        if (opacity <= 0.001) {
            return;
        }
        float alpha = (float) (parentAlpha * opacity);
        int save = canvas.save();
        canvas.translate(x, y);
        double ox = n.offsetX + n.shiftX, oy = n.offsetY + n.shiftY;
        if (ox != 0 || oy != 0) {
            canvas.translate(px(ox), px(oy));
        }
        LoomFrame.Style s = it.style;
        double sx = n.scaleX * n.growX, sy = n.scaleY * n.growY;
        if (sx != 1 || sy != 1 || n.rotation != 0) {
            float ax = w * (float) (s != null ? s.anchorX : 0.5), ay = h * (float) (s != null ? s.anchorY : 0.5);
            canvas.translate(ax, ay);
            if (n.rotation != 0) {
                canvas.rotate((float) n.rotation);
            }
            canvas.scale((float) sx, (float) sy);
            canvas.translate(-ax, -ay);
        }
        if (it.end == index + 1 && it.kind != LoomFrame.CONTROL) {
            // a leaf off the screen; the margin is for shadows and glyphs that stick out of their box
            float margin = px(24 + (s != null && s.hasShadow ? s.shadowRadius * 2 + Math.abs(s.shadowX) + Math.abs(s.shadowY) : 0));
            if (canvas.quickReject(-margin, -margin, w + margin, h + margin, Canvas.EdgeType.AA)) {
                canvas.restoreToCount(save);
                return;
            }
        }
        boolean layer = alpha < 0.999f && it.end > index + 1;
        if (layer) {
            canvas.saveLayerAlpha(0, 0, Math.max(1, w), Math.max(1, h), Math.round(alpha * 255));
        }
        float own = layer ? 1 : alpha;
        if (s != null) {
            drawStyle(canvas, s, n, w, h, own);
        }
        switch (it.kind) {
            case LoomFrame.TEXT:
                text.draw(canvas, it.text, own);
                break;
            case LoomFrame.IMAGE:
                drawImage(canvas, it.image, own);
                break;
            case LoomFrame.PATH:
                drawPath(canvas, it.path, own);
                break;
            case LoomFrame.CONTROL:
                drawControl(canvas, it, n, own);
                break;
            case LoomFrame.FIELD:
                drawFieldPlaceholder(canvas, it, own);
                break;
            default:
                break;
        }
        if (s != null && s.clips) {
            roundRect(0, 0, w, h, n.corners);
            canvas.clipPath(path);
        }
        if (it.kind == LoomFrame.SCROLL) {
            canvas.clipRect(0, 0, w, h);
            Double at = scrolls.get(it.id);
            double offset = at != null ? at : 0;
            if ((it.scroll.flags & LoomFrame.SCROLL_ACROSS) != 0) {
                canvas.translate(-px(offset), 0);
            } else {
                canvas.translate(0, -px(offset));
            }
        }
        drawRange(canvas, index + 1, it.end, layer ? 1 : alpha);
        canvas.restoreToCount(save);
    }

    private float px(double points) {
        return (float) (points * density);
    }

    private static int withAlpha(int color, float alpha) {
        if (alpha >= 0.999f) {
            return color;
        }
        return (color & 0x00ffffff) | (Math.round(Color.alpha(color) * alpha) << 24);
    }

    private void roundRect(float l, float t, float r, float b, double[] corners) {
        path.reset();
        float max = Math.min(r - l, b - t) / 2;
        for (int i = 0; i < 4; i++) {
            float c = Math.min(max, px(corners[i]));
            radii[i * 2] = c;
            radii[i * 2 + 1] = c;
        }
        rect.set(l, t, r, b);
        path.addRoundRect(rect, radii, Path.Direction.CW);
    }

    private void drawStyle(Canvas canvas, LoomFrame.Style s, Now n, float w, float h, float alpha) {
        boolean hasFill = Color.alpha(n.background) != 0 || s.gradientKind >= 0;
        if (s.hasShadow && hasFill && s.shadowOpacity > 0) {
            roundRect(0, 0, w, h, n.corners);
            fill.setShader(null);
            fill.setColor(withAlpha(n.background != 0 ? n.background : 0xff000000, alpha));
            int shadow = withAlpha(s.shadowColor, (float) (s.shadowOpacity * alpha));
            fill.setShadowLayer(Math.max(0.1f, px(s.shadowRadius)), px(s.shadowX), px(s.shadowY), shadow);
            canvas.drawPath(path, fill);
            fill.clearShadowLayer();
        }
        if (hasFill) {
            roundRect(0, 0, w, h, n.corners);
            fill.setShader(null);
            if (Color.alpha(n.background) != 0) {
                fill.setColor(withAlpha(n.background, alpha));
                canvas.drawPath(path, fill);
            }
            if (s.gradientKind >= 0 && s.stopsColor.length >= 2) {
                int[] cs = new int[s.stopsColor.length];
                float[] at = new float[cs.length];
                for (int i = 0; i < cs.length; i++) {
                    cs[i] = withAlpha(s.stopsColor[i], alpha);
                    at[i] = (float) s.stopsAt[i];
                }
                Shader shader;
                if (s.gradientKind == 1) {
                    float r = (float) Math.max(1, Math.hypot((s.gex - s.gsx) * w, (s.gey - s.gsy) * h));
                    shader = new RadialGradient((float) s.gsx * w, (float) s.gsy * h, r, cs, at, Shader.TileMode.CLAMP);
                } else if (s.gradientKind == 2) {
                    shader = new SweepGradient((float) s.gsx * w, (float) s.gsy * h, cs, at);
                } else {
                    shader = new LinearGradient((float) s.gsx * w, (float) s.gsy * h, (float) s.gex * w,
                            (float) s.gey * h, cs, at, Shader.TileMode.CLAMP);
                }
                fill.setShader(shader);
                fill.setColor(0xff000000);
                canvas.drawPath(path, fill);
                fill.setShader(null);
            }
        }
        if (s.hasBorder && Color.alpha(s.borderColor) != 0) {
            float bw = px(Math.max(Math.max(s.borderLeft, s.borderRight), Math.max(s.borderTop, s.borderBottom)));
            if (bw > 0) {
                float half = bw / 2;
                roundRect(half, half, w - half, h - half, n.corners);
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(bw);
                stroke.setColor(withAlpha(s.borderColor, alpha));
                stroke.setPathEffect(s.dash > 0 ? new DashPathEffect(new float[]{px(s.dash), px(s.gap)}, 0) : null);
                canvas.drawPath(path, stroke);
                stroke.setPathEffect(null);
            }
        }
    }

    private Drawable drawable(String name) {
        if (drawables.containsKey(name)) {
            return drawables.get(name);
        }
        Drawable d = resources.image(name);
        if (d != null) {
            d = d.mutate();
        }
        drawables.put(name, d);
        return d;
    }

    private void drawImage(Canvas canvas, LoomFrame.Image image, float alpha) {
        Drawable d = drawable(image.name);
        if (d == null) {
            return;
        }
        float l = px(image.bx), t = px(image.by), bw = px(image.bw), bh = px(image.bh);
        float iw = d.getIntrinsicWidth() > 0 ? d.getIntrinsicWidth() : bw;
        float ih = d.getIntrinsicHeight() > 0 ? d.getIntrinsicHeight() : bh;
        float dw = bw, dh = bh;
        if (image.fit == 1 || image.fit == 2) { // inside, fill
            float k = image.fit == 1 ? Math.min(bw / iw, bh / ih) : Math.max(bw / iw, bh / ih);
            dw = iw * k;
            dh = ih * k;
        } else if (image.fit == 3) {
            dw = iw;
            dh = ih;
        }
        float dl = l + (bw - dw) / 2, dt = t + (bh - dh) / 2;
        d.setBounds(Math.round(dl), Math.round(dt), Math.round(dl + dw), Math.round(dt + dh));
        d.setColorFilter(image.tint != 0 ? new PorterDuffColorFilter(image.tint, PorterDuff.Mode.SRC_IN) : null);
        d.setAlpha(Math.round(alpha * 255));
        canvas.save();
        if (image.fit == 2) {
            canvas.clipRect(l, t, l + bw, t + bh);
        }
        d.draw(canvas);
        canvas.restore();
    }

    @Override
    public void drawInline(Canvas canvas, String name, float left, float top, float width, float height) {
        Drawable d = drawable(name);
        if (d != null) {
            d.setColorFilter(null);
            d.setAlpha(255);
            d.setBounds(Math.round(left), Math.round(top), Math.round(left + width), Math.round(top + height));
            d.draw(canvas);
        }
    }

    private void drawPath(Canvas canvas, LoomFrame.PathData p, float alpha) {
        path.reset();
        int point = 0;
        for (byte step : p.steps) {
            switch (step) {
                case 0:
                    path.moveTo(px(p.points[point * 2]), px(p.points[point * 2 + 1]));
                    point++;
                    break;
                case 1:
                    path.lineTo(px(p.points[point * 2]), px(p.points[point * 2 + 1]));
                    point++;
                    break;
                case 2:
                    path.cubicTo(px(p.points[point * 2]), px(p.points[point * 2 + 1]),
                            px(p.points[point * 2 + 2]), px(p.points[point * 2 + 3]),
                            px(p.points[point * 2 + 4]), px(p.points[point * 2 + 5]));
                    point += 3;
                    break;
                default:
                    path.close();
                    break;
            }
        }
        path.setFillType(p.evenOdd ? Path.FillType.EVEN_ODD : Path.FillType.WINDING);
        if (Color.alpha(p.fill) != 0) {
            fill.setShader(null);
            fill.setColor(withAlpha(p.fill, alpha));
            canvas.drawPath(path, fill);
        }
        if (Color.alpha(p.line) != 0 && p.lineWidth > 0) {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(px(p.lineWidth));
            stroke.setColor(withAlpha(p.line, alpha));
            stroke.setStrokeCap(p.lineEnd == 1 ? Paint.Cap.ROUND : p.lineEnd == 2 ? Paint.Cap.SQUARE : Paint.Cap.BUTT);
            stroke.setStrokeJoin(p.lineJoin == 1 ? Paint.Join.ROUND : p.lineJoin == 2 ? Paint.Join.BEVEL
                    : Paint.Join.MITER);
            canvas.drawPath(path, stroke);
        }
    }

    // ---- The app's own controls ----

    // Sizes in points: an iOS look for `look: "ios"`, Android's otherwise.
    private double[] controlSize(LoomFrame.Control c, double maxWidth) {
        boolean ios = ios(c);
        double wide = Double.isInfinite(maxWidth) ? 200 : maxWidth;
        switch (c.kind) {
            case LoomFrame.SWITCH:
                return ios ? new double[]{51, 31} : new double[]{40, 24};
            case LoomFrame.CHECK_BOX:
            case LoomFrame.RADIO_BUTTON:
                return new double[]{22, 22};
            case LoomFrame.SLIDER:
                return new double[]{wide, 28};
            case LoomFrame.PROGRESS:
                return new double[]{wide, 4};
            case LoomFrame.SPINNER:
                return new double[]{24, 24};
            case LoomFrame.SEGMENTS:
                return new double[]{wide, ios ? 32 : 36};
            default:
                return new double[]{wide, 36};
        }
    }

    private boolean iosControls;

    /** Draws the app's controls as iOS draws them (a skin's choice), or as Android does. */
    public void setIosControls(boolean ios) {
        iosControls = ios;
        invalidate();
    }

    private boolean ios(LoomFrame.Control c) {
        return c.look.isEmpty() ? iosControls : "ios".equals(c.look);
    }

    private int tintOf(LoomFrame.Control c) {
        return c.tint != 0 ? c.tint : accent;
    }

    private void drawControl(Canvas canvas, LoomFrame.Item it, Now n, float alpha) {
        LoomFrame.Control c = it.control;
        boolean ios = ios(c);
        double value = !Double.isNaN(n.value) ? n.value : c.value;
        Grip grip = this.grip;
        if (grip != null && grip.item == it.id && grip.slides) {
            value = grip.value;
        }
        float l = px(c.bx), t = px(c.by), w = px(c.bw), h = px(c.bh);
        int tint = withAlpha(tintOf(c), alpha * ((it.flags & LoomFrame.IS_DISABLED) != 0 ? 0.5f : 1));
        int track = withAlpha(dark ? 0xff39393d : 0xffe9e9eb, alpha);
        fill.setShader(null);
        switch (c.kind) {
            case LoomFrame.SWITCH: {
                float part = (float) Math.max(0, Math.min(1, value));
                float sh = ios ? px(31) : px(14), sw = ios ? px(51) : px(34);
                float top = t + (h - sh) / 2, left = l + (w - sw) / 2;
                fill.setColor(blend(track, tint, part));
                rect.set(left, top, left + sw, top + sh);
                canvas.drawRoundRect(rect, sh / 2, sh / 2, fill);
                float knob = ios ? px(27) : px(20);
                float kx = left + (ios ? px(2) : -px(3)) + part * (sw - knob + (ios ? -px(4) : px(6)));
                float ky = t + (h - knob) / 2;
                fill.setColor(withAlpha(ios || part < 0.5f ? 0xffffffff : tint, alpha));
                fill.setShadowLayer(px(1.5), 0, px(1), withAlpha(0x40000000, alpha));
                canvas.drawOval(kx, ky, kx + knob, ky + knob, fill);
                fill.clearShadowLayer();
                break;
            }
            case LoomFrame.CHECK_BOX:
            case LoomFrame.RADIO_BUTTON: {
                boolean on = value >= 0.5 || c.mixed;
                float size = Math.min(w, h), cx = l + w / 2, cy = t + h / 2;
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(px(2));
                stroke.setStrokeCap(Paint.Cap.ROUND);
                if (c.kind == LoomFrame.RADIO_BUTTON) {
                    stroke.setColor(on ? tint : withAlpha(0xff8e8e93, alpha));
                    canvas.drawCircle(cx, cy, size / 2 - px(1), stroke);
                    if (on) {
                        fill.setColor(tint);
                        canvas.drawCircle(cx, cy, size / 2 - px(5), fill);
                    }
                } else {
                    rect.set(cx - size / 2 + px(1), cy - size / 2 + px(1), cx + size / 2 - px(1), cy + size / 2 - px(1));
                    if (on) {
                        fill.setColor(tint);
                        canvas.drawRoundRect(rect, px(4), px(4), fill);
                        stroke.setColor(withAlpha(0xffffffff, alpha));
                        path.reset();
                        if (c.mixed) {
                            path.moveTo(cx - size / 4, cy);
                            path.lineTo(cx + size / 4, cy);
                        } else {
                            path.moveTo(cx - size / 4, cy);
                            path.lineTo(cx - size / 12, cy + size / 5);
                            path.lineTo(cx + size / 4, cy - size / 5);
                        }
                        canvas.drawPath(path, stroke);
                    } else {
                        stroke.setColor(withAlpha(0xff8e8e93, alpha));
                        canvas.drawRoundRect(rect, px(4), px(4), stroke);
                    }
                }
                break;
            }
            case LoomFrame.SLIDER:
            case LoomFrame.PROGRESS: {
                double span = c.max - c.min;
                float part = (float) Math.max(0, Math.min(1, span > 0 ? (value - c.min) / span : value));
                float bar = px(4), cy = t + h / 2;
                float knob = c.kind == LoomFrame.SLIDER ? px(ios ? 28 : 20) : 0;
                float from = l + knob / 2, to = l + w - knob / 2;
                fill.setColor(track);
                rect.set(from, cy - bar / 2, to, cy + bar / 2);
                canvas.drawRoundRect(rect, bar / 2, bar / 2, fill);
                fill.setColor(tint);
                rect.set(from, cy - bar / 2, from + (to - from) * part, cy + bar / 2);
                canvas.drawRoundRect(rect, bar / 2, bar / 2, fill);
                if (knob > 0) {
                    float kx = from + (to - from) * part;
                    fill.setColor(withAlpha(ios ? 0xffffffff : tintOf(c), alpha));
                    fill.setShadowLayer(px(2), 0, px(1), withAlpha(0x40000000, alpha));
                    canvas.drawCircle(kx, cy, knob / 2, fill);
                    fill.clearShadowLayer();
                }
                break;
            }
            case LoomFrame.SPINNER: {
                hasSpinner = true;
                float size = Math.min(w, h) - px(4);
                float cx = l + w / 2, cy = t + h / 2;
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(px(2.5));
                stroke.setStrokeCap(Paint.Cap.ROUND);
                stroke.setColor(tint);
                float angle = (float) ((System.nanoTime() / 1e9 * 360) % 360);
                rect.set(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2);
                canvas.drawArc(rect, angle, 270, false, stroke);
                break;
            }
            case LoomFrame.SEGMENTS: {
                int count = Math.max(1, c.titles.length);
                fill.setColor(withAlpha(dark ? 0xff1c1c1e : 0xffeeeef0, alpha));
                rect.set(l, t, l + w, t + h);
                float r = ios ? px(9) : h / 2;
                canvas.drawRoundRect(rect, r, r, fill);
                float cell = w / count;
                float chosen = (float) Math.max(0, Math.min(count - 1, value));
                fill.setColor(withAlpha(ios ? (dark ? 0xff636366 : 0xffffffff) : tintOf(c), alpha));
                rect.set(l + chosen * cell + px(2), t + px(2), l + (chosen + 1) * cell - px(2), t + h - px(2));
                canvas.drawRoundRect(rect, r - px(2), r - px(2), fill);
                textPaint.setTextSize(px(13));
                textPaint.setTextAlign(Paint.Align.CENTER);
                for (int i = 0; i < c.titles.length; i++) {
                    boolean selected = Math.round(chosen) == i;
                    int color = ios ? colorOr("text", dark ? 0xffffffff : 0xff000000)
                            : selected ? 0xffffffff : colorOr("text", 0xff000000);
                    textPaint.setColor(withAlpha(color, alpha));
                    textPaint.setFakeBoldText(selected);
                    Paint.FontMetrics fm = textPaint.getFontMetrics();
                    canvas.drawText(c.titles[i], l + cell * (i + 0.5f), t + h / 2 - (fm.ascent + fm.descent) / 2,
                            textPaint);
                }
                textPaint.setFakeBoldText(false);
                break;
            }
            default:
                break;
        }
    }

    private int colorOr(String name, int fallback) {
        Integer c = colors.get(name);
        return c != null ? c : fallback;
    }

    private static int blend(int a, int b, float part) {
        return Color.argb(
                Math.round(Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * part),
                Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * part),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * part),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * part));
    }

    // The EditText draws the field; nothing here unless it is missing.
    private void drawFieldPlaceholder(Canvas canvas, LoomFrame.Item it, float alpha) {
    }

    // ---- What the engine asks about sizes ----

    @Override
    public double[] measureText(LoomFrame.Text t) {
        return text.measure(t);
    }

    @Override
    public int textAt(LoomFrame.Text t, double width, double height, double x, double y) {
        return text.runAt(t, width, x, y);
    }

    @Override
    public void forgetText(long layout) {
        text.forget(layout);
    }

    @Override
    public double[] measure(int kind, double maxWidth, double maxHeight, LoomWire.Reader r) {
        switch (kind) {
            case LoomFrame.IMAGE: {
                LoomFrame.Image image = LoomFrame.Image.read(r);
                Drawable d = drawable(image.name);
                if (d == null || d.getIntrinsicWidth() <= 0) {
                    return null;
                }
                return new double[]{d.getIntrinsicWidth() / density, d.getIntrinsicHeight() / density};
            }
            case LoomFrame.CONTROL:
                return controlSize(LoomFrame.Control.read(r), maxWidth);
            case LoomFrame.FIELD: {
                LoomFrame.Field f = LoomFrame.Field.read(r);
                double size = f.font.size > 0 ? f.font.size : 17;
                int lines = Math.max(1, f.maxLines == 0 ? 1 : Math.min(f.maxLines, 1));
                return new double[]{Double.isInfinite(maxWidth) ? 200 : maxWidth, Math.ceil(size * 1.3 * lines) + 8};
            }
            case LoomFrame.CONTENT: {
                LoomFrame.Content c = LoomFrame.Content.read(r);
                return resources.contentSize(c.name);
            }
            default:
                return null;
        }
    }

    // ---- Fields and content: Android's own views placed where the page says ----

    private void syncChildren() {
        ArrayList<Long> seenFields = new ArrayList<>();
        ArrayList<Long> seenContent = new ArrayList<>();
        for (int i = 0; i < frame.items.length; i++) {
            LoomFrame.Item it = frame.items[i];
            if ((it.flags & LoomFrame.IS_LEAVING) != 0) {
                continue;
            }
            if (it.kind == LoomFrame.FIELD) {
                seenFields.add(it.id);
                EditText edit = fields.get(it.id);
                if (edit == null) {
                    edit = makeField(it.id);
                    fields.put(it.id, edit);
                    addView(edit);
                }
                updateField(edit, it, i);
            } else if (it.kind == LoomFrame.CONTENT) {
                View view = contents.get(it.id);
                if (view == null) {
                    view = resources.content(it.content.name);
                    if (view == null) {
                        continue;
                    }
                    contents.put(it.id, view);
                    addView(view);
                }
                seenContent.add(it.id);
                place(view, i, it.content.bx, it.content.by, it.content.bw, it.content.bh);
            }
        }
        for (int i = fields.size() - 1; i >= 0; i--) {
            if (!seenFields.contains(fields.keyAt(i))) {
                removeView(fields.valueAt(i));
                fields.removeAt(i);
            }
        }
        for (int i = contents.size() - 1; i >= 0; i--) {
            if (!seenContent.contains(contents.keyAt(i))) {
                removeView(contents.valueAt(i));
                contents.removeAt(i);
            }
        }
    }

    /**
     * Lays the page out now, without a window, and tells where its content went: by name, left, top, width and height
     * in points. Used for pages that only place things.
     */
    public Map<String, double[]> contentRects() throws LoomHost.LoomException {
        runFrame(LoomHost.now());
        if (host == null || frame == null || host.failed()) {
            throw new LoomHost.LoomException("the page can't run");
        }
        Map<String, double[]> rects = new HashMap<>();
        for (LoomFrame.Item it : frame.items) {
            if (it.kind != LoomFrame.CONTENT || (it.flags & LoomFrame.IS_LEAVING) != 0) {
                continue;
            }
            double x = it.x + it.content.bx, y = it.y + it.content.by;
            for (int i = it.parent; i >= 0; i = frame.items[i].parent) {
                x += frame.items[i].x;
                y += frame.items[i].y;
            }
            rects.put(it.content.name, new double[]{x, y, it.content.bw, it.content.bh});
        }
        return rects;
    }

    // Where an item is in the view: its frame plus every parent's, less the scrolling around it.
    private void place(View view, int index, double bx, double by, double bw, double bh) {
        double x = bx, y = by;
        int i = index;
        while (i != LoomFrame.NO_INDEX && i >= 0) {
            LoomFrame.Item it = frame.items[i];
            x += it.x;
            y += it.y;
            int parent = it.parent;
            if (parent >= 0 && frame.items[parent].kind == LoomFrame.SCROLL) {
                Double at = scrolls.get(frame.items[parent].id);
                if (at != null) {
                    if ((frame.items[parent].scroll.flags & LoomFrame.SCROLL_ACROSS) != 0) {
                        x -= at;
                    } else {
                        y -= at;
                    }
                }
            }
            i = parent;
        }
        LayoutParams lp = (LayoutParams) view.getLayoutParams();
        int w = Math.round(px(bw)), h = Math.round(px(bh));
        if (lp == null) {
            lp = new LayoutParams(w, h);
        }
        int gravity = Gravity.TOP | Gravity.START;
        // every scrolled frame comes here: a layout is requested only when something changed
        if (view.getLayoutParams() == null || lp.width != w || lp.height != h || lp.gravity != gravity) {
            lp.width = w;
            lp.height = h;
            lp.gravity = gravity;
            view.setLayoutParams(lp);
        }
        view.setTranslationX(px(x));
        view.setTranslationY(px(y));
    }

    private boolean settingField;

    private EditText makeField(long id) {
        EditText edit = new EditText(getContext());
        edit.setBackground(null);
        edit.setPadding(0, 0, 0, 0);
        edit.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        edit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!settingField && host != null) {
                    host.check(LoomHost.nativeChanged(host.handle, LoomHost.now(), id, LoomWire.encode(s.toString()),
                            false), "field");
                    takeEvents();
                    wake();
                }
            }
        });
        edit.setOnEditorActionListener((v, actionId, event) -> {
            if (host != null) {
                host.check(LoomHost.nativeChanged(host.handle, LoomHost.now(), id,
                        LoomWire.encode(v.getText().toString()), true), "field done");
                takeEvents();
                wake();
            }
            return false;
        });
        edit.setOnFocusChangeListener((v, focused) -> {
            if (focused && host != null) {
                LoomHost.nativeFocus(host.handle, LoomHost.now(), 1, id);
                takeEvents();
                wake();
            }
        });
        return edit;
    }

    private void updateField(EditText edit, LoomFrame.Item it, int index) {
        LoomFrame.Field f = it.field;
        if (!edit.hasFocus() && !edit.getText().toString().equals(f.text)) {
            settingField = true;
            edit.setText(f.text);
            settingField = false;
        }
        edit.setHint(f.placeholder);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(f.font.size > 0 ? f.font.size : 17));
        edit.setTypeface(LoomText.typeface(f.font));
        int color = f.color != 0 ? f.color : colorOr("text", 0xff000000);
        edit.setTextColor(color);
        edit.setHintTextColor(withAlpha(color, 0.4f));
        int type = InputType.TYPE_CLASS_TEXT;
        if (f.secret) {
            type |= InputType.TYPE_TEXT_VARIATION_PASSWORD;
        }
        if (f.maxLines != 1) {
            type |= InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        }
        if (edit.getInputType() != type) {
            edit.setInputType(type);
        }
        edit.setImeOptions(f.maxLines == 1 ? EditorInfo.IME_ACTION_DONE : EditorInfo.IME_ACTION_NONE);
        place(edit, index, f.bx, f.by, f.bw, f.bh);
    }

    private void focusField(long item) {
        EditText edit = fields.get(item);
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (edit != null) {
            edit.requestFocus();
            imm.showSoftInput(edit, 0);
        } else {
            View focused = findFocus();
            if (focused != null) {
                imm.hideSoftInputFromWindow(focused.getWindowToken(), 0);
                focused.clearFocus();
            }
        }
    }

    // ---- Touch: the engine first, then the lists it says to scroll ----

    private final int touchSlop;
    private final int maxFling;
    private final OverScroller scroller;
    private VelocityTracker velocity;
    private final long[] result = new long[4];
    private float downX, downY;
    private long touchScroll;
    private boolean scrolling;
    private boolean keeps;
    private double scrollStart;
    private long flinging;

    private static final class Grip {
        long item;
        boolean slides;
        double value;
        double was;
    }

    private Grip grip;

    private boolean sendPointer(int action, MotionEvent e) {
        if (host == null) {
            return false;
        }
        int status = LoomHost.nativePointer(host.handle, action, 1, e.getPointerId(0), 0, e.getX() / density,
                e.getY() / density, LoomHost.now(), result);
        if (status == LoomHost.PAGE_FAILED) {
            fail("pointer");
            return false;
        }
        takeEvents();
        wake();
        return true;
    }

    // A drag that starts on one of the app's own views scrolls the page all the same.
    private MotionEvent childDown;

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dropChildDown();
                childDown = MotionEvent.obtain(e);
                return false;
            case MotionEvent.ACTION_MOVE:
                if (childDown != null && e.getPointerCount() == 1 && Math.abs(e.getY() - childDown.getY()) > touchSlop
                        && Math.abs(e.getY() - childDown.getY()) > Math.abs(e.getX() - childDown.getX())) {
                    onTouchEvent(childDown);
                    dropChildDown();
                    return true;
                }
                return false;
            default:
                dropChildDown();
                return false;
        }
    }

    private void dropChildDown() {
        if (childDown != null) {
            childDown.recycle();
            childDown = null;
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (host == null) {
            return false;
        }
        if (velocity == null) {
            velocity = VelocityTracker.obtain();
        }
        velocity.addMovement(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (flinging != 0) {
                    scroller.forceFinished(true);
                    flinging = 0;
                }
                downX = e.getX();
                downY = e.getY();
                scrolling = false;
                if (!sendPointer(0 /* move */, e) || !sendPointer(1 /* down */, e)) {
                    return false;
                }
                keeps = (result[0] & 2) != 0;
                touchScroll = result[2];
                grip = null;
                LoomFrame.Item item = byId.get(result[1]);
                if (item != null && item.kind == LoomFrame.CONTROL && (item.flags & LoomFrame.IS_DISABLED) == 0) {
                    grip = new Grip();
                    grip.item = item.id;
                    grip.was = item.control.value;
                    grip.value = item.control.value;
                }
                if (keeps || grip != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - downX, dy = e.getY() - downY;
                if (scrolling) {
                    LoomFrame.Item list = byId.get(touchScroll);
                    if (list != null) {
                        boolean across = (list.scroll.flags & LoomFrame.SCROLL_ACROSS) != 0;
                        double at = scrollStart - (across ? dx : dy) / density;
                        setScroll(list, rubber(list, at), at);
                    }
                    return true;
                }
                if (grip != null && sliding(grip, e)) {
                    return true;
                }
                LoomFrame.Item list = touchScroll != 0 ? byId.get(touchScroll) : null;
                boolean across = list != null && (list.scroll.flags & LoomFrame.SCROLL_ACROSS) != 0;
                float along = across ? Math.abs(dx) : Math.abs(dy);
                long keptFlag = across ? 4 : 8;
                if (list != null && !keeps && (result[0] & keptFlag) == 0 && along > touchSlop) {
                    sendPointer(5 /* cancel */, e);
                    grip = null;
                    scrolling = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    Double at = scrolls.get(list.id);
                    scrollStart = (at != null ? at : 0) + (across ? dx : dy) / density;
                    return true;
                }
                sendPointer(0 /* move */, e);
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (scrolling) {
                    velocity.computeCurrentVelocity(1000, maxFling);
                    LoomFrame.Item list = byId.get(touchScroll);
                    if (list != null) {
                        boolean across = (list.scroll.flags & LoomFrame.SCROLL_ACROSS) != 0;
                        fling(list, -(across ? velocity.getXVelocity() : velocity.getYVelocity()) / density);
                    }
                    scrolling = false;
                } else {
                    sendPointer(2 /* up */, e);
                    finishGrip(e);
                }
                velocity.recycle();
                velocity = null;
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                if (!scrolling) {
                    sendPointer(5, e);
                } else {
                    LoomFrame.Item list = byId.get(touchScroll);
                    if (list != null) {
                        fling(list, 0);
                    }
                }
                scrolling = false;
                grip = null;
                if (velocity != null) {
                    velocity.recycle();
                    velocity = null;
                }
                return true;
            }
            default:
                return true;
        }
    }

    // A slider follows the finger, a switch slides; both report through loom_view_changed.
    private boolean sliding(Grip g, MotionEvent e) {
        LoomFrame.Item item = byId.get(g.item);
        if (item == null) {
            return false;
        }
        LoomFrame.Control c = item.control;
        if (c.kind != LoomFrame.SLIDER) {
            return false;
        }
        float dx = e.getX() - downX;
        if (!g.slides && Math.abs(dx) < touchSlop) {
            return false;
        }
        g.slides = true;
        float[] origin = originOf(item);
        double knob = ios(c) ? 28 : 20;
        double from = origin[0] / density + c.bx + knob / 2, width = c.bw - knob;
        double part = Math.max(0, Math.min(1, (e.getX() / density - from) / Math.max(1, width)));
        double value = c.min + part * (c.max - c.min);
        if (c.step > 0) {
            value = c.min + Math.round((value - c.min) / c.step) * c.step;
        }
        if (value != g.value) {
            g.value = value;
            host.check(LoomHost.nativeChanged(host.handle, LoomHost.now(), item.id, LoomWire.encode(value), false),
                    "slider");
            takeEvents();
            wake();
        }
        return true;
    }

    private void finishGrip(MotionEvent e) {
        Grip g = grip;
        grip = null;
        if (g == null || host == null) {
            return;
        }
        LoomFrame.Item item = byId.get(g.item);
        if (item == null) {
            return;
        }
        LoomFrame.Control c = item.control;
        float[] origin = originOf(item);
        float lx = e.getX() - origin[0] - px(c.bx), ly = e.getY() - origin[1] - px(c.by);
        boolean inside = lx >= -touchSlop && ly >= -touchSlop && lx <= px(c.bw) + touchSlop
                && ly <= px(c.bh) + touchSlop;
        Object value = null;
        if (c.flips() && inside) {
            boolean was = g.was >= 0.5;
            boolean on = c.kind == LoomFrame.RADIO_BUTTON || !was;
            if (on != was) {
                value = on;
            }
        } else if (c.kind == LoomFrame.SEGMENTS && inside && c.titles.length > 0) {
            int index = (int) Math.max(0, Math.min(c.titles.length - 1, lx / (px(c.bw) / c.titles.length)));
            if (index != Math.round(g.was)) {
                value = (double) index;
            }
        } else if (c.kind == LoomFrame.SLIDER && g.slides) {
            host.check(LoomHost.nativeChanged(host.handle, LoomHost.now(), item.id, LoomWire.encode(g.value), true),
                    "slider");
        }
        if (value != null) {
            host.check(LoomHost.nativeChanged(host.handle, LoomHost.now(), item.id, LoomWire.encode(value), true),
                    "control");
        }
        takeEvents();
        wake();
    }

    // Where an item's frame starts in the view, in pixels.
    private float[] originOf(LoomFrame.Item target) {
        int index = -1;
        for (int i = 0; i < frame.items.length; i++) {
            if (frame.items[i] == target) {
                index = i;
                break;
            }
        }
        double x = 0, y = 0;
        int i = index;
        while (i >= 0) {
            LoomFrame.Item it = frame.items[i];
            x += it.x;
            y += it.y;
            int parent = it.parent;
            if (parent >= 0 && frame.items[parent].kind == LoomFrame.SCROLL) {
                Double at = scrolls.get(frame.items[parent].id);
                if (at != null) {
                    if ((frame.items[parent].scroll.flags & LoomFrame.SCROLL_ACROSS) != 0) {
                        x -= at;
                    } else {
                        y -= at;
                    }
                }
            }
            i = parent;
        }
        return new float[]{px(x), px(y)};
    }

    private static double rubber(LoomFrame.Item list, double at) {
        double min = list.scroll.min, max = Math.max(min, list.scroll.max);
        if (at < min) {
            return min - Math.min(120, Math.sqrt(min - at) * 6);
        }
        if (at > max) {
            return max + Math.min(120, Math.sqrt(at - max) * 6);
        }
        return at;
    }

    private void setScroll(LoomFrame.Item list, double at, double rest) {
        scrolls.put(list.id, at);
        reportScroll(list, at);
        if (host != null) {
            host.check(LoomHost.nativeScrolled(host.handle, LoomHost.now(), list.id, at, rest), "scrolled");
        }
        syncPlacements();
        wake();
        invalidate();
    }

    private void syncPlacements() {
        if (frame != null && (fields.size() > 0 || contents.size() > 0)) {
            syncChildren();
        }
    }

    // Flings and bounces back, in points; OverScroller works in whole units, so pixels are used inside it.
    private boolean flingAcross;

    private void fling(LoomFrame.Item list, double velocityPt) {
        Double current = scrolls.get(list.id);
        double at = current != null ? current : 0;
        double min = list.scroll.min, max = Math.max(min, list.scroll.max);
        flingAcross = (list.scroll.flags & LoomFrame.SCROLL_ACROSS) != 0;
        int start = Math.round(px(at));
        if (at < min || at > max) {
            int target = Math.round(px(at < min ? min : max));
            scroller.startScroll(0, start, 0, target - start, 300);
        } else {
            scroller.fling(0, start, 0, Math.round(px(velocityPt)), 0, 0, Math.round(px(min)), Math.round(px(max)),
                    0, Math.round(px(60)));
        }
        flinging = list.id;
        double rest = scroller.getFinalY() / density;
        host.check(LoomHost.nativeScrolled(host.handle, LoomHost.now(), list.id, at, rest), "scrolled");
        wake();
    }

    private void scrollTo(long item, double to, double duration) {
        LoomFrame.Item list = byId.get(item);
        if (list == null || list.scroll == null) {
            scrolls.put(item, to);
            return;
        }
        Double current = scrolls.get(item);
        double at = current != null ? current : 0;
        if (duration <= 0) {
            setScroll(list, to, to);
            return;
        }
        flingAcross = (list.scroll.flags & LoomFrame.SCROLL_ACROSS) != 0;
        scroller.forceFinished(true);
        int start = Math.round(px(at));
        scroller.startScroll(0, start, 0, Math.round(px(to)) - start, (int) (duration * 1000));
        flinging = item;
        host.check(LoomHost.nativeScrolled(host.handle, LoomHost.now(), item, at, to), "scrolled");
        wake();
    }

    /** The page's own vertical list moved: how far it is from its top, in points. */
    protected void onScrolled(double fromTop) {
    }

    private void reportScroll(LoomFrame.Item list, double at) {
        if ((list.scroll.flags & LoomFrame.SCROLL_ACROSS) != 0) {
            return;
        }
        for (int parent = list.parent; parent >= 0; parent = frame.items[parent].parent) {
            if (frame.items[parent].kind == LoomFrame.SCROLL) {
                return;
            }
        }
        onScrolled(at - list.scroll.min);
    }

    /** Scrolls the page's own vertical list to its top. */
    public void scrollToTop() {
        if (host == null || frame == null) {
            return;
        }
        for (LoomFrame.Item item : frame.items) {
            if (item.kind == LoomFrame.SCROLL && (item.scroll.flags & LoomFrame.SCROLL_ACROSS) == 0) {
                scrollTo(item.id, item.scroll.min, 0.35);
                return;
            }
        }
    }

    private void stepScroll(double time) {
        if (flinging == 0) {
            return;
        }
        LoomFrame.Item list = byId.get(flinging);
        boolean more = scroller.computeScrollOffset();
        double at = scroller.getCurrY() / density;
        double rest = scroller.getFinalY() / density;
        if (list != null) {
            scrolls.put(flinging, at);
            reportScroll(list, at);
            if (host != null) {
                host.check(LoomHost.nativeScrolled(host.handle, time, flinging, at, more ? rest : at), "scrolled");
            }
            syncPlacements();
        }
        if (!more) {
            flinging = 0;
        }
    }

    /** For tests and the demo: the last update. */
    public LoomFrame lastFrame() {
        return frame;
    }
}
