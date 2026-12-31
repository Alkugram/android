/*
 * AlkuGram for Android — "Тройное нажатие": switch and three reaction slots (iOS Quick Reaction ▸ ТРОЙНОЕ НАЖАТИЕ).
 * Reactions are stored like on iOS: "b:<emoji>" (built-in) or "c:<document id>" (custom emoji).
 */

package org.telegram.ui.AlkuGram;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.SelectAnimatedEmojiDialog;

import java.util.ArrayList;
import java.util.List;

public class AlkuGramTripleTapActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int BUTTON_ENABLED = 1;
    private static final int BUTTON_SLOT = 10;

    private UniversalRecyclerView listView;
    private SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow popup;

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
        actionBar.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Тройное нажатие", "Triple Tap", "三连按", "الضغطة الثلاثية"));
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

    private static List<String> slots() {
        ArrayList<String> slots = new ArrayList<>(AlkuGramConfig.tripleTapReactions);
        while (slots.size() < 3) {
            slots.add("b:👍");
        }
        return slots.subList(0, 3);
    }

    public static String describe(String encoded) {
        if (encoded == null) {
            return "—";
        }
        if (encoded.startsWith("b:")) {
            return encoded.substring(2);
        }
        if (encoded.startsWith("c:")) {
            return org.telegram.messenger.AlkuGramLang.alkuL("Свой эмодзи", "Custom emoji", "自定义表情", "إيموجي مخصص");
        }
        return "—";
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(org.telegram.messenger.AlkuGramLang.alkuL("Тройное нажатие", "Triple Tap", "三连按", "الضغطة الثلاثية")));
        items.add(UItem.asCheck(BUTTON_ENABLED, org.telegram.messenger.AlkuGramLang.alkuL("Три реакции тройным нажатием", "Three Reactions on Triple Tap", "三击发送三种反应", "ثلاث تفاعلات بالنقر ثلاث مرات")).setChecked(AlkuGramConfig.tripleTapEnabled));
        if (AlkuGramConfig.tripleTapEnabled) {
            List<String> slots = slots();
            for (int i = 0; i < 3; i++) {
                items.add(UItem.asButton(BUTTON_SLOT + i, org.telegram.messenger.AlkuGramLang.alkuL("Реакция ", "Reaction ", "反应 ", "تفاعل ") + (i + 1), describe(slots.get(i))));
            }
        }
        items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Быстро нажмите на сообщение три раза, чтобы поставить все три реакции сразу. Несколько реакций на одно сообщение доступны с Telegram Premium.", "Quickly tap a message three times to add all three reactions at once. Several reactions on one message require Telegram Premium.", "快速点按消息三次可一次添加全部三种反应。一条消息多个反应需要 Telegram Premium。", "انقر الرسالة ثلاث مرات بسرعة لإضافة الثلاث تفاعلات دفعة واحدة. عدة تفاعلات على رسالة واحدة تتطلب Telegram Premium.")));
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == BUTTON_ENABLED) {
            AlkuGramConfig.toggle(AlkuGramConfig.KEY_TRIPLE_TAP_ENABLED);
        } else if (item.id >= BUTTON_SLOT && item.id < BUTTON_SLOT + 3) {
            showPicker(view, item.id - BUTTON_SLOT);
        }
    }

    private void setSlot(int index, String encoded) {
        ArrayList<String> slots = new ArrayList<>(slots());
        slots.set(index, encoded);
        AlkuGramConfig.setStringList(AlkuGramConfig.KEY_TRIPLE_TAP_REACTIONS, slots);
    }

    private void showPicker(View anchor, int index) {
        if (popup != null) {
            return;
        }
        SelectAnimatedEmojiDialog layout = new SelectAnimatedEmojiDialog(this, getContext(), false, null, SelectAnimatedEmojiDialog.TYPE_SET_DEFAULT_REACTION, null) {
            @Override
            protected void onEmojiSelected(View emojiView, Long documentId, TLRPC.Document document, TL_stars.TL_starGiftUnique gift, Integer until) {
                if (documentId != null) {
                    setSlot(index, "c:" + documentId);
                }
                if (popup != null) {
                    popup.dismiss();
                }
            }

            @Override
            protected void onReactionClick(ImageViewEmoji emoji, ReactionsLayoutInBubble.VisibleReaction reaction) {
                if (reaction != null && reaction.emojicon != null) {
                    setSlot(index, "b:" + reaction.emojicon);
                } else if (reaction != null && reaction.documentId != 0) {
                    setSlot(index, "c:" + reaction.documentId);
                }
                if (popup != null) {
                    popup.dismiss();
                }
            }
        };
        List<TLGen_AvailableReaction> available = MediaDataController.getInstance(currentAccount).getReactionsList();
        ArrayList<ReactionsLayoutInBubble.VisibleReaction> reactions = new ArrayList<>();
        for (TLGen_AvailableReaction available1 : available) {
            ReactionsLayoutInBubble.VisibleReaction reaction = new ReactionsLayoutInBubble.VisibleReaction();
            reaction.emojicon = available1.reaction;
            reactions.add(reaction);
        }
        layout.setRecentReactions(reactions);
        layout.setSaveState(3);
        popup = new SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow(layout, LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT) {
            @Override
            public void dismiss() {
                super.dismiss();
                popup = null;
            }
        };
        popup.showAsDropDown(anchor, 0, 0, Gravity.TOP | Gravity.RIGHT);
        popup.dimBehind();
    }
}
