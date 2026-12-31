package org.telegram.messenger;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.HashSet;

/**
 * AlkuGram (iOS 13.2): the profile tab "Мои чаты" — the groups and channels you own or administer that a user is in,
 * each with a short label (chat kind and the user's role there). Admin chats come from the loaded chat list (main and
 * archive); the server is asked about the user in each channel and supergroup one request at a time. Basic groups
 * are read from their member list, fetched once if it is missing.
 */
public final class AlkuGramAdminChats {

    /** At most this many admin chats are checked, so opening a profile never fires hundreds of requests. */
    private static final int MAX_CHECKED_CHATS = 150;

    public interface Listener {
        void onFound(TLGen_Chat chat, String label);

        void onDone();
    }

    private final int account;
    private final long userId;
    private final Listener listener;
    private final ArrayList<TLGen_Chat> queue = new ArrayList<>();
    private int index;
    private volatile boolean cancelled;
    private int requestId;

    private AlkuGramAdminChats(int account, long userId, Listener listener) {
        this.account = account;
        this.userId = userId;
        this.listener = listener;
    }

    /** Starts the check; UI thread. Call {@link #cancel()} when the profile closes. */
    public static AlkuGramAdminChats start(int account, long userId, Listener listener) {
        final AlkuGramAdminChats task = new AlkuGramAdminChats(account, userId, listener);
        task.collect();
        task.next();
        return task;
    }

    public void cancel() {
        cancelled = true;
        if (requestId != 0) {
            ConnectionsManager.getInstance(account).cancelRequest(requestId, false);
            requestId = 0;
        }
    }

    private static boolean isAdminChat(TLGen_Chat chat) {
        if (chat == null || chat.left || chat.kicked || chat.deactivated || chat.migrated_to != null) return false;
        return chat.creator || chat.admin_rights != null;
    }

    private void collect() {
        final MessagesController controller = MessagesController.getInstance(account);
        final HashSet<Long> seen = new HashSet<>();
        final ArrayList<TLGen_Dialog> dialogs = new ArrayList<>(controller.getAllDialogs());
        for (TLGen_Dialog dialog : dialogs) {
            if (dialog == null || dialog.id >= 0 || DialogObject.isEncryptedDialog(dialog.id)) continue;
            final TLGen_Chat chat = controller.getChat(-dialog.id);
            if (isAdminChat(chat) && seen.add(chat.id)) {
                queue.add(chat);
                if (queue.size() >= MAX_CHECKED_CHATS) break;
            }
        }
    }

    private void finish() {
        if (!cancelled) {
            AndroidUtilities.runOnUIThread(() -> {
                if (!cancelled) listener.onDone();
            });
        }
    }

    private void found(TLGen_Chat chat, String role) {
        final boolean broadcast = ChatObject.isChannelAndNotMegaGroup(chat);
        final String kind = broadcast ? alkuL("Канал", "Channel", "频道", "قناة") : alkuL("Группа", "Group", "群组", "مجموعة");
        final String label = kind + " · " + role;
        AndroidUtilities.runOnUIThread(() -> {
            if (!cancelled) listener.onFound(chat, label);
        });
    }

    private void next() {
        if (cancelled) return;
        if (index >= queue.size()) {
            finish();
            return;
        }
        final TLGen_Chat chat = queue.get(index++);
        final MessagesController controller = MessagesController.getInstance(account);
        final TLGen_User user = controller.getUser(userId);
        if (user == null) {
            finish();
            return;
        }
        if (ChatObject.isChannel(chat)) {
            final TLMethod_channels_getParticipant req = new TLMethod_channels_getParticipant();
            req.channel = controller.getInputChannel(chat.id);
            req.participant = controller.getInputPeer(user);
            requestId = ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
                requestId = 0;
                if (error != null && error.text != null && error.text.startsWith("FLOOD_WAIT")) {
                    finish();
                    return;
                }
                if (response instanceof TLGen_channels_ChannelParticipant) {
                    final TLRPC.ChannelParticipant p = ((TLGen_channels_ChannelParticipant) response).participant;
                    final String role = channelRole(p, ChatObject.isChannelAndNotMegaGroup(chat));
                    if (role != null) found(chat, role);
                }
                AndroidUtilities.runOnUIThread(this::next, 50);
            });
        } else {
            final TLGen_ChatFull cached = controller.getChatFull(chat.id);
            if (cached != null && cached.participants != null && !cached.participants.participants.isEmpty()) {
                checkBasicGroup(chat, cached.participants);
                AndroidUtilities.runOnUIThread(this::next);
                return;
            }
            final TLMethod_messages_getFullChat req = new TLMethod_messages_getFullChat();
            req.chat_id = chat.id;
            requestId = ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
                requestId = 0;
                if (response instanceof TLGen_messages_ChatFull) {
                    final TLGen_ChatFull full = ((TLGen_messages_ChatFull) response).full_chat;
                    if (full != null && full.participants != null) checkBasicGroup(chat, full.participants);
                }
                AndroidUtilities.runOnUIThread(this::next, 50);
            });
        }
    }

    private void checkBasicGroup(TLGen_Chat chat, TLGen_ChatParticipants participants) {
        for (TLRPC.ChatParticipant p : participants.participants) {
            if (p == null || p.user_id != userId) continue;
            final String role;
            if (p instanceof TLRPC.TL_chatParticipantCreator) {
                role = alkuL("владелец", "owner", "所有者", "مالك");
            } else if (p instanceof TLRPC.TL_chatParticipantAdmin) {
                role = alkuL("админ", "admin", "管理员", "مشرف");
            } else {
                role = alkuL("участник", "member", "成员", "عضو");
            }
            found(chat, role);
            return;
        }
    }

    private static String channelRole(TLRPC.ChannelParticipant p, boolean broadcast) {
        if (p == null || p instanceof TLRPC.TL_channelParticipantLeft) return null;
        if (p instanceof TLRPC.TL_channelParticipantCreator) return alkuL("владелец", "owner", "所有者", "مالك");
        if (p instanceof TLRPC.TL_channelParticipantAdmin) return alkuL("админ", "admin", "管理员", "مشرف");
        if (p instanceof TLRPC.TL_channelParticipantBanned) {
            final TLRPC.TL_chatBannedRights rights = p.banned_rights;
            if (p.left || rights != null && rights.view_messages) return alkuL("заблокирован", "banned", "已封禁", "محظور");
            return alkuL("ограничен", "restricted", "已限制", "مقيّد");
        }
        return broadcast ? alkuL("подписчик", "subscriber", "订阅者", "مشترك") : alkuL("участник", "member", "成员", "عضو");
    }
}
