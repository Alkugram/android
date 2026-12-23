/*
 * AlkuGram "Дизайн iOS": the number of other unread chats in the chat's back capsule, as in iOS.
 */

package org.telegram.ui.AlkuGram;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;

public class AlkuGramChatBackBadge implements NotificationCenter.NotificationCenterDelegate {

    private final ActionBar actionBar;
    private final int currentAccount;
    private final long dialogId;
    private final Runnable updateRunnable = this::update;

    public AlkuGramChatBackBadge(ActionBar actionBar, int currentAccount, long dialogId) {
        this.actionBar = actionBar;
        this.currentAccount = currentAccount;
        this.dialogId = dialogId;
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.updateInterfaces);
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.dialogsUnreadCounterChanged);
        update();
    }

    public void destroy() {
        AndroidUtilities.cancelRunOnUIThread(updateRunnable);
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.updateInterfaces);
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.dialogsUnreadCounterChanged);
    }

    private void update() {
        int count = MessagesStorage.getInstance(currentAccount).getMainUnreadCount();
        final MessagesController controller = MessagesController.getInstance(currentAccount);
        final TLRPC.Dialog dialog = controller.dialogs_dict.get(dialogId);
        if (dialog != null && dialog.folder_id == 0 && controller.isDialogUnreadForList(dialog)) {
            count--;
        }
        actionBar.setAlkuBackBadge(count > 0 ? LocaleController.formatNumber(count, ',') : null);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.updateInterfaces && ((Integer) args[0] & MessagesController.UPDATE_MASK_READ_DIALOG_MESSAGE) == 0) {
            return;
        }
        // The chat is marked read before the storage recounts: wait, so the number does not jump up and back.
        AndroidUtilities.cancelRunOnUIThread(updateRunnable);
        AndroidUtilities.runOnUIThread(updateRunnable, 300);
    }
}
