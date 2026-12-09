/*
 * AlkuGram for Android — the loudness of the music that is playing, for the profile's dancing gifts and beating avatar
 * (iOS ProfileMusicPulseSource). It is read from the audio player's visualizer (the voice-message waveform's FFT),
 * which runs only while someone listens.
 */

package org.telegram.messenger;

import android.os.SystemClock;

public final class AlkuGramMusicPulse {

    private static volatile float amplitude;
    private static volatile long amplitudeTime;
    private static volatile int listeners;

    private AlkuGramMusicPulse() {
    }

    /** From the audio player's visualizer (any thread): values[6] is the overall amplitude. */
    public static void onVisualizer(boolean playing, float[] values) {
        if (playing && values != null && values.length >= 7) {
            amplitude = values[6];
            amplitudeTime = SystemClock.elapsedRealtime();
        } else {
            amplitude = 0f;
        }
    }

    /** Whether the visualizer must keep measuring the sound. */
    public static boolean isListening() {
        return listeners > 0;
    }

    /** UI thread. */
    public static void listen(boolean on) {
        listeners = Math.max(0, listeners + (on ? 1 : -1));
    }

    /** The loudness, 0…1, or -1 when the visualizer has not measured anything lately (a stream, an old device). */
    public static float level() {
        if (SystemClock.elapsedRealtime() - amplitudeTime > 600) {
            return -1f;
        }
        // The visualizer's amplitude sits around 0.3 in quiet passages and near 1 at the loudest.
        return Math.max(0f, Math.min(1f, (amplitude - 0.3f) / 0.6f));
    }
}
