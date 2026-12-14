/*
 * AlkuGram for Android — per-chat privacy rules (iOS AlkuGramChatRules), stored on this device only:
 * lock with a fingerprint / the screen lock, hide from the chat list, don't mark as read, don't send "typing…".
 * Folders can be locked too. How long an unlock lasts is the "Ask fingerprint again" setting (iOS build 50):
 * every time, 1–60 min, or until the app goes to the background.
 */

package org.telegram.messenger;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import android.content.SharedPreferences;

import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.ui.LaunchActivity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;

public class AlkuGramChatRules {

    /** Opening the chat asks for a fingerprint / the screen lock. */
    public static final int LOCKED = 1;
    /** The chat is removed from the chat list; it's reachable from "Скрытые чаты". */
    public static final int HIDDEN = 1 << 1;
    /** Reading the chat doesn't send read receipts (spy mode for this chat only). */
    public static final int NO_READ = 1 << 2;
    /** "typing…" and other activity isn't sent to this chat. */
    public static final int NO_TYPING = 1 << 3;

    private static final String KEY_CHATS = "alkugram.chatRules";
    private static final String KEY_FOLDERS = "alkugram.lockedFolders";
    private static final String KEY_LOCK_INTERVAL = "alkugram.chatLockInterval";

    /** "Ask fingerprint again" choices (iOS alkuGramLockIntervals): every time, 1/5/15/60 min, until the app closes. */
    public static final int[] LOCK_INTERVALS = { 0, 60, 300, 900, 3600, -1 };

    private static final HashMap<Long, Integer> rules = new HashMap<>();
    private static final HashSet<Integer> lockedFolders = new HashSet<>();
    /** When each chat / folder was unlocked (System.currentTimeMillis()), for this app session. */
    private static final HashMap<Long, Long> unlocked = new HashMap<>();
    private static final HashMap<Integer, Long> unlockedFolders = new HashMap<>();
    private static boolean loaded;
    /** Bumped when a chat is hidden or shown again, so the chat list can rebuild its cached arrays. */
    private static volatile int hiddenVersion;

