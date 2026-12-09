/*
 * AlkuGram for Android — a long job (mass block, answering join requests) that runs on its own, independent of the
 * screen that started it (iOS AlkuGramBulkTask). Progress "N из M" with a Cancel button is shown as a toast in the app
 * and as a line of the background notification; the app is kept awake meanwhile (AlkuGramBackground).
 */

package org.telegram.messenger;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.util.ArrayList;
import java.util.List;

public class AlkuGramBulkTask {

    public interface Step {
        /** Performs step {@code index} and calls {@code done} on the main thread when it is finished. */
        void run(int index, Runnable done);
    }

    public interface DoneText {
        String text(int done);
    }

    /** A job with its own progress (chat export, restore — iOS 13.2): it reports through {@link Progress}. */
    public interface ProgressJob {
        void run(Progress progress);
    }

    /** The handle a {@link ProgressJob} reports through; any thread. */
    public static final class Progress {
        private final AlkuGramBulkTask task;

        private Progress(AlkuGramBulkTask task) {
            this.task = task;
        }

        public boolean isCancelled() {
            return task.cancelled;
        }

        public void update(float fraction, String text) {
            AndroidUtilities.runOnUIThread(() -> {
                if (task.finished) return;
                task.progressLabel = Math.round(Math.max(0, Math.min(1, fraction)) * 100) + "% · " + text;
                task.updateProgress();
            });
        }

        /** Ends the job; {@code buttonText} and {@code action} leave a button on the result (Share, Open). */
        public void finish(String text, String buttonText, Runnable action) {
            AndroidUtilities.runOnUIThread(() -> {
                if (task.finished) return;
                task.finish();
                task.showResult(text, buttonText, action);
            });
        }

        public void fail(String text) {
            AndroidUtilities.runOnUIThread(() -> {
                if (task.finished) return;
                task.finish();
                final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
                if (fragment != null) {
                    BulletinFactory.of(fragment).createErrorBulletin(task.title + ": " + text).show();
                }
            });
        }
    }

    /** Runs a job that reports its own progress, with a Cancel button. Main thread. */
    public static void runProgress(String title, String initialText, ProgressJob job) {
        final AlkuGramBulkTask[] holder = new AlkuGramBulkTask[1];
        holder[0] = new AlkuGramBulkTask(title, 1, 0, (index, done) -> job.run(new Progress(holder[0])), done -> "", false, null);
        holder[0].progressLabel = initialText;
        start(holder[0]);
    }

    private static final ArrayList<AlkuGramBulkTask> running = new ArrayList<>();

    private final String title;
    private final int count;
    private final long pauseMs;
    private final Step step;
    private final DoneText doneText;
    private final boolean single;
    private final String singleText;
    private int done;
    private String progressLabel;
    private volatile boolean cancelled;
    private boolean finished;
    private Bulletin bulletin;
    private Bulletin.LottieLayout layout;

    private AlkuGramBulkTask(String title, int count, long pauseMs, Step step, DoneText doneText, boolean single, String singleText) {
        this.title = title;
        this.count = count;
        this.pauseMs = pauseMs;
        this.step = step;
        this.doneText = doneText;
        this.single = single;
        this.singleText = singleText;
    }

    public static int runningCount() {
        return running.size();
    }

    /** Lines for the background notification. Main thread. */
    public static List<String> progressLines() {
        final ArrayList<String> lines = new ArrayList<>();
        for (AlkuGramBulkTask task : running) {
            lines.add(task.title + ": " + task.progressText());
        }
        return lines;
    }

    /** Runs {@code step(i)} for i in 0..<count one after another, with {@code pauseMs} between steps. Main thread. */
    public static void run(String title, int count, long pauseMs, Step step, DoneText doneText) {
        start(new AlkuGramBulkTask(title, count, pauseMs, step, doneText, false, null));
    }

    /** One request that does the whole job on the server: an indeterminate progress and the result. */
    public static void runSingle(String title, String text, Step step, String doneText) {
        start(new AlkuGramBulkTask(title, 1, 0, step, done -> doneText, true, text));
    }

    private static void start(AlkuGramBulkTask task) {
        running.add(task);
        task.showProgress();
        AlkuGramBackground.update();
        task.next(0);
    }

    private String progressText() {
        if (progressLabel != null) return progressLabel;
        return single ? singleText : alkuL(done + " из " + count, done + " of " + count, done + " / " + count, done + " من " + count);
    }

    private void next(int index) {
        if (cancelled || finished) {
            return;
        }
        if (index >= count) {
            finish();
            showResult(doneText.text(done));
            return;
        }
        step.run(index, () -> {
            if (cancelled || finished) {
                return;
            }
            done = index + 1;
            updateProgress();
            if (pauseMs > 0 && index + 1 < count) {
                AndroidUtilities.runOnUIThread(() -> next(index + 1), pauseMs);
            } else {
                next(index + 1);
            }
        });
    }

    private void cancel() {
        if (cancelled || finished) {
            return;
        }
        cancelled = true;
        finish();
        showResult(alkuL("Остановлено: выполнено " + done, "Stopped: " + done + " done", "已停止：完成 " + done, "توقف: أُنجز " + done));
    }

    private void finish() {
        if (finished) {
            return;
        }
        finished = true;
        running.remove(this);
        if (bulletin != null) {
            bulletin.hide();
            bulletin = null;
        }
        AlkuGramBackground.update();
    }

    private void showProgress() {
        final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        layout = new Bulletin.LottieLayout(fragment.getParentActivity(), fragment.getResourceProvider());
        layout.setAnimation(R.raw.timer_3, 36, 36);
        layout.textView.setText(title + " · " + progressText());
        layout.textView.setSingleLine(false);
        layout.textView.setMaxLines(2);
        if (!single) {
            layout.setButton(new Bulletin.UndoButton(fragment.getParentActivity(), true, fragment.getResourceProvider())
                .setText(alkuL("Отмена", "Cancel", "取消", "إلغاء"))
                .setUndoAction(this::cancel));
        }
        progressFragment = fragment;
        bulletin = Bulletin.make(fragment, layout, -1);
        bulletin.show();
    }

    /** AlkuGram (iOS 13.2): the screen the progress was shown on; on another screen the progress moves with the user. */
    private BaseFragment progressFragment;

    private void updateProgress() {
        final BaseFragment current = LaunchActivity.getSafeLastFragment();
        if (current != null && current != progressFragment && !cancelled) {
            if (bulletin != null) {
                bulletin.hide(false, 0);
            }
            bulletin = null;
            showProgress();
            return;
        }
        if (layout != null && bulletin != null && bulletin.isShowing()) {
            layout.textView.setText(title + " · " + progressText());
        }
        AlkuGramBackground.update();
    }

    private void showResult(String text) {
        showResult(text, null, null);
    }

    private void showResult(String text, String buttonText, Runnable action) {
        final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (fragment == null) {
            return;
        }
        if (buttonText != null && action != null && fragment.getParentActivity() != null) {
            final Bulletin.TwoLineLottieLayout layout = new Bulletin.TwoLineLottieLayout(fragment.getParentActivity(), fragment.getResourceProvider());
            layout.setAnimation(R.raw.done, 36, 36);
            layout.titleTextView.setText(title);
            layout.subtitleTextView.setText(text);
            layout.setButton(new Bulletin.UndoButton(fragment.getParentActivity(), true, fragment.getResourceProvider()).setText(buttonText).setUndoAction(action));
            Bulletin.make(fragment, layout, 15000).show();
            return;
        }
        BulletinFactory.of(fragment).createSimpleBulletin(R.raw.done, title, text).show();
    }
}
