/*
 * AlkuGram for Android — crash reports for the admin panel (iOS AlkuGramCrashReporter). An uncaught exception is written
 * to a file with its stack trace; on the next launch the report goes to /v1/crash together with the anonymous install id,
 * build, Android version and device. Nothing from the chats is included. Native (C++) crashes and ANRs can't be caught
 * in the process; on Android 11+ the system keeps why the process ended, and they are sent from there on the next launch.
 */

package org.telegram.messenger;

import android.os.Build;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

public class AlkuGramCrashReporter {

    private static final int MAX_STACK = 60_000;
    private static boolean installed;
    private static boolean sending;

    private static File reportFile() {
        return new File(ApplicationLoader.getFilesDirFixed(), "alkugram-crash.json");
    }

    /** Called once from ApplicationLoader.onCreate. The previous handler (Firebase, the system dialog) still runs after us. */
    public static void install() {
        if (installed) {
            return;
        }
        installed = true;
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                write(thread, throwable);
            } catch (Throwable ignore) {
            }
            if (previous != null) {
                previous.uncaughtException(thread, throwable);
            }
        });
    }

    private static void write(Thread thread, Throwable throwable) throws Exception {
        final StringWriter stack = new StringWriter();
        try (PrintWriter writer = new PrintWriter(stack)) {
            writer.println("thread: " + (thread != null ? thread.getName() : "?"));
            throwable.printStackTrace(writer);
        }
        String stackText = stack.toString();
        if (stackText.length() > MAX_STACK) {
            stackText = stackText.substring(0, MAX_STACK);
        }
        final JSONObject report = new JSONObject();
        report.put("install_id", AlkuGramStats.installId());
        report.put("platform", "android");
        report.put("build", String.valueOf(BuildConfig.ALKUGRAM_BUILD));
        report.put("version", BuildVars.BUILD_VERSION_STRING);
        report.put("os", "Android " + Build.VERSION.RELEASE);
        report.put("device", AlkuGramStats.device());
        report.put("kind", throwable.getClass().getName());
        final String message = throwable.getMessage();
        report.put("reason", message != null ? message : "");
        report.put("stack", stackText);
        report.put("time", System.currentTimeMillis() / 1000);
        try (FileOutputStream out = new FileOutputStream(reportFile())) {
            out.write(report.toString().getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
    }

    /** Main thread, when the app comes to the front: sends the report of the previous crash, if any. */
    public static void sendPending() {
        collectExitReasons();
        if (sending) {
            return;
        }
        final File file = reportFile();
        if (!file.exists()) {
            return;
        }
        sending = true;
        Utilities.globalQueue.postRunnable(() -> {
            JSONObject report = null;
            try {
                final byte[] data = new byte[(int) Math.min(file.length(), 256 * 1024)];
                try (FileInputStream in = new FileInputStream(file)) {
                    int off = 0;
                    while (off < data.length) {
                        final int r = in.read(data, off, data.length - off);
                        if (r < 0) {
                            break;
                        }
                        off += r;
                    }
                }
                report = new JSONObject(new String(data, StandardCharsets.UTF_8));
            } catch (Exception e) {
                FileLog.e(e);
            }
            if (report == null) {
                file.delete();
                AndroidUtilities.runOnUIThread(() -> sending = false);
                return;
            }
            final JSONObject body = report;
            AndroidUtilities.runOnUIThread(() -> AlkuGramShopApi.post("/v1/crash", body, (result, error, code) -> {
                sending = false;
                // Delivered, or rejected by the server for good (a bad report): either way it's not sent again.
                if (error == null || code >= 400 && code < 500 && code != 429) {
                    file.delete();
                }
            }));
        });
    }

    private static final String KEY_LAST_EXIT = "alkugram.crash.lastExitTime";
    private static boolean exitReasonsChecked;

    /**
     * Native crashes (a signal in C++ code: video, OpenGL, calls) and ANRs of earlier runs, from the system's record of
     * how the process ended (Android 11+). Each one is sent once; Java crashes are left out, the handler above has them.
     */
    private static void collectExitReasons() {
        if (exitReasonsChecked || Build.VERSION.SDK_INT < 30) {
            return;
        }
        exitReasonsChecked = true;
        Utilities.globalQueue.postRunnable(() -> {
            try {
                final android.content.SharedPreferences prefs = AlkuGramConfig.getPreferences();
                final long last = prefs.getLong(KEY_LAST_EXIT, 0);
                final android.app.ActivityManager am = (android.app.ActivityManager) ApplicationLoader.applicationContext.getSystemService(android.content.Context.ACTIVITY_SERVICE);
                final java.util.List<android.app.ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(null, 0, 10);
                long newest = last;
                android.app.ApplicationExitInfo pick = null;
                for (android.app.ApplicationExitInfo info : list) {
                    newest = Math.max(newest, info.getTimestamp());
                    if (info.getTimestamp() <= last) {
                        continue;
                    }
                    final int reason = info.getReason();
                    if (reason != android.app.ApplicationExitInfo.REASON_CRASH_NATIVE && reason != android.app.ApplicationExitInfo.REASON_ANR) {
                        continue;
                    }
                    if (pick == null || info.getTimestamp() > pick.getTimestamp()) {
                        pick = info;
                    }
                }
                prefs.edit().putLong(KEY_LAST_EXIT, newest).apply();
                // The first launch with this code only remembers where the history ends: old exits aren't sent.
                if (pick == null || last == 0 || reportFile().exists()) {
                    return;
                }
                final boolean anr = pick.getReason() == android.app.ApplicationExitInfo.REASON_ANR;
                String stack = null;
                try (java.io.InputStream in = pick.getTraceInputStream()) {
                    if (in != null) {
                        final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                        final byte[] buffer = new byte[16384];
                        int r;
                        while ((r = in.read(buffer)) > 0 && out.size() < 4 * MAX_STACK) {
                            out.write(buffer, 0, r);
                        }
                        // An ANR trace is text; a native crash's is a tombstone in protobuf, whose readable parts
                        // (signal, libraries, function names) are kept.
                        stack = anr ? out.toString("UTF-8") : readableStrings(out.toByteArray());
                    }
                } catch (Throwable ignore) {
                }
                final String description = pick.getDescription();
                final StringBuilder text = new StringBuilder();
                text.append("process: ").append(pick.getProcessName()).append('\n');
                text.append("importance: ").append(pick.getImportance()).append(", pss: ").append(pick.getPss() / 1024).append(" MB\n");
                if (description != null) {
                    text.append(description).append('\n');
                }
                if (stack != null) {
                    text.append(stack);
                }
                String stackText = text.toString();
                if (stackText.length() > MAX_STACK) {
                    stackText = stackText.substring(0, MAX_STACK);
                }
                final JSONObject report = new JSONObject();
                report.put("install_id", AlkuGramStats.installId());
                report.put("platform", "android");
                report.put("build", String.valueOf(BuildConfig.ALKUGRAM_BUILD));
                report.put("version", BuildVars.BUILD_VERSION_STRING);
                report.put("os", "Android " + Build.VERSION.RELEASE);
                report.put("device", AlkuGramStats.device());
                report.put("kind", anr ? "ANR" : "NativeCrash");
                report.put("reason", description != null ? description : "");
                report.put("stack", stackText);
                report.put("time", pick.getTimestamp() / 1000);
                try (FileOutputStream out = new FileOutputStream(reportFile())) {
                    out.write(report.toString().getBytes(StandardCharsets.UTF_8));
                }
                AndroidUtilities.runOnUIThread(AlkuGramCrashReporter::sendPending);
            } catch (Throwable e) {
                FileLog.e(e);
            }
        });
    }

    /** Runs of printable characters (5 or more) of a binary tombstone, one per line, without repeats in a row. */
    private static String readableStrings(byte[] data) {
        final StringBuilder out = new StringBuilder();
        final StringBuilder run = new StringBuilder();
        String previous = null;
        for (int i = 0; i <= data.length && out.length() < MAX_STACK; i++) {
            final int c = i < data.length ? data[i] & 0xFF : 0;
            if (c >= 0x20 && c < 0x7F) {
                run.append((char) c);
                continue;
            }
            if (run.length() >= 5) {
                final String line = run.toString();
                if (!line.equals(previous)) {
                    out.append(line).append('\n');
                    previous = line;
                }
            }
            run.setLength(0);
        }
        return out.toString();
    }
}
