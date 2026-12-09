/*
 * AlkuGram for Android — "Скрытые чаты" (iOS alkuGramHiddenChatsController): chats removed from the chat list. Opened by a
 * long press on the AlkuGram logo or from AlkuGram settings, always behind a fingerprint / the screen lock.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AlkuGramChatRules;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

public class AlkuGramHiddenChatsActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private UniversalRecyclerView listView;
    private final ArrayList<Long> dialogs = new ArrayList<>();

    /** Opens the list behind a fingerprint / the screen lock. */
    public static void open(BaseFragment from) {
        if (from == null) {
            return;
        }
        AlkuGramChatRules.authenticate(alkuL("Открыть скрытые чаты", "Open hidden chats", "打开隐藏聊天", "فتح المحادثات المخفية"), success -> {
            if (success) {
                from.presentFragment(new AlkuGramHiddenChatsActivity());
            }
        });
    }

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.alkuGramSettingsChanged);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.alkuGramSettingsChanged);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.alkuGramSettingsChanged && listView != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(alkuL("Скрытые чаты", "Hidden Chats", "隐藏聊天", "محادثات مخفية"));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });
        FrameLayout contentView = new FrameLayout(context);
        listView = new UniversalRecyclerView(this, this::fillItems, this::onClick, null);
        listView.setSections();
        listView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray, resourceProvider));
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        actionBar.setAdaptiveBackground(listView);
        return fragmentView = contentView;
    }

    /** Secret chats are shown by the other person's profile. */
    private long displayId(long dialogId) {
        if (DialogObject.isEncryptedDialog(dialogId)) {
            final TLRPC.EncryptedChat chat = getMessagesController().getEncryptedChat(DialogObject.getEncryptedChatId(dialogId));
            return chat != null ? chat.user_id : 0;
        }
        return dialogId;
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        dialogs.clear();
        for (long id : AlkuGramChatRules.dialogsWith(AlkuGramChatRules.HIDDEN)) {
            final long display = displayId(id);
            if (display > 0 && getMessagesController().getUser(display) != null || display < 0 && getMessagesController().getChat(-display) != null) {
                dialogs.add(id);
            }
        }
        items.add(UItem.asHeader(alkuL("Скрытые чаты", "Hidden chats", "隐藏聊天", "دردشات مخفية")));
        for (int i = 0; i < dialogs.size(); i++) {
            final UItem item = UItem.asFilterChat(true, displayId(dialogs.get(i)));
            item.id = 1000 + i;
            items.add(item);
        }
        items.add(UItem.asShadow(dialogs.isEmpty()
            ? alkuL("Скрытых чатов нет. Скрыть чат: профиль ▸ ⋮ ▸ AlkuGram ▸ «Скрыть чат».", "No hidden chats. To hide one: profile ▸ ⋮ ▸ AlkuGram ▸ “Hide Chat”.", "没有隐藏聊天。要隐藏：资料 ▸ ⋮ ▸ AlkuGram ▸「隐藏聊天」。", "لا توجد دردشات مخفية. للإخفاء: الملف ▸ ⋮ ▸ AlkuGram ▸ «إخفاء الدردشة».")
            : alkuL("Нажмите на чат, чтобы открыть его или вернуть в общий список. Сюда же можно попасть долгим нажатием на логотип AlkuGram в списке чатов.", "Tap a chat to open it or bring it back to the list. You can also get here by long-pressing the AlkuGram logo in the chat list.", "点按聊天以打开或将其移回列表。也可在聊天列表中长按 AlkuGram 标志进入此处。", "انقر محادثة لفتحها أو إعادتها إلى القائمة. يمكنك أيضًا الوصول هنا بالضغط مطولًا على شعار AlkuGram في قائمة المحادثات.")));
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        final int index = item.id - 1000;
        if (index < 0 || index >= dialogs.size() || getParentActivity() == null) {
            return;
        }
        final long dialogId = dialogs.get(index);
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), resourceProvider);
        builder.setItems(new CharSequence[] {
            alkuL("Открыть чат", "Open Chat", "打开聊天", "فتح المحادثة"),
            alkuL("Вернуть в список чатов", "Show in Chat List", "显示在聊天列表", "إظهار في قائمة المحادثات"),
        }, (d, which) -> {
            if (which == 0) {
                // The hidden list is already behind the lock: don't ask again for a locked chat.
                AlkuGramChatRules.markUnlocked(dialogId);
                final Bundle args = new Bundle();
                if (DialogObject.isEncryptedDialog(dialogId)) {
                    args.putInt("enc_id", DialogObject.getEncryptedChatId(dialogId));
                } else if (dialogId > 0) {
                    args.putLong("user_id", dialogId);
                } else {
                    args.putLong("chat_id", -dialogId);
                }
                presentFragment(new ChatActivity(args));
            } else {
                AlkuGramChatRules.set(AlkuGramChatRules.HIDDEN, false, dialogId);
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(builder.create());
    }
}
