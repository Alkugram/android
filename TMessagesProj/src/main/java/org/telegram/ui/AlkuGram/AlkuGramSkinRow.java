package org.telegram.ui.AlkuGram;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.text.TextPaint;
import android.view.View;

import androidx.core.graphics.ColorUtils;

import org.alkugram.loom.LoomHost;
import org.alkugram.loom.LoomView;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.LaunchActivity;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * How a skin lays out a row of the chat list. The skin's chats.loom places named parts; the engine measures it once for
 * each kind of row and DialogCell draws its own content there, so a row costs nothing more than in the built-in skin.
 * Lengths are points.
 */
public final class AlkuGramSkinRow {

    /** A part's place: from the row's left, or for `right` from its right edge. */
    public static final class Part {
        public final float left, top, right, width, height;
        /** The size of its text and the distance between lines, or 0. */
        public final float size, line;

        Part(double[] rect, float size, float line) {
            left = (float) rect[0];
            top = (float) rect[1];
            width = (float) rect[2];
            height = (float) rect[3];
            right = WIDTH - left - width;
            this.size = size;
            this.line = line;
        }

        public float middle() {
            return top + height / 2;
        }
    }

    public final Part row, avatar, name, date, author, text, badge, tags, line;

    private static final float WIDTH = 400;
    private static final String ROW = "alku.row";

    private static boolean loaded;
    /** By kind: plain, with an author line, with tags. Null when the skin has no chats.loom or it can't run. */
    private static AlkuGramSkinRow[] kinds;

    static {
        AlkuGramSkins.addListener(id -> {
            final boolean had = kinds != null;
            reset();
            if ((had || of(false, false) != null) && LaunchActivity.instance != null) {
                LaunchActivity.instance.rebuildAllFragments(false); // the lists under the settings
            }
        });
    }

    static void reset() {
        loaded = false;
        kinds = null;
    }

    /** The current skin's layout for a kind of row, or null for the app's own. */
    public static AlkuGramSkinRow of(boolean tags, boolean author) {
        if (!loaded && Looper.myLooper() == Looper.getMainLooper()) {
            loaded = true;
            kinds = load();
        }
        final AlkuGramSkinRow[] kinds = AlkuGramSkinRow.kinds;
        return kinds == null ? null : kinds[tags ? 2 : author ? 1 : 0];
    }

    /** Rows of the lists have two lines under the name: with Telegram's three-line setting, or with a skin. */
    public static boolean threeLines() {
        return SharedConfig.useThreeLinesLayout || of(false, false) != null;
    }

    /** Whether the skin lays out the chat list; the bars around it then keep to its edges. */
    public static boolean active() {
        return of(false, false) != null;
    }

    /** The height of a row without its separator, in pixels. */
    public static int heightPx() {
        final AlkuGramSkinRow row = of(false, false);
        return row != null ? AndroidUtilities.dp(row.row.height) - 1 : AndroidUtilities.dp(SharedConfig.useThreeLinesLayout ? 76 : 70);
    }

    private static AlkuGramSkinRow[] load() {
        final AlkuGramSkins.Skin skin = AlkuGramSkins.current();
        final String source = AlkuGramSkins.page(skin, "chats");
        if (source == null) {
            return null;
        }
        final String library = AlkuGramSkins.library();
        // the engine compiles the page once; later starts read what it measured
        final String key = Utilities.MD5(AlkuGramSkins.ENGINE + "\n" + library + "\n" + source);
        final SharedPreferences saved = ApplicationLoader.applicationContext.getSharedPreferences("alkugram_skin_rows", Context.MODE_PRIVATE);
        LoomHost.Page page = null;
        try {
            if (key != null && key.equals(saved.getString("key", null))) {
                try {
                    final JSONArray rows = new JSONArray(saved.getString("rows", ""));
                    return new AlkuGramSkinRow[]{new AlkuGramSkinRow(read(rows.getJSONObject(0))), new AlkuGramSkinRow(read(rows.getJSONObject(1))), new AlkuGramSkinRow(read(rows.getJSONObject(2)))};
                } catch (Exception e) {
                    FileLog.e(e); // measured again below
                }
            }
            final long started = System.nanoTime();
            page = LoomHost.compile(source, "chats.loom", null, new String[]{library}, null, null);
            final JSONArray measured = new JSONArray();
            final AlkuGramSkinRow[] rows = new AlkuGramSkinRow[3];
            for (int i = 0; i < rows.length; i++) {
                final Map<String, double[]> rects = measure(page, i == 2, i == 1);
                rows[i] = new AlkuGramSkinRow(rects);
                measured.put(write(rects));
            }
            saved.edit().putString("key", key).putString("rows", measured.toString()).apply();
            FileLog.d("alkugram skin: " + skin.id + "/chats measured in " + (System.nanoTime() - started) / 1000000 + " ms");
            return rows;
        } catch (Throwable e) {
            FileLog.e("alkugram skin: " + skin.id + "/chats is not used", e);
            return null;
        } finally {
            if (page != null) {
                page.free();
            }
        }
    }

