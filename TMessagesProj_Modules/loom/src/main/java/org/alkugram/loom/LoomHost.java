package org.alkugram.loom;

import android.text.format.DateUtils;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * One loom-rs view: the natives of loom_jni.c and the answers to what the engine asks. It belongs to the thread that
 * made it (the main thread). {@link LoomView} draws it; the app's data and actions come through {@link App}.
 */
public final class LoomHost {

    private static final String TAG = "AlkuLoom";

    static {
        System.loadLibrary("alkuloom");
    }

    /** The loom.h this code reads; libalkuloom.so is built apart, so a stale one is told by its number. */
    public static final int INTERFACE = 35;

    public static final int OK = 0, BAD_CALL = 1, BAD_PAGE = 2, PAGE_FAILED = 3, NOT_READY = 4;

    /** What the app gives a page. Every method runs on the main thread, inside an engine call: answer at once. */
    public interface App {
        /** The functions pages may call, by full name, as the app's library manifest declares them. */
        default String[] functions() {
            return new String[0];
        }

        default Object call(String function, List<Object> arguments) {
            return null;
        }

        /** The first value of a source; later ones go through {@link LoomHost#deliver}. */
        default Object subscribe(LoomHost host, long subscription, String function, List<Object> arguments) {
            return null;
        }

        default void unsubscribe(long subscription) {
        }

        /** Rows of a long list, each a value. */
        default List<Object> readRows(long list, long first, long count) {
            return null;
        }

        /** A string in the user's language; null leaves the key. */
        default String string(String key, List<Object> arguments) {
            return null;
        }

        /**
         * True when the app sets the states a page asks for (`state name: type`) after opening it. Otherwise a page
         * that needs one can never start, and fails with their names.
         */
        default boolean setsStates() {
            return false;
        }

        /**
         * A mistake in the page that doesn't stop it: an index outside its list, or a loop without an end. Told once
         * for each line, with nothing of what the page shows.
         */
        default void onFault(String fault) {
        }

        /** What the page wants done. A CALL with a non-zero `call` waits for {@link LoomHost#answer}. */
        default void onEvent(LoomHost host, LoomFrame.Event event) {
        }
    }

    /** What the drawing side answers: text and sizes. Implemented by LoomView. */
    interface Drawing {
        double[] measureText(LoomFrame.Text text);

        int textAt(LoomFrame.Text text, double width, double height, double x, double y);

        void forgetText(long layout);

        double[] measure(int kind, double maxWidth, double maxHeight, LoomWire.Reader payload);

        void wake();
    }

    // ---- Natives ----

    static native int nativeInterface();

    private static native byte[] nativeError();

    static native boolean nativeHasCompiler();

    static native long nativeLoadPage(byte[] data);

    static native long nativeCompile(byte[] source, byte[] name, byte[] prelude, byte[][] libraries,
                                     byte[][] moduleNames, byte[][] moduleTexts);

    static native void nativeFreePage(long page);

    private native long nativeCreate(long page, byte[][] functions);

    static native void nativeFree(long host);

    static native int nativeTheme(long host, byte[][] colorNames, int[] colors, byte[][] fontNames, double[] fontSizes,
                                  int[] fontWeights, double[] lineHeights, boolean dark, boolean rtl,
                                  boolean lessMotion, double holdTime, double dragDistance);

    static native int nativeResize(long host, double width, double height, double scale);

    static native ByteBuffer nativeUpdate(long host, double now, double utc, boolean full, int[] status);

    /** Null when there are none. */
    static native ByteBuffer nativeEvents(long host);

    static native int nativeSet(long host, double now, byte[] name, byte[] value);

    static native int nativeSend(long host, double now, byte[] name, byte[] arguments);

    static native int nativeAnswer(long host, double now, long call, byte[] value, boolean failed);

    static native int nativeDeliver(long host, double now, long subscription, byte[] value);

    static native int nativeWatch(long host, byte[][] names);

    static native int nativeRowsChanged(long host, double now, long list, long[] changes);

