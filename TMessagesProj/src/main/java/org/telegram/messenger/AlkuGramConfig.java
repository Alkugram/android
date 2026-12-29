/*
 * AlkuGram for Android — client-only settings.
 * Keys mirror the iOS build (AlkuGramSettings.swift) so both platforms stay in sync.
 */

package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * All AlkuGram toggles live here, in the "alkugram" SharedPreferences. They are per-device and never
 * synced. Values are cached in static fields so message layout and network code can read them from any
 * thread; every change posts {@link NotificationCenter#alkuGramSettingsChanged} (global instance) with
 * the changed key so open screens update at once.
 */
public class AlkuGramConfig {

    public static final String PREFS_NAME = "alkugram";

    public static final String KEY_SPY_MODE = "alkugram.spyMode";
    public static final String KEY_GHOST_MODE = "alkugram.ghostMode";
    public static final String KEY_ALWAYS_ONLINE = "alkugram.alwaysOnline";
    public static final String KEY_UNREAD_COUNT_ON_AVATARS = "alkugram.unreadCountOnAvatars";
    public static final String KEY_SHOW_SECONDS_IN_TIME = "alkugram.showSecondsInTime";
    public static final String KEY_SHOW_DELETED_MARK = "alkugram.showDeletedMark";
    public static final String KEY_DIM_DELETED_MESSAGES = "alkugram.dimDeletedMessages";
    public static final String KEY_SHOW_EDITED_MARK = "alkugram.showEditedMark";
    public static final String KEY_SHOW_EDIT_HISTORY = "alkugram.showEditHistory";
    public static final String KEY_HIDE_GROUP_AVATARS = "alkugram.hideGroupAvatars";
    public static final String KEY_HIDE_STORIES = "alkugram.hideStories";
    /** iOS chatAvatarStories: a ring around a group sender's avatar when they have stories (grey once seen). */
    public static final String KEY_CHAT_AVATAR_STORIES = "alkugram.chatAvatarStories";
    /** iOS chatAvatarStoriesOpen: tapping an avatar with a ring opens the stories instead of the profile. */
    public static final String KEY_CHAT_AVATAR_STORIES_OPEN = "alkugram.chatAvatarStoriesOpen";
    /** iOS voiceAsText: incoming voice messages are transcribed as they come into view and shown as text. */
    public static final String KEY_VOICE_AS_TEXT = "alkugram.voiceAsText";
    /** iOS longRoundVideos: a round video records past its limit and is sent as several of the camera settings' length. */
    public static final String KEY_LONG_ROUND_VIDEOS = "alkugram.longRoundVideos";
    /** Before opening stories with ghost mode off, offer to turn it on so the view is not reported. */
    public static final String KEY_ASK_GHOST_STORIES = "alkugram.askGhostStories";
    public static final String KEY_TG_ASR = "alkugram.tgAsr";
    public static final String KEY_LIVE_DICTATION = "alkugram.liveDictation";
    /** Anonymous ID → registration month reports that refine the profile estimate (iOS shareRegistrationDates). */
    public static final String KEY_SHARE_REG_DATES = "alkugram.shareRegistrationDates";
    /** RNNoise on recorded voice messages / on playback of incoming voice and round messages (iOS AlkuGramVoiceDenoise). */
    public static final String KEY_VOICE_DENOISE_RECORD = "alkugram.voiceDenoise.record";
    public static final String KEY_VOICE_DENOISE_PLAYBACK = "alkugram.voiceDenoise.playback";
    public static final String KEY_BUTTON_CONTEXT_MENU = "alkugram.buttonContextMenu";
    public static final String KEY_HIDE_ADS = "alkugram.hideAds";
    public static final String KEY_ISLAND_STYLE = "alkugram.islandStyle";
    public static final String KEY_ISLAND_CAPTION = "alkugram.islandCaption";
    public static final String KEY_KEEP_ALIVE_IN_BACKGROUND = "alkugram.keepAliveInBackground";
    public static final String KEY_HIDE_WALLET = "alkugram.hideWallet";
    /** Message ID next to the time ("#1234 · 21:08"). */
    public static final String KEY_SHOW_MESSAGE_IDS = "alkugram.showMessageIds";
    /** My Stars: hide expired subscriptions. */
    public static final String KEY_HIDE_EXPIRED_SUBSCRIPTIONS = "alkugram.hideExpiredSubscriptions";
    /** Own channels: views gained over the last 24 hours next to a post's views. */
    public static final String KEY_SHOW_VIEWS_GAIN = "alkugram.showViewsGain";
    /** Camera: resolution (0 — 4K, 1 — 1080p, 2 — 720p) and frame rate (30 / 60) per camera. */
    public static final String KEY_CAMERA_BACK_RESOLUTION = "alkugram.cameraBackResolution";
    public static final String KEY_CAMERA_BACK_FPS = "alkugram.cameraBackFps";
    public static final String KEY_CAMERA_FRONT_RESOLUTION = "alkugram.cameraFrontResolution";
    public static final String KEY_CAMERA_FRONT_FPS = "alkugram.cameraFrontFps";
    /** Round video quality: 0 — as in Telegram (400 px, 1 Mbps), 1 — 512 px 2 Mbps (≤ 27 s), 2 — 640 px 4 Mbps (≤ 14 s). */
    public static final String KEY_ROUND_VIDEO_QUALITY = "alkugram.roundVideoQuality";
    /** Round video recording starts with the back camera (iOS roundVideoStartBack). */
    public static final String KEY_ROUND_VIDEO_START_BACK = "alkugram.roundVideoStartBack";
    /** Liquid glass: opacity of glass panels in percent (0 — as in Telegram), and the light border on glass. */
    public static final String KEY_GLASS_OPACITY = "alkugram.glassOpacity";
    /** The screen's refresh rate while the app is open: 0 — the system chooses, -1 — the fastest, else Hz. */
    public static final String KEY_FRAME_RATE = "alkugram.frameRate";
    /** Save content (screenshots, downloads, copying) where it is forbidden, including private chats. Secret chats stay protected. */
    public static final String KEY_SAVE_PROTECTED = "alkugram.saveProtected";
    /** Delete my unread messages in private chats after N seconds (0 — off). */
    public static final String KEY_UNREAD_AUTO_DELETE = "alkugram.unreadAutoDeleteSeconds";
    /** Text longer than 4096 characters: 0 — ask, 1 — send as .txt, 2 — split as in Telegram. */
    public static final String KEY_LONG_MESSAGES = "alkugram.longMessagesMode";
    /** How long the background service keeps waiting for messages after the app is hidden, in minutes (0 — always). */
    public static final String KEY_BACKGROUND_WAIT_MINUTES = "alkugram.backgroundWaitMinutes";
    /** Anonymous usage statistics and the admin panel. */
    public static final String KEY_INSTALL_ID = "alkugram.installId";
    public static final String KEY_STATS_LAST_PING = "alkugram.statsLastPing";
    public static final String KEY_ADMIN_KEY = "alkugram.adminKey";
    /** Edit history as a word diff of the latest edit (removed words struck through in place, new ones highlighted). */
    public static final String KEY_SMART_EDIT_HISTORY = "alkugram.smartEditHistory";
    /** "Back to unread" button: 0 — everywhere, 1 — private chats only, 2 — groups and channels only, 3 — nowhere. */
    public static final String KEY_UNREAD_BUTTON_MODE = "alkugram.unreadButtonMode";
    /** "Block all members" leaves out my contacts, the chat's admins and bots. */
    public static final String KEY_MASS_BLOCK_SKIP_CONTACTS = "alkugram.massBlockSkipContacts";
    public static final String KEY_MASS_BLOCK_SKIP_ADMINS = "alkugram.massBlockSkipAdmins";
    public static final String KEY_MASS_BLOCK_SKIP_BOTS = "alkugram.massBlockSkipBots";
    /** Update offer: the latest published Android build and when "Later" was pressed for it. */
    public static final String KEY_UPDATE_LAST_CHECK = "alkugram.update.lastCheck";
    public static final String KEY_UPDATE_LATEST_BUILD = "alkugram.update.latestBuild";
    public static final String KEY_UPDATE_LATEST_URL = "alkugram.update.latestUrl";
    public static final String KEY_UPDATE_POSTPONED_BUILD = "alkugram.update.postponedBuild";
    public static final String KEY_UPDATE_POSTPONED_UNTIL = "alkugram.update.postponedUntil";
    public static final String KEY_GLASS_BORDER = "alkugram.glassBorder";
    public static final String KEY_TRIPLE_TAP_ENABLED = "alkugram.tripleTapEnabled";
    public static final String KEY_TRIPLE_TAP_REACTIONS = "alkugram.tripleTapReactions";
    public static final String KEY_MENTION_INLINE_BOTS_LIMIT = "alkugram.mentionInlineBotsLimit";
    public static final String KEY_TRACK_BOT_MESSAGES = "alkugram.trackBotMessages";
    public static final String KEY_LARP_OFFICIAL_BADGE = "alkugram.larpOfficialBadge";
    public static final String KEY_LARP_BOT_BADGE_FILE_ID = "alkugram.larpBotBadgeFileId";
    public static final String KEY_LARP_BOT_BADGE_ORGANIZATION = "alkugram.larpBotBadgeOrganization";
    public static final String KEY_LARP_PHONE_MODE = "alkugram.larpPhoneMode";
    public static final String KEY_LARP_PHONE = "alkugram.larpPhone";
    public static final String KEY_BACKGROUND_ACTIVITY_ENABLED = "alkugram.backgroundActivityEnabled";
    public static final String KEY_LIVE_ACTIVITY_ENABLED = "alkugram.liveActivityEnabled";
    public static final String KEY_LIVE_ACTIVITY_ALWAYS = "alkugram.liveActivityAlways";
    public static final String KEY_LIVE_ACTIVITY_UPLOADS = "alkugram.liveActivityUploads";
    public static final String KEY_LIVE_ACTIVITY_CHAT_ACTIVITY = "alkugram.liveActivityChatActivity";
    public static final String KEY_LIVE_ACTIVITY_TOGGLES = "alkugram.liveActivityToggles";
    public static final String KEY_LIVE_ACTIVITY_CONNECTION = "alkugram.liveActivityConnection";
    public static final String KEY_LIVE_ACTIVITY_UNREAD = "alkugram.liveActivityUnread";
    public static final String KEY_LIVE_ACTIVITY_DOWNLOADS = "alkugram.liveActivityDownloads";
    /** iOS "Новые сообщения": the background notification shows the newest unread messages and stays up for them. */
    public static final String KEY_LIVE_ACTIVITY_MESSAGES = "alkugram.liveActivityMessages";
    /** iOS AlkuGramNewsFilter: News leaves out the posts of archived channels. */
    public static final String KEY_NEWS_HIDE_ARCHIVED = "alkugram.newsHideArchived";
    /** iOS AlkuGramNewsFilter: channels removed from News (chat ids, one per line). */
    public static final String KEY_NEWS_EXCLUDED_CHANNELS = "alkugram.newsExcludedChannels";
    public static final String KEY_REPEAT_SEND_COUNT = "alkugram.repeatSendCount";
    public static final String KEY_REPEAT_SEND_INTERVAL_MS = "alkugram.repeatSendIntervalMs";
    public static final String KEY_REPEAT_SEND_INTERVAL_IN_MS = "alkugram.repeatSendIntervalInMs";
    public static final String KEY_WELCOME_SHOWN = "alkugram.welcomeShown";
    /** Let other AlkuGram users see that this account uses AlkuGram (a hash of the user id in AlkuGram's registry). */
    public static final String KEY_SHOW_ALKUGRAM_PRESENCE = "alkugram.showAlkuGramPresence";
    /** iOS: blockchain explorer for gram.org links: 0 — Tonviewer (default), 1 — Tonscan, 2 — keep gram.org. */
    public static final String KEY_EXPLORER = "alkugram.explorer";
    /** iOS: upload and download speed: 0 — Normal (as in Telegram), 1 — Fast (default), 2 — Maximum. */
    public static final String KEY_TRANSFER_SPEED = "alkugram.transferSpeed";
    /** HTML widgets in messages: 0 — as in Telegram (Telegram's widget sandbox: QuickJS, validator, official limits and SDK), 1 — AlkuGram (a plain sandboxed WebView, no limits). */
    public static final String KEY_WIDGET_RENDERER = "alkugram.widgetRenderer";
    /** AlkuGram (iOS 13.2): bot message widgets do not run; their bubbles show a placeholder (a widget vulnerability, 2026-11). */
    public static final String KEY_DISABLE_BOT_WIDGETS = "alkugram.disableBotWidgets";
    /** AlkuGram (iOS 13.2): no search button beside the bottom bar's tabs. */
    public static final String KEY_HIDE_TAB_BAR_SEARCH = "alkugram.hideTabBarSearch";
    /** iOS: the wallet holding an anonymous +888 number, shown under it in profiles. Off by default. */
    public static final String KEY_SHOW_NUMBER_OWNER_WALLET = "alkugram.showNumberOwnerWallet";
    /** "Дизайн iOS" (Android only): the iOS 26 look. On by default, the stock Telegram design when off. */
    public static final String KEY_IOS_DESIGN = "alkugram.iosDesign";
    /** With the iOS design: the iOS profile/settings header (true) or Telegram's own glass header (false). */
    public static final String KEY_IOS_HEADER = "alkugram.iosHeader";
    /** iOS 311: minimized, the account goes offline as in ghost mode unless "Always Online" is on. On by default. */
    public static final String KEY_OFFLINE_IN_BACKGROUND = "alkugram.offlineInBackground";
    /** iOS 311: no sponsored posts in News (For You and Added). On by default. */
    public static final String KEY_HIDE_NEWS_ADS = "alkugram.hideNewsAds";
    /** iOS 311: no "All Chats" tab in the folder bar while the user has folders; its menu moves to the leftmost folder. */
    public static final String KEY_HIDE_ALL_CHATS_FOLDER = "alkugram.hideAllChatsFolder";
    /** iOS 324: the "ID · DC · registration" row in user profiles. On by default. */
    public static final String KEY_SHOW_PROFILE_ID_ROW = "alkugram.showProfileIdRow";
    /** iOS 311: the black-and-white theme (the Monochrome card in Appearance), over the chosen light/dark theme. Off by default. */
    public static final String KEY_MONOCHROME_THEME = "alkugram.monochromeTheme";
    /** iOS AlkuGramGramCoinsSettings: GRAM coins pour onto the own wallet card. On by default, as on iOS. */
    public static final String KEY_WALLET_GRAM_COINS = "alkugram.wallet.gramCoins";

    /** Open chats without marking incoming messages as read. */
    public static volatile boolean spyMode;
    /** Never report "online" to the server, so others keep seeing "last seen … ago". */
    public static volatile boolean ghostMode;
    /** Keep reporting "online" while the app is running, even in the background (ignored in ghost mode). */
    public static volatile boolean alwaysOnline;
    public static volatile boolean unreadCountOnAvatars;
    public static volatile boolean showSecondsInTime;
    public static volatile boolean showDeletedMark;
    public static volatile boolean dimDeletedMessages;
    public static volatile boolean showEditedMark;
    public static volatile boolean showEditHistory;
    public static volatile boolean hideGroupAvatars;
    public static volatile boolean hideStories;
    public static volatile boolean chatAvatarStories;
    public static volatile boolean chatAvatarStoriesOpen;
    public static volatile boolean voiceAsText;
    public static volatile boolean longRoundVideos;
    public static volatile boolean askGhostStories;
    /** Voice messages are transcribed by Telegram's on-device recognizer (experimental builds). */
    public static volatile boolean tgAsr;
    public static volatile boolean liveDictation;
    public static volatile boolean shareRegistrationDates;
    public static volatile boolean voiceDenoiseRecord;
    public static volatile boolean voiceDenoisePlayback;
    public static volatile boolean buttonContextMenu;
    public static volatile boolean hideAds;
    /** Island decoration: 0 off, 1 picture, 2 black, 3 neon, 4 gradient. */
    public static volatile int islandStyle;
    public static volatile boolean islandCaption;
    public static volatile boolean keepAliveInBackground;
    public static volatile boolean hideWallet;
    public static volatile boolean showMessageIds;
    public static volatile boolean hideExpiredSubscriptions;
    public static volatile boolean showViewsGain;
    public static volatile int cameraBackResolution;
    public static volatile int cameraBackFps;
    public static volatile int cameraFrontResolution;
    public static volatile int cameraFrontFps;
    public static volatile int roundVideoQuality;
    public static volatile boolean roundVideoStartBack;
    public static volatile int glassOpacity;
    public static volatile int frameRate;
    public static volatile boolean saveProtected;
    public static volatile int unreadAutoDeleteSeconds;
    public static volatile int longMessagesMode;
    public static volatile boolean smartEditHistory;
    public static volatile int unreadButtonMode;
    public static volatile boolean massBlockSkipContacts;
    public static volatile boolean massBlockSkipAdmins;
    public static volatile boolean massBlockSkipBots;
    public static volatile int backgroundWaitMinutes;
    public static volatile boolean glassBorder;
    public static volatile boolean tripleTapEnabled;
    /** Reactions encoded as "b:<emoji>", "c:<document id>" or "s" (stars), same as iOS. */
    public static volatile List<String> tripleTapReactions = Collections.emptyList();
    public static volatile int mentionInlineBotsLimit;
    public static volatile boolean trackBotMessages;
    public static volatile boolean larpOfficialBadge;
    public static volatile long larpBotBadgeFileId;
    public static volatile String larpBotBadgeOrganization = "";
    /** 0 real, 1 hidden, 2 custom ({@link #larpPhone}). */
    public static volatile int larpPhoneMode;
    public static volatile String larpPhone = "";
    public static volatile boolean backgroundActivityEnabled;
    public static volatile boolean liveActivityEnabled;
    public static volatile boolean liveActivityAlways;
    public static volatile boolean liveActivityUploads;
    public static volatile boolean liveActivityChatActivity;
    public static volatile boolean liveActivityToggles;
    public static volatile boolean liveActivityConnection;
    public static volatile boolean liveActivityUnread;
    public static volatile boolean liveActivityDownloads;
    public static volatile boolean liveActivityMessages;
    public static volatile boolean newsHideArchived;
    public static volatile List<String> newsExcludedChannels = Collections.emptyList();
    public static volatile int repeatSendCount;
    public static volatile int repeatSendIntervalMs;
    public static volatile boolean repeatSendIntervalInMs;
    public static volatile boolean welcomeShown;
    public static volatile boolean showAlkuGramPresence;
    public static volatile int explorer;
    public static volatile int transferSpeed = 1;
    public static volatile int widgetRenderer;
    public static volatile boolean disableBotWidgets;
    public static volatile boolean showNumberOwnerWallet;
    /** The design in effect for this process: a new choice applies after a restart, so the look is never mixed. */
    public static volatile boolean iosDesign;
    public static volatile boolean iosHeaderChosen;
    public static volatile boolean offlineInBackground;
    public static volatile boolean hideNewsAds;
    public static volatile boolean hideAllChatsFolder;
    public static volatile boolean showProfileIdRow;
    public static volatile boolean monochromeTheme;
    public static volatile boolean walletGramCoins;
    private static volatile boolean iosDesignChosen;
    private static boolean iosDesignApplied;

    private static final Object sync = new Object();
    private static volatile boolean loaded;
    private static SharedPreferences preferences;

    public static SharedPreferences getPreferences() {
        if (preferences == null) {
            synchronized (sync) {
                if (preferences == null) {
                    preferences = ApplicationLoader.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                }
            }
        }
        return preferences;
    }

    public static void load() {
        if (loaded) {
            return;
        }
        synchronized (sync) {
            if (loaded) {
                return;
            }
            final SharedPreferences preferences = getPreferences();
            // AlkuGram (iOS 159): keeping the app awake for messages "always" kept phones warm and draining. Move the
            // old default (0 — never stop) to 15 minutes once; choosing "always" again afterwards is kept.
            if (!preferences.getBoolean("alkugram.backgroundLimitMigrated.v1", false)) {
                final SharedPreferences.Editor editor = preferences.edit().putBoolean("alkugram.backgroundLimitMigrated.v1", true);
                if (preferences.contains(KEY_BACKGROUND_WAIT_MINUTES) && preferences.getInt(KEY_BACKGROUND_WAIT_MINUTES, 0) == 0) {
                    editor.putInt(KEY_BACKGROUND_WAIT_MINUTES, 15);
                }
                editor.commit();
            }
            read(preferences);
            loaded = true;
        }
    }

    private static void read(SharedPreferences p) {
        // Defaults are the same as in the iOS build.
        spyMode = p.getBoolean(KEY_SPY_MODE, false);
        ghostMode = p.getBoolean(KEY_GHOST_MODE, false);
        alwaysOnline = p.getBoolean(KEY_ALWAYS_ONLINE, false);
        unreadCountOnAvatars = p.getBoolean(KEY_UNREAD_COUNT_ON_AVATARS, true);
        showSecondsInTime = p.getBoolean(KEY_SHOW_SECONDS_IN_TIME, true);
        showDeletedMark = p.getBoolean(KEY_SHOW_DELETED_MARK, true);
        dimDeletedMessages = p.getBoolean(KEY_DIM_DELETED_MESSAGES, true);
        showEditedMark = p.getBoolean(KEY_SHOW_EDITED_MARK, true);
        showEditHistory = p.getBoolean(KEY_SHOW_EDIT_HISTORY, true);
        hideGroupAvatars = p.getBoolean(KEY_HIDE_GROUP_AVATARS, false);
        hideStories = p.getBoolean(KEY_HIDE_STORIES, false);
        chatAvatarStories = p.getBoolean(KEY_CHAT_AVATAR_STORIES, true);
        chatAvatarStoriesOpen = p.getBoolean(KEY_CHAT_AVATAR_STORIES_OPEN, true);
        voiceAsText = p.getBoolean(KEY_VOICE_AS_TEXT, false);
        longRoundVideos = p.getBoolean(KEY_LONG_ROUND_VIDEOS, true);
        askGhostStories = p.getBoolean(KEY_ASK_GHOST_STORIES, true);
        tgAsr = p.getBoolean(KEY_TG_ASR, true);
        liveDictation = p.getBoolean(KEY_LIVE_DICTATION, true);
        shareRegistrationDates = p.getBoolean(KEY_SHARE_REG_DATES, true);
        voiceDenoiseRecord = p.getBoolean(KEY_VOICE_DENOISE_RECORD, false);
        voiceDenoisePlayback = p.getBoolean(KEY_VOICE_DENOISE_PLAYBACK, false);
        buttonContextMenu = p.getBoolean(KEY_BUTTON_CONTEXT_MENU, true);
        hideAds = p.getBoolean(KEY_HIDE_ADS, true);
        islandStyle = p.getInt(KEY_ISLAND_STYLE, 1);
        islandCaption = p.getBoolean(KEY_ISLAND_CAPTION, false);
        keepAliveInBackground = p.getBoolean(KEY_KEEP_ALIVE_IN_BACKGROUND, true);
        hideWallet = p.getBoolean(KEY_HIDE_WALLET, true);
        showMessageIds = p.getBoolean(KEY_SHOW_MESSAGE_IDS, false);
        hideExpiredSubscriptions = p.getBoolean(KEY_HIDE_EXPIRED_SUBSCRIPTIONS, true);
        showViewsGain = p.getBoolean(KEY_SHOW_VIEWS_GAIN, true);
        cameraBackResolution = p.getInt(KEY_CAMERA_BACK_RESOLUTION, 1);
        cameraBackFps = p.getInt(KEY_CAMERA_BACK_FPS, 30);
        cameraFrontResolution = p.getInt(KEY_CAMERA_FRONT_RESOLUTION, 1);
        cameraFrontFps = p.getInt(KEY_CAMERA_FRONT_FPS, 30);
        roundVideoQuality = p.getInt(KEY_ROUND_VIDEO_QUALITY, 0);
        roundVideoStartBack = p.getBoolean(KEY_ROUND_VIDEO_START_BACK, false);
        glassOpacity = p.getInt(KEY_GLASS_OPACITY, 0);
        frameRate = p.getInt(KEY_FRAME_RATE, 0);
        saveProtected = p.getBoolean(KEY_SAVE_PROTECTED, true);
        unreadAutoDeleteSeconds = p.getInt(KEY_UNREAD_AUTO_DELETE, 0);
        longMessagesMode = p.getInt(KEY_LONG_MESSAGES, 0);
        smartEditHistory = p.getBoolean(KEY_SMART_EDIT_HISTORY, false);
        unreadButtonMode = p.getInt(KEY_UNREAD_BUTTON_MODE, 0);
        massBlockSkipContacts = p.getBoolean(KEY_MASS_BLOCK_SKIP_CONTACTS, true);
        massBlockSkipAdmins = p.getBoolean(KEY_MASS_BLOCK_SKIP_ADMINS, true);
        massBlockSkipBots = p.getBoolean(KEY_MASS_BLOCK_SKIP_BOTS, true);
        backgroundWaitMinutes = p.getInt(KEY_BACKGROUND_WAIT_MINUTES, 15);
        glassBorder = p.getBoolean(KEY_GLASS_BORDER, true);
        tripleTapEnabled = p.getBoolean(KEY_TRIPLE_TAP_ENABLED, true);
        String reactions = p.getString(KEY_TRIPLE_TAP_REACTIONS, null);
        tripleTapReactions = reactions == null
            ? Collections.unmodifiableList(Arrays.asList("b:👍", "b:❤", "b:🔥"))
            : Collections.unmodifiableList(splitList(reactions));
        mentionInlineBotsLimit = p.getInt(KEY_MENTION_INLINE_BOTS_LIMIT, 3);
        trackBotMessages = p.getBoolean(KEY_TRACK_BOT_MESSAGES, false);
        larpOfficialBadge = p.getBoolean(KEY_LARP_OFFICIAL_BADGE, false);
        larpBotBadgeFileId = p.getLong(KEY_LARP_BOT_BADGE_FILE_ID, 0);
        larpBotBadgeOrganization = p.getString(KEY_LARP_BOT_BADGE_ORGANIZATION, "");
        larpPhoneMode = p.getInt(KEY_LARP_PHONE_MODE, 0);
        larpPhone = p.getString(KEY_LARP_PHONE, "");
        backgroundActivityEnabled = p.getBoolean(KEY_BACKGROUND_ACTIVITY_ENABLED, true);
        liveActivityEnabled = p.getBoolean(KEY_LIVE_ACTIVITY_ENABLED, true);
        liveActivityAlways = p.getBoolean(KEY_LIVE_ACTIVITY_ALWAYS, false);
        liveActivityUploads = p.getBoolean(KEY_LIVE_ACTIVITY_UPLOADS, true);
        liveActivityChatActivity = p.getBoolean(KEY_LIVE_ACTIVITY_CHAT_ACTIVITY, true);
        liveActivityToggles = p.getBoolean(KEY_LIVE_ACTIVITY_TOGGLES, true);
        liveActivityConnection = p.getBoolean(KEY_LIVE_ACTIVITY_CONNECTION, true);
        liveActivityUnread = p.getBoolean(KEY_LIVE_ACTIVITY_UNREAD, true);
        liveActivityDownloads = p.getBoolean(KEY_LIVE_ACTIVITY_DOWNLOADS, true);
        // Off by default on Android: on, it keeps the background service (and its notification) up all the time.
        liveActivityMessages = p.getBoolean(KEY_LIVE_ACTIVITY_MESSAGES, false);
        newsHideArchived = p.getBoolean(KEY_NEWS_HIDE_ARCHIVED, false);
        String newsExcluded = p.getString(KEY_NEWS_EXCLUDED_CHANNELS, null);
        newsExcludedChannels = TextUtils.isEmpty(newsExcluded) ? Collections.emptyList() : Collections.unmodifiableList(splitList(newsExcluded));
        repeatSendCount = p.getInt(KEY_REPEAT_SEND_COUNT, 5);
        repeatSendIntervalMs = p.getInt(KEY_REPEAT_SEND_INTERVAL_MS, 1000);
        repeatSendIntervalInMs = p.getBoolean(KEY_REPEAT_SEND_INTERVAL_IN_MS, false);
        welcomeShown = p.getBoolean(KEY_WELCOME_SHOWN, false);
        showAlkuGramPresence = p.getBoolean(KEY_SHOW_ALKUGRAM_PRESENCE, true);
        explorer = p.getInt(KEY_EXPLORER, 0);
        transferSpeed = p.getInt(KEY_TRANSFER_SPEED, 1);
        widgetRenderer = p.getInt(KEY_WIDGET_RENDERER, 0);
        disableBotWidgets = p.getBoolean(KEY_DISABLE_BOT_WIDGETS, false);
        showNumberOwnerWallet = p.getBoolean(KEY_SHOW_NUMBER_OWNER_WALLET, false);
        iosDesignChosen = p.getBoolean(KEY_IOS_DESIGN, true);
        iosHeaderChosen = p.getBoolean(KEY_IOS_HEADER, true);
        offlineInBackground = p.getBoolean(KEY_OFFLINE_IN_BACKGROUND, true);
        hideNewsAds = p.getBoolean(KEY_HIDE_NEWS_ADS, true);
        hideAllChatsFolder = p.getBoolean(KEY_HIDE_ALL_CHATS_FOLDER, false);
        showProfileIdRow = p.getBoolean(KEY_SHOW_PROFILE_ID_ROW, true);
        monochromeTheme = p.getBoolean(KEY_MONOCHROME_THEME, false);
        walletGramCoins = p.getBoolean(KEY_WALLET_GRAM_COINS, true);
        if (!iosDesignApplied) {
            iosDesignApplied = true;
            iosDesign = iosDesignChosen;
        }
    }

    private static List<String> splitList(String value) {
        ArrayList<String> result = new ArrayList<>();
        if (!TextUtils.isEmpty(value)) {
            for (String part : value.split("\n")) {
                if (!part.isEmpty()) {
                    result.add(part);
                }
            }
        }
        return result;
    }

    // region Generic setters

    public static boolean getBoolean(String key) {
        load();
        switch (key) {
            case KEY_SPY_MODE: return spyMode;
            case KEY_GHOST_MODE: return ghostMode;
            case KEY_ALWAYS_ONLINE: return alwaysOnline;
            case KEY_UNREAD_COUNT_ON_AVATARS: return unreadCountOnAvatars;
            case KEY_SHOW_SECONDS_IN_TIME: return showSecondsInTime;
            case KEY_SHOW_DELETED_MARK: return showDeletedMark;
            case KEY_DIM_DELETED_MESSAGES: return dimDeletedMessages;
            case KEY_SHOW_EDITED_MARK: return showEditedMark;
            case KEY_SHOW_EDIT_HISTORY: return showEditHistory;
            case KEY_HIDE_GROUP_AVATARS: return hideGroupAvatars;
            case KEY_HIDE_STORIES: return hideStories;
            case KEY_CHAT_AVATAR_STORIES: return chatAvatarStories;
            case KEY_CHAT_AVATAR_STORIES_OPEN: return chatAvatarStoriesOpen;
            case KEY_VOICE_AS_TEXT: return voiceAsText;
            case KEY_LONG_ROUND_VIDEOS: return longRoundVideos;
            case KEY_ASK_GHOST_STORIES: return askGhostStories;
            case KEY_TG_ASR: return tgAsr;
            case KEY_LIVE_DICTATION: return liveDictation;
            case KEY_SHARE_REG_DATES: return shareRegistrationDates;
            case KEY_VOICE_DENOISE_RECORD: return voiceDenoiseRecord;
            case KEY_VOICE_DENOISE_PLAYBACK: return voiceDenoisePlayback;
            case KEY_BUTTON_CONTEXT_MENU: return buttonContextMenu;
            case KEY_HIDE_ADS: return hideAds;
            case KEY_DISABLE_BOT_WIDGETS: return disableBotWidgets;
            case KEY_ISLAND_CAPTION: return islandCaption;
            case KEY_KEEP_ALIVE_IN_BACKGROUND: return keepAliveInBackground;
            case KEY_HIDE_WALLET: return hideWallet;
            case KEY_SHOW_MESSAGE_IDS: return showMessageIds;
            case KEY_HIDE_EXPIRED_SUBSCRIPTIONS: return hideExpiredSubscriptions;
            case KEY_SHOW_VIEWS_GAIN: return showViewsGain;
            case KEY_ROUND_VIDEO_START_BACK: return roundVideoStartBack;
            case KEY_GLASS_BORDER: return glassBorder;
            case KEY_SAVE_PROTECTED: return saveProtected;
            case KEY_SMART_EDIT_HISTORY: return smartEditHistory;
            case KEY_MASS_BLOCK_SKIP_CONTACTS: return massBlockSkipContacts;
            case KEY_MASS_BLOCK_SKIP_ADMINS: return massBlockSkipAdmins;
            case KEY_MASS_BLOCK_SKIP_BOTS: return massBlockSkipBots;
            case KEY_TRIPLE_TAP_ENABLED: return tripleTapEnabled;
            case KEY_TRACK_BOT_MESSAGES: return trackBotMessages;
            case KEY_LARP_OFFICIAL_BADGE: return larpOfficialBadge;
            case KEY_BACKGROUND_ACTIVITY_ENABLED: return backgroundActivityEnabled;
            case KEY_LIVE_ACTIVITY_ENABLED: return liveActivityEnabled;
            case KEY_LIVE_ACTIVITY_ALWAYS: return liveActivityAlways;
            case KEY_LIVE_ACTIVITY_UPLOADS: return liveActivityUploads;
            case KEY_LIVE_ACTIVITY_CHAT_ACTIVITY: return liveActivityChatActivity;
            case KEY_LIVE_ACTIVITY_TOGGLES: return liveActivityToggles;
            case KEY_LIVE_ACTIVITY_CONNECTION: return liveActivityConnection;
            case KEY_LIVE_ACTIVITY_UNREAD: return liveActivityUnread;
            case KEY_LIVE_ACTIVITY_DOWNLOADS: return liveActivityDownloads;
            case KEY_LIVE_ACTIVITY_MESSAGES: return liveActivityMessages;
            case KEY_NEWS_HIDE_ARCHIVED: return newsHideArchived;
            case KEY_REPEAT_SEND_INTERVAL_IN_MS: return repeatSendIntervalInMs;
            case KEY_WELCOME_SHOWN: return welcomeShown;
            case KEY_SHOW_ALKUGRAM_PRESENCE: return showAlkuGramPresence;
            case KEY_SHOW_NUMBER_OWNER_WALLET: return showNumberOwnerWallet;
            case KEY_IOS_DESIGN: return iosDesignChosen;
            case KEY_IOS_HEADER: return iosHeaderChosen;
            case KEY_OFFLINE_IN_BACKGROUND: return offlineInBackground;
            case KEY_HIDE_NEWS_ADS: return hideNewsAds;
            case KEY_HIDE_ALL_CHATS_FOLDER: return hideAllChatsFolder;
            case KEY_SHOW_PROFILE_ID_ROW: return showProfileIdRow;
            case KEY_MONOCHROME_THEME: return monochromeTheme;
            case KEY_WALLET_GRAM_COINS: return walletGramCoins;
        }
        return getPreferences().getBoolean(key, false);
    }

    /** The iOS profile/settings header is in use (iOS design on and its header chosen); new screens pick it up. */
    public static boolean iosHeader() {
        return iosDesign && iosHeaderChosen;
    }

    public static final String KEY_DEVICE_NAME = "alkugram.deviceName";

    /** The real model, as Telegram's sessions list would show it. */
    public static String realDeviceModel() {
        return (android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL).trim();
    }

    private static boolean isEmulatorModel() {
        String m = (android.os.Build.MODEL + " " + android.os.Build.PRODUCT + " " + android.os.Build.HARDWARE).toLowerCase(java.util.Locale.ROOT);
        return m.contains("sdk_gphone") || m.contains("emulator") || m.contains("google_sdk") || m.contains("ranchu") || m.contains("goldfish");
    }

    /** The device name sent to Telegram (sessions list): the user's own, else the real model (emulators show as a Pixel 8). */
    public static String deviceModel() {
        String custom = getPreferences().getString(KEY_DEVICE_NAME, "");
        if (custom != null && !custom.trim().isEmpty()) {
            return custom.trim();
        }
        return isEmulatorModel() ? "Google Pixel 8" : android.os.Build.MANUFACTURER + android.os.Build.MODEL;
    }

    public static void setDeviceName(String name) {
        getPreferences().edit().putString(KEY_DEVICE_NAME, name == null ? "" : name.trim()).apply();
    }

    public static void setBoolean(String key, boolean value) {
        load();
        getPreferences().edit().putBoolean(key, value).apply();
        if (KEY_VOICE_DENOISE_RECORD.equals(key)) {
            // the new (V2) recorder has Telegram's own RNNoise switch — keep it in step
            try {
                org.telegram.utils.settings.SharedSettings.audioRecorderNoiseSuppression.set(value
                    ? org.telegram.utils.recorder.audio.AudioRecordingSession.NoiseSuppression.RNNOISE
                    : org.telegram.utils.recorder.audio.AudioRecordingSession.NoiseSuppression.DISABLED);
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
        reloadAndNotify(key);
    }

    /**
     * Writes pending preference changes to disk now. Before the app restarts itself with Runtime.exit, so a
     * setting saved with apply() a moment earlier (the iOS design switch) isn't lost.
     */
    public static void flush() {
        try {
            getPreferences().edit().commit();
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    public static boolean toggle(String key) {
        boolean value = !getBoolean(key);
        setBoolean(key, value);
        return value;
    }

    /** Liquid glass fill opacity: Telegram's own value, or the chosen one (glassOpacity %). */
    public static float glassAlpha(float telegramDefault) {
        return glassOpacity > 0 ? Math.max(0.05f, Math.min(1f, glassOpacity / 100f)) : telegramDefault;
    }

    /** Round video: side in px for the chosen quality (0 — Telegram's own value). */
    public static int roundVideoSide(int serverDefault) {
        switch (roundVideoQuality) {
            case 1: return 512;
            case 2: return 640;
            default: return serverDefault;
        }
    }

    /** Round video: bitrate in bits per second for the chosen quality (0 — Telegram's own value). */
    public static int roundVideoBitrate(int serverDefault) {
        switch (roundVideoQuality) {
            case 1: return 2_000_000;
            case 2: return 4_000_000;
            default: return serverDefault;
        }
    }

    /** Round video: longest recording in ms — longer files lose the round flag on the server at higher quality. */
    public static long roundVideoMaxMs() {
        switch (roundVideoQuality) {
            case 1: return 27_000;
            case 2: return 14_000;
            default: return 60_000;
        }
    }

    /** Longest a long round video records (iOS alkuGramLongRoundVideoLimit); it stays whole on the device until sent. */
    public static final long LONG_ROUND_VIDEO_LIMIT_MS = 30 * 60 * 1000L;

    /** Round video recording limit: 30 min with long round videos on, else the quality's own limit. */
    public static long roundVideoRecordLimitMs() {
        return longRoundVideos ? LONG_ROUND_VIDEO_LIMIT_MS : roundVideoMaxMs();
    }

    /** Length of each round video a long recording is cut into: the quality's limit less a second, at least 10 s. */
    public static long roundVideoPartMs() {
        return Math.max(10_000L, roundVideoMaxMs() / 1000L * 1000L - 1000L);
    }

    /** Camera video size (long side x short side) for a resolution setting: 0 — 4K, 1 — 1080p, 2 — 720p. */
    public static int[] cameraVideoSize(boolean front) {
        switch (front ? cameraFrontResolution : cameraBackResolution) {
            case 0: return new int[] { 3840, 2160 };
            case 2: return new int[] { 1280, 720 };
            default: return new int[] { 1920, 1080 };
        }
    }

    public static int cameraFps(boolean front) {
        return (front ? cameraFrontFps : cameraBackFps) >= 60 ? 60 : 30;
    }

    /**
     * AlkuGram (iOS e9c1584): Saved Messages emoji tags work without Premium — the locks and paywalls are lifted, the
     * server still decides how many tags a message can carry.
     */
    public static boolean savedTagsLocked(int account) {
        return false;
    }

    public static void setInt(String key, int value) {
        load();
        getPreferences().edit().putInt(key, value).apply();
        reloadAndNotify(key);
    }

    public static void setLong(String key, long value) {
        load();
        getPreferences().edit().putLong(key, value).apply();
        reloadAndNotify(key);
    }

    public static void setString(String key, String value) {
        load();
        getPreferences().edit().putString(key, value == null ? "" : value).apply();
        reloadAndNotify(key);
    }

    public static void setStringList(String key, List<String> value) {
        load();
        getPreferences().edit().putString(key, TextUtils.join("\n", value)).apply();
        reloadAndNotify(key);
    }

    private static void reloadAndNotify(String key) {
        synchronized (sync) {
            read(getPreferences());
        }
        onChanged(key);
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.alkuGramSettingsChanged, key));
    }

    // endregion

    // region Typed setters

    public static void setSpyMode(boolean value) {
        setBoolean(KEY_SPY_MODE, value);
    }

    public static void setGhostMode(boolean value) {
        setBoolean(KEY_GHOST_MODE, value);
    }

    public static void setAlwaysOnline(boolean value) {
        setBoolean(KEY_ALWAYS_ONLINE, value);
    }

    public static void setWelcomeShown(boolean value) {
        setBoolean(KEY_WELCOME_SHOWN, value);
    }

    // endregion

    /**
     * Android-only peer/message restrictions (store policy, like App Store guideline 1.1 on iOS) are ignored;
     * restrictions for "all" platforms still apply.
     */
    public static boolean applyStoreRestrictions() {
        return false;
    }

    /** "Always online" only works outside of ghost mode, and not with background activity switched off. */
    public static boolean isAlwaysOnlineEffective() {
        load();
        return alwaysOnline && !ghostMode && backgroundActivityEnabled && !AlkuGramBackground.isWaitLimitReached();
    }

    /**
     * Whether the account must not be shown online right now: ghost mode, or (iOS 311 "Offline When Minimized") the
     * app is in the background and "Always Online" is off.
     */
    public static boolean isOfflineNow() {
        load();
        if (ghostMode) return true;
        return offlineInBackground && ApplicationLoader.mainInterfacePaused && !isAlwaysOnlineEffective();
    }

    /** Side effects that must follow a setting change right away, independently of open screens. */
    private static void onChanged(String key) {
        AndroidUtilities.runOnUIThread(AlkuGramBackground::update);
        if (KEY_SHOW_ALKUGRAM_PRESENCE.equals(key)) {
            AlkuGramPresence.updateRegistration();
            // the published wallet card follows the same switch
            org.telegram.ui.Wallet.AlkuGramCardAppearance.ownAppearanceChanged();
        }
        if (KEY_GHOST_MODE.equals(key) || KEY_ALWAYS_ONLINE.equals(key) || KEY_BACKGROUND_ACTIVITY_ENABLED.equals(key) || KEY_OFFLINE_IN_BACKGROUND.equals(key)) {
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                if (UserConfig.getInstance(a).isClientActivated()) {
                    final int account = a;
                    Utilities.stageQueue.postRunnable(() -> MessagesController.getInstance(account).alkuGramOnlineSettingsChanged());
                }
            }
        }
    }

    /** "Версия 12.10.5 · сборка 7". */
    public static String getVersionString() {
        // Non-breaking spaces: the header must not wrap in the middle of the string.
        return org.telegram.messenger.AlkuGramLang.alkuL("Версия ", "Version ", "版本 ", "الإصدار ") + BuildVars.BUILD_VERSION_STRING + org.telegram.messenger.AlkuGramLang.alkuL(" · сборка ", " · build ", " · 版本 ", " · النسخة ") + BuildConfig.ALKUGRAM_BUILD;
    }
}
