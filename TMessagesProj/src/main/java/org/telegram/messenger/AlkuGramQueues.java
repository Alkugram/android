package org.telegram.messenger;

/**
 * AlkuGram's own background queues, so its network calls and file work never hold up Telegram's shared
 * {@link Utilities#globalQueue} (a serial thread: one slow request there stalls every other background task).
 */
public final class AlkuGramQueues {

    private AlkuGramQueues() {
    }

    /** Network requests of AlkuGram features (wallet, TON names, shop, hidden messages, crash reports, fonts). */
    public static final DispatchQueue net = new DispatchQueue("alkugramNet");

    /** TON lookups (Fragment numbers, usernames): they wait on rate-limited APIs for up to a minute. */
    public static final DispatchQueue ton = new DispatchQueue("alkugramTon");

    /** Small file reads and writes of AlkuGram features. */
    public static final DispatchQueue io = new DispatchQueue("alkugramIo");
}
