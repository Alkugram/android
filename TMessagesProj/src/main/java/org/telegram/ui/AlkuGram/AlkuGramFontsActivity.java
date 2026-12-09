/*
 * AlkuGram for Android — "Шрифт" (Appearance): the app font. System, a set of open fonts downloaded on choice,
 * or the user's own .ttf / .otf. Applies after a restart.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AlkuGramFonts;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;

public class AlkuGramFontsActivity extends BaseFragment {

    private static final int BUTTON_SYSTEM = 1;
    private static final int BUTTON_CUSTOM = 2;
    private static final int BUTTON_PICK_FILE = 3;
    private static final int BUTTON_RESTART = 4;
    private static final int BUTTON_FONT = 100;

    private static final int REQUEST_FONT_FILE = 7311;

    private UniversalRecyclerView listView;
    private LinearLayout previewView;
    private TextView previewTitle, previewText;

    private final HashMap<String, Typeface[]> faces = new HashMap<>();
    private final HashSet<String> downloading = new HashSet<>();

    private static String t(String ru, String en) {
        return org.telegram.messenger.AlkuGramLang.alkuL(ru, en);
    }

    private static String t(String ru, String en, String zh, String ar) {
        return org.telegram.messenger.AlkuGramLang.alkuL(ru, en, zh, ar);
    }

    /** A font's own face for its row and the preview, loaded once. */
    private Typeface[] faces(String id) {
        if (AlkuGramFonts.SYSTEM.equals(id)) return AlkuGramFonts.systemFaces();
        if (!AlkuGramFonts.isDownloaded(id)) return null;
        Typeface[] f = faces.get(id);
        if (f == null) {
            f = AlkuGramFonts.load(id);
            if (f != null) faces.put(id, f);
        }
        return f;
    }

    private static final class FaceSpan extends MetricAffectingSpan {
        private final Typeface typeface;

        FaceSpan(Typeface typeface) {
            this.typeface = typeface;
        }

        @Override
        public void updateDrawState(TextPaint paint) {
            paint.setTypeface(typeface);
        }

        @Override
        public void updateMeasureState(TextPaint paint) {
            paint.setTypeface(typeface);
        }
    }

    private CharSequence styled(String id, String title) {
        final Typeface[] f = faces(id);
        if (f == null) return title;
        final SpannableString s = new SpannableString(title);
        s.setSpan(new FaceSpan(f[0]), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(t("Шрифт", "Font", "字体", "الخط"));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        previewView = new LinearLayout(context);
        previewView.setOrientation(LinearLayout.VERTICAL);
        previewView.setPadding(dp(21), dp(14), dp(21), dp(16));
        previewTitle = new TextView(context);
        previewTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        previewTitle.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourceProvider));
        previewView.addView(previewTitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        previewText = new TextView(context);
        previewText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        previewText.setLineSpacing(dp(2), 1f);
        previewText.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, resourceProvider));
        previewText.setText(t("Съешь же ещё этих мягких французских булок да выпей чаю.\nThe quick brown fox jumps over the lazy dog. 0123456789", "The quick brown fox jumps over the lazy dog.\nСъешь же ещё этих мягких французских булок. 0123456789", "The quick brown fox jumps over the lazy dog.\nСъешь же ещё этих мягких французских булок. 0123456789", "The quick brown fox jumps over the lazy dog.\nСъешь же ещё этих мягких французских булок. 0123456789"));
        previewView.addView(previewText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 0));
        updatePreview();

        FrameLayout contentView = new FrameLayout(context);
        listView = new UniversalRecyclerView(this, this::fillItems, this::onClick, null);
        listView.setSections();
        listView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray, resourceProvider));
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        actionBar.setAdaptiveBackground(listView);
        return fragmentView = contentView;
    }

    private void updatePreview() {
        if (previewView == null) return;
        final String id = AlkuGramFonts.current();
        Typeface[] f = faces(id);
        if (f == null) f = faces(AlkuGramFonts.SYSTEM);
        previewTitle.setTypeface(f[1]);
        previewTitle.setText(AlkuGramFonts.title(id));
        previewText.setTypeface(f[0]);
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final String current = AlkuGramFonts.current();
        items.add(UItem.asHeader(t("Предпросмотр", "Preview", "预览", "معاينة")));
        items.add(UItem.asCustom(previewView));
        if (!current.equals(AlkuGramFonts.startedWith())) {
            items.add(UItem.asButton(BUTTON_RESTART, R.drawable.msg_retry, t("Перезапустить и применить", "Restart to Apply", "重启并应用", "أعد التشغيل وطبّق")).accent());
        }
        items.add(UItem.asShadow(t("Шрифт меняется во всём приложении после перезапуска AlkuGram.", "The font changes across the app after AlkuGram restarts.", "AlkuGram 重启后，整个应用的字体都会更改。", "يتغيّر الخط في أنحاء التطبيق بعد إعادة تشغيل AlkuGram.")));

        items.add(UItem.asHeader(t("Шрифты", "Fonts", "字体", "الخطوط")));
        items.add(UItem.asRadio(BUTTON_SYSTEM, styled(AlkuGramFonts.SYSTEM, AlkuGramFonts.title(AlkuGramFonts.SYSTEM)), t("как в Telegram", "as in Telegram", "如同 Telegram", "كما في Telegram"))
            .setChecked(AlkuGramFonts.SYSTEM.equals(current)));
        for (int i = 0; i < AlkuGramFonts.FONTS.length; i++) {
            final String id = AlkuGramFonts.FONTS[i][0];
            final String value;
            if (downloading.contains(id)) {
                value = t("загрузка…", "loading…", "加载中…", "جارٍ التحميل…");
            } else if ("inter".equals(id)) {
                value = t("как в iOS", "as on iOS", "如同 iOS", "كما على iOS");
            } else if (!AlkuGramFonts.isDownloaded(id)) {
                value = t("скачать", "download", "下载", "تنزيل");
            } else {
                value = " "; // a value keeps DialogRadioCell's radio on the left
            }
            items.add(UItem.asRadio(BUTTON_FONT + i, styled(id, AlkuGramFonts.FONTS[i][1]), value).setChecked(id.equals(current)));
        }
        items.add(UItem.asShadow(t("Открытые шрифты Google Fonts (лицензия OFL), все с кириллицей. Шрифт скачивается при выборе, около 100–500 КБ.", "Open fonts from Google Fonts (OFL licence), all with Cyrillic. A font downloads when chosen, about 100–500 KB.", "来自 Google Fonts 的开放字体（OFL 许可），均含西里尔字母。选择后会下载该字体，大约 100–500 KB。", "خطوط مفتوحة من Google Fonts (رخصة OFL)، وكلها تتضمن السيريلية. يُنزَّل الخط عند اختياره، حوالي 100–500 KB.")));

        items.add(UItem.asHeader(t("Свой шрифт", "Custom Font", "自定义字体", "خط مخصص")));
        if (AlkuGramFonts.isDownloaded(AlkuGramFonts.CUSTOM)) {
            items.add(UItem.asRadio(BUTTON_CUSTOM, styled(AlkuGramFonts.CUSTOM, AlkuGramFonts.title(AlkuGramFonts.CUSTOM)), " ")
                .setChecked(AlkuGramFonts.CUSTOM.equals(current)));
        }
        items.add(UItem.asButton(BUTTON_PICK_FILE, R.drawable.msg_filehq, t("Выбрать файл .ttf / .otf…", "Choose a .ttf / .otf File…", "选择 .ttf / .otf 文件…", "اختر ملف .ttf / .otf…")).accent());
        items.add(UItem.asShadow(t("Подойдёт любой файл шрифта. Если у него нет переменной толщины, жирный текст будет нарисован утолщением.", "Any font file works. Without a variable weight, bold text is drawn emboldened.", "任何字体文件都可以。没有可变字重时，粗体文字会用加粗方式绘制。", "أي ملف خط يصلح. بدون وزن متغير، يُرسم النص العريض بتغليظ.")));
    }

    private void select(String id) {
        AlkuGramFonts.setCurrent(id);
        updatePreview();
        listView.adapter.update(true);
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == BUTTON_SYSTEM) {
            select(AlkuGramFonts.SYSTEM);
        } else if (item.id == BUTTON_CUSTOM) {
            select(AlkuGramFonts.CUSTOM);
        } else if (item.id == BUTTON_RESTART) {
            restartApp();
        } else if (item.id == BUTTON_PICK_FILE) {
            final Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"font/ttf", "font/otf", "font/sfnt", "application/x-font-ttf", "application/x-font-otf", "application/font-sfnt", "application/vnd.ms-opentype", "application/octet-stream"});
            try {
                startActivityForResult(intent, REQUEST_FONT_FILE);
            } catch (Exception e) {
                BulletinFactory.of(this).createErrorBulletin(t("Нет приложения для выбора файлов", "No app to pick files", "没有可用于选择文件的应用", "لا يوجد تطبيق لاختيار الملفات")).show();
            }
        } else if (item.id >= BUTTON_FONT && item.id < BUTTON_FONT + AlkuGramFonts.FONTS.length) {
            final String id = AlkuGramFonts.FONTS[item.id - BUTTON_FONT][0];
            if (AlkuGramFonts.isDownloaded(id)) {
                select(id);
                return;
            }
            if (!downloading.add(id)) return;
            listView.adapter.update(true);
            AlkuGramFonts.download(id, error -> {
                downloading.remove(id);
                if (getParentActivity() == null || listView == null) return;
                if (error == null) {
                    select(id);
                } else {
                    listView.adapter.update(true);
                    BulletinFactory.of(this).createErrorBulletin(t("Не удалось скачать шрифт: ", "Couldn't download the font: ", "无法下载字体: ", "تعذّر تنزيل الخط: ") + error).show();
                }
            });
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_FONT_FILE || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        final Context context = getParentActivity();
        if (context == null) return;
        AlkuGramFonts.importCustom(context, data.getData(), error -> {
            if (listView == null) return;
            if (error == null) {
                faces.remove(AlkuGramFonts.CUSTOM);
                select(AlkuGramFonts.CUSTOM);
            } else {
                BulletinFactory.of(this).createErrorBulletin(error).show();
            }
        });
    }

    private void restartApp() {
        final Context context = getParentActivity();
        if (context == null) return;
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(t("Шрифт", "Font", "字体", "الخط"));
        builder.setMessage(t("AlkuGram перезапустится с новым шрифтом.", "AlkuGram will restart with the new font.", "AlkuGram 将以新字体重新启动。", "سيُعاد تشغيل AlkuGram بالخط الجديد."));
        builder.setPositiveButton(t("Перезапустить", "Restart", "重启", "إعادة التشغيل"), (dialog, which) -> {
            final Intent launch = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
            if (launch == null) return;
            org.telegram.messenger.AlkuGramConfig.flush();
            context.startActivity(Intent.makeRestartActivityTask(launch.getComponent()));
            Runtime.getRuntime().exit(0);
        });
        builder.setNegativeButton(t("Позже", "Later", "稍后", "لاحقاً"), null);
        showDialog(builder.create());
    }
}
