package org.telegram.messenger;

import android.content.Intent;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import org.telegram.tgnet.TLRPC;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Locale;

/**
 * AlkuGram (iOS e9c1584): voice and video messages are transcribed without Premium. The message is downloaded if
 * needed, decoded to PCM and recognized on the device by Android's on-device speech recognizer (Android 13+, when
 * the language has a local model); the app's language is tried first, then the device's. The result is stored like
 * a server transcription.
 */
public final class AlkuGramLocalTranscription {

    private AlkuGramLocalTranscription() {
    }

    /** Telegram's own recognizer (experimental builds with libtgasr.so), switched on in AlkuGram settings. */
    public static boolean useTelegramEngine() {
        return AlkuGramConfig.tgAsr && org.telegram.ui.Dictation.DictationAsr.isAvailable();
    }

    public static boolean isAvailable() {
        if (useTelegramEngine()) {
            return true;
        }
        if (Build.VERSION.SDK_INT < 33) {
            return false;
        }
        try {
            return SpeechRecognizer.isOnDeviceRecognitionAvailable(ApplicationLoader.applicationContext);
        } catch (Throwable e) {
            return false;
        }
    }

    /** {@code done} gets the text, or null with {@code error} set on failure; called on the UI thread. */
    public static void transcribe(MessageObject messageObject, Utilities.Callback2<String, String> done) {
        if (!isAvailable() || messageObject == null || messageObject.getDocument() == null) {
            done.run(null, AlkuGramLang.alkuL("Распознавание на устройстве недоступно", "On-device recognition is unavailable", "设备端识别不可用", "التعرف داخل الجهاز غير متاح"));
            return;
        }
        final int account = messageObject.currentAccount;
        final TLRPC.Document document = messageObject.getDocument();
        File file = null;
        if (messageObject.messageOwner.attachPath != null && new File(messageObject.messageOwner.attachPath).exists()) {
            file = new File(messageObject.messageOwner.attachPath);
        }
        if (file == null) {
            file = FileLoader.getInstance(account).getPathToMessage(messageObject.messageOwner);
        }
        if (file != null && file.exists() && file.length() > 0) {
            decodeAndRecognize(file, done);
            return;
        }
        // download first, then recognize
        final String name = FileLoader.getAttachFileName(document);
        final File target = file;
        final NotificationCenter.NotificationCenterDelegate[] observer = new NotificationCenter.NotificationCenterDelegate[1];
        final Runnable[] timeout = new Runnable[1];
        observer[0] = (id, acc, args) -> {
            if (args.length == 0 || !name.equals(args[0])) return;
            NotificationCenter.getInstance(account).removeObserver(observer[0], NotificationCenter.fileLoaded);
            NotificationCenter.getInstance(account).removeObserver(observer[0], NotificationCenter.fileLoadFailed);
            AndroidUtilities.cancelRunOnUIThread(timeout[0]);
            if (id == NotificationCenter.fileLoaded) {
                final File loaded = args.length > 1 && args[1] instanceof File ? (File) args[1] : target;
                decodeAndRecognize(loaded, done);
            } else {
                done.run(null, AlkuGramLang.alkuL("Не удалось скачать сообщение", "Couldn't download the message", "无法下载该消息", "تعذر تنزيل الرسالة"));
            }
        };
        timeout[0] = () -> {
            NotificationCenter.getInstance(account).removeObserver(observer[0], NotificationCenter.fileLoaded);
            NotificationCenter.getInstance(account).removeObserver(observer[0], NotificationCenter.fileLoadFailed);
            done.run(null, AlkuGramLang.alkuL("Не удалось скачать сообщение", "Couldn't download the message", "无法下载该消息", "تعذر تنزيل الرسالة"));
        };
        NotificationCenter.getInstance(account).addObserver(observer[0], NotificationCenter.fileLoaded);
        NotificationCenter.getInstance(account).addObserver(observer[0], NotificationCenter.fileLoadFailed);
        AndroidUtilities.runOnUIThread(timeout[0], 120_000);
        FileLoader.getInstance(account).loadFile(document, messageObject, FileLoader.PRIORITY_HIGH, 0);
    }

