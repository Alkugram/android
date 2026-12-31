/*
 * AlkuGram for Android — forwarding from chats that restrict it (iOS alkuGramSourceForbidsServerForward). Telegram's server
 * rejects messages.forwardMessages there, so with "Сохранять в защищённых чатах" on such messages are sent as our own
 * copies: the media is re-uploaded from the local file (downloaded first when needed) and, unless the sender is hidden,
 * a quote with the author and a link to the original is added at the end: "@username ссылка".
 * Secret chats stay protected.
 */

package org.telegram.messenger;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import android.text.TextUtils;

import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.io.File;
import java.util.ArrayList;

public class AlkuGramProtectedForward {

    private static final long DOWNLOAD_TIMEOUT_MS = 10 * 60 * 1000L;

    /** Forwarding UI: whether forwarding is blocked for this chat (the raw restriction, unless the setting lifts it). */
    public static boolean isForwardBlocked(int account, long dialogId) {
        if (DialogObject.isEncryptedDialog(dialogId)) {
            return true;
        }
        if (AlkuGramConfig.saveProtected) {
            return false;
        }
        return MessagesController.getInstance(account).isPeerForwardsRestricted(dialogId);
    }

    /** Forwarding UI for one message: its own noforwards flag is lifted by the setting as well (not in secret chats). */
    public static boolean isMessageForwardBlocked(MessageObject message) {
        if (message == null || message.messageOwner == null) {
            return false;
        }
        if (DialogObject.isEncryptedDialog(message.getDialogId())) {
            return true;
        }
        return !AlkuGramConfig.saveProtected && message.messageOwner.noforwards;
    }

    /** True when Telegram's server will reject messages.forwardMessages for this message. */
    public static boolean serverForbidsForward(int account, MessageObject message) {
        if (!AlkuGramConfig.saveProtected || message == null || message.messageOwner == null || message.getId() <= 0) {
            return false;
        }
        final long dialogId = message.getDialogId();
        if (DialogObject.isEncryptedDialog(dialogId)) {
            return false;
        }
        return message.messageOwner.noforwards || MessagesController.getInstance(account).isPeerForwardsRestricted(dialogId);
    }

    /**
     * Called at the start of forwarding. Messages the server won't forward are sent here as copies; the rest is returned
     * for the stock forward (the same list when there is nothing to take over).
     */
    public static ArrayList<MessageObject> takeOver(int account, ArrayList<MessageObject> messages, long peer, boolean hideSender, boolean hideCaption, boolean notify, int scheduleDate, MessageObject replyToTopMsg) {
        if (!AlkuGramConfig.saveProtected || DialogObject.isEncryptedDialog(peer)) {
            return messages;
        }
        final ArrayList<MessageObject> copies = new ArrayList<>();
        final ArrayList<MessageObject> rest = new ArrayList<>();
        for (MessageObject message : messages) {
            if (serverForbidsForward(account, message)) {
                copies.add(message);
            } else {
                rest.add(message);
            }
        }
        if (copies.isEmpty()) {
            return messages;
        }
        AlkuGramBulkTask.run(alkuL("Пересылка из защищённого чата", "Forwarding from a protected chat", "从受保护的聊天转发", "إعادة توجيه من دردشة محمية"), copies.size(), 300,
            (index, done) -> sendCopy(account, copies.get(index), peer, hideSender, hideCaption, notify, scheduleDate, replyToTopMsg, done),
            done -> alkuL("Отправлено копий: " + done, "Copies sent: " + done, "已发送副本：" + done, "نُسخ أُرسلت: " + done));
        return rest;
    }

