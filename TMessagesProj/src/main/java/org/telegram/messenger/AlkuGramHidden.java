/*
 * AlkuGram for Android: hidden messages on the app side. Port of the iOS AlkuGramHidden (build 270).
 *
 * This device's key pair per account (the private key wrapped by an Android Keystore AES key), its publication in
 * the key directory (push.alkugram.lol/keys, proven by @AlkuHelperbot's signed web view data), lookups of other
 * users' keys, the keys seen first per user (to warn when they change), the chats in hidden mode and the cover words.
 * The format itself is AlkuGramHiddenCrypto.
 */

package org.telegram.messenger;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.TextUtils;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class AlkuGramHidden {

    private AlkuGramHidden() {
    }

    public static final String DIRECTORY_URL = "https://push.alkugram.lol/keys";
    public static final String BOT_USERNAME = "AlkuHelperbot";
    private static final long REGISTRATION_INTERVAL_MS = 3L * 24 * 60 * 60 * 1000;
    private static final long LOOKUP_TTL_MS = 10L * 60 * 1000;
    public static final int MAX_RECIPIENTS = AlkuGramHiddenCrypto.MAX_RECIPIENTS;
    public static final int MAX_LENGTH = 4000;

    private static final String KEY_ENABLED = "alkugram.hidden.enabled";
    private static final String KEY_REVEAL_ON_HOLD = "alkugram.hidden.revealOnHold";
    private static final String KEY_REGISTERED = "alkugram.hidden.registeredAt.";
    private static final String KEY_PINNED = "alkugram.hidden.pinned.";
    private static final String KEY_MODE_PEERS = "alkugram.hidden.modePeers";
    private static final String KEY_COVER_POOLS = "alkugram.hidden.coverPools";
    private static final String KEY_MATCH_COVERS = "alkugram.hidden.matchCovers";
    private static final String KEY_IDENTITY = "alkugram.hidden.identity.";
    private static final String KEYSTORE_ALIAS = "alkugram.hidden.wrap";

    private static final ConcurrentHashMap<Long, List<byte[]>> privateKeysCache = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, LookupEntry> lookupCache = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, String> revealCache = new ConcurrentHashMap<>();
    private static final String NOT_FOR_US = "\u0000";
    private static final HashMap<Long, String> lastCovers = new HashMap<>();
    private static final Set<Long> registering = Collections.synchronizedSet(new HashSet<>());

    private static final class LookupEntry {
        final List<byte[]> keys;
        final long time;

        LookupEntry(List<byte[]> keys, long time) {
            this.keys = keys;
            this.time = time;
        }
    }

    private static SharedPreferences prefs() {
        return AlkuGramConfig.getPreferences();
    }

    private static void changed() {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.alkuGramHiddenChanged));
    }

    // ---- Settings ----

    /** Off removes this device's keys from the directory: nobody can send it hidden messages any more. */
    public static boolean isEnabled() {
        return prefs().getBoolean(KEY_ENABLED, true);
    }

    public static void setEnabled(boolean value) {
        prefs().edit().putBoolean(KEY_ENABLED, value).apply();
        changed();
    }

    /** Hidden texts are drawn under a spoiler until tapped, against someone looking at the screen. */
    public static boolean revealOnHold() {
        return prefs().getBoolean(KEY_REVEAL_ON_HOLD, false);
    }

    public static void setRevealOnHold(boolean value) {
        prefs().edit().putBoolean(KEY_REVEAL_ON_HOLD, value).apply();
        changed();
    }

    // ---- Cover text ----

    /** What everyone else sees instead of a hidden text, chosen by what the hidden text roughly is. */
    public enum CoverMood {
        question, laugh, agree, refuse, greeting, farewell, thanks, longText, neutral;

        /** The iOS raw value, shared storage key. */
        public String key() {
            return this == longText ? "long" : name();
        }

        public String title() {
            switch (this) {
                case question: return alkuL("На вопрос", "Question", "问题", "سؤال");
                case laugh: return alkuL("На смешное", "Something funny", "搞笑的", "شيء مضحك");
                case agree: return alkuL("Согласие", "Agreeing", "同意", "موافقة");
                case refuse: return alkuL("Отказ", "Refusing", "拒绝", "رفض");
                case greeting: return alkuL("Приветствие", "Greeting", "问候", "تحية");
                case farewell: return alkuL("Прощание", "Goodbye", "告别", "وداع");
                case thanks: return alkuL("Благодарность", "Thanks", "感谢", "شكراً");
                case longText: return alkuL("Длинный текст", "Long text", "长文本", "نص طويل");
                default: return alkuL("Остальное", "Everything else", "其他", "كل ما عدا ذلك");
            }
        }

        public List<String> defaultWords() {
            String words;
            switch (this) {
                case question: words = alkuL("хм|🤔|не знаю|сейчас гляну|а что?|дай подумать", "hmm|🤔|not sure|let me check|why?|let me think", "嗯|🤔|不确定|我看看|为什么？|让我想想", "همم|🤔|مو متأكد|خلني أشوف|ليش؟|خلني أفكر"); break;
                case laugh: words = alkuL("😂|ахах|🤣|ну ты даёшь|смешно", "😂|haha|🤣|lol|funny", "😂|哈哈|🤣|绝了|好笑", "😂|ههه|🤣|لول|مضحك"); break;
                case agree: words = alkuL("👍|ок|да|ага|договорились|хорошо", "👍|ok|yes|yeah|deal|sure", "👍|行|好|嗯|成交|没问题", "👍|تمام|نعم|آه|اتفقنا|أكيد"); break;
                case refuse: words = alkuL("не|неа|не сейчас|посмотрим|потом", "no|nah|not now|we'll see|later", "不|不了|现在不行|再看看|以后", "لا|لأ|ليس الآن|نشوف|لاحقًا"); break;
                case greeting: words = alkuL("привет|хай|👋|здарова|приветик", "hi|hey|👋|hello|yo", "嗨|嘿|👋|你好|哟", "مرحبا|أهلا|👋|سلام|يا"); break;
                case farewell: words = alkuL("пока|до связи|👋|спокойной|давай", "bye|talk later|👋|night|see ya", "拜|回头聊|👋|晚安|再见", "باي|نتواصل|👋|تصبح على خير|يلا"); break;
                case thanks: words = alkuL("спасибо|🙏|благодарю|спс", "thanks|🙏|thank you|thx", "谢谢|🙏|感谢|谢了", "شكرًا|🙏|أشكرك|ثانكس"); break;
                case longText: words = alkuL("потом расскажу|долго объяснять|понял|ладно", "tell you later|long story|got it|alright", "回头说|说来话长|懂了|好吧", "أقول لك لاحقًا|قصة طويلة|فهمت|تمام"); break;
                default: words = alkuL("ок|понял|ладно|норм|ага|хорошо", "ok|got it|alright|fine|yeah|sure", "行|懂了|好吧|还行|嗯|没问题", "تمام|فهمت|حسنًا|ماشي|آه|أكيد"); break;
            }
            return Arrays.asList(words.split("\\|"));
        }

        /** A rough guess from keywords in both Russian and English; anything unrecognised is neutral. */
        public static CoverMood of(String text) {
            final String lower = text.toLowerCase(Locale.ROOT).trim();
            final ArrayList<String> words = new ArrayList<>();
            StringBuilder current = new StringBuilder();
            for (int i = 0; i < lower.length(); ) {
                int cp = lower.codePointAt(i);
                int type = Character.getType(cp);
                boolean letter = Character.isLetter(cp) || type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK || type == Character.COMBINING_SPACING_MARK;
                if (letter) {
                    current.appendCodePoint(cp);
                } else if (current.length() > 0) {
                    words.add(current.toString());
                    current.setLength(0);
                }
                i += Character.charCount(cp);
            }
            if (current.length() > 0) {
                words.add(current.toString());
            }
            final String first = words.isEmpty() ? "" : words.get(0);
            final String firstTwo = words.size() >= 2 ? words.get(0) + " " + words.get(1) : first;
            class M {
                boolean starts(String... list) {
                    for (String w : list) {
                        if (w.contains(" ") ? firstTwo.equals(w) : first.equals(w) || (first.startsWith(w) && w.codePointCount(0, w.length()) >= 6)) {
                            return true;
                        }
                    }
                    return false;
                }

                boolean has(String... list) {
                    for (String w : list) {
                        if (lower.contains(w)) {
                            return true;
                        }
                    }
                    return false;
                }
            }
            M m = new M();
            if (m.starts("привет", "приветик", "здравствуй", "здравствуйте", "здарова", "здорово", "хай", "салют", "добрый день", "добрый вечер", "доброе утро", "hi", "hello", "hey", "yo", "good morning", "good evening", "你好", "您好", "مرحبا", "أهلا", "السلام")) {
                return greeting;
            }
            if (m.has("спокойной ночи", "до завтра", "до встречи", "до связи", "good night", "see you", "goodbye", "再见", "晚安", "مع السلامة", "إلى اللقاء") || m.starts("пока", "споки", "bye")) {
                return farewell;
            }
            if (m.has("спасиб", "благодар", "thank", "thx", "谢谢", "感谢", "شكرا") || m.starts("спс")) {
                return thanks;
            }
            if (m.has("😂", "🤣", "😆", "😹", "ахах", "хаха", "аха-ха", "lol", "lmao", "ржу", "ору", "哈哈", "هههه")) {
                return laugh;
            }
            if (lower.contains("?") || lower.contains("？") || lower.contains("؟") || m.has("吗") || m.starts("кто", "что", "чё", "че", "где", "когда", "почему", "зачем", "как", "сколько", "какой", "какая", "какое", "какие", "чей", "куда", "откуда", "можно", "who", "what", "where", "when", "why", "how", "can", "could", "would", "should", "do", "does", "did", "is", "are")) {
                return question;
            }
            if (m.starts("нет", "неа", "no", "nope", "nah", "不行", "不要") || m.has("не могу", "не буду", "не хочу", "не получится", "can't", "cannot", "won't", "لا أريد", "لن")) {
                return refuse;
            }
            if (m.starts("да", "ок", "окей", "ага", "угу", "конечно", "согласен", "согласна", "давай", "го", "хорошо", "yes", "yeah", "yep", "ok", "okay", "sure", "deal", "好的", "可以", "نعم", "حاضر") || m.has("👍", "👌")) {
                return agree;
            }
            if (graphemeCount(text) > 160) {
                return longText;
            }
            return neutral;
        }
    }

    private static int graphemeCount(String text) {
        java.text.BreakIterator it = java.text.BreakIterator.getCharacterInstance();
        it.setText(text);
        int n = 0;
        while (it.next() != java.text.BreakIterator.DONE) {
            n++;
        }
        return n;
    }

    /** On (the default), the cover pool follows what the hidden text roughly is; off, every pool is one list. */
    public static boolean matchCovers() {
        return prefs().getBoolean(KEY_MATCH_COVERS, true);
    }

    public static void setMatchCovers(boolean value) {
        prefs().edit().putBoolean(KEY_MATCH_COVERS, value).apply();
        changed();
    }

    private static JSONObject coverPools() {
        try {
            String s = prefs().getString(KEY_COVER_POOLS, null);
            return s != null ? new JSONObject(s) : new JSONObject();
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public static List<String> coverWords(CoverMood mood) {
        JSONArray stored = coverPools().optJSONArray(mood.key());
        ArrayList<String> words = new ArrayList<>();
        if (stored != null) {
            for (int i = 0; i < stored.length(); i++) {
                String w = stored.optString(i);
                if (!TextUtils.isEmpty(w)) {
                    words.add(w);
                }
            }
        }
        return words.isEmpty() ? mood.defaultWords() : words;
    }

    public static boolean isCustomCoverWords(CoverMood mood) {
        return coverPools().has(mood.key());
    }

    public static boolean hasCustomCoverWords() {
        for (CoverMood m : CoverMood.values()) {
            if (isCustomCoverWords(m)) {
                return true;
            }
        }
        return false;
    }

    /** An empty list restores the default words. */
    public static void setCoverWords(CoverMood mood, List<String> words) {
        JSONObject pools = coverPools();
        JSONArray list = new JSONArray();
        for (String w : words) {
            String t = w.trim();
            if (!t.isEmpty()) {
                list.put(t);
            }
        }
        try {
            if (list.length() == 0) {
                pools.remove(mood.key());
            } else {
                pools.put(mood.key(), list);
            }
        } catch (Exception ignore) {
        }
        prefs().edit().putString(KEY_COVER_POOLS, pools.toString()).apply();
        changed();
    }

    public static void resetCoverWords() {
        prefs().edit().remove(KEY_COVER_POOLS).apply();
        changed();
    }

    /** Some covers of the plain pool, for the "hidden mode is on" toast. */
    public static List<String> sampleCovers() {
        return coverWords(CoverMood.neutral);
    }

    /** A cover for `hiddenText` in chat `dialogId`, never the one sent there just before (unless the pool has one word). */
    public static String cover(String hiddenText, long dialogId) {
        ArrayList<String> pool = new ArrayList<>();
        if (matchCovers()) {
            pool.addAll(coverWords(CoverMood.of(hiddenText)));
        } else {
            LinkedHashSet<String> all = new LinkedHashSet<>();
            for (CoverMood mood : CoverMood.values()) {
                all.addAll(coverWords(mood));
            }
            pool.addAll(all);
        }
        synchronized (lastCovers) {
            String previous = lastCovers.get(dialogId);
            if (pool.size() > 1 && previous != null) {
                pool.remove(previous);
                while (pool.remove(previous)) {
                }
            }
            String cover = pool.isEmpty() ? "ок" : pool.get(Utilities.random.nextInt(pool.size()));
            lastCovers.put(dialogId, cover);
            return cover;
        }
    }

    // ---- Hidden mode per chat ----

    private static String modeKey(int account, long dialogId) {
        return UserConfig.getInstance(account).getClientUserId() + ":" + dialogId;
    }

    public static boolean isHiddenMode(int account, long dialogId) {
        return prefs().getStringSet(KEY_MODE_PEERS, Collections.emptySet()).contains(modeKey(account, dialogId));
    }

    public static void setHiddenMode(boolean value, int account, long dialogId) {
        HashSet<String> set = new HashSet<>(prefs().getStringSet(KEY_MODE_PEERS, Collections.emptySet()));
        if (value) {
            set.add(modeKey(account, dialogId));
        } else {
            set.remove(modeKey(account, dialogId));
        }
        prefs().edit().putStringSet(KEY_MODE_PEERS, set).apply();
        changed();
    }

    // ---- This device's keys ----

    private static SecretKey wrapKey(boolean create) throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEYSTORE_ALIAS)) {
            KeyStore.Entry entry = ks.getEntry(KEYSTORE_ALIAS, null);
            if (entry instanceof KeyStore.SecretKeyEntry) {
                return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
            }
        }
        if (!create || Build.VERSION.SDK_INT < 23) {
            return null;
        }
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(KEYSTORE_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return gen.generateKey();
    }

    private static byte[] loadPrivateKey(long userId) {
        String stored = prefs().getString(KEY_IDENTITY + userId, null);
        if (stored == null) {
            return null;
        }
        try {
            byte[] blob = Base64.decode(stored, Base64.NO_WRAP);
            SecretKey key = wrapKey(false);
            if (key == null || blob.length < 12 + 16) {
                return null;
            }
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, blob, 0, 12));
            byte[] raw = c.doFinal(blob, 12, blob.length - 12);
            return raw.length == 32 ? raw : null;
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    private static boolean storePrivateKey(byte[] raw, long userId) {
        try {
            SecretKey key = wrapKey(true);
            if (key == null) {
                return false;
            }
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = c.getIV();
            byte[] ct = c.doFinal(raw);
            byte[] blob = AlkuGramHiddenCrypto.concat(iv, ct);
            prefs().edit().putString(KEY_IDENTITY + userId, Base64.encodeToString(blob, Base64.NO_WRAP)).commit();
            return true;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    private static long userId(int account) {
        return UserConfig.getInstance(account).getClientUserId();
    }

    /** The account's private key on this device, made on first use. */
    public static synchronized byte[] identity(int account) {
        long userId = userId(account);
        if (userId == 0) {
            return null;
        }
        List<byte[]> cached = privateKeysCache.get(userId);
        if (cached != null && !cached.isEmpty()) {
            return cached.get(0);
        }
        byte[] key = loadPrivateKey(userId);
        if (key == null) {
            byte[] created = AlkuGramHiddenCrypto.generatePrivateKey();
            if (storePrivateKey(created, userId)) {
                key = created;
                prefs().edit().remove(KEY_REGISTERED + userId).apply();
            }
        }
        if (key != null) {
            privateKeysCache.put(userId, Collections.singletonList(key));
            revealCache.clear();
        }
        return key;
    }

    public static byte[] publicKey(int account) {
        byte[] id = identity(account);
        return id != null ? AlkuGramHiddenCrypto.publicKey(id) : null;
    }

    /** The keys this device can open payloads with. Never creates one: opening runs during message layout. */
    public static List<byte[]> privateKeys(int account) {
        long userId = userId(account);
        List<byte[]> cached = privateKeysCache.get(userId);
        if (cached != null) {
            return cached;
        }
        byte[] key = loadPrivateKey(userId);
        List<byte[]> keys = key != null ? Collections.singletonList(key) : Collections.emptyList();
        privateKeysCache.put(userId, keys);
        return keys;
    }

    // ---- Reading ----

    /** {cover, hidden} of a message this device can read, or null. Cached per text, cheap to call from layout. */
    public static String[] reveal(int account, CharSequence text) {
        if (!AlkuGramHiddenCrypto.mayContainPayload(text)) {
            return null;
        }
        String s = text.toString();
        String cacheKey = userId(account) + ":" + s;
        String cached = revealCache.get(cacheKey);
        if (cached != null) {
            if (NOT_FOR_US.equals(cached)) {
                return null;
            }
            return new String[]{AlkuGramHiddenCrypto.coverOnly(s), cached};
        }
        String[] result = AlkuGramHiddenCrypto.reveal(s, privateKeys(account));
        if (revealCache.size() > 2000) {
            revealCache.clear();
        }
        revealCache.put(cacheKey, result != null ? result[1] : NOT_FOR_US);
        return result;
    }

    public static boolean containsPayload(CharSequence text) {
        return AlkuGramHiddenCrypto.containsPayload(text);
    }

    public static String coverOnly(CharSequence text) {
        return AlkuGramHiddenCrypto.coverOnly(text);
    }

    public static final String SHOWN_PREFIX = "🤫 ";

    /** What a bubble shows for a message text: "🤫 " + the hidden text, the cover alone, or the text untouched. */
    public static CharSequence displayText(int account, CharSequence text) {
        if (!AlkuGramHiddenCrypto.mayContainPayload(text)) {
            return text;
        }
        String[] revealed = reveal(account, text);
        if (revealed != null) {
            return SHOWN_PREFIX + revealed[1];
        }
        return coverOnly(text);
    }

    /** The chat list's line for a message text. */
    public static CharSequence previewText(int account, CharSequence text) {
        if (!AlkuGramHiddenCrypto.mayContainPayload(text)) {
            return text;
        }
        String[] revealed = reveal(account, text);
        if (revealed != null) {
            return revealOnHold() ? alkuL("🤫 Скрытое сообщение", "🤫 Hidden message", "🤫 隐藏消息", "🤫 رسالة مخفية") : SHOWN_PREFIX + revealed[1];
        }
        return coverOnly(text);
    }

    /** What copying gives: the revealed text or the cover, never the payload. */
    public static String copyText(int account, CharSequence text) {
        String[] revealed = reveal(account, text);
        return revealed != null ? revealed[1] : coverOnly(text);
    }

    // ---- Writing ----

    /** The message text to send, or null when it would not fit into one message or a key is malformed. */
    public static String compose(String cover, String hiddenText, List<byte[]> recipients) {
        if (AlkuGramHiddenCrypto.composedLength(cover, hiddenText, recipients.size()) > MAX_LENGTH) {
            return null;
        }
        try {
            return AlkuGramHiddenCrypto.compose(cover, hiddenText, recipients);
        } catch (Exception e) {
            return null;
        }
    }

    // ---- Directory ----

    private static final class Http {
        int status;
        String body;
    }

    private static Http post(String path, JSONObject body) {
        Http h = new Http();
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(DIRECTORY_URL + path).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestMethod("POST");
            c.setUseCaches(false);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            OutputStream out = c.getOutputStream();
            out.write(body.toString().getBytes("UTF-8"));
            out.close();
            h.status = c.getResponseCode();
            InputStream in = h.status >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in != null) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int r; (r = in.read(buf)) != -1; ) bo.write(buf, 0, r);
                in.close();
                h.body = bo.toString("UTF-8");
            }
        } catch (Exception e) {
            FileLog.e(e);
            h.status = 0;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
        return h;
    }

    public interface StringCallback {
        void run(String value);
    }

    public interface BoolCallback {
        void run(boolean value);
    }

    public interface KeysCallback {
        void run(HashMap<Long, List<byte[]>> keys);
    }

    /** Lowercase hex of a raw 32-byte key. Telegram signs this as the web view's start_param. */
    static String keyStartParam(byte[] publicKey) {
        char[] hex = new char[publicKey.length * 2];
        char[] digits = "0123456789abcdef".toCharArray();
        for (int i = 0; i < publicKey.length; i++) {
            int value = publicKey[i] & 0xff;
            hex[i * 2] = digits[value >>> 4];
            hex[i * 2 + 1] = digits[value & 0x0f];
        }
        return new String(hex);
    }

    /**
     * Signed @AlkuHelperbot web view data for the account (any thread), which the key directory and the "Alk" registry
     * accept as proof. {@code startParam} may be null (the registry needs none).
     */
    static void signedInitData(int account, String startParam, StringCallback done) {
        AndroidUtilities.runOnUIThread(() -> MessagesController.getInstance(account).getUserNameResolver().resolve(BOT_USERNAME, botId -> {
            TLRPC.User bot = botId != null ? MessagesController.getInstance(account).getUser(botId) : null;
            if (bot == null) {
                FileLog.d("AlkuGramHidden: bot not found");
                done.run(null);
                return;
            }
            // An inline-button web view carries init data; a keyboard-button ("simple") one does not.
            TLRPC.TL_messages_requestWebView req = new TLRPC.TL_messages_requestWebView();
            req.peer = MessagesController.getInputPeer(bot);
            req.bot = MessagesController.getInstance(account).getInputUser(bot);
            req.url = DIRECTORY_URL + "/auth";
            req.flags |= org.telegram.tgnet.TLObject.FLAG_1;
            if (startParam != null) {
                req.start_param = startParam;
                req.flags |= org.telegram.tgnet.TLObject.FLAG_3;
            }
            req.platform = "android";
            ConnectionsManager.getInstance(account).sendRequest(req, (res, err) -> {
                String initData = res instanceof TLRPC.TL_webViewResultUrl ? initData(((TLRPC.TL_webViewResultUrl) res).url) : null;
                FileLog.d("AlkuGramHidden: web view init data " + (initData == null ? "missing" + (err != null ? " " + err.text : "") : "present"));
                done.run(initData);
            });
        }));
    }

    /** The raw tgWebAppData of a mini app URL's fragment, percent-decoded once. */
    static String initData(String url) {
        if (url == null) {
            return null;
        }
        int hash = url.indexOf('#');
        if (hash < 0) {
            return null;
        }
        for (String part : url.substring(hash + 1).split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0 && "tgWebAppData".equals(part.substring(0, eq))) {
                String value = Uri.decode(part.substring(eq + 1));
                return TextUtils.isEmpty(value) ? null : value;
            }
        }
        return null;
    }

    /** Publishes this device's key, at most every few days (or now, with force). Calls back with whether it's there. */
    public static void registerIfNeeded(int account, boolean force, BoolCallback done) {
        final BoolCallback cb = value -> {
            if (done != null) {
                AndroidUtilities.runOnUIThread(() -> done.run(value));
            }
        };
        if (!isEnabled() || !UserConfig.getInstance(account).isClientActivated()) {
            cb.run(false);
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            byte[] pub = publicKey(account);
            if (pub == null) {
                cb.run(false);
                return;
            }
            final long uid = userId(account);
            final String publicKey = Base64.encodeToString(pub, Base64.NO_WRAP);
            String stored = prefs().getString(KEY_REGISTERED + uid, null);
            if (!force && stored != null) {
                try {
                    JSONObject o = new JSONObject(stored);
                    if (publicKey.equals(o.optString("key")) && System.currentTimeMillis() - o.optLong("time") < REGISTRATION_INTERVAL_MS) {
                        cb.run(true);
                        return;
                    }
                } catch (Exception ignore) {
                }
            }
            if (!force && !registering.add(uid)) {
                cb.run(false);
                return;
            }
            signedInitData(account, keyStartParam(pub), initData -> Utilities.globalQueue.postRunnable(() -> {
                try {
                    if (initData == null) {
                        cb.run(false);
                        return;
                    }
                    JSONObject body = new JSONObject();
                    body.put("initData", initData);
                    body.put("publicKey", publicKey);
                    Http h = post("/register", body);
                    FileLog.d("AlkuGramHidden: register status " + h.status);
                    if (h.status == 204) {
                        JSONObject o = new JSONObject();
                        o.put("key", publicKey);
                        o.put("time", System.currentTimeMillis());
                        prefs().edit().putString(KEY_REGISTERED + uid, o.toString()).apply();
                        lookupCache.remove(uid);
                    }
                    cb.run(h.status == 204);
                } catch (Exception e) {
                    FileLog.e(e);
                    cb.run(false);
                } finally {
                    registering.remove(uid);
                }
            }));
        });
    }

    /** At startup: every activated account, at most every few days each. */
    public static void registerAllIfNeeded() {
        if (!isEnabled()) {
            return;
        }
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                registerIfNeeded(a, false, null);
            }
        }
    }

    /** Removes this device's key from the directory (hidden messages turned off). */
    public static void unregister(int account, BoolCallback done) {
        final BoolCallback cb = value -> {
            if (done != null) {
                AndroidUtilities.runOnUIThread(() -> done.run(value));
            }
        };
        Utilities.globalQueue.postRunnable(() -> {
            List<byte[]> keys = privateKeys(account);
            if (keys.isEmpty()) {
                cb.run(true);
                return;
            }
            final long uid = userId(account);
            final byte[] rawPublicKey = AlkuGramHiddenCrypto.publicKey(keys.get(0));
            final String publicKey = Base64.encodeToString(rawPublicKey, Base64.NO_WRAP);
            signedInitData(account, keyStartParam(rawPublicKey), initData -> Utilities.globalQueue.postRunnable(() -> {
                try {
                    if (initData == null) {
                        cb.run(false);
                        return;
                    }
                    JSONObject body = new JSONObject();
                    body.put("initData", initData);
                    body.put("publicKey", publicKey);
                    Http h = post("/remove", body);
                    if (h.status == 204) {
                        prefs().edit().remove(KEY_REGISTERED + uid).apply();
                        lookupCache.remove(uid);
                    }
                    cb.run(h.status == 204);
                } catch (Exception e) {
                    cb.run(false);
                }
            }));
        });
    }

    public static void unregisterAll() {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                unregister(a, null);
            }
        }
    }

    /** Published device keys of these users (raw 32-byte keys), on the UI thread. Users without keys are absent. */
    public static void lookup(List<Long> userIds, boolean force, KeysCallback done) {
        Utilities.globalQueue.postRunnable(() -> {
            long now = System.currentTimeMillis();
            HashMap<Long, List<byte[]>> result = new HashMap<>();
            ArrayList<Long> missing = new ArrayList<>();
            for (Long id : new LinkedHashSet<>(userIds)) {
                LookupEntry e = lookupCache.get(id);
                if (!force && e != null && now - e.time < LOOKUP_TTL_MS) {
                    if (!e.keys.isEmpty()) {
                        result.put(id, e.keys);
                    }
                } else {
                    missing.add(id);
                }
            }
            for (int off = 0; off < missing.size(); off += 200) {
                List<Long> chunk = missing.subList(off, Math.min(off + 200, missing.size()));
                try {
                    JSONArray ids = new JSONArray();
                    for (Long id : chunk) {
                        ids.put(String.valueOf(id));
                    }
                    JSONObject body = new JSONObject();
                    body.put("ids", ids);
                    Http h = post("/lookup", body);
                    if (h.status != 200 || h.body == null) {
                        continue;
                    }
                    JSONObject json = new JSONObject(h.body);
                    HashMap<Long, List<byte[]>> found = new HashMap<>();
                    Iterator<String> it = json.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        JSONArray arr = json.optJSONArray(k);
                        if (arr == null) {
                            continue;
                        }
                        ArrayList<byte[]> keys = new ArrayList<>();
                        for (int i = 0; i < arr.length(); i++) {
                            try {
                                byte[] b = Base64.decode(arr.optString(i), Base64.DEFAULT);
                                if (b.length == 32) {
                                    keys.add(b);
                                }
                            } catch (Exception ignore) {
                            }
                        }
                        try {
                            found.put(Long.parseLong(k), keys);
                        } catch (Exception ignore) {
                        }
                    }
                    long t = System.currentTimeMillis();
                    for (Long id : chunk) {
                        List<byte[]> keys = found.get(id);
                        lookupCache.put(id, new LookupEntry(keys != null ? keys : Collections.emptyList(), t));
                        if (keys != null && !keys.isEmpty()) {
                            result.put(id, keys);
                        }
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
            AndroidUtilities.runOnUIThread(() -> done.run(result));
        });
    }

    // ---- Key changes ----

    private static JSONObject pinned(int account) {
        try {
            String s = prefs().getString(KEY_PINNED + userId(account), null);
            return s != null ? new JSONObject(s) : new JSONObject();
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** The user's keys never seen for them before (empty on first sight, which pins them). */
    public static List<byte[]> newKeys(int account, long userId, List<byte[]> keys) {
        JSONObject pinned = pinned(account);
        JSONArray known = pinned.optJSONArray(String.valueOf(userId));
        if (known == null || known.length() == 0) {
            trust(account, userId, keys);
            return Collections.emptyList();
        }
        HashSet<String> set = new HashSet<>();
        for (int i = 0; i < known.length(); i++) {
            set.add(known.optString(i));
        }
        ArrayList<byte[]> fresh = new ArrayList<>();
        for (byte[] k : keys) {
            if (!set.contains(Base64.encodeToString(k, Base64.NO_WRAP))) {
                fresh.add(k);
            }
        }
        return fresh;
    }

    /** Accepts a user's current keys as known (after the user was told about the change, or verified them). */
    public static void trust(int account, long userId, List<byte[]> keys) {
        JSONObject pinned = pinned(account);
        JSONArray arr = new JSONArray();
        for (byte[] k : keys) {
            arr.put(Base64.encodeToString(k, Base64.NO_WRAP));
        }
        try {
            pinned.put(String.valueOf(userId), arr);
        } catch (Exception ignore) {
        }
        prefs().edit().putString(KEY_PINNED + userId(account), pinned.toString()).apply();
    }

    /** Four emoji both people compare to be sure no key was substituted. */
    public static String[] fingerprint(int account, List<byte[]> ownKeys, List<byte[]> peerKeys) {
        ArrayList<byte[]> own = new ArrayList<>(ownKeys);
        byte[] mine = publicKey(account);
        if (mine != null) {
            boolean has = false;
            for (byte[] k : own) {
                if (Arrays.equals(k, mine)) {
                    has = true;
                    break;
                }
            }
            if (!has) {
                own.add(mine);
            }
        }
        return AlkuGramHiddenCrypto.fingerprint(own, peerKeys);
    }
}
