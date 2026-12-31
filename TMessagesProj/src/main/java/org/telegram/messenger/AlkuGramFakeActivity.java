/*
 * AlkuGram for Android — kept-alive chat activity ("печатает", "выбирает стикер", …).
 * Same behavior as AlkuGramFakeActivity.swift on iOS.
 */

package org.telegram.messenger;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;

/**
 * A chat activity that is kept alive until switched off, so the other side keeps seeing it. Lives per
 * account, chat and topic, independently of the open chat screen: the server drops a typing status after
 * ~6 seconds, so it is re-sent every {@link #RESEND_INTERVAL_MS}.
 */
public class AlkuGramFakeActivity {

    public static final int TYPING = 0;
    public static final int CHOOSING_STICKER = 1;
    public static final int RECORDING_VOICE = 2;
    public static final int RECORDING_ROUND = 3;
    public static final int UPLOADING_PHOTO = 4;
    public static final int UPLOADING_VIDEO = 5;
    public static final int UPLOADING_FILE = 6;
    public static final int PLAYING_GAME = 7;
    public static final int COUNT = 8;

    /** Key of {@link AlkuGramConfig#KEY_WELCOME_SHOWN}-style change notifications for this manager. */
    public static final String NOTIFICATION_KEY = "alkugram.fakeActivity";

    private static final long RESEND_INTERVAL_MS = 4500;

    public static String title(int type) {
        switch (type) {
            case TYPING: return org.telegram.messenger.AlkuGramLang.alkuL("Печатает", "Typing", "正在输入", "يكتب");
            case CHOOSING_STICKER: return org.telegram.messenger.AlkuGramLang.alkuL("Выбирает стикер", "Choosing a Sticker", "正在选择贴纸", "جارٍ اختيار ملصق");
            case RECORDING_VOICE: return org.telegram.messenger.AlkuGramLang.alkuL("Записывает голосовое", "Recording Voice", "正在录制语音", "تسجيل الصوت");
            case RECORDING_ROUND: return org.telegram.messenger.AlkuGramLang.alkuL("Записывает кружок", "Recording Video Message", "正在录制视频消息", "جارٍ تسجيل رسالة فيديو");
            case UPLOADING_PHOTO: return org.telegram.messenger.AlkuGramLang.alkuL("Отправляет фото", "Sending Photo", "正在发送照片", "جارٍ إرسال الصورة");
            case UPLOADING_VIDEO: return org.telegram.messenger.AlkuGramLang.alkuL("Отправляет видео", "Sending Video", "正在发送视频", "جارٍ إرسال الفيديو");
            case UPLOADING_FILE: return org.telegram.messenger.AlkuGramLang.alkuL("Отправляет файл", "Sending File", "正在发送文件", "جارٍ إرسال الملف");
            case PLAYING_GAME: return org.telegram.messenger.AlkuGramLang.alkuL("Играет", "Playing a Game", "正在玩游戏", "يلعب لعبة");
        }
        return "";
    }

    public static int icon(int type) {
        switch (type) {
            case TYPING: return R.drawable.input_keyboard;
            case CHOOSING_STICKER: return R.drawable.msg_sticker;
            case RECORDING_VOICE: return R.drawable.input_mic;
            case RECORDING_ROUND: return R.drawable.input_video;
            case UPLOADING_PHOTO: return R.drawable.msg_gallery;
            case UPLOADING_VIDEO: return R.drawable.msg_video;
            case UPLOADING_FILE: return R.drawable.msg_sendfile;
            case PLAYING_GAME: return R.drawable.dialog_media_game_20;
        }
        return 0;
    }

    private static TLGen_SendMessageAction action(int type) {
        switch (type) {
            case CHOOSING_STICKER: return new TLGen_SendMessageAction_sendMessageChooseStickerAction();
            case RECORDING_VOICE: return new TLGen_SendMessageAction_sendMessageRecordAudioAction();
            case RECORDING_ROUND: return new TLGen_SendMessageAction_sendMessageRecordRoundAction();
            case UPLOADING_PHOTO: {
                TLGen_SendMessageAction_sendMessageUploadPhotoAction action = new TLGen_SendMessageAction_sendMessageUploadPhotoAction();
                action.progress = 0;
                return action;
            }
            case UPLOADING_VIDEO: {
                TLGen_SendMessageAction_sendMessageUploadVideoAction action = new TLGen_SendMessageAction_sendMessageUploadVideoAction();
                action.progress = 0;
                return action;
            }
            case UPLOADING_FILE: {
                TLGen_SendMessageAction_sendMessageUploadDocumentAction action = new TLGen_SendMessageAction_sendMessageUploadDocumentAction();
                action.progress = 0;
                return action;
            }
            case PLAYING_GAME: return new TLGen_SendMessageAction_sendMessageGamePlayAction();
            case TYPING:
            default:
                return new TLGen_SendMessageAction_sendMessageTypingAction();
        }
    }

