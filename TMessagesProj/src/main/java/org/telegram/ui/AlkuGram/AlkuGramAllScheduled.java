/*
 * AlkuGram for Android — "Все отложенные": every scheduled message of a forum group, whatever its topic.
 *
 * Telegram lists scheduled messages per topic. When a topic is deleted, its scheduled (and repeating) messages stay on
 * the server and are sent to the General topic, but no screen shows them any more, so they can't be cancelled. This
 * loads them all (messages.getScheduledHistory), marks those whose topic is gone (messages.getForumTopicsByID) and
 * deletes them (messages.deleteScheduledMessages) — only the account's own scheduled messages, as in Telegram.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AlkuGramLang.alkuL;
import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_forum;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;

public class AlkuGramAllScheduled {

    private static final int GENERAL_TOPIC = 1;
    private static final int TOPICS_PAGE = 100;
    private static final int DELETE_PAGE = 100;

    /** Topic state for a scheduled message: its title, or null when the topic no longer exists. */
    private static final class Topics {
        final HashMap<Integer, String> titles = new HashMap<>();
        final LinkedHashSet<Integer> deleted = new LinkedHashSet<>();
        boolean failed;
    }

    public static void show(BaseFragment fragment, long dialogId) {
        if (fragment == null || fragment.getParentActivity() == null || dialogId >= 0) {
            return;
        }
        final int account = fragment.getCurrentAccount();
        final MessagesController controller = MessagesController.getInstance(account);
        final TLRPC.InputPeer peer = controller.getInputPeer(dialogId);
        if (peer == null) {
            return;
        }
        final boolean[] cancelled = new boolean[1];
        final AlertDialog progress = new AlertDialog(fragment.getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER);
        progress.setCanCancel(true);
        progress.setOnCancelListener(d -> cancelled[0] = true);
        progress.show();

        TLRPC.TL_messages_getScheduledHistory req = new TLRPC.TL_messages_getScheduledHistory();
        req.peer = peer;
        req.hash = 0;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (cancelled[0]) {
                return;
            }
            if (!(response instanceof TLRPC.messages_Messages)) {
                progress.dismiss();
                BulletinFactory.of(fragment).createErrorBulletin(error != null ? error.text : alkuL("Не удалось загрузить", "Couldn't load", "无法加载", "تعذّر التحميل")).show();
                return;
            }
            final TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
            controller.putUsers(res.users, false);
            controller.putChats(res.chats, false);
            final ArrayList<TLRPC.Message> messages = new ArrayList<>();
            for (TLRPC.Message message : res.messages) {
                if (message != null && !(message instanceof TLRPC.TL_messageEmpty)) {
                    messages.add(message);
                }
            }
            Collections.sort(messages, (a, b) -> Integer.compare(a.date, b.date));
            final ArrayList<Integer> topicIds = new ArrayList<>();
            for (TLRPC.Message message : messages) {
                final int topicId = topicIdOf(message);
                if (topicId != GENERAL_TOPIC && !topicIds.contains(topicId)) {
                    topicIds.add(topicId);
                }
            }
            loadTopics(account, peer, topicIds, 0, new Topics(), topics -> {
                if (cancelled[0]) {
                    return;
                }
                progress.dismiss();
                showList(fragment, account, dialogId, peer, messages, topics);
            });
        }));
    }

    /** The forum topic a scheduled message goes to (General when it has none). */
    private static int topicIdOf(TLRPC.Message message) {
        final TLRPC.MessageReplyHeader reply = message.reply_to;
        if (reply == null || !reply.forum_topic) {
            return GENERAL_TOPIC;
        }
        final int id = reply.reply_to_top_id != 0 ? reply.reply_to_top_id : reply.reply_to_msg_id;
        return id != 0 ? id : GENERAL_TOPIC;
    }

    private interface TopicsCallback {
        void run(Topics topics);
    }

    private static void loadTopics(int account, TLRPC.InputPeer peer, ArrayList<Integer> ids, int offset, Topics topics, TopicsCallback done) {
        if (offset >= ids.size()) {
            done.run(topics);
            return;
        }
        TL_forum.TL_messages_getForumTopicsByID req = new TL_forum.TL_messages_getForumTopicsByID();
        req.peer = peer;
        final int end = Math.min(ids.size(), offset + TOPICS_PAGE);
        req.topics.addAll(ids.subList(offset, end));
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (response instanceof TLRPC.TL_messages_forumTopics) {
                final HashMap<Integer, TLRPC.TL_forumTopic> found = new HashMap<>();
                for (TLRPC.TL_forumTopic topic : ((TLRPC.TL_messages_forumTopics) response).topics) {
                    if (topic != null) {
                        found.put(topic.id, topic);
                    }
                }
                for (int i = offset; i < end; i++) {
                    final int id = ids.get(i);
                    final TLRPC.TL_forumTopic topic = found.get(id);
                    if (topic == null || topic instanceof TLRPC.TL_forumTopicDeleted) {
                        topics.deleted.add(id);
                    } else {
                        topics.titles.put(id, topic.title);
                    }
                }
            } else {
                topics.failed = true; // unknown: none is marked deleted rather than a wrong guess
            }
            loadTopics(account, peer, ids, end, topics, done);
        }));
    }

    private static void showList(BaseFragment fragment, int account, long dialogId, TLRPC.InputPeer peer, ArrayList<TLRPC.Message> messages, Topics topics) {
        final Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final ArrayList<Integer> orphanIds = new ArrayList<>();
        for (TLRPC.Message message : messages) {
            if (topics.deleted.contains(topicIdOf(message))) {
                orphanIds.add(message.id);
            }
        }

        final AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        builder.setTitle(alkuL("Все отложенные", "All Scheduled", "全部定时消息", "كل الرسائل المجدولة") + " (" + messages.size() + ")");
        final AlertDialog[] dialogRef = new AlertDialog[1];

        if (messages.isEmpty()) {
            builder.setMessage(alkuL("В этой группе нет ваших отложенных сообщений.", "You have no scheduled messages in this group.", "你在此群组没有定时消息。", "لا توجد لديك رسائل مجدولة في هذه المجموعة."));
        } else {
            final LinearLayout list = new LinearLayout(context);
            list.setOrientation(LinearLayout.VERTICAL);
            list.setPadding(0, dp(4), 0, dp(4));
            if (!orphanIds.isEmpty()) {
                final TextView hint = new TextView(context);
                hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                hint.setTextColor(Theme.getColor(Theme.key_text_RedRegular, fragment.getResourceProvider()));
                hint.setPadding(dp(24), dp(4), dp(24), dp(8));
                hint.setText(alkuL(
                    "Тема удалена у " + orphanIds.size() + " сообщ. — Telegram их не показывает, но продолжает отправлять в «Общий» чат.",
                    orphanIds.size() + " message(s) belong to a deleted topic: Telegram hides them but keeps sending them to General.",
                    orphanIds.size() + " 条消息属于已删除的话题：Telegram 不显示它们，但仍会发到「通用」聊天。",
                    orphanIds.size() + " رسائل تنتمي إلى موضوع محذوف: يخفيها Telegram لكنه يواصل إرسالها إلى «عام»."));
                list.addView(hint);
            } else if (topics.failed) {
                final TextView hint = new TextView(context);
                hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                hint.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, fragment.getResourceProvider()));
                hint.setPadding(dp(24), dp(4), dp(24), dp(8));
                hint.setText(alkuL("Не удалось проверить, какие темы удалены.", "Couldn't check which topics were deleted.", "无法检查哪些话题已被删除。", "تعذّر التحقق من المواضيع التي حُذفت."));
                list.addView(hint);
            }
            for (TLRPC.Message message : messages) {
                list.addView(row(context, fragment, account, dialogId, peer, message, topics, dialogRef));
            }
            final ScrollView scroll = new ScrollView(context);
            scroll.addView(list);
            builder.setView(scroll);
        }
        if (!orphanIds.isEmpty()) {
            builder.setPositiveButton(alkuL("Удалить из удалённых тем", "Delete Orphaned", "删除孤立消息", "حذف الرسائل المعزولة"), (d, w) ->
                confirmDelete(fragment, account, peer, orphanIds, alkuL(
                    "Удалить " + orphanIds.size() + " отложенных сообщ. из удалённых тем? Повторы тоже прекратятся.",
                    "Delete " + orphanIds.size() + " scheduled message(s) from deleted topics? Repeats stop too.",
                    "删除已删除话题中的 " + orphanIds.size() + " 条定时消息？重复发送也会停止。",
                    "حذف " + orphanIds.size() + " رسائل مجدولة من مواضيع محذوفة؟ تتوقف التكرارات أيضًا.")));
        }
        builder.setNegativeButton(LocaleController.getString(R.string.Close), null);
        final AlertDialog dialog = builder.create();
        dialogRef[0] = dialog;
        fragment.showDialog(dialog);
        if (!orphanIds.isEmpty()) {
            dialog.redPositive();
        }
    }

    private static TextView row(Context context, BaseFragment fragment, int account, long dialogId, TLRPC.InputPeer peer, TLRPC.Message message, Topics topics, AlertDialog[] dialogRef) {
        final Theme.ResourcesProvider rp = fragment.getResourceProvider();
        final int topicId = topicIdOf(message);
        final boolean orphan = topics.deleted.contains(topicId);
        String topic;
        if (topicId == GENERAL_TOPIC) {
            topic = alkuL("Общий", "General", "常规", "عام");
        } else if (orphan) {
            topic = alkuL("ТЕМА УДАЛЕНА", "TOPIC DELETED", "话题已删除", "الموضوع محذوف");
        } else {
            final String title = topics.titles.get(topicId);
            topic = !TextUtils.isEmpty(title) ? title : alkuL("Тема #", "Topic #", "话题 #", "موضوع #") + topicId;
        }
        final StringBuilder meta = new StringBuilder(topic);
        meta.append(" · ").append(LocaleController.formatDateTime(message.date, true));
        if (message.schedule_repeat_period > 0) {
            meta.append(" · ").append(repeatText(message.schedule_repeat_period));
        }
        final String preview = previewOf(account, message);

        final TextView view = new TextView(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        view.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, rp));
        view.setPadding(dp(24), dp(8), dp(24), dp(8));
        view.setMaxLines(4);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setGravity(Gravity.LEFT);
        final android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder();
        text.append(meta);
        text.setSpan(new android.text.style.ForegroundColorSpan(Theme.getColor(orphan ? Theme.key_text_RedRegular : Theme.key_windowBackgroundWhiteGrayText, rp)), 0, text.length(), 0);
        text.setSpan(new android.text.style.RelativeSizeSpan(0.85f), 0, text.length(), 0);
        text.append("\n").append(preview);
        view.setText(text);
        view.setBackground(Theme.getSelectorDrawable(false));
        view.setOnClickListener(v -> {
            final ArrayList<Integer> ids = new ArrayList<>();
            ids.add(message.id);
            if (dialogRef[0] != null) {
                dialogRef[0].dismiss();
            }
            confirmDelete(fragment, account, peer, ids, alkuL("Удалить это отложенное сообщение?\n\n", "Delete this scheduled message?\n\n", "删除这条定时消息？\n\n", "حذف هذه الرسالة المجدولة؟\n\n") + preview);
        });
        view.setLayoutParams(LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        return view;
    }

    private static String previewOf(int account, TLRPC.Message message) {
        if (!TextUtils.isEmpty(message.message)) {
            return message.message;
        }
        try {
            final MessageObject object = new MessageObject(account, message, false, false);
            if (!TextUtils.isEmpty(object.messageText)) {
                return object.messageText.toString();
            }
        } catch (Exception ignore) {
        }
        return alkuL("Медиа", "Media", "媒体", "الوسائط");
    }

    private static String repeatText(int seconds) {
        if (seconds % 604800 == 0) {
            final int n = seconds / 604800;
            return n == 1 ? alkuL("каждую неделю", "weekly", "每周", "أسبوعياً") : alkuL("каждые " + n + " нед.", "every " + n + " weeks", "每 " + n + " 周", "كل " + n + " أسابيع");
        }
        if (seconds % 86400 == 0) {
            final int n = seconds / 86400;
            return n == 1 ? alkuL("каждый день", "daily", "每天", "يومياً") : alkuL("каждые " + n + " дн.", "every " + n + " days", "每 " + n + " 天", "كل " + n + " أيام");
        }
        if (seconds % 3600 == 0) {
            final int n = seconds / 3600;
            return n == 1 ? alkuL("каждый час", "hourly", "每小时", "كل ساعة") : alkuL("каждые " + n + " ч", "every " + n + " h", "每 " + n + " 小时", "كل " + n + " س");
        }
        return alkuL("каждые " + Math.max(1, seconds / 60) + " мин", "every " + Math.max(1, seconds / 60) + " min", "每 " + Math.max(1, seconds / 60) + " 分钟", "كل " + Math.max(1, seconds / 60) + " د");
    }

    private static void confirmDelete(BaseFragment fragment, int account, TLRPC.InputPeer peer, ArrayList<Integer> ids, String text) {
        final Context context = fragment.getParentActivity();
        if (context == null || ids.isEmpty()) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        builder.setTitle(alkuL("Удалить отложенные", "Delete Scheduled", "删除定时消息", "حذف المجدولة"));
        builder.setMessage(text);
        builder.setPositiveButton(LocaleController.getString(R.string.Delete), (d, w) -> delete(fragment, account, peer, ids, 0, 0));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        final AlertDialog dialog = builder.create();
        fragment.showDialog(dialog);
        dialog.redPositive();
    }

    private static void delete(BaseFragment fragment, int account, TLRPC.InputPeer peer, ArrayList<Integer> ids, int offset, int deleted) {
        if (offset >= ids.size()) {
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.ic_delete, alkuL("Удалено отложенных: " + deleted, "Scheduled messages deleted: " + deleted, "已删除定时消息：" + deleted, "رسائل مجدولة حُذفت: " + deleted)).show();
            return;
        }
        final int end = Math.min(ids.size(), offset + DELETE_PAGE);
        TLRPC.TL_messages_deleteScheduledMessages req = new TLRPC.TL_messages_deleteScheduledMessages();
        req.peer = peer;
        req.id.addAll(ids.subList(offset, end));
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (response instanceof TLRPC.Updates) {
                MessagesController.getInstance(account).processUpdates((TLRPC.Updates) response, false);
                delete(fragment, account, peer, ids, end, deleted + (end - offset));
            } else {
                BulletinFactory.of(fragment).createErrorBulletin(error != null ? error.text : alkuL("Не удалось удалить", "Couldn't delete", "无法删除", "تعذّر الحذف")).show();
            }
        }));
    }
}
