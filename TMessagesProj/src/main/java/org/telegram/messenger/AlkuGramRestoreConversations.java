package org.telegram.messenger;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * AlkuGram (iOS 13.2): "Restore Conversations". Fetches the chat list again from the top (main list and archive) and
 * the recent history of the newest dialogs. Nothing already stored is deleted and the account is never reset. The
 * list is fetched again rather than searched for gaps: a list that skipped chats while it was first loaded has no
 * hole where they are missing.
 */
public final class AlkuGramRestoreConversations {

    private AlkuGramRestoreConversations() {
    }

    private static final int DIALOG_CAP = 1500;
    private static final int HISTORY_CAP = 80;
    private static final int HISTORY_COUNT = 40;
    private static final int PAGE = 100;
    private static boolean running;

    public static boolean isRunning() {
        return running;
    }

    public static void start(int account) {
        if (running) return;
        running = true;
        AlkuGramBulkTask.runProgress(alkuL("Восстановление переписок", "Restoring conversations", "正在恢复对话", "جارٍ استعادة المحادثات"), alkuL("Загружаю список чатов…", "Loading the chat list…", "正在加载聊天列表…", "جارٍ تحميل قائمة المحادثات…"),
            progress -> new Thread(() -> {
                try {
                    run(account, progress);
                } catch (Throwable e) {
                    FileLog.e(e);
                    progress.fail(alkuL("Не удалось восстановить.", "Couldn't restore.", "无法恢复。", "تعذّرت الاستعادة."));
                } finally {
                    AndroidUtilities.runOnUIThread(() -> running = false);
                }
            }, "AlkuGramRestore").start());
    }

    private static TLObject request(int account, TLObject req) throws InterruptedException {
        for (int attempt = 0; attempt < 3; attempt++) {
            final TLObject[] result = new TLObject[1];
            final TLRPC.TL_error[] error = new TLRPC.TL_error[1];
            final CountDownLatch latch = new CountDownLatch(1);
            ConnectionsManager.getInstance(account).sendRequest(req, (response, err) -> {
                result[0] = response;
                error[0] = err;
                latch.countDown();
            });
            latch.await(60, TimeUnit.SECONDS);
            if (error[0] != null && error[0].text != null && error[0].text.startsWith("FLOOD_WAIT_")) {
                Thread.sleep(1000L * Math.min(60, Math.max(1, Utilities.parseInt(error[0].text))));
                continue;
            }
            return result[0];
        }
        return null;
    }

