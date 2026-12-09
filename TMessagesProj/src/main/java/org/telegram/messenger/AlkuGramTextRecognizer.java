package org.telegram.messenger;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.TextUtils;

import com.googlecode.tesseract.android.ResultIterator;
import com.googlecode.tesseract.android.TessBaseAPI;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;

/**
 * AlkuGram (iOS 13.2): text on a photo, recognized on the device (Tesseract, Russian + English), as Live Text does
 * on iOS. The language files (tessdata_fast, ~8 MB) are downloaded once from the Tesseract project on GitHub into
 * the app's files; nothing about the photo leaves the phone.
 */
public final class AlkuGramTextRecognizer {

    /** One recognized word: its text, its box (0…1 of the photo's width and height) and its line's index. */
    public static final class Word {
        public final String text;
        public final RectF rect;
        public final int line;

        Word(String text, RectF rect, int line) {
            this.text = text;
            this.rect = rect;
            this.line = line;
        }
    }

    public interface Callback {
        /** UI thread. {@code words} is null on failure, with {@code error} set. */
        void onResult(ArrayList<Word> words, String error);
    }

    private static final String LANGUAGES = "rus+eng";
    private static final String[] LANGUAGE_FILES = {"rus", "eng"};
    private static final String DATA_URL = "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/";
    /** Tesseract reads text best around 30 px high; small photos are scaled up to this longer side. */
    private static final int TARGET_SIDE = 1600;
    /** Photos give a lot of noise below this; real words on photos and screenshots come back at 85–96. */
    private static final int MIN_CONFIDENCE = 60;

    private static DispatchQueue queue;
    private static TessBaseAPI api;
    private static int generation;

    private AlkuGramTextRecognizer() {
    }

    private static DispatchQueue getQueue() {
        if (queue == null) {
            queue = new DispatchQueue("AlkuGramTextRecognizer");
        }
        return queue;
    }

    private static File dataDir() {
        return new File(ApplicationLoader.applicationContext.getFilesDir(), "alkugram_ocr");
    }

    /** Whether the language files are already on the device (the first recognition downloads them). */
    public static boolean hasLanguageData() {
        final File tessdata = new File(dataDir(), "tessdata");
        for (String language : LANGUAGE_FILES) {
            if (!new File(tessdata, language + ".traineddata").exists()) {
                return false;
            }
        }
        return true;
    }

    /** Drops a recognition in flight: its callback never runs. UI thread. */
    public static void cancel() {
        generation++;
        final TessBaseAPI current = api;
        if (current != null) {
            try {
                current.stop();
            } catch (Throwable ignore) {
            }
        }
    }

    /** Recognizes the text of {@code source}; the bitmap is copied on the calling (UI) thread. */
    public static void recognize(Bitmap source, Callback callback) {
        if (source == null || source.isRecycled() || source.getWidth() <= 0 || source.getHeight() <= 0) {
            callback.onResult(null, "no image");
            return;
        }
        final int sourceWidth = source.getWidth(), sourceHeight = source.getHeight();
        final float scale = Math.max(1f, Math.min(2.5f, TARGET_SIDE / (float) Math.max(sourceWidth, sourceHeight)));
        final Bitmap bitmap;
        try {
            final int width = Math.round(sourceWidth * scale), height = Math.round(sourceHeight * scale);
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            final Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(0xffffffff);
            canvas.drawBitmap(source, null, new Rect(0, 0, width, height), new Paint(Paint.FILTER_BITMAP_FLAG));
        } catch (Throwable e) {
            FileLog.e(e);
            callback.onResult(null, e.toString());
            return;
        }
        final int token = ++generation;
        getQueue().postRunnable(() -> {
            ArrayList<Word> words = null;
            String error = null;
            try {
                ensureLanguageData();
                if (token == generation) {
                    toGrayscale(bitmap);
                }
                if (token == generation) {
                    words = run(bitmap);
                }
            } catch (Throwable e) {
                FileLog.e(e);
                error = e.getMessage() != null ? e.getMessage() : e.toString();
            } finally {
                bitmap.recycle();
            }
            final ArrayList<Word> result = words;
            final String failure = error;
            AndroidUtilities.runOnUIThread(() -> {
                if (token == generation) {
                    callback.onResult(result, failure);
                }
            });
        });
    }

