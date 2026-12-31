package org.telegram.messenger;

import android.text.TextUtils;

import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.io.File;
import java.util.ArrayList;

/**
 * AlkuGram (iOS 13.2): a forward that goes as a copy instead.
 * <ul>
 * <li>A message the server reports deleted (kept here, but gone on the server, so a forward of it fails).</li>
 * <li>A "one-time" forward: a photo, video, voice or round video sent as view-once to a private chat.</li>
 * </ul>
 * Only content a copy reproduces faithfully is copied (text, a photo, a file, a location, a contact); anything else
 * stays a forward.
 */
public final class AlkuGramForwardCopy {

    private AlkuGramForwardCopy() {
    }

    /** What Telegram itself can send as view-once: one photo, video, voice or round video. */
    public static boolean canBeOneTime(MessageObject message) {
        if (message == null || message.messageOwner == null || message.messageOwner.media == null) return false;
        final TLRPC.MessageMedia media = message.messageOwner.media;
        if (media.photo instanceof TLRPC.TL_photo) return true;
        final TLRPC.Document document = media.document;
        if (document == null) return false;
        return (MessageObject.isVideoDocument(document) && !MessageObject.isGifDocument(document)) || MessageObject.isVoiceDocument(document) || MessageObject.isRoundVideoDocument(document);
    }

    /** One-time forwards are offered in a private chat with someone else when every message can be one-time. */
    public static boolean canBeOneTime(int account, long dialogId, ArrayList<MessageObject> messages) {
        if (!DialogObject.isUserDialog(dialogId) || dialogId == UserConfig.getInstance(account).getClientUserId()) return false;
        final TLGen_User user = MessagesController.getInstance(account).getUser(dialogId);
        if (user != null && user.bot) return false;
        if (messages == null || messages.isEmpty()) return false;
        for (MessageObject message : messages) {
            if (!canBeOneTime(message)) return false;
        }
        return true;
    }

    private static boolean isCopyable(MessageObject message) {
        final TLRPC.MessageMedia media = message.messageOwner.media;
        if (media == null || media instanceof TLRPC.TL_messageMediaEmpty || media instanceof TLRPC.TL_messageMediaWebPage) {
            return !TextUtils.isEmpty(message.messageOwner.message);
        }
        if (media instanceof TLRPC.TL_messageMediaPaidMedia || media instanceof TLRPC.TL_messageMediaGame || media instanceof TLRPC.TL_messageMediaInvoice || media instanceof TLRPC.TL_messageMediaStory || media instanceof TLRPC.TL_messageMediaPoll) {
            return false;
        }
        return media.photo instanceof TLRPC.TL_photo || media.document instanceof TLRPC.TL_document
            || media instanceof TLRPC.TL_messageMediaGeo || media instanceof TLRPC.TL_messageMediaVenue || media.phone_number != null;
    }

    /** Whether this message goes as a copy rather than a forward. */
    public static boolean needsCopy(int account, MessageObject message, boolean oneTime) {
        if (message == null || message.messageOwner == null || message.getId() <= 0 || message.isSecretMedia() && !oneTime) return false;
        if (message.messageOwner.action != null && !(message.messageOwner.action instanceof TLGen_MessageAction_messageActionEmpty)) return false;
        final boolean deleted = AlkuGramMessageStore.getInstance(account).isDeleted(message);
        if (!deleted && !(oneTime && canBeOneTime(message))) return false;
        return isCopyable(message);
    }

    /**
     * Sends the messages that go as copies ({@link #needsCopy}) and returns the rest, to be forwarded; the same list
     * when nothing is copied.
     */
    public static ArrayList<MessageObject> takeOver(int account, ArrayList<MessageObject> messages, long peer, boolean oneTime, boolean hideCaption, MessageObject replyTo, MessageObject replyToTopMsg, boolean notify, int scheduleDate) {
        if (DialogObject.isEncryptedDialog(peer)) return messages;
        final ArrayList<MessageObject> rest = new ArrayList<>();
        boolean copied = false;
        for (MessageObject message : messages) {
            if (needsCopy(account, message, oneTime)) {
                send(account, message, peer, oneTime && canBeOneTime(message), hideCaption, replyTo, replyToTopMsg, notify, scheduleDate);
                copied = true;
            } else {
                rest.add(message);
            }
        }
        return copied ? rest : messages;
    }

