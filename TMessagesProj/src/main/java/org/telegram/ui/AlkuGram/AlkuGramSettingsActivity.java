/*
 * AlkuGram for Android — the AlkuGram menu (eye button in the chat list header, item in Settings).
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Premium.GLIcon.GLIconRenderer;
import org.telegram.ui.Components.Premium.GLIcon.GLIconTextureView;
import org.telegram.ui.Components.Premium.GLIcon.Icon3D;
import org.telegram.ui.Components.Premium.StarParticlesView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.GradientHeaderActivity;

import java.util.ArrayList;

/**
 * Header: the logo as a 3D coin on the Telegram Premium star engine (spin on open, idle re-spins,
 * drag to rotate, flick to burst particles) with blue particles, then "AlkuGram" and «Версия · сборка».
 *
 * As on iOS (build 308) the settings live in category pages ({@link AlkuGramSettingsCategoryActivity}); this screen
 * lists the categories between the plugins / tips rows and "Report a Problem".
 */
public class AlkuGramSettingsActivity extends GradientHeaderActivity implements NotificationCenter.NotificationCenterDelegate {

    private static final int[] PARTICLE_COLORS = { 0xFF58BEFF, 0xFF2F8CF0, 0xFF1A5CD6, 0xFF8FD3FF };

    private static final int BUTTON_BACKGROUND = 23;
    private static final int BUTTON_PLUGINS = 24;
    private static final int BUTTON_CHANNEL = 20;
    private static final int BUTTON_WELCOME = 21;
    private static final int BUTTON_ADMIN = 44;
    private static final int BUTTON_UPDATE = 50;
    private static final int BUTTON_RESET_HINTS = 54;
    private static final int BUTTON_PUSH_RELAY = 109;
    private static final int BUTTON_REPORT_PROBLEM = 110;
    /** Category rows: this plus the page id. */
    private static final int BUTTON_CATEGORY = 200;

    private UniversalAdapter adapter;
    private GLIconTextureView iconTextureView;

    public AlkuGramSettingsActivity() {
        setWhiteBackground(true);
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
        if (id == NotificationCenter.alkuGramSettingsChanged && adapter != null) {
            adapter.update(true);
        }
    }

    /** "Restore Conversations": the confirmation, then the reload. Also a row of the main settings list. */
    public static void showRestoreConversations(org.telegram.ui.ActionBar.BaseFragment fragment) {
        if (org.telegram.messenger.AlkuGramRestoreConversations.isRunning() || fragment.getParentActivity() == null) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
        builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Восстановить переписки", "Restore Conversations", "恢复聊天记录", "استعادة المحادثات"));
        builder.setMessage(org.telegram.messenger.AlkuGramLang.alkuL("Список чатов загрузится с сервера заново, а у самых свежих чатов — последние сообщения. Ничего сохранённого не удаляется. Поможет, если чат пропал из списка или папки. Можно пользоваться приложением, пока идёт загрузка.", "The chat list loads again from the server, with the latest messages of the newest chats. Nothing saved is deleted. It helps when a chat is missing from the list or a folder. The app can be used meanwhile.", "聊天列表会从服务器重新加载，最近的聊天会带上最新消息。已保存的内容不会删除。聊天从列表或文件夹里消失时可以用。加载时仍可使用应用。", "تُحمَّل قائمة الدردشات من الخادم من جديد، مع آخر رسائل أحدث الدردشات. لا يُحذف شيء محفوظ. يفيد إذا اختفت دردشة من القائمة أو مجلد. يمكن استخدام التطبيق أثناء التحميل."));
        final int account = fragment.getCurrentAccount();
        builder.setPositiveButton(org.telegram.messenger.AlkuGramLang.alkuL("Восстановить", "Restore", "恢复", "استعادة"), (dialog, which) -> org.telegram.messenger.AlkuGramRestoreConversations.start(account));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
    }

    @Override
    public View createView(Context context) {
        super.createView(context);

        FrameLayout aboveTitleView = new FrameLayout(context);
        aboveTitleView.setClickable(true);
        iconTextureView = new GLIconTextureView(context, GLIconRenderer.DIALOG_STYLE, Icon3D.TYPE_ALKUGRAM);
        iconTextureView.setStarParticlesView(particlesView);
        aboveTitleView.addView(iconTextureView, LayoutHelper.createFrame(190, 190, Gravity.CENTER, 0, 32, 0, 12));
        configureHeader("AlkuGram", AlkuGramConfig.getVersionString(), aboveTitleView, null);
        // The stock header splits the subtitle into two balanced lines; the version string stays on one.
        backgroundView.subtitleView.setMaxWidth(Integer.MAX_VALUE);

        listView.setOnItemClickListener((view, position, x, y) -> {
            UItem item = adapter.getItem(position);
            if (item != null) {
                onClick(item, view);
            }
        });
        return fragmentView;
    }

