/*
 * AlkuGram "Дизайн iOS": the chat avatar in the right glass capsule of the chat header, as in iOS 26 Telegram
 * (the title capsule then holds only the centered name and status). Tapping it opens the profile.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.view.Gravity;
import android.view.View;

import org.telegram.messenger.AlkuGramIosDesign;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.ChatAvatarContainer;
import org.telegram.ui.Components.LayoutHelper;

public class AlkuGramChatHeaderAvatar implements NotificationCenter.NotificationCenterDelegate {

    private final ChatActivity fragment;
    private final ActionBarMenuItem item;
    private final BackupImageView imageView;
    private final AvatarDrawable avatarDrawable = new AvatarDrawable();

    public static boolean isSupported(ChatActivity fragment, ChatAvatarContainer container) {
        return AlkuGramIosDesign.isEnabled() && container != null && container.alkuIosNoAvatar()
            && (fragment.getCurrentUser() != null || fragment.getCurrentChat() != null);
    }

    public AlkuGramChatHeaderAvatar(ChatActivity fragment, ActionBarMenu menu, int id, ChatAvatarContainer container) {
        this.fragment = fragment;
        item = menu.addItem(id, 0);
        item.setContentDescription(org.telegram.messenger.AlkuGramLang.alkuL("Профиль", "Profile", "资料", "الملف"));
        imageView = new BackupImageView(menu.getContext());
        imageView.setRoundRadius(dp(19));
        imageView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        item.addView(imageView, LayoutHelper.createFrame(38, 38, Gravity.CENTER));
        item.setOnClickListener(v -> container.openProfile(imageView.getImageReceiver().hasNotThumb()));
        if (UserObject.isUserSelf(fragment.getCurrentUser())) {
            // iOS: Saved Messages has no avatar here, the title opens the profile.
            item.alkuForcedVisibility = View.GONE;
            item.setVisibility(View.GONE);
        }
        NotificationCenter.getInstance(fragment.getCurrentAccount()).addObserver(this, NotificationCenter.updateInterfaces);
        update();
    }

    public void destroy() {
        NotificationCenter.getInstance(fragment.getCurrentAccount()).removeObserver(this, NotificationCenter.updateInterfaces);
    }

    public void update() {
        TLRPC.User user = fragment.getCurrentUser();
        TLRPC.Chat chat = fragment.getCurrentChat();
        if (user != null) {
            if (UserObject.isUserSelf(user)) {
                avatarDrawable.setAvatarType(AvatarDrawable.AVATAR_TYPE_SAVED);
                imageView.setImage(null, null, avatarDrawable, user);
            } else if (UserObject.isReplyUser(user)) {
                avatarDrawable.setAvatarType(AvatarDrawable.AVATAR_TYPE_REPLIES);
                imageView.setImage(null, null, avatarDrawable, user);
            } else {
                avatarDrawable.setInfo(fragment.getCurrentAccount(), user);
                imageView.setForUserOrChat(user, avatarDrawable);
            }
        } else if (chat != null) {
            avatarDrawable.setInfo(fragment.getCurrentAccount(), chat);
            imageView.setForUserOrChat(chat, avatarDrawable);
            if (chat.forum) {
                imageView.setRoundRadius(dp(9.5f));
            }
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.updateInterfaces) {
            int mask = (Integer) args[0];
            if ((mask & (org.telegram.messenger.MessagesController.UPDATE_MASK_AVATAR | org.telegram.messenger.MessagesController.UPDATE_MASK_CHAT_AVATAR | org.telegram.messenger.MessagesController.UPDATE_MASK_NAME)) != 0) {
                update();
            }
        }
    }
}
