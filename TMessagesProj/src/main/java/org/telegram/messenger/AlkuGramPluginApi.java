/*
 * AlkuGram for Android — runs a plugin's Telegram API call on the signed-in account (iOS AlkuGramApi.swift).
 * The request is a JSON object whose "_" is the method, for example {"_": "messages.sendMessage", "peer": 12345,
 * "message": "hi"}. A peer field may be a dialog id (-100… for channels, as in the Bot API and on iOS), "@username",
 * "self", or a full input object. The result is JSON; longs that do not fit in 53 bits are strings.
 */

package org.telegram.messenger;

import org.json.JSONObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.InputSerializedData;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.OutputSerializedData;
import org.telegram.tgnet.TLObject;
import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;

public final class AlkuGramPluginApi {

    public interface Callback {
        /** Main thread. Exactly one of {@code result} (JSON value) and {@code error} ({code, text}) is set. */
        void done(Object result, JSONObject error);
    }

    private static final HashMap<String, int[]> calls = new HashMap<>();

    /** A request built from the scheme: its bytes are sent as they are, and the answer is kept as bytes. */
    private static final class RawRequest extends org.telegram.tgnet.TLMethod<TLObject> {
        final byte[] bytes;

        RawRequest(byte[] bytes) {
            this.bytes = bytes;
        }

        @Override
        public String getName() {
            return "alkugram.pluginRequest";
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeBytes(bytes);
        }

