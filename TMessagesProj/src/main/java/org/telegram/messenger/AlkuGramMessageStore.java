/*
 * AlkuGram for Android — messages deleted by the other side are kept locally, and every edit keeps the previous text.
 * Mirrors iOS RetainedDeletedMessageAttribute / EditHistoryMessageAttribute (AccountStateManagementUtils.swift).
 */

package org.telegram.messenger;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import androidx.collection.LongSparseArray;

import org.json.JSONArray;
import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLiteDatabase;
import org.telegram.SQLite.SQLitePreparedStatement;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Two local-only tables in the account database: {@code alku_deleted} (messages the server deleted but we keep) and
 * {@code alku_edits} (previous texts of edited messages, at most {@link #MAX_STORED_VERSIONS}). Both are mirrored in
 * memory so message layout can read them from any thread.
 */
public class AlkuGramMessageStore {

    /** Same cap as iOS EditHistoryMessageAttribute.maxStoredVersions: bots editing every few seconds must not grow the DB. */
    public static final int MAX_STORED_VERSIONS = 10;

    private static final AlkuGramMessageStore[] instances = new AlkuGramMessageStore[UserConfig.MAX_ACCOUNT_COUNT];

    public static AlkuGramMessageStore getInstance(int account) {
        AlkuGramMessageStore store = instances[account];
        if (store == null) {
            synchronized (AlkuGramMessageStore.class) {
                store = instances[account];
                if (store == null) {
                    instances[account] = store = new AlkuGramMessageStore(account);
                }
            }
        }
        return store;
    }

    private final int currentAccount;
    private final ConcurrentHashMap<Long, Set<Integer>> deleted = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Map<Integer, List<String>>> edits = new ConcurrentHashMap<>();
    /** Our forwards: dialog → message id → {source dialog id, source message id}. */
    private final ConcurrentHashMap<Long, Map<Integer, long[]>> forwards = new ConcurrentHashMap<>();
    /** Forwards still being sent: temporary (local) message id → source. */
    private final ConcurrentHashMap<Integer, long[]> pendingForwards = new ConcurrentHashMap<>();

    private AlkuGramMessageStore(int account) {
        currentAccount = account;
        MessagesStorage.getInstance(account).getStorageQueue().postRunnable(this::load);
    }

    // region Queries (any thread)

    public boolean isDeleted(long dialogId, int messageId) {
        Set<Integer> ids = deleted.get(dialogId);
        return ids != null && ids.contains(messageId);
    }

    public boolean isDeleted(MessageObject messageObject) {
        return messageObject != null && messageObject.messageOwner != null && messageObject.getId() > 0 && isDeleted(messageObject.getDialogId(), messageObject.getId());
    }

    /** Previous texts, oldest first; empty when the message was never edited (or not tracked). */
    public List<String> getEditHistory(long dialogId, int messageId) {
        Map<Integer, List<String>> byDialog = edits.get(dialogId);
        if (byDialog == null) {
            return Collections.emptyList();
        }
        List<String> texts = byDialog.get(messageId);
        return texts == null ? Collections.emptyList() : texts;
    }

    /** {source dialog id, source message id} of our forward, or null. Mirrors iOS AlkuGramForwardSourceMessageAttribute. */
    public long[] getForwardSource(long dialogId, int messageId) {
        Map<Integer, long[]> byDialog = forwards.get(dialogId);
        return byDialog == null ? null : byDialog.get(messageId);
    }

    public boolean hasForwardSource(MessageObject messageObject) {
        return messageObject != null && messageObject.messageOwner != null && messageObject.getId() > 0 && getForwardSource(messageObject.getDialogId(), messageObject.getId()) != null;
    }

    /** A forward was created with a temporary id; remember where it came from until the server assigns the real id. */
    public void noteForward(int tempId, long sourceDialogId, int sourceMessageId) {
        if (sourceMessageId > 0 && sourceDialogId != 0) {
            pendingForwards.put(tempId, new long[] { sourceDialogId, sourceMessageId });
        }
    }

    public void commitForward(long dialogId, int tempId, int newId) {
        long[] source = pendingForwards.remove(tempId);
        if (source == null || newId <= 0 || source[0] == dialogId) {
            return;
        }
        putForward(dialogId, newId, source);
        MessagesStorage.getInstance(currentAccount).getStorageQueue().postRunnable(() -> {
            try {
                SQLiteDatabase database = MessagesStorage.getInstance(currentAccount).getDatabase();
                if (database == null) {
                    return;
                }
                ensureTables(database);
                SQLitePreparedStatement state = database.executeFast("REPLACE INTO alku_fwd VALUES(?, ?, ?, ?)");
                state.requery();
                state.bindLong(1, dialogId);
                state.bindInteger(2, newId);
                state.bindLong(3, source[0]);
                state.bindInteger(4, (int) source[1]);
                state.step();
                state.dispose();
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
    }

    // endregion

    // region Display helpers

    /** Marks the appended edit history so it can be stripped again (re-layout, copy). */
    public static class HistorySpan {
    }

    /** Smart edit history: a removed fragment inserted into the current text (deleted again by {@link #stripEditHistory}). */
    public static class SmartRemovedSpan {
    }

    /** Smart edit history: highlights a fragment that the latest edit added. */
    public static class SmartInsertedSpan extends ForegroundColorSpan {
        /** The link color key, read again when drawn so a theme switch recolors messages laid out before it. */
        private final int colorKey;

        public SmartInsertedSpan(int color, int colorKey) {
            super(color);
            this.colorKey = colorKey;
        }

        @Override
        public void updateDrawState(android.text.TextPaint textPaint) {
            textPaint.setColor(Theme.getColor(colorKey));
            // iOS 328: in the black-and-white theme the accent is gray like the text, so added words are underlined too.
            if (AlkuGramMonochrome.isEnabled()) {
                textPaint.setUnderlineText(true);
            }
        }
    }

    /**
     * Appends earlier versions of an edited text message below the current text, newest first, smaller, dimmed and
     * struck through — like the iOS text bubble. Idempotent: an already appended history is replaced.
     */
    public static CharSequence applyEditHistory(MessageObject messageObject, CharSequence text) {
        CharSequence base = stripEditHistory(text);
        if (messageObject == null || messageObject.messageOwner == null || !AlkuGramConfig.showEditHistory || messageObject.getId() <= 0) {
            return base;
        }
        List<String> history = getInstance(messageObject.currentAccount).getEditHistory(messageObject.getDialogId(), messageObject.getId());
        if (history.isEmpty() || !AlkuGramConfig.trackBotMessages && isBotMessage(messageObject.currentAccount, messageObject.messageOwner)) {
            return base;
        }
        int color = Theme.getColor(messageObject.isOutOwner() ? Theme.key_chat_outTimeText : Theme.key_chat_inTimeText);
        // Smart mode: only the latest edit, as a word diff inside the current text (iOS smartEditHistory).
        if (AlkuGramChatRules.isEditHistorySmart(messageObject) && messageObject.messageOwner.message != null && base.toString().equals(messageObject.messageOwner.message)) {
            AlkuGramWordDiff diff = AlkuGramWordDiff.compute(history.get(history.size() - 1), messageObject.messageOwner.message);
            if (diff != null) {
                SpannableStringBuilder smart = new SpannableStringBuilder(base);
                int accentKey = messageObject.isOutOwner() ? Theme.key_chat_messageLinkOut : Theme.key_chat_messageLinkIn;
                int accent = Theme.getColor(accentKey);
                for (int[] range : diff.inserted) {
                    if (range[0] >= 0 && range[0] + range[1] <= smart.length()) {
                        smart.setSpan(new SmartInsertedSpan(accent, accentKey), range[0], range[0] + range[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
                // Insert from the end so earlier offsets stay valid.
                for (int i = diff.removed.size() - 1; i >= 0; i--) {
                    AlkuGramWordDiff.Removal removal = diff.removed.get(i);
                    int location = Math.min(Math.max(0, removal.location), smart.length());
                    StringBuilder piece = new StringBuilder(removal.text);
                    // Keep plain spaces between the removed words and the text around them.
                    if (location < smart.length() && !Character.isWhitespace(smart.charAt(location))) {
                        piece.append(' ');
                    }
                    if (location > 0 && !Character.isWhitespace(smart.charAt(location - 1))) {
                        piece.insert(0, ' ');
                    }
                    smart.insert(location, piece);
                    int end = location + piece.length();
                    smart.setSpan(new SmartRemovedSpan(), location, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    smart.setSpan(new StrikethroughSpan(), location, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    smart.setSpan(new ForegroundColorSpan(color), location, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                return smart;
            }
        }
        SpannableStringBuilder builder = new SpannableStringBuilder(base);
        int start = builder.length();
        for (int i = history.size() - 1; i >= 0; i--) {
            builder.append('\n');
            int textStart = builder.length();
            builder.append(history.get(i));
            builder.setSpan(new StrikethroughSpan(), textStart, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        builder.setSpan(new RelativeSizeSpan(0.88f), start, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        builder.setSpan(new ForegroundColorSpan(color), start, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        builder.setSpan(new HistorySpan(), start, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return builder;
    }

    /** The clock side button of an edited message (iOS build 48): shown while there is an edit history to switch. */
    public static boolean hasEditHistoryButton(MessageObject messageObject) {
        if (messageObject == null || messageObject.messageOwner == null || !AlkuGramConfig.showEditHistory || messageObject.getId() <= 0) {
            return false;
        }
        if (getInstance(messageObject.currentAccount).getEditHistory(messageObject.getDialogId(), messageObject.getId()).isEmpty()) {
            return false;
        }
        return AlkuGramConfig.trackBotMessages || !isBotMessage(messageObject.currentAccount, messageObject.messageOwner);
    }

    public static CharSequence stripEditHistory(CharSequence text) {
        if (text instanceof Spanned) {
            Spanned smartSpanned = (Spanned) text;
            SmartRemovedSpan[] removedSpans = smartSpanned.getSpans(0, smartSpanned.length(), SmartRemovedSpan.class);
            SmartInsertedSpan[] insertedSpans = smartSpanned.getSpans(0, smartSpanned.length(), SmartInsertedSpan.class);
            if (removedSpans.length > 0 || insertedSpans.length > 0) {
                SpannableStringBuilder clean = new SpannableStringBuilder(text);
                for (SmartInsertedSpan span : clean.getSpans(0, clean.length(), SmartInsertedSpan.class)) {
                    clean.removeSpan(span);
                }
                SmartRemovedSpan[] spans = clean.getSpans(0, clean.length(), SmartRemovedSpan.class);
                java.util.Arrays.sort(spans, (x, y) -> Integer.compare(clean.getSpanStart(y), clean.getSpanStart(x)));
                for (SmartRemovedSpan span : spans) {
                    int start = clean.getSpanStart(span), end = clean.getSpanEnd(span);
                    clean.removeSpan(span);
                    if (start >= 0 && end > start) {
                        clean.delete(start, end);
                    }
                }
                return clean;
            }
        }
        if (text instanceof Spanned) {
            Spanned spanned = (Spanned) text;
            HistorySpan[] spans = spanned.getSpans(0, spanned.length(), HistorySpan.class);
            if (spans != null && spans.length > 0) {
                int start = spanned.length();
                for (HistorySpan span : spans) {
                    start = Math.min(start, spanned.getSpanStart(span));
                }
                if (start >= 0 && start <= spanned.length()) {
                    return spanned.subSequence(0, start);
                }
            }
        }
        return text;
    }

    // endregion

    // region Updates

    /**
     * Called by MessagesController before the deletion is stored or shown. Runs first on the storage queue and removes,
     * in place, the ids we keep, so the stock code that runs after it (also queued) neither deletes nor hides them.
     * Key 0 holds private chats and basic groups (global ids), other keys are channel dialog ids.
     */
    public void filterServerDeletions(LongSparseArray<ArrayList<Integer>> deletedMessages) {
        if (deletedMessages == null || deletedMessages.size() == 0) {
            return;
        }
        MessagesStorage.getInstance(currentAccount).getStorageQueue().postRunnable(() -> {
            try {
                SQLiteDatabase database = MessagesStorage.getInstance(currentAccount).getDatabase();
                if (database == null) {
                    return;
                }
                ensureTables(database);
                long selfId = UserConfig.getInstance(currentAccount).getClientUserId();
                ArrayList<TLRPC.Message> retained = new ArrayList<>();
                for (int a = 0; a < deletedMessages.size(); a++) {
                    long key = deletedMessages.keyAt(a);
                    ArrayList<Integer> ids = deletedMessages.valueAt(a);
                    if (ids == null || ids.isEmpty()) {
                        continue;
                    }
                    String where = key == 0
                        ? "mid IN (" + TextUtils.join(",", ids) + ") AND is_channel = 0"
                        : "uid = " + key + " AND mid IN (" + TextUtils.join(",", ids) + ")";
                    SQLiteCursor cursor = database.queryFinalized("SELECT uid, data FROM messages_v2 WHERE " + where);
                    while (cursor.next()) {
                        long uid = cursor.longValue(0);
                        NativeByteBuffer data = cursor.byteBufferValue(1);
                        if (data == null) {
                            continue;
                        }
                        TLRPC.Message message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                        if (message != null) {
                            message.readAttachPath(data, selfId);
                        }
                        data.reuse();
                        if (message == null || message.id <= 0 || message instanceof TLRPC.TL_messageEmpty) {
                            continue;
                        }
                        if (!AlkuGramConfig.trackBotMessages && isBotMessage(currentAccount, message)) {
                            continue;
                        }
                        message.dialog_id = uid;
                        retained.add(message);
                        ids.remove(Integer.valueOf(message.id));
                    }
                    cursor.dispose();
                }
                if (retained.isEmpty()) {
                    return;
                }
                database.beginTransaction();
                SQLitePreparedStatement state = database.executeFast("REPLACE INTO alku_deleted VALUES(?, ?, ?)");
                int now = ConnectionsManager.getInstance(currentAccount).getCurrentTime();
                for (TLRPC.Message message : retained) {
                    state.requery();
                    state.bindLong(1, message.dialog_id);
                    state.bindInteger(2, message.id);
                    state.bindInteger(3, now);
                    state.step();
                    markDeleted(message.dialog_id, message.id);
                }
                state.dispose();
                // AlkuGram (iOS 159): a kept deleted message stops counting as an unread mention, reaction or poll
                // vote, exactly as a real deletion would. The server has already dropped it from its counters; leaving
                // the flags let seeing the kept message decrement the local counter a second time.
                for (TLRPC.Message message : retained) {
                    final String where = "message_id = " + message.id + " AND dialog_id = " + message.dialog_id;
                    database.executeFast("DELETE FROM reaction_mentions WHERE " + where).stepThis().dispose();
                    database.executeFast("DELETE FROM reaction_mentions_topics WHERE " + where).stepThis().dispose();
                    database.executeFast("DELETE FROM poll_votes_mentions WHERE " + where).stepThis().dispose();
                    database.executeFast("DELETE FROM poll_votes_mentions_topics WHERE " + where).stepThis().dispose();
                    database.executeFast("UPDATE messages_v2 SET mention = 0 WHERE mid = " + message.id + " AND uid = " + message.dialog_id).stepThis().dispose();
                }
                database.commitTransaction();
                refreshOnUi(retained);
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
    }

    /**
     * Called by MessagesController right before an edited message is stored. Reads the stored (previous) version and
     * keeps its text, then redraws the message with the history.
     */
    public void recordEdits(long dialogId, ArrayList<MessageObject> messageObjects) {
        if (messageObjects == null || messageObjects.isEmpty()) {
            return;
        }
        ArrayList<TLRPC.Message> updated = new ArrayList<>(messageObjects.size());
        for (MessageObject obj : messageObjects) {
            if (obj != null && obj.messageOwner != null && obj.getId() > 0) {
                updated.add(obj.messageOwner);
            }
        }
        if (updated.isEmpty()) {
            return;
        }
        MessagesStorage.getInstance(currentAccount).getStorageQueue().postRunnable(() -> {
            try {
                SQLiteDatabase database = MessagesStorage.getInstance(currentAccount).getDatabase();
                if (database == null) {
                    return;
                }
                ensureTables(database);
                long selfId = UserConfig.getInstance(currentAccount).getClientUserId();
                ArrayList<TLRPC.Message> changed = new ArrayList<>();
                for (TLRPC.Message message : updated) {
                    String previousText = null;
                    TLRPC.Message previous = null;
                    SQLiteCursor cursor = database.queryFinalized("SELECT data FROM messages_v2 WHERE uid = " + dialogId + " AND mid = " + message.id);
                    if (cursor.next()) {
                        NativeByteBuffer data = cursor.byteBufferValue(0);
                        if (data != null) {
                            previous = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                            if (previous != null) {
                                previous.readAttachPath(data, selfId);
                                previousText = previous.message;
                            }
                            data.reuse();
                        }
                    }
                    cursor.dispose();
                    String newText = message.message == null ? "" : message.message;
                    if (TextUtils.isEmpty(previousText) || previousText.equals(newText)) {
                        continue;
                    }
                    if (!AlkuGramConfig.trackBotMessages && isBotMessage(currentAccount, previous)) {
                        continue;
                    }
                    ArrayList<String> history = new ArrayList<>(getEditHistory(dialogId, message.id));
                    history.add(previousText);
                    while (history.size() > MAX_STORED_VERSIONS) {
                        history.remove(0);
                    }
                    SQLitePreparedStatement state = database.executeFast("REPLACE INTO alku_edits VALUES(?, ?, ?)");
                    state.requery();
                    state.bindLong(1, dialogId);
                    state.bindInteger(2, message.id);
                    state.bindString(3, new JSONArray(history).toString());
                    state.step();
                    state.dispose();
                    putEdits(dialogId, message.id, history);
                    changed.add(message);
                }
                refreshOnUi(changed);
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
    }

    /**
     * Incoming message in a normal (not secret) chat. Outgoing messages and secret chats stay on Telegram's own path.
     */
    public static boolean isIncomingCloud(TLRPC.Message message) {
        if (message == null || message.out || message instanceof TLRPC.TL_message_secret) {
            return false;
        }
        long dialogId = message.dialog_id != 0 ? message.dialog_id : MessageObject.getDialogId(message);
        return !DialogObject.isEncryptedDialog(dialogId);
    }

    /** Server copy of a viewed one-time photo or file: the attachment was replaced with an empty placeholder. */
    public static boolean isExpiredPlaceholder(TLRPC.Message message) {
        TLRPC.MessageMedia media = message == null ? null : message.media;
        if (media instanceof TLRPC.TL_messageMediaPhoto) {
            return media.photo == null || media.photo instanceof TLRPC.TL_photoEmpty;
        }
        if (media instanceof TLRPC.TL_messageMediaDocument) {
            return media.document == null || media.document instanceof TLRPC.TL_documentEmpty;
        }
        return false;
    }

    /** A real file is still attached: photo, video, round video, voice, audio, document or sticker. */
    public static boolean hasRealMedia(TLRPC.Message message) {
        TLRPC.MessageMedia media = message == null ? null : message.media;
        if (media instanceof TLRPC.TL_messageMediaPhoto) {
            return media.photo instanceof TLRPC.TL_photo && !(media.photo instanceof TLRPC.TL_photoEmpty);
        }
        if (media instanceof TLRPC.TL_messageMediaDocument) {
            return media.document instanceof TLRPC.TL_document && !(media.document instanceof TLRPC.TL_documentEmpty);
        }
        return false;
    }

    public static boolean hasSelfDestructTimer(TLRPC.Message message) {
        return message != null && (message.ttl > 0 || message.destroyTime != 0 || message.destroyTimeMillis != 0
            || (message.media != null && message.media.ttl_seconds != 0));
    }

    /** Drops view-once and self-destruct timers so this client no longer expires the message. */
    public static void clearSelfDestruct(TLRPC.Message message) {
        if (message == null) {
            return;
        }
        message.ttl = 0;
        message.destroyTime = 0;
        message.destroyTimeMillis = 0;
        message.ttl_period = 0;
        message.flags &= ~(1 << 25);
        if (message.media != null) {
            message.media.ttl_seconds = 0;
            message.media.flags &= ~4;
            message.flags |= 512;
        }
    }

    /**
     * One-time media is downloaded encrypted ("name.enc" plus "name.enc.key" in the internal cache). Once its timer is
     * cleared the app looks for an ordinary file, so the downloaded copy is decrypted next to it and kept in attachPath.
     * Call before {@link #clearSelfDestruct}: the encrypted path depends on the timer. Storage queue or any background thread.
     */
    /** A plain copy of kept one-time media (view-once or short-timer), written by {@link #exportPlainCopy}. */
    public static boolean isKeptOneTimeFile(String name) {
        return name != null && name.endsWith(".alku");
    }

    /** All kept one-time media files of the media folders. */
    public static java.util.ArrayList<java.io.File> keptOneTimeFiles() {
        final java.util.ArrayList<java.io.File> result = new java.util.ArrayList<>();
        final int[] types = {FileLoader.MEDIA_DIR_IMAGE, FileLoader.MEDIA_DIR_VIDEO, FileLoader.MEDIA_DIR_DOCUMENT, FileLoader.MEDIA_DIR_AUDIO, FileLoader.MEDIA_DIR_CACHE};
        final java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (int type : types) {
            final java.io.File dir = FileLoader.checkDirectory(type);
            if (dir == null || !seen.add(dir.getAbsolutePath())) continue;
            collectKept(dir, result, 0);
        }
        return result;
    }

    private static void collectKept(java.io.File dir, java.util.ArrayList<java.io.File> out, int depth) {
        final java.io.File[] files = dir.listFiles();
        if (files == null || depth > 3) return;
        for (java.io.File file : files) {
            if (file.isDirectory()) {
                collectKept(file, out, depth + 1);
            } else if (isKeptOneTimeFile(file.getName())) {
                out.add(file);
            }
        }
    }

    public static void exportPlainCopy(int account, TLRPC.Message message) {
        if (message == null || message.media == null || !MessageObject.shouldEncryptPhotoOrVideo(account, message)) {
            return;
        }
        try {
            if (!android.text.TextUtils.isEmpty(message.attachPath) && new java.io.File(message.attachPath).exists()) {
                return;
            }
            final java.io.File path = FileLoader.getInstance(account).getPathToMessage(message);
            if (path == null) {
                return;
            }
            if (path.exists() && path.length() > 0) {
                message.attachPath = path.getAbsolutePath();
                return;
            }
            final java.io.File encrypted = new java.io.File(path.getAbsolutePath() + ".enc");
            final java.io.File key = new java.io.File(FileLoader.getInternalCacheDir(), path.getName() + ".enc.key");
            if (!encrypted.exists() || !key.exists()) {
                return;
            }
            final java.io.File plain = new java.io.File(path.getAbsolutePath() + ".alku");
            try (org.telegram.messenger.secretmedia.EncryptedFileInputStream in = new org.telegram.messenger.secretmedia.EncryptedFileInputStream(encrypted, key);
                 java.io.FileOutputStream out = new java.io.FileOutputStream(plain)) {
                final byte[] buffer = new byte[64 * 1024];
                long left = encrypted.length();
                while (left > 0) {
                    final int chunk = (int) Math.min(buffer.length, left);
                    final int read = in.read(buffer, 0, chunk);
                    if (read <= 0) {
                        break;
                    }
                    out.write(buffer, 0, read);
                    left -= read;
                }
            }
            if (plain.renameTo(path)) {
                message.attachPath = path.getAbsolutePath();
            } else {
                message.attachPath = plain.getAbsolutePath();
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** Incoming view-once and self-destructing messages become ordinary messages on this client. */
    public static void disarmIncoming(TLRPC.Message message) {
        if (isIncomingCloud(message) && hasSelfDestructTimer(message)) {
            clearSelfDestruct(message);
        }
    }

    /**
     * Called on the storage queue before a server message is written. Incoming one-time and self-destructing messages
     * keep the local file when the server sends only an expired placeholder, keep the pinned flag already stored on
     * the message, and lose their local timers. Outgoing and secret messages are left untouched.
     */
    public static void retainIncomingOnStore(SQLiteDatabase database, TLRPC.Message message, long selfId) {
        if (!isIncomingCloud(message) || database == null) {
            return;
        }
        long dialogId = message.dialog_id != 0 ? message.dialog_id : MessageObject.getDialogId(message);
        message.dialog_id = dialogId;
        boolean timed = hasSelfDestructTimer(message);
        boolean restored = false;
        try {
            SQLiteCursor cursor = database.queryFinalized("SELECT data FROM messages_v2 WHERE uid = " + dialogId + " AND mid = " + message.id);
            TLRPC.Message local = null;
            if (cursor.next()) {
                NativeByteBuffer data = cursor.byteBufferValue(0);
                if (data != null) {
                    local = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                    if (local != null) {
                        local.readAttachPath(data, selfId);
                        local.dialog_id = dialogId;
                    }
                    data.reuse();
                }
            }
            cursor.dispose();
            if (local != null) {
                timed = timed || hasSelfDestructTimer(local);
                if (local.pinned) {
                    message.pinned = true;
                }
                if (isExpiredPlaceholder(message) && hasRealMedia(local)) {
                    message.media = local.media;
                    if (!TextUtils.isEmpty(local.attachPath)) {
                        message.attachPath = local.attachPath;
                    }
                    if (TextUtils.isEmpty(message.message) && !TextUtils.isEmpty(local.message)) {
                        message.message = local.message;
                        if (local.entities != null && !local.entities.isEmpty()) {
                            message.entities = local.entities;
                            message.flags |= 128;
                        }
                    }
                    restored = true;
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        if (timed || restored) {
            clearSelfDestruct(message);
        }
    }

    /**
     * Rewrites gallery rows for a message we kept. The pinned flag is taken from the message itself, which was copied
     * from the previously stored copy, so recalculating photo/video/file tags does not drop it.
     */
    public static void retagKeptMedia(SQLiteDatabase database, int account, TLRPC.Message message, long dialogId) throws Exception {
        database.executeFast("DELETE FROM media_v4 WHERE mid = " + message.id + " AND uid = " + dialogId).stepThis().dispose();
        database.executeFast("DELETE FROM media_topics WHERE mid = " + message.id + " AND uid = " + dialogId).stepThis().dispose();
        database.executeFast("DELETE FROM enc_tasks_v4 WHERE mid = " + message.id + " AND uid = " + dialogId).stepThis().dispose();
        if (!MediaDataController.canAddMessageToMedia(message)) {
            return;
        }
        int type = MediaDataController.getMediaType(message);
        if (type < 0) {
            return;
        }
        MessageObject.normalizeFlags(message);
        NativeByteBuffer data = new NativeByteBuffer(message.getObjectSize());
        message.serializeToStream(data);
        SQLitePreparedStatement state = database.executeFast("REPLACE INTO media_v4 VALUES(?, ?, ?, ?, ?)");
        state.requery();
        state.bindInteger(1, message.id);
        state.bindLong(2, dialogId);
        state.bindInteger(3, message.date);
        state.bindInteger(4, type);
        state.bindByteBuffer(5, data);
        state.step();
        state.dispose();
        long topicId = MessageObject.getTopicId(account, message, MessagesStorage.getInstance(account).getForumTypeFlags(dialogId));
        if (topicId != 0) {
            SQLitePreparedStatement topics = database.executeFast("REPLACE INTO media_topics VALUES(?, ?, ?, ?, ?, ?)");
            topics.requery();
            topics.bindInteger(1, message.id);
            topics.bindLong(2, dialogId);
            topics.bindLong(3, topicId);
            topics.bindInteger(4, message.date);
            topics.bindInteger(5, type);
            topics.bindByteBuffer(6, data);
            topics.step();
            topics.dispose();
        }
        data.reuse();
    }

    /**
     * Self-destruct timers fired (iOS ManagedAutoremoveMessageOperations): incoming messages in normal chats are kept —
     * their timers are dropped so view-once and timed media become normal, re-openable media, and messages that would
     * have been deleted get the 🗑 mark. Secret chats and outgoing ids stay in {@code task} / {@code taskMedia};
     * {@code then} runs the stock processing for them on the UI thread.
     */
    public void keepExpiringIncoming(LongSparseArray<ArrayList<Integer>> task, LongSparseArray<ArrayList<Integer>> taskMedia, Runnable then) {
        MessagesStorage.getInstance(currentAccount).getStorageQueue().postRunnable(() -> {
            ArrayList<TLRPC.Message> changed = new ArrayList<>();
            try {
                SQLiteDatabase database = MessagesStorage.getInstance(currentAccount).getDatabase();
                if (database != null) {
                    ensureTables(database);
                    keepExpiring(database, task, true, changed);
                    keepExpiring(database, taskMedia, false, changed);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            refreshOnUi(changed);
            AndroidUtilities.runOnUIThread(then);
        });
    }

    private void keepExpiring(SQLiteDatabase database, LongSparseArray<ArrayList<Integer>> task, boolean wholeMessage, ArrayList<TLRPC.Message> changed) throws Exception {
        if (task == null) {
            return;
        }
        long selfId = UserConfig.getInstance(currentAccount).getClientUserId();
        for (int a = 0; a < task.size(); a++) {
            long dialogId = task.keyAt(a);
            ArrayList<Integer> ids = task.valueAt(a);
            if (ids == null || ids.isEmpty()) {
                continue;
            }
            SQLiteCursor cursor = database.queryFinalized("SELECT mid, data FROM messages_v2 WHERE uid = " + dialogId + " AND out = 0 AND mid IN (" + TextUtils.join(",", ids) + ")");
            ArrayList<TLRPC.Message> incoming = new ArrayList<>();
            while (cursor.next()) {
                int mid = cursor.intValue(0);
                NativeByteBuffer data = cursor.byteBufferValue(1);
                if (data == null) {
                    continue;
                }
                TLRPC.Message message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                if (message != null) {
                    message.readAttachPath(data, selfId);
                    message.id = mid;
                }
                data.reuse();
                if (message != null) {
                    message.dialog_id = dialogId;
                    if (isIncomingCloud(message)) {
                        incoming.add(message);
                    }
                }
            }
            cursor.dispose();
            if (incoming.isEmpty()) {
                continue;
            }
            database.beginTransaction();
            SQLitePreparedStatement update = database.executeFast("UPDATE messages_v2 SET data = ?, ttl = 0 WHERE mid = ? AND uid = ?");
            SQLitePreparedStatement updateTopics = database.executeFast("UPDATE messages_topics SET data = ?, ttl = 0 WHERE mid = ? AND uid = ?");
            SQLitePreparedStatement mark = database.executeFast("REPLACE INTO alku_deleted VALUES(?, ?, ?)");
            int now = ConnectionsManager.getInstance(currentAccount).getCurrentTime();
            for (TLRPC.Message message : incoming) {
                message.ttl = 0;
                message.destroyTime = 0;
                message.destroyTimeMillis = 0;
                message.ttl_period = 0;
                message.flags &= ~(1 << 25);
                if (message.media != null) {
                    message.media.ttl_seconds = 0;
                    message.media.flags &= ~4;
                }
                NativeByteBuffer data = new NativeByteBuffer(message.getObjectSize());
                message.serializeToStream(data);
                for (SQLitePreparedStatement state : new SQLitePreparedStatement[] { update, updateTopics }) {
                    state.requery();
                    state.bindByteBuffer(1, data);
                    state.bindInteger(2, message.id);
                    state.bindLong(3, dialogId);
                    state.step();
                }
                data.reuse();
                if (wholeMessage) {
                    mark.requery();
                    mark.bindLong(1, dialogId);
                    mark.bindInteger(2, message.id);
                    mark.bindInteger(3, now);
                    mark.step();
                    markDeleted(dialogId, message.id);
                }
                retagKeptMedia(database, currentAccount, message, dialogId);
                ids.remove(Integer.valueOf(message.id));
                changed.add(message);
            }
            update.dispose();
            updateTopics.dispose();
            mark.dispose();
            database.commitTransaction();
        }
    }

    // endregion

    // region Internals

    private static void ensureTables(SQLiteDatabase database) throws Exception {
        database.executeFast("CREATE TABLE IF NOT EXISTS alku_deleted(uid INTEGER, mid INTEGER, date INTEGER, PRIMARY KEY(uid, mid))").stepThis().dispose();
        database.executeFast("CREATE TABLE IF NOT EXISTS alku_edits(uid INTEGER, mid INTEGER, texts TEXT, PRIMARY KEY(uid, mid))").stepThis().dispose();
        database.executeFast("CREATE TABLE IF NOT EXISTS alku_fwd(uid INTEGER, mid INTEGER, src_uid INTEGER, src_mid INTEGER, PRIMARY KEY(uid, mid))").stepThis().dispose();
    }

    private void load() {
        try {
            SQLiteDatabase database = MessagesStorage.getInstance(currentAccount).getDatabase();
            if (database == null) {
                return;
            }
            ensureTables(database);
            SQLiteCursor cursor = database.queryFinalized("SELECT uid, mid FROM alku_deleted");
            while (cursor.next()) {
                markDeleted(cursor.longValue(0), cursor.intValue(1));
            }
            cursor.dispose();
            cursor = database.queryFinalized("SELECT uid, mid, texts FROM alku_edits");
            while (cursor.next()) {
                JSONArray array = new JSONArray(cursor.stringValue(2));
                ArrayList<String> texts = new ArrayList<>(array.length());
                for (int i = 0; i < array.length(); i++) {
                    texts.add(array.getString(i));
                }
                putEdits(cursor.longValue(0), cursor.intValue(1), texts);
            }
            cursor.dispose();
            cursor = database.queryFinalized("SELECT uid, mid, src_uid, src_mid FROM alku_fwd");
            while (cursor.next()) {
                putForward(cursor.longValue(0), cursor.intValue(1), new long[] { cursor.longValue(2), cursor.intValue(3) });
            }
            cursor.dispose();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private void markDeleted(long dialogId, int messageId) {
        Set<Integer> ids = deleted.get(dialogId);
        if (ids == null) {
            ids = Collections.newSetFromMap(new ConcurrentHashMap<>());
            Set<Integer> existing = deleted.putIfAbsent(dialogId, ids);
            if (existing != null) {
                ids = existing;
            }
        }
        ids.add(messageId);
    }

    private void putForward(long dialogId, int messageId, long[] source) {
        Map<Integer, long[]> byDialog = forwards.get(dialogId);
        if (byDialog == null) {
            byDialog = new ConcurrentHashMap<>();
            Map<Integer, long[]> existing = forwards.putIfAbsent(dialogId, byDialog);
            if (existing != null) {
                byDialog = existing;
            }
        }
        byDialog.put(messageId, source);
    }

    private void putEdits(long dialogId, int messageId, List<String> texts) {
        Map<Integer, List<String>> byDialog = edits.get(dialogId);
        if (byDialog == null) {
            byDialog = new ConcurrentHashMap<>();
            Map<Integer, List<String>> existing = edits.putIfAbsent(dialogId, byDialog);
            if (existing != null) {
                byDialog = existing;
            }
        }
        byDialog.put(messageId, Collections.unmodifiableList(new ArrayList<>(texts)));
    }

    /** Rebuilds the message objects on the UI thread and replaces them in open chats (same path as a server edit). */
    public void refreshOnUi(ArrayList<TLRPC.Message> messages) {
        if (messages.isEmpty()) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            LongSparseArray<ArrayList<MessageObject>> byDialog = new LongSparseArray<>();
            for (TLRPC.Message message : messages) {
                MessageObject obj = new MessageObject(currentAccount, message, true, true);
                long dialogId = obj.getDialogId();
                ArrayList<MessageObject> list = byDialog.get(dialogId);
                if (list == null) {
                    byDialog.put(dialogId, list = new ArrayList<>());
                }
                list.add(obj);
            }
            for (int a = 0; a < byDialog.size(); a++) {
                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.replaceMessagesObjects, byDialog.keyAt(a), byDialog.valueAt(a), false);
            }
        });
    }

    /** Same rule as iOS alkuGramIsBotMessage: the author or the private chat peer is a bot. */
    public static boolean isBotMessage(int account, TLRPC.Message message) {
        if (message == null) {
            return false;
        }
        MessagesController controller = MessagesController.getInstance(account);
        if (message.from_id instanceof TLGen_Peer_peerUser) {
            TLGen_User user = controller.getUser(message.from_id.user_id);
            if (user != null && user.bot) {
                return true;
            }
        }
        if (message.peer_id instanceof TLGen_Peer_peerUser) {
            TLGen_User user = controller.getUser(message.peer_id.user_id);
            return user != null && user.bot;
        }
        return false;
    }

    // endregion
}
