/*
 * AlkuGram for Android — chat header button for the kept-alive chat activity.
 */

package org.telegram.ui.AlkuGram;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AlkuGramFakeActivity;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.ItemOptions;

/**
 * Header button of a chat: a menu with "печатает / выбирает стикер / записывает голосовое / …" that is
 * kept alive until switched off, plus the global "Всегда в сети" toggle. Works for chats and topics.
 */
public class AlkuGramActivityButton implements NotificationCenter.NotificationCenterDelegate {

    private final ChatActivity fragment;
    private final ActionBarMenuItem item;
    private int shownType = -2;

    public static boolean isSupported(ChatActivity fragment) {
        if (fragment.isReport() || fragment.getChatMode() != 0 && !fragment.isTopic) {
            return false;
        }
        TLRPC.User user = fragment.getCurrentUser();
        if (user != null) {
            return !UserObject.isUserSelf(user) && !UserObject.isReplyUser(user) && !UserObject.isService(user.id);
        }
        TLRPC.Chat chat = fragment.getCurrentChat();
        if (chat != null) {
            return !ChatObject.isChannelAndNotMegaGroup(chat) && !ChatObject.isMonoForum(chat);
        }
        return fragment.getCurrentEncryptedChat() != null;
    }

    public AlkuGramActivityButton(ChatActivity fragment, ActionBarMenu menu, int id) {
        this.fragment = fragment;
        item = menu.addItem(id, R.drawable.alkugram_header_activity);
        item.setContentDescription(org.telegram.messenger.AlkuGramLang.alkuL("Вечная активность", "Endless Activity", "持续在线", "نشاط دائم"));
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.alkuGramSettingsChanged);
        update();
    }

    public ActionBarMenuItem getItem() {
        return item;
    }

    public void destroy() {
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.alkuGramSettingsChanged);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.alkuGramSettingsChanged) {
            update();
        }
    }

    private int currentType() {
        return AlkuGramFakeActivity.get(fragment.getCurrentAccount(), fragment.getDialogId(), fragment.getThreadId());
    }

    public void update() {
        int type = currentType();
        if (type == shownType) {
            return;
        }
        shownType = type;
        item.setIcon(type >= 0 ? R.drawable.alkugram_header_activity_on : R.drawable.alkugram_header_activity);
    }

    public void openMenu() {
        final int account = fragment.getCurrentAccount();
        final long dialogId = fragment.getDialogId();
        final long threadId = fragment.getThreadId();
        final int current = currentType();

        ItemOptions options = ItemOptions.makeOptions(fragment, item);
        for (int type = 0; type < AlkuGramFakeActivity.COUNT; type++) {
            final int t = type;
            options.add(AlkuGramFakeActivity.icon(type), AlkuGramFakeActivity.title(type), () -> {
                AlkuGramFakeActivity.set(account, dialogId, threadId, t == current ? -1 : t);
            });
            if (type == current) {
                options.putCheck();
            }
        }
        if (current >= 0) {
            options.addGap();
            options.add(R.drawable.msg_cancel, org.telegram.messenger.AlkuGramLang.alkuL("Остановить активность", "Stop Activity", "停止活动", "إيقاف النشاط"), true, () -> {
                AlkuGramFakeActivity.set(account, dialogId, threadId, -1);
            });
        }
        options.addGap();
        final boolean alwaysOnline = AlkuGramConfig.alwaysOnline;
        options.add(org.telegram.messenger.AlkuGramLang.alkuL("Всегда в сети", "Always Online", "始终在线", "دائماً متصل"), AlkuGramConfig.ghostMode ? org.telegram.messenger.AlkuGramLang.alkuL("Не работает в режиме невидимки", "Doesn’t work in ghost mode", "隐身模式下不可用", "لا يعمل في وضع الشبح") : org.telegram.messenger.AlkuGramLang.alkuL("Для всех чатов", "For all chats", "适用于所有聊天", "لجميع المحادثات"), () -> {
            AlkuGramConfig.setAlwaysOnline(!alwaysOnline);
        });
        if (alwaysOnline) {
            options.putCheck();
        }
        options.setDismissWithButtons(true).show();
    }
}