        @Override
        public TLObject deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            final RawResponse response = new RawResponse();
            final int remaining = stream instanceof NativeByteBuffer ? ((NativeByteBuffer) stream).remaining() : 0;
            final byte[] rest = remaining > 0 ? stream.readData(remaining, exception) : new byte[0];
            response.data = new byte[4 + rest.length];
            response.data[0] = (byte) constructor;
            response.data[1] = (byte) (constructor >> 8);
            response.data[2] = (byte) (constructor >> 16);
            response.data[3] = (byte) (constructor >> 24);
            System.arraycopy(rest, 0, response.data, 4, rest.length);
            return response;
        }
    }

    private static final class RawResponse extends TLObject {
        byte[] data;
    }

    private static JSONObject error(int code, String text) {
        final JSONObject error = new JSONObject();
        try {
            error.put("code", code);
            error.put("text", text);
        } catch (Exception ignore) {
        }
        return error;
    }

    public static void cancel(String key) {
        final int[] call = calls.remove(key);
        if (call != null && call[1] != 0) {
            ConnectionsManager.getInstance(call[0]).cancelRequest(call[1], true);
        }
    }

    /** Main thread. */
    public static void invoke(int account, String key, Object request, Callback callback) {
        if (!UserConfig.getInstance(account).isClientActivated()) {
            callback.done(null, error(400, "NO_ACCOUNT"));
            return;
        }
        final List<AlkuGramTL.Slot> slots = AlkuGramTL.peerSlots(request);
        final int[] call = new int[]{account, 0};
        calls.put(key, call);
        resolveNames(account, slots, 0, () -> {
            if (calls.get(key) != call) {
                return;
            }
            final HashMap<String, JSONObject> resolved = new HashMap<>();
            for (AlkuGramTL.Slot slot : slots) {
                final String peerKey = AlkuGramTL.peerKey(slot.kind, slot.raw);
                if (resolved.containsKey(peerKey)) {
                    continue;
                }
                final JSONObject object = peerObject(account, slot.kind, slot.raw);
                if (object == null) {
                    final boolean wasName = slot.raw instanceof String && AlkuGramTL.integer(slot.raw) == null;
                    calls.remove(key);
                    callback.done(null, error(400, wasName ? "USERNAME_NOT_FOUND" : "PEER_NOT_FOUND"));
                    return;
                }
                resolved.put(peerKey, object);
            }
            final AlkuGramTL.Built built;
            try {
                built = AlkuGramTL.invokeBuffer(AlkuGramTL.applyingPeers(request, resolved));
            } catch (AlkuGramTL.Failure failure) {
                calls.remove(key);
                callback.done(null, error(400, failure.text));
                return;
            }
            call[1] = ConnectionsManager.getInstance(account).sendRequest(new RawRequest(built.bytes), (response, tlError) -> AndroidUtilities.runOnUIThread(() -> {
                if (calls.remove(key) != call) {
                    return;
                }
                if (tlError != null) {
                    callback.done(null, error(tlError.code, tlError.text == null ? "" : tlError.text));
                } else if (response instanceof RawResponse) {
                    final Object value = AlkuGramTL.readResult(((RawResponse) response).data, built.result);
                    if (value == null) {
                        callback.done(null, error(500, "DECODE_FAILED"));
                    } else {
                        callback.done(value, null);
                    }
                } else {
                    callback.done(null, error(500, "NO_RESPONSE"));
                }
            }));
        });
    }

    private static String normalizedName(Object raw) {
        if (!(raw instanceof String) || AlkuGramTL.integer(raw) != null) {
            return null;
        }
        final String text = (String) raw;
        final String name = text.startsWith("@") ? text.substring(1) : text;
        if (name.isEmpty() || name.equalsIgnoreCase("self") || name.equals("me")) {
            return null;
        }
        return name;
    }

    /** Resolves the @usernames that are not known yet, one after another. */
    private static void resolveNames(int account, List<AlkuGramTL.Slot> slots, int index, Runnable done) {
        final LinkedHashSet<String> names = new LinkedHashSet<>();
        for (AlkuGramTL.Slot slot : slots) {
            final String name = normalizedName(slot.raw);
            if (name != null && MessagesController.getInstance(account).getUserOrChat(name) == null) {
                names.add(name);
            }
        }
        final ArrayList<String> list = new ArrayList<>(names);
        if (index >= list.size()) {
            done.run();
            return;
        }
        final TLMethod_contacts_resolveUsername req = new TLMethod_contacts_resolveUsername();
        req.username = list.get(index);
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (response instanceof TLGen_contacts_ResolvedPeer) {
                final TLGen_contacts_ResolvedPeer resolved = (TLGen_contacts_ResolvedPeer) response;
                MessagesController.getInstance(account).putUsers(resolved.users, false);
                MessagesController.getInstance(account).putChats(resolved.chats, false);
                MessagesStorage.getInstance(account).putUsersAndChats(resolved.users, resolved.chats, false, true);
            }
            // Names that stay unknown fail in peerObject; the next one is still tried.
            final List<AlkuGramTL.Slot> remaining = new ArrayList<>();
            for (AlkuGramTL.Slot slot : slots) {
                final String name = normalizedName(slot.raw);
                if (name == null || !name.equals(req.username)) {
                    remaining.add(slot);
                }
            }
            resolveNames(account, remaining, 0, () -> done.run());
        }));
    }

    /** The plugin dialog id of a peer (iOS): a user's id, a group's negated id, -100… for channels. */
    public static long pluginDialogId(long androidDialogId) {
        if (androidDialogId >= 0) {
            return androidDialogId;
        }
        final TLGen_Chat chat = MessagesController.getInstance(UserConfig.selectedAccount).getChat(-androidDialogId);
        if (ChatObject.isChannel(chat)) {
            return -1000000000000L + androidDialogId;
        }
        return androidDialogId;
    }

    /** The Android dialog id of a plugin dialog id. */
    public static long androidDialogId(long pluginDialogId) {
        if (pluginDialogId <= -1000000000000L) {
            return pluginDialogId + 1000000000000L;
        }
        return pluginDialogId;
    }

    private static JSONObject peerObject(int account, String kind, Object raw) {
        final long selfId = UserConfig.getInstance(account).getClientUserId();
        if (raw instanceof String) {
            final String text = (String) raw;
            final String name = text.startsWith("@") ? text.substring(1) : text;
            if (name.equalsIgnoreCase("self") || name.equals("me")) {
                return wrap(kind, null, true);
            }
            if (AlkuGramTL.integer(raw) == null) {
                final TLObject object = MessagesController.getInstance(account).getUserOrChat(name);
                if (object instanceof TLGen_User && ((TLGen_User) object).id == selfId) {
                    return wrap(kind, null, true);
                }
                return object == null ? null : wrap(kind, object, false);
            }
        }
        final Long number = AlkuGramTL.integer(raw);
        if (number == null || number == 0) {
            return null;
        }
        final long dialogId = androidDialogId(number);
        if (dialogId == selfId) {
            return wrap(kind, null, true);
        }
        TLObject peer = dialogId > 0 ? MessagesController.getInstance(account).getUser(dialogId) : MessagesController.getInstance(account).getChat(-dialogId);
        if (peer == null) {
            peer = iosDecodedChat(account, number);
        }
        return peer == null ? null : wrap(kind, peer, false);
    }

    /**
     * Plugins written for iOS turn the chat ids they get into dialog ids by decoding the iOS internal id (namespace
     * in bits 32–34). Fed an Android dialog id -n of a group or channel, that arithmetic yields -2^32 - (n mod 2^32);
     * the chat is found again among the few n it can stand for. Only tried when the number names no known peer.
     */
    private static TLObject iosDecodedChat(int account, long number) {
        final long twoTo32 = 1L << 32;
        if (number > -twoTo32 || number <= -2 * twoTo32) {
            return null;
        }
        final long low = -number - twoTo32;
        for (int k = 0; k < 8; k++) {
            final TLGen_Chat chat = MessagesController.getInstance(account).getChat(low + k * twoTo32);
            if (chat != null) {
                return chat;
            }
        }
        return null;
    }

    private static JSONObject json(Object... keyValues) {
        final JSONObject object = new JSONObject();
        try {
            for (int i = 0; i + 1 < keyValues.length; i += 2) {
                object.put((String) keyValues[i], keyValues[i + 1]);
            }
        } catch (Exception ignore) {
        }
        return object;
    }

    private static JSONObject wrap(String kind, TLObject peer, boolean selfPeer) {
        if (selfPeer) {
            switch (kind) {
                case "InputUser": return json("_", "inputUserSelf");
                case "InputPeer": return json("_", "inputPeerSelf");
                case "InputDialogPeer": return json("_", "inputDialogPeer", "peer", json("_", "inputPeerSelf"));
                case "InputNotifyPeer": return json("_", "inputNotifyPeer", "peer", json("_", "inputPeerSelf"));
            }
        }
        if (peer == null) {
            return null;
        }
        switch (kind) {
            case "InputPeer":
                return inputPeer(peer);
            case "InputUser":
                return peer instanceof TLGen_User ? json("_", "inputUser", "user_id", Long.toString(((TLGen_User) peer).id), "access_hash", Long.toString(((TLGen_User) peer).access_hash)) : null;
            case "InputChannel":
                return peer instanceof TLGen_Chat && ChatObject.isChannel((TLGen_Chat) peer) ? json("_", "inputChannel", "channel_id", Long.toString(((TLGen_Chat) peer).id), "access_hash", Long.toString(((TLGen_Chat) peer).access_hash)) : null;
            case "InputDialogPeer": {
                final JSONObject input = inputPeer(peer);
                return input == null ? null : json("_", "inputDialogPeer", "peer", input);
            }
            case "InputNotifyPeer": {
                final JSONObject input = inputPeer(peer);
                return input == null ? null : json("_", "inputNotifyPeer", "peer", input);
            }
        }
        return null;
    }

    private static JSONObject inputPeer(TLObject peer) {
        if (peer instanceof TLGen_User) {
            final TLGen_User user = (TLGen_User) peer;
            return json("_", "inputPeerUser", "user_id", Long.toString(user.id), "access_hash", Long.toString(user.access_hash));
        }
        if (peer instanceof TLGen_Chat) {
            final TLGen_Chat chat = (TLGen_Chat) peer;
            if (ChatObject.isChannel(chat)) {
                return json("_", "inputPeerChannel", "channel_id", Long.toString(chat.id), "access_hash", Long.toString(chat.access_hash));
            }
            return json("_", "inputPeerChat", "chat_id", Long.toString(chat.id));
        }
        return null;
    }
}
