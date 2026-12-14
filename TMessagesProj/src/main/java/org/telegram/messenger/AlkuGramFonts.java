package org.telegram.messenger;

import android.content.Context;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

/**
 * AlkuGram: the app's font. The system font (as in Telegram), a set of open fonts (Google Fonts, OFL, all with Cyrillic)
 * downloaded when chosen, or the user's own .ttf / .otf file. The choice applies on the next start: it replaces the
 * default sans-serif typeface (what most text without an explicit typeface uses) and Telegram's "bold" (medium) face.
 */
public final class AlkuGramFonts {

    private AlkuGramFonts() {
    }

    public static final String KEY_FONT = "alkugram.font";
    public static final String SYSTEM = "system";
    public static final String CUSTOM = "custom";

    /** id, title, google/fonts path (variable font with a wght axis); empty path — bundled Inter. */
    public static final String[][] FONTS = {
        {"inter", "Inter", ""},
        {"rubik", "Rubik", "ofl/rubik/Rubik%5Bwght%5D.ttf"},
        {"golos", "Golos Text", "ofl/golostext/GolosText%5Bwght%5D.ttf"},
        {"manrope", "Manrope", "ofl/manrope/Manrope%5Bwght%5D.ttf"},
        {"montserrat", "Montserrat", "ofl/montserrat/Montserrat%5Bwght%5D.ttf"},
        {"nunito", "Nunito", "ofl/nunito/Nunito%5Bwght%5D.ttf"},
        {"opensans", "Open Sans", "ofl/opensans/OpenSans%5Bwdth,wght%5D.ttf"},
        {"raleway", "Raleway", "ofl/raleway/Raleway%5Bwght%5D.ttf"},
        {"exo2", "Exo 2", "ofl/exo2/Exo2%5Bwght%5D.ttf"},
        {"comfortaa", "Comfortaa", "ofl/comfortaa/Comfortaa%5Bwght%5D.ttf"},
        {"jetbrains", "JetBrains Mono", "ofl/jetbrainsmono/JetBrainsMono%5Bwght%5D.ttf"},
    };

    private static Typeface regular, bold;
    private static boolean applied;
    private static String startedWith = SYSTEM;
    private static Typeface systemRegular, systemBold;

    /** The system sans-serif faces as they were before {@link #apply()} replaced them. */
    public static Typeface[] systemFaces() {
        if (systemRegular == null) {
            systemRegular = Typeface.create("sans-serif", Typeface.NORMAL);
            systemBold = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        }
        return new Typeface[]{systemRegular, systemBold};
    }

    /** The font this run of the app started with (the choice applies on restart). */
    public static String startedWith() {
        return startedWith;
    }

    public static String current() {
        return AlkuGramConfig.getPreferences().getString(KEY_FONT, SYSTEM);
    }

    public static void setCurrent(String id) {
        AlkuGramConfig.getPreferences().edit().putString(KEY_FONT, id).apply();
    }

    public static String title(String id) {
        if (SYSTEM.equals(id)) return AlkuGramLang.alkuL("Системный", "System", "系统", "النظام");
        if (CUSTOM.equals(id)) return AlkuGramLang.alkuL("Свой шрифт", "Custom Font", "自定义字体", "خط مخصص");
        for (String[] font : FONTS) {
            if (font[0].equals(id)) return font[1];
        }
        return id;
    }

    private static File dir() {
        final File dir = new File(ApplicationLoader.getFilesDirFixed(), "alkugram_fonts");
        dir.mkdirs();
        return dir;
    }

    public static File fileOf(String id) {
        return new File(dir(), id + ".ttf");
    }

    public static boolean isDownloaded(String id) {
        if (SYSTEM.equals(id) || "inter".equals(id)) return true;
        final File file = fileOf(id);
        return file.exists() && file.length() > 0;
    }

