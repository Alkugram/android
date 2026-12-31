/*
 * AlkuGram for Android — changing the account's own photo from any screen (Edit Profile, Appearance): Telegram's photo
 * menu, the upload, and the update of the stored account. The screen forwards the lifecycle calls below.
 */

package org.telegram.ui.AlkuGram;

import android.content.Intent;

import org.telegram.messenger.AlkuGramLang;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.ImageUpdater;

import java.util.ArrayList;

public class AlkuGramAvatarChanger {

    public interface Delegate {
        /** The picked photo, before it is uploaded. */
        default void onAvatarPicked(TLRPC.PhotoSize small) {
        }

        /** The account has its new photo. */
        void onAvatarChanged();
    }

    private final BaseFragment fragment;
    private final Delegate delegate;
    private ImageUpdater updater;

    public AlkuGramAvatarChanger(BaseFragment fragment, Delegate delegate) {
        this.fragment = fragment;
        this.delegate = delegate;
    }

    public static boolean hasPhoto(TLGen_User user) {
        return user != null && user.photo != null && !(user.photo instanceof TLRPC.TL_userProfilePhotoEmpty);
    }

    public static String title(TLGen_User user) {
        return hasPhoto(user)
                ? AlkuGramLang.alkuL("Изменить фотографию", "Change Profile Photo", "更换头像", "تغيير صورة الملف الشخصي")
                : AlkuGramLang.alkuL("Выбрать фотографию", "Set Profile Photo", "设置头像", "تعيين صورة الملف الشخصي");
    }

    public void open() {
        final int account = fragment.getCurrentAccount();
        final TLGen_User user = UserConfig.getInstance(account).getCurrentUser();
        if (user == null || fragment.getParentActivity() == null) {
            return;
        }
        if (updater == null) {
            updater = new ImageUpdater(true, ImageUpdater.FOR_TYPE_USER, true);
            updater.setOpenWithFrontfaceCamera(true);
            updater.parentFragment = fragment;
            updater.setDelegate(new ImageUpdater.ImageUpdaterDelegate() {
                @Override
                public void didUploadPhoto(TLGen_InputFile photo, TLGen_InputFile video, double videoStartTimestamp, String videoPath, TLRPC.PhotoSize bigSize, TLRPC.PhotoSize smallSize, boolean isVideo, TLRPC.VideoSize emojiMarkup) {
                    AndroidUtilities.runOnUIThread(() -> uploaded(account, photo, video, videoStartTimestamp, smallSize, emojiMarkup));
                }
            });
        }
        updater.openMenu(hasPhoto(user) && user.photo.photo_big != null, () -> {
            MessagesController.getInstance(account).deleteUserPhoto(null);
            delegate.onAvatarChanged();
        }, dialog -> {}, 0);
    }

    private void uploaded(int account, TLGen_InputFile photo, TLGen_InputFile video, double videoStartTimestamp, TLRPC.PhotoSize smallSize, TLRPC.VideoSize emojiMarkup) {
        if (photo == null && video == null && emojiMarkup == null) {
            if (smallSize != null) {
                delegate.onAvatarPicked(smallSize);
            }
            return;
        }
        final TLMethod_photos_uploadProfilePhoto req = new TLMethod_photos_uploadProfilePhoto();
        if (photo != null) {
            req.file = photo;
            req.flags |= 1;
        }
        if (video != null) {
            req.video = video;
            req.flags |= 2;
            req.video_start_ts = videoStartTimestamp;
            req.flags |= 4;
        }
        if (emojiMarkup != null) {
            req.video_emoji_markup = emojiMarkup;
            req.flags |= 16;
        }
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (error != null || !(response instanceof TLGen_photos_Photo)) {
                return;
            }
            final MessagesController controller = MessagesController.getInstance(account);
            final UserConfig config = UserConfig.getInstance(account);
            TLGen_User user = controller.getUser(config.getClientUserId());
            if (user == null) {
                user = config.getCurrentUser();
                if (user == null) {
                    return;
                }
                controller.putUser(user, false);
            } else {
                config.setCurrentUser(user);
            }
            final TLGen_photos_Photo photos = (TLGen_photos_Photo) response;
            final TLRPC.PhotoSize small = FileLoader.getClosestPhotoSizeWithSize(photos.photo.sizes, 150);
            final TLRPC.PhotoSize big = FileLoader.getClosestPhotoSizeWithSize(photos.photo.sizes, 800);
            user.photo = new TLRPC.TL_userProfilePhoto();
            user.photo.photo_id = photos.photo.id;
            if (small != null) {
                user.photo.photo_small = small.location;
            }
            if (big != null) {
                user.photo.photo_big = big.location;
            }
            controller.getDialogPhotos(user.id).addPhotoAtStart(photos.photo);
            final ArrayList<TLGen_User> users = new ArrayList<>();
            users.add(user);
            MessagesStorage.getInstance(account).putUsersAndChats(users, null, false, true);
            final TLGen_UserFull userFull = controller.getUserFull(config.getClientUserId());
            if (userFull != null) {
                userFull.profile_photo = photos.photo;
                MessagesStorage.getInstance(account).updateUserInfo(userFull, false);
            }
            final NotificationCenter center = NotificationCenter.getInstance(account);
            center.postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_ALL);
            center.postNotificationName(NotificationCenter.mainUserInfoChanged);
            config.saveConfig(true);
            delegate.onAvatarChanged();
        }));
    }

    public void onResume() {
        if (updater != null) {
            updater.onResume();
        }
    }

    public void onPause() {
        if (updater != null) {
            updater.onPause();
        }
    }

    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (updater != null) {
            updater.onActivityResult(requestCode, resultCode, data);
        }
    }

    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (updater != null) {
            updater.onRequestPermissionsResultFragment(requestCode, permissions, grantResults);
        }
    }
}