    private static JSONObject write(Map<String, double[]> rects) throws JSONException {
        final JSONObject json = new JSONObject();
        for (Map.Entry<String, double[]> entry : rects.entrySet()) {
            final JSONArray rect = new JSONArray();
            for (double value : entry.getValue()) {
                rect.put(value);
            }
            json.put(entry.getKey(), rect);
        }
        return json;
    }

    private static Map<String, double[]> read(JSONObject json) throws JSONException {
        final HashMap<String, double[]> rects = new HashMap<>();
        for (Iterator<String> names = json.keys(); names.hasNext(); ) {
            final String name = names.next();
            final JSONArray rect = json.getJSONArray(name);
            rects.put(name, new double[]{rect.getDouble(0), rect.getDouble(1), rect.getDouble(2), rect.getDouble(3)});
        }
        return rects;
    }

    private static Map<String, double[]> measure(LoomHost.Page page, boolean tags, boolean author) throws LoomHost.LoomException {
        final LoomView view = new LoomView(ApplicationLoader.applicationContext);
        view.setResources(new LoomView.Resources() {
            @Override
            public android.graphics.drawable.Drawable image(String name) {
                return null;
            }

            @Override
            public View content(String name) {
                return null;
            }

            @Override
            public double[] contentSize(String name) {
                return null;
            }
        });
        final int width = Math.round(WIDTH * AndroidUtilities.density);
        view.layout(0, 0, width, width);
        try {
            view.open(page, new LoomHost.App() {
                @Override
                public String[] functions() {
                    return new String[]{ROW};
                }

                @Override
                public Object subscribe(LoomHost host, long subscription, String function, List<Object> arguments) {
                    final HashMap<String, Object> row = new HashMap<>();
                    row.put("tags", tags);
                    row.put("author", author);
                    return row;
                }
            });
            return view.contentRects();
        } finally {
            view.close();
        }
    }

    private AlkuGramSkinRow(Map<String, double[]> rects) throws LoomHost.LoomException {
        final HashMap<String, Part> parts = new HashMap<>();
        for (Map.Entry<String, double[]> entry : rects.entrySet()) {
            final String[] name = entry.getKey().split(":");
            try {
                parts.put(name[0], new Part(entry.getValue(), name.length > 1 ? Float.parseFloat(name[1]) : 0, name.length > 2 ? Float.parseFloat(name[2]) : 0));
            } catch (NumberFormatException e) {
                throw new LoomHost.LoomException("chats.loom: a size is not a number in " + entry.getKey());
            }
        }
        row = need(parts, "row");
        avatar = need(parts, "avatar");
        name = need(parts, "name");
        date = need(parts, "date");
        text = need(parts, "text");
        badge = need(parts, "badge");
        line = need(parts, "line");
        author = parts.get("author");
        tags = parts.get("tags");
        if (row.height < 40 || row.height > 200 || avatar.width < 16 || text(name) || text(date) || text(text) || author != null && text(author)) {
            throw new LoomHost.LoomException("chats.loom: a part has no usable size");
        }
    }

    private static boolean text(Part part) {
        return part.size < 8 || part.size > 32;
    }

