/*
 * AlkuGram for Android (paid): write to a group as another account signed in to this app, without switching to it
 * (iOS AlkuGramSendAsAccount.swift).
 *
 * The chat screen stays the current ("host") account's: only the composer's messages are sent by the chosen account's
 * own SendMessagesHelper, so they go out from it and come back into the host's chat as ordinary incoming messages.
 * The choice is kept per host account and chat.
 *
 * Scope: groups only (supergroups and basic groups), as on iOS. Private chats would need the user mapped per account
 * and channels admin rights; neither is supported yet.
 *
 * It is a Stars subscription to @AlkuHelperbot: without one the other accounts show in the "Send as" menu locked, with
 * an offer to subscribe. The offer's price and invoice link come from the AlkuGram service (GET /v1/sendas/config,
 * set in Админка); the subscription itself is checked on the device from every signed-in account's Stars
 * subscriptions.
 */

package org.telegram.messenger;

import android.app.Activity;
import android.text.TextUtils;

import org.json.JSONObject;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.telegram.messenger.AlkuGramLang.alkuL;

public final class AlkuGramSendAsAccount {

    /** @AlkuHelperbot, which issues the invoices and answers their checkout. */
    public static final long BOT_USER_ID = 8923785049L;
    /** Telegram user ids of AlkuGram's owner (@alkury): the feature without paying on any device signed in to one. */
    private static final long[] OWNER_USER_IDS = {1075370548L};

    private static final String STORE_KEY = "alkugram.sendAsAccount.v1";
    private static final String UNTIL_KEY = "alkugram.sendAsAccount.subscriptionUntil";
    /** Debug builds only: `adb shell` + edit of alkugramconfig, or set from a debugger. */
    private static final String DEBUG_UNLOCK_KEY = "alkugram.sendAsAccount.debugUnlock";

    private AlkuGramSendAsAccount() {
    }

    /** Another signed-in account that may write to the chat. */
    public static final class Candidate {
        public final int account;
        public final TLRPC.User user;

        Candidate(int account, TLRPC.User user) {
            this.account = account;
            this.user = user;
        }
    }

    public static final class Config {
        public final boolean enabled;
        public final long priceStars;
        public final int periodDays;
        public final String link;

        Config(boolean enabled, long priceStars, int periodDays, String link) {
            this.enabled = enabled;
            this.priceStars = priceStars;
            this.periodDays = periodDays;
            this.link = link;
        }
    }

    // region Scope

    /** Supergroups and basic groups (not channels, not channels' direct messages). */
    public static boolean isSupportedChat(TLRPC.Chat chat) {
        if (chat == null || ChatObject.isMonoForum(chat)) {
            return false;
        }
        return !ChatObject.isChannel(chat) || chat.megagroup;
    }

    /** Whether an account may write to the group, judged from its own copy of it (a muted member is still offered). */
    private static boolean canPost(TLRPC.Chat chat) {
        return isSupportedChat(chat) && !ChatObject.isNotInChat(chat);
    }

    private static boolean isOtherAccount(int host, int account) {
        return account != host && UserConfig.getInstance(account).isClientActivated()
            && !ConnectionsManager.getInstance(account).isTestBackend();
    }

