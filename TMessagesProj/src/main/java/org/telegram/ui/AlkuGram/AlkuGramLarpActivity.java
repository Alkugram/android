/*
 * AlkuGram for Android — LARP settings screen (iOS AlkuGramLarpController): badges and phone number on your own profile.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.SelectAnimatedEmojiDialog;

import java.util.ArrayList;

public class AlkuGramLarpActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int BUTTON_OFFICIAL = 1;
    private static final int BUTTON_BOT_BADGE = 2;
    private static final int BUTTON_ORGANIZATION = 3;
    private static final int BUTTON_PHONE_REAL = 10;
    private static final int BUTTON_PHONE_HIDDEN = 11;
    private static final int BUTTON_PHONE_CUSTOM = 12;
    private static final int BUTTON_PHONE_NUMBER = 13;

    private UniversalRecyclerView listView;
    private SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow emojiPopup;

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
        actionBar.setTitle("LARP");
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
        items.add(UItem.asHeader(org.telegram.messenger.AlkuGramLang.alkuL("Галочки", "Badges", "勾选标记", "علامات التحقق")));
        items.add(UItem.asCheck(BUTTON_OFFICIAL, org.telegram.messenger.AlkuGramLang.alkuL("Официальная галочка Telegram", "Official Telegram Badge", "Telegram 官方认证", "شارة Telegram الرسمية")).setChecked(AlkuGramConfig.larpOfficialBadge));
        items.add(UItem.asButton(BUTTON_BOT_BADGE, org.telegram.messenger.AlkuGramLang.alkuL("Галочка организации", "Organization Badge", "组织徽章", "شارة المؤسسة"), AlkuGramConfig.larpBotBadgeFileId != 0 ? org.telegram.messenger.AlkuGramLang.alkuL("Выбрана", "Selected", "已选", "محدّد") : org.telegram.messenger.AlkuGramLang.alkuL("Нет", "None", "无", "لا شيء")));
        if (AlkuGramConfig.larpBotBadgeFileId != 0) {
            items.add(UItem.asButton(BUTTON_ORGANIZATION, org.telegram.messenger.AlkuGramLang.alkuL("Организация", "Organization", "组织", "المؤسسة"), AlkuGramConfig.larpBotBadgeOrganization.isEmpty() ? "AlkuGram" : AlkuGramConfig.larpBotBadgeOrganization));
        }
        items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Галочка организации — любой премиум-эмодзи рядом с именем и подпись «verified by the organization» внизу профиля, как у верификации через ботов.", "The organization badge is any premium emoji next to your name plus the “verified by the organization” caption at the bottom of the profile, like bot verification.", "组织徽章是名字旁任意会员表情，加资料底部的“verified by the organization”说明，与机器人认证类似。", "شارة المنظمة أي رمز تعبيري مميز بجانب اسمك مع تسمية «verified by the organization» أسفل الملف، كتحقق البوتات.")));

        items.add(UItem.asHeader(org.telegram.messenger.AlkuGramLang.alkuL("Номер телефона", "Phone number", "电话号码", "رقم الهاتف")));
        items.add(UItem.asRadio(BUTTON_PHONE_REAL, org.telegram.messenger.AlkuGramLang.alkuL("Настоящий", "Real", "真实", "حقيقي")).setChecked(AlkuGramConfig.larpPhoneMode == 0));
        items.add(UItem.asRadio(BUTTON_PHONE_HIDDEN, org.telegram.messenger.AlkuGramLang.alkuL("Скрыть", "Hide", "隐藏", "إخفاء")).setChecked(AlkuGramConfig.larpPhoneMode == 1));
        items.add(UItem.asRadio(BUTTON_PHONE_CUSTOM, org.telegram.messenger.AlkuGramLang.alkuL("Свой номер", "Custom Number", "自定义号码", "رقم مخصص")).setChecked(AlkuGramConfig.larpPhoneMode == 2));
        if (AlkuGramConfig.larpPhoneMode == 2) {
            items.add(UItem.asButton(BUTTON_PHONE_NUMBER, org.telegram.messenger.AlkuGramLang.alkuL("Номер", "Number", "号码", "الرقم"), AlkuGramConfig.larpPhone.isEmpty() ? org.telegram.messenger.AlkuGramLang.alkuL("Не задан", "Not set", "未设置", "غير محدد") : AlkuGramConfig.larpPhone));
        }
        items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Всё это видно только вам на этом устройстве, в вашем профиле и настройках. Собеседники видят настоящий профиль. Удобно для скриншотов и стримов.", "All of this is visible only to you on this device, in your profile and settings. Others see your real profile. Handy for screenshots and streams.", "以上内容仅在本设备的你的资料和设置中对你可见。对方看到的是真实资料。便于截图和直播。", "كل هذا مرئي لك فقط على هذا الجهاز في ملفك وإعداداتك. يرى الآخرون ملفك الحقيقي. مفيد للقطات والبث.")));
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        switch (item.id) {
            case BUTTON_OFFICIAL:
                AlkuGramConfig.toggle(AlkuGramConfig.KEY_LARP_OFFICIAL_BADGE);
                break;
            case BUTTON_BOT_BADGE:
                if (AlkuGramConfig.larpBotBadgeFileId != 0) {
                    AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), resourceProvider);
                    builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Галочка организации", "Organization Badge", "组织徽章", "شارة المؤسسة"));
                    builder.setItems(new CharSequence[] { org.telegram.messenger.AlkuGramLang.alkuL("Выбрать другую", "Choose Another", "选择其他", "اختر أخرى"), org.telegram.messenger.AlkuGramLang.alkuL("Убрать галочку", "Remove Badge", "移除徽章", "إزالة الشارة") }, (dialog, which) -> {
                        if (which == 0) {
                            showEmojiPicker(view);
                        } else {
                            AlkuGramConfig.setLong(AlkuGramConfig.KEY_LARP_BOT_BADGE_FILE_ID, 0);
                        }
                    });
                    showDialog(builder.create());
                } else {
                    showEmojiPicker(view);
                }
                break;
            case BUTTON_ORGANIZATION:
                showInput(org.telegram.messenger.AlkuGramLang.alkuL("Организация", "Organization", "组织", "المؤسسة"), org.telegram.messenger.AlkuGramLang.alkuL("Название", "Name", "名称", "الاسم"), AlkuGramConfig.larpBotBadgeOrganization, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
                    value -> AlkuGramConfig.setString(AlkuGramConfig.KEY_LARP_BOT_BADGE_ORGANIZATION, value));
                break;
            case BUTTON_PHONE_REAL:
                AlkuGramConfig.setInt(AlkuGramConfig.KEY_LARP_PHONE_MODE, 0);
                break;
            case BUTTON_PHONE_HIDDEN:
                AlkuGramConfig.setInt(AlkuGramConfig.KEY_LARP_PHONE_MODE, 1);
                break;
            case BUTTON_PHONE_CUSTOM:
                AlkuGramConfig.setInt(AlkuGramConfig.KEY_LARP_PHONE_MODE, 2);
                break;
            case BUTTON_PHONE_NUMBER:
                showInput(org.telegram.messenger.AlkuGramLang.alkuL("Номер", "Number", "号码", "الرقم"), "+7 900 000 00 00", AlkuGramConfig.larpPhone, InputType.TYPE_CLASS_PHONE,
                    value -> AlkuGramConfig.setString(AlkuGramConfig.KEY_LARP_PHONE, value));
                break;
        }
    }

    private interface ValueCallback {
        void onValue(String value);
    }

    private void showInput(String title, String hint, String value, int inputType, ValueCallback callback) {
        Context context = getContext();
        EditTextBoldCursor field = new EditTextBoldCursor(context);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourceProvider));
        field.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText, resourceProvider));
        field.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourceProvider));
        field.setCursorSize(dp(20));
        field.setCursorWidth(1.5f);
        field.setLineColors(Theme.getColor(Theme.key_windowBackgroundWhiteInputField, resourceProvider), Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, resourceProvider), Theme.getColor(Theme.key_text_RedRegular, resourceProvider));
        field.setBackground(null);
        field.setHint(hint);
        field.setText(value);
        field.setInputType(inputType);
        field.setSingleLine(true);
        field.setSelection(field.length());
        FrameLayout container = new FrameLayout(context);
        container.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 40, Gravity.TOP, 24, 8, 24, 0));

        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourceProvider);
        builder.setTitle(title);
        builder.setView(container);
        builder.setPositiveButton(LocaleController.getString(R.string.Save), (dialog, which) -> callback.onValue(field.getText().toString().trim()));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        showDialog(dialog);
        field.requestFocus();
        AndroidUtilities.showKeyboard(field);
    }

    private void showEmojiPicker(View anchor) {
        if (emojiPopup != null || anchor == null) {
            return;
        }
        SelectAnimatedEmojiDialog popupLayout = new SelectAnimatedEmojiDialog(this, getContext(), false, null, SelectAnimatedEmojiDialog.TYPE_TOPIC_ICON, true, resourceProvider, 16) {
            @Override
            protected void onEmojiSelected(View emojiView, Long documentId, TLRPC.Document document, TL_stars.TL_starGiftUnique gift, Integer until) {
                long id = documentId != null ? documentId : document != null ? document.id : 0;
                if (id != 0) {
                    AlkuGramConfig.setLong(AlkuGramConfig.KEY_LARP_BOT_BADGE_FILE_ID, id);
                }
                if (emojiPopup != null) {
                    emojiPopup.dismiss();
                }
            }
        };
        popupLayout.setSelected(AlkuGramConfig.larpBotBadgeFileId == 0 ? null : AlkuGramConfig.larpBotBadgeFileId);
        emojiPopup = new SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow(popupLayout, LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT) {
            @Override
            public void dismiss() {
                super.dismiss();
                emojiPopup = null;
            }
        };
        emojiPopup.showAsDropDown(anchor, 0, 0, Gravity.TOP | Gravity.RIGHT);
        emojiPopup.dimBehind();
    }
}
