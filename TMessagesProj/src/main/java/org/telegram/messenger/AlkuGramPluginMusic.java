/*
 * AlkuGram for Android — the music player API for plugins, as on iOS (AlkuGramPluginMusic.swift): Python
 * `alkugram_player` and JavaScript `AlkuGram.player` reach it through the same commands (`player.*`).
 *
 * A plugin can add buttons to the player, follow what it plays, control it, and bring tracks from a music service
 * (search, play them as a playlist in the app's player, send one to a chat as audio, log in to the service).
 * Everything is tied to the plugin that asked (its owner id) and goes away with it: removeAll(owner) runs when it is
 * unloaded, turned off, reloaded or deleted.
 *
 * Plugin tracks play in MediaController as made-up music messages (negative ids, a document with the track's title,
 * performer and duration). MediaController asks prepare() for a track's stream link right before it plays (the
 * plugin's resolve() for tracks that came without one, again once an old link may have expired) and streams it over
 * http with the plugin's headers. The next track is prepared while the current one plays, so the switch has no pause.
 */

package org.telegram.messenger;

import android.os.SystemClock;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

public final class AlkuGramPluginMusic implements NotificationCenter.NotificationCenterDelegate {

    private static final AlkuGramPluginMusic shared = new AlkuGramPluginMusic();

    private AlkuGramPluginMusic() {
    }

    public static final class Button {
        public final String owner;
        public final String id;
        public final String title;
        public final String icon;

        Button(String owner, String id, String title, String icon) {
            this.owner = owner;
            this.id = id;
            this.title = title;
            this.icon = icon;
        }
    }

    public static final class Provider {
        public final String owner;
        public final String id;
        public final String name;
        public final String icon;
        public final boolean hasResolve;

        Provider(String owner, String id, String name, String icon, boolean hasResolve) {
            this.owner = owner;
            this.id = id;
            this.name = name;
            this.icon = icon;
            this.hasResolve = hasResolve;
        }

        public String key() {
            return owner + "/" + id;
        }
    }

    /** A plugin's runtime (JS or Python), which runs the plugin's own function for the player. */
    public interface Runtime {
        /**
         * {@code payload.kind}: "button", "event", "search", "resolve", "callback". {@code done} (may be null) runs on
         * the main thread with the function's JSON result, or null.
         */
        void invokePlayerCallback(String owner, JSONObject payload, Utilities.Callback<Object> done);
    }

    // Main thread.
    private final ArrayList<Button> buttons = new ArrayList<>();
    private final ArrayList<Provider> providers = new ArrayList<>();
    private final HashMap<String, Boolean> listeners = new HashMap<>();
    private final HashMap<String, ArrayList<HttpURLConnection>> downloads = new HashMap<>();
    private final java.util.LinkedHashMap<String, JSONObject> styles = new java.util.LinkedHashMap<>();
    private Playlist currentPlaylist;
    private boolean isObserving;
    private Runnable positionTimer;
    private String lastTrackKey;
    private Boolean lastPlaying;

    /** What current() returns; read from the plugins' threads. */
    private final Object snapshotLock = new Object();
    private JSONObject snapshot;
    private long snapshotTime;

    /** Plugin tracks MediaController is playing, by the made-up document id. Main thread. */
    private static final HashMap<Long, Entry> entries = new HashMap<>();
    private static int nextMessageId = 1_000_000_000;
    private static long playlistCounter;

    public static AlkuGramPluginMusic getInstance() {
        return shared;
    }

    public ArrayList<Button> getButtons() {
        return new ArrayList<>(buttons);
    }

    public ArrayList<Provider> getProviders() {
        return new ArrayList<>(providers);
    }

    /** The style the last plugin asked for (iOS player_style values), or null. */
    public JSONObject getStyle() {
        JSONObject last = null;
        for (JSONObject value : styles.values()) {
            last = value;
        }
        return last;
    }

    /**
     * How a plugin restyles the music player (iOS AlkuGramPlayerStyle): set_style / setStyle. Drawn by the full-screen
     * player (backdrop, cover) and the player's controls (AudioPlayerAlert). One style shows at a time: the last set.
     */
    public static final class PlayerStyle {
        public static final int BACKGROUND_COVER = 0;
        /** Only the theme's background, no colour. */
        public static final int BACKGROUND_THEME = 1;
        public static final int BACKGROUND_COLOR = 2;
        /** A flowing, shimmering gradient of {@link #gradient}. */
        public static final int BACKGROUND_FLOW = 3;

        public Integer accent;
        public Integer textColor;
        public int background = BACKGROUND_COVER;
        public int backgroundColor;
        /** How strongly the background shows, 0–1; null keeps the player's own. */
        public Float backgroundAlpha;
        /** "default", "filled", "outline", "minimal". */
        public String buttonStyle = "default";
        /** Corner radius of the large cover in dp; null keeps the player's own. */
        public Float coverRadius;
        public int[] gradient = new int[0];
        public float flowSpeed = 1f;
        /** "none", "pulse", "spin", "float"; runs only while the music plays. */
        public String coverAnimation = "none";
    }

    /** The current plugin style, parsed; null when no plugin styles the player. Main thread. */
    public PlayerStyle getPlayerStyle() {
        final JSONObject values = getStyle();
        return values == null ? null : parseStyle(values);
    }

    private static Object pick(JSONObject values, String snake, String camel) {
        return values.has(snake) ? values.opt(snake) : values.opt(camel);
    }