    static native int nativePointer(long host, int action, int kind, int id, int button, double x, double y,
                                    double time, boolean taken, long[] out);

    static native int nativeKey(long host, byte[] name, int modifiers, long field, boolean down, boolean repeats,
                                double time);

    static native long nativeFocus(long host, double now, int focus, long item);

    static native int nativeScrolled(long host, double now, long scroll, double at, double rest);

    static native int nativeChanged(long host, double now, long item, byte[] value, boolean done);

    static native int nativeSizeChanged(long host, long item);

    static native long nativeFind(long host, byte[] name);

    static native double nativeCurveAt(int kind, double a, double b, double c, double d, double x);

    // ---- Pages ----

    /** A page the engine can run; free it once views are made from it. */
    public static final class Page {
        long handle;

        Page(long handle) {
            this.handle = handle;
        }

        public void free() {
            if (handle != 0) {
                nativeFreePage(handle);
                handle = 0;
            }
        }
    }

    public static final class LoomException extends Exception {
        public LoomException(String message) {
            super(message);
        }
    }

    static String error() {
        byte[] error = nativeError();
        return error == null ? "" : new String(error, StandardCharsets.UTF_8);
    }

    private static void checkInterface() throws LoomException {
        if (nativeInterface() != INTERFACE) {
            throw new LoomException("libalkuloom.so has Loom " + nativeInterface() + " and not " + INTERFACE
                    + ": build it again");
        }
    }

    public static boolean hasCompiler() {
        return nativeHasCompiler();
    }

    public static int interfaceVersion() {
        return nativeInterface();
    }

    /** From a .loomp the compiler made. */
    public static Page load(byte[] compiled) throws LoomException {
        checkInterface();
        long page = nativeLoadPage(compiled);
        if (page == 0) {
            throw new LoomException(error());
        }
        return new Page(page);
    }

    /**
     * From source, with the app's library manifests (JSON) and the modules it may import, by path. Needs the
     * engine's compiler, which this build has when {@link #hasCompiler()}.
     */
    public static Page compile(String source, String name, String prelude, String[] libraries, String[] moduleNames,
                               String[] moduleTexts) throws LoomException {
        checkInterface();
        if (!hasCompiler()) {
            throw new LoomException("this build has no Loom compiler");
        }
        long page = nativeCompile(LoomWire.utf8(source), LoomWire.utf8(name == null ? "" : name),
                LoomWire.utf8(prelude == null ? "" : prelude), utf8All(libraries), utf8All(moduleNames),
                utf8All(moduleTexts));
        if (page == 0) {
            throw new LoomException(error());
        }
        return new Page(page);
    }

    static byte[][] utf8All(String[] strings) {
        if (strings == null) {
            return new byte[0][];
        }
        byte[][] out = new byte[strings.length][];
        for (int i = 0; i < strings.length; i++) {
            out[i] = LoomWire.utf8(strings[i]);
        }
        return out;
    }

    // ---- The view ----

    long handle;
    final App app;
    final Drawing drawing;
    private final String[] functions;
    private boolean failed;

    LoomHost(Page page, App app, Drawing drawing) throws LoomException {
        this.app = app;
        this.drawing = drawing;
        this.functions = app.functions();
        handle = nativeCreate(page.handle, utf8All(functions));
        if (handle == 0) {
            throw new LoomException(error());
        }
    }

    public boolean failed() {
        return failed;
    }

    void free() {
        if (handle != 0) {
            nativeFree(handle);
            handle = 0;
        }
    }

    /** Checks a status; a page that failed stops for good, and the caller falls back to its own screen. */
    boolean check(int status, String what) {
        if (status == OK) {
            return true;
        }
        String error = error();
        Log.e(TAG, what + " failed (" + status + "): " + error);
        if (status == PAGE_FAILED) {
            failed = true;
            drawing.wake(); // the next update fails too, and there the page is taken away
        }
        return false;
    }

    public static double now() {
        return System.nanoTime() / 1e9;
    }

