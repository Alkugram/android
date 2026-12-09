package org.telegram.ui.Wallet;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/**
 * AlkuGram: every asset a transaction request moves, not only its GRAM (port of iOS {@code AlkuGramTransferAssets.swift}).
 *
 * A request from a dApp (TON Connect) or a bot is a list of internal messages. Each carries GRAM, and its body can tell
 * the contract it is sent to to move something else: a jetton wallet {@code transfer} (USDT and other TEP-74 tokens)
 * moves the user's tokens, an NFT item {@code transfer} (TEP-62) gives the item away. The confirmation shows the GRAM
 * total, so a request could take the user's tokens or NFTs behind a small GRAM amount. The bodies are decoded here, on
 * the device, so the warning does not depend on any server. A body that does not decode is never hidden: it is shown
 * as an unknown contract call.
 *
 * Plain Java (no Android classes): the UI is {@link AlkuGramTransferAssetsView}.
 */
public final class AlkuGramTransferAssets {

    private AlkuGramTransferAssets() {}

    public static final int KIND_JETTON = 0;
    public static final int KIND_JETTON_BURN = 1;
    public static final int KIND_NFT = 2;
    public static final int KIND_CONTRACT_CALL = 3;
    public static final int KIND_DEPLOY = 4;

    /** One thing the request moves out of the wallet, besides the GRAM the card shows. */
    public static final class Asset {
        public final int kind;
        /** Jetton base units (jetton and burn). */
        public final BigInteger amount;
        /** The contract the message goes to: the user's jetton wallet, the NFT item, or the contract called. */
        public final String contract;
        /** The opcode of a contract call, or null when the body had none that could be read. */
        public final Long opcode;
        /** Who gets it: the new owner of the jetton or NFT (non-bounceable friendly), the contract called, or null. */
        public final String recipient;

        Asset(int kind, BigInteger amount, String contract, Long opcode, String recipient) {
            this.kind = kind;
            this.amount = amount;
            this.contract = contract;
            this.opcode = opcode;
            this.recipient = recipient;
        }

        /** Whether it moves something of value out of the wallet (a jetton, a burn, an NFT). */
        public boolean movesAsset() {
            return kind == KIND_JETTON || kind == KIND_JETTON_BURN || kind == KIND_NFT;
        }

        @Override
        public String toString() {
            return "Asset{kind=" + kind + ", amount=" + amount + ", contract=" + contract + ", opcode=" + opcode + ", recipient=" + recipient + "}";
        }
    }

    /** The assets of one message: its body decoded, plus a deploy when it carries a state init. */
    public static List<Asset> ofMessage(String destination, String payload, String stateInit) {
        final ArrayList<Asset> result = new ArrayList<>();
        final String contract = AlkuGramTonCells.friendlyAddress(destination, true);
        if (payload != null && !payload.isEmpty()) {
            final Asset asset = decodeBody(payload, contract);
            if (asset != null) result.add(asset);
        }
        if (stateInit != null && !stateInit.isEmpty()) {
            result.add(new Asset(KIND_DEPLOY, null, contract, null, contract));
        }
        return result;
    }

    /**
     * The asset one message body moves; {@code destination} is the contract the message is sent to (the user's jetton
     * wallet, or the NFT item). Null for a plain transfer (an empty body or a text comment); a body that can't be read
     * is a contract call of unknown kind.
     */
    public static Asset decodeBody(String boc, String destination) {
        final AlkuGramTonCells.Reader reader;
        try {
            reader = AlkuGramTonCells.readRoot(AlkuGramTonCells.bocBytes(boc));
        } catch (Exception e) {
            return new Asset(KIND_CONTRACT_CALL, null, destination, null, destination);
        }
        if (reader.remaining() < 32) {
            // An empty body: a plain transfer, nothing else moves.
            return reader.isEmpty() ? null : new Asset(KIND_CONTRACT_CALL, null, destination, null, destination);
        }
        long op;
        try {
            op = reader.uint(32);
        } catch (Exception e) {
            return new Asset(KIND_CONTRACT_CALL, null, destination, null, destination);
        }
        try {
            if (op == 0) {
                // A text comment: a plain transfer.
                return null;
            } else if (op == (AlkuGramTonCells.JETTON_TRANSFER & 0xffffffffL)) {
                reader.skip(64);
                final BigInteger amount = reader.coins();
                final String owner = reader.address();
                return new Asset(KIND_JETTON, amount, destination, op, owner == null ? null : AlkuGramTonCells.friendlyAddress(owner, false));
            } else if (op == (AlkuGramTonCells.JETTON_BURN & 0xffffffffL)) {
                reader.skip(64);
                final BigInteger amount = reader.coins();
                return new Asset(KIND_JETTON_BURN, amount, destination, op, null);
            } else if (op == (AlkuGramTonCells.NFT_TRANSFER & 0xffffffffL)) {
                reader.skip(64);
                final String owner = reader.address();
                return new Asset(KIND_NFT, null, destination, op, owner == null ? null : AlkuGramTonCells.friendlyAddress(owner, false));
            }
            return new Asset(KIND_CONTRACT_CALL, null, destination, op, destination);
        } catch (Exception e) {
            // A known opcode with a body that does not parse still goes to the contract: say so rather than hide it.
            return new Asset(KIND_CONTRACT_CALL, null, destination, op, destination);
        }
    }
}
