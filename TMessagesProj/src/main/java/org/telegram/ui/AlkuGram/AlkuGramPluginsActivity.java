/*
 * AlkuGram for Android — "Плагины" screen (iOS AlkuGramPluginsController).
 */

package org.telegram.ui.AlkuGram;

import android.content.ClipboardManager;
import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AlkuGramPlugins;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.LocaleController;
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

public class AlkuGramPluginsActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int BUTTON_CLIPBOARD = 1;
    private static final int BUTTON_AI_SKILL = 7;
    private static final int BUTTON_FILE = 2;
    private static final int REQUEST_PICK_JS = 7401;
    private static final int BUTTON_EXAMPLE = 10;
    private static final int BUTTON_PLUGIN = 100;

    private UniversalRecyclerView listView;
    private ArrayList<AlkuGramPlugins.Info> plugins = new ArrayList<>();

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
        actionBar.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Плагины", "Plugins", "插件", "الإضافات"));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });
        FrameLayout contentView = new FrameLayout(context);
        listView = new UniversalRecyclerView(this, this::fillItems, this::onClick, this::onLongClick);
        listView.setSections();
        listView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray, resourceProvider));
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        actionBar.setAdaptiveBackground(listView);
        return fragmentView = contentView;
    }

    private boolean isInstalled(String source) {
        AlkuGramPlugins.Info info = AlkuGramPlugins.parseInfo(source);
        if (info == null) {
            return false;
        }
        for (AlkuGramPlugins.Info plugin : plugins) {
            if (plugin.id.equals(info.id)) {
                return true;
            }
        }
        return false;
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        plugins = AlkuGramPlugins.installed();
        items.add(UItem.asHeader(org.telegram.messenger.AlkuGramLang.alkuL("Установленные", "Installed", "已安装", "المثبّتة")));
        if (plugins.isEmpty()) {
            items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Плагинов пока нет.", "No plugins yet.", "暂无插件。", "لا توجد إضافات بعد.")));
        } else {
            for (int i = 0; i < plugins.size(); i++) {
                AlkuGramPlugins.Info info = plugins.get(i);
                String text;
                if (!TextUtils.isEmpty(info.lastError)) {
                    text = "⚠️ " + info.lastError;
                } else {
                    text = "v" + info.version + (TextUtils.isEmpty(info.description) ? "" : " · " + info.description);
                }
                UItem item = UItem.asCheck(BUTTON_PLUGIN + i, info.name).setChecked(info.enabled);
                item.subtext = text;
                items.add(item);
            }
            items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Нажмите на плагин, чтобы включить или выключить его; зажмите, чтобы открыть настройки, удалить или скопировать код. Установить .js или .plugin из чата: зажмите сообщение с файлом → «Установить плагин».", "Tap a plugin to turn it on or off; touch and hold to open its settings, delete it or copy its code. Install a .js or .plugin from a chat: touch and hold a message with the file → “Install Plugin”.", "点按插件可开启或关闭；按住可打开其设置、删除或复制代码。从聊天安装 .js 或 .plugin：按住带有该文件的消息 → “安装插件”。", "اضغط على الإضافة لتشغيلها أو إيقافها؛ المس مطولًا لفتح إعداداتها أو حذفها أو نسخ رمزها البرمجي. لتثبيت .js أو .plugin من دردشة: المس مطولًا رسالة تحتوي الملف → «تثبيت الإضافة».")));
        }

        items.add(UItem.asHeader(org.telegram.messenger.AlkuGramLang.alkuL("Добавить", "Add", "添加", "إضافة")));
        items.add(UItem.asButton(BUTTON_FILE, R.drawable.msg_folders, org.telegram.messenger.AlkuGramLang.alkuL("Из файла", "From a File", "从文件", "من ملف")));
        items.add(UItem.asButton(BUTTON_CLIPBOARD, R.drawable.msg_copy, org.telegram.messenger.AlkuGramLang.alkuL("Из буфера обмена", "From Clipboard", "从剪贴板", "من الحافظة")));
        for (int i = 0; i < AlkuGramPlugins.EXAMPLES.length; i++) {
            items.add(UItem.asButton(BUTTON_EXAMPLE + i, org.telegram.messenger.AlkuGramLang.alkuL("Пример: ", "Example: ", "示例：", "مثال: ") + AlkuGramPlugins.EXAMPLES[i][0], isInstalled(AlkuGramPlugins.EXAMPLES[i][1]) ? org.telegram.messenger.AlkuGramLang.alkuL("Установлен", "Installed", "已安装", "مثبّت") : ""));
        }
        // AlkuGram (iOS 13.2): the API reference and the skill for AI assistants.
        items.add(UItem.asShadow(null));
        items.add(UItem.asButton(BUTTON_AI_SKILL, R.drawable.msg_bot, org.telegram.messenger.AlkuGramLang.alkuL("Написать плагин с ИИ", "Write a Plugin with AI", "使用 AI 编写插件", "كتابة إضافة بالذكاء الاصطناعي"), "GitHub"));
        items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Справочник API и навык для ChatGPT, Claude и других ИИ: отправьте PLUGIN_API.md ассистенту вместе с задачей, и он напишет плагин. Те же файлы присылает @AlkuHelperbot по команде /plugins.", "The API reference and a skill for ChatGPT, Claude and other AI assistants: send PLUGIN_API.md along with your task and the assistant writes the plugin. @AlkuHelperbot sends the same files with /plugins.", "供 ChatGPT、Claude 等 AI 使用的 API 参考与技能：将 PLUGIN_API.md 与任务一并发给助手即可编写插件。@AlkuHelperbot 通过 /plugins 发送相同文件。", "مرجع API ومهارة لـ ChatGPT وClaude ومساعدي AI آخرين: أرسل PLUGIN_API.md مع مهمتك فيكتب المساعد الإضافة. يرسل @AlkuHelperbot نفس الملفات بـ /plugins.")));
        items.add(UItem.asShadow(org.telegram.messenger.AlkuGramLang.alkuL("Перед установкой AlkuGram проверяет код и предупреждает об опасном: удаление аккаунта, сеансы, пароль, платежи, отправка данных на чужие серверы, скрытый код. Проверка не гарантирует безопасность. ", "Before installing, AlkuGram reads the code and warns about risky things: deleting the account, sessions, the password, payments, sending data to other servers, hidden code. The check is not a guarantee. ", "安装前，AlkuGram 会读取代码并警告危险操作：删除账号、会话、密码、付款、向其他服务器发送数据、隐藏代码。此检查不能作为保证。 ", "قبل التثبيت يقرأ AlkuGram الرمز ويحذّر من الأمور الخطرة: حذف الحساب والجلسات وكلمة المرور والمدفوعات وإرسال البيانات إلى خوادم أخرى والرمز المخفي. الفحص ليس ضمانًا. ") + org.telegram.messenger.AlkuGramLang.alkuL("Плагин — это JavaScript-файл с шапкой «// @name …» или .plugin в формате exteraGram (Python). Он может менять текст перед отправкой, добавлять пункты в меню сообщения и вызывать методы Telegram от вашего аккаунта: send_request({\"_\": \"messages.sendMessage\", …}) или AlkuGram.sendRequest. Java-классы exteraGram (org.telegram…) недоступны. Устанавливайте только плагины, которым доверяете: они действуют от вашего имени.", "A plugin is a JavaScript file with a “// @name …” header or an exteraGram .plugin (Python). It can change text before sending, add items to the message menu and call Telegram methods as your account: send_request({\"_\": \"messages.sendMessage\", …}) or AlkuGram.sendRequest. exteraGram’s Java classes (org.telegram…) aren’t available. Install only plugins you trust: they act on your behalf.",
            "插件是带有「// @name …」头的 JavaScript 文件，或 exteraGram 的 .plugin（Python）。它可以在发送前修改文字、向消息菜单添加项目，并以你的账号调用 Telegram 方法：send_request({\"_\": \"messages.sendMessage\", …}) 或 AlkuGram.sendRequest。exteraGram 的 Java 类（org.telegram…）不可用。只安装你信任的插件：它们以你的名义操作。",
            "الإضافة ملف JavaScript بعنوان «// @name …» أو .plugin بتنسيق exteraGram (Python). يمكنها تغيير النص قبل الإرسال وإضافة عناصر إلى قائمة الرسالة واستدعاء طرق Telegram من حسابك: send_request({\"_\": \"messages.sendMessage\", …}) أو AlkuGram.sendRequest. فئات Java في exteraGram (org.telegram…) غير متاحة. ثبّت فقط الإضافات التي تثق بها: فهي تعمل باسمك.")));
    }

    private void toast(String text) {
        BulletinFactory.of(this).createSimpleBulletin(R.raw.info, text).show();
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResultFragment(requestCode, resultCode, data);
        if (requestCode != REQUEST_PICK_JS || resultCode != android.app.Activity.RESULT_OK || data == null) {
            return;
        }
        final ArrayList<android.net.Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                uris.add(data.getClipData().getItemAt(i).getUri());
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        // AlkuGram (iOS 13.2): every file goes through the safety check, one after another.
        final ArrayList<String> sources = new ArrayList<>();
        for (android.net.Uri uri : uris) {
            try (java.io.InputStream in = ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri)) {
                if (in == null) {
                    continue;
                }
                final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                final byte[] buf = new byte[8192];
                int r;
                while ((r = in.read(buf)) > 0 && out.size() < 1024 * 1024) {
                    out.write(buf, 0, r);
                }
                sources.add(out.toString("UTF-8"));
            } catch (Exception e) {
                org.telegram.messenger.FileLog.e(e);
            }
        }
        installNext(sources, 0, 0, null, false);
    }

    private void installNext(ArrayList<String> sources, int index, int installed, String lastName, boolean anyPlugin) {
        if (index >= sources.size()) {
            if (installed == 1) {
                toast(org.telegram.messenger.AlkuGramLang.alkuL("Установлен «", "Installed “", "已安装「", "تم تثبيت «") + lastName + "»");
            } else if (installed > 1) {
                toast(org.telegram.messenger.AlkuGramLang.alkuL("Установлено плагинов: ", "Plugins installed: ", "已安装插件：", "إضافات مثبّتة: ") + installed);
            } else if (!anyPlugin) {
                toast(org.telegram.messenger.AlkuGramLang.alkuL("Это не плагин: нужен .js со строкой «// @name …» или .plugin exteraGram", "Not a plugin: a .js file with a “// @name …” line or an exteraGram .plugin is required", "不是插件：需要带有「// @name …」行的 .js 文件或 exteraGram 的 .plugin", "ليس مكوّنًا إضافيًا: يلزم ملف .js يحتوي سطر «// @name …» أو .plugin من exteraGram"));
            }
            return;
        }
        org.telegram.messenger.AlkuGramPluginScanner.installChecked(getParentActivity(), getResourceProvider(), sources.get(index), (info, notPlugin) ->
            installNext(sources, index + 1, installed + (info != null ? 1 : 0), info != null ? info.name : lastName, anyPlugin || !notPlugin));
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == BUTTON_FILE) {
            final android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.putExtra(android.content.Intent.EXTRA_MIME_TYPES, new String[] { "application/javascript", "text/javascript", "application/x-javascript", "text/plain", "application/octet-stream" });
            intent.putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true);
            try {
                startActivityForResult(intent, REQUEST_PICK_JS);
            } catch (Exception e) {
                toast(org.telegram.messenger.AlkuGramLang.alkuL("Нет приложения для выбора файлов", "No app to pick files", "没有可用于选择文件的应用", "لا يوجد تطبيق لاختيار الملفات"));
            }
            return;
        }
        if (item.id == BUTTON_AI_SKILL) {
            org.telegram.messenger.browser.Browser.openUrl(getParentActivity(), "https://github.com/Alkury/alkugram-plugin-skill");
            return;
        }
        if (item.id == BUTTON_CLIPBOARD) {
            ClipboardManager clipboard = (ClipboardManager) ApplicationLoader.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE);
            CharSequence text = clipboard != null && clipboard.hasPrimaryClip() && clipboard.getPrimaryClip().getItemCount() > 0 ? clipboard.getPrimaryClip().getItemAt(0).coerceToText(getContext()) : null;
            if (TextUtils.isEmpty(text)) {
                toast(org.telegram.messenger.AlkuGramLang.alkuL("В буфере обмена нет текста", "The clipboard has no text", "剪贴板中没有文本", "لا يوجد نص في الحافظة"));
                return;
            }
            org.telegram.messenger.AlkuGramPluginScanner.installChecked(getParentActivity(), getResourceProvider(), text.toString(), (info, notPlugin) -> {
                if (info != null) {
                    toast(org.telegram.messenger.AlkuGramLang.alkuL("Установлен «", "Installed “", "已安装「", "تم تثبيت «") + info.name + "»");
                } else if (notPlugin) {
                    toast(org.telegram.messenger.AlkuGramLang.alkuL("Это не плагин: нет строки «// @name …» или __name__ и BasePlugin", "Not a plugin: no “// @name …” line or __name__ and BasePlugin", "不是插件：没有「// @name …」行或 __name__ 与 BasePlugin", "ليس مكوّنًا إضافيًا: لا سطر «// @name …» ولا __name__ وBasePlugin"));
                }
            });
        } else if (item.id >= BUTTON_EXAMPLE && item.id < BUTTON_EXAMPLE + AlkuGramPlugins.EXAMPLES.length) {
            AlkuGramPlugins.Info info = AlkuGramPlugins.install(AlkuGramPlugins.EXAMPLES[item.id - BUTTON_EXAMPLE][1]);
            if (info != null) {
                toast(org.telegram.messenger.AlkuGramLang.alkuL("Установлен «", "Installed “", "已安装「", "تم تثبيت «") + info.name + "»");
            }
        } else if (item.id >= BUTTON_PLUGIN && item.id - BUTTON_PLUGIN < plugins.size()) {
            AlkuGramPlugins.Info info = plugins.get(item.id - BUTTON_PLUGIN);
            AlkuGramPlugins.setEnabled(info.id, !info.enabled);
        }
    }

    private void showSafetyReport(AlkuGramPlugins.Info info) {
        final org.telegram.messenger.AlkuGramPluginScanner.Report report = org.telegram.messenger.AlkuGramPluginScanner.scan(AlkuGramPlugins.source(info.id));
        final AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), resourceProvider);
        builder.setTitle(org.telegram.messenger.AlkuGramLang.alkuL("Проверка безопасности", "Safety Check", "安全检查", "فحص الأمان"));
        builder.setMessage(report.fullText() + "\n\n" + org.telegram.messenger.AlkuGramLang.alkuL("Проверка читает код и ищет опасное: доступ к аккаунту, отправку данных, скрытый код. Она не гарантирует безопасность.", "The check reads the code for what is risky: account access, sending data out, hidden code. It is not a guarantee.", "检查会读取代码以查找危险内容：访问账号、向外发送数据、隐藏代码。这不能作为保证。", "يقرأ الفحص الرمز بحثًا عما هو خطر: الوصول إلى الحساب وإرسال البيانات إلى الخارج والرمز المخفي. وهو ليس ضمانًا."));
        builder.setPositiveButton(LocaleController.getString(R.string.OK), null);
        showDialog(builder.create());
    }

    private boolean onLongClick(UItem item, View view, int position, float x, float y) {
        if (item.id < BUTTON_PLUGIN || item.id - BUTTON_PLUGIN >= plugins.size()) {
            return false;
        }
        AlkuGramPlugins.Info info = plugins.get(item.id - BUTTON_PLUGIN);
        // As on iOS (and exteraGram): a plugin with settings opens them; copying and deleting are at the bottom of the page.
        if (info.enabled && TextUtils.isEmpty(info.lastError) && (info.isPython || AlkuGramPlugins.hasSettings(info.id))) {
            final ArrayList<AlkuGramPythonPluginSettingsActivity.FooterAction> footer = new ArrayList<>();
            footer.add(new AlkuGramPythonPluginSettingsActivity.FooterAction(org.telegram.messenger.AlkuGramLang.alkuL("Скопировать код", "Copy Code", "复制代码", "نسخ الرمز"), false, fragment -> {
                String source = AlkuGramPlugins.source(info.id);
                if (source != null) {
                    AndroidUtilities.addToClipboard(source);
                    toast(org.telegram.messenger.AlkuGramLang.alkuL("Код скопирован", "Code copied", "代码已复制", "تم نسخ الرمز"));
                }
            }));
            footer.add(new AlkuGramPythonPluginSettingsActivity.FooterAction(org.telegram.messenger.AlkuGramLang.alkuL("Проверка безопасности", "Safety Check", "安全检查", "فحص الأمان"), false, fragment -> showSafetyReport(info)));
            footer.add(new AlkuGramPythonPluginSettingsActivity.FooterAction(org.telegram.messenger.AlkuGramLang.alkuL("Удалить плагин", "Delete Plugin", "删除插件", "حذف الإضافة"), true, fragment -> {
                AlkuGramPlugins.remove(info.id);
                fragment.finishFragment();
            }));
            // A settings page written in Loom (AlkuGram.settingsLoom) takes the place of the rows page.
            final org.telegram.ui.ActionBar.BaseFragment loom = info.isPython ? null : AlkuGramPlugins.loomSettingsScreen(info.id, info.name, footer);
            if (loom != null) {
                presentFragment(loom);
                return true;
            }
            presentFragment(new AlkuGramPythonPluginSettingsActivity(info.name, info.isPython
                ? AlkuGramPythonPluginSettingsActivity.pythonSource(info.id, footer)
                : AlkuGramPlugins.screenSource(info.id, "settings", footer)));
            return true;
        }
        ArrayList<String> lines = new ArrayList<>();
        if (!TextUtils.isEmpty(info.author)) {
            lines.add(org.telegram.messenger.AlkuGramLang.alkuL("Автор: ", "Author: ", "作者：", "المؤلف: ") + info.author);
        }
        if (!TextUtils.isEmpty(info.description)) {
            lines.add(info.description);
        }
        // AlkuGram (iOS 13.2): the safety check's verdict, the full report behind the button.
        lines.add(org.telegram.messenger.AlkuGramPluginScanner.scan(AlkuGramPlugins.source(info.id)).shortText());
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), resourceProvider);
        builder.setTitle(info.name);
        if (!lines.isEmpty()) {
            builder.setMessage(TextUtils.join("\n", lines));
        }
        builder.setNeutralButton(org.telegram.messenger.AlkuGramLang.alkuL("Проверка", "Safety Check", "安全检查", "فحص الأمان"), (d, w) -> showSafetyReport(info));
        final boolean hasSettings = info.isPython && info.enabled && TextUtils.isEmpty(info.lastError);
        final CharSequence[] actions = hasSettings
            ? new CharSequence[] { org.telegram.messenger.AlkuGramLang.alkuL("Настройки", "Settings", "设置", "الإعدادات"), org.telegram.messenger.AlkuGramLang.alkuL("Скопировать код", "Copy Code", "复制代码", "نسخ الرمز"), org.telegram.messenger.AlkuGramLang.alkuL("Удалить плагин", "Delete Plugin", "删除插件", "حذف الإضافة") }
            : new CharSequence[] { org.telegram.messenger.AlkuGramLang.alkuL("Скопировать код", "Copy Code", "复制代码", "نسخ الرمز"), org.telegram.messenger.AlkuGramLang.alkuL("Удалить плагин", "Delete Plugin", "删除插件", "حذف الإضافة") };
        builder.setItems(actions, (dialog, index) -> {
            final int which = hasSettings ? index - 1 : index;
            if (which < 0) {
                presentFragment(new AlkuGramPythonPluginSettingsActivity(info.id, info.name));
            } else if (which == 0) {
                String source = AlkuGramPlugins.source(info.id);
                if (source != null) {
                    AndroidUtilities.addToClipboard(source);
                    toast(org.telegram.messenger.AlkuGramLang.alkuL("Код скопирован", "Code copied", "代码已复制", "تم نسخ الرمز"));
                }
            } else {
                AlkuGramPlugins.remove(info.id);
            }
        });
        showDialog(builder.create());
        return true;
    }
}
