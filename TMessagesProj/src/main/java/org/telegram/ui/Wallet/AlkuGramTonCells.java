package org.telegram.ui.Wallet;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * AlkuGram: the small pieces of TON's cell format the AlkuGram wallet features need, in plain Java (no Android
 * classes, so it can be checked off the device): reading the root cell of a message body (the transfer warnings of
 * TON Connect requests), building a TEP-74 jetton {@code transfer} body (sending tokens), TON addresses and decimal
 * amounts. Ports of iOS {@code AlkuGramTransferAssets.swift} and {@code WalletAlkuGramJettons.swift}.
 */
public final class AlkuGramTonCells {

    private AlkuGramTonCells() {}

    public static final class ParseException extends Exception {
        public ParseException(String message) {
            super(message);
        }
    }

    // region reading

    /** The root cell of a BOC, read bit by bit (only the root: the fields decoded from a body are all in it). */
    public static final class Reader {
        private final byte[] data;
        private final int bitCount;
        private final int refCount;
        private int offset;

        Reader(byte[] data, int bitCount, int refCount) {
            this.data = data;
            this.bitCount = bitCount;
            this.refCount = refCount;
        }

        public boolean isEmpty() {
            return bitCount == 0 && refCount == 0;
        }

        public int remaining() {
            return bitCount - offset;
        }

        public boolean bit() throws ParseException {
            if (offset >= bitCount) throw new ParseException("truncated");
            final int value = (data[offset / 8] >> (7 - (offset % 8))) & 1;
            offset++;
            return value != 0;
        }

        /** Up to 64 bits, unsigned (a full 64 bits come back as the long's two's complement bits). */
        public long uint(int count) throws ParseException {
            if (count < 0 || count > 64) throw new ParseException("bad width");
            if (offset + count > bitCount) throw new ParseException("truncated");
            long value = 0;
            for (int i = 0; i < count; i++) value = (value << 1) | (bit() ? 1 : 0);
            return value;
        }

        public void skip(int count) throws ParseException {
            if (count < 0 || offset + count > bitCount) throw new ParseException("truncated");
            offset += count;
        }

        /** {@code VarUInteger 16} ({@code Coins}): up to 120 bits, so as a BigInteger. */
        public BigInteger coins() throws ParseException {
            final int length = (int) uint(4);
            final byte[] bytes = new byte[length];
            for (int i = 0; i < length; i++) bytes[i] = (byte) uint(8);
            return new BigInteger(1, bytes);
        }

        /** {@code MsgAddress}: the raw {@code wc:hex} of an {@code addr_std}, null for {@code addr_none}; others fail. */
        public String address() throws ParseException {
            final int tag = (int) uint(2);
            if (tag == 0) return null;
            if (tag != 2) throw new ParseException("unsupported address");
            if (bit()) throw new ParseException("anycast address"); // not used by wallets
            final int workchain = (byte) uint(8);
            final byte[] hash = new byte[32];
            for (int i = 0; i < 32; i++) hash[i] = (byte) uint(8);
            return workchain + ":" + hex(hash);
        }
    }