    @Override
    public StarParticlesView createParticlesView() {
        return new StarParticlesView(getContext()) {
            @Override
            protected void configure() {
                drawable = new Drawable(50) {
                    @Override
                    protected int getPathColor(int i) {
                        return ColorUtils.setAlphaComponent(PARTICLE_COLORS[i % PARTICLE_COLORS.length], 200);
                    }
                };
                drawable.type = 100;
                drawable.roundEffect = false;
                drawable.useRotate = false;
                drawable.useBlur = true;
                drawable.checkBounds = true;
                drawable.isCircle = false;
                drawable.size1 = 4;
                drawable.k1 = drawable.k2 = drawable.k3 = 0.98f;
                drawable.init();
            }

            @Override
            protected int getStarsRectWidth() {
                return getMeasuredWidth();
            }
        };
    }

    @Override
    protected RecyclerView.Adapter<?> createAdapter() {
        return adapter = new UniversalAdapter(listView, getContext(), currentAccount, classGuid, true, this::fillItems, getResourceProvider());
    }

    private static UItem toggle(int id, String title, String text, boolean checked) {
        UItem item = UItem.asCheck(id, title).setChecked(checked);
        item.subtext = text;
        return item;
    }

    /** A category row: icon, title and what it holds under it, as iOS lists its categories. */
    public static final class CategoryFactory extends UItem.UItemFactory<org.telegram.ui.Cells.TextCell> {
        static { setup(new CategoryFactory()); }

        @Override
        public org.telegram.ui.Cells.TextCell createView(Context context, org.telegram.ui.Components.RecyclerListView listView, int currentAccount, int classGuid, org.telegram.ui.ActionBar.Theme.ResourcesProvider resourcesProvider) {
            org.telegram.ui.Cells.TextCell cell = new org.telegram.ui.Cells.TextCell(context, resourcesProvider);
            cell.heightDp = 58;
            return cell;
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, org.telegram.ui.Components.UniversalRecyclerView listView) {
            org.telegram.ui.Cells.TextCell cell = (org.telegram.ui.Cells.TextCell) view;
            cell.setTextAndIcon(item.text, item.iconResId, divider);
            cell.setSubtitle(item.subtext);
            cell.setColors(org.telegram.ui.ActionBar.Theme.key_windowBackgroundWhiteGrayIcon, org.telegram.ui.ActionBar.Theme.key_windowBackgroundWhiteBlackText);
        }

        public static UItem of(int id, int iconResId, CharSequence title, CharSequence summary) {
            UItem item = UItem.ofFactory(CategoryFactory.class);
            item.id = id;
            item.iconResId = iconResId;
            item.text = title;
            item.subtext = summary;
            return item;
        }
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asFullyCustom(getHeader(getContext())));

        // AlkuGram: a newer build published in the admin panel (iOS "Update available" row).
        if (org.telegram.messenger.AlkuGramUpdateChecker.hasUpdate()) {
            items.add(UItem.asButton(BUTTON_UPDATE, R.drawable.msg_download, org.telegram.messenger.AlkuGramLang.alkuL("Доступно обновление", "Update Available", "有可用更新", "يتوفر تحديث"),
                org.telegram.messenger.AlkuGramLang.alkuL("сборка ", "build ", "版本 ", "النسخة ") + org.telegram.messenger.AlkuGramUpdateChecker.latestBuild()).accent());
            items.add(UItem.asShadow(null));
        }

        // AlkuGram: the admin panel is shown only to @alkury (the server key is the real protection).
        if (AlkuGramStatsActivity.isAdminAccount(currentAccount)) {
            items.add(UItem.asButton(BUTTON_ADMIN, R.drawable.msg_stats, org.telegram.messenger.AlkuGramLang.alkuL("Админка", "Admin", "管理", "الإدارة"), org.telegram.messenger.AlkuGramLang.alkuL("Статистика", "Statistics", "统计", "الإحصائيات")));
            items.add(UItem.asShadow(null));
        }

        // iOS order: update, admin, tips, plugins, the categories, then "Report a Problem".
        items.add(UItem.asButton(BUTTON_RESET_HINTS, R.drawable.msg_reset, org.telegram.messenger.AlkuGramLang.alkuL("Показать подсказки заново", "Show Tips Again", "再次显示提示", "إظهار التلميحات مجددًا")));
        int enabledPlugins = 0;
        for (org.telegram.messenger.AlkuGramPlugins.Info info : org.telegram.messenger.AlkuGramPlugins.installed()) {
            if (info.enabled) {
                enabledPlugins++;
            }
        }
        items.add(UItem.asButton(BUTTON_PLUGINS, R.drawable.msg_bots, org.telegram.messenger.AlkuGramLang.alkuL("Плагины", "Plugins", "插件", "الإضافات"), enabledPlugins > 0 ? Integer.toString(enabledPlugins) : ""));
        items.add(UItem.asShadow(null));

