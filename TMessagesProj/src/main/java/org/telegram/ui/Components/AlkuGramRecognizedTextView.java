package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import org.telegram.messenger.AlkuGramLang;
import org.telegram.messenger.AlkuGramTextRecognizer;
import org.telegram.messenger.AndroidUtilities;

import java.util.ArrayList;

/**
 * AlkuGram (iOS 13.2): Live Text over a photo in the viewer. The photo dims except around the recognized words; a
 * word is selected by touching it and the selection grows word by word while the finger moves, as on iOS (a
 * contiguous run in reading order, one highlight per line). Knobs at both ends adjust it; the menu above it copies,
 * selects all, translates or shares. "Copy All" and "Done" sit at the bottom.
 */
@SuppressLint("ViewConstructor")
public class AlkuGramRecognizedTextView extends View {

    public interface Delegate {
        /** Where the whole photo is drawn now, in this view's coordinates. */
        RectF imageRect();

        void copy(String text);

        void translate(String text);

        void share(String text);

        void dismiss();
    }

    private static final int SELECTION_COLOR = 0x663E88F7;
    private static final int KNOB_COLOR = 0xff3E88F7;

    private final Delegate delegate;
    private ArrayList<AlkuGramTextRecognizer.Word> words;
    private String status;

    private final Paint dimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Each word is lit and outlined, so it shows on dark photos too. */
    private final Paint wordPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wordStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint clearPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selectionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint menuPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint separatorPaint = new Paint();
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint statusPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private int selectionStart = -1, selectionEnd = -1;
    private int anchor = -1;
    private static final int DRAG_NONE = 0, DRAG_SELECT = 1, DRAG_LEFT = 2, DRAG_RIGHT = 3, DRAG_EMPTY = 4;
    private int dragMode = DRAG_NONE;
    private boolean menuVisible;
    private int pressedMenuItem = -1;
    private int pressedPill = -1;

    private final ArrayList<String> menuTitles = new ArrayList<>();
    private final ArrayList<Runnable> menuActions = new ArrayList<>();
    private final ArrayList<RectF> menuItemRects = new ArrayList<>();
    private final RectF menuRect = new RectF();
    private final RectF copyAllPill = new RectF();
    private final RectF donePill = new RectF();

    private float appear;
    private float selectionAppear;
    private ValueAnimator selectionAnimator;

    private final RectF tmp = new RectF();