    /** iOS AlkuGramPluginMusic.parseStyle. */
    public static PlayerStyle parseStyle(JSONObject values) {
        if (values == null || values.length() == 0) {
            return null;
        }
        final PlayerStyle style = new PlayerStyle();
        style.accent = AlkuGramUIEffects.color(values.opt("accent"));
        style.textColor = AlkuGramUIEffects.color(pick(values, "text_color", "textColor"));
        final Object background = values.opt("background");
        if (background instanceof String) {
            switch (((String) background).toLowerCase(java.util.Locale.ROOT)) {
                case "cover":
                    style.background = PlayerStyle.BACKGROUND_COVER;
                    break;
                case "theme":
                case "none":
                    style.background = PlayerStyle.BACKGROUND_THEME;
                    break;
                case "flow":
                case "animated":
                case "gradient":
                    style.background = PlayerStyle.BACKGROUND_FLOW;
                    break;
                default: {
                    final Integer color = AlkuGramUIEffects.color(background);
                    if (color != null) {
                        style.background = PlayerStyle.BACKGROUND_COLOR;
                        style.backgroundColor = color;
                    }
                    break;
                }
            }
        } else {
            final Integer color = AlkuGramUIEffects.color(background);
            if (color != null) {
                style.background = PlayerStyle.BACKGROUND_COLOR;
                style.backgroundColor = color;
            }
        }
        final Object alpha = pick(values, "background_alpha", "backgroundAlpha");
        if (alpha instanceof Number) {
            style.backgroundAlpha = Math.max(0f, Math.min(1f, ((Number) alpha).floatValue()));
        }
        final Object buttonStyle = pick(values, "button_style", "buttonStyle");
        if (buttonStyle instanceof String) {
            final String b = ((String) buttonStyle).toLowerCase(java.util.Locale.ROOT);
            if (b.equals("default") || b.equals("filled") || b.equals("outline") || b.equals("minimal")) {
                style.buttonStyle = b;
            }
        }
        final Object radius = pick(values, "cover_radius", "coverRadius");
        if (radius instanceof Number) {
            style.coverRadius = Math.max(0f, Math.min(200f, ((Number) radius).floatValue()));
        }
        final Object gradient = values.opt("gradient");
        if (gradient instanceof JSONArray) {
            final int[] colors = AlkuGramUIEffects.colors(gradient);
            style.gradient = colors.length > 6 ? java.util.Arrays.copyOf(colors, 6) : colors;
        }
        final Object speed = pick(values, "flow_speed", "flowSpeed");
        if (speed instanceof Number) {
            style.flowSpeed = Math.max(0.1f, Math.min(5f, ((Number) speed).floatValue()));
        }
        final Object animation = pick(values, "cover_animation", "coverAnimation");
        if (animation instanceof String) {
            final String a = ((String) animation).toLowerCase(java.util.Locale.ROOT);
            if (a.equals("none") || a.equals("pulse") || a.equals("spin") || a.equals("float")) {
                style.coverAnimation = a;
            }
        }
        return style;
    }

    private final ArrayList<Runnable> styleListeners = new ArrayList<>();

    /** Runs on the main thread whenever the player style, the plugins' buttons or their services change. */
    public void addStyleListener(Runnable listener) {
        if (!styleListeners.contains(listener)) {
            styleListeners.add(listener);
        }
    }

    public void removeStyleListener(Runnable listener) {
        styleListeners.remove(listener);
    }

    private void notifyStyleChanged(JSONObject previous) {
        final JSONObject now = getStyle();
        if (previous == now || (previous != null && now != null && previous.toString().equals(now.toString()))) {
            return;
        }
        notifyPlayerUi();
    }

    /** The style, the buttons or the services changed: an open player redraws. Main thread. */
    private void notifyPlayerUi() {
        for (Runnable listener : new ArrayList<>(styleListeners)) {
            listener.run();
        }
    }

    private static String alkuL(String ru, String en, String zh, String ar) {
        return AlkuGramLang.alkuL(ru, en, zh, ar);
    }

    // region Commands (any thread)

    /** {@code request} is the command's JSON payload. Returns the command's JSON result, if it has one. Never waits. */
    public static String handle(String owner, String command, JSONObject request) {
        if (request == null) {
            request = new JSONObject();
        }
        switch (command) {
            case "player.current": {
                final JSONObject value;
                synchronized (shared.snapshotLock) {
                    value = shared.snapshot == null ? null : withLivePosition(shared.snapshot, shared.snapshotTime);
                }
                if (value == null) {
                    // The first call may come before anything else started following the player.
                    AndroidUtilities.runOnUIThread(() -> {
                        if (!shared.isObserving) {
                            shared.isObserving = true;
                            shared.updateObserving();
                        }
                    });
                }
                return value == null ? "{}" : value.toString();
            }
            case "player.info": {
                try {
                    return new JSONObject().put("providers", true).put("app_store", false).put("platform", "android").toString();
                } catch (Exception e) {
                    return "{}";
                }
            }
            default:
                break;
        }
        final JSONObject finalRequest = request;
        AndroidUtilities.runOnUIThread(() -> shared.perform(owner, command, finalRequest));
        return null;
    }

