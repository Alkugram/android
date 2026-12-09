package org.telegram.messenger;

import android.text.TextUtils;

import java.util.ArrayList;

/**
 * AlkuGram (iOS 13.2): the bottom bar. Chats and Settings are always there; up to three more tabs or chats, five in
 * total. Contacts (or News, which takes its place on Android) and Calls are the existing toggles; the chats are kept
 * here as dialog ids, in the order they were added.
 */
public final class AlkuGramTabBar {

    private AlkuGramTabBar() {
    }

    public static final String KEY_CHATS = "alkugram.tabBarChats";
    public static final int EXTRA_LIMIT = 3;

    public static ArrayList<Long> chats() {
        final ArrayList<Long> result = new ArrayList<>();
        final String value = AlkuGramConfig.getPreferences().getString(KEY_CHATS, "");
        if (TextUtils.isEmpty(value)) return result;
        for (String part : value.split(",")) {
            try {
                final long id = Long.parseLong(part.trim());
                if (id != 0 && !result.contains(id)) result.add(id);
            } catch (NumberFormatException ignore) {
            }
        }
        return result;
    }

    public static void setChats(ArrayList<Long> chats) {
        AlkuGramConfig.getPreferences().edit().putString(KEY_CHATS, TextUtils.join(",", chats)).apply();
    }

    public static boolean contactsSlotShown() {
        return !AlkuGramConfig.getBoolean(org.telegram.ui.MainTabsActivity.KEY_HIDE_CONTACTS_TAB);
    }

    public static boolean callsShown() {
        return !AlkuGramConfig.getBoolean(org.telegram.ui.MainTabsActivity.KEY_HIDE_CALLS_TAB);
    }

    /** How many optional tabs the bar has besides the chats. */
    public static int tabsCount() {
        return (contactsSlotShown() ? 1 : 0) + (callsShown() ? 1 : 0);
    }

    /** The chats shown, cut to what fits next to the other optional tabs. */
    public static ArrayList<Long> shownChats() {
        final ArrayList<Long> chats = chats();
        final int room = Math.max(0, EXTRA_LIMIT - tabsCount());
        while (chats.size() > room) chats.remove(chats.size() - 1);
        return chats;
    }
}
