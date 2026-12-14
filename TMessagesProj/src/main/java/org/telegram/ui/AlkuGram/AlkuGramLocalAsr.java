/*
 * AlkuGram for Android — "Расшифровать на устройстве" (experimental): transcribes a voice or round video message
 * offline with Telegram's own recognizer (see org.telegram.ui.Dictation.DictationAsr).
 *
 * Models come from the server like in Telegram 13.3: messages.getTranscriptionModels returns documents, one per
 * language set, plus the silero-vad voice-activity model. They're downloaded through FileLoader, gunzipped into
 * files/tinyasr/ and loaded by the native library; nothing is sent anywhere for the transcription itself.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AlkuGramLang.alkuL;
import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SharedConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.Vector;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Dictation.DictationAsr;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

public class AlkuGramLocalAsr {

    private static final String TAG = "Dictation";
    private static final String VAD = "silero-vad";
    private static final String LID = "tinylid";
    private static final String PREF_MODEL = "alku_asr_model";

    private static ArrayList<TLRPC.TL_transcriptionModel> models;
    private static long modelsTime;

    // The loaded recognizer, kept while the app runs: loading takes a while and the next message likely uses it too.
    private static final Object nativeLock = new Object();
    private static String loadedPath;
    private static long loadedHandle;
    private static String[] loadedLangs;

    public static boolean canShow(MessageObject messageObject) {
        return messageObject != null && (messageObject.isVoice() || messageObject.isRoundVideo())
                && messageObject.getDocument() != null && DictationAsr.isAvailable();
    }

    public static String menuTitle() {
        return alkuL("Расшифровать на устройстве", "Transcribe on device", "在设备上转写", "التفريغ النصي على الجهاز");
    }

    // ---- UI ----

    private static class Ui {
        AlertDialog dialog;
        TextView status;
        TextView text;
        final boolean[] cancelled = new boolean[1];
        org.telegram.messenger.Utilities.Callback2<String, String> finish;

        void fail(String s) {
            setStatus(s);
            end(null, s);
        }

        void end(String text, String error) {
            final org.telegram.messenger.Utilities.Callback2<String, String> f = finish;
            finish = null;
            if (f != null) {
                AndroidUtilities.runOnUIThread(() -> f.run(text, error));
            }
        }

        void setStatus(String s) {
            Log.d(TAG, "tinyasr ui: " + s);
            AndroidUtilities.runOnUIThread(() -> {
                if (status != null) {
                    status.setText(s);
                    status.setVisibility(TextUtils.isEmpty(s) ? android.view.View.GONE : android.view.View.VISIBLE);
                }
            });
        }

        void setText(String s) {
            AndroidUtilities.runOnUIThread(() -> {
                if (text != null) {
                    text.setText(s);
                }
            });
        }
    }

    public static void show(BaseFragment fragment, MessageObject messageObject) {
        if (fragment == null || fragment.getParentActivity() == null || messageObject == null) {
            return;
        }
        if (!DictationAsr.ensureLoaded()) {
            BulletinFactory.of(fragment).createSimpleBulletin(org.telegram.messenger.R.raw.error,
                    alkuL("В этой сборке нет распознавателя речи", "This build has no speech recognizer", "此版本没有语音识别器", "هذا الإصدار لا يحتوي على متعرّف كلام")).show();
            return;
        }
        final int account = fragment.getCurrentAccount();
        final ArrayList<TLRPC.TL_transcriptionModel> list = models;
        if (list != null && SystemClock.elapsedRealtime() - modelsTime < 6 * 60 * 60 * 1000L) {
            pickModel(fragment, messageObject, list);
            return;
        }
        final AlertDialog progress = new AlertDialog(fragment.getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER);
        progress.showDelayed(300);
        TLRPC.TL_messages_getTranscriptionModels req = new TLRPC.TL_messages_getTranscriptionModels();
        req.version = DictationAsr.version();
        ConnectionsManager.getInstance(account).sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
            progress.dismiss();
            if (res instanceof Vector) {
                ArrayList<TLRPC.TL_transcriptionModel> result = new ArrayList<>();
                for (Object o : ((Vector<?>) res).objects) {
                    if (o instanceof TLRPC.TL_transcriptionModel && ((TLRPC.TL_transcriptionModel) o).document != null) {
                        result.add((TLRPC.TL_transcriptionModel) o);
                    }
                }
                models = result;
                modelsTime = SystemClock.elapsedRealtime();
                Log.d(TAG, "tinyasr: " + result.size() + " models from server (native v" + req.version + ")");
                pickModel(fragment, messageObject, result);
            } else {
                Log.d(TAG, "tinyasr: getTranscriptionModels failed: " + (err != null ? err.text : null));
                if (fragment.getParentActivity() != null) {
                    BulletinFactory.of(fragment).createSimpleBulletin(org.telegram.messenger.R.raw.error,
                            alkuL("Сервер не дал модели распознавания", "The server returned no speech models", "服务器未返回语音模型", "لم يُرجع الخادم نماذج كلام")
                                    + (err != null ? " (" + err.text + ")" : "")).show();
                }
            }
        }));
    }

    private static TLRPC.TL_transcriptionModel findSpecial(ArrayList<TLRPC.TL_transcriptionModel> list, String name) {
        for (TLRPC.TL_transcriptionModel m : list) {
            if (m.languages.contains(name)) {
                return m;
            }
        }
        return null;
    }

    private static boolean isSpeech(TLRPC.TL_transcriptionModel m) {
        return !m.languages.isEmpty() && !m.languages.contains(VAD) && !m.languages.contains(LID);
    }

    private static void pickModel(BaseFragment fragment, MessageObject messageObject, ArrayList<TLRPC.TL_transcriptionModel> list) {
        final Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final ArrayList<TLRPC.TL_transcriptionModel> speech = new ArrayList<>();
        for (TLRPC.TL_transcriptionModel m : list) {
            if (isSpeech(m)) {
                speech.add(m);
            }
        }
        if (speech.isEmpty() || findSpecial(list, VAD) == null) {
            BulletinFactory.of(fragment).createSimpleBulletin(org.telegram.messenger.R.raw.error,
                    alkuL("Сервер не дал модели распознавания", "The server returned no speech models", "服务器未返回语音模型", "لم يُرجع الخادم نماذج كلام")).show();
            return;
        }
        // One row per language: the recognizer does better when told the exact language than a model's whole set.
        final ArrayList<TLRPC.TL_transcriptionModel> rowModels = new ArrayList<>();
        final ArrayList<String> rowLangs = new ArrayList<>();
        final String saved = prefs().getString(PREF_MODEL, null);
        final String appLang = baseLang(org.telegram.messenger.LocaleController.getInstance().getCurrentLocale().getLanguage());
        for (int pass = 0; pass < 3; pass++) {
            for (TLRPC.TL_transcriptionModel m : speech) {
                for (String l : m.languages) {
                    if (rowLangs.contains(l)) {
                        continue;
                    }
                    boolean first = l.equals(saved);
                    boolean second = !first && baseLang(l).equals(appLang);
                    if (pass == 0 && first || pass == 1 && second || pass == 2 && !first && !second) {
                        rowModels.add(m);
                        rowLangs.add(l);
                    }
                }
            }
        }
        CharSequence[] items = new CharSequence[rowLangs.size()];
        for (int i = 0; i < items.length; i++) {
            TLRPC.TL_transcriptionModel m = rowModels.get(i);
            ArrayList<String> one = new ArrayList<>();
            one.add(rowLangs.get(i));
            items[i] = languagesTitle(one) + " · " + (modelFile(m).exists()
                    ? alkuL("скачано", "downloaded", "已下载", "تم التنزيل") : AndroidUtilities.formatFileSize(m.document.size));
        }
        new AlertDialog.Builder(context, fragment.getResourceProvider())
                .setTitle(alkuL("Язык сообщения", "Message language", "消息语言", "لغة الرسالة"))
                .setItems(items, (d, which) -> {
                    prefs().edit().putString(PREF_MODEL, rowLangs.get(which)).apply();
                    start(fragment, messageObject, list, rowModels.get(which), rowLangs.get(which));
                })
                .setNegativeButton(alkuL("Отмена", "Cancel", "取消", "إلغاء"), null)
                .show();
    }

    private static void start(BaseFragment fragment, MessageObject messageObject, ArrayList<TLRPC.TL_transcriptionModel> list, TLRPC.TL_transcriptionModel model, String lang) {
        final Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final Theme.ResourcesProvider rp = fragment.getResourceProvider();
        final Ui ui = new Ui();
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        ui.status = new TextView(context);
        ui.status.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        ui.status.setTextColor(Theme.getColor(Theme.key_dialogTextGray3, rp));
        layout.addView(ui.status, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 4, 24, 8));
        ui.text = new TextView(context);
        ui.text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        ui.text.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, rp));
        ui.text.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(ui.text);
        layout.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 0, 24, 8));
        ui.dialog = new AlertDialog.Builder(context, rp)
                .setTitle(menuTitle())
                .setView(layout)
                .setPositiveButton(alkuL("Копировать", "Copy", "复制", "نسخ"), (d, w) -> {
                    CharSequence t = ui.text.getText();
                    if (!TextUtils.isEmpty(t)) {
                        AndroidUtilities.addToClipboard(t);
                    }
                })
                .setNegativeButton(alkuL("Закрыть", "Close", "关闭", "إغلاق"), null)
                .create();
        ui.dialog.setOnDismissListener(d -> ui.cancelled[0] = true);
        ui.dialog.show();

        final int account = fragment.getCurrentAccount();
        final TLRPC.TL_transcriptionModel vad = findSpecial(list, VAD);
        ensureModel(account, vad, ui, () -> ensureModel(account, model, ui,
                () -> ensureVoiceFile(account, messageObject, ui,
                        voice -> new Thread(() -> transcribe(model, lang, vad, voice, null, ui), "AlkuAsr").start())));
    }

    // ---- downloads ----

    private interface FileCallback {
        void run(File file);
    }

    /** Loads a document through FileLoader and calls back on the UI thread with the file, or null on failure. */
    private static void loadDocument(int account, TLRPC.Document document, Object parent, int cacheType, File ready, Ui ui, String what, FileCallback done) {
        if (ready != null && ready.exists() && ready.length() > 0) {
            done.run(ready);
            return;
        }
        final String name = FileLoader.getAttachFileName(document);
        final NotificationCenter nc = NotificationCenter.getInstance(account);
        final NotificationCenter.NotificationCenterDelegate[] holder = new NotificationCenter.NotificationCenterDelegate[1];
        holder[0] = (id, acc, args) -> {
            if (args.length == 0 || !name.equals(args[0])) {
                return;
            }
            if (id == NotificationCenter.fileLoadProgressChanged) {
                long loaded = args.length > 1 && args[1] instanceof Number ? ((Number) args[1]).longValue() : 0;
                long total = args.length > 2 && args[2] instanceof Number ? ((Number) args[2]).longValue() : document.size;
                ui.setStatus(what + ": " + AndroidUtilities.formatFileSize(loaded) + " / " + AndroidUtilities.formatFileSize(total > 0 ? total : document.size));
                return;
            }
            nc.removeObserver(holder[0], NotificationCenter.fileLoaded);
            nc.removeObserver(holder[0], NotificationCenter.fileLoadFailed);
            nc.removeObserver(holder[0], NotificationCenter.fileLoadProgressChanged);
            if (id == NotificationCenter.fileLoaded) {
                File f = args.length > 1 && args[1] instanceof File ? (File) args[1] : null;
                if (f == null || !f.exists()) {
                    f = ready != null && ready.exists() ? ready : FileLoader.getInstance(account).getPathToAttach(document, cacheType == 1);
                }
                done.run(f != null && f.exists() ? f : null);
            } else {
                done.run(null);
            }
        };
        nc.addObserver(holder[0], NotificationCenter.fileLoaded);
        nc.addObserver(holder[0], NotificationCenter.fileLoadFailed);
        nc.addObserver(holder[0], NotificationCenter.fileLoadProgressChanged);
        ui.setStatus(what + "…");
        FileLoader.getInstance(account).loadFile(document, parent, FileLoader.PRIORITY_HIGH, cacheType);
    }

    private static void ensureModel(int account, TLRPC.TL_transcriptionModel model, Ui ui, Runnable next) {
        if (ui.cancelled[0]) {
            return;
        }
        final File target = modelFile(model);
        final String key = "alku_asr_doc_" + target.getName();
        if (target.exists() && prefs().getLong(key, 0) == model.document.id) {
            next.run();
            return;
        }
        final String what = model.languages.contains(VAD)
                ? alkuL("Скачиваю детектор речи", "Downloading voice detector", "正在下载语音检测器", "جارٍ تنزيل كاشف الصوت")
                : alkuL("Скачиваю модель «" + languagesTitle(model.languages) + "»", "Downloading the " + languagesTitle(model.languages) + " model", "正在下载「" + languagesTitle(model.languages) + "」模型", "جارٍ تنزيل نموذج «" + languagesTitle(model.languages) + "»");
        File cached = FileLoader.getInstance(account).getPathToAttach(model.document, true);
        loadDocument(account, model.document, "alku_asr", 1, cached, ui, what, downloaded -> {
            if (ui.cancelled[0]) {
                return;
            }
            if (downloaded == null) {
                ui.fail(alkuL("Не удалось скачать модель", "Couldn't download the model", "无法下载模型", "تعذّر تنزيل النموذج"));
                return;
            }
            ui.setStatus(alkuL("Распаковываю…", "Unpacking…", "正在解压…", "جارٍ فك الضغط…"));
            new Thread(() -> {
                boolean ok = unpack(downloaded, target);
                if (ok) {
                    prefs().edit().putLong(key, model.document.id).apply();
                    downloaded.delete();
                }
                AndroidUtilities.runOnUIThread(() -> {
                    if (ok) {
                        next.run();
                    } else {
                        ui.fail(alkuL("Не удалось распаковать модель", "Couldn't unpack the model", "无法解压模型", "تعذّر فك ضغط النموذج"));
                    }
                });
            }, "AlkuAsrUnpack").start();
        });
    }

    private static void ensureVoiceFile(int account, MessageObject messageObject, Ui ui, FileCallback next) {
        if (ui.cancelled[0]) {
            return;
        }
        File file = null;
        if (!TextUtils.isEmpty(messageObject.messageOwner.attachPath)) {
            File f = new File(messageObject.messageOwner.attachPath);
            if (f.exists()) {
                file = f;
            }
        }
        if (file == null) {
            file = FileLoader.getInstance(account).getPathToMessage(messageObject.messageOwner);
        }
        loadDocument(account, messageObject.getDocument(), messageObject, 0, file, ui,
                alkuL("Загружаю сообщение", "Loading the message", "正在加载消息", "جارٍ تحميل الرسالة"), f -> {
                    if (f == null) {
                        ui.fail(alkuL("Не удалось загрузить сообщение", "Couldn't load the message", "无法加载消息", "تعذّر تحميل الرسالة"));
                    } else {
                        next.run(f);
                    }
                });
    }

    private static boolean unpack(File from, File to) {
        File part = new File(to.getParentFile(), to.getName() + ".part");
        try {
            to.getParentFile().mkdirs();
            try (BufferedInputStream in = new BufferedInputStream(new FileInputStream(from), 65536);
                 FileOutputStream out = new FileOutputStream(part)) {
                in.mark(2);
                boolean gzip = in.read() == 0x1f && in.read() == 0x8b;
                in.reset();
                InputStream src = gzip ? new GZIPInputStream(in, 65536) : in;
                byte[] buf = new byte[65536];
                int n;
                while ((n = src.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            }
            if (to.exists()) {
                to.delete();
            }
            boolean ok = part.renameTo(to);
            Log.d(TAG, "tinyasr: stored " + to.getName() + " " + from.length() + " → " + to.length() + " bytes");
            return ok;
        } catch (Throwable e) {
            Log.e(TAG, "tinyasr: unpack failed " + to.getName(), e);
            part.delete();
            return false;
        }
    }

    // ---- recognition ----

    private static final String PREF_MODELS = "alku_asr_models";
    private static final String PREF_MODELS_TIME = "alku_asr_models_time";
    private static long lidHandle;
    private static String[] lidLangs;
    private static String lidPath;

    /** The server's model list: from memory, then the saved copy (refreshed daily in the background), then the server. */
    private static void getModels(int account, org.telegram.messenger.Utilities.Callback<ArrayList<TLRPC.TL_transcriptionModel>> done) {
        if (models == null) {
            String saved = prefs().getString(PREF_MODELS, null);
            if (saved != null) {
                try {
                    org.telegram.tgnet.SerializedData data = new org.telegram.tgnet.SerializedData(android.util.Base64.decode(saved, android.util.Base64.DEFAULT));
                    int count = data.readInt32(true);
                    ArrayList<TLRPC.TL_transcriptionModel> list = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        list.add(TLRPC.TL_transcriptionModel.TLdeserialize(data, data.readInt32(true), true));
                    }
                    data.cleanup();
                    models = list;
                } catch (Throwable e) {
                    prefs().edit().remove(PREF_MODELS).apply();
                }
            }
        }
        final boolean stale = System.currentTimeMillis() - prefs().getLong(PREF_MODELS_TIME, 0) > 24 * 60 * 60 * 1000L;
        if (models != null && !stale) {
            done.run(models);
            return;
        }
        final ArrayList<TLRPC.TL_transcriptionModel> fallback = models;
        TLRPC.TL_messages_getTranscriptionModels req = new TLRPC.TL_messages_getTranscriptionModels();
        req.version = DictationAsr.version();
        ConnectionsManager.getInstance(account).sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
            if (res instanceof Vector) {
                ArrayList<TLRPC.TL_transcriptionModel> list = new ArrayList<>();
                for (Object o : ((Vector<?>) res).objects) {
                    if (o instanceof TLRPC.TL_transcriptionModel && ((TLRPC.TL_transcriptionModel) o).document != null) {
                        list.add((TLRPC.TL_transcriptionModel) o);
                    }
                }
                models = list;
                modelsTime = SystemClock.elapsedRealtime();
                org.telegram.tgnet.SerializedData data = new org.telegram.tgnet.SerializedData();
                data.writeInt32(list.size());
                for (TLRPC.TL_transcriptionModel m : list) {
                    m.serializeToStream(data);
                }
                prefs().edit().putString(PREF_MODELS, android.util.Base64.encodeToString(data.toByteArray(), android.util.Base64.NO_WRAP))
                        .putLong(PREF_MODELS_TIME, System.currentTimeMillis()).apply();
                data.cleanup();
                done.run(list);
            } else {
                Log.d(TAG, "tinyasr: getTranscriptionModels failed: " + (err != null ? err.text : null));
                done.run(fallback);
            }
        }));
    }

    /**
     * For the transcribe button: recognizes a voice/round message file, picking the language with Telegram's
     * language identifier. {@code done} gets the text, or null and an error; on the UI thread.
     */
    public static void transcribeFile(int account, File file, org.telegram.messenger.Utilities.Callback2<String, String> done) {
        if (!DictationAsr.ensureLoaded()) {
            done.run(null, alkuL("В этой сборке нет распознавателя речи", "This build has no speech recognizer", "此版本没有语音识别器", "هذا الإصدار لا يحتوي على متعرّف كلام"));
            return;
        }
        final Ui ui = new Ui();
        ui.finish = done;
        getModels(account, list -> {
            final TLRPC.TL_transcriptionModel vad = list != null ? findSpecial(list, VAD) : null;
            final ArrayList<TLRPC.TL_transcriptionModel> speech = new ArrayList<>();
            if (list != null) {
                for (TLRPC.TL_transcriptionModel m : list) {
                    if (isSpeech(m)) {
                        speech.add(m);
                    }
                }
            }
            if (vad == null || speech.isEmpty()) {
                ui.fail(alkuL("Сервер не дал модели распознавания", "The server returned no speech models", "服务器未返回语音模型", "لم يُرجع الخادم نماذج كلام"));
                return;
            }
            final TLRPC.TL_transcriptionModel lid = findSpecial(list, LID);
            final Runnable afterLid = () -> new Thread(() -> {
                float[] pcm = decodePcm(file);
                if (pcm == null || pcm.length == 0) {
                    ui.fail(alkuL("Не удалось прочитать звук", "Couldn't read the audio", "无法读取音频", "تعذر قراءة الصوت"));
                    return;
                }
                String lang = lid != null && modelFile(lid).exists() ? detectLanguage(lid, pcm, speech) : null;
                if (lang == null) {
                    lang = fallbackLanguage(speech);
                }
                final String chosen = lang;
                final TLRPC.TL_transcriptionModel model = modelFor(speech, chosen);
                AndroidUtilities.runOnUIThread(() -> {
                    if (!modelFile(model).exists()) {
                        org.telegram.ui.Components.BulletinFactory factory = org.telegram.ui.Components.BulletinFactory.global();
                        if (factory != null) {
                            factory.createSimpleBulletin(org.telegram.messenger.R.raw.download_arrow,
                                    alkuL("Скачиваю модель распознавания «" + languagesTitle(model.languages) + "» ("
                                                    + AndroidUtilities.formatFileSize(model.document.size) + ") — один раз",
                                            "Downloading the " + languagesTitle(model.languages) + " speech model ("
                                                    + AndroidUtilities.formatFileSize(model.document.size) + "), once",
                                            "正在下载语音识别模型「" + languagesTitle(model.languages) + "」（"
                                                    + AndroidUtilities.formatFileSize(model.document.size) + "），仅一次",
                                            "جارٍ تنزيل نموذج التعرف «" + languagesTitle(model.languages) + "» ("
                                                    + AndroidUtilities.formatFileSize(model.document.size) + ") — مرة واحدة")).show();
                        }
                    }
                    ensureModel(account, model, ui, () -> new Thread(() -> transcribe(model, chosen, vad, file, pcm, ui), "AlkuAsr").start());
                });
            }, "AlkuAsrDecode").start();
            ensureModel(account, vad, ui, lid == null ? afterLid : () -> ensureModel(account, lid, ui, afterLid));
        });
    }

    private static TLRPC.TL_transcriptionModel modelFor(ArrayList<TLRPC.TL_transcriptionModel> speech, String lang) {
        for (TLRPC.TL_transcriptionModel m : speech) {
            if (m.languages.contains(lang)) {
                return m;
            }
        }
        for (TLRPC.TL_transcriptionModel m : speech) {
            for (String l : m.languages) {
                if (baseLang(l).equals(baseLang(lang))) {
                    return m;
                }
            }
        }
        return speech.get(0);
    }

    /** The last language chosen in the menu, else the app's, the device's, or the first available. */
    private static String fallbackLanguage(ArrayList<TLRPC.TL_transcriptionModel> speech) {
        ArrayList<String> wanted = new ArrayList<>();
        String saved = prefs().getString(PREF_MODEL, null);
        if (saved != null) {
            wanted.add(saved);
        }
        wanted.add(baseLang(org.telegram.messenger.LocaleController.getInstance().getCurrentLocale().getLanguage()));
        wanted.add(baseLang(Locale.getDefault().getLanguage()));
        for (String w : wanted) {
            for (TLRPC.TL_transcriptionModel m : speech) {
                for (String l : m.languages) {
                    if (l.equals(w) || baseLang(l).equals(baseLang(w))) {
                        return l;
                    }
                }
            }
        }
        return speech.get(0).languages.get(0);
    }

    /** Telegram's tinylid on the speech parts of 16 kHz audio; null when it isn't sure. */
    private static String detectLanguage(TLRPC.TL_transcriptionModel lid, float[] pcm, ArrayList<TLRPC.TL_transcriptionModel> speech) {
        try {
            long handle;
            String[] classes;
            synchronized (nativeLock) {
                String path = modelFile(lid).getAbsolutePath();
                if (lidHandle == 0 || !path.equals(lidPath)) {
                    File f = new File(path);
                    byte[] bytes = new byte[(int) f.length()];
                    try (FileInputStream in = new FileInputStream(f)) {
                        int off = 0, n;
                        while (off < bytes.length && (n = in.read(bytes, off, bytes.length - off)) > 0) {
                            off += n;
                        }
                    }
                    long h = org.telegram.ui.Dictation.DictationLid.nativeLoad(bytes);
                    if (h == 0) {
                        Log.e(TAG, "tinylid: model rejected");
                        return null;
                    }
                    if (lidHandle != 0) {
                        org.telegram.ui.Dictation.DictationLid.nativeFree(lidHandle);
                    }
                    lidHandle = h;
                    lidPath = path;
                    lidLangs = org.telegram.ui.Dictation.DictationLid.nativeLanguages(h);
                }
                handle = lidHandle;
                classes = lidLangs;
            }
            if (classes == null || classes.length == 0) {
                return null;
            }
            byte[] s16 = new byte[pcm.length * 2];
            for (int i = 0; i < pcm.length; i++) {
                int v = Math.round(Math.max(-1f, Math.min(1f, pcm[i])) * 32767f);
                s16[2 * i] = (byte) v;
                s16[2 * i + 1] = (byte) (v >> 8);
            }
            byte[] voiced = keepSpeech(s16);
            int ms = voiced.length / 32;
            if (ms < 500) {
                return null;
            }
            float[] scores = new float[classes.length];
            boolean ok;
            synchronized (nativeLock) {
                ok = org.telegram.ui.Dictation.DictationLid.nativePredict(handle, voiced, 0, voiced.length, false, scores);
            }
            if (!ok) {
                return null;
            }
            // Only languages some speech model knows; scores renormalized over them.
            String best = null;
            float bestScore = 0, sum = 0;
            for (int i = 0; i < classes.length; i++) {
                String c = classes[i];
                if (modelFor(speech, c) == null || !hasLanguage(speech, c)) {
                    continue;
                }
                sum += scores[i];
                if (scores[i] > bestScore) {
                    bestScore = scores[i];
                    best = c;
                }
            }
            float p = sum > 0 ? bestScore / sum : 0;
            float need = ms < 1000 ? 2f : ms < 2000 ? 0.85f : ms < 5000 ? 0.75f : ms < 10000 ? 0.6f : 0.5f;
            Log.d(TAG, "tinylid: " + ms + " ms speech: " + best + " " + p + " (raw " + bestScore + ")");
            if (best == null || p < need) {
                return null;
            }
            for (TLRPC.TL_transcriptionModel m : speech) {
                for (String l : m.languages) {
                    if (l.equals(best) || baseLang(l).equals(baseLang(best))) {
                        return l;
                    }
                }
            }
            return null;
        } catch (Throwable e) {
            Log.e(TAG, "tinylid: failed", e);
            return null;
        }
    }

    private static boolean hasLanguage(ArrayList<TLRPC.TL_transcriptionModel> speech, String lang) {
        for (TLRPC.TL_transcriptionModel m : speech) {
            for (String l : m.languages) {
                if (l.equals(lang) || baseLang(l).equals(baseLang(lang))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** As in Telegram: 30 ms frames louder than the noise floor + 12 dB, with 7 frames of margin around them. */
    private static byte[] keepSpeech(byte[] s16) {
        final int frame = 960;
        int count = s16.length / frame;
        if (count == 0) {
            return new byte[0];
        }
        float[] db = new float[count];
        for (int f = 0; f < count; f++) {
            double energy = 0;
            for (int i = f * frame; i < (f + 1) * frame; i += 2) {
                float v = ((short) ((s16[i] & 0xff) | (s16[i + 1] << 8))) / 32768f;
                energy += v * v;
            }
            db[f] = (float) (Math.log10(energy / 480.0 + 1e-12) * 10.0);
        }
        float[] sorted = db.clone();
        java.util.Arrays.sort(sorted);
        float threshold = Math.max(sorted[(int) (count * 0.1f)] + 12f, -55f);
        boolean[] keep = new boolean[count];
        for (int f = 0; f < count; f++) {
            if (db[f] > threshold) {
                for (int k = Math.max(0, f - 7); k <= Math.min(count - 1, f + 7); k++) {
                    keep[k] = true;
                }
            }
        }
        int kept = 0;
        for (boolean k : keep) {
            if (k) {
                kept++;
            }
        }
        byte[] out = new byte[kept * frame];
        int o = 0;
        for (int f = 0; f < count; f++) {
            if (keep[f]) {
                System.arraycopy(s16, f * frame, out, o, frame);
                o += frame;
            }
        }
        return out;
    }

    /** 16 kHz mono float samples: the native decoder (Ogg Opus), else Android's codecs (round videos). */
    private static float[] decodePcm(File file) {
        float[] pcm = null;
        try {
            pcm = DictationAsr.nativeDecode(file.getAbsolutePath(), new int[1]);
        } catch (Throwable e) {
            Log.e(TAG, "tinyasr: decode failed", e);
        }
        if (pcm == null || pcm.length == 0) {
            pcm = org.telegram.messenger.AlkuGramLocalTranscription.decodeMono16k(file);
        }
        return pcm;
    }


    private static void transcribe(TLRPC.TL_transcriptionModel model, String lang, TLRPC.TL_transcriptionModel vad, File voice, float[] decoded, Ui ui) {
        final long started = SystemClock.elapsedRealtime();
        try {
            try {
                DictationAsr.nativePinFast();
            } catch (Throwable ignore) {
            }
            ui.setStatus(alkuL("Загружаю модель…", "Loading the model…", "正在加载模型…", "جارٍ تحميل النموذج…"));
            long handle;
            String[] variants;
            synchronized (nativeLock) {
                String path = modelFile(model).getAbsolutePath();
                if (loadedHandle == 0 || !path.equals(loadedPath)) {
                    if (loadedHandle != 0) {
                        DictationAsr.nativeFree(loadedHandle);
                        loadedHandle = 0;
                    }
                    long h = DictationAsr.nativeLoad(path, modelFile(vad).getAbsolutePath(), null);
                    if (h == 0) {
                        Log.e(TAG, "tinyasr: model rejected " + path);
                        prefs().edit().remove("alku_asr_doc_" + modelFile(model).getName()).apply();
                        modelFile(model).delete();
                        ui.fail(alkuL("Модель не подошла, попробуйте ещё раз", "The model was rejected, try again", "模型被拒绝，再试一次", "رُفض النموذج، حاول مرة أخرى"));
                        return;
                    }
                    loadedHandle = h;
                    loadedPath = path;
                    loadedLangs = DictationAsr.nativeLangs(h);
                }
                handle = loadedHandle;
                variants = loadedLangs;
            }
            if (ui.cancelled[0]) {
                return;
            }
            ui.setStatus(alkuL("Декодирую звук…", "Decoding audio…", "正在解码音频…", "جارٍ فك ترميز الصوت…"));
            float[] pcm = decoded != null ? decoded : decodePcm(voice);
            if (pcm == null || pcm.length == 0) {
                Log.d(TAG, "tinyasr: can't decode " + voice);
                ui.fail(alkuL("Не удалось прочитать звук", "Couldn't read the audio", "无法读取音频", "تعذر قراءة الصوت"));
                return;
            }
            ui.setStatus(alkuL("Распознаю…", "Recognizing…", "正在识别…", "جارٍ التعرف…"));
            ArrayList<String> chosen = new ArrayList<>();
            chosen.add(lang);
            String langs = langsArgument(chosen, variants);
            int threads = SharedConfig.getDevicePerformanceClass() == SharedConfig.PERFORMANCE_CLASS_LOW ? 2 : 4;
            StringBuilder sb = new StringBuilder();
            synchronized (nativeLock) {
                long file = DictationAsr.nativeFileNew(handle, pcm, langs, threads);
                if (file == 0) {
                    ui.fail(alkuL("Не удалось распознать", "Couldn't transcribe", "无法转写", "تعذّر التفريغ النصي"));
                    return;
                }
                try {
                    String chunk;
                    while (!ui.cancelled[0] && (chunk = DictationAsr.nativeFileNext(file)) != null) {
                        appendWords(sb, chunk);
                        ui.setText(sb.toString());
                    }
                    Log.d(TAG, "tinyasr: file in " + DictationAsr.nativeFileLang(file) + ", " + sb.length() + " chars in "
                            + (SystemClock.elapsedRealtime() - started) + " ms");
                } finally {
                    DictationAsr.nativeFileFree(file);
                }
            }
            if (!ui.cancelled[0]) {
                ui.setStatus(sb.length() == 0 ? alkuL("Речь не найдена", "No speech found", "未发现语音", "لم يُعثر على كلام") : null);
                ui.end(sb.toString(), null);
            }
        } catch (Throwable e) {
            Log.e(TAG, "tinyasr: transcription failed", e);
            ui.fail(alkuL("Ошибка распознавания: ", "Recognition error: ", "识别错误： ", "خطأ في التعرف: ") + e);
        }
    }

    private static void appendWords(StringBuilder sb, String json) {
        try {
            JSONArray words = new JSONArray(json);
            for (int i = 0; i < words.length(); i++) {
                JSONObject w = words.optJSONObject(i);
                String t = w != null ? w.optString("text") : "";
                if (t.isEmpty()) {
                    continue;
                }
                if (sb.length() > 0 && !w.optBoolean("join")) {
                    sb.append(' ');
                }
                sb.append(t);
            }
        } catch (Exception e) {
            Log.e(TAG, "tinyasr: words " + json, e);
        }
    }

    /** The model's languages, each replaced by the recognizer's own variant of it (e.g. "sr" → "sr-Cyrl"). */
    private static String langsArgument(ArrayList<String> languages, String[] variants) {
        StringBuilder sb = new StringBuilder();
        for (String lang : languages) {
            String pick = lang;
            if (variants != null) {
                for (String v : variants) {
                    if (baseLang(v).equals(lang)) {
                        pick = v;
                        break;
                    }
                }
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(pick);
        }
        return sb.toString();
    }

    // ---- files and names ----

    private static SharedPreferences prefs() {
        return MessagesController.getGlobalMainSettings();
    }

    private static File modelFile(TLRPC.TL_transcriptionModel m) {
        File files = ApplicationLoader.applicationContext.getFilesDir();
        if (m.languages.contains(VAD)) {
            return new File(new File(files, "tinyasr"), "silero_vad.onnx");
        }
        if (m.languages.contains(LID)) {
            return new File(files, "tinylid.bin");
        }
        return new File(new File(files, "tinyasr"), modelName(m.languages) + ".tzf");
    }

    private static String modelName(ArrayList<String> languages) {
        for (String l : languages) {
            if (l.indexOf('-') >= 0) {
                return TextUtils.join("+", languages);
            }
        }
        return TextUtils.join("-", languages);
    }

    private static String baseLang(String s) {
        int i = s.indexOf('-');
        return (i >= 0 ? s.substring(0, i) : s).toLowerCase(Locale.ROOT);
    }

    private static String languagesTitle(ArrayList<String> languages) {
        Locale ui = Locale.getDefault();
        StringBuilder sb = new StringBuilder();
        for (String l : languages) {
            String name = new Locale(baseLang(l)).getDisplayLanguage(ui);
            if (TextUtils.isEmpty(name) || name.equalsIgnoreCase(l)) {
                name = l;
            } else {
                name = name.substring(0, 1).toUpperCase(ui) + name.substring(1);
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(name);
        }
        return sb.toString();
    }

    // ---- live captions (group calls and streams) ----

    public interface CaptionsListener {
        /** Recent finished lines and the line being spoken; on the UI thread. */
        void onCaptions(String finished, String current);

        /** Progress or an error; null clears it. On the UI thread. */
        void onCaptionsStatus(String status);
    }

    private static volatile Thread captionsThread;
    private static volatile boolean captionsRunning;

    public static boolean captionsRunning() {
        return captionsRunning;
    }

    /** Asks for the language, then starts captions. */
    public static void startCaptions(BaseFragment fragment, Context context, Theme.ResourcesProvider rp, int account, CaptionsListener listener) {
        if (!DictationAsr.ensureLoaded()) {
            listener.onCaptionsStatus(alkuL("В этой сборке нет распознавателя речи", "This build has no speech recognizer", "此版本没有语音识别器", "هذا الإصدار لا يحتوي على متعرّف كلام"));
            return;
        }
        listener.onCaptionsStatus(alkuL("Загружаю список моделей…", "Loading models…", "正在加载模型…", "جارٍ تحميل النماذج…"));
        getModels(account, list -> {
            final TLRPC.TL_transcriptionModel vad = list != null ? findSpecial(list, VAD) : null;
            final ArrayList<TLRPC.TL_transcriptionModel> speech = new ArrayList<>();
            if (list != null) {
                for (TLRPC.TL_transcriptionModel m : list) {
                    if (isSpeech(m)) {
                        speech.add(m);
                    }
                }
            }
            if (vad == null || speech.isEmpty()) {
                listener.onCaptionsStatus(alkuL("Сервер не дал модели распознавания", "The server returned no speech models", "服务器未返回语音模型", "لم يُرجع الخادم نماذج كلام"));
                return;
            }
            final String first = fallbackLanguage(speech);
            final ArrayList<String> langs = new ArrayList<>();
            final ArrayList<TLRPC.TL_transcriptionModel> owners = new ArrayList<>();
            langs.add(first);
            owners.add(modelFor(speech, first));
            for (TLRPC.TL_transcriptionModel m : speech) {
                for (String l : m.languages) {
                    if (!langs.contains(l)) {
                        langs.add(l);
                        owners.add(m);
                    }
                }
            }
            CharSequence[] items = new CharSequence[langs.size()];
            for (int i = 0; i < items.length; i++) {
                ArrayList<String> one = new ArrayList<>();
                one.add(langs.get(i));
                items[i] = languagesTitle(one) + " · " + (modelFile(owners.get(i)).exists()
                        ? alkuL("скачано", "downloaded", "已下载", "تم التنزيل") : AndroidUtilities.formatFileSize(owners.get(i).document.size));
            }
            listener.onCaptionsStatus(null);
            new AlertDialog.Builder(context, rp)
                    .setTitle(alkuL("Язык субтитров", "Captions language", "字幕语言", "لغة الشروحات"))
                    .setItems(items, (d, which) -> {
                        final String lang = langs.get(which);
                        final TLRPC.TL_transcriptionModel model = owners.get(which);
                        prefs().edit().putString(PREF_MODEL, lang).apply();
                        final Ui ui = new Ui() {
                            @Override
                            void setStatus(String s) {
                                AndroidUtilities.runOnUIThread(() -> listener.onCaptionsStatus(s));
                            }
                        };
                        ui.finish = (text, error) -> {
                            if (error != null) {
                                listener.onCaptionsStatus(error);
                            }
                        };
                        ensureModel(account, vad, ui, () -> ensureModel(account, model, ui, () -> {
                            listener.onCaptionsStatus(alkuL("Слушаю…", "Listening…", "正在聆听…", "جارٍ الاستماع…"));
                            runCaptions(model, vad, lang, listener);
                        }));
                    })
                    .setNegativeButton(alkuL("Отмена", "Cancel", "取消", "إلغاء"), null)
                    .show();
        });
    }

    public static void stopCaptions() {
        captionsRunning = false;
        Thread t = captionsThread;
        if (t != null) {
            t.interrupt();
        }
        org.telegram.messenger.voip.NativeInstance.setIncomingAudioCapture(false);
    }

    private static void runCaptions(TLRPC.TL_transcriptionModel model, TLRPC.TL_transcriptionModel vad, String lang, CaptionsListener listener) {
        stopCaptions();
        captionsRunning = true;
        org.telegram.messenger.voip.NativeInstance.setIncomingAudioCapture(true);
        Thread t = new Thread(() -> {
            long handle = 0;
            long session = 0;
            try {
                try {
                    DictationAsr.nativePinFast();
                } catch (Throwable ignore) {
                }
                // A model of its own, so a file transcription that loads another one can't free it under us.
                handle = DictationAsr.nativeLoad(modelFile(model).getAbsolutePath(), modelFile(vad).getAbsolutePath(), null);
                if (handle == 0) {
                    AndroidUtilities.runOnUIThread(() -> listener.onCaptionsStatus(alkuL("Модель не подошла", "The model was rejected", "模型被拒绝", "رُفض النموذج")));
                    return;
                }
                ArrayList<String> one = new ArrayList<>();
                one.add(lang);
                final String langArg = langsArgument(one, DictationAsr.nativeLangs(handle));
                final int threads = SharedConfig.getDevicePerformanceClass() == SharedConfig.PERFORMANCE_CLASS_LOW ? 2 : 4;
                final java.io.ByteArrayOutputStream preroll = new java.io.ByteArrayOutputStream();
                final ArrayList<String> lines = new ArrayList<>();
                final StringBuilder committed = new StringBuilder();
                String partial = "";
                long silenceMs = 0, sessionMs = 0;
                String shown = null;
                while (captionsRunning) {
                    Thread.sleep(100);
                    byte[] audio = mixIncomingAudio(org.telegram.messenger.voip.NativeInstance.readIncomingAudio());
                    if (audio == null || audio.length < 2) {
                        continue;
                    }
                    final int samples = audio.length / 2;
                    final long chunkMs = samples / 16;
                    double energy = 0;
                    for (int i = 0; i < samples; i++) {
                        double v = (short) ((audio[2 * i] & 0xff) | (audio[2 * i + 1] << 8));
                        energy += v * v;
                    }
                    final boolean speaking = Math.sqrt(energy / samples) >= 400;
                    boolean endOfLine = false;
                    if (session == 0) {
                        if (!speaking) {
                            preroll.write(audio, 0, audio.length);
                            if (preroll.size() > 16000) {
                                byte[] keep = preroll.toByteArray();
                                preroll.reset();
                                preroll.write(keep, keep.length - 16000, 16000);
                            }
                            continue;
                        }
                        session = DictationAsr.nativeSessionNew(handle, langArg, langArg.split(",")[0], threads, false);
                        if (session == 0) {
                            continue;
                        }
                        silenceMs = 0;
                        sessionMs = 0;
                        committed.setLength(0);
                        partial = "";
                        byte[] pre = preroll.toByteArray();
                        preroll.reset();
                        if (pre.length > 0) {
                            String[] p = parseEvents(DictationAsr.nativeSessionPush(session, pre, 0, pre.length), committed);
                            if (p[0] != null) partial = p[0];
                        }
                    }
                    String[] ev = parseEvents(DictationAsr.nativeSessionPush(session, audio, 0, audio.length), committed);
                    if (ev[0] != null) partial = ev[0];
                    endOfLine = ev[1] != null;
                    silenceMs = speaking ? 0 : silenceMs + chunkMs;
                    sessionMs += chunkMs;
                    if (endOfLine || silenceMs > 1500 || sessionMs > 30000) {
                        parseEvents(DictationAsr.nativeSessionFinish(session), committed);
                        DictationAsr.nativeSessionFree(session);
                        session = 0;
                        String line = committed.toString().trim();
                        if (line.isEmpty()) {
                            line = partial.trim();
                        }
                        if (!line.isEmpty()) {
                            lines.add(line);
                            while (lines.size() > 2) {
                                lines.remove(0);
                            }
                        }
                        committed.setLength(0);
                        partial = "";
                    }
                    final String finished = TextUtils.join("\n", lines);
                    final String current = (committed + " " + partial).trim();
                    final String key = finished + "\u0000" + current;
                    if (!key.equals(shown)) {
                        shown = key;
                        AndroidUtilities.runOnUIThread(() -> {
                            if (captionsRunning) {
                                listener.onCaptionsStatus(null);
                                listener.onCaptions(finished, current);
                            }
                        });
                    }
                }
            } catch (InterruptedException ignore) {
            } catch (Throwable e) {
                Log.e(TAG, "tinyasr: captions failed", e);
                AndroidUtilities.runOnUIThread(() -> listener.onCaptionsStatus(alkuL("Ошибка субтитров: ", "Captions error: ", "字幕错误： ", "خطأ في الشروحات: ") + e));
            } finally {
                if (session != 0) {
                    DictationAsr.nativeSessionFree(session);
                }
                if (handle != 0) {
                    DictationAsr.nativeFree(handle);
                }
                if (captionsThread == Thread.currentThread()) {
                    captionsThread = null;
                }
            }
        }, "AlkuCaptions");
        captionsThread = t;
        t.start();
    }

    /** Applies session events: commits go to {@code committed}; returns {partial text or null, "eou" or null}. */
    private static String[] parseEvents(String json, StringBuilder committed) {
        String[] out = new String[2];
        if (json == null || json.length() <= 2) {
            return out;
        }
        try {
            JSONArray events = new JSONArray(json);
            for (int i = 0; i < events.length(); i++) {
                JSONObject e = events.optJSONObject(i);
                if (e == null) {
                    continue;
                }
                String type = e.optString("type");
                if ("commit".equals(type)) {
                    appendWords(committed, e.optJSONArray("words"));
                } else if ("partial".equals(type)) {
                    StringBuilder sb = new StringBuilder();
                    appendWords(sb, e.optJSONArray("open"));
                    appendWords(sb, e.optJSONArray("tail"));
                    out[0] = sb.toString();
                } else if ("eou".equals(type) && e.optDouble("p") > 0.5) {
                    out[1] = "eou";
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "tinyasr: events " + json, e);
        }
        return out;
    }

    private static void appendWords(StringBuilder sb, JSONArray words) {
        if (words == null) {
            return;
        }
        for (int i = 0; i < words.length(); i++) {
            JSONObject w = words.optJSONObject(i);
            String t = w != null ? w.optString("text") : "";
            if (t.isEmpty()) {
                continue;
            }
            if (sb.length() > 0 && !w.optBoolean("join")) {
                sb.append(' ');
            }
            sb.append(t);
        }
    }

    // ---- live text while recording a voice message (see AlkuGramLiveDictation) ----

    private static final String PREF_LIVE_LANG = "alku_asr_live_lang";
    private static long liveHandle;
    private static String liveHandlePath;

    /** What a live recognition needs: the speech model, the voice detector and the language. */
    static final class LiveModel {
        TLRPC.TL_transcriptionModel model;
        TLRPC.TL_transcriptionModel vad;
        String lang;
        String title;
    }

    interface LiveSetup {
        /** On the UI thread: progress (status != null), failure (failed), or the model files are ready (model != null). */
        void onSetup(LiveModel model, String status, boolean failed);
    }

    /** Picks the language (wanted, else the last used, else the app's/device's) and makes sure its files are on disk. */
    static void liveSetup(int account, String wanted, boolean[] cancelled, LiveSetup cb) {
        if (!DictationAsr.ensureLoaded()) {
            cb.onSetup(null, alkuL("В этой сборке нет распознавателя речи", "This build has no speech recognizer", "此版本没有语音识别器", "هذا الإصدار لا يحتوي على متعرّف كلام"), true);
            return;
        }
        getModels(account, list -> {
            if (cancelled[0]) {
                return;
            }
            final TLRPC.TL_transcriptionModel vad = list != null ? findSpecial(list, VAD) : null;
            final ArrayList<TLRPC.TL_transcriptionModel> speech = new ArrayList<>();
            if (list != null) {
                for (TLRPC.TL_transcriptionModel m : list) {
                    if (isSpeech(m)) {
                        speech.add(m);
                    }
                }
            }
            if (vad == null || speech.isEmpty()) {
                cb.onSetup(null, alkuL("Нет моделей распознавания", "No speech models", "没有语音模型", "لا توجد نماذج كلام"), true);
                return;
            }
            String lang = wanted;
            if (lang == null) {
                lang = prefs().getString(PREF_LIVE_LANG, null);
            }
            if (lang == null || !hasLanguage(speech, lang)) {
                lang = fallbackLanguage(speech);
            }
            final LiveModel lm = new LiveModel();
            lm.vad = vad;
            lm.lang = lang;
            lm.model = modelFor(speech, lang);
            ArrayList<String> one = new ArrayList<>();
            one.add(lang);
            lm.title = languagesTitle(one);
            final Ui ui = new Ui() {
                @Override
                void setStatus(String s) {
                    if (!cancelled[0]) {
                        AndroidUtilities.runOnUIThread(() -> cb.onSetup(null, s, false));
                    }
                }
            };
            ui.cancelled[0] = cancelled[0];
            ui.finish = (t, error) -> {
                if (error != null && !cancelled[0]) {
                    cb.onSetup(null, error, true);
                }
            };
            ensureModel(account, vad, ui, () -> ensureModel(account, lm.model, ui, () -> {
                if (!cancelled[0]) {
                    cb.onSetup(lm, null, false);
                }
            }));
        });
    }

    /** The language list for the live panel's picker; the pick is remembered. */
    static void pickLiveLanguage(Context context, Theme.ResourcesProvider rp, int account, org.telegram.messenger.Utilities.Callback<String> done) {
        getModels(account, list -> {
            if (list == null) {
                return;
            }
            final ArrayList<String> langs = new ArrayList<>();
            final ArrayList<TLRPC.TL_transcriptionModel> owners = new ArrayList<>();
            for (TLRPC.TL_transcriptionModel m : list) {
                if (!isSpeech(m)) {
                    continue;
                }
                for (String l : m.languages) {
                    if (!langs.contains(l)) {
                        langs.add(l);
                        owners.add(m);
                    }
                }
            }
            if (langs.isEmpty()) {
                return;
            }
            CharSequence[] items = new CharSequence[langs.size()];
            for (int i = 0; i < items.length; i++) {
                ArrayList<String> one = new ArrayList<>();
                one.add(langs.get(i));
                items[i] = languagesTitle(one) + " · " + (modelFile(owners.get(i)).exists()
                        ? alkuL("скачано", "downloaded", "已下载", "تم التنزيل") : AndroidUtilities.formatFileSize(owners.get(i).document.size));
            }
            new AlertDialog.Builder(context, rp)
                    .setTitle(alkuL("Язык распознавания", "Recognition language", "识别语言", "لغة التعرف"))
                    .setItems(items, (d, which) -> {
                        prefs().edit().putString(PREF_LIVE_LANG, langs.get(which)).apply();
                        done.run(langs.get(which));
                    })
                    .setNegativeButton(alkuL("Отмена", "Cancel", "取消", "إلغاء"), null)
                    .show();
        });
    }

    /** The loaded recognizer for live text, kept between recordings. Call off the UI thread. */
    static long liveLoad(LiveModel lm) {
        String path = modelFile(lm.model).getAbsolutePath();
        synchronized (nativeLock) {
            if (liveHandle != 0 && path.equals(liveHandlePath)) {
                return liveHandle;
            }
            if (liveHandle != 0) {
                DictationAsr.nativeFree(liveHandle);
                liveHandle = 0;
                liveHandlePath = null;
            }
            try {
                DictationAsr.nativePinFast();
            } catch (Throwable ignore) {
            }
            long h = DictationAsr.nativeLoad(path, modelFile(lm.vad).getAbsolutePath(), null);
            if (h != 0) {
                liveHandle = h;
                liveHandlePath = path;
            }
            return h;
        }
    }

    static String liveLangArg(long handle, String lang) {
        ArrayList<String> one = new ArrayList<>();
        one.add(lang);
        return langsArgument(one, DictationAsr.nativeLangs(handle));
    }

    static int liveThreads() {
        return SharedConfig.getDevicePerformanceClass() == SharedConfig.PERFORMANCE_CLASS_LOW ? 2 : 4;
    }

    /** Session events → {partial or null, eou or null}; commits are appended to {@code committed}. */
    static String[] liveEvents(String json, StringBuilder committed) {
        return parseEvents(json, committed);
    }

    /**
     * Since Telegram 13.3 the call audio comes per participant: [ssrc int32, samples int32, PCM16 × samples] blocks,
     * little-endian, the own microphone under ssrc 0. The captions hear the call as one voice, so the blocks are mixed.
     */
    private static byte[] mixIncomingAudio(byte[] packed) {
        if (packed == null || packed.length < 8) {
            return null;
        }
        final java.nio.ByteBuffer in = java.nio.ByteBuffer.wrap(packed).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        int[] mix = new int[0];
        while (in.remaining() >= 8) {
            in.getInt();
            final int samples = in.getInt();
            if (samples <= 0 || in.remaining() < samples * 2) {
                break;
            }
            if (samples > mix.length) {
                mix = java.util.Arrays.copyOf(mix, samples);
            }
            for (int i = 0; i < samples; i++) {
                mix[i] += in.getShort();
            }
        }
        if (mix.length == 0) {
            return null;
        }
        final byte[] out = new byte[mix.length * 2];
        for (int i = 0; i < mix.length; i++) {
            final int v = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, mix[i]));
            out[2 * i] = (byte) v;
            out[2 * i + 1] = (byte) (v >> 8);
        }
        return out;
    }
}
