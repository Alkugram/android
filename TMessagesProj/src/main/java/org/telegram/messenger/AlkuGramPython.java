/*
 * AlkuGram for Android — exteraGram-style `.plugin` files (Python), as on iOS (AlkuGramPythonRuntime.swift,
 * AlkuGramPythonPlugins.swift). One pocketpy interpreter (libalkupy.so) runs every plugin as module
 * `plugin_<id>`; the shared host module `_alku_host` keeps the registered hooks, menu items and settings. Everything
 * Python runs on {@link #queue}. Commands Python sends that need the app (toasts, sending, settings, scheduling,
 * Telegram API calls) are answered here, and so are `re`, `requests` and imports. The Python sources are iOS's own,
 * shipped in assets/alkugram/python, so the same plugins behave the same on both platforms.
 */

package org.telegram.messenger;

import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.Components.BulletinFactory;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AlkuGramPython {

    private static final DispatchQueue queue = new DispatchQueue("AlkuGramPython");
    private static final String HOST = "_alku_host";
    private static final long SEND_HOOK_TIMEOUT_MS = 2000;
    private static final long DEFAULT_TIMEOUT_MS = 5000;
    private static final String SETTINGS_PREFIX = "alkugram.plugins.storage.";
    /** Modules a plugin may import that only exist in exteraGram's Java world; named in the load error. */
    private static final String[] JAVA_ONLY_PREFIXES = {"java", "android", "org.telegram", "com.exteragram", "hook_utils", "androidx", "dalvik"};

    private static boolean libraryLoaded;
    private static boolean initialized;
    private static String initializationError;
    private static final HashMap<String, String> errors = new HashMap<>();
    private static final HashSet<String> loadedIds = new HashSet<>();
    private static volatile boolean hasSendHooks;
    private static volatile boolean hasLoaded;

    private static native void nativeInit();

    private static native byte[] nativeExec(byte[] module, byte[] source, long timeoutMs);

    private static native byte[] nativeCall(byte[] module, byte[] function, byte[] payload, long timeoutMs);

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    // region Runtime (on the queue)

    private static void ensureInitialized() {
        if (initialized) {
            return;
        }
        initialized = true;
        try {
            System.loadLibrary("alkupy");
            libraryLoaded = true;
            nativeInit();
        } catch (Throwable e) {
            FileLog.e(e);
            initializationError = "Python: " + e.getMessage();
            return;
        }
        final String host = asset("alkugram/python/_alku_host.py");
        final String error = host == null ? "no host module" : exec(HOST, host, 5000);
        if (error != null) {
            initializationError = error;
            FileLog.d("AlkuGramPython host: " + error);
        }
    }

    private static String exec(String module, String source, long timeoutMs) {
        final byte[] error = nativeExec(utf8(module), utf8(source), timeoutMs);
        return error == null ? null : new String(error, StandardCharsets.UTF_8);
    }

    /** {failed, text}. */
    private static Object[] call(String function, String payload, long timeoutMs) {
        if (!libraryLoaded) {
            return new Object[]{true, "no interpreter"};
        }
        final byte[] result = nativeCall(utf8(HOST), utf8(function), utf8(pythonJson(payload)), timeoutMs);
        if (result == null || result.length == 0) {
            return new Object[]{true, "no result"};
        }
        return new Object[]{result[0] != 0, new String(result, 1, result.length - 1, StandardCharsets.UTF_8)};
    }

    /**
     * Android's JSON writer escapes "/" as "\/", which pocketpy's json.loads rejects. A real backslash before a
     * slash is written as "\\\/", so replacing the escaped slashes keeps it intact.
     */
    private static String pythonJson(String json) {
        return json == null ? null : json.replace("\\/", "/");
    }

    private static String callValue(String function, String payload, long timeoutMs) {
        final Object[] result = call(function, payload, timeoutMs);
        return (Boolean) result[0] ? null : (String) result[1];
    }

    private static final HashMap<String, String> assetCache = new HashMap<>();

    private static String asset(String path) {
        if (assetCache.containsKey(path)) {
            return assetCache.get(path);
        }
        String text = null;
        try (InputStream input = ApplicationLoader.applicationContext.getAssets().open(path)) {
            text = readAll(input);
        } catch (Exception ignore) {
        }
        assetCache.put(path, text);
        return text;
    }

    private static String readAll(InputStream input) throws Exception {
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        final byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) > 0) {
            output.write(buffer, 0, read);
        }
        return output.toString("UTF-8");
    }

    /** Called by the bridge on the queue's thread for every `_alku.native(command, payload)`, imports and prints. */
    @SuppressWarnings("unused")
    static byte[] onNative(byte[] commandBytes, byte[] payloadBytes) {
        try {
            final String command = new String(commandBytes, StandardCharsets.UTF_8);
            final String payload = new String(payloadBytes, StandardCharsets.UTF_8);
            final String result;
            switch (command) {
                case "import":
                    result = asset("alkugram/python/modules/" + payload);
                    break;
                case "print":
                    FileLog.d("AlkuGramPython: " + payload);
                    result = null;
                    break;
                case "re":
                    result = pythonJson(PythonRegex.handle(payload));
                    break;
                case "http":
                    result = pythonJson(http(payload));
                    break;
                default:
                    result = pythonJson(handle(command, payload));
                    break;
            }
            return result == null ? null : utf8(result);
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    // endregion

    // region Plugins

    /** Reloads a `py-` plugin from {@code source} (null unloads it); {@code completion} runs on the main thread. */
    public static void reload(String id, String source, Runnable completion) {
        queue.postRunnable(() -> {
            ensureInitialized();
            if (loadedIds.contains(id)) {
                call("unload_plugin", id, DEFAULT_TIMEOUT_MS);
                loadedIds.remove(id);
            }
            synchronized (errors) {
                errors.remove(id);
            }
            String error = null;
            if (initializationError != null) {
                error = initializationError;
            } else if (source != null) {
                final String module = "plugin_" + id.replace('-', '_');
                final String execError = exec(module, prepare(source), DEFAULT_TIMEOUT_MS);
                if (execError != null) {
                    error = explain(execError, source);
                } else {
                    try {
                        final JSONObject payload = new JSONObject();
                        payload.put("id", id);
                        payload.put("module", module);
                        final Object[] result = call("load_plugin", payload.toString(), DEFAULT_TIMEOUT_MS);
                        if ((Boolean) result[0]) {
                            error = explain((String) result[1], source);
                            call("unload_plugin", id, DEFAULT_TIMEOUT_MS);
                        } else {
                            loadedIds.add(id);
                        }
                    } catch (Exception e) {
                        error = String.valueOf(e.getMessage());
                    }
                }
            }
            if (error != null) {
                synchronized (errors) {
                    errors.put(id, error);
                }
                FileLog.d("AlkuGramPython " + id + ": " + error);
            }
            hasSendHooks = !TextUtils.isEmpty(callValue("has_send_hooks", "", 1000));
            hasLoaded = !loadedIds.isEmpty();
            if (completion != null) {
                AndroidUtilities.runOnUIThread(completion);
            }
        });
    }

    /** The first Java-only module or Java bridge a plugin imports, if any. */
    static String javaUsage(String source) {
        if (source == null) {
            return null;
        }
        for (String line : source.split("\n")) {
            final String trimmed = line.trim();
            if (!trimmed.startsWith("from ") && !trimmed.startsWith("import ")) {
                continue;
            }
            final String[] parts = trimmed.split("\\s+");
            final String module = parts.length > 1 ? parts[1] : "";
            if (module.equals("android") || module.startsWith("android.") || module.startsWith("androidx") || module.equals("hook_utils") || module.startsWith("com.exteragram") || module.startsWith("org.telegram.ui") || module.startsWith("org.telegram.messenger")) {
                return module;
            }
            if (module.equals("java") && (trimmed.contains("jclass") || trimmed.contains("dynamic_proxy"))) {
                return "java";
            }
        }
        return null;
    }

    public static String error(String id) {
        synchronized (errors) {
            return errors.get(id);
        }
    }

    /** Keeps the last lines of a traceback and names Java-only imports, which can't work outside exteraGram. */
    private static String explain(String error, String source) {
        final String[] lines = error.split("\n");
        // A plugin built on Android views and Java hooks fails somewhere deep in that code, and the failure says
        // nothing useful; name the real reason (iOS AlkuGramPythonPlugins.explain).
        final String usage = javaUsage(source);
        if (usage != null) {
            return AlkuGramLang.alkuL("Плагин использует Java-API exteraGram (" + usage + "), в AlkuGram его нет.", "The plugin uses an exteraGram Java API (" + usage + ") that AlkuGram doesn't have.", "插件使用了 AlkuGram 没有的 exteraGram Java API（" + usage + "）。", "يستخدم المكوّن واجهة Java من exteraGram (" + usage + ") غير موجودة في AlkuGram.");
        }
        for (int i = lines.length - 1; i >= 0; i--) {
            if (lines[i].startsWith("ImportError")) {
                for (String prefix : JAVA_ONLY_PREFIXES) {
                    if (lines[i].contains("'" + prefix)) {
                        return AlkuGramLang.alkuL("Плагин использует Java-API exteraGram (" + prefix + "), в AlkuGram его нет.", "The plugin uses an exteraGram Java API (" + prefix + ") that AlkuGram doesn't have.", "插件使用了 AlkuGram 没有的 exteraGram Java API（" + prefix + "）。", "يستخدم المكوّن واجهة Java من exteraGram (" + prefix + ") غير موجودة في AlkuGram.");
                    }
                }
                break;
            }
        }
        for (String line : lines) {
            if (line.contains("finally clause is not supported")) {
                return AlkuGramLang.alkuL("В плагине есть try/finally, его интерпретатор AlkuGram пока не поддерживает.", "The plugin uses try/finally, which AlkuGram's interpreter doesn't support yet.", "该插件使用了 try/finally，AlkuGram 的解释器尚不支持。", "يستخدم المكوّن الإضافي try/finally، وهو ما لا يدعمه مفسّر AlkuGram بعد.");
            }
        }
        final StringBuilder result = new StringBuilder();
        for (int i = Math.max(0, lines.length - 3); i < lines.length; i++) {
            if (result.length() > 0) {
                result.append('\n');
            }
            result.append(lines[i]);
        }
        return result.toString();
    }

    private static <T> T runSync(java.util.concurrent.Callable<T> callable, T fallback) {
        if (Thread.currentThread() == queue) {
            try {
                return callable.call();
            } catch (Exception e) {
                return fallback;
            }
        }
        final AtomicReference<T> result = new AtomicReference<>(fallback);
        final CountDownLatch latch = new CountDownLatch(1);
        queue.postRunnable(() -> {
            try {
                result.set(callable.call());
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                latch.countDown();
            }
        });
        try {
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                // The UI never waits on a busy plugin queue (a plugin loading, a long hook) long enough for an ANR:
                // past the limit the action goes on as if no plugin had answered.
                if (!latch.await(UI_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    FileLog.e("AlkuGram plugins: no answer in " + UI_WAIT_MS + " ms, going on without it");
                }
            } else {
                latch.await();
            }
        } catch (InterruptedException ignore) {
        }
        return result.get();
    }

    private static final long UI_WAIT_MS = 1500;

    /** Runs the send hooks; returns null when a plugin cancels sending. {@code androidDialogId} is the chat. */
    public static String processOutgoing(String text, long androidDialogId) {
        return processOutgoing(text, androidDialogId, null);
    }

    public static String processOutgoing(String text, long androidDialogId, MessageObject replyMessage) {
        final Outgoing result = processOutgoing(text, null, androidDialogId, replyMessage);
        return result == null ? null : result.text;
    }

    /** What the Python send hooks made of a message. */
    public static final class Outgoing {
        public final String text;
        /** Non-null only when a hook set entities (UTF-16 offsets into {@link #text}). */
        public final ArrayList<TLRPC.MessageEntity> entities;

        Outgoing(String text, ArrayList<TLRPC.MessageEntity> entities) {
            this.text = text;
            this.entities = entities;
        }
    }

    /** Runs the Python send hooks; null when one cancelled the send. The given entities are what the hooks see. */
    public static Outgoing processOutgoing(String text, ArrayList<TLRPC.MessageEntity> entities, long androidDialogId, MessageObject replyMessage) {
        if (!hasSendHooks || text == null) {
            return new Outgoing(text, null);
        }
        JSONObject reply = null;
        if (replyMessage != null) {
            try {
                reply = messageObject(replyMessage);
            } catch (Exception ignore) {
            }
        }
        final JSONObject replyObject = reply;
        final JSONArray entityObjects = new JSONArray();
        if (entities != null) {
            for (TLRPC.MessageEntity entity : entities) {
                final JSONObject object = entityObject(entity);
                if (object != null) {
                    entityObjects.put(object);
                }
            }
        }
        final String value = runSync(() -> {
            final JSONObject payload = new JSONObject();
            payload.put("account", 0);
            payload.put("peer", AlkuGramPluginApi.pluginDialogId(androidDialogId));
            payload.put("text", text);
            if (replyObject != null) {
                payload.put("reply", replyObject);
            }
            if (entityObjects.length() > 0) {
                payload.put("entities", entityObjects);
            }
            return callValue("on_send", payload.toString(), SEND_HOOK_TIMEOUT_MS);
        }, null);
        if (value == null) {
            return new Outgoing(text, null);
        }
        try {
            final JSONObject answer = new JSONObject(value);
            if (answer.optBoolean("keep_reply")) {
                AlkuGramPlugins.requestKeepReplyOnce(androidDialogId);
            }
            if ("cancel".equals(answer.optString("action"))) {
                return null;
            }
            final String updatedText = answer.optString("text", text);
            ArrayList<TLRPC.MessageEntity> updatedEntities = null;
            final JSONArray items = answer.optJSONArray("entities");
            if (items != null) {
                updatedEntities = new ArrayList<>();
                for (int i = 0; i < items.length(); i++) {
                    final JSONObject item = items.optJSONObject(i);
                    final TLRPC.MessageEntity entity = item == null ? null : textEntity(item, updatedText.length());
                    if (entity != null) {
                        updatedEntities.add(entity);
                    }
                }
            }
            return new Outgoing(updatedText, updatedEntities);
        } catch (Exception e) {
            return new Outgoing(text, null);
        }
    }

    /** A message entity as the TL JSON object plugins see; null for kinds plugins don't get. */
    private static JSONObject entityObject(TLRPC.MessageEntity entity) {
        try {
            final JSONObject object = new JSONObject();
            final String name;
            if (entity instanceof TLRPC.TL_messageEntityBold) name = "messageEntityBold";
            else if (entity instanceof TLRPC.TL_messageEntityItalic) name = "messageEntityItalic";
            else if (entity instanceof TLRPC.TL_messageEntityUnderline) name = "messageEntityUnderline";
            else if (entity instanceof TLRPC.TL_messageEntityStrike) name = "messageEntityStrike";
            else if (entity instanceof TLRPC.TL_messageEntitySpoiler) name = "messageEntitySpoiler";
            else if (entity instanceof TLRPC.TL_messageEntityCode) name = "messageEntityCode";
            else if (entity instanceof TLRPC.TL_messageEntityPre) {
                name = "messageEntityPre";
                object.put("language", entity.language == null ? "" : entity.language);
            } else if (entity instanceof TLRPC.TL_messageEntityTextUrl) {
                name = "messageEntityTextUrl";
                object.put("url", entity.url == null ? "" : entity.url);
            } else if (entity instanceof TLRPC.TL_messageEntityBlockquote) {
                name = "messageEntityBlockquote";
                object.put("collapsed", entity.collapsed);
            } else if (entity instanceof TLRPC.TL_messageEntityCustomEmoji) {
                name = "messageEntityCustomEmoji";
                object.put("document_id", String.valueOf(((TLRPC.TL_messageEntityCustomEmoji) entity).document_id));
            } else if (entity instanceof TLRPC.TL_inputMessageEntityMentionName) {
                final TLGen_InputUser user = ((TLRPC.TL_inputMessageEntityMentionName) entity).user_id;
                if (user == null) return null;
                name = "messageEntityMentionName";
                object.put("user_id", String.valueOf(user.user_id));
            } else if (entity instanceof TLRPC.TL_messageEntityMentionName) {
                name = "messageEntityMentionName";
                object.put("user_id", String.valueOf(((TLRPC.TL_messageEntityMentionName) entity).user_id));
            } else return null;
            object.put("_", name);
            object.put("offset", entity.offset);
            object.put("length", entity.length);
            return object;
        } catch (Exception e) {
            return null;
        }
    }

    /** A TL JSON message entity from a plugin, clamped to the text; null for kinds that cannot be sent. */
    private static TLRPC.MessageEntity textEntity(JSONObject object, int textLength) {
        String name = object.optString("_");
        if (name.startsWith("TL_")) {
            name = name.substring(3);
        }
        final Long offsetValue = AlkuGramTL.integer(object.opt("offset"));
        final Long lengthValue = AlkuGramTL.integer(object.opt("length"));
        if (offsetValue == null || lengthValue == null) {
            return null;
        }
        final int lower = (int) Math.max(0, Math.min(offsetValue, textLength));
        final int upper = (int) Math.max(lower, Math.min(offsetValue + lengthValue, textLength));
        if (upper <= lower) {
            return null;
        }
        final TLRPC.MessageEntity entity;
        switch (name) {
            case "messageEntityBold": entity = new TLRPC.TL_messageEntityBold(); break;
            case "messageEntityItalic": entity = new TLRPC.TL_messageEntityItalic(); break;
            case "messageEntityUnderline": entity = new TLRPC.TL_messageEntityUnderline(); break;
            case "messageEntityStrike": entity = new TLRPC.TL_messageEntityStrike(); break;
            case "messageEntitySpoiler": entity = new TLRPC.TL_messageEntitySpoiler(); break;
            case "messageEntityCode": entity = new TLRPC.TL_messageEntityCode(); break;
            case "messageEntityPre":
                entity = new TLRPC.TL_messageEntityPre();
                entity.language = object.optString("language", "");
                break;
            case "messageEntityTextUrl": {
                final String url = object.optString("url", "");
                if (url.isEmpty()) return null;
                entity = new TLRPC.TL_messageEntityTextUrl();
                entity.url = url;
                break;
            }
            case "messageEntityBlockquote":
                entity = new TLRPC.TL_messageEntityBlockquote();
                entity.collapsed = object.optBoolean("collapsed");
                break;
            case "messageEntityCustomEmoji": {
                final Long documentId = AlkuGramTL.integer(object.opt("document_id"));
                if (documentId == null) return null;
                final TLRPC.TL_messageEntityCustomEmoji emoji = new TLRPC.TL_messageEntityCustomEmoji();
                emoji.document_id = documentId;
                entity = emoji;
                break;
            }
            case "messageEntityMentionName":
            case "inputMessageEntityMentionName": {
                Object raw = object.opt("user_id");
                if (raw instanceof JSONObject) {
                    raw = ((JSONObject) raw).opt("user_id");
                }
                final Long userId = AlkuGramTL.integer(raw);
                if (userId == null || userId <= 0) return null;
                final TLRPC.TL_messageEntityMentionName mention = new TLRPC.TL_messageEntityMentionName();
                mention.user_id = userId;
                entity = mention;
                break;
            }
            default:
                return null;
        }
        entity.offset = lower;
        entity.length = upper - lower;
        return entity;
    }

    public static final class MenuItem {
        public final String id;
        public final String text;

        MenuItem(String id, String text) {
            this.id = id;
            this.text = text;
        }

        public void run(int account, MessageObject message) {
            final JSONObject payload = new JSONObject();
            try {
                payload.put("id", id);
                payload.put("message", messageObject(message));
            } catch (Exception e) {
                return;
            }
            queue.postRunnable(() -> call("menu_click", payload.toString(), DEFAULT_TIMEOUT_MS));
        }
    }

    public static ArrayList<MenuItem> messageActions() {
        final ArrayList<MenuItem> result = new ArrayList<>();
        if (!hasLoaded) {
            return result;
        }
        final String value = runSync(() -> callValue("menu_items", "MESSAGE_CONTEXT_MENU", 1000), null);
        if (value == null) {
            return result;
        }
        try {
            final JSONArray items = new JSONArray(value);
            for (int i = 0; i < items.length(); i++) {
                final JSONObject item = items.getJSONObject(i);
                result.add(new MenuItem(item.getString("id"), item.getString("text")));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result;
    }

    private static JSONObject messageObject(MessageObject message) throws Exception {
        final JSONObject object = new JSONObject();
        object.put("id", message.getId());
        object.put("text", message.messageOwner != null && message.messageOwner.message != null ? message.messageOwner.message : "");
        object.put("dialog_id", AlkuGramPluginApi.pluginDialogId(message.getDialogId()));
        object.put("date", message.messageOwner != null ? message.messageOwner.date : 0);
        object.put("outgoing", message.isOutOwner());
        final long fromId = message.getFromChatId();
        object.put("from_id", fromId == 0 ? 0 : AlkuGramPluginApi.pluginDialogId(fromId));
        return object;
    }

    // Settings pages

    public static JSONArray settingsRows(String id) {
        final String value = runSync(() -> loadedIds.contains(id) ? callValue("settings", id, DEFAULT_TIMEOUT_MS) : null, null);
        try {
            return value == null ? new JSONArray() : new JSONArray(value);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public static boolean isLoaded(String id) {
        return runSync(() -> loadedIds.contains(id), false);
    }

    public static void setSetting(String id, String key, Object value) {
        final JSONObject payload = new JSONObject();
        try {
            payload.put("id", id);
            payload.put("key", key);
            payload.put("value", value);
        } catch (Exception e) {
            return;
        }
        queue.postRunnable(() -> call("settings_set", payload.toString(), DEFAULT_TIMEOUT_MS));
    }

    public static void clickSetting(String id, int index) {
        final JSONObject payload = new JSONObject();
        try {
            payload.put("id", id);
            payload.put("index", index);
        } catch (Exception e) {
            return;
        }
        queue.postRunnable(() -> call("settings_click", payload.toString(), DEFAULT_TIMEOUT_MS));
    }

    public static void removeSettings(String id) {
        AlkuGramConfig.getPreferences().edit().remove(SETTINGS_PREFIX + id).apply();
    }

    // endregion

    // region Commands from Python (on the queue)

    private static <T> T runOnMain(java.util.concurrent.Callable<T> callable) {
        final java.util.concurrent.atomic.AtomicReference<T> result = new java.util.concurrent.atomic.AtomicReference<>();
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        AndroidUtilities.runOnUIThread(() -> {
            try {
                result.set(callable.call());
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                latch.countDown();
            }
        });
        try {
            latch.await(2, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException ignore) {
        }
        return result.get();
    }

    /** A user, group or channel shaped like the TLRPC object a plugin expects (access_hash, creator, admin_rights, …). */
    private static JSONObject peerInfo(JSONObject request) throws Exception {
        final int account = UserConfig.selectedAccount;
        final MessagesController controller = MessagesController.getInstance(account);
        final long selfId = UserConfig.getInstance(account).getClientUserId();
        org.telegram.tgnet.TLObject peer = null;
        if (request.optBoolean("self")) {
            peer = controller.getUser(selfId);
        } else if (request.has("user")) {
            peer = controller.getUser(AlkuGramTL.integer(request.opt("user")));
        } else if (request.has("chat")) {
            peer = controller.getChat(AlkuGramTL.integer(request.opt("chat")));
        } else if (request.has("dialog")) {
            final Long dialog = AlkuGramTL.integer(request.opt("dialog"));
            if (dialog != null) {
                final long id = AlkuGramPluginApi.androidDialogId(dialog);
                peer = id > 0 ? controller.getUser(id) : controller.getChat(-id);
            }
        } else if (!TextUtils.isEmpty(request.optString("username"))) {
            peer = controller.getUserOrChat(request.optString("username").replace("@", ""));
        }
        if (peer instanceof TLGen_User) {
            final TLGen_User user = (TLGen_User) peer;
            final JSONObject object = new JSONObject();
            object.put("_", "user");
            object.put("id", user.id);
            object.put("access_hash", user.access_hash);
            object.put("first_name", user.first_name == null ? "" : user.first_name);
            object.put("last_name", user.last_name == null ? "" : user.last_name);
            object.put("bot", user.bot);
            object.put("self", user.id == selfId);
            object.put("verified", user.verified);
            object.put("premium", user.premium);
            final String username = UserObject.getPublicUsername(user);
            if (username != null) {
                object.put("username", username);
            }
            if (user.id == selfId && user.phone != null) {
                object.put("phone", user.phone);
            }
            return object;
        }
        if (peer instanceof TLGen_Chat) {
            final TLGen_Chat chat = (TLGen_Chat) peer;
            final JSONObject object = new JSONObject();
            final boolean channel = ChatObject.isChannel(chat);
            object.put("_", channel ? "channel" : "chat");
            object.put("id", chat.id);
            object.put("title", chat.title == null ? "" : chat.title);
            object.put("creator", chat.creator);
            if (channel) {
                object.put("access_hash", chat.access_hash);
                object.put("gigagroup", chat.gigagroup);
                object.put("left", chat.left);
                if (chat.megagroup) {
                    object.put("megagroup", true);
                } else {
                    object.put("broadcast", true);
                }
                final String username = ChatObject.getPublicUsername(chat);
                if (username != null) {
                    object.put("username", username);
                }
                if (chat.banned_rights != null) {
                    object.put("banned_rights", rightsObject("chatBannedRights", chat.banned_rights));
                }
            } else {
                object.put("participants_count", chat.participants_count);
            }
            if (chat.admin_rights != null) {
                object.put("admin_rights", rightsObject("chatAdminRights", chat.admin_rights));
            }
            if (chat.default_banned_rights != null) {
                object.put("default_banned_rights", rightsObject("chatBannedRights", chat.default_banned_rights));
            }
            return object;
        }
        return null;
    }

    /** The boolean fields of TL_chatAdminRights / TL_chatBannedRights carry the TL names already. */
    private static JSONObject rightsObject(String type, Object rights) throws Exception {
        final JSONObject object = new JSONObject();
        object.put("_", type);
        for (java.lang.reflect.Field field : rights.getClass().getFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            if (field.getType() == boolean.class) {
                object.put(field.getName(), field.getBoolean(rights));
            } else if (field.getName().equals("until_date")) {
                object.put("until_date", field.getInt(rights));
            }
        }
        return object;
    }

    private static String handle(String command, String payload) {
        JSONObject request;
        try {
            request = new JSONObject(payload);
        } catch (Exception e) {
            request = new JSONObject();
        }
        switch (command) {
            case "log":
                FileLog.d("AlkuGramPython " + request.optString("id") + " [" + request.optString("level", "info") + "]: " + request.optString("text"));
                return null;
            case "toast": {
                final String text = request.optString("text");
                AndroidUtilities.runOnUIThread(() -> {
                    try {
                        BulletinFactory.global().createSimpleBulletin(R.raw.info, text).show();
                    } catch (Exception e) {
                        FileLog.e(e);
                    }
                });
                return null;
            }
            case "festive":
            case "ui_particles":
            case "ui_filter":
            case "ui_flow":
                // alkugram_ui.set_festive / set_particles / set_screen_filter / set_flow: drawn natively, owned by the
                // plugin that turned them on (AlkuGramUIEffects).
                AlkuGramUIEffects.handle(command, request.optBoolean("enabled", false), request.optJSONObject("values"), request.isNull("owner") ? null : request.optString("owner", null));
                return null;
            case "ui_options":
                // alkugram_ui.set_options (iOS: interface options a plugin overrides while loaded). Android has no
                // matching overridable settings yet: accepted and ignored, so such plugins still load.
                FileLog.d("AlkuGramPython: ui_options is not supported on Android yet");
                return null;
            case "plugin_unloaded": {
                // The look a plugin turned on goes away with it, even if its on_plugin_unload doesn't undo it (iOS).
                final String id = request.optString("id", "");
                if (!TextUtils.isEmpty(id)) {
                    AlkuGramUIEffects.removeOwner(id);
                    AlkuGramBackground.setPluginRequest(id, null, 0);
                    AlkuGramPluginMusic.removeAll(id);
                }
                return null;
            }
            case "hash": {
                // hashlib: the digest of the bytes, as lowercase hex.
                final JSONArray list = request.optJSONArray("bytes");
                final byte[] bytes = new byte[list == null ? 0 : list.length()];
                for (int i = 0; i < bytes.length; i++) {
                    bytes[i] = (byte) list.optInt(i);
                }
                final String algorithm;
                switch (request.optString("algorithm", "").toLowerCase(java.util.Locale.ROOT)) {
                    case "md5": algorithm = "MD5"; break;
                    case "sha1": algorithm = "SHA-1"; break;
                    case "sha256": algorithm = "SHA-256"; break;
                    case "sha512": algorithm = "SHA-512"; break;
                    default: return "";
                }
                try {
                    final byte[] digest = java.security.MessageDigest.getInstance(algorithm).digest(bytes);
                    final StringBuilder hex = new StringBuilder(digest.length * 2);
                    for (byte b : digest) {
                        hex.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xFF));
                    }
                    return hex.toString();
                } catch (Exception e) {
                    return "";
                }
            }
            case "copy": {
                final String text = request.optString("text");
                AndroidUtilities.runOnUIThread(() -> AndroidUtilities.addToClipboard(text));
                return null;
            }
            case "keep_alive": {
                // alkugram_ui.keep_alive (iOS): keeps the app running in the background while the plugin asks.
                final String owner = request.optString("owner", "");
                if (!TextUtils.isEmpty(owner) && !"null".equals(owner)) {
                    AlkuGramBackground.setPluginRequest(owner, request.optBoolean("enabled", false) ? request.optBoolean("always", false) : null, request.optInt("limit_minutes", 0));
                }
                return null;
            }
            case "keep_reply": {
                final Long peer = AlkuGramTL.integer(request.opt("peer"));
                if (peer != null) {
                    AlkuGramPlugins.setKeepReply(AlkuGramPluginApi.androidDialogId(peer), request.optBoolean("enabled", true));
                }
                return null;
            }
            case "send": {
                final Long peer = AlkuGramTL.integer(request.opt("peer"));
                final String text = request.optString("text");
                final Long reply = AlkuGramTL.integer(request.opt("reply"));
                if (peer == null || TextUtils.isEmpty(text)) {
                    return null;
                }
                AndroidUtilities.runOnUIThread(() -> send(AlkuGramPluginApi.androidDialogId(peer), text, reply == null ? 0 : (int) (long) reply));
                return null;
            }
            case "settings_load":
                return AlkuGramConfig.getPreferences().getString(SETTINGS_PREFIX + request.optString("id"), "{}");
            case "settings_save": {
                final JSONObject values = request.optJSONObject("values");
                if (values != null) {
                    AlkuGramConfig.getPreferences().edit().putString(SETTINGS_PREFIX + request.optString("id"), values.toString()).apply();
                }
                return null;
            }
            case "api": {
                final int token = request.optInt("token");
                final Object body = request.opt("request");
                final String key = "py-" + token;
                AndroidUtilities.runOnUIThread(() -> AlkuGramPluginApi.invoke(UserConfig.selectedAccount, key, body, (result, error) -> {
                    final JSONObject reply = new JSONObject();
                    try {
                        reply.put("token", token);
                        if (error != null) {
                            reply.put("error", error);
                        } else {
                            reply.put("result", result == null ? JSONObject.NULL : result);
                        }
                    } catch (Exception ignore) {
                    }
                    queue.postRunnable(() -> {
                        final Object[] outcome = call("api_result", reply.toString(), 20000);
                        if ((Boolean) outcome[0]) {
                            FileLog.d("AlkuGramPython api_result: " + outcome[1]);
                        }
                    });
                }));
                return null;
            }
            case "tl_info": {
                final JSONObject info = AlkuGramTL.androidClassInfo(request.optString("java"));
                return info == null ? null : info.toString();
            }
            case "peer_info": {
                final JSONObject info;
                try {
                    info = peerInfo(request);
                } catch (Exception e) {
                    return null;
                }
                return info == null ? null : info.toString();
            }
            case "api_cancel": {
                final String key = "py-" + request.optInt("token");
                AndroidUtilities.runOnUIThread(() -> AlkuGramPluginApi.cancel(key));
                return null;
            }
            case "schedule": {
                if (!request.has("token")) {
                    return null;
                }
                final int token = request.optInt("token");
                final int delay = Math.max(0, request.optInt("delay"));
                queue.postRunnable(() -> call("run_scheduled", Integer.toString(token), 20000), delay);
                return null;
            }
            default:
                if (command.startsWith("player.")) {
                    // alkugram_player: the music player API, shared with JavaScript plugins.
                    return AlkuGramPluginMusic.handle(request.isNull("owner") ? "" : request.optString("owner", ""), command, request);
                }
                FileLog.d("AlkuGramPython: unknown command " + command);
                return null;
        }
    }

    /**
     * Runs {@code player_invoke} in the host module, which calls the plugin's own function (a button's on_click, its
     * event listener, a service's search / resolve, a result callback) as that plugin.
     */
    static final AlkuGramPluginMusic.Runtime PLAYER_RUNTIME = (owner, payload, done) -> {
        try {
            payload.put("owner", owner);
        } catch (Exception ignore) {
        }
        final String text = payload.toString();
        queue.postRunnable(() -> {
            Object value = null;
            final Object[] result = call("player_invoke", text, 30000);
            if ((Boolean) result[0]) {
                final String error = String.valueOf(result[1]);
                FileLog.d("AlkuGramPython " + owner + " player: " + error);
                final String[] lines = error.trim().split("\n");
                final JSONObject object = new JSONObject();
                try {
                    object.put("error", lines[lines.length - 1]);
                } catch (Exception ignore) {
                }
                value = object;
            } else {
                value = AlkuGramPlugins.parsePlayerResult((String) result[1]);
            }
            if (done != null) {
                final Object finalValue = value;
                AndroidUtilities.runOnUIThread(() -> done.run(finalValue));
            }
        });
    };

    private static void send(long dialogId, String text, int replyToId) {
        final int account = UserConfig.selectedAccount;
        MessageObject reply = null;
        if (replyToId > 0) {
            final TLRPC.TL_message replyMessage = new TLRPC.TL_message();
            replyMessage.id = replyToId;
            replyMessage.peer_id = MessagesController.getInstance(account).getPeer(dialogId);
            replyMessage.dialog_id = dialogId;
            reply = new MessageObject(account, replyMessage, false, false);
        }
        final SendMessagesHelper.SendMessageParams params = SendMessagesHelper.SendMessageParams.of(text, dialogId);
        params.replyToMsg = reply;
        params.notify = true;
        SendMessagesHelper.getInstance(account).sendMessage(params);
    }

    // endregion

    // region requests

    /** `requests` for plugins: one synchronous call (plugins usually make it from run_on_queue). */
    private static String http(String payload) {
        final JSONObject reply = new JSONObject();
        HttpURLConnection connection = null;
        try {
            final JSONObject request = new JSONObject(payload);
            String url = request.optString("url");
            if (!url.startsWith("https://") && !url.startsWith("http://")) {
                reply.put("error", "only http(s) urls are allowed");
                return reply.toString();
            }
            final JSONObject params = request.optJSONObject("params");
            if (params != null && params.length() > 0) {
                final StringBuilder query = new StringBuilder();
                for (Iterator<String> it = params.keys(); it.hasNext(); ) {
                    final String key = it.next();
                    query.append(query.length() == 0 ? "" : "&").append(URLEncoder.encode(key, "UTF-8")).append('=').append(URLEncoder.encode(String.valueOf(params.opt(key)), "UTF-8"));
                }
                url += (url.contains("?") ? "&" : "?") + query;
            }
            final int timeout = (int) (Math.min(30.0, Math.max(1.0, request.optDouble("timeout", 15.0))) * 1000);
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(timeout);
            connection.setReadTimeout(timeout);
            connection.setRequestMethod(request.optString("method", "GET").toUpperCase());
            final JSONObject headers = request.optJSONObject("headers");
            if (headers != null) {
                for (Iterator<String> it = headers.keys(); it.hasNext(); ) {
                    final String key = it.next();
                    connection.setRequestProperty(key, String.valueOf(headers.opt(key)));
                }
            }
            final Object body = request.opt("body");
            if (body instanceof String) {
                connection.setDoOutput(true);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(((String) body).getBytes(StandardCharsets.UTF_8));
                }
            }
            final int status = connection.getResponseCode();
            final InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String text = "";
            if (stream != null) {
                try (InputStream input = stream) {
                    text = readAll(input);
                }
            }
            final JSONObject responseHeaders = new JSONObject();
            for (Map.Entry<String, List<String>> entry : connection.getHeaderFields().entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && !entry.getValue().isEmpty()) {
                    responseHeaders.put(entry.getKey(), entry.getValue().get(0));
                }
            }
            reply.put("status", status);
            reply.put("text", text);
            reply.put("url", connection.getURL().toString());
            reply.put("headers", responseHeaders);
        } catch (Exception e) {
            try {
                reply.put("error", String.valueOf(e.getMessage()));
            } catch (Exception ignore) {
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
        return reply.toString();
    }

    // endregion

    // region Source preparation

    private static boolean isIdentifier(int c) {
        return c == '_' || Character.isLetterOrDigit(c);
    }

    /**
     * pocketpy reserves `match` as a keyword everywhere, so `re.match(...)` or a variable named `match` would not parse.
     * Plugin sources are rewritten so the identifier becomes `match_` (our `re` defines that name); strings, comments and a
     * real `match … :` statement are left alone (iOS AlkuGramPythonSources.prepare).
     */
    static String prepare(String source) {
        final int[] chars = new int[source.codePointCount(0, source.length())];
        for (int i = 0, offset = 0; offset < source.length(); i++) {
            chars[i] = source.codePointAt(offset);
            offset += Character.charCount(chars[i]);
        }
        final StringBuilder result = new StringBuilder(source.length() + 16);
        int index = 0;
        boolean lineStart = true;
        while (index < chars.length) {
            final int c = chars[index];
            if (c == '#') {
                while (index < chars.length && chars[index] != '\n') {
                    result.appendCodePoint(chars[index]);
                    index++;
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                final boolean triple = index + 2 < chars.length && chars[index + 1] == c && chars[index + 2] == c;
                final int quoteLength = triple ? 3 : 1;
                boolean isRaw = false;
                for (int p = result.length() - 1; p >= 0; p--) {
                    final char previous = result.charAt(p);
                    if ("rRbBuUfF".indexOf(previous) >= 0) {
                        if (previous == 'r' || previous == 'R') {
                            isRaw = true;
                        }
                    } else {
                        break;
                    }
                }
                for (int q = 0; q < quoteLength; q++) {
                    result.appendCodePoint(chars[index]);
                    index++;
                }
                while (index < chars.length) {
                    if (chars[index] == '\\') {
                        result.appendCodePoint(chars[index]);
                        if (index + 1 < chars.length) {
                            result.appendCodePoint(chars[index + 1]);
                        }
                        index += 2;
                        continue;
                    }
                    if (chars[index] == c && (!triple || (index + 2 < chars.length && chars[index + 1] == c && chars[index + 2] == c))) {
                        for (int q = 0; q < quoteLength; q++) {
                            result.appendCodePoint(chars[index]);
                            index++;
                        }
                        break;
                    }
                    if (!triple && chars[index] == '\n') {
                        break;
                    }
                    result.appendCodePoint(chars[index]);
                    index++;
                }
                lineStart = false;
                continue;
            }
            if (isIdentifier(c) && !Character.isDigit(c)) {
                int end = index;
                while (end < chars.length && isIdentifier(chars[end])) {
                    end++;
                }
                final String word = new String(chars, index, end - index);
                final boolean attachedToIdentifier = result.length() > 0 && isIdentifier(result.charAt(result.length() - 1));
                if (word.equals("match") && !attachedToIdentifier) {
                    int next = end;
                    while (next < chars.length && (chars[next] == ' ' || chars[next] == '\t')) {
                        next++;
                    }
                    final boolean isStatement = lineStart && next > end && next < chars.length && "=.([,):".indexOf(chars[next]) < 0;
                    result.append(isStatement ? word : "match_");
                } else {
                    result.append(word);
                }
                index = end;
                lineStart = false;
                continue;
            }
            if (c == '\n') {
                lineStart = true;
            } else if (c != ' ' && c != '\t') {
                lineStart = false;
            }
            result.appendCodePoint(c);
            index++;
        }
        return result.toString();
    }

    // endregion

    // region re

    /**
     * `re` for plugins on java.util.regex. Python counts string positions in code points, Java in UTF-16 units, so every
     * range is converted. Named groups become numbered ones (Java names allow no underscores), so `(?P<name>…)`,
     * `(?P=name)` and `\g<name>` are rewritten to their numbers.
     */
    private static final class PythonRegex {

        static String handle(String payload) {
            final JSONObject reply = new JSONObject();
            try {
                final JSONObject request = new JSONObject(payload);
                final String op = request.optString("op");
                final String string = request.optString("string");
                if (op.equals("escape")) {
                    final StringBuilder escaped = new StringBuilder();
                    for (int i = 0; i < string.length(); i++) {
                        final char c = string.charAt(i);
                        if (!Character.isLetterOrDigit(c) && c != '_') {
                            escaped.append('\\');
                        }
                        escaped.append(c);
                    }
                    reply.put("text", escaped.toString());
                    return reply.toString();
                }
                final String rawPattern = request.optString("pattern");
                final int pyFlags = request.optInt("flags");
                int flags = 0;
                if ((pyFlags & 2) != 0) flags |= Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
                if ((pyFlags & 8) != 0) flags |= Pattern.MULTILINE;
                if ((pyFlags & 16) != 0) flags |= Pattern.DOTALL;
                final HashMap<String, Integer> names = groupNames(rawPattern);
                final Pattern pattern;
                try {
                    pattern = Pattern.compile(javaPattern(rawPattern, names), flags);
                } catch (Exception e) {
                    reply.put("error", "invalid pattern: " + rawPattern);
                    return reply.toString();
                }
                final JSONObject namesJson = new JSONObject();
                for (Map.Entry<String, Integer> entry : names.entrySet()) {
                    namesJson.put(entry.getKey(), entry.getValue());
                }
                final Matcher matcher = pattern.matcher(string);
                switch (op) {
                    case "search":
                    case "match":
                    case "fullmatch": {
                        final boolean found = op.equals("search") ? matcher.find() : op.equals("match") ? matcher.lookingAt() : matcher.matches();
                        reply.put("spans", found ? spans(matcher, string) : JSONObject.NULL);
                        reply.put("names", namesJson);
                        break;
                    }
                    case "findall": {
                        final JSONArray items = new JSONArray();
                        while (matcher.find()) {
                            if (matcher.groupCount() == 0) {
                                items.put(matcher.group());
                            } else if (matcher.groupCount() == 1) {
                                items.put(orNull(matcher.group(1)));
                            } else {
                                final JSONArray groups = new JSONArray();
                                for (int g = 1; g <= matcher.groupCount(); g++) {
                                    groups.put(orNull(matcher.group(g)));
                                }
                                items.put(groups);
                            }
                        }
                        reply.put("items", items);
                        break;
                    }
                    case "finditer": {
                        final JSONArray items = new JSONArray();
                        while (matcher.find()) {
                            items.put(spans(matcher, string));
                        }
                        reply.put("items", items);
                        reply.put("names", namesJson);
                        break;
                    }
                    case "split": {
                        final int maxSplit = request.optInt("extra", 0);
                        final JSONArray items = new JSONArray();
                        int last = 0;
                        int count = 0;
                        while (matcher.find()) {
                            if (maxSplit > 0 && count >= maxSplit) {
                                break;
                            }
                            items.put(string.substring(last, matcher.start()));
                            for (int g = 1; g <= matcher.groupCount(); g++) {
                                items.put(orNull(matcher.group(g)));
                            }
                            last = matcher.end();
                            count++;
                        }
                        items.put(string.substring(last));
                        reply.put("items", items);
                        break;
                    }
                    case "sub": {
                        final JSONObject extra = request.optJSONObject("extra");
                        final int count = extra == null ? 0 : extra.optInt("count", 0);
                        final String template = javaTemplate(extra == null ? "" : extra.optString("repl"), names);
                        final StringBuffer output = new StringBuffer();
                        int replaced = 0;
                        while (matcher.find() && (count <= 0 || replaced < count)) {
                            matcher.appendReplacement(output, template);
                            replaced++;
                        }
                        matcher.appendTail(output);
                        reply.put("text", output.toString());
                        break;
                    }
                    default:
                        reply.put("error", "unsupported re operation " + op);
                        break;
                }
            } catch (Exception e) {
                try {
                    reply.put("error", String.valueOf(e.getMessage()));
                } catch (Exception ignore) {
                }
            }
            return reply.toString();
        }

        private static Object orNull(String value) {
            return value == null ? JSONObject.NULL : value;
        }

        private static JSONArray spans(Matcher matcher, String string) {
            final JSONArray spans = new JSONArray();
            for (int g = 0; g <= matcher.groupCount(); g++) {
                if (matcher.start(g) < 0) {
                    spans.put(JSONObject.NULL);
                } else {
                    final JSONArray span = new JSONArray();
                    span.put(string.codePointCount(0, matcher.start(g)));
                    span.put(string.codePointCount(0, matcher.end(g)));
                    spans.put(span);
                }
            }
            return spans;
        }

        /** Python syntax to Java: named groups become plain ones, (?P=name) a numbered back reference. */
        private static String javaPattern(String raw, HashMap<String, Integer> names) {
            final StringBuilder result = new StringBuilder();
            boolean inClass = false;
            for (int i = 0; i < raw.length(); i++) {
                final char c = raw.charAt(i);
                if (c == '\\' && i + 1 < raw.length()) {
                    result.append(c).append(raw.charAt(i + 1));
                    i++;
                    continue;
                }
                if (inClass) {
                    if (c == ']') {
                        inClass = false;
                    }
                    result.append(c);
                    continue;
                }
                if (c == '[') {
                    inClass = true;
                    result.append(c);
                    continue;
                }
                if (c == '(' && raw.startsWith("(?P<", i)) {
                    final int close = raw.indexOf('>', i + 4);
                    if (close > 0) {
                        result.append('(');
                        i = close;
                        continue;
                    }
                }
                if (c == '(' && raw.startsWith("(?<", i) && !raw.startsWith("(?<=", i) && !raw.startsWith("(?<!", i)) {
                    final int close = raw.indexOf('>', i + 3);
                    if (close > 0) {
                        result.append('(');
                        i = close;
                        continue;
                    }
                }
                if (c == '(' && raw.startsWith("(?P=", i)) {
                    final int close = raw.indexOf(')', i + 4);
                    if (close > 0) {
                        final Integer number = names.get(raw.substring(i + 4, close));
                        if (number != null) {
                            result.append("(?:\\").append(number).append(')');
                            i = close;
                            continue;
                        }
                    }
                }
                result.append(c);
            }
            return result.toString();
        }

        /** Python's \1, \g<1> and \g<name> become $1; a literal $ is escaped for Java. */
        private static String javaTemplate(String repl, HashMap<String, Integer> names) {
            final StringBuilder result = new StringBuilder();
            for (int i = 0; i < repl.length(); i++) {
                final char c = repl.charAt(i);
                if (c == '$') {
                    result.append("\\$");
                } else if (c == '\\' && i + 1 < repl.length()) {
                    final char next = repl.charAt(i + 1);
                    if (Character.isDigit(next)) {
                        result.append('$').append(next);
                        i++;
                    } else if (next == 'g' && i + 2 < repl.length() && repl.charAt(i + 2) == '<' && repl.indexOf('>', i + 3) > 0) {
                        final int close = repl.indexOf('>', i + 3);
                        final String name = repl.substring(i + 3, close);
                        final Integer number = names.get(name);
                        result.append('$').append(number != null ? number.toString() : name);
                        i = close;
                    } else if (next == 'n') {
                        result.append('\n');
                        i++;
                    } else if (next == 't') {
                        result.append('\t');
                        i++;
                    } else {
                        result.append("\\\\");
                    }
                } else if (c == '\\') {
                    result.append("\\\\");
                } else {
                    result.append(c);
                }
            }
            return result.toString();
        }

        /** Named groups and their numbers, counted the way the regex engine numbers capturing groups. */
        private static HashMap<String, Integer> groupNames(String pattern) {
            final HashMap<String, Integer> names = new HashMap<>();
            int group = 0;
            boolean inClass = false;
            for (int i = 0; i < pattern.length(); i++) {
                final char c = pattern.charAt(i);
                if (c == '\\') {
                    i++;
                    continue;
                }
                if (inClass) {
                    if (c == ']') {
                        inClass = false;
                    }
                    continue;
                }
                if (c == '[') {
                    inClass = true;
                } else if (c == '(') {
                    final String rest = pattern.substring(i + 1, Math.min(pattern.length(), i + 5));
                    if (!rest.startsWith("?")) {
                        group++;
                    } else if (rest.startsWith("?P<") || (rest.startsWith("?<") && !rest.startsWith("?<=") && !rest.startsWith("?<!"))) {
                        group++;
                        final int start = i + (rest.startsWith("?P<") ? 4 : 3);
                        final int close = pattern.indexOf('>', start);
                        if (close > 0) {
                            names.put(pattern.substring(start, close), group);
                        }
                    }
                }
            }
            return names;
        }
    }

    // endregion
}
