/*
 * AlkuGram for Android — profile ▸ ⋮ ▸ "Администраторы" (iOS AlkuGramGroupAdmins.swift): the administrators of a group
 * or channel for any member, each with their title, and their rights on a tap. Telegram shows this list only to
 * administrators; channels.getParticipants with the admins filter answers ordinary members in most groups. Channels
 * usually refuse it to subscribers (CHAT_ADMIN_REQUIRED), which is said plainly.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AlkuGramLang.alkuL;
import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.TextUtils;
import android.widget.LinearLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.UserCell;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.Collections;

public class AlkuGramGroupAdmins {

    /** One row: the user, owner or not, the custom title and the rights (null for the owner and in basic groups). */
    private static final class Admin {
        TLGen_User user;
        boolean owner;
        String rank;
        TLRPC.TL_chatAdminRights rights;
        long promotedBy;
    }

    public static String title() {
        return alkuL("Администраторы", "Administrators", "管理员", "المسؤولون");
    }

    /** Groups and channels, not a channel's direct messages; basic groups need their member list. */
    public static boolean canShow(TLGen_Chat chat, TLGen_ChatFull chatInfo) {
        if (chat == null || ChatObject.isMonoForum(chat)) {
            return false;
        }
        if (ChatObject.isChannel(chat)) {
            return true;
        }
        return chatInfo != null && chatInfo.participants != null && chatInfo.participants.participants != null;
    }

    public static void show(BaseFragment fragment, TLGen_Chat chat, TLGen_ChatFull chatInfo) {
        if (fragment == null || fragment.getParentActivity() == null || chat == null) {
            return;
        }
        final int account = fragment.getCurrentAccount();
        final MessagesController controller = MessagesController.getInstance(account);
        if (!ChatObject.isChannel(chat)) {
            // A basic group: every member's role is already in its member list.
            final ArrayList<Admin> admins = new ArrayList<>();
            if (chatInfo != null && chatInfo.participants != null) {
                for (TLRPC.ChatParticipant participant : chatInfo.participants.participants) {
                    final boolean owner = participant instanceof TLRPC.TL_chatParticipantCreator;
                    if (!owner && !(participant instanceof TLRPC.TL_chatParticipantAdmin)) {
                        continue;
                    }
                    final TLGen_User user = controller.getUser(participant.user_id);
                    if (user == null) {
                        continue;
                    }
                    final Admin admin = new Admin();
                    admin.user = user;
                    admin.owner = owner;
                    admin.rank = participant.rank;
                    admins.add(admin);
                }
            }
            present(fragment, chat, admins);
            return;
        }

        final AlertDialog progress = new AlertDialog(fragment.getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER);
        progress.setCanCancel(true);
        final TLMethod_channels_getParticipants req = new TLMethod_channels_getParticipants();
        req.channel = controller.getInputChannel(chat.id);
        req.filter = new TLGen_ChannelParticipantsFilter_channelParticipantsAdmins();
        req.offset = 0;
        req.limit = 200;
        final int reqId = ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            try {
                progress.dismiss();
            } catch (Exception ignore) {
            }
            if (fragment.getParentActivity() == null) {
                return;
            }
            if (!(response instanceof TLGen_channels_ChannelParticipants_channelParticipants)) {
                final boolean adminOnly = error != null && "CHAT_ADMIN_REQUIRED".equals(error.text);
                final AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
                builder.setTitle(title());
                builder.setMessage(adminOnly
                    ? (ChatObject.isChannelAndNotMegaGroup(chat)
                        ? alkuL("Telegram показывает администраторов этого канала только им самим.", "Telegram shows this channel’s administrators only to the administrators.", "Telegram 只向管理员显示此频道的管理员。", "يعرض Telegram مسؤولي هذه القناة للمسؤولين فقط.")
                        : alkuL("Telegram показывает администраторов этой группы только им самим.", "Telegram shows this group’s administrators only to the administrators.", "Telegram 只向管理员显示此群组的管理员。", "يعرض Telegram مسؤولي هذه المجموعة للمسؤولين فقط."))
                    : alkuL("Не удалось загрузить список", "Couldn’t load the list", "无法加载列表", "تعذّر تحميل القائمة") + (error != null && !TextUtils.isEmpty(error.text) ? "\n" + error.text : ""));
                builder.setPositiveButton(LocaleController.getString(R.string.OK), null);
                fragment.showDialog(builder.create());
                return;
            }
            final TLGen_channels_ChannelParticipants_channelParticipants res = (TLGen_channels_ChannelParticipants_channelParticipants) response;
            controller.putUsers(res.users, false);
            controller.putChats(res.chats, false);
            final ArrayList<Admin> admins = new ArrayList<>();
            for (TLRPC.ChannelParticipant participant : res.participants) {
                final boolean owner = participant instanceof TLRPC.TL_channelParticipantCreator;
                if (!owner && !(participant instanceof TLRPC.TL_channelParticipantAdmin)) {
                    continue;
                }
                final long userId = participant.peer != null ? MessageObject.getPeerId(participant.peer) : participant.user_id;
                final TLGen_User user = controller.getUser(userId);
                if (user == null) {
                    continue;
                }
                final Admin admin = new Admin();
                admin.user = user;
                admin.owner = owner;
                admin.rank = participant.rank;
                admin.rights = owner ? null : participant.admin_rights;
                admin.promotedBy = participant.promoted_by;
                admins.add(admin);
            }
            present(fragment, chat, admins);
        }));
        progress.setOnCancelListener(d -> ConnectionsManager.getInstance(account).cancelRequest(reqId, true));
        fragment.showDialog(progress);
    }

    private static String role(Admin admin) {
        if (!TextUtils.isEmpty(admin.rank)) {
            return admin.rank;
        }
        return admin.owner ? alkuL("Владелец", "Owner", "所有者", "المالك") : alkuL("Администратор", "Admin", "管理员", "مسؤول");
    }

    private static void present(BaseFragment fragment, TLGen_Chat chat, ArrayList<Admin> admins) {
        final Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        // The owner first, then the others by name.
        Collections.sort(admins, (a, b) -> {
            if (a.owner != b.owner) {
                return a.owner ? -1 : 1;
            }
            return UserObject.getUserName(a.user).compareToIgnoreCase(UserObject.getUserName(b.user));
        });
        final Theme.ResourcesProvider resourcesProvider = fragment.getResourceProvider();
        final AlertDialog[] dialog = new AlertDialog[1];
        final LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(4), 0, dp(4));
        for (int i = 0; i < admins.size(); i++) {
            final Admin admin = admins.get(i);
            final UserCell cell = new UserCell(context, 16, 0, false, resourcesProvider);
            cell.setData(admin.user, null, role(admin), 0, i != admins.size() - 1);
            cell.setBackground(Theme.getSelectorDrawable(false));
            cell.setOnClickListener(v -> showRights(fragment, chat, admin));
            list.addView(cell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(title() + (admins.isEmpty() ? "" : " · " + admins.size()));
        if (admins.isEmpty()) {
            builder.setMessage(alkuL("Администраторов нет", "No administrators", "无管理员", "لا يوجد مشرفون"));
        } else {
            builder.setView(list);
        }
        builder.setNegativeButton(LocaleController.getString(R.string.Close), null);
        dialog[0] = builder.create();
        fragment.showDialog(dialog[0]);
    }

    private static void showRights(BaseFragment fragment, TLGen_Chat chat, Admin admin) {
        final Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final StringBuilder text = new StringBuilder();
        if (!TextUtils.isEmpty(admin.rank)) {
            text.append(alkuL("Должность", "Title", "职位", "المسمى الوظيفي")).append(": ").append(admin.rank).append('\n');
        }
        final boolean channel = ChatObject.isChannelAndNotMegaGroup(chat);
        if (admin.owner) {
            text.append(channel
                ? alkuL("Владелец канала: есть все права", "Channel owner: holds every right", "频道所有者：拥有全部权限", "مالك القناة: يملك كل الصلاحيات")
                : alkuL("Владелец группы: есть все права", "Group owner: holds every right", "群主：拥有全部权限", "مالك المجموعة: يملك كل الصلاحيات"));
        } else if (!ChatObject.isChannel(chat)) {
            text.append(alkuL("Администратор обычной группы: права в ней не настраиваются по отдельности", "Admin of a basic group: rights are not set one by one there", "普通群组的管理员：权限不单独设置", "مسؤول مجموعة عادية: لا تُضبط الصلاحيات فيها منفردة"));
        } else {
            if (admin.promotedBy != 0) {
                final TLGen_User by = MessagesController.getInstance(fragment.getCurrentAccount()).getUser(admin.promotedBy);
                if (by != null) {
                    text.append(alkuL("Назначил(а)", "Appointed by", "指定者", "عيّنه")).append(": ").append(UserObject.getUserName(by)).append('\n');
                }
            }
            final TLRPC.TL_chatAdminRights r = admin.rights != null ? admin.rights : new TLRPC.TL_chatAdminRights();
            if (text.length() > 0) {
                text.append('\n');
            }
            if (channel) {
                line(text, r.change_info, R.string.EditAdminChangeChannelInfo);
                line(text, r.post_messages, R.string.EditAdminPostMessages);
                line(text, r.edit_messages, R.string.EditAdminEditMessages);
                line(text, r.delete_messages, R.string.EditAdminDeleteMessages);
                line(text, r.post_stories, R.string.EditAdminPostStories);
                line(text, r.edit_stories, R.string.EditAdminEditStories);
                line(text, r.delete_stories, R.string.EditAdminDeleteStories);
                line(text, r.invite_users, R.string.EditAdminAddUsersViaLink);
                line(text, r.manage_direct_messages, R.string.EditAdminManageDirect);
                line(text, r.manage_call, R.string.StartVoipChatPermission);
                line(text, r.add_admins, R.string.EditAdminAddAdmins);
            } else {
                line(text, r.change_info, R.string.EditAdminChangeGroupInfo);
                line(text, r.delete_messages, R.string.EditAdminGroupDeleteMessages);
                line(text, r.ban_users, R.string.EditAdminBanUsers);
                line(text, r.invite_users, R.string.EditAdminAddUsersViaLink);
                line(text, r.manage_ranks, R.string.EditAdminEditTags);
                line(text, r.pin_messages, R.string.EditAdminPinMessages);
                if (chat.forum) {
                    line(text, r.manage_topics, R.string.ManageTopicsPermission);
                }
                line(text, r.post_stories, R.string.EditAdminPostStories);
                line(text, r.edit_stories, R.string.EditAdminEditStories);
                line(text, r.delete_stories, R.string.EditAdminDeleteStories);
                line(text, r.manage_call, R.string.StartVoipChatPermission);
                line(text, r.anonymous, R.string.EditAdminSendAnonymously);
                line(text, r.add_admins, R.string.EditAdminAddAdmins);
            }
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        builder.setTitle(UserObject.getUserName(admin.user));
        builder.setMessage(text.toString().trim());
        builder.setPositiveButton(LocaleController.getString(R.string.OK), null);
        // Over the list, which stays open for the next admin.
        builder.show();
    }

    private static void line(StringBuilder text, boolean has, int titleRes) {
        text.append(has ? "✅ " : "❌ ").append(LocaleController.getString(titleRes)).append('\n');
    }
}
