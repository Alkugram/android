package org.telegram.ui.Wallet;

import android.content.Context;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * MyTonWallet's card generator data ({@code assets/CardBackgroundRecipes.json}): the 16 trait
 * attributes, background gradients, trait colors, texture and spot vector paths and border shines,
 * all in the generator's 400 x 232 coordinate system. Decoded once.
 */
public final class MtwCardBackgroundLibrary {

    public static final float WIDTH = 400f;
    public static final float HEIGHT = 232f;

    public static final class Attribute {
        public final String name;
        public final List<String> options;

        Attribute(String name, List<String> options) {
            this.name = name;
            this.options = options;
        }
    }

    public static final class Background {
        /** Solid fill (hex) when there is no gradient. */
        public final String fill;
        /** Affine transform (a, b, c, d, tx, ty) of the unit radial gradient, or null. */
        public final double[] transform;
        public final float[] stopLocations;
        public final int[] stopColors;

        Background(String fill, double[] transform, float[] stopLocations, int[] stopColors) {
            this.fill = fill;
            this.transform = transform;
            this.stopLocations = stopLocations;
            this.stopColors = stopColors;
        }
    }

    public static final class Spot {
        public final Path path;
        /** Clip rectangle of the blurred spot: x, y, width, height. */
        public final double[] filter;

        Spot(Path path, double[] filter) {
            this.path = path;
            this.filter = filter;
        }
    }

    public final String revision;
    public final List<Attribute> attributes;
    public final Map<String, Background> backgrounds = new HashMap<>();
    public final Map<String, Map<String, String>> colors = new HashMap<>();
    public final Map<String, List<Path>> textures = new HashMap<>();
    public final Map<String, RectF> textureBounds = new HashMap<>();
    public final Map<String, Map<String, Spot>> spots = new HashMap<>();
    public final Map<String, double[]> shines = new HashMap<>();

    private static MtwCardBackgroundLibrary instance;
    private static boolean failed;

    /** The library, or null when the recipes cannot be read. */
    public static synchronized MtwCardBackgroundLibrary get(Context context) {
        if (instance == null && !failed) {
            try {
                instance = new MtwCardBackgroundLibrary(new JSONObject(readAsset(context, "CardBackgroundRecipes.json")));
            } catch (Exception e) {
                failed = true;
            }
        }
        return instance;
    }

    private static String readAsset(Context context, String name) throws java.io.IOException {
        try (java.io.InputStream input = context.getAssets().open(name)) {
            final java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
            final byte[] buffer = new byte[16384];
            int read;
            while ((read = input.read(buffer)) > 0) {
                output.write(buffer, 0, read);
            }
            return output.toString("UTF-8");
        }
    }

    private MtwCardBackgroundLibrary(JSONObject json) throws JSONException {
        revision = json.optString("revision");
        final JSONArray attributeArray = json.getJSONArray("attributes");
        final ArrayList<Attribute> attributeList = new ArrayList<>();
        for (int i = 0; i < attributeArray.length(); i++) {
            final JSONObject attribute = attributeArray.getJSONObject(i);
            final JSONArray optionArray = attribute.getJSONArray("options");
            final ArrayList<String> options = new ArrayList<>();
            for (int j = 0; j < optionArray.length(); j++) {
                options.add(optionArray.getString(j));
            }
            attributeList.add(new Attribute(attribute.getString("name"), Collections.unmodifiableList(options)));
        }
        attributes = Collections.unmodifiableList(attributeList);

        final JSONObject backgroundObject = json.getJSONObject("backgrounds");
        for (Iterator<String> keys = backgroundObject.keys(); keys.hasNext(); ) {
            final String key = keys.next();
            final JSONObject background = backgroundObject.getJSONObject(key);
            double[] transform = null;
            float[] locations = null;
            int[] stopColors = null;
            final JSONArray transformArray = background.optJSONArray("transform");
            final JSONArray stopArray = background.optJSONArray("stops");
            if (transformArray != null && stopArray != null) {
                transform = doubles(transformArray);
                locations = new float[stopArray.length()];
                stopColors = new int[stopArray.length()];
                for (int i = 0; i < stopArray.length(); i++) {
                    final JSONObject stop = stopArray.getJSONObject(i);
                    locations[i] = (float) stop.getDouble("location");
                    stopColors[i] = parseColor(stop.getString("color"));
                }
            }
            backgrounds.put(key, new Background(background.has("fill") ? background.getString("fill") : null, transform, locations, stopColors));
        }

        final JSONObject colorObject = json.getJSONObject("colors");
        for (Iterator<String> keys = colorObject.keys(); keys.hasNext(); ) {
            final String key = keys.next();
            final JSONObject values = colorObject.getJSONObject(key);
            final HashMap<String, String> map = new HashMap<>();
            for (Iterator<String> names = values.keys(); names.hasNext(); ) {
                final String name = names.next();
                map.put(name, values.getString(name));
            }
            colors.put(key, map);
        }

        final JSONObject textureObject = json.getJSONObject("textures");
        for (Iterator<String> keys = textureObject.keys(); keys.hasNext(); ) {
            final String key = keys.next();
            final JSONArray pathArray = textureObject.getJSONArray(key);
            final ArrayList<Path> paths = new ArrayList<>();
            final RectF union = new RectF();
            boolean empty = true;
            final RectF pathBounds = new RectF();
            for (int i = 0; i < pathArray.length(); i++) {
                final Path path = path(pathArray.getJSONArray(i));
                paths.add(path);
                tightBounds(path, pathBounds);
                if (empty) {
                    union.set(pathBounds);
                    empty = false;
                } else {
                    union.union(pathBounds);
                }
            }
            textures.put(key, paths);
            textureBounds.put(key, union);
        }

        final JSONObject spotObject = json.getJSONObject("spots");
        for (Iterator<String> keys = spotObject.keys(); keys.hasNext(); ) {
            final String key = keys.next();
            final JSONObject positions = spotObject.getJSONObject(key);
            final HashMap<String, Spot> map = new HashMap<>();
            for (Iterator<String> names = positions.keys(); names.hasNext(); ) {
                final String name = names.next();
                final JSONObject spot = positions.getJSONObject(name);
                map.put(name, new Spot(path(spot.getJSONArray("commands")), doubles(spot.getJSONArray("filter"))));
            }
            spots.put(key, map);
        }

        final JSONObject shineObject = json.getJSONObject("shines");
        for (Iterator<String> keys = shineObject.keys(); keys.hasNext(); ) {
            final String key = keys.next();
            shines.put(key, doubles(shineObject.getJSONArray(key)));
        }
    }

