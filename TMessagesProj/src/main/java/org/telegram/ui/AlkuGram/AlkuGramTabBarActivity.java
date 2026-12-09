/*
 * AlkuGram for Android — "Нижняя панель" (iOS 13.2): Chats and Settings are always there; up to three more tabs or
 * chats, five in total. On Android News takes the place of Contacts.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AlkuGramTabBar;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.MainTabsActivity;

import java.util.ArrayList;

public class AlkuGramTabBarActivity extends BaseFragment {

    private static final int BUTTON_CONTACTS = 1;
    private static final int BUTTON_NEWS = 2;
    private static final int BUTTON_CALLS = 3;
    private static final int BUTTON_ADD_CHAT = 4;
    private static final int BUTTON_SEARCH = 5;
    private static final int BUTTON_CHAT = 100;

    private UniversalRecyclerView listView;

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(alkuL("Нижняя панель", "Bottom Bar", "底部栏", "الشريط السفلي"));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });
        FrameLayout contentView = new FrameLayout(context);
        listView = new UniversalRecyclerView(this, this::fillItems, this::onClick, this::onLongClick);
        listView.setSections();
        listView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray, resourceProvider));
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        actionBar.setAdaptiveBackground(listView);
        return fragmentView = contentView;
    }

    private String chatTitle(long dialogId) {
        if (dialogId == UserConfig.getInstance(currentAccount).getClientUserId()) {
            return LocaleController.getString(R.string.SavedMessages);
        }
        if (dialogId > 0) {
            final TLRPC.User user = getMessagesController().getUser(dialogId);
            return user != null ? UserObject.getUserName(user) : String.valueOf(dialogId);
        }
        final TLRPC.Chat chat = getMessagesController().getChat(-dialogId);
        return chat != null ? chat.title : String.valueOf(dialogId);
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final boolean contactsSlot = AlkuGramTabBar.contactsSlotShown();
        final boolean news = getMessagesController().newsFeedAllowed(); // what the bar shows (the server may offer News)
        final ArrayList<Long> chats = AlkuGramTabBar.chats();
        final int used = AlkuGramTabBar.tabsCount() + chats.size();

        items.add(UItem.asHeader(alkuL("Вкладки", "Tabs", "标签页", "علامات التبويب")));
        items.add(UItem.asCheck(BUTTON_CONTACTS, LocaleController.getString(R.string.MainTabsContacts)).setChecked(contactsSlot && !news));
        items.add(UItem.asCheck(BUTTON_NEWS, LocaleController.getString(R.string.NewsTitle)).setChecked(contactsSlot && news));
        items.add(UItem.asCheck(BUTTON_CALLS, LocaleController.getString(R.string.MainTabsCalls)).setChecked(AlkuGramTabBar.callsShown()));
        items.add(UItem.asShadow(alkuL("На Android «Новости» встают на место «Контактов».", "On Android, News takes the place of Contacts.", "在 Android 上，「新闻」会占据「联系人」的位置。", "على Android تحل «الأخبار» محل «جهات الاتصال».")));

        items.add(UItem.asCheck(BUTTON_SEARCH, alkuL("Кнопка поиска", "Search Button", "搜索按钮", "زر البحث")).setChecked(!AlkuGramConfig.getBoolean(AlkuGramConfig.KEY_HIDE_TAB_BAR_SEARCH)));
        items.add(UItem.asShadow(alkuL("Лупа справа от вкладок. Без неё поиск остаётся вверху экранов.", "The magnifier beside the tabs. Without it, search stays at the top of the screens.", "标签页右侧的放大镜。没有它时，搜索仍留在屏幕顶部。", "العدسة بجانب علامات التبويب. بدونها يبقى البحث أعلى الشاشات.")));

        items.add(UItem.asHeader(alkuL("Чаты на панели", "Chats on the Bar", "栏上的聊天", "الدردشات على الشريط")));
        for (int i = 0; i < chats.size(); i++) {
            final boolean fits = i < Math.max(0, AlkuGramTabBar.EXTRA_LIMIT - AlkuGramTabBar.tabsCount());
            items.add(UItem.asButton(BUTTON_CHAT + i, R.drawable.msg_openprofile, chatTitle(chats.get(i)),
                fits ? alkuL("убрать", "remove", "移除", "إزالة") : alkuL("не помещается", "doesn't fit", "放不下", "لا يتسع")));
        }
        if (used < AlkuGramTabBar.EXTRA_LIMIT) {
            items.add(UItem.asButton(BUTTON_ADD_CHAT, R.drawable.msg_add, alkuL("Добавить чат…", "Add a Chat…", "添加聊天…", "إضافة دردشة…")).accent());
        }
        items.add(UItem.asShadow(alkuL("«Чаты» и «Настройки» всегда на панели. Ещё до трёх вкладок или чатов — всего пять. Чат на панели открывается одним нажатием.", "Chats and Settings are always on the bar. Up to three more tabs or chats, five in total. A chat on the bar opens with one tap.", "「聊天」和「设置」始终在栏上。还可以再加最多三个标签或聊天，一共五个。栏上的聊天点一下就打开。", "«الدردشات» و«الإعدادات» دائمًا على الشريط. حتى ثلاث علامات أو دردشات إضافية — خمسة إجمالًا. دردشة على الشريط تُفتح بضغطة واحدة.")));
    }

    private void apply() {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.callTabsVisibleToggled);
        }
        if (listView != null) listView.adapter.update(true);
    }

    private boolean roomFor(int more) {
        if (AlkuGramTabBar.tabsCount() + AlkuGramTabBar.chats().size() + more > AlkuGramTabBar.EXTRA_LIMIT) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.error, alkuL("Не больше трёх вкладок или чатов — уберите что-нибудь.", "Three tabs or chats at most — remove one first.", "最多三个标签或聊天 — 请先移除一个。", "ثلاث علامات أو دردشات كحد أقصى — أزل واحدة أولًا.")).show();
            return false;
        }
        return true;
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        final boolean contactsSlot = AlkuGramTabBar.contactsSlotShown();
        final boolean news = getMessagesController().newsFeedAllowed(); // what the bar shows (the server may offer News)
        if (item.id == BUTTON_CONTACTS || item.id == BUTTON_NEWS) {
            final boolean wantsNews = item.id == BUTTON_NEWS;
            if (contactsSlot && news == wantsNews) {
                AlkuGramConfig.setBoolean(MainTabsActivity.KEY_HIDE_CONTACTS_TAB, true);
            } else {
                if (!contactsSlot && !roomFor(1)) return;
                AlkuGramConfig.setBoolean(MainTabsActivity.KEY_HIDE_CONTACTS_TAB, false);
                if (news != wantsNews) {
                    AlkuGramConfig.setBoolean(MainTabsActivity.KEY_NEWS_TAB, wantsNews);
                }
            }
            apply();
        } else if (item.id == BUTTON_CALLS) {
            final boolean shown = AlkuGramTabBar.callsShown();
            if (!shown && !roomFor(1)) return;
            AlkuGramConfig.setBoolean(MainTabsActivity.KEY_HIDE_CALLS_TAB, shown);
            apply();
        } else if (item.id == BUTTON_SEARCH) {
            AlkuGramConfig.toggle(AlkuGramConfig.KEY_HIDE_TAB_BAR_SEARCH);
            apply();
        } else if (item.id == BUTTON_ADD_CHAT) {
            if (!roomFor(1)) return;
            final Bundle args = new Bundle();
            args.putBoolean("onlySelect", true);
            args.putBoolean("allowGlobalSearch", false);
            args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_DEFAULT);
            final DialogsActivity picker = new DialogsActivity(args);
            picker.setDelegate((fragment, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
                if (dids.isEmpty()) return false;
                final long dialogId = dids.get(0).dialogId;
                if (DialogObject.isEncryptedDialog(dialogId)) return false;
                final ArrayList<Long> chats = AlkuGramTabBar.chats();
                if (!chats.contains(dialogId)) chats.add(dialogId);
                AlkuGramTabBar.setChats(chats);
                fragment.finishFragment();
                apply();
                return true;
            });
            presentFragment(picker);
        } else if (item.id >= BUTTON_CHAT) {
            final ArrayList<Long> chats = AlkuGramTabBar.chats();
            final int index = item.id - BUTTON_CHAT;
            if (index < chats.size()) {
                chats.remove(index);
                AlkuGramTabBar.setChats(chats);
                apply();
            }
        }
    }

    private boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
