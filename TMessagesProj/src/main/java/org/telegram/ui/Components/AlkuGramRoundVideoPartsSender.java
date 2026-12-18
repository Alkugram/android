/*
 * AlkuGram for Android — long round videos (iOS 316): sends the parts of a long recording in order.
 */

package org.telegram.ui.Components;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.VideoEditedInfo;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;

/**
 * Each part is handed to the chat only after the previous one reached the server (or failed): parts are uploaded
 * separately, so sending them all at once would let a shorter, later part arrive first.
 */
public final class AlkuGramRoundVideoPartsSender implements NotificationCenter.NotificationCenterDelegate {

    /** The chat may hold the first part behind a paid-message confirmation; give up the rest if it never shows. */
    private static final long LOCAL_MESSAGE_TIMEOUT_MS = 60_000L;

    /** Paths of parts after the first (UI thread): the chat neither flies the camera into them nor closes it for them. */
    private static final HashSet<String> quietParts = new HashSet<>();

    /** Whether a sent round video is a later part of a long one, so the chat's camera transition must skip it. */
    public static boolean isQuietPart(String path) {
        return path != null && quietParts.contains(path);
    }

    private final int account;
    private final InstantCameraViewBase.Delegate delegate;
    private final ArrayList<MediaController.PhotoEntry> entries;
    private final ArrayList<VideoEditedInfo> infos;
    private final boolean notify;
    private final int scheduleDate;
    private final int scheduleRepeatPeriod;
    private final long stars;

    private int next;
    private String currentPath;
    private int currentLocalId;
    private boolean finished;

    private final Runnable localMessageTimeout = () -> {
        FileLog.d("alkugram long round video: part " + next + " never appeared, the rest is dropped");
        dropRemaining();
        finish();
    };

    AlkuGramRoundVideoPartsSender(
            int account,
            InstantCameraViewBase.Delegate delegate,
            ArrayList<MediaController.PhotoEntry> entries,
            ArrayList<VideoEditedInfo> infos,
            boolean notify,
            int scheduleDate,
            int scheduleRepeatPeriod,
            long stars
    ) {
        this.account = account;
        this.delegate = delegate;
        this.entries = entries;
        this.infos = infos;
        this.notify = notify;
        this.scheduleDate = scheduleDate;
        this.scheduleRepeatPeriod = scheduleRepeatPeriod;
        this.stars = stars;
        for (int i = 1; i < entries.size(); i++) {
            quietParts.add(entries.get(i).path);
        }
    }

    /** UI thread. */
    void start() {
        NotificationCenter center = NotificationCenter.getInstance(account);
        center.addObserver(this, NotificationCenter.didReceiveNewMessages);
        center.addObserver(this, NotificationCenter.messageReceivedByServer);
        center.addObserver(this, NotificationCenter.messageSendError);
        sendNext();
    }

    private void sendNext() {
        if (finished) return;
        AndroidUtilities.cancelRunOnUIThread(localMessageTimeout);
        if (next >= entries.size()) {
            finish();
            return;
        }
        MediaController.PhotoEntry entry = entries.get(next);
        VideoEditedInfo info = infos.get(next);
        next++;
        currentPath = entry.path;
        currentLocalId = 0;
        AndroidUtilities.runOnUIThread(localMessageTimeout, LOCAL_MESSAGE_TIMEOUT_MS);
        try {
            delegate.sendMedia(entry, info, notify, scheduleDate, scheduleRepeatPeriod, false, stars);
        } catch (Exception e) {
            FileLog.e(e);
            dropRemaining();
            finish();
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (finished) return;
        if (id == NotificationCenter.didReceiveNewMessages) {
            if (currentLocalId != 0 || currentPath == null || args.length < 2 || !(args[1] instanceof ArrayList)) return;
            for (Object o : (ArrayList<?>) args[1]) {
                if (!(o instanceof MessageObject)) continue;
                MessageObject m = (MessageObject) o;
                if (m.messageOwner != null && currentPath.equals(m.messageOwner.attachPath)) {
                    currentLocalId = m.getId();
                    AndroidUtilities.cancelRunOnUIThread(localMessageTimeout);
                    if (next >= entries.size()) {
                        // The last part is in the chat; nothing waits on its upload.
                        finish();
                    }
                    return;
                }
            }
        } else if (id == NotificationCenter.messageReceivedByServer || id == NotificationCenter.messageSendError) {
            // A failed part stays in the chat to be resent by hand; the rest still go out in order.
            if (currentLocalId != 0 && args.length > 0 && args[0] instanceof Integer && (Integer) args[0] == currentLocalId) {
                sendNext();
            }
        }
    }

    private void dropRemaining() {
        for (int i = next; i < entries.size(); i++) {
            new File(entries.get(i).path).delete();
        }
        next = entries.size();
    }

    private void finish() {
        if (finished) return;
        finished = true;
        AndroidUtilities.cancelRunOnUIThread(localMessageTimeout);
        NotificationCenter center = NotificationCenter.getInstance(account);
        center.removeObserver(this, NotificationCenter.didReceiveNewMessages);
        center.removeObserver(this, NotificationCenter.messageReceivedByServer);
        center.removeObserver(this, NotificationCenter.messageSendError);
        // Later, so the chat still sees the mark while it handles the last part's local message.
        AndroidUtilities.runOnUIThread(() -> {
            for (int i = 1; i < entries.size(); i++) {
                quietParts.remove(entries.get(i).path);
            }
        }, 10_000);
    }
}
