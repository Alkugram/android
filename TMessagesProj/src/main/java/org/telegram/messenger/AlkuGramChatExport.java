package org.telegram.messenger;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Base64;
import androidx.collection.LongSparseArray;

import androidx.core.content.FileProvider;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.LaunchActivity;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * AlkuGram (iOS 13.2): "Export Chat" — the whole history of a chat as one self-contained HTML page (bubbles, day
 * separators, replies, forwards, photos embedded as JPEG), over a fixed background that repeats as tiles and drifts
 * slowly in a loop. Everything is inside the one file, so it opens in any browser and can be sent as is.
 */
public final class AlkuGramChatExport {

    private AlkuGramChatExport() {
    }

    private static final int PHOTO_SIDE = 1024;
    private static final long PHOTO_TIMEOUT_MS = 20_000;
    private static final int PAGE_SIZE = 100;

    public static void show(BaseFragment fragment, long dialogId) {
        final Context context = fragment.getParentActivity();
        if (context == null) return;
        final int account = fragment.getCurrentAccount();
        new AlertDialog.Builder(context, fragment.getResourceProvider())
            .setTitle(alkuL("Экспорт чата", "Export Chat", "导出聊天", "تصدير المحادثة"))
            .setMessage(alkuL("Вся переписка одной HTML-страницей: открывается в любом браузере, фон закреплён и повторяется.", "The whole conversation as one HTML page: it opens in any browser, over a fixed repeating background.", "整段对话导出为单一 HTML 页面：可在任意浏览器打开，固定重复背景。", "المحادثة كاملة كصفحة HTML واحدة: تفتح في أي متصفح، بخلفية ثابتة متكررة."))
            .setPositiveButton(alkuL("С фотографиями", "With Photos", "含照片", "مع صور"), (d, w) -> start(account, dialogId, true))
            .setNegativeButton(alkuL("Только текст", "Text Only", "仅文本", "نص فقط"), (d, w) -> start(account, dialogId, false))
            .show();
    }

    private static void start(int account, long dialogId, boolean includePhotos) {
        AlkuGramBulkTask.runProgress(alkuL("Экспорт чата", "Chat export", "聊天导出", "تصدير المحادثة"), alkuL("Загружаю сообщения…", "Loading messages…", "正在加载消息…", "جارٍ تحميل الرسائل…"),
            progress -> new Thread(() -> run(account, dialogId, includePhotos, progress), "AlkuGramChatExport").start());
    }

    private static final class History {
        final ArrayList<TLRPC.Message> messages = new ArrayList<>();
        final HashMap<Long, TLGen_User> users = new HashMap<>();
        final HashMap<Long, TLGen_Chat> chats = new HashMap<>();
    }