    private static Part need(Map<String, Part> parts, String name) throws LoomHost.LoomException {
        final Part part = parts.get(name);
        if (part == null) {
            throw new LoomHost.LoomException("chats.loom has no Media(\"" + name + "\")");
        }
        return part;
    }

    // ---- Texts ----

    /** The index of the skin's own paints in Theme.dialogs_namePaint and the arrays beside it. */
    public static final int PAINT = 2;

    private static final TextPaint datePaint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
    private static final TextPaint authorPaint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);

    /** Sizes, fonts and colors of the texts, before a row is built. */
    public void preparePaints(Theme.ResourcesProvider resourcesProvider) {
        prepare(Theme.dialogs_namePaint, name);
        prepare(Theme.dialogs_nameEncryptedPaint, name);
        prepare(Theme.dialogs_messagePaint, text);
        prepare(Theme.dialogs_messagePrintingPaint, text);
        countPaint.setTypeface(AndroidUtilities.bold());
        countPaint.setTextSize(AndroidUtilities.dp(badge.size > 0 ? badge.size : 12));
        final TextPaint message = Theme.dialogs_messagePaint[PAINT];
        message.setColor(message.linkColor = Theme.getColor(Theme.key_chats_message_threeLines, resourcesProvider));
        Theme.dialogs_messagePrintingPaint[PAINT].setColor(message.getColor()); // typing isn't accented on the iPhone
    }

    private static void prepare(TextPaint[] paints, Part part) {
        paints[PAINT].setTypeface(paints[1].getTypeface());
        paints[PAINT].setColor(paints[1].getColor());
        paints[PAINT].setTextSize(AndroidUtilities.dp(part.size));
    }

    public TextPaint datePaint(Theme.ResourcesProvider resourcesProvider) {
        datePaint.setTypeface(Theme.dialogs_timePaint.getTypeface());
        datePaint.setTextSize(AndroidUtilities.dp(date.size));
        datePaint.setColor(Theme.getColor(Theme.key_chats_date, resourcesProvider));
        return datePaint;
    }

    private static final Paint linePaint = new Paint();

    /** The line between rows: a pixel, as faint as on the iPhone. */
    public Paint linePaint(Theme.ResourcesProvider resourcesProvider) {
        final int text = Theme.getColor(Theme.key_chats_name, resourcesProvider);
        linePaint.setStrokeWidth(1);
        linePaint.setColor(Theme.multAlpha(text, AndroidUtilities.computePerceivedBrightness(text) > 0.5f ? 0.15f : 0.21f));
        return linePaint;
    }

    public static final TextPaint countPaint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
    private static Drawable pin;
    private static int pinColor;

    /** The number in the badge: on the gray one of a dark theme it is dark. */
    public int countColor(boolean gray, Theme.ResourcesProvider resourcesProvider) {
        final boolean dark = AndroidUtilities.computePerceivedBrightness(Theme.getColor(Theme.key_chats_name, resourcesProvider)) > 0.5f;
        return gray && dark ? 0xff000000 : Theme.getColor(Theme.key_chats_unreadCounterText, resourcesProvider);
    }

    public Drawable pin(Context context, Theme.ResourcesProvider resourcesProvider) {
        final int color = Theme.getColor(Theme.key_chats_date, resourcesProvider);
        if (pin == null) {
            pin = context.getResources().getDrawable(R.drawable.msg_pin_mini).mutate();
        }
        if (pinColor != color) {
            pinColor = color;
            pin.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
        }
        return pin;
    }

    /** The tint of a pinned row over the list's background. */
    public int pinnedColor(Theme.ResourcesProvider resourcesProvider) {
        final int text = Theme.getColor(Theme.key_chats_name, resourcesProvider);
        return Theme.multAlpha(text, AndroidUtilities.computePerceivedBrightness(text) > 0.5f ? 0.05f : 0.03f);
    }

    // ---- The unread topic of a group with topics ----

    private static final Paint topicPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint topicArrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** The bubble: a pinned row's color with a tenth of the gray badge's. */
    public Paint topicPaint(Theme.ResourcesProvider resourcesProvider) {
        final int pinned = Theme.blendOver(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider), pinnedColor(resourcesProvider));
        topicPaint.setColor(ColorUtils.blendARGB(pinned, Theme.getColor(Theme.key_chats_unreadCounterMuted, resourcesProvider), 0.1f));
        return topicPaint;
    }

    public Paint topicArrowPaint(Theme.ResourcesProvider resourcesProvider) {
        topicArrowPaint.setStyle(Paint.Style.STROKE);
        topicArrowPaint.setStrokeCap(Paint.Cap.ROUND);
        topicArrowPaint.setStrokeJoin(Paint.Join.ROUND);
        topicArrowPaint.setStrokeWidth(AndroidUtilities.dpf2(1.5f));
        topicArrowPaint.setColor(Theme.multAlpha(Theme.getColor(Theme.key_chats_name, resourcesProvider), 0.28f));
        return topicArrowPaint;
    }

    /** One shape of two rects, the second under the first, as LinkHighlightingNode draws it. May move their sides. */
    public static void topicBubble(Path path, RectF top, RectF bottom, float radius) {
        // a short message still has to be under its topic, and sides that are almost in line are in line
        final float near = AndroidUtilities.dp(5);
        if (bottom.left > top.right - 2 * radius || Math.abs(bottom.left - top.left) < near) {
            top.left = bottom.left = Math.min(top.left, bottom.left);
        }
        if (bottom.right < top.left + 2 * radius || Math.abs(bottom.right - top.right) < near) {
            top.right = bottom.right = Math.max(top.right, bottom.right);
        }
        path.rewind();
        path.moveTo(top.left + radius, top.top);
        path.lineTo(top.right - radius, top.top);
        corner(path, top.right - radius, top.top, top.right, top.top, top.right, top.top + radius);
        if (top.right != bottom.right) {
            final float r = Math.min(radius, Math.abs(top.right - bottom.right) / 2);
            final float side = Math.signum(bottom.right - top.right);
            path.lineTo(top.right, bottom.top - r);
            corner(path, top.right, bottom.top - r, top.right, bottom.top, top.right + side * r, bottom.top);
            path.lineTo(bottom.right - side * r, bottom.top);
            corner(path, bottom.right - side * r, bottom.top, bottom.right, bottom.top, bottom.right, bottom.top + r);
        }
        path.lineTo(bottom.right, bottom.bottom - radius);
        corner(path, bottom.right, bottom.bottom - radius, bottom.right, bottom.bottom, bottom.right - radius, bottom.bottom);
        path.lineTo(bottom.left + radius, bottom.bottom);
        corner(path, bottom.left + radius, bottom.bottom, bottom.left, bottom.bottom, bottom.left, bottom.bottom - radius);
        if (top.left != bottom.left) {
            final float r = Math.min(radius, Math.abs(top.left - bottom.left) / 2);
            final float side = Math.signum(top.left - bottom.left);
            path.lineTo(bottom.left, bottom.top + r);
            corner(path, bottom.left, bottom.top + r, bottom.left, bottom.top, bottom.left + side * r, bottom.top);
            path.lineTo(top.left - side * r, bottom.top);
            corner(path, top.left - side * r, bottom.top, top.left, bottom.top, top.left, bottom.top - r);
        }
        path.lineTo(top.left, top.top + radius);
        corner(path, top.left, top.top + radius, top.left, top.top, top.left + radius, top.top);
        path.close();
    }

    /** A quarter of a circle from one point to another round a corner. */
    private static void corner(Path path, float x0, float y0, float cornerX, float cornerY, float x1, float y1) {
        final float k = 0.5523f;
        path.cubicTo(x0 + (cornerX - x0) * k, y0 + (cornerY - y0) * k, x1 + (cornerX - x1) * k, y1 + (cornerY - y1) * k, x1, y1);
    }

    /** The sender's line; the row sets its color. */
    public TextPaint authorPaint() {
        authorPaint.setTypeface(Theme.dialogs_messagePaint[1].getTypeface());
        authorPaint.setTextSize(AndroidUtilities.dp(author != null ? author.size : text.size));
        return authorPaint;
    }
}
