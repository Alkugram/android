package org.telegram.ui.Wallet;

import static org.telegram.messenger.AlkuGramLang.alkuL;
import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.util.TypedValue;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.TypefaceSpan;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * AlkuGram: the confirmation's list of everything a transaction request moves besides its GRAM
 * ({@link AlkuGramTransferAssets}): jettons such as USDT, NFTs, burns, unknown contract calls and deployments. Shown
 * under the GRAM card, red when an asset leaves the wallet, so a request cannot take tokens or NFTs behind a small GRAM
 * amount. Port of iOS {@code AlkuGramTransferAssetsComponent.swift}; jetton symbols and NFT names come from tonapi.io
 * as they arrive (until then the addresses are shown).
 */
public final class AlkuGramTransferAssetsView extends TextView {

    /** A jetton's symbol and decimals, by the raw address of the user's jetton wallet and of the jetton's master. */
    private static final class JettonName {
        final String symbol;
        final int decimals;
        final boolean verified;

        JettonName(String symbol, int decimals, boolean verified) {
            this.symbol = symbol;
            this.decimals = decimals;
            this.verified = verified;
        }
    }

    private final Theme.ResourcesProvider resourcesProvider;
    private final List<AlkuGramTransferAssets.Asset> assets;
    private final HashMap<String, JettonName> jettonNames = new HashMap<>();
    private final HashMap<String, String> nftNames = new HashMap<>();
    private boolean detached;

