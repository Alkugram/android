/*
 * AlkuGram for Android — Appearance ▸ Skin, as in Telegram for macOS: a row of cards (Built-in, iOS, the imported
 * skins, Create, Import) and the warning about what a skin can see. The screen reserves the rows with
 * {@link #allocate(int)} and forwards view types, binding, and the file picker's result.
 */

package org.telegram.ui.AlkuGram;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import androidx.core.content.FileProvider;

import org.telegram.messenger.AlkuGramFonts;
import org.telegram.messenger.AlkuGramLang;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;

import java.io.File;
import java.util.List;

public class AlkuGramSkinSection {

    public static final int REQUEST_IMPORT = 0x5a1;

    private final BaseFragment fragment;
    private final Runnable reload;

    public int headerRow = -1;
    public int cardsRow = -1;
    public int infoRow = -1;

    public AlkuGramSkinSection(BaseFragment fragment, Runnable reload) {
        this.fragment = fragment;
        this.reload = reload;
    }

    public int allocate(int rowCount) {
        headerRow = rowCount++;
        cardsRow = rowCount++;
        infoRow = rowCount++;
        return rowCount;
    }

    public void reset() {
        headerRow = cardsRow = infoRow = -1;
    }

    /** The screen's view type for a row of the section, or -1. */
    public int viewType(int position, int headerType, int cardsType, int infoType) {
        if (position < 0) {
            return -1;
        }
        if (position == headerRow) {
            return headerType;
        }
        if (position == cardsRow) {
            return cardsType;
        }
        if (position == infoRow) {
            return infoType;
        }
        return -1;
    }

    public View createCards(Context context) {
        return new Cards(context);
    }

    public boolean bind(View view, int position) {
        if (position < 0) {
            return false;
        }
        if (position == headerRow && view instanceof HeaderCell) {
            ((HeaderCell) view).setText(AlkuGramLang.alkuL("Скин", "Skin", "皮肤", "السمة"));
            return true;
        }
        if (position == cardsRow && view instanceof Cards) {
            ((Cards) view).update();
            return true;
        }
        if (position == infoRow && view instanceof TextInfoPrivacyCell) {
            TextInfoPrivacyCell cell = (TextInfoPrivacyCell) view;
            cell.setFixedSize(0);
            cell.setText(warning());
            return true;
        }
        return false;
    }

    /** What a skin can see: shown under the cards and again before an import. */
    private static String risk() {
        return AlkuGramLang.alkuL(
                "Скин меняет цвета, пузыри, фон и иконки во всём приложении, а «Настройки» и список чатов может разложить по-своему. Страница «Настроек» видит то, что на ней показано: имя, номер и баланс. Импортируйте скины только от тех, кому доверяете.",
                "A skin changes colors, bubbles, the background and icons in the whole app, and may lay out Settings and the chat list its own way. A Settings page sees what it shows: your name, number and balance. Import skins only from people you trust.",
                "皮肤会改变整个应用的颜色、气泡、背景和图标，还可以重新排布「设置」和聊天列表。「设置」页面能看到其中显示的内容：姓名、号码和余额。只导入你信任的人提供的皮肤。",
                "تغيّر السمة الألوان والفقاعات والخلفية والأيقونات في التطبيق كله، وقد تعيد ترتيب الإعدادات وقائمة الدردشات. ترى صفحة الإعدادات ما يظهر فيها: اسمك ورقمك ورصيدك. استورد السمات فقط ممن تثق بهم.");
    }

    private static String warning() {
        return risk() + " " + AlkuGramLang.alkuL(
                "«Создать» копирует текущий скин и открывает редактор. Чтобы изменить свой скин позже или поделиться им, нажмите и удерживайте карточку.",
                "Create copies the current skin and opens the editor. To change your skin later or share it, hold its card.",
                "「创建」会复制当前皮肤并打开编辑器。以后要修改或分享你的皮肤，请长按卡片。",
                "«إنشاء» ينسخ السمة الحالية ويفتح المحرر. لتعديل سمتك لاحقًا أو مشاركتها، اضغط مطولًا على بطاقتها.");
    }

    // ---- Actions ----

