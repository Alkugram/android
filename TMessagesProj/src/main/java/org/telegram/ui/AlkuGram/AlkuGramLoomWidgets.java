package org.telegram.ui.AlkuGram;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader.TileMode;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextPaint;
import android.text.TextWatcher;
import android.util.Base64;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import org.telegram.messenger.AlkuGramQueues;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.ui.AlkuGram.AlkuGramLoomScript.Binding;
import org.telegram.ui.AlkuGram.AlkuGramLoomScript.Mod;
import org.telegram.ui.AlkuGram.AlkuGramLoomScript.VNode;
import org.telegram.ui.Components.EditTextBoldCursor;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** AlkuGram: the Loom controls that have no ready Telegram counterpart, drawn by hand in the Telegram theme. */
final class AlkuGramLoomWidgets {

    private AlkuGramLoomWidgets() {
    }

    private static AlkuGramLoomView.Holder holder(View v) {
        return AlkuGramLoomView.holder(v);
    }

    // region Particles

    /** .particles(birthRate:, lifetime:, velocity:, direction:, …): a CAEmitterLayer-like effect (snow). */
    static final class Particles extends View {
        private final AlkuGramLoomView host;
        private final ArrayList<float[]> particles = new ArrayList<>();
        private final Random random = new Random();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint glyphPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private float birthRate = 5, lifetime = 10, velocity = 40, velocityRange, direction = 90, emissionRange, scale = 0.3f, scaleRange, spinRange, alpha = 1, ex = 0.5f, ey;
        private String shape = "point", glyph;
        private int color = 0xffffffff;
        private long lastFrame;
        private float pending;

        Particles(Context context, AlkuGramLoomView host) {
            super(context);
            this.host = host;
            glyphPaint.setTextAlign(Paint.Align.CENTER);
        }

        private static float f(Mod m, String name, float fallback) {
            final Object v = m.named(name);
            return v == null ? fallback : (float) AlkuGramLoomScript.toDouble(v);
        }

