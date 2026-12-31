package org.telegram.messenger;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

/**
 * AlkuGram (iOS): the copy of a channel post in the channel's discussion group, the message the group's replies to the
 * post are threaded under. The server gives a post with inline buttons no comments thread
 * ({@code messages.getDiscussionMessage} answers {@code MSG_ID_INVALID}), yet still forwards it to the group, so its
 * comments can be opened as the replies to that copy. The copy is looked for among the group's messages around the
 * post's date.
 */
public final class AlkuGramDiscussionCopy {

    public interface Callback {
        /** On the UI thread; {@code group} null and {@code copyId} 0 when the copy is not found. */
        void onResult(TLGen_Chat group, int copyId);
    }

    private AlkuGramDiscussionCopy() {
    }

    /** A post with inline buttons that came without a comments thread (no {@code replies}). */
    public static boolean isPostWithoutThread(MessageObject message) {
        if (message == null || message.messageOwner == null || message.getId() <= 0 || message.scheduled) {
            return false;
        }
        if (message.messageOwner.replies != null) {
            return false;
        }
        final TLRPC.ReplyMarkup markup = message.messageOwner.reply_markup;
        return markup instanceof TLRPC.TL_replyInlineMarkup && ((TLRPC.TL_replyInlineMarkup) markup).rows != null && !((TLRPC.TL_replyInlineMarkup) markup).rows.isEmpty();
    }

    /** Finds the copy of {@code postId} of {@code channel}; {@code postDate} 0 when unknown (it is then loaded). */
    public static void find(int account, TLGen_Chat channel, int postId, int postDate, Callback callback) {
        if (channel == null || postId <= 0 || !ChatObject.isChannelAndNotMegaGroup(channel)) {
            AndroidUtilities.runOnUIThread(() -> callback.onResult(null, 0));
            return;
        }
        final MessagesController controller = MessagesController.getInstance(account);
        final TLGen_ChatFull full = controller.getChatFull(channel.id);
        if (full != null && full.linked_chat_id != 0) {
            withGroup(account, channel, full.linked_chat_id, postId, postDate, callback);
            return;
        }
        final TLMethod_channels_getFullChannel req = new TLMethod_channels_getFullChannel();
        req.channel = MessagesController.getInputChannel(channel);
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            long linkedId = 0;
            if (response instanceof TLGen_messages_ChatFull) {
                final TLGen_messages_ChatFull res = (TLGen_messages_ChatFull) response;
                controller.putUsers(res.users, false);
                controller.putChats(res.chats, false);
                if (res.full_chat != null) {
                    linkedId = res.full_chat.linked_chat_id;
                }
            }
            if (linkedId == 0) {
                callback.onResult(null, 0);
            } else {
                withGroup(account, channel, linkedId, postId, postDate, callback);
            }
        }));
    }

    private static void withGroup(int account, TLGen_Chat channel, long groupId, int postId, int postDate, Callback callback) {
        if (postDate != 0) {
            search(account, channel, groupId, postId, postDate, callback);
            return;
        }
        final TLMethod_channels_getMessages req = new TLMethod_channels_getMessages();
        req.channel = MessagesController.getInputChannel(channel);
        req.id.add(MessagesController.getInputMessage(postId));
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            int date = 0;
            if (response instanceof TLGen_messages_Messages) {
                for (TLRPC.Message message : ((TLGen_messages_Messages) response).messages) {
                    if (message != null && message.id == postId) {
                        date = message.date;
                        break;
                    }
                }
            }
            if (date == 0) {
                callback.onResult(null, 0);
            } else {
                search(account, channel, groupId, postId, date, callback);
            }
        }));
    }

    private static void search(int account, TLGen_Chat channel, long groupId, int postId, int postDate, Callback callback) {
        final MessagesController controller = MessagesController.getInstance(account);
        final TLGen_Chat group = controller.getChat(groupId);
        if (group == null) {
            callback.onResult(null, 0);
            return;
        }
        final TLMethod_messages_getHistory req = new TLMethod_messages_getHistory();
        req.peer = MessagesController.getInputPeer(group);
        // The copy is made when the post goes out: the group's messages up to a minute after it hold it.
        req.offset_date = postDate + 60;
        req.limit = 30;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            int copyId = 0;
            if (response instanceof TLGen_messages_Messages) {
                final TLGen_messages_Messages res = (TLGen_messages_Messages) response;
                controller.putUsers(res.users, false);
                controller.putChats(res.chats, false);
                for (TLRPC.Message message : res.messages) {
                    if (isCopyOf(message, channel.id, postId)) {
                        copyId = message.id;
                        break;
                    }
                }
            }
            callback.onResult(copyId != 0 ? group : null, copyId);
        }));
    }

    /** The copy names the post twice: its forward header and the saved-from reference. */
    private static boolean isCopyOf(TLRPC.Message message, long channelId, int postId) {
        if (message == null || message.fwd_from == null) {
            return false;
        }
        final TLGen_MessageFwdHeader fwd = message.fwd_from;
        if (fwd.saved_from_peer != null && fwd.saved_from_peer.channel_id == channelId && fwd.saved_from_msg_id == postId) {
            return true;
        }
        return fwd.from_id != null && fwd.from_id.channel_id == channelId && fwd.channel_post == postId;
    }
}
