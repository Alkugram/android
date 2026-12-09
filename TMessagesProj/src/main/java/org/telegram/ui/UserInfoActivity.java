package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.replaceArrows;
import static org.telegram.messenger.AndroidUtilities.replaceSingleTag;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.Cells.TextCell.applyNewSpan;
import static org.telegram.ui.Components.Premium.LimitReachedBottomSheet.TYPE_ACCOUNTS;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Keep;

import org.telegram.PhoneFormat.PhoneFormat;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.BotWebViewVibrationEffect;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.FileLoader;
import org.telegram.ui.Components.ImageUpdater;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.SimpleActionBarDoneButton;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Business.BusinessChatbotController;
import org.telegram.ui.Business.ChatbotsActivity;
import org.telegram.ui.Business.LocationActivity;
import org.telegram.ui.Business.OpeningHoursActivity;
import org.telegram.ui.Cells.EditTextCell;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.IconBackgroundColors;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Premium.LimitReachedBottomSheet;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Objects;

public class UserInfoActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private EditTextCell firstNameEdit;
    private EditTextCell lastNameEdit;
    private EditTextCell bioEdit;

    private int bioInfoHash = Integer.MIN_VALUE;
    private CharSequence bioInfo;
    private CharSequence birthdayInfo;

    private ArrayList<TL_account.TL_connectedBot> bots = new ArrayList<>();

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.EditAccountInfo2);
    }

    private static final int done_button = 1;
    private SimpleActionBarDoneButton doneButton;

    public UniversalRecyclerView listView;

    @Override
    public boolean onFragmentCreate() {
        getNotificationCenter().addWeakObserver(this, NotificationCenter.userInfoDidLoad);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.privacyRulesUpdated);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.updateInterfaces);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.updatedChatbot);
        getContactsController().loadPrivacySettings();
        BusinessChatbotController.getInstance(currentAccount).load(null);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        getNotificationCenter().removeObserver(this, NotificationCenter.userInfoDidLoad);
        getNotificationCenter().removeObserver(this, NotificationCenter.privacyRulesUpdated);
        getNotificationCenter().removeObserver(this, NotificationCenter.updateInterfaces);
        getNotificationCenter().removeObserver(this, NotificationCenter.updatedChatbot);
        super.onFragmentDestroy();
        if (!wasSaved) {
            processDone(false);
        }
    }

    private void openBioSettings() {
        presentFragment(new PrivacyControlActivity(ContactsController.PRIVACY_RULES_TYPE_BIO, true));
    }

    private void updateBioInfo() {
        final int oldBioInfoHash = bioInfoHash;
        final boolean hasBio = bioEdit != null && !TextUtils.isEmpty(bioEdit.getText());
        if (!hasBio) {
            bioInfo = getString(R.string.EditProfileBioInfo2);
            bioInfoHash = Objects.hash(0);
        } else {
            final ArrayList<TLRPC.PrivacyRule> bioRules = getContactsController().getPrivacyRules(ContactsController.PRIVACY_RULES_TYPE_BIO);
            if (bioRules == null) {
                bioInfo = getString(R.string.Loading);
                bioInfoHash = Objects.hash(1);
            } else {
                int type = -1, currentType = -1;
                Boolean premium = null, miniapps = null;
                boolean hadAllowContacts = false;
                int currentPlus = 0, currentMinus = 0;
                for (int a = 0; a < bioRules.size(); a++) {
                    final TLRPC.PrivacyRule rule = bioRules.get(a);
                    if (rule instanceof TLRPC.TL_privacyValueAllowChatParticipants) {
                        final TLRPC.TL_privacyValueAllowChatParticipants privacyValueAllowChatParticipants = (TLRPC.TL_privacyValueAllowChatParticipants) rule;
                        for (int b = 0, N = privacyValueAllowChatParticipants.chats.size(); b < N; b++) {
                            final TLRPC.Chat chat = getMessagesController().getChat(privacyValueAllowChatParticipants.chats.get(b));
                            if (chat != null) {
                                currentPlus += Math.max(0, chat.participants_count - 1);
                            }
                        }
                    } else if (rule instanceof TLRPC.TL_privacyValueDisallowChatParticipants) {
                        final TLRPC.TL_privacyValueDisallowChatParticipants privacyValueDisallowChatParticipants = (TLRPC.TL_privacyValueDisallowChatParticipants) rule;
                        for (int b = 0, N = privacyValueDisallowChatParticipants.chats.size(); b < N; b++) {
                            final TLRPC.Chat chat = getMessagesController().getChat(privacyValueDisallowChatParticipants.chats.get(b));
                            if (chat != null) {
                                currentMinus += Math.max(0, chat.participants_count - 1);
                            }
                        }
                    } else if (rule instanceof TLRPC.TL_privacyValueAllowUsers) {
                        final TLRPC.TL_privacyValueAllowUsers privacyValueAllowUsers = (TLRPC.TL_privacyValueAllowUsers) rule;
                        currentPlus += privacyValueAllowUsers.users.size();
                    } else if (rule instanceof TLRPC.TL_privacyValueDisallowUsers) {
                        final TLRPC.TL_privacyValueDisallowUsers privacyValueDisallowUsers = (TLRPC.TL_privacyValueDisallowUsers) rule;
                        currentMinus += privacyValueDisallowUsers.users.size();
                    } else if (rule instanceof TLRPC.TL_privacyValueAllowAll) {
                        type = 0;
                    } else if (rule instanceof TLRPC.TL_privacyValueDisallowAll && !hadAllowContacts) {
                        type = 1;
                    } else if (rule instanceof TLRPC.TL_privacyValueAllowContacts) {
                        hadAllowContacts = true;
                        type = 2;
                    } else if (type == -1) {
                        if (rule instanceof TLRPC.TL_privacyValueAllowAll) {
                            type = 0;
                        } else if (rule instanceof TLRPC.TL_privacyValueDisallowAll && !hadAllowContacts) {
                            type = 1;
                        } else {
                            type = 2;
                        }
                    }
                }
                if (type == PrivacyControlActivity.TYPE_EVERYBODY || type == -1 && (currentMinus > 0 || miniapps != null && !miniapps)) {
                    currentType = PrivacyControlActivity.TYPE_EVERYBODY;
                } else if (type == PrivacyControlActivity.TYPE_CONTACTS || type == -1 && currentMinus > 0 && currentPlus > 0) {
                    currentType = PrivacyControlActivity.TYPE_CONTACTS;
                } else if (type == PrivacyControlActivity.TYPE_NOBODY || type == -1 && (currentPlus > 0 || miniapps != null && miniapps)) {
                    currentType = PrivacyControlActivity.TYPE_NOBODY;
                }

                if (currentType == PrivacyControlActivity.TYPE_EVERYBODY) {
                    if (currentMinus <= 0) {
                        bioInfo = replaceArrows(AndroidUtilities.replaceSingleTag(getString(R.string.EditProfileBioInfoEveryone), this::openBioSettings), true);
                    } else {
                        bioInfo = replaceArrows(AndroidUtilities.replaceSingleTag(formatString(R.string.EditProfileBioInfoEveryoneExcept, currentMinus), this::openBioSettings), true);
                    }
                } else if (currentType == PrivacyControlActivity.TYPE_CONTACTS) {
                    if (currentMinus <= 0 && currentPlus <= 0) {
                        bioInfo = replaceArrows(AndroidUtilities.replaceSingleTag(getString(R.string.EditProfileBioInfoContacts), this::openBioSettings), true);
                    } else {
                        String extra = "";
                        if (currentPlus > 0) {
                            extra += "+" + currentPlus;
                        }
                        if (currentMinus > 0) {
                            if (extra.length() > 0) extra += ", ";
                            extra += "-" + currentMinus;
                        }
                        bioInfo = replaceArrows(AndroidUtilities.replaceSingleTag(formatString(R.string.EditProfileBioInfoContactsExtra, extra), this::openBioSettings), true);
                    }
                } else if (currentType == PrivacyControlActivity.TYPE_EVERYBODY) {
                    if (currentPlus <= 0) {
                        bioInfo = replaceArrows(AndroidUtilities.replaceSingleTag(getString(R.string.EditProfileBioInfoNobody), this::openBioSettings), true);
                    } else {
                        bioInfo = replaceArrows(AndroidUtilities.replaceSingleTag(formatString(R.string.EditProfileBioInfoNobodyExcept, currentPlus), this::openBioSettings), true);
                    }
                } else {
                    bioInfo = AndroidUtilities.replaceSingleTag(getString(R.string.EditProfileBioInfoUnknown), this::openBioSettings);
                }
                bioInfoHash = Objects.hash(10 + currentType, currentPlus, currentMinus);
            }
        }
        if (oldBioInfoHash != bioInfoHash && listView != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        firstNameEdit = new EditTextCell(context, getString(R.string.EditProfileFirstName), false, false, -1, resourceProvider) {
            @Override
            protected void onTextChanged(CharSequence newText) {
                super.onTextChanged(newText);
                checkDone(true);
            }
        };
        firstNameEdit.setDivider(true);
        firstNameEdit.hideKeyboardOnEnter();
        lastNameEdit = new EditTextCell(context, getString(R.string.EditProfileLastName), false, false, -1, resourceProvider) {
            @Override
            protected void onTextChanged(CharSequence newText) {
                super.onTextChanged(newText);
                checkDone(true);
            }
        };
        lastNameEdit.hideKeyboardOnEnter();
        bioEdit = new EditTextCell(context, getString(R.string.EditProfileBioHint2), true, false, getMessagesController().getAboutLimit(), resourceProvider) {
            @Override
            protected void onTextChanged(CharSequence newText) {
                super.onTextChanged(newText);
                checkDone(true);
                updateBioInfo();
            }
        };
        bioEdit.setShowLimitWhenEmpty(true);
        updateBioInfo();
        bioInfo = AndroidUtilities.replaceSingleTag(getString(R.string.EditProfileBioInfo2), this::openBioSettings);

        super.createView(context);
        this.listView = super.listView;
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        listView.setClipToPadding(false);
        if (parentLayout != null && parentLayout.isRightLayout()) {
            simpleActionBar.setBackButtonImage(R.drawable.ic_ab_close);
        }

        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
            if (id == -1) {
                if (onBackPressed(true)) {
                    finishFragment();
                }
            } else if (id == done_button) {
                processDone(true);
            }
            }
        });
        doneButton = simpleActionBar.createDoneButton(done_button, LocaleController.getString(R.string.Save));
        checkDone(false);

        setValue();

        return fragmentView;
    }

    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    private static final int BUTTON_BIRTHDAY = 1;
    private static final int BUTTON_REMOVE_BIRTHDAY = 2;
    private static final int BUTTON_CHANNEL = 3;
    private static final int BUTTON_HOURS = 4;
    private static final int BUTTON_LOCATION = 5;
    private static final int BUTTON_AI = 6;
    private static final int INFO_PHONE = 7;
    private static final int INFO_USERNAME = 8;
    private static final int INFO_BIRTHDAY = 9;
    private static final int BUTTON_ADD_ACCOUNT = 10;
    private static final int BUTTON_LOGOUT = 11;
    private static final int BUTTON_ALKU_COLOR = 12;

    // region AlkuGram "Дизайн iOS": the edit screen laid out like iOS

    private final boolean alkuIos = org.telegram.messenger.AlkuGramConfig.iosDesign;
    private android.widget.LinearLayout alkuPhotoHeader;
    private org.telegram.ui.Components.BackupImageView alkuAvatarView;
    private final org.telegram.ui.Components.AvatarDrawable alkuAvatarDrawable = new org.telegram.ui.Components.AvatarDrawable();
    private ImageUpdater alkuImageUpdater;

    private static String alkuL(String ru, String en) {
        return org.telegram.messenger.AlkuGramLang.alkuL(ru, en);
    }

    private static String alkuL(String ru, String en, String zh, String ar) {
        return org.telegram.messenger.AlkuGramLang.alkuL(ru, en, zh, ar);
    }

    private View alkuPhotoHeader() {
        if (alkuPhotoHeader == null) {
            final Context context = getContext();
            alkuPhotoHeader = new android.widget.LinearLayout(context);
            alkuPhotoHeader.setOrientation(android.widget.LinearLayout.VERTICAL);
            alkuPhotoHeader.setGravity(Gravity.CENTER_HORIZONTAL);
            alkuAvatarView = new org.telegram.ui.Components.BackupImageView(context);
            alkuAvatarView.setRoundRadius(dp(50));
            alkuPhotoHeader.addView(alkuAvatarView, LayoutHelper.createLinear(100, 100, Gravity.CENTER_HORIZONTAL, 0, 4, 0, 10));
            final TextView change = new TextView(context);
            change.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
            change.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText));
            change.setGravity(Gravity.CENTER);
            change.setPadding(dp(12), dp(4), dp(12), dp(4));
            alkuPhotoHeader.addView(change, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
            final View.OnClickListener open = v -> alkuOpenPhotoMenu();
            alkuAvatarView.setOnClickListener(open);
            change.setOnClickListener(open);
            alkuPhotoHeader.setTag(change);
        }
        final TLRPC.User user = getUserConfig().getCurrentUser();
        alkuAvatarDrawable.setInfo(user);
        alkuAvatarView.setForUserOrChat(user, alkuAvatarDrawable);
        final boolean hasPhoto = user != null && user.photo != null && !(user.photo instanceof TLRPC.TL_userProfilePhotoEmpty);
        ((TextView) alkuPhotoHeader.getTag()).setText(hasPhoto ? alkuL("Изменить фотографию", "Change Profile Photo", "更换头像", "تغيير صورة الملف الشخصي") : alkuL("Выбрать фотографию", "Set Profile Photo", "设置头像", "تعيين صورة الملف الشخصي"));
        return alkuPhotoHeader;
    }

    private void alkuOpenPhotoMenu() {
        final TLRPC.User user = getUserConfig().getCurrentUser();
        if (user == null || getParentActivity() == null) {
            return;
        }
        if (alkuImageUpdater == null) {
            alkuImageUpdater = new ImageUpdater(true, ImageUpdater.FOR_TYPE_USER, true);
            alkuImageUpdater.setOpenWithFrontfaceCamera(true);
            alkuImageUpdater.parentFragment = this;
            alkuImageUpdater.setDelegate(new ImageUpdater.ImageUpdaterDelegate() {
                @Override
                public void didUploadPhoto(TLRPC.InputFile photo, TLRPC.InputFile video, double videoStartTimestamp, String videoPath, TLRPC.PhotoSize bigSize, TLRPC.PhotoSize smallSize, boolean isVideo, TLRPC.VideoSize emojiMarkup) {
                    AndroidUtilities.runOnUIThread(() -> alkuDidUploadPhoto(photo, video, videoStartTimestamp, smallSize, emojiMarkup));
                }
            });
        }
        final boolean hasPhoto = user.photo != null && user.photo.photo_big != null && !(user.photo instanceof TLRPC.TL_userProfilePhotoEmpty);
        alkuImageUpdater.openMenu(hasPhoto, () -> getMessagesController().deleteUserPhoto(null), dialog -> {}, 0);
    }

    private void alkuDidUploadPhoto(TLRPC.InputFile photo, TLRPC.InputFile video, double videoStartTimestamp, TLRPC.PhotoSize smallSize, TLRPC.VideoSize emojiMarkup) {
        if (photo == null && video == null && emojiMarkup == null) {
            if (smallSize != null && alkuAvatarView != null) {
                alkuAvatarView.setImage(ImageLocation.getForLocal(smallSize.location), "100_100", alkuAvatarDrawable, null);
            }
            return;
        }
        final TLRPC.TL_photos_uploadProfilePhoto req = new TLRPC.TL_photos_uploadProfilePhoto();
        if (photo != null) {
            req.file = photo;
            req.flags |= 1;
        }
        if (video != null) {
            req.video = video;
            req.flags |= 2;
            req.video_start_ts = videoStartTimestamp;
            req.flags |= 4;
        }
        if (emojiMarkup != null) {
            req.video_emoji_markup = emojiMarkup;
            req.flags |= 16;
        }
        getConnectionsManager().sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (error != null || !(response instanceof TLRPC.TL_photos_photo)) {
                return;
            }
            TLRPC.User user = getMessagesController().getUser(getUserConfig().getClientUserId());
            if (user == null) {
                user = getUserConfig().getCurrentUser();
                if (user == null) {
                    return;
                }
                getMessagesController().putUser(user, false);
            } else {
                getUserConfig().setCurrentUser(user);
            }
            final TLRPC.TL_photos_photo photos = (TLRPC.TL_photos_photo) response;
            final TLRPC.PhotoSize small = FileLoader.getClosestPhotoSizeWithSize(photos.photo.sizes, 150);
            final TLRPC.PhotoSize big = FileLoader.getClosestPhotoSizeWithSize(photos.photo.sizes, 800);
            user.photo = new TLRPC.TL_userProfilePhoto();
            user.photo.photo_id = photos.photo.id;
            if (small != null) {
                user.photo.photo_small = small.location;
            }
            if (big != null) {
                user.photo.photo_big = big.location;
            }
            getMessagesController().getDialogPhotos(user.id).addPhotoAtStart(photos.photo);
            final ArrayList<TLRPC.User> users = new ArrayList<>();
            users.add(user);
            getMessagesStorage().putUsersAndChats(users, null, false, true);
            final TLRPC.UserFull userFull = getMessagesController().getUserFull(getUserConfig().getClientUserId());
            if (userFull != null) {
                userFull.profile_photo = photos.photo;
                getMessagesStorage().updateUserInfo(userFull, false);
            }
            getNotificationCenter().postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_ALL);
            getNotificationCenter().postNotificationName(NotificationCenter.mainUserInfoChanged);
            getUserConfig().saveConfig(true);
            if (listView != null) {
                listView.adapter.update(true);
            }
        }));
    }

    private void alkuFillIos(ArrayList<UItem> items) {
        final TLRPC.User user = getUserConfig().getCurrentUser();
        items.add(UItem.asCustomShadow(alkuPhotoHeader(), 160));

        firstNameRow = items.size();
        items.add(UItem.asCustom(firstNameEdit));
        lastNameRow = items.size();
        items.add(UItem.asCustom(lastNameEdit));
        items.add(UItem.asShadow(-1, alkuL("Укажите имя и, если хотите, добавьте фотографию для Вашего профиля.", "Enter your name and add an optional profile photo.", "输入你的名字，并可选择添加头像。", "أدخل اسمك وأضف صورة ملف شخصي اختيارية.")));
        bioRow = items.size();
        items.add(UItem.asCustom(bioEdit));
        items.add(UItem.asShadow(bioInfo));

        birthdayRow = items.size();
        items.add(SettingsActivity.SettingCell.Factory.of(INFO_BIRTHDAY, IconBackgroundColors.BLUE.top, IconBackgroundColors.BLUE.bottom, R.drawable.filled_birthday, alkuL("День рождения", "Birthday", "生日", "تاريخ الميلاد"), null, birthday != null ? birthdayString(birthday) : alkuL("Добавить", "Add", "添加", "إضافة")));
        items.add(UItem.asShadow(birthdayInfo));

        if (user != null) {
            numberRow = items.size();
            items.add(SettingsActivity.SettingCell.Factory.of(INFO_PHONE, IconBackgroundColors.GREEN.top, IconBackgroundColors.GREEN.bottom, R.drawable.settings_calls, alkuL("Номер", "Phone Number", "手机号码", "رقم الهاتف"), null, PhoneFormat.getInstance().format("+" + user.phone)));
        }
        usernameRow = items.size();
        final String username = UserObject.getPublicUsername(user);
        items.add(SettingsActivity.SettingCell.Factory.of(INFO_USERNAME, 0xFF7A6CF2, 0xFF5B4BE0, R.drawable.filled_chatlist_mention, alkuL("Имя пользователя", "Username", "用户名", "اسم المستخدم"), null, username != null ? "@" + username : ""));
        items.add(SettingsActivity.SettingCell.Factory.of(BUTTON_ALKU_COLOR, 0xFF3AA2FF, 0xFF1B7CF2, R.drawable.menu_profile_colors, alkuL("Персональные цвета", "Your Color", "你的颜色", "لونك")));
        channelRow = items.size();
        items.add(SettingsActivity.SettingCell.Factory.of(BUTTON_CHANNEL, IconBackgroundColors.ORANGE.top, IconBackgroundColors.ORANGE.bottom, R.drawable.msg_filled_menu_channels, alkuL("Канал", "Channel", "频道", "قناة"), null, channel != null ? channel.title : alkuL("Добавить", "Add", "添加", "إضافة")));
        if (hadHours) {
            items.add(SettingsActivity.SettingCell.Factory.of(BUTTON_HOURS, IconBackgroundColors.ORANGE_DEEP.top, IconBackgroundColors.ORANGE_DEEP.bottom, R.drawable.filled_premium_hours, getString(R.string.EditProfileHours)));
        }
        if (hadLocation) {
            items.add(SettingsActivity.SettingCell.Factory.of(BUTTON_LOCATION, IconBackgroundColors.RED.top, IconBackgroundColors.RED.bottom, R.drawable.filled_location, getString(R.string.EditProfileLocation)));
        }
        String automation = alkuL("Выкл.", "Off", "关", "إيقاف");
        if (bots != null && !bots.isEmpty()) {
            final StringBuilder value = new StringBuilder();
            for (final TL_account.TL_connectedBot bot : bots) {
                final TLRPC.User botUser = MessagesController.getInstance(currentAccount).getUser(bot.bot_id);
                if (botUser != null) {
                    if (value.length() > 0) value.append(", ");
                    value.append(UserObject.getUserName(botUser));
                }
            }
            automation = value.toString();
        }
        items.add(SettingsActivity.SettingCell.Factory.of(BUTTON_AI, IconBackgroundColors.PURPLE.top, IconBackgroundColors.PURPLE.bottom, R.drawable.premium_ai_editor, alkuL("Автоматизация чатов", "Chat Automation", "聊天自动化", "أتمتة الدردشة"), null, automation));
        items.add(UItem.asShadow(-3, getString(R.string.EditProfileChatAutomationInfo)));

        if (UserConfig.getActivatedAccountsCount() < UserConfig.MAX_ACCOUNT_COUNT) {
            addAccountRow = items.size();
            items.add(InfoCell.Factory.of(BUTTON_ADD_ACCOUNT, R.drawable.outline_add_account, alkuL("Добавить аккаунт", "Add Another Account", "添加其他账号", "إضافة حساب آخر"), null, 0).accent());
            items.add(UItem.asShadow(null));
        }
        logoutRow = items.size();
        items.add(InfoCell.Factory.of(BUTTON_LOGOUT, R.drawable.msg_leave, alkuL("Выйти", "Log Out", "退出登录", "تسجيل الخروج"), null, 0).red());
        items.add(UItem.asShadow(-4, null));
    }

    // endregion

    private final ArrayList<Integer> accountNumbers = new ArrayList<>();
    private void updateAccounts() {
        accountNumbers.clear();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated() && currentAccount != a) {
                accountNumbers.add(a);
            }
        }
        org.telegram.messenger.AlkuGramAccountOrder.sort(accountNumbers); // AlkuGram: the user's account order
    }

    @Keep
    public int firstNameRow;
    @Keep
    public int lastNameRow;
    @Keep
    public int bioRow;
    @Keep
    public int birthdayRow;
    @Keep
    public int numberRow;
    @Keep
    public int usernameRow;
    @Keep
    public int channelRow;
    @Keep
    public int addAccountRow;
    @Keep
    public int logoutRow;

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        addAccountRow = -1;
        numberRow = -1;
        updateAccounts();
        if (alkuIos) {
            alkuFillIos(items);
            return;
        }

        items.add(UItem.asHeader(getString(R.string.EditProfileName)));
        firstNameRow = items.size();
        items.add(UItem.asCustom(firstNameEdit));
        lastNameRow = items.size();
        items.add(UItem.asCustom(lastNameEdit));
        items.add(UItem.asShadow(-1, null));
        bioRow = items.size();
        items.add(UItem.asCustom(bioEdit));
        items.add(UItem.asShadow(bioInfo));

        final TLRPC.User user = getUserConfig().getCurrentUser();
        items.add(UItem.asHeader(getString(R.string.EditAccountInfoHeader)));
        if (user != null) {
            numberRow = items.size();
            items.add(SettingsActivity.SettingCell.Factory.of(INFO_PHONE, IconBackgroundColors.GREEN.top, IconBackgroundColors.GREEN.bottom, R.drawable.settings_calls, PhoneFormat.getInstance().format("+" + user.phone), getString(R.string.TapToChangePhone)));
        }
        usernameRow = items.size();
        if (UserObject.getPublicUsername(user) != null) {
            items.add(SettingsActivity.SettingCell.Factory.of(INFO_USERNAME, IconBackgroundColors.ORANGE.top, IconBackgroundColors.ORANGE.bottom, R.drawable.filled_chatlist_mention, "@" + UserObject.getPublicUsername(user), getString(R.string.Username)));
        } else {
            items.add(SettingsActivity.SettingCell.Factory.of(INFO_USERNAME, IconBackgroundColors.ORANGE.top, IconBackgroundColors.ORANGE.bottom, R.drawable.filled_chatlist_mention, getString(R.string.AddUsername), null));
        }
        birthdayRow = items.size();
        if (birthday != null) {
            items.add(SettingsActivity.SettingCell.Factory.of(INFO_BIRTHDAY, IconBackgroundColors.BLUE.top, IconBackgroundColors.BLUE.bottom, R.drawable.filled_birthday, birthdayString(birthday), getString(R.string.ContactBirthday)));
        } else {
            items.add(SettingsActivity.SettingCell.Factory.of(INFO_BIRTHDAY, IconBackgroundColors.BLUE.top, IconBackgroundColors.BLUE.bottom, R.drawable.filled_birthday, getString(R.string.AddBirthday), null));
        }
        if (!getContactsController().getLoadingPrivacyInfo(ContactsController.PRIVACY_RULES_TYPE_BIRTHDAY)) {
            ArrayList<TLRPC.PrivacyRule> rules = getContactsController().getPrivacyRules(ContactsController.PRIVACY_RULES_TYPE_BIRTHDAY);
            if (rules != null && birthdayInfo == null) {
                String string = getString(R.string.EditProfileBirthdayInfoContacts);
                if (!rules.isEmpty()) {
                    for (int i = 0; i < rules.size(); ++i) {
                        if (rules.get(i) instanceof TLRPC.TL_privacyValueAllowContacts) {
                            string = getString(R.string.EditProfileBirthdayInfoContacts);
                            break;
                        }
                        if (rules.get(i) instanceof TLRPC.TL_privacyValueAllowAll || rules.get(i) instanceof TLRPC.TL_privacyValueDisallowAll) {
                            string = getString(R.string.EditProfileBirthdayInfo);
                        }
                    }
                }
                birthdayInfo = AndroidUtilities.replaceArrows(AndroidUtilities.replaceSingleTag(string, () -> {
                    presentFragment(new PrivacyControlActivity(PrivacyControlActivity.PRIVACY_RULES_TYPE_BIRTHDAY));
                }), true);
            }
        }
        items.add(UItem.asShadow(birthdayInfo));

        channelRow = items.size();
        if (channel == null) {
            items.add(SettingsActivity.SettingCell.Factory.of(BUTTON_CHANNEL, IconBackgroundColors.ORANGE.top, IconBackgroundColors.ORANGE.bottom, R.drawable.msg_filled_menu_channels, getString(R.string.EditProfileChannelTitle), null, getString(R.string.EditProfileChannelAdd)));
        } else {
            items.add(SettingsActivity.SettingCell.Factory.of(BUTTON_CHANNEL, IconBackgroundColors.ORANGE.top, IconBackgroundColors.ORANGE.bottom, R.drawable.msg_filled_menu_channels, getString(R.string.EditProfileChannelTitle), channel.title));
        }
        if (hadHours) {
            items.add(SettingsActivity.SettingCell.Factory.of(BUTTON_HOURS, IconBackgroundColors.ORANGE_DEEP.top, IconBackgroundColors.ORANGE_DEEP.bottom, R.drawable.filled_premium_hours, getString(R.string.EditProfileHours)));
        }
        if (hadLocation) {
            items.add(SettingsActivity.SettingCell.Factory.of(BUTTON_LOCATION, IconBackgroundColors.RED.top, IconBackgroundColors.RED.bottom, R.drawable.filled_location, getString(R.string.EditProfileLocation)));
        }
        if (bots != null && !bots.isEmpty()) {
            final StringBuilder value = new StringBuilder();
            for (final TL_account.TL_connectedBot bot : bots) {
                final TLRPC.User botUser = MessagesController.getInstance(currentAccount).getUser(bot.bot_id);
                if (botUser != null) {
                    if (value.length() > 0) value.append(", ");
                    value.append(UserObject.getUserName(botUser));
                }
            }
            items.add(SettingsActivity.SettingCell.Factory.of(BUTTON_AI, IconBackgroundColors.PURPLE.top, IconBackgroundColors.PURPLE.bottom, R.drawable.premium_ai_editor, getString(R.string.EditProfileChatAutomation), value));
        } else {
            items.add(SettingsActivity.SettingCell.Factory.of(BUTTON_AI, IconBackgroundColors.PURPLE.top, IconBackgroundColors.PURPLE.bottom, R.drawable.premium_ai_editor, applyNewSpan(getString(R.string.EditProfileChatAutomation))));
        }
        items.add(UItem.asShadow(-3, getString(R.string.EditProfileChatAutomationInfo)));
        final boolean hasAddAccount = UserConfig.getActivatedAccountsCount() < UserConfig.MAX_ACCOUNT_COUNT;
        if (hasAddAccount) {
            addAccountRow = items.size();
            items.add(InfoCell.Factory.of(BUTTON_ADD_ACCOUNT, R.drawable.outline_add_account, getString(R.string.AddAccount), null, 0).accent());
        }
        if (!accountNumbers.isEmpty()) {
            if (!hasAddAccount) {
                items.add(UItem.asHeader(getString(R.string.SettingsAccounts)));
            }
            for (int i = 0; i < accountNumbers.size(); ++i) {
                items.add(SettingsActivity.AccountCell.Factory.of(i, accountNumbers.get(i)));
            }
            if (!UserConfig.hasPremiumOnAccounts()) {
                final int moreAccounts = Math.max(0, UserConfig.getMaxAccountCount() - UserConfig.getActivatedAccountsCount());
                items.add(UItem.asShadow(
                    TextUtils.concat(
                        moreAccounts > 0 ? LocaleController.formatPluralStringComma("AddAccountInfo1", moreAccounts) + " " : "",
                        replaceSingleTag(LocaleController.formatPluralStringComma("AddAccountInfo2", UserConfig.getMaxAccountCount()), () -> {
                            presentFragment(new PremiumPreviewFragment("add_account"));
                        })
                    )
                ));
            } else {
                items.add(UItem.asShadow(null));
            }
        }
        logoutRow = items.size();
        items.add(InfoCell.Factory.of(BUTTON_LOGOUT, R.drawable.msg_leave, getString(R.string.LogOut), null, 0).red());
        items.add(UItem.asShadow(-4, null));
    }

    public static String birthdayString(TL_account.TL_birthday birthday) {
        if (birthday == null) {
            return "—";
        }
        if ((birthday.flags & 1) != 0) {
            Calendar calendar = Calendar.getInstance();
            calendar.set(Calendar.YEAR, birthday.year);
            calendar.set(Calendar.MONTH, birthday.month - 1);
            calendar.set(Calendar.DAY_OF_MONTH, birthday.day);
            return LocaleController.getInstance().getFormatterBoostExpired().format(calendar.getTimeInMillis());
        } else {
            Calendar calendar = Calendar.getInstance();
            calendar.set(Calendar.MONTH, birthday.month - 1);
            calendar.set(Calendar.DAY_OF_MONTH, birthday.day);
            return LocaleController.getInstance().getFormatterDayMonth().format(calendar.getTimeInMillis());
        }
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == BUTTON_ADD_ACCOUNT) {
            int freeAccounts = 0;
            Integer availableAccount = null;
            for (int a = UserConfig.MAX_ACCOUNT_COUNT - 1; a >= 0; a--) {
                if (!UserConfig.getInstance(a).isClientActivated()) {
                    freeAccounts++;
                    if (availableAccount == null) {
                        availableAccount = a;
                    }
                }
            }
            if (!UserConfig.hasPremiumOnAccounts()) {
                freeAccounts -= (UserConfig.MAX_ACCOUNT_COUNT - UserConfig.MAX_ACCOUNT_DEFAULT_COUNT);
            }
            if (freeAccounts > 0 && availableAccount != null) {
                presentFragment(new LoginActivity(availableAccount));
            } else if (!UserConfig.hasPremiumOnAccounts()) {
                showDialog(new LimitReachedBottomSheet(this, getContext(), TYPE_ACCOUNTS, currentAccount, null));
            }
        } else if (item.instanceOf(SettingsActivity.AccountCell.Factory.class)) {
            final int account = item.intValue;
            if (LaunchActivity.instance != null) {
                LaunchActivity.instance.switchToAccount(account, true);
            }
        } else if (item.id == BUTTON_BIRTHDAY || item.id == INFO_BIRTHDAY) {
            showDialog(AlertsCreator.createBirthdayPickerDialog(
                getContext(),
                getString(R.string.EditProfileBirthdayTitle),
                getString(R.string.EditProfileBirthdayButton),
                birthday,
                selectedBirthday -> {
                    birthday = selectedBirthday;
                    if (listView != null) {
                        listView.adapter.update(true);
                    }
                    checkDone(true);
                },
                null,
                false, birthday != null, getResourceProvider()
            ).create());
        } else if (item.id == BUTTON_REMOVE_BIRTHDAY) {
            birthday = null;
            if (listView != null) {
                listView.adapter.update(true);
            }
            checkDone(true);
        } else if (item.id == BUTTON_CHANNEL) {
            presentFragment(new ChooseChannelFragment(
                channels,
                (channel == null ? 0 : channel.id), chat -> {
                    if (channel == chat) return;
                    channel = chat;
                    if (chat != null) {
                        BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.EditProfileChannelSet)).show();
                    }
                    checkDone(true);
                    if (listView != null) {
                        listView.adapter.update(true);
                    }
                }
            ));
