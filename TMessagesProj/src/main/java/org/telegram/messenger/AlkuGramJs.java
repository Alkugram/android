/*
 * AlkuGram for Android — one JavaScript context for a plugin, on AlkuGram's own QuickJS build (libalkujs.so). Unlike
 * the old quickjs-android library it runs the pending Promise jobs after every call, so `async` handlers, `await
 * fetch(...)` and timers work as on iOS. The script reaches the app only through `__alkuHost(name, json)`, answered
 * by {@link Host}. Every call must come from the plugins' thread.
 */

package org.telegram.messenger;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;

public final class AlkuGramJs {

    public interface Host {
        /** A call from the script; returns a string for the script (usually JSON) or null. */
        String call(String name, String json);
    }

    public static final class ScriptException extends Exception {
        public ScriptException(String message) {
            super(message);
        }
    }

    private static boolean loaded;
    private static final ConcurrentHashMap<Long, AlkuGramJs> instances = new ConcurrentHashMap<>();

    private static native long nativeCreate();

    private static native byte[] nativeEval(long handle, byte[] code, byte[] filename, long timeoutMs);

    private static native void nativeClose(long handle);

    private long handle;
    private final Host host;

    private AlkuGramJs(long handle, Host host) {
        this.handle = handle;
        this.host = host;
    }

    public static synchronized AlkuGramJs create(Host host) throws ScriptException {
        if (!loaded) {
            try {
                System.loadLibrary("alkujs");
                loaded = true;
            } catch (Throwable e) {
                throw new ScriptException("JavaScript: " + e.getMessage());
            }
        }
        final long handle = nativeCreate();
        if (handle == 0) {
            throw new ScriptException("JavaScript: no memory");
        }
        final AlkuGramJs js = new AlkuGramJs(handle, host);
        instances.put(handle, js);
        return js;
    }

    /** Evaluates {@code code}; returns JSON.stringify of its value (null for undefined or a function). */
    public String evaluate(String code, String filename, long timeoutMs) throws ScriptException {
        if (handle == 0) {
            throw new ScriptException("closed");
        }
        final byte[] result = nativeEval(handle, code.getBytes(StandardCharsets.UTF_8), filename.getBytes(StandardCharsets.UTF_8), timeoutMs);
        if (result == null || result.length == 0) {
            return null;
        }
        final String text = new String(result, 1, result.length - 1, StandardCharsets.UTF_8);
        if (result[0] != 0) {
            throw new ScriptException(text);
        }
        return text.isEmpty() ? null : text;
    }

    public String evaluate(String code) throws ScriptException {
        return evaluate(code, "<alkugram>", 10_000);
    }

    public void close() {
        if (handle != 0) {
            instances.remove(handle);
            nativeClose(handle);
            handle = 0;
        }
    }

    @SuppressWarnings("unused")
    static byte[] onHost(long handle, byte[] name, byte[] json) {
        final AlkuGramJs js = instances.get(handle);
        if (js == null) {
            return null;
        }
        try {
            final String result = js.host.call(new String(name, StandardCharsets.UTF_8), new String(json, StandardCharsets.UTF_8));
            return result == null ? null : result.getBytes(StandardCharsets.UTF_8);
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }
}