    private static void sendCopy(int account, MessageObject message, long peer, boolean hideSender, boolean hideCaption, boolean notify, int scheduleDate, MessageObject replyToTopMsg, Runnable done) {
        final TLRPC.Message owner = message.messageOwner;
        final boolean hasMedia = hasFile(message);
        final StringBuilder text = new StringBuilder();
        final ArrayList<TLRPC.MessageEntity> entities = new ArrayList<>();
        if (!(hasMedia && hideCaption) && !TextUtils.isEmpty(owner.message)) {
            text.append(owner.message);
            if (owner.entities != null) {
                for (TLRPC.MessageEntity entity : owner.entities) {
                    if (entity instanceof TLRPC.TL_messageEntityMentionName) {
                        // Received mention names have to be sent as input entities.
                        final TLGen_User user = MessagesController.getInstance(account).getUser(((TLRPC.TL_messageEntityMentionName) entity).user_id);
                        if (user != null) {
                            final TLRPC.TL_inputMessageEntityMentionName input = new TLRPC.TL_inputMessageEntityMentionName();
                            input.offset = entity.offset;
                            input.length = entity.length;
                            input.user_id = MessagesController.getInstance(account).getInputUser(user);
                            entities.add(input);
                        }
                    } else {
                        entities.add(entity);
                    }
                }
            }
        }
        if (!hideSender) {
            appendAttribution(account, message, text, entities);
        }
        final AccountInstance instance = AccountInstance.getInstance(account);
        if (!hasMedia) {
            if (text.length() > 0) {
                instance.getSendMessagesHelper().sendMessage(SendMessagesHelper.SendMessageParams.of(text.toString(), peer, null, replyToTopMsg, null, false, entities, null, null, notify, scheduleDate, 0, null, false));
            }
            done.run();
            return;
        }
        ensureDownloaded(account, message, System.currentTimeMillis(), false, file -> {
            if (file == null) {
                // Could not get the file: at least the text and the link go out.
                if (text.length() > 0) {
                    instance.getSendMessagesHelper().sendMessage(SendMessagesHelper.SendMessageParams.of(text.toString(), peer, null, replyToTopMsg, null, false, entities, null, null, notify, scheduleDate, 0, null, false));
                }
                done.run();
                return;
            }
            final SendMessagesHelper.SendingMediaInfo info = new SendMessagesHelper.SendingMediaInfo();
            info.path = file.getAbsolutePath();
            info.caption = text.length() > 0 ? text.toString() : null;
            info.entities = entities.isEmpty() ? null : entities;
            info.isVideo = message.isVideo() || message.isRoundVideo() || message.isGif();
            info.hasMediaSpoilers = owner.media != null && owner.media.spoiler;
            final boolean asDocument = !message.isPhoto() && !info.isVideo;
            final ArrayList<SendMessagesHelper.SendingMediaInfo> media = new ArrayList<>();
            media.add(info);
            SendMessagesHelper.prepareSendingMedia(instance, media, peer, null, replyToTopMsg, null, null, asDocument, false, null, notify, scheduleDate, 0, 0, false, null, null, 0, false, 0, 0, null);
            done.run();
        });
    }

    private static boolean hasFile(MessageObject message) {
        final TLRPC.Message owner = message.messageOwner;
        if (owner == null || owner.media == null) {
            return false;
        }
        return message.isPhoto() || owner.media.document != null && !(owner.media instanceof TLRPC.TL_messageMediaWebPage);
    }

    private interface FileCallback {
        void onFile(File file);
    }

    /** The local file of the message's photo or document, downloading it first when it isn't there yet. */
    private static void ensureDownloaded(int account, MessageObject message, long startedAt, boolean requested, FileCallback callback) {
        final FileLoader loader = FileLoader.getInstance(account);
        File file = null;
        if (!TextUtils.isEmpty(message.messageOwner.attachPath)) {
            final File attach = new File(message.messageOwner.attachPath);
            if (attach.exists() && attach.length() > 0) {
                file = attach;
            }
        }
        if (file == null) {
            final File path = loader.getPathToMessage(message.messageOwner);
            if (path != null && path.exists() && path.length() > 0) {
                file = path;
            }
        }
        if (file != null) {
            callback.onFile(file);
            return;
        }
        if (System.currentTimeMillis() - startedAt > DOWNLOAD_TIMEOUT_MS) {
            callback.onFile(null);
            return;
        }
        if (!requested) {
            // First attempt: start the download.
            final TLRPC.Document document = message.getDocument();
            if (document != null) {
                loader.loadFile(document, message, FileLoader.PRIORITY_HIGH, 0);
            } else if (message.messageOwner.media != null && message.messageOwner.media.photo != null) {
                final TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(message.messageOwner.media.photo.sizes, AndroidUtilities.getPhotoSize());
                if (size != null) {
                    loader.loadFile(ImageLocation.getForObject(size, message.messageOwner.media.photo), message, "jpg", FileLoader.PRIORITY_HIGH, 0);
                }
            }
        }
        AndroidUtilities.runOnUIThread(() -> ensureDownloaded(account, message, startedAt, true, callback), 700);
    }

