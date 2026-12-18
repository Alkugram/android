/*
 * AlkuGram for Android: the interface effects plugins turn on (iOS AlkuGramFestive.particles / screenFilter / flow):
 * particles over the interface (alkugram_ui.set_particles, AlkuGram.ui.setParticles), a screen filter (tint, vignette,
 * grain: set_screen_filter / setFilter) and a flowing gradient (set_flow / setFlow). The drawing is native
 * (ui/AlkuGram/AlkuGramEffectsView); this class keeps the settings and which plugin owns each effect, so an effect
 * goes away with the plugin that turned it on. Nothing is persisted. Settings change on the main thread.
 */

package org.telegram.messenger;

import android.graphics.Color;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;

public final class AlkuGramUIEffects {

    public static final String[] PARTICLE_KINDS = {"snow", "hearts", "stars", "confetti", "leaves", "petals", "bubbles", "sparkles", "emoji"};

    public static final class Particles {
        public boolean enabled;
        public String kind = "hearts";
        /** Characters for "emoji" (one is picked per particle). */
        public ArrayList<String> emoji = new ArrayList<>();
        public int count = 40;
        public float speed = 1f;
        public float size = 1f;
        public float opacity = 0.9f;
        /** Empty: the kind's own colours. */
        public int[] colors = new int[0];
        /** px/s (points) sideways. */
        public float wind;
        public boolean rises;
        public boolean spins = true;
        /** 0 everywhere, 1 chats only, 2 chats and the chat list. */
        public int area;

        public String spriteKey() {
            return kind + "|" + TextUtils.join(",", emoji) + "|" + java.util.Arrays.toString(colors);
        }
    }

    public static final class Filter {
        public Integer tint;
        public float tintAlpha;
        public float vignette;
        public float grain;

        public boolean isActive() {
            return (tint != null && tintAlpha > 0.001f) || vignette > 0.001f || grain > 0.001f;
        }
    }

    public static final class Flow {
        /** null: off. Empty: the default colours. */
        public int[] colors;
        public float alpha = 0.18f;
        public float speed = 1f;

        public boolean isActive() {
            return colors != null && alpha > 0.001f;
        }
    }

    public static final int[] DEFAULT_FLOW_COLORS = {0xFF7F00FF, 0xFFE000FF, 0xFF00D1FF, 0xFF3B7AD6};

    private static Particles particles = new Particles();
    private static Filter filter = new Filter();
    private static Flow flow = new Flow();
    /** feature ("festive", "particles", "filter", "flow") → the plugin that turned it on. Main thread. */
    private static final HashMap<String, String> owners = new HashMap<>();
    private static final ArrayList<Runnable> listeners = new ArrayList<>();

    public static Particles particles() {
        return particles;
    }

    public static Filter filter() {
        return filter;
    }

    public static Flow flow() {
        return flow;
    }