    public static final class Entry {
        public final int account;
        public final long dialogId;
        /** Topic / thread id, 0 for the whole chat. */
        public final long threadId;
        public final int type;
        /** System.currentTimeMillis() when the activity was switched on. */
        public final long since;

        Entry(int account, long dialogId, long threadId, int type, long since) {
            this.account = account;
            this.dialogId = dialogId;
            this.threadId = threadId;
            this.type = type;
            this.since = since;
        }
    }

    private static final LinkedHashMap<String, Entry> active = new LinkedHashMap<>();

    private static final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (active.isEmpty()) {
                return;
            }
            for (Entry entry : active.values()) {
                send(entry, false);
            }
            AndroidUtilities.runOnUIThread(this, RESEND_INTERVAL_MS);
        }
    };

    private static String key(int account, long dialogId, long threadId) {
        return account + "_" + dialogId + "_" + threadId;
    }

    /** Current kept-alive activity type for the chat/topic, or -1. Main thread only. */
    public static int get(int account, long dialogId, long threadId) {
        Entry entry = active.get(key(account, dialogId, threadId));
        return entry == null ? -1 : entry.type;
    }

    /** Switches the activity on ({@code type} >= 0) or off ({@code type} < 0). Main thread only. */
    public static void set(int account, long dialogId, long threadId, int type) {
        String key = key(account, dialogId, threadId);
        Entry previous = active.remove(key);
        if (previous != null) {
            send(previous, true);
        }
        if (type >= 0) {
            Entry entry = new Entry(account, dialogId, threadId, type, System.currentTimeMillis());
            active.put(key, entry);
            send(entry, false);
        }
        AndroidUtilities.cancelRunOnUIThread(tick);
        if (!active.isEmpty()) {
            AndroidUtilities.runOnUIThread(tick, RESEND_INTERVAL_MS);
        }
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.alkuGramSettingsChanged, NOTIFICATION_KEY);
    }

    public static void stopAll() {
        ArrayList<Entry> entries = new ArrayList<>(active.values());
        active.clear();
        AndroidUtilities.cancelRunOnUIThread(tick);
        for (Entry entry : entries) {
            send(entry, true);
        }
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.alkuGramSettingsChanged, NOTIFICATION_KEY);
    }

    /** Kept-alive activities, oldest first (for the background service and its notification). */
    public static ArrayList<Entry> entries() {
        ArrayList<Entry> list = new ArrayList<>(active.values());
        Collections.sort(list, (a, b) -> Long.compare(a.since, b.since));
        return list;
    }

    public static int count() {
        return active.size();
    }

    private static void send(Entry entry, boolean cancel) {
        MessagesController controller = MessagesController.getInstance(entry.account);
        if (DialogObject.isEncryptedDialog(entry.dialogId)) {
            // Secret chats only know "typing".
            TLRPC.EncryptedChat chat = controller.getEncryptedChat(DialogObject.getEncryptedChatId(entry.dialogId));
            if (chat instanceof TLRPC.TL_encryptedChat && chat.auth_key != null && chat.auth_key.length > 1) {
                TLMethod_messages_setEncryptedTyping req = new TLMethod_messages_setEncryptedTyping();
                req.peer = new TLGen_InputEncryptedChat();
                req.peer.chat_id = chat.id;
                req.peer.access_hash = chat.access_hash;
                req.typing = !cancel;
                ConnectionsManager.getInstance(entry.account).sendRequest(req, null);
            }
            return;
        }
        TLMethod_messages_setTyping req = new TLMethod_messages_setTyping();
        req.peer = controller.getInputPeer(entry.dialogId);
        if (req.peer == null) {
            return;
        }
        if (entry.threadId != 0) {
            req.top_msg_id = (int) entry.threadId;
            req.flags |= 1;
        }
        req.action = cancel ? new TLGen_SendMessageAction_sendMessageCancelAction() : action(entry.type);
        ConnectionsManager.getInstance(entry.account).sendRequest(req, null, ConnectionsManager.RequestFlagFailOnServerErrors);
    }
}
