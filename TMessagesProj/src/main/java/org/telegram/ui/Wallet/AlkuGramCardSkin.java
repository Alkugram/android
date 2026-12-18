package org.telegram.ui.Wallet;

import android.graphics.Bitmap;
import android.text.TextUtils;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Objects;

/**
 * AlkuGram: the look of the wallet card — Telegram's own card, one of AlkuGram's designs, or the art
 * of a MyTonWallet card NFT the wallet holds. Persisted as the same JSON iOS writes for its Codable
 * enum: {@code {"standard":{}}}, {@code {"design":{"id":"…"}}},
 * {@code {"mtwCard":{"nftAddress":"…","name":"…","cardType":"…","darkText":false}}}.
 */
public final class AlkuGramCardSkin {

    public enum Kind {
        STANDARD,
        DESIGN,
        MTW_CARD
    }

    public static final AlkuGramCardSkin STANDARD = new AlkuGramCardSkin(Kind.STANDARD, null, null, null, null, false);

    public final Kind kind;
    /** Design id ({@link Kind#DESIGN}). */
    public final String designId;
    /** NFT address, name, card type ("standard", "silver", "gold", "black", "platinum", "radioactive"…) and ink ({@link Kind#MTW_CARD}). */
    public final String nftAddress;
    public final String name;
    public final String cardType;
    public final boolean darkText;

    private AlkuGramCardSkin(Kind kind, String designId, String nftAddress, String name, String cardType, boolean darkText) {
        this.kind = kind;
        this.designId = designId;
        this.nftAddress = nftAddress;
        this.name = name;
        this.cardType = cardType;
        this.darkText = darkText;
    }

    public static AlkuGramCardSkin design(String id) {
        return new AlkuGramCardSkin(Kind.DESIGN, id, null, null, null, false);
    }

    public static AlkuGramCardSkin mtwCard(String nftAddress, String name, String cardType, boolean darkText) {
        return new AlkuGramCardSkin(Kind.MTW_CARD, null, nftAddress, name, cardType, darkText);
    }

    public boolean isStandard() {
        return kind == Kind.STANDARD;
    }

    /** The card text is dark (silver and gold MyTonWallet cards, or cards whose "Text" trait is Dark). */
    public boolean hasDarkInk() {
        return kind == Kind.MTW_CARD && (darkText || "gold".equals(cardType));
    }

    /** The colors screens take from this card. */
    public AlkuGramCardPalette palette(Bitmap art, boolean isDark) {
        return AlkuGramCardPalette.of(this, art, isDark);
    }

    public String toJson() {
        try {
            final JSONObject root = new JSONObject();
            final JSONObject payload = new JSONObject();
            switch (kind) {
                case DESIGN:
                    payload.put("id", designId);
                    root.put("design", payload);
                    break;
                case MTW_CARD:
                    payload.put("nftAddress", nftAddress);
                    payload.put("name", name);
                    payload.put("cardType", cardType);
                    payload.put("darkText", darkText);
                    root.put("mtwCard", payload);
                    break;
                default:
                    root.put("standard", payload);
                    break;
            }
            return root.toString();
        } catch (JSONException e) {
            return "{\"standard\":{}}";
        }
    }

    public static AlkuGramCardSkin fromJson(String json) {
        if (TextUtils.isEmpty(json)) {
            return STANDARD;
        }
        try {
            final JSONObject root = new JSONObject(json);
            final JSONObject design = root.optJSONObject("design");
            if (design != null) {
                return design(design.getString("id"));
            }
            final JSONObject card = root.optJSONObject("mtwCard");
            if (card != null) {
                return mtwCard(card.getString("nftAddress"), card.optString("name", ""), card.optString("cardType", "standard"), card.optBoolean("darkText", false));
            }
        } catch (JSONException ignore) {
        }
        return STANDARD;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AlkuGramCardSkin)) {
            return false;
        }
        final AlkuGramCardSkin other = (AlkuGramCardSkin) o;
        return kind == other.kind && darkText == other.darkText && Objects.equals(designId, other.designId)
            && Objects.equals(nftAddress, other.nftAddress) && Objects.equals(name, other.name) && Objects.equals(cardType, other.cardType);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, designId, nftAddress, name, cardType, darkText);
    }
}
