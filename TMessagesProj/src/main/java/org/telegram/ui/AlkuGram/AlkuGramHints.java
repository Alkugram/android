/*
 * AlkuGram for Android — one-time coach marks for features that are only reachable by a gesture or a hidden menu
 * (iOS AlkuGramHints.swift).
 *
 * Each hint is shown once per install and points at the element it explains with a HintView2. At most one hint is on
 * screen at a time, and after one is shown the next waits COOLDOWN_MS, so a user opening the app for the first time
 * sees them one by one as they visit screens rather than all at once. Settings ▸ AlkuGram can reset them.
 */

package org.telegram.ui.AlkuGram;

import android.app.Activity;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Stories.recorder.HintView2;

public class AlkuGramHints {

    // Same names as iOS (UserDefaults keys "alkugram.hint.<name>").
    public static final String CHAT_LIST_LOGO = "chatListLogo";
    public static final String FOLDER_LOCK = "folderLock";
    public static final String CHAT_ACTIVITY = "chatActivity";
    public static final String TRIPLE_TAP = "tripleTap";
    public static final String SEND_REPEAT = "sendRepeat";
    public static final String BOT_BUTTONS = "botButtons";
    public static final String EDIT_HISTORY = "editHistory";
    public static final String FORWARD_AS_REPLY = "forwardAsReply";
    public static final String CAMERA_ZOOM = "cameraZoom";
    public static final String ROUND_VIDEO_ZOOM = "roundVideoZoom";
    public static final String PEER_MENU = "peerMenu";
    public static final String MASS_BLOCK = "massBlock";
    public static final String MUSIC_FULLSCREEN = "musicFullscreen";
    public static final String SETTINGS_LARP = "settingsLarp";
    public static final String SETTINGS_STORAGE = "settingsStorage";

    private static final String[] ALL = {
        CHAT_LIST_LOGO, FOLDER_LOCK, CHAT_ACTIVITY, TRIPLE_TAP, SEND_REPEAT, BOT_BUTTONS, EDIT_HISTORY, FORWARD_AS_REPLY,
        CAMERA_ZOOM, ROUND_VIDEO_ZOOM, PEER_MENU, MASS_BLOCK, MUSIC_FULLSCREEN, SETTINGS_LARP, SETTINGS_STORAGE
    };

    /** Between two hints, so they never stack up on one screen. */
    public static final long COOLDOWN_MS = 20_000;
    private static final int HINT_HEIGHT_DP = 220;

    private static long lastShownTime;
    private static HintView2 current;

    private static String key(String hint) {
        return "alkugram.hint." + hint;
    }

    public static boolean wasShown(String hint) {
        return AlkuGramConfig.getPreferences().getBoolean(key(hint), false);
    }

    public static void markShown(String hint) {
        AlkuGramConfig.getPreferences().edit().putBoolean(key(hint), true).apply();
    }

    public static boolean canShow(String hint) {
        return canShow(hint, false);
    }

    /** Never shown before, nothing else on screen, cooldown passed ({@code ignoringCooldown}: a moment that won't repeat soon). */
    public static boolean canShow(String hint, boolean ignoringCooldown) {
        if (wasShown(hint)) {
            return false;
        }
        if (current != null && current.isAttachedToWindow()) {
            return false;
        }
        return ignoringCooldown || lastShownTime == 0 || SystemClock.elapsedRealtime() - lastShownTime >= COOLDOWN_MS;
    }

    public static void resetAll() {
        android.content.SharedPreferences.Editor editor = AlkuGramConfig.getPreferences().edit();
        for (String hint : ALL) {
            editor.remove(key(hint));
        }
        editor.apply();
        lastShownTime = 0;
    }

    /** Whether {@code view} is laid out, visible and attached. */
    public static boolean isUsable(View view) {
        return view != null && view.isAttachedToWindow() && view.isShown() && view.getAlpha() > 0 && view.getWidth() > 0 && view.getHeight() > 0;
    }

    public static boolean present(BaseFragment fragment, String hint, View anchor, CharSequence text) {
        return present(fragment, hint, anchor, null, text, false, 6000);
    }

    /**
     * Shows {@code hint} pointing at {@code anchor} (or at {@code rectInWindow} inside it, {left, top, right, bottom})
     * unless it was shown already or another hint is up. The bubble goes below the element in the upper half of the
     * screen and above it in the lower half. {@code text} may use **bold**. Returns whether it was presented.
     */
    public static boolean present(BaseFragment fragment, String hint, View anchor, int[] rectInWindow, CharSequence text, boolean ignoringCooldown, long durationMs) {
        if (fragment == null || !canShow(hint, ignoringCooldown) || !isUsable(anchor)) {
            return false;
        }
        final Activity activity = fragment.getParentActivity();
        if (activity == null || activity.getWindow() == null || !(activity.getWindow().getDecorView() instanceof ViewGroup)) {
            return false;
        }
        final ViewGroup root = (ViewGroup) activity.getWindow().getDecorView();
        int[] rect = rectInWindow;
        if (rect == null) {
            int[] location = new int[2];
            anchor.getLocationInWindow(location);
            rect = new int[] { location[0], location[1], location[0] + anchor.getWidth(), location[1] + anchor.getHeight() };
        }
        final int rootHeight = root.getHeight();
        if (rootHeight <= 0) {
            return false;
        }
        final boolean below = (rect[1] + rect[3]) / 2 < rootHeight / 2;
        final int margin = AndroidUtilities.dp(12);
        final int height = AndroidUtilities.dp(HINT_HEIGHT_DP);
        final CharSequence formatted = text instanceof String ? AndroidUtilities.replaceTags((String) text) : text;

        final FrameLayout overlay = new FrameLayout(activity);
        final HintView2 view = new HintView2(activity, below ? HintView2.DIRECTION_TOP : HintView2.DIRECTION_BOTTOM)
            .setRounding(10)
            .setMultilineText(true)
            .setMaxWidthPx(Math.min(AndroidUtilities.dp(320), root.getWidth() - margin * 2))
            .setDuration(durationMs)
            .setText(formatted)
            .setTextAlign(android.text.Layout.Alignment.ALIGN_NORMAL)
            .setBgColor(Theme.getColor(Theme.key_undo_background))
            .setJointPx(0, (rect[0] + rect[2]) / 2f - margin);
        view.setOnHiddenListener(() -> {
            if (current == view) {
                current = null;
            }
            AndroidUtilities.removeFromParent(overlay);
        });
        overlay.addView(view, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, HINT_HEIGHT_DP, Gravity.TOP | Gravity.FILL_HORIZONTAL, 12, 0, 12, 0));
        view.setTranslationY(below ? rect[3] : rect[1] - height);
        // Any touch dismisses it and still reaches the screen below.
        overlay.setOnTouchListener((v, event) -> {
            view.hide();
            return false;
        });
        root.addView(overlay, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        markShown(hint);
        lastShownTime = SystemClock.elapsedRealtime();
        current = view;
        view.show();
        return true;
    }
}
