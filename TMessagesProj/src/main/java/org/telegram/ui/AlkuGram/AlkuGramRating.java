/*
 * AlkuGram for Android — own rating sheet details (iOS ProfileLevelInfoScreen changes): exact date, amount and resulting
 * level of pending points, and the list of upcoming levels up to 100 with the stars still missing.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.text.SimpleDateFormat;
import java.util.Date;
public class AlkuGramRating {

    /** Stars needed to reach each rating level (index = level); the API only reports the thresholds around the own level. */
    private static final long[] THRESHOLDS = {
        0, 1, 5_000, 12_000, 19_000, 27_000, 36_000, 46_000, 57_000, 68_000, 81_000,
        94_000, 107_000, 120_000, 133_000, 146_000, 160_000, 173_000, 186_000, 199_000, 212_000,
        225_000, 238_000, 251_000, 265_000, 278_000, 291_000, 304_000, 317_000, 330_000, 343_000,
        356_000, 370_000, 383_000, 396_000, 409_000, 422_000, 435_000, 448_000, 461_000, 475_000,
        488_000, 501_000, 514_000, 527_000, 540_000, 553_000, 566_000, 580_000, 593_000, 606_000,
        619_000, 632_000, 645_000, 658_000, 671_000, 685_000, 698_000, 711_000, 724_000, 737_000,
        750_000, 763_000, 776_000, 790_000, 803_000, 816_000, 829_000, 842_000, 855_000, 868_000,
        881_000, 894_000, 908_000, 921_000, 934_000, 947_000, 960_000, 973_000, 986_000, 1_000_000,
        1_400_000, 1_960_000, 2_744_000, 3_842_000, 5_379_000, 7_531_000, 10_543_000, 14_760_000, 20_664_000, 28_930_000,
        40_502_000, 56_703_000, 79_384_000, 111_138_949, 155_596_417, 217_837_627, 304_976_379, 426_972_112, 597_768_211, 836_885_652
    };

    private static String formatStars(long value) {
        String digits = Long.toString(Math.abs(value));
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < digits.length(); i++) {
            if (i != 0 && (digits.length() - i) % 3 == 0) {
                result.append(' ');
            }
            result.append(digits.charAt(i));
        }
        return value < 0 ? "-" + result : result.toString();
    }

    /** Adds the pending-points details and the "Предстоящие уровни" list to the own rating sheet. */
    public static void addTo(Context context, LinearLayout layout, int account, TLRPC.UserFull userFull, Theme.ResourcesProvider resourcesProvider) {
        TL_stars.Tl_starsRating rating = userFull.stars_rating;
        if (rating == null || rating.level < 0) {
            return;
        }
        int textColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        int grayColor = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider);
        int accentColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText, resourcesProvider);

        long[] thresholds = THRESHOLDS.clone();
        int level = rating.level;
        if (level > 0 && level < thresholds.length) {
            thresholds[level] = rating.current_level_stars;
        }
        if (rating.next_level_stars > 0 && level + 1 < thresholds.length) {
            thresholds[level + 1] = rating.next_level_stars;
        }

        TL_stars.Tl_starsRating pending = userFull.stars_my_pending_rating;
        int now = ConnectionsManager.getInstance(account).getCurrentTime();
        if (pending != null && userFull.stars_my_pending_rating_date > now && pending.stars != rating.stars) {
            int remaining = userFull.stars_my_pending_rating_date - now;
            long points = pending.stars - rating.stars;
            final String lang = org.telegram.messenger.AlkuGramLang.language();
            final java.util.Locale locale = "zh".equals(lang) ? java.util.Locale.SIMPLIFIED_CHINESE : "ar".equals(lang) ? new java.util.Locale("ar") : "en".equals(lang) ? java.util.Locale.US : new java.util.Locale("ru");
            String date = new SimpleDateFormat("d MMMM yyyy, HH:mm", locale).format(new Date(userFull.stars_my_pending_rating_date * 1000L));
            SpannableStringBuilder text = new SpannableStringBuilder();
            text.append(AndroidUtilities.replaceTags(org.telegram.messenger.AlkuGramLang.alkuL("**Отложенные очки: ", "**Pending points: ", "**待入账分数：", "**نقاط معلّقة: ") + (points > 0 ? "+" : "") + formatStars(points) + "**"));
            text.append(org.telegram.messenger.AlkuGramLang.alkuL("\nЗасчитаются ", "\nThey count ", "\n将计入 ", "\nتُحتسب ")).append(date).append(org.telegram.messenger.AlkuGramLang.alkuL(" — через ", " — in ", " — 还有 ", " — بعد ")).append(Integer.toString(remaining / 86400)).append(org.telegram.messenger.AlkuGramLang.alkuL(" дн. ", " d ", " 天 ", " ي ")).append(Integer.toString((remaining % 86400) / 3600)).append(org.telegram.messenger.AlkuGramLang.alkuL(" ч.", " h.", " 小时。", " س."));
            String after = org.telegram.messenger.AlkuGramLang.alkuL("\nПосле начисления: ", "\nAfter they are added: ", "\n计入之后：", "\nبعد الإضافة: ") + formatStars(pending.stars) + org.telegram.messenger.AlkuGramLang.alkuL(" ⭐, уровень ", " ⭐, level ", " ⭐，等级 ", " ⭐، المستوى ") + pending.level;
            if (pending.next_level_stars > pending.stars) {
                after += org.telegram.messenger.AlkuGramLang.alkuL(", до ", ", to level ", "，到第 ", "، حتى المستوى ") + (pending.level + 1) + org.telegram.messenger.AlkuGramLang.alkuL("-го ещё ", ": ", " 级还差 ", " يتبقى ") + formatStars(pending.next_level_stars - pending.stars);
            }
            text.append(after);
            TextView details = new TextView(context);
            details.setGravity(Gravity.CENTER);
            details.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            details.setTextColor(grayColor);
            details.setText(text);
            layout.addView(details, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, 4, 20, 8));
        }

        if (level + 1 >= thresholds.length) {
            return;
        }
        TextView toggle = new TextView(context);
        toggle.setGravity(Gravity.CENTER);
        toggle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        toggle.setTypeface(AndroidUtilities.bold());
        toggle.setTextColor(accentColor);
        toggle.setText(org.telegram.messenger.AlkuGramLang.alkuL("Предстоящие уровни", "Upcoming Levels", "即将解锁的等级", "المستويات القادمة"));
        toggle.setPadding(0, dp(8), 0, dp(8));
        toggle.setBackground(Theme.createSelectorDrawable(Theme.multAlpha(accentColor, 0.1f), Theme.RIPPLE_MASK_ROUNDRECT_6DP));
        layout.addView(toggle, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 4));

        LinearLayout rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        for (int target = level + 1; target < thresholds.length; target++) {
            FrameLayout row = new FrameLayout(context);
            TextView left = new TextView(context);
            left.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            left.setTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM));
            left.setTextColor(textColor);
            left.setText(org.telegram.messenger.AlkuGramLang.alkuL("Уровень ", "Level ", "等级 ", "المستوى ") + target);
            row.addView(left, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.CENTER_VERTICAL));
            SpannableStringBuilder right = new SpannableStringBuilder(formatStars(thresholds[target]) + " ⭐");
            long missing = thresholds[target] - rating.stars;
            if (missing > 0) {
                int start = right.length();
                right.append(org.telegram.messenger.AlkuGramLang.alkuL("  ещё ", "  more ", "  还差 ", "  متبقية ")).append(formatStars(missing));
                right.setSpan(new ForegroundColorSpan(grayColor), start, right.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                right.setSpan(new RelativeSizeSpan(13f / 15f), start, right.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            TextView rightView = new TextView(context);
            rightView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            rightView.setTextColor(textColor);
            rightView.setText(right);
            row.addView(rightView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.RIGHT | Gravity.CENTER_VERTICAL));
            rows.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 32));
        }
        // The rows are part of the sheet, which scrolls as a whole (a nested list of its own overlapped the text).
        rows.setVisibility(android.view.View.GONE);
        layout.addView(rows, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 0, 24, 8));
        toggle.setOnClickListener(v -> {
            boolean show = rows.getVisibility() != android.view.View.VISIBLE;
            rows.setVisibility(show ? android.view.View.VISIBLE : android.view.View.GONE);
            toggle.setText(show ? org.telegram.messenger.AlkuGramLang.alkuL("Скрыть предстоящие уровни", "Hide Upcoming Levels", "隐藏即将到来的等级", "إخفاء المستويات القادمة") : org.telegram.messenger.AlkuGramLang.alkuL("Предстоящие уровни", "Upcoming Levels", "即将解锁的等级", "المستويات القادمة"));
        });
    }
}