    private static double[] doubles(JSONArray array) throws JSONException {
        final double[] result = new double[array.length()];
        for (int i = 0; i < result.length; i++) {
            result[i] = array.getDouble(i);
        }
        return result;
    }

    /** Commands: 0 move, 1 line, 2 cubic (c1, c2, end), 3 quadratic (control, end), 4 close. */
    private static Path path(JSONArray commands) throws JSONException {
        final Path path = new Path();
        for (int i = 0; i < commands.length(); i++) {
            final JSONArray c = commands.getJSONArray(i);
            switch (c.getInt(0)) {
                case 0:
                    path.moveTo((float) c.getDouble(1), (float) c.getDouble(2));
                    break;
                case 1:
                    path.lineTo((float) c.getDouble(1), (float) c.getDouble(2));
                    break;
                case 2:
                    path.cubicTo((float) c.getDouble(1), (float) c.getDouble(2), (float) c.getDouble(3), (float) c.getDouble(4), (float) c.getDouble(5), (float) c.getDouble(6));
                    break;
                case 3:
                    path.quadTo((float) c.getDouble(1), (float) c.getDouble(2), (float) c.getDouble(3), (float) c.getDouble(4));
                    break;
                case 4:
                    path.close();
                    break;
                default:
                    throw new JSONException("Unsupported bundled vector command");
            }
        }
        return path;
    }

    /** Bounds of the drawn path, without Bézier control points (like {@code CGPath.boundingBoxOfPath}). */
    public static void tightBounds(Path path, RectF out) {
        if (Build.VERSION.SDK_INT >= 26) {
            final float[] points = path.approximate(0.25f);
            if (points.length >= 3) {
                float minX = Float.POSITIVE_INFINITY;
                float minY = Float.POSITIVE_INFINITY;
                float maxX = Float.NEGATIVE_INFINITY;
                float maxY = Float.NEGATIVE_INFINITY;
                for (int i = 0; i + 2 < points.length; i += 3) {
                    minX = Math.min(minX, points[i + 1]);
                    maxX = Math.max(maxX, points[i + 1]);
                    minY = Math.min(minY, points[i + 2]);
                    maxY = Math.max(maxY, points[i + 2]);
                }
                out.set(minX, minY, maxX, maxY);
                return;
            }
        }
        path.computeBounds(out, true);
    }

    /** "#RRGGBB" to an opaque color int. */
    public static int parseColor(String hex) {
        try {
            return 0xff000000 | Integer.parseInt(hex.startsWith("#") ? hex.substring(1) : hex, 16);
        } catch (NumberFormatException e) {
            return 0xff000000;
        }
    }

    /** "#AAAAAA-#BBBBBB" (a two-color gradient) or "#AAAAAA" to colors. */
    public static int[] parseColors(String value) {
        final String[] parts = value.split("-");
        final int[] result = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            result[i] = parseColor(parts[i]);
        }
        return result;
    }
}
