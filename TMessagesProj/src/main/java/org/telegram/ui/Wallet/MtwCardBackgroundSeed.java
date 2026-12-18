package org.telegram.ui.Wallet;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A MyTonWallet card's visual seed: one option for each of the generator's 16 attributes. The card id
 * is the hyphen-joined one-based option indexes; the motion seed is its FNV-1a hash.
 */
public final class MtwCardBackgroundSeed {

    public static final class InvalidSeedException extends Exception {
        public InvalidSeedException(String message) {
            super(message);
        }
    }

    public final String cardId;
    public final Map<String, String> traits;
    public final int motionSeed;

    public MtwCardBackgroundSeed(String cardId, List<MtwCardBackgroundLibrary.Attribute> attributes) throws InvalidSeedException {
        final String[] parts = cardId.trim().split("-", -1);
        if (parts.length != attributes.size()) {
            throw new InvalidSeedException("A card ID must contain all " + attributes.size() + " trait indexes, separated by hyphens.");
        }
        final HashMap<String, String> map = new HashMap<>();
        final StringBuilder canonical = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            final MtwCardBackgroundLibrary.Attribute attribute = attributes.get(i);
            final String part = parts[i];
            int index = -1;
            if (!part.isEmpty() && part.matches("[0-9]+")) {
                try {
                    index = Integer.parseInt(part);
                } catch (NumberFormatException ignore) {
                }
            }
            if (index < 1 || index > attribute.options.size()) {
                throw new InvalidSeedException("Invalid index for " + attribute.name + ". Expected 1–" + attribute.options.size() + ".");
            }
            map.put(attribute.name, attribute.options.get(index - 1));
            if (i > 0) {
                canonical.append('-');
            }
            canonical.append(index);
        }
        this.cardId = canonical.toString();
        this.traits = Collections.unmodifiableMap(map);
        int hash = 0x811c9dc5;
        for (byte b : this.cardId.getBytes(StandardCharsets.UTF_8)) {
            hash = (hash ^ (b & 0xff)) * 16777619;
        }
        this.motionSeed = hash;
        validate();
    }

    /** Seed from trait values ({@code attribute name -> option}). */
    public static MtwCardBackgroundSeed fromTraits(Map<String, String> traits, List<MtwCardBackgroundLibrary.Attribute> attributes) throws InvalidSeedException {
        final StringBuilder cardId = new StringBuilder();
        for (MtwCardBackgroundLibrary.Attribute attribute : attributes) {
            final String value = traits.get(attribute.name);
            final int index = value == null ? -1 : attribute.options.indexOf(value);
            if (index < 0) {
                throw new InvalidSeedException("Missing or unknown value for " + attribute.name + ".");
            }
            if (cardId.length() > 0) {
                cardId.append('-');
            }
            cardId.append(index + 1);
        }
        return new MtwCardBackgroundSeed(cardId.toString(), attributes);
    }

    public String get(String name) {
        final String value = traits.get(name);
        return value == null ? "" : value;
    }

    public boolean isStandard() {
        return "🍀 Standard".equals(get("Card Type"));
    }

    public boolean hasTexture() {
        return !"🦄 Virgin".equals(get("Texture Type"));
    }

    private void validate() throws InvalidSeedException {
        if (isStandard() && ("⭐️ Premium".equals(get("Background")) || "⭐️ Premium".equals(get("Text")) || "⭐️ Premium".equals(get("Shine")))) {
            throw new InvalidSeedException("Standard cards require a standard background, text, and shine.");
        }
        if (hasTexture()) {
            for (String name : new String[]{"Texture Size", "Texture Rotation", "Texture Position X", "Texture Position Y"}) {
                if ("🦄 Virgin".equals(get(name))) {
                    throw new InvalidSeedException("A texture requires a color, size, rotation, and position.");
                }
            }
            if ("🦄 Virgin".equals(get("Texture Color")) || isStandard() && "⭐️ Premium".equals(get("Texture Color"))) {
                throw new InvalidSeedException("A texture requires a color, size, rotation, and position.");
            }
        }
        if (isStandard()) {
            for (String ordinal : new String[]{"First", "Second", "Third"}) {
                final String color = get(ordinal + " Spot Color");
                final String position = get(ordinal + " Spot Position");
                if ("⭐️ Premium".equals(color) || !("No".equals(color) || !"No".equals(position) && !"⭐️ Premium".equals(position))) {
                    throw new InvalidSeedException(ordinal + " Spot needs a standard color and a quadrant, or No color.");
                }
            }
        }
    }
}