        void configure(Mod m) {
            if (m == null) {
                return;
            }
            birthRate = f(m, "birthRate", 5);
            lifetime = Math.max(0.1f, f(m, "lifetime", 10));
            velocity = f(m, "velocity", 40);
            velocityRange = f(m, "velocityRange", 0);
            direction = f(m, "direction", 90);
            emissionRange = f(m, "emissionRange", 0);
            scale = f(m, "scale", 0.3f);
            scaleRange = f(m, "scaleRange", 0);
            spinRange = f(m, "spinRange", 0);
            alpha = Math.max(0, Math.min(1, f(m, "alpha", 1)));
            ex = f(m, "x", 0.5f);
            ey = f(m, "y", 0);
            shape = m.named("shape") == null ? "point" : AlkuGramLoomScript.str(m.named("shape"));
            color = host.color(m.named("color"), 0xffffffff);
            final String image = m.named("image") == null ? "circle.fill" : AlkuGramLoomScript.str(m.named("image"));
            glyph = image.startsWith("circle") ? null : LoomImage.glyph(image, "❄︎");
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final long now = SystemClock.elapsedRealtime();
            final float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1000f);
            lastFrame = now;
            final int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) {
                return;
            }
            pending += birthRate * dt;
            while (pending >= 1 && particles.size() < 400) {
                pending -= 1;
                final float angle = (float) Math.toRadians(direction + (random.nextFloat() - 0.5f) * emissionRange * 2);
                final float v = AndroidUtilities.dp(velocity + (random.nextFloat() - 0.5f) * velocityRange * 2);
                final float x = shape.equals("line") ? random.nextFloat() * w : ex * w;
                final float y = ey * h - AndroidUtilities.dp(8);
                final float s = Math.max(0.02f, scale + (random.nextFloat() - 0.5f) * scaleRange * 2);
                particles.add(new float[]{x, y, (float) Math.cos(angle) * v, (float) Math.sin(angle) * v, 0, s, (random.nextFloat() - 0.5f) * spinRange * 2, 0});
            }
            final float size = AndroidUtilities.dp(40);
            for (int i = particles.size() - 1; i >= 0; i--) {
                final float[] p = particles.get(i);
                p[0] += p[2] * dt;
                p[1] += p[3] * dt;
                p[4] += dt;
                p[7] += p[6] * dt;
                if (p[4] > lifetime || p[1] > h + size || p[0] < -size || p[0] > w + size) {
                    particles.remove(i);
                    continue;
                }
                final float fade = Math.min(1, Math.min(p[4] / 0.4f, (lifetime - p[4]) / 0.8f));
                final int a = (int) (Color.alpha(color) * alpha * Math.max(0, fade));
                final float r = size * p[5] / 2;
                if (glyph == null) {
                    paint.setColor(color);
                    paint.setAlpha(a);
                    canvas.drawCircle(p[0], p[1], r, paint);
                } else {
                    glyphPaint.setColor(color);
                    glyphPaint.setAlpha(a);
                    glyphPaint.setTextSize(r * 2);
                    canvas.save();
                    canvas.rotate((float) Math.toDegrees(p[7]), p[0], p[1]);
                    canvas.drawText(glyph, p[0], p[1] + r * 0.7f, glyphPaint);
                    canvas.restore();
                }
            }
            if (isAttachedToWindow() && getVisibility() == VISIBLE) {
                postInvalidateOnAnimation();
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            lastFrame = 0;
            invalidate();
        }
    }

    // endregion

    // region Image

    private static final LruCache<String, Bitmap> imageCache = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    /** Image(name | https URL | data: URI): SF Symbol names map to Telegram icons or plain glyphs. */
    static final class LoomImage extends View {
        private final AlkuGramLoomView host;
        private String source;
        private Drawable drawable;
        private Bitmap bitmap;
        private String glyph;
        private int tint;
        private boolean fill;
        private float glyphSize;
        private final TextPaint glyphPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF rect = new RectF();
        private final Rect src = new Rect();

        LoomImage(Context context, AlkuGramLoomView host) {
            super(context);
            this.host = host;
            glyphPaint.setTextAlign(Paint.Align.CENTER);
        }

        private static final HashMap<String, Integer> ICONS = new HashMap<>();
        private static final HashMap<String, String> GLYPHS = new HashMap<>();

        static {
            final Object[][] icons = {
                {"bell", R.drawable.msg_notifications}, {"bell.fill", R.drawable.msg_notifications}, {"bell.badge", R.drawable.msg_notifications},
                {"chevron.right", R.drawable.msg_arrowright}, {"checkmark", R.drawable.checkbig},
                {"speaker.wave.2", R.drawable.msg_unmute}, {"speaker.wave.3", R.drawable.msg_unmute}, {"speaker.slash", R.drawable.msg_mute},
                {"bubble.left", R.drawable.msg_discussion}, {"bubble.left.fill", R.drawable.msg_discussion}, {"message", R.drawable.msg_discussion},
                {"list.bullet", R.drawable.msg_list}, {"paintpalette", R.drawable.msg_palette}, {"paintpalette.fill", R.drawable.msg_palette},
                {"paintbrush", R.drawable.msg_colors}, {"paintbrush.fill", R.drawable.msg_colors}, {"sun.max", R.drawable.msg_brightness_high},
                {"sun.max.fill", R.drawable.msg_brightness_high}, {"globe", R.drawable.msg_language}, {"textformat", R.drawable.msg_text_outlined},
                {"textformat.size", R.drawable.msg_text_outlined}, {"person", R.drawable.msg_contacts}, {"person.crop.circle", R.drawable.msg_contacts},
                {"person.crop.circle.fill", R.drawable.msg_contacts}, {"person.2", R.drawable.msg_groups}, {"person.2.fill", R.drawable.msg_groups},
                {"info.circle", R.drawable.msg_info}, {"trash", R.drawable.msg_delete}, {"trash.fill", R.drawable.msg_delete},
                {"doc.on.doc", R.drawable.msg_copy}, {"square.and.arrow.up", R.drawable.msg_share}, {"gear", R.drawable.msg_settings},
                {"gearshape", R.drawable.msg_settings}, {"gearshape.fill", R.drawable.msg_settings}, {"magnifyingglass", R.drawable.msg_search},
                {"link", R.drawable.msg_link}, {"photo", R.drawable.msg_photos}, {"photo.on.rectangle", R.drawable.msg_photos},
                {"chart.bar", R.drawable.msg_stats}, {"chart.bar.fill", R.drawable.msg_stats}, {"chart.xyaxis.line", R.drawable.msg_stats},
                {"waveform.path.ecg", R.drawable.msg_stats}, {"line.3.horizontal", R.drawable.msg_reorder}, {"calendar", R.drawable.msg_calendar2},
                {"pencil", R.drawable.msg_edit}, {"lock", R.drawable.msg_secret}, {"lock.fill", R.drawable.msg_secret},
                {"arrowshape.turn.up.right", R.drawable.msg_forward}, {"at", R.drawable.msg_mention}, {"pin", R.drawable.msg_pin},
                {"pin.fill", R.drawable.msg_pin}, {"archivebox", R.drawable.msg_archive}, {"bookmark", R.drawable.msg_saved},
                {"bookmark.fill", R.drawable.msg_saved}, {"star", R.drawable.msg_fave}, {"gift", R.drawable.msg_gift_premium},
                {"gift.fill", R.drawable.msg_gift_premium}, {"music.note", R.drawable.msg_tone_on}, {"folder", R.drawable.msg_folders},
                {"folder.fill", R.drawable.msg_folders}, {"arrow.clockwise", R.drawable.msg_retry}, {"plus", R.drawable.msg_add},
                {"xmark", R.drawable.msg_close}, {"paperplane", R.drawable.msg_send}, {"paperplane.fill", R.drawable.msg_send},
                {"megaphone", R.drawable.msg_channel}, {"megaphone.fill", R.drawable.msg_channel}, {"face.smiling", R.drawable.msg_sticker},
                {"theatermasks", R.drawable.msg_theme}, {"slider.horizontal.3", R.drawable.msg_customize}, {"person.crop.square", R.drawable.msg_contact},
            };
            for (Object[] pair : icons) {
                ICONS.put((String) pair[0], (Integer) pair[1]);
            }
            final String[][] glyphs = {
                {"snowflake", "❄︎"}, {"circle.fill", "●"}, {"circle", "○"}, {"sparkles", "✦"}, {"star.fill", "★"},
                {"heart.fill", "♥"}, {"heart", "♡"}, {"wind", "≋"}, {"arrow.down", "↓"}, {"arrow.up", "↑"},
                {"arrow.left", "←"}, {"arrow.right", "→"}, {"iphone", "▯"}, {"dock.rectangle", "▭"}, {"capsule.fill", "⬬"},
                {"cloud.snow.fill", "❄︎"}, {"lightbulb.fill", "✺"}, {"drop.fill", "◆"}, {"circle.lefthalf.filled", "◐"},
                {"hand.tap", "☝︎"}, {"hand.tap.fill", "☝︎"}, {"checkmark.circle.fill", "✔︎"}, {"xmark.circle.fill", "✖︎"},
                {"play.fill", "▶︎"}, {"pause.fill", "❚❚"}, {"stop.fill", "■"}, {"square.fill", "■"}, {"square", "□"},
                {"triangle.fill", "▲"}, {"moon.fill", "☾"}, {"sun.min", "☼"}, {"music.note.list", "♫"}, {"flag.fill", "⚑"},
                {"exclamationmark.triangle", "⚠︎"}, {"questionmark.circle", "?"}, {"plus.circle.fill", "⊕"}, {"minus.circle.fill", "⊖"},
                {"chevron.left", "‹"}, {"chevron.down", "⌄"}, {"chevron.up", "⌃"}, {"ellipsis", "…"}, {"bolt.fill", "⚡︎"},
            };
            for (String[] pair : glyphs) {
                GLYPHS.put(pair[0], pair[1]);
            }
        }

        static String glyph(String name, String fallback) {
            final String g = GLYPHS.get(name);
            return g != null ? g : fallback;
        }

        void set(Object value, int tint, String contentMode, float fontSize) {
            final String name = value == null ? "" : AlkuGramLoomScript.str(value);
            this.tint = tint;
            this.fill = "fill".equals(contentMode);
            this.glyphSize = fontSize > 0 ? fontSize : 18;
            if (!name.equals(source)) {
                source = name;
                drawable = null;
                bitmap = null;
                glyph = null;
                if (name.startsWith("https://") || name.startsWith("data:")) {
                    final Bitmap cached = imageCache.get(name);
                    if (cached != null) {
                        bitmap = cached;
                    } else {
                        load(name);
                    }
                } else if (name.startsWith("http://")) {
                    // Plain http is not loaded (as on iOS).
                } else {
                    final Integer icon = ICONS.get(name);
                    if (icon == null && name.endsWith(".fill")) {
                        final Integer outlined = ICONS.get(name.substring(0, name.length() - 5));
                        if (outlined != null) {
                            drawable = ContextCompat.getDrawable(getContext(), outlined).mutate();
                        }
                    } else if (icon != null) {
                        drawable = ContextCompat.getDrawable(getContext(), icon).mutate();
                    }
                    if (drawable == null) {
                        glyph = glyph(name, glyph(name.replace(".fill", ""), "●"));
                    }
                }
                requestLayout();
            }
            if (drawable != null) {
                drawable.setColorFilter(new PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN));
            }
            invalidate();
        }

        private void load(String url) {
            AlkuGramQueues.net.postRunnable(() -> {
                Bitmap result = null;
                try {
                    byte[] bytes;
                    if (url.startsWith("data:")) {
                        final int comma = url.indexOf(',');
                        bytes = comma < 0 ? new byte[0] : Base64.decode(url.substring(comma + 1), Base64.DEFAULT);
                    } else {
                        final HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
                        connection.setConnectTimeout(15000);
                        connection.setReadTimeout(15000);
                        try (InputStream in = connection.getInputStream()) {
                            final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                            final byte[] buffer = new byte[16384];
                            int n;
                            while ((n = in.read(buffer)) > 0 && out.size() < 8 * 1024 * 1024) {
                                out.write(buffer, 0, n);
                            }
                            bytes = out.toByteArray();
                        } finally {
                            connection.disconnect();
                        }
                    }
                    final BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
                    final BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inSampleSize = 1;
                    while (bounds.outWidth / options.inSampleSize > 1024 || bounds.outHeight / options.inSampleSize > 1024) {
                        options.inSampleSize *= 2;
                    }
                    result = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                } catch (Throwable e) {
                    FileLog.e("AlkuGramLoom image: " + e.getMessage());
                }
                final Bitmap loaded = result;
                AndroidUtilities.runOnUIThread(() -> {
                    if (loaded != null) {
                        imageCache.put(url, loaded);
                    }
                    if (url.equals(source)) {
                        bitmap = loaded;
                        requestLayout();
                        invalidate();
                    }
                });
            });
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int w, h;
            if (bitmap != null) {
                w = AndroidUtilities.dp(Math.min(bitmap.getWidth(), 120));
                h = bitmap.getWidth() == 0 ? w : w * bitmap.getHeight() / bitmap.getWidth();
            } else {
                w = h = AndroidUtilities.dp(glyphSize + 4);
            }
            setMeasuredDimension(resolveSize(w + getPaddingLeft() + getPaddingRight(), widthMeasureSpec), resolveSize(h + getPaddingTop() + getPaddingBottom(), heightMeasureSpec));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final int l = getPaddingLeft(), t = getPaddingTop();
            final int w = getWidth() - l - getPaddingRight(), h = getHeight() - t - getPaddingBottom();
            if (w <= 0 || h <= 0) {
                return;
            }
            if (bitmap != null) {
                final float bw = bitmap.getWidth(), bh = bitmap.getHeight();
                final float scale = fill ? Math.max(w / bw, h / bh) : Math.min(w / bw, h / bh);
                final float dw = bw * scale, dh = bh * scale;
                rect.set(l + (w - dw) / 2, t + (h - dh) / 2, l + (w + dw) / 2, t + (h + dh) / 2);
                canvas.save();
                canvas.clipRect(l, t, l + w, t + h);
                src.set(0, 0, bitmap.getWidth(), bitmap.getHeight());
                canvas.drawBitmap(bitmap, src, rect, bitmapPaint);
                canvas.restore();
            } else if (drawable != null) {
                final int iw = drawable.getIntrinsicWidth() > 0 ? drawable.getIntrinsicWidth() : w, ih = drawable.getIntrinsicHeight() > 0 ? drawable.getIntrinsicHeight() : h;
                final float scale = Math.min((float) w / iw, (float) h / ih);
                final int dw = (int) (iw * scale), dh = (int) (ih * scale);
                drawable.setBounds(l + (w - dw) / 2, t + (h - dh) / 2, l + (w + dw) / 2, t + (h + dh) / 2);
                drawable.draw(canvas);
            } else if (glyph != null) {
                glyphPaint.setColor(tint);
                glyphPaint.setTextSize(Math.min(w, h) * 0.85f);
                final Paint.FontMetrics fm = glyphPaint.getFontMetrics();
                canvas.drawText(glyph, l + w / 2f, t + h / 2f - (fm.ascent + fm.descent) / 2, glyphPaint);
            }
        }
    }

    // endregion

    // region Progress

    static final class ProgressBar extends View {
        private float fraction;
        private int color, track;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        ProgressBar(Context context, AlkuGramLoomView host) {
            super(context);
        }

        void set(float fraction, int color, int track) {
            this.fraction = fraction;
            this.color = color;
            this.track = track;
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            setMeasuredDimension(resolveSize(AndroidUtilities.dp(100), widthMeasureSpec), resolveSize(AndroidUtilities.dp(4), heightMeasureSpec));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final float h = getHeight(), r = h / 2;
            rect.set(0, 0, getWidth(), h);
            paint.setColor(track);
            canvas.drawRoundRect(rect, r, r, paint);
            if (fraction > 0) {
                rect.set(0, 0, Math.max(h, getWidth() * fraction), h);
                paint.setColor(color);
                canvas.drawRoundRect(rect, r, r, paint);
            }
        }
    }

    // endregion

    // region Segments

    /** Segments(titles:, binding: $x | selected:, compact:): a segmented control. */
    static final class Segments extends View {
        private final AlkuGramLoomView host;
        private final ArrayList<String> titles = new ArrayList<>();
        private int selected;
        private boolean compact;
        private float animated = -1;
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        Segments(Context context, AlkuGramLoomView host) {
            super(context);
            this.host = host;
            text.setTextAlign(Paint.Align.CENTER);
        }

        void set(VNode n, AlkuGramLoomView.Style s) {
            titles.clear();
            for (Object t : AlkuGramLoomScript.iterate(n.named("titles") != null ? n.named("titles") : n.arg(0))) {
                titles.add(AlkuGramLoomScript.str(t));
            }
            final Object bound = n.named("binding") != null ? n.named("binding") : n.named("selection");
            final Object value = bound instanceof Binding ? ((Binding) bound).get() : n.named("selected");
            selected = (int) AlkuGramLoomScript.toDouble(value);
            compact = AlkuGramLoomScript.truthy(n.named("compact"));
            if (animated < 0) {
                animated = selected;
            }
            requestLayout();
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            text.setTextSize(AndroidUtilities.dp(compact ? 13 : 14));
            float w = 0;
            for (String t : titles) {
                w = Math.max(w, text.measureText(t));
            }
            final int width = (int) ((w + AndroidUtilities.dp(24)) * Math.max(1, titles.size()));
            setMeasuredDimension(resolveSize(width + getPaddingLeft() + getPaddingRight(), widthMeasureSpec), resolveSize(AndroidUtilities.dp(compact ? 30 : 34) + getPaddingTop() + getPaddingBottom(), heightMeasureSpec));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final int n = titles.size();
            if (n == 0) {
                return;
            }
            final float l = getPaddingLeft(), t = getPaddingTop(), w = getWidth() - l - getPaddingRight(), h = getHeight() - t - getPaddingBottom();
            final float r = AndroidUtilities.dp(compact ? 8 : 9);
            rect.set(l, t, l + w, t + h);
            paint.setColor(host.dark ? 0x33767680 : 0x1f767680);
            canvas.drawRoundRect(rect, r, r, paint);
            final float segment = w / n;
            if (Math.abs(animated - selected) > 0.01f) {
                animated += (selected - animated) * 0.3f;
                invalidate();
            } else {
                animated = selected;
            }
            if (selected >= 0 && selected < n) {
                final float inset = AndroidUtilities.dp(2);
                rect.set(l + segment * animated + inset, t + inset, l + segment * (animated + 1) - inset, t + h - inset);
                paint.setColor(host.dark ? 0xff636366 : 0xffffffff);
                paint.setShadowLayer(AndroidUtilities.dp(2), 0, AndroidUtilities.dp(1), host.dark ? 0 : 0x22000000);
                canvas.drawRoundRect(rect, r - inset, r - inset, paint);
                paint.clearShadowLayer();
            }
            final int textColor = host.color("text");
            for (int i = 0; i < n; i++) {
                text.setColor(textColor);
                text.setTypeface(i == selected ? AndroidUtilities.bold() : null);
                final String title = TextUtilsEllipsize(titles.get(i), segment - AndroidUtilities.dp(8));
                final Paint.FontMetrics fm = text.getFontMetrics();
                canvas.drawText(title, l + segment * (i + 0.5f), t + h / 2 - (fm.ascent + fm.descent) / 2, text);
            }
        }

        private String TextUtilsEllipsize(String s, float width) {
            return android.text.TextUtils.ellipsize(s, text, width, android.text.TextUtils.TruncateAt.END).toString();
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                return true;
            }
            if (event.getAction() == MotionEvent.ACTION_UP && !titles.isEmpty()) {
                final float w = getWidth() - getPaddingLeft() - getPaddingRight();
                final int index = Math.max(0, Math.min(titles.size() - 1, (int) ((event.getX() - getPaddingLeft()) / (w / titles.size()))));
                final AlkuGramLoomView.Holder h = holder(this);
                if (h == null || index == selected || h.style.disabled) {
                    return true;
                }
                selected = index;
                invalidate();
                final Object bound = h.node.named("binding") != null ? h.node.named("binding") : h.node.named("selection");
                if (bound instanceof Binding) {
                    ((Binding) bound).set((long) index);
                }
                host.fireChange(h, (long) index);
                return true;
            }
            return super.onTouchEvent(event);
        }
    }

    // endregion

    // region Color picker

    /** ColorPicker(color: hex | $hex): hue and saturation on a plane, brightness on a bar under it. */
    static final class ColorPlane extends View {
        private final AlkuGramLoomView host;
        private final float[] hsv = {210, 0.8f, 0.8f};
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF plane = new RectF(), bar = new RectF();
        private int dragging;
        private String lastHex;

        ColorPlane(Context context, AlkuGramLoomView host) {
            super(context);
            this.host = host;
        }

        void set(VNode n) {
            final Object raw = n.named("color") != null ? n.named("color") : n.arg(0);
            final Object value = raw instanceof Binding ? ((Binding) raw).get() : raw;
            final String hex = AlkuGramLoomScript.str(value);
            if (dragging == 0 && !hex.equals(lastHex)) {
                final Integer c = hex.startsWith("#") ? AlkuGramLoomView.parseHex(hex) : null;
                if (c != null) {
                    Color.colorToHSV(c, hsv);
                }
                lastHex = hex;
            }
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            setMeasuredDimension(resolveSize(AndroidUtilities.dp(280), widthMeasureSpec), resolveSize(AndroidUtilities.dp(196) + getPaddingTop() + getPaddingBottom(), heightMeasureSpec));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final float l = getPaddingLeft(), t = getPaddingTop(), w = getWidth() - l - getPaddingRight();
            final float h = getHeight() - t - getPaddingBottom();
            final float barH = AndroidUtilities.dp(28), gap = AndroidUtilities.dp(14), r = AndroidUtilities.dp(10);
            plane.set(l, t, l + w, t + h - barH - gap);
            bar.set(l, plane.bottom + gap, l + w, plane.bottom + gap + barH);
            final int[] hues = new int[7];
            for (int i = 0; i < 7; i++) {
                hues[i] = Color.HSVToColor(new float[]{i * 60f, 1, hsv[2]});
            }
            paint.setShader(new LinearGradient(plane.left, 0, plane.right, 0, hues, null, TileMode.CLAMP));
            canvas.drawRoundRect(plane, r, r, paint);
            final int gray = Color.HSVToColor(new float[]{0, 0, hsv[2]});
            paint.setShader(new LinearGradient(0, plane.top, 0, plane.bottom, gray & 0x00ffffff, gray, TileMode.CLAMP));
            canvas.drawRoundRect(plane, r, r, paint);
            paint.setShader(new LinearGradient(bar.left, 0, bar.right, 0, 0xff000000, Color.HSVToColor(new float[]{hsv[0], hsv[1], 1}), TileMode.CLAMP));
            canvas.drawRoundRect(bar, barH / 2, barH / 2, paint);
            paint.setShader(null);
            final float px = plane.left + hsv[0] / 360f * plane.width(), py = plane.bottom - hsv[1] * plane.height();
            knob(canvas, px, py, Color.HSVToColor(hsv));
            knob(canvas, bar.left + barH / 2 + hsv[2] * (bar.width() - barH), bar.centerY(), Color.HSVToColor(hsv));
        }

        private void knob(Canvas canvas, float x, float y, int fill) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xffffffff);
            paint.setShadowLayer(AndroidUtilities.dp(2), 0, AndroidUtilities.dp(1), 0x44000000);
            canvas.drawCircle(x, y, AndroidUtilities.dp(12), paint);
            paint.clearShadowLayer();
            paint.setColor(fill);
            canvas.drawCircle(x, y, AndroidUtilities.dp(9), paint);
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            final float x = e.getX(), y = e.getY();
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = plane.contains(x, y) ? 1 : y >= bar.top - AndroidUtilities.dp(8) ? 2 : 0;
                    if (dragging != 0) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                        apply(x, y, false);
                    }
                    return dragging != 0;
                case MotionEvent.ACTION_MOVE:
                    apply(x, y, false);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    apply(x, y, true);
                    dragging = 0;
                    return true;
            }
            return true;
        }

        private void apply(float x, float y, boolean end) {
            if (dragging == 1) {
                hsv[0] = Math.max(0, Math.min(359.9f, (x - plane.left) / plane.width() * 360f));
                hsv[1] = Math.max(0, Math.min(1, (plane.bottom - y) / plane.height()));
            } else if (dragging == 2) {
                final float barH = bar.height();
                hsv[2] = Math.max(0, Math.min(1, (x - bar.left - barH / 2) / (bar.width() - barH)));
            } else {
                return;
            }
            invalidate();
            final String hex = AlkuGramLoomView.toHex(Color.HSVToColor(hsv));
            if (hex.equals(lastHex) && !end) {
                return;
            }
            lastHex = hex;
            final AlkuGramLoomView.Holder h = holder(this);
            if (h == null) {
                return;
            }
            final Object raw = h.node.named("color");
            if (raw instanceof Binding) {
                ((Binding) raw).set(hex);
            }
            host.fireChange(h, hex);
        }
    }

    // endregion

    // region Code field

    /** CodeField(count:, code: $code).onTap { … }: one box per character; onTap runs when it is full. */
    static final class CodeField extends FrameLayout {
        private final AlkuGramLoomView host;
        private final LinearLayout boxes;
        private final EditTextBoldCursor input;
        private int count = 6;
        private boolean updating;

        CodeField(Context context, AlkuGramLoomView host) {
            super(context);
            this.host = host;
            boxes = new LinearLayout(context);
            boxes.setOrientation(LinearLayout.HORIZONTAL);
            addView(boxes, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            input = new EditTextBoldCursor(context);
            input.setBackground(null);
            input.setAlpha(0.01f);
            input.setCursorVisible(false);
            input.setInputType(InputType.TYPE_CLASS_NUMBER);
            input.setImeOptions(EditorInfo.IME_ACTION_DONE);
            addView(input, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            input.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int c, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int c) {
                }

                @Override
                public void afterTextChanged(Editable e) {
                    if (updating) {
                        return;
                    }
                    final String code = e.toString();
                    drawBoxes(code);
                    final AlkuGramLoomView.Holder h = holder(CodeField.this);
                    if (h == null) {
                        return;
                    }
                    final Object bound = h.node.named("code") != null ? h.node.named("code") : h.node.named("text");
                    if (bound instanceof Binding) {
                        ((Binding) bound).set(code);
                    }
                    host.fireChange(h, code);
                    if (code.length() >= count && h.style.onTap != null) {
                        host.doc.run(h.style.onTap, null);
                    }
                }
            });
            setOnClickListener(v -> {
                input.requestFocus();
                AndroidUtilities.showKeyboard(input);
            });
        }

        void set(VNode n, AlkuGramLoomView.Style s) {
            count = Math.max(1, Math.min(12, (int) AlkuGramLoomScript.toDouble(n.named("count") != null ? n.named("count") : 6)));
            input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(count)});
            final Object bound = n.named("code") != null ? n.named("code") : n.named("text");
            String code = AlkuGramLoomScript.str(bound instanceof Binding ? ((Binding) bound).get() : bound != null ? bound : "");
            if ("nil".equals(code)) {
                code = "";
            }
            if (!code.equals(input.getText().toString())) {
                updating = true;
                input.setText(code);
                input.setSelection(input.length());
                updating = false;
            }
            drawBoxes(code);
        }

        private void drawBoxes(String code) {
            while (boxes.getChildCount() < count) {
                final TextView box = new TextView(getContext());
                box.setGravity(Gravity.CENTER);
                box.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
                box.setTypeface(AndroidUtilities.bold());
                final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(AndroidUtilities.dp(42), AndroidUtilities.dp(52));
                lp.rightMargin = AndroidUtilities.dp(8);
                boxes.addView(box, lp);
            }
            while (boxes.getChildCount() > count) {
                boxes.removeViewAt(boxes.getChildCount() - 1);
            }
            for (int i = 0; i < count; i++) {
                final TextView box = (TextView) boxes.getChildAt(i);
                box.setText(i < code.length() ? String.valueOf(code.charAt(i)) : "");
                box.setTextColor(host.color("text"));
                final GradientDrawable d = new GradientDrawable();
                d.setCornerRadius(AndroidUtilities.dp(10));
                d.setColor(host.color("groupedBackground"));
                if (i == Math.min(code.length(), count - 1) && input.hasFocus()) {
                    d.setStroke(AndroidUtilities.dp(1.5f), host.color("accent"));
                }
                box.setBackground(d);
            }
        }
    }

    // endregion

    // region Token field

    /** A wrapping row of views: tokens, legend chips. */
    static class Flow extends ViewGroup {
        int gap = AndroidUtilities.dp(6);

        Flow(Context context) {
            super(context);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int max = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE : MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight();
            int x = 0, y = 0, line = 0, widest = 0;
            for (int i = 0; i < getChildCount(); i++) {
                final View c = getChildAt(i);
                if (c.getVisibility() == GONE) {
                    continue;
                }
                final boolean last = c instanceof EditTextBoldCursor;
                c.measure(MeasureSpec.makeMeasureSpec(Math.max(0, max == Integer.MAX_VALUE ? 0 : max), max == Integer.MAX_VALUE ? MeasureSpec.UNSPECIFIED : MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int cw = c.getMeasuredWidth();
                if (last && max != Integer.MAX_VALUE) {
                    cw = Math.max(AndroidUtilities.dp(100), Math.min(cw, max));
                    if (x > 0 && x + cw > max) {
                        x = 0;
                        y += line + gap;
                        line = 0;
                    }
                    cw = max - x;
                    c.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(c.getMeasuredHeight(), MeasureSpec.EXACTLY));
                } else if (x > 0 && x + cw > max) {
                    x = 0;
                    y += line + gap;
                    line = 0;
                }
                x += cw + gap;
                widest = Math.max(widest, x - gap);
                line = Math.max(line, c.getMeasuredHeight());
            }
            final int w = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(widthMeasureSpec) : widest + getPaddingLeft() + getPaddingRight();
            setMeasuredDimension(w, y + line + getPaddingTop() + getPaddingBottom());
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            final int max = r - l - getPaddingLeft() - getPaddingRight();
            int x = 0, y = 0, line = 0;
            for (int i = 0; i < getChildCount(); i++) {
                final View c = getChildAt(i);
                if (c.getVisibility() == GONE) {
                    continue;
                }
                final int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
                if (x > 0 && x + cw > max) {
                    x = 0;
                    y += line + gap;
                    line = 0;
                }
                final int left = org.telegram.messenger.LocaleController.isRTL ? r - l - getPaddingRight() - x - cw : getPaddingLeft() + x;
                c.layout(left, getPaddingTop() + y, left + cw, getPaddingTop() + y + ch);
                x += cw + gap;
                line = Math.max(line, ch);
            }
        }
    }

    /** TokenField(placeholder, text: $q, tokens: [[id, title]]).onTap { add }.onRemove { id }. */
    static final class TokenField extends Flow {
        private final AlkuGramLoomView host;
        private final EditTextBoldCursor input;
        private boolean updating;
        private List<Object> tokens = new ArrayList<>();

        TokenField(Context context, AlkuGramLoomView host) {
            super(context);
            this.host = host;
            input = new EditTextBoldCursor(context);
            input.setBackground(null);
            input.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            input.setSingleLine(true);
            input.setPadding(0, AndroidUtilities.dp(5), 0, AndroidUtilities.dp(5));
            input.setImeOptions(EditorInfo.IME_ACTION_DONE);
            input.setCursorSize(AndroidUtilities.dp(18));
            input.setCursorWidth(1.5f);
            addView(input);
            input.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int c, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int c) {
                }

                @Override
                public void afterTextChanged(Editable e) {
                    if (updating) {
                        return;
                    }
                    final AlkuGramLoomView.Holder h = holder(TokenField.this);
                    if (h == null) {
                        return;
                    }
                    final Object bound = h.node.named("text");
                    if (bound instanceof Binding) {
                        ((Binding) bound).set(e.toString());
                    }
                    host.fireChange(h, e.toString());
                }
            });
            input.setOnEditorActionListener((v, actionId, event) -> {
                final AlkuGramLoomView.Holder h = holder(this);
                if (h != null && h.style.onTap != null) {
                    host.doc.run(h.style.onTap, null);
                }
                return true;
            });
            input.setOnKeyListener((v, keyCode, event) -> {
                if (keyCode == KeyEvent.KEYCODE_DEL && event.getAction() == KeyEvent.ACTION_DOWN && input.length() == 0 && !tokens.isEmpty()) {
                    remove(tokens.get(tokens.size() - 1));
                    return true;
                }
                return false;
            });
            setOnClickListener(v -> {
                input.requestFocus();
                AndroidUtilities.showKeyboard(input);
            });
        }

        private void remove(Object token) {
            final AlkuGramLoomView.Holder h = holder(this);
            if (h == null || h.style.onRemove == null) {
                return;
            }
            final HashMap<String, Object> implicit = new HashMap<>();
            implicit.put("id", token instanceof Map ? AlkuGramLoomScript.castMap(token).get("id") : token);
            implicit.put("token", token);
            host.doc.run(h.style.onRemove, implicit);
        }

        void set(VNode n, AlkuGramLoomView.Style s) {
            final Object placeholder = n.arg(0);
            input.setHintText(placeholder == null ? "" : AlkuGramLoomScript.str(placeholder));
            input.setHintColor(host.color("secondary"));
            input.setTextColor(host.color("text"));
            input.setCursorColor(host.color("accent"));
            final Object bound = n.named("text");
            String text = AlkuGramLoomScript.str(bound instanceof Binding ? ((Binding) bound).get() : bound != null ? bound : "");
            if ("nil".equals(text)) {
                text = "";
            }
            if (!text.equals(input.getText().toString())) {
                updating = true;
                input.setText(text);
                input.setSelection(input.length());
                updating = false;
            }
            final Object rawTokens = n.named("tokens");
            tokens = AlkuGramLoomScript.iterate(rawTokens instanceof Binding ? ((Binding) rawTokens).get() : rawTokens);
            final int accent = host.color("accent");
            while (getChildCount() - 1 > tokens.size()) {
                removeViewAt(getChildCount() - 2);
            }
            while (getChildCount() - 1 < tokens.size()) {
                final TextView chip = new TextView(getContext());
                chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
                chip.setGravity(Gravity.CENTER_VERTICAL);
                chip.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(5), AndroidUtilities.dp(10), AndroidUtilities.dp(5));
                chip.setOnClickListener(v -> {
                    final Object token = v.getTag();
                    if (token != null) {
                        remove(token);
                    }
                });
                addView(chip, getChildCount() - 1);
            }
            for (int i = 0; i < tokens.size(); i++) {
                final Object token = tokens.get(i);
                final TextView chip = (TextView) getChildAt(i);
                final String title = token instanceof Map ? AlkuGramLoomScript.str(AlkuGramLoomScript.castMap(token).get("title")) : AlkuGramLoomScript.str(token);
                chip.setText(title + "  ✕");
                chip.setTag(token);
                chip.setTextColor(accent);
                final GradientDrawable d = new GradientDrawable();
                d.setCornerRadius(AndroidUtilities.dp(14));
                d.setColor((accent & 0x00ffffff) | 0x26000000);
                chip.setBackground(d);
            }
        }
    }

    // endregion

    // region Shaders

    /** MetalView("aurora", c1, c2, c3, speed, animated:) and MetalView("gradient", c1, c2, angle): canvas versions. */
    static final class Shader extends View {
        private final AlkuGramLoomView host;
        private String name = "gradient";
        private int[] colors = {0xff3497ed, 0xffaf52de, 0xff30b0c7};
        private float speed = 0.5f, angle = 90;
        private boolean animated;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long start = SystemClock.elapsedRealtime();

        Shader(Context context, AlkuGramLoomView host) {
            super(context);
            this.host = host;
        }

        void set(VNode n) {
            name = AlkuGramLoomScript.str(n.arg(0));
            final ArrayList<Integer> list = new ArrayList<>();
            float number = Float.NaN;
            for (int i = 1; n.arg(i) != null; i++) {
                final Object a = n.arg(i);
                if (a instanceof Number) {
                    number = (float) AlkuGramLoomScript.toDouble(a);
                } else {
                    list.add(host.color(a, 0xff888888));
                }
            }
            if (list.size() >= 2) {
                colors = new int[list.size()];
                for (int i = 0; i < colors.length; i++) {
                    colors[i] = list.get(i);
                }
            }
            if (!Float.isNaN(number)) {
                if (name.equals("gradient")) {
                    angle = number;
                } else {
                    speed = number;
                }
            }
            animated = AlkuGramLoomScript.truthy(n.named("animated"));
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            setMeasuredDimension(resolveSize(AndroidUtilities.dp(100), widthMeasureSpec), resolveSize(AndroidUtilities.dp(60), heightMeasureSpec));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final int w = getWidth(), h = getHeight();
            final float t = animated ? (SystemClock.elapsedRealtime() - start) / 1000f * Math.max(0.05f, speed) : 0;
            if (name.equals("aurora")) {
                canvas.drawColor(darken(colors[0]));
                for (int i = 0; i < colors.length; i++) {
                    final float phase = t + i * 2.1f;
                    final float cx = w * (0.5f + 0.4f * (float) Math.sin(phase * 0.9f + i));
                    final float cy = h * (0.5f + 0.4f * (float) Math.cos(phase * 0.7f + i * 1.3f));
                    final float r = Math.max(w, h) * 0.6f;
                    paint.setShader(new RadialGradient(cx, cy, r, colors[i] & 0xccffffff, colors[i] & 0x00ffffff, TileMode.CLAMP));
                    canvas.drawRect(0, 0, w, h, paint);
                }
            } else {
                final double rad = Math.toRadians(angle + (animated ? t * 40 : 0));
                final float dx = (float) Math.cos(rad) * w / 2, dy = (float) Math.sin(rad) * h / 2;
                paint.setShader(new LinearGradient(w / 2f - dx, h / 2f - dy, w / 2f + dx, h / 2f + dy, colors, null, TileMode.CLAMP));
                canvas.drawRect(0, 0, w, h, paint);
            }
            paint.setShader(null);
            if (animated && isAttachedToWindow()) {
                postInvalidateOnAnimation();
            }
        }

        private static int darken(int c) {
            return Color.rgb(Color.red(c) / 4, Color.green(c) / 4, Color.blue(c) / 4);
        }
    }

    /** .colorEffect("shimmer", color, intensity, period): a light band moving across the view. */
    static final class Shimmer extends Drawable {
        private final int color;
        private final float intensity;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long start = SystemClock.elapsedRealtime();

        Shimmer(int color, float intensity) {
            this.color = color;
            this.intensity = intensity;
        }

        static void attach(View v, int color, float intensity) {
            if (!(v.getForeground() instanceof Shimmer)) {
                v.setForeground(new Shimmer(color, intensity));
            }
        }

        static void detach(View v) {
            if (v.getForeground() instanceof Shimmer) {
                v.setForeground(null);
            }
        }

        @Override
        public void draw(Canvas canvas) {
            final Rect b = getBounds();
            final float w = b.width();
            final float p = ((SystemClock.elapsedRealtime() - start) % 2000) / 2000f;
            final float x = b.left - w + p * w * 3;
            final int a = (int) (255 * Math.max(0, Math.min(1, intensity)));
            paint.setShader(new LinearGradient(x, 0, x + w * 0.6f, b.height(), new int[]{color & 0x00ffffff, (color & 0x00ffffff) | (a << 24), color & 0x00ffffff}, null, TileMode.CLAMP));
            canvas.drawRect(b, paint);
            invalidateSelf();
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    // endregion
}
