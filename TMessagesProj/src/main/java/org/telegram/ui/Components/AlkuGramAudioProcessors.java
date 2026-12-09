package org.telegram.ui.Components;

import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.BaseAudioProcessor;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AlkuGramEqualizer;
import org.telegram.utils.recorder.audio.AlkuGramDenoiser;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** AlkuGram: ExoPlayer audio processors for the music equalizer and voice-message noise suppression. */
public final class AlkuGramAudioProcessors {

    private AlkuGramAudioProcessors() {
    }

    /** 10 peaking biquads per channel (RBJ cookbook, Q≈1.41 — one octave), with headroom against clipping. */
    public static final class Equalizer extends BaseAudioProcessor {

        private int channels, sampleRate;
        private int appliedVersion = -1;
        private boolean active;
        private final int bands = AlkuGramEqualizer.FREQUENCIES.length;
        private final double[] b0 = new double[bands], b1 = new double[bands], b2 = new double[bands], a1 = new double[bands], a2 = new double[bands];
        private double[][] z1, z2;
        private double preGain = 1;

        @Override
        protected AudioFormat onConfigure(AudioFormat inputAudioFormat) throws UnhandledAudioFormatException {
            if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount < 1) {
                return AudioFormat.NOT_SET;
            }
            return inputAudioFormat;
        }

        @Override
        protected void onFlush() {
            channels = inputAudioFormat.channelCount;
            sampleRate = inputAudioFormat.sampleRate;
            z1 = new double[Math.max(channels, 1)][bands];
            z2 = new double[Math.max(channels, 1)][bands];
            appliedVersion = -1;
        }

        @Override
        protected void onReset() {
            z1 = z2 = null;
        }

        private void updateFilters() {
            final int v = AlkuGramEqualizer.getVersion();
            if (v == appliedVersion) return;
            appliedVersion = v;
            active = AlkuGramEqualizer.isEnabled();
            if (!active) return;
            final float[] gains = AlkuGramEqualizer.getGains();
            float maxBoost = 0;
            boolean any = false;
            for (int i = 0; i < bands; i++) {
                maxBoost = Math.max(maxBoost, gains[i]);
                any |= gains[i] != 0;
                final double f = Math.min(AlkuGramEqualizer.FREQUENCIES[i], sampleRate * 0.45);
                final double a = Math.pow(10, gains[i] / 40.0);
                final double w = 2 * Math.PI * f / sampleRate;
                final double alpha = Math.sin(w) / (2 * 1.41);
                final double cos = Math.cos(w);
                final double a0 = 1 + alpha / a;
                b0[i] = (1 + alpha * a) / a0;
                b1[i] = (-2 * cos) / a0;
                b2[i] = (1 - alpha * a) / a0;
                a1[i] = (-2 * cos) / a0;
                a2[i] = (1 - alpha / a) / a0;
            }
            active = any;
            preGain = Math.pow(10, -maxBoost * 0.6 / 20.0);
        }

        @Override
        public void queueInput(ByteBuffer input) {
            final int remaining = input.remaining();
            if (remaining == 0) return;
            updateFilters();
            final ByteBuffer out = replaceOutputBuffer(remaining);
            if (!active || channels <= 0 || z1 == null) {
                out.put(input);
                out.flip();
                return;
            }
            final int frames = remaining / (2 * channels);
            for (int n = 0; n < frames; n++) {
                for (int ch = 0; ch < channels; ch++) {
                    double x = input.getShort() * preGain;
                    final double[] s1 = z1[ch], s2 = z2[ch];
                    for (int i = 0; i < bands; i++) {
                        final double y = b0[i] * x + s1[i];
                        s1[i] = b1[i] * x - a1[i] * y + s2[i];
                        s2[i] = b2[i] * x - a2[i] * y;
                        x = y;
                    }
                    out.putShort((short) Math.max(-32768, Math.min(32767, Math.round(x))));
                }
            }
            while (input.hasRemaining()) out.put(input.get());
            out.flip();
        }
    }

    /**
     * RNNoise on playback of voice/round messages (48 kHz only; other rates pass through). Stereo is mixed to mono,
     * as on iOS. Samples are processed in whole 480-sample frames, so the output lags by up to one frame (10 ms).
     */
    public static final class Denoise extends BaseAudioProcessor {

        private AlkuGramDenoiser denoiser;
        private ByteBuffer mono;
        private int channels;

        @Override
        protected AudioFormat onConfigure(AudioFormat inputAudioFormat) throws UnhandledAudioFormatException {
            if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || !AlkuGramConfig.voiceDenoisePlayback
                    || inputAudioFormat.sampleRate != 48000 || inputAudioFormat.channelCount < 1 || inputAudioFormat.channelCount > 2) {
                return AudioFormat.NOT_SET;
            }
            return inputAudioFormat;
        }

        @Override
        protected void onFlush() {
            channels = inputAudioFormat.channelCount;
            if (denoiser != null) denoiser.release();
            denoiser = AlkuGramDenoiser.create();
        }

        @Override
        protected void onReset() {
            if (denoiser != null) {
                denoiser.release();
                denoiser = null;
            }
        }

        @Override
        public void queueInput(ByteBuffer input) {
            final int remaining = input.remaining();
            if (remaining == 0) return;
            final ByteBuffer out = replaceOutputBuffer(remaining);
            final int frames = remaining / (2 * channels);
            if (denoiser == null || frames == 0) {
                out.put(input);
                out.flip();
                return;
            }
            if (mono == null || mono.capacity() < frames * 2) {
                mono = ByteBuffer.allocate(frames * 2).order(ByteOrder.nativeOrder());
            }
            final int start = input.position();
            for (int n = 0; n < frames; n++) {
                final int v = channels == 2
                    ? (input.getShort(start + n * 4) + input.getShort(start + n * 4 + 2)) / 2
                    : input.getShort(start + n * 2);
                mono.putShort(n * 2, (short) v);
            }
            denoiser.processStream(mono, 0, frames);
            for (int n = 0; n < frames; n++) {
                final short v = mono.getShort(n * 2);
                for (int ch = 0; ch < channels; ch++) out.putShort(v);
            }
            input.position(start + frames * 2 * channels);
            while (input.hasRemaining()) out.put(input.get());
            out.flip();
        }
    }

    public static AudioProcessor[] build(boolean equalizer, boolean denoise, AudioProcessor extra) {
        final java.util.ArrayList<AudioProcessor> list = new java.util.ArrayList<>();
        if (denoise) list.add(new Denoise());
        if (equalizer) list.add(new Equalizer());
        if (extra != null) list.add(extra);
        return list.toArray(new AudioProcessor[0]);
    }
}
