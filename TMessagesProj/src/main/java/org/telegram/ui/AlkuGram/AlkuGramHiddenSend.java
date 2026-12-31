/*
 * AlkuGram for Android: hidden messages in a chat. Port of the iOS AlkuGramHiddenSend (build 270): turning the mode
 * on and off from the Send button's menu, finding whose devices a message is sealed for, sealing texts on send, and
 * comparing keys from a profile.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import org.telegram.messenger.AlkuGramHidden;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;

public final class AlkuGramHiddenSend {

    private AlkuGramHiddenSend() {
    }

    public static final int ERROR_UNSUPPORTED = 1, ERROR_NOBODY = 2, ERROR_TOO_MANY = 3;

    /** The device keys to seal for, per user, and which users' keys are new since first seen. */
    public static final class Recipients {
        public final HashMap<Long, List<byte[]>> keys;
        public final ArrayList<Long> changedUserIds;

        Recipients(HashMap<Long, List<byte[]>> keys, ArrayList<Long> changed) {
            this.keys = keys;
            this.changedUserIds = changed;
        }

        public List<byte[]> allKeys() {
            ArrayList<Long> ids = new ArrayList<>(keys.keySet());
            Collections.sort(ids);
            ArrayList<byte[]> all = new ArrayList<>();
            for (Long id : ids) {
                all.addAll(keys.get(id));
            }
            return all;
        }

        public int readers(int account) {
            long me = UserConfig.getInstance(account).getClientUserId();
            int n = 0;
            for (Long id : keys.keySet()) {
                if (id != me) n++;
            }
            return n;
        }
    }

    public interface RecipientsCallback {
        void onResult(Recipients recipients, int error);
    }

    private interface IdsCallback {
        void run(List<Long> ids);
    }

    /** Whether hidden mode can be offered at all in this chat (not secret chats, bots or broadcast channels). */
    public static boolean isSupportedChat(int account, long dialogId) {
        if (dialogId == 0 || DialogObject.isEncryptedDialog(dialogId)) {
            return false;
        }
        MessagesController mc = MessagesController.getInstance(account);
        if (DialogObject.isUserDialog(dialogId)) {
            TLGen_User user = mc.getUser(dialogId);
            return user != null && !user.bot;
        }
        TLGen_Chat chat = mc.getChat(-dialogId);
        return chat != null && !(ChatObject.isChannel(chat) && !chat.megagroup);
    }

    /** The Telegram user ids whose devices a hidden message here is sealed for, the account itself included. */
    private static void memberIds(int account, long dialogId, IdsCallback done) {
        final long me = UserConfig.getInstance(account).getClientUserId();
        final MessagesController mc = MessagesController.getInstance(account);
        if (!isSupportedChat(account, dialogId)) {
            done.run(null);
            return;
        }
        if (DialogObject.isUserDialog(dialogId)) {
            if (dialogId == me) {
                // Saved Messages: hidden notes, for the account's own devices only.
                done.run(Collections.singletonList(me));
            } else {
                ArrayList<Long> ids = new ArrayList<>();
                ids.add(me);
                ids.add(dialogId);
                done.run(ids);
            }
            return;
        }
        final TLGen_Chat chat = mc.getChat(-dialogId);
        if (ChatObject.isChannel(chat)) {
            TLMethod_channels_getParticipants req = new TLMethod_channels_getParticipants();
            req.channel = mc.getInputChannel(chat.id);
            req.filter = new TLGen_ChannelParticipantsFilter_channelParticipantsRecent();
            req.offset = 0;
            req.limit = 200;
            ConnectionsManager.getInstance(account).sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
                if (!(res instanceof TLGen_channels_ChannelParticipants_channelParticipants)) {
                    done.run(null);
                    return;
                }
                TLGen_channels_ChannelParticipants_channelParticipants r = (TLGen_channels_ChannelParticipants_channelParticipants) res;
                mc.putUsers(r.users, false);
                ArrayList<Long> ids = new ArrayList<>();
                ids.add(me);
                for (TLRPC.ChannelParticipant p : r.participants) {
                    long id = MessageObject.getPeerId(p.peer);
                    if (id > 0 && !ids.contains(id)) {
                        ids.add(id);
                    }
                }
                done.run(ids);
            }));
            return;
        }
        TLMethod_messages_getFullChat req = new TLMethod_messages_getFullChat();
        req.chat_id = chat.id;
        ConnectionsManager.getInstance(account).sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
            if (!(res instanceof TLGen_messages_ChatFull) || ((TLGen_messages_ChatFull) res).full_chat == null
                    || ((TLGen_messages_ChatFull) res).full_chat.participants == null) {
                done.run(null);
                return;
            }
            TLGen_messages_ChatFull r = (TLGen_messages_ChatFull) res;
            mc.putUsers(r.users, false);
            ArrayList<Long> ids = new ArrayList<>();
            ids.add(me);
            for (TLRPC.ChatParticipant p : r.full_chat.participants.participants) {
                if (p.user_id > 0 && !ids.contains(p.user_id)) {
                    ids.add(p.user_id);
                }
            }
            done.run(ids);
        }));
    }

    /** The keys a hidden message in this chat goes to (UI thread). */
    public static void recipients(int account, long dialogId, boolean force, RecipientsCallback done) {
        final long me = UserConfig.getInstance(account).getClientUserId();
        memberIds(account, dialogId, ids -> {
            if (ids == null) {
                done.onResult(null, ERROR_UNSUPPORTED);
                return;
            }
            // The own key goes up first, so the account's other devices are found too and can read what this one sends.
            AlkuGramHidden.registerIfNeeded(account, false, ok -> AlkuGramHidden.lookup(ids, force, found -> {
                HashMap<Long, List<byte[]>> keys = new HashMap<>(found);
                byte[] mine = AlkuGramHidden.publicKey(account);
                if (mine != null) {
                    ArrayList<byte[]> own = new ArrayList<>(keys.containsKey(me) ? keys.get(me) : Collections.emptyList());
                    boolean has = false;
                    for (byte[] k : own) {
                        if (java.util.Arrays.equals(k, mine)) {
                            has = true;
                            break;
                        }
                    }
                    if (!has) {
                        own.add(mine);
                    }
                    keys.put(me, own);
                }
                boolean others = false;
                for (Long id : keys.keySet()) {
                    if (id != me) {
                        others = true;
                        break;
                    }
                }
                if (dialogId != me && !others) {
                    done.onResult(null, ERROR_NOBODY);
                    return;
                }
                int total = 0;
                for (List<byte[]> l : keys.values()) {
                    total += l.size();
                }
                if (total > AlkuGramHidden.MAX_RECIPIENTS) {
                    done.onResult(null, ERROR_TOO_MANY);
                    return;
                }
                ArrayList<Long> changed = new ArrayList<>();
                for (Long id : keys.keySet()) {
                    if (id != me && !AlkuGramHidden.newKeys(account, id, keys.get(id)).isEmpty()) {
                        changed.add(id);
                    }
                }
                done.onResult(new Recipients(keys, changed), 0);
            }));
        });
    }

    public static String errorText(int error, boolean isGroup) {
        switch (error) {
            case ERROR_UNSUPPORTED:
                return alkuL("Скрытые сообщения работают в личных чатах и группах (не в каналах, секретных чатах и с ботами).", "Hidden messages work in private chats and groups (not in channels, secret chats or with bots).", "隐藏消息可用于私聊和群组（不可用于频道、秘密聊天和机器人）。", "تعمل الرسائل المخفية في المحادثات الخاصة والمجموعات (وليس في القنوات أو السرية أو مع البوتات).");
            case ERROR_NOBODY:
                return isGroup
                        ? alkuL("В этой группе нет других пользователей AlkuGram со скрытыми сообщениями. Их никто не смог бы прочитать.", "Nobody else in this group uses AlkuGram hidden messages, so nobody could read them.", "本群组没有其他用户使用 AlkuGram 隐藏消息，因此无人能阅读它们。", "لا أحد آخر في هذه المجموعة يستخدم رسائل AlkuGram المخفية، فلا أحد كان ليقرأها.")
                        : alkuL("Собеседник не пользуется AlkuGram (или у него старая версия либо скрытые сообщения выключены). Он увидел бы только текст-прикрытие.", "This person doesn't use AlkuGram (or has an old version, or hidden messages turned off). They would see only the cover text.", "对方未使用 AlkuGram（或版本过旧，或已关闭隐藏消息）。他们只能看到掩盖文字。", "هذا الشخص لا يستخدم AlkuGram (أو لديه إصدار قديم، أو الرسائل المخفية معطلة). سيرى نص التغطية فقط.");
            case ERROR_TOO_MANY:
                return alkuL("В группе слишком много устройств с AlkuGram (больше " + AlkuGramHidden.MAX_RECIPIENTS + ") для одного скрытого сообщения.", "The group has too many AlkuGram devices (over " + AlkuGramHidden.MAX_RECIPIENTS + ") for one hidden message.", "群里的 AlkuGram 设备太多（超过 " + AlkuGramHidden.MAX_RECIPIENTS + "），无法发送一条隐藏消息。", "في المجموعة أجهزة AlkuGram أكثر من اللازم (أكثر من " + AlkuGramHidden.MAX_RECIPIENTS + ") لرسالة مخفية واحدة.");
            default:
                return alkuL("Не удалось связаться с сервером ключей AlkuGram.", "Couldn't reach AlkuGram's key server.", "无法连接 AlkuGram 的密钥服务器。", "تعذر الوصول إلى خادم مفاتيح AlkuGram.");
        }
    }

    private static void alert(BaseFragment fragment, String title, String text) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
        if (title != null) {
            b.setTitle(title);
        }
        b.setMessage(text);
        b.setPositiveButton(alkuL("ОК", "OK", "好", "حسنًا"), null);
        fragment.showDialog(b.create());
    }

    private static String quoted(List<String> covers, boolean ru) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(3, covers.size()); i++) {
            if (i > 0) sb.append(ru ? "», «" : "”, “");
            sb.append(covers.get(i));
        }
        return sb.toString();
    }

    /** Send button menu ▸ "Скрытое сообщение": the mode stays on for the chat until turned off the same way. */
    public static void toggleHiddenMode(BaseFragment fragment, long dialogId, Runnable updated) {
        final int account = fragment.getCurrentAccount();
        if (AlkuGramHidden.isHiddenMode(account, dialogId)) {
            AlkuGramHidden.setHiddenMode(false, account, dialogId);
            if (updated != null) updated.run();
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, alkuL("Скрытый режим выключен", "Hidden mode is off", "隐藏模式已关闭", "الوضع المخفي مُوقَف")).show();
            return;
        }
        if (!AlkuGramHidden.isEnabled()) {
            alert(fragment, null, alkuL("Скрытые сообщения выключены: Настройки ▸ AlkuGram ▸ Скрытые сообщения.", "Hidden messages are off: Settings ▸ AlkuGram ▸ Hidden Messages.", "隐藏消息已关闭：设置 ▸ AlkuGram ▸ 隐藏消息。", "الرسائل المخفية معطّلة: الإعدادات ▸ AlkuGram ▸ الرسائل المخفية."));
            return;
        }
        final boolean isGroup = !DialogObject.isUserDialog(dialogId);
        final AlertDialog progress = new AlertDialog(fragment.getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER);
        progress.setCanCancel(false);
        progress.showDelayed(300);
        recipients(account, dialogId, true, (r, error) -> {
            try {
                progress.dismiss();
            } catch (Exception ignore) {
            }
            if (r == null) {
                alert(fragment, alkuL("Нельзя включить скрытый режим", "Can't Turn On Hidden Mode", "无法开启隐藏模式", "تعذّر تشغيل الوضع المخفي"), errorText(error, isGroup));
                return;
            }
            AlkuGramHidden.setHiddenMode(true, account, dialogId);
            if (updated != null) updated.run();
            List<String> covers = AlkuGramHidden.sampleCovers();
            String text;
            if (isGroup) {
                int readers = r.readers(account);
                text = alkuL("Скрытый режим включён. Прочитать смогут " + readers + " участн. с AlkuGram, остальные увидят «" + quoted(covers, true) + "»…",
                        "Hidden mode is on. " + readers + " member(s) with AlkuGram can read; others see “" + quoted(covers, false) + "”…",
                        "隐藏模式已开启。" + readers + " 名使用 AlkuGram 的成员可以阅读，其他人会看到「" + quoted(covers, true) + "」…",
                        "الوضع المخفي مفعّل. يمكن لـ " + readers + " أعضاء لديهم AlkuGram القراءة؛ الباقون يرون «" + quoted(covers, true) + "»…");
            } else {
                text = alkuL("Скрытый режим включён. Остальные увидят «" + quoted(covers, true) + "»… Выключить: снова зажмите «Отправить».",
                        "Hidden mode is on. Others see “" + quoted(covers, false) + "”… To turn it off, hold Send again.",
                        "隐藏模式已开启。其他人会看到「" + quoted(covers, true) + "」… 关闭：再次按住「发送」。",
                        "الوضع المخفي مفعّل. الباقون يرون «" + quoted(covers, true) + "»… للإيقاف: اضغط «إرسال» مطولًا مرة أخرى.");
            }
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, alkuL("🤫 Скрытые сообщения", "🤫 Hidden Messages", "🤫 隐藏消息", "🤫 رسائل مخفية"), text).show();
        });
    }

    public interface SealedCallback {
        void run(String sealed);
    }

    /**
     * Seals `text` for this chat. On success calls `onSealed` with the message text to send (cover + payload; a
     * caption gets an empty cover). On any failure nothing is sent, an alert says why and `onFailed` runs: a hidden
     * text must never go out in clear.
     */
    public static void seal(BaseFragment fragment, long dialogId, String text, boolean caption, SealedCallback onSealed, Runnable onFailed) {
        final int account = fragment.getCurrentAccount();
        final boolean isGroup = !DialogObject.isUserDialog(dialogId);
        final boolean[] finished = {false};
        final Runnable timeout = () -> {
            if (!finished[0]) {
                finished[0] = true;
                alert(fragment, alkuL("Скрытое сообщение не отправлено", "Hidden Message Not Sent", "隐藏消息未发送", "لم تُرسل الرسالة المخفية"), errorText(0, isGroup));
                if (onFailed != null) onFailed.run();
            }
        };
        AndroidUtilities.runOnUIThread(timeout, 20000);
        recipients(account, dialogId, false, (r, error) -> {
            if (finished[0]) {
                return;
            }
            finished[0] = true;
            AndroidUtilities.cancelRunOnUIThread(timeout);
            if (r == null) {
                alert(fragment, alkuL("Скрытое сообщение не отправлено", "Hidden Message Not Sent", "隐藏消息未发送", "لم تُرسل الرسالة المخفية"), errorText(error, isGroup));
                if (onFailed != null) onFailed.run();
                return;
            }
            final Runnable send = () -> {
                String cover = caption ? "" : AlkuGramHidden.cover(text, dialogId);
                String sealed = AlkuGramHidden.compose(cover, text, r.allKeys());
                if (sealed == null) {
                    alert(fragment, alkuL("Скрытое сообщение не отправлено", "Hidden Message Not Sent", "隐藏消息未发送", "لم تُرسل الرسالة المخفية"),
                            alkuL("Слишком длинный текст для скрытого сообщения. Разбейте его на части.", "The text is too long for a hidden message. Split it into parts.", "隐藏消息文本过长。请分成多部分。", "النص طويل جدًا لرسالة مخفية. قسّمه إلى أجزاء."));
                    if (onFailed != null) onFailed.run();
                    return;
                }
                onSealed.run(sealed);
            };
            if (r.changedUserIds.isEmpty()) {
                send.run();
                return;
            }
            StringBuilder names = new StringBuilder();
            for (Long id : r.changedUserIds) {
                TLGen_User u = MessagesController.getInstance(account).getUser(id);
                if (names.length() > 0) names.append(", ");
                names.append(u != null ? UserObject.getFirstName(u) : String.valueOf(id));
            }
            if (fragment.getParentActivity() == null) {
                if (onFailed != null) onFailed.run();
                return;
            }
            AlertDialog.Builder b = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
            b.setTitle(alkuL("Новый ключ", "New Key", "新密钥", "مفتاح جديد"));
            b.setMessage(alkuL("У " + names + " появился новый ключ: новое устройство или переустановка AlkuGram. Если вы этого не ожидали, сверьте ключи в профиле (🤫 Сверить ключи).",
                    names + " has a new key: a new device or a reinstalled AlkuGram. If you didn't expect this, compare keys in their profile (🤫 Verify Keys).",
                    names + " 有了新密钥：新设备或重新安装了 AlkuGram。如果这不是你预期的，请在资料页核对密钥（🤫 核对密钥）。",
                    "لدى " + names + " مفتاح جديد: جهاز جديد أو إعادة تثبيت AlkuGram. إذا لم تتوقع ذلك، قارن المفاتيح في الملف (🤫 التحقق من المفاتيح)."));
            final boolean[] decided = {false};
            b.setPositiveButton(alkuL("Отправить", "Send", "发送", "إرسال"), (d, w) -> {
                decided[0] = true;
                for (Long id : r.changedUserIds) {
                    AlkuGramHidden.trust(account, id, r.keys.get(id));
                }
                send.run();
            });
            b.setNegativeButton(alkuL("Отмена", "Cancel", "取消", "إلغاء"), (d, w) -> {
                decided[0] = true;
                if (onFailed != null) onFailed.run();
            });
            AlertDialog dialog = b.create();
            dialog.setOnDismissListener(d -> {
                if (!decided[0] && onFailed != null) {
                    onFailed.run();
                }
            });
            fragment.showDialog(dialog);
        });
    }

    /** Profile ▸ AlkuGram ▸ "Сверить ключи": four emoji from both people's keys. */
    public static void verifyKeys(BaseFragment fragment, long userId) {
        final int account = fragment.getCurrentAccount();
        final long me = UserConfig.getInstance(account).getClientUserId();
        final AlertDialog progress = new AlertDialog(fragment.getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER);
        progress.setCanCancel(false);
        progress.showDelayed(300);
        AlkuGramHidden.registerIfNeeded(account, false, ok -> {
            ArrayList<Long> ids = new ArrayList<>();
            ids.add(me);
            ids.add(userId);
            AlkuGramHidden.lookup(ids, true, keys -> {
                try {
                    progress.dismiss();
                } catch (Exception ignore) {
                }
                List<byte[]> peerKeys = keys.get(userId);
                if (peerKeys == null || peerKeys.isEmpty()) {
                    alert(fragment, alkuL("Нет ключа", "No Key", "无密钥", "لا مفتاح"), alkuL("Собеседник не пользуется скрытыми сообщениями AlkuGram (или у него старая версия).", "This person doesn't use AlkuGram hidden messages (or has an old version).", "对方未使用 AlkuGram 隐藏消息（或版本过旧）。", "هذا الشخص لا يستخدم رسائل AlkuGram المخفية (أو لديه إصدار قديم)."));
                    return;
                }
                List<byte[]> own = keys.containsKey(me) ? keys.get(me) : Collections.emptyList();
                String[] emoji = AlkuGramHidden.fingerprint(account, own, peerKeys);
                boolean changed = !AlkuGramHidden.newKeys(account, userId, peerKeys).isEmpty();
                String text = alkuL("Попросите собеседника открыть у себя ваш профиль ▸ AlkuGram ▸ Сверить ключи. Если у обоих эти четыре эмодзи одинаковые, никто не подменил ключи и скрытые сообщения читаете только вы двое.", "Ask them to open your profile ▸ AlkuGram ▸ Verify Keys. If you both see the same four emoji, no key was substituted and only the two of you read your hidden messages.", "请对方打开你的资料 ▸ AlkuGram ▸ 验证密钥。若双方看到相同的四个表情，则无人篡改密钥，隐藏消息仅你们两人可读。", "اطلب منه فتح ملفك ▸ AlkuGram ▸ التحقق من المفاتيح. إن رأيتما نفس الأربعة رموز تعبيرية، لم يُستبدل مفتاح وتقرآن الرسائل المخفية أنتما فقط.");
                text = String.join("  ", emoji) + "\n\n" + text + "\n\n" + alkuL("Устройств собеседника: " + peerKeys.size() + ".", "Their devices: " + peerKeys.size() + ".", "对方的设备：" + peerKeys.size() + "。", "أجهزة الطرف الآخر: " + peerKeys.size() + ".");
                if (changed) {
                    text += alkuL(" Ключи изменились с прошлого раза.", " The keys changed since last time.", " 密钥自上次以来已更改。", " تغيّرت المفاتيح منذ المرة الماضية.");
                }
                if (fragment.getParentActivity() == null) {
                    return;
                }
                AlertDialog.Builder b = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
                b.setTitle(alkuL("Сверка ключей", "Verify Keys", "验证密钥", "التحقق من المفاتيح"));
                b.setMessage(text);
                b.setPositiveButton(alkuL("Совпали", "They Match", "匹配", "متطابقان"), (d, w) -> AlkuGramHidden.trust(account, userId, peerKeys));
                b.setNegativeButton(alkuL("Не совпали", "They Differ", "不一致", "لا يتطابقان"), (d, w) -> alert(fragment, null,
                        alkuL("Не отправляйте этому человеку скрытых сообщений: его ключ мог быть подменён. Попросите его переустановить AlkuGram или выключить и снова включить скрытые сообщения, затем сверьте ещё раз.", "Don't send this person hidden messages: their key may have been substituted. Ask them to reinstall AlkuGram or turn hidden messages off and on, then compare again.", "请勿向此人发送隐藏消息：其密钥可能已被替换。请对方重新安装 AlkuGram 或关闭再开启隐藏消息，然后再次比对。", "لا ترسل له رسائل مخفية: قد يكون مفتاحه مُستبدَلاً. اطلب إعادة تثبيت AlkuGram أو إيقاف الرسائل المخفية وتشغيلها، ثم قارن مجددًا.")));
                fragment.showDialog(b.create());
            });
        });
    }
}
