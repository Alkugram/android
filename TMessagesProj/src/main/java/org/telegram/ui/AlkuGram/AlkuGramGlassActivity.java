/*
 * AlkuGram for Android — "Жидкое стекло" (Appearance): live glass on/off, blur behind panels, glass opacity and border.
 */

package org.telegram.ui.AlkuGram;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

public class AlkuGramGlassActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int BUTTON_LIQUID = 1;
    private static final int BUTTON_BLUR = 2;
    private static final int BUTTON_BORDER = 3;
    private static final int BUTTON_RESET = 4;

    private UniversalRecyclerView listView;

    private static String t(String ru, String en) {
        return org.telegram.messenger.AlkuGramLang.alkuL(ru, en);
    }

    private static String t(String ru, String en, String zh, String ar) {
        return org.telegram.messenger.AlkuGramLang.alkuL(ru, en, zh, ar);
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
        actionBar.setTitle(t("Жидкое стекло", "Liquid Glass", "液态玻璃", "زجاج سائل"));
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

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(t("Стекло", "Glass", "玻璃", "زجاج")));
        items.add(UItem.asCheck(BUTTON_LIQUID, t("Жидкое стекло", "Liquid glass", "液态玻璃", "الزجاج السائل")).setChecked(LiteMode.isEnabled(LiteMode.FLAG_LIQUID_GLASS)));
        items.add(UItem.asCheck(BUTTON_BLUR, t("Размытие за панелями", "Blur behind panels", "面板背后的模糊", "ضبابية خلف الألواح")).setChecked(SharedConfig.chatBlurEnabled()));
        items.add(UItem.asCheck(BUTTON_BORDER, t("Светлая обводка", "Light border", "浅色描边", "حد فاتح")).setChecked(AlkuGramConfig.glassBorder));
        items.add(UItem.asShadow(t("Жидкое стекло преломляет то, что под панелью, как в iOS 26. На слабых телефонах его можно выключить — останется обычное размытие.", "Liquid glass refracts what is under a panel, as in iOS 26. On slower phones turn it off to keep a plain blur.", "液态玻璃会像 iOS 26 那样折射面板下的内容。较慢的手机可以关掉，只保留普通模糊。", "الزجاج السائل يكسر ما تحت اللوح كما في iOS 26. على الهواتف الأبطأ يمكن إيقافه ليبقى ضباب عادي.")));

        items.add(UItem.asHeader(t("Прозрачность стекла", "Glass opacity", "玻璃透明度", "شفافية الزجاج")));
        final int value = AlkuGramConfig.glassOpacity > 0 ? AlkuGramConfig.glassOpacity : 85;
        items.add(UItem.asIntSlideView(1, 20, value, 100,
            v -> v + "%",
            v -> AlkuGramConfig.setInt(AlkuGramConfig.KEY_GLASS_OPACITY, v)));
        items.add(UItem.asButton(BUTTON_RESET, t("Как в Telegram", "As in Telegram", "与 Telegram 相同", "كما في Telegram"), AlkuGramConfig.glassOpacity > 0 ? "" : "✓"));
        items.add(UItem.asShadow(t("Чем меньше, тем сильнее просвечивает содержимое под шапкой, вкладками и полем ввода.", "Lower values let more of the content show through headers, tabs and the message field.", "数值越小，标题、标签和输入框下的内容透得越多。", "كلما قلّت القيمة ظهر المحتوى أكثر تحت الرأس والعلامات وحقل الرسالة.")));
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        switch (item.id) {
            case BUTTON_LIQUID:
                LiteMode.toggleFlag(LiteMode.FLAG_LIQUID_GLASS, !LiteMode.isEnabled(LiteMode.FLAG_LIQUID_GLASS));
                listView.adapter.update(true);
                break;
            case BUTTON_BLUR:
                LiteMode.toggleFlag(LiteMode.FLAG_CHAT_BLUR);
                listView.adapter.update(true);
                break;
            case BUTTON_BORDER:
                AlkuGramConfig.toggle(AlkuGramConfig.KEY_GLASS_BORDER);
                break;
            case BUTTON_RESET:
                AlkuGramConfig.setInt(AlkuGramConfig.KEY_GLASS_OPACITY, 0);
                break;
        }
    }
}