    private static synchronized void loadIfNeeded() {
        if (loaded) {
            return;
        }
        loaded = true;
        final SharedPreferences prefs = AlkuGramConfig.getPreferences();
        try {
            final JSONObject chats = new JSONObject(prefs.getString(KEY_CHATS, "{}"));
            final Iterator<String> keys = chats.keys();
            while (keys.hasNext()) {
                final String key = keys.next();
                rules.put(Long.parseLong(key), chats.getInt(key));
            }
            final JSONArray folders = new JSONArray(prefs.getString(KEY_FOLDERS, "[]"));
            for (int i = 0; i < folders.length(); i++) {
                lockedFolders.add(folders.getInt(i));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void save() {
        try {
            final JSONObject chats = new JSONObject();
            for (java.util.Map.Entry<Long, Integer> e : rules.entrySet()) {
                chats.put(String.valueOf(e.getKey()), e.getValue());
            }
            final JSONArray folders = new JSONArray();
            for (int id : lockedFolders) {
                folders.put(id);
            }
            AlkuGramConfig.getPreferences().edit().putString(KEY_CHATS, chats.toString()).putString(KEY_FOLDERS, folders.toString()).apply();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public static synchronized int rule(long dialogId) {
        loadIfNeeded();
        final Integer value = rules.get(dialogId);
        return value != null ? value : 0;
    }

    public static boolean has(int rule, long dialogId) {
        return dialogId != 0 && (rule(dialogId) & rule) != 0;
    }

    public static synchronized ArrayList<Long> dialogsWith(int rule) {
        loadIfNeeded();
        final ArrayList<Long> result = new ArrayList<>();
        for (java.util.Map.Entry<Long, Integer> e : rules.entrySet()) {
            if ((e.getValue() & rule) != 0) {
                result.add(e.getKey());
            }
        }
        return result;
    }

    public static synchronized boolean hasHiddenChats() {
        loadIfNeeded();
        for (int value : rules.values()) {
            if ((value & HIDDEN) != 0) {
                return true;
            }
        }
        return false;
    }

    private static int hiddenSetVersion = -1;
    private static java.util.HashSet<Long> hiddenSet;

    /**
     * The hidden chats as a set, or null when there are none: rebuilt only when a chat is hidden or shown, not on
     * every chat list refresh and scroll step.
     */
    public static synchronized java.util.HashSet<Long> hiddenSet() {
        loadIfNeeded();
        if (hiddenSetVersion != hiddenVersion || hiddenSet == null && hiddenSetVersion == -1) {
            final java.util.HashSet<Long> set = new java.util.HashSet<>();
            for (java.util.Map.Entry<Long, Integer> e : rules.entrySet()) {
                if ((e.getValue() & HIDDEN) != 0) set.add(e.getKey());
            }
            hiddenSet = set.isEmpty() ? null : set;
            hiddenSetVersion = hiddenVersion;
        }
        return hiddenSet;
    }

    public static int hiddenVersion() {
        return hiddenVersion;
    }

    public static void set(int rule, boolean enabled, long dialogId) {
        synchronized (AlkuGramChatRules.class) {
            loadIfNeeded();
            int value = rule(dialogId);
            value = enabled ? value | rule : value & ~rule;
            if (value == 0) {
                rules.remove(dialogId);
            } else {
                rules.put(dialogId, value);
            }
            if (rule == HIDDEN) {
                hiddenVersion++;
            }
            save();
        }
        AndroidUtilities.runOnUIThread(() -> {
            // Hidden and locked chats change how the chat list looks (a locked one shows "🔒 Locked chat").
            if (rule == HIDDEN || rule == LOCKED) {
                for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                    if (UserConfig.getInstance(a).isClientActivated()) {
                        NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.dialogsNeedReload);
                    }
                }
            }
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.alkuGramSettingsChanged);
        });
    }

    public static synchronized boolean isFolderLocked(int folderId) {
        loadIfNeeded();
        return lockedFolders.contains(folderId);
    }

    public static void setFolderLocked(int folderId, boolean locked) {
        synchronized (AlkuGramChatRules.class) {
            loadIfNeeded();
            if (locked) {
                lockedFolders.add(folderId);
            } else {
                lockedFolders.remove(folderId);
            }
            save();
        }
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.alkuGramSettingsChanged));
    }

    /**
     * How long an unlock lasts, in seconds: -1 — until the app leaves the foreground, 0 — every time the chat opens.
     * iOS AlkuGramChatRules.lockInterval, same key and default.
     */
    public static int getLockInterval() {
        return AlkuGramConfig.getPreferences().getInt(KEY_LOCK_INTERVAL, -1);
    }