    public static void addListener(Runnable listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    private static void notifyChanged() {
        for (Runnable listener : new ArrayList<>(listeners)) {
            listener.run();
        }
    }

    /**
     * The native-UI commands shared by Python (alkugram_ui) and JavaScript (AlkuGram.ui.set*): "festive",
     * "ui_particles", "ui_filter", "ui_flow". Any thread.
     */
    public static void handle(String command, boolean enabled, JSONObject values, String owner) {
        final JSONObject v = values == null ? new JSONObject() : values;
        final String o = TextUtils.isEmpty(owner) || "null".equals(owner) ? null : owner;
        AndroidUtilities.runOnUIThread(() -> {
            switch (command) {
                case "festive":
                    setOwner("festive", enabled ? o : null);
                    AlkuGramFestive.apply(enabled, v);
                    return;
                case "ui_particles":
                    setOwner("particles", enabled ? o : null);
                    particles = parseParticles(enabled, v);
                    break;
                case "ui_filter":
                    setOwner("filter", enabled ? o : null);
                    filter = enabled ? parseFilter(v) : new Filter();
                    break;
                case "ui_flow":
                    setOwner("flow", enabled ? o : null);
                    flow = enabled ? parseFlow(v) : new Flow();
                    break;
                default:
                    return;
            }
            notifyChanged();
        });
    }

    private static void setOwner(String feature, String owner) {
        if (owner == null) {
            owners.remove(feature);
        } else {
            owners.put(feature, owner);
        }
    }

    /** The plugin was turned off, deleted or reloaded: whatever look it turned on goes away (iOS plugin_unloaded). */
    public static void removeOwner(String owner) {
        if (TextUtils.isEmpty(owner)) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            boolean changed = false;
            for (String feature : new ArrayList<>(owners.keySet())) {
                if (!owner.equals(owners.get(feature))) {
                    continue;
                }
                owners.remove(feature);
                switch (feature) {
                    case "festive":
                        AlkuGramFestive.apply(false, null);
                        break;
                    case "particles":
                        particles = new Particles();
                        changed = true;
                        break;
                    case "filter":
                        filter = new Filter();
                        changed = true;
                        break;
                    case "flow":
                        flow = new Flow();
                        changed = true;
                        break;
                }
            }
            if (changed) {
                notifyChanged();
            }
        });
    }

    // region Parsing (iOS alkuGramParticleSettings / alkuGramScreenFilter / alkuGramFlowSettings)

    /** "#RRGGBB", "#AARRGGBB", "0x…" or a number 0xRRGGBB / 0xAARRGGBB; null if malformed. */
    public static Integer color(Object raw) {
        if (raw instanceof Boolean) {
            return null;
        }
        if (raw instanceof Number) {
            final long value = ((Number) raw).longValue();
            return value > 0xFFFFFFL ? (int) value : (int) (0xFF000000L | value);
        }
        if (!(raw instanceof String)) {
            return null;
        }
        String hex = ((String) raw).trim();
        if (hex.startsWith("#")) {
            hex = hex.substring(1);
        } else if (hex.toLowerCase().startsWith("0x")) {
            hex = hex.substring(2);
        }
        if (hex.length() != 6 && hex.length() != 8) {
            return null;
        }
        try {
            final long value = Long.parseLong(hex, 16);
            return hex.length() == 8 ? (int) value : (int) (0xFF000000L | value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static int[] colors(Object raw) {
        final ArrayList<Integer> list = new ArrayList<>();
        if (raw instanceof JSONArray) {
            final JSONArray array = (JSONArray) raw;
            for (int i = 0; i < array.length(); i++) {
                final Integer c = color(array.opt(i));
                if (c != null) {
                    list.add(c);
                }
            }
        }
        final int[] result = new int[list.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = list.get(i);
        }
        return result;
    }

    private static Float number(JSONObject values, String key) {
        final Object v = values.opt(key);
        return v instanceof Number ? ((Number) v).floatValue() : null;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    private static Particles parseParticles(boolean enabled, JSONObject values) {
        final Particles p = new Particles();
        p.enabled = enabled;
        if (!enabled) {
            return p;
        }
        final Object kind = values.opt("kind");
        if (kind instanceof String) {
            final String k = ((String) kind).toLowerCase();
            for (String known : PARTICLE_KINDS) {
                if (known.equals(k)) {
                    p.kind = k;
                    break;
                }
            }
        }
        final Object emoji = values.opt("emoji");
        if (emoji instanceof String) {
            // One entry per user-perceived character, so flags and ZWJ sequences stay whole.
            final java.text.BreakIterator it = java.text.BreakIterator.getCharacterInstance();
            final String text = (String) emoji;
            it.setText(text);
            int start = it.first();
            for (int end = it.next(); end != java.text.BreakIterator.DONE; start = end, end = it.next()) {
                final String part = text.substring(start, end);
                if (!part.trim().isEmpty()) {
                    p.emoji.add(part);
                }
            }
            if (!values.has("kind")) {
                p.kind = "emoji";
            }
        } else if (emoji instanceof JSONArray) {
            final JSONArray array = (JSONArray) emoji;
            for (int i = 0; i < array.length(); i++) {
                p.emoji.add(String.valueOf(array.opt(i)));
            }
            if (!values.has("kind")) {
                p.kind = "emoji";
            }
        }
        final Object count = values.opt("count");
        if (count instanceof Number) {
            p.count = Math.max(1, Math.min(200, ((Number) count).intValue()));
        }
        Float f;
        if ((f = number(values, "speed")) != null) p.speed = clamp(f, 0.05f, 5f);
        if ((f = number(values, "size")) != null) p.size = clamp(f, 0.2f, 5f);
        if ((f = number(values, "opacity")) != null) p.opacity = clamp(f, 0f, 1f);
        if ((f = number(values, "wind")) != null) p.wind = clamp(f, -200f, 200f);
        if (values.opt("rise") instanceof Boolean) p.rises = values.optBoolean("rise");
        if (values.opt("spin") instanceof Boolean) p.spins = values.optBoolean("spin");
        final Object area = values.opt("area");
        if (area instanceof Number) {
            p.area = Math.max(0, Math.min(2, ((Number) area).intValue()));
        }
        if (values.opt("colors") instanceof JSONArray) {
            p.colors = colors(values.opt("colors"));
        } else {
            final Integer c = color(values.opt("color"));
            if (c != null) {
                p.colors = new int[]{c};
            }
        }
        return p;
    }

    private static Filter parseFilter(JSONObject values) {
        final Filter f = new Filter();
        f.tint = color(values.opt("tint"));
        final Float tintAlpha = number(values, "tint_alpha");
        f.tintAlpha = clamp(tintAlpha != null ? tintAlpha : (f.tint != null ? 0.15f : 0f), 0f, 0.8f);
        final Float vignette = number(values, "vignette");
        f.vignette = clamp(vignette != null ? vignette : 0f, 0f, 1f);
        final Float grain = number(values, "grain");
        f.grain = clamp(grain != null ? grain : 0f, 0f, 1f);
        return f;
    }

    private static Flow parseFlow(JSONObject values) {
        final Flow f = new Flow();
        f.colors = values.opt("colors") instanceof JSONArray ? colors(values.opt("colors")) : new int[0];
        final Float alpha = number(values, "alpha");
        f.alpha = clamp(alpha != null ? alpha : 0.18f, 0f, 0.6f);
        final Float speed = number(values, "speed");
        f.speed = clamp(speed != null ? speed : 1f, 0.1f, 5f);
        return f;
    }

    // endregion

    /** The palette a flow draws: 1 colour becomes a soft three-stop band, none the defaults; at most 6. */
    public static int[] flowPalette(int[] colors) {
        if (colors == null || colors.length == 0) {
            return DEFAULT_FLOW_COLORS;
        }
        if (colors.length == 1) {
            final int c = colors[0];
            return new int[]{c, Color.argb((int) (Color.alpha(c) * 0.55f), Color.red(c), Color.green(c), Color.blue(c)), c};
        }
        if (colors.length > 6) {
            final int[] six = new int[6];
            System.arraycopy(colors, 0, six, 0, 6);
            return six;
        }
        return colors;
    }

    private AlkuGramUIEffects() {
    }
}
