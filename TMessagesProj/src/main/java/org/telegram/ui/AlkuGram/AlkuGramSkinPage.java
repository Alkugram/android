package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.accessibility.AccessibilityManager;

import org.alkugram.loom.LoomFrame;
import org.alkugram.loom.LoomHost;
import org.alkugram.loom.LoomText;
import org.alkugram.loom.LoomView;
import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AlkuGramFonts;
import org.telegram.messenger.AlkuGramIosDesign;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.ui.ActionBar.Theme;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One screen of a skin: a Loom page and what the `alku` library gives it (assets/alkugram/skins/alku.json). The page
 * only shows what the screen hands over and asks to open things by name; the screen decides what each name may do.
 */
public class AlkuGramSkinPage extends LoomView implements LoomHost.App, LoomView.Resources {

    /** The Java screen a page stands in for. */
    public interface Screen {
        Map<String, Object> skinProfile();

        List<Object> skinSettings();

        void skinOpen(String name);

        View skinContent(String name);

        /** The size of content in points, or null. */
        double[] skinContentSize(String name);

        /** A drawable by the name a row gave, or null. */
        Drawable skinImage(String name);

        String skinVersion();

        void skinScrolled(int dy);

        /** The page can't run any more: the Java screen takes over. */
        void skinFailed(String error);
    }

    private static final String WINDOW = "alku.window", PROFILE = "alku.profile", SETTINGS = "alku.settings",
            OPEN = "alku.open";
    private static final String[] FUNCTIONS = {WINDOW, PROFILE, SETTINGS, OPEN};

    /** The last compiled page, so that reopening a screen doesn't compile it again. Main thread only. */
    private static String compiledKey;
    private static LoomHost.Page compiled;

    public final AlkuGramSkins.Skin skin;
    private final Screen screen;
    private final Theme.ResourcesProvider resourcesProvider;
    private final HashMap<Long, String> subscriptions = new HashMap<>();
    private final HashMap<Long, Object> shown = new HashMap<>();
    private double insetTop, insetBottom;
    private boolean tabs;
    private int lastScroll;

    public AlkuGramSkinPage(Context context, AlkuGramSkins.Skin skin, Screen screen, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.skin = skin;
        this.screen = screen;
        this.resourcesProvider = resourcesProvider;
        setIosControls(true);
        LoomText.fonts = new LoomText.Fonts() {
            @Override
            public Typeface typeface(int weight) {
                return AlkuGramSkinPage.typeface(weight);
            }

            @Override
            public float letterSpacing() {
                // Inter is wider than the iPhone's own font: this brings the words to the same width
                return AlkuGramFonts.regular() == null && AlkuGramConfig.iosDesign ? -0.025f : 0;
            }
        };
        setResources(this);
        setFailure(screen::skinFailed);
        updateTheme();
    }

    /** The font chosen in Appearance, or Inter with the iOS design, as on the other screens. */
    public static Typeface typeface(int weight) {
        if (AlkuGramFonts.regular() != null) {
            return weight >= 500 ? AlkuGramFonts.bold() : AlkuGramFonts.regular();
        }
        if (!AlkuGramConfig.iosDesign) {
            return null;
        }
        return weight >= 700 ? AlkuGramIosDesign.boldTypeface() : weight >= 600 ? AlkuGramIosDesign.semibold()
                : weight >= 500 ? AlkuGramIosDesign.medium() : AlkuGramIosDesign.regular();
    }