    /** One blockquote line: "@username ссылка" — the link text opens the original message. */
    private static void appendAttribution(int account, MessageObject message, StringBuilder text, ArrayList<TLRPC.MessageEntity> entities) {
        final MessagesController controller = MessagesController.getInstance(account);
        final TLRPC.Message owner = message.messageOwner;
        final ArrayList<Object[]> spans = new ArrayList<>(); // {text, entity or null}

        final long authorId = owner.from_id != null ? MessageObject.getPeerId(owner.from_id) : message.getDialogId();
        if (authorId > 0) {
            final TLGen_User user = controller.getUser(authorId);
            if (user != null) {
                final String username = UserObject.getPublicUsername(user);
                if (!TextUtils.isEmpty(username)) {
                    spans.add(new Object[] { "@" + username, new TLRPC.TL_messageEntityMention() });
                } else {
                    final String name = UserObject.getUserName(user);
                    final TLRPC.TL_inputMessageEntityMentionName mention = new TLRPC.TL_inputMessageEntityMentionName();
                    mention.user_id = controller.getInputUser(user);
                    spans.add(new Object[] { TextUtils.isEmpty(name) ? "id:" + user.id : name, mention });
                }
            }
        } else if (authorId < 0) {
            final TLGen_Chat chat = controller.getChat(-authorId);
            if (chat != null) {
                final String username = ChatObject.getPublicUsername(chat);
                if (!TextUtils.isEmpty(username)) {
                    spans.add(new Object[] { "@" + username, new TLRPC.TL_messageEntityMention() });
                } else if (!TextUtils.isEmpty(chat.title)) {
                    spans.add(new Object[] { chat.title, null });
                }
            }
        }
        if (spans.isEmpty() && !TextUtils.isEmpty(owner.post_author)) {
            spans.add(new Object[] { owner.post_author, null });
        }
        final String link = messageLink(controller, message);
        if (link != null) {
            if (!spans.isEmpty()) {
                spans.add(new Object[] { " ", null });
            }
            final TLRPC.TL_messageEntityTextUrl url = new TLRPC.TL_messageEntityTextUrl();
            url.url = link;
            spans.add(new Object[] { alkuL("ссылка", "link", "链接", "رابط"), url });
        }
        if (spans.isEmpty()) {
            return;
        }
        if (text.length() > 0) {
            text.append("\n\n");
        }
        final int quoteStart = text.length();
        for (Object[] span : spans) {
            final String piece = (String) span[0];
            if (span[1] instanceof TLRPC.MessageEntity) {
                final TLRPC.MessageEntity entity = (TLRPC.MessageEntity) span[1];
                entity.offset = text.length();
                entity.length = piece.length();
                entities.add(entity);
            }
            text.append(piece);
        }
        final TLRPC.TL_messageEntityBlockquote quote = new TLRPC.TL_messageEntityBlockquote();
        quote.offset = quoteStart;
        quote.length = text.length() - quoteStart;
        entities.add(quote);
    }

    private static String messageLink(MessagesController controller, MessageObject message) {
        final long dialogId = message.getDialogId();
        if (dialogId >= 0) {
            return null;
        }
        final TLGen_Chat chat = controller.getChat(-dialogId);
        if (chat == null || !ChatObject.isChannel(chat)) {
            return null;
        }
        final String username = ChatObject.getPublicUsername(chat);
        if (!TextUtils.isEmpty(username)) {
            return "https://t.me/" + username + "/" + message.getId();
        }
        return "https://t.me/c/" + chat.id + "/" + message.getId();
    }
}