    /** Downloads a font of the set; {@code done} gets null on success or an error text (UI thread). */
    public static void download(String id, Utilities.Callback<String> done) {
        String path = null;
        for (String[] font : FONTS) {
            if (font[0].equals(id)) path = font[2];
        }
        if (TextUtils.isEmpty(path)) {
            done.run(null);
            return;
        }
        final String url = "https://raw.githubusercontent.com/google/fonts/main/" + path;
        AlkuGramQueues.net.postRunnable(() -> {
            String error = null;
            final File target = fileOf(id);
            final File temp = new File(target.getAbsolutePath() + ".part");
            try {
                final HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(30000);
                connection.setInstanceFollowRedirects(true);
                if (connection.getResponseCode() != 200) {
                    error = "HTTP " + connection.getResponseCode();
                } else {
                    try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(temp)) {
                        final byte[] buffer = new byte[16384];
                        for (int r; (r = in.read(buffer)) != -1; ) out.write(buffer, 0, r);
                    }
                    if (!isValidFont(temp)) {
                        error = AlkuGramLang.alkuL("Файл не похож на шрифт", "The file isn't a font", "此文件不是字体", "الملف ليس خطًا");
                    } else if (!temp.renameTo(target)) {
                        error = AlkuGramLang.alkuL("Не удалось сохранить файл", "Couldn't save the file", "无法保存文件", "تعذر حفظ الملف");
                    }
                }
                connection.disconnect();
            } catch (Exception e) {
                FileLog.e(e);
                error = e.getMessage() != null ? e.getMessage() : e.toString();
            }
            temp.delete();
            final String finalError = error;
            AndroidUtilities.runOnUIThread(() -> done.run(finalError));
        });
    }

    /** Copies a picked .ttf / .otf as the custom font; {@code done} gets null on success or an error text. */
    public static void importCustom(Context context, Uri uri, Utilities.Callback<String> done) {
        AlkuGramQueues.net.postRunnable(() -> {
            String error = null;
            final File temp = new File(dir(), "custom.part");
            try (InputStream in = context.getContentResolver().openInputStream(uri); FileOutputStream out = new FileOutputStream(temp)) {
                if (in == null) throw new IllegalStateException("no stream");
                final byte[] buffer = new byte[16384];
                long total = 0;
                for (int r; (r = in.read(buffer)) != -1; ) {
                    total += r;
                    if (total > 30L * 1024 * 1024) throw new IllegalStateException(AlkuGramLang.alkuL("Файл больше 30 МБ", "The file is over 30 MB", "文件超过 30 MB", "الملف أكبر من 30 MB"));
                    out.write(buffer, 0, r);
                }
            } catch (Exception e) {
                error = e.getMessage();
            }
            if (error == null && !isValidFont(temp)) {
                error = AlkuGramLang.alkuL("Файл не похож на шрифт .ttf / .otf", "The file isn't a .ttf / .otf font", "此文件不是 .ttf / .otf 字体", "الملف ليس خط .ttf / .otf");
            }
            if (error == null && !temp.renameTo(fileOf(CUSTOM))) {
                error = AlkuGramLang.alkuL("Не удалось сохранить файл", "Couldn't save the file", "无法保存文件", "تعذر حفظ الملف");
            }
            temp.delete();
            final String finalError = error;
            AndroidUtilities.runOnUIThread(() -> done.run(finalError));
        });
    }

    private static boolean isValidFont(File file) {
        try {
            final Typeface typeface = Typeface.createFromFile(file);
            return typeface != null && file.length() > 1024;
        } catch (Exception e) {
            return false;
        }
    }

    /** Builds the regular and bold faces of a font file; bold is weight 600 on a variable font. */
    public static Typeface[] load(String id) {
        if (SYSTEM.equals(id)) return null;
        if ("inter".equals(id)) {
            final Typeface r = AlkuGramIosDesign.interRegular();
            final Typeface b = AlkuGramIosDesign.interSemibold();
            return r != null ? new Typeface[]{r, b != null ? b : r} : null;
        }
        final File file = fileOf(id);
        if (!file.exists()) return null;
        try {
            Typeface r, b;
            if (Build.VERSION.SDK_INT >= 26) {
                r = new Typeface.Builder(file).setFontVariationSettings("'wght' 400").build();
                b = new Typeface.Builder(file).setFontVariationSettings("'wght' 600").setWeight(600).build();
                if (Build.VERSION.SDK_INT >= 28 && b == null) b = Typeface.create(r, 600, false);
            } else {
                r = Typeface.createFromFile(file);
                b = Typeface.create(r, Typeface.BOLD);
            }
            if (r == null) return null;
            return new Typeface[]{r, b != null ? b : Typeface.create(r, Typeface.BOLD)};
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    public static Typeface regular() {
        return applied ? regular : null;
    }

    /** Telegram's "bold" face (its medium) in the chosen font, or null for the system font. */
    public static Typeface bold() {
        return applied ? bold : null;
    }

    /**
     * The typeface a text field should use: plain regular faces (system families of the theme) become the app font;
     * bold, italic, monospace and the app's own faces stay as they are. The system font returns {@code tf} untouched.
     */
    public static Typeface forTextField(Typeface tf) {
        if (!applied || regular == null) return tf;
        if (tf == null) return regular;
        if (tf == regular || tf == bold || tf == Typeface.MONOSPACE || tf == Typeface.SERIF) return tf;
        if (tf.getStyle() != Typeface.NORMAL) return tf;
        if (Build.VERSION.SDK_INT >= 28) {
            final int weight = tf.getWeight();
            if (weight < 300 || weight > 500 || tf.isItalic()) return tf;
        }
        return regular;
    }

    /** Called once at start: makes the chosen font the default sans-serif typeface of the process. */
    public static void apply() {
        if (applied) return;
        final String id = current();
        final Typeface[] faces = load(id);
        if (faces == null) return;
        startedWith = id;
        systemFaces();
        regular = faces[0];
        bold = faces[1];
        applied = true;
        try {
            final java.lang.reflect.Method setDefault = Typeface.class.getDeclaredMethod("setDefault", Typeface.class);
            setDefault.setAccessible(true);
            setDefault.invoke(null, regular);
        } catch (Throwable e) {
            FileLog.d("AlkuGramFonts: setDefault " + e);
        }
        try {
            final java.lang.reflect.Field field = Typeface.class.getDeclaredField("sSystemFontMap");
            field.setAccessible(true);
            //noinspection unchecked
            final Map<String, Typeface> map = (Map<String, Typeface>) field.get(null);
            if (map != null) {
                final java.util.HashMap<String, Typeface> copy = new java.util.HashMap<>(map);
                copy.put("sans-serif", regular);
                copy.put("sans-serif-medium", bold);
                copy.put("google-sans", regular);
                copy.put("roboto", regular);
                try {
                    map.putAll(copy);
                } catch (UnsupportedOperationException immutable) {
                    field.set(null, java.util.Collections.unmodifiableMap(copy));
                }
            }
        } catch (Throwable e) {
            FileLog.d("AlkuGramFonts: sSystemFontMap " + e);
        }
        for (String name : new String[]{"DEFAULT", "SANS_SERIF"}) {
            try {
                final java.lang.reflect.Field field = Typeface.class.getDeclaredField(name);
                field.setAccessible(true);
                field.set(null, regular);
            } catch (Throwable e) {
                FileLog.d("AlkuGramFonts: " + name + " " + e);
            }
        }
    }
}
