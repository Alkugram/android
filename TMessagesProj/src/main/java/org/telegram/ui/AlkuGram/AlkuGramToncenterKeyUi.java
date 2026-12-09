/*
 * AlkuGram for Android: the screens around the toncenter.com key (AlkuGramToncenterKey): a one-time offer after
 * launch, getting the key with a progress dialog, and the menu of the "toncenter Key" setting.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import android.content.ClipboardManager;
import android.content.Context;

import org.telegram.messenger.AlkuGramToncenterKey;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

public final class AlkuGramToncenterKeyUi {

    private AlkuGramToncenterKeyUi() {
    }

    private static boolean scheduled;

    /** Once per install, ~2 s after the chat list shows: offers to get the key. */
    public static void maybePrompt(BaseFragment fragment) {
        if (scheduled || AlkuGramToncenterKey.wasPrompted() || AlkuGramToncenterKey.get() != null) {
            return;
        }
        scheduled = true;
        AndroidUtilities.runOnUIThread(() -> {
            scheduled = false;
            if (AlkuGramToncenterKey.wasPrompted() || AlkuGramToncenterKey.get() != null) {
                return;
            }
            if (fragment.getParentActivity() == null || fragment.isPaused() || fragment.getVisibleDialog() != null
                    || !UserConfig.getInstance(fragment.getCurrentAccount()).isClientActivated()) {
                return;
            }
            AlkuGramToncenterKey.setPrompted();
            AlertDialog.Builder b = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
            b.setTitle(alkuL("Быстрая проверка подарков и номеров", "Faster Gift and Number Checks", "更快的礼物与号码检查", "فحوصات أسرع للهدايا والأرقام"));
            b.setMessage(alkuL("AlkuGram проверяет подарки и номера Fragment в блокчейне через toncenter.com: сдан ли подарок в аренду, выставлен ли на продажу, кому на самом деле принадлежит номер. Без ключа toncenter отвечает только на 1 запрос в секунду, поэтому проверки идут медленно.\n\nБесплатный личный ключ ускоряет их в 10 раз. AlkuGram сам получит его у официального бота @tonapibot: возьмёт уже активный ключ или создаст новый. Ключ хранится только на этом устройстве.", "AlkuGram checks gifts and Fragment numbers on the blockchain through toncenter.com: whether a gift is rented out or listed for sale, and who really owns a number. Without a key toncenter answers only 1 request per second, so the checks are slow.\n\nA free personal key makes them 10 times faster. AlkuGram gets it from the official @tonapibot by itself: it takes your active key or creates a new one. The key is stored only on this device.", "AlkuGram 通过 toncenter.com 在区块链上检查礼物和 Fragment 号码：礼物是否已出租或已挂牌出售，以及号码的真正所有者。没有密钥时，toncenter 每秒只响应 1 次请求，因此检查很慢。\n\n免费的个人密钥能使检查快 10 倍。AlkuGram 会自行从官方 @tonapibot 获取：使用你已有的有效密钥，或创建新密钥。密钥只保存在此设备上。", "يفحص AlkuGram الهدايا وأرقام Fragment على سلسلة الكتل عبر toncenter.com: هل الهدية مؤجَّرة أو معروضة للبيع، ومن يملك الرقم فعلًا. بدون مفتاح يجيب toncenter على طلب واحد فقط في الثانية، لذا تكون الفحوصات بطيئة.\n\nمفتاح شخصي مجاني يجعلها أسرع بـ 10 مرات. يحصل عليه AlkuGram بنفسه من @tonapibot الرسمي: يأخذ مفتاحك النشط أو ينشئ مفتاحًا جديدًا. يُحفظ المفتاح على هذا الجهاز فقط."));
            b.setPositiveButton(alkuL("Получить ключ", "Get Key", "获取密钥", "الحصول على المفتاح"), (d, w) -> fetch(fragment, null));
            b.setNegativeButton(alkuL("Позже", "Later", "稍后", "لاحقاً"), (d, w) -> BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info,
                    alkuL("Ключ можно получить позже: ", "You can get the key later: ", "稍后可以获取密钥： ", "يمكنك الحصول على المفتاح لاحقًا: ") + AlkuGramToncenterKey.settingsPath()).show());
            fragment.showDialog(b.create());
        }, 2000);
    }

    /** Gets the key from @tonapibot with a progress dialog, then reports it. */
    public static void fetch(BaseFragment fragment, Runnable after) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        final AlertDialog progress = new AlertDialog(fragment.getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER);
        progress.setCanCancel(false);
        progress.show();
        AlkuGramToncenterKey.fetch(fragment.getCurrentAccount(), (key, created, error) -> {
            try {
                progress.dismiss();
            } catch (Exception ignore) {
            }
            if (key != null) {
                String sub = created
                        ? alkuL("Создан ключ " + AlkuGramToncenterKey.mask(key) + " (бесплатный тариф, 10 запросов в секунду)",
                                "Created key " + AlkuGramToncenterKey.mask(key) + " (free plan, 10 requests per second)",
                                "已创建密钥 " + AlkuGramToncenterKey.mask(key) + "（免费方案，每秒 10 次请求）",
                                "أُنشئ المفتاح " + AlkuGramToncenterKey.mask(key) + " (الخطة المجانية، 10 طلبات في الثانية)")
                        : alkuL("Взят ваш активный ключ " + AlkuGramToncenterKey.mask(key), "Took your active key " + AlkuGramToncenterKey.mask(key), "已使用你的有效密钥 " + AlkuGramToncenterKey.mask(key), "أُخذ مفتاحك النشط " + AlkuGramToncenterKey.mask(key));
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check,
                        alkuL("Ключ toncenter подключён", "toncenter key connected", "toncenter 密钥已连接", "مفتاح toncenter متصل"), sub).show();
            } else {
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.error,
                        alkuL("Не удалось получить ключ", "Couldn't get the key", "无法获取密钥", "تعذّر الحصول على المفتاح"), error != null ? error : "").show();
            }
            if (after != null) {
                after.run();
            }
        });
    }

    /** The "toncenter Key" setting's menu. */
    public static void showMenu(BaseFragment fragment, Runnable refresh) {
        final Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final String key = AlkuGramToncenterKey.get();
        final java.util.ArrayList<CharSequence> items = new java.util.ArrayList<>();
        final java.util.ArrayList<Runnable> actions = new java.util.ArrayList<>();
        items.add(key == null ? alkuL("Получить автоматически", "Get Automatically", "自动获取", "الحصول تلقائيًا") : alkuL("Получить заново", "Get Again", "重新获取", "الحصول مجدداً"));
        actions.add(() -> fetch(fragment, refresh));
        items.add(alkuL("Вставить свой ключ", "Paste Your Key", "粘贴密钥", "لصق المفتاح"));
        actions.add(() -> {
            CharSequence clip = null;
            try {
                ClipboardManager cm = (ClipboardManager) ApplicationLoader.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                    clip = cm.getPrimaryClip().getItemAt(0).coerceToText(context);
                }
            } catch (Exception ignore) {
            }
            String found = AlkuGramToncenterKey.findKey(clip);
            if (found == null) {
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.error,
                        alkuL("В буфере нет ключа", "No key in the clipboard", "剪贴板中没有密钥", "لا يوجد مفتاح في الحافظة"),
                        alkuL("Скопируйте ключ toncenter — 64 символа 0-9 и a-f", "Copy a toncenter key: 64 characters 0-9 and a-f", "复制 toncenter 密钥：64 个字符，0-9 和 a-f", "انسخ مفتاح toncenter: 64 حرفًا من 0-9 و a-f")).show();
                return;
            }
            AlkuGramToncenterKey.set(found);
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check,
                    alkuL("Ключ toncenter подключён", "toncenter key connected", "toncenter 密钥已连接", "مفتاح toncenter متصل"), AlkuGramToncenterKey.mask(found)).show();
            if (refresh != null) {
                refresh.run();
            }
        });
        if (key != null) {
            items.add(alkuL("Скопировать ключ", "Copy Key", "复制密钥", "نسخ المفتاح"));
            actions.add(() -> {
                AndroidUtilities.addToClipboard(key);
                BulletinFactory.of(fragment).createCopyBulletin(alkuL("Ключ скопирован", "Key copied", "密钥已复制", "تم نسخ المفتاح")).show();
            });
            items.add(alkuL("Удалить с устройства", "Remove from Device", "从设备移除", "إزالة من الجهاز"));
            actions.add(() -> {
                AlkuGramToncenterKey.set(null);
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.ic_delete,
                        alkuL("Ключ toncenter удалён с устройства", "toncenter key removed from this device", "已从此设备移除 toncenter 密钥", "أُزيل مفتاح toncenter من هذا الجهاز")).show();
                if (refresh != null) {
                    refresh.run();
                }
            });
        }
        AlertDialog.Builder b = new AlertDialog.Builder(context, fragment.getResourceProvider());
        b.setTitle(alkuL("Ключ toncenter", "toncenter Key", "toncenter 密钥", "مفتاح toncenter") + (key != null ? " · " + AlkuGramToncenterKey.mask(key) : ""));
        b.setItems(items.toArray(new CharSequence[0]), (d, which) -> actions.get(which).run());
        b.setNegativeButton(alkuL("Отмена", "Cancel", "取消", "إلغاء"), null);
        fragment.showDialog(b.create());
    }
}
