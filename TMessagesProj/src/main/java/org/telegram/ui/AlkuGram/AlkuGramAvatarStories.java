/*
 * AlkuGram for Android — stories on sender avatars in chats (iOS chatAvatarStories / chatAvatarStoriesOpen).
 *
 * In a group, a sender who has active stories gets Telegram's story ring around the avatar next to their messages:
 * colored while unseen, grey once seen. Tapping such an avatar opens their stories instead of the profile (the profile
 * stays one tap away on the sender's name, or in the avatar's long-press menu).
 *
 * The ring is Telegram's own StoriesUtilities.drawAvatarWithStory, as in the chat list; whether a sender has stories
 * comes from the stories already loaded, or from stories_max_id on the user / chat the server sent with the messages.
 */

package org.telegram.ui.AlkuGram;

import android.graphics.Canvas;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Stories.StoriesController;
import org.telegram.ui.Stories.StoriesUtilities;
import org.telegram.ui.Stories.StoryViewer;

import java.util.Collections;
import java.util.WeakHashMap;

public final class AlkuGramAvatarStories {

    private AlkuGramAvatarStories() {
    }

    /** Ring animation state, one per avatar (each message cell has its own avatar ImageReceiver). */
    private static final WeakHashMap<ImageReceiver, StoriesUtilities.AvatarStoryParams> paramsByAvatar = new WeakHashMap<>();
    private static final RectF original = new RectF();
    private static long loadingDialogId;

    /** The sender whose avatar is drawn next to this message in a group (a user, or a chat posting as itself); 0 if none. */
    private static long senderId(View child, MessageObject message) {
        if (message == null || message.messageOwner == null || message.isSponsored() || message.getDialogId() >= 0) {
            return 0;
        }
        long id;
        if (child instanceof ChatMessageCell) {
            final ChatMessageCell cell = (ChatMessageCell) child;
            if (cell.getCurrentUser() != null) {
                id = cell.getCurrentUser().id;
            } else if (cell.getCurrentChat() != null) {
                id = -cell.getCurrentChat().id;
            } else {
                return 0;
            }
        } else {
            id = message.getFromChatId();
        }
        if (id == 0 || id == UserConfig.getInstance(message.currentAccount).getClientUserId()) {
            return 0;
        }
        return id;
    }

    /** The sender has active stories: loaded ones, or the server's stories_max_id on the user / chat. */
    public static boolean hasStories(int account, long dialogId) {
        if (dialogId == 0) {
            return false;
        }
        final MessagesController mc = MessagesController.getInstance(account);
        if (mc.getStoriesController().hasStories(dialogId)) {
            return true;
        }
        if (dialogId > 0) {
            final TLRPC.User user = mc.getUser(dialogId);
            return user != null && !user.stories_unavailable && user.stories_max_id != null && user.stories_max_id.max_id > 0;
        } else {
            final TLRPC.Chat chat = mc.getChat(-dialogId);
            return chat != null && !chat.stories_unavailable && chat.stories_max_id != null && chat.stories_max_id.max_id > 0;
        }
    }

    private static StoriesUtilities.AvatarStoryParams paramsFor(ImageReceiver avatar) {
        StoriesUtilities.AvatarStoryParams params = paramsByAvatar.get(avatar);
        if (params == null) {
            params = new StoriesUtilities.AvatarStoryParams(false);
            params.drawSegments = false;
            paramsByAvatar.put(avatar, params);
        }
        return params;
    }

    /**
     * Draws the avatar with its story ring and returns true; false (nothing drawn) when there is no ring to draw, so the
     * caller draws the avatar as usual. The avatar's coordinates are left as they were.
     */
    public static boolean draw(Canvas canvas, ImageReceiver avatar, View child, MessageObject message) {
        if (!AlkuGramConfig.chatAvatarStories || avatar == null || message == null) {
            return false;
        }
        final long dialogId = senderId(child, message);
        if (dialogId == 0 || UserConfig.selectedAccount != message.currentAccount) {
            return false;
        }
        final boolean hasStories = hasStories(message.currentAccount, dialogId);
        final StoriesController storiesController = MessagesController.getInstance(message.currentAccount).getStoriesController();
        if (!hasStories && !storiesController.isLoading(dialogId)) {
            paramsByAvatar.remove(avatar);
            return false;
        }
        final StoriesUtilities.AvatarStoryParams params = paramsFor(avatar);
        final float x = avatar.getImageX(), y = avatar.getImageY(), w = avatar.getImageWidth(), h = avatar.getImageHeight();
        original.set(x, y, x + w, y + h);
        params.originalAvatarRect.set(original);
        params.alpha = avatar.getAlpha();
        // loaded stories give the exact seen state; otherwise Telegram predicts it from stories_max_id
        StoriesUtilities.drawAvatarWithStory(dialogId, canvas, avatar, storiesController.hasStories(dialogId), params);
        avatar.setImageCoords(x, y, w, h);
        return true;
    }