    private static final class Pcm {
        byte[] data;
        int sampleRate;
        int channels;
    }

    private static void decodeAndRecognize(File file, Utilities.Callback2<String, String> done) {
        if (useTelegramEngine()) {
            org.telegram.ui.AlkuGram.AlkuGramLocalAsr.transcribeFile(UserConfig.selectedAccount, file, done);
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            final Pcm pcm = decode(file);
            AndroidUtilities.runOnUIThread(() -> {
                if (pcm == null || pcm.data.length == 0) {
                    done.run(null, AlkuGramLang.alkuL("Не удалось прочитать звук", "Couldn't read the audio", "无法读取音频", "تعذر قراءة الصوت"));
                    return;
                }
                final ArrayList<String> languages = new ArrayList<>();
                final Locale appLocale = LocaleController.getInstance().getCurrentLocale();
                if (appLocale != null) languages.add(appLocale.toLanguageTag());
                final String device = Locale.getDefault().toLanguageTag();
                if (!languages.contains(device)) languages.add(device);
                recognize(pcm, languages, 0, done);
            });
        });
    }

    /** Mono 16 kHz float samples of a message's audio, through Android's codecs; null on failure. */
    public static float[] decodeMono16k(File file) {
        final Pcm pcm = decode(file);
        if (pcm == null || pcm.data == null || pcm.data.length == 0 || pcm.sampleRate <= 0) {
            return null;
        }
        final int channels = Math.max(1, pcm.channels);
        final int frames = pcm.data.length / 2 / channels;
        final float[] mono = new float[frames];
        for (int i = 0; i < frames; i++) {
            float sum = 0;
            for (int c = 0; c < channels; c++) {
                int o = (i * channels + c) * 2;
                sum += ((short) ((pcm.data[o] & 0xff) | (pcm.data[o + 1] << 8))) / 32768f;
            }
            mono[i] = sum / channels;
        }
        if (pcm.sampleRate == 16000) {
            return mono;
        }
        final double step = pcm.sampleRate / 16000.0;
        final int outLen = (int) (frames / step);
        final float[] out = new float[outLen];
        for (int i = 0; i < outLen; i++) {
            double pos = i * step;
            int a = (int) pos;
            int b = Math.min(frames - 1, a + 1);
            float t = (float) (pos - a);
            out[i] = mono[a] * (1 - t) + mono[b] * t;
        }
        return out;
    }

    /** Decodes the first audio track of a voice (Ogg Opus) or round video (MP4 AAC) message to 16-bit PCM. */
    private static Pcm decode(File file) {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try {
            extractor.setDataSource(file.getAbsolutePath());
            int track = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                final MediaFormat f = extractor.getTrackFormat(i);
                final String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    track = i;
                    format = f;
                    break;
                }
            }
            if (track < 0) return null;
            extractor.selectTrack(track);
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            codec.configure(format, null, null, 0);
            codec.start();
            final Pcm pcm = new Pcm();
            pcm.sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            pcm.channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false, outputDone = false;
            while (!outputDone) {
                if (!inputDone) {
                    final int in = codec.dequeueInputBuffer(10_000);
                    if (in >= 0) {
                        final ByteBuffer buffer = codec.getInputBuffer(in);
                        final int size = extractor.readSampleData(buffer, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(in, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                final int outIndex = codec.dequeueOutputBuffer(info, 10_000);
                if (outIndex >= 0) {
                    final ByteBuffer buffer = codec.getOutputBuffer(outIndex);
                    if (buffer != null && info.size > 0) {
                        final byte[] chunk = new byte[info.size];
                        buffer.position(info.offset);
                        buffer.get(chunk);
                        out.write(chunk);
                    }
                    codec.releaseOutputBuffer(outIndex, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true;
                    }
                } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    final MediaFormat outFormat = codec.getOutputFormat();
                    pcm.sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    pcm.channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                }
            }
            pcm.data = out.toByteArray();
            return pcm;
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        } finally {
            try {
                if (codec != null) {
                    codec.stop();
                    codec.release();
                }
            } catch (Exception ignore) {
            }
            extractor.release();
        }
    }

    private static void recognize(Pcm pcm, ArrayList<String> languages, int index, Utilities.Callback2<String, String> done) {
        if (Build.VERSION.SDK_INT < 33) {
            done.run(null, null);
            return;
        }
        final String language = languages.get(index);
        final SpeechRecognizer recognizer;
        final ParcelFileDescriptor[] pipe;
        try {
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(ApplicationLoader.applicationContext);
            pipe = ParcelFileDescriptor.createPipe();
        } catch (Exception e) {
            FileLog.e(e);
            done.run(null, AlkuGramLang.alkuL("Распознавание на устройстве недоступно", "On-device recognition is unavailable", "设备端识别不可用", "التعرف داخل الجهاز غير متاح"));
            return;
        }
        final StringBuilder text = new StringBuilder();
        final boolean[] finished = {false};
        recognizer.setRecognitionListener(new RecognitionListener() {
            private void append(Bundle results) {
                final ArrayList<String> list = results != null ? results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
                if (list != null && !list.isEmpty() && list.get(0) != null && !list.get(0).trim().isEmpty()) {
                    if (text.length() > 0) text.append(' ');
                    text.append(list.get(0).trim());
                }
            }

            private void finish(String result, String error) {
                if (finished[0]) return;
                finished[0] = true;
                try {
                    recognizer.destroy();
                } catch (Exception ignore) {
                }
                done.run(result, error);
            }

            @Override public void onReadyForSpeech(Bundle params) {}
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {}
            @Override public void onPartialResults(Bundle partialResults) {}
            @Override public void onEvent(int eventType, Bundle params) {}

            @Override
            public void onSegmentResults(Bundle segmentResults) {
                append(segmentResults);
            }

            @Override
            public void onEndOfSegmentedSession() {
                finish(text.toString(), null);
            }

            @Override
            public void onResults(Bundle results) {
                append(results);
                finish(text.toString(), null);
            }

            @Override
            public void onError(int error) {
                if (text.length() > 0) {
                    finish(text.toString(), null);
                    return;
                }
                if ((error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) && index + 1 < languages.size()) {
                    finished[0] = true;
                    try {
                        recognizer.destroy();
                    } catch (Exception ignore) {
                    }
                    recognize(pcm, languages, index + 1, done);
                    return;
                }
                if (error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
                    // ask the system to fetch the offline model for next time
                    try {
                        final Intent download = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                        download.putExtra(RecognizerIntent.EXTRA_LANGUAGE, language);
                        recognizer.triggerModelDownload(download);
                    } catch (Exception ignore) {
                    }
                    finish(null, AlkuGramLang.alkuL("Модель распознавания для этого языка ещё не скачана — Android загружает её, попробуйте позже", "The recognition model for this language isn't downloaded yet — Android is fetching it, try again later", "此语言的识别模型尚未下载 — Android 正在获取，请稍后重试", "لم يُنزَّل نموذج التعرف لهذه اللغة بعد — Android يجلبه، حاول لاحقًا"));
                    return;
                }
                finish(error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ? "" : null,
                    AlkuGramLang.alkuL("Не удалось распознать речь", "Couldn't recognize speech", "无法识别语音", "تعذر التعرف على الكلام"));
            }
        });
        final Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, language);
        intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0]);
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, pcm.channels);
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, pcm.sampleRate);
        intent.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE);
        recognizer.startListening(intent);
        // feed the decoded audio, then close the pipe so the session ends
        Utilities.globalQueue.postRunnable(() -> {
            try (FileOutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
                out.write(pcm.data);
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
    }
}
