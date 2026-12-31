package org.telegram.ui.Wallet;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AlkuGramLang;
import org.telegram.messenger.AlkuGramQueues;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_wallet;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ScaleStateListAnimator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AlkuGram: picks the wallet card's look — Telegram's card, an AlkuGram design or a MyTonWallet card NFT the
 * wallet holds — with a live, tilting preview of the real card (iOS {@code AlkuGramCardAppearanceScreen}).
 * MyTonWallet cards come from Telegram's NFT list and from tonapi.io (Telegram's list often leaves them out).
 * The "GRAM coins on the card" switch takes effect at once: it is a preference of this device, not part of the look.
 */
public class AlkuGramCardAppearanceActivity extends BaseFragment {

    private static final class Candidate {
        final String address;
        final String name;
        final LinkedHashMap<String, String> attributes;
        final AlkuGramCardSkin skin;

        Candidate(String address, String name, LinkedHashMap<String, String> attributes) {
            this.address = address;
            this.name = name;
            this.attributes = attributes;
            this.skin = AlkuGramCardSkin.mtwCard(address, name, AlkuGramCardSkinStore.cardType(attributes), AlkuGramCardSkinStore.hasDarkText(attributes));
        }
    }

    private final ArrayList<Candidate> candidates = new ArrayList<>();
    private final HashSet<String> candidateAddresses = new HashSet<>();
    private final HashMap<String, Bitmap> arts = new HashMap<>();
    private final HashSet<String> paintingArts = new HashSet<>();
    private final ArrayList<TileView> tiles = new ArrayList<>();
    private final ArrayList<TextView> sectionTitles = new ArrayList<>();

    private AlkuGramCardSkin selected;
    private Bitmap selectedArt;

    private FrameLayout rootView;
    private WalletCardComponent cardView;
    private TextCheckCell coinsCell;
    private TileGrid mtwGrid;
    private TextView emptyMtwLabel;
    private TextView applyButton;

    public AlkuGramCardAppearanceActivity(int account) {
        setCurrentAccount(account);
    }

    @Override
    public boolean onFragmentCreate() {
        final AlkuGramCardSkinStore store = AlkuGramCardSkinStore.getInstance();
        selected = store.getCurrent();
        selectedArt = store.getCachedNftArt();
        if (selected.kind == AlkuGramCardSkin.Kind.MTW_CARD && selectedArt == null) {
            store.loadNftArt(art -> {
                if (art != null && selected.kind == AlkuGramCardSkin.Kind.MTW_CARD && selectedArt == null && sameAddress(selected.nftAddress, store.getCurrent().nftAddress)) {
                    selectedArt = art;
                    updateSelection();
                }
            });
        }
        collectTelegramCandidates();
        GramWallet.getInstance(currentAccount).getCollectibles().subscribe(collectiblesListener);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        GramWallet.getInstance(currentAccount).getCollectibles().unsubscribe(collectiblesListener);
        super.onFragmentDestroy();
    }

    /** Telegram's NFT list may arrive (or grow) while the picker is open. */
    private final Runnable collectiblesListener = () -> {
        if (collectTelegramCandidates() && mtwGrid != null) {
            rebuildMtwTiles();
            updateSelection();
        }
    };

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(AlkuGramLang.alkuL("Оформление", "Appearance", "外观", "المظهر"));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        tiles.clear();
        sectionTitles.clear();
        rootView = new FrameLayout(context);

