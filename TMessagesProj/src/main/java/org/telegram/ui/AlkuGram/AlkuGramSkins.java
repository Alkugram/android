/*
 * AlkuGram for Android — Loom skins: which one is chosen, the built-in ones, imported packages and their checks.
 *
 * A skin is a folder: manifest.json, a .loom page per screen it replaces and an optional preview.png. The built-in
 * "builtin" skin has no pages (every screen is the app's own); "ios" ships in the assets; imported ones are unpacked
 * into files/skins/<id>/. An `.alkuskin` package is that folder as a zip. See docs/loom-skins.md.
 */

package org.telegram.ui.AlkuGram;

import android.content.res.AssetManager;
import android.net.Uri;
import android.text.TextUtils;
import android.view.View;

import org.alkugram.loom.LoomHost;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AlkuGramLang;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public final class AlkuGramSkins {

    public static final String KEY_SKIN = "alkugram.skin";
    public static final String BUILTIN = "builtin";
    public static final String IOS = "ios";
    /** The Loom interface the pages are written for. */
    public static final int ENGINE = 35;
    /** The oldest one whose pages still compile: the language only grew since. */
    private static final int MIN_ENGINE = 24;
    /** The screens a skin may replace. */
    public static final List<String> SCREENS = Collections.unmodifiableList(Arrays.asList("settings", "chats"));

    static final String ASSETS = "alkugram/skins/";
    static final long MAX_PACKAGE = 2L * 1024 * 1024;
    static final long MAX_FILE = 512L * 1024;
    /** A photo for the chat background doesn't fit in the size of a page or an icon. */
    static final long MAX_PHOTO = 1536L * 1024;
    static final int MAX_FILES = 64;
    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9_.-]{0,40}");
    private static final Pattern FILE = Pattern.compile("[a-z0-9_-]{1,40}\\.(loom|json|png|jpg)");

    public interface Listener {
        void onSkinChanged(String id);
    }

    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    public static final class Skin {
        public final String id;
        public final String name;
        public final int version;
        public final List<String> screens;
        public final int accent;
        /** What it changes on every screen; empty when the manifest has none. */
        public final AlkuGramSkinStyle style;
        /** The unpacked folder of an imported skin; null for the built-in ones. */
        final File dir;

        Skin(String id, String name, int version, List<String> screens, int accent, AlkuGramSkinStyle style, File dir) {
            this.id = id;
            this.name = name;
            this.version = version;
            this.screens = screens;
            this.accent = accent;
            this.style = style;
            this.dir = dir;
        }

        public boolean isBuiltin() {
            return BUILTIN.equals(id);
        }

        public boolean isImported() {
            return dir != null;
        }

        public boolean replaces(String screen) {
            return screens.contains(screen);
        }
    }

    /** A package that passed every check, unpacked into a temporary folder and not installed yet. */
    public static final class Pending {
        public final Skin skin;
        /** True when an imported skin with the same id is already installed: installing replaces it. */
        public final boolean replaces;

        Pending(Skin skin, boolean replaces) {
            this.skin = skin;
            this.replaces = replaces;
        }
    }

    public static final class SkinException extends Exception {
        public SkinException(String message) {
            super(message);
        }
    }

    private AlkuGramSkins() {
    }

    // ---- The chosen skin ----

    /**
     * The skin on the screen. "Built-in" is Telegram's own Android look and "iOS" is AlkuGram's iOS design with the
     * pages of the iOS skin, so between these two the design setting decides; an imported skin works over either.
     */
    public static String currentId() {
        return id(AlkuGramConfig.iosDesign);
    }

    /** The skin of the next start: the design changes only with a restart. */
    public static String chosenId() {
        return id(AlkuGramConfig.getBoolean(AlkuGramConfig.KEY_IOS_DESIGN));
    }

    private static String id(boolean iosDesign) {
        String id = AlkuGramConfig.getPreferences().getString(KEY_SKIN, null);
        if (id != null && !BUILTIN.equals(id) && !IOS.equals(id) && find(id) != null) {
            return id;
        }
        return iosDesign ? IOS : BUILTIN;
    }

    private static String chosenDesign() {
        return AlkuGramConfig.getBoolean(AlkuGramConfig.KEY_IOS_DESIGN) ? IOS : BUILTIN;
    }

    public static boolean needsRestart() {
        return AlkuGramConfig.getBoolean(AlkuGramConfig.KEY_IOS_DESIGN) != AlkuGramConfig.iosDesign;
    }

    public static Skin current() {
        Skin skin = find(currentId());
        return skin != null ? skin : builtin();
    }

    public static void setCurrent(String id) {
        setCurrent(id, null);
    }

    /** {@code from}: the view the new colors grow out of. */
    public static void setCurrent(String id, View from) {
        if (find(id) == null) {
            return;
        }
        final String before = currentId();
        AlkuGramConfig.getPreferences().edit().putString(KEY_SKIN, id).apply();
        if (BUILTIN.equals(id) || IOS.equals(id)) {
            AlkuGramConfig.setBoolean(AlkuGramConfig.KEY_IOS_DESIGN, IOS.equals(id));
        }
        id = currentId();
        if (id.equals(before)) {
            return;
        }
        for (Listener listener : listeners) {
            listener.onSkinChanged(id);
        }
        AlkuGramSkinStyle.apply(current(), from);
    }

    /** Shows the chosen skin again after its files changed: another version was imported or the editor saved it. */
    public static void reapply(View from) {
        AlkuGramSkinRow.reset();
        AlkuGramSkinStyle.apply(current(), from);
    }

    public static void addListener(Listener listener) {
        listeners.addIfAbsent(listener);
    }

    public static void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    // ---- The list ----

    static File root() {
        return new File(ApplicationLoader.getFilesDirFixed(), "skins");
    }

    private static Skin builtin() {
        return new Skin(BUILTIN, AlkuGramLang.alkuL("Встроенный", "Built-in", "内置", "مدمج"), 1,
                Collections.emptyList(), 0, new AlkuGramSkinStyle(), null);
    }

    public static List<Skin> list() {
        ArrayList<Skin> skins = new ArrayList<>();
        skins.add(builtin());
        Skin ios = readAsset(IOS);
        if (ios != null) {
            skins.add(ios);
        }
        ArrayList<Skin> imported = new ArrayList<>();
        File[] dirs = root().listFiles();
        if (dirs != null) {
            for (File dir : dirs) {
                if (!dir.isDirectory() || dir.getName().startsWith(".")) {
                    continue;
                }
                try {
                    Skin skin = parseManifest(readText(new File(dir, "manifest.json")), dir);
                    if (skin.id.equals(dir.getName())) {
                        imported.add(skin);
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }
        Collections.sort(imported, (a, b) -> a.name.compareToIgnoreCase(b.name));
        skins.addAll(imported);
        return skins;
    }

    public static Skin find(String id) {
        if (BUILTIN.equals(id)) {
            return builtin();
        }
        if (IOS.equals(id)) {
            return readAsset(IOS);
        }
        if (id == null || !ID.matcher(id).matches()) {
            return null;
        }
        File dir = new File(root(), id);
        try {
            return parseManifest(readText(new File(dir, "manifest.json")), dir);
        } catch (Exception e) {
            return null;
        }
    }

    private static Skin readAsset(String id) {
        try {
            return parseManifest(new String(readAssetBytes(ASSETS + id + "/manifest.json"), StandardCharsets.UTF_8), null);
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    // ---- Files of a skin ----

    /** A file of the skin, or null when it has none by that name. */
    public static byte[] readFile(Skin skin, String name) {
        if (skin == null || skin.isBuiltin() || !FILE.matcher(name).matches() && !"manifest.json".equals(name)) {
            return null;
        }
        try {
            if (skin.dir != null) {
                File file = new File(skin.dir, name);
                return file.isFile() ? readBytes(new FileInputStream(file), limit(name)) : null;
            }
            return readAssetBytes(ASSETS + skin.id + "/" + name);
        } catch (IOException e) {
            return null;
        }
    }

    /** The page of a screen the skin replaces, or null. */
    public static String page(Skin skin, String screen) {
        if (skin == null || !skin.replaces(screen)) {
            return null;
        }
        byte[] bytes = readFile(skin, screen + ".loom");
        return bytes != null ? new String(bytes, StandardCharsets.UTF_8) : null;
    }

    /** The `alku` library's manifest that every skin page compiles against. */
    public static String library() {
        try {
            return new String(readAssetBytes(ASSETS + "alku.json"), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "{\"name\":\"alku\",\"functions\":[]}";
        }
    }

    private static List<String> fileNames(Skin skin) throws IOException {
        ArrayList<String> names = new ArrayList<>();
        if (skin.dir != null) {
            String[] list = skin.dir.list();
            if (list != null) {
                names.addAll(Arrays.asList(list));
            }
        } else if (!skin.isBuiltin()) {
            String[] list = ApplicationLoader.applicationContext.getAssets().list(ASSETS + skin.id);
            if (list != null) {
                names.addAll(Arrays.asList(list));
            }
        }
        return names;
    }

    // ---- Import ----

    /**
     * Reads a package and checks it: its size and files, the manifest, the engine version, and that every page
     * compiles. Runs off the main thread. Nothing is installed until {@link #install(Pending)}.
     */
    public static Pending read(Uri uri) throws SkinException {
        // Packages left unconfirmed when the app was closed.
        File[] stale = root().listFiles((dir, name) -> name.startsWith(".import-"));
        if (stale != null) {
            for (File file : stale) {
                deleteTree(file);
            }
        }
        File temp = new File(root(), ".import-" + System.nanoTime());
        try (InputStream raw = ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri)) {
            if (raw == null) {
                throw new SkinException(AlkuGramLang.alkuL("Не удалось открыть файл", "Couldn't open the file", "无法打开文件", "تعذّر فتح الملف"));
            }
            unpack(raw, temp);
            Skin skin = parseManifest(readText(new File(temp, "manifest.json")), temp);
            if (BUILTIN.equals(skin.id) || IOS.equals(skin.id)) {
                throw new SkinException(AlkuGramLang.alkuL("Это имя занято встроенным скином", "That id belongs to a built-in skin", "该 ID 属于内置皮肤", "هذا المعرّف لسمة مدمجة"));
            }
            check(skin);
            return new Pending(skin, new File(root(), skin.id).isDirectory());
        } catch (SkinException e) {
            deleteTree(temp);
            throw e;
        } catch (JSONException e) {
            deleteTree(temp);
            throw new SkinException(AlkuGramLang.alkuL("Ошибка в manifest.json: ", "Bad manifest.json: ", "manifest.json 有误：", "خطأ في manifest.json: ") + e.getMessage());
        } catch (IOException e) {
            deleteTree(temp);
            throw new SkinException(AlkuGramLang.alkuL("Файл не похож на скин: ", "Not a skin package: ", "不是皮肤包：", "ليس حزمة سمة: ") + e.getMessage());
        }
    }

    /** Throws away a package the user didn't install. */
    public static void discard(Pending pending) {
        if (pending != null && pending.skin.dir != null && pending.skin.dir.getName().startsWith(".")) {
            deleteTree(pending.skin.dir);
        }
    }

    public static Skin install(Pending pending) throws SkinException {
        File target = new File(root(), pending.skin.id);
        File old = new File(root(), ".old-" + System.nanoTime());
        if (target.exists() && !target.renameTo(old)) {
            throw new SkinException("can't replace " + pending.skin.id);
        }
        if (!pending.skin.dir.renameTo(target)) {
            old.renameTo(target);
            throw new SkinException("can't install " + pending.skin.id);
        }
        deleteTree(old);
        AlkuGramSkinRow.reset();
        return find(pending.skin.id);
    }

    public static void delete(Skin skin) {
        if (skin == null || !skin.isImported()) {
            return;
        }
        boolean wasCurrent = skin.id.equals(currentId());
        deleteTree(skin.dir);
        if (wasCurrent) {
            final String id = chosenDesign();
            AlkuGramConfig.getPreferences().edit().putString(KEY_SKIN, id).apply();
            for (Listener listener : listeners) {
                listener.onSkinChanged(id);
            }
            AlkuGramSkinStyle.apply(current(), null);
        }
    }

    private static void unpack(InputStream raw, File dir) throws IOException, SkinException {
        if (!dir.mkdirs()) {
            throw new IOException("can't create " + dir);
        }
        long total = 0;
        int files = 0;
        try (ZipInputStream zip = new ZipInputStream(raw)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory()) {
                    continue;
                }
                // Packages made by zipping the folder itself keep it as a prefix.
                int slash = name.lastIndexOf('/');
                if (slash >= 0 && name.indexOf('/') == slash && !name.startsWith("/") && !name.startsWith("..")) {
                    name = name.substring(slash + 1);
                }
                if (name.startsWith("__MACOSX") || name.startsWith(".")) {
                    continue;
                }
                if (!"manifest.json".equals(name) && !FILE.matcher(name).matches()) {
                    throw new SkinException(AlkuGramLang.alkuL("Лишний файл в скине: ", "Unexpected file in the skin: ", "皮肤中有多余文件：", "ملف غير متوقع في السمة: ") + entry.getName());
                }
                if (++files > MAX_FILES) {
                    throw new SkinException(AlkuGramLang.alkuL("Слишком много файлов", "Too many files", "文件过多", "ملفات كثيرة جدًا"));
                }
                byte[] bytes = readBytes(zip, limit(name));
                total += bytes.length;
                if (total > MAX_PACKAGE) {
                    throw new SkinException(AlkuGramLang.alkuL("Скин больше 2 МБ", "The skin is over 2 MB", "皮肤超过 2 MB", "السمة أكبر من 2 ميغابايت"));
                }
                try (OutputStream out = new FileOutputStream(new File(dir, name))) {
                    out.write(bytes);
                }
            }
        }
    }

    /** The manifest's screens must be known ones with a page each, and every page must compile. */
    static void check(Skin skin) throws SkinException {
        AlkuGramSkinStyle.check(skin);
        if (!skin.screens.isEmpty() && !LoomHost.hasCompiler()) {
            throw new SkinException("this build has no Loom compiler");
        }
        String library = library();
        for (String screen : skin.screens) {
            String source = page(skin, screen);
            if (source == null) {
                throw new SkinException(AlkuGramLang.alkuL("Нет страницы ", "Missing page ", "缺少页面 ", "صفحة مفقودة ") + screen + ".loom");
            }
            try {
                LoomHost.compile(source, screen + ".loom", null, new String[]{library}, null, null).free();
            } catch (LoomHost.LoomException e) {
                throw new SkinException(screen + ".loom: " + e.getMessage());
            }
        }
    }

    static Skin parseManifest(String text, File dir) throws JSONException, SkinException {
        JSONObject json = new JSONObject(text);
        String id = json.getString("id");
        if (!ID.matcher(id).matches()) {
            throw new SkinException("id: " + id);
        }
        int engine = json.optInt("engine", 0);
        if (engine > ENGINE) {
            throw new SkinException(AlkuGramLang.alkuL("Скину нужна более новая версия AlkuGram. Версия Loom: ", "The skin needs a newer AlkuGram. Loom version: ", "皮肤需要更新版本的 AlkuGram。Loom 版本：", "تحتاج السمة إلى إصدار أحدث من AlkuGram. إصدار Loom: ") + engine);
        }
        if (engine < MIN_ENGINE) {
            throw new SkinException(AlkuGramLang.alkuL("Скин для другой версии Loom: ", "The skin is for another Loom version: ", "皮肤适用于其他 Loom 版本：", "السمة لإصدار Loom آخر: ") + engine);
        }
        String name = json.optString("name", id).trim();
        if (TextUtils.isEmpty(name) || name.length() > 40) {
            name = id;
        }
        ArrayList<String> screens = new ArrayList<>();
        JSONArray list = json.optJSONArray("screens");
        if (list != null) {
            for (int i = 0; i < list.length(); i++) {
                String screen = list.getString(i);
                if (!SCREENS.contains(screen)) {
                    throw new SkinException(AlkuGramLang.alkuL("Неизвестный экран: ", "Unknown screen: ", "未知界面：", "شاشة غير معروفة: ") + screen);
                }
                if (!screens.contains(screen)) {
                    screens.add(screen);
                }
            }
        }
        int accent = 0;
        JSONObject palette = json.optJSONObject("palette");
        if (palette != null) {
            accent = parseColor(palette.optString("accent", null));
        }
        return new Skin(id, name, json.optInt("version", 1), Collections.unmodifiableList(screens), accent, AlkuGramSkinStyle.parse(json.optJSONObject("style")), dir);
    }

    static int parseColor(String hex) {
        if (hex == null || !hex.matches("#[0-9a-fA-F]{6}")) {
            return 0;
        }
        return 0xff000000 | Integer.parseInt(hex.substring(1), 16);
    }

    // ---- Create and export ----

    /**
     * "Create": a copy of {@code base} under a new id, to edit in the app or on a computer. The built-in skin has no
     * files, so its copy is a skin with a style only: the screens stay the app's own.
     */
    public static Skin copy(Skin base) throws SkinException {
        if (base == null) {
            base = builtin();
        }
        final boolean blank = base.isBuiltin();
        String stem = blank ? "skin" : base.id.replaceAll("-\\d+$", "");
        String id;
        int n = 1;
        do {
            id = stem + "-" + n++;
        } while (new File(root(), id).exists() || IOS.equals(id) || BUILTIN.equals(id));
        if (id.length() > 41) {
            id = "skin-" + System.currentTimeMillis();
        }
        File temp = new File(root(), ".copy-" + System.nanoTime());
        try {
            if (!temp.mkdirs()) {
                throw new IOException("can't create " + temp);
            }
            for (String name : fileNames(base)) {
                if ("manifest.json".equals(name) || !FILE.matcher(name).matches()) {
                    continue;
                }
                byte[] bytes = readFile(base, name);
                if (bytes != null) {
                    try (OutputStream out = new FileOutputStream(new File(temp, name))) {
                        out.write(bytes);
                    }
                }
            }
            JSONObject manifest = blank ? new JSONObject().put("version", 1)
                    : new JSONObject(new String(readFile(base, "manifest.json"), StandardCharsets.UTF_8));
            manifest.put("id", id);
            manifest.put("engine", ENGINE);
            manifest.put("name", blank ? AlkuGramLang.alkuL("Мой скин", "My Skin", "我的皮肤", "سمتي") + (n > 2 ? " " + (n - 1) : "") : base.name + " " + AlkuGramLang.alkuL("(копия)", "(copy)", "(副本)", "(نسخة)"));
            try (OutputStream out = new FileOutputStream(new File(temp, "manifest.json"))) {
                out.write(manifest.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            File target = new File(root(), id);
            if (!temp.renameTo(target)) {
                throw new IOException("can't create " + target);
            }
            return find(id);
        } catch (IOException | JSONException e) {
            deleteTree(temp);
            throw new SkinException(e.getMessage());
        }
    }

    /** Writes the editor's changes: the name and the style; {@code picture} is a new wallpaper file, or null. */
    static Skin save(Skin skin, String name, String pictureName, byte[] picture) throws SkinException {
        if (skin == null || !skin.isImported()) {
            throw new SkinException("a built-in skin");
        }
        try {
            final File manifest = new File(skin.dir, "manifest.json");
            final JSONObject json = new JSONObject(readText(manifest));
            if (!TextUtils.isEmpty(name)) {
                json.put("name", name);
            }
            json.put("engine", ENGINE);
            json.put("style", skin.style.toJson());
            if (picture != null) {
                write(new File(skin.dir, pictureName), picture);
            }
            write(manifest, json.toString(2).getBytes(StandardCharsets.UTF_8));
            // the pictures of backgrounds no longer in use
            for (String file : fileNames(skin)) {
                if (file.startsWith(EDITOR_PICTURE) && !file.equals(skin.style.light.wallpaperFile) && !file.equals(skin.style.dark.wallpaperFile)) {
                    new File(skin.dir, file).delete();
                }
            }
            return parseManifest(readText(manifest), skin.dir);
        } catch (IOException | JSONException e) {
            throw new SkinException(e.getMessage());
        }
    }

    static final String EDITOR_PICTURE = "editor-wallpaper-";

    /** Whole or not at all: a manifest cut short would lose the skin. */
    private static void write(File file, byte[] bytes) throws IOException {
        final File temp = new File(file.getPath() + ".part");
        try (OutputStream out = new FileOutputStream(temp)) {
            out.write(bytes);
        }
        if (!temp.renameTo(file)) {
            temp.delete();
            throw new IOException("can't write " + file.getName());
        }
    }

    /** The skin as an .alkuskin package in {@code dir}. */
    public static File export(Skin skin, File dir) throws SkinException {
        if (skin == null || skin.isBuiltin()) {
            throw new SkinException("nothing to export");
        }
        File file = new File(dir, skin.id + ".alkuskin");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file))) {
            for (String name : fileNames(skin)) {
                byte[] bytes = readFile(skin, name);
                if (bytes == null) {
                    continue;
                }
                if ("manifest.json".equals(name)) {
                    // its pages were compiled by this engine, whatever they were written for
                    bytes = new JSONObject(new String(bytes, StandardCharsets.UTF_8)).put("engine", ENGINE)
                            .toString(2).getBytes(StandardCharsets.UTF_8);
                }
                zip.putNextEntry(new ZipEntry(name));
                zip.write(bytes);
                zip.closeEntry();
            }
        } catch (IOException | JSONException e) {
            throw new SkinException(e.getMessage());
        }
        return file;
    }

    // ---- Helpers ----

    static boolean isPicture(String name) {
        return FILE.matcher(name).matches() && (name.endsWith(".png") || name.endsWith(".jpg"));
    }

    private static long limit(String name) {
        return name.endsWith(".jpg") ? MAX_PHOTO : MAX_FILE;
    }

    private static byte[] readAssetBytes(String path) throws IOException {
        AssetManager assets = ApplicationLoader.applicationContext.getAssets();
        return readBytes(assets.open(path), MAX_PACKAGE);
    }

    private static String readText(File file) throws IOException {
        return new String(readBytes(new FileInputStream(file), MAX_FILE), StandardCharsets.UTF_8);
    }

    /** Reads at most {@code limit} bytes, whatever a header claims; more is an error. Doesn't close zip streams. */
    private static byte[] readBytes(InputStream in, long limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        try {
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
                if (out.size() > limit) {
                    throw new IOException("file too large");
                }
            }
        } finally {
            if (!(in instanceof ZipInputStream)) {
                in.close();
            }
        }
        return out.toByteArray();
    }

    static void deleteTree(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        file.delete();
    }
}
