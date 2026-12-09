/*
 * AlkuGram for Android — the profile's music pill, as on iOS (AlkuGramProfileMusicRow / ProfileMusicIslandView /
 * AlkuGramGiftOrbitsHost): the track's progress fills the pill, a tap plays or pauses here, a sideways drag seeks, a
 * long press opens the player. While this profile's music plays, the gifts on orbits dance to it and the avatar beats.
 *
 * The pill (ProfileMusicView) draws and takes the touches; this class knows the playback and drives the dance.
 */

package org.telegram.ui.AlkuGram;

import android.animation.ValueAnimator;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.View;

import org.telegram.messenger.AlkuGramMusicPulse;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.tgnet.TLRPC;

public class AlkuGramProfileMusic implements NotificationCenter.NotificationCenterDelegate {

    public interface Listener {
        /** The music's pulse, 0 at rest … 1 on a loud beat; called every frame while it moves. */
        void onPulse(float pulse);
        /** A long press on the pill: the player. */
        void onOpenPlayer();
    }

    private final int account;
    private final long dialogId;
    private final View view;
    private final Listener listener;
    private TLRPC.Document document;

    private boolean attached;
    private boolean listening;
    private boolean ticking;

    private float pulse;
    private float average;
    private long lastFrameTime;
    private float beatPhase;

    public AlkuGramProfileMusic(int account, long dialogId, View view, Listener listener) {
        this.account = account;
        this.dialogId = dialogId;
        this.view = view;
        this.listener = listener;
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                attach(true);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                attach(false);
            }
        });
        if (view.isAttachedToWindow()) {
            attach(true);
        }
    }

    public void setDocument(TLRPC.Document document) {
        this.document = document;
    }

    private void attach(boolean on) {
        if (attached == on) {
            return;
        }
        attached = on;
        final NotificationCenter nc = NotificationCenter.getInstance(account);
        if (on) {
            nc.addObserver(this, NotificationCenter.messagePlayingProgressDidChanged);
            nc.addObserver(this, NotificationCenter.messagePlayingPlayStateChanged);
            nc.addObserver(this, NotificationCenter.messagePlayingDidStart);
            nc.addObserver(this, NotificationCenter.messagePlayingDidReset);
            update();
        } else {
            nc.removeObserver(this, NotificationCenter.messagePlayingProgressDidChanged);
            nc.removeObserver(this, NotificationCenter.messagePlayingPlayStateChanged);
            nc.removeObserver(this, NotificationCenter.messagePlayingDidStart);
            nc.removeObserver(this, NotificationCenter.messagePlayingDidReset);
            setListening(false);
            ticking = false;
            Choreographer.getInstance().removeFrameCallback(frameCallback);
            if (pulse != 0f) {
                pulse = 0f;
                listener.onPulse(0f);
            }
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        update();
    }

    private void update() {
        setListening(attached && isPlaying());
        startTicking();
        view.invalidate();
    }

    private void setListening(boolean on) {
        if (listening != on) {
            listening = on;
            AlkuGramMusicPulse.listen(on);
        }
    }

    // region Playback

    /** This profile's music is the one loaded in the player (playing or paused). */
    public boolean isOurs() {
        final MediaController mc = MediaController.getInstance();
        final MessagesController.SavedMusicList list = mc.currentSavedMusicList;
        final MessageObject playing = mc.getPlayingMessageObject();
        return list != null && list.currentAccount == account && list.dialogId == dialogId && playing != null && playing.isMusic();
    }

    public boolean isPlaying() {
        return isOurs() && !MediaController.getInstance().isMessagePaused();
    }

    /** The progress of this profile's track, 0…1, or -1 when its music is not in the player. */
    public float progress() {
        if (!isOurs()) {
            return -1f;
        }
        final MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
        return Math.max(0f, Math.min(1f, playing.audioProgress));
    }

    /** A tap: pause or resume this profile's music, or start it here without opening the player. */
    public void toggle() {
        final MediaController mc = MediaController.getInstance();
        if (isOurs()) {
            final MessageObject playing = mc.getPlayingMessageObject();
            if (mc.isMessagePaused()) {
                mc.playMessage(playing);
            } else {
                mc.pauseMessage(playing);
            }
            return;
        }
        MessagesController.SavedMusicList list = mc.currentSavedMusicList;
        if (list == null || list.currentAccount != account || list.dialogId != dialogId) {
            if (document == null) {
                return;
            }
            list = new MessagesController.SavedMusicList(account, dialogId);
            list.setup(document);
        }
        if (list.list.isEmpty()) {
            return;
        }
        mc.cleanup();
        mc.currentSavedMusicList = list;
        mc.getPlaylist().clear();
        mc.getPlaylist().addAll(list.list);
        mc.playMessage(list.list.get(0));
    }

    public void seek(float fraction) {
        if (!isOurs()) {
            return;
        }
        final MediaController mc = MediaController.getInstance();
        mc.seekToProgress(mc.getPlayingMessageObject(), Math.max(0f, Math.min(1f, fraction)));
    }

    public void openPlayer() {
        listener.onOpenPlayer();
    }

    // endregion

    // region The dance

    /** The pulse for the pill's bars, 0…1. */
    public float getPulse() {
        return pulse;
    }

    private void startTicking() {
        if (ticking || !attached) {
            return;
        }
        if (!isPlaying() && pulse == 0f) {
            return;
        }
        ticking = true;
        lastFrameTime = 0;
        Choreographer.getInstance().postFrameCallback(frameCallback);
    }

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!ticking) {
                return;
            }
            final boolean keepGoing = step();
            if (keepGoing) {
                Choreographer.getInstance().postFrameCallback(this);
            } else {
                ticking = false;
            }
        }
    };

    private boolean step() {
        final long now = SystemClock.uptimeMillis();
        final float dt = lastFrameTime == 0 ? 0.016f : Math.min(0.1f, (now - lastFrameTime) / 1000f);
        lastFrameTime = now;

        // Off screen (another page on top): rest until the next playback event wakes the dance up.
        final boolean playing = isPlaying() && view.isShown() && ValueAnimator.areAnimatorsEnabled();
        float target = 0f;
        if (playing) {
            final float level = AlkuGramMusicPulse.level();
            if (level >= 0f) {
                // A beat is the sound getting louder than it has lately been.
                average += (level - average) * Math.min(1f, dt * 2.5f);
                target = Math.max(0f, Math.min(1f, (level - average) * 3f + level * 0.35f));
            } else {
                // No measurements (a stream): a steady beat, about 118 per minute.
                beatPhase = (beatPhase + dt * 118f / 60f) % 1f;
                target = (float) Math.exp(-beatPhase * 6f);
            }
        }
        // Quick to rise, slower to fall.
        final float rate = target > pulse ? 22f : 7f;
        pulse += (target - pulse) * Math.min(1f, dt * rate);
        if (!playing && pulse < 0.002f) {
            pulse = 0f;
        }
        listener.onPulse(pulse);
        view.invalidate();
        return playing || pulse > 0f;
    }

    // endregion
}
