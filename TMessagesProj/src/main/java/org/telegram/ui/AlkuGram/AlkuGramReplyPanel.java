/*
 * AlkuGram "Дизайн iOS": the reply / forward / edit panel above the message field as in iOS
 * (ChatInputMessageAccessoryPanel): an accent line at the left edge instead of the icon.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.ChatReplyContainer;
import org.telegram.ui.Components.LayoutHelper;

public class AlkuGramReplyPanel {

    /** Left edge of the texts, in dp: line 12 + 2, then 8. */
    public static final int TEXT_LEFT = 22;
    /** The same next to a thumbnail: 9 + 35 more. */
    public static final int TEXT_LEFT_IMAGE = 66;

    public static void apply(ChatReplyContainer container, Theme.ResourcesProvider resourcesProvider) {
        for (ChatReplyContainer.Layout layout : container.layouts) {
            layout.icon.setVisibility(View.GONE);
            setLeft(layout.name, TEXT_LEFT);
            setLeft(layout.obj, TEXT_LEFT);
            setLeft(layout.objHint, TEXT_LEFT);
            setLeft(layout.image, 21);

            final View line = new View(container.getContext());
            ThemeBind.fillBackground(line, Theme.createRoundRectDrawable(dp(1), Theme.getColor(Theme.key_chat_replyPanelName, resourcesProvider)), ThemeBind.of(Theme.key_chat_replyPanelName), resourcesProvider);
            layout.addView(line, LayoutHelper.createFrame(2, 38, Gravity.TOP | Gravity.LEFT, 12, 5, 0, 0));
        }
    }

    private static void setLeft(View view, int left) {
        ((FrameLayout.LayoutParams) view.getLayoutParams()).leftMargin = dp(left);
    }
}