        final ScrollView scrollView = new ScrollView(context);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.setClipChildren(false);
        rootView.addView(scrollView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.TOP, 0, 0, 0, 52 + 16 + 12));

        final LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        scrollView.addView(content, new FrameLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        // Live preview: the real card (the card view pads its face by 12, so 4 + 12 = 16 from the edges).
        cardView = new WalletCardComponent(context);
        cardView.update(GramWallet.getInstance(currentAccount));
        cardView.listen(currentAccount, GramWallet.getInstance(currentAccount));
        content.addView(cardView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4, 4, 4, 0));

        // iOS: a rounded row under the card; the switch takes effect at once.
        coinsCell = new TextCheckCell(context, resourceProvider);
        coinsCell.setTextAndCheck(AlkuGramLang.alkuL("Монеты GRAM на карточке", "GRAM coins on the card", "卡片上的 GRAM 硬币", "عملات GRAM على البطاقة"), AlkuGramGramCoinsView.isSettingEnabled(), false);
        coinsCell.setBackground(Theme.createRoundRectDrawable(dp(12), Theme.getColor(Theme.key_windowBackgroundWhite, resourceProvider)));
        coinsCell.setOnClickListener(v -> {
            final boolean value = AlkuGramConfig.toggle(AlkuGramConfig.KEY_WALLET_GRAM_COINS);
            coinsCell.setChecked(value);
        });
        content.addView(coinsCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52, 16, 8, 16, 0));

        // Telegram.
        addSectionTitle(context, content, "Telegram", 16);
        final TileGrid standardGrid = new TileGrid(context);
        standardGrid.addView(createTile(context, AlkuGramCardSkin.STANDARD, "Telegram", true));
        content.addView(standardGrid, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16, 0, 16, 0));

        // AlkuGram designs (the last one is the unavailable "soon" placeholder).
        addSectionTitle(context, content, "AlkuGram", 24);
        final TileGrid designGrid = new TileGrid(context);
        for (AlkuGramCardDesign design : AlkuGramCardDesign.all()) {
            final TileView tile = createTile(context, AlkuGramCardSkin.design(design.id), design.getTitle(), design.isAvailable);
            tile.design = design;
            designGrid.addView(tile);
        }
        content.addView(designGrid, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16, 0, 16, 0));

        // MyTonWallet cards the wallet holds.
        addSectionTitle(context, content, "MyTonWallet", 24);
        mtwGrid = new TileGrid(context);
        content.addView(mtwGrid, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16, 0, 16, 0));
        emptyMtwLabel = new TextView(context);
        emptyMtwLabel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        emptyMtwLabel.setText(AlkuGramLang.alkuL(
            "На кошельке нет карточек MyTonWallet. Купленная карточка появится здесь автоматически.",
            "This wallet holds no MyTonWallet cards. A card you buy will appear here automatically.",
            "这个钱包里没有 MyTonWallet 卡片。购买后会自动出现在这里。",
            "لا توجد بطاقات MyTonWallet في هذه المحفظة. البطاقة التي تشتريها ستظهر هنا تلقائيًا."));
        content.addView(emptyMtwLabel, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, 0, 20, 0));
        content.addView(new View(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 24));
        rebuildMtwTiles();

        applyButton = new TextView(context);
        applyButton.setText(AlkuGramLang.alkuL("Применить", "Apply", "应用", "تطبيق"));
        applyButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        applyButton.setTypeface(AndroidUtilities.bold());
        applyButton.setGravity(Gravity.CENTER);
        ScaleStateListAnimator.apply(applyButton, .02f, 1.2f);
        applyButton.setOnClickListener(v -> apply());
        rootView.addView(applyButton, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 52, Gravity.BOTTOM, 16, 0, 16, 16));

        loadTonapiCandidates();
        updateSelection();
        return fragmentView = rootView;
    }

    private void addSectionTitle(Context context, LinearLayout content, String title, int topMargin) {
        final TextView label = new TextView(context);
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        label.setSingleLine(true);
        label.setText(title.toUpperCase(Locale.ROOT));
        content.addView(label, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 18, 20, topMargin + (sectionTitles.isEmpty() ? 12 : 0), 20, 8));
        sectionTitles.add(label);
    }

    private TileView createTile(Context context, AlkuGramCardSkin skin, String title, boolean enabled) {
        final TileView tile = new TileView(context, skin, title, enabled);
        tile.setOnClickListener(v -> {
            if (!tile.enabled) {
                return;
            }
            selected = tile.skin;
            selectedArt = tile.skin.kind == AlkuGramCardSkin.Kind.MTW_CARD ? arts.get(tile.skin.nftAddress) : null;
            tile.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            updateSelection();
        });
        tiles.add(tile);
        return tile;
    }

    // region candidates

    private boolean collectTelegramCandidates() {
        boolean changed = false;
        final ArrayList<TL_wallet.nftItem> items = GramWallet.getInstance(currentAccount).getCollectibles().collectibles;
        for (int i = 0; i < items.size(); i++) {
            final TL_wallet.nftItem nft = items.get(i);
            if (nft.gift != null || !AlkuGramWalletNft.isMtwCard(nft.collection_address, null)) {
                continue;
            }
            final LinkedHashMap<String, String> attributes = new LinkedHashMap<>();
            for (int j = 0; j < nft.attributes.size(); j++) {
                final TLGen_wallet_NftAttribute attribute = nft.attributes.get(j);
                if (attribute.trait_type != null && attribute.value != null) {
                    attributes.put(attribute.trait_type, attribute.value);
                }
            }
            changed |= addCandidate(nft.address, nft.name == null ? "MyTonWallet" : nft.name, attributes);
        }
        return changed;
    }

    private void loadTonapiCandidates() {
        final String address = GramWallet.getInstance(currentAccount).getAddress();
        if (TextUtils.isEmpty(address)) {
            return;
        }
        final List<AlkuGramWalletNft.Nft> cached = AlkuGramWalletNft.cachedNfts(address);
        if (cached != null) {
            addTonapiCandidates(cached);
        }
        AlkuGramWalletNft.loadNfts(address, false, this::addTonapiCandidates);
    }

    private void addTonapiCandidates(List<AlkuGramWalletNft.Nft> nfts) {
        if (isFinished) {
            return;
        }
        boolean changed = false;
        for (int i = 0; i < nfts.size(); i++) {
            final AlkuGramWalletNft.Nft nft = nfts.get(i);
            if (AlkuGramWalletNft.isMtwCard(nft.collectionAddress, nft.collectionName)) {
                changed |= addCandidate(nft.address, nft.name, nft.attributes);
            }
        }
        // The cached list is delivered synchronously from createView, before fragmentView is set: key the
        // rebuild on the grid, or the candidates added from the cache are never shown (the following fresh
        // delivery adds nothing new and so does not rebuild either).
        if (changed && mtwGrid != null) {
            rebuildMtwTiles();
            updateSelection();
        }
    }

    private boolean addCandidate(String address, String name, LinkedHashMap<String, String> attributes) {
        if (!candidateAddresses.add(AlkuGramWalletNft.raw(address))) {
            return false;
        }
        candidates.add(new Candidate(address, name, attributes));
        return true;
    }

    private Candidate candidateFor(AlkuGramCardSkin skin) {
        if (skin.kind != AlkuGramCardSkin.Kind.MTW_CARD) {
            return null;
        }
        for (Candidate candidate : candidates) {
            if (sameAddress(candidate.address, skin.nftAddress)) {
                return candidate;
            }
        }
        return null;
    }

    private void rebuildMtwTiles() {
        for (int i = 0; i < mtwGrid.getChildCount(); i++) {
            tiles.remove((TileView) mtwGrid.getChildAt(i));
        }
        mtwGrid.removeAllViews();
        for (Candidate candidate : candidates) {
            final TileView tile = createTile(mtwGrid.getContext(), candidate.skin, candidate.name, true);
            tile.art = arts.get(candidate.address);
            mtwGrid.addView(tile);
            paintArt(candidate);
        }
        mtwGrid.setVisibility(candidates.isEmpty() ? View.GONE : View.VISIBLE);
        emptyMtwLabel.setVisibility(candidates.isEmpty() ? View.VISIBLE : View.GONE);
    }

    /** Paints a MyTonWallet card face from its traits off the UI thread. */
    private void paintArt(Candidate candidate) {
        if (arts.containsKey(candidate.address) || !paintingArts.add(candidate.address)) {
            return;
        }
        AlkuGramQueues.io.postRunnable(() -> {
            Bitmap art = null;
            try {
                art = AlkuGramMtwCardArtwork.image(ApplicationLoader.applicationContext, candidate.attributes, candidate.skin.cardType);
            } catch (Throwable e) {
                FileLog.e(e);
            }
            final Bitmap result = art;
            AndroidUtilities.runOnUIThread(() -> {
                paintingArts.remove(candidate.address);
                if (result == null) {
                    return;
                }
                arts.put(candidate.address, result);
                for (TileView tile : tiles) {
                    if (tile.skin.kind == AlkuGramCardSkin.Kind.MTW_CARD && sameAddress(tile.skin.nftAddress, candidate.address)) {
                        tile.art = result;
                        tile.invalidate();
                    }
                }
                if (isSelected(candidate.skin)) {
                    selectedArt = result;
                    updateSelection();
                }
            });
        });
    }

    // endregion

    private static boolean sameAddress(String a, String b) {
        return TextUtils.equals(a, b) || a != null && b != null && TextUtils.equals(AlkuGramWalletNft.raw(a), AlkuGramWalletNft.raw(b));
    }

    private boolean isSelected(AlkuGramCardSkin skin) {
        if (skin.kind == AlkuGramCardSkin.Kind.MTW_CARD && selected.kind == AlkuGramCardSkin.Kind.MTW_CARD) {
            return sameAddress(skin.nftAddress, selected.nftAddress);
        }
        return skin.equals(selected);
    }

    private void updateSelection() {
        if (cardView == null) {
            return;
        }
        if (selected.kind == AlkuGramCardSkin.Kind.MTW_CARD && selectedArt == null) {
            final Candidate candidate = candidateFor(selected);
            if (candidate != null) {
                selectedArt = arts.get(candidate.address);
            }
        }
        // A MyTonWallet card shows once its face is painted; until then the preview keeps the previous look.
        if (selected.kind != AlkuGramCardSkin.Kind.MTW_CARD || selectedArt != null) {
            cardView.setAlkuSkinOverride(selected, selectedArt);
        }
        applyPalette();
    }

    private void applyPalette() {
        final boolean dark = Theme.isCurrentThemeDark();
        final AlkuGramCardPalette palette = selected.palette(selectedArt, dark);
        final int base = Theme.getColor(Theme.key_windowBackgroundGray, resourceProvider);
        final int background = palette.applies ? ColorUtils.blendARGB(base, palette.wash, 0.78f) : base;
        // The theme's text where it reads on the (possibly washed) background, otherwise dark or light text:
        // a dark card washes the light theme's background dark, under its near-black title and back arrow.
        final int themeText = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourceProvider);
        final int titleColor = AlkuGramCardPalette.readableText(themeText, background);
        final int secondary = AlkuGramCardPalette.readableSecondaryText(themeText, Theme.getColor(Theme.key_windowBackgroundWhiteGrayText4, resourceProvider), background);
        final int selection = palette.applies ? palette.accentOn(background, titleColor) : Theme.getColor(Theme.key_windowBackgroundWhiteBlueText, resourceProvider);

        rootView.setBackgroundColor(background);
        actionBar.setBackgroundColor(background);
        if (getParentActivity() != null && !isInPreviewMode()) {
            AndroidUtilities.setLightStatusBar(getParentActivity().getWindow(), isLightStatusBar());
        }
        actionBar.setTitleColor(titleColor);
        actionBar.setItemsColor(titleColor, false);
        actionBar.setItemsBackgroundColor(Theme.multAlpha(titleColor, 0.12f), false);
        for (TextView label : sectionTitles) {
            label.setTextColor(secondary);
        }
        emptyMtwLabel.setTextColor(secondary);
        for (TileView tile : tiles) {
            tile.setColors(titleColor, selection, Theme.multAlpha(secondary, 0.18f));
            tile.setSelectedTile(isSelected(tile.skin));
        }
        final int buttonColor = palette.applies ? palette.accent : Theme.getColor(Theme.key_featuredStickers_addButton, resourceProvider);
        applyButton.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(26), buttonColor, Theme.blendOver(buttonColor, 0x22000000)));
        applyButton.setTextColor(palette.applies ? palette.buttonText : Theme.getColor(Theme.key_featuredStickers_buttonText, resourceProvider));
    }

    private void apply() {
        if (selected.kind == AlkuGramCardSkin.Kind.MTW_CARD && selectedArt == null) {
            // The face has not been painted yet; keep the picker open until it has.
            AndroidUtilities.shakeViewSpring(applyButton);
            applyButton.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            return;
        }
        final Candidate candidate = candidateFor(selected);
        final Map<String, String> traits = candidate != null ? candidate.attributes : null;
        AlkuGramCardSkinStore.getInstance().set(selected, selectedArt, traits);
        applyButton.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        finishFragment();
    }

    @Override
    public boolean isLightStatusBar() {
        if (rootView == null || selected == null) {
            return super.isLightStatusBar();
        }
        final AlkuGramCardPalette palette = selected.palette(selectedArt, Theme.isCurrentThemeDark());
        if (!palette.applies) {
            return super.isLightStatusBar();
        }
        final int base = Theme.getColor(Theme.key_windowBackgroundGray, resourceProvider);
        return AndroidUtilities.computePerceivedBrightness(ColorUtils.blendARGB(base, palette.wash, 0.78f)) > 0.721f;
    }

    /** Two columns, 12 apart; a tile is {@code width * 220 / 370 + 26} tall. */
    private static final class TileGrid extends ViewGroup {

        TileGrid(Context context) {
            super(context);
            setClipChildren(false);
        }

        private int tileWidth(int width) {
            return (width - dp(12)) / 2;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int width = MeasureSpec.getSize(widthMeasureSpec);
            final int tileWidth = tileWidth(width);
            final int tileHeight = tileWidth * 220 / 370 + dp(26);
            final int count = getChildCount();
            for (int i = 0; i < count; i++) {
                getChildAt(i).measure(MeasureSpec.makeMeasureSpec(tileWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(tileHeight, MeasureSpec.EXACTLY));
            }
            final int rows = (count + 1) / 2;
            setMeasuredDimension(width, rows == 0 ? 0 : rows * tileHeight + (rows - 1) * dp(12));
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            final int width = r - l;
            final int tileWidth = tileWidth(width);
            for (int i = 0; i < getChildCount(); i++) {
                final View child = getChildAt(i);
                int column = i % 2;
                if (LocaleController.isRTL) {
                    column = 1 - column;
                }
                final int x = column * (tileWidth + dp(12));
                final int y = (i / 2) * (child.getMeasuredHeight() + dp(12));
                child.layout(x, y, x + child.getMeasuredWidth(), y + child.getMeasuredHeight());
            }
        }
    }

    /** A card look: its image (radius 12) over a medium 13 title, ringed (radius 15) when selected. */
    private static final class TileView extends View {

        final AlkuGramCardSkin skin;
        final String title;
        final boolean enabled;
        AlkuGramCardDesign design;
        Bitmap art;

        private final Paint imagePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint placeholderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gradientPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF imageRect = new RectF();
        private final RectF ringRect = new RectF();
        private final Matrix matrix = new Matrix();
        private Bitmap designImage;
        private Bitmap shaderBitmap;
        private BitmapShader shader;
        private boolean selectedTile;

        TileView(Context context, AlkuGramCardSkin skin, String title, boolean enabled) {
            super(context);
            this.skin = skin;
            this.title = title == null ? "" : title;
            this.enabled = enabled;
            setAlpha(enabled ? 1f : 0.55f);
            textPaint.setTextSize(dp(13));
            textPaint.setTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM));
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(dp(2.5f));
            setContentDescription(this.title);
            if (enabled) {
                ScaleStateListAnimator.apply(this, .04f, 1.2f);
            }
        }

        void setColors(int titleColor, int selectionColor, int placeholderColor) {
            textPaint.setColor(titleColor);
            ringPaint.setColor(selectionColor);
            placeholderPaint.setColor(placeholderColor);
            invalidate();
        }

        void setSelectedTile(boolean selected) {
            selectedTile = selected;
            setSelected(selected);
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            imageRect.set(0, 0, w, h - dp(24));
            if (design != null && imageRect.width() > 0 && imageRect.height() > 0) {
                designImage = design.image(getContext(), (int) imageRect.width(), (int) imageRect.height());
            }
            shaderBitmap = null;
            gradientPaint.setShader(new LinearGradient(0, 0, imageRect.width(), imageRect.height(), 0xff0872fe, 0xff1fa6ff, Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final float radius = dp(12);
            final Bitmap bitmap = design != null ? designImage : art;
            if (skin.isStandard()) {
                canvas.drawRoundRect(imageRect, radius, radius, gradientPaint);
            } else if (bitmap != null && !bitmap.isRecycled()) {
                if (shaderBitmap != bitmap) {
                    shaderBitmap = bitmap;
                    shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    final float scale = Math.max(imageRect.width() / bitmap.getWidth(), imageRect.height() / bitmap.getHeight());
                    matrix.setScale(scale, scale);
                    matrix.postTranslate((imageRect.width() - bitmap.getWidth() * scale) / 2f, (imageRect.height() - bitmap.getHeight() * scale) / 2f);
                    shader.setLocalMatrix(matrix);
                    imagePaint.setShader(shader);
                }
                canvas.drawRoundRect(imageRect, radius, radius, imagePaint);
            } else {
                canvas.drawRoundRect(imageRect, radius, radius, placeholderPaint);
            }
            if (selectedTile) {
                ringRect.set(imageRect);
                ringRect.inset(-dp(3), -dp(3));
                canvas.drawRoundRect(ringRect, dp(15), dp(15), ringPaint);
            }
            final CharSequence text = TextUtils.ellipsize(title, textPaint, getWidth(), TextUtils.TruncateAt.END);
            final float textWidth = textPaint.measureText(text, 0, text.length());
            final Paint.FontMetrics metrics = textPaint.getFontMetrics();
            final float lineTop = imageRect.bottom + dp(5);
            final float baseline = lineTop + (dp(18) - (metrics.descent - metrics.ascent)) / 2f - metrics.ascent;
            canvas.drawText(text, 0, text.length(), (getWidth() - textWidth) / 2f, baseline, textPaint);
        }
    }
}
