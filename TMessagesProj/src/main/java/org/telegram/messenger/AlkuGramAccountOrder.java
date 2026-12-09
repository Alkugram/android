package org.telegram.messenger;

import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Collections;

/**
 * AlkuGram: the order of the logged-in accounts in every account list (Settings, the account menu on the tab bar,
 * the drawer, sheets that pick an account). The user moves them with a long press in Settings; the order is kept by
 * user id, so it survives logging an account out and in again. Accounts not placed yet follow, oldest login first.
 */
public final class AlkuGramAccountOrder {

    public static final String KEY = "alkugram.accountOrder";

    private AlkuGramAccountOrder() {
    }

    private static ArrayList<Long> saved() {
        final ArrayList<Long> ids = new ArrayList<>();
        final String raw = AlkuGramConfig.getPreferences().getString(KEY, "");
        if (TextUtils.isEmpty(raw)) return ids;
        for (String part : raw.split(",")) {
            try {
                ids.add(Long.parseLong(part.trim()));
            } catch (NumberFormatException ignore) {
            }
        }
        return ids;
    }

    private static long userId(int account) {
        return UserConfig.getInstance(account).getClientUserId();
    }

    /** Sorts account numbers by the user's order, then by login time, as Telegram does. */
    public static void sort(ArrayList<Integer> accounts) {
        final ArrayList<Long> order = saved();
        Collections.sort(accounts, (a1, a2) -> {
            final int i1 = order.indexOf(userId(a1)), i2 = order.indexOf(userId(a2));
            if (i1 >= 0 && i2 >= 0) return Integer.compare(i1, i2);
            if (i1 >= 0) return -1;
            if (i2 >= 0) return 1;
            return Long.compare(UserConfig.getInstance(a1).loginTime, UserConfig.getInstance(a2).loginTime);
        });
    }

    /** All logged-in accounts in the user's order. */
    public static ArrayList<Integer> all() {
        final ArrayList<Integer> accounts = new ArrayList<>();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) accounts.add(a);
        }
        sort(accounts);
        return accounts;
    }

    /** Swaps the account with its neighbour in the list the user sees ({@code shown}); false at either end. */
    public static boolean move(int account, int direction, ArrayList<Integer> shown) {
        final int index = shown.indexOf(account);
        final int target = index + direction;
        if (index < 0 || target < 0 || target >= shown.size()) return false;
        final int other = shown.get(target);
        final ArrayList<Integer> accounts = all();
        final int a = accounts.indexOf(account), b = accounts.indexOf(other);
        if (a < 0 || b < 0) return false;
        Collections.swap(accounts, a, b);
        final StringBuilder sb = new StringBuilder();
        for (int acc : accounts) {
            if (sb.length() > 0) sb.append(',');
            sb.append(userId(acc));
        }
        AlkuGramConfig.setString(KEY, sb.toString());
        return true;
    }
}
