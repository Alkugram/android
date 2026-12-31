package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.EmojiData;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.R;
import org.telegram.messenger.utils.tlutils.TlUtils;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Stars.StarGiftPatterns;

import java.util.ArrayList;
import java.util.List;

/**
 * The QR code "constructor" of the share sheet: a color (backdrop) grid, up to six emoji for the background pattern
 * and the owner's collectible gifts, as in the official 13.1 QR sheet. The picked theme is reported to
 * {@link Listener} and saved by the screen with messages.setShareTheme.
 *
 * AlkuGram 13.1 beta port: restored from the official 13.1 beta APK (72309), zh.c1 (tabs 0..2, the backdrop grid of
 * six columns, the emoji limit of six, gifts for Premium users only) and zh.r (default custom emoji). Replace with
 * the official 13.1 source once it is published.
 */
public class QrThemeEditor extends FrameLayout {

    public static final int TAB_COLORS = 0, TAB_EMOJI = 1, TAB_GIFTS = 2;
    public static final int MAX_EMOJI = 6;

    /** Default custom emoji of the official emoji tab (zh.r.K). */
    private static final long[] DEFAULT_CUSTOM_EMOJI = {
        5449505950283078474L, 5420315771991497307L, 5373141891321699086L, 5373026167722876724L, 5435957248314579621L,
        5440354006335495210L, 5436040291507247633L, 5445284980978621387L, 5442983582882601962L, 5409008750893734809L,
        5371017798065592581L, 5472030678633684592L, 5467583879948803288L, 5471952986970267163L, 5415696465945173620L,
        5397915559037785261L, 5283020991981693429L, 5283051451889756068L, 5282816560128336499L, 5465449362807070392L,
        5470012829983580233L
    };

    public interface Listener {
        /** {@code option} is null for the default theme. */
        void onBackdropPicked(TLGen_ShareThemeBackdropOption option);
        void onEmojiChanged(ArrayList<String> emoji);
        void onGiftPicked(TL_stars.TL_starGiftUnique gift);
        boolean isPremium();
        /** {@code gifts}: the gifts tab, otherwise a custom emoji. */
        void onPremiumRequired(boolean gifts);
        void onEmojiLimit();
    }

    private final int currentAccount;
    private final Theme.ResourcesProvider resourcesProvider;
    private final Listener listener;

    private final LinearLayout tabsView;
    private final TextView[] tabs = new TextView[3];
    private final RecyclerListView listView;
    private final GridLayoutManager layoutManager;
    private final Adapter adapter;
    private final TextView emptyView;

    private int tab = TAB_COLORS;
    private int[] defaultColors = { 0xFF71B654, 0xFF2C9077, 0xFF9ABB3E, 0xFF68B55E };
    private final ArrayList<TLGen_ShareThemeBackdropOption> backdrops = new ArrayList<>();
    private final ArrayList<TL_stars.TL_starGiftUnique> gifts = new ArrayList<>();
    private boolean giftsLoaded;
    private final ArrayList<String> emojiItems = new ArrayList<>();

    private int selectedBackdropId = -1;
    private final ArrayList<String> selectedEmoji = new ArrayList<>();
    private long selectedGiftId;

    public QrThemeEditor(Context context, int currentAccount, Theme.ResourcesProvider resourcesProvider, Listener listener) {
        super(context);
        this.currentAccount = currentAccount;
        this.resourcesProvider = resourcesProvider;
        this.listener = listener;

        tabsView = new LinearLayout(context);
        tabsView.setOrientation(LinearLayout.HORIZONTAL);
        final int[] titles = { R.string.QrTabColors, R.string.QrTabEmoji, R.string.QrTabGifts };
        for (int i = 0; i < 3; i++) {
            final int index = i;
            final TextView textView = new TextView(context);
            textView.setGravity(Gravity.CENTER);
            textView.setSingleLine(true);
            textView.setEllipsize(TextUtils.TruncateAt.END);
            textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            textView.setTypeface(AndroidUtilities.bold());
            textView.setText(getString(titles[i]));
            textView.setOnClickListener(v -> setTab(index));
            tabs[i] = textView;
            tabsView.addView(textView, LayoutHelper.createLinear(0, 32, 1f, 0, 0, i < 2 ? 6 : 0, 0));
        }
        addView(tabsView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 32, Gravity.TOP, 14, 2, 14, 0));

