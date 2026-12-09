/*
 * AlkuGram for Android — "Voice Messages as Text" (iOS voiceAsText).
 *
 * An incoming voice message that comes into view is transcribed on its own and shown as text, the same way a tap on
 * its transcribe button would do it: on the device (Telegram's recognizer, or Android's own without Premium), or by
 * the server with Premium or in a boosted group. A free-trial transcription is never spent on its own.
 *
 * The text is stored with the message like any transcription, so a message is transcribed once; a collapsed one stays
 * collapsed. Messages are done one at a time, the latest one seen first; nothing here runs on the UI thread for long.
 */

package org.telegram.ui.AlkuGram;

import android.text.TextUtils;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.TranscribeButton;

import java.util.ArrayDeque;
import java.util.HashSet;

public final class AlkuGramVoiceAsText {

    private AlkuGramVoiceAsText() {
    }

    private static final int MAX_QUEUE = 20;
    private static final long TIMEOUT_MS = 3 * 60_000;

    // all on the UI thread
    /** Messages already taken up this session (done, failed or waiting): never started again on their own. */
    private static final HashSet<String> seen = new HashSet<>();
    private static final ArrayDeque<MessageObject> queue = new ArrayDeque<>();
    private static MessageObject running;
    private static Runnable runningTimeout;
    private static final boolean[] observing = new boolean[UserConfig.MAX_ACCOUNT_COUNT];

    private static final NotificationCenter.NotificationCenterDelegate observer = (id, account, args) -> {
        if (id == NotificationCenter.voiceTranscriptionUpdate && running != null && !TranscribeButton.isTranscribing(running)) {
            finish();
            AndroidUtilities.runOnUIThread(AlkuGramVoiceAsText::next);
        }
    };

    private static String key(MessageObject m) {
        return m.currentAccount + "_" + m.getDialogId() + "_" + m.getId();
    }

    /** An incoming voice message with nothing transcribed yet, nor being transcribed. */
    private static boolean needsText(MessageObject m) {
        if (m == null || m.messageOwner == null || !m.isVoice() || m.isOutOwner() || !m.isSent() || m.scheduled || m.isQuickReply() || m.isRepostPreview) {
            return false;
        }
        final TLRPC.Message owner = m.messageOwner;
        return TextUtils.isEmpty(owner.voiceTranscription) && !owner.voiceTranscriptionFinal && !owner.voiceTranscriptionOpen
            && !TranscribeButton.isTranscribing(m);
    }

    /** It can be transcribed without asking anything: on the device with what is here, or by the server for free. */
    private static boolean canTranscribe(MessageObject m) {
        if (TranscribeButton.useLocal(m)) {
            final org.telegram.ui.Dictation.DictationAsr.Route route = org.telegram.ui.Dictation.DictationAsr.route(
                org.telegram.ui.Dictation.DictationLanguages.collectForFile(m.getDialogId()));
            return route != null && !org.telegram.ui.Dictation.DictationAsr.needsManualDownload(route.model);
        }
        if (TranscribeButton.isSecret(m)) {
            return false;
        }
        return UserConfig.getInstance(m.currentAccount).isPremium()
            || TranscribeButton.useLocalTranscription(m)
            || TranscribeButton.isFreeTranscribeInChat(m);
    }

    /** A message cell showing a voice message with a transcribe button was bound (UI thread). */
    public static void onBind(MessageObject m) {
        if (!AlkuGramConfig.voiceAsText || !needsText(m)) {
            return;
        }
        final String key = key(m);
        if (!seen.add(key)) {
            return;
        }
        queue.addLast(m);
        while (queue.size() > MAX_QUEUE) {
            final MessageObject dropped = queue.pollFirst();
            if (dropped != null) {
                seen.remove(key(dropped)); // taken up again when it is seen again
            }
        }
        AndroidUtilities.runOnUIThread(AlkuGramVoiceAsText::next);
    }

    private static void next() {
        if (running != null) {
            return;
        }
        while (!queue.isEmpty()) {
            if (!AlkuGramConfig.voiceAsText) {
                for (MessageObject m : queue) {
                    seen.remove(key(m));
                }
                queue.clear();
                return;
            }
            final MessageObject m = queue.pollLast();
            if (!needsText(m) || !canTranscribe(m)) {
                continue;
            }
            running = m;
            if (!observing[m.currentAccount]) {
                observing[m.currentAccount] = true;
                NotificationCenter.getInstance(m.currentAccount).addObserver(observer, NotificationCenter.voiceTranscriptionUpdate);
            }
            TranscribeButton.alkuAutoTranscribe(m);
            if (!TranscribeButton.isTranscribing(m)) {
                // already over (nothing to do, or failed at once)
                finish();
                continue;
            }
            AndroidUtilities.runOnUIThread(runningTimeout = () -> {
                runningTimeout = null;
                finish();
                next();
            }, TIMEOUT_MS);
            // the cell shows the transcription loading
            NotificationCenter.getInstance(m.currentAccount).postNotificationName(NotificationCenter.voiceTranscriptionUpdate, m);
            return;
        }
    }

    private static void finish() {
        if (runningTimeout != null) {
            AndroidUtilities.cancelRunOnUIThread(runningTimeout);
            runningTimeout = null;
        }
        TranscribeButton.alkuAutoDone(running);
        running = null;
    }
}