    /**
     * The avatar of this cell was tapped (not the name): with a ring and the setting on, its stories open and true is
     * returned; false leaves the tap to open the profile as usual.
     */
    public static boolean onAvatarPressed(BaseFragment fragment, ChatMessageCell cell, long dialogId, float touchX, float touchY) {
        if (!AlkuGramConfig.chatAvatarStories || !AlkuGramConfig.chatAvatarStoriesOpen || fragment == null || cell == null || dialogId == 0) {
            return false;
        }
        final MessageObject message = cell.getMessageObject();
        final ImageReceiver avatar = cell.getAvatarImage();
        if (message == null || avatar == null || !cell.isAvatarVisible) {
            return false;
        }
        // the name and the forward header also land here: only a tap on the avatar itself (in the list's coordinates)
        if (!avatar.isInsideImage(touchX, touchY + cell.getTop())) {
            return false;
        }
        if (senderId(cell, message) != dialogId || !hasStories(message.currentAccount, dialogId)) {
            return false;
        }
        open(fragment, cell, dialogId);
        return true;
    }

    private static void open(BaseFragment fragment, ChatMessageCell cell, long dialogId) {
        final int account = cell.getMessageObject().currentAccount;
        final MessagesController mc = MessagesController.getInstance(account);
        final StoriesController storiesController = mc.getStoriesController();
        final View list = cell.getParent() instanceof View ? (View) cell.getParent() : null;
        if (storiesController.hasStories(dialogId)) {
            show(fragment, list, dialogId);
            return;
        }
        // known only from stories_max_id: fetch them first (the ring spins meanwhile), as Telegram does in the chat list
        if (loadingDialogId == dialogId) {
            return;
        }
        loadingDialogId = dialogId;
        storiesController.setLoading(dialogId, true);
        if (list != null) list.invalidate();
        final TL_stories.TL_stories_getPeerStories req = new TL_stories.TL_stories_getPeerStories();
        req.peer = mc.getInputPeer(dialogId);
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            loadingDialogId = 0;
            storiesController.setLoading(dialogId, false);
            if (list != null) list.invalidate();
            if (response instanceof TL_stories.TL_stories_peerStories) {
                final TL_stories.TL_stories_peerStories res = (TL_stories.TL_stories_peerStories) response;
                mc.putUsers(res.users, false);
                mc.putChats(res.chats, false);
                if (res.stories != null && !res.stories.stories.isEmpty()) {
                    storiesController.putStories(dialogId, res.stories);
                    show(fragment, list, dialogId);
                    return;
                }
            }
            // none after all (expired, or hidden from us): no ring from now on, like Telegram's own avatars
            if (dialogId > 0) {
                final TLRPC.User user = mc.getUser(dialogId);
                if (user != null) {
                    user.stories_unavailable = true;
                    MessagesStorage.getInstance(account).putUsersAndChats(Collections.singletonList(user), null, false, true);
                    mc.putUser(user, false);
                }
            } else {
                final TLRPC.Chat chat = mc.getChat(-dialogId);
                if (chat != null) {
                    chat.stories_unavailable = true;
                    MessagesStorage.getInstance(account).putUsersAndChats(null, Collections.singletonList(chat), false, true);
                    mc.putChat(chat, false);
                }
            }
            if (list != null) list.invalidate();
        }));
    }

    private static void show(BaseFragment fragment, View list, long dialogId) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        fragment.getOrCreateStoryViewer().open(fragment.getContext(), dialogId, list instanceof ViewGroup ? placeProvider((ViewGroup) list) : null);
    }

    /** The story opens from (and closes back into) the sender's avatar next to their latest message on screen. */
    private static StoryViewer.PlaceProvider placeProvider(ViewGroup list) {
        return (dialogId, messageId, storyId, type, holder) -> {
            ChatMessageCell found = null;
            for (int i = list.getChildCount() - 1; i >= 0; i--) {
                final View child = list.getChildAt(i);
                if (child instanceof ChatMessageCell) {
                    final ChatMessageCell cell = (ChatMessageCell) child;
                    if (cell.isAvatarVisible && cell.getAvatarImage() != null && senderId(cell, cell.getMessageObject()) == dialogId) {
                        if (found == null || cell.getAvatarImage().getImageY() > found.getAvatarImage().getImageY()) {
                            found = cell;
                        }
                    }
                }
            }
            if (found == null) {
                return false;
            }
            final ImageReceiver avatar = found.getAvatarImage();
            // the avatar is drawn by the list (its coordinates are the list's), so the list is the view it sits in
            holder.view = list;
            holder.avatarImage = avatar;
            holder.params = paramsByAvatar.get(avatar);
            holder.clipParent = list;
            holder.clipTop = list.getPaddingTop();
            holder.clipBottom = list.getMeasuredHeight() - list.getPaddingBottom();
            holder.alpha = 1;
            return true;
        };
    }
}