    /** The skin whose page replaces the screen now, or null: no page, or a screen reader is on, which pages don't serve yet. */
    public static AlkuGramSkins.Skin skinFor(Context context, String screen) {
        AlkuGramSkins.Skin skin = AlkuGramSkins.current();
        if (!skin.replaces(screen)) {
            return null;
        }
        AccessibilityManager manager = (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        return manager != null && manager.isTouchExplorationEnabled() ? null : skin;
    }

    /** Compiles the skin's page and shows it. */
    public void open(String name) throws LoomHost.LoomException {
        String source = AlkuGramSkins.page(skin, name);
        if (source == null) {
            throw new LoomHost.LoomException("no " + name + ".loom in the skin " + skin.id);
        }
        String key = name + "\n" + source;
        if (compiled == null || !key.equals(compiledKey)) {
            long started = System.nanoTime();
            LoomHost.Page page = LoomHost.compile(source, name + ".loom", null, new String[]{AlkuGramSkins.library()}, null, null);
            FileLog.d("alkugram skin: " + skin.id + "/" + name + " compiled in " + (System.nanoTime() - started) / 1000000 + " ms");
            if (compiled != null) {
                compiled.free();
            }
            compiled = page;
            compiledKey = key;
        }
        open(compiled, this);
    }

    @Override
    public void close() {
        super.close();
        if (subscriptions != null) {
            subscriptions.clear();
            shown.clear();
        }
    }

    /** Room for the system bars and the tab bar, in pixels. */
    public void setInsets(int top, int bottom, boolean tabs) {
        insetTop = top / AndroidUtilities.density;
        insetBottom = bottom / AndroidUtilities.density;
        this.tabs = tabs;
        refresh();
    }

    public void updateTheme() {
        boolean dark = AndroidUtilities.computePerceivedBrightness(color(Theme.key_windowBackgroundWhite)) < 0.5f;
        int text = color(Theme.key_windowBackgroundWhiteBlackText);
        HashMap<String, Integer> colors = new HashMap<>();
        colors.put("text", text);
        colors.put("secondary", color(Theme.key_windowBackgroundWhiteGrayText2));
        colors.put("background", color(Theme.key_windowBackgroundGray));
        colors.put("card", color(Theme.key_windowBackgroundWhite));
        colors.put("separator", Theme.multAlpha(text, dark ? 0.12f : 0.21f));
        colors.put("chevron", Theme.multAlpha(text, 0.28f));
        colors.put("pressed", Theme.multAlpha(text, 0.08f));
        colors.put("accent", skin.accent != 0 ? skin.accent : color(Theme.key_windowBackgroundWhiteBlueText));
        // iPhone: badges keep the theme's own fill on a tinted page (PeerInfoBackdropTheme leaves itemCheckColors)
        int badge = skin.accent != 0 ? skin.accent : Theme.getColor(Theme.key_windowBackgroundWhiteBlueText, Theme.getWindowsProvider(resourcesProvider));
        colors.put("badge", badge);
        colors.put("badgeText", AndroidUtilities.computePerceivedBrightness(badge) > 0.8f ? 0xFF000000 : 0xFFFFFFFF);
        if (resourcesProvider instanceof AlkuGramProfileBackdrop && ((AlkuGramProfileBackdrop) resourcesProvider).isActive()) {
            // a page tinted by the profile's backdrop has white text, whatever the theme (PeerInfoBackdropTheme.theme)
            dark = true;
            colors.put("separator", 0x26FFFFFF);
            colors.put("chevron", Theme.multAlpha(color(Theme.key_windowBackgroundWhiteGrayText2), 0.7f));
            colors.put("pressed", 0x1AFFFFFF);
        }
        setTheme(colors, dark);
    }

    private int color(int key) {
        return Theme.getColor(key, resourcesProvider);
    }

    /** Sends the page what changed since the last time. */
    public void refresh() {
        LoomHost host = host();
        if (host == null) {
            return;
        }
        for (Map.Entry<Long, String> entry : new HashMap<>(subscriptions).entrySet()) {
            Object value = value(entry.getValue());
            if (value != null && !value.equals(shown.get(entry.getKey()))) {
                shown.put(entry.getKey(), value);
                host.deliver(entry.getKey(), value);
            }
        }
    }

    private Object value(String source) {
        switch (source) {
            case WINDOW: {
                HashMap<String, Object> window = new HashMap<>();
                window.put("top", insetTop);
                window.put("bottom", insetBottom);
                window.put("tabs", tabs);
                return window;
            }
            case PROFILE:
                return screen.skinProfile();
            case SETTINGS:
                return withImages(screen.skinSettings());
            default:
                return null;
        }
    }

    /** Marks the rows that the skin has its own picture for: `tile`. */
    @SuppressWarnings("unchecked")
    private List<Object> withImages(List<Object> sections) {
        for (Object section : sections) {
            for (Object row : (List<Object>) ((Map<String, Object>) section).get("rows")) {
                Map<String, Object> values = (Map<String, Object>) row;
                values.put("tile", ownImage(String.valueOf(values.get("icon"))) != null);
            }
        }
        return sections;
    }

    private final HashMap<String, Drawable> images = new HashMap<>();

    /** The skin's own `name.png`, drawn at 4 pixels a point. */
    private Drawable ownImage(String name) {
        if (!images.containsKey(name)) {
            byte[] bytes = AlkuGramSkins.readFile(skin, name + ".png");
            Bitmap bitmap = bytes == null ? null : BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bitmap != null) {
                bitmap.setDensity(4 * 160);
            }
            images.put(name, bitmap == null ? null : new BitmapDrawable(getResources(), bitmap));
        }
        return images.get(name);
    }

    // ---- What the page asks ----

    @Override
    public String[] functions() {
        return FUNCTIONS;
    }

    @Override
    public Object subscribe(LoomHost host, long subscription, String function, List<Object> arguments) {
        Object value = value(function);
        subscriptions.put(subscription, function);
        shown.put(subscription, value);
        return value;
    }

    @Override
    public void unsubscribe(long subscription) {
        subscriptions.remove(subscription);
        shown.remove(subscription);
    }

    @Override
    public String string(String key, List<Object> arguments) {
        switch (key) {
            case "edit":
                return alkuL("Изм.", "Edit", "编辑", "تعديل");
            case "search":
                return alkuL("Поиск", "Search", "搜索", "بحث");
            case "qr":
                return alkuL("QR-код", "QR Code", "二维码", "رمز QR");
            case "version":
                return screen.skinVersion();
            default:
                return null;
        }
    }

    @Override
    public void onFault(String fault) {
        FileLog.e("alkugram skin: " + skin.id + ": " + fault);
    }

    @Override
    public void onEvent(LoomHost host, LoomFrame.Event event) {
        if (event.kind != LoomFrame.Event.CALL || event.function < 0 || event.function >= FUNCTIONS.length
                || !OPEN.equals(FUNCTIONS[event.function]) || event.arguments.isEmpty()) {
            return;
        }
        String name = String.valueOf(event.arguments.get(0));
        // not inside the engine's call: the screen may close this page
        AndroidUtilities.runOnUIThread(() -> {
            if (host() != null && isAttachedToWindow()) {
                screen.skinOpen(name);
            }
        });
    }

    @Override
    public Drawable image(String name) {
        Drawable own = ownImage(name);
        return own != null ? own : screen.skinImage(name);
    }

    @Override
    public View content(String name) {
        return screen.skinContent(name);
    }

    @Override
    public double[] contentSize(String name) {
        return screen.skinContentSize(name);
    }

    // ---- Scrolling ----

    @Override
    protected void onScrolled(double at) {
        int y = Math.round((float) at * AndroidUtilities.density);
        int dy = y - lastScroll;
        lastScroll = y;
        if (dy != 0) {
            screen.skinScrolled(dy);
        }
    }

    public int scrollY() {
        return lastScroll;
    }
}