    private void perform(String owner, String command, JSONObject request) {
        if (TextUtils.isEmpty(owner)) {
            return;
        }
        if (!isObserving) {
            isObserving = true;
            updateObserving();
        }
        switch (command) {
            case "player.style": {
                final JSONObject previous = getStyle();
                final JSONObject values = request.optJSONObject("values");
                if (values == null || values.length() == 0) {
                    styles.remove(owner);
                } else {
                    styles.remove(owner);
                    styles.put(owner, values);
                }
                notifyStyleChanged(previous);
                break;
            }
            case "player.add_button": {
                final String id = request.optString("id", "");
                if (id.isEmpty()) {
                    return;
                }
                final Button button = new Button(owner, id, request.optString("title", id), request.isNull("icon") ? null : request.optString("icon", null));
                boolean replaced = false;
                for (int i = 0; i < buttons.size(); i++) {
                    if (buttons.get(i).owner.equals(owner) && buttons.get(i).id.equals(id)) {
                        buttons.set(i, button);
                        replaced = true;
                        break;
                    }
                }
                if (!replaced) {
                    buttons.add(button);
                }
                notifyPlayerUi();
                break;
            }
            case "player.remove_button": {
                final String id = request.isNull("id") ? null : request.optString("id", null);
                if (buttons.removeIf(b -> b.owner.equals(owner) && (id == null || b.id.equals(id)))) {
                    notifyPlayerUi();
                }
                break;
            }
            case "player.listen":
                if (request.optBoolean("enabled", true)) {
                    listeners.put(owner, request.optBoolean("position", false));
                } else {
                    listeners.remove(owner);
                }
                updateObserving();
                break;
            case "player.control":
                control(request.optString("action", ""), request.has("value") && !request.isNull("value") ? request.optDouble("value", 0) : null);
                break;
            case "player.register_provider": {
                final String id = request.optString("id", "");
                if (id.isEmpty()) {
                    return;
                }
                final Provider provider = new Provider(owner, id, request.optString("name", id), request.isNull("icon") ? null : request.optString("icon", null), request.optBoolean("resolve", false));
                boolean replaced = false;
                for (int i = 0; i < providers.size(); i++) {
                    if (providers.get(i).key().equals(provider.key())) {
                        providers.set(i, provider);
                        replaced = true;
                        break;
                    }
                }
                if (!replaced) {
                    providers.add(provider);
                }
                notifyPlayerUi();
                break;
            }
            case "player.unregister_provider": {
                final String id = request.isNull("id") ? null : request.optString("id", null);
                if (providers.removeIf(p -> p.owner.equals(owner) && (id == null || p.id.equals(id)))) {
                    notifyPlayerUi();
                }
                break;
            }
            case "player.add_tab":
            case "player.remove_tab": {
                // The Android bottom bar has no music-service tabs yet: the search screen opens instead.
                final Provider provider = findProvider(owner, request.isNull("provider") ? null : request.optString("provider", null));
                if (provider == null) {
                    showToast(alkuL("Сервис не найден", "No such music service", "无此音乐服务", "لا توجد خدمة موسيقى كهذه"));
                } else if (command.equals("player.add_tab")) {
                    showToast(alkuL("Вкладки сервисов на нижней панели пока есть только на iOS", "Service tabs on the bottom bar are iOS-only for now", "底部栏服务标签目前仅限 iOS", "علامات تبويب الخدمات في الشريط السفلي متاحة على iOS فقط حاليًا"));
                }
                break;
            }
            case "player.open_search": {
                final Provider provider = findProvider(owner, request.isNull("provider") ? null : request.optString("provider", null));
                if (provider != null) {
                    openSearch(provider, request.isNull("query") ? null : request.optString("query", null));
                } else {
                    showToast(alkuL("Сервис не найден", "No such music service", "无此音乐服务", "لا توجد خدمة موسيقى كهذه"));
                }
                break;
            }
            case "player.play": {
                final ArrayList<Track> tracks = new ArrayList<>();
                final JSONArray raw = request.optJSONArray("tracks");
                if (raw != null) {
                    for (int i = 0; i < raw.length(); i++) {
                        final Track track = Track.parse(raw.optJSONObject(i));
                        if (track != null) {
                            tracks.add(track);
                        }
                    }
                }
                play(owner, request.isNull("provider") ? null : request.optString("provider", null), tracks, request.optInt("start", 0), request.optBoolean("open", true));
                break;
            }
            case "player.send": {
                final Object token = request.opt("token");
                final Track track = Track.parse(request.optJSONObject("track"));
                if (track == null) {
                    callback(owner, token, error("invalid track"));
                    return;
                }
                final Long peer = request.isNull("peer") || !(request.opt("peer") instanceof Number) ? null : ((Number) request.opt("peer")).longValue();
                send(owner, request.isNull("provider") ? null : request.optString("provider", null), track, peer, result -> callback(owner, token, result));
                break;
            }
            case "player.auth": {
                final Object token = request.opt("token");
                final String url = request.optString("url", "");
                if (!isHttp(url)) {
                    callback(owner, token, error("invalid url"));
                    return;
                }
                final String scheme = request.isNull("scheme") ? null : request.optString("scheme", null);
                AlkuGramPluginMusicAuth.open(owner, url, TextUtils.isEmpty(scheme) ? null : scheme, request.optBoolean("ephemeral", false), result -> callback(owner, token, result));
                break;
            }
            case "player.open_url": {
                final String url = request.optString("url", "");
                if (isHttp(url) && LaunchActivity.instance != null) {
                    org.telegram.messenger.browser.Browser.openUrl(LaunchActivity.instance, url);
                }
                break;
            }
            default:
                FileLog.d("AlkuGramPlayer: unknown command " + command);
                break;
        }
    }

    private Provider findProvider(String owner, String id) {
        for (Provider provider : providers) {
            if (provider.owner.equals(owner) && (id == null || provider.id.equals(id))) {
                return provider;
            }
        }
        return null;
    }