    public AlkuGramRecognizedTextView(Context context, Delegate delegate) {
        super(context);
        this.delegate = delegate;
        dimPaint.setColor(0x8c000000);
        wordPaint.setColor(0x24ffffff);
        wordStrokePaint.setStyle(Paint.Style.STROKE);
        wordStrokePaint.setStrokeWidth(dp(1));
        wordStrokePaint.setColor(0x73ffffff);
        clearPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        selectionPaint.setColor(SELECTION_COLOR);
        knobPaint.setColor(KNOB_COLOR);
        menuPaint.setColor(0xf22c2c2e);
        separatorPaint.setColor(0x33ffffff);
        textPaint.setColor(0xffffffff);
        textPaint.setTextSize(dp(14));
        textPaint.setTypeface(AndroidUtilities.bold());
        statusPaint.setColor(0xffffffff);
        statusPaint.setTextSize(dp(15));
        statusPaint.setTextAlign(Paint.Align.CENTER);
        statusPaint.setShadowLayer(dp(4), 0, 0, 0x99000000);

        final ValueAnimator animator = ValueAnimator.ofFloat(0, 1);
        animator.setDuration(220);
        animator.addUpdateListener(a -> {
            appear = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    /** "Recognizing…" and similar; null hides it. */
    public void setStatus(String status) {
        this.status = status;
        invalidate();
    }

    public void setWords(ArrayList<AlkuGramTextRecognizer.Word> words) {
        this.words = words;
        this.status = null;
        clearSelection();
        invalidate();
    }

    public boolean hasSelection() {
        return selectionStart >= 0 && selectionEnd >= selectionStart;
    }

    public void clearSelection() {
        selectionStart = selectionEnd = anchor = -1;
        menuVisible = false;
        invalidate();
    }

    // region geometry

    private RectF wordRect(int index, RectF out) {
        final RectF image = delegate.imageRect();
        final RectF r = words.get(index).rect;
        out.set(image.left + r.left * image.width(), image.top + r.top * image.height(), image.left + r.right * image.width(), image.top + r.bottom * image.height());
        return out;
    }

    private int nearestWord(float x, float y, float maxDistance) {
        if (words == null) return -1;
        int best = -1;
        float bestDistance = Float.MAX_VALUE;
        for (int i = 0; i < words.size(); i++) {
            wordRect(i, tmp);
            final float dx = Math.max(Math.max(tmp.left - x, 0), x - tmp.right);
            final float dy = Math.max(Math.max(tmp.top - y, 0), y - tmp.bottom);
            // vertical distance weighs more: a finger between two lines picks its own line's word
            final float distance = dx + dy * 3f;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return bestDistance <= maxDistance ? best : -1;
    }

    /** One highlight per line the selection touches, from its first selected word to its last one. */
    private ArrayList<RectF> selectionRects() {
        final ArrayList<RectF> result = new ArrayList<>();
        if (!hasSelection()) return result;
        RectF current = null;
        int currentLine = -1;
        for (int i = selectionStart; i <= selectionEnd; i++) {
            final RectF r = wordRect(i, new RectF());
            final int line = words.get(i).line;
            if (current == null || line != currentLine) {
                current = new RectF(r);
                currentLine = line;
                result.add(current);
            } else {
                current.union(r);
            }
        }
        for (RectF r : result) {
            r.inset(-dp(2), -dp(2));
        }
        return result;
    }

    private String selectedText(int from, int to) {
        final StringBuilder builder = new StringBuilder();
        int line = -1;
        for (int i = from; i <= to; i++) {
            final AlkuGramTextRecognizer.Word word = words.get(i);
            if (builder.length() > 0) {
                builder.append(word.line != line ? "\n" : " ");
            }
            builder.append(word.text);
            line = word.line;
        }
        return builder.toString();
    }

    private String selectedText() {
        return hasSelection() ? selectedText(selectionStart, selectionEnd) : "";
    }

    // endregion

    // region drawing

    @Override
    protected void onDraw(Canvas canvas) {
        final int width = getWidth(), height = getHeight();
        final boolean hasWords = words != null && !words.isEmpty();

        canvas.saveLayerAlpha(0, 0, width, height, (int) (255 * appear));
        canvas.drawRect(0, 0, width, height, dimPaint);
        if (hasWords) {
            for (int i = 0; i < words.size(); i++) {
                wordRect(i, tmp);
                tmp.inset(-dp(2), -dp(4));
                canvas.drawRoundRect(tmp, dp(3.5f), dp(3.5f), clearPaint);
                canvas.drawRoundRect(tmp, dp(3.5f), dp(3.5f), wordPaint);
                canvas.drawRoundRect(tmp, dp(3.5f), dp(3.5f), wordStrokePaint);
            }
        }
        canvas.restore();

        if (hasSelection()) {
            final ArrayList<RectF> rects = selectionRects();
            selectionPaint.setAlpha((int) (Color_alpha(SELECTION_COLOR) * selectionAppear));
            for (RectF r : rects) {
                canvas.drawRoundRect(r, dp(3), dp(3), selectionPaint);
            }
            if (!rects.isEmpty()) {
                drawKnob(canvas, rects.get(0), true);
                drawKnob(canvas, rects.get(rects.size() - 1), false);
            }
        }

        if (status != null) {
            canvas.drawText(status, width / 2f, height / 2f, statusPaint);
        }

        drawPills(canvas, hasWords);
        if (menuVisible && hasSelection()) {
            drawMenu(canvas);
        }
    }

    private static int Color_alpha(int color) {
        return color >>> 24;
    }

    private void drawKnob(Canvas canvas, RectF lineRect, boolean left) {
        final float scale = 0.5f + 0.5f * selectionAppear;
        final float radius = dp(6) * scale;
        final float x = left ? lineRect.left : lineRect.right;
        knobPaint.setStrokeWidth(dp(2));
        canvas.drawLine(x, lineRect.top, x, lineRect.bottom, knobPaint);
        canvas.drawCircle(x, left ? lineRect.top - radius : lineRect.bottom + radius, radius, knobPaint);
    }

    private void drawPills(Canvas canvas, boolean hasWords) {
        final float bottom = getHeight() - AndroidUtilities.navigationBarHeight - dp(24);
        final float pillHeight = dp(40);
        final String done = AlkuGramLang.alkuL("Готово", "Done", "完成", "تم");
        final float doneWidth = textPaint.measureText(done) + dp(32);
        donePill.set(getWidth() - dp(16) - doneWidth, bottom - pillHeight, getWidth() - dp(16), bottom);
        drawPill(canvas, donePill, done, pressedPill == 1, true);
        if (hasWords) {
            final String copyAll = AlkuGramLang.alkuL("Скопировать всё", "Copy All", "全部复制", "نسخ الكل");
            final float copyWidth = textPaint.measureText(copyAll) + dp(32);
            copyAllPill.set(dp(16), bottom - pillHeight, dp(16) + copyWidth, bottom);
            drawPill(canvas, copyAllPill, copyAll, pressedPill == 0, false);
        } else {
            copyAllPill.setEmpty();
        }
    }

    private void drawPill(Canvas canvas, RectF rect, String text, boolean pressed, boolean accent) {
        menuPaint.setColor(accent ? (pressed ? 0xff2f6fd0 : KNOB_COLOR) : (pressed ? 0xf2444446 : 0xf22c2c2e));
        menuPaint.setAlpha((int) (menuPaint.getAlpha() * appear));
        canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, menuPaint);
        final Paint.FontMetrics fm = textPaint.getFontMetrics();
        textPaint.setAlpha((int) (255 * appear));
        canvas.drawText(text, rect.centerX() - textPaint.measureText(text) / 2f, rect.centerY() - (fm.ascent + fm.descent) / 2f, textPaint);
        textPaint.setAlpha(255);
    }

    private void buildMenu() {
        menuTitles.clear();
        menuActions.clear();
        menuTitles.add(AlkuGramLang.alkuL("Копировать", "Copy", "复制", "نسخ"));
        menuActions.add(() -> {
            delegate.copy(selectedText());
            clearSelection();
        });
        if (!(selectionStart == 0 && selectionEnd == words.size() - 1)) {
            menuTitles.add(AlkuGramLang.alkuL("Выделить всё", "Select All", "全选", "تحديد الكل"));
            menuActions.add(() -> {
                selectionStart = 0;
                selectionEnd = words.size() - 1;
                buildMenu();
                invalidate();
            });
        }
        menuTitles.add(AlkuGramLang.alkuL("Перевести", "Translate", "翻译", "ترجمة"));
        menuActions.add(() -> {
            delegate.translate(selectedText());
            clearSelection();
        });
        menuTitles.add(AlkuGramLang.alkuL("Поделиться", "Share", "分享", "مشاركة"));
        menuActions.add(() -> {
            delegate.share(selectedText());
            clearSelection();
        });
        menuVisible = true;
    }

    private void drawMenu(Canvas canvas) {
        final ArrayList<RectF> rects = selectionRects();
        if (rects.isEmpty()) return;
        final RectF bounds = new RectF(rects.get(0));
        for (RectF r : rects) bounds.union(r);

        // the whole menu fits the screen: less padding first, then a smaller font
        final float height = dp(40), available = getWidth() - dp(16);
        final float baseTextSize = textPaint.getTextSize();
        final int count = menuTitles.size();
        float textWidth = 0;
        for (String title : menuTitles) textWidth += textPaint.measureText(title);
        final float itemPadding = Math.max(dp(6), Math.min(dp(14), (available - textWidth) / (2 * count)));
        if (textWidth + itemPadding * 2 * count > available) {
            textPaint.setTextSize(baseTextSize * (available - itemPadding * 2 * count) / textWidth);
        }
        float total = 0;
        for (String title : menuTitles) total += textPaint.measureText(title) + itemPadding * 2;
        float left = Math.max(dp(8), Math.min(getWidth() - dp(8) - total, bounds.centerX() - total / 2f));
        float top = bounds.top - dp(14) - height - dp(8);
        if (top < AndroidUtilities.statusBarHeight + dp(8)) {
            top = bounds.bottom + dp(14) + dp(8);
        }
        menuRect.set(left, top, left + total, top + height);
        menuPaint.setColor(0xf22c2c2e);
        canvas.drawRoundRect(menuRect, dp(10), dp(10), menuPaint);

        menuItemRects.clear();
        float x = left;
        final Paint.FontMetrics fm = textPaint.getFontMetrics();
        for (int i = 0; i < menuTitles.size(); i++) {
            final String title = menuTitles.get(i);
            final float w = textPaint.measureText(title) + itemPadding * 2;
            final RectF item = new RectF(x, top, x + w, top + height);
            menuItemRects.add(item);
            if (i == pressedMenuItem) {
                menuPaint.setColor(0x22ffffff);
                canvas.save();
                canvas.clipRect(item);
                canvas.drawRoundRect(menuRect, dp(10), dp(10), menuPaint);
                canvas.restore();
            }
            canvas.drawText(title, x + itemPadding, item.centerY() - (fm.ascent + fm.descent) / 2f, textPaint);
            if (i > 0) {
                canvas.drawRect(x, top + dp(8), x + Math.max(1, dp(0.5f)), top + height - dp(8), separatorPaint);
            }
            x += w;
        }
        textPaint.setTextSize(baseTextSize);
    }

    // endregion

    // region touches

    private int menuItemAt(float x, float y) {
        if (!menuVisible) return -1;
        for (int i = 0; i < menuItemRects.size(); i++) {
            if (menuItemRects.get(i).contains(x, y)) return i;
        }
        return -1;
    }

    private int knobAt(float x, float y) {
        if (!hasSelection()) return DRAG_NONE;
        final ArrayList<RectF> rects = selectionRects();
        if (rects.isEmpty()) return DRAG_NONE;
        final RectF first = rects.get(0), last = rects.get(rects.size() - 1);
        final float slop = dp(22);
        if (Math.abs(x - first.left) < slop && y > first.top - slop - dp(12) && y < first.bottom + slop) return DRAG_LEFT;
        if (Math.abs(x - last.right) < slop && y > last.top - slop && y < last.bottom + slop + dp(12)) return DRAG_RIGHT;
        return DRAG_NONE;
    }

    private void setSelection(int start, int end) {
        if (start == selectionStart && end == selectionEnd) return;
        final boolean appearing = !hasSelection();
        selectionStart = start;
        selectionEnd = end;
        try {
            performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE);
        } catch (Exception ignore) {
        }
        if (appearing) {
            if (selectionAnimator != null) selectionAnimator.cancel();
            selectionAnimator = ValueAnimator.ofFloat(0, 1);
            selectionAnimator.setDuration(200);
            selectionAnimator.addUpdateListener(a -> {
                selectionAppear = (float) a.getAnimatedValue();
                invalidate();
            });
            selectionAppear = 0;
            selectionAnimator.start();
        }
        invalidate();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        final float x = event.getX(), y = event.getY();
        final boolean hasWords = words != null && !words.isEmpty();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                pressedMenuItem = menuItemAt(x, y);
                if (pressedMenuItem >= 0) {
                    invalidate();
                    return true;
                }
                if (donePill.contains(x, y)) {
                    pressedPill = 1;
                } else if (hasWords && copyAllPill.contains(x, y)) {
                    pressedPill = 0;
                }
                if (pressedPill >= 0) {
                    invalidate();
                    return true;
                }
                if (!hasWords) {
                    dragMode = DRAG_EMPTY;
                    return true;
                }
                final int knob = knobAt(x, y);
                if (knob != DRAG_NONE) {
                    dragMode = knob;
                    menuVisible = false;
                    invalidate();
                    return true;
                }
                final int word = nearestWord(x, y, dp(16));
                if (word >= 0) {
                    dragMode = DRAG_SELECT;
                    anchor = word;
                    menuVisible = false;
                    setSelection(word, word);
                } else {
                    dragMode = DRAG_EMPTY;
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (pressedMenuItem >= 0 || pressedPill >= 0) {
                    return true;
                }
                if (dragMode == DRAG_SELECT || dragMode == DRAG_LEFT || dragMode == DRAG_RIGHT) {
                    // the finger covers the word under it: the left knob follows a point a little above the touch
                    final int word = nearestWord(x, dragMode == DRAG_LEFT ? y + dp(10) : dragMode == DRAG_RIGHT ? y - dp(10) : y, Float.MAX_VALUE);
                    if (word >= 0) {
                        if (dragMode == DRAG_SELECT) {
                            setSelection(Math.min(anchor, word), Math.max(anchor, word));
                        } else if (dragMode == DRAG_LEFT) {
                            setSelection(Math.min(word, selectionEnd), selectionEnd);
                        } else {
                            setSelection(selectionStart, Math.max(word, selectionStart));
                        }
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (pressedMenuItem >= 0) {
                    final int item = menuItemAt(x, y);
                    final int pressed = pressedMenuItem;
                    pressedMenuItem = -1;
                    if (item == pressed && item < menuActions.size()) {
                        menuActions.get(item).run();
                    }
                    invalidate();
                    return true;
                }
                if (pressedPill >= 0) {
                    final int pill = pressedPill;
                    pressedPill = -1;
                    if (pill == 1 && donePill.contains(x, y)) {
                        delegate.dismiss();
                    } else if (pill == 0 && copyAllPill.contains(x, y) && hasWords) {
                        delegate.copy(selectedText(0, words.size() - 1));
                        clearSelection();
                    }
                    invalidate();
                    return true;
                }
                if (dragMode == DRAG_EMPTY) {
                    if (hasSelection()) {
                        clearSelection();
                    }
                } else if (dragMode != DRAG_NONE && hasSelection()) {
                    buildMenu();
                    invalidate();
                }
                dragMode = DRAG_NONE;
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                pressedMenuItem = -1;
                pressedPill = -1;
                dragMode = DRAG_NONE;
                invalidate();
                return true;
        }
        return true;
    }

    // endregion
}
