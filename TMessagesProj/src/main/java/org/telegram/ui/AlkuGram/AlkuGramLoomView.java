package org.telegram.ui.AlkuGram;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.AlkuGram.AlkuGramLoomScript.Binding;
import org.telegram.ui.AlkuGram.AlkuGramLoomScript.Closure;
import org.telegram.ui.AlkuGram.AlkuGramLoomScript.Doc;
import org.telegram.ui.AlkuGram.AlkuGramLoomScript.Mod;
import org.telegram.ui.AlkuGram.AlkuGramLoomScript.Sym;
import org.telegram.ui.AlkuGram.AlkuGramLoomScript.VNode;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.NumberPicker;
import org.telegram.ui.Components.RadialProgressView;
import org.telegram.ui.Components.SeekBarView;
import org.telegram.ui.Components.SlideChooseView;
import org.telegram.ui.Components.Switch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AlkuGram: draws a running Loom document ({@link AlkuGramLoomScript.Doc}) as native Android views, styled with the
 * Telegram theme the way the iOS host maps its presentation theme. Every state change evaluates the document again
 * and updates the existing views in place (matched by .id, for-key or position), so fields keep focus and scroll
 * views keep their offset.
 */
@SuppressLint("ViewConstructor")
public class AlkuGramLoomView extends FrameLayout implements AlkuGramLoomScript.Host {

    final Doc doc;
    private final BaseFragment fragment;
    private final Utilities.Callback2<String, List<Object>> onEmit;
    final boolean dark;
    private boolean renderScheduled;
    private boolean attached;
    final HashMap<String, View> ids = new HashMap<>();
    private final ArrayList<Runnable> afterRender = new ArrayList<>();
    private TextView errorView;

    public AlkuGramLoomView(Context context, BaseFragment fragment, Doc doc, Utilities.Callback2<String, List<Object>> onEmit) {
        super(context);
        this.doc = doc;
        this.fragment = fragment;
        this.onEmit = onEmit;
        this.dark = Theme.isCurrentThemeDark();
        doc.host = this;
        setBackgroundColor(color("groupedBackground"));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        render();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        attached = false;
    }

    // region Host

    @Override
    public void emit(String name, List<Object> args) {
        if (onEmit != null) {
            onEmit.run(name, args);
        }
    }

    @Override
    public void stateChanged() {
        scheduleRender();
    }

    void scheduleRender() {
        AndroidUtilities.runOnUIThread(() -> {
            if (!renderScheduled) {
                renderScheduled = true;
                AndroidUtilities.runOnUIThread(this::render);
            }
        });
    }

    @Override
    public void confirm(String title, String text, String ok, boolean destructive, Utilities.Callback<Boolean> done) {
        AndroidUtilities.runOnUIThread(() -> {
            if (fragment == null || fragment.getParentActivity() == null) {
                done.run(false);
                return;
            }
            final boolean[] answered = new boolean[1];
            final AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
            if (!TextUtils.isEmpty(title)) {
                builder.setTitle(title);
            }
            if (!TextUtils.isEmpty(text)) {
                builder.setMessage(text);
            }
            builder.setPositiveButton(TextUtils.isEmpty(ok) ? LocaleController.getString(R.string.OK) : ok, (d, w) -> {
                if (!answered[0]) {
                    answered[0] = true;
                    done.run(true);
                }
            });
            builder.setNegativeButton(LocaleController.getString(R.string.Cancel), (d, w) -> {
                if (!answered[0]) {
                    answered[0] = true;
                    done.run(false);
                }
            });
            if (destructive) {
                builder.makeRed(AlertDialog.BUTTON_POSITIVE);
            }
            final AlertDialog dialog = builder.create();
            dialog.setOnDismissListener(d -> {
                if (!answered[0]) {
                    answered[0] = true;
                    done.run(false);
                }
            });
            fragment.showDialog(dialog);
        });
    }

    @Override
    public void menu(String title, List<Object> items, Utilities.Callback<Object> done) {
        AndroidUtilities.runOnUIThread(() -> {
            if (fragment == null || fragment.getParentActivity() == null || items.isEmpty()) {
                done.run(null);
                return;
            }
            final CharSequence[] titles = new CharSequence[items.size()];
            final Object[] itemIds = new Object[items.size()];
            final boolean[] red = new boolean[items.size()];
            for (int i = 0; i < items.size(); i++) {
                final Object item = items.get(i);
                if (item instanceof Map) {
                    final Map<String, Object> m = AlkuGramLoomScript.castMap(item);
                    titles[i] = AlkuGramLoomScript.str(m.get("title") != null ? m.get("title") : m.get("id"));
                    itemIds[i] = m.containsKey("id") ? m.get("id") : titles[i].toString();
                    red[i] = AlkuGramLoomScript.truthy(m.get("destructive"));
                } else {
                    titles[i] = AlkuGramLoomScript.str(item);
                    itemIds[i] = titles[i].toString();
                }
            }
            final boolean[] answered = new boolean[1];
            final AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
            if (!TextUtils.isEmpty(title)) {
                builder.setTitle(title);
            }
            builder.setItems(titles, (d, which) -> {
                if (!answered[0] && which >= 0 && which < itemIds.length) {
                    answered[0] = true;
                    done.run(itemIds[which]);
                }
            });
            final AlertDialog dialog = builder.create();
            dialog.setOnDismissListener(d -> {
                if (!answered[0]) {
                    answered[0] = true;
                    done.run(null);
                }
            });
            fragment.showDialog(dialog);
            for (int i = 0; i < red.length; i++) {
                if (red[i]) {
                    final int c = Theme.getColor(Theme.key_text_RedRegular);
                    dialog.setItemColor(i, c, c);
                }
            }
        });
    }

    @Override
    public void shake(String id) {
        AndroidUtilities.runOnUIThread(() -> {
            final View v = ids.get(id);
            if (v != null) {
                AndroidUtilities.shakeViewSpring(v, 6);
                try {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
                } catch (Exception ignore) {
                }
            }
        });
    }

    @Override
    public void focus(String id) {
        AndroidUtilities.runOnUIThread(() -> {
            final View v = findEditable(ids.get(id));
            if (v != null) {
                v.requestFocus();
                AndroidUtilities.showKeyboard(v);
            }
        });
    }