    public static void setLockInterval(int seconds) {
        AlkuGramConfig.getPreferences().edit().putInt(KEY_LOCK_INTERVAL, seconds).apply();
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.alkuGramSettingsChanged));
    }

    public static String lockIntervalTitle(int seconds) {
        if (seconds == 0) {
            return alkuL("Каждый раз", "Every Time", "每次", "في كل مرة");
        } else if (seconds == -1) {
            return alkuL("До сворачивания", "Until App Closes", "直至关闭应用", "حتى إغلاق التطبيق");
        } else if (seconds < 3600) {
            return alkuL((seconds / 60) + " мин", (seconds / 60) + " min", (seconds / 60) + " 分钟", (seconds / 60) + " د");
        }
        return alkuL((seconds / 3600) + " ч", (seconds / 3600) + " h", (seconds / 3600) + " 小时", (seconds / 3600) + " س");
    }

    private static boolean unlockStillValid(Long time) {
        if (time == null) {
            return false;
        }
        final long elapsed = System.currentTimeMillis() - time;
        final int interval = getLockInterval();
        if (interval == -1) {
            return true;
        } else if (interval == 0) {
            // "Every time": a short grace so the screen that was just unlocked can open.
            return elapsed < 3000;
        }
        return elapsed < interval * 1000L;
    }

    public static boolean isUnlocked(long dialogId) {
        final Long time;
        synchronized (AlkuGramChatRules.class) {
            time = unlocked.get(dialogId);
        }
        return unlockStillValid(time);
    }

    public static synchronized void markUnlocked(long dialogId) {
        unlocked.put(dialogId, System.currentTimeMillis());
    }

    public static boolean isFolderUnlocked(int folderId) {
        final Long time;
        synchronized (AlkuGramChatRules.class) {
            time = unlockedFolders.get(folderId);
        }
        return unlockStillValid(time);
    }

    public static synchronized void markFolderUnlocked(int folderId) {
        unlockedFolders.put(folderId, System.currentTimeMillis());
    }

    /** The chat needs unlocking right now. */
    public static boolean needsUnlock(long dialogId) {
        return has(LOCKED, dialogId) && !isUnlocked(dialogId);
    }

    public static boolean folderNeedsUnlock(int folderId) {
        return isFolderLocked(folderId) && !isFolderUnlocked(folderId);
    }

    /** Locked chats and folders lock again once the app leaves the foreground (timed unlocks keep their timer). */
    public static void lockAll() {
        synchronized (AlkuGramChatRules.class) {
            if (unlocked.isEmpty() && unlockedFolders.isEmpty()) {
                return;
            }
            // "Until the app is closed" ends here; "every time" has nothing worth keeping either.
            final int interval = getLockInterval();
            if (interval == -1 || interval == 0) {
                unlocked.clear();
                unlockedFolders.clear();
            }
        }
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.alkuGramSettingsChanged));
    }

    public interface AuthCallback {
        void onResult(boolean success);
    }

    /**
     * Fingerprint / face with the screen lock (PIN, pattern, password) as a fallback. Without any screen lock there is
     * nothing to check against, so it succeeds (as iOS without a passcode). The callback runs on the main thread.
     */
    public static void authenticate(String reason, AuthCallback callback) {
        final LaunchActivity activity = LaunchActivity.instance;
        if (activity == null) {
            callback.onResult(false);
            return;
        }
        final int authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
        if (BiometricManager.from(activity).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            callback.onResult(true);
            return;
        }
        try {
            final BiometricPrompt prompt = new BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                    callback.onResult(true);
                }

                @Override
                public void onAuthenticationError(int errorCode, CharSequence errString) {
                    callback.onResult(false);
                }
            });
            prompt.authenticate(new BiometricPrompt.PromptInfo.Builder()
                .setTitle("AlkuGram")
                .setSubtitle(reason)
                .setAllowedAuthenticators(authenticators)
                .build());
        } catch (Exception e) {
            FileLog.e(e);
            callback.onResult(false);
        }
    }

    // region Edit history view per message (session only)

    private static final HashSet<String> editHistoryToggled = new HashSet<>();

    private static String key(MessageObject message) {
        return message.getDialogId() + ":" + message.getId();
    }

    public static synchronized boolean isEditHistoryToggled(MessageObject message) {
        return editHistoryToggled.contains(key(message));
    }

    public static synchronized void toggleEditHistory(MessageObject message) {
        final String key = key(message);
        if (!editHistoryToggled.remove(key)) {
            editHistoryToggled.add(key);
        }
    }

    /** Smart (word diff) or all versions for this message right now: the side button flips the setting for it. */
    public static boolean isEditHistorySmart(MessageObject message) {
        return AlkuGramConfig.smartEditHistory != isEditHistoryToggled(message);
    }

    // endregion

    public static String lockReason() {
        return alkuL("Открыть защищённый чат", "Open a locked chat", "打开受保护的聊天", "فتح دردشة مقفولة");
    }
}