        for (int page : AlkuGramSettingsCategoryActivity.PAGES) {
            items.add(CategoryFactory.of(BUTTON_CATEGORY + page, AlkuGramSettingsCategoryActivity.icon(page), AlkuGramSettingsCategoryActivity.title(page), AlkuGramSettingsCategoryActivity.summary(page)));
        }
        items.add(UItem.asShadow(null));

        // Android only: background work and how notifications arrive (iOS keeps "Background Work" on its Dynamic
        // Island page, which Android doesn't have), and the AlkuGram channel and intro.
        items.add(UItem.asButton(BUTTON_BACKGROUND, R.drawable.msg_recent, org.telegram.messenger.AlkuGramLang.alkuL("Фоновая активность", "Background Activity", "后台活动", "النشاط في الخلفية"), AlkuGramConfig.backgroundActivityEnabled ? org.telegram.messenger.AlkuGramLang.alkuL("Вкл.", "On", "开", "تشغيل") : org.telegram.messenger.AlkuGramLang.alkuL("Выкл.", "Off", "关", "إيقاف")));
        items.add(UItem.asButton(BUTTON_PUSH_RELAY, R.drawable.msg_notifications, AlkuGramPushRelayActivity.title(), org.telegram.messenger.AlkuGramWebPush.isAvailable() && org.telegram.messenger.AlkuGramWebPush.isEnabled() ? org.telegram.messenger.AlkuGramLang.alkuL("Ретранслятор", "Relay", "中继", "ترحيل") : org.telegram.messenger.AlkuGramLang.alkuL("Фоновое соединение", "Background connection", "后台连接", "اتصال في الخلفية")));
        items.add(UItem.asButton(BUTTON_CHANNEL, R.drawable.msg_channel, org.telegram.messenger.AlkuGramLang.alkuL("Канал AlkuGram", "AlkuGram channel", "AlkuGram 频道", "قناة AlkuGram"), "@Alkugram"));
        items.add(UItem.asButton(BUTTON_WELCOME, R.drawable.msg_info, org.telegram.messenger.AlkuGramLang.alkuL("Что умеет AlkuGram", "What AlkuGram can do", "AlkuGram 能做什么", "ماذا يفعل AlkuGram")));
        items.add(UItem.asShadow(null));

        // AlkuGram (iOS 316 / 324): a diagnostics report to @AlkuHelperbot.
        items.add(UItem.asButton(BUTTON_REPORT_PROBLEM, R.drawable.msg_report, org.telegram.messenger.AlkuGramLang.alkuL("Сообщить о проблеме", "Report a Problem", "报告问题", "الإبلاغ عن مشكلة")));
        items.add(UItem.asShadow(null));
    }

    private void onClick(UItem item, View view) {
        if (item.id > BUTTON_CATEGORY) {
            presentFragment(new AlkuGramSettingsCategoryActivity(item.id - BUTTON_CATEGORY));
            return;
        }
        switch (item.id) {
            case BUTTON_RESET_HINTS:
                AlkuGramHints.resetAll();
                org.telegram.ui.Components.BulletinFactory.of(this).createSimpleBulletin(R.raw.info, org.telegram.messenger.AlkuGramLang.alkuL("Подсказки снова появятся на экранах, где есть скрытые возможности", "Tips will show again on screens with hidden features", "带有隐藏功能的屏幕会再次显示提示", "ستظهر النصائح مجددًا على الشاشات التي تحتوي ميزات مخفية")).show();
                break;
            case BUTTON_UPDATE:
                org.telegram.messenger.AlkuGramUpdateChecker.openDownload(getParentActivity());
                break;
            case BUTTON_PLUGINS:
                presentFragment(new AlkuGramPluginsActivity());
                break;
            case BUTTON_BACKGROUND:
                presentFragment(new AlkuGramBackgroundActivity());
                break;
            case BUTTON_PUSH_RELAY:
                presentFragment(new AlkuGramPushRelayActivity());
                break;
            case BUTTON_ADMIN:
                presentFragment(new AlkuGramStatsActivity());
                break;
            case BUTTON_CHANNEL:
                getMessagesController().openByUserName("Alkugram", this, 1);
                break;
            case BUTTON_WELCOME:
                AlkuGramWelcomeSheet.show(this, true);
                break;
            case BUTTON_REPORT_PROBLEM:
                org.telegram.messenger.AlkuGramDiagnostics.showReportProblem(this);
                break;
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (adapter != null) {
            adapter.update(false);
        }
        if (iconTextureView != null) {
            iconTextureView.setPaused(false);
            iconTextureView.setDialogVisible(false);
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        if (iconTextureView != null) {
            iconTextureView.setPaused(true);
            iconTextureView.setDialogVisible(true);
        }
    }
}