    private static View findEditable(View v) {
        if (v == null) {
            return null;
        }
        if (v instanceof EditTextBoldCursor || v instanceof android.widget.EditText) {
            return v;
        }
        if (v instanceof ViewGroup) {
            final ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                final View e = findEditable(g.getChildAt(i));
                if (e != null) {
                    return e;
                }
            }
        }
        return null;
    }

    @Override
    public void scrollTo(String id, String anchor, Object offset, boolean animated) {
        // After the action's changes are laid out, so a row it appends can be the target (as on iOS).
        AndroidUtilities.runOnUIThread(() -> {
            afterRender.add(() -> post(() -> performScroll(id, anchor, offset, animated)));
            scheduleRender();
        });
    }

    private void performScroll(String id, String anchor, Object offset, boolean animated) {
        final View target = ids.get(id);
        if (target instanceof RecyclerView || target instanceof ScrollView || target instanceof HorizontalScrollView) {
            if (offset != null) {
                final int y = AndroidUtilities.dp((float) AlkuGramLoomScript.toDouble(offset));
                if (target instanceof ScrollView) {
                    if (animated) {
                        ((ScrollView) target).smoothScrollTo(0, y);
                    } else {
                        target.scrollTo(0, y);
                    }
                } else if (target instanceof RecyclerView) {
                    ((RecyclerView) target).scrollBy(0, y - ((RecyclerView) target).computeVerticalScrollOffset());
                }
                return;
            }
            final boolean bottom = "bottom".equals(anchor) || "end".equals(anchor) || "trailing".equals(anchor);
            if (target instanceof RecyclerView) {
                final RecyclerView rv = (RecyclerView) target;
                final RecyclerView.Adapter<?> adapter = rv.getAdapter();
                final int count = adapter == null ? 0 : adapter.getItemCount();
                if (count > 0) {
                    final int position = bottom ? count - 1 : 0;
                    if (animated && Math.abs(((LinearLayoutManager) rv.getLayoutManager()).findFirstVisibleItemPosition() - position) < 50) {
                        rv.smoothScrollToPosition(position);
                    } else {
                        rv.scrollToPosition(position);
                    }
                }
            } else if (target instanceof ScrollView) {
                final ScrollView sv = (ScrollView) target;
                final int y = bottom && sv.getChildCount() > 0 ? Math.max(0, sv.getChildAt(0).getHeight() - sv.getHeight()) : 0;
                if (animated) {
                    sv.smoothScrollTo(0, y);
                } else {
                    sv.scrollTo(0, y);
                }
            } else {
                final HorizontalScrollView hv = (HorizontalScrollView) target;
                final int x = bottom && hv.getChildCount() > 0 ? Math.max(0, hv.getChildAt(0).getWidth() - hv.getWidth()) : 0;
                hv.smoothScrollTo(x, 0);
            }
            return;
        }
        if (target != null) {
            // An element: scroll the nearest scroll view that holds it (a lazy list's row is handled below).
            ViewGroup parent = target.getParent() instanceof ViewGroup ? (ViewGroup) target.getParent() : null;
            int y = target.getTop();
            while (parent != null && !(parent instanceof ScrollView) && !(parent instanceof RecyclerView)) {
                y += parent.getTop();
                parent = parent.getParent() instanceof ViewGroup ? (ViewGroup) parent.getParent() : null;
            }
            if (parent instanceof ScrollView) {
                final ScrollView sv = (ScrollView) parent;
                int to = y;
                if ("center".equals(anchor)) {
                    to = y - (sv.getHeight() - target.getHeight()) / 2;
                } else if ("bottom".equals(anchor)) {
                    to = y - sv.getHeight() + target.getHeight();
                }
                sv.smoothScrollTo(0, Math.max(0, to));
                return;
            }
        }
        // A row of a lazy list not realised yet: find it by evaluating rows.
        for (LoomList list : lists) {
            final int position = list.findRow(id);
            if (position >= 0) {
                final LinearLayoutManager lm = (LinearLayoutManager) list.getLayoutManager();
                final int offsetPx = "center".equals(anchor) ? list.getHeight() / 2 - AndroidUtilities.dp(24) : "bottom".equals(anchor) ? list.getHeight() - AndroidUtilities.dp(48) : 0;
                lm.scrollToPositionWithOffset(position, offsetPx);
                return;
            }
        }
    }

    // endregion

    // region Rendering

    private final ArrayList<LoomList> lists = new ArrayList<>();

    void render() {
        renderScheduled = false;
        if (!attached) {
            return;
        }
        final VNode root;
        synchronized (doc.lock) {
            try {
                root = doc.evaluateRoot();
            } catch (RuntimeException e) {
                FileLog.e("AlkuGramLoom render: " + e.getMessage());
                showError(e.getMessage());
                return;
            }
        }
        if (errorView != null) {
            removeView(errorView);
            errorView = null;
        }
        final float animation = doc.takeAnimation();
        if (animation > 0) {
            final AutoTransition transition = new AutoTransition();
            transition.setDuration((long) (animation * 1000));
            TransitionManager.beginDelayedTransition(this, transition);
        }
        ids.clear();
        lists.clear();
        final View old = getChildCount() > 0 ? getChildAt(0) : null;
        final View v = reconcile(old, root);
        if (v != old) {
            removeAllViews();
            addView(v, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }
        if (!afterRender.isEmpty()) {
            final ArrayList<Runnable> pending = new ArrayList<>(afterRender);
            afterRender.clear();
            for (Runnable r : pending) {
                r.run();
            }
        }
    }

    private void showError(String message) {
        if (errorView == null) {
            errorView = new TextView(getContext());
            errorView.setTextColor(color("red"));
            errorView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            errorView.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(16), AndroidUtilities.dp(16), AndroidUtilities.dp(16));
            errorView.setBackgroundColor(color("card"));
            addView(errorView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }
        errorView.setText("Loom: " + message);
    }

    static final class Holder {
        String kind;
        String key;
        VNode node;
        Style style;
        boolean updating;
        Object extra;
    }

    static Holder holder(View v) {
        final Object tag = v.getTag();
        return tag instanceof Holder ? (Holder) tag : null;
    }

    static String kindOf(VNode n) {
        switch (n.type) {
            case "ScrollView": {
                final ArrayList<VNode> kids = flatNodes(n.children);
                if (kids.size() == 1 && kids.get(0).type.equals("List")) {
                    return "List";
                }
                final Object axis = n.arg(0);
                return axis instanceof Sym && ((Sym) axis).name.equals("horizontal") ? "HScroll" : "ScrollView";
            }
            case "Rect":
            case "Rectangle":
            case "Circle":
            case "Capsule":
            case "Ellipse":
            case "RoundedRectangle":
                return n.mod("particles") != null ? "Particles" : "Shape";
            case "SecureField":
                return "TextField";
            case "Label":
                return "HStack";
            default:
                return n.type;
        }
    }

    static ArrayList<VNode> flatNodes(List<Object> children) {
        final ArrayList<VNode> out = new ArrayList<>();
        for (Object o : children) {
            if (o instanceof VNode) {
                final VNode n = (VNode) o;
                if (n.type.equals("#group")) {
                    out.addAll(flatNodes(n.children));
                } else {
                    out.add(n);
                }
            }
        }
        return out;
    }

    View reconcile(View old, VNode n) {
        final String kind = kindOf(n);
        View v = old;
        Holder h = old == null ? null : holder(old);
        if (h == null || !h.kind.equals(kind)) {
            v = create(kind, n);
            h = new Holder();
            h.kind = kind;
            v.setTag(h);
        }
        h.node = n;
        h.style = Style.parse(n);
        h.updating = true;
        try {
            update(v, kind, n, h);
            applyCommon(v, kind, n, h.style);
        } catch (RuntimeException e) {
            FileLog.e("AlkuGramLoom " + n.type + ": " + e.getMessage());
        } finally {
            h.updating = false;
        }
        final String id = h.style.id;
        if (id != null) {
            ids.put(id, v);
        }
        return v;
    }

    // endregion

    // region Theme

    int color(String token) {
        switch (token) {
            case "background":
            case "groupedBackground":
                return Theme.getColor(Theme.key_windowBackgroundGray);
            case "card":
            case "surface":
                return Theme.getColor(Theme.key_windowBackgroundWhite);
            case "text":
                return Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
            case "secondary":
            case "muted":
                return Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2);
            case "accent":
                return Theme.getColor(Theme.key_featuredStickers_addButton);
            case "accentText":
                return Theme.getColor(Theme.key_featuredStickers_buttonText);
            case "separator":
                return Theme.getColor(Theme.key_divider);
            case "red":
                return Theme.getColor(Theme.key_text_RedRegular);
            case "green":
                return Theme.getColor(Theme.key_switchTrackChecked);
            case "track":
                return Theme.getColor(Theme.key_switchTrack);
            case "orange": return dark ? 0xffff9f0a : 0xffff9500;
            case "blue": return dark ? 0xff0a84ff : 0xff007aff;
            case "yellow": return dark ? 0xffffd60a : 0xffffcc00;
            case "purple": return dark ? 0xffbf5af2 : 0xffaf52de;
            case "pink": return dark ? 0xffff375f : 0xffff2d55;
            case "gray":
            case "grey": return 0xff8e8e93;
            case "teal": return dark ? 0xff40c8e0 : 0xff30b0c7;
            case "indigo": return dark ? 0xff5e5ce6 : 0xff5856d6;
            case "cyan": return dark ? 0xff64d2ff : 0xff32ade6;
            case "mint": return dark ? 0xff63e6e2 : 0xff00c7be;
            case "brown": return dark ? 0xffac8e68 : 0xffa2845e;
            case "white": return 0xffffffff;
            case "black": return 0xff000000;
            case "clear": return 0;
            case "overlay": return dark ? 0x99000000 : 0x66000000;
        }
        return Integer.MIN_VALUE;
    }

    /** A Loom colour: .token, "token", "#rrggbb[aa]", or a record with color / darkColor. */
    int color(Object c, int fallback) {
        if (c == null) {
            return fallback;
        }
        if (c instanceof Sym) {
            final int v = color(((Sym) c).name);
            return v == Integer.MIN_VALUE ? fallback : v;
        }
        if (c instanceof Map) {
            final Map<String, Object> m = AlkuGramLoomScript.castMap(c);
            final Object chosen = dark && m.get("darkColor") != null ? m.get("darkColor") : m.get("color");
            return color(chosen, fallback);
        }
        if (c instanceof String) {
            final String s = ((String) c).trim();
            if (s.startsWith("#")) {
                final Integer parsed = parseHex(s);
                return parsed == null ? fallback : parsed;
            }
            final int v = color(s);
            if (v != Integer.MIN_VALUE) {
                return v;
            }
            try {
                return Color.parseColor(s);
            } catch (Exception ignore) {
            }
        }
        return fallback;
    }

    static Integer parseHex(String s) {
        String h = s.substring(1);
        try {
            if (h.length() == 3) {
                h = "" + h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) + h.charAt(2) + h.charAt(2);
            }
            if (h.length() == 6) {
                return 0xff000000 | Integer.parseInt(h, 16);
            }
            if (h.length() == 8) {
                final long v = Long.parseLong(h, 16);
                return (int) (((v & 0xff) << 24) | (v >> 8));
            }
        } catch (NumberFormatException ignore) {
        }
        return null;
    }

    static String toHex(int c) {
        return String.format("#%06x", c & 0xffffff);
    }

    static float fontSize(String style) {
        if (style == null) {
            return 16;
        }
        switch (style) {
            case "largeTitle": return 32;
            case "title": return 26;
            case "title2": return 21;
            case "title3": return 19;
            case "headline": return 16;
            case "callout": return 15;
            case "subheadline": return 14;
            case "footnote": return 13;
            case "caption":
            case "caption1": return 12;
            case "caption2": return 11;
            default: return 16;
        }
    }

    static boolean boldStyle(String style) {
        return style != null && (style.equals("largeTitle") || style.equals("title") || style.equals("title2") || style.equals("title3") || style.equals("headline"));
    }

    static boolean boldWeight(String weight) {
        return weight != null && (weight.equals("medium") || weight.equals("semibold") || weight.equals("bold") || weight.equals("heavy") || weight.equals("black"));
    }

    void applyFont(TextView tv, Style s, float defaultSize, boolean defaultBold) {
        final float size = s.fontSize != null ? s.fontSize : s.fontStyle != null ? fontSize(s.fontStyle) : defaultSize;
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        final boolean bold = s.bold || (s.fontWeight != null ? boldWeight(s.fontWeight) : s.fontStyle != null ? boldStyle(s.fontStyle) : defaultBold);
        if (s.mono) {
            tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        } else {
            tv.setTypeface(bold ? AndroidUtilities.bold() : null);
        }
    }

    // endregion

    // region Style

    /** The modifiers of a node, read once per render. Padding after a background becomes margin (outside it). */
    static final class Style {
        int pl, pt, pr, pb, ml, mt, mr, mb;
        boolean bgSeen;
        Object bg, fg, tint, fill, border;
        float radius, borderWidth;
        boolean clip, hitThrough, hidden, disabled, fillW, fillH, grow, bold, mono;
        float opacity = 1, ox, oy, scale = 1, rotation;
        String fontStyle, fontWeight, id, a11y, contentMode, textAlign;
        Float fontSize;
        Integer lineLimit;
        int w = -1, h = -1, minW = -1, minH = -1;
        Closure onTap, onChange, onRemove, onZoom, onZoomOut, onSubmit, onLongPress, onMove;
        Mod particles, colorEffect;

        static int dp(Object v) {
            return AndroidUtilities.dp((float) AlkuGramLoomScript.toDouble(v));
        }

        static boolean infinite(Object v) {
            return v instanceof Sym && ((Sym) v).name.equals("infinity") || v instanceof Number && ((Number) v).doubleValue() > 100000 || v instanceof Double && ((Double) v).isInfinite();
        }

        static Style parse(VNode n) {
            final Style s = new Style();
            for (Mod m : n.mods) {
                switch (m.name) {
                    case "padding": {
                        int l = 0, t = 0, r = 0, b = 0;
                        if (m.args.isEmpty()) {
                            l = t = r = b = AndroidUtilities.dp(16);
                        } else {
                            final Object all = m.arg(0) != null ? m.arg(0) : m.named("all");
                            if (all != null) {
                                l = t = r = b = dp(all);
                            }
                            if (m.has("h") || m.has("horizontal")) {
                                l = r = dp(m.has("h") ? m.named("h") : m.named("horizontal"));
                            }
                            if (m.has("v") || m.has("vertical")) {
                                t = b = dp(m.has("v") ? m.named("v") : m.named("vertical"));
                            }
                            if (m.has("top")) t = dp(m.named("top"));
                            if (m.has("bottom")) b = dp(m.named("bottom"));
                            if (m.has("leading")) l = dp(m.named("leading"));
                            if (m.has("trailing")) r = dp(m.named("trailing"));
                            if (m.has("left")) l = dp(m.named("left"));
                            if (m.has("right")) r = dp(m.named("right"));
                        }
                        if (s.bgSeen) {
                            s.ml += l; s.mt += t; s.mr += r; s.mb += b;
                        } else {
                            s.pl += l; s.pt += t; s.pr += r; s.pb += b;
                        }
                        break;
                    }
                    case "background":
                        s.bg = m.arg(0);
                        s.bgSeen = true;
                        break;
                    case "fill":
                        s.fill = m.arg(0);
                        break;
                    case "color":
                    case "foreground":
                    case "foregroundColor":
                    case "foregroundStyle":
                        s.fg = m.arg(0);
                        break;
                    case "tint":
                    case "accentColor":
                        s.tint = m.arg(0);
                        break;
                    case "cornerRadius":
                    case "radius":
                        s.radius = dp(m.arg(0));
                        break;
                    case "clipShape":
                        if (m.arg(0) instanceof Sym && (((Sym) m.arg(0)).name.equals("circle") || ((Sym) m.arg(0)).name.equals("capsule"))) {
                            s.radius = Float.MAX_VALUE;
                        }
                        s.clip = true;
                        break;
                    case "clip":
                    case "clipped":
                        s.clip = true;
                        break;
                    case "border":
                    case "stroke":
                        s.border = m.arg(0);
                        s.borderWidth = m.arg(1) != null ? AndroidUtilities.dpf2((float) AlkuGramLoomScript.toDouble(m.arg(1))) : m.has("width") ? AndroidUtilities.dpf2((float) AlkuGramLoomScript.toDouble(m.named("width"))) : AndroidUtilities.dpf2(1);
                        break;
                    case "opacity":
                        s.opacity = (float) AlkuGramLoomScript.toDouble(m.arg(0));
                        break;
                    case "offset":
                        s.ox = AndroidUtilities.dp((float) AlkuGramLoomScript.toDouble(m.named("x")));
                        s.oy = AndroidUtilities.dp((float) AlkuGramLoomScript.toDouble(m.named("y")));
                        break;
                    case "scale":
                    case "scaleEffect":
                        s.scale = (float) AlkuGramLoomScript.toDouble(m.arg(0));
                        break;
                    case "rotation":
                    case "rotationEffect":
                        s.rotation = (float) AlkuGramLoomScript.toDouble(m.arg(0));
                        break;
                    case "font": {
                        final Object a = m.arg(0);
                        if (a instanceof Sym) {
                            s.fontStyle = ((Sym) a).name;
                        } else if (a instanceof Number) {
                            s.fontSize = (float) AlkuGramLoomScript.toDouble(a);
                        }
                        if (m.has("size")) {
                            s.fontSize = (float) AlkuGramLoomScript.toDouble(m.named("size"));
                        }
                        if (m.has("weight")) {
                            s.fontWeight = AlkuGramLoomScript.str(m.named("weight"));
                        }
                        if (m.has("style")) {
                            s.fontStyle = AlkuGramLoomScript.str(m.named("style"));
                        }
                        if (m.has("design") && "monospaced".equals(AlkuGramLoomScript.str(m.named("design")))) {
                            s.mono = true;
                        }
                        break;
                    }
                    case "fontWeight":
                        s.fontWeight = AlkuGramLoomScript.str(m.arg(0));
                        break;
                    case "bold":
                        s.bold = true;
                        break;
                    case "monospaced":
                        s.mono = true;
                        break;
                    case "lineLimit":
                        s.lineLimit = m.arg(0) == null ? null : (int) AlkuGramLoomScript.toDouble(m.arg(0));
                        break;
                    case "multilineTextAlignment":
                    case "textAlign":
                        s.textAlign = AlkuGramLoomScript.str(m.arg(0));
                        break;
                    case "frame": {
                        if (m.has("width")) s.w = dp(m.named("width"));
                        if (m.has("height")) s.h = dp(m.named("height"));
                        if (m.has("minWidth")) s.minW = dp(m.named("minWidth"));
                        if (m.has("minHeight")) s.minH = dp(m.named("minHeight"));
                        if (m.has("maxWidth") && infinite(m.named("maxWidth"))) s.fillW = true;
                        if (m.has("maxHeight") && infinite(m.named("maxHeight"))) s.fillH = true;
                        break;
                    }
                    case "fillWidth":
                        s.fillW = true;
                        break;
                    case "fillHeight":
                        s.fillH = true;
                        break;
                    case "fill_":
                        break;
                    case "grow":
                    case "flex":
                    case "layoutPriority":
                        s.grow = true;
                        break;
                    case "id":
                        s.id = m.arg(0) == null ? null : AlkuGramLoomScript.str(m.arg(0));
                        break;
                    case "accessibilityLabel":
                        s.a11y = AlkuGramLoomScript.str(m.arg(0));
                        break;
                    case "hitThrough":
                    case "allowsHitTesting":
                        s.hitThrough = m.name.equals("hitThrough") || !AlkuGramLoomScript.truthy(m.arg(0));
                        break;
                    case "hidden":
                        s.hidden = m.args.isEmpty() || AlkuGramLoomScript.truthy(m.arg(0));
                        break;
                    case "disabled":
                        s.disabled = m.args.isEmpty() || AlkuGramLoomScript.truthy(m.arg(0));
                        break;
                    case "contentMode":
                    case "aspectRatio":
                        s.contentMode = AlkuGramLoomScript.str(m.arg(0) != null ? m.arg(0) : m.named("contentMode"));
                        break;
                    case "onTap":
                    case "onTapGesture":
                        s.onTap = m.block;
                        break;
                    case "onLongPress":
                    case "onLongPressGesture":
                        s.onLongPress = m.block;
                        break;
                    case "onChange":
                        s.onChange = m.block;
                        break;
                    case "onRemove":
                        s.onRemove = m.block;
                        break;
                    case "onSubmit":
                        s.onSubmit = m.block;
                        break;
                    case "onZoom":
                        s.onZoom = m.block;
                        break;
                    case "onZoomOut":
                        s.onZoomOut = m.block;
                        break;
                    case "onMove":
                        s.onMove = m.block;
                        break;
                    case "particles":
                        s.particles = m;
                        break;
                    case "colorEffect":
                        s.colorEffect = m;
                        break;
                }
            }
            return s;
        }
    }

    /** What a node wants from its parent's layout. */
    static final class LP extends ViewGroup.MarginLayoutParams {
        int fixedW = -1, fixedH = -1, minW = -1, minH = -1;
        boolean fillW, fillH, grow, spacer, greedyW, greedyH, textLike;
        Closure move;
        int groupStart = -1, groupSize;

        LP() {
            super(WRAP_CONTENT, WRAP_CONTENT);
        }
    }

    private static boolean greedyW(String kind) {
        switch (kind) {
            case "Shape":
            case "Particles":
            case "ScrollView":
            case "HScroll":
            case "List":
            case "Progress":
            case "Slider":
            case "StepSlider":
            case "ColorPicker":
            case "Chart":
            case "ChartPreview":
            case "ChartLegend":
            case "PieChart":
            case "MetalView":
            case "TextField":
            case "TokenField":
            case "Divider":
                return true;
        }
        return false;
    }

    private static boolean greedyH(String kind) {
        switch (kind) {
            case "Shape":
            case "Particles":
            case "ScrollView":
            case "List":
                return true;
        }
        return false;
    }

    LP layoutParams(String kind, Style s) {
        final LP lp = new LP();
        lp.fixedW = s.w;
        lp.fixedH = s.h;
        lp.minW = s.minW;
        lp.minH = s.minH;
        lp.fillW = s.fillW;
        lp.fillH = s.fillH;
        lp.grow = s.grow;
        lp.spacer = kind.equals("Spacer");
        lp.greedyW = s.w < 0 && greedyW(kind);
        lp.greedyH = s.h < 0 && greedyH(kind);
        lp.textLike = kind.equals("Text") || kind.equals("Button");
        lp.setMargins(s.ml, s.mt, s.mr, s.mb);
        return lp;
    }

    FrameLayout.LayoutParams frameParams(String kind, Style s, boolean matchWidth) {
        final int w = s.w >= 0 ? s.w : (matchWidth || s.fillW || greedyW(kind)) ? LayoutParams.MATCH_PARENT : LayoutParams.WRAP_CONTENT;
        final int h = s.h >= 0 ? s.h : LayoutParams.WRAP_CONTENT;
        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.setMargins(s.ml, s.mt, s.mr, s.mb);
        return lp;
    }

    // endregion

    // region Create / update

    private View create(String kind, VNode n) {
        final Context context = getContext();
        switch (kind) {
            case "VStack":
            case "Group":
            case "Form":
            case "Section":
                return new Stack(context, true);
            case "HStack":
                return new Stack(context, false);
            case "ZStack":
            case "Overlay":
                return new ZStack(context);
            case "ScrollView": {
                final ScrollView sv = new ScrollView(context);
                sv.setVerticalScrollBarEnabled(false);
                sv.setClipToPadding(false);
                return sv;
            }
            case "HScroll": {
                final HorizontalScrollView hv = new HorizontalScrollView(context);
                hv.setHorizontalScrollBarEnabled(false);
                hv.setClipToPadding(false);
                return hv;
            }
            case "List":
                return new LoomList(context, this);
            case "Text":
            case "TimePicker":
            case "DatePicker": {
                final TextView tv = new TextView(context);
                tv.setIncludeFontPadding(true);
                if (!kind.equals("Text")) {
                    tv.setOnClickListener(v -> openTimePicker(v));
                }
                return tv;
            }
            case "Button":
            case "Link": {
                final TextView tv = new TextView(context);
                tv.setGravity(Gravity.CENTER);
                tv.setOnClickListener(v -> {
                    final Holder h = holder(v);
                    if (h == null || h.style.disabled) {
                        return;
                    }
                    doc.run(h.node.action, null);
                    if (h.style.onTap != null) {
                        doc.run(h.style.onTap, null);
                    }
                });
                return tv;
            }
            case "Toggle": {
                final Switch sw = new Switch(context);
                sw.setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
                sw.setOnClickListener(v -> {
                    final Holder h = holder(v);
                    if (h == null || h.style.disabled) {
                        return;
                    }
                    final boolean value = !sw.isChecked();
                    sw.setChecked(value, true);
                    final Object bound = h.node.named("isOn");
                    if (bound instanceof Binding) {
                        ((Binding) bound).set(value);
                    }
                    fireChange(h, value);
                });
                return sw;
            }
            case "TextField": {
                final EditTextBoldCursor field = new EditTextBoldCursor(context);
                field.setBackground(null);
                field.setPadding(0, AndroidUtilities.dp(4), 0, AndroidUtilities.dp(4));
                field.setCursorColor(color("accent"));
                field.setCursorSize(AndroidUtilities.dp(20));
                field.setCursorWidth(1.5f);
                field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
                field.setSingleLine(true);
                field.setImeOptions(EditorInfo.IME_ACTION_DONE);
                field.addTextChangedListener(new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                    }

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {
                    }

                    @Override
                    public void afterTextChanged(Editable e) {
                        final Holder h = holder(field);
                        if (h == null || h.updating) {
                            return;
                        }
                        final Object bound = h.node.named("text");
                        final String value = e.toString();
                        if (bound instanceof Binding) {
                            ((Binding) bound).set(value);
                        }
                        fireChange(h, value);
                    }
                });
                field.setOnEditorActionListener((v, actionId, event) -> {
                    final Holder h = holder(field);
                    if (h != null) {
                        final Closure submit = h.style.onSubmit != null ? h.style.onSubmit : h.style.onTap;
                        if (submit != null) {
                            doc.run(submit, null);
                            return true;
                        }
                    }
                    AndroidUtilities.hideKeyboard(field);
                    return true;
                });
                return field;
            }
            case "Divider":
                return new View(context);
            case "Spacer":
                return new View(context);
            case "Shape":
                return new View(context);
            case "Particles":
                return new AlkuGramLoomWidgets.Particles(context, this);
            case "Image":
            case "AsyncImage":
                return new AlkuGramLoomWidgets.LoomImage(context, this);
            case "Progress":
            case "ProgressView":
            case "Gauge":
                return new AlkuGramLoomWidgets.ProgressBar(context, this);
            case "Slider": {
                final SeekBarView seek = new SeekBarView(context);
                seek.setReportChanges(true);
                seek.setDelegate(new SeekBarView.SeekBarViewDelegate() {
                    @Override
                    public void onSeekBarDrag(boolean stop, float progress) {
                        final Holder h = holder(seek);
                        if (h == null || h.updating) {
                            return;
                        }
                        final double min = h.node.has("min") ? AlkuGramLoomScript.toDouble(h.node.named("min")) : 0;
                        final double max = h.node.has("max") ? AlkuGramLoomScript.toDouble(h.node.named("max")) : 1;
                        double value = min + progress * (max - min);
                        if (h.node.has("step")) {
                            final double step = AlkuGramLoomScript.toDouble(h.node.named("step"));
                            if (step > 0) {
                                value = min + Math.round((value - min) / step) * step;
                            }
                        }
                        final Object bound = h.node.named("value");
                        if (bound instanceof Binding) {
                            ((Binding) bound).set(value);
                        }
                        fireChange(h, value);
                    }

                    @Override
                    public void onSeekBarPressed(boolean pressed) {
                    }
                });
                return seek;
            }
            case "StepSlider": {
                final SlideChooseView chooser = new SlideChooseView(context);
                chooser.setCallback(index -> {
                    final Holder h = holder(chooser);
                    if (h == null || h.updating) {
                        return;
                    }
                    final Object bound = h.node.named("value");
                    if (bound instanceof Binding) {
                        ((Binding) bound).set((long) index);
                    }
                    fireChange(h, (long) index);
                });
                return chooser;
            }
            case "Segments":
            case "Picker":
                return new AlkuGramLoomWidgets.Segments(context, this);
            case "Spinner": {
                final RadialProgressView spinner = new RadialProgressView(context);
                spinner.setProgressColor(color("secondary"));
                spinner.setSize(AndroidUtilities.dp(20));
                return spinner;
            }
            case "ColorPicker":
                return new AlkuGramLoomWidgets.ColorPlane(context, this);
            case "CodeField":
                return new AlkuGramLoomWidgets.CodeField(context, this);
            case "TokenField":
                return new AlkuGramLoomWidgets.TokenField(context, this);
            case "Chart":
            case "ChartPreview":
                return new AlkuGramLoomCharts.LineChart(context, this, kind.equals("ChartPreview"));
            case "ChartLegend":
                return new AlkuGramLoomWidgets.Flow(context);
            case "PieChart":
                return new AlkuGramLoomCharts.Pie(context, this);
            case "MetalView":
                return new AlkuGramLoomWidgets.Shader(context, this);
            default:
                return new Stack(context, true);
        }
    }

    void fireChange(Holder h, Object newValue) {
        if (h.style.onChange != null) {
            final HashMap<String, Object> implicit = new HashMap<>();
            implicit.put("newValue", newValue);
            implicit.put("value", newValue);
            doc.run(h.style.onChange, implicit);
        }
    }

    private void update(View v, String kind, VNode n, Holder h) {
        final Style s = h.style;
        switch (kind) {
            case "VStack":
            case "HStack":
            case "Group":
            case "Form":
            case "Section": {
                final Stack stack = (Stack) v;
                final Object spacing = n.named("spacing");
                stack.spacing = spacing == null ? AndroidUtilities.dp(kind.equals("Group") || kind.equals("Form") || kind.equals("Section") ? 0 : 8) : Style.dp(spacing);
                stack.align = alignment(n.named("alignment"), stack.vertical);
                if (n.type.equals("Label")) {
                    final ArrayList<Object> kids = new ArrayList<>();
                    final VNode icon = new VNode("Image", null, null);
                    icon.args.add(n.named("systemImage") != null ? n.named("systemImage") : n.named("icon"));
                    icon.labels.add(null);
                    kids.add(icon);
                    final VNode text = new VNode("Text", null, null);
                    text.args.add(n.arg(0));
                    text.labels.add(null);
                    kids.add(text);
                    reconcileChildren(stack, kids);
                } else {
                    reconcileChildren(stack, n.children);
                }
                break;
            }
            case "ZStack":
            case "Overlay": {
                final ZStack z = (ZStack) v;
                z.gravity = zAlignment(n.named("alignment"));
                reconcileChildren(z, n.children);
                break;
            }
            case "ScrollView":
            case "HScroll": {
                final ViewGroup scroll = (ViewGroup) v;
                final ArrayList<VNode> kids = flatNodes(n.children);
                final VNode content;
                if (kids.size() == 1) {
                    content = kids.get(0);
                } else {
                    content = new VNode(kind.equals("HScroll") ? "HStack" : "VStack", null, null);
                    content.children.addAll(kids);
                }
                final View old = scroll.getChildCount() > 0 ? scroll.getChildAt(0) : null;
                final View child = reconcile(old, content);
                final Holder ch = holder(child);
                final FrameLayout.LayoutParams lp = frameParams(ch.kind, ch.style, kind.equals("ScrollView"));
                if (kind.equals("HScroll")) {
                    lp.width = ch.style.w >= 0 ? ch.style.w : LayoutParams.WRAP_CONTENT;
                    lp.height = LayoutParams.MATCH_PARENT;
                }
                if (child != old) {
                    scroll.removeAllViews();
                    scroll.addView(child, lp);
                } else {
                    child.setLayoutParams(lp);
                }
                break;
            }
            case "List": {
                final LoomList list = (LoomList) v;
                VNode listNode = n;
                if (n.type.equals("ScrollView")) {
                    listNode = flatNodes(n.children).get(0);
                }
                list.setNodes(listNode.children);
                lists.add(list);
                break;
            }
            case "Text": {
                final TextView tv = (TextView) v;
                final Object value = n.arg(0);
                tv.setText(value == null ? "" : AlkuGramLoomScript.str(value));
                applyFont(tv, s, 16, false);
                tv.setTextColor(color(s.fg, color("text")));
                tv.setMaxLines(s.lineLimit != null && s.lineLimit > 0 ? s.lineLimit : Integer.MAX_VALUE);
                tv.setEllipsize(s.lineLimit != null && s.lineLimit > 0 ? TextUtils.TruncateAt.END : null);
                tv.setGravity("center".equals(s.textAlign) ? Gravity.CENTER_HORIZONTAL : "trailing".equals(s.textAlign) ? Gravity.END : Gravity.START);
                break;
            }
            case "TimePicker":
            case "DatePicker": {
                final TextView tv = (TextView) v;
                tv.setText(timeText(n.named("time") != null ? n.named("time") : n.arg(0)));
                applyFont(tv, s, 16, false);
                tv.setTextColor(color(s.fg, color("text")));
                tv.setGravity(Gravity.CENTER);
                if (s.pl == 0 && s.pt == 0) {
                    s.pl = s.pr = AndroidUtilities.dp(10);
                    s.pt = s.pb = AndroidUtilities.dp(6);
                }
                if (s.bg == null) {
                    s.bg = new Sym("track");
                    if (s.radius == 0) {
                        s.radius = AndroidUtilities.dp(8);
                    }
                }
                break;
            }
            case "Button":
            case "Link": {
                final TextView tv = (TextView) v;
                Object title = n.arg(0);
                if (title == null) {
                    title = n.named("title");
                }
                tv.setText(title == null ? "" : AlkuGramLoomScript.str(title));
                applyFont(tv, s, 16, false);
                final int fg = s.disabled ? color("secondary") : color(s.fg, color("accent"));
                tv.setTextColor(fg);
                if (s.bg == null && s.pt == 0 && s.pb == 0) {
                    s.pt = s.pb = AndroidUtilities.dp(4);
                }
                break;
            }
            case "Toggle": {
                final Switch sw = (Switch) v;
                final Object bound = n.named("isOn");
                final boolean on = AlkuGramLoomScript.truthy(bound instanceof Binding ? ((Binding) bound).get() : bound != null ? bound : n.named("value"));
                if (sw.isChecked() != on) {
                    sw.setChecked(on, sw.isAttachedToWindow());
                }
                if (s.w < 0) {
                    s.w = AndroidUtilities.dp(37);
                }
                if (s.h < 0) {
                    s.h = AndroidUtilities.dp(20);
                }
                break;
            }
            case "TextField": {
                final EditTextBoldCursor field = (EditTextBoldCursor) v;
                final Object placeholder = n.arg(0);
                field.setHintText(placeholder == null ? "" : AlkuGramLoomScript.str(placeholder));
                field.setHintColor(color("secondary"));
                applyFont(field, s, 16, false);
                field.setTextColor(color(s.fg, color("text")));
                final Object bound = n.named("text");
                final String value = AlkuGramLoomScript.str(bound instanceof Binding ? ((Binding) bound).get() : bound != null ? bound : "");
                final String shown = "nil".equals(value) ? "" : value;
                if (!shown.equals(field.getText().toString())) {
                    field.setText(shown);
                    field.setSelection(field.length());
                }
                if (s.pt == 0 && s.pb == 0) {
                    s.pt = s.pb = AndroidUtilities.dp(6);
                }
                final boolean secure = n.type.equals("SecureField") || AlkuGramLoomScript.truthy(n.named("secure"));
                final int type = secure ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
                if (field.getInputType() != type) {
                    field.setInputType(type);
                }
                break;
            }
            case "Divider":
                v.setBackgroundColor(color("separator"));
                if (s.h < 0) {
                    s.h = Math.max(1, AndroidUtilities.dp(0.5f));
                }
                break;
            case "Spacer":
                if (n.has("minLength")) {
                    s.minW = s.minH = Style.dp(n.named("minLength"));
                }
                break;
            case "Shape": {
                final GradientDrawable d = new GradientDrawable();
                final boolean circle = n.type.equals("Circle") || n.type.equals("Ellipse");
                d.setShape(circle ? GradientDrawable.OVAL : GradientDrawable.RECTANGLE);
                final int fillColor = color(s.fill != null ? s.fill : s.fg != null ? s.fg : s.bg, n.mod("fill") == null && s.bg == null && s.fg == null ? color("text") : 0);
                d.setColor(fillColor);
                if (n.type.equals("Capsule")) {
                    d.setCornerRadius(AndroidUtilities.dp(1000));
                } else if (n.type.equals("RoundedRectangle") && n.has("cornerRadius")) {
                    d.setCornerRadius(Style.dp(n.named("cornerRadius")));
                } else if (!circle) {
                    d.setCornerRadius(s.radius);
                }
                if (s.border != null) {
                    d.setStroke(Math.max(1, (int) s.borderWidth), color(s.border, color("separator")));
                }
                v.setBackground(d);
                // The shape is its own background; the common pass must not replace it.
                s.bg = null;
                s.border = null;
                break;
            }
            case "Particles":
                ((AlkuGramLoomWidgets.Particles) v).configure(s.particles);
                break;
            case "Image":
            case "AsyncImage":
                ((AlkuGramLoomWidgets.LoomImage) v).set(n.arg(0) != null ? n.arg(0) : n.named("url") != null ? n.named("url") : n.named("systemName"), color(s.fg != null ? s.fg : s.tint, color("accent")), s.contentMode, s.fontSize != null ? s.fontSize : s.fontStyle != null ? fontSize(s.fontStyle) : 0);
                break;
            case "Progress":
            case "ProgressView":
            case "Gauge": {
                final double value = AlkuGramLoomScript.toDouble(n.named("value") != null ? n.named("value") : n.arg(0));
                final Object maxValue = n.named("maxValue") != null ? n.named("maxValue") : n.named("total") != null ? n.named("total") : n.named("max");
                final double max = maxValue == null ? 1 : AlkuGramLoomScript.toDouble(maxValue);
                ((AlkuGramLoomWidgets.ProgressBar) v).set(max <= 0 ? 0 : (float) Math.max(0, Math.min(1, value / max)), color(s.tint != null ? s.tint : s.fg, color("accent")), color("track"));
                if (s.h < 0) {
                    s.h = AndroidUtilities.dp(4);
                }
                break;
            }
            case "Slider": {
                final SeekBarView seek = (SeekBarView) v;
                final double min = n.has("min") ? AlkuGramLoomScript.toDouble(n.named("min")) : 0;
                final double max = n.has("max") ? AlkuGramLoomScript.toDouble(n.named("max")) : 1;
                final Object bound = n.named("value");
                final double value = AlkuGramLoomScript.toDouble(bound instanceof Binding ? ((Binding) bound).get() : bound);
                final int accent = color(s.tint != null ? s.tint : s.fg, color("accent"));
                seek.setInnerColor(color("track"));
                seek.setOuterColor(accent);
                if (!seek.isDragging()) {
                    seek.setProgress(max > min ? (float) ((value - min) / (max - min)) : 0);
                }
                if (s.h < 0) {
                    s.h = AndroidUtilities.dp(38);
                }
                break;
            }
            case "StepSlider": {
                final SlideChooseView chooser = (SlideChooseView) v;
                final List<Object> steps = AlkuGramLoomScript.iterate(n.named("steps"));
                final String[] options = new String[steps.size()];
                for (int i = 0; i < options.length; i++) {
                    options[i] = AlkuGramLoomScript.str(steps.get(i));
                }
                final Object bound = n.named("value");
                final int selected = (int) AlkuGramLoomScript.toDouble(bound instanceof Binding ? ((Binding) bound).get() : bound);
                final String signature = String.join("\u0001", options) + "#" + selected;
                if (options.length > 0 && !signature.equals(h.extra)) {
                    h.extra = signature;
                    chooser.setOptions(Math.max(0, Math.min(options.length - 1, selected)), options);
                }
                break;
            }
            case "Segments":
            case "Picker":
                ((AlkuGramLoomWidgets.Segments) v).set(n, s);
                break;
            case "Spinner": {
                final RadialProgressView spinner = (RadialProgressView) v;
                spinner.setProgressColor(color(s.tint != null ? s.tint : s.fg, color("secondary")));
                final int size = s.w >= 0 ? Math.min(s.w, s.h >= 0 ? s.h : s.w) : AndroidUtilities.dp(20);
                spinner.setSize(size);
                if (s.w < 0) {
                    s.w = size;
                }
                if (s.h < 0) {
                    s.h = size;
                }
                break;
            }
            case "ColorPicker":
                ((AlkuGramLoomWidgets.ColorPlane) v).set(n);
                break;
            case "CodeField":
                ((AlkuGramLoomWidgets.CodeField) v).set(n, s);
                break;
            case "TokenField":
                ((AlkuGramLoomWidgets.TokenField) v).set(n, s);
                break;
            case "Chart":
            case "ChartPreview":
                ((AlkuGramLoomCharts.LineChart) v).set(n, s);
                break;
            case "ChartLegend":
                AlkuGramLoomCharts.legend(this, (AlkuGramLoomWidgets.Flow) v, n);
                break;
            case "PieChart":
                ((AlkuGramLoomCharts.Pie) v).set(n, s);
                break;
            case "MetalView":
                ((AlkuGramLoomWidgets.Shader) v).set(n);
                break;
            default:
                if (v instanceof Stack) {
                    reconcileChildren((Stack) v, n.children);
                }
                break;
        }
    }

    /** Padding, background, corners, opacity, offset, taps and the rest of the modifiers every view takes. */
    private void applyCommon(View v, String kind, VNode n, Style s) {
        if (!(v instanceof ScrollView) && !(v instanceof RecyclerView) || s.pl + s.pt + s.pr + s.pb > 0) {
            v.setPadding(s.pl, s.pt, s.pr, s.pb);
        }
        if (s.bg != null || s.border != null) {
            final GradientDrawable d = new GradientDrawable();
            d.setColor(color(s.bg, 0));
            d.setCornerRadius(s.radius == Float.MAX_VALUE ? AndroidUtilities.dp(1000) : s.radius);
            if (s.border != null) {
                d.setStroke(Math.max(1, (int) s.borderWidth), color(s.border, color("separator")));
            }
            v.setBackground(d);
        } else if (!kind.equals("Shape") && !kind.equals("Divider")) {
            v.setBackground(null);
        }
        if (s.radius > 0 || s.clip) {
            final float r = s.radius;
            v.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    final float rr = r == Float.MAX_VALUE ? Math.min(view.getWidth(), view.getHeight()) / 2f : r;
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), rr);
                }
            });
            v.setClipToOutline(true);
        } else if (v.getClipToOutline()) {
            v.setClipToOutline(false);
            v.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        }
        v.setAlpha(s.opacity * (s.disabled ? 0.5f : 1f));
        v.setTranslationX(s.ox);
        v.setTranslationY(s.oy);
        v.setScaleX(s.scale);
        v.setScaleY(s.scale);
        v.setRotation(s.rotation);
        v.setVisibility(s.hidden ? GONE : VISIBLE);
        v.setContentDescription(s.a11y);
        final boolean ownTap = kind.equals("Button") || kind.equals("Link") || kind.equals("TokenField") || kind.equals("CodeField") || kind.equals("TextField")
            || kind.equals("Toggle") || kind.equals("TimePicker") || kind.equals("DatePicker") || kind.equals("Segments") || kind.equals("Picker") || kind.equals("Slider")
            || kind.equals("StepSlider") || kind.equals("ColorPicker") || kind.equals("Chart") || kind.equals("ChartPreview") || kind.equals("PieChart");
        if (!ownTap) {
            if (s.onTap != null && !s.hitThrough) {
                v.setOnClickListener(x -> {
                    final Holder h = holder(x);
                    if (h != null && h.style.onTap != null && !h.style.disabled) {
                        doc.run(h.style.onTap, null);
                    }
                });
                v.setForeground(Theme.createRadSelectorDrawable(Theme.getColor(Theme.key_listSelector), (int) Math.min(s.radius, AndroidUtilities.dp(40)), (int) Math.min(s.radius, AndroidUtilities.dp(40))));
            } else if (v.hasOnClickListeners()) {
                v.setOnClickListener(null);
                v.setClickable(false);
                v.setForeground(null);
            }
            if (s.onLongPress != null) {
                v.setOnLongClickListener(x -> {
                    final Holder h = holder(x);
                    if (h != null && h.style.onLongPress != null) {
                        doc.run(h.style.onLongPress, null);
                        return true;
                    }
                    return false;
                });
            }
        } else if ((kind.equals("Button") || kind.equals("Link")) && v.getForeground() == null) {
            v.setForeground(s.bg != null ? Theme.createRadSelectorDrawable(Theme.getColor(Theme.key_listSelector), (int) Math.min(s.radius, AndroidUtilities.dp(40)), (int) Math.min(s.radius, AndroidUtilities.dp(40))) : Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_ROUNDRECT_6DP));
        }
        if (s.hitThrough) {
            v.setClickable(false);
            v.setFocusable(false);
        }
        if (s.colorEffect != null) {
            final String effect = AlkuGramLoomScript.str(s.colorEffect.arg(0));
            if (effect.equals("grayscale")) {
                final ColorMatrix cm = new ColorMatrix();
                cm.setSaturation(1f - (float) Math.max(0, Math.min(1, AlkuGramLoomScript.toDouble(s.colorEffect.arg(1) == null ? 1 : s.colorEffect.arg(1)))));
                final Paint paint = new Paint();
                paint.setColorFilter(new ColorMatrixColorFilter(cm));
                v.setLayerType(LAYER_TYPE_HARDWARE, paint);
            } else if (effect.equals("shimmer")) {
                AlkuGramLoomWidgets.Shimmer.attach(v, color(s.colorEffect.arg(1), 0xffffffff), (float) AlkuGramLoomScript.toDouble(s.colorEffect.arg(2) == null ? 0.3 : s.colorEffect.arg(2)));
            }
        } else {
            if (v.getLayerType() == LAYER_TYPE_HARDWARE) {
                v.setLayerType(LAYER_TYPE_NONE, null);
            }
            AlkuGramLoomWidgets.Shimmer.detach(v);
        }
    }

    private static int alignment(Object a, boolean vertical) {
        if (!(a instanceof Sym) && !(a instanceof String)) {
            return 0;
        }
        final String name = a.toString();
        switch (name) {
            case "leading":
            case "top":
            case "start":
            case "left":
                return -1;
            case "trailing":
            case "bottom":
            case "end":
            case "right":
                return 1;
            case "stretch":
                return 2;
            default:
                return 0;
        }
    }

    private static int zAlignment(Object a) {
        if (a == null) {
            return Gravity.CENTER;
        }
        switch (a.toString()) {
            case "topLeading": return Gravity.TOP | Gravity.START;
            case "top": return Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            case "topTrailing": return Gravity.TOP | Gravity.END;
            case "leading": return Gravity.CENTER_VERTICAL | Gravity.START;
            case "trailing": return Gravity.CENTER_VERTICAL | Gravity.END;
            case "bottomLeading": return Gravity.BOTTOM | Gravity.START;
            case "bottom": return Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            case "bottomTrailing": return Gravity.BOTTOM | Gravity.END;
            default: return Gravity.CENTER;
        }
    }

    /** Children of a stack: groups flattened, views matched by .id, for-key or position among the same type. */
    void reconcileChildren(ViewGroup g, List<Object> children) {
        final ArrayList<Object[]> entries = new ArrayList<>();
        flattenWithGroups(children, null, entries);
        final HashMap<String, View> old = new HashMap<>();
        for (int i = 0; i < g.getChildCount(); i++) {
            final View c = g.getChildAt(i);
            final Holder h = holder(c);
            if (h != null && h.key != null) {
                old.put(h.key, c);
            }
        }
        final HashMap<String, Integer> typeCounts = new HashMap<>();
        final ArrayList<View> views = new ArrayList<>(entries.size());
        final HashMap<VNode, Integer> groupStarts = new HashMap<>();
        for (int i = 0; i < entries.size(); i++) {
            final VNode node = (VNode) entries.get(i)[0];
            final VNode group = (VNode) entries.get(i)[1];
            String key = node.id();
            if (key != null) {
                key = "id:" + key;
            } else if (node.key != null) {
                key = "k:" + AlkuGramLoomScript.str(node.key) + ":" + node.type;
            } else {
                final Integer count = typeCounts.get(node.type);
                final int c = count == null ? 0 : count;
                typeCounts.put(node.type, c + 1);
                key = "t:" + node.type + "#" + c;
            }
            final View prev = old.remove(key);
            final View v = reconcile(prev, node);
            final Holder h = holder(v);
            h.key = key;
            final LP lp = layoutParams(h.kind, h.style);
            if (group != null) {
                final Mod move = group.mod("onMove");
                if (move != null && move.block != null) {
                    Integer start = groupStarts.get(group);
                    if (start == null) {
                        start = i;
                        groupStarts.put(group, start);
                    }
                    lp.move = move.block;
                    lp.groupStart = start;
                    lp.groupSize = flatNodes(group.children).size();
                }
            }
            v.setLayoutParams(lp);
            views.add(v);
        }
        for (int i = 0; i < views.size(); i++) {
            final View v = views.get(i);
            if (i < g.getChildCount() && g.getChildAt(i) == v) {
                continue;
            }
            if (v.getParent() == g) {
                g.removeView(v);
            } else if (v.getParent() instanceof ViewGroup) {
                ((ViewGroup) v.getParent()).removeView(v);
            }
            g.addView(v, Math.min(i, g.getChildCount()));
        }
        while (g.getChildCount() > views.size()) {
            g.removeViewAt(g.getChildCount() - 1);
        }
    }

    private static void flattenWithGroups(List<Object> children, VNode group, ArrayList<Object[]> out) {
        for (Object o : children) {
            if (!(o instanceof VNode)) {
                continue;
            }
            final VNode n = (VNode) o;
            if (n.type.equals("#group")) {
                flattenWithGroups(n.children, n.mods.isEmpty() ? group : n, out);
            } else if (!n.type.equals("#lazy")) {
                out.add(new Object[]{n, group});
            }
        }
    }

    // endregion

    // region Time picker

    private static String two(long n) {
        return n < 10 ? "0" + n : Long.toString(n);
    }

    static String timeText(Object time) {
        if (!(time instanceof Map)) {
            return "--:--";
        }
        final Map<String, Object> m = AlkuGramLoomScript.castMap(time);
        final long hours = (long) AlkuGramLoomScript.toDouble(m.get("hours"));
        final long minutes = (long) AlkuGramLoomScript.toDouble(m.get("minutes"));
        if (m.containsKey("seconds")) {
            return hours + ":" + two(minutes) + ":" + two((long) AlkuGramLoomScript.toDouble(m.get("seconds")));
        }
        return two(hours) + ":" + two(minutes);
    }

    private void openTimePicker(View anchor) {
        final Holder h = holder(anchor);
        if (h == null || fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        final Object raw = h.node.named("time") != null ? h.node.named("time") : h.node.arg(0);
        final Object current = raw instanceof Binding ? ((Binding) raw).get() : raw;
        final Map<String, Object> time = current instanceof Map ? AlkuGramLoomScript.castMap(current) : new LinkedHashMap<>();
        final boolean withSeconds = time.containsKey("seconds");
        final Context context = fragment.getParentActivity();
        final LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        final String[] keys = withSeconds ? new String[]{"hours", "minutes", "seconds"} : new String[]{"hours", "minutes"};
        final NumberPicker[] pickers = new NumberPicker[keys.length];
        for (int i = 0; i < keys.length; i++) {
            final NumberPicker picker = new NumberPicker(context);
            final boolean first = i == 0;
            picker.setMinValue(0);
            picker.setMaxValue(i == 0 ? (withSeconds ? 99 : 23) : 59);
            picker.setValue((int) AlkuGramLoomScript.toDouble(time.get(keys[i])));
            picker.setFormatter(value -> first && withSeconds ? Integer.toString(value) : two(value));
            picker.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
            pickers[i] = picker;
            row.addView(picker, new LinearLayout.LayoutParams(AndroidUtilities.dp(64), AndroidUtilities.dp(162)));
            if (i < keys.length - 1) {
                final TextView colon = new TextView(context);
                colon.setText(":");
                colon.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
                colon.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
                row.addView(colon, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            }
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        if (h.style.a11y != null) {
            builder.setTitle(h.style.a11y);
        }
        builder.setView(row);
        builder.setPositiveButton(LocaleController.getString(R.string.OK), (d, w) -> {
            final LinkedHashMap<String, Object> value = new LinkedHashMap<>(time);
            for (int i = 0; i < keys.length; i++) {
                value.put(keys[i], (long) pickers[i].getValue());
            }
            if (raw instanceof Binding) {
                ((Binding) raw).set(value);
            }
            fireChange(h, value);
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
    }

    // endregion

    // region Layout containers

    /** VStack / HStack with Loom's rules: fixed children first, text next, the rest shared by flexible ones. */
    final class Stack extends ViewGroup {
        final boolean vertical;
        int spacing = AndroidUtilities.dp(8);
        /** Cross axis: -1 start, 0 center, 1 end, 2 stretch. */
        int align;
        private View dragging;
        private float dragStartY, dragStartX;
        private int dragFrom;

        Stack(Context context, boolean vertical) {
            super(context);
            this.vertical = vertical;
            setClipChildren(false);
        }

        @Override
        public LayoutParams generateLayoutParams(android.util.AttributeSet attrs) {
            return new LP();
        }

        @Override
        protected LayoutParams generateDefaultLayoutParams() {
            return new LP();
        }

        @Override
        protected boolean checkLayoutParams(LayoutParams p) {
            return p instanceof LP;
        }

        @Override
        protected LayoutParams generateLayoutParams(LayoutParams p) {
            return new LP();
        }

        private boolean flexMain(LP lp) {
            if (lp.spacer || lp.grow) {
                return true;
            }
            return vertical ? lp.fixedH < 0 && (lp.fillH || lp.greedyH) : lp.fixedW < 0 && (lp.fillW || lp.greedyW);
        }

        private boolean fillCross(LP lp) {
            return align == 2 || (vertical ? lp.fixedW < 0 && (lp.fillW || lp.greedyW) : lp.fixedH < 0 && (lp.fillH || lp.greedyH));
        }

        private int crossSpec(LP lp, int crossAvail, boolean crossBounded) {
            final int fixed = vertical ? lp.fixedW : lp.fixedH;
            final int margins = vertical ? lp.leftMargin + lp.rightMargin : lp.topMargin + lp.bottomMargin;
            if (fixed >= 0) {
                return MeasureSpec.makeMeasureSpec(fixed, MeasureSpec.EXACTLY);
            }
            if (!crossBounded) {
                return MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            }
            final int size = Math.max(0, crossAvail - margins);
            return MeasureSpec.makeMeasureSpec(size, fillCross(lp) ? MeasureSpec.EXACTLY : MeasureSpec.AT_MOST);
        }

        private int mainSpec(LP lp, int avail, boolean bounded) {
            final int fixed = vertical ? lp.fixedH : lp.fixedW;
            if (fixed >= 0) {
                return MeasureSpec.makeMeasureSpec(fixed, MeasureSpec.EXACTLY);
            }
            if (!bounded) {
                return MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            }
            return MeasureSpec.makeMeasureSpec(Math.max(0, avail), MeasureSpec.AT_MOST);
        }

        private int mainMargins(LP lp) {
            return vertical ? lp.topMargin + lp.bottomMargin : lp.leftMargin + lp.rightMargin;
        }

        private int mainOf(View c) {
            return vertical ? c.getMeasuredHeight() : c.getMeasuredWidth();
        }

        private int crossOf(View c) {
            return vertical ? c.getMeasuredWidth() : c.getMeasuredHeight();
        }

        private void measure(View c, int main, int cross) {
            final LP lp = (LP) c.getLayoutParams();
            int w = vertical ? cross : main, h = vertical ? main : cross;
            if (lp.minW >= 0 && MeasureSpec.getMode(w) != MeasureSpec.EXACTLY && lp.fixedW < 0) {
                c.setMinimumWidth(lp.minW);
            }
            if (lp.minH >= 0 && MeasureSpec.getMode(h) != MeasureSpec.EXACTLY && lp.fixedH < 0) {
                c.setMinimumHeight(lp.minH);
            }
            c.measure(w, h);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int wMode = MeasureSpec.getMode(widthMeasureSpec), hMode = MeasureSpec.getMode(heightMeasureSpec);
            final int wSize = MeasureSpec.getSize(widthMeasureSpec), hSize = MeasureSpec.getSize(heightMeasureSpec);
            final int padMain = vertical ? getPaddingTop() + getPaddingBottom() : getPaddingLeft() + getPaddingRight();
            final int padCross = vertical ? getPaddingLeft() + getPaddingRight() : getPaddingTop() + getPaddingBottom();
            final boolean mainBounded = (vertical ? hMode : wMode) != MeasureSpec.UNSPECIFIED;
            final boolean crossBounded = (vertical ? wMode : hMode) != MeasureSpec.UNSPECIFIED;
            final int mainAvail = Math.max(0, (vertical ? hSize : wSize) - padMain);
            final int crossAvail = Math.max(0, (vertical ? wSize : hSize) - padCross);

            final ArrayList<View> visible = new ArrayList<>();
            for (int i = 0; i < getChildCount(); i++) {
                final View c = getChildAt(i);
                if (c.getVisibility() != GONE) {
                    visible.add(c);
                }
            }
            int used = spacing * Math.max(0, visible.size() - 1);
            int flexCount = 0;
            for (View c : visible) {
                final LP lp = (LP) c.getLayoutParams();
                used += mainMargins(lp);
                if (flexMain(lp)) {
                    flexCount++;
                }
            }
            // Rigid children first, then text (which wraps into what is left), then the flexible ones.
            for (int pass = 0; pass < 2; pass++) {
                for (View c : visible) {
                    final LP lp = (LP) c.getLayoutParams();
                    if (flexMain(lp) || (pass == 0) == (lp.textLike && !vertical)) {
                        continue;
                    }
                    measure(c, mainSpec(lp, mainAvail - used, mainBounded), crossSpec(lp, crossAvail, crossBounded));
                    used += mainOf(c);
                }
            }
            int remaining = Math.max(0, mainAvail - used);
            int flexLeft = flexCount;
            for (View c : visible) {
                final LP lp = (LP) c.getLayoutParams();
                if (!flexMain(lp)) {
                    continue;
                }
                int mainSpec;
                if (mainBounded) {
                    final int share = flexLeft > 0 ? remaining / flexLeft : 0;
                    mainSpec = MeasureSpec.makeMeasureSpec(share, lp.spacer ? MeasureSpec.EXACTLY : MeasureSpec.EXACTLY);
                } else {
                    mainSpec = lp.spacer ? MeasureSpec.makeMeasureSpec(Math.max(0, vertical ? lp.minH : lp.minW), MeasureSpec.EXACTLY) : MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
                }
                measure(c, mainSpec, lp.spacer ? MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY) : crossSpec(lp, crossAvail, crossBounded));
                remaining = Math.max(0, remaining - mainOf(c));
                flexLeft--;
                used += mainOf(c);
            }
            int crossContent = 0;
            boolean anyFillCross = false;
            for (View c : visible) {
                final LP lp = (LP) c.getLayoutParams();
                if (!lp.spacer) {
                    crossContent = Math.max(crossContent, crossOf(c) + (vertical ? lp.leftMargin + lp.rightMargin : lp.topMargin + lp.bottomMargin));
                }
                anyFillCross |= fillCross(lp);
            }
            final int mainMode = vertical ? hMode : wMode, crossMode = vertical ? wMode : hMode;
            int mainSize;
            if (mainMode == MeasureSpec.EXACTLY || mainBounded && flexCount > 0) {
                mainSize = mainAvail + padMain;
            } else {
                mainSize = used + padMain;
                if (mainMode == MeasureSpec.AT_MOST) {
                    mainSize = Math.min(mainSize, vertical ? hSize : wSize);
                }
            }
            int crossSize;
            if (crossMode == MeasureSpec.EXACTLY || anyFillCross && crossBounded) {
                crossSize = crossAvail + padCross;
            } else {
                crossSize = crossContent + padCross;
                if (crossMode == MeasureSpec.AT_MOST) {
                    crossSize = Math.min(crossSize, vertical ? wSize : hSize);
                }
            }
            // Children that fill the cross axis get the stack's final size when it came from the other children.
            if (!crossBounded || crossMode != MeasureSpec.EXACTLY && !anyFillCross) {
                for (View c : visible) {
                    final LP lp = (LP) c.getLayoutParams();
                    if ((fillCross(lp) || c instanceof View && lp.fixedW < 0 && vertical && holder(c) != null && "Divider".equals(holder(c).kind)) && !lp.spacer) {
                        final int size = crossSize - padCross - (vertical ? lp.leftMargin + lp.rightMargin : lp.topMargin + lp.bottomMargin);
                        if (crossOf(c) != size) {
                            measure(c, MeasureSpec.makeMeasureSpec(mainOf(c), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(Math.max(0, size), MeasureSpec.EXACTLY));
                        }
                    }
                }
            }
            setMeasuredDimension(vertical ? crossSize : mainSize, vertical ? mainSize : crossSize);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            final int width = r - l, height = b - t;
            final int mainInner = (vertical ? height - getPaddingTop() - getPaddingBottom() : width - getPaddingLeft() - getPaddingRight());
            final int crossInner = (vertical ? width - getPaddingLeft() - getPaddingRight() : height - getPaddingTop() - getPaddingBottom());
            int used = 0, count = 0;
            boolean flex = false;
            for (int i = 0; i < getChildCount(); i++) {
                final View c = getChildAt(i);
                if (c.getVisibility() == GONE) {
                    continue;
                }
                final LP lp = (LP) c.getLayoutParams();
                used += mainOf(c) + mainMargins(lp);
                count++;
                flex |= flexMain(lp);
            }
            used += spacing * Math.max(0, count - 1);
            int pos = (vertical ? getPaddingTop() : getPaddingLeft()) + (!flex && mainInner > used ? (mainInner - used) / 2 : 0);
            final boolean rtl = !vertical && LocaleController.isRTL;
            for (int i = 0; i < getChildCount(); i++) {
                final View c = getChildAt(i);
                if (c.getVisibility() == GONE) {
                    continue;
                }
                final LP lp = (LP) c.getLayoutParams();
                final int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
                if (vertical) {
                    final int free = crossInner - cw - lp.leftMargin - lp.rightMargin;
                    int a = align;
                    if (LocaleController.isRTL && a != 0) {
                        a = -a;
                    }
                    final int x = getPaddingLeft() + lp.leftMargin + (a == -1 || a == 2 ? 0 : a == 1 ? free : free / 2);
                    final int y = pos + lp.topMargin;
                    c.layout(x, y, x + cw, y + ch);
                    pos = y + ch + lp.bottomMargin + spacing;
                } else {
                    final int free = crossInner - ch - lp.topMargin - lp.bottomMargin;
                    final int y = getPaddingTop() + lp.topMargin + (align == -1 || align == 2 ? 0 : align == 1 ? free : free / 2);
                    int x = pos + lp.leftMargin;
                    if (rtl) {
                        x = width - x - cw;
                    }
                    c.layout(x, y, x + cw, y + ch);
                    pos = pos + lp.leftMargin + cw + lp.rightMargin + spacing;
                }
            }
        }

        // Reordering rows of a for with .onMove: hold a row, drag it, release.
        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            return dragging != null || super.onInterceptTouchEvent(ev);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            if (ev.getAction() == MotionEvent.ACTION_DOWN && vertical) {
                final View row = childAt(ev.getX(), ev.getY());
                if (row != null && ((LP) row.getLayoutParams()).move != null) {
                    dragStartX = ev.getX();
                    dragStartY = ev.getY();
                    final View target = row;
                    removeCallbacks(startDrag);
                    startDrag = () -> {
                        dragging = target;
                        dragFrom = indexOfChild(target);
                        target.setElevation(AndroidUtilities.dp(6));
                        target.animate().scaleX(1.02f).scaleY(1.02f).setDuration(150).start();
                        try {
                            target.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                        } catch (Exception ignore) {
                        }
                        getParent().requestDisallowInterceptTouchEvent(true);
                    };
                    postDelayed(startDrag, 400);
                }
            } else if (ev.getAction() == MotionEvent.ACTION_MOVE && dragging == null) {
                if (Math.abs(ev.getY() - dragStartY) > AndroidUtilities.dp(8) || Math.abs(ev.getX() - dragStartX) > AndroidUtilities.dp(8)) {
                    removeCallbacks(startDrag);
                }
            } else if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                removeCallbacks(startDrag);
            }
            if (dragging != null) {
                onTouchEvent(ev);
                return true;
            }
            return super.dispatchTouchEvent(ev);
        }

        private Runnable startDrag = () -> {
        };

        private View childAt(float x, float y) {
            for (int i = getChildCount() - 1; i >= 0; i--) {
                final View c = getChildAt(i);
                if (c.getVisibility() == VISIBLE && x >= c.getLeft() && x < c.getRight() && y >= c.getTop() && y < c.getBottom()) {
                    return c;
                }
            }
            return null;
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (dragging == null) {
                return super.onTouchEvent(ev);
            }
            final LP lp = (LP) dragging.getLayoutParams();
            switch (ev.getAction()) {
                case MotionEvent.ACTION_MOVE:
                    dragging.setTranslationY(ev.getY() - dragStartY);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    final float center = dragging.getTop() + dragging.getTranslationY() + dragging.getHeight() / 2f;
                    int to = lp.groupStart;
                    for (int i = lp.groupStart; i < Math.min(getChildCount(), lp.groupStart + lp.groupSize); i++) {
                        final View c = getChildAt(i);
                        if (c != dragging && center > c.getTop() + c.getHeight() / 2f) {
                            to = i + (i < dragFrom ? 1 : 0);
                        }
                    }
                    if (center < getChildAt(lp.groupStart).getTop() + getChildAt(lp.groupStart).getHeight() / 2f) {
                        to = lp.groupStart;
                    }
                    final View row = dragging;
                    dragging = null;
                    row.animate().translationY(0).scaleX(1f).scaleY(1f).setDuration(150).withEndAction(() -> row.setElevation(0)).start();
                    final int from = dragFrom - lp.groupStart;
                    final int target = Math.max(0, Math.min(lp.groupSize - 1, to - lp.groupStart));
                    if (ev.getAction() == MotionEvent.ACTION_UP && from != target && lp.move != null) {
                        final HashMap<String, Object> implicit = new HashMap<>();
                        implicit.put("from", (long) from);
                        implicit.put("to", (long) target);
                        doc.run(lp.move, implicit);
                    }
                    break;
                }
            }
            return true;
        }
    }

    final class ZStack extends ViewGroup {
        int gravity = Gravity.CENTER;

        ZStack(Context context) {
            super(context);
            setClipChildren(false);
        }

        @Override
        public LayoutParams generateLayoutParams(android.util.AttributeSet attrs) {
            return new LP();
        }

        @Override
        protected LayoutParams generateDefaultLayoutParams() {
            return new LP();
        }

        @Override
        protected boolean checkLayoutParams(LayoutParams p) {
            return p instanceof LP;
        }

        @Override
        protected LayoutParams generateLayoutParams(LayoutParams p) {
            return new LP();
        }

        private boolean fillsW(LP lp) {
            return lp.fixedW < 0 && (lp.fillW || lp.greedyW || lp.grow);
        }

        private boolean fillsH(LP lp) {
            return lp.fixedH < 0 && (lp.fillH || lp.greedyH || lp.grow);
        }

        private int spec(int fixed, boolean fills, int avail, boolean bounded, int margins) {
            if (fixed >= 0) {
                return MeasureSpec.makeMeasureSpec(fixed, MeasureSpec.EXACTLY);
            }
            if (!bounded) {
                return MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            }
            return MeasureSpec.makeMeasureSpec(Math.max(0, avail - margins), fills ? MeasureSpec.EXACTLY : MeasureSpec.AT_MOST);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int wMode = MeasureSpec.getMode(widthMeasureSpec), hMode = MeasureSpec.getMode(heightMeasureSpec);
            final int padW = getPaddingLeft() + getPaddingRight(), padH = getPaddingTop() + getPaddingBottom();
            final int availW = Math.max(0, MeasureSpec.getSize(widthMeasureSpec) - padW), availH = Math.max(0, MeasureSpec.getSize(heightMeasureSpec) - padH);
            final boolean bw = wMode != MeasureSpec.UNSPECIFIED, bh = hMode != MeasureSpec.UNSPECIFIED;
            int contentW = 0, contentH = 0;
            boolean anyFillW = false, anyFillH = false;
            for (int i = 0; i < getChildCount(); i++) {
                final View c = getChildAt(i);
                if (c.getVisibility() == GONE) {
                    continue;
                }
                final LP lp = (LP) c.getLayoutParams();
                anyFillW |= fillsW(lp);
                anyFillH |= fillsH(lp);
                if (fillsW(lp) && fillsH(lp)) {
                    continue;
                }
                c.measure(spec(lp.fixedW, false, availW, bw, lp.leftMargin + lp.rightMargin), spec(lp.fixedH, false, availH, bh, lp.topMargin + lp.bottomMargin));
                if (!fillsW(lp)) {
                    contentW = Math.max(contentW, c.getMeasuredWidth() + lp.leftMargin + lp.rightMargin);
                }
                if (!fillsH(lp)) {
                    contentH = Math.max(contentH, c.getMeasuredHeight() + lp.topMargin + lp.bottomMargin);
                }
            }
            final int w = wMode == MeasureSpec.EXACTLY || anyFillW && bw ? availW : contentW;
            final int h = hMode == MeasureSpec.EXACTLY || anyFillH && bh ? availH : contentH;
            for (int i = 0; i < getChildCount(); i++) {
                final View c = getChildAt(i);
                if (c.getVisibility() == GONE) {
                    continue;
                }
                final LP lp = (LP) c.getLayoutParams();
                if (fillsW(lp) || fillsH(lp)) {
                    c.measure(spec(lp.fixedW, fillsW(lp), w, true, lp.leftMargin + lp.rightMargin), spec(lp.fixedH, fillsH(lp), h, true, lp.topMargin + lp.bottomMargin));
                }
            }
            setMeasuredDimension(w + padW, h + padH);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            final int innerW = r - l - getPaddingLeft() - getPaddingRight(), innerH = b - t - getPaddingTop() - getPaddingBottom();
            final int abs = Gravity.getAbsoluteGravity(gravity, getLayoutDirection());
            for (int i = 0; i < getChildCount(); i++) {
                final View c = getChildAt(i);
                if (c.getVisibility() == GONE) {
                    continue;
                }
                final LP lp = (LP) c.getLayoutParams();
                final int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
                final int freeW = innerW - cw - lp.leftMargin - lp.rightMargin, freeH = innerH - ch - lp.topMargin - lp.bottomMargin;
                final int hg = abs & Gravity.HORIZONTAL_GRAVITY_MASK, vg = gravity & Gravity.VERTICAL_GRAVITY_MASK;
                final int x = getPaddingLeft() + lp.leftMargin + (hg == Gravity.LEFT ? 0 : hg == Gravity.RIGHT ? freeW : freeW / 2);
                final int y = getPaddingTop() + lp.topMargin + (vg == Gravity.TOP ? 0 : vg == Gravity.BOTTOM ? freeH : freeH / 2);
                c.layout(x, y, x + cw, y + ch);
            }
        }
    }

    /** A lazy List: rows are evaluated and built when they scroll into view. */
    static final class LoomList extends RecyclerView {
        final AlkuGramLoomView host;
        final ArrayList<VNode> segments = new ArrayList<>();
        int total;

        LoomList(Context context, AlkuGramLoomView host) {
            super(context);
            this.host = host;
            setLayoutManager(new LinearLayoutManager(context));
            setItemAnimator(null);
            setVerticalScrollBarEnabled(false);
            setAdapter(new Adapter<ViewHolder>() {
                @NonNull
                @Override
                public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                    final FrameLayout cell = new FrameLayout(parent.getContext());
                    cell.setLayoutParams(new RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
                    return new ViewHolder(cell) {
                    };
                }

                @Override
                public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
                    final VNode node = nodeAt(position);
                    final FrameLayout cell = (FrameLayout) holder.itemView;
                    if (node == null) {
                        cell.removeAllViews();
                        return;
                    }
                    final View old = cell.getChildCount() > 0 ? cell.getChildAt(0) : null;
                    final View v = host.reconcile(old, node);
                    final Holder h = holder(v);
                    final FrameLayout.LayoutParams lp = host.frameParams(h.kind, h.style, true);
                    if (v != old) {
                        cell.removeAllViews();
                        cell.addView(v, lp);
                    } else {
                        v.setLayoutParams(lp);
                    }
                }

                @Override
                public int getItemCount() {
                    return total;
                }
            });
        }

        void setNodes(List<Object> children) {
            segments.clear();
            total = 0;
            for (Object o : children) {
                if (o instanceof VNode) {
                    final VNode n = (VNode) o;
                    if (n.type.equals("#lazy")) {
                        segments.add(n);
                        total += n.lazy.items.size();
                    } else if (n.type.equals("#group")) {
                        for (VNode k : flatNodes(n.children)) {
                            segments.add(k);
                            total++;
                        }
                    } else {
                        segments.add(n);
                        total++;
                    }
                }
            }
            getAdapter().notifyDataSetChanged();
        }

        VNode nodeAt(int position) {
            int p = position;
            for (VNode s : segments) {
                if (s.type.equals("#lazy")) {
                    final int size = s.lazy.items.size();
                    if (p < size) {
                        synchronized (host.doc.lock) {
                            try {
                                return host.doc.evaluateRow(s.lazy, p);
                            } catch (RuntimeException e) {
                                FileLog.e("AlkuGramLoom row: " + e.getMessage());
                                return null;
                            }
                        }
                    }
                    p -= size;
                } else {
                    if (p == 0) {
                        return s;
                    }
                    p--;
                }
            }
            return null;
        }

        int findRow(String id) {
            for (int i = 0; i < total; i++) {
                final VNode n = nodeAt(i);
                if (n != null && id.equals(n.id())) {
                    return i;
                }
            }
            return -1;
        }
    }

    // endregion
}