    /** Reads the single root cell of a standard ({@code b5ee9c72}) bag of cells. */
    public static Reader readRoot(byte[] boc) throws ParseException {
        if (boc == null || boc.length < 6) throw new ParseException("short");
        int p = 0;
        final int magic = (int) readUInt(boc, p, 4); p += 4;
        if (magic != 0xb5ee9c72) throw new ParseException("not a BOC");
        final int flags = boc[p++] & 0xff;
        final boolean hasIndex = (flags & 0x80) != 0;
        final int sizeBytes = flags & 0x07;
        if (sizeBytes < 1 || sizeBytes > 4) throw new ParseException("bad size");
        final int offsetBytes = boc[p++] & 0xff;
        if (offsetBytes < 1 || offsetBytes > 8) throw new ParseException("bad offset size");
        final long cells = readUInt(boc, p, sizeBytes); p += sizeBytes;
        final long roots = readUInt(boc, p, sizeBytes); p += sizeBytes;
        p += sizeBytes; // absent
        p += offsetBytes; // total cells size
        if (roots != 1 || cells < 1 || cells > 4096) throw new ParseException("expected one root");
        final long root = readUInt(boc, p, sizeBytes); p += sizeBytes;
        if (root >= cells) throw new ParseException("bad root");
        if (hasIndex) p += (int) cells * offsetBytes;
        for (int i = 0; ; i++) {
            final int d1 = byteAt(boc, p++);
            final int d2 = byteAt(boc, p++);
            final int refs = d1 & 0x07;
            if (refs > 4) throw new ParseException("bad refs");
            if ((d1 & 0x10) != 0) throw new ParseException("cells with stored hashes");
            final int dataLength = (d2 + 1) >> 1;
            if (p + dataLength + refs * sizeBytes > boc.length) throw new ParseException("truncated");
            if (i == root) {
                if ((d1 & 0x08) != 0) throw new ParseException("exotic root");
                final byte[] data = new byte[dataLength];
                System.arraycopy(boc, p, data, 0, dataLength);
                int bits = dataLength * 8;
                if ((d2 & 1) != 0) {
                    // not byte-aligned: the last byte ends with the completion tag (a one, then zeros)
                    final int last = data[dataLength - 1] & 0xff;
                    if (last == 0) throw new ParseException("bad completion tag");
                    bits -= Integer.numberOfTrailingZeros(last) + 1;
                }
                return new Reader(data, bits, refs);
            }
            p += dataLength + refs * sizeBytes;
        }
    }

    private static int byteAt(byte[] b, int p) throws ParseException {
        if (p >= b.length) throw new ParseException("truncated");
        return b[p] & 0xff;
    }

    private static long readUInt(byte[] b, int p, int size) throws ParseException {
        if (p + size > b.length) throw new ParseException("truncated");
        long v = 0;
        for (int i = 0; i < size; i++) v = (v << 8) | (b[p + i] & 0xff);
        return v;
    }

    /** A body is base64 (TON Connect), base64url, or hex. Null when it is none of them. */
    public static byte[] bocBytes(String value) {
        if (value == null) return null;
        final String trimmed = value.trim();
        if (trimmed.length() % 2 == 0 && trimmed.toLowerCase(Locale.ROOT).startsWith("b5ee9c72")) {
            return unhex(trimmed);
        }
        return base64Decode(trimmed);
    }

    // endregion

    // region building

    /** A cell under construction. */
    public static final class Builder {
        private final ArrayList<Boolean> bits = new ArrayList<>();
        final ArrayList<Builder> refs = new ArrayList<>();

        public Builder store(long value, int count) {
            for (int i = count - 1; i >= 0; i--) bits.add(((value >>> i) & 1) == 1);
            return this;
        }

        public Builder storeBytes(byte[] bytes) {
            for (byte b : bytes) store(b & 0xff, 8);
            return this;
        }

        /** {@code VarUInteger 16}: a 4-bit byte length, then the value's minimal big-endian bytes (at most 15). */
        public Builder storeCoins(BigInteger value) {
            if (value.signum() < 0) throw new IllegalArgumentException("negative amount");
            final byte[] bytes = minimalBytes(value);
            if (bytes.length > 15) throw new IllegalArgumentException("amount too large");
            store(bytes.length, 4);
            return storeBytes(bytes);
        }

        /** {@code addr_std$10 anycast:(Maybe Anycast) workchain_id:int8 address:bits256} from a raw address. */
        public Builder storeAddress(String raw) {
            final int colon = raw == null ? -1 : raw.indexOf(':');
            if (colon <= 0) throw new IllegalArgumentException("invalid address");
            final int workchain = Integer.parseInt(raw.substring(0, colon));
            final byte[] hash = unhex(raw.substring(colon + 1));
            if (workchain < -128 || workchain > 127 || hash == null || hash.length != 32) throw new IllegalArgumentException("invalid address");
            store(0b10, 2);
            store(0, 1);
            store(workchain & 0xff, 8);
            return storeBytes(hash);
        }

