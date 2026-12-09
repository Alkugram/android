/*
 * AlkuGram for Android — News's own channel filters (iOS AlkuGramNewsFilter.swift), applied on the device to the rows of
 * both feeds (For you and Added): channels removed with "Remove Channel from News" in a post's menu, and, when chosen,
 * the channels in the archive. The removed list is the one ChatActivity's News actions also write ("Remove from News"
 * adds the channel, "Add to News" / "Add to chats" takes it out again), so both places agree.
 */

package org.telegram.messenger;

import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;

public final class AlkuGramNewsFilter {

    public static boolean isExcluded(long chatId) {
        AlkuGramConfig.load();
        return chatId != 0 && AlkuGramConfig.newsExcludedChannels.contains(Long.toString(Math.abs(chatId)));
    }

    public static int excludedCount() {
        AlkuGramConfig.load();
        return AlkuGramConfig.newsExcludedChannels.size();
    }

    /** Adds the channel to (or takes it out of) the removed list; posts {@code alkuGramSettingsChanged}. */
    public static void setExcluded(long chatId, boolean excluded) {
        if (chatId == 0) {
            return;
        }
        AlkuGramConfig.load();
        final String id = Long.toString(Math.abs(chatId));
        final ArrayList<String> ids = new ArrayList<>(AlkuGramConfig.newsExcludedChannels);
        if (excluded == ids.contains(id)) {
            return;
        }
        if (excluded) {
            ids.add(id);
        } else {
            ids.remove(id);
        }
        AlkuGramConfig.setStringList(AlkuGramConfig.KEY_NEWS_EXCLUDED_CHANNELS, ids);
    }

    public static void clearExcluded() {
        if (excludedCount() > 0) {
            AlkuGramConfig.setStringList(AlkuGramConfig.KEY_NEWS_EXCLUDED_CHANNELS, new ArrayList<>());
        }
    }

    public static boolean hidesArchived() {
        AlkuGramConfig.load();
        return AlkuGramConfig.newsHideArchived;
    }

    public static void setHidesArchived(boolean value) {
        AlkuGramConfig.setBoolean(AlkuGramConfig.KEY_NEWS_HIDE_ARCHIVED, value);
    }

    /** Whether News shows the posts of this channel ({@code dialogId} as in a message, negative for a channel). */
    public static boolean shows(int account, long dialogId) {
        if (dialogId >= 0) {
            return true;
        }
        AlkuGramConfig.load();
        if (!AlkuGramConfig.newsExcludedChannels.isEmpty() && isExcluded(-dialogId)) {
            return false;
        }
        if (AlkuGramConfig.newsHideArchived) {
            final TLRPC.Dialog dialog = MessagesController.getInstance(account).dialogs_dict.get(dialogId);
            if (dialog != null && dialog.folder_id == 1) {
                return false;
            }
        }
        return true;
    }

    private AlkuGramNewsFilter() {
    }
}