    public void set(String state, Object value) {
        if (handle != 0) {
            check(nativeSet(handle, now(), LoomWire.utf8(state), LoomWire.encode(value)), "set " + state);
            drawing.wake();
        }
    }

    public void send(String handler, List<?> arguments) {
        if (handle != 0) {
            check(nativeSend(handle, now(), LoomWire.utf8(handler), LoomWire.encodeList(arguments)), "send " + handler);
            drawing.wake();
        }
    }

    public void answer(long call, Object value, boolean failed) {
        if (handle != 0) {
            check(nativeAnswer(handle, now(), call, LoomWire.encode(value), failed), "answer");
            drawing.wake();
        }
    }

    public void deliver(long subscription, Object value) {
        if (handle != 0) {
            check(nativeDeliver(handle, now(), subscription, LoomWire.encode(value)), "deliver");
            drawing.wake();
        }
    }

    public void watch(String... states) {
        if (handle != 0) {
            check(nativeWatch(handle, utf8All(states)), "watch");
        }
    }

    /** Rows of a long list changed: each change is first, removed, added. */
    public void rowsChanged(long list, long... changes) {
        if (handle != 0) {
            check(nativeRowsChanged(handle, now(), list, changes), "rowsChanged");
            drawing.wake();
        }
    }

    // ---- What the engine asks (called from loom_jni.c) ----

    @SuppressWarnings("unused")
    double[] measureText(ByteBuffer record) {
        return drawing.measureText(LoomFrame.Text.read(new LoomWire.Reader(record)));
    }

    @SuppressWarnings("unused")
    int textAt(ByteBuffer record, double width, double height, double x, double y) {
        return drawing.textAt(LoomFrame.Text.read(new LoomWire.Reader(record)), width, height, x, y);
    }

    @SuppressWarnings("unused")
    void forgetText(long layout) {
        drawing.forgetText(layout);
    }

    @SuppressWarnings("unused")
    double[] measure(ByteBuffer record) {
        LoomWire.Reader r = new LoomWire.Reader(record);
        int kind = r.u32();
        double maxWidth = r.f64();
        double maxHeight = r.f64();
        return drawing.measure(kind, maxWidth, maxHeight, r);
    }

    private String functionName(int index) {
        return index >= 0 && index < functions.length ? functions[index] : "";
    }

    @SuppressWarnings("unused")
    byte[] call(int function, ByteBuffer arguments) {
        Object value = app.call(functionName(function), new LoomWire.Reader(arguments).values());
        return value == null ? null : LoomWire.encode(value);
    }

    @SuppressWarnings("unused")
    byte[] subscribe(long subscription, int function, ByteBuffer arguments) {
        Object value = app.subscribe(this, subscription, functionName(function), new LoomWire.Reader(arguments).values());
        return value == null ? null : LoomWire.encode(value);
    }

    @SuppressWarnings("unused")
    void unsubscribe(long subscription) {
        app.unsubscribe(subscription);
    }

    @SuppressWarnings("unused")
    byte[] readRows(long list, long first, long count) {
        List<Object> rows = app.readRows(list, first, count);
        return rows == null ? null : LoomWire.encode(rows);
    }

    @SuppressWarnings("unused")
    byte[] string(byte[] key, ByteBuffer arguments) {
        String value = app.string(new String(key, StandardCharsets.UTF_8), new LoomWire.Reader(arguments).values());
        return value == null ? null : LoomWire.encode(value);
    }

    @SuppressWarnings("unused")
    byte[] format(int format, ByteBuffer arguments) {
        Object value = formatted(format, new LoomWire.Reader(arguments).values());
        return value == null ? null : LoomWire.encode(value);
    }

    @SuppressWarnings("unused")
    void wake() {
        drawing.wake();
    }