    /**
     * Sends the copy. A deleted photo or video is uploaded again from the cache: its file reference can't be refreshed
     * from a message the server no longer has.
     */
    public static void send(int account, MessageObject message, long dialogId, boolean oneTime, boolean hideCaption, MessageObject replyTo, MessageObject replyToTopMsg, boolean notify, int scheduleDate) {
        final SendMessagesHelper helper = SendMessagesHelper.getInstance(account);
        final TLRPC.Message owner = message.messageOwner;
        final TLRPC.MessageMedia media = owner.media;
        final int ttl = oneTime ? 0x7FFFFFFF : 0;
        final String caption = hideCaption ? null : owner.message;
        final ArrayList<TLRPC.MessageEntity> entities = hideCaption ? null : owner.entities;
        final boolean deleted = AlkuGramMessageStore.getInstance(account).isDeleted(message);

        if (deleted && media != null && (media.photo instanceof TLRPC.TL_photo || media.document instanceof TLRPC.TL_document && message.isVideo())) {
            final File file = FileLoader.getInstance(account).getPathToMessage(owner);
            if (file != null && file.exists()) {
                final SendMessagesHelper.SendingMediaInfo info = new SendMessagesHelper.SendingMediaInfo();
                info.path = file.getAbsolutePath();
                info.isVideo = media.document != null;
                info.caption = caption;
                info.entities = entities;
                info.ttl = ttl;
                final ArrayList<SendMessagesHelper.SendingMediaInfo> list = new ArrayList<>();
                list.add(info);
                SendMessagesHelper.prepareSendingMedia(AccountInstance.getInstance(account), list, dialogId, replyTo, replyToTopMsg, null, null, false, false, null, notify, scheduleDate, 0, 0, false, null, null, 0, false, 0, 0, null);
                return;
            }
        }

        SendMessagesHelper.SendMessageParams params;
        if (media != null && media.photo instanceof TLRPC.TL_photo) {
            params = SendMessagesHelper.SendMessageParams.of((TLRPC.TL_photo) media.photo, null, dialogId, replyTo, replyToTopMsg, caption, entities, null, null, notify, scheduleDate, 0, ttl, message, false);
        } else if (media != null && media.document instanceof TLRPC.TL_document) {
            params = SendMessagesHelper.SendMessageParams.of((TLRPC.TL_document) media.document, null, owner.attachPath, dialogId, replyTo, replyToTopMsg, caption, entities, null, null, notify, scheduleDate, 0, ttl, message, null, false);
        } else if (media instanceof TLRPC.TL_messageMediaGeo || media instanceof TLRPC.TL_messageMediaVenue) {
            params = SendMessagesHelper.SendMessageParams.of(media, dialogId, replyTo, replyToTopMsg, null, null, notify, scheduleDate, 0);
        } else if (media != null && media.phone_number != null) {
            final TLGen_User user = new TLRPC.TL_userContact_old2();
            user.phone = media.phone_number;
            user.first_name = media.first_name;
            user.last_name = media.last_name;
            user.id = media.user_id;
            params = SendMessagesHelper.SendMessageParams.of(user, dialogId, replyTo, replyToTopMsg, null, null, notify, scheduleDate, 0);
        } else {
            params = SendMessagesHelper.SendMessageParams.of(owner.message, dialogId, replyTo, replyToTopMsg, null, true, owner.entities, null, null, notify, scheduleDate, 0, null, false);
        }
        helper.sendMessage(params);
    }
}
