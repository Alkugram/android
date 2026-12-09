/*
 * AlkuGram for Android — the parts of the music player Telegram has no notion of, as on iOS (AlkuGramPlayerExtras.swift):
 * a sleep timer and lyrics read from the audio file itself.
 */

package org.telegram.messenger;

import android.text.TextUtils;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

public final class AlkuGramPlayerExtras {

    private AlkuGramPlayerExtras() {
    }

    // region Sleep timer

    /** Pauses music after a set time or at the end of the current track. It outlives the player sheet. Main thread. */
    public static final class SleepTimer {
        private static Runnable pending;
        private static long fireAt;
        private static boolean endOfTrack;

        public static boolean isActive() {
            return pending != null;
        }

        public static void start(long seconds, boolean atEndOfTrack) {
            cancel();
            final long interval = Math.max(1, seconds) * 1000L;
            fireAt = System.currentTimeMillis() + interval;
            endOfTrack = atEndOfTrack;
            pending = () -> {
                pending = null;
                final MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
                if (playing != null && !MediaController.getInstance().isMessagePaused()) {
                    MediaController.getInstance().pauseMessage(playing);
                }
                fireAt = 0;
                endOfTrack = false;
            };
            // At the end of a track the player has usually already moved to the next one by a fraction of a second.
            AndroidUtilities.runOnUIThread(pending, atEndOfTrack ? Math.max(1000, interval - 400) : interval);
        }

        /** Until the playing track ends. */
        public static boolean startEndOfTrack() {
            final MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
            if (playing == null) {
                return false;
            }
            final double duration = playing.getDuration();
            final double left = duration * (1.0 - playing.audioProgress);
            if (duration <= 0 || left <= 0) {
                return false;
            }
            final float speed = playing.isMusic() ? MediaController.getInstance().getPlaybackSpeed(true) : 1.0f;
            start((long) Math.ceil(left / Math.max(0.25f, speed)), true);
            return true;
        }

        public static void cancel() {
            if (pending != null) {
                AndroidUtilities.cancelRunOnUIThread(pending);
                pending = null;
            }
            fireAt = 0;
            endOfTrack = false;
        }

        /** "23 мин" style text for the menu, or null when no timer runs. */
        public static String remainingText() {
            if (pending == null) {
                return null;
            }
            if (endOfTrack) {
                return AlkuGramLang.alkuL("До конца трека", "End of track", "曲目结束", "نهاية المقطع");
            }
            final long seconds = Math.max(0, (fireAt - System.currentTimeMillis() + 999) / 1000);
            if (seconds >= 60) {
                return AlkuGramLang.alkuL(seconds / 60 + " мин", seconds / 60 + " min", seconds / 60 + " 分钟", seconds / 60 + " د");
            }
            return AlkuGramLang.alkuL(seconds + " с", seconds + " s", seconds + " 秒", seconds + " ث");
        }
    }

    // endregion

    // region Lyrics embedded in the audio file