        listView = new RecyclerListView(context, resourcesProvider);
        layoutManager = new GridLayoutManager(context, 6);
        listView.setLayoutManager(layoutManager);
        listView.setAdapter(adapter = new Adapter());
        listView.setItemAnimator(null);
        listView.setClipToPadding(false);
        listView.setPadding(dp(10), dp(4), dp(10), dp(4));
        listView.setVerticalScrollBarEnabled(false);
        listView.setSelectorDrawableColor(0);
        listView.setOnItemClickListener((view, position) -> onItemClick(position));
        addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.TOP, 0, 40, 0, 0));

        emptyView = new TextView(context);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        emptyView.setPadding(dp(24), 0, dp(24), 0);
        emptyView.setVisibility(View.GONE);
        addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.TOP, 0, 40, 0, 0));

        emojiItems.add(null); // "no emoji"
        for (long id : DEFAULT_CUSTOM_EMOJI) {
            emojiItems.add("c:" + id);
        }
        for (String[] page : EmojiData.data) {
            for (String emoji : page) {
                emojiItems.add(emoji);
            }
        }
        updateColors();
        updateTabs();
    }

    public void setDefaultColors(int[] colors) {
        if (colors != null && colors.length >= 4) {
            defaultColors = colors;
            if (tab == TAB_COLORS) adapter.notifyItemChanged(0);
        }
    }

    public void setBackdrops(List<TLGen_ShareThemeBackdropOption> options) {
        backdrops.clear();
        if (options != null) backdrops.addAll(options);
        if (tab == TAB_COLORS) {
            adapter.update();
            scrollToSelected();
        }
    }

    public void setGifts(List<TL_stars.TL_starGiftUnique> list, boolean loaded) {
        gifts.clear();
        if (list != null) gifts.addAll(list);
        giftsLoaded = loaded;
        if (tab == TAB_GIFTS) adapter.update();
    }

    /** {@code backdropId} -1 is the default theme; {@code giftId} != 0 selects a gift. */
    public void setSelection(int backdropId, List<String> emoji, long giftId) {
        selectedBackdropId = backdropId;
        selectedEmoji.clear();
        if (emoji != null) selectedEmoji.addAll(emoji);
        selectedGiftId = giftId;
        adapter.notifyDataSetChanged();
        scrollToSelected();
    }

    private void scrollToSelected() {
        int position = -1;
        if (tab == TAB_COLORS && selectedGiftId == 0) {
            position = 0;
            for (int i = 0; i < backdrops.size(); i++) {
                if (backdrops.get(i).backdrop_id == selectedBackdropId) position = i + 1;
            }
        } else if (tab == TAB_GIFTS) {
            for (int i = 0; i < gifts.size(); i++) {
                if (gifts.get(i).id == selectedGiftId) position = i;
            }
        }
        if (position > 0) {
            layoutManager.scrollToPositionWithOffset(position, dp(8));
        }
    }

    public void updateColors() {
        final int accent = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider);
        final int gray = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider);
        for (int i = 0; i < 3; i++) {
            final boolean selected = i == tab;
            tabs[i].setTextColor(selected ? accent : gray);
            tabs[i].setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(16), selected ? ColorUtils.setAlphaComponent(accent, 0x22) : 0, ColorUtils.setAlphaComponent(accent, 0x30)));
        }
        emptyView.setTextColor(gray);
        adapter.notifyDataSetChanged();
    }

    public int getTab() {
        return tab;
    }

    public void setTab(int newTab) {
        if (newTab == TAB_GIFTS && !listener.isPremium()) {
            listener.onPremiumRequired(true);
            return;
        }
        if (tab == newTab) return;
        tab = newTab;
        updateTabs();
        updateColors();
    }

    private void updateTabs() {
        layoutManager.setSpanCount(tab == TAB_COLORS ? 6 : tab == TAB_EMOJI ? 8 : 3);
        adapter.update();
        listView.scrollToPosition(0);
        scrollToSelected();
    }

    private void onItemClick(int position) {
        if (tab == TAB_COLORS) {
            if (position == 0) {
                selectedBackdropId = -1;
                selectedGiftId = 0;
                listener.onBackdropPicked(null);
            } else if (position - 1 < backdrops.size()) {
                final TLGen_ShareThemeBackdropOption option = backdrops.get(position - 1);
                selectedBackdropId = option.backdrop_id;
                selectedGiftId = 0;
                listener.onBackdropPicked(option);
            }
        } else if (tab == TAB_EMOJI) {
            if (position < 0 || position >= emojiItems.size()) return;
            final String emoji = emojiItems.get(position);
            if (emoji == null) {
                if (selectedEmoji.isEmpty()) return;
                selectedEmoji.clear();
            } else if (selectedEmoji.contains(emoji)) {
                selectedEmoji.remove(emoji);
            } else {
                if (emoji.startsWith("c:") && !listener.isPremium()) {
                    listener.onPremiumRequired(false);
                    return;
                }
                if (selectedEmoji.size() >= MAX_EMOJI) {
                    listener.onEmojiLimit();
                    return;
                }
                selectedEmoji.add(emoji);
            }
            selectedGiftId = 0;
            listener.onEmojiChanged(new ArrayList<>(selectedEmoji));
        } else if (position >= 0 && position < gifts.size()) {
            final TL_stars.TL_starGiftUnique gift = gifts.get(position);
            if (selectedGiftId == gift.id) {
                selectedGiftId = 0;
                listener.onGiftPicked(null);
            } else {
                selectedGiftId = gift.id;
                listener.onGiftPicked(gift);
            }
        }
        adapter.notifyDataSetChanged();
    }

    private class Adapter extends RecyclerListView.SelectionAdapter {

        @SuppressLint("NotifyDataSetChanged")
        void update() {
            if (tab == TAB_GIFTS && gifts.isEmpty()) {
                emptyView.setVisibility(View.VISIBLE);
                emptyView.setText(giftsLoaded ? getString(R.string.QrNoGiftsTitle) + "\n" + getString(R.string.QrNoGiftsInfo) : getString(R.string.QrLoadingGifts));
            } else if (tab == TAB_COLORS && backdrops.isEmpty()) {
                emptyView.setVisibility(View.GONE);
            } else {
                emptyView.setVisibility(View.GONE);
            }
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            if (tab == TAB_COLORS) return 1 + backdrops.size();
            if (tab == TAB_EMOJI) return emojiItems.size();
            return gifts.size();
        }

        @Override
        public int getItemViewType(int position) {
            return tab;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return true;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            final View view;
            if (viewType == TAB_COLORS) {
                view = new ColorCell(getContext());
            } else if (viewType == TAB_EMOJI) {
                view = new EmojiCell(getContext());
            } else {
                view = new GiftCell(getContext());
            }
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            final int accent = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider);
            if (holder.itemView instanceof ColorCell) {
                final ColorCell cell = (ColorCell) holder.itemView;
                if (position == 0) {
                    cell.set(defaultColors[0], defaultColors[1], selectedBackdropId == -1 && selectedGiftId == 0, accent);
                } else {
                    final TLGen_ShareThemeBackdropOption option = backdrops.get(position - 1);
                    cell.set(option.center_color | 0xFF000000, option.edge_color | 0xFF000000, selectedGiftId == 0 && option.backdrop_id == selectedBackdropId, accent);
                }
            } else if (holder.itemView instanceof EmojiCell) {
                final String emoji = emojiItems.get(position);
                ((EmojiCell) holder.itemView).set(emoji, emoji == null ? selectedEmoji.isEmpty() : selectedEmoji.contains(emoji), accent);
            } else if (holder.itemView instanceof GiftCell) {
                final TL_stars.TL_starGiftUnique gift = gifts.get(position);
                ((GiftCell) holder.itemView).set(gift, gift.id == selectedGiftId, accent);
            }
        }
    }

    /** A backdrop swatch: a radial gradient circle, ringed when selected. */
    private static class ColorCell extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int center, edge;
        private boolean selected;
        private final AnimatedFloat selectedProgress = new AnimatedFloat(this, 0, 320, CubicBezierInterpolator.EASE_OUT_QUINT);

        ColorCell(Context context) {
            super(context);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(dp(2));
        }

        void set(int center, int edge, boolean selected, int accent) {
            if (this.center != center || this.edge != edge) {
                this.center = center;
                this.edge = edge;
                paint.setShader(null);
            }
            if (this.selected != selected) {
                this.selected = selected;
            }
            ringPaint.setColor(accent);
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int width = MeasureSpec.getSize(widthMeasureSpec);
            setMeasuredDimension(width, Math.min(width, dp(56)));
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            paint.setShader(null);
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            final float cx = getWidth() / 2f, cy = getHeight() / 2f;
            final float radius = Math.min(cx, cy) - dp(4);
            if (paint.getShader() == null && radius > 0) {
                paint.setShader(new RadialGradient(cx, cy - radius * .3f, radius * 1.3f, center, edge, Shader.TileMode.CLAMP));
            }
            final float s = selectedProgress.set(selected);
            canvas.drawCircle(cx, cy, radius - dp(3.5f) * s, paint);
            if (s > 0) {
                ringPaint.setAlpha((int) (255 * s));
                canvas.drawCircle(cx, cy, radius - dp(1), ringPaint);
            }
        }
    }

    /** An emoji of the pattern picker; custom emoji are drawn with {@link AnimatedEmojiDrawable}. */
    private class EmojiCell extends View {
        private final Paint backgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Drawable drawable;
        private AnimatedEmojiDrawable animated;
        private String emoji;
        private boolean selected;
        private boolean attached;
        private final AnimatedFloat selectedProgress = new AnimatedFloat(this, 0, 320, CubicBezierInterpolator.EASE_OUT_QUINT);
        private final Drawable clearDrawable;

        EmojiCell(Context context) {
            super(context);
            clearDrawable = context.getResources().getDrawable(R.drawable.msg_block).mutate();
        }

        void set(String emoji, boolean selected, int accent) {
            this.selected = selected;
            backgroundPaint.setColor(ColorUtils.setAlphaComponent(accent, 0x30));
            clearDrawable.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon, resourcesProvider), PorterDuff.Mode.SRC_IN));
            if (!TextUtils.equals(this.emoji, emoji) || emoji != null && drawable == null) {
                this.emoji = emoji;
                if (animated != null) {
                    animated.removeView(this);
                    animated = null;
                }
                drawable = null;
                if (emoji != null && emoji.startsWith("c:")) {
                    try {
                        animated = AnimatedEmojiDrawable.make(currentAccount, AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW_STATIC, Long.parseLong(emoji.substring(2)));
                        drawable = animated;
                        if (attached) animated.addView(this);
                    } catch (NumberFormatException ignore) {}
                } else if (emoji != null) {
                    drawable = Emoji.getEmojiDrawable(emoji);
                }
            }
            invalidate();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            attached = true;
            if (animated != null) animated.addView(this);
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            attached = false;
            if (animated != null) animated.removeView(this);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int width = MeasureSpec.getSize(widthMeasureSpec);
            setMeasuredDimension(width, Math.min(width, dp(46)));
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            final float cx = getWidth() / 2f, cy = getHeight() / 2f;
            final float s = selectedProgress.set(selected);
            if (s > 0) {
                final float r = Math.min(cx, cy) - dp(2);
                AndroidUtilities.rectTmp.set(cx - r, cy - r, cx + r, cy + r);
                backgroundPaint.setAlpha((int) (0x30 * s));
                canvas.drawRoundRect(AndroidUtilities.rectTmp, dp(10), dp(10), backgroundPaint);
            }
            final Drawable d = emoji == null ? clearDrawable : drawable;
            if (d == null) return;
            final int size = emoji == null ? dp(24) : dp(30);
            final float scale = 1f - .12f * s;
            d.setBounds((int) (cx - size / 2f * scale), (int) (cy - size / 2f * scale), (int) (cx + size / 2f * scale), (int) (cy + size / 2f * scale));
            d.draw(canvas);
        }
    }

    /** A collectible gift: its backdrop, pattern and model. */
    private class GiftCell extends FrameLayout {
        private final BackupImageView imageView;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private TL_stars.TL_starGiftUnique gift;
        private AnimatedEmojiDrawable pattern;
        private boolean selected;
        private boolean attached;
        private int center, edge, patternColor;
        private final AnimatedFloat selectedProgress = new AnimatedFloat(this, 0, 320, CubicBezierInterpolator.EASE_OUT_QUINT);

        GiftCell(Context context) {
            super(context);
            setWillNotDraw(false);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(dp(2));
            imageView = new BackupImageView(context);
            addView(imageView, LayoutHelper.createFrame(56, 56, Gravity.CENTER));
        }

        void set(TL_stars.TL_starGiftUnique gift, boolean selected, int accent) {
            this.selected = selected;
            ringPaint.setColor(accent);
            if (this.gift != gift) {
                this.gift = gift;
                final TLGen_StarGiftAttribute_starGiftAttributeBackdrop backdrop = findBackdrop(gift);
                center = backdrop != null ? backdrop.center_color | 0xFF000000 : 0xFF808080;
                edge = backdrop != null ? backdrop.edge_color | 0xFF000000 : 0xFF606060;
                patternColor = backdrop != null ? backdrop.pattern_color | 0xFF000000 : 0xFF404040;
                paint.setShader(null);
                if (pattern != null) {
                    pattern.removeView(this);
                    pattern = null;
                }
                final TLRPC.Document patternDocument = TlUtils.getGiftDocumentPattern(gift);
                if (patternDocument != null) {
                    pattern = AnimatedEmojiDrawable.make(currentAccount, AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW_STATIC, patternDocument);
                    pattern.setColorFilter(new PorterDuffColorFilter(patternColor | 0xFF000000, PorterDuff.Mode.SRC_IN));
                    if (attached) pattern.addView(this);
                }
                final TLRPC.Document document = TlUtils.getGiftDocument(gift);
                if (document != null) {
                    imageView.setImage(ImageLocation.getForDocument(document), "56_56", null, null, gift);
                } else {
                    imageView.clearImage();
                }
            }
            invalidate();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            attached = true;
            if (pattern != null) pattern.addView(this);
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            attached = false;
            if (pattern != null) pattern.removeView(this);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int width = MeasureSpec.getSize(widthMeasureSpec);
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(Math.min(dp(96), width), MeasureSpec.EXACTLY));
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            final float s = selectedProgress.set(selected);
            final float inset = dp(4) + dp(3) * s;
            final RectF rect = AndroidUtilities.rectTmp;
            rect.set(inset, inset, getWidth() - inset, getHeight() - inset);
            if (paint.getShader() == null) {
                paint.setShader(new RadialGradient(getWidth() / 2f, getHeight() / 2f, Math.max(getWidth(), getHeight()) * .6f, center, edge, Shader.TileMode.CLAMP));
            }
            canvas.drawRoundRect(rect, dp(12), dp(12), paint);
            if (pattern != null) {
                canvas.save();
                canvas.clipRect(rect);
                canvas.translate(getWidth() / 2f, getHeight() / 2f);
                StarGiftPatterns.drawPattern(canvas, StarGiftPatterns.TYPE_GIFT, pattern, getWidth(), getHeight(), 1f, .6f);
                canvas.restore();
            }
            if (s > 0) {
                ringPaint.setAlpha((int) (255 * s));
                rect.set(dp(2), dp(2), getWidth() - dp(2), getHeight() - dp(2));
                canvas.drawRoundRect(rect, dp(14), dp(14), ringPaint);
            }
        }
    }

    public static TLGen_StarGiftAttribute_starGiftAttributeBackdrop findBackdrop(TL_stars.TL_starGiftUnique gift) {
        if (gift == null || gift.attributes == null) return null;
        for (TLGen_StarGiftAttribute a : gift.attributes) {
            if (a instanceof TLGen_StarGiftAttribute_starGiftAttributeBackdrop) return (TLGen_StarGiftAttribute_starGiftAttributeBackdrop) a;
        }
        return null;
    }

    /**
     * The share theme background: a radial gradient of the backdrop and a staggered pattern of the picked emoji
     * (or the gift pattern), tinted with the pattern color.
     */
    public static class Background {

        private final View parent;
        private final int currentAccount;
        private final Paint gradientPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private int center, edge, patternColor;
        private boolean gradient = true;
        // emoji keep their own colors as in the official sheet (only text-colored ones are white), the gift
        // pattern is tinted with the pattern color
        private boolean tint;
        private static final PorterDuffColorFilter WHITE = new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        private int shaderW, shaderH;
        private float shaderCy;
        private final ArrayList<Drawable> drawables = new ArrayList<>();
        private AnimatedEmojiDrawable model;
        private final ArrayList<Bitmap> bitmaps = new ArrayList<>();
        private boolean attached;

        public Background(View parent, int currentAccount) {
            this.parent = parent;
            this.currentAccount = currentAccount;
        }

        /** {@code gradient} false draws only the pattern (over the default background). */
        public void setColors(int center, int edge, int patternColor, boolean gradient) {
            if (this.center != center || this.edge != edge) {
                shaderW = 0;
            }
            this.gradient = gradient;
            this.center = center;
            this.edge = edge;
            this.patternColor = patternColor;
            updateTint();
            parent.invalidate();
        }

        /** Emoji keys as in {@link QrThemeEditor}: "c:&lt;document id&gt;" or the emoji itself. */
        public void setEmoji(List<String> emoji) {
            clearDrawables();
            tint = false;
            if (emoji != null) {
                for (String e : emoji) {
                    if (e.startsWith("c:")) {
                        try {
                            addAnimated(AnimatedEmojiDrawable.make(currentAccount, AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW_STATIC, Long.parseLong(e.substring(2))));
                        } catch (NumberFormatException ignore) {}
                    } else {
                        final Drawable d = Emoji.getEmojiDrawable(e);
                        if (d != null) {
                            drawables.add(d);
                            bitmaps.add(null);
                        }
                    }
                }
            }
            parent.invalidate();
        }

        /** A collectible gift: its pattern and, as in the official sheet, copies of its model around the QR code. */
        public void setGift(TL_stars.TL_starGiftUnique gift) {
            setPattern(gift != null ? TlUtils.getGiftDocumentPattern(gift) : null);
            final TLRPC.Document document = gift != null ? TlUtils.getGiftDocument(gift) : null;
            if (document != null) {
                model = AnimatedEmojiDrawable.make(currentAccount, AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW_STATIC, document);
                if (attached) model.addView(parent);
            }
        }

        public void setPattern(TLRPC.Document document) {
            clearDrawables();
            tint = true;
            if (document != null) {
                addAnimated(AnimatedEmojiDrawable.make(currentAccount, AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW_STATIC, document));
            }
            updateTint();
            parent.invalidate();
        }

        private void updateTint() {
            if (!tint) return;
            for (Drawable d : drawables) {
                d.setColorFilter(new PorterDuffColorFilter(patternColor | 0xFF000000, PorterDuff.Mode.SRC_IN));
            }
        }

        private void addAnimated(AnimatedEmojiDrawable d) {
            if (attached) d.addView(parent);
            drawables.add(d);
            bitmaps.add(null);
        }

        private void clearDrawables() {
            if (model != null) {
                model.removeView(parent);
                model = null;
            }
            for (Drawable d : drawables) {
                if (d instanceof AnimatedEmojiDrawable) ((AnimatedEmojiDrawable) d).removeView(parent);
            }
            drawables.clear();
            for (Bitmap b : bitmaps) {
                if (b != null) b.recycle();
            }
            bitmaps.clear();
        }

        public void onAttached() {
            attached = true;
            if (model != null) model.addView(parent);
            for (Drawable d : drawables) {
                if (d instanceof AnimatedEmojiDrawable) ((AnimatedEmojiDrawable) d).addView(parent);
            }
        }

        public void onDetached() {
            attached = false;
            if (model != null) model.removeView(parent);
            for (Drawable d : drawables) {
                if (d instanceof AnimatedEmojiDrawable) ((AnimatedEmojiDrawable) d).removeView(parent);
            }
        }

        /** {@code cy}: the vertical center of the gradient (the QR code). */
        public void draw(Canvas canvas, int w, int h, float cy, float alpha) {
            if (w <= 0 || h <= 0 || alpha <= 0) return;
            if (shaderW != w || shaderH != h || shaderCy != cy || gradientPaint.getShader() == null) {
                shaderW = w;
                shaderH = h;
                shaderCy = cy;
                gradientPaint.setShader(new RadialGradient(w / 2f, cy, Math.max(w, h) * .7f, center, edge, Shader.TileMode.CLAMP));
            }
            if (gradient) {
                gradientPaint.setAlpha((int) (255 * alpha));
                canvas.drawRect(0, 0, w, h, gradientPaint);
            }
            if (drawables.isEmpty() && model == null) return;

            final float step = dp(74);
            final int size = dp(32);
            final int rows = (int) Math.ceil(h / step) + 2;
            final int cols = (int) Math.ceil(w / step) + 2;
            final float offsetY = (cy % step) - step;
            boolean pending = false;
            for (int row = 0; row < rows; row++) {
                final float y = offsetY + row * step;
                final float shift = (row % 2) * step / 2f;
                for (int col = 0; col < cols; col++) {
                    final float x = col * step - step / 2f + shift + (w % step) / 2f;
                    if (model != null && Math.floorMod(col * 3 + row * 5, 7) == 0) {
                        final int modelSize = dp(50);
                        canvas.save();
                        canvas.rotate(Math.floorMod(col * 37 + row * 53, 31) - 15, x, y);
                        model.setBounds((int) (x - modelSize / 2f), (int) (y - modelSize / 2f), (int) (x + modelSize / 2f), (int) (y + modelSize / 2f));
                        model.setAlpha((int) (255 * alpha));
                        model.draw(canvas);
                        canvas.restore();
                        continue;
                    }
                    if (drawables.isEmpty()) continue;
                    final int index = Math.floorMod(col + row * 2, drawables.size());
                    // fade the pattern towards the center, where the QR code is
                    final float dist = (float) Math.hypot(x - w / 2f, y - cy) / (Math.max(w, h) * .5f);
                    final float a = alpha * (.25f + .45f * Math.min(1f, dist));
                    pending |= drawItem(canvas, index, x, y, size, a);
                }
            }
            if (pending) parent.postInvalidateDelayed(150);
        }

        private boolean drawItem(Canvas canvas, int index, float x, float y, int size, float alpha) {
            final Drawable d = drawables.get(index);
            if (d instanceof AnimatedEmojiDrawable) {
                if (!tint) {
                    final TLRPC.Document document = ((AnimatedEmojiDrawable) d).getDocument();
                    d.setColorFilter(document != null && org.telegram.messenger.MessageObject.isTextColorEmoji(document) ? WHITE : null);
                }
                d.setBounds((int) (x - size / 2f), (int) (y - size / 2f), (int) (x + size / 2f), (int) (y + size / 2f));
                d.setAlpha((int) ((tint ? Color.alpha(patternColor) : 255) * alpha));
                d.draw(canvas);
                return false;
            }
            Bitmap bitmap = bitmaps.get(index);
            if (bitmap == null) {
                if (d instanceof Emoji.EmojiDrawable && !((Emoji.EmojiDrawable) d).isLoaded()) {
                    ((Emoji.EmojiDrawable) d).preload();
                    return true;
                }
                final int bs = dp(36);
                bitmap = Bitmap.createBitmap(bs, bs, Bitmap.Config.ARGB_8888);
                final Canvas c = new Canvas(bitmap);
                d.setBounds(0, 0, bs, bs);
                d.setAlpha(255);
                d.draw(c);
                bitmaps.set(index, bitmap);
            }
            AndroidUtilities.rectTmp.set(x - size / 2f, y - size / 2f, x + size / 2f, y + size / 2f);
            bitmapPaint.setAlpha((int) (255 * alpha));
            canvas.drawBitmap(bitmap, null, AndroidUtilities.rectTmp, bitmapPaint);
            return false;
        }

        /** Module colors of the QR code for a backdrop: dark enough to scan on the white card. */
        public static int[] qrColors(int center, int edge) {
            final int a = scannable(center), b = scannable(edge);
            return new int[] { a, b, ColorUtils.blendARGB(a, b, .5f), a };
        }

        private static int scannable(int color) {
            final double luminance = ColorUtils.calculateLuminance(color);
            if (luminance > .3) {
                return ColorUtils.blendARGB(color, Color.BLACK, (float) Math.min(.75, (luminance - .3) * 1.6 + .2));
            }
            return color;
        }
    }
}