//            showDialog(new ChooseChannel(this, channels, (channel == null ? 0 : channel.id), chat -> {
//                if (channel == chat) return;
//                channel = chat;
//                checkDone(true);
//                if (listView != null) {
//                    listView.adapter.update(true);
//                }
//            }));
        } else if (item.id == BUTTON_LOCATION) {
            presentFragment(new LocationActivity());
        } else if (item.id == BUTTON_HOURS) {
            presentFragment(new OpeningHoursActivity());
        } else if (item.id == BUTTON_ALKU_COLOR) {
            presentFragment(new PeerColorActivity(0));
        } else if (item.id == BUTTON_AI) {
            presentFragment(new ChatbotsActivity());
        } else if (item.id == INFO_PHONE) {
            presentFragment(new ActionIntroActivity(ActionIntroActivity.ACTION_TYPE_CHANGE_PHONE_NUMBER));
        } else if (item.id == INFO_USERNAME) {
            presentFragment(new ChangeUsernameActivity());
        } else if (item.id == BUTTON_LOGOUT) {
            presentFragment(new LogoutActivity());
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.userInfoDidLoad) {
            setValue();
        } else if (id == NotificationCenter.updateInterfaces) {
            if (listView != null) {
                listView.adapter.update(true);
            }
        } else if (id == NotificationCenter.privacyRulesUpdated) {
            updateBioInfo();
            if (listView != null) {
                listView.adapter.update(true);
            }
        } else if (id == NotificationCenter.updatedChatbot) {
            final TL_account.connectedBots bots = BusinessChatbotController.getInstance(currentAccount).getValue();
            this.bots = bots != null && bots.connected_bots != null ? bots.connected_bots : new ArrayList<>();
            if (listView != null) {
                listView.adapter.update(true);
            }
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        channels.invalidate();
        channels.subscribe(() -> {
            if (listView != null) {
                listView.adapter.update(true);
            }
        });
        channels.fetch();
        birthdayInfo = null;
        if (listView != null) {
            listView.adapter.update(true);
        }
    }

    private String currentFirstName;
    private String currentLastName;
    private String currentBio;
    private TL_account.TL_birthday currentBirthday;
    private long currentChannel;

    private TL_account.TL_birthday birthday;
    private TLRPC.Chat channel;

    private boolean hadHours, hadLocation;

    private AdminedChannelsFetcher channels = new AdminedChannelsFetcher(currentAccount, true);

    private boolean valueSet;
    private void setValue() {
        if (valueSet) return;

        final long selfId = getUserConfig().getClientUserId();
        TLRPC.UserFull userFull = getMessagesController().getUserFull(selfId);
        if (userFull == null) {
            getMessagesController().loadUserInfo(getUserConfig().getCurrentUser(), true, getClassGuid());
            return;
        }

        TLRPC.User user = userFull.user;
        if (user == null) {
            user = getUserConfig().getCurrentUser();
        }

        if (user == null) {
            return;
        }

        firstNameEdit.setText(currentFirstName = user.first_name);
        lastNameEdit.setText(currentLastName = user.last_name);
        bioEdit.setText(currentBio = userFull.about);
        birthday = currentBirthday = userFull.birthday;
        if ((userFull.flags2 & 64) != 0) {
            currentChannel = userFull.personal_channel_id;
            channel = getMessagesController().getChat(currentChannel);
        } else {
            currentChannel = 0;
            channel = null;
        }
        hadHours = userFull.business_work_hours != null;
        hadLocation = userFull.business_location != null;
        checkDone(true);

        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
        valueSet = true;
    }

    public boolean hasChanges() {
        return (
            !TextUtils.equals(currentFirstName == null ? "" : currentFirstName, firstNameEdit.getText().toString()) ||
            !TextUtils.equals(currentLastName == null ? "" : currentLastName, lastNameEdit.getText().toString()) ||
            !TextUtils.equals(currentBio == null ? "" : currentBio, bioEdit.getText().toString()) ||
            !birthdaysEqual(currentBirthday, birthday) ||
            currentChannel != (channel != null ? channel.id : 0)
        );
    }

    public static boolean birthdaysEqual(TL_account.TL_birthday a, TL_account.TL_birthday b) {
        return !((a == null) == (b != null) || a != null && (a.day != b.day || a.month != b.month || a.year != b.year));
    }

    private void checkDone(boolean animated) {
        if (doneButton == null) return;
        final boolean hasChanges = hasChanges();
        doneButton.setActive(hasChanges, animated);
    }

    private boolean wasSaved = false;
    private int shiftDp = -4;
    private void processDone(boolean error) {
        if (doneButton.isLoading()) return;

        if (error && TextUtils.isEmpty(firstNameEdit.getText())) {
            BotWebViewVibrationEffect.APP_ERROR.vibrate();
            AndroidUtilities.shakeViewSpring(firstNameEdit, shiftDp = -shiftDp);
            return;
        }

        doneButton.setLoading(true, true);
        TLRPC.User user = getUserConfig().getCurrentUser();
        TLRPC.UserFull userFull = getMessagesController().getUserFull(getUserConfig().getClientUserId());
        if (user == null || userFull == null) return;

        ArrayList<TLObject> requests = new ArrayList<TLObject>();

        if (
            !TextUtils.isEmpty(firstNameEdit.getText()) &&
            (
                !TextUtils.equals(currentFirstName, firstNameEdit.getText().toString()) ||
                !TextUtils.equals(currentLastName, lastNameEdit.getText().toString()) ||
                !TextUtils.equals(currentBio, bioEdit.getText().toString())
            )
        ) {
            TL_account.updateProfile req1 = new TL_account.updateProfile();

            req1.flags |= 1;
            req1.first_name = user.first_name = firstNameEdit.getText().toString();

            req1.flags |= 2;
            req1.last_name = user.last_name = lastNameEdit.getText().toString();

            req1.flags |= 4;
            req1.about = userFull.about = bioEdit.getText().toString();
            userFull.flags = TextUtils.isEmpty(userFull.about) ? (userFull.flags & ~2) : (userFull.flags | 2);

            requests.add(req1);
        }

        TL_account.TL_birthday oldBirthday = userFull != null ? userFull.birthday : null;
        if (!birthdaysEqual(currentBirthday, birthday)) {
            TL_account.updateBirthday req = new TL_account.updateBirthday();
            if (birthday != null) {
                userFull.flags2 |= 32;
                userFull.birthday = birthday;
                req.flags |= 1;
                req.birthday = birthday;
            } else {
                userFull.flags2 &=~ 32;
                userFull.birthday = null;
            }
            requests.add(req);
            getMessagesController().invalidateContentSettings();

            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.premiumPromoUpdated);
        }

        if (currentChannel != (channel != null ? channel.id : 0)) {
            TL_account.updatePersonalChannel req = new TL_account.updatePersonalChannel();
            req.channel = MessagesController.getInputChannel(channel);
            if (channel != null) {
                userFull.flags |= 64;
                if (userFull.personal_channel_id != channel.id) {
                    userFull.personal_channel_message = 0;
                }
                userFull.personal_channel_id = channel.id;
            } else {
                userFull.flags &=~ 64;
                userFull.personal_channel_message = 0;
                userFull.personal_channel_id = 0;
            }
            requests.add(req);
        }

        if (requests.isEmpty()) {
            finishFragment();
            return;
        }

        final int[] requestsReceived = new int[] { 0 };
        for (int i = 0; i < requests.size(); ++i) {
            final TLObject req = requests.get(i);
            getConnectionsManager().sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
                if (err != null) {
                    doneButton.setLoading(false, true);
                    if (req instanceof TL_account.updateBirthday && err.text != null && err.text.startsWith("FLOOD_WAIT_")) {
                        if (getContext() != null) {
                            showDialog(
                                new AlertDialog.Builder(getContext(), resourceProvider)
                                    .setTitle(getString(R.string.PrivacyBirthdayTooOftenTitle))
                                    .setMessage(getString(R.string.PrivacyBirthdayTooOftenMessage))
                                    .setPositiveButton(getString(R.string.OK), null)
                                    .create()
                            );
                        }
                    } else {
                        BulletinFactory.showError(err);
                    }
                    if (req instanceof TL_account.updateBirthday) {
                        if (oldBirthday != null) {
                            userFull.flags |= 32;
                        } else {
                            userFull.flags &=~ 32;
                        }
                        userFull.birthday = oldBirthday;
                        getMessagesStorage().updateUserInfo(userFull, false);
                    }
                } else if (res instanceof TLRPC.TL_boolFalse) {
                    doneButton.setLoading(false, true);
                    BulletinFactory.of(this).createErrorBulletin(LocaleController.getString(R.string.UnknownError)).show();
                } else {
                    wasSaved = true;
                    requestsReceived[0]++;
                    if (requestsReceived[0] == requests.size()) {
                        finishFragment();
                    }
                }
            }), ConnectionsManager.RequestFlagDoNotWaitFloodWait);
        }
        getMessagesStorage().updateUserInfo(userFull, false);
        getUserConfig().saveConfig(true);

        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.mainUserInfoChanged);
        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_NAME);
    }

    public static class AdminedChannelsFetcher {
        public final int currentAccount;
        public final boolean for_personal;
        public AdminedChannelsFetcher(int currentAccount, boolean for_personal) {
            this.currentAccount = currentAccount;
            this.for_personal = for_personal;
        }

        public boolean loaded, loading;
        public final ArrayList<TLRPC.Chat> chats = new ArrayList<>();

        public void invalidate() {
            loaded = false;
        }

        public void fetch() {
            if (loaded || loading) return;
            loading = true;
            TLRPC.TL_channels_getAdminedPublicChannels req = new TLRPC.TL_channels_getAdminedPublicChannels();
            req.for_personal = for_personal;
            ConnectionsManager.getInstance(currentAccount).sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
                if (res instanceof TLRPC.messages_Chats) {
                    chats.clear();
                    chats.addAll(((TLRPC.messages_Chats) res).chats);
                }
                MessagesController.getInstance(currentAccount).putChats(chats, false);
                loading = false;
                loaded = true;
                for (Runnable callback : callbacks) {
                    callback.run();
                }
                callbacks.clear();
            }));
        }

        private ArrayList<Runnable> callbacks = new ArrayList<>();
        public void subscribe(Runnable whenDone) {
            if (loaded)
                whenDone.run();
            else
                callbacks.add(whenDone);
        }
    }

    private static class InfoCell extends LinearLayout implements Theme.Colorable {

        private final Theme.ResourcesProvider resourcesProvider;

        private final ImageView iconView;
        private final LinearLayout textLayout;
        private final TextView titleView;
        private final TextView subtitleView;
        private final ImageView icon2View;

        private boolean accent;
        private boolean red;

        public InfoCell(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            setOrientation(HORIZONTAL);

            this.resourcesProvider = resourcesProvider;

            iconView = new ImageView(context);
            iconView.setScaleType(ImageView.ScaleType.CENTER);
            addView(iconView, LayoutHelper.createLinear(40, 40, Gravity.CENTER_VERTICAL | Gravity.LEFT, 12, 0, 12, 0));

            textLayout = new LinearLayout(context);
            textLayout.setOrientation(LinearLayout.VERTICAL);
            textLayout.setPadding(0, dp(10), 0, dp(10));
            addView(textLayout, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f, Gravity.FILL_HORIZONTAL | Gravity.CENTER_VERTICAL, 0, 0, 32, 0));

            titleView = new TextView(context);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            textLayout.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.FILL_HORIZONTAL | Gravity.LEFT, 0, 0, 0, 0));

            subtitleView = new TextView(context);
            subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            textLayout.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.FILL_HORIZONTAL | Gravity.LEFT, 0, 4.33f, 0, 0));

            icon2View = new ImageView(context);
            icon2View.setScaleType(ImageView.ScaleType.CENTER);
            addView(icon2View, LayoutHelper.createLinear(40, 40, Gravity.CENTER_VERTICAL | Gravity.RIGHT, 12, 0, 12, 0));
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(
                MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
                heightMeasureSpec
            );
        }

        private int appliedIconColor;

        @Override
        public void updateColors() {
            final int iconColor = Theme.getColor(red ? Theme.key_text_RedBold : accent ? Theme.key_windowBackgroundWhiteBlueText : Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
            if (iconColor != appliedIconColor || iconView.getColorFilter() == null || icon2View.getColorFilter() == null) {
                appliedIconColor = iconColor;
                iconView.setColorFilter(new PorterDuffColorFilter(iconColor, PorterDuff.Mode.SRC_IN));
                icon2View.setColorFilter(new PorterDuffColorFilter(iconColor, PorterDuff.Mode.SRC_IN));
            }
            titleView.setTextColor(Theme.getColor(red ? Theme.key_text_RedRegular : accent ? Theme.key_windowBackgroundWhiteBlueText : Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
            subtitleView.setTextColor(Theme.getColor(red ? Theme.key_text_RedRegular : accent ? Theme.key_windowBackgroundWhiteBlueText : Theme.key_windowBackgroundWhiteGrayText, resourcesProvider));
        }

        public void set(int icon, CharSequence title, CharSequence subtitle, boolean accent, boolean red, int icon2) {
            this.accent = accent;
            this.red = red;
            iconView.setImageResource(icon);
            if (icon2 != 0) {
                icon2View.setVisibility(View.VISIBLE);
                icon2View.setImageResource(icon2);
            } else {
                icon2View.setVisibility(View.GONE);
            }
            titleView.setText(title);
            subtitleView.setText(subtitle);
            subtitleView.setVisibility(TextUtils.isEmpty(subtitle) ? View.GONE : View.VISIBLE);
            final int p = dp(TextUtils.isEmpty(subtitle) ? 15 : 10);
            textLayout.setPadding(0, p, 0, p);
            updateColors();
        }

        public static class Factory extends UItem.UItemFactory<InfoCell> {
            static { setup(new Factory()); }

            @Override
            public InfoCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
                return new InfoCell(context, resourcesProvider);
            }

            @Override
            public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
                ((InfoCell) view).set(item.iconResId, item.text, item.subtext, item.accent, item.red, item.intValue);
            }

            public static UItem of(int id, int icon, CharSequence title, CharSequence subtitle, int icon2) {
                final UItem item = UItem.ofFactory(Factory.class);
                item.id = id;
                item.iconResId = icon;
                item.text = title;
                item.subtext = subtitle;
                item.intValue = icon2;
                return item;
            }
        }
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }
}
