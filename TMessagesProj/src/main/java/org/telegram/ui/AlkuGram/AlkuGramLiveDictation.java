/*
 * AlkuGram for Android — live text while recording a voice message, like Telegram 13.3's voice input:
 * the microphone audio the recorder reads is also streamed into Telegram's on-device recognizer
 * (see AlkuGramLocalAsr), and a panel above the record bar shows the text as it's spoken, with a
 * language picker and a button that sends the text instead of the voice message.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AlkuGramLang.alkuL;
import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Dictation.DictationAsr;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class AlkuGramLiveDictation {

    private static final String TAG = "Dictation";
    /** Audio kept for re-running after a language switch: 3 minutes of 16 kHz s16. */
    private static final int MAX_KEPT_BYTES = 16000 * 2 * 180;

    // ---- audio from the recorder threads ----

    private static final Object audioLock = new Object();
    private static volatile Run activeRun;
    private static int resampleCount;
    private static long resampleSum;

    public static boolean enabled() {
        // Telegram 13.3 shows its own live text while recording (VoiceLive) where its speech features are on; ours
        // stays for accounts where they aren't, so the two panels never show together.
        return AlkuGramConfig.liveDictation && AlkuGramConfig.tgAsr && DictationAsr.isAvailable()
            && !org.telegram.ui.VoiceLive.VoiceLive.isAvailable(0);
    }

    /** Called by both recorders with every chunk read from the microphone (16-bit mono, native order). */
    public static void feed(ByteBuffer buffer, int len, int sampleRate) {
        final Run run = activeRun;
        if (run == null || len < 2 || sampleRate < 16000) {
            return;
        }
        try {
            final int step = Math.max(1, Math.round(sampleRate / 16000f));
            final int samples = len / 2;
            final ByteOrder order = buffer.order();
            buffer.order(ByteOrder.nativeOrder());
            byte[] out = new byte[(samples / step + 2) * 2];
            int n = 0;
            synchronized (audioLock) {
                for (int i = 0; i < samples; i++) {
                    resampleSum += buffer.getShort(i * 2);
                    if (++resampleCount == step) {
                        int v = (int) (resampleSum / step);
                        out[n++] = (byte) v;
                        out[n++] = (byte) (v >> 8);
                        resampleCount = 0;
                        resampleSum = 0;
                    }
                }
                run.pending.write(out, 0, n);
            }
            buffer.order(order);
        } catch (Throwable e) {
            Log.e(TAG, "live feed", e);
        }
    }

    private static byte[] drain(Run run) {
        synchronized (audioLock) {
            if (run.pending.size() == 0) {
                return null;
            }
            byte[] b = run.pending.toByteArray();
            run.pending.reset();
            return b;
        }
    }

    // ---- one recording ----

    private static final class Run {
        final ByteArrayOutputStream pending = new ByteArrayOutputStream();
        final ByteArrayOutputStream kept = new ByteArrayOutputStream();
        final boolean[] cancelled = new boolean[1];
        volatile AlkuGramLocalAsr.LiveModel model;
        volatile AlkuGramLocalAsr.LiveModel switchTo;
        volatile boolean stop;
        volatile Utilities.Callback<String> onFinal;
        Thread thread;
    }

    private void work(Run run) {
        long session = 0;
        AlkuGramLocalAsr.LiveModel current = null;
        final StringBuilder committed = new StringBuilder();
        String partial = "";
        String shown = null;
        try {
            while (true) {
                if (run.stop && run.onFinal == null) {
                    break;
                }
                AlkuGramLocalAsr.LiveModel want = run.switchTo != null ? run.switchTo : run.model;
                if (want == null) {
                    if (run.onFinal != null) {
                        break;
                    }
                    Thread.sleep(50);
                    continue;
                }
                if (want != current) {
                    if (session != 0) {
                        DictationAsr.nativeSessionFree(session);
                        session = 0;
                    }
                    run.switchTo = null;
                    run.model = want;
                    current = want;
                    long handle = AlkuGramLocalAsr.liveLoad(want);
                    if (handle == 0) {
                        post(run, null, null, alkuL("Модель не подошла", "The model was rejected", "模型被拒绝", "رُفض النموذج"));
                        break;
                    }
                    String langArg = AlkuGramLocalAsr.liveLangArg(handle, want.lang);
                    session = DictationAsr.nativeSessionNew(handle, langArg, langArg.split(",")[0], AlkuGramLocalAsr.liveThreads(), false);
                    if (session == 0) {
                        post(run, null, null, alkuL("Не удалось запустить распознавание", "Couldn't start recognition", "无法开始识别", "تعذّر بدء التعرف"));
                        break;
                    }
                    committed.setLength(0);
                    partial = "";
                    shown = null;
                    byte[] before = run.kept.toByteArray();
                    if (before.length > 0) {
                        String[] ev = AlkuGramLocalAsr.liveEvents(DictationAsr.nativeSessionPush(session, before, 0, before.length), committed);
                        if (ev[0] != null) partial = ev[0];
                    }
                    post(run, null, null, null);
                }
                byte[] audio = drain(run);
                if (audio != null) {
                    if (run.kept.size() + audio.length <= MAX_KEPT_BYTES) {
                        run.kept.write(audio, 0, audio.length);
                    }
                    String[] ev = AlkuGramLocalAsr.liveEvents(DictationAsr.nativeSessionPush(session, audio, 0, audio.length), committed);
                    if (ev[0] != null) partial = ev[0];
                }
                if (run.onFinal != null && audio == null) {
                    AlkuGramLocalAsr.liveEvents(DictationAsr.nativeSessionFinish(session), committed);
                    String text = committed.toString().trim();
                    if (!partial.isEmpty() && !text.endsWith(partial.trim())) {
                        text = (text + " " + partial).trim();
                    }
                    final String finalText = text;
                    final Utilities.Callback<String> f = run.onFinal;
                    run.onFinal = null;
                    AndroidUtilities.runOnUIThread(() -> f.run(finalText));
                    break;
                }
                final String c = committed.toString().trim();
                final String key = c + "\u0000" + partial;
                if (!key.equals(shown)) {
                    shown = key;
                    post(run, c, partial.trim(), null);
                }
                if (audio == null) {
                    Thread.sleep(100);
                }
            }
        } catch (InterruptedException ignore) {
        } catch (Throwable e) {
            Log.e(TAG, "live dictation failed", e);
            post(run, null, null, alkuL("Ошибка распознавания", "Recognition error", "识别错误", "خطأ في التعرف"));
        } finally {
            if (session != 0) {
                DictationAsr.nativeSessionFree(session);
            }
            final Utilities.Callback<String> f = run.onFinal;
            if (f != null) {
                run.onFinal = null;
                AndroidUtilities.runOnUIThread(() -> f.run(null));
            }
        }
    }

    // ---- the panel ----

    public interface Delegate {
        /** Send this text instead of the voice message. */
        void sendLiveText(String text);
    }

    private final Context context;
    private final ViewGroup parent;
    private final View anchor;
    private final int account;
    private final Theme.ResourcesProvider rp;
    private final Delegate delegate;

    private LinearLayout panel;
    private TextView langView;
    private TextView sendView;
    private TextView textView;
    private Run run;
    private String committedText = "";
    private String partialText = "";
    private String status;
    private boolean sending;
    private ViewTreeObserver.OnPreDrawListener positioner;

    public AlkuGramLiveDictation(Context context, ViewGroup parent, View anchor, int account, Theme.ResourcesProvider rp, Delegate delegate) {
        this.context = context;
        this.parent = parent;
        this.anchor = anchor;
        this.account = account;
        this.rp = rp;
        this.delegate = delegate;
    }

    public boolean isRunning() {
        return run != null;
    }

    /** A voice recording started (or resumed): starts listening, if not already. */
    public void start() {
        if (run != null || !enabled()) {
            return;
        }
        final Run r = new Run();
        run = r;
        committedText = "";
        partialText = "";
        status = null;
        sending = false;
        synchronized (audioLock) {
            resampleCount = 0;
            resampleSum = 0;
        }
        activeRun = r;
        r.thread = new Thread(() -> work(r), "AlkuLiveDictation");
        r.thread.start();
        showPanel();
        setup(r, null);
    }

    private void setup(Run r, String lang) {
        AlkuGramLocalAsr.liveSetup(account, lang, r.cancelled, (model, s, failed) -> {
            if (run != r) {
                return;
            }
            if (model != null) {
                langView.setText("🌐 " + model.title + " ▴");
                if (r.model == null) {
                    r.model = model;
                } else {
                    r.switchTo = model;
                }
                status = null;
            } else {
                status = s;
                if (failed) {
                    Log.d(TAG, "live setup: " + s);
                }
            }
            updateText();
        });
    }

    /** The recording ended (sent, cancelled or deleted): stops listening and hides the panel. */
    public void stop() {
        final Run r = run;
        run = null;
        if (r != null) {
            r.cancelled[0] = true;
            r.stop = true;
            if (activeRun == r) {
                activeRun = null;
            }
            if (r.thread != null) {
                r.thread.interrupt();
            }
        }
        hidePanel();
    }

    private void post(Run r, String committed, String partial, String error) {
        AndroidUtilities.runOnUIThread(() -> {
            if (run != r) {
                return;
            }
            if (error != null) {
                status = error;
            } else if (committed != null) {
                committedText = committed;
                partialText = partial != null ? partial : "";
            } else {
                status = null;
            }
            updateText();
        });
    }

    private void sendAsText() {
        final Run r = run;
        if (r == null || sending) {
            return;
        }
        sending = true;
        activeRun = null;
        final String shownText = (committedText + " " + partialText).trim();
        r.onFinal = text -> {
            if (run != r) {
                return;
            }
            String t = !TextUtils.isEmpty(text) ? text : shownText;
            stop();
            if (!TextUtils.isEmpty(t)) {
                delegate.sendLiveText(t);
            }
        };
        if (r.thread != null && !r.thread.isAlive()) {
            r.onFinal.run(null);
        }
    }

    private void updateText() {
        if (panel == null) {
            return;
        }
        String all = (committedText + " " + partialText).trim();
        if (all.isEmpty()) {
            textView.setText(null);
            textView.setHint(status != null ? status : alkuL("Голосовой ввод…", "Voice input…", "语音输入…", "إدخال صوتي…"));
            sendView.setVisibility(View.GONE);
            return;
        }
        SpannableStringBuilder sb = new SpannableStringBuilder();
        sb.append(committedText);
        if (!partialText.isEmpty()) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            int start = sb.length();
            sb.append(partialText);
            sb.setSpan(new ForegroundColorSpan(Theme.getColor(Theme.key_chat_messagePanelSend, rp)), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        // only the end: the field stays a few lines tall
        final int max = 280;
        if (sb.length() > max) {
            int cut = sb.length() - max;
            int space = TextUtils.indexOf(sb, ' ', cut);
            sb.delete(0, space > 0 && space < cut + 40 ? space + 1 : cut);
            sb.insert(0, "…");
        }
        textView.setText(sb);
        sendView.setVisibility(View.VISIBLE);
    }

    private void showPanel() {
        if (panel == null) {
            panel = new LinearLayout(context);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setClickable(true);

            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            panel.addView(row, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 6));

            langView = chip(alkuL("🌐 Язык ▴", "🌐 Language ▴", "🌐 语言 ▴", "🌐 اللغة ▴"));
            langView.setOnClickListener(v -> {
                final Run r = run;
                if (r == null) {
                    return;
                }
                AlkuGramLocalAsr.pickLiveLanguage(context, rp, account, lang -> {
                    if (run == r) {
                        setup(r, lang);
                    }
                });
            });
            row.addView(langView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 34));

            sendView = chip(alkuL("💬 Отправить", "💬 Send", "💬 发送", "💬 إرسال"));
            sendView.setOnClickListener(v -> sendAsText());
            sendView.setVisibility(View.GONE);
            row.addView(sendView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 34, 8, 0, 0, 0));

            textView = new TextView(context);
            textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
            textView.setTextColor(Theme.getColor(Theme.key_chat_messagePanelText, rp));
            textView.setHintTextColor(Theme.getColor(Theme.key_chat_messagePanelHint, rp));
            textView.setMaxLines(5);
            textView.setPadding(dp(16), dp(12), dp(16), dp(12));
            textView.setBackground(Theme.createRoundRectDrawable(dp(22), Theme.getColor(Theme.key_chat_messagePanelBackground, rp)));
            textView.setElevation(dp(3));
            panel.addView(textView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 0));
        }
        if (panel.getParent() == null) {
            parent.addView(panel, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM | Gravity.LEFT, 8, 0, 64, 0));
        } else {
            panel.bringToFront();
        }
        if (positioner == null) {
            positioner = () -> {
                place();
                return true;
            };
            panel.getViewTreeObserver().addOnPreDrawListener(positioner);
        }
        panel.setAlpha(0f);
        panel.animate().alpha(1f).setDuration(180).start();
        updateText();
    }

    private final int[] tmp1 = new int[2], tmp2 = new int[2];

    /** Keeps the panel just above the input bar. */
    private void place() {
        if (panel == null || anchor == null) {
            return;
        }
        anchor.getLocationInWindow(tmp1);
        parent.getLocationInWindow(tmp2);
        float anchorTop = tmp1[1] - tmp2[1];
        float ty = anchorTop - parent.getHeight() - dp(6);
        if (Math.abs(panel.getTranslationY() - ty) > 0.5f) {
            panel.setTranslationY(ty);
        }
    }

    private void hidePanel() {
        if (panel == null || panel.getParent() == null) {
            return;
        }
        final LinearLayout p = panel;
        if (positioner != null) {
            p.getViewTreeObserver().removeOnPreDrawListener(positioner);
            positioner = null;
        }
        p.animate().alpha(0f).setDuration(150).withEndAction(() -> {
            if (run == null && p.getParent() != null) {
                ((ViewGroup) p.getParent()).removeView(p);
            }
        }).start();
    }

    private TextView chip(String text) {
        TextView t = new TextView(context);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        t.setTypeface(AndroidUtilities.bold());
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setTextColor(Theme.getColor(Theme.key_chat_messagePanelText, rp));
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setBackground(Theme.createRoundRectDrawable(dp(17), Theme.getColor(Theme.key_chat_messagePanelBackground, rp)));
        t.setElevation(dp(2));
        return t;
    }
}
