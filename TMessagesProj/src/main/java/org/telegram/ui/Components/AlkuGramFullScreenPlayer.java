/*
 * AlkuGram for Android — the full-screen music player, as on iOS (OverlayAudioPlayerControllerNode.swift,
 * AlkuGramPlayerExtras.swift, AlkuGramPlayerEqualizerView.swift).
 *
 * In portrait the player is only this screen: the backdrop takes the cover's colour, the cover is large and rounded,
 * a row of buttons under it reaches the lyrics read from the file, the queue, the equalizer and the sleep timer, and
 * those panels are shown in place of the cover. The playback controls are AudioPlayerAlert's own, drawn on top of
 * this view without their panel. A downward swipe closes the player.
 */

package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AlkuGramEqualizer;
import org.telegram.messenger.AlkuGramLang;
import org.telegram.messenger.AlkuGramPlayerExtras;
import org.telegram.messenger.AlkuGramPluginMusic;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.audioinfo.AudioInfo;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.List;

@SuppressLint("ViewConstructor")
public class AlkuGramFullScreenPlayer extends FrameLayout {

    public interface Delegate {
        /** Height of the playback controls drawn over the bottom of this view. */
        int getControlsHeight();

        /** Closing the full-screen player closes the player (there is no sheet to fall back to in portrait). */
        void onCollapse();

        /** The downward swipe follows the finger; the whole player moves. */
        void onDragOffset(float offset);

        void onSleepPressed(View anchor);

        /** The "Services" chip: the plugins' music services (iOS chip). */
        default void onServicesPressed() {
        }
    }

    private final Theme.ResourcesProvider resourcesProvider;
    private final Delegate delegate;

    private final ImageView collapseButton;
    private final FrameLayout coverFrame;
    private final ImageView coverPlaceholder;
    private final BackupImageView coverView;
    private final LinearLayout chipsView;
    /** Scrolls the chips sideways when plugin buttons don't fit (iOS chips row). */
    private final HorizontalScrollView chipsScroll;
    private final ScrollView lyricsScroll;
    private final TextView lyricsText;
    private final FrameLayout queueView;
    private final TextView queueHeader;
    private final RecyclerListView queueList;
    private final QueueAdapter queueAdapter;
    private final EqualizerPanel equalizerView;

    private int baseColor;
    private Integer tintColor;
    private int shownColor;
    private ValueAnimator colorAnimator;

    private MessageObject currentMessage;

    // AlkuGram (iOS AlkuGramPlayerStyle): a plugin's look for the player; null keeps the player's own.
    private AlkuGramPluginMusic.PlayerStyle style;
    private final org.telegram.ui.AlkuGram.AlkuGramFlowDrawer flowDrawer = new org.telegram.ui.AlkuGram.AlkuGramFlowDrawer();
    private float flowClock, coverClock, coverPulse, coverFloat;
    private long lastFrameTime;
    private final Runnable styleListener = this::applyPluginStyle;
    private String lyrics;
    private int lyricsRequest;
    private boolean lyricsShown, queueShown, equalizerShown;
    private final ArrayList<MessageObject> queue = new ArrayList<>();

    private final Runnable sleepRefresh = new Runnable() {
        @Override
        public void run() {
            updateChips();
            if (AlkuGramPlayerExtras.SleepTimer.isActive() && isAttachedToWindow()) {
                AndroidUtilities.runOnUIThread(this, 15_000);
            }
        }
    };

    public AlkuGramFullScreenPlayer(Context context, Theme.ResourcesProvider resourcesProvider, Delegate delegate) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        this.delegate = delegate;
        setClickable(true);
        setWillNotDraw(false);

        collapseButton = new ImageView(context);
        collapseButton.setScaleType(ImageView.ScaleType.CENTER);
        collapseButton.setImageResource(R.drawable.ic_ab_back);
        collapseButton.setRotation(-90);
        collapseButton.setContentDescription(AlkuGramLang.alkuL("Свернуть", "Collapse", "收起", "طي"));
        collapseButton.setOnClickListener(v -> delegate.onCollapse());
        addView(collapseButton, new LayoutParams(dp(44), dp(44)));

