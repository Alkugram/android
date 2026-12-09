/*
 * AlkuGram for Android — unread count of the private chat with a group member, drawn on their avatar in the group.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;

/** Like the iOS badge: overlaps the avatar's bottom-right corner, accent fill with a bubble-colored border. */
public class AlkuGramAvatarBadge {

    private static final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF rect = new RectF();

    /** Unread messages from the author of this group message in the private chat with us, 0 when off or n/a. */
    public static int getCount(MessageObject message) {
        if (!AlkuGramConfig.unreadCountOnAvatars || message == null || message.messageOwner == null || message.getDialogId() >= 0) {
            return 0;
        }
        if (!(message.messageOwner.from_id instanceof TLRPC.TL_peerUser)) {
            return 0;
        }
        long userId = message.messageOwner.from_id.user_id;
        if (userId == UserConfig.getInstance(message.currentAccount).getClientUserId()) {
            return 0;
        }
        TLRPC.Dialog dialog = MessagesController.getInstance(message.currentAccount).dialogs_dict.get(userId);
        return dialog == null ? 0 : Math.max(0, dialog.unread_count);
    }

    public static void draw(Canvas canvas, ImageReceiver avatar, MessageObject message, float alpha) {
        int count = getCount(message);
        if (count <= 0 || avatar == null) {
            return;
        }
        String text = count > 999 ? "999+" : Integer.toString(count);
        textPaint.setTypeface(AndroidUtilities.bold());
        textPaint.setTextSize(dp(10));
        textPaint.setColor(0xFFFFFFFF);
        textPaint.setAlpha((int) (255 * alpha));
        fillPaint.setColor(Theme.getColor(Theme.key_chats_unreadCounter));
        fillPaint.setAlpha((int) (255 * alpha));
        borderPaint.setColor(Theme.getColor(Theme.key_chat_inBubble));
        borderPaint.setAlpha((int) (255 * alpha));

        float height = dp(16);
        float width = Math.max(height, textPaint.measureText(text) + dp(8));
        float size = avatar.getImageWidth();
        float centerX = avatar.getImageX() + size - dp(4);
        float centerY = avatar.getImageY() + avatar.getImageHeight() - dp(4);
        float left = Math.min(centerX - height / 2f, avatar.getImageX() + size + dp(4) - width);
        rect.set(left, centerY - height / 2f, left + width, centerY + height / 2f);

        float border = dp(1.5f);
        rect.inset(-border, -border);
        canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, borderPaint);
        rect.inset(border, border);
        canvas.drawRoundRect(rect, height / 2f, height / 2f, fillPaint);
        canvas.drawText(text, rect.centerX() - textPaint.measureText(text) / 2f, rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint);
    }
}