    private static void ensureLanguageData() throws Exception {
        final File tessdata = new File(dataDir(), "tessdata");
        if (!tessdata.exists() && !tessdata.mkdirs()) {
            throw new Exception("no storage");
        }
        for (String language : LANGUAGE_FILES) {
            final File file = new File(tessdata, language + ".traineddata");
            if (file.exists() && file.length() > 0) {
                continue;
            }
            final File partial = new File(tessdata, language + ".traineddata.part");
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(DATA_URL + language + ".traineddata").openConnection();
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(30000);
                if (connection.getResponseCode() != 200) {
                    throw new Exception("HTTP " + connection.getResponseCode());
                }
                try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(partial)) {
                    final byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                    }
                }
                if (!partial.renameTo(file)) {
                    throw new Exception("rename failed");
                }
            } finally {
                partial.delete();
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }
    }

    /**
     * Gray with the contrast stretched (1st…99th percentile): light text on colored bubbles and dark themes reads
     * far better than in color.
     */
    private static void toGrayscale(Bitmap bitmap) {
        final int width = bitmap.getWidth(), height = bitmap.getHeight();
        final int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        final int[] histogram = new int[256];
        for (int i = 0; i < pixels.length; i++) {
            final int c = pixels[i];
            final int luma = (((c >> 16) & 0xff) * 299 + ((c >> 8) & 0xff) * 587 + (c & 0xff) * 114) / 1000;
            pixels[i] = luma;
            histogram[luma]++;
        }
        final int clip = pixels.length / 100;
        int low = 0, high = 255, sum = 0;
        while (low < 255 && (sum += histogram[low]) <= clip) low++;
        sum = 0;
        while (high > 0 && (sum += histogram[high]) <= clip) high--;
        if (high - low < 16) {
            low = 0;
            high = 255;
        }
        final float k = 255f / (high - low);
        for (int i = 0; i < pixels.length; i++) {
            final int v = Math.max(0, Math.min(255, Math.round((pixels[i] - low) * k)));
            pixels[i] = 0xff000000 | (v << 16) | (v << 8) | v;
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
    }

    /** Mostly letters and digits; a single character only when Tesseract is sure of it. */
    private static boolean isWord(String text, float confidence) {
        int alphanumeric = 0, symbols = 0;
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                alphanumeric++;
            } else if (".,:;!?-—–()\"'«»@#%/".indexOf(c) < 0) {
                symbols++;
            }
        }
        if (alphanumeric == 0 || symbols > 0 && symbols * 2 >= alphanumeric) {
            return false;
        }
        return alphanumeric > 1 || confidence >= 90;
    }

    private static ArrayList<Word> run(Bitmap bitmap) throws Exception {
        if (api == null) {
            final TessBaseAPI created = new TessBaseAPI();
            if (!created.init(dataDir().getAbsolutePath(), LANGUAGES, TessBaseAPI.OEM_LSTM_ONLY)) {
                created.recycle();
                // a broken file is downloaded again next time
                for (String language : LANGUAGE_FILES) {
                    new File(new File(dataDir(), "tessdata"), language + ".traineddata").delete();
                }
                throw new Exception("init failed");
            }
            api = created;
        }
        final TessBaseAPI tess = api;
        // photos and screenshots: text anywhere, in any order
        tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT);
        tess.setImage(bitmap);
        final ArrayList<Word> words = new ArrayList<>();
        try {
            tess.getUTF8Text();
            final ResultIterator iterator = tess.getResultIterator();
            if (iterator == null) {
                return words;
            }
            final float width = bitmap.getWidth(), height = bitmap.getHeight();
            int line = 0;
            iterator.begin();
            do {
                final String text = iterator.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD);
                final Rect box = iterator.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD);
                final float confidence = iterator.confidence(TessBaseAPI.PageIteratorLevel.RIL_WORD);
                if (!TextUtils.isEmpty(text) && !TextUtils.isEmpty(text.trim()) && box != null && box.width() > 0 && box.height() > 0 && confidence >= MIN_CONFIDENCE && isWord(text.trim(), confidence)) {
                    words.add(new Word(text.trim(), new RectF(box.left / width, box.top / height, box.right / width, box.bottom / height), line));
                }
                if (iterator.isAtFinalElement(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE, TessBaseAPI.PageIteratorLevel.RIL_WORD)) {
                    line++;
                }
            } while (iterator.next(TessBaseAPI.PageIteratorLevel.RIL_WORD));
            iterator.delete();
        } finally {
            tess.clear();
        }
        return words;
    }
}