    @SuppressWarnings("unused")
    void fault(byte[] file, int line, byte[] component, byte[] message) {
        String fault = new String(file, StandardCharsets.UTF_8) + ":" + line
                + (component.length == 0 ? "" : " in " + new String(component, StandardCharsets.UTF_8)) + ": "
                + new String(message, StandardCharsets.UTF_8);
        Log.w(TAG, "page fault: " + fault);
        app.onFault(fault);
    }

    // ---- Formats, in the user's language ----

    private static double number(List<Object> args, int i, double fallback) {
        return args.size() > i && args.get(i) instanceof Number ? ((Number) args.get(i)).doubleValue() : fallback;
    }

    static Object formatted(int format, List<Object> args) {
        Locale locale = Locale.getDefault();
        switch (format) {
            case 0: { // number, digits
                NumberFormat f = NumberFormat.getNumberInstance(locale);
                if (args.size() > 1 && args.get(1) instanceof Number) {
                    f.setMaximumFractionDigits(((Number) args.get(1)).intValue());
                }
                return f.format(number(args, 0, 0));
            }
            case 1: { // percent
                NumberFormat f = NumberFormat.getPercentInstance(locale);
                if (args.size() > 1 && args.get(1) instanceof Number) {
                    f.setMaximumFractionDigits(((Number) args.get(1)).intValue());
                }
                return f.format(number(args, 0, 0));
            }
            case 2: { // currency: smallest unit, code
                String code = args.size() > 1 ? String.valueOf(args.get(1)) : "USD";
                long amount = (long) number(args, 0, 0);
                if ("XTR".equals(code)) {
                    return NumberFormat.getIntegerInstance(locale).format(amount) + " ⭐";
                }
                try {
                    Currency currency = Currency.getInstance(code);
                    NumberFormat f = NumberFormat.getCurrencyInstance(locale);
                    f.setCurrency(currency);
                    int digits = Math.max(0, currency.getDefaultFractionDigits());
                    return f.format(amount / Math.pow(10, digits));
                } catch (IllegalArgumentException e) {
                    return amount + " " + code;
                }
            }
            case 3: { // date, style
                Date date = new Date((long) (number(args, 0, 0) * 1000));
                int style = (int) number(args, 1, 1);
                switch (style) {
                    case 0:
                        return DateFormat.getDateInstance(DateFormat.SHORT, locale).format(date);
                    case 2:
                        return DateFormat.getDateInstance(DateFormat.LONG, locale).format(date);
                    case 3:
                        return DateFormat.getTimeInstance(DateFormat.SHORT, locale).format(date);
                    case 4:
                    case 5:
                        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(date);
                    default:
                        return DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(date);
                }
            }
            case 4: { // relative date
                long time = (long) (number(args, 0, 0) * 1000);
                long base = (long) (number(args, 1, System.currentTimeMillis() / 1000.0) * 1000);
                return DateUtils.getRelativeTimeSpanString(time, base, DateUtils.MINUTE_IN_MILLIS).toString();
            }
            case 5: { // file size
                double bytes = number(args, 0, 0);
                String[] units = {"B", "KB", "MB", "GB", "TB"};
                int unit = 0;
                while (bytes >= 1024 && unit < units.length - 1) {
                    bytes /= 1024;
                    unit++;
                }
                NumberFormat f = NumberFormat.getNumberInstance(locale);
                f.setMaximumFractionDigits(unit == 0 ? 0 : 1);
                return f.format(bytes) + " " + units[unit];
            }
            case 6: { // duration, style
                long seconds = (long) number(args, 0, 0);
                if ((int) number(args, 1, 0) == 1) {
                    return seconds >= 3600 ? String.format(locale, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60,
                            seconds % 60) : String.format(locale, "%d:%02d", seconds / 60, seconds % 60);
                }
                return DateUtils.formatElapsedTime(seconds);
            }
            case 7: { // offset from UTC, in seconds
                long time = args.isEmpty() || args.get(0) == null ? System.currentTimeMillis()
                        : (long) (number(args, 0, 0) * 1000);
                return (long) (TimeZone.getDefault().getOffset(time) / 1000);
            }
            default:
                return null;
        }
    }
}