    /** Main thread. Everything the plugin set up goes away. */
    public static void removeAll(String owner) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            AndroidUtilities.runOnUIThread(() -> removeAll(owner));
            return;
        }
        final AlkuGramPluginMusic music = shared;
        final JSONObject previousStyle = music.getStyle();
        music.styles.remove(owner);
        music.notifyStyleChanged(previousStyle);
        final boolean removedUi = music.buttons.removeIf(b -> b.owner.equals(owner)) | music.providers.removeIf(p -> p.owner.equals(owner));
        if (removedUi) {
            music.notifyPlayerUi();
        }
        if (music.listeners.remove(owner) != null) {
            music.updateObserving();
        }
        AlkuGramPluginMusicAuth.cancelAll(owner);
        final ArrayList<HttpURLConnection> connections = music.downloads.remove(owner);
        if (connections != null) {
            for (HttpURLConnection connection : connections) {
                Utilities.externalNetworkQueue.postRunnable(connection::disconnect);
            }
        }
        if (music.currentPlaylist != null && music.currentPlaylist.owner.equals(owner)) {
            // The tracks came from the plugin's service; they stop with it.
            final MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
            if (isPluginMessage(playing)) {
                MediaController.getInstance().cleanupPlayer(true, true);
            }
            music.currentPlaylist = null;
        }
    }

    // endregion

    // region Calling into plugins

    private static Runtime runtime(String owner) {
        return owner.startsWith("py-") ? AlkuGramPython.PLAYER_RUNTIME : AlkuGramPlugins.PLAYER_RUNTIME;
    }

    private void invoke(String owner, JSONObject payload, Utilities.Callback<Object> done) {
        runtime(owner).invokePlayerCallback(owner, payload, done);
    }

    private void callback(String owner, Object token, JSONObject result) {
        if (token == null || token == JSONObject.NULL) {
            return;
        }
        try {
            invoke(owner, new JSONObject().put("kind", "callback").put("token", token).put("result", result), null);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static JSONObject error(String text) {
        try {
            return new JSONObject().put("error", text);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** A tap on a plugin's button in the player. */
    public void buttonPressed(Button button) {
        Object track;
        synchronized (snapshotLock) {
            track = snapshot == null ? null : snapshot.opt("track");
        }
        try {
            invoke(button.owner, new JSONObject().put("kind", "button").put("id", button.id).put("track", track == null ? JSONObject.NULL : track), null);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    // endregion

    // region Player events

    private boolean registered;

    /**
     * Follows the music player once any plugin has used the player API (so current() has data even without a
     * listener); events go only to plugins that listen.
     */
    private void updateObserving() {
        if (isObserving && !registered) {
            registered = true;
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                NotificationCenter.getInstance(a).addObserver(this, NotificationCenter.messagePlayingDidStart);
                NotificationCenter.getInstance(a).addObserver(this, NotificationCenter.messagePlayingPlayStateChanged);
                NotificationCenter.getInstance(a).addObserver(this, NotificationCenter.messagePlayingDidReset);
            }
            stateUpdated();
        }
        updatePositionTimer();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        stateUpdated();
    }

    private void stateUpdated() {
        final MediaController controller = MediaController.getInstance();
        final MessageObject playing = controller.getPlayingMessageObject();
        if (playing == null || !playing.isMusic()) {
            if (lastTrackKey != null) {
                lastTrackKey = null;
                lastPlaying = null;
                setSnapshot(null);
                broadcast("stop", new JSONObject());
            }
            updatePositionTimer();
            return;
        }
        final boolean isPlaying = !controller.isMessagePaused();
        final JSONObject state = stateObject(playing, isPlaying);
        setSnapshot(state);
        final String key = playing.getDialogId() + "_" + playing.getId() + "_" + (playing.getDocument() == null ? 0 : playing.getDocument().id);
        if (!key.equals(lastTrackKey)) {
            lastTrackKey = key;
            lastPlaying = isPlaying;
            broadcast("track", state);
        } else if (lastPlaying == null || isPlaying != lastPlaying) {
            lastPlaying = isPlaying;
            broadcast(isPlaying ? "play" : "pause", state);
        }
        if (isPlaying && isPluginMessage(playing)) {
            prefetchNext(playing);
        }
        updatePositionTimer();
    }

    private static JSONObject stateObject(MessageObject playing, boolean isPlaying) {
        final JSONObject object = new JSONObject();
        try {
            final double duration = playing.getDuration();
            object.put("track", trackObject(playing));
            object.put("playing", isPlaying);
            object.put("position", playing.audioProgressSec > 0 ? (double) playing.audioProgressSec : playing.audioProgress * duration);
            object.put("duration", duration);
            object.put("rate", (double) MediaController.getInstance().getPlaybackSpeed(true));
        } catch (Exception e) {
            FileLog.e(e);
        }
        return object;
    }

    /** The player reports its position as of a moment; a playing track has moved on since. */
    private static JSONObject withLivePosition(JSONObject object, long time) {
        try {
            final JSONObject copy = new JSONObject(object.toString());
            if (copy.optBoolean("playing")) {
                double live = copy.optDouble("position", 0) + Math.max(0, SystemClock.elapsedRealtime() - time) / 1000.0 * copy.optDouble("rate", 1.0);
                final double duration = copy.optDouble("duration", 0);
                if (duration > 0) {
                    live = Math.min(live, duration);
                }
                copy.put("position", live);
            }
            return copy;
        } catch (Exception e) {
            return object;
        }
    }

    private void setSnapshot(JSONObject value) {
        synchronized (snapshotLock) {
            snapshot = value;
            snapshotTime = SystemClock.elapsedRealtime();
        }
    }

    private void updatePositionTimer() {
        boolean wantsPosition = false;
        for (Boolean position : listeners.values()) {
            if (position) {
                wantsPosition = true;
                break;
            }
        }
        // The timer also keeps the next plugin track's link fresh while a long track plays.
        final boolean pluginPlaying = currentPlaylist != null;
        final boolean run = (wantsPosition || pluginPlaying) && lastPlaying != null && lastPlaying;
        if (run && positionTimer == null) {
            positionTimer = new Runnable() {
                private int ticks;

                @Override
                public void run() {
                    if (positionTimer != this) {
                        return;
                    }
                    final MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
                    if (playing != null && playing.isMusic()) {
                        final JSONObject state = stateObject(playing, !MediaController.getInstance().isMessagePaused());
                        setSnapshot(state);
                        for (Map.Entry<String, Boolean> entry : listeners.entrySet()) {
                            if (entry.getValue()) {
                                try {
                                    invoke(entry.getKey(), new JSONObject().put("kind", "event").put("event", "position").put("data", state), null);
                                } catch (Exception ignore) {
                                }
                            }
                        }
                        if (++ticks % 30 == 0 && isPluginMessage(playing)) {
                            prefetchNext(playing);
                        }
                    }
                    AndroidUtilities.runOnUIThread(this, 1000);
                }
            };
            AndroidUtilities.runOnUIThread(positionTimer, 1000);
        } else if (!run && positionTimer != null) {
            AndroidUtilities.cancelRunOnUIThread(positionTimer);
            positionTimer = null;
        }
    }

    private void broadcast(String event, JSONObject data) {
        for (String owner : new ArrayList<>(listeners.keySet())) {
            try {
                invoke(owner, new JSONObject().put("kind", "event").put("event", event).put("data", data), null);
            } catch (Exception ignore) {
            }
        }
    }

    /** What plugins get for a track: a plugin's own dict back, or a Telegram audio's details. */
    public static JSONObject trackObject(MessageObject message) {
        final Entry entry = entryFor(message);
        try {
            if (entry != null) {
                final JSONObject object = new JSONObject(entry.playlist.tracks.get(entry.index).raw.toString());
                object.put("source", "plugin");
                object.put("plugin", entry.playlist.owner);
                if (entry.playlist.providerId != null) {
                    object.put("provider", entry.playlist.providerId);
                }
                return object;
            }
            final JSONObject object = new JSONObject();
            object.put("source", "telegram");
            object.put("title", message.getMusicTitle(false) == null ? "" : message.getMusicTitle(false));
            object.put("performer", message.getMusicAuthor(false) == null ? "" : message.getMusicAuthor(false));
            final TLRPC.Document document = message.getDocument();
            object.put("duration", (int) message.getDuration());
            if (document != null) {
                object.put("file_id", Long.toString(document.id));
                final String fileName = FileLoader.getDocumentFileName(document);
                if (!TextUtils.isEmpty(fileName)) {
                    object.put("file_name", fileName);
                }
            }
            if (message.getId() > 0) {
                object.put("chat_id", AlkuGramPluginApi.pluginDialogId(message.getDialogId()));
                object.put("message_id", message.getId());
            }
            return object;
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    // endregion

    // region Control

    private void control(String action, Double value) {
        final MediaController controller = MediaController.getInstance();
        final MessageObject playing = controller.getPlayingMessageObject();
        switch (action) {
            case "play":
                if (playing != null && controller.isMessagePaused()) {
                    controller.playMessage(playing);
                }
                break;
            case "pause":
                if (playing != null && !controller.isMessagePaused()) {
                    controller.pauseMessage(playing);
                }
                break;
            case "toggle":
                if (playing != null) {
                    if (controller.isMessagePaused()) {
                        controller.playMessage(playing);
                    } else {
                        controller.pauseMessage(playing);
                    }
                }
                break;
            case "next":
                controller.playNextMessage();
                break;
            case "previous":
                controller.playPreviousMessage();
                break;
            case "seek":
                if (playing != null && value != null && playing.getDuration() > 0) {
                    controller.seekToProgress(playing, (float) Math.max(0, Math.min(1, value / playing.getDuration())));
                }
                break;
            case "stop":
                controller.cleanupPlayer(true, true);
                break;
            default:
                break;
        }
    }

    // endregion

    // region Music services

    /** Main thread. {@code done} gets the tracks, or null and an error text. */
    public void search(Provider provider, String query, int page, Utilities.Callback2<ArrayList<Track>, String> done) {
        try {
            invoke(provider.owner, new JSONObject().put("kind", "search").put("provider", provider.id).put("query", query).put("page", page), result -> {
                if (result instanceof JSONObject && ((JSONObject) result).has("error")) {
                    done.run(null, ((JSONObject) result).optString("error"));
                } else if (result instanceof JSONArray) {
                    final ArrayList<Track> tracks = new ArrayList<>();
                    final JSONArray items = (JSONArray) result;
                    for (int i = 0; i < items.length(); i++) {
                        final Track track = Track.parse(items.optJSONObject(i));
                        if (track != null) {
                            tracks.add(track);
                        }
                    }
                    done.run(tracks, null);
                } else {
                    done.run(null, alkuL("Плагин не ответил", "The plugin didn't answer", "插件无响应", "لم ترد الإضافة"));
                }
            });
        } catch (Exception e) {
            done.run(null, e.getMessage());
        }
    }

    /** Main thread. Asks the plugin for the stream URL of a track that came without one. */
    private void resolve(String owner, String providerId, Track track, Utilities.Callback<Track> done) {
        if (track.url != null) {
            done.run(track);
            return;
        }
        boolean canResolve = false;
        for (Provider provider : providers) {
            if (provider.owner.equals(owner) && provider.id.equals(providerId) && provider.hasResolve) {
                canResolve = true;
                break;
            }
        }
        if (providerId == null || !canResolve) {
            done.run(null);
            return;
        }
        try {
            invoke(owner, new JSONObject().put("kind", "resolve").put("provider", providerId).put("track", track.raw), result -> {
                if (!(result instanceof JSONObject) || ((JSONObject) result).has("error")) {
                    done.run(null);
                    return;
                }
                try {
                    final JSONObject merged = new JSONObject(track.raw.toString());
                    final JSONObject raw = (JSONObject) result;
                    for (Iterator<String> it = raw.keys(); it.hasNext(); ) {
                        final String key = it.next();
                        merged.put(key, raw.get(key));
                    }
                    done.run(Track.parse(merged));
                } catch (Exception e) {
                    done.run(null);
                }
            });
        } catch (Exception e) {
            done.run(null);
        }
    }

    public void play(String owner, String providerId, ArrayList<Track> tracks, int start, boolean openPlayer) {
        if (tracks.isEmpty()) {
            return;
        }
        final int account = UserConfig.selectedAccount;
        final Playlist playlist = new Playlist(++playlistCounter, owner, providerId, tracks);
        // MediaController plays its list from the end towards the start ("next" is the lower index once sorted by
        // id), so the first track gets the lowest id.
        final int count = tracks.size();
        final int base = nextMessageId;
        nextMessageId += count + 1;
        final ArrayList<MessageObject> messages = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            final MessageObject message = makeMessage(account, -(base + count - i), tracks.get(i));
            playlist.messages.add(message);
            entries.put(message.getDocument().id, new Entry(playlist, i));
            messages.add(message);
        }
        currentPlaylist = playlist;
        final int index = Math.max(0, Math.min(start, count - 1));
        MediaController.getInstance().setPlaylist(messages, messages.get(index), 0, false, null);
        if (openPlayer) {
            openPlayer();
        }
    }

    private static MessageObject makeMessage(int account, int id, Track track) {
        final TLRPC.TL_message message = new TLRPC.TL_message();
        message.out = true;
        message.id = id;
        message.peer_id = new TLGen_Peer_peerUser();
        message.from_id = new TLGen_Peer_peerUser();
        message.peer_id.user_id = message.from_id.user_id = UserConfig.getInstance(account).getClientUserId();
        message.dialog_id = message.peer_id.user_id;
        message.date = (int) (System.currentTimeMillis() / 1000);
        message.message = "";
        message.attachPath = "";
        message.media = new TLRPC.TL_messageMediaDocument();
        message.media.flags |= 3;
        message.media.document = new TLRPC.TL_document();
        message.flags |= TLRPC.MESSAGE_FLAG_HAS_MEDIA | TLRPC.MESSAGE_FLAG_HAS_FROM_ID;
        final TLRPC.Document document = message.media.document;
        long docId;
        do {
            docId = Math.abs(Utilities.random.nextLong());
        } while (docId == 0 || entries.containsKey(docId));
        document.id = docId;
        document.access_hash = 0;
        document.file_reference = new byte[0];
        document.date = message.date;
        document.mime_type = track.mimeType != null ? track.mimeType : "audio/mpeg";
        document.size = 0;
        document.dc_id = 0;
        final TLRPC.TL_documentAttributeAudio audio = new TLRPC.TL_documentAttributeAudio();
        audio.duration = track.duration;
        audio.title = track.title;
        audio.performer = track.performer;
        audio.flags |= 3;
        document.attributes.add(audio);
        final TLRPC.TL_documentAttributeFilename fileName = new TLRPC.TL_documentAttributeFilename();
        fileName.file_name = track.title + "." + track.fileExtension(null);
        document.attributes.add(fileName);
        return new MessageObject(account, message, false, true);
    }

    private void openPlayer() {
        final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        // Once the playlist has reached the player (setPlaylist starts it on this thread, but asynchronously for links
        // the plugin still has to give).
        AndroidUtilities.runOnUIThread(() -> {
            final BaseFragment last = LaunchActivity.getSafeLastFragment();
            if (last != null && last.getParentActivity() != null && MediaController.getInstance().getPlayingMessageObject() != null) {
                last.showDialog(new org.telegram.ui.Components.AudioPlayerAlert(last.getParentActivity(), last.getResourceProvider()));
            }
        }, 300);
    }

    public void openSearch(Provider provider, String query) {
        final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (fragment != null) {
            fragment.presentFragment(new org.telegram.ui.AlkuGram.AlkuGramPluginMusicSearchActivity(provider, query));
        }
    }

    /** From the player: one service opens at once, several are offered in a menu. */
    public void presentServices() {
        final ArrayList<Provider> list = getProviders();
        if (list.isEmpty()) {
            return;
        }
        if (list.size() == 1) {
            openSearch(list.get(0), null);
            return;
        }
        final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        final CharSequence[] names = new CharSequence[list.size()];
        for (int i = 0; i < list.size(); i++) {
            names[i] = list.get(i).name;
        }
        final org.telegram.ui.ActionBar.AlertDialog.Builder builder = new org.telegram.ui.ActionBar.AlertDialog.Builder(fragment.getParentActivity());
        builder.setTitle(alkuL("Музыкальные сервисы", "Music Services", "音乐服务", "خدمات الموسيقى"));
        builder.setItems(names, (dialog, which) -> openSearch(list.get(which), null));
        fragment.showDialog(builder.create());
    }

    // endregion

    // region Playback of plugin tracks (MediaController, main thread)

    public static boolean isPluginMessage(MessageObject message) {
        return entryFor(message) != null;
    }

    private static Entry entryFor(MessageObject message) {
        if (message == null || message.getId() >= 0) {
            return null;
        }
        final TLRPC.Document document = message.getDocument();
        return document == null ? null : entries.get(document.id);
    }

    /** True when the track's stream link is there and fresh: MediaController can play it now. */
    public static boolean isReady(MessageObject message) {
        final Entry entry = entryFor(message);
        return entry != null && entry.playlist.isReady(entry.index);
    }

    /** The http stream and its headers for a plugin track, or null for any other message. */
    public static String streamUrl(MessageObject message) {
        final Entry entry = entryFor(message);
        return entry == null ? null : entry.playlist.tracks.get(entry.index).url;
    }

    public static Map<String, String> streamHeaders(MessageObject message) {
        final Entry entry = entryFor(message);
        return entry == null ? null : entry.playlist.tracks.get(entry.index).headers;
    }

    /** The plugin's artwork URL for a plugin track's document, or null. */
    public static String artworkUrl(TLRPC.Document document) {
        if (document == null || entries.isEmpty()) {
            return null;
        }
        final Entry entry = entries.get(document.id);
        return entry == null ? null : entry.playlist.tracks.get(entry.index).artwork;
    }

    /**
     * Gets the track's stream link (asked from the plugin if it came without one or it may have expired);
     * {@code done} runs on the main thread with whether it can play.
     */
    public static void prepare(MessageObject message, Utilities.Callback<Boolean> done) {
        final Entry entry = entryFor(message);
        if (entry == null) {
            done.run(false);
            return;
        }
        entry.playlist.prepare(entry.index, ok -> {
            if (ok) {
                entry.playlist.failures = 0;
            } else {
                entry.playlist.failures++;
            }
            done.run(ok);
        });
    }

    /** Skips a track the service won't play, but stops rather than run through a whole list of them. */
    public static boolean shouldSkipFailed(MessageObject message) {
        final Entry entry = entryFor(message);
        return entry != null && entry.playlist.failures < 3;
    }

    /** Called with the track MediaController plays after the current one: its link is got ready now. */
    public static void prefetch(MessageObject next) {
        final Entry entry = entryFor(next);
        if (entry != null && !entry.playlist.isReady(entry.index)) {
            entry.playlist.prepare(entry.index, ok -> {
            });
        }
    }

    private void prefetchNext(MessageObject playing) {
        final Entry entry = entryFor(playing);
        if (entry == null) {
            return;
        }
        final int count = entry.playlist.messages.size();
        if (count < 2) {
            return;
        }
        int next = entry.index + (SharedConfig.playOrderReversed ? -1 : 1);
        if (next >= count) {
            next = 0;
        } else if (next < 0) {
            next = count - 1;
        }
        prefetch(entry.playlist.messages.get(next));
    }

    private static final class Entry {
        final Playlist playlist;
        final int index;

        Entry(Playlist playlist, int index) {
            this.playlist = playlist;
            this.index = index;
        }
    }

    /** Tracks from a plugin's music service as a playlist. */
    private static final class Playlist {
        /** A resolved link older than this is asked again before it plays. */
        static final long LINK_LIFETIME_MS = 4 * 60 * 1000;

        final long playlistId;
        final String owner;
        final String providerId;
        final ArrayList<Track> tracks;
        final ArrayList<Track> originalTracks;
        final ArrayList<MessageObject> messages = new ArrayList<>();
        final long[] preparedAt;
        final HashMap<Integer, ArrayList<Utilities.Callback<Boolean>>> preparing = new HashMap<>();
        int failures;

        Playlist(long playlistId, String owner, String providerId, ArrayList<Track> tracks) {
            this.playlistId = playlistId;
            this.owner = owner;
            this.providerId = providerId;
            this.tracks = new ArrayList<>(tracks);
            this.originalTracks = new ArrayList<>(tracks);
            this.preparedAt = new long[tracks.size()];
        }

        boolean resolvesLink(int index) {
            return originalTracks.get(index).url == null;
        }

        boolean isReady(int index) {
            if (tracks.get(index).url == null) {
                return false;
            }
            return !resolvesLink(index) || SystemClock.elapsedRealtime() - preparedAt[index] < LINK_LIFETIME_MS;
        }

        void prepare(int index, Utilities.Callback<Boolean> done) {
            if (isReady(index)) {
                done.run(true);
                return;
            }
            ArrayList<Utilities.Callback<Boolean>> waiting = preparing.get(index);
            if (waiting != null) {
                waiting.add(done);
                return;
            }
            waiting = new ArrayList<>();
            waiting.add(done);
            preparing.put(index, waiting);
            // The track's old link is no use: the plugin is asked again.
            tracks.set(index, originalTracks.get(index));
            shared.resolve(owner, providerId, tracks.get(index), resolved -> {
                final boolean ok = resolved != null && resolved.url != null;
                if (ok) {
                    tracks.set(index, resolved);
                    preparedAt[index] = SystemClock.elapsedRealtime();
                }
                final ArrayList<Utilities.Callback<Boolean>> callbacks = preparing.remove(index);
                if (callbacks != null) {
                    for (Utilities.Callback<Boolean> callback : callbacks) {
                        callback.run(ok);
                    }
                }
            });
        }
    }

    // endregion

    // region Sending to a chat

    /** Sends the playing plugin track (from the player's menu). */
    public void sendCurrentTrack() {
        final Entry entry = entryFor(MediaController.getInstance().getPlayingMessageObject());
        if (entry == null) {
            return;
        }
        send(entry.playlist.owner, entry.playlist.providerId, entry.playlist.tracks.get(entry.index), null, result -> {
        });
    }

    /**
     * Downloads the track and sends it as audio (title, performer). Without {@code dialogId} (a plugin dialog id) the
     * user picks the chat; nothing goes out until they do.
     */
    public void send(String owner, String providerId, Track track, Long dialogId, Utilities.Callback<JSONObject> done) {
        final Utilities.Callback<Long> deliver = androidDialogId -> {
            showToast(alkuL("Загружаю «" + track.title + "»…", "Downloading “" + track.title + "”…", "正在下载「" + track.title + "」…", "جارٍ تنزيل «" + track.title + "»…"));
            resolve(owner, providerId, track, resolved -> {
                if (resolved == null || resolved.url == null) {
                    showToast(alkuL("Нет ссылки на трек", "The track has no link", "该曲目没有链接", "المقطع ليس له رابط"));
                    done.run(error("no url"));
                    return;
                }
                download(owner, resolved, file -> {
                    if (file == null) {
                        showToast(alkuL("Не удалось скачать трек", "Couldn't download the track", "无法下载曲目", "تعذّر تنزيل المقطع"));
                        done.run(error("download failed"));
                        return;
                    }
                    final int account = UserConfig.selectedAccount;
                    final MessageObject audio = audioMessage(account, resolved, file);
                    final ArrayList<MessageObject> audios = new ArrayList<>();
                    audios.add(audio);
                    SendMessagesHelper.prepareSendingAudioDocuments(AccountInstance.getInstance(account), audios, null, androidDialogId, null, null, null, true, 0, 0, null, null, 0, false, 0);
                    showToast(alkuL("Трек отправлен", "Track sent", "曲目已发送", "تم إرسال المقطع"));
                    try {
                        done.run(new JSONObject().put("ok", true).put("chat_id", AlkuGramPluginApi.pluginDialogId(androidDialogId)));
                    } catch (Exception e) {
                        done.run(new JSONObject());
                    }
                });
            });
        };
        if (dialogId != null) {
            if (dialogId == 0) {
                done.run(error("invalid peer"));
                return;
            }
            deliver.run(AlkuGramPluginApi.androidDialogId(dialogId));
            return;
        }
        final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (fragment == null) {
            done.run(error("no window"));
            return;
        }
        final android.os.Bundle args = new android.os.Bundle();
        args.putBoolean("onlySelect", true);
        args.putInt("dialogsType", org.telegram.ui.DialogsActivity.DIALOGS_TYPE_FORWARD);
        args.putString("selectAlertString", null);
        final org.telegram.ui.DialogsActivity picker = new org.telegram.ui.DialogsActivity(args);
        final boolean[] picked = {false};
        picker.setDelegate((dialogsFragment, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
            if (dids == null || dids.isEmpty()) {
                return false;
            }
            picked[0] = true;
            dialogsFragment.finishFragment();
            deliver.run(dids.get(0).dialogId);
            return true;
        });
        fragment.presentFragment(picker);
    }

    private static MessageObject audioMessage(int account, Track track, File file) {
        final TLRPC.TL_message message = new TLRPC.TL_message();
        message.out = true;
        message.id = 0;
        message.peer_id = new TLGen_Peer_peerUser();
        message.from_id = new TLGen_Peer_peerUser();
        message.peer_id.user_id = message.from_id.user_id = UserConfig.getInstance(account).getClientUserId();
        message.date = (int) (System.currentTimeMillis() / 1000);
        message.message = "";
        message.attachPath = file.getAbsolutePath();
        message.media = new TLRPC.TL_messageMediaDocument();
        message.media.flags |= 3;
        message.media.document = new TLRPC.TL_document();
        message.flags |= TLRPC.MESSAGE_FLAG_HAS_MEDIA | TLRPC.MESSAGE_FLAG_HAS_FROM_ID;
        final TLRPC.Document document = message.media.document;
        document.id = 0;
        document.access_hash = 0;
        document.file_reference = new byte[0];
        document.date = message.date;
        document.mime_type = track.mimeType != null ? track.mimeType : "audio/" + ("m4a".equals(fileExtensionOf(file)) ? "mp4" : "mpeg");
        document.size = file.length();
        document.dc_id = 0;
        final TLRPC.TL_documentAttributeAudio audio = new TLRPC.TL_documentAttributeAudio();
        audio.duration = track.duration;
        audio.title = track.title;
        audio.performer = track.performer;
        audio.flags |= 3;
        document.attributes.add(audio);
        final TLRPC.TL_documentAttributeFilename fileName = new TLRPC.TL_documentAttributeFilename();
        fileName.file_name = file.getName();
        document.attributes.add(fileName);
        return new MessageObject(account, message, false, true);
    }

    private static String fileExtensionOf(File file) {
        final String name = file.getName();
        final int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase();
    }

    /** The whole file, with the plugin's headers, into the cache folder. {@code done} runs on the main thread. */
    private void download(String owner, Track track, Utilities.Callback<File> done) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            File result = null;
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(track.url).openConnection();
                final HttpURLConnection registered = connection;
                AndroidUtilities.runOnUIThread(() -> {
                    ArrayList<HttpURLConnection> list = downloads.get(owner);
                    if (list == null) {
                        downloads.put(owner, list = new ArrayList<>());
                    }
                    list.add(registered);
                });
                connection.setConnectTimeout(30_000);
                connection.setReadTimeout(60_000);
                connection.setInstanceFollowRedirects(true);
                for (Map.Entry<String, String> header : track.headers.entrySet()) {
                    connection.setRequestProperty(header.getKey(), header.getValue());
                }
                final int status = connection.getResponseCode();
                if (status >= 200 && status < 300) {
                    final String ext = track.fileExtension(connection.getContentType());
                    String base = track.performer.isEmpty() ? track.title : track.performer + " - " + track.title;
                    base = base.replaceAll("[\\\\/:*?\"<>|\\n\\r\\t]", "_");
                    if (base.length() > 120) {
                        base = base.substring(0, 120);
                    }
                    final File directory = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "alkugram-tracks-" + Utilities.random.nextInt(Integer.MAX_VALUE));
                    directory.mkdirs();
                    final File file = new File(directory, base + "." + ext);
                    try (InputStream input = connection.getInputStream(); FileOutputStream output = new FileOutputStream(file)) {
                        final byte[] buffer = new byte[64 * 1024];
                        int read;
                        while ((read = input.read(buffer)) > 0) {
                            output.write(buffer, 0, read);
                        }
                    }
                    if (file.length() > 0) {
                        result = file;
                    }
                }
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
            final File finalResult = result;
            final HttpURLConnection finished = connection;
            AndroidUtilities.runOnUIThread(() -> {
                final ArrayList<HttpURLConnection> list = downloads.get(owner);
                if (list != null) {
                    list.remove(finished);
                }
                done.run(finalResult);
            });
        });
    }

    // endregion

    // region Helpers

    static boolean isHttp(String url) {
        if (TextUtils.isEmpty(url)) {
            return false;
        }
        final String lower = url.toLowerCase();
        return lower.startsWith("https://") || lower.startsWith("http://");
    }

    private static void showToast(String text) {
        AndroidUtilities.runOnUIThread(() -> {
            try {
                BulletinFactory.global().createSimpleBulletin(R.raw.info, text).show();
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
    }

    /**
     * One track a plugin gave: {id, title, performer, duration, artwork, url, headers, mime_type}, plus anything else
     * the plugin keeps in it (it gets the same dict back in events and button taps).
     */
    public static final class Track {
        public final JSONObject raw;
        public final String id;
        public final String title;
        public final String performer;
        public final int duration;
        public final String artwork;
        public final String url;
        public final HashMap<String, String> headers = new HashMap<>();
        public final String mimeType;

        private Track(JSONObject raw, String id, String title, String performer, int duration, String artwork, String url, String mimeType) {
            this.raw = raw;
            this.id = id;
            this.title = title;
            this.performer = performer;
            this.duration = duration;
            this.artwork = artwork;
            this.url = url;
            this.mimeType = mimeType;
        }

        public static Track parse(JSONObject source) {
            if (source == null) {
                return null;
            }
            try {
                final JSONObject raw = new JSONObject(source.toString());
                final String title = raw.optString("title", "");
                String url = raw.isNull("url") ? null : raw.optString("url", null);
                if (url != null && url.isEmpty()) {
                    url = null;
                }
                String id;
                final Object rawId = raw.opt("id");
                if (rawId instanceof String) {
                    id = (String) rawId;
                } else if (rawId instanceof Number) {
                    final double number = ((Number) rawId).doubleValue();
                    id = number == Math.rint(number) ? Long.toString((long) number) : rawId.toString();
                } else {
                    id = url != null ? url : title;
                }
                if (id.isEmpty() && title.isEmpty()) {
                    return null;
                }
                raw.put("id", id);
                String performer = raw.optString("performer", "");
                if (performer.isEmpty()) {
                    performer = raw.optString("artist", "");
                }
                String artwork = raw.isNull("artwork") ? null : raw.optString("artwork", null);
                if (artwork != null && artwork.isEmpty()) {
                    artwork = null;
                }
                String mime = raw.isNull("mime_type") ? null : raw.optString("mime_type", null);
                if (mime == null && !raw.isNull("mimeType")) {
                    mime = raw.optString("mimeType", null);
                }
                final Track track = new Track(raw, id, title.isEmpty() ? alkuL("Без названия", "Untitled", "无标题", "بلا عنوان") : title,
                    performer, Math.max(0, raw.optInt("duration", 0)), artwork, isHttp(url) ? url : null, TextUtils.isEmpty(mime) ? null : mime);
                final JSONObject headers = raw.optJSONObject("headers");
                if (headers != null) {
                    for (Iterator<String> it = headers.keys(); it.hasNext(); ) {
                        final String key = it.next();
                        track.headers.put(key, String.valueOf(headers.opt(key)));
                    }
                }
                return track;
            } catch (Exception e) {
                return null;
            }
        }

        public String fileExtension(String mimeType) {
            final String ext = raw.optString("ext", "");
            if (!ext.isEmpty()) {
                return ext;
            }
            String mime = this.mimeType != null ? this.mimeType : mimeType != null ? mimeType : "";
            final int semicolon = mime.indexOf(';');
            if (semicolon >= 0) {
                mime = mime.substring(0, semicolon);
            }
            switch (mime.trim().toLowerCase()) {
                case "audio/mp4":
                case "audio/m4a":
                case "audio/x-m4a":
                case "audio/aac":
                    return "m4a";
                case "audio/ogg":
                case "audio/opus":
                    return "ogg";
                case "audio/flac":
                case "audio/x-flac":
                    return "flac";
                case "audio/wav":
                case "audio/x-wav":
                    return "wav";
                default:
                    if (url != null) {
                        try {
                            final String path = android.net.Uri.parse(url).getLastPathSegment();
                            if (path != null) {
                                final int dot = path.lastIndexOf('.');
                                if (dot >= 0 && path.length() - dot - 1 > 0 && path.length() - dot - 1 <= 4) {
                                    return path.substring(dot + 1).toLowerCase();
                                }
                            }
                        } catch (Exception ignore) {
                        }
                    }
                    return "mp3";
            }
        }
    }

    // endregion
}