    private static void run(int account, AlkuGramBulkTask.Progress progress) throws InterruptedException {
        final MessagesController controller = MessagesController.getInstance(account);
        final ArrayList<TLRPC.Dialog> all = new ArrayList<>();
        final HashSet<Long> seen = new HashSet<>();
        final int[] folders = {0, 1};
        for (int f = 0; f < folders.length && !progress.isCancelled(); f++) {
            final int folderId = folders[f];
            int offsetId = 0, offsetDate = 0;
            TLRPC.InputPeer offsetPeer = new TLRPC.TL_inputPeerEmpty();
            int folderCount = 0;
            while (folderCount < DIALOG_CAP && !progress.isCancelled()) {
                final TLRPC.TL_messages_getDialogs req = new TLRPC.TL_messages_getDialogs();
                req.limit = PAGE;
                req.offset_id = offsetId;
                req.offset_date = offsetDate;
                req.offset_peer = offsetPeer;
                if (folderId != 0) {
                    req.flags |= 2;
                    req.folder_id = folderId;
                }
                final TLObject response = request(account, req);
                if (!(response instanceof TLRPC.messages_Dialogs)) break;
                final TLRPC.messages_Dialogs page = (TLRPC.messages_Dialogs) response;
                if (page.dialogs.isEmpty()) break;
                int added = 0;
                for (TLRPC.Dialog dialog : page.dialogs) {
                    if (seen.add(dialog.id != 0 ? dialog.id : MessageObject.getPeerId(dialog.peer))) {
                        all.add(dialog);
                        added++;
                    }
                }
                folderCount += page.dialogs.size();
                final CountDownLatch merged = new CountDownLatch(1);
                AndroidUtilities.runOnUIThread(() -> {
                    controller.alkuGramMergeDialogs(page, folderId);
                    merged.countDown();
                });
                merged.await(30, TimeUnit.SECONDS);
                final int chats = all.size();
                progress.update(0.5f * Math.min(1f, (f + Math.min(1f, folderCount / (float) DIALOG_CAP)) / folders.length),
                    alkuL("Чаты: " + chats, "Chats: " + chats, "聊天：" + chats, "الدردشات: " + chats));
                final TLRPC.Message offset = MessagesController.alkuGramDialogsPageOffset(page);
                if (added == 0 || offset == null || page.dialogs.size() < PAGE / 2 || !(page instanceof TLRPC.TL_messages_dialogsSlice)) break;
                if (offset.id == offsetId && offset.date == offsetDate) break;
                offsetId = offset.id;
                offsetDate = offset.date;
                final long did = MessageObject.getPeerId(offset.peer_id);
                offsetPeer = alkuInputPeer(page, did);
                Thread.sleep(300);
            }
        }
        if (progress.isCancelled()) return;

        final ArrayList<TLRPC.Dialog> newest = new ArrayList<>();
        for (TLRPC.Dialog dialog : all) {
            if (dialog.top_message > 0) newest.add(dialog);
        }
        // The pages come in the server's order, newest first (the main list before the archive).
        final int total = Math.min(HISTORY_CAP, newest.size());
        for (int i = 0; i < total && !progress.isCancelled(); i++) {
            final TLRPC.Dialog dialog = newest.get(i);
            final long did = MessageObject.getPeerId(dialog.peer);
            final TLRPC.InputPeer peer = controller.getInputPeer(did);
            if (peer == null || peer instanceof TLRPC.TL_inputPeerEmpty) continue;
            final TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
            req.peer = peer;
            req.limit = HISTORY_COUNT;
            final TLObject response = request(account, req);
            if (response instanceof TLRPC.messages_Messages) {
                final TLRPC.messages_Messages messages = (TLRPC.messages_Messages) response;
                MessagesStorage.getInstance(account).putUsersAndChats(messages.users, messages.chats, true, true);
                MessagesStorage.getInstance(account).putMessages(messages, did, 3, 0, false, 0, 0);
            }
            final int done = i + 1;
            progress.update(0.5f + 0.5f * done / Math.max(1, total), alkuL("История: " + done + " из " + total, "History: " + done + " of " + total, "历史：" + done + " / " + total, "السجل: " + done + " من " + total));
            Thread.sleep(250);
        }
        if (progress.isCancelled()) return;
        final int chats = all.size();
        progress.finish(alkuL("Чатов в списке: " + chats + ". Удалённого с сервера это не вернёт.", "Chats in the list: " + chats + ". This can't bring back what the server deleted.", "列表中的聊天：" + chats + "。服务器已删除的内容无法恢复。", "الدردشات في القائمة: " + chats + ". هذا لا يعيد ما حذفه الخادم."), null, null);
    }

    private static TLRPC.InputPeer alkuInputPeer(TLRPC.messages_Dialogs page, long did) {
        if (did > 0) {
            for (TLRPC.User user : page.users) {
                if (user.id == did) {
                    final TLRPC.TL_inputPeerUser peer = new TLRPC.TL_inputPeerUser();
                    peer.user_id = user.id;
                    peer.access_hash = user.access_hash;
                    return peer;
                }
            }
        } else {
            for (TLRPC.Chat chat : page.chats) {
                if (chat.id == -did) {
                    if (ChatObject.isChannel(chat)) {
                        final TLRPC.TL_inputPeerChannel peer = new TLRPC.TL_inputPeerChannel();
                        peer.channel_id = chat.id;
                        peer.access_hash = chat.access_hash;
                        return peer;
                    }
                    final TLRPC.TL_inputPeerChat peer = new TLRPC.TL_inputPeerChat();
                    peer.chat_id = chat.id;
                    return peer;
                }
            }
        }
        return new TLRPC.TL_inputPeerEmpty();
    }
}
