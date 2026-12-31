package org.telegram.messenger;

import android.os.SystemClock;

import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.HashSet;

/**
 * AlkuGram (iOS): forwarding into a channel post's comments. The forward picker also lists the channels that have
 * comments; picking one opens the channel, and the forward waits there until the user opens a post's comments, where
 * it is attached to the input field. In comments a forward can only go without the author's name, as an answer to the
 * thread's top message (the post's copy in the discussion group).
 */
public final class AlkuGramCommentForward {

    private static final long PENDING_LIFETIME_MS = 30L * 60L * 1000L;

    private static int pendingAccount = -1;
    private static long pendingChannelId;
    private static ArrayList<MessageObject> pendingMessages;
    private static long pendingTime;

    private AlkuGramCommentForward() {
    }

    /** A channel (not a group) with a discussion group that the user is in. */
    public static boolean isCommentableChannel(int account, long dialogId) {
        if (dialogId >= 0 || DialogObject.isEncryptedDialog(dialogId)) {
            return false;
        }
        final TLGen_Chat chat = MessagesController.getInstance(account).getChat(-dialogId);
        return chat != null && ChatObject.isChannelAndNotMegaGroup(chat) && chat.has_link && !ChatObject.isNotInChat(chat);
    }

    /** Whether the user can post in the channel itself. */
    public static boolean canPostTo(int account, long dialogId) {
        final TLGen_Chat chat = MessagesController.getInstance(account).getChat(-dialogId);
        return chat != null && ChatObject.hasAdminRights(chat) && ChatObject.canPost(chat);
    }

    /**
     * The forward list plus the commentable channels it leaves out (those the user cannot post in), in the order of
     * {@code all}. The forward list itself when there are none.
     */
    public static ArrayList<TLGen_Dialog> withCommentableChannels(int account, ArrayList<TLGen_Dialog> forward, ArrayList<TLGen_Dialog> all) {
        if (forward == null || all == null || all.isEmpty()) {
            return forward;
        }
        final HashSet<Long> forwardIds = new HashSet<>(forward.size() * 2);
        for (int i = 0, n = forward.size(); i < n; i++) {
            final TLGen_Dialog d = forward.get(i);
            if (d != null) {
                forwardIds.add(d.id);
            }
        }
        boolean any = false;
        for (int i = 0, n = all.size(); i < n; i++) {
            final TLGen_Dialog d = all.get(i);
            if (d instanceof TLGen_Dialog_dialog && !forwardIds.contains(d.id) && isCommentableChannel(account, d.id)) {
                any = true;
                break;
            }
        }
        if (!any) {
            return forward;
        }
        final ArrayList<TLGen_Dialog> result = new ArrayList<>(forward.size() + 16);
        final HashSet<Long> added = new HashSet<>();
        final long selfId = UserConfig.getInstance(account).getClientUserId();
        if (!forward.isEmpty() && forward.get(0) != null && forward.get(0).id == selfId) {
            result.add(forward.get(0));
            added.add(selfId);
        }
        for (int i = 0, n = all.size(); i < n; i++) {
            final TLGen_Dialog d = all.get(i);
            if (d == null || added.contains(d.id)) {
                continue;
            }
            if (forwardIds.contains(d.id) || d instanceof TLGen_Dialog_dialog && isCommentableChannel(account, d.id)) {
                result.add(d);
                added.add(d.id);
            }
        }
        for (int i = 0, n = forward.size(); i < n; i++) {
            final TLGen_Dialog d = forward.get(i);
            if (d != null && added.add(d.id)) {
                result.add(d);
            }
        }
        return result;
    }

    /** Keeps the forward until a post's comments of {@code channelId} are opened. */
    public static void setPending(int account, long channelId, ArrayList<MessageObject> messages) {
        pendingAccount = account;
        pendingChannelId = channelId;
        pendingMessages = messages == null ? null : new ArrayList<>(messages);
        pendingTime = SystemClock.elapsedRealtime();
    }

    /**
     * The waiting forward when {@code threadMessage} is the top message of a post's comments of the channel it was
     * meant for (it is then no longer waiting); null otherwise.
     */
    public static ArrayList<MessageObject> takePending(int account, MessageObject threadMessage) {
        if (pendingMessages == null) {
            return null;
        }
        if (SystemClock.elapsedRealtime() - pendingTime > PENDING_LIFETIME_MS) {
            clearPending();
            return null;
        }
        if (account != pendingAccount || threadMessage == null || threadMessage.messageOwner == null || threadMessage.messageOwner.fwd_from == null) {
            return null;
        }
        final TLGen_MessageFwdHeader fwd = threadMessage.messageOwner.fwd_from;
        final boolean fromChannel = fwd.saved_from_peer != null && fwd.saved_from_peer.channel_id == pendingChannelId
            || fwd.from_id != null && fwd.from_id.channel_id == pendingChannelId && fwd.channel_post != 0;
        if (!fromChannel) {
            return null;
        }
        final ArrayList<MessageObject> messages = pendingMessages;
        clearPending();
        return messages;
    }

    public static void clearPending() {
        pendingAccount = -1;
        pendingChannelId = 0;
        pendingMessages = null;
        pendingTime = 0;
    }

    public static String hintText() {
        return AlkuGramLang.alkuL("Откройте комментарии к посту — сообщение будет готово к отправке там.", "Open a post's comments: the message will be ready to send there.", "打开帖子的评论——消息将在那里准备好发送。", "افتح تعليقات المنشور: ستكون الرسالة جاهزة للإرسال هناك.");
    }

    public static String alertTitle() {
        return AlkuGramLang.alkuL("Пересылка в комментарии", "Forwarding to Comments", "转发到评论", "إعادة التوجيه إلى التعليقات");
    }

    public static String alertText() {
        return AlkuGramLang.alkuL("Сообщение уйдёт без автора — как ваше собственное. Переслать в комментарии с именем автора Telegram не позволяет, поэтому оно отправляется копией в ответ на пост.", "The message goes out without its author, as your own. Telegram does not allow a forward with the author's name in comments, so it is sent as a copy answering the post.", "消息将以你自己的名义发出，不显示原作者。Telegram 不允许在评论中带作者名转发，因此以回复帖子的副本形式发送。", "تخرج الرسالة بلا مؤلف كأنها منك. لا يسمح Telegram بإعادة توجيه باسم المؤلف في التعليقات، فتُرسل نسخة ردًا على المنشور.");
    }

    public static String toChannelText() {
        return AlkuGramLang.alkuL("В канал", "To the Channel", "前往频道", "إلى القناة");
    }

    public static String toCommentsText() {
        return AlkuGramLang.alkuL("В комментарии к посту", "To a Post's Comments", "帖子的评论区", "إلى تعليقات المنشور");
    }
}