    /**
     * Adds the warnings of a request's messages to {@code parent} (nothing when every message is a plain transfer).
     * {@code walletAddress} is the user's wallet, whose jettons name the amounts.
     */
    public static void addTo(LinearLayout parent, GramWalletTonConnect.Transaction transaction, String walletAddress,
                             Theme.ResourcesProvider resourcesProvider, int leftMargin, int topMargin, int rightMargin, int bottomMargin) {
        if (parent == null || transaction == null) return;
        final ArrayList<AlkuGramTransferAssets.Asset> assets = new ArrayList<>();
        for (GramWalletTonConnect.Transaction.Message message : transaction.messages) {
            assets.addAll(AlkuGramTransferAssets.ofMessage(message.address, message.payload, message.stateInit));
        }
        if (assets.isEmpty()) return;
        final AlkuGramTransferAssetsView view = new AlkuGramTransferAssetsView(parent.getContext(), assets, resourcesProvider);
        // A request with many messages must not push the sheet's top (and this block's title) off the screen.
        final android.widget.ScrollView scroll = new android.widget.ScrollView(parent.getContext()) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                final int max = Math.max(dp(160), Math.round(AndroidUtilities.displaySize.y * 0.3f));
                final int size = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED ? max : Math.min(max, MeasureSpec.getSize(heightMeasureSpec));
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(size, MeasureSpec.AT_MOST));
            }
        };
        scroll.setVerticalScrollBarEnabled(true);
        scroll.addView(view, new android.widget.FrameLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        parent.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, leftMargin, topMargin, rightMargin, bottomMargin));
        view.resolveNames(walletAddress);
    }

    private AlkuGramTransferAssetsView(Context context, List<AlkuGramTransferAssets.Asset> assets, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.assets = assets;
        this.resourcesProvider = resourcesProvider;
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        setPadding(dp(16), dp(12), dp(16), dp(12));
        setLineSpacing(dp(1), 1f);
        final boolean dangerous = isDangerous();
        final int red = Theme.getColor(Theme.key_text_RedRegular, resourcesProvider);
        final GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(16));
        if (dangerous) {
            background.setColor(Theme.multAlpha(red, 0.08f));
            background.setStroke(Math.max(1, dp(1)), Theme.multAlpha(red, 0.5f));
        } else {
            background.setColor(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider));
        }
        setBackground(background);
        update();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        detached = true;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        detached = false;
    }

    private boolean isDangerous() {
        for (AlkuGramTransferAssets.Asset asset : assets) {
            if (asset.movesAsset()) return true;
        }
        return false;
    }

    private void update() {
        final boolean dangerous = isDangerous();
        final int red = Theme.getColor(Theme.key_text_RedRegular, resourcesProvider);
        final int primary = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        final int secondary = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider);
        final SpannableStringBuilder text = new SpannableStringBuilder();
        append(text, dangerous
            ? alkuL("⚠️ Помимо GRAM будет отправлено", "⚠️ Besides GRAM, this sends", "⚠️ 除 GRAM 外还将发送", "⚠️ إلى جانب GRAM، سيُرسل")
            : alkuL("Вызов контракта", "Contract call", "合约调用", "استدعاء العقد"), 15, true, dangerous ? red : primary, false);
        for (AlkuGramTransferAssets.Asset asset : assets) {
            text.append('\n');
            final boolean isAsset = asset.movesAsset();
            append(text, line(asset), 15, isAsset, isAsset ? primary : secondary, false);
            if (asset.recipient != null) {
                text.append('\n');
                append(text, alkuL("кому: ", "to: ", "收件人： ", "إلى: ") + asset.recipient, 12, false, secondary, true);
            }
        }
        if (dangerous) {
            text.append('\n');
            append(text, alkuL("Подтверждайте, только если вы сами хотите это отправить.", "Confirm only if you mean to send all of it.", "仅在确实要全部发送时才确认。", "أكّد فقط إذا كنت تنوي إرسال الكل."), 13, false, secondary, false);
        }
        setText(text);
    }

    private static void append(SpannableStringBuilder text, String value, int sizeDp, boolean bold, int color, boolean mono) {
        final int start = text.length();
        text.append(value);
        final android.graphics.Typeface typeface = mono
            ? AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MONO)
            : bold ? AndroidUtilities.bold() : android.graphics.Typeface.DEFAULT;
        text.setSpan(new TypefaceSpan(typeface, dp(sizeDp), color), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private String line(AlkuGramTransferAssets.Asset asset) {
        switch (asset.kind) {
            case AlkuGramTransferAssets.KIND_JETTON:
                return jettonText(asset.amount, jettonName(asset.contract), asset.contract);
            case AlkuGramTransferAssets.KIND_JETTON_BURN:
                return alkuL("🔥 Сжечь ", "🔥 Burn ", "🔥 销毁 ", "🔥 حرق ") + jettonText(asset.amount, jettonName(asset.contract), asset.contract);
            case AlkuGramTransferAssets.KIND_NFT: {
                final String name = nftNames.get(AlkuGramTonCells.rawAddress(asset.contract));
                return "🖼 NFT " + (name != null ? "«" + name + "»" : AlkuGramTonCells.shortAddress(asset.contract));
            }
            case AlkuGramTransferAssets.KIND_DEPLOY:
                return alkuL("Развёртывание контракта", "Contract deployment", "合约部署", "نشر العقد");
            case AlkuGramTransferAssets.KIND_CONTRACT_CALL:
            default: {
                final String op = asset.opcode != null ? String.format(Locale.US, " (op 0x%08x)", asset.opcode) : "";
                return alkuL("Неизвестная операция", "Unknown operation", "未知操作", "عملية غير معروفة") + op;
            }
        }
    }

    private JettonName jettonName(String address) {
        final String raw = AlkuGramTonCells.rawAddress(address);
        return raw == null ? null : jettonNames.get(raw);
    }

    private static String jettonText(BigInteger amount, JettonName jetton, String fallbackAddress) {
        if (jetton != null) {
            final String verified = jetton.verified ? "" : alkuL(" (не проверен)", " (unverified)", " (未验证)", " (غير موثّق)");
            return "💸 −" + AlkuGramTonCells.formatTokenUnits(amount, jetton.decimals) + " " + jetton.symbol + verified;
        }
        return "💸 −" + amount + " " + alkuL("ед. жетона ", "units of jetton ", "units of jetton ", "units of jetton ") + AlkuGramTonCells.shortAddress(fallbackAddress);
    }

    /** Names the assets from tonapi: the wallet's jettons (its jetton wallets map to their symbols), then each NFT. */
    private void resolveNames(String walletAddress) {
        boolean needsJettons = false;
        final LinkedHashSet<String> items = new LinkedHashSet<>();
        for (AlkuGramTransferAssets.Asset asset : assets) {
            if (asset.kind == AlkuGramTransferAssets.KIND_JETTON || asset.kind == AlkuGramTransferAssets.KIND_JETTON_BURN) needsJettons = true;
            if (asset.kind == AlkuGramTransferAssets.KIND_NFT && asset.contract != null) items.add(asset.contract);
        }
        final boolean loadJettons = needsJettons && !TextUtils.isEmpty(walletAddress);
        if (!loadJettons && items.isEmpty()) return;
        AlkuGramJettons.onQueue(() -> {
            if (loadJettons) {
                final JSONObject json = AlkuGramJettons.tonapi("/v2/accounts/" + AlkuGramJettons.encode(walletAddress) + "/jettons");
                final HashMap<String, JettonName> names = new HashMap<>();
                final JSONArray balances = json == null ? null : json.optJSONArray("balances");
                if (balances != null) {
                    for (int i = 0; i < balances.length(); i++) {
                        final JSONObject balance = balances.optJSONObject(i);
                        final JSONObject jetton = balance == null ? null : balance.optJSONObject("jetton");
                        if (jetton == null) continue;
                        final JettonName entry = new JettonName(jetton.optString("symbol", "?"),
                            Math.max(0, Math.min(30, jetton.optInt("decimals", 9))), "whitelist".equals(jetton.optString("verification", "")));
                        final String master = AlkuGramTonCells.rawAddress(jetton.optString("address", null));
                        if (master != null) names.put(master, entry);
                        final JSONObject wallet = balance.optJSONObject("wallet_address");
                        final String own = wallet == null ? null : AlkuGramTonCells.rawAddress(wallet.optString("address", null));
                        if (own != null) names.put(own, entry);
                    }
                }
                if (!names.isEmpty()) {
                    AndroidUtilities.runOnUIThread(() -> {
                        jettonNames.putAll(names);
                        if (!detached) update();
                    });
                }
            }
            for (String item : items) {
                final JSONObject json = AlkuGramJettons.tonapi("/v2/nfts/" + AlkuGramJettons.encode(item));
                if (json == null) continue;
                final JSONObject metadata = json.optJSONObject("metadata");
                final JSONObject collectionJson = json.optJSONObject("collection");
                final String collection = collectionJson == null ? null : collectionJson.optString("name", null);
                final String name = metadata == null ? null : metadata.optString("name", null);
                final String label;
                if (!TextUtils.isEmpty(name)) {
                    label = TextUtils.isEmpty(collection) ? name : name + " · " + collection;
                } else {
                    label = TextUtils.isEmpty(collection) ? null : collection;
                }
                final String raw = AlkuGramTonCells.rawAddress(item);
                if (label != null && raw != null) {
                    AndroidUtilities.runOnUIThread(() -> {
                        nftNames.put(raw, label);
                        if (!detached) update();
                    });
                }
            }
        });
    }
}