    /** The other signed-in accounts that are members of the group, in the app's order. Result on the main thread. */
    public static void loadCandidates(int host, long dialogId, Utilities.Callback<ArrayList<Candidate>> done) {
        final TLRPC.Chat hostChat = MessagesController.getInstance(host).getChat(-dialogId);
        if (dialogId >= 0 || !isSupportedChat(hostChat)) {
            done.run(new ArrayList<>());
            return;
        }
        final long chatId = -dialogId;
        Utilities.globalQueue.postRunnable(() -> {
            final ArrayList<Candidate> result = new ArrayList<>();
            final HashMap<Integer, TLRPC.Chat> loadedChats = new HashMap<>();
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                if (!isOtherAccount(host, a)) {
                    continue;
                }
                TLRPC.Chat chat = MessagesController.getInstance(a).getChat(chatId);
                if (chat == null) {
                    // The other account's chats are not in memory until it is used: read its copy from its storage.
                    try {
                        chat = MessagesStorage.getInstance(a).getChatSync(chatId);
                    } catch (Exception e) {
                        FileLog.e(e);
                    }
                    if (chat != null) {
                        loadedChats.put(a, chat);
                    }
                }
                final TLRPC.User user = UserConfig.getInstance(a).getCurrentUser();
                if (user != null && canPost(chat)) {
                    result.add(new Candidate(a, user));
                }
            }
            AndroidUtilities.runOnUIThread(() -> {
                for (HashMap.Entry<Integer, TLRPC.Chat> entry : loadedChats.entrySet()) {
                    MessagesController.getInstance(entry.getKey()).putChat(entry.getValue(), true);
                }
                done.run(result);
            });
        });
    }

    /** The account index signed in as {@code userId} other than {@code host}, or -1. */
    public static int otherAccountOfUser(int host, long userId) {
        if (userId == 0) {
            return -1;
        }
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (a != host && UserConfig.getInstance(a).isClientActivated() && UserConfig.getInstance(a).getClientUserId() == userId) {
                return a;
            }
        }
        return -1;
    }

    /** The host's copy of the user (it carries the host's access hash for the avatar), else the account's own. */
    public static TLRPC.User userFor(int host, long userId) {
        final TLRPC.User user = MessagesController.getInstance(host).getUser(userId);
        if (user != null) {
            return user;
        }
        final int account = otherAccountOfUser(host, userId);
        return account < 0 ? null : UserConfig.getInstance(account).getCurrentUser();
    }

    // endregion

    // region Choice

    private static String entryKey(int host, long dialogId) {
        return UserConfig.getInstance(host).getClientUserId() + ":" + dialogId;
    }

    private static JSONObject entries() {
        try {
            return new JSONObject(AlkuGramConfig.getPreferences().getString(STORE_KEY, "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public static long selectedUserId(int host, long dialogId) {
        return entries().optLong(entryKey(host, dialogId), 0);
    }

    /** {@code userId} 0 (or the host's own) goes back to the host account. */
    public static void setSelectedUserId(int host, long dialogId, long userId) {
        final JSONObject entries = entries();
        final String key = entryKey(host, dialogId);
        try {
            if (userId != 0 && userId != UserConfig.getInstance(host).getClientUserId()) {
                entries.put(key, userId);
            } else {
                entries.remove(key);
            }
        } catch (Exception ignore) {
        }
        AlkuGramConfig.getPreferences().edit().putString(STORE_KEY, entries.toString()).apply();
        notifyChanged();
    }

    /** Group chats open on screen, per host account: only their composers send as another account. */
    private static final HashMap<String, Integer> openChats = new HashMap<>();

    public static void chatOpened(int host, long dialogId) {
        final String key = host + ":" + dialogId;
        final Integer count = openChats.get(key);
        openChats.put(key, count == null ? 1 : count + 1);
    }

    public static void chatClosed(int host, long dialogId) {
        final String key = host + ":" + dialogId;
        final Integer count = openChats.get(key);
        if (count == null || count <= 1) {
            openChats.remove(key);
        } else {
            openChats.put(key, count - 1);
        }
    }

    /**
     * The account that sends instead of the host in this group, or -1: chosen, still signed in and a member, and the
     * subscription is live. Main thread.
     */
    public static int activeTarget(int host, long dialogId) {
        if (dialogId >= 0 || !openChats.containsKey(host + ":" + dialogId) || !isUnlocked()) {
            return -1;
        }
        final int account = otherAccountOfUser(host, selectedUserId(host, dialogId));
        if (account < 0 || ConnectionsManager.getInstance(account).isTestBackend()) {
            return -1;
        }
        return canPost(MessagesController.getInstance(account).getChat(-dialogId)) ? account : -1;
    }

    /** The "send as" the composer shows while another account is chosen, or null. */
    public static TLRPC.Peer activePeer(int host, long dialogId) {
        final int account = activeTarget(host, dialogId);
        if (account < 0) {
            return null;
        }
        final TLRPC.TL_peerUser peer = new TLRPC.TL_peerUser();
        peer.user_id = UserConfig.getInstance(account).getClientUserId();
        return peer;
    }

    /**
     * The "Send as" list with the other accounts right under the host's own row, above the channels; {@code server}
     * when there are none. With no list from the server (private groups, basic groups) it starts from the host alone.
     */
    public static TLRPC.TL_channels_sendAsPeers merge(int host, TLRPC.TL_channels_sendAsPeers server, ArrayList<Candidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return server;
        }
        final long hostUserId = UserConfig.getInstance(host).getClientUserId();
        final TLRPC.TL_channels_sendAsPeers merged = new TLRPC.TL_channels_sendAsPeers();
        if (server != null) {
            merged.peers.addAll(server.peers);
            merged.chats.addAll(server.chats);
            merged.users.addAll(server.users);
        }
        int insertIndex = -1;
        for (int i = 0; i < merged.peers.size(); i++) {
            final TLRPC.Peer peer = merged.peers.get(i).peer;
            if (peer != null && peer.user_id == hostUserId) {
                insertIndex = i;
                break;
            }
        }
        if (insertIndex < 0) {
            final TLRPC.TL_sendAsPeer self = new TLRPC.TL_sendAsPeer();
            self.peer = new TLRPC.TL_peerUser();
            self.peer.user_id = hostUserId;
            merged.peers.add(0, self);
            insertIndex = 0;
        }
        insertIndex++;
        for (Candidate candidate : candidates) {
            boolean present = false;
            for (TLRPC.TL_sendAsPeer existing : merged.peers) {
                if (existing.peer != null && existing.peer.user_id == candidate.user.id) {
                    present = true;
                    break;
                }
            }
            if (present) {
                continue;
            }
            final TLRPC.TL_sendAsPeer row = new TLRPC.TL_sendAsPeer();
            row.peer = new TLRPC.TL_peerUser();
            row.peer.user_id = candidate.user.id;
            merged.peers.add(insertIndex++, row);
        }
        return merged.peers.size() > 1 ? merged : null;
    }

    /** The subtitle of another account's row in the menu. */
    public static String subtitle(boolean locked) {
        return locked
            ? alkuL("другой аккаунт · по подписке", "another account · subscription", "其他账号 · 订阅", "حساب آخر · اشتراك")
            : alkuL("другой аккаунт", "another account", "其他账号", "حساب آخر");
    }

    // endregion

    // region Sending

    private static boolean routing;

    /**
     * Called first by SendMessagesHelper.sendMessage(params) of the host: with another account chosen in this group,
     * that account's helper sends the message instead and true is returned. Forwards, inline results (their query is
     * the host's), quick replies, retries and story replies stay on the host.
     */
    public static boolean routeSend(int host, SendMessagesHelper.SendMessageParams params) {
        if (routing || params == null || params.peer >= 0 || params.retryMessageObject != null || params.sendingStory != null || params.replyToStoryItem != null
                || params.quick_reply_shortcut != null || params.quick_reply_shortcut_id != 0
                || params.params != null && params.params.containsKey("query_id")) {
            return false;
        }
        final SendMessageChatArguments arguments = params.sendMessageChatArguments;
        if (arguments != null && (arguments.welcomeMessageChatId != 0 || arguments.quickReplyShortcut != null || arguments.quickReplyShortcutId != 0)) {
            return false;
        }
        final int target = activeTarget(host, params.peer);
        if (target < 0) {
            return false;
        }
        // A reply keeps its message id in supergroups (one id space for everyone); a basic group numbers its messages
        // per account, so a reply there is dropped rather than pointed at an unrelated message.
        if (!ChatObject.isChannel(MessagesController.getInstance(host).getChat(-params.peer))) {
            params.replyToMsg = null;
            params.replyToTopMsg = null;
            params.replyQuote = null;
        }
        // The send animation is the host chat's; the message shows up there as an incoming one.
        params.sendAnimationData = null;
        routing = true;
        try {
            SendMessagesHelper.getInstance(target).sendMessage(params);
        } finally {
            routing = false;
        }
        watchFailures(host, target);
        return true;
    }

    private static final HashMap<Integer, Long> watchUntil = new HashMap<>();
    private static final HashMap<Integer, NotificationCenter.NotificationCenterDelegate> watchers = new HashMap<>();

    /**
     * Reports, once per send burst, a message of the target that failed to send (it sits failed in the target's own
     * chat, which the host's screen does not show). Watches the target's send errors for two minutes.
     */
    private static void watchFailures(int host, int target) {
        watchUntil.put(target, System.currentTimeMillis() + 120_000L);
        if (watchers.containsKey(target)) {
            return;
        }
        final NotificationCenter.NotificationCenterDelegate delegate = new NotificationCenter.NotificationCenterDelegate() {
            @Override
            public void didReceivedNotification(int id, int account, Object... args) {
                if (id != NotificationCenter.messageSendError) {
                    return;
                }
                final Long until = watchUntil.get(target);
                stopWatching(target);
                if (until == null || until < System.currentTimeMillis()) {
                    return;
                }
                final TLRPC.User user = UserConfig.getInstance(target).getCurrentUser();
                final String title = user == null ? "" : UserObject.getFirstName(user);
                try {
                    BulletinFactory.global().createSimpleBulletin(R.raw.error, alkuL("Не удалось отправить от " + title, "Could not send as " + title, "无法以 " + title + " 身份发送", "تعذّر الإرسال باسم " + title)).show();
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        };
        watchers.put(target, delegate);
        NotificationCenter.getInstance(target).addObserver(delegate, NotificationCenter.messageSendError);
        AndroidUtilities.runOnUIThread(() -> {
            final Long until = watchUntil.get(target);
            if (until != null && until <= System.currentTimeMillis() + 1000) {
                stopWatching(target);
            }
        }, 121_000L);
    }

    private static void stopWatching(int target) {
        final NotificationCenter.NotificationCenterDelegate delegate = watchers.remove(target);
        watchUntil.remove(target);
        if (delegate != null) {
            NotificationCenter.getInstance(target).removeObserver(delegate, NotificationCenter.messageSendError);
        }
    }

    // endregion

    // region Subscription

    private static Config config;
    private static boolean loaded;
    private static final ArrayList<Runnable> listeners = new ArrayList<>();

    /** Runs (main thread) when the subscription, its offer or a choice changes. */
    public static void addListener(Runnable listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public static void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    private static void notifyChanged() {
        for (Runnable listener : new ArrayList<>(listeners)) {
            listener.run();
        }
    }

    public static boolean isUnlocked() {
        if (BuildVars.DEBUG_PRIVATE_VERSION && AlkuGramConfig.getPreferences().getBoolean(DEBUG_UNLOCK_KEY, false)) {
            return true;
        }
        final long until = AlkuGramConfig.getPreferences().getLong(UNTIL_KEY, 0);
        return until > System.currentTimeMillis() / 1000L;
    }

    public static void ensureLoaded() {
        if (!loaded) {
            loaded = true;
            refreshConfig();
            refresh();
        }
    }

    /** The offer: on/off, price and invoice link, as the admin set them. */
    public static void refreshConfig() {
        AlkuGramShopApi.get("/v1/sendas/config", null, (result, error, code) -> {
            if (result == null) {
                config = null;
            } else {
                final long price = result.optLong("price", 0);
                final String link = result.optString("link", "");
                config = new Config(result.optBoolean("enabled", false) && price > 0, price, result.optInt("period_days", 30), TextUtils.isEmpty(link) || "null".equals(link) ? null : link);
            }
            notifyChanged();
        });
    }

    /**
     * Re-reads every signed-in account's Stars subscriptions: a live subscription to the bot in any of them unlocks
     * the feature for the whole app; a cancelled one still runs to its end.
     */
    public static void refresh() {
        final ArrayList<Integer> accounts = new ArrayList<>();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated() && !ConnectionsManager.getInstance(a).isTestBackend()) {
                final long userId = UserConfig.getInstance(a).getClientUserId();
                for (long owner : OWNER_USER_IDS) {
                    if (userId == owner) {
                        storeUntil(Integer.MAX_VALUE);
                        return;
                    }
                }
                accounts.add(a);
            }
        }
        if (accounts.isEmpty()) {
            storeUntil(0);
            return;
        }
        final AtomicInteger remaining = new AtomicInteger(accounts.size());
        final AtomicLong until = new AtomicLong(0);
        for (int account : accounts) {
            loadSubscriptions(account, "", 0, value -> {
                until.accumulateAndGet(value, Math::max);
                if (remaining.decrementAndGet() == 0) {
                    AndroidUtilities.runOnUIThread(() -> storeUntil(until.get()));
                }
            });
        }
    }

    /** The latest until_date of the account's subscriptions to the bot, over a few pages. Any thread. */
    private static void loadSubscriptions(int account, String offset, int page, Utilities.Callback<Long> done) {
        final TL_stars.TL_getStarsSubscriptions req = new TL_stars.TL_getStarsSubscriptions();
        req.peer = new TLRPC.TL_inputPeerSelf();
        req.offset = offset;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (!(response instanceof TL_stars.StarsStatus)) {
                done.run(0L);
                return;
            }
            final TL_stars.StarsStatus status = (TL_stars.StarsStatus) response;
            long until = 0;
            for (TL_stars.StarsSubscription subscription : status.subscriptions) {
                if (subscription != null && subscription.peer != null && subscription.peer.user_id == BOT_USER_ID) {
                    until = Math.max(until, subscription.until_date);
                }
            }
            if (until == 0 && !TextUtils.isEmpty(status.subscriptions_next_offset) && page < 4) {
                loadSubscriptions(account, status.subscriptions_next_offset, page + 1, done);
            } else {
                done.run(until);
            }
        });
    }

    private static void storeUntil(long until) {
        AlkuGramConfig.getPreferences().edit().putLong(UNTIL_KEY, until).apply();
        notifyChanged();
    }

    /** Offers the subscription: its price from the AlkuGram service, paid through the invoice link (a Stars subscription sheet). */
    public static void presentOffer(BaseFragment fragment) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        final Activity activity = fragment.getParentActivity();
        final String title = alkuL("Писать от других аккаунтов", "Write as other accounts", "以其他账号发言", "الكتابة بحسابات أخرى");
        final Config current = config;
        if (current == null || !current.enabled || TextUtils.isEmpty(current.link)) {
            final AlertDialog.Builder builder = new AlertDialog.Builder(activity, fragment.getResourceProvider());
            builder.setTitle(title);
            builder.setMessage(alkuL("Подписка сейчас недоступна. Попробуйте позже.", "The subscription is not available right now. Try again later.", "订阅暂不可用，请稍后再试。", "الاشتراك غير متاح الآن. حاول لاحقاً."));
            builder.setPositiveButton(LocaleController.getString(R.string.OK), null);
            fragment.showDialog(builder.create());
            refreshConfig();
            return;
        }
        final String text = alkuL(
            "Пишите в группы от любого аккаунта, в который вошли в AlkuGram, не переключаясь на него.\n\nПодписка: " + current.priceStars + " ⭐ за " + current.periodDays + " дней, продлевается сама. Отменить можно в Настройках ▸ Мои звёзды.",
            "Write to groups as any account signed in to AlkuGram, without switching to it.\n\nSubscription: " + current.priceStars + " ⭐ per " + current.periodDays + " days, renews automatically. Cancel it in Settings ▸ My Stars.",
            "无需切换，即可以 AlkuGram 中登录的任意账号在群组中发言。\n\n订阅：每 " + current.periodDays + " 天 " + current.priceStars + " ⭐，自动续订。可在 设置 ▸ 我的星星 中取消。",
            "اكتب في المجموعات بأي حساب مسجّل في AlkuGram دون التبديل إليه.\n\nالاشتراك: " + current.priceStars + " ⭐ لكل " + current.periodDays + " يوماً، يتجدد تلقائياً. يمكن إلغاؤه من الإعدادات ▸ نجومي."
        );
        final AlertDialog.Builder builder = new AlertDialog.Builder(activity, fragment.getResourceProvider());
        builder.setTitle(title);
        builder.setMessage(text);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(alkuL("Оформить", "Subscribe", "订阅", "اشترك"), (dialog, which) -> {
            Browser.openUrl(activity, current.link);
            // After the payment sheet opens: re-check a few times, so the menu unlocks once it is paid.
            for (long delay : new long[]{10_000L, 30_000L, 90_000L}) {
                AndroidUtilities.runOnUIThread(AlkuGramSendAsAccount::refresh, delay);
            }
        });
        fragment.showDialog(builder.create());
    }

    // endregion
}
