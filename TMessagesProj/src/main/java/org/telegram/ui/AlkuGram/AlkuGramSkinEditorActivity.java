/*
 * AlkuGram for Android — the editor of the chosen skin (Appearance ▸ Skin ▸ Create, or Edit on a card): colors of the
 * theme on the screen, bubbles, the chat background, glass and the font. Every change is saved in the skin's manifest
 * and shown at once; pages and tab icons are edited on a computer (Export, then Import).
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Parcelable;
import android.text.InputFilter;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AlkuGramFonts;
import org.telegram.messenger.AlkuGramLang;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Cells.ThemePreviewMessagesCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ColorPicker;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;

public class AlkuGramSkinEditorActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int REQUEST_PICTURE = 0x5a2;
    private static final int MENU_EXPORT = 1, MENU_THEME = 2;
    private static final int BUTTON_NAME = 1, BUTTON_BUBBLE_OUT = 2, BUTTON_WALLPAPER = 3, BUTTON_FONT = 4, BUTTON_RADIUS_RESET = 5,
            BUTTON_GLASS_RESET = 6, BUTTON_RESET = 7, BUTTON_RESTART = 8, BUTTON_COLOR = 100;

    /** The single colors in the editor's order, with the key that shows what the app takes when the skin names none. */
    private static final String[] COLORS = {
            AlkuGramSkinStyle.ACCENT, AlkuGramSkinStyle.BACKGROUND, AlkuGramSkinStyle.CARD, AlkuGramSkinStyle.TEXT, AlkuGramSkinStyle.SECONDARY,
            AlkuGramSkinStyle.BUBBLE_IN, AlkuGramSkinStyle.BUBBLE_IN_TEXT, AlkuGramSkinStyle.BUBBLE_OUT_TEXT};
    private static final int[] SHOWN = {
            Theme.key_windowBackgroundWhiteBlueText, Theme.key_windowBackgroundGray, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhiteBlackText,
            Theme.key_windowBackgroundWhiteGrayText2, Theme.key_chat_inBubble, Theme.key_chat_messageTextIn, Theme.key_chat_messageTextOut};
    private static final int FIRST_BUBBLE = 5;

    private AlkuGramSkins.Skin skin;
    private UniversalRecyclerView listView;
    private ThemePreviewMessagesCell preview;
    private FrameLayout previewHolder;
    private final Runnable savePresets = () -> save(null, null, false, null);

    private static String t(String ru, String en, String zh, String ar) {
        return AlkuGramLang.alkuL(ru, en, zh, ar);
    }

    private static String title(int color) {
        switch (color) {
            case 0: return t("Акцент", "Accent", "强调色", "لون التمييز");
            case 1: return t("Фон", "Background", "背景", "الخلفية");
            case 2: return t("Карточки и панели", "Cards and panels", "卡片和面板", "البطاقات واللوحات");
            case 3: return t("Текст", "Text", "文字", "النص");
            case 4: return t("Второстепенный текст", "Secondary text", "次要文字", "نص ثانوي");
            case 5: return t("Входящие", "Incoming", "收到的消息", "الواردة");
            case 6: return t("Текст входящих", "Incoming text", "收到消息的文字", "نص الواردة");
            default: return t("Текст исходящих", "Outgoing text", "发出消息的文字", "نص الصادرة");
        }
    }

    @Override
    public boolean onFragmentCreate() {
        skin = AlkuGramSkins.current();
        if (!skin.isImported()) {
            return false;
        }
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.didSetNewTheme);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.didSetNewWallpapper);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.didSetNewTheme);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.didSetNewWallpapper);
        if (presetsChanged) {
            AndroidUtilities.cancelRunOnUIThread(savePresets);
            savePresets.run();
        }
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (listView == null) {
            return;
        }
        if (id == NotificationCenter.didSetNewTheme) {
            recolor();
        } else if (preview != null) {
            preview.invalidate();
        }
    }

    @Override
    public View createView(Context context) {
        Theme.createChatResources(context, false);
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(skin.name);
        actionBar.createMenu().addItem(MENU_THEME, R.drawable.msg_theme).setContentDescription(t("Светлая или тёмная тема", "Light or dark theme", "浅色或深色主题", "سمة فاتحة أو داكنة"));
        actionBar.createMenu().addItem(MENU_EXPORT, R.drawable.msg_share).setContentDescription(t("Экспортировать", "Export", "导出", "تصدير"));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_EXPORT) {
                    AlkuGramSkinSection.export(AlkuGramSkinEditorActivity.this, AlkuGramSkins.current(), error -> error(error));
                } else if (id == MENU_THEME) {
                    switchTheme();
                }
            }
        });
        final FrameLayout content = new FrameLayout(context);
        previewHolder = new FrameLayout(context);
        createPreview(context);
        listView = new UniversalRecyclerView(this, this::fillItems, this::onClick, null);
        listView.setSections();
        listView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        content.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        actionBar.setAdaptiveBackground(listView);
        return fragmentView = content;
    }

    private void createPreview(Context context) {
        previewHolder.removeAllViews();
        preview = new ThemePreviewMessagesCell(context, parentLayout, 0);
        preview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        previewHolder.addView(preview, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
    }

    /** The cells take their colors when they are made: makes them again where the list was scrolled to. */
    private void recolor() {
        final Context context = getContext();
        if (context == null) {
            return;
        }
        final int text = Theme.getColor(Theme.key_actionBarDefaultTitle), icon = Theme.getColor(Theme.key_actionBarDefaultIcon);
        actionBar.setBackgroundColor(Theme.getColor(Theme.key_actionBarDefault));
        actionBar.setTitleColor(text);
        actionBar.setItemsColor(icon, false);
        listView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        setNavigationBarColor(getNavigationBarColor());
        createPreview(context);
        final Parcelable at = listView.getLayoutManager() == null ? null : listView.getLayoutManager().onSaveInstanceState();
        listView.setAdapter(null);
        listView.getRecycledViewPool().clear();
        listView.setAdapter(listView.adapter);
        listView.adapter.update(false);
        if (at != null) {
            listView.getLayoutManager().onRestoreInstanceState(at);
        }
    }

    private boolean dark() {
        return Theme.getActiveTheme().isDark();
    }

    private AlkuGramSkinStyle.Palette palette() {
        return skin.style.palette(dark());
    }

    // ---- The list ----

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final AlkuGramSkinStyle style = skin.style;
        final AlkuGramSkinStyle.Palette palette = palette();
        if (previewHolder.getParent() instanceof ViewGroup && !previewHolder.isAttachedToWindow()) {
            ((ViewGroup) previewHolder.getParent()).removeView(previewHolder);
        }
        items.add(UItem.asCustom(previewHolder));
        items.add(UItem.asButton(BUTTON_NAME, t("Название", "Name", "名称", "الاسم"), skin.name));
        items.add(UItem.asShadow(dark()
                ? t("Ниже меняются цвета тёмной темы. Кнопка вверху переключит на светлую, у неё свои цвета.", "These are the colors of the dark theme. The button at the top switches to the light one, which has its own.", "以下是深色主题的颜色。顶部按钮可切换到浅色主题，它有自己的颜色。", "هذه ألوان السمة الداكنة. الزر في الأعلى ينتقل إلى الفاتحة ولها ألوانها.")
                : t("Ниже меняются цвета светлой темы. Кнопка вверху переключит на тёмную, у неё свои цвета.", "These are the colors of the light theme. The button at the top switches to the dark one, which has its own.", "以下是浅色主题的颜色。顶部按钮可切换到深色主题，它有自己的颜色。", "هذه ألوان السمة الفاتحة. الزر في الأعلى ينتقل إلى الداكنة ولها ألوانها.")));

        items.add(UItem.asHeader(t("Цвета", "Colors", "颜色", "الألوان")));
        for (int i = 0; i < FIRST_BUBBLE; i++) {
            items.add(colorItem(i, palette));
        }
        items.add(UItem.asShadow(t("Достаточно выбрать акцент и фон, остальное подберётся само.", "An accent and a background are enough: the rest follows.", "只需选择强调色和背景，其余会自动匹配。", "يكفي لون التمييز والخلفية، والباقي يُختار تلقائيًا.")));

        items.add(UItem.asHeader(t("Сообщения", "Messages", "消息", "الرسائل")));
        items.add(UItem.asButton(BUTTON_BUBBLE_OUT, t("Исходящие", "Outgoing", "发出的消息", "الصادرة"),
                value(palette.bubbleOut, Theme.getColor(Theme.key_chat_outBubble))));
        items.add(colorItem(7, palette));
        items.add(colorItem(5, palette));
        items.add(colorItem(6, palette));
        items.add(UItem.asButton(BUTTON_WALLPAPER, t("Фон чатов", "Chat background", "聊天背景", "خلفية الدردشات"),
                palette.wallpaperFile != null ? t("Картинка", "Picture", "图片", "صورة") : palette.wallpaper != null ? value(palette.wallpaper, 0) : t("Как в теме", "From the theme", "跟随主题", "من السمة")));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(t("Углы сообщений", "Message corners", "消息圆角", "زوايا الرسائل")));
        items.add(UItem.asIntSlideView(1, 0, style.bubbleRadius >= 0 ? style.bubbleRadius : SharedConfig.bubbleRadius, AlkuGramSkinStyle.MAX_RADIUS, v -> String.valueOf(v), v -> {
            if (v != (style.bubbleRadius >= 0 ? style.bubbleRadius : SharedConfig.bubbleRadius)) {
                style.bubbleRadius = v;
                presetsSoon();
            }
        }));
        items.add(UItem.asButton(BUTTON_RADIUS_RESET, t("Не менять", "Leave as it is", "不更改", "بدون تغيير"), style.bubbleRadius < 0 ? "✓" : ""));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(t("Плотность стекла", "Glass opacity", "玻璃不透明度", "كثافة الزجاج")));
        final int opacity = style.glassOpacity > 0 ? style.glassOpacity : AlkuGramConfig.glassOpacity > 0 ? AlkuGramConfig.glassOpacity : 85;
        items.add(UItem.asIntSlideView(1, AlkuGramSkinStyle.MIN_OPACITY, opacity, 100, v -> v + "%", v -> {
            if (v != opacity || style.glassOpacity > 0 && v != style.glassOpacity) {
                style.glassOpacity = v;
                presetsSoon();
            }
        }));
        items.add(UItem.asButton(BUTTON_GLASS_RESET, t("Не менять", "Leave as it is", "不更改", "بدون تغيير"), style.glassOpacity <= 0 ? "✓" : ""));
        items.add(UItem.asShadow(null));

        items.add(UItem.asButton(BUTTON_FONT, t("Шрифт", "Font", "字体", "الخط"), style.font == null ? t("Не менять", "Leave as it is", "不更改", "بدون تغيير") : AlkuGramFonts.title(style.font)));
        if (AlkuGramSkinStyle.fontNeedsRestart()) {
            items.add(UItem.asButton(BUTTON_RESTART, t("Перезапустить, чтобы применить шрифт", "Restart to apply the font", "重新启动以应用字体", "أعد التشغيل لتطبيق الخط")).accent());
        }
        items.add(UItem.asShadow(null));
        items.add(UItem.asButton(BUTTON_RESET, dark() ? t("Сбросить цвета тёмной темы", "Reset the dark theme's colors", "重置深色主题颜色", "إعادة ضبط ألوان السمة الداكنة")
                : t("Сбросить цвета светлой темы", "Reset the light theme's colors", "重置浅色主题颜色", "إعادة ضبط ألوان السمة الفاتحة")).red());
        items.add(UItem.asShadow(t("Экраны и иконки вкладок меняются на компьютере: экспортируйте скин, измените файлы и импортируйте обратно.", "Screens and tab icons are edited on a computer: export the skin, change its files and import it back.", "界面和标签图标需在电脑上编辑：导出皮肤，修改文件后再导入。", "تُعدَّل الشاشات وأيقونات الألسنة على الكمبيوتر: صدّر السمة وعدّل ملفاتها ثم استوردها.")));
    }

    private UItem colorItem(int i, AlkuGramSkinStyle.Palette palette) {
        final int color = palette.get(COLORS[i]);
        return UItem.asButton(BUTTON_COLOR + i, title(i), value(color == 0 ? null : new int[]{color}, Theme.getColor(SHOWN[i])));
    }

    /** "● #3E88F7", or the app's own color with "Auto". */
    private static CharSequence value(int[] colors, int shown) {
        final SpannableStringBuilder text = new SpannableStringBuilder();
        for (int color : colors != null ? colors : new int[]{shown}) {
            text.append("⬤ ");
            text.setSpan(new Dot(color), text.length() - 2, text.length() - 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return text.append(colors == null ? t("Авто", "Auto", "自动", "تلقائي") : colors.length == 1 ? AlkuGramSkinStyle.hex(colors[0]) : "");
    }

    /** A circle of the color with a thin edge, so that white shows on white. */
    private static final class Dot extends android.text.style.ReplacementSpan {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color;

        Dot(int color) {
            this.color = color;
        }

        @Override
        public int getSize(Paint p, CharSequence text, int start, int end, Paint.FontMetricsInt metrics) {
            return dp(18);
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint p) {
            final float cy = y + (p.ascent() + p.descent()) / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            canvas.drawCircle(x + dp(9), cy, dp(8), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1, dp(1) / 2f));
            paint.setColor(0x60808080);
            canvas.drawCircle(x + dp(9), cy, dp(8), paint);
        }
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        final AlkuGramSkinStyle.Palette palette = palette();
        if (item.id >= BUTTON_COLOR && item.id < BUTTON_COLOR + COLORS.length) {
            final int i = item.id - BUTTON_COLOR;
            final int color = palette.get(COLORS[i]);
            pickColors(title(i), color == 0 ? null : new int[]{color}, Theme.getColor(SHOWN[i]), 1, colors -> {
                palette.set(COLORS[i], colors == null ? 0 : colors[0]);
                save(null, null, true, view);
            });
            return;
        }
        switch (item.id) {
            case BUTTON_NAME:
                rename();
                break;
            case BUTTON_BUBBLE_OUT:
                pickColors(t("Исходящие", "Outgoing", "发出的消息", "الصادرة"), palette.bubbleOut, Theme.getColor(Theme.key_chat_outBubble), 4, colors -> {
                    palette.bubbleOut = colors;
                    save(null, null, true, view);
                });
                break;
            case BUTTON_WALLPAPER:
                wallpaper(view);
                break;
            case BUTTON_RADIUS_RESET:
                skin.style.bubbleRadius = -1;
                save(null, null, false, view);
                break;
            case BUTTON_GLASS_RESET:
                skin.style.glassOpacity = 0;
                save(null, null, false, view);
                break;
            case BUTTON_FONT:
                font();
                break;
            case BUTTON_RESTART:
                AlkuGramSettingsCategoryActivity.restartApp(getParentActivity());
                break;
            case BUTTON_RESET:
                showDialog(new AlertDialog.Builder(getContext())
                        .setTitle(item.text)
                        .setMessage(t("Цвета и фон чатов вернутся к теме. Остальное в скине не изменится.", "Colors and the chat background go back to the theme. The rest of the skin stays.", "颜色和聊天背景将恢复为主题设置，皮肤的其他部分不变。", "تعود الألوان وخلفية الدردشات إلى السمة، ويبقى الباقي كما هو."))
                        .setPositiveButton(t("Сбросить", "Reset", "重置", "إعادة ضبط"), (d, w) -> {
                            for (String name : COLORS) {
                                palette.set(name, 0);
                            }
                            palette.set(AlkuGramSkinStyle.SEPARATOR, 0);
                            palette.set(AlkuGramSkinStyle.ON_ACCENT, 0);
                            palette.bubbleOut = palette.wallpaper = null;
                            palette.wallpaperFile = null;
                            palette.keys.clear();
                            save(null, null, true, view);
                        })
                        .setNegativeButton(t("Отмена", "Cancel", "取消", "إلغاء"), null)
                        .create());
                break;
        }
    }

    // ---- Saving ----

    private boolean presetsChanged;

    /** A slider reports every step: saves once it rests. */
    private void presetsSoon() {
        presetsChanged = true;
        AndroidUtilities.cancelRunOnUIThread(savePresets);
        AndroidUtilities.runOnUIThread(savePresets, 250);
    }

    private void save(String name, byte[] picture, boolean colors, View from) {
        AndroidUtilities.cancelRunOnUIThread(savePresets);
        presetsChanged = false;
        try {
            skin = AlkuGramSkins.save(skin, name, picture == null ? null : palette().wallpaperFile, picture);
        } catch (AlkuGramSkins.SkinException e) {
            error(e.getMessage());
            return;
        }
        if (colors) {
            AlkuGramSkins.reapply(from);
        } else {
            AlkuGramSkinStyle.updatePresets(AlkuGramSkins.current());
        }
        if (listView == null || isFinished) {
            return;
        }
        actionBar.setTitle(skin.name);
        listView.adapter.update(true);
        for (ChatMessageCell cell : preview.getCells()) {
            if (cell != null && cell.getMessageObject() != null) {
                cell.getMessageObject().resetLayout();
                cell.requestLayout();
                cell.invalidate();
            }
        }
        preview.invalidate();
    }

    private void error(String message) {
        BulletinFactory.of(this).createErrorBulletin(message == null ? "" : message).show();
    }

    private void switchTheme() {
        final SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences("themeconfig", Activity.MODE_PRIVATE);
        final boolean toDark = !dark();
        Theme.ThemeInfo theme = Theme.getTheme(toDark ? preferences.getString("lastDarkTheme", "Dark Blue") : preferences.getString("lastDayTheme", "Blue"));
        if (theme == null || theme.isDark() != toDark) {
            theme = Theme.getTheme(toDark ? "Dark Blue" : "Blue");
        }
        Theme.switchThemeWithReveal(theme, toDark, -1, null);
        Theme.turnOffAutoNight(this);
    }

    // ---- Name, font, background ----

    private void rename() {
        final Context context = getContext();
        final EditTextBoldCursor edit = new EditTextBoldCursor(context);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        edit.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        edit.setCursorColor(Theme.getColor(Theme.key_dialogTextBlack));
        edit.setBackground(null);
        edit.setLineColors(Theme.getColor(Theme.key_dialogInputField), Theme.getColor(Theme.key_dialogInputFieldActivated), Theme.getColor(Theme.key_text_RedBold));
        edit.setSingleLine(true);
        edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(40)});
        edit.setText(skin.name);
        edit.setSelection(edit.length());
        edit.setPadding(0, dp(6), 0, dp(6));
        final FrameLayout holder = new FrameLayout(context);
        holder.addView(edit, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 24, 4, 24, 8));
        final AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(t("Название скина", "Skin name", "皮肤名称", "اسم السمة"))
                .setView(holder)
                .setPositiveButton(t("Готово", "Done", "完成", "تم"), (d, w) -> {
                    final String name = edit.getText().toString().trim();
                    if (!name.isEmpty()) {
                        save(name, null, false, null);
                    }
                })
                .setNegativeButton(t("Отмена", "Cancel", "取消", "إلغاء"), null)
                .create();
        dialog.setOnShowListener(d -> {
            edit.requestFocus();
            AndroidUtilities.showKeyboard(edit);
        });
        showDialog(dialog);
    }

    private void font() {
        final CharSequence[] names = new CharSequence[AlkuGramFonts.FONTS.length + 1];
        names[0] = t("Не менять", "Leave as it is", "不更改", "بدون تغيير");
        for (int i = 0; i < AlkuGramFonts.FONTS.length; i++) {
            names[i + 1] = AlkuGramFonts.FONTS[i][1];
        }
        showDialog(new AlertDialog.Builder(getContext())
                .setTitle(t("Шрифт", "Font", "字体", "الخط"))
                .setItems(names, (d, which) -> {
                    final String id = which == 0 ? null : AlkuGramFonts.FONTS[which - 1][0];
                    if (id == null || AlkuGramFonts.isDownloaded(id)) {
                        skin.style.font = id;
                        save(null, null, false, null);
                        return;
                    }
                    AlkuGramFonts.download(id, error -> {
                        if (isFinished) {
                            return;
                        }
                        if (error != null) {
                            error(t("Не удалось скачать шрифт: ", "Couldn't download the font: ", "无法下载字体: ", "تعذّر تنزيل الخط: ") + error);
                            return;
                        }
                        skin.style.font = id;
                        save(null, null, false, null);
                    });
                })
                .create());
    }

    private void wallpaper(View from) {
        final AlkuGramSkinStyle.Palette palette = palette();
        showDialog(new AlertDialog.Builder(getContext())
                .setTitle(t("Фон чатов", "Chat background", "聊天背景", "خلفية الدردشات"))
                .setItems(new CharSequence[]{
                        t("Цвет или градиент", "Color or gradient", "纯色或渐变", "لون أو تدرج"),
                        t("Картинка", "Picture", "图片", "صورة"),
                        t("Как в теме", "From the theme", "跟随主题", "من السمة")}, (d, which) -> {
                    if (which == 0) {
                        pickColors(t("Фон чатов", "Chat background", "聊天背景", "خلفية الدردشات"), palette.wallpaper, Theme.getColor(Theme.key_windowBackgroundGray), 4, colors -> {
                            palette.wallpaper = colors;
                            palette.wallpaperFile = null;
                            save(null, null, true, from);
                        });
                    } else if (which == 1) {
                        final Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("image/*");
                        try {
                            startActivityForResult(intent, REQUEST_PICTURE);
                        } catch (Exception e) {
                            FileLog.e(e);
                        }
                    } else {
                        palette.wallpaper = null;
                        palette.wallpaperFile = null;
                        save(null, null, true, from);
                    }
                })
                .create());
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_PICTURE || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final Uri uri = data.getData();
        final boolean dark = dark();
        Utilities.globalQueue.postRunnable(() -> {
            final byte[] picture = picture(uri);
            AndroidUtilities.runOnUIThread(() -> {
                if (isFinished) {
                    return;
                }
                if (picture == null) {
                    error(t("Не удалось открыть картинку", "Couldn't open the picture", "无法打开图片", "تعذّر فتح الصورة"));
                    return;
                }
                if (dark != dark()) {
                    return;
                }
                palette().wallpaper = null;
                // another name for another picture: nothing keeps showing the old one
                palette().wallpaperFile = AlkuGramSkins.EDITOR_PICTURE + (dark ? "dark-" : "light-") + System.currentTimeMillis() % 1000000000L + ".jpg";
                save(null, picture, true, null);
            });
        });
    }

    /** The picture no larger than a screen needs and than a skin may hold. */
    private static byte[] picture(Uri uri) {
        try {
            final Bitmap bitmap = ImageLoader.loadBitmap(null, uri, 1440, 2560, true);
            if (bitmap == null) {
                return null;
            }
            for (int quality = 88; quality >= 40; quality -= 12) {
                final ByteArrayOutputStream out = new ByteArrayOutputStream();
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out);
                if (out.size() <= AlkuGramSkins.MAX_PHOTO / 2) { // one for each theme fits in a package
                    return out.toByteArray();
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        return null;
    }

    // ---- Colors ----

    /** A sheet that picks one to {@code max} colors; gives null for "Auto". */
    private void pickColors(String title, int[] current, int shown, int max, Utilities.Callback<int[]> done) {
        final Context context = getContext();
        final ArrayList<Integer> colors = new ArrayList<>();
        for (int color : current != null ? current : new int[]{shown | 0xff000000}) {
            colors.add(color);
        }
        final int[] selected = {0};
        final BottomSheet sheet = new BottomSheet(context, true);
        sheet.fixNavigationBar();
        sheet.setCanDismissWithSwipe(false);

        final LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        final TextView header = new TextView(context);
        header.setText(title);
        header.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        header.setTypeface(AndroidUtilities.bold());
        header.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        content.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22, 18, 22, 10));

        final LinearLayout swatches = new LinearLayout(context);
        final Runnable[] update = new Runnable[1];
        final ColorPicker picker = new ColorPicker(context, false, (color, num, now) -> {
            colors.set(selected[0], color | 0xff000000);
            update[0].run();
        });
        update[0] = () -> {
            swatches.removeAllViews();
            for (int i = 0; i < colors.size(); i++) {
                final int index = i;
                final View swatch = new Swatch(context, colors.get(i), i == selected[0], '\0');
                swatch.setContentDescription(AlkuGramSkinStyle.hex(colors.get(i)));
                swatch.setOnClickListener(v -> {
                    selected[0] = index;
                    picker.setColor(colors.get(index), 0);
                    update[0].run();
                });
                swatches.addView(swatch, LayoutHelper.createLinear(40, 40, 0, 0, 6, 0));
            }
            if (colors.size() < max) {
                final View add = new Swatch(context, Theme.getColor(Theme.key_dialogTextGray3), false, '+');
                add.setContentDescription(t("Добавить цвет", "Add a color", "添加颜色", "إضافة لون"));
                add.setOnClickListener(v -> {
                    final float[] hsv = new float[3];
                    Color.colorToHSV(colors.get(colors.size() - 1), hsv);
                    hsv[0] = (hsv[0] + 40) % 360;
                    colors.add(Color.HSVToColor(hsv));
                    selected[0] = colors.size() - 1;
                    picker.setColor(colors.get(selected[0]), 0);
                    update[0].run();
                });
                swatches.addView(add, LayoutHelper.createLinear(40, 40, 0, 0, 6, 0));
            }
            if (colors.size() > 1) {
                final View remove = new Swatch(context, Theme.getColor(Theme.key_dialogTextGray3), false, '−');
                remove.setContentDescription(t("Убрать цвет", "Remove the color", "移除颜色", "إزالة اللون"));
                remove.setOnClickListener(v -> {
                    colors.remove(selected[0]);
                    selected[0] = Math.max(0, selected[0] - 1);
                    picker.setColor(colors.get(selected[0]), 0);
                    update[0].run();
                });
                swatches.addView(remove, LayoutHelper.createLinear(40, 40, 0, 0, 6, 0));
            }
        };
        if (max > 1) {
            content.addView(swatches, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40, 20, 0, 20, 14));
        }
        picker.setType(-1, false, 1, 1, false, 0, false);
        picker.setColor(colors.get(0), 0);
        update[0].run();
        content.addView(picker, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 290));

        final LinearLayout buttons = new LinearLayout(context);
        buttons.addView(button(context, t("Авто", "Auto", "自动", "تلقائي"), false, v -> {
            sheet.dismiss();
            done.run(null);
        }), LayoutHelper.createLinear(0, 48, 1f, 0, 0, 8, 0));
        buttons.addView(button(context, t("Готово", "Done", "完成", "تم"), true, v -> {
            sheet.dismiss();
            final int[] result = new int[colors.size()];
            for (int i = 0; i < result.length; i++) {
                result[i] = colors.get(i);
            }
            if (!Arrays.equals(result, current)) {
                done.run(result);
            }
        }), LayoutHelper.createLinear(0, 48, 1f));
        content.addView(buttons, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16, 8, 16, 12));
        sheet.setCustomView(content);
        showDialog(sheet);
    }

    private static TextView button(Context context, String text, boolean filled, View.OnClickListener onClick) {
        final TextView button = new TextView(context);
        final int accent = Theme.getColor(Theme.key_featuredStickers_addButton);
        button.setText(text);
        button.setGravity(Gravity.CENTER);
        button.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        button.setTypeface(AndroidUtilities.bold());
        button.setTextColor(filled ? Theme.getColor(Theme.key_featuredStickers_buttonText) : accent);
        button.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(12), filled ? accent : Theme.multAlpha(accent, 0.12f), Theme.multAlpha(filled ? Color.WHITE : accent, 0.2f)));
        button.setOnClickListener(onClick);
        return button;
    }

    private static final class Swatch extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color;
        private final boolean selected;
        private final char sign;

        Swatch(Context context, int color, boolean selected, char sign) {
            super(context);
            this.color = color;
            this.selected = selected;
            this.sign = sign;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final float cx = getWidth() / 2f, cy = getHeight() / 2f;
            paint.setStrokeWidth(dp(2));
            paint.setColor(color);
            if (sign != '\0') {
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawCircle(cx, cy, dp(15), paint);
                canvas.drawLine(cx - dp(6), cy, cx + dp(6), cy, paint);
                if (sign == '+') {
                    canvas.drawLine(cx, cy - dp(6), cx, cy + dp(6), paint);
                }
                return;
            }
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, dp(selected ? 13 : 16), paint);
            paint.setStyle(Paint.Style.STROKE);
            if (selected) {
                canvas.drawCircle(cx, cy, dp(17), paint);
            }
            paint.setStrokeWidth(1);
            paint.setColor(0x60808080);
            canvas.drawCircle(cx, cy, dp(selected ? 18 : 16), paint);
        }
    }
}
