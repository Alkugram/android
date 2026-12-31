/*
 * AlkuGram for Android — long round videos (iOS 316): a finished recording is cut into consecutive round videos.
 */

package org.telegram.utils.recorder.round;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class AlkuGramRoundVideoSplitter {

    /** One finished part: a complete round-video MP4. */
    public static final class Part {
        public final File file;
        public final long durationMs;

        Part(@NonNull File file, long durationMs) {
            this.file = file;
            this.durationMs = durationMs;
        }
    }

    private AlkuGramRoundVideoSplitter() {
    }

    /** Ranges of up to partMs; a last piece under a second joins the one before it (as on iOS). */
    @NonNull
    public static List<long[]> ranges(long durationMs, long partMs) {
        ArrayList<long[]> ranges = new ArrayList<>();
        long position = 0;
        while (position < durationMs - 1) {
            long end = Math.min(durationMs, position + partMs);
            ranges.add(new long[] { position, end });
            position = end;
        }
        if (ranges.size() > 1) {
            long[] last = ranges.get(ranges.size() - 1);
            if (last[1] - last[0] < 1000) {
                ranges.remove(ranges.size() - 1);
                ranges.get(ranges.size() - 1)[1] = last[1];
            }
        }
        return ranges;
    }

    /**
     * Cuts source into parts with the recorder's own range copier: frames up to the next sync sample are re-encoded
     * with the recording settings, the rest is copied, so each part starts exactly where the previous one ended.
     * On failure the parts written so far are deleted and the error is thrown.
     */
    @WorkerThread
    @NonNull
    public static List<Part> split(
            @NonNull File source,
            long durationMs,
            long partMs,
            boolean includeAudio,
            int outputSize,
            int videoBitrate,
            int frameRate
    ) throws IOException {
        RoundVideoDiagnostics diagnostics = new RoundVideoDiagnostics();
        RoundVideoRemuxer.EncoderConfig config = new RoundVideoRemuxer.EncoderConfig(outputSize, outputSize, videoBitrate, frameRate);
        File directory = source.getParentFile();
        ArrayList<Part> parts = new ArrayList<>();
        try {
            List<long[]> ranges = ranges(durationMs, partMs);
            for (int i = 0; i < ranges.size(); i++) {
                long[] range = ranges.get(i);
                File file = File.createTempFile("round_video_part_", ".mp4", directory);
                RoundVideoMp4Writer writer = new RoundVideoMp4Writer(file, outputSize, includeAudio, false, diagnostics, availableSize -> {});
                // Added before writing so a failure below deletes the half-written file too.
                parts.add(new Part(file, range[1] - range[0]));
                RoundVideoRemuxer.copyRange(source, writer, range[0], range[1], includeAudio, config);
                writer.finish();
                parts.set(i, new Part(file, Math.max(1, writer.getDurationMs())));
            }
            diagnostics.log("long round video " + durationMs + "ms split into " + parts.size() + " parts of up to " + partMs + "ms");
            return parts;
        } catch (IOException | RuntimeException e) {
            for (Part part : parts) {
                part.file.delete();
            }
            throw e;
        }
    }
}
