/*
 * AlkuGram for Android — "Доступно обновление" (iOS AlkuGramUpdateChecker). Asks the AlkuGram service which Android build is
 * current (/v1/app/latest?platform=android, published from the admin panel) and offers the update when this install is
 * older. Checked when the app comes to the front, at most every few hours; "Позже" hides the offer for that build for a
 * day. A build older than min_build gets the offer every time, without "Позже".
 */

package org.telegram.messenger;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import android.app.Activity;
import android.text.TextUtils;

import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.LaunchActivity;

public class AlkuGramUpdateChecker {

    public static final String PLATFORM = "android";
    private static final long CHECK_INTERVAL_MS = 4 * 60 * 60 * 1000L;
    private static boolean checking;

    public static int currentBuild() {
        return BuildConfig.ALKUGRAM_BUILD;
    }

    public static int latestBuild() {
        return AlkuGramConfig.getPreferences().getInt(AlkuGramConfig.KEY_UPDATE_LATEST_BUILD, 0);
    }

    /** The "Доступно обновление" row in AlkuGram settings. */
    public static boolean hasUpdate() {
        return latestBuild() > currentBuild() && !TextUtils.isEmpty(AlkuGramConfig.getPreferences().getString(AlkuGramConfig.KEY_UPDATE_LATEST_URL, ""));
    }

    public static void openDownload(Activity activity) {
        final String url = AlkuGramConfig.getPreferences().getString(AlkuGramConfig.KEY_UPDATE_LATEST_URL, "");
        if (activity != null && !TextUtils.isEmpty(url)) {
            Browser.openUrl(activity, url);
        }
    }

    /** Main thread. {@code force} ignores the interval and "Позже". */
    public static void check(boolean force) {
        if (checking) {
            return;
        }
        final long now = System.currentTimeMillis();
        if (!force && now - AlkuGramConfig.getPreferences().getLong(AlkuGramConfig.KEY_UPDATE_LAST_CHECK, 0) < CHECK_INTERVAL_MS) {
            return;
        }
        checking = true;
        AlkuGramShopApi.get("/v1/app/latest?platform=" + PLATFORM, null, (result, error, code) -> {
            checking = false;
            if (result == null) {
                return;
            }
            AlkuGramConfig.getPreferences().edit().putLong(AlkuGramConfig.KEY_UPDATE_LAST_CHECK, now).apply();
            // An older server ignores the platform and returns the iOS release: never offer an .ipa here.
            if (!PLATFORM.equals(result.optString("platform"))) {
                return;
            }
            final int build = result.optInt("build", 0);
            final int minBuild = result.optInt("min_build", 0);
            final String url = result.optString("url", "");
            final String notes = result.optString("notes", "");
            final int previous = latestBuild();
            AlkuGramConfig.getPreferences().edit()
                .putInt(AlkuGramConfig.KEY_UPDATE_LATEST_BUILD, build)
                .putString(AlkuGramConfig.KEY_UPDATE_LATEST_URL, url)
                .apply();
            if (previous != build) {
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.alkuGramSettingsChanged);
            }
            if (build <= currentBuild() || TextUtils.isEmpty(url)) {
                return;
            }
            final boolean required = currentBuild() < minBuild;
            if (!required && !force) {
                final int postponedBuild = AlkuGramConfig.getPreferences().getInt(AlkuGramConfig.KEY_UPDATE_POSTPONED_BUILD, 0);
                final long postponedUntil = AlkuGramConfig.getPreferences().getLong(AlkuGramConfig.KEY_UPDATE_POSTPONED_UNTIL, 0);
                if (postponedBuild == build && System.currentTimeMillis() < postponedUntil) {
                    return;
                }
            }
            present(build, url, notes, required);
        });
    }

    private static void present(int build, String url, String notes, boolean required) {
        final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        String text = alkuL("Вышла сборка " + build + ", у вас " + currentBuild() + ".", "Build " + build + " is out, you have " + currentBuild() + ".", "已发布版本 " + build + "，你当前是 " + currentBuild() + "。", "صدرت النسخة " + build + "، ولديك " + currentBuild() + ".");
        if (!TextUtils.isEmpty(notes)) {
            text += "\n\n" + notes;
        }
        if (required) {
            text += "\n\n" + alkuL("Эта версия больше не поддерживается — обновитесь.", "This version is no longer supported — please update.", "此版本已不再支持——请更新。", "هذا الإصدار لم يعد مدعومًا — يُرجى التحديث.");
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
        builder.setTitle(alkuL("Доступно обновление", "Update available", "有可用更新", "يتوفر تحديث"));
        builder.setMessage(text);
        if (!required) {
            builder.setNegativeButton(alkuL("Позже", "Later", "稍后", "لاحقاً"), (d, w) -> AlkuGramConfig.getPreferences().edit()
                .putInt(AlkuGramConfig.KEY_UPDATE_POSTPONED_BUILD, build)
                .putLong(AlkuGramConfig.KEY_UPDATE_POSTPONED_UNTIL, System.currentTimeMillis() + 24 * 60 * 60 * 1000L)
                .apply());
        }
        builder.setPositiveButton(alkuL("Скачать", "Download", "下载", "تنزيل"), (d, w) -> Browser.openUrl(fragment.getParentActivity(), url));
        final AlertDialog dialog = builder.create();
        dialog.setCanceledOnTouchOutside(!required);
        dialog.setCancelable(!required);
        fragment.showDialog(dialog);
    }
}