    /**
     * The lyrics a downloaded audio file carries: an ID3 {@code USLT} frame in MP3, {@code ©lyr} in M4A, a
     * {@code LYRICS} / {@code UNSYNCEDLYRICS} comment in FLAC or Ogg. Nothing is fetched or stored. Null when the file
     * is not downloaded or has none. Call off the main thread.
     */
    public static String readLyrics(MessageObject message) {
        if (message == null || message.messageOwner == null) {
            return null;
        }
        File file = null;
        if (!TextUtils.isEmpty(message.messageOwner.attachPath)) {
            final File attached = new File(message.messageOwner.attachPath);
            if (attached.exists()) {
                file = attached;
            }
        }
        if (file == null) {
            file = FileLoader.getInstance(message.currentAccount).getPathToMessage(message.messageOwner);
        }
        if (file == null || !file.exists() || file.length() < 16) {
            return null;
        }
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            final byte[] head = new byte[12];
            input.readFully(head);
            String lyrics = null;
            if (head[0] == 'I' && head[1] == 'D' && head[2] == '3') {
                lyrics = id3Lyrics(input);
            } else if (head[4] == 'f' && head[5] == 't' && head[6] == 'y' && head[7] == 'p') {
                lyrics = mp4Lyrics(input, 0, input.length(), 0);
            } else if (head[0] == 'f' && head[1] == 'L' && head[2] == 'a' && head[3] == 'C' || head[0] == 'O' && head[1] == 'g' && head[2] == 'g' && head[3] == 'S') {
                lyrics = vorbisLyrics(input);
            }
            return clean(lyrics);
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    private static int synchsafe(byte[] b, int offset) {
        return (b[offset] & 0x7f) << 21 | (b[offset + 1] & 0x7f) << 14 | (b[offset + 2] & 0x7f) << 7 | (b[offset + 3] & 0x7f);
    }

    private static int bigEndian(byte[] b, int offset) {
        return (b[offset] & 0xff) << 24 | (b[offset + 1] & 0xff) << 16 | (b[offset + 2] & 0xff) << 8 | (b[offset + 3] & 0xff);
    }

    private static String id3Lyrics(RandomAccessFile input) throws Exception {
        final byte[] header = new byte[10];
        input.seek(0);
        input.readFully(header);
        final int version = header[3];
        final int size = synchsafe(header, 6);
        if (size <= 0 || size > 32 * 1024 * 1024 || version < 2 || version > 4) {
            return null;
        }
        final byte[] tag = new byte[size];
        input.readFully(tag);
        int position = 0;
        if (version >= 3 && (header[5] & 0x40) != 0 && size > 4) {
            // Extended header.
            final int extended = version == 4 ? synchsafe(tag, 0) : bigEndian(tag, 0) + 4;
            position = Math.max(0, extended);
        }
        final int headerSize = version == 2 ? 6 : 10;
        while (position + headerSize <= tag.length) {
            final String id = new String(tag, position, version == 2 ? 3 : 4, StandardCharsets.ISO_8859_1);
            if (id.charAt(0) == 0) {
                break;
            }
            final int frameSize = version == 2 ? (tag[position + 3] & 0xff) << 16 | (tag[position + 4] & 0xff) << 8 | (tag[position + 5] & 0xff) : version == 4 ? synchsafe(tag, position + 4) : bigEndian(tag, position + 4);
            final int start = position + headerSize;
            if (frameSize <= 0 || start + frameSize > tag.length) {
                break;
            }
            if (id.equals("USLT") || id.equals("ULT")) {
                return usltText(tag, start, frameSize);
            }
            position = start + frameSize;
        }
        return null;
    }

    /** USLT: encoding, 3-byte language, a terminated description, then the text. */
    private static String usltText(byte[] tag, int start, int size) {
        if (size < 5) {
            return null;
        }
        final int encoding = tag[start];
        final Charset charset = encoding == 1 ? StandardCharsets.UTF_16 : encoding == 2 ? StandardCharsets.UTF_16BE : encoding == 3 ? StandardCharsets.UTF_8 : StandardCharsets.ISO_8859_1;
        final boolean wide = encoding == 1 || encoding == 2;
        int position = start + 4;
        final int end = start + size;
        // Skip the description.
        while (position < end) {
            if (wide) {
                if (position + 1 < end && tag[position] == 0 && tag[position + 1] == 0) {
                    position += 2;
                    break;
                }
                position += 2;
            } else {
                if (tag[position] == 0) {
                    position++;
                    break;
                }
                position++;
            }
        }
        if (position >= end) {
            return null;
        }
        int length = end - position;
        // UTF-16 text without its own BOM after a BOM-led description reads in the description's byte order.
        Charset textCharset = charset;
        if (encoding == 1 && length >= 2 && !((tag[position] & 0xff) == 0xff && (tag[position + 1] & 0xff) == 0xfe || (tag[position] & 0xff) == 0xfe && (tag[position + 1] & 0xff) == 0xff)) {
            textCharset = (tag[start + 4] & 0xff) == 0xff ? StandardCharsets.UTF_16LE : StandardCharsets.UTF_16BE;
        }
        return new String(tag, position, length, textCharset).replace("\u0000", "");
    }

    private static final String[] MP4_CONTAINERS = {"moov", "udta", "meta", "ilst"};

    /** Walks moov/udta/meta/ilst to the {@code ©lyr} item's data atom. */
    private static String mp4Lyrics(RandomAccessFile input, long start, long end, int depth) throws Exception {
        long position = start;
        final byte[] header = new byte[8];
        while (position + 8 <= end) {
            input.seek(position);
            input.readFully(header);
            long size = bigEndian(header, 0) & 0xffffffffL;
            final String type = new String(header, 4, 4, StandardCharsets.ISO_8859_1);
            long body = position + 8;
            if (size == 1) {
                final byte[] large = new byte[8];
                input.readFully(large);
                size = ((long) bigEndian(large, 0) << 32) | (bigEndian(large, 4) & 0xffffffffL);
                body += 8;
            } else if (size == 0) {
                size = end - position;
            }
            if (size < 8 || position + size > end) {
                return null;
            }
            final long next = position + size;
            if (depth < MP4_CONTAINERS.length && type.equals(MP4_CONTAINERS[depth])) {
                // "meta" is a full atom: a version/flags word precedes its children.
                return mp4Lyrics(input, type.equals("meta") ? body + 4 : body, next, depth + 1);
            }
            if (depth == MP4_CONTAINERS.length && (header[4] & 0xff) == 0xa9 && type.endsWith("lyr")) {
                long child = body;
                while (child + 16 <= next) {
                    input.seek(child);
                    input.readFully(header);
                    final long childSize = bigEndian(header, 0) & 0xffffffffL;
                    if (childSize < 16 || child + childSize > next) {
                        return null;
                    }
                    if (new String(header, 4, 4, StandardCharsets.ISO_8859_1).equals("data")) {
                        final int length = (int) Math.min(childSize - 16, 4 * 1024 * 1024);
                        final byte[] text = new byte[length];
                        input.seek(child + 16);
                        input.readFully(text);
                        return new String(text, StandardCharsets.UTF_8);
                    }
                    child += childSize;
                }
                return null;
            }
            position = next;
        }
        return null;
    }

    /** FLAC and Ogg keep Vorbis comments near the start; the key is matched case-insensitively. */
    private static String vorbisLyrics(RandomAccessFile input) throws Exception {
        final int length = (int) Math.min(input.length(), 2 * 1024 * 1024);
        final byte[] data = new byte[length];
        input.seek(0);
        input.readFully(data);
        final String[] keys = {"UNSYNCEDLYRICS=", "LYRICS="};
        for (String key : keys) {
            final byte[] pattern = key.getBytes(StandardCharsets.US_ASCII);
            outer:
            for (int i = 4; i + pattern.length < length; i++) {
                for (int j = 0; j < pattern.length; j++) {
                    if (Character.toUpperCase((char) data[i + j]) != pattern[j]) {
                        continue outer;
                    }
                }
                // A Vorbis comment is "<le32 length><KEY=value>".
                final int commentLength = (data[i - 4] & 0xff) | (data[i - 3] & 0xff) << 8 | (data[i - 2] & 0xff) << 16 | (data[i - 1] & 0xff) << 24;
                if (commentLength <= pattern.length || i + commentLength > length) {
                    continue;
                }
                return new String(data, i + pattern.length, commentLength - pattern.length, StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private static final Pattern LRC_STAMP = Pattern.compile("^\\s*(\\[[0-9:.]+\\]\\s*)+");

    /** Drops LRC time stamps ({@code [01:23.45]}) so a synced lyrics block still reads as text. */
    static String clean(String text) {
        if (text == null) {
            return null;
        }
        final String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        final StringBuilder result = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                result.append('\n');
            }
            result.append(LRC_STAMP.matcher(lines[i]).replaceFirst(""));
        }
        final String cleaned = result.toString().trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    // endregion
}