        public Builder ref(Builder cell) {
            if (refs.size() >= 4) throw new IllegalArgumentException("too many refs");
            refs.add(cell);
            return this;
        }

        int bitCount() {
            return bits.size();
        }

        /** A single-root bag of cells without index or checksum, cells in depth-first order (refs point forward). */
        public byte[] boc() {
            final ArrayList<Builder> order = new ArrayList<>();
            final ArrayList<int[]> refIndices = new ArrayList<>();
            visit(this, order, refIndices);
            if (order.size() > 255) throw new IllegalArgumentException("too many cells");
            final ArrayList<byte[]> serialized = new ArrayList<>();
            int total = 0;
            for (int index = 0; index < order.size(); index++) {
                final Builder cell = order.get(index);
                final int bitCount = cell.bits.size();
                if (bitCount > 1023) throw new IllegalArgumentException("cell overflow");
                final byte[] bytes = new byte[(bitCount + 7) / 8];
                for (int bit = 0; bit < bitCount; bit++) {
                    if (cell.bits.get(bit)) bytes[bit / 8] |= (byte) (0x80 >> (bit % 8));
                }
                if (bitCount % 8 != 0) bytes[bitCount / 8] |= (byte) (0x80 >> (bitCount % 8));
                final ByteArrayOutputStream out = new ByteArrayOutputStream();
                out.write(cell.refs.size());
                out.write(bitCount / 8 + (bitCount + 7) / 8);
                out.write(bytes, 0, bytes.length);
                for (int ref : refIndices.get(index)) out.write(ref);
                final byte[] cellBytes = out.toByteArray();
                serialized.add(cellBytes);
                total += cellBytes.length;
            }
            final int offsetBytes = total <= 0xff ? 1 : (total <= 0xffff ? 2 : 3);
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(0xb5); out.write(0xee); out.write(0x9c); out.write(0x72);
            out.write(1); // no index, no checksum, one-byte cell indices
            out.write(offsetBytes);
            out.write(order.size());
            out.write(1); // roots
            out.write(0); // absent
            for (int shift = offsetBytes - 1; shift >= 0; shift--) out.write((total >> (shift * 8)) & 0xff);
            out.write(0); // the root is the first cell
            for (byte[] cellBytes : serialized) out.write(cellBytes, 0, cellBytes.length);
            return out.toByteArray();
        }

        private static int visit(Builder cell, ArrayList<Builder> order, ArrayList<int[]> refIndices) {
            final int index = order.size();
            order.add(cell);
            refIndices.add(null);
            final int[] children = new int[cell.refs.size()];
            for (int i = 0; i < children.length; i++) children[i] = visit(cell.refs.get(i), order, refIndices);
            refIndices.set(index, children);
            return index;
        }
    }

    /** TEP-74 {@code transfer#0f8a7ea5}. */
    public static final int JETTON_TRANSFER = 0x0f8a7ea5;
    /** TEP-74 {@code burn#595f07bc}. */
    public static final int JETTON_BURN = 0x595f07bc;
    /** TEP-62 {@code transfer#5fcc3d14}. */
    public static final int NFT_TRANSFER = 0x5fcc3d14;

    /**
     * The TEP-74 {@code transfer} message body:
     * {@code transfer#0f8a7ea5 query_id:uint64 amount:(VarUInteger 16) destination:MsgAddress
     * response_destination:MsgAddress custom_payload:(Maybe ^Cell) forward_ton_amount:(VarUInteger 16)
     * forward_payload:(Either Cell ^Cell)}. Addresses are raw ({@code wc:hex}). One nanogram is forwarded, which makes
     * the recipient's jetton wallet notify the recipient: that is how the comment reaches them.
     */
    public static byte[] jettonTransferBody(BigInteger amount, String destinationRaw, String responseDestinationRaw, String comment, long queryId) {
        if (amount == null || amount.signum() <= 0) throw new IllegalArgumentException("invalid amount");
        final Builder root = new Builder();
        root.store(JETTON_TRANSFER & 0xffffffffL, 32);
        root.store(queryId, 64);
        root.storeCoins(amount);
        root.storeAddress(destinationRaw);
        root.storeAddress(responseDestinationRaw);
        root.store(0, 1); // no custom payload
        root.storeCoins(BigInteger.ONE);
        if (comment != null && !comment.isEmpty()) {
            root.store(1, 1);
            root.ref(commentCell(comment));
        } else {
            root.store(0, 1);
        }
        return root.boc();
    }

