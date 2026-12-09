package org.telegram.utils.recorder.audio;

import androidx.annotation.Nullable;

import java.nio.ByteBuffer;

/** AlkuGram: public access to Telegram's native RNNoise state (48 kHz mono int16, 480-sample frames). */
public final class AlkuGramDenoiser {

    public static final int FRAME_SAMPLES = 480;

    private final AudioNoiseSuppressor suppressor;

    private AlkuGramDenoiser(AudioNoiseSuppressor suppressor) {
        this.suppressor = suppressor;
    }

    public static @Nullable AlkuGramDenoiser create() {
        try {
            final AudioNoiseSuppressor s = AudioNoiseSuppressor.create();
            return s == null ? null : new AlkuGramDenoiser(s);
        } catch (Throwable e) {
            return null;
        }
    }

    /** Denoises {@code sampleCount} samples of a direct buffer in place; best with multiples of 480. */
    public boolean process(ByteBuffer directPcm, int sampleCount) {
        try {
            return suppressor.process(directPcm, sampleCount);
        } catch (Throwable e) {
            return false;
        }
    }

    private final short[] input = new short[FRAME_SAMPLES];
    private final short[] output = new short[FRAME_SAMPLES];
    private int position;
    private ByteBuffer frame;

    /**
     * Denoises a stream of int16 samples of any chunk size in place, one 480-sample frame late (10 ms), keeping 8% of
     * the dry signal as on iOS so speech stays natural.
     */
    public void processStream(ByteBuffer pcm, int offsetBytes, int sampleCount) {
        if (frame == null) {
            frame = ByteBuffer.allocateDirect(FRAME_SAMPLES * 2).order(java.nio.ByteOrder.nativeOrder());
        }
        final java.nio.ByteOrder order = pcm.order();
        for (int i = 0; i < sampleCount; i++) {
            final int at = offsetBytes + i * 2;
            final short sample = pcm.getShort(at);
            pcm.putShort(at, output[position]);
            input[position] = sample;
            position++;
            if (position == FRAME_SAMPLES) {
                position = 0;
                for (int k = 0; k < FRAME_SAMPLES; k++) frame.putShort(k * 2, input[k]);
                if (process(frame, FRAME_SAMPLES)) {
                    for (int k = 0; k < FRAME_SAMPLES; k++) {
                        output[k] = (short) Math.max(-32768, Math.min(32767, Math.round(frame.getShort(k * 2) * 0.92f + input[k] * 0.08f)));
                    }
                } else {
                    System.arraycopy(input, 0, output, 0, FRAME_SAMPLES);
                }
            }
        }
    }

    public void release() {
        suppressor.recycle();
    }
}