        coverFrame = new FrameLayout(context) {
            private final android.graphics.Path clip = new android.graphics.Path();
            private final RectF rect = new RectF();

            @Override
            protected void dispatchDraw(Canvas canvas) {
                clip.rewind();
                rect.set(0, 0, getWidth(), getHeight());
                final float radius = coverRadius(getWidth());
                clip.addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW);
                canvas.save();
                canvas.clipPath(clip);
                super.dispatchDraw(canvas);
                canvas.restore();
            }
        };
        coverPlaceholder = new ImageView(context);
        coverPlaceholder.setScaleType(ImageView.ScaleType.CENTER);
        coverPlaceholder.setImageResource(R.drawable.msg_filled_data_music);
        coverPlaceholder.setScaleX(2.6f);
        coverPlaceholder.setScaleY(2.6f);
        coverFrame.addView(coverPlaceholder, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        coverView = new BackupImageView(context);
        coverView.setRoundRadius(dp(14));
        coverView.getImageReceiver().setDelegate(new ImageReceiver.ImageReceiverDelegate() {
            @Override
            public void didSetImage(ImageReceiver imageReceiver, boolean set, boolean thumb, boolean memCache) {
                if (set) {
                    onCoverBitmap(imageReceiver.getBitmap());
                }
            }
        });
        coverFrame.addView(coverView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        addView(coverFrame, new LayoutParams(dp(200), dp(200)));

        chipsView = new LinearLayout(context);
        chipsView.setOrientation(LinearLayout.HORIZONTAL);
        chipsView.setGravity(Gravity.CENTER);
        chipsScroll = new HorizontalScrollView(context);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        chipsScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        chipsScroll.addView(chipsView, new HorizontalScrollView.LayoutParams(LayoutParams.WRAP_CONTENT, dp(36)));
        addView(chipsScroll, new LayoutParams(LayoutParams.MATCH_PARENT, dp(36)));

        lyricsScroll = new ScrollView(context);
        lyricsScroll.setVerticalScrollBarEnabled(false);
        lyricsScroll.setVerticalFadingEdgeEnabled(true);
        lyricsScroll.setFadingEdgeLength(dp(28));
        lyricsText = new TextView(context);
        lyricsText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
        lyricsText.setTypeface(AndroidUtilities.bold());
        lyricsText.setLineSpacing(dp(6), 1.0f);
        lyricsText.setPadding(dp(4), dp(12), dp(4), dp(24));
        lyricsText.setOnClickListener(v -> setLyricsShown(false, true));
        lyricsScroll.addView(lyricsText, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        lyricsScroll.setVisibility(GONE);
        lyricsScroll.setAlpha(0);
        addView(lyricsScroll, new LayoutParams(dp(100), dp(100)));

        queueView = new FrameLayout(context);
        queueHeader = new TextView(context);
        queueHeader.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        queueHeader.setTypeface(AndroidUtilities.bold());
        queueView.addView(queueHeader, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 26, Gravity.TOP, 4, 4, 4, 0));
        queueList = new RecyclerListView(context, resourcesProvider);
        queueList.setLayoutManager(new LinearLayoutManager(context));
        queueList.setVerticalFadingEdgeEnabled(true);
        queueList.setFadingEdgeLength(dp(28));
        queueList.setVerticalScrollBarEnabled(false);
        queueList.setClipToPadding(false);
        queueList.setPadding(0, 0, 0, dp(24));
        queueList.setAdapter(queueAdapter = new QueueAdapter());
        queueList.setOnItemClickListener((view, position) -> {
            if (position < 0 || position >= queue.size()) {
                return;
            }
            final MessageObject message = queue.get(position);
            if (message == currentMessage) {
                return;
            }
            FileLoader.getInstance(message.currentAccount).loadFile(message.getDocument(), message, FileLoader.PRIORITY_NORMAL, 0);
            MediaController.getInstance().findMessageInPlaylistAndPlay(message);
        });
        queueView.addView(queueList, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.TOP, 0, 34, 0, 0));
        queueView.setVisibility(GONE);
        queueView.setAlpha(0);
        addView(queueView, new LayoutParams(dp(100), dp(100)));

        equalizerView = new EqualizerPanel(context);
        equalizerView.setVisibility(GONE);
        equalizerView.setAlpha(0);
        addView(equalizerView, new LayoutParams(dp(100), dp(100)));

        updateColors();
    }

    // region State

    public boolean hasPanelShown() {
        return lyricsShown || queueShown || equalizerShown;
    }

    public void hidePanels(boolean animated) {
        setLyricsShown(false, animated);
        setQueueShown(false, animated);
        setEqualizerShown(false, animated);
    }

    /** The playing track changed (or its data did): the cover, the lyrics and the queue follow it. */
    public void setTrack(MessageObject message) {
        if (message == null) {
            return;
        }
        final boolean changed = currentMessage == null || currentMessage.getId() != message.getId() || currentMessage.getDialogId() != message.getDialogId()
            || currentMessage.getDocument() != null && message.getDocument() != null && currentMessage.getDocument().id != message.getDocument().id;
        currentMessage = message;
        updateCover(message);
        if (changed) {
            lyrics = null;
            setLyricsShown(false, false);
            loadLyrics(message);
        }
        updateQueue();
        updateChips();
    }

    /** The playing file finished downloading: its lyrics can be read now. */
    public void onFileLoaded() {
        if (lyrics == null && currentMessage != null) {
            loadLyrics(currentMessage);
        }
    }

    /** The playlist was loaded or grew. */
    public void updateQueue() {
        queue.clear();
        final ArrayList<MessageObject> playlist = MediaController.getInstance().getPlaylist();
        if (playlist != null) {
            // The order the sheet lists them in.
            if (SharedConfig.playOrderReversed) {
                queue.addAll(playlist);
            } else {
                for (int i = playlist.size() - 1; i >= 0; i--) {
                    queue.add(playlist.get(i));
                }
            }
        }
        queueHeader.setText(queue.isEmpty() ? AlkuGramLang.alkuL("Очередь пуста", "Queue is empty", "队列为空", "الطابور فارغ")
            : AlkuGramLang.alkuL("Очередь · " + queue.size(), "Queue · " + queue.size(), "队列 · " + queue.size(), "قائمة الانتظار · " + queue.size()));
        queueAdapter.notifyDataSetChanged();
    }

    private void scrollQueueToCurrent() {
        final int index = queue.indexOf(currentMessage);
        if (index >= 0) {
            ((LinearLayoutManager) queueList.getLayoutManager()).scrollToPositionWithOffset(index, dp(58));
        }
    }

    private void loadLyrics(MessageObject message) {
        final int request = ++lyricsRequest;
        Utilities.globalQueue.postRunnable(() -> {
            final String text = AlkuGramPlayerExtras.readLyrics(message);
            AndroidUtilities.runOnUIThread(() -> {
                if (request != lyricsRequest) {
                    return;
                }
                lyrics = text;
                if (text != null) {
                    lyricsText.setText(text);
                    lyricsScroll.scrollTo(0, 0);
                }
                updateChips();
            });
        });
    }

    private void updateCover(MessageObject messageObject) {
        final AudioInfo audioInfo = MediaController.getInstance().getAudioInfo();
        if (audioInfo != null && audioInfo.getCover() != null) {
            coverView.setImageBitmap(audioInfo.getCover());
            onCoverBitmap(audioInfo.getCover());
            return;
        }
        final TLRPC.Document document = messageObject.getDocument();
        TLRPC.PhotoSize thumb = document != null ? FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 360) : null;
        if (!(thumb instanceof TLRPC.TL_photoSize) && !(thumb instanceof TLRPC.TL_photoSizeProgressive)) {
            thumb = null;
        }
        ImageLocation thumbLocation = thumb != null ? ImageLocation.getForDocument(thumb, document) : null;
        if (thumbLocation == null) {
            final String small = messageObject.getArtworkUrl(true);
            if (small != null) {
                thumbLocation = ImageLocation.getForPath(small);
            }
        }
        final String artworkUrl = messageObject.getArtworkUrl(false);
        if (!TextUtils.isEmpty(artworkUrl)) {
            coverView.setImage(ImageLocation.getForPath(artworkUrl), null, thumbLocation, null, null, 0, 1, messageObject);
        } else if (thumbLocation != null) {
            coverView.setImage(null, null, thumbLocation, null, null, 0, 1, messageObject);
        } else {
            coverView.setImageDrawable(null);
            onCoverBitmap(null);
        }
    }

    private void onCoverBitmap(Bitmap bitmap) {
        coverPlaceholder.setVisibility(bitmap == null ? VISIBLE : INVISIBLE);
        setTint(coverTint(bitmap));
    }

    /** The average colour of the cover, a little more saturated and no brighter than 55%. */
    private static Integer coverTint(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) {
            return null;
        }
        try {
            final Bitmap one = Bitmap.createScaledBitmap(bitmap.getConfig() == Bitmap.Config.HARDWARE ? bitmap.copy(Bitmap.Config.ARGB_8888, false) : bitmap, 1, 1, true);
            final int pixel = one.getPixel(0, 0);
            if (Color.alpha(pixel) < 13) {
                return null;
            }
            final float[] hsv = new float[3];
            Color.colorToHSV(pixel | 0xff000000, hsv);
            hsv[1] = Math.min(1f, hsv[1] * 1.2f);
            hsv[2] = Math.min(hsv[2], 0.55f);
            return Color.HSVToColor(hsv);
        } catch (Throwable e) {
            return null;
        }
    }

    private void setTint(Integer tint) {
        tintColor = tint;
        final int target = backdropColor();
        if (target == shownColor) {
            return;
        }
        if (colorAnimator != null) {
            colorAnimator.cancel();
        }
        final int from = shownColor;
        colorAnimator = ValueAnimator.ofFloat(0, 1);
        colorAnimator.addUpdateListener(a -> {
            shownColor = ColorUtils.blendARGB(from, target, (float) a.getAnimatedValue());
            setBackgroundColor(shownColor);
        });
        colorAnimator.setDuration(350);
        colorAnimator.start();
    }

    public void updateColors() {
        baseColor = Theme.getColor(Theme.key_dialogBackground, resourcesProvider);
        shownColor = backdropColor();
        setBackgroundColor(shownColor);
        final int text = textColor();
        collapseButton.setColorFilter(new PorterDuffColorFilter(text, PorterDuff.Mode.SRC_IN));
        collapseButton.setBackground(Theme.createSelectorDrawable(ColorUtils.setAlphaComponent(text, 30), Theme.RIPPLE_MASK_CIRCLE_20DP));
        final GradientDrawable coverBackground = new GradientDrawable();
        coverBackground.setCornerRadius(coverRadius(coverFrame.getWidth()));
        coverBackground.setColor(ColorUtils.setAlphaComponent(text, 26));
        coverFrame.setBackground(coverBackground);
        coverPlaceholder.setColorFilter(new PorterDuffColorFilter(ColorUtils.setAlphaComponent(text, 110), PorterDuff.Mode.SRC_IN));
        lyricsText.setTextColor(text);
        queueHeader.setTextColor(secondaryColor());
        equalizerView.updateColors();
        queueAdapter.notifyDataSetChanged();
        updateChips();
    }

    private int textColor() {
        if (style != null && style.textColor != null) {
            return style.textColor;
        }
        return Theme.getColor(Theme.key_player_actionBarTitle, resourcesProvider);
    }

    private int secondaryColor() {
        return ColorUtils.setAlphaComponent(textColor(), 150);
    }

    private int accentColor() {
        if (style != null && style.accent != null) {
            return style.accent;
        }
        return Theme.getColor(Theme.key_player_buttonActive, resourcesProvider);
    }

    // region Plugin style (iOS OverlayAudioPlayerControllerNode.alkuGramApplyPluginStyle)

    /** The backdrop colour: the cover's tint (the player's own look), the theme, or the plugin's colour. */
    private int backdropColor() {
        if (style == null) {
            return tintColor == null ? baseColor : ColorUtils.blendARGB(baseColor, tintColor, 0.55f);
        }
        switch (style.background) {
            case AlkuGramPluginMusic.PlayerStyle.BACKGROUND_THEME:
            case AlkuGramPluginMusic.PlayerStyle.BACKGROUND_FLOW:
                return baseColor;
            case AlkuGramPluginMusic.PlayerStyle.BACKGROUND_COLOR: {
                final int color = style.backgroundColor;
                final float alpha = (style.backgroundAlpha != null ? style.backgroundAlpha : 0.85f) * Color.alpha(color) / 255f;
                return ColorUtils.blendARGB(baseColor, color | 0xFF000000, alpha);
            }
            default:
                return tintColor == null ? baseColor : ColorUtils.blendARGB(baseColor, tintColor, style.backgroundAlpha != null ? style.backgroundAlpha : 0.55f);
        }
    }

    /** The large cover's corners: the plugin's radius (dp), or round while it spins like a record. */
    private float coverRadius(int side) {
        if (style != null && "spin".equals(style.coverAnimation) && side > 0) {
            return side / 2f;
        }
        return style != null && style.coverRadius != null ? dp(style.coverRadius) : dp(14);
    }

    /** The plugin style changed (or the player opened): recolour, re-round the cover, start or stop the motion. */
    public void applyPluginStyle() {
        style = AlkuGramPluginMusic.getInstance().getPlayerStyle();
        coverView.setRoundRadius((int) coverRadius(coverFrame.getWidth()));
        coverFrame.invalidate();
        updateColors();
        if (style == null || "none".equals(style.coverAnimation)) {
            coverFrame.setRotation(0);
            coverFrame.setScaleX(1f);
            coverFrame.setScaleY(1f);
            coverFrame.setTranslationY(0);
            coverClock = 0;
        }
        lastFrameTime = 0;
        invalidate();
    }

    private boolean isFlowShown() {
        return style != null && style.background == AlkuGramPluginMusic.PlayerStyle.BACKGROUND_FLOW;
    }

    private boolean hasCoverAnimation() {
        return style != null && !"none".equals(style.coverAnimation);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        final boolean flow = isFlowShown();
        final boolean coverMotion = hasCoverAnimation();
        if (!flow && !coverMotion) {
            return;
        }
        final long now = System.nanoTime();
        final float dt = lastFrameTime == 0 ? 0f : Math.min(0.05f, (now - lastFrameTime) / 1e9f);
        lastFrameTime = now;
        final boolean playing = !MediaController.getInstance().isMessagePaused() && MediaController.getInstance().getPlayingMessageObject() != null;
        if (flow) {
            flowClock += dt;
            int[] colors = style.gradient;
            if (colors.length == 0) {
                final ArrayList<Integer> list = new ArrayList<>();
                if (style.accent != null) list.add(style.accent);
                if (tintColor != null) list.add(tintColor);
                colors = new int[list.size() < 2 ? 0 : list.size()];
                for (int i = 0; i < colors.length; i++) colors[i] = list.get(i);
            }
            final float density = AndroidUtilities.density;
            canvas.save();
            canvas.scale(density, density);
            flowDrawer.draw(canvas, getWidth() / density, getHeight() / density, flowClock, colors, style.flowSpeed, style.backgroundAlpha != null ? style.backgroundAlpha : 0.9f);
            canvas.restore();
        }
        if (coverMotion) {
            updateCoverMotion(dt, playing);
        }
        postInvalidateOnAnimation();
    }

    /** Pulse and float run only while the music plays and ease back when it stops; a paused spin holds its angle. */
    private void updateCoverMotion(float dt, boolean playing) {
        final String kind = style.coverAnimation;
        if (playing) {
            coverClock += dt;
        }
        final float ease = Math.min(1f, dt * 6f);
        switch (kind) {
            case "pulse": {
                // 1 → 1.045 over 0.45 s and back, eased.
                final float target = playing ? 1f + 0.045f * (0.5f - 0.5f * (float) Math.cos(coverClock * Math.PI / 0.45f)) : 1f;
                coverPulse = playing ? target : coverPulse + (target - coverPulse) * ease;
                coverFrame.setScaleX(coverPulse);
                coverFrame.setScaleY(coverPulse);
                coverFrame.setTranslationY(0);
                coverFrame.setRotation(0);
                break;
            }
            case "float": {
                // −6 → 6 points over 2.4 s and back.
                final float target = playing ? -dp(6) * (float) Math.cos(coverClock * Math.PI / 2.4f) : 0f;
                coverFloat = playing ? target : coverFloat + (target - coverFloat) * ease;
                coverFrame.setTranslationY(coverFloat);
                coverFrame.setScaleX(1f);
                coverFrame.setScaleY(1f);
                coverFrame.setRotation(0);
                break;
            }
            case "spin":
                // A turn every 12 s.
                coverFrame.setRotation((coverClock / 12f % 1f) * 360f);
                coverFrame.setScaleX(1f);
                coverFrame.setScaleY(1f);
                coverFrame.setTranslationY(0);
                break;
        }
    }

    // endregion

    // endregion

    // region Panels

    private void setLyricsShown(boolean shown, boolean animated) {
        shown = shown && lyrics != null;
        if (shown == lyricsShown) {
            return;
        }
        lyricsShown = shown;
        if (shown) {
            setQueueShown(false, animated);
            setEqualizerShown(false, animated);
        }
        applyPanel(lyricsScroll, shown, animated);
        updateChips();
    }

    private void setQueueShown(boolean shown, boolean animated) {
        if (shown == queueShown) {
            return;
        }
        queueShown = shown;
        if (shown) {
            setLyricsShown(false, animated);
            setEqualizerShown(false, animated);
            updateQueue();
            scrollQueueToCurrent();
        }
        applyPanel(queueView, shown, animated);
        updateChips();
    }

    private void setEqualizerShown(boolean shown, boolean animated) {
        if (shown == equalizerShown) {
            return;
        }
        equalizerShown = shown;
        if (shown) {
            setLyricsShown(false, animated);
            setQueueShown(false, animated);
            equalizerView.updateState();
        }
        applyPanel(equalizerView, shown, animated);
        updateChips();
    }

    private void applyPanel(View panel, boolean shown, boolean animated) {
        final float coverAlpha = hasPanelShown() ? 0f : 1f;
        panel.animate().cancel();
        coverFrame.animate().cancel();
        if (shown) {
            panel.setVisibility(VISIBLE);
        }
        if (animated) {
            panel.animate().alpha(shown ? 1f : 0f).setDuration(250).withEndAction(() -> {
                if (!shown) {
                    panel.setVisibility(GONE);
                }
            }).start();
            coverFrame.animate().alpha(coverAlpha).scaleX(coverAlpha == 1f ? 1f : 0.94f).scaleY(coverAlpha == 1f ? 1f : 0.94f).setDuration(250).start();
        } else {
            panel.setAlpha(shown ? 1f : 0f);
            panel.setVisibility(shown ? VISIBLE : GONE);
            coverFrame.setAlpha(coverAlpha);
            coverFrame.setScaleX(coverAlpha == 1f ? 1f : 0.94f);
            coverFrame.setScaleY(coverAlpha == 1f ? 1f : 0.94f);
        }
    }

    // endregion

    // region Buttons under the cover

    private static final int CHIP_LYRICS = 0, CHIP_QUEUE = 1, CHIP_EQUALIZER = 2, CHIP_SLEEP = 3, CHIP_SERVICES = 4;
    /** Plugin buttons (iOS chips): CHIP_PLUGIN + their index. */
    private static final int CHIP_PLUGIN = 10;

    private void updateChips() {
        final String sleepText = AlkuGramPlayerExtras.SleepTimer.remainingText();
        final ArrayList<Object[]> chips = new ArrayList<>();
        if (lyrics != null) {
            chips.add(new Object[]{CHIP_LYRICS, R.drawable.msg_text_outlined, AlkuGramLang.alkuL("Текст", "Lyrics", "歌词", "كلمات الأغنية"), lyricsShown});
        }
        chips.add(new Object[]{CHIP_QUEUE, R.drawable.msg_list, AlkuGramLang.alkuL("Очередь", "Queue", "队列", "قائمة الانتظار"), queueShown});
        chips.add(new Object[]{CHIP_EQUALIZER, R.drawable.msg_photo_settings, AlkuGramLang.alkuL("Эквалайзер", "Equalizer", "均衡器", "المعادل"), equalizerShown || AlkuGramEqualizer.isEnabled()});
        chips.add(new Object[]{CHIP_SLEEP, R.drawable.msg_mute_period, sleepText != null ? sleepText : AlkuGramLang.alkuL("Таймер", "Sleep", "睡眠", "نوم"), sleepText != null});
        // AlkuGram (iOS player plugins): the plugins' music services and their buttons, after the player's own.
        final AlkuGramPluginMusic music = AlkuGramPluginMusic.getInstance();
        if (!music.getProviders().isEmpty()) {
            chips.add(new Object[]{CHIP_SERVICES, R.drawable.msg_search, AlkuGramLang.alkuL("Сервисы", "Services", "服务", "الخدمات"), false});
        }
        final ArrayList<AlkuGramPluginMusic.Button> pluginButtons = music.getButtons();
        for (int i = 0; i < Math.min(pluginButtons.size(), 100); i++) {
            final AlkuGramPluginMusic.Button button = pluginButtons.get(i);
            chips.add(new Object[]{CHIP_PLUGIN + i, button.icon != null && button.icon.contains("heart") ? R.drawable.msg_fave : R.drawable.msg_bot, button.title, false});
        }

        boolean same = chipsView.getChildCount() == chips.size();
        for (int i = 0; same && i < chips.size(); i++) {
            same = chipsView.getChildAt(i).getTag().equals(chips.get(i)[0]);
        }
        if (!same) {
            chipsView.removeAllViews();
            for (Object[] chip : chips) {
                final TextView button = new TextView(getContext());
                button.setTag(chip[0]);
                button.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
                button.setTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM));
                button.setSingleLine(true);
                button.setEllipsize(TextUtils.TruncateAt.END);
                button.setGravity(Gravity.CENTER_VERTICAL);
                button.setCompoundDrawablePadding(dp(5));
                button.setPadding(dp(10), 0, dp(12), 0);
                final int id = (Integer) chip[0];
                button.setOnClickListener(v -> onChipPressed(id, v));
                final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(30));
                lp.leftMargin = lp.rightMargin = dp(4);
                lp.weight = 0;
                chipsView.addView(button, lp);
            }
        }
        final int text = textColor();
        for (int i = 0; i < chips.size(); i++) {
            final Object[] chip = chips.get(i);
            final TextView button = (TextView) chipsView.getChildAt(i);
            button.setText((String) chip[2]);
            button.setTextColor(text);
            final Drawable icon = getContext().getResources().getDrawable((Integer) chip[1]).mutate();
            icon.setColorFilter(new PorterDuffColorFilter(text, PorterDuff.Mode.SRC_IN));
            icon.setBounds(0, 0, dp(18), dp(18));
            button.setCompoundDrawables(icon, null, null, null);
            final GradientDrawable background = new GradientDrawable();
            background.setCornerRadius(dp(15));
            background.setColor(ColorUtils.setAlphaComponent(text, (Boolean) chip[3] ? 61 : 26));
            button.setBackground(background);
        }
        AndroidUtilities.cancelRunOnUIThread(sleepRefresh);
        if (sleepText != null && isAttachedToWindow()) {
            AndroidUtilities.runOnUIThread(sleepRefresh, 15_000);
        }
    }

    private void onChipPressed(int chip, View view) {
        switch (chip) {
            case CHIP_LYRICS:
                setLyricsShown(!lyricsShown, true);
                break;
            case CHIP_QUEUE:
                setQueueShown(!queueShown, true);
                break;
            case CHIP_EQUALIZER:
                setEqualizerShown(!equalizerShown, true);
                break;
            case CHIP_SLEEP:
                delegate.onSleepPressed(view);
                break;
            case CHIP_SERVICES:
                delegate.onServicesPressed();
                break;
            default: {
                final ArrayList<AlkuGramPluginMusic.Button> buttons = AlkuGramPluginMusic.getInstance().getButtons();
                final int index = chip - CHIP_PLUGIN;
                if (index >= 0 && index < buttons.size()) {
                    AlkuGramPluginMusic.getInstance().buttonPressed(buttons.get(index));
                }
                break;
            }
        }
    }

    /** After the sleep timer was set or cancelled. */
    public void onSleepTimerChanged() {
        updateChips();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        AlkuGramPluginMusic.getInstance().addStyleListener(styleListener);
        applyPluginStyle();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        AlkuGramPluginMusic.getInstance().removeStyleListener(styleListener);
        AndroidUtilities.cancelRunOnUIThread(sleepRefresh);
    }

    // endregion

    // region Layout

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int width = MeasureSpec.getSize(widthMeasureSpec);
        final int height = MeasureSpec.getSize(heightMeasureSpec);
        final int topInset = AndroidUtilities.statusBarHeight;
        final int controlsHeight = delegate.getControlsHeight();
        final int artTop = topInset + dp(60);
        final int chipsY = height - controlsHeight - dp(36) - dp(12);
        final int artBottom = chipsY - dp(16);
        final int side = Math.max(dp(120), Math.min(width - dp(48), artBottom - artTop));
        final int band = Math.max(dp(80), artBottom - artTop);

        measureExactly(collapseButton, dp(44), dp(44));
        measureExactly(coverFrame, side, side);
        chipsView.setMinimumWidth(width - dp(32));
        measureExactly(chipsScroll, width - dp(32), dp(36));
        measureExactly(lyricsScroll, width - dp(40), band);
        measureExactly(queueView, width - dp(24), band + dp(8));
        measureExactly(equalizerView, width - dp(32), Math.max(dp(220), Math.min(dp(420), band)));
        setMeasuredDimension(width, height);
    }

    private static void measureExactly(View view, int width, int height) {
        view.measure(MeasureSpec.makeMeasureSpec(Math.max(0, width), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(Math.max(0, height), MeasureSpec.EXACTLY));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        final int width = right - left;
        final int height = bottom - top;
        final int topInset = AndroidUtilities.statusBarHeight;
        final int controlsHeight = delegate.getControlsHeight();
        final int artTop = topInset + dp(60);
        final int chipsY = height - controlsHeight - dp(36) - dp(12);
        final int artBottom = chipsY - dp(16);
        final int side = coverFrame.getMeasuredWidth();

        place(collapseButton, dp(12), topInset + dp(6));
        place(coverFrame, (width - side) / 2, artTop + Math.max(0, (artBottom - artTop - side) / 2));
        place(chipsScroll, dp(16), chipsY);
        coverView.setRoundRadius((int) coverRadius(side));
        // The plate behind the cover was rounded before the first layout (width 0); match the real size.
        if (coverFrame.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) coverFrame.getBackground()).setCornerRadius(coverRadius(side));
        }
        place(lyricsScroll, dp(20), artTop);
        place(queueView, dp(12), artTop - dp(8));
        place(equalizerView, dp(16), artTop);
    }

    private static void place(View view, int x, int y) {
        view.layout(x, y, x + view.getMeasuredWidth(), y + view.getMeasuredHeight());
    }

    // endregion

    // region Touches: tap on the backdrop and the downward swipe

    private float downX, downY;
    private boolean dragging, dragIgnored;
    private VelocityTracker velocityTracker;

    private boolean isInside(View view, float x, float y) {
        return view.getVisibility() == VISIBLE && x >= view.getLeft() && x <= view.getRight() && y >= view.getTop() && y <= view.getBottom();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                dragging = false;
                // Scrolling the lyrics, the queue or the equalizer must not drag the player down.
                dragIgnored = lyricsShown && isInside(lyricsScroll, downX, downY) || queueShown && isInside(queueView, downX, downY)
                    || equalizerShown && isInside(equalizerView, downX, downY);
                break;
            case MotionEvent.ACTION_MOVE:
                if (!dragIgnored && !dragging) {
                    final float dy = ev.getY() - downY;
                    final float dx = ev.getX() - downX;
                    if (dy > ViewConfiguration.get(getContext()).getScaledTouchSlop() && dy > Math.abs(dx) * 1.2f) {
                        dragging = true;
                        downY = ev.getY();
                        return true;
                    }
                }
                break;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (velocityTracker == null) {
            velocityTracker = VelocityTracker.obtain();
        }
        velocityTracker.addMovement(ev);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                dragging = false;
                return true;
            case MotionEvent.ACTION_MOVE: {
                final float dy = ev.getY() - downY;
                if (!dragging && dy > ViewConfiguration.get(getContext()).getScaledTouchSlop() && dy > Math.abs(ev.getX() - downX)) {
                    dragging = true;
                    downY = ev.getY();
                }
                if (dragging) {
                    delegate.onDragOffset(Math.max(0, ev.getY() - downY) * 0.6f);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (dragging) {
                    velocityTracker.computeCurrentVelocity(1000);
                    final float translation = Math.max(0, ev.getY() - downY);
                    final float velocity = velocityTracker.getYVelocity();
                    if (ev.getActionMasked() == MotionEvent.ACTION_UP && (translation > dp(120) || velocity > dp(800))) {
                        delegate.onCollapse();
                    } else {
                        final float from = translation * 0.6f;
                        final ValueAnimator back = ValueAnimator.ofFloat(from, 0);
                        back.addUpdateListener(a -> delegate.onDragOffset((float) a.getAnimatedValue()));
                        back.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
                        back.setDuration(300);
                        back.start();
                    }
                } else if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                    onBackdropTap(ev.getX(), ev.getY());
                }
                dragging = false;
                velocityTracker.recycle();
                velocityTracker = null;
                return true;
            }
        }
        return true;
    }

    /** A tap outside a panel goes back to the cover. */
    private void onBackdropTap(float x, float y) {
        if (queueShown && !isInside(queueView, x, y)) {
            setQueueShown(false, true);
        } else if (equalizerShown && !isInside(equalizerView, x, y)) {
            setEqualizerShown(false, true);
        } else if (lyricsShown) {
            setLyricsShown(false, true);
        }
    }

    // endregion

    // region Queue rows

    private class QueueAdapter extends RecyclerListView.SelectionAdapter {

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return true;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            final QueueRow row = new QueueRow(parent.getContext());
            row.setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, dp(58)));
            return new RecyclerListView.Holder(row);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            ((QueueRow) holder.itemView).set(queue.get(position));
        }

        @Override
        public int getItemCount() {
            return queue.size();
        }
    }

    private class QueueRow extends FrameLayout {
        private final BackupImageView art;
        private final ImageView artPlaceholder;
        private final TextView title, subtitle;
        private final ImageView playing;
        private final GradientDrawable highlight = new GradientDrawable();

        QueueRow(Context context) {
            super(context);
            highlight.setCornerRadius(dp(12));
            setBackground(highlight);
            artPlaceholder = new ImageView(context);
            artPlaceholder.setScaleType(ImageView.ScaleType.CENTER);
            artPlaceholder.setImageResource(R.drawable.msg_filled_data_music);
            addView(artPlaceholder, LayoutHelper.createFrame(44, 44, Gravity.LEFT | Gravity.CENTER_VERTICAL, 6, 0, 0, 0));
            art = new BackupImageView(context);
            art.setRoundRadius(dp(8));
            addView(art, LayoutHelper.createFrame(44, 44, Gravity.LEFT | Gravity.CENTER_VERTICAL, 6, 0, 0, 0));
            title = new TextView(context);
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            title.setTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM));
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            addView(title, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP, 62, 8, 40, 0));
            subtitle = new TextView(context);
            subtitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            subtitle.setSingleLine(true);
            subtitle.setEllipsize(TextUtils.TruncateAt.END);
            addView(subtitle, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP, 62, 30, 40, 0));
            playing = new ImageView(context);
            playing.setScaleType(ImageView.ScaleType.CENTER);
            playing.setImageResource(R.drawable.msg_filled_data_music);
            addView(playing, LayoutHelper.createFrame(28, 58, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 0, 0, 8, 0));
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(58), MeasureSpec.EXACTLY));
        }

        void set(MessageObject message) {
            final boolean current = currentMessage != null && message.getId() == currentMessage.getId() && message.getDialogId() == currentMessage.getDialogId();
            final int text = textColor();
            final String performer = message.getMusicAuthor();
            title.setText(message.getMusicTitle());
            subtitle.setText(performer);
            subtitle.setVisibility(TextUtils.isEmpty(performer) ? GONE : VISIBLE);
            ((LayoutParams) title.getLayoutParams()).topMargin = TextUtils.isEmpty(performer) ? dp(18) : dp(8);
            title.setTextColor(current ? accentColor() : text);
            subtitle.setTextColor(secondaryColor());
            playing.setVisibility(current ? VISIBLE : GONE);
            playing.setColorFilter(new PorterDuffColorFilter(accentColor(), PorterDuff.Mode.SRC_IN));
            highlight.setColor(current ? ColorUtils.setAlphaComponent(text, 20) : 0);
            final GradientDrawable artBackground = new GradientDrawable();
            artBackground.setCornerRadius(dp(8));
            artBackground.setColor(ColorUtils.setAlphaComponent(text, 26));
            artPlaceholder.setBackground(artBackground);
            artPlaceholder.setColorFilter(new PorterDuffColorFilter(ColorUtils.setAlphaComponent(text, 110), PorterDuff.Mode.SRC_IN));

            final TLRPC.Document document = message.getDocument();
            TLRPC.PhotoSize thumb = document != null ? FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 90) : null;
            if (!(thumb instanceof TLRPC.TL_photoSize) && !(thumb instanceof TLRPC.TL_photoSizeProgressive) && !(thumb instanceof TLRPC.TL_photoStrippedSize)) {
                thumb = null;
            }
            if (thumb != null) {
                art.setImage(ImageLocation.getForDocument(thumb, document), "44_44", null, null, null, 0, 1, message);
            } else {
                final String small = message.getArtworkUrl(true);
                if (small != null) {
                    art.setImage(ImageLocation.getForPath(small), "44_44", null, null, null, 0, 1, message);
                } else {
                    art.setImageDrawable(null);
                }
            }
            requestLayout();
        }
    }

    // endregion

    // region Equalizer panel

    /** The same settings as Settings ▸ AlkuGram ▸ Equalizer; changes reach the playing track at once. */
    private class EqualizerPanel extends FrameLayout {
        private final TextView titleView;
        private final Switch enabledSwitch;
        private final HorizontalScrollView presetsScroll;
        private final LinearLayout presetsRow;
        private final BandsView bandsView;

        EqualizerPanel(Context context) {
            super(context);
            titleView = new TextView(context);
            titleView.setText(AlkuGramLang.alkuL("Эквалайзер", "Equalizer", "均衡器", "المعادل"));
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
            titleView.setTypeface(AndroidUtilities.bold());
            addView(titleView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 36, Gravity.LEFT | Gravity.TOP, 8, 2, 60, 0));
            enabledSwitch = new Switch(context, resourcesProvider);
            enabledSwitch.setOnClickListener(v -> {
                AlkuGramEqualizer.setEnabled(!AlkuGramEqualizer.isEnabled());
                updateState();
                updateChips();
            });
            addView(enabledSwitch, LayoutHelper.createFrame(37, 36, Gravity.RIGHT | Gravity.TOP, 0, 2, 10, 0));

            presetsScroll = new HorizontalScrollView(context);
            presetsScroll.setHorizontalScrollBarEnabled(false);
            presetsScroll.setHorizontalFadingEdgeEnabled(true);
            presetsScroll.setFadingEdgeLength(dp(16));
            presetsRow = new LinearLayout(context);
            presetsRow.setOrientation(LinearLayout.HORIZONTAL);
            presetsRow.setPadding(dp(8), 0, dp(8), 0);
            for (AlkuGramEqualizer.Preset preset : AlkuGramEqualizer.PRESETS) {
                final TextView button = new TextView(context);
                button.setTag(preset.id);
                button.setText(preset.title());
                button.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
                button.setTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM));
                button.setGravity(Gravity.CENTER);
                button.setPadding(dp(12), 0, dp(12), 0);
                button.setOnClickListener(v -> {
                    AlkuGramEqualizer.applyPreset(preset);
                    if (!AlkuGramEqualizer.isEnabled()) {
                        AlkuGramEqualizer.setEnabled(true);
                    }
                    updateState();
                    updateChips();
                });
                final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(30));
                lp.rightMargin = dp(8);
                presetsRow.addView(button, lp);
            }
            presetsScroll.addView(presetsRow);
            addView(presetsScroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 30, Gravity.LEFT | Gravity.TOP, 0, 52, 0, 0));

            bandsView = new BandsView(context);
            addView(bandsView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.LEFT | Gravity.TOP, 0, 98, 0, 0));
        }

        void updateColors() {
            titleView.setTextColor(textColor());
            enabledSwitch.setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
            updateState();
        }

        void updateState() {
            final boolean enabled = AlkuGramEqualizer.isEnabled();
            if (enabledSwitch.isChecked() != enabled) {
                enabledSwitch.setChecked(enabled, isAttachedToWindow());
            }
            final String selected = AlkuGramEqualizer.getPresetId();
            final int text = textColor();
            for (int i = 0; i < presetsRow.getChildCount(); i++) {
                final TextView button = (TextView) presetsRow.getChildAt(i);
                final GradientDrawable background = new GradientDrawable();
                background.setCornerRadius(dp(15));
                background.setColor(ColorUtils.setAlphaComponent(text, button.getTag().equals(selected) ? 71 : 26));
                button.setBackground(background);
                button.setTextColor(text);
            }
            bandsView.invalidate();
        }
    }

    /** Ten vertical sliders, -12…+12 dB, in half-decibel steps. */
    private class BandsView extends View {
        private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int activeBand = -1;

        BandsView(Context context) {
            super(context);
            linePaint.setStrokeCap(Paint.Cap.ROUND);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(dp(11));
            textPaint.setTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM));
        }

        private float trackTop() {
            return dp(12);
        }

        private float trackBottom() {
            return getHeight() - dp(30);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final int count = AlkuGramEqualizer.FREQUENCIES.length;
            final float columnWidth = getWidth() / (float) count;
            final float top = trackTop(), bottom = trackBottom();
            if (bottom <= top) {
                return;
            }
            final float zeroY = (top + bottom) / 2f;
            final int text = textColor();
            final boolean enabled = AlkuGramEqualizer.isEnabled();
            final float[] gains = AlkuGramEqualizer.getGains();
            final float alpha = enabled ? 1f : 0.45f;

            linePaint.setStrokeWidth(dp(1));
            linePaint.setColor(ColorUtils.setAlphaComponent(text, 38));
            canvas.drawLine(dp(8), zeroY, getWidth() - dp(8), zeroY, linePaint);

            for (int i = 0; i < count; i++) {
                final float cx = columnWidth * (i + 0.5f);
                final float gain = i < gains.length ? gains[i] : 0;
                final float y = zeroY - (gain / AlkuGramEqualizer.MAX_GAIN) * (zeroY - top);
                linePaint.setStrokeWidth(dp(4));
                linePaint.setColor(ColorUtils.setAlphaComponent(text, (int) (51 * alpha)));
                canvas.drawLine(cx, top, cx, bottom, linePaint);
                linePaint.setColor(ColorUtils.setAlphaComponent(text, (int) (255 * alpha)));
                canvas.drawLine(cx, zeroY, cx, y, linePaint);
                knobPaint.setColor(Color.WHITE);
                knobPaint.setAlpha((int) (255 * (enabled ? 1f : 0.7f)));
                knobPaint.setShadowLayer(dp(2), 0, dp(1), 0x40000000);
                canvas.drawCircle(cx, y, activeBand == i ? dp(11) : dp(9), knobPaint);
                textPaint.setColor(ColorUtils.setAlphaComponent(text, 178));
                canvas.drawText(AlkuGramEqualizer.frequencyLabel(i), cx, getHeight() - dp(8), textPaint);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            final int count = AlkuGramEqualizer.FREQUENCIES.length;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    activeBand = Math.max(0, Math.min(count - 1, (int) (event.getX() / (getWidth() / (float) count))));
                    getParent().requestDisallowInterceptTouchEvent(true);
                    // fall through
                case MotionEvent.ACTION_MOVE:
                    if (activeBand >= 0) {
                        final float top = trackTop(), bottom = trackBottom();
                        final float zeroY = (top + bottom) / 2f;
                        float gain = (zeroY - event.getY()) / (zeroY - top) * AlkuGramEqualizer.MAX_GAIN;
                        gain = Math.max(AlkuGramEqualizer.MIN_GAIN, Math.min(AlkuGramEqualizer.MAX_GAIN, Math.round(gain * 2f) / 2f));
                        AlkuGramEqualizer.setGain(activeBand, gain);
                        if (!AlkuGramEqualizer.isEnabled()) {
                            AlkuGramEqualizer.setEnabled(true);
                            equalizerView.updateState();
                            updateChips();
                        } else {
                            equalizerView.updateState();
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    activeBand = -1;
                    invalidate();
                    return true;
            }
            return true;
        }
    }

    // endregion
}