    /** A text comment: a zero opcode followed by the UTF-8 text as snake data. */
    static Builder commentCell(String text) {
        final byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        final Builder cell = new Builder();
        cell.store(0, 32);
        final int first = Math.min(bytes.length, 123);
        cell.storeBytes(java.util.Arrays.copyOfRange(bytes, 0, first));
        final List<byte[]> chunks = new ArrayList<>();
        for (int offset = first; offset < bytes.length; offset += 127) {
            chunks.add(java.util.Arrays.copyOfRange(bytes, offset, Math.min(bytes.length, offset + 127)));
        }
        Builder tail = null;
        for (int i = chunks.size() - 1; i >= 0; i--) {
            final Builder next = new Builder().storeBytes(chunks.get(i));
            if (tail != null) next.ref(tail);
            tail = next;
        }
        if (tail != null) cell.ref(tail);
        return cell;
    }

    private static byte[] minimalBytes(BigInteger value) {
        if (value.signum() == 0) return new byte[0];
        final byte[] bytes = value.toByteArray();
        int start = 0;
        while (start < bytes.length - 1 && bytes[start] == 0) start++;
        return java.util.Arrays.copyOfRange(bytes, start, bytes.length);
    }

    // endregion

    // region addresses

    /** {@code wc:hex} lowercased from a raw or user-friendly address (any flags), or null when it is neither. */
    public static String rawAddress(String address) {
        if (address == null) return null;
        final String trimmed = address.trim();
        final int colon = trimmed.indexOf(':');
        if (colon >= 0) {
            try {
                final int workchain = Integer.parseInt(trimmed.substring(0, colon));
                final String hash = trimmed.substring(colon + 1);
                if (workchain < -128 || workchain > 127 || hash.length() != 64 || unhex(hash) == null) return null;
                return workchain + ":" + hash.toLowerCase(Locale.ROOT);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        final byte[] bytes = base64Decode(trimmed);
        if (bytes == null || bytes.length != 36) return null;
        final int crc = crc16(bytes, 34);
        if ((bytes[34] & 0xff) != (crc >>> 8) || (bytes[35] & 0xff) != (crc & 0xff)) return null;
        final byte[] hash = java.util.Arrays.copyOfRange(bytes, 2, 34);
        return (int) bytes[1] + ":" + hex(hash);
    }

    /** A raw or friendly address as a user-friendly mainnet one (url-safe), or the input when it can't be read. */
    public static String friendlyAddress(String address, boolean bounceable) {
        final String raw = rawAddress(address);
        if (raw == null) return address;
        final int colon = raw.indexOf(':');
        final byte[] bytes = new byte[36];
        bytes[0] = (byte) (bounceable ? 0x11 : 0x51);
        bytes[1] = (byte) Integer.parseInt(raw.substring(0, colon));
        System.arraycopy(unhex(raw.substring(colon + 1)), 0, bytes, 2, 32);
        final int crc = crc16(bytes, 34);
        bytes[34] = (byte) (crc >>> 8);
        bytes[35] = (byte) crc;
        return base64UrlEncode(bytes);
    }

    public static String shortAddress(String address) {
        if (address == null) return "";
        return address.length() > 12 ? address.substring(0, 6) + "…" + address.substring(address.length() - 6) : address;
    }

    private static int crc16(byte[] bytes, int length) {
        int crc = 0;
        for (int i = 0; i < length; ++i) {
            crc ^= (bytes[i] & 0xff) << 8;
            for (int b = 0; b < 8; ++b) crc = (crc & 0x8000) != 0 ? ((crc << 1) ^ 0x1021) & 0xffff : (crc << 1) & 0xffff;
        }
        return crc;
    }

    // endregion

    // region amounts

    /** {@code amount} base units with {@code decimals} decimals, as "1 234.5": grouped by spaces, no trailing zeros. */
    public static String formatTokenUnits(BigInteger amount, int decimals) {
        if (amount == null || amount.signum() <= 0) return "0";
        final String digits = amount.toString();
        final String padded = digits.length() <= decimals ? repeat('0', decimals - digits.length() + 1) + digits : digits;
        final String integer = padded.substring(0, padded.length() - decimals);
        String fraction = padded.substring(padded.length() - decimals);
        int end = fraction.length();
        while (end > 0 && fraction.charAt(end - 1) == '0') end--;
        fraction = fraction.substring(0, end);
        final StringBuilder grouped = new StringBuilder();
        for (int i = 0; i < integer.length(); i++) {
            if (i > 0 && (integer.length() - i) % 3 == 0) grouped.append(' ');
            grouped.append(integer.charAt(i));
        }
        return fraction.isEmpty() ? grouped.toString() : grouped + "." + fraction;
    }

    /**
     * A token amount typed by the user ("1.5", "1,5") in base units, or null when it is not a plain decimal number or
     * has more fraction digits than the token has.
     */
    public static BigInteger parseTokenAmount(String text, int decimals) {
        if (text == null) return null;
        final String normalized = text.trim().replace("\u00a0", "").replace(" ", "").replace(',', '.');
        final int dot = normalized.indexOf('.');
        if (dot != normalized.lastIndexOf('.')) return null;
        final String integer = dot < 0 ? normalized : normalized.substring(0, dot);
        final String fraction = dot < 0 ? "" : normalized.substring(dot + 1);
        if (integer.isEmpty() && fraction.isEmpty() || fraction.length() > decimals || integer.length() > 40) return null;
        final String all = integer + fraction;
        for (int i = 0; i < all.length(); i++) {
            final char c = all.charAt(i);
            if (c < '0' || c > '9') return null;
        }
        return new BigInteger(all + repeat('0', decimals - fraction.length()));
    }

    /** Parses a non-negative decimal integer string, null when it is not one. */
    public static BigInteger parseUnits(String value) {
        if (value == null || value.isEmpty() || value.length() > 80) return null;
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            if (c < '0' || c > '9') return null;
        }
        return new BigInteger(value);
    }

    private static String repeat(char c, int count) {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) sb.append(c);
        return sb.toString();
    }

