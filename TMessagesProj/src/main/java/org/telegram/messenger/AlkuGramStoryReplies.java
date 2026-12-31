package org.telegram.messenger;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.HashSet;

/**
 * AlkuGram: replies to my own story (iOS AlkuGramStoryReplies). Replies arrive as ordinary messages in the viewer's
 * private chat, marked with a story reply header; there is no server list of them, so the local message store is
 * searched. Android keeps the replied story id in its own column, so one query covers every private chat.
 */
public final class AlkuGramStoryReplies {

    private AlkuGramStoryReplies() {
    }

    private static final int LIMIT = 500;

    /** Loads replies to my story {@code storyId}, newest first; {@code done} runs on the UI thread. */
    public static void load(int account, int storyId, Utilities.Callback<ArrayList<MessageObject>> done) {
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        final long selfId = UserConfig.getInstance(account).getClientUserId();
        storage.getStorageQueue().postRunnable(() -> {
            ArrayList<TLRPC.Message> messages = new ArrayList<>();
            ArrayList<TLGen_User> users = new ArrayList<>();
            SQLiteCursor cursor = null;
            try {
                cursor = storage.getDatabase().queryFinalized("SELECT data, mid, uid, date FROM messages_v2 WHERE reply_to_story_id = ? AND uid > 0 AND out = 0 ORDER BY date DESC LIMIT " + LIMIT, storyId);
                HashSet<Long> userIds = new HashSet<>();
                while (cursor.next()) {
                    NativeByteBuffer data = cursor.byteBufferValue(0);
                    if (data == null) {
                        continue;
                    }
                    TLRPC.Message message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                    if (message != null) {
                        message.readAttachPath(data, selfId);
                    }
                    data.reuse();
                    if (message == null) {
                        continue;
                    }
                    message.id = cursor.intValue(1);
                    message.dialog_id = cursor.longValue(2);
                    message.date = cursor.intValue(3);
                    // The column holds only the story id: make sure the reply is to MY story.
                    if (!(message.reply_to instanceof TLRPC.TL_messageReplyStoryHeader) || message.reply_to.story_id != storyId
                            || DialogObject.getPeerDialogId(message.reply_to.peer) != selfId) {
                        continue;
                    }
                    messages.add(message);
                    userIds.add(message.dialog_id);
                }
                cursor.dispose();
                cursor = null;
                if (!userIds.isEmpty()) {
                    storage.getUsersInternal(userIds, users);
                }
            } catch (Throwable e) {
                FileLog.e(e);
            } finally {
                if (cursor != null) {
                    cursor.dispose();
                }
            }
            AndroidUtilities.runOnUIThread(() -> {
                MessagesController.getInstance(account).putUsers(users, true);
                ArrayList<MessageObject> result = new ArrayList<>(messages.size());
                for (TLRPC.Message m : messages) {
                    result.add(new MessageObject(account, m, false, false));
                }
                done.run(result);
            });
        });
    }
}
