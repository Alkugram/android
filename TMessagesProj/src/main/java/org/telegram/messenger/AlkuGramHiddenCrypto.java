/*
 * AlkuGram for Android: hidden messages, the format. Port of the iOS AlkuGramHiddenCrypto (build 270), byte for byte.
 *
 * A real text, encrypted for chosen devices, carried invisibly after an ordinary-looking "cover" text. Any other
 * client shows the cover; AlkuGram with one of the recipient keys shows the real text.
 *
 * Carrier: every payload byte is one Unicode variation selector, which no client draws. Bytes 0–15 are
 * U+FE00–U+FE0F, bytes 16–255 are U+E0100–U+E01EF. The run is appended to the cover.
 *
 * Payload (version 1), all of it before `nonce` is the AEAD's associated data:
 *
 *     magic 0xA1 0x6B | version 0x01 | flags | ephemeral X25519 public key (32) | recipient count n (1)
 *     n × [ key id (4) = SHA-256(recipient public key)[0..<4] | wrapped content key (32) ]
 *     nonce (12) | ChaCha20-Poly1305 ciphertext + tag (16) of the body
 *
 * Wrapped key = content key XOR HKDF-SHA256(X25519(ephemeral, recipient), salt: ephemeral ‖ recipient,
 * info: "alkugram-hidden-v1 wrap"). The body is `kind (1) | content`; kind 1 is UTF-8 text. Flag bit 0: the body
 * after `kind` is raw DEFLATE (RFC 1951, what Apple calls zlib).
 *
 * X25519 and ChaCha20-Poly1305 are written out here (minSdk 23 has neither): X25519 after TweetNaCl, the AEAD
 * after RFC 8439.
 */