    // endregion

    // region bytes

    static String hex(byte[] bytes) {
        final StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 15, 16));
            sb.append(Character.forDigit(b & 15, 16));
        }
        return sb.toString();
    }

    static byte[] unhex(String s) {
        if (s == null || s.length() % 2 != 0) return null;
        final byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            final int hi = Character.digit(s.charAt(i * 2), 16);
            final int lo = Character.digit(s.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

    /** Standard or url-safe base64, padding optional. Null when it is not base64. */
    static byte[] base64Decode(String s) {
        if (s == null) return null;
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        int buffer = 0, bits = 0, padding = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\n' || c == '\r') continue;
            if (c == '=') { padding++; continue; }
            if (padding > 0) return null;
            if (c == '-') c = '+';
            else if (c == '_') c = '/';
            final int value = ALPHABET.indexOf(c);
            if (value < 0) return null;
            buffer = (buffer << 6) | value;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write((buffer >> bits) & 0xff);
            }
        }
        if (padding > 2 || bits >= 6) return null;
        return out.toByteArray();
    }

    static String base64UrlEncode(byte[] bytes) {
        final StringBuilder sb = new StringBuilder();
        int buffer = 0, bits = 0;
        for (byte b : bytes) {
            buffer = (buffer << 8) | (b & 0xff);
            bits += 8;
            while (bits >= 6) {
                bits -= 6;
                sb.append(ALPHABET.charAt((buffer >> bits) & 63));
            }
        }
        if (bits > 0) sb.append(ALPHABET.charAt((buffer << (6 - bits)) & 63));
        return sb.toString().replace('+', '-').replace('/', '_');
    }

    // endregion
}
