package org.telegram.messenger;

/**
 * AlkuGram: the key AlkuGram signs its "Alk" registry requests with ({@code X-Alk-Sig}, see the relay's presence.mjs),
 * the same bytes as iOS (AlkuGramClientKey.swift). Kept masked so it is not one plain string in the APK; it only keeps
 * casual clients out, anyone who takes the app apart can recover it. Rotating it means a new ALK_CLIENT_KEY on the
 * server and new builds of both apps.
 */
final class AlkuGramClientKey {

    private AlkuGramClientKey() {
    }

    private static final byte[] MASKED = {(byte) 0x19, (byte) 0xca, (byte) 0x69, (byte) 0x71, (byte) 0x6a, (byte) 0xdd, (byte) 0x2c, (byte) 0x41, (byte) 0xaa, (byte) 0x26, (byte) 0x9e, (byte) 0x59, (byte) 0x1b, (byte) 0xc7, (byte) 0xe2, (byte) 0xe9, (byte) 0x5d, (byte) 0x87, (byte) 0xad, (byte) 0x5d, (byte) 0x41, (byte) 0xf1, (byte) 0x66, (byte) 0x38, (byte) 0x86, (byte) 0x4e, (byte) 0x83, (byte) 0x5e, (byte) 0xde, (byte) 0x7f, (byte) 0xca, (byte) 0x7a};
    private static final byte[] MASK = {(byte) 0x7b, (byte) 0x38, (byte) 0x0c, (byte) 0xa7, (byte) 0xb0, (byte) 0x5f, (byte) 0x71, (byte) 0x2d, (byte) 0xd7, (byte) 0x42, (byte) 0x57, (byte) 0xf6, (byte) 0x5b, (byte) 0x3f, (byte) 0x4e, (byte) 0x48, (byte) 0x1e, (byte) 0x04, (byte) 0x1d, (byte) 0x4d, (byte) 0x15, (byte) 0x5e, (byte) 0x35, (byte) 0x52, (byte) 0x19, (byte) 0x6e, (byte) 0x11, (byte) 0x0c, (byte) 0x4d, (byte) 0x9a, (byte) 0x82, (byte) 0xc2};

    /** The key, unmasked into a fresh array; the caller should wipe it when done. */
    static byte[] bytes() {
        byte[] key = new byte[MASKED.length];
        for (int i = 0; i < key.length; i++) {
            key[i] = (byte) (MASKED[i] ^ MASK[i]);
        }
        return key;
    }
}