package org.telegram.messenger;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class AlkuGramHiddenCrypto {

    private AlkuGramHiddenCrypto() {
    }

    public static final byte MAGIC0 = (byte) 0xA1;
    public static final byte MAGIC1 = (byte) 0x6B;
    public static final byte VERSION = 1;
    public static final int MAX_RECIPIENTS = 32;

    private static final SecureRandom random = new SecureRandom();

    public static final class SealException extends Exception {
        public static final int NO_RECIPIENTS = 1, TOO_MANY_RECIPIENTS = 2, BAD_RECIPIENT_KEY = 3, ENCRYPTION_FAILED = 4;
        public final int code;

        SealException(int code) {
            super("seal error " + code);
            this.code = code;
        }
    }

    // ---- Carrier ----

    public static String invisibleString(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            int b = value & 0xff;
            sb.appendCodePoint(b < 16 ? 0xFE00 + b : 0xE0100 + b - 16);
        }
        return sb.toString();
    }

    private static int byteOf(int cp) {
        if (cp >= 0xFE00 && cp <= 0xFE0F) {
            return cp - 0xFE00;
        }
        if (cp >= 0xE0100 && cp <= 0xE01EF) {
            return cp - 0xE0100 + 16;
        }
        return -1;
    }

    public static final class Split {
        public final String cover;
        public final byte[] payload;

        Split(String cover, byte[] payload) {
            this.cover = cover;
            this.payload = payload;
        }
    }

    /**
     * Splits a message text into its visible cover and the payload hidden at its end, when there is one. The cover's
     * own variation selectors (an emoji's U+FE0F) are left in it: the payload starts at the magic.
     */
    public static Split split(CharSequence text) {
        if (text == null) {
            return null;
        }
        int end = text.length();
        int start = end;
        int count = 0;
        while (start > 0) {
            int cp = Character.codePointBefore(text, start);
            if (byteOf(cp) < 0) {
                break;
            }
            start -= Character.charCount(cp);
            count++;
        }
        if (count < 2 + 2 + 32 + 1 + 12 + 16) {
            return null;
        }
        byte[] bytes = new byte[count];
        int[] offsets = new int[count];
        for (int i = start, k = 0; i < end; k++) {
            int cp = Character.codePointAt(text, i);
            bytes[k] = (byte) byteOf(cp);
            offsets[k] = i;
            i += Character.charCount(cp);
        }
        for (int offset = 0; offset < count - 1; offset++) {
            if (bytes[offset] == MAGIC0 && bytes[offset + 1] == MAGIC1) {
                return new Split(text.subSequence(0, offsets[offset]).toString(), Arrays.copyOfRange(bytes, offset, count));
            }
        }
        return null;
    }

    /** Quick check without allocating: the magic's two selectors U+E0191 U+E015B appear somewhere. */
    public static boolean mayContainPayload(CharSequence text) {
        if (text == null) {
            return false;
        }
        int n = text.length();
        for (int i = 0; i + 3 < n; i++) {
            // U+E0191 = DB40 DD91, U+E015B = DB40 DD5B
            if (text.charAt(i) == '\uDB40' && text.charAt(i + 1) == '\uDD91' && text.charAt(i + 2) == '\uDB40' && text.charAt(i + 3) == '\uDD5B') {
                return true;
            }
        }
        return false;
    }

    /** Whether the text carries a hidden payload at all, whoever it is for. */
    public static boolean containsPayload(CharSequence text) {
        return mayContainPayload(text) && split(text) != null;
    }

    /** The text with any trailing payload removed, for copying or quoting. */
    public static String coverOnly(CharSequence text) {
        if (text == null) {
            return null;
        }
        Split s = mayContainPayload(text) ? split(text) : null;
        return s != null ? s.cover : text.toString();
    }

    // ---- Keys ----

    public static byte[] generatePrivateKey() {
        byte[] key = new byte[32];
        random.nextBytes(key);
        return key;
    }

    public static byte[] publicKey(byte[] privateKey) {
        byte[] base = new byte[32];
        base[0] = 9;
        byte[] out = new byte[32];
        scalarMult(out, privateKey, base);
        return out;
    }

    /** X25519; null for a low-order point (all-zero result), which CryptoKit refuses as well. */
    public static byte[] sharedSecret(byte[] privateKey, byte[] publicKey) {
        if (privateKey == null || publicKey == null || privateKey.length != 32 || publicKey.length != 32) {
            return null;
        }
        byte[] out = new byte[32];
        scalarMult(out, privateKey, publicKey);
        int acc = 0;
        for (byte b : out) {
            acc |= b;
        }
        return acc == 0 ? null : out;
    }

    public static byte[] sha256(byte[]... parts) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (byte[] p : parts) {
                md.update(p);
            }
            return md.digest();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static byte[] keyId(byte[] publicKey) {
        return Arrays.copyOf(sha256(publicKey), 4);
    }

    private static byte[] hmac(byte[] key, byte[]... parts) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key.length == 0 ? new byte[32] : key, "HmacSHA256"));
        for (byte[] p : parts) {
            mac.update(p);
        }
        return mac.doFinal();
    }

    private static final byte[] WRAP_INFO = "alkugram-hidden-v1 wrap".getBytes(StandardCharsets.UTF_8);

    private static byte[] wrappingKey(byte[] shared, byte[] ephemeral, byte[] recipient) throws Exception {
        byte[] prk = hmac(concat(ephemeral, recipient), shared);
        return hmac(prk, WRAP_INFO, new byte[]{1});
    }

    // ---- Seal and open ----

    private static byte[] deflate(byte[] data) {
        Deflater d = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        try {
            d.setInput(data);
            d.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            while (!d.finished()) {
                int n = d.deflate(buf);
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            d.end();
        }
    }

    private static byte[] inflate(byte[] data, int offset, int length) {
        Inflater inf = new Inflater(true);
        try {
            // A raw stream needs one extra byte past its end on some inflater versions.
            byte[] input = new byte[length + 1];
            System.arraycopy(data, offset, input, 0, length);
            inf.setInput(input);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0) {
                    if (inf.needsInput() || inf.needsDictionary()) {
                        break;
                    }
                }
                out.write(buf, 0, n);
                if (out.size() > 1 << 20) {
                    return null;
                }
            }
            return inf.finished() ? out.toByteArray() : null;
        } catch (Exception e) {
            return null;
        } finally {
            inf.end();
        }
    }

    /** The UTF-8 body content, compressed when that is shorter (only past 64 bytes, as on iOS). */
    private static byte[] content(String text, boolean[] compressed) {
        byte[] content = text.getBytes(StandardCharsets.UTF_8);
        if (content.length > 64) {
            byte[] packed = deflate(content);
            if (packed.length < content.length) {
                compressed[0] = true;
                return packed;
            }
        }
        compressed[0] = false;
        return content;
    }

    /** Encrypts `text` for the given raw 32-byte X25519 public keys (duplicates dropped), returns the payload. */
    public static byte[] seal(String text, List<byte[]> recipients) throws SealException {
        ArrayList<byte[]> unique = new ArrayList<>();
        for (byte[] key : recipients) {
            boolean seen = false;
            for (byte[] u : unique) {
                if (Arrays.equals(u, key)) {
                    seen = true;
                    break;
                }
            }
            if (!seen) {
                unique.add(key);
            }
        }
        if (unique.isEmpty()) {
            throw new SealException(SealException.NO_RECIPIENTS);
        }
        if (unique.size() > MAX_RECIPIENTS) {
            throw new SealException(SealException.TOO_MANY_RECIPIENTS);
        }
        try {
            byte[] ephemeral = generatePrivateKey();
            byte[] ephemeralPublic = publicKey(ephemeral);
            byte[] contentKey = new byte[32];
            random.nextBytes(contentKey);
            boolean[] compressed = new boolean[1];
            byte[] content = content(text, compressed);

            ByteArrayOutputStream header = new ByteArrayOutputStream();
            header.write(MAGIC0);
            header.write(MAGIC1);
            header.write(VERSION);
            header.write(compressed[0] ? 1 : 0);
            header.write(ephemeralPublic);
            header.write(unique.size());
            for (byte[] recipient : unique) {
                if (recipient == null || recipient.length != 32) {
                    throw new SealException(SealException.BAD_RECIPIENT_KEY);
                }
                byte[] shared = sharedSecret(ephemeral, recipient);
                if (shared == null) {
                    throw new SealException(SealException.BAD_RECIPIENT_KEY);
                }
                byte[] wrapping = wrappingKey(shared, ephemeralPublic, recipient);
                header.write(keyId(recipient));
                byte[] wrapped = new byte[32];
                for (int i = 0; i < 32; i++) {
                    wrapped[i] = (byte) (contentKey[i] ^ wrapping[i]);
                }
                header.write(wrapped);
            }
            byte[] aad = header.toByteArray();
            byte[] body = new byte[1 + content.length];
            body[0] = 1;
            System.arraycopy(content, 0, body, 1, content.length);
            byte[] nonce = new byte[12];
            random.nextBytes(nonce);
            byte[] box = ChaChaPoly.seal(contentKey, nonce, body, aad);
            return concat(aad, nonce, box);
        } catch (SealException e) {
            throw e;
        } catch (Exception e) {
            throw new SealException(SealException.ENCRYPTION_FAILED);
        }
    }

    /** Decrypts a payload with whichever of `privateKeys` it was sealed for; null when for none of them, or altered. */
    public static String open(byte[] data, List<byte[]> privateKeys) {
        final int fixed = 2 + 1 + 1 + 32 + 1;
        if (data == null || data.length < fixed + 12 + 16 || data[0] != MAGIC0 || data[1] != MAGIC1 || data[2] != VERSION) {
            return null;
        }
        int flags = data[3] & 0xff;
        byte[] ephemeralPublic = Arrays.copyOfRange(data, 4, 36);
        int count = data[36] & 0xff;
        int headerLength = fixed + count * 36;
        if (count == 0 || data.length < headerLength + 12 + 16) {
            return null;
        }
        byte[] header = Arrays.copyOfRange(data, 0, headerLength);
        byte[] nonce = Arrays.copyOfRange(data, headerLength, headerLength + 12);
        byte[] box = Arrays.copyOfRange(data, headerLength + 12, data.length);
        try {
            for (byte[] privateKey : privateKeys) {
                byte[] publicKey = publicKey(privateKey);
                byte[] id = keyId(publicKey);
                for (int index = 0; index < count; index++) {
                    int entry = fixed + index * 36;
                    if (data[entry] != id[0] || data[entry + 1] != id[1] || data[entry + 2] != id[2] || data[entry + 3] != id[3]) {
                        continue;
                    }
                    byte[] shared = sharedSecret(privateKey, ephemeralPublic);
                    if (shared == null) {
                        continue;
                    }
                    byte[] wrapping = wrappingKey(shared, ephemeralPublic, publicKey);
                    byte[] contentKey = new byte[32];
                    for (int i = 0; i < 32; i++) {
                        contentKey[i] = (byte) (data[entry + 4 + i] ^ wrapping[i]);
                    }
                    byte[] body = ChaChaPoly.open(contentKey, nonce, box, header);
                    if (body == null || body.length < 1 || body[0] != 1) {
                        continue;
                    }
                    byte[] content;
                    if ((flags & 1) != 0) {
                        content = inflate(body, 1, body.length - 1);
                        if (content == null) {
                            return null;
                        }
                    } else {
                        content = Arrays.copyOfRange(body, 1, body.length);
                    }
                    return new String(content, StandardCharsets.UTF_8);
                }
            }
        } catch (Exception e) {
            return null;
        }
        return null;
    }

    /** The message text to send: the cover with the sealed payload after it. */
    public static String compose(String cover, String hiddenText, List<byte[]> recipients) throws SealException {
        return cover + invisibleString(seal(hiddenText, recipients));
    }

    /** Opens a whole message text: {cover, hidden} when this device can read it, else null. */
    public static String[] reveal(CharSequence text, List<byte[]> privateKeys) {
        Split s = mayContainPayload(text) ? split(text) : null;
        if (s == null) {
            return null;
        }
        String hidden = open(s.payload, privateKeys);
        return hidden != null ? new String[]{s.cover, hidden} : null;
    }

    /** The UTF-16 length a message would take, to stay inside Telegram's limit. */
    public static int composedLength(String cover, String hiddenText, int recipientCount) {
        boolean[] compressed = new boolean[1];
        int contentLength = content(hiddenText, compressed).length;
        int bytes = 2 + 1 + 1 + 32 + 1 + recipientCount * 36 + 12 + 1 + contentLength + 16;
        return cover.length() + bytes * 2;
    }

    // ---- Verification ----

    private static final String[] FINGERPRINT_EMOJI = {
            "😀", "😎", "🤖", "👻", "🐶", "🐱", "🦊", "🐼", "🐸", "🐵", "🦁", "🐯", "🐨", "🐷", "🐙", "🦄",
            "🐝", "🦋", "🐢", "🐬", "🐳", "🦀", "🌵", "🌲", "🌻", "🌹", "🍀", "🍁", "🍄", "🌈", "⭐", "🌙",
            "☀️", "⚡", "🔥", "❄️", "🌊", "🍎", "🍋", "🍉", "🍇", "🍓", "🍒", "🍕", "🍔", "🍩", "🍪", "🎂",
            "⚽", "🏀", "🎾", "🎲", "🎯", "🎸", "🎺", "🎧", "📷", "💡", "🔑", "🔔", "🎁", "🚀", "⛵", "🚲"
    };

    /** Swift's Data.lexicographicallyPrecedes: unsigned bytes, a proper prefix comes first. */
    private static int compare(byte[] a, byte[] b) {
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int x = a[i] & 0xff, y = b[i] & 0xff;
            if (x != y) {
                return x < y ? -1 : 1;
            }
        }
        return Integer.compare(a.length, b.length);
    }

    private static byte[] joinSorted(List<byte[]> keys) {
        ArrayList<byte[]> sorted = new ArrayList<>(keys);
        Collections.sort(sorted, AlkuGramHiddenCrypto::compare);
        return concat(sorted.toArray(new byte[0][]));
    }

    /** Four emoji derived from both sides' keys. Two people see the same four only when nobody substituted a key. */
    public static String[] fingerprint(List<byte[]> first, List<byte[]> second) {
        byte[] a = joinSorted(first), b = joinSorted(second);
        byte[] pair = compare(a, b) < 0 ? concat(a, b) : concat(b, a);
        byte[] digest = sha256("alkugram-hidden-v1 fingerprint".getBytes(StandardCharsets.UTF_8), pair);
        String[] out = new String[4];
        for (int i = 0; i < 4; i++) {
            out[i] = FINGERPRINT_EMOJI[(digest[i] & 0xff) % FINGERPRINT_EMOJI.length];
        }
        return out;
    }

    static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) {
            n += p.length;
        }
        byte[] out = new byte[n];
        int o = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, o, p.length);
            o += p.length;
        }
        return out;
    }

    // ---- X25519 (TweetNaCl) ----

    private static final long[] C121665 = {0xDB41, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};

    private static void car(long[] o) {
        for (int i = 0; i < 16; i++) {
            o[i] += 1L << 16;
            long c = o[i] >> 16;
            if (i < 15) {
                o[i + 1] += c - 1;
            } else {
                o[0] += 38 * (c - 1);
            }
            o[i] -= c << 16;
        }
    }

    private static void sel(long[] p, long[] q, int b) {
        long c = ~(b - 1);
        for (int i = 0; i < 16; i++) {
            long t = c & (p[i] ^ q[i]);
            p[i] ^= t;
            q[i] ^= t;
        }
    }

    private static void pack(byte[] o, long[] n) {
        long[] m = new long[16], t = Arrays.copyOf(n, 16);
        car(t);
        car(t);
        car(t);
        for (int j = 0; j < 2; j++) {
            m[0] = t[0] - 0xffed;
            for (int i = 1; i < 15; i++) {
                m[i] = t[i] - 0xffff - ((m[i - 1] >> 16) & 1);
                m[i - 1] &= 0xffff;
            }
            m[15] = t[15] - 0x7fff - ((m[14] >> 16) & 1);
            int b = (int) ((m[15] >> 16) & 1);
            m[14] &= 0xffff;
            sel(t, m, 1 - b);
        }
        for (int i = 0; i < 16; i++) {
            o[2 * i] = (byte) (t[i] & 0xff);
            o[2 * i + 1] = (byte) ((t[i] >> 8) & 0xff);
        }
    }

    private static void unpack(long[] o, byte[] n) {
        for (int i = 0; i < 16; i++) {
            o[i] = (n[2 * i] & 0xff) + ((long) (n[2 * i + 1] & 0xff) << 8);
        }
        o[15] &= 0x7fff;
    }

    private static void add(long[] o, long[] a, long[] b) {
        for (int i = 0; i < 16; i++) o[i] = a[i] + b[i];
    }

    private static void sub(long[] o, long[] a, long[] b) {
        for (int i = 0; i < 16; i++) o[i] = a[i] - b[i];
    }

    private static void mul(long[] o, long[] a, long[] b) {
        long[] t = new long[31];
        for (int i = 0; i < 16; i++) {
            for (int j = 0; j < 16; j++) {
                t[i + j] += a[i] * b[j];
            }
        }
        for (int i = 0; i < 15; i++) {
            t[i] += 38 * t[i + 16];
        }
        System.arraycopy(t, 0, o, 0, 16);
        car(o);
        car(o);
    }

    private static void inv(long[] o, long[] i) {
        long[] c = Arrays.copyOf(i, 16);
        for (int a = 253; a >= 0; a--) {
            mul(c, c, c);
            if (a != 2 && a != 4) {
                mul(c, c, i);
            }
        }
        System.arraycopy(c, 0, o, 0, 16);
    }

    private static void scalarMult(byte[] q, byte[] n, byte[] p) {
        byte[] z = Arrays.copyOf(n, 32);
        z[31] = (byte) ((n[31] & 127) | 64);
        z[0] &= (byte) 248;
        long[] x = new long[16];
        unpack(x, p);
        long[] a = new long[16], b = Arrays.copyOf(x, 16), c = new long[16], d = new long[16], e = new long[16], f = new long[16];
        a[0] = d[0] = 1;
        for (int i = 254; i >= 0; --i) {
            int r = ((z[i >>> 3] & 0xff) >>> (i & 7)) & 1;
            sel(a, b, r);
            sel(c, d, r);
            add(e, a, c);
            sub(a, a, c);
            add(c, b, d);
            sub(b, b, d);
            mul(d, e, e);
            mul(f, a, a);
            mul(a, c, a);
            mul(c, b, e);
            add(e, a, c);
            sub(a, a, c);
            mul(b, a, a);
            sub(c, d, f);
            mul(a, c, C121665);
            add(a, a, d);
            mul(c, c, a);
            mul(a, d, f);
            mul(d, b, x);
            mul(b, e, e);
            sel(a, b, r);
            sel(c, d, r);
        }
        inv(c, c);
        mul(a, a, c);
        pack(q, a);
    }

    // ---- ChaCha20-Poly1305 (RFC 8439) ----

    static final class ChaChaPoly {
        private static int rotl(int v, int c) {
            return (v << c) | (v >>> (32 - c));
        }

        private static int le32(byte[] b, int o) {
            return (b[o] & 0xff) | (b[o + 1] & 0xff) << 8 | (b[o + 2] & 0xff) << 16 | (b[o + 3] & 0xff) << 24;
        }

        private static void block(int[] key, int counter, int[] nonce, byte[] out) {
            int[] s = {0x61707865, 0x3320646e, 0x79622d32, 0x6b206574,
                    key[0], key[1], key[2], key[3], key[4], key[5], key[6], key[7],
                    counter, nonce[0], nonce[1], nonce[2]};
            int[] w = s.clone();
            for (int i = 0; i < 10; i++) {
                qr(w, 0, 4, 8, 12);
                qr(w, 1, 5, 9, 13);
                qr(w, 2, 6, 10, 14);
                qr(w, 3, 7, 11, 15);
                qr(w, 0, 5, 10, 15);
                qr(w, 1, 6, 11, 12);
                qr(w, 2, 7, 8, 13);
                qr(w, 3, 4, 9, 14);
            }
            for (int i = 0; i < 16; i++) {
                int v = w[i] + s[i];
                out[4 * i] = (byte) v;
                out[4 * i + 1] = (byte) (v >>> 8);
                out[4 * i + 2] = (byte) (v >>> 16);
                out[4 * i + 3] = (byte) (v >>> 24);
            }
        }

        private static void qr(int[] x, int a, int b, int c, int d) {
            x[a] += x[b];
            x[d] = rotl(x[d] ^ x[a], 16);
            x[c] += x[d];
            x[b] = rotl(x[b] ^ x[c], 12);
            x[a] += x[b];
            x[d] = rotl(x[d] ^ x[a], 8);
            x[c] += x[d];
            x[b] = rotl(x[b] ^ x[c], 7);
        }

        private static int[] words(byte[] b, int count) {
            int[] w = new int[count];
            for (int i = 0; i < count; i++) {
                w[i] = le32(b, 4 * i);
            }
            return w;
        }

        static byte[] xor(byte[] key, byte[] nonce, int counter, byte[] in) {
            int[] k = words(key, 8), n = words(nonce, 3);
            byte[] out = new byte[in.length];
            byte[] ks = new byte[64];
            for (int off = 0; off < in.length; off += 64, counter++) {
                block(k, counter, n, ks);
                int len = Math.min(64, in.length - off);
                for (int i = 0; i < len; i++) {
                    out[off + i] = (byte) (in[off + i] ^ ks[i]);
                }
            }
            return out;
        }

        private static final BigInteger P = BigInteger.ONE.shiftLeft(130).subtract(BigInteger.valueOf(5));
        private static final BigInteger CLAMP = new BigInteger("0ffffffc0ffffffc0ffffffc0fffffff", 16);
        private static final BigInteger M128 = BigInteger.ONE.shiftLeft(128).subtract(BigInteger.ONE);

        private static BigInteger leNum(byte[] b, int off, int len, boolean pad) {
            byte[] be = new byte[len + 2];
            for (int i = 0; i < len; i++) {
                be[len + 1 - i] = b[off + i];
            }
            if (pad) {
                be[0] = 0;
                be[1] = 1;
            }
            return new BigInteger(1, be);
        }

        private static byte[] poly1305(byte[] otk, byte[] msg) {
            BigInteger r = leNum(otk, 0, 16, false).and(CLAMP);
            BigInteger s = leNum(otk, 16, 16, false);
            BigInteger acc = BigInteger.ZERO;
            for (int off = 0; off < msg.length; off += 16) {
                int len = Math.min(16, msg.length - off);
                BigInteger n = leNum(msg, off, len, false).setBit(8 * len);
                acc = acc.add(n).multiply(r).mod(P);
            }
            acc = acc.add(s).and(M128);
            byte[] be = acc.toByteArray();
            byte[] tag = new byte[16];
            for (int i = 0; i < 16 && i < be.length; i++) {
                tag[i] = be[be.length - 1 - i];
            }
            return tag;
        }

        private static byte[] macData(byte[] aad, byte[] ct) {
            int aadPad = (16 - aad.length % 16) % 16, ctPad = (16 - ct.length % 16) % 16;
            byte[] m = new byte[aad.length + aadPad + ct.length + ctPad + 16];
            System.arraycopy(aad, 0, m, 0, aad.length);
            System.arraycopy(ct, 0, m, aad.length + aadPad, ct.length);
            int o = aad.length + aadPad + ct.length + ctPad;
            long a = aad.length, c = ct.length;
            for (int i = 0; i < 8; i++) {
                m[o + i] = (byte) (a >>> (8 * i));
                m[o + 8 + i] = (byte) (c >>> (8 * i));
            }
            return m;
        }

        private static byte[] polyKey(byte[] key, byte[] nonce) {
            byte[] b = new byte[64];
            block(words(key, 8), 0, words(nonce, 3), b);
            return Arrays.copyOf(b, 32);
        }

        /** ciphertext ‖ tag */
        static byte[] seal(byte[] key, byte[] nonce, byte[] plain, byte[] aad) {
            byte[] ct = xor(key, nonce, 1, plain);
            byte[] tag = poly1305(polyKey(key, nonce), macData(aad, ct));
            return concat(ct, tag);
        }

        static byte[] open(byte[] key, byte[] nonce, byte[] box, byte[] aad) {
            if (box.length < 16) {
                return null;
            }
            byte[] ct = Arrays.copyOf(box, box.length - 16);
            byte[] tag = Arrays.copyOfRange(box, box.length - 16, box.length);
            byte[] expected = poly1305(polyKey(key, nonce), macData(aad, ct));
            if (!MessageDigest.isEqual(tag, expected)) {
                return null;
            }
            return xor(key, nonce, 1, ct);
        }
    }
}