    private static void run(int account, long dialogId, boolean includePhotos, AlkuGramBulkTask.Progress progress) {
        try {
            final float historyShare = includePhotos ? 0.5f : 0.9f;
            final History history = loadHistory(account, dialogId, progress, historyShare);
            if (progress.isCancelled()) return;
            if (history == null) {
                progress.fail(alkuL("Не удалось загрузить переписку.", "Couldn't load the conversation.", "无法加载对话。", "تعذّر تحميل المحادثة."));
                return;
            }
            final HashMap<Integer, String> photos = new HashMap<>();
            if (includePhotos) {
                loadPhotos(account, history, photos, progress, historyShare);
                if (progress.isCancelled()) return;
            }
            progress.update(0.96f, alkuL("Собираю страницу…", "Building the page…", "正在构建页面…", "جارٍ إنشاء الصفحة…"));
            final String title = dialogTitle(account, dialogId);
            final String html = html(account, dialogId, title, history, photos, background());
            final File dir = new File(AndroidUtilities.getCacheDir(), "AlkuGramExport");
            dir.mkdirs();
            final File file = new File(dir, fileName(title));
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(html.getBytes(StandardCharsets.UTF_8));
            }
            // AlkuGram (iOS 13.2): into Saved Messages; from there the user forwards it, saves it or opens it.
            final long self = UserConfig.getInstance(account).getClientUserId();
            AndroidUtilities.runOnUIThread(() -> SendMessagesHelper.prepareSendingDocument(AccountInstance.getInstance(account), file.getAbsolutePath(), file.getAbsolutePath(), null,
                alkuL("Экспорт чата «" + title + "»", "Chat export “" + title + "”", "导出聊天「" + title + "」", "تصدير الدردشة «" + title + "»"), "text/html", self, null, null, null, null, null, true, 0, null, null, false));
            progress.finish(alkuL("«" + title + "» отправлен в Избранное", "“" + title + "” sent to Saved Messages", "「" + title + "」已发送到收藏夹", "أُرسل «" + title + "» إلى الرسائل المحفوظة"), alkuL("Открыть", "Open", "打开", "فتح"), () -> {
                final org.telegram.ui.ActionBar.BaseFragment fragment = org.telegram.ui.LaunchActivity.getSafeLastFragment();
                if (fragment != null) {
                    final android.os.Bundle args = new android.os.Bundle();
                    args.putLong("user_id", self);
                    fragment.presentFragment(new org.telegram.ui.ChatActivity(args));
                }
            });
        } catch (Throwable e) {
            FileLog.e(e);
            progress.fail(alkuL("Не удалось сохранить файл.", "Couldn't save the file.", "无法保存文件。", "تعذّر حفظ الملف."));
        }
    }

    /** The history from the server, oldest first. */
    private static History loadHistory(int account, long dialogId, AlkuGramBulkTask.Progress progress, float share) throws InterruptedException {
        final MessagesController controller = MessagesController.getInstance(account);
        final TLGen_InputPeer peer = controller.getInputPeer(dialogId);
        if (peer == null) return null;
        final History history = new History();
        final TreeMap<Integer, TLRPC.Message> byId = new TreeMap<>();
        int offsetId = 0;
        int total = 0;
        while (!progress.isCancelled()) {
            final TLMethod_messages_getHistory req = new TLMethod_messages_getHistory();
            req.peer = peer;
            req.offset_id = offsetId;
            req.limit = PAGE_SIZE;
            final TLObject[] result = new TLObject[1];
            final TLRPC.TL_error[] error = new TLRPC.TL_error[1];
            final CountDownLatch latch = new CountDownLatch(1);
            ConnectionsManager.getInstance(account).sendRequest(req, (response, err) -> {
                result[0] = response;
                error[0] = err;
                latch.countDown();
            });
            latch.await(60, TimeUnit.SECONDS);
            if (error[0] != null && error[0].text != null && error[0].text.startsWith("FLOOD_WAIT_")) {
                Thread.sleep(1000L * Math.min(60, Utilities.parseInt(error[0].text)));
                continue;
            }
            if (!(result[0] instanceof TLGen_messages_Messages)) {
                return byId.isEmpty() ? null : finish(history, byId);
            }
            final TLGen_messages_Messages page = (TLGen_messages_Messages) result[0];
            for (TLGen_User user : page.users) history.users.put(user.id, user);
            for (TLGen_Chat chat : page.chats) history.chats.put(chat.id, chat);
            AndroidUtilities.runOnUIThread(() -> {
                controller.putUsers(page.users, false);
                controller.putChats(page.chats, false);
            });
            final int before = byId.size();
            int lowest = offsetId;
            for (TLRPC.Message message : page.messages) {
                if (message instanceof TLRPC.TL_messageEmpty) continue;
                byId.put(message.id, message);
                if (lowest == 0 || message.id < lowest) lowest = message.id;
            }
            total = Math.max(page.count, byId.size());
            final int loaded = byId.size();
            final int finalTotal = total;
            progress.update(share * loaded / Math.max(1, finalTotal), alkuL("Сообщения: " + loaded + " из " + finalTotal, "Messages: " + loaded + " of " + finalTotal, "消息：" + loaded + " / " + finalTotal, "الرسائل: " + loaded + " من " + finalTotal));
            if (page.messages.isEmpty() || byId.size() == before || lowest == offsetId) break;
            offsetId = lowest;
            Thread.sleep(150);
        }
        return finish(history, byId);
    }

    private static History finish(History history, TreeMap<Integer, TLRPC.Message> byId) {
        history.messages.addAll(byId.values());
        return history;
    }

    private static void loadPhotos(int account, History history, HashMap<Integer, String> photos, AlkuGramBulkTask.Progress progress, float share) throws InterruptedException {
        final ArrayList<TLRPC.Message> jobs = new ArrayList<>();
        for (TLRPC.Message message : history.messages) {
            if (photoSize(message) != null) jobs.add(message);
        }
        for (int i = 0; i < jobs.size() && !progress.isCancelled(); i++) {
            final int done = i;
            progress.update(share + 0.45f * done / Math.max(1, jobs.size()), alkuL("Фото: " + done + " из " + jobs.size(), "Photos: " + done + " of " + jobs.size(), "照片：" + done + " / " + jobs.size(), "الصور: " + done + " من " + jobs.size()));
            final String data = photoData(account, jobs.get(i));
            if (data != null) photos.put(jobs.get(i).id, data);
        }
    }

    /** The photo of a message, or a video's preview, at about {@link #PHOTO_SIDE}. */
    private static TLRPC.PhotoSize photoSize(TLRPC.Message message) {
        final TLRPC.MessageMedia media = message.media;
        if (media == null) return null;
        if (media.photo instanceof TLRPC.TL_photo) {
            return FileLoader.getClosestPhotoSizeWithSize(media.photo.sizes, PHOTO_SIDE);
        }
        if (media.document != null && (MessageObject.isVideoDocument(media.document) || MessageObject.isGifDocument(media.document)) && !MessageObject.isRoundVideoDocument(media.document)) {
            return FileLoader.getClosestPhotoSizeWithSize(media.document.thumbs, PHOTO_SIDE);
        }
        return null;
    }

    private static String photoData(int account, TLRPC.Message message) throws InterruptedException {
        final TLRPC.PhotoSize size = photoSize(message);
        if (size == null) return null;
        final FileLoader loader = FileLoader.getInstance(account);
        byte[] bytes = size.bytes != null && size.bytes.length > 0 && size instanceof TLRPC.TL_photoCachedSize ? size.bytes : null;
        if (bytes == null) {
            File file = loader.getPathToAttach(size, true);
            if (!file.exists()) file = loader.getPathToAttach(size, false);
            if (!file.exists()) {
                final ImageLocation location = message.media.photo != null ? ImageLocation.getForPhoto(size, message.media.photo) : ImageLocation.getForDocument(size, message.media.document);
                if (location == null) return null;
                final MessageObject parent = new MessageObject(account, message, false, false);
                AndroidUtilities.runOnUIThread(() -> loader.loadFile(location, parent, "jpg", FileLoader.PRIORITY_NORMAL, 1));
                final long deadline = System.currentTimeMillis() + PHOTO_TIMEOUT_MS;
                while (System.currentTimeMillis() < deadline) {
                    Thread.sleep(250);
                    file = loader.getPathToAttach(size, true);
                    if (file.exists()) break;
                    file = loader.getPathToAttach(size, false);
                    if (file.exists()) break;
                }
                if (!file.exists()) return null;
            }
            final BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            options.inJustDecodeBounds = false;
            options.inSampleSize = 1;
            while (Math.max(options.outWidth, options.outHeight) / (options.inSampleSize * 2) >= PHOTO_SIDE) options.inSampleSize *= 2;
            Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            if (bitmap == null) return null;
            final float scale = Math.min(1f, PHOTO_SIDE / (float) Math.max(bitmap.getWidth(), bitmap.getHeight()));
            if (scale < 1f) {
                final Bitmap scaled = Bitmap.createScaledBitmap(bitmap, Math.round(bitmap.getWidth() * scale), Math.round(bitmap.getHeight() * scale), true);
                if (scaled != bitmap) bitmap.recycle();
                bitmap = scaled;
            }
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.JPEG, 70, out);
            bitmap.recycle();
            bytes = out.toByteArray();
        }
        return "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP);
    }

    private static String background() {
        try (InputStream in = ApplicationLoader.applicationContext.getAssets().open("alkugram_export_bg.jpg")) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] buffer = new byte[16384];
            for (int r; (r = in.read(buffer)) != -1; ) out.write(buffer, 0, r);
            return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    private static void share(File file) {
        final Context context = LaunchActivity.instance != null ? LaunchActivity.instance : ApplicationLoader.applicationContext;
        try {
            final Uri uri = FileProvider.getUriForFile(context, ApplicationLoader.getApplicationId() + ".provider", file);
            final Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("text/html");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            final Intent chooser = Intent.createChooser(intent, alkuL("Экспорт чата", "Chat export", "聊天导出", "تصدير المحادثة"));
            if (!(context instanceof android.app.Activity)) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static String dialogTitle(int account, long dialogId) {
        final MessagesController controller = MessagesController.getInstance(account);
        if (dialogId == UserConfig.getInstance(account).getClientUserId()) {
            return LocaleController.getString(R.string.SavedMessages);
        }
        if (dialogId > 0) {
            final TLGen_User user = controller.getUser(dialogId);
            return user != null ? UserObject.getUserName(user) : "Chat";
        }
        final TLGen_Chat chat = controller.getChat(-dialogId);
        return chat != null ? chat.title : "Chat";
    }

    private static String fileName(String title) {
        String cleaned = title.replaceAll("[/\\\\?%*|\"<>:]", " ").trim();
        if (cleaned.isEmpty()) cleaned = "Chat";
        if (cleaned.length() > 60) cleaned = cleaned.substring(0, 60);
        return cleaned + ".html";
    }

    // region HTML

    private static String escape(CharSequence text) {
        final StringBuilder result = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            switch (c) {
                case '&': result.append("&amp;"); break;
                case '<': result.append("&lt;"); break;
                case '>': result.append("&gt;"); break;
                case '"': result.append("&quot;"); break;
                case '\n': result.append("<br>"); break;
                default: result.append(c);
            }
        }
        return result.toString();
    }

    private static String safeUrl(String url) {
        final String lower = url.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("tg://") || lower.startsWith("mailto:")) return url;
        if (!lower.contains(":")) return "https://" + url;
        return null;
    }

    /** Message text with its formatting. Overlapping entities keep the order they open in. */
    private static String formatted(String text, ArrayList<TLRPC.MessageEntity> entities) {
        if (entities == null || entities.isEmpty()) return escape(text);
        final TreeMap<Integer, ArrayList<String>> opens = new TreeMap<>();
        final TreeMap<Integer, ArrayList<String>> closes = new TreeMap<>();
        final ArrayList<TLRPC.MessageEntity> sorted = new ArrayList<>(entities);
        Collections.sort(sorted, (a, b) -> a.offset != b.offset ? Integer.compare(a.offset, b.offset) : Integer.compare(b.length, a.length));
        for (TLRPC.MessageEntity entity : sorted) {
            final int lower = Math.max(0, Math.min(text.length(), entity.offset));
            final int upper = Math.max(lower, Math.min(text.length(), entity.offset + entity.length));
            if (lower == upper) continue;
            final String value = text.substring(lower, upper);
            String open = null, close = null;
            if (entity instanceof TLRPC.TL_messageEntityBold) { open = "<b>"; close = "</b>"; }
            else if (entity instanceof TLRPC.TL_messageEntityItalic) { open = "<i>"; close = "</i>"; }
            else if (entity instanceof TLRPC.TL_messageEntityUnderline) { open = "<u>"; close = "</u>"; }
            else if (entity instanceof TLRPC.TL_messageEntityStrike) { open = "<s>"; close = "</s>"; }
            else if (entity instanceof TLRPC.TL_messageEntityCode) { open = "<code>"; close = "</code>"; }
            else if (entity instanceof TLRPC.TL_messageEntityPre) { open = "<pre>"; close = "</pre>"; }
            else if (entity instanceof TLRPC.TL_messageEntitySpoiler) { open = "<span class=\"spoiler\" onclick=\"this.classList.add('shown')\">"; close = "</span>"; }
            else if (entity instanceof TLRPC.TL_messageEntityBlockquote) { open = "<blockquote>"; close = "</blockquote>"; }
            else if (entity instanceof TLRPC.TL_messageEntityTextUrl) {
                final String url = safeUrl(entity.url);
                if (url != null) { open = "<a href=\"" + escape(url) + "\" target=\"_blank\" rel=\"noopener\">"; close = "</a>"; }
            } else if (entity instanceof TLRPC.TL_messageEntityUrl) {
                final String url = safeUrl(value);
                if (url != null) { open = "<a href=\"" + escape(url) + "\" target=\"_blank\" rel=\"noopener\">"; close = "</a>"; }
            } else if (entity instanceof TLRPC.TL_messageEntityEmail) {
                open = "<a href=\"mailto:" + escape(value) + "\">"; close = "</a>";
            } else if (entity instanceof TLRPC.TL_messageEntityMention && value.length() > 1) {
                open = "<a href=\"https://t.me/" + escape(value.substring(1)) + "\" target=\"_blank\" rel=\"noopener\">"; close = "</a>";
            }
            if (open != null) {
                opens.computeIfAbsent(lower, k -> new ArrayList<>()).add(open);
                closes.computeIfAbsent(upper, k -> new ArrayList<>()).add(0, close);
            }
        }
        final java.util.TreeSet<Integer> boundaries = new java.util.TreeSet<>(opens.keySet());
        boundaries.addAll(closes.keySet());
        final StringBuilder result = new StringBuilder();
        int chunkStart = 0;
        for (int boundary : boundaries) {
            if (boundary > chunkStart) result.append(escape(text.substring(chunkStart, boundary)));
            chunkStart = boundary;
            final ArrayList<String> c = closes.get(boundary);
            if (c != null) for (String tag : c) result.append(tag);
            final ArrayList<String> o = opens.get(boundary);
            if (o != null) for (String tag : o) result.append(tag);
        }
        if (text.length() > chunkStart) result.append(escape(text.substring(chunkStart)));
        return result.toString();
    }

    private static String duration(double seconds) {
        final int total = (int) seconds;
        return String.format(Locale.US, "%d:%02d", total / 60, total % 60);
    }

    private static String authorColor(long peerId) {
        final String[] colors = {"#e17076", "#eda86c", "#a695e7", "#7bc862", "#6ec9cb", "#65aadd", "#ee7aae"};
        return colors[(int) (Math.abs(peerId) % colors.length)];
    }

    private static String peerName(History history, long peerId) {
        if (peerId > 0) {
            final TLGen_User user = history.users.get(peerId);
            return user != null ? UserObject.getUserName(user) : "";
        }
        final TLGen_Chat chat = history.chats.get(-peerId);
        return chat != null ? chat.title : "";
    }

    private static String html(int account, long dialogId, String title, History history, HashMap<Integer, String> photos, String background) {
        final MessagesController controller = MessagesController.getInstance(account);
        final TLGen_Chat chat = dialogId < 0 ? controller.getChat(-dialogId) : null;
        final boolean isChannel = ChatObject.isChannelAndNotMegaGroup(chat);
        final boolean isGroup = chat != null && !isChannel;
        final Locale locale = new Locale(alkuL("ru", "en", "en", "en"));
        final SimpleDateFormat dayFormat = new SimpleDateFormat("d MMMM yyyy", locale);
        final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", locale);
        final SimpleDateFormat fullFormat = new SimpleDateFormat("d MMMM yyyy, HH:mm", locale);

        final LongSparseArray<TLGen_User> users = new LongSparseArray<>();
        for (TLGen_User user : history.users.values()) users.put(user.id, user);
        final LongSparseArray<TLGen_Chat> chats = new LongSparseArray<>();
        for (TLGen_Chat c : history.chats.values()) chats.put(c.id, c);
        final HashMap<Integer, TLRPC.Message> byId = new HashMap<>();
        for (TLRPC.Message message : history.messages) byId.put(message.id, message);

        final StringBuilder body = new StringBuilder();
        String lastDay = "";
        long lastAuthor = 0;
        int lastTimestamp = 0;
        for (TLRPC.Message message : history.messages) {
            final Date date = new Date(message.date * 1000L);
            final String day = dayFormat.format(date);
            if (!day.equals(lastDay)) {
                body.append("<div class=\"day\"><span>").append(escape(day)).append("</span></div>\n");
                lastDay = day;
                lastAuthor = 0;
            }
            if (message instanceof TLRPC.TL_messageService) {
                final MessageObject object = new MessageObject(account, message, users, chats, false, false);
                final CharSequence text = object.messageText;
                if (!TextUtils.isEmpty(text)) {
                    body.append("<div class=\"service\"><span>").append(escape(text.toString())).append("</span></div>\n");
                }
                lastAuthor = 0;
                continue;
            }
            final boolean outgoing = !isChannel && message.out;
            final long authorId = message.from_id != null ? MessageObject.getPeerId(message.from_id) : dialogId;
            final boolean continues = lastAuthor == authorId && message.date - lastTimestamp < 5 * 60;
            lastAuthor = authorId;
            lastTimestamp = message.date;

            final StringBuilder bubble = new StringBuilder();
            if ((isGroup || isChannel) && !outgoing && !continues && message.from_id != null) {
                bubble.append("<div class=\"author\" style=\"color:").append(authorColor(authorId)).append("\">").append(escape(peerName(history, authorId))).append("</div>");
            }
            if (message.fwd_from != null) {
                String source = message.fwd_from.from_id != null ? peerName(history, MessageObject.getPeerId(message.fwd_from.from_id)) : null;
                if (TextUtils.isEmpty(source)) source = message.fwd_from.from_name != null ? message.fwd_from.from_name : message.fwd_from.post_author;
                if (TextUtils.isEmpty(source)) source = alkuL("скрытый пользователь", "a hidden user", "隐藏用户", "مستخدم مخفي");
                bubble.append("<div class=\"forward\">").append(alkuL("Переслано от", "Forwarded from", "转发自", "أُعيد توجيهه من")).append(" <b>").append(escape(source)).append("</b></div>");
            }
            if (message.reply_to != null && message.reply_to.reply_to_msg_id != 0 && (message.reply_to.reply_to_peer_id == null || MessageObject.getPeerId(message.reply_to.reply_to_peer_id) == dialogId)) {
                final TLRPC.Message target = byId.get(message.reply_to.reply_to_msg_id);
                String replyAuthor = "";
                String replyText = alkuL("Сообщение", "Message", "消息", "رسالة");
                if (target != null) {
                    replyAuthor = peerName(history, target.from_id != null ? MessageObject.getPeerId(target.from_id) : dialogId);
                    final MessageObject object = new MessageObject(account, target, users, chats, false, false);
                    String description = !TextUtils.isEmpty(target.message) ? target.message : object.messageText != null ? object.messageText.toString() : "";
                    replyText = description.length() > 120 ? description.substring(0, 120) : description;
                }
                final String link = target != null ? " href=\"#m" + target.id + "\"" : "";
                bubble.append("<a class=\"reply\"").append(link).append("><b>").append(escape(replyAuthor)).append("</b><span>").append(escape(replyText)).append("</span></a>");
            }

            final StringBuilder mediaHtml = new StringBuilder();
            final TLRPC.MessageMedia media = message.media;
            if (media != null && !(media instanceof TLRPC.TL_messageMediaEmpty) && !(media instanceof TLRPC.TL_messageMediaWebPage)) {
                final TLRPC.Document document = media.document;
                if (media.photo != null) {
                    final String photo = photos.get(message.id);
                    if (photo != null) {
                        mediaHtml.append("<img class=\"photo\" loading=\"lazy\" src=\"").append(photo).append("\" onclick=\"zoom(this)\">");
                    } else {
                        mediaHtml.append("<div class=\"file\">🖼 ").append(alkuL("Фото", "Photo", "照片", "صورة")).append("</div>");
                    }
                } else if (document != null) {
                    if (MessageObject.isStickerDocument(document) || MessageObject.isAnimatedStickerDocument(document, true) || MessageObject.isVideoStickerDocument(document)) {
                        String emoji = "🙂";
                        for (TLRPC.DocumentAttribute attribute : document.attributes) {
                            if (attribute instanceof TLRPC.TL_documentAttributeSticker && !TextUtils.isEmpty(attribute.alt)) emoji = attribute.alt;
                        }
                        mediaHtml.append("<div class=\"sticker\">").append(escape(emoji)).append("</div>");
                    } else if (MessageObject.isRoundVideoDocument(document)) {
                        mediaHtml.append("<div class=\"file\">⏺ ").append(alkuL("Видеосообщение", "Video message", "视频消息", "رسالة فيديو")).append(" · ").append(duration(MessageObject.getDocumentDuration(document))).append("</div>");
                    } else if (MessageObject.isVoiceDocument(document)) {
                        mediaHtml.append("<div class=\"file\">🎤 ").append(alkuL("Голосовое сообщение", "Voice message", "语音消息", "رسالة صوتية")).append(" · ").append(duration(MessageObject.getDocumentDuration(document))).append("</div>");
                    } else if (MessageObject.isVideoDocument(document) || MessageObject.isGifDocument(document)) {
                        final boolean gif = MessageObject.isGifDocument(document);
                        final String label = gif ? "GIF" : duration(MessageObject.getDocumentDuration(document));
                        final String preview = photos.get(message.id);
                        if (preview != null) {
                            mediaHtml.append("<div class=\"video\"><img class=\"photo\" loading=\"lazy\" src=\"").append(preview).append("\"><span>▶ ").append(label).append("</span></div>");
                        } else {
                            mediaHtml.append("<div class=\"file\">🎬 ").append(gif ? "GIF" : alkuL("Видео", "Video", "视频", "فيديو") + " · " + label).append("</div>");
                        }
                    } else if (MessageObject.isMusicDocument(document)) {
                        final String name = FileLoader.getDocumentFileName(document);
                        mediaHtml.append("<div class=\"file\">🎵 ").append(escape(TextUtils.isEmpty(name) ? alkuL("Аудио", "Audio", "音频", "صوت") : name)).append(" · ").append(duration(MessageObject.getDocumentDuration(document))).append("</div>");
                    } else {
                        final String name = FileLoader.getDocumentFileName(document);
                        mediaHtml.append("<div class=\"file\">📄 ").append(escape(TextUtils.isEmpty(name) ? alkuL("Файл", "File", "文件", "ملف") : name)).append(" <small>").append(document.size > 0 ? AndroidUtilities.formatFileSize(document.size) : "").append("</small></div>");
                    }
                } else {
                    final MessageObject object = new MessageObject(account, message, users, chats, false, false);
                    final String description = object.messageText != null ? object.messageText.toString() : "";
                    if (!description.isEmpty() && !description.equals(message.message)) {
                        mediaHtml.append("<div class=\"file\">").append(escape(description)).append("</div>");
                    }
                }
            }
            bubble.append(mediaHtml);
            if (!TextUtils.isEmpty(message.message)) {
                bubble.append("<div class=\"text\">").append(formatted(message.message, message.entities)).append("</div>");
            }
            String meta = timeFormat.format(date);
            if (message.edit_date != 0 && !message.edit_hide) meta = alkuL("изм. ", "edited ", "已编辑 ", "معدّل ") + meta;
            bubble.append("<div class=\"meta\" title=\"").append(escape(fullFormat.format(date))).append("\">").append(meta).append("</div>");

            final StringBuilder classes = new StringBuilder("msg ").append(outgoing ? "out" : "in");
            if (continues) classes.append(" cont");
            if (mediaHtml.length() > 0) classes.append(" has-media");
            if (TextUtils.isEmpty(message.message) && mediaHtml.length() > 0) classes.append(" media-only");
            body.append("<div class=\"").append(classes).append("\" id=\"m").append(message.id).append("\"><div class=\"bubble\">").append(bubble).append("</div></div>\n");
        }

        final String backgroundCss = background == null ? "" : "body::before { content: \"\"; position: fixed; inset: -360px; z-index: -1; background-image: url(" + background + "); background-repeat: repeat; background-size: 360px auto; animation: drift 90s linear infinite; }";
        final String now = fullFormat.format(new Date());
        final int count = history.messages.size();
        final String subtitle = alkuL("Экспорт AlkuGram · " + count + " сообщений · " + now, "AlkuGram export · " + count + " messages · " + now, "AlkuGram 导出 · " + count + " 条消息 · " + now, "تصدير AlkuGram · " + count + " رسائل · " + now);

        return "<!doctype html>\n<html lang=\"" + alkuL("ru", "en", "en", "en") + "\">\n<head>\n<meta charset=\"utf-8\">\n"
            + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
            + "<title>" + escape(title) + "</title>\n<style>\n"
            + ":root { --in: rgba(255,255,255,0.94); --out: rgba(222,240,255,0.96); --fg: #1c1c1e; --muted: #6e6e73; --accent: #2a8bf2; --chip: rgba(0,0,0,0.38); --header: rgba(255,255,255,0.82); }\n"
            + "@media (prefers-color-scheme: dark) { :root { --in: rgba(36,36,40,0.94); --out: rgba(43,82,120,0.96); --fg: #f2f2f7; --muted: #a1a1a6; --accent: #6ab3f3; --chip: rgba(0,0,0,0.5); --header: rgba(28,28,30,0.82); } }\n"
            + "* { box-sizing: border-box; }\nhtml, body { margin: 0; }\n"
            + "body { color: var(--fg); font: 15px/1.38 -apple-system, BlinkMacSystemFont, \"Segoe UI\", Roboto, sans-serif; background: #f6e9ea; min-height: 100vh; }\n"
            + backgroundCss + "\n"
            + "@keyframes drift { from { transform: translate3d(0, 0, 0); } to { transform: translate3d(360px, 640px, 0); } }\n"
            + "@media (prefers-reduced-motion: reduce) { body::before { animation: none; } }\n"
            + "header { position: sticky; top: 0; z-index: 2; padding: 12px 16px; text-align: center; background: var(--header); -webkit-backdrop-filter: blur(18px); backdrop-filter: blur(18px); box-shadow: 0 1px 0 rgba(0,0,0,0.08); }\n"
            + "header h1 { margin: 0; font-size: 17px; font-weight: 600; }\n"
            + "header p { margin: 2px 0 0; font-size: 12px; color: var(--muted); }\n"
            + "main { max-width: 760px; margin: 0 auto; padding: 8px 10px 40px; }\n"
            + ".day, .service { text-align: center; margin: 14px 0 8px; }\n"
            + ".day span, .service span { display: inline-block; padding: 3px 10px; border-radius: 12px; background: var(--chip); color: #fff; font-size: 13px; font-weight: 500; -webkit-backdrop-filter: blur(10px); backdrop-filter: blur(10px); }\n"
            + ".service span { font-weight: 400; max-width: 80%; }\n"
            + ".msg { display: flex; margin-top: 6px; }\n.msg.cont { margin-top: 2px; }\n.msg.out { justify-content: flex-end; }\n"
            + ".bubble { position: relative; max-width: min(78%, 520px); padding: 6px 10px 6px; border-radius: 18px; background: var(--in); box-shadow: 0 1px 1px rgba(0,0,0,0.12); overflow-wrap: anywhere; }\n"
            + ".out .bubble { background: var(--out); }\n"
            + ".in:not(.cont) .bubble { border-bottom-left-radius: 6px; }\n"
            + ".out:not(.cont) .bubble { border-bottom-right-radius: 6px; }\n"
            + ".has-media .bubble { padding: 4px 4px 6px; }\n"
            + ".has-media .bubble > .text, .has-media .bubble > .author, .has-media .bubble > .forward, .has-media .bubble > .reply, .has-media .bubble > .meta { margin-left: 6px; margin-right: 6px; }\n"
            + ".author { font-weight: 600; font-size: 14px; margin-bottom: 2px; }\n"
            + ".forward { font-size: 13px; color: var(--accent); margin-bottom: 3px; }\n"
            + ".reply { display: block; border-left: 3px solid var(--accent); background: rgba(42,139,242,0.1); border-radius: 6px; padding: 3px 8px; margin: 2px 0 5px; text-decoration: none; color: inherit; font-size: 13px; }\n"
            + ".reply b { display: block; color: var(--accent); }\n"
            + ".reply span { display: block; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; color: var(--muted); }\n"
            + ".text a { color: var(--accent); }\n"
            + ".text code { font: 13px ui-monospace, Menlo, monospace; background: rgba(127,127,127,0.15); padding: 0 4px; border-radius: 4px; }\n"
            + ".text pre { font: 13px ui-monospace, Menlo, monospace; background: rgba(127,127,127,0.15); padding: 8px; border-radius: 8px; white-space: pre-wrap; margin: 4px 0; }\n"
            + ".text blockquote { margin: 4px 0; padding: 2px 8px; border-left: 3px solid var(--accent); }\n"
            + ".spoiler { background: var(--muted); color: transparent; border-radius: 4px; cursor: pointer; }\n"
            + ".spoiler.shown { background: none; color: inherit; }\n"
            + ".meta { float: right; margin: 6px 0 -2px 10px; font-size: 11px; color: var(--muted); }\n"
            + ".photo { display: block; max-width: 100%; max-height: 420px; border-radius: 14px; cursor: zoom-in; }\n"
            + ".video { position: relative; }\n"
            + ".video span { position: absolute; left: 8px; top: 8px; background: rgba(0,0,0,0.5); color: #fff; font-size: 12px; padding: 1px 7px; border-radius: 10px; }\n"
            + ".file { padding: 6px 8px; border-radius: 12px; background: rgba(127,127,127,0.12); margin: 2px 0; }\n"
            + ".file small { color: var(--muted); }\n"
            + ".sticker { font-size: 64px; line-height: 1.1; padding: 2px 4px; }\n"
            + ".media-only.has-media .bubble:has(.sticker) { background: none; box-shadow: none; }\n"
            + "#zoom { position: fixed; inset: 0; z-index: 5; display: none; align-items: center; justify-content: center; background: rgba(0,0,0,0.86); cursor: zoom-out; }\n"
            + "#zoom img { max-width: 96vw; max-height: 96vh; border-radius: 8px; }\n"
            + "footer { text-align: center; font-size: 12px; color: var(--muted); padding: 0 0 24px; }\n"
            + "</style>\n</head>\n<body>\n"
            + "<header><h1>" + escape(title) + "</h1><p>" + escape(subtitle) + "</p></header>\n"
            + "<main>\n" + body + "</main>\n<footer>AlkuGram</footer>\n"
            + "<div id=\"zoom\" onclick=\"this.style.display='none'\"><img alt=\"\"></div>\n"
            + "<script>\nfunction zoom(img) { var z = document.getElementById('zoom'); z.firstChild.src = img.src; z.style.display = 'flex'; }\n"
            + "window.scrollTo(0, document.body.scrollHeight);\n</script>\n</body>\n</html>\n";
    }

    // endregion
}
