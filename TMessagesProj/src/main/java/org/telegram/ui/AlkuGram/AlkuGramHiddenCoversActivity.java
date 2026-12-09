/*
 * AlkuGram for Android: Settings ▸ AlkuGram ▸ Слова-прикрытия (iOS 270). What the chat sees instead of a hidden
 * text: matched to its meaning or picked at random, with editable word lists per group.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AlkuGramHidden;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;
import java.util.Arrays;

public class AlkuGramHiddenCoversActivity extends BaseFragment {

    private static final int BUTTON_MATCH = 1;
    private static final int BUTTON_RESET = 2;
    private static final int BUTTON_POOL = 100;

    private UniversalRecyclerView listView;

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(alkuL("Прикрытие", "Cover Text", "遮盖文字", "نص التغطية"));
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
        items.add(UItem.asCheck(BUTTON_MATCH, alkuL("Подбирать по смыслу", "Match the Meaning", "按语义匹配", "مطابقة المعنى")).setChecked(AlkuGramHidden.matchCovers()));
        items.add(UItem.asShadow(alkuL("На вопрос в чате появится «хм» или «🤔», на «привет» — «привет», на шутку — «😂». Подсказка о смысле при этом немного видна всем. Выключите, чтобы слово выбиралось из всех групп случайно. Одно и то же слово два раза подряд в чате не повторяется.", "A question shows as “hmm” or “🤔”, a “hi” as “hi”, a joke as “😂”. Everyone sees that hint of meaning. Turn off to pick a word from all groups at random. The same word never appears twice in a row in a chat.", "问题会显示为「嗯」或「🤔」，「你好」显示为「你好」，笑话显示为「😂」。所有人都能看到这种含义提示。关闭后从所有分组中随机选词。同聊天中同一词不会连续出现两次。", "السؤال يظهر «هم» أو «🤔»، و«مرحبًا» كـ«مرحبًا»، والنكتة «😂». يرى الجميع لمحة المعنى. أوقف التشغيل لاختيار كلمة عشوائيًا من كل المجموعات. لا تتكرر نفس الكلمة مرتين متتاليتين في المحادثة.")));
        items.add(UItem.asHeader(alkuL("Слова-прикрытия", "Cover Words", "掩护词", "كلمات التمويه")));
        AlkuGramHidden.CoverMood[] moods = AlkuGramHidden.CoverMood.values();
        for (int i = 0; i < moods.length; i++) {
            AlkuGramHidden.CoverMood mood = moods[i];
            String label = TextUtils.join(", ", AlkuGramHidden.coverWords(mood));
            if (AlkuGramHidden.isCustomCoverWords(mood)) {
                label = alkuL("Свои: ", "Custom: ", "自定义: ", "مخصص: ") + label;
            }
            UItem item = UItem.asButton(BUTTON_POOL + i, mood.title(), "");
            item.subtext = label;
            items.add(item);
        }
        items.add(UItem.asShadow(alkuL("Нажмите на группу, чтобы изменить слова: через запятую. Пустое поле вернёт стандартные.", "Tap a group to change its words, separated by commas. An empty field restores the defaults.", "点按分组可修改词语，用逗号分隔。留空则恢复默认。", "انقر مجموعة لتغيير كلماتها، مفصولة بفواصل. الحقل الفارغ يستعيد الافتراضي.")));
        if (AlkuGramHidden.hasCustomCoverWords()) {
            items.add(UItem.asButton(BUTTON_RESET, alkuL("Вернуть стандартные слова", "Restore Default Words", "恢复默认词组", "استعادة الكلمات الافتراضية")).red());
            items.add(UItem.asShadow(null));
        }
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == BUTTON_MATCH) {
            boolean value = !AlkuGramHidden.matchCovers();
            AlkuGramHidden.setMatchCovers(value);
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(value);
            }
        } else if (item.id == BUTTON_RESET) {
            AlkuGramHidden.resetCoverWords();
            listView.adapter.update(true);
        } else if (item.id >= BUTTON_POOL) {
            edit(AlkuGramHidden.CoverMood.values()[item.id - BUTTON_POOL]);
        }
    }

    private void edit(AlkuGramHidden.CoverMood mood) {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        final EditTextBoldCursor field = new EditTextBoldCursor(context);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourceProvider));
        field.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resourceProvider));
        field.setHintText(TextUtils.join(", ", mood.defaultWords()));
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setBackground(null);
        field.setLineColors(Theme.getColor(Theme.key_dialogInputField, resourceProvider), Theme.getColor(Theme.key_dialogInputFieldActivated, resourceProvider), Theme.getColor(Theme.key_text_RedBold, resourceProvider));
        field.setCursorColor(Theme.getColor(Theme.key_dialogTextBlack, resourceProvider));
        field.setText(TextUtils.join(", ", AlkuGramHidden.coverWords(mood)));
        field.setSelection(field.length());
        FrameLayout container = new FrameLayout(context);
        container.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 24, 6, 24, 0));
        AlertDialog.Builder b = new AlertDialog.Builder(context, resourceProvider);
        b.setTitle(mood.title());
        b.setView(container);
        b.setPositiveButton(alkuL("Сохранить", "Save", "保存", "حفظ"), (d, w) -> {
            String value = field.getText() != null ? field.getText().toString() : "";
            AlkuGramHidden.setCoverWords(mood, Arrays.asList(value.split("[,\n]")));
            listView.adapter.update(true);
        });
        b.setNegativeButton(alkuL("Отмена", "Cancel", "取消", "إلغاء"), null);
        AlertDialog dialog = b.create();
        showDialog(dialog);
        AndroidUtilities.runOnUIThread(() -> {
            field.requestFocus();
            AndroidUtilities.showKeyboard(field);
        }, 200);
    }
}