    private void choose(AlkuGramSkins.Skin skin, View from) {
        if (skin.id.equals(AlkuGramSkins.chosenId())) {
            return;
        }
        AlkuGramSkins.setCurrent(skin.id, from);
        reload.run();
        chosen(skin);
    }

    /** What the new skin still needs: its font, and a restart. */
    private void chosen(AlkuGramSkins.Skin skin) {
        final String font = skin.style.font;
        if (font != null && !AlkuGramFonts.isDownloaded(font)) {
            AlkuGramFonts.download(font, error -> {
                if (error != null) {
                    FileLog.e("alkugram skin font " + font + ": " + error);
                    return;
                }
                if (skin.id.equals(AlkuGramSkins.chosenId())) {
                    AlkuGramSkins.reapply(null);
                    offerRestart(skin);
                }
            });
        }
        offerRestart(skin);
    }

    private void offerRestart(AlkuGramSkins.Skin skin) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        if (AlkuGramSkins.needsRestart() || AlkuGramSkinStyle.fontNeedsRestart()) {
            fragment.showDialog(new AlertDialog.Builder(fragment.getContext(), fragment.getResourceProvider())
                    .setTitle(AlkuGramLang.alkuL("Скин «", "Skin “", "皮肤「", "السمة «") + skin.name + AlkuGramLang.alkuL("»", "”", "」", "»"))
                    .setMessage(AlkuGramLang.alkuL("Новый вид применится после перезапуска AlkuGram.", "The new look applies after AlkuGram restarts.", "新外观会在重新启动 AlkuGram 后生效。", "يُطبَّق المظهر الجديد بعد إعادة تشغيل AlkuGram."))
                    .setPositiveButton(AlkuGramLang.alkuL("Перезапустить", "Restart", "重新启动", "إعادة التشغيل"), (dialog, which) -> AlkuGramSettingsCategoryActivity.restartApp(fragment.getParentActivity()))
                    .setNegativeButton(AlkuGramLang.alkuL("Позже", "Later", "稍后", "لاحقاً"), null)
                    .create());
        }
    }

    private void create() {
        try {
            AlkuGramSkins.Skin copy = AlkuGramSkins.copy(AlkuGramSkins.find(AlkuGramSkins.chosenId())); // not the one still shown until a restart
            AlkuGramSkins.setCurrent(copy.id);
            reload.run();
            fragment.presentFragment(new AlkuGramSkinEditorActivity());
        } catch (AlkuGramSkins.SkinException e) {
            showError(e.getMessage());
        }
    }

    private void pickFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            fragment.startActivityForResult(intent, REQUEST_IMPORT);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** Forward the screen's onActivityResultFragment; true when it was the skin picker's. */
    public boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_IMPORT) {
            return false;
        }
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return true;
        }
        Uri uri = data.getData();
        Utilities.globalQueue.postRunnable(() -> {
            AlkuGramSkins.Pending pending = null;
            String error = null;
            try {
                pending = AlkuGramSkins.read(uri);
            } catch (AlkuGramSkins.SkinException e) {
                error = e.getMessage();
            } catch (Throwable e) {
                FileLog.e(e);
                error = String.valueOf(e.getMessage());
            }
            final AlkuGramSkins.Pending result = pending;
            final String message = error;
            AndroidUtilities.runOnUIThread(() -> {
                if (result == null) {
                    showError(message);
                } else {
                    confirmImport(result);
                }
            });
        });
        return true;
    }

    private void confirmImport(AlkuGramSkins.Pending pending) {
        Activity activity = fragment.getParentActivity();
        if (activity == null) {
            AlkuGramSkins.discard(pending);
            return;
        }
        boolean[] installed = {false};
        StringBuilder text = new StringBuilder(risk()).append("\n\n");
        text.append(AlkuGramLang.alkuL("Этот скин меняет: ", "This skin changes: ", "此皮肤会更改：", "تغيّر هذه السمة: "));
        text.append(changes(pending.skin));
        if (pending.replaces) {
            text.append("\n\n").append(AlkuGramLang.alkuL("Скин с таким id уже установлен и будет заменён.", "A skin with this id is installed and will be replaced.", "已安装同 ID 的皮肤，将被替换。", "سمة بهذا المعرّف مثبتة وسيتم استبدالها."));
        }
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(AlkuGramLang.alkuL("Импортировать «", "Import “", "导入「", "استيراد «") + pending.skin.name + AlkuGramLang.alkuL("»?", "”?", "」？", "»؟"))
                .setMessage(text.toString())
                .setPositiveButton(AlkuGramLang.alkuL("Импортировать", "Import", "导入", "استيراد"), (d, w) -> {
                    installed[0] = true;
                    try {
                        AlkuGramSkins.Skin skin = AlkuGramSkins.install(pending);
                        if (skin != null) {
                            if (skin.id.equals(AlkuGramSkins.currentId())) {
                                AlkuGramSkins.reapply(null); // another version of the skin on the screen
                            } else {
                                AlkuGramSkins.setCurrent(skin.id);
                            }
                        }
                        reload.run();
                        if (skin != null) {
                            chosen(skin);
                        }
                    } catch (AlkuGramSkins.SkinException e) {
                        AlkuGramSkins.discard(pending);
                        showError(e.getMessage());
                    }
                })
                .setNegativeButton(AlkuGramLang.alkuL("Отмена", "Cancel", "取消", "إلغاء"), null)
                .create();
        dialog.setOnDismissListener(d -> {
            if (!installed[0]) {
                AlkuGramSkins.discard(pending);
            }
        });
        fragment.showDialog(dialog);
    }

    private static String changes(AlkuGramSkins.Skin skin) {
        final java.util.ArrayList<String> parts = new java.util.ArrayList<>(java.util.Arrays.asList(screenNames(skin.screens)));
        final AlkuGramSkinStyle style = skin.style;
        if (style.light.hasColors() || style.dark.hasColors()) {
            parts.add(AlkuGramLang.alkuL("цвета", "colors", "颜色", "الألوان"));
        }
        if (style.light.hasWallpaper() || style.dark.hasWallpaper()) {
            parts.add(AlkuGramLang.alkuL("фон чатов", "chat background", "聊天背景", "خلفية الدردشات"));
        }
        if (style.bubbleRadius >= 0) {
            parts.add(AlkuGramLang.alkuL("углы сообщений", "message corners", "消息圆角", "زوايا الرسائل"));
        }
        if (style.glassOpacity > 0 || style.glassBorder != null) {
            parts.add(AlkuGramLang.alkuL("стекло", "glass", "玻璃", "الزجاج"));
        }
        if (style.font != null) {
            parts.add(AlkuGramLang.alkuL("шрифт ", "font ", "字体 ", "الخط ") + AlkuGramFonts.title(style.font)
                    + (AlkuGramFonts.isDownloaded(style.font) ? "" : AlkuGramLang.alkuL(" (будет скачан с Google Fonts)", " (downloaded from Google Fonts)", "（将从 Google Fonts 下载）", " (سيُنزَّل من Google Fonts)")));
        }
        for (String tab : AlkuGramSkinStyle.TABS) {
            if (AlkuGramSkins.readFile(skin, "tab-" + tab + ".png") != null) {
                parts.add(AlkuGramLang.alkuL("иконки вкладок", "tab icons", "标签图标", "أيقونات الألسنة"));
                break;
            }
        }
        return parts.isEmpty() ? "—" : TextUtils.join(", ", parts);
    }

    private static String[] screenNames(List<String> screens) {
        String[] names = new String[screens.size()];
        for (int i = 0; i < names.length; i++) {
            String screen = screens.get(i);
            names[i] = "settings".equals(screen) ? AlkuGramLang.alkuL("настройки", "Settings", "设置", "الإعدادات")
                    : "chats".equals(screen) ? AlkuGramLang.alkuL("список чатов", "Chat list", "聊天列表", "قائمة الدردشات")
                    : screen;
        }
        return names;
    }

    private void showOptions(AlkuGramSkins.Skin skin) {
        Activity activity = fragment.getParentActivity();
        if (activity == null || skin.isBuiltin()) {
            return;
        }
        CharSequence export = AlkuGramLang.alkuL("Экспортировать", "Export", "导出", "تصدير");
        CharSequence delete = AlkuGramLang.alkuL("Удалить", "Delete", "删除", "حذف");
        CharSequence edit = AlkuGramLang.alkuL("Изменить", "Edit", "编辑", "تعديل");
        CharSequence[] items = skin.isImported() ? new CharSequence[]{edit, export, delete} : new CharSequence[]{export};
        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setTitle(skin.name);
        builder.setItems(items, (d, which) -> {
            if (items[which] == edit) {
                if (!skin.id.equals(AlkuGramSkins.currentId())) {
                    AlkuGramSkins.setCurrent(skin.id);
                    reload.run();
                }
                fragment.presentFragment(new AlkuGramSkinEditorActivity());
            } else if (items[which] == export) {
                export(skin);
            } else {
                AlertDialog confirm = new AlertDialog.Builder(activity)
                        .setTitle(AlkuGramLang.alkuL("Удалить скин?", "Delete the skin?", "删除皮肤？", "حذف السمة؟"))
                        .setMessage(skin.name)
                        .setPositiveButton(delete, (d2, w2) -> {
                            AlkuGramSkins.delete(skin);
                            reload.run();
                        })
                        .setNegativeButton(AlkuGramLang.alkuL("Отмена", "Cancel", "取消", "إلغاء"), null)
                        .create();
                fragment.showDialog(confirm);
                android.widget.TextView button = (android.widget.TextView) confirm.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
                if (button != null) {
                    button.setTextColor(Theme.getColor(Theme.key_text_RedBold));
                }
            }
        });
        fragment.showDialog(builder.create());
    }

    private void export(AlkuGramSkins.Skin skin) {
        export(fragment, skin, this::showError);
    }

    static void export(BaseFragment fragment, AlkuGramSkins.Skin skin, Utilities.Callback<String> onError) {
        Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        try {
            File dir = FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE);
            File file = AlkuGramSkins.export(skin, dir);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("application/zip");
            Uri uri;
            if (Build.VERSION.SDK_INT >= 24) {
                uri = FileProvider.getUriForFile(activity, ApplicationLoader.getApplicationId() + ".provider", file);
                intent.setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } else {
                uri = Uri.fromFile(file);
            }
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            fragment.startActivityForResult(Intent.createChooser(intent, AlkuGramLang.alkuL("Экспорт скина", "Export Skin", "导出皮肤", "تصدير السمة")), 500);
        } catch (Exception e) {
            FileLog.e(e);
            onError.run(e.getMessage());
        }
    }

    private void showError(String message) {
        Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        fragment.showDialog(new AlertDialog.Builder(activity)
                .setTitle(AlkuGramLang.alkuL("Не удалось импортировать", "Couldn't import", "无法导入", "تعذّر الاستيراد"))
                .setMessage(message == null ? "" : message)
                .setPositiveButton(AlkuGramLang.alkuL("ОК", "OK", "好", "حسنًا"), null)
                .create());
    }

    // ---- Cards ----

    private static final int KIND_SKIN = 0, KIND_CREATE = 1, KIND_IMPORT = 2;

    private class Cards extends HorizontalScrollView {
        private final LinearLayout row;

        Cards(Context context) {
            super(context);
            setHorizontalScrollBarEnabled(false);
            setClipToPadding(false);
            setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(4), AndroidUtilities.dp(12), AndroidUtilities.dp(12));
            row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        /** Not a background color: that one would stay when the theme changes under the open screen. */
        @Override
        public void draw(Canvas canvas) {
            canvas.drawColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            super.draw(canvas);
        }

        void update() {
            row.removeAllViews();
            String current = AlkuGramSkins.chosenId();
            for (AlkuGramSkins.Skin skin : AlkuGramSkins.list()) {
                add(new Card(getContext(), KIND_SKIN, skin, skin.id.equals(current)));
            }
            add(new Card(getContext(), KIND_CREATE, null, false));
            add(new Card(getContext(), KIND_IMPORT, null, false));
        }

        private void add(Card card) {
            row.addView(card, LayoutHelper.createLinear(CARD_WIDTH, CARD_HEIGHT, Gravity.TOP, 4, 0, 4, 0));
        }
    }

    private static final int CARD_WIDTH = 84, CARD_HEIGHT = 140;

    private class Card extends View {

        private final int kind;
        private final AlkuGramSkins.Skin skin;
        private final boolean selected;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path path = new Path();
        private Bitmap preview;

        Card(Context context, int kind, AlkuGramSkins.Skin skin, boolean selected) {
            super(context);
            this.kind = kind;
            this.skin = skin;
            this.selected = selected;
            text.setTextSize(AndroidUtilities.dp(13));
            text.setTextAlign(Paint.Align.CENTER);
            if (skin != null && !skin.isBuiltin()) {
                byte[] png = AlkuGramSkins.readFile(skin, "preview.png");
                if (png != null) {
                    preview = BitmapFactory.decodeByteArray(png, 0, png.length);
                }
            }
            setOnClickListener(v -> {
                if (kind == KIND_CREATE) {
                    create();
                } else if (kind == KIND_IMPORT) {
                    pickFile();
                } else {
                    choose(skin, v);
                }
            });
            if (kind == KIND_SKIN && !skin.isBuiltin()) {
                setOnLongClickListener(v -> {
                    showOptions(skin);
                    return true;
                });
            }
            setContentDescription(label() + (selected ? ", " + AlkuGramLang.alkuL("выбран", "selected", "已选", "محدد") : ""));
            setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_ROUNDRECT_6DP));
        }

        private String label() {
            if (kind == KIND_CREATE) {
                return AlkuGramLang.alkuL("Создать", "Create", "创建", "إنشاء");
            }
            if (kind == KIND_IMPORT) {
                return AlkuGramLang.alkuL("Импорт", "Import", "导入", "استيراد");
            }
            return skin.name;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float d = AndroidUtilities.density;
            int accent = Theme.getColor(Theme.key_featuredStickers_addButton);
            int textColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
            int grey = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2);
            boolean dark = Theme.isCurrentThemeDark();
            float w = getWidth();
            rect.set(4 * d, 4 * d, w - 4 * d, getHeight() - 28 * d);
            float r = 10 * d;

            if (kind == KIND_SKIN) {
                canvas.save();
                path.reset();
                path.addRoundRect(rect, r, r, Path.Direction.CW);
                canvas.clipPath(path);
                if (preview != null) {
                    canvas.drawBitmap(preview, null, rect, paint);
                } else if (skin.isBuiltin()) {
                    drawAndroid(canvas, rect, d, dark, accent);
                } else if (skin.isImported() && !skin.style.palette(dark).isEmpty()) {
                    drawStyle(canvas, rect, d, skin.style.palette(dark), dark);
                } else {
                    drawIos(canvas, rect, d, dark, skin.accent != 0 ? skin.accent : 0xff007aff);
                }
                canvas.restore();
                paint.setStyle(Paint.Style.STROKE);
                if (selected) {
                    paint.setStrokeWidth(2.5f * d);
                    paint.setColor(accent);
                    rect.inset(-1.5f * d, -1.5f * d);
                    canvas.drawRoundRect(rect, r + 1.5f * d, r + 1.5f * d, paint);
                    rect.inset(1.5f * d, 1.5f * d);
                } else {
                    paint.setStrokeWidth(1 * d);
                    paint.setColor(Theme.getColor(Theme.key_divider));
                    canvas.drawRoundRect(rect, r, r, paint);
                }
                paint.setStyle(Paint.Style.FILL);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.5f * d);
                paint.setColor(grey);
                paint.setPathEffect(new DashPathEffect(new float[]{5 * d, 4 * d}, 0));
                canvas.drawRoundRect(rect, r, r, paint);
                paint.setPathEffect(null);
                float cx = rect.centerX(), cy = rect.centerY();
                paint.setStrokeWidth(2.5f * d);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setColor(accent);
                if (kind == KIND_CREATE) {
                    canvas.drawLine(cx - 11 * d, cy, cx + 11 * d, cy, paint);
                    canvas.drawLine(cx, cy - 11 * d, cx, cy + 11 * d, paint);
                } else {
                    canvas.drawLine(cx, cy - 12 * d, cx, cy + 6 * d, paint);
                    canvas.drawLine(cx - 7 * d, cy - 1 * d, cx, cy + 6 * d, paint);
                    canvas.drawLine(cx + 7 * d, cy - 1 * d, cx, cy + 6 * d, paint);
                    canvas.drawLine(cx - 11 * d, cy + 13 * d, cx + 11 * d, cy + 13 * d, paint);
                }
                paint.setStyle(Paint.Style.FILL);
            }

            text.setColor(selected ? accent : textColor);
            text.setTypeface(selected ? AndroidUtilities.bold() : null);
            text.setTextSize(AndroidUtilities.dp(13));
            float labelWidth = text.measureText(label());
            if (labelWidth > w - 4 * d) {
                text.setTextSize(Math.max(AndroidUtilities.dp(11), text.getTextSize() * (w - 7 * d) / labelWidth));
            }
            CharSequence label = TextUtils.ellipsize(label(), text, w - 4 * d, TextUtils.TruncateAt.END);
            canvas.drawText(label, 0, label.length(), w / 2f, getHeight() - 8 * d, text);
        }

        /** A sketch of Telegram's own list: a colored bar, round avatars, two lines a row, a round button. */
        private void drawAndroid(Canvas canvas, RectF rect, float d, boolean dark, int accent) {
            paint.setColor(dark ? 0xff1c242f : 0xffffffff);
            canvas.drawRect(rect, paint);
            paint.setColor(dark ? 0xff2b3542 : accent);
            canvas.drawRect(rect.left, rect.top, rect.right, rect.top + 18 * d, paint);
            paint.setColor(0x99ffffff);
            canvas.drawRoundRect(rect.left + 6 * d, rect.top + 7 * d, rect.left + 30 * d, rect.top + 11 * d, 2 * d, 2 * d, paint);
            float y = rect.top + 24 * d;
            int[] avatars = {0xffe17076, 0xff7bc862, 0xff65aadd, 0xffee7aae, 0xfffaa774};
            for (int i = 0; i < 5 && y + 14 * d < rect.bottom; i++, y += 17 * d) {
                paint.setColor(avatars[i]);
                canvas.drawCircle(rect.left + 12 * d, y + 6 * d, 6 * d, paint);
                paint.setColor(dark ? 0xff5b6b7c : 0xff8e8e93);
                canvas.drawRoundRect(rect.left + 22 * d, y + 1 * d, rect.right - 14 * d, y + 4.5f * d, 2 * d, 2 * d, paint);
                paint.setColor(dark ? 0xff3a4655 : 0xffd0d0d6);
                canvas.drawRoundRect(rect.left + 22 * d, y + 7.5f * d, rect.right - 24 * d, y + 10.5f * d, 2 * d, 2 * d, paint);
            }
            paint.setColor(accent);
            canvas.drawCircle(rect.right - 12 * d, rect.bottom - 12 * d, 7 * d, paint);
        }

        /** A sketch of a chat in the skin's colors. */
        private void drawStyle(Canvas canvas, RectF rect, float d, AlkuGramSkinStyle.Palette p, boolean dark) {
            int card = p.get(AlkuGramSkinStyle.CARD) != 0 ? p.get(AlkuGramSkinStyle.CARD) : dark ? 0xff1c1c1e : 0xffffffff;
            int background = p.get(AlkuGramSkinStyle.BACKGROUND) != 0 ? p.get(AlkuGramSkinStyle.BACKGROUND) : dark ? 0xff000000 : 0xfff2f2f7;
            int accent = p.get(AlkuGramSkinStyle.ACCENT) != 0 ? p.get(AlkuGramSkinStyle.ACCENT) : Theme.getColor(Theme.key_featuredStickers_addButton);
            int[] wallpaper = p.wallpaper != null ? p.wallpaper : new int[]{background};
            int[] out = p.bubbleOut != null ? p.bubbleOut : new int[]{accent};
            int in = p.get(AlkuGramSkinStyle.BUBBLE_IN) != 0 ? p.get(AlkuGramSkinStyle.BUBBLE_IN) : card;
            fill(rect.top, rect.bottom, wallpaper);
            canvas.drawRect(rect, paint);
            paint.setShader(null);
            paint.setColor(background);
            canvas.drawRect(rect.left, rect.top, rect.right, rect.top + 17 * d, paint);
            paint.setColor(accent);
            canvas.drawCircle(rect.right - 10 * d, rect.top + 8.5f * d, 4.5f * d, paint);
            paint.setColor(p.get(AlkuGramSkinStyle.TEXT) != 0 ? p.get(AlkuGramSkinStyle.TEXT) : AlkuGramSkinStyle.on(background));
            canvas.drawRoundRect(rect.left + 6 * d, rect.top + 6.5f * d, rect.left + 34 * d, rect.top + 10.5f * d, 2 * d, 2 * d, paint);
            float r = 6 * d;
            paint.setColor(in);
            canvas.drawRoundRect(rect.left + 6 * d, rect.top + 25 * d, rect.right - 22 * d, rect.top + 42 * d, r, r, paint);
            fill(rect.top + 47 * d, rect.top + 72 * d, out);
            canvas.drawRoundRect(rect.left + 20 * d, rect.top + 47 * d, rect.right - 6 * d, rect.top + 72 * d, r, r, paint);
            paint.setShader(null);
            paint.setColor(card);
            canvas.drawRoundRect(rect.left + 6 * d, rect.bottom - 18 * d, rect.right - 6 * d, rect.bottom - 6 * d, r, r, paint);
        }

        private void fill(float top, float bottom, int[] colors) {
            paint.setColor(colors[0]);
            paint.setShader(colors.length == 1 ? null : new android.graphics.LinearGradient(0, top, 0, bottom, colors, null, android.graphics.Shader.TileMode.CLAMP));
        }

        /** A sketch of iOS settings: a large title, a profile card and grouped rounded rows on grey. */
        private void drawIos(Canvas canvas, RectF rect, float d, boolean dark, int accent) {
            int background = dark ? 0xff000000 : 0xfff2f2f7;
            int card = dark ? 0xff1c1c1e : 0xffffffff;
            int line = dark ? 0xff8e8e93 : 0xffc7c7cc;
            paint.setColor(background);
            canvas.drawRect(rect, paint);
            paint.setColor(dark ? 0xffffffff : 0xff000000);
            canvas.drawRoundRect(rect.left + 6 * d, rect.top + 8 * d, rect.left + 36 * d, rect.top + 13 * d, 2 * d, 2 * d, paint);
            float left = rect.left + 5 * d, right = rect.right - 5 * d;
            float y = rect.top + 19 * d;
            paint.setColor(card);
            canvas.drawRoundRect(left, y, right, y + 18 * d, 5 * d, 5 * d, paint);
            paint.setColor(0xff65aadd);
            canvas.drawCircle(left + 9 * d, y + 9 * d, 5.5f * d, paint);
            paint.setColor(line);
            canvas.drawRoundRect(left + 18 * d, y + 7.5f * d, right - 10 * d, y + 10.5f * d, 1.5f * d, 1.5f * d, paint);
            y += 23 * d;
            int[] icons = {0xffff9500, accent, 0xff34c759, 0xffff3b30, 0xff5856d6};
            for (int group = 0; group < 2 && y < rect.bottom; group++) {
                int rows = group == 0 ? 3 : 2;
                paint.setColor(card);
                canvas.drawRoundRect(left, y, right, y + rows * 11 * d, 5 * d, 5 * d, paint);
                for (int i = 0; i < rows; i++) {
                    float ry = y + i * 11 * d;
                    paint.setColor(icons[(group * 3 + i) % icons.length]);
                    canvas.drawRoundRect(left + 4 * d, ry + 3 * d, left + 9 * d, ry + 8 * d, 1.5f * d, 1.5f * d, paint);
                    paint.setColor(line);
                    canvas.drawRoundRect(left + 13 * d, ry + 4.5f * d, right - 12 * d, ry + 6.5f * d, 1 * d, 1 * d, paint);
                }
                y += rows * 11 * d + 6 * d;
            }
        }
    }
}
