/*
 * AlkuGram for Android — "Block / Unblock All Members" (iOS AlkuGramMassBlock): adds every visible member of a group or
 * channel to the account's own block list (contacts.block), not the chat's ban list. Exceptions come from AlkuGram
 * settings. The job runs as an AlkuGramBulkTask, so leaving the profile doesn't stop it.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import org.telegram.messenger.AlkuGramBulkTask;
import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;

public class AlkuGramMassBlock {

    private static final int PAGE = 200;
    private static final int MAX_MEMBERS = 10_000;

    /** Members can be listed: always in basic groups, in supergroups/channels when the member list is open to us. */
    public static boolean canMassBlock(TLGen_Chat chat, TLGen_ChatFull info) {
        if (chat == null) {
            return false;
        }
        if (!ChatObject.isChannel(chat)) {
            return true;
        }
        if (chat.creator || chat.admin_rights != null) {
            return true;
        }
        // A group that hides its members shows ordinary members only its admins, so there would be nobody to block.
        return chat.megagroup && info != null && info.can_view_participants && !info.participants_hidden;
    }

    public static void start(BaseFragment fragment, TLGen_Chat chat, TLGen_ChatFull info, boolean block) {
        if (fragment == null || chat == null || fragment.getParentActivity() == null) {
            return;
        }
        final int account = fragment.getCurrentAccount();
        final boolean[] cancelled = new boolean[1];
        final AlertDialog progress = new AlertDialog(fragment.getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER);
        progress.setOnCancelListener(d -> cancelled[0] = true);
        progress.setCanCancel(true);
        progress.show();

        final LinkedHashMap<Long, Boolean> members = new LinkedHashMap<>(); // user id → is admin
        final Runnable afterMembers = () -> loadBlocked(account, new HashSet<>(), 0, blocked -> {
            if (cancelled[0]) {
                return;
            }
            progress.dismiss();
            onTargetsReady(fragment, account, filter(account, members, blocked, block), block);
        });

        if (!ChatObject.isChannel(chat)) {
            if (info != null && info.participants != null) {
                for (TLRPC.ChatParticipant participant : info.participants.participants) {
                    final boolean admin = participant instanceof TLRPC.TL_chatParticipantCreator || participant instanceof TLRPC.TL_chatParticipantAdmin;
                    members.put(participant.user_id, admin);
                }
            }
            afterMembers.run();
        } else {
            loadChannelMembers(account, chat, 0, members, cancelled, afterMembers);
        }
    }

    private static void loadChannelMembers(int account, TLGen_Chat chat, int offset, LinkedHashMap<Long, Boolean> members, boolean[] cancelled, Runnable done) {
        final MessagesController controller = MessagesController.getInstance(account);
        final TLMethod_channels_getParticipants req = new TLMethod_channels_getParticipants();
        req.channel = controller.getInputChannel(chat);
        req.filter = new TLGen_ChannelParticipantsFilter_channelParticipantsRecent();
        req.offset = offset;
        req.limit = PAGE;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (cancelled[0]) {
                return;
            }
            int received = 0;
            final int before = members.size();
            if (response instanceof TLGen_channels_ChannelParticipants_channelParticipants) {
                final TLGen_channels_ChannelParticipants_channelParticipants res = (TLGen_channels_ChannelParticipants_channelParticipants) response;
                controller.putUsers(res.users, false);
                controller.putChats(res.chats, false);
                received = res.participants.size();
                for (TLRPC.ChannelParticipant participant : res.participants) {
                    final long id = MessageObject.getPeerId(participant.peer);
                    if (id > 0) {
                        final boolean admin = participant instanceof TLRPC.TL_channelParticipantCreator || participant instanceof TLRPC.TL_channelParticipantAdmin;
                        members.put(id, admin);
                    }
                }
            }
            // The server returns at most ~10k members of a chat this way; past that it repeats the same page.
            if (received < PAGE || members.size() == before || members.size() >= MAX_MEMBERS || offset + PAGE >= MAX_MEMBERS) {
                done.run();
            } else {
                loadChannelMembers(account, chat, offset + PAGE, members, cancelled, done);
            }
        }));
    }

    private interface BlockedCallback {
        void onLoaded(HashSet<Long> blocked);
    }

    /** The account's whole block list (contacts.getBlocked, paged until the end). */
    private static void loadBlocked(int account, HashSet<Long> blocked, int offset, BlockedCallback callback) {
        final TLMethod_contacts_getBlocked req = new TLMethod_contacts_getBlocked();
        req.offset = offset;
        req.limit = 100;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            int received = 0;
            final int before = blocked.size();
            if (response instanceof TLGen_contacts_Blocked) {
                final TLGen_contacts_Blocked res = (TLGen_contacts_Blocked) response;
                MessagesController.getInstance(account).putUsers(res.users, false);
                received = res.blocked.size();
                for (TLGen_PeerBlocked peer : res.blocked) {
                    blocked.add(MessageObject.getPeerId(peer.peer_id));
                }
            }
            if (received < req.limit || blocked.size() == before || offset > 100_000) {
                callback.onLoaded(blocked);
            } else {
                loadBlocked(account, blocked, offset + received, callback);
            }
        }));
    }

    private static ArrayList<TLGen_User> filter(int account, LinkedHashMap<Long, Boolean> members, HashSet<Long> blocked, boolean block) {
        final MessagesController controller = MessagesController.getInstance(account);
        final long selfId = UserConfig.getInstance(account).getClientUserId();
        final ContactsController contacts = ContactsController.getInstance(account);
        final ArrayList<TLGen_User> result = new ArrayList<>();
        for (java.util.Map.Entry<Long, Boolean> entry : members.entrySet()) {
            final long id = entry.getKey();
            final TLGen_User user = controller.getUser(id);
            if (user == null || id == selfId) {
                continue;
            }
            if (AlkuGramConfig.massBlockSkipAdmins && entry.getValue()) {
                continue;
            }
            if (AlkuGramConfig.massBlockSkipBots && user.bot) {
                continue;
            }
            if (AlkuGramConfig.massBlockSkipContacts && (user.contact || contacts.contactsDict.containsKey(id))) {
                continue;
            }
            // Only those not yet in the wanted state.
            if (blocked.contains(id) == block) {
                continue;
            }
            result.add(user);
        }
        return result;
    }

    private static void onTargetsReady(BaseFragment fragment, int account, ArrayList<TLGen_User> targets, boolean block) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
        if (targets.isEmpty()) {
            builder.setMessage(block
                ? alkuL("Некого блокировать: все участники уже заблокированы или попадают в исключения.", "Nobody to block: all members are already blocked or excluded.", "没有可屏蔽的人：所有成员已被屏蔽或在例外列表中。", "لا أحد لحظره: كل الأعضاء محظورون بالفعل أو مستثنون.")
                : alkuL("Некого разблокировать среди участников этого чата.", "Nobody to unblock among this chat’s members.", "此聊天的成员中没有可解除屏蔽的人。", "لا أحد لإلغاء حظره بين أعضاء هذه المحادثة."));
            builder.setPositiveButton(LocaleController.getString(R.string.OK), null);
            fragment.showDialog(builder.create());
            return;
        }
        builder.setTitle(block
            ? alkuL("Заблокировать " + targets.size() + " участников?", "Block " + targets.size() + " members?", "屏蔽 " + targets.size() + " 名成员？", "حظر " + targets.size() + " أعضاء؟")
            : alkuL("Разблокировать " + targets.size() + " участников?", "Unblock " + targets.size() + " members?", "取消屏蔽 " + targets.size() + " 名成员？", "إلغاء حظر " + targets.size() + " أعضاء؟"));
        builder.setMessage(block
            ? alkuL("Они попадут в ваш личный чёрный список: не смогут писать вам и звонить. Это не бан в группе.", "They’ll be added to your personal block list: they won’t be able to message or call you. This is not a ban in the group.", "他们将加入你的个人黑名单：无法给你发消息或打电话。这不是群组封禁。", "سيُضافون إلى قائمة حظرك الشخصية: لن يتمكنوا من مراسلتك أو الاتصال بك. هذا ليس حظرًا في المجموعة.")
            : alkuL("Участники этого чата будут убраны из вашего чёрного списка.", "This chat’s members will be removed from your block list.", "此聊天中的成员将从你的黑名单中移除。", "ستُزال أعضاء هذه المحادثة من قائمة الحظر."));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(block ? alkuL("Заблокировать", "Block", "屏蔽", "حظر") : alkuL("Разблокировать", "Unblock", "取消屏蔽", "إلغاء الحظر"), (d, w) -> run(account, targets, block));
        final AlertDialog dialog = builder.create();
        fragment.showDialog(dialog);
        if (block && dialog.getButton(AlertDialog.BUTTON_POSITIVE) instanceof android.widget.TextView) {
            ((android.widget.TextView) dialog.getButton(AlertDialog.BUTTON_POSITIVE)).setTextColor(Theme.getColor(Theme.key_text_RedBold));
        }
    }

    private static void run(int account, ArrayList<TLGen_User> targets, boolean block) {
        final MessagesController controller = MessagesController.getInstance(account);
        // One at a time with a pause, so Telegram doesn't answer with FLOOD_WAIT (and waits it out when it does).
        AlkuGramBulkTask.run(block ? alkuL("Блокировка участников", "Blocking members", "封禁成员", "حظر الأعضاء") : alkuL("Разблокировка участников", "Unblocking members", "解除成员封禁", "إلغاء حظر الأعضاء"),
            targets.size(), 350, (index, done) -> send(account, controller, targets.get(index), block, done),
            done -> {
                NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.blockedUsersDidLoad);
                return block ? alkuL("Заблокировано участников: " + done, "Members blocked: " + done, "已屏蔽成员：" + done, "أعضاء حُظروا: " + done) : alkuL("Разблокировано участников: " + done, "Members unblocked: " + done, "已取消屏蔽：" + done, "أعضاء أُلغي حظرهم: " + done);
            });
    }

    private static void send(int account, MessagesController controller, TLGen_User user, boolean block, Runnable done) {
        final org.telegram.tgnet.TLMethod<?> req;
        if (block) {
            final TLMethod_contacts_block r = new TLMethod_contacts_block();
            r.id = controller.getInputPeer(user);
            req = r;
        } else {
            final TLMethod_contacts_unblock r = new TLMethod_contacts_unblock();
            r.id = controller.getInputPeer(user);
            req = r;
        }
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (error != null && error.text != null && error.text.startsWith("FLOOD_WAIT_")) {
                int seconds = 5;
                try {
                    seconds = Integer.parseInt(error.text.substring("FLOOD_WAIT_".length()));
                } catch (Exception ignore) {
                }
                AndroidUtilities.runOnUIThread(() -> send(account, controller, user, block, done), Math.min(seconds, 600) * 1000L + 500);
                return;
            }
            if (error == null) {
                if (block) {
                    controller.blockePeers.put(user.id, 1);
                } else {
                    controller.blockePeers.delete(user.id);
                }
            }
            done.run();
        }));
    }
}
