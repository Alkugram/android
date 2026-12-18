package org.telegram.ui.Wallet;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AlkuGram: paints a MyTonWallet card from the NFT's own traits. The NFT preview is a poster with a
 * title, a sample balance and a badge, so it is never the card face. The face is MyTonWallet's own
 * renderer ({@link MtwCardBackgroundRenderer}); traits that do not form a valid seed fall back to a
 * local approximation of the same traits. Images are 400 x 232 at 2x.
 */
public final class AlkuGramMtwCardArtwork {

    private static final HashMap<String, Bitmap> cache = new HashMap<>();
    private static final float WIDTH = 400f;
    private static final float HEIGHT = 232f;

    private AlkuGramMtwCardArtwork() {
    }

    /** Trait names lowercased, empty values dropped. */
    public static Map<String, String> normalized(Map<String, String> attributes) {
        final HashMap<String, String> result = new HashMap<>();
        if (attributes != null) {
            for (Map.Entry<String, String> entry : attributes.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && !entry.getValue().isEmpty()) {
                    result.put(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue());
                }
            }
        }
        return result;
    }

    /** The card face for these traits. Slow on first use (vector paths and large blurs): call off the UI thread. */
    public static Bitmap image(Context context, Map<String, String> attributes, String cardType) {
        final Map<String, String> traits = normalized(attributes);
        final ArrayList<String> keys = new ArrayList<>(traits.keySet());
        Collections.sort(keys);
        final StringBuilder key = new StringBuilder(cardType == null ? "" : cardType).append('|');
        for (String name : keys) {
            key.append(name).append('=').append(traits.get(name)).append(';');
        }
        synchronized (cache) {
            final Bitmap cached = cache.get(key.toString());
            if (cached != null && !cached.isRecycled()) {
                return cached;
            }
        }
        Bitmap image = officialImage(context, traits, cardType == null ? "" : cardType);
        if (image == null) {
            image = Bitmap.createBitmap(800, 464, Bitmap.Config.ARGB_8888);
            final Canvas canvas = new Canvas(image);
            canvas.scale(2f, 2f);
            drawApproximation(canvas, traits, cardType == null ? "" : cardType);
        }
        synchronized (cache) {
            if (cache.size() > 32) {
                cache.clear();
            }
            cache.put(key.toString(), image);
        }
        return image;
    }

    private static Bitmap officialImage(Context context, Map<String, String> attributes, String cardType) {
        final MtwCardBackgroundLibrary library = MtwCardBackgroundLibrary.get(context);
        if (library == null) {
            return null;
        }
        final HashMap<String, String> chosen = new HashMap<>();
        for (MtwCardBackgroundLibrary.Attribute attribute : library.attributes) {
            final String raw = attributes.containsKey(attribute.name.toLowerCase(Locale.ROOT)) ? attributes.get(attribute.name.toLowerCase(Locale.ROOT)) : "";
            String match = match(raw, attribute.options);
            if (match == null && "Card Type".equals(attribute.name)) {
                match = match(cardType, attribute.options);
            }
            if (match == null) {
                match = fallback(attribute, chosen);
            }
            if (match == null) {
                return null;
            }
            chosen.put(attribute.name, match);
        }
        try {
            final MtwCardBackgroundSeed seed = MtwCardBackgroundSeed.fromTraits(chosen, library.attributes);
            return MtwCardBackgroundRenderer.image(seed, library, 2f, true);
        } catch (MtwCardBackgroundSeed.InvalidSeedException e) {
            return null;
        }
    }

    private static String match(String raw, List<String> options) {
        if (options.contains(raw)) {
            return raw;
        }
        for (String option : options) {
            if (option.equalsIgnoreCase(raw)) {
                return option;
            }
        }
        final String words = words(raw);
        if (words.isEmpty()) {
            return null;
        }
        for (String option : options) {
            if (words(option).equals(words)) {
                return option;
            }
        }
        return null;
    }

    private static String firstMatching(List<String> options, String contains, boolean negate, String alsoNotContains) {
        for (String option : options) {
            final boolean has = option.contains(contains);
            if (negate ? !has && (alsoNotContains == null || !option.contains(alsoNotContains)) : has) {
                return option;
            }
        }
        return null;
    }

    private static String fallback(MtwCardBackgroundLibrary.Attribute attribute, Map<String, String> chosen) {
        final List<String> options = attribute.options;
        final String first = options.isEmpty() ? null : options.get(0);
        String result;
        switch (attribute.name) {
            case "Background":
            case "Shine":
                result = firstMatching(options, "Premium", true, "Radioactive");
                return result != null ? result : first;
            case "Text": {
                final String type = chosen.containsKey("Card Type") ? chosen.get("Card Type") : "";
                if (type.contains("Silver") || type.contains("Gold")) {
                    return options.contains("Dark") ? "Dark" : first;
                }
                return options.contains("Light") ? "Light" : first;
            }
            case "Texture Color":
            case "Texture Size":
            case "Texture Rotation":
            case "Texture Position X":
            case "Texture Position Y": {
                final String texture = chosen.containsKey("Texture Type") ? chosen.get("Texture Type") : "";
                if (texture.contains("Virgin")) {
                    result = firstMatching(options, "Virgin", false, null);
                    return result != null ? result : first;
                }
                result = firstMatching(options, "Virgin", true, "Premium");
                return result != null ? result : first;
            }
            default:
                result = firstMatching(options, "Virgin", false, null);
                if (result != null) {
                    return result;
                }
                if (options.contains("No")) {
                    return "No";
                }
                result = firstMatching(options, "Premium", true, null);
                return result != null ? result : first;
        }
    }

    /** Letters, digits and spaces only, single-spaced and lowercased: "⚜️ Gold" -> "gold". */
    static String words(String value) {
        if (value == null) {
            return "";
        }
        final StringBuilder result = new StringBuilder();
        boolean space = false;
        for (int i = 0; i < value.length(); ) {
            final int codePoint = value.codePointAt(i);
            i += Character.charCount(codePoint);
            if (Character.isLetterOrDigit(codePoint)) {
                if (space && result.length() > 0) {
                    result.append(' ');
                }
                space = false;
                result.appendCodePoint(Character.toLowerCase(codePoint));
            } else if (codePoint == ' ') {
                space = true;
            }
        }
        return result.toString();
    }

    // region Approximation (traits that are not a valid generator seed)

    private static String trait(String name, Map<String, String> traits) {
        final String value = traits.get(name);
        return value == null ? "" : value;
    }

    private static double number(String value) {
        final StringBuilder digits = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            if (Character.isDigit(c) || c == '.' || c == '-') {
                digits.append(c);
            }
        }
        try {
            return Double.parseDouble(digits.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static void drawApproximation(Canvas canvas, Map<String, String> traits, String cardType) {
        final RectF bounds = new RectF(0, 0, WIDTH, HEIGHT);
        final String typeWords = words(trait("card type", traits));
        final String type = typeWords.isEmpty() ? cardType : typeWords;
        final String shine = words(trait("shine", traits));
        final boolean radioactive = "radioactive".equals(type) || "radioactive".equals(shine) || "radioactive".equals(cardType);
        final boolean metal = "silver".equals(type) || "gold".equals(type) || "black".equals(type) || "platinum".equals(type);
        final boolean standard = "standard".equals(type) || type.isEmpty() || radioactive && !metal;

        canvas.save();
        canvas.clipRect(bounds);
        if (standard) {
            final String name = words(trait("background", traits));
            final int[] colors;
            if (radioactive || "radioactive".equals(name)) {
                colors = new int[]{0xffb6ff8a, 0xff21c45a};
            } else {
                final int[] known = backgroundColors(name);
                colors = known != null ? known : new int[]{0xfff4f1ea, 0xffd7d2c8};
            }
            fillLinear(canvas, colors, bounds, "sea".equals(name) || "rainbow".equals(name));
            drawSpots(canvas, traits, bounds);
        } else {
            drawMetalBackground(canvas, type, bounds);
        }
        drawTexture(canvas, traits, type);
        if (!standard) {
            final boolean black = "black".equals(type);
            fillRadial(canvas, black ? 0x8cffffff : 0xd9ffffff, black ? 300f : 270f, black ? 8f : 4f, black ? 90f : 70f);
        }
        drawBorder(canvas, standard ? (radioactive ? "radioactive" : "standard") : type, shine, bounds);
        canvas.restore();
    }

    private static void drawMetalBackground(Canvas canvas, String type, RectF bounds) {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        switch (type) {
            case "gold":
                fillLinear(canvas, new int[]{0xffc4842b, 0xffffe07a, 0xffe2b34a}, bounds, false);
                break;
            case "black":
                paint.setColor(0xff050505);
                canvas.drawRect(bounds, paint);
                fillRadial(canvas, 0xff3a4060, 40f, 250f, 220f);
                break;
            case "platinum":
                paint.setColor(0xff393a3f);
                canvas.drawRect(bounds, paint);
                fillRadial(canvas, 0xff12141c, 20f, 260f, 210f);
                break;
            default:
                fillLinear(canvas, new int[]{0xfff7f7f8, 0xffc4c5c8, 0xffe6e7e9}, bounds, false);
                break;
        }
    }

    private static void drawTexture(Canvas canvas, Map<String, String> traits, String type) {
        final String texture = words(trait("texture type", traits));
        if (texture.isEmpty() || "virgin".equals(texture)) {
            return;
        }
        final float rotation = (float) number(trait("texture rotation", traits));
        final double size = number(trait("texture size", traits));
        final float scale = (float) Math.max(0.45, Math.min(1.8, (size == 0 ? 900.0 : size) / 900.0));
        final float shiftX = (float) (number(trait("texture position x", traits)) / 100.0);
        final float shiftY = (float) (number(trait("texture position y", traits)) / 100.0);
        final int color;
        if ("platinum".equals(type)) {
            color = 0xff0a0a10;
        } else if ("black".equals(type) || "silver".equals(type) || "gold".equals(type)) {
            color = 0xffffffff;
        } else {
            color = textureColor(words(trait("texture color", traits)));
        }
        final int save = "gold".equals(type) ? canvas.saveLayerAlpha(null, Math.round(0.72f * 255)) : canvas.save();
        canvas.translate(WIDTH / 2f + (shiftX - 0.5f) * 80f, HEIGHT / 2f + (shiftY - 0.5f) * 40f);
        canvas.rotate(-rotation);
        canvas.scale(scale, scale);
        canvas.translate(-WIDTH / 2f, -HEIGHT / 2f);
        final float spacing;
        final float amplitude;
        switch (texture) {
            case "intensive":
            case "double":
                spacing = 7f;
                amplitude = 5f;
                break;
            case "desert":
            case "moderate":
                spacing = 16f;
                amplitude = 10f;
                break;
            case "stretchy 1":
            case "stretchy 2":
            case "arched":
                spacing = 14f;
                amplitude = 12f;
                break;
            default:
                spacing = 9f;
                amplitude = 6f;
                break;
        }
        final RectF area = new RectF(-40f, -40f, WIDTH + 40f, HEIGHT + 40f);
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path = new Path();
        if ("desert".equals(texture) || "moderate".equals(texture)) {
            paint.setColor(AlkuGramCardDesign.withAlpha(color, 0.35f));
            for (float y = area.top; y < area.bottom; y += spacing) {
                path.moveTo(area.left, y);
                for (float x = area.left; x <= area.right; x += 6f) {
                    path.lineTo(x, y + (float) Math.sin(x / 30f) * amplitude);
                }
                path.lineTo(area.right, y + spacing * 0.45f);
                path.lineTo(area.left, y + spacing * 0.45f);
                path.close();
            }
        } else {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(0.7f);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(AlkuGramCardDesign.withAlpha(color, "black".equals(type) || "platinum".equals(type) ? 0.55f : 0.7f));
            for (float y = area.top; y < area.bottom + amplitude; y += spacing) {
                path.moveTo(area.left, y);
                for (float x = area.left; x <= area.right; x += 4f) {
                    path.lineTo(x, y + (float) Math.sin(x / 22f + y / 40f) * amplitude);
                }
            }
        }
        canvas.drawPath(path, paint);
        canvas.restoreToCount(save);
    }

    private static void drawSpots(Canvas canvas, Map<String, String> traits, RectF bounds) {
        for (String ordinal : new String[]{"first", "second", "third"}) {
            final String colorName = words(trait(ordinal + " spot color", traits));
            final String position = words(trait(ordinal + " spot position", traits));
            if (colorName.isEmpty() || "no".equals(colorName) || "no".equals(position)) {
                continue;
            }
            final int color = spotColor(colorName);
            final float x;
            final float y;
            switch (position) {
                case "i quarter":
                    x = bounds.width() * 0.22f;
                    y = bounds.height() * 0.28f;
                    break;
                case "ii quarter":
                    x = bounds.width() * 0.78f;
                    y = bounds.height() * 0.28f;
                    break;
                case "iii quarter":
                    x = bounds.width() * 0.22f;
                    y = bounds.height() * 0.74f;
                    break;
                case "iv quarter":
                    x = bounds.width() * 0.78f;
                    y = bounds.height() * 0.74f;
                    break;
                default:
                    if ("second".equals(ordinal)) {
                        x = bounds.centerX();
                        y = bounds.height() * 0.3f;
                    } else if ("third".equals(ordinal)) {
                        x = bounds.width() * 0.7f;
                        y = bounds.height() * 0.72f;
                    } else {
                        x = bounds.centerX();
                        y = bounds.centerY();
                    }
                    break;
            }
            fillRadial(canvas, color, x, y, 110f);
        }
    }

    private static void drawBorder(Canvas canvas, String type, String shine, RectF bounds) {
        final int[] colors;
        switch (type) {
            case "radioactive":
                colors = new int[]{0xff97ff9b, 0xff97ff9b};
                break;
            case "black":
                colors = new int[]{0x14ffffff, 0x47ffffff};
                break;
            case "platinum":
                colors = new int[]{0xff77777f, 0xffffffff};
                break;
            case "gold":
                colors = new int[]{0xff4c3403, 0xffffe7a3};
                break;
            case "silver":
                colors = new int[]{0xff6e6e6e, 0xffffffff};
                break;
            default:
                colors = new int[]{0x738c94b0, 0xccffffff};
                break;
        }
        final boolean horizontal = "left".equals(shine) || "right".equals(shine);
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth("black".equals(type) ? 2.4f : 1.8f);
        paint.setShader(horizontal
            ? new LinearGradient(bounds.left, bounds.centerY(), bounds.right, bounds.centerY(), colors, null, Shader.TileMode.CLAMP)
            : new LinearGradient(bounds.centerX(), bounds.top, bounds.centerX(), bounds.bottom, colors, null, Shader.TileMode.CLAMP));
        final RectF rect = new RectF(bounds);
        rect.inset(1.25f, 1.25f);
        canvas.drawRoundRect(rect, 26f, 26f, paint);
    }

    private static void fillLinear(Canvas canvas, int[] colors, RectF bounds, boolean horizontal) {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(horizontal
            ? new LinearGradient(bounds.left, bounds.centerY(), bounds.right, bounds.centerY(), colors, null, Shader.TileMode.CLAMP)
            : new LinearGradient(bounds.centerX(), bounds.top, bounds.centerX(), bounds.bottom, colors, null, Shader.TileMode.CLAMP));
        canvas.drawRect(bounds, paint);
    }

    private static void fillRadial(Canvas canvas, int color, float x, float y, float radius) {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new RadialGradient(x, y, radius, color, color & 0x00ffffff, Shader.TileMode.CLAMP));
        canvas.drawCircle(x, y, radius, paint);
    }

    private static int[] backgroundColors(String name) {
        switch (name) {
            case "sunset": return new int[]{0xfff7b267, 0xffe15b8d};
            case "sea": return new int[]{0xff1c6eae, 0xff8fe3ef};
            case "rainbow": return new int[]{0xffff8fab, 0xffffe66d, 0xff7bdff2};
            case "pearl": return new int[]{0xfff6f3f8, 0xffd9d3e4};
            case "mint": return new int[]{0xffd8ffe8, 0xff5dcaa5};
            case "marshmallow": return new int[]{0xffffe4f1, 0xfff7c8a4};
            case "indigo": return new int[]{0xff3a2e8c, 0xff8d7cff};
            case "ice": return new int[]{0xffe7f7ff, 0xff8ec9f5};
            case "coral": return new int[]{0xffff8a6a, 0xffffd1c2};
            case "banana": return new int[]{0xffffe98a, 0xfff5c542};
            default: return null;
        }
    }

    private static int textureColor(String name) {
        switch (name) {
            case "dark": return 0xff1a1a1a;
            case "blue": return 0xff5cb1ff;
            case "purple": return 0xff7a63ff;
            case "purple yellow": return 0xffc9a227;
            default: return 0xffffffff;
        }
    }

    private static int spotColor(String name) {
        switch (name) {
            case "fuchsia": return 0xffff04d7;
            case "dust": return 0xff6e7288;
            case "white": return 0xfff4f8ff;
            case "toxic": return 0xffb6f23a;
            case "ocean": return 0xff4bc7fd;
            case "lemon": return 0xffffe60a;
            case "mystical": return 0xff7b5cff;
            case "emerald": return 0xff1fcb8a;
            case "gray cloud": return 0xffc5cdd6;
            case "golden": return 0xfff0c14a;
            default: return 0xff7aa2ff;
        }
    }

    // endregion
}
