/*
 * AlkuGram: "Удалять непрочитанные" (iOS AlkuGramUnreadAutoDelete). My messages in private chats with people are
 * deleted for both sides when the other person has not read them within the chosen time.
 *
 * A record is made when the server confirms an outgoing message; records are kept in prefs (at most 500). One timer
 * waits for the nearest deadline; expired records are also checked on start and when the app comes to the front.
 */

package org.telegram.messenger;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.util.ArrayList;

public class AlkuGramUnreadAutoDelete implements NotificationCenter.NotificationCenterDelegate {

    private static final String KEY_QUEUE = "alkugram.unreadAutoDeleteQueue";
    private static final int MAX_RECORDS = 500;

    private static final AlkuGramUnreadAutoDelete instance = new AlkuGramUnreadAutoDelete();

    public static AlkuGramUnreadAutoDelete getInstance() {
        return instance;
    }

    private static final class Record {
        int account;
        long peerId;
        int messageId;
        long deadline;
    }

    private final ArrayList<Record> records = new ArrayList<>();
    private final boolean[] observing = new boolean[UserConfig.MAX_ACCOUNT_COUNT];
    private boolean loaded;
    private final Runnable checkRunnable = this::check;

    /** Main thread, after the application has started. */
    public void init() {
        load();
        observeAccounts();
        check();
    }

    /** Called when the app comes to the front: new accounts start being observed, overdue records are handled. */
    public void onForeground() {
        observeAccounts();
        check();
    }

    private void observeAccounts() {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (!observing[a] && UserConfig.getInstance(a).isClientActivated()) {
                observing[a] = true;
                NotificationCenter.getInstance(a).addObserver(this, NotificationCenter.messageReceivedByServer);
            }
        }
    }

    // region Storage

    private SharedPreferences prefs() {
        return AlkuGramConfig.getPreferences();
    }

    private void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        try {
            final JSONArray arr = new JSONArray(prefs().getString(KEY_QUEUE, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                final JSONObject o = arr.getJSONObject(i);
                final Record r = new Record();
                r.account = o.getInt("a");
                r.peerId = o.getLong("p");
                r.messageId = o.getInt("m");
                r.deadline = o.getLong("d");
                records.add(r);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private void save() {
        try {
            final JSONArray arr = new JSONArray();
            for (Record r : records) {
                final JSONObject o = new JSONObject();
                o.put("a", r.account);
                o.put("p", r.peerId);
                o.put("m", r.messageId);
                o.put("d", r.deadline);
                arr.put(o);
            }
            prefs().edit().putString(KEY_QUEUE, arr.toString()).apply();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    // endregion

    private static boolean isPersonalChat(int account, long peerId) {
        if (peerId <= 0 || peerId == UserConfig.getInstance(account).getClientUserId()) {
            return false;
        }
        final TLGen_User user = MessagesController.getInstance(account).getUser(peerId);
        return user == null || !user.bot;
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id != NotificationCenter.messageReceivedByServer) {
            return;
        }
        final int seconds = AlkuGramConfig.unreadAutoDeleteSeconds;
        if (seconds <= 0) {
            return;
        }
        try {
            final int newId = ((Number) args[1]).intValue();
            final long dialogId = ((Number) args[3]).longValue();
            final boolean scheduled = args.length > 6 && args[6] instanceof Boolean && (Boolean) args[6];
            if (scheduled || newId <= 0 || !isPersonalChat(account, dialogId)) {
                return;
            }
            if (args[2] instanceof TLRPC.Message && !((TLRPC.Message) args[2]).out) {
                return;
            }
            load();
            final Record r = new Record();
            r.account = account;
            r.peerId = dialogId;
            r.messageId = newId;
            r.deadline = System.currentTimeMillis() + seconds * 1000L;
            records.add(r);
            while (records.size() > MAX_RECORDS) {
                records.remove(0);
            }
            save();
            schedule();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private void schedule() {
        AndroidUtilities.cancelRunOnUIThread(checkRunnable);
        long nearest = Long.MAX_VALUE;
        for (Record r : records) {
            nearest = Math.min(nearest, r.deadline);
        }
        if (nearest != Long.MAX_VALUE) {
            AndroidUtilities.runOnUIThread(checkRunnable, Math.max(500, nearest - System.currentTimeMillis()));
        }
    }

    /** Whether the other person has read our message, or null when this is not known yet. */
    private static Boolean isRead(int account, long peerId, int messageId) {
        final MessagesController controller = MessagesController.getInstance(account);
        Integer max = controller.dialogs_read_outbox_max.get(peerId);
        if (max == null) {
            final TLGen_Dialog dialog = controller.dialogs_dict.get(peerId);
            if (dialog != null) {
                max = dialog.read_outbox_max_id;
            }
        }
        return max == null ? null : messageId <= max;
    }

    private void check() {
        load();
        final long now = System.currentTimeMillis();
        boolean changed = false;
        for (int i = records.size() - 1; i >= 0; i--) {
            final Record r = records.get(i);
            if (r.deadline > now) {
                continue;
            }
            if (r.account < 0 || r.account >= UserConfig.MAX_ACCOUNT_COUNT || !UserConfig.getInstance(r.account).isClientActivated()) {
                // The account is not signed in (or not loaded yet): keep the record for the next check.
                continue;
            }
            final Boolean read = isRead(r.account, r.peerId, r.messageId);
            if (read == null) {
                continue;
            }
            records.remove(i);
            changed = true;
            if (!read && isPersonalChat(r.account, r.peerId)) {
                final ArrayList<Integer> ids = new ArrayList<>();
                ids.add(r.messageId);
                MessagesController.getInstance(r.account).deleteMessages(ids, null, null, r.peerId, 0, true, 0);
            }
        }
        if (changed) {
            save();
        }
        // Records whose read state is still unknown are retried in a minute.
        boolean pending = false;
        for (Record r : records) {
            if (r.deadline <= now) {
                pending = true;
                break;
            }
        }
        if (pending) {
            AndroidUtilities.cancelRunOnUIThread(checkRunnable);
            AndroidUtilities.runOnUIThread(checkRunnable, 60_000);
        } else {
            schedule();
        }
    }
}
