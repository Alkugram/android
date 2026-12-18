package org.telegram.messenger;

import static org.telegram.messenger.AlkuGramLang.alkuL;

import android.content.Context;
import android.text.TextUtils;

import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AlkuGram (iOS 13.2): a static check of a plugin's source before it is installed. It reads the code, never runs it,
 * and looks for what a harmful plugin needs: account-level Telegram methods (sessions, password, deleting the account,
 * payments), sending data out (fixed servers, Telegram bot tokens, webhooks), hidden code ({@code eval}, base64 blobs,
 * minified lines) and, in Python, modules that reach the device itself. Heuristics only: a clean report is not a
 * guarantee, a warning is not a verdict, and the user decides.
 */
public final class AlkuGramPluginScanner {

    private AlkuGramPluginScanner() {
    }

    public static final int CLEAN = 0, NOTICE = 1, CAUTION = 2, DANGER = 3;

    public static final class Finding {
        public final int level;
        public final String title;
        public final String detail;

        Finding(int level, String title, String detail) {
            this.level = level;
            this.title = title;
            this.detail = detail;
        }
    }

    public static final class Report {
        public final ArrayList<Finding> findings = new ArrayList<>();
        public final ArrayList<String> hosts = new ArrayList<>();

        public int level() {
            int level = CLEAN;
            for (Finding f : findings) level = Math.max(level, f.level);
            return level;
        }

        private ArrayList<Finding> sorted() {
            final ArrayList<Finding> list = new ArrayList<>(findings);
            Collections.sort(list, (a, b) -> Integer.compare(b.level, a.level));
            return list;
        }

        private static String mark(int level) {
            return level == DANGER ? "⛔️" : level == CAUTION ? "⚠️" : "ℹ️";
        }

        /** Findings above {@link #NOTICE}, most severe first, as alert text. */
        public String summary(int limit) {
            final ArrayList<String> lines = new ArrayList<>();
            int shown = 0, total = 0;
            for (Finding f : sorted()) {
                if (f.level < CAUTION) continue;
                total++;
                if (shown < limit) {
                    shown++;
                    lines.add(mark(f.level) + " " + f.title + (TextUtils.isEmpty(f.detail) ? "" : "\n" + f.detail));
                }
            }
            if (total > limit) {
                lines.add(alkuL("…и ещё " + (total - limit), "…and " + (total - limit) + " more", "…还有 " + (total - limit), "…و" + (total - limit) + " أخرى"));
            }
            return TextUtils.join("\n\n", lines);
        }

        /** Every finding, for the plugin's page. */
        public String fullText() {
            if (findings.isEmpty()) {
                return alkuL("Ничего подозрительного не найдено. Проверка читает код и не гарантирует безопасность.", "Nothing suspicious found. The check reads the code and is not a guarantee.", "未发现可疑内容。检查会读取代码，但并不保证安全。", "لم يُعثر على شيء مريب. الفحص يقرأ الكود وليس ضمانًا.");
            }
            final ArrayList<String> lines = new ArrayList<>();
            for (Finding f : sorted()) {
                lines.add(mark(f.level) + " " + f.title + (TextUtils.isEmpty(f.detail) ? "" : "\n" + f.detail));
            }
            if (!hosts.isEmpty()) {
                lines.add(alkuL("Серверы в коде: ", "Servers in the code: ", "代码中的服务器：", "الخوادم في الكود: ") + TextUtils.join(", ", hosts.subList(0, Math.min(10, hosts.size()))));
            }
            return TextUtils.join("\n\n", lines);
        }

        /** One line for a list: the verdict. */
        public String shortText() {
            switch (level()) {
                case DANGER: return alkuL("⛔️ Опасный", "⛔️ Dangerous", "⛔️ 危险", "⛔️ خطير");
                case CAUTION: return alkuL("⚠️ Стоит проверить", "⚠️ Worth checking", "⚠️ 值得检查", "⚠️ يستحق التحقق");
                default: return alkuL("Проверка: чисто", "Check: clean", "检查：安全", "الفحص: نظيف");
            }
        }
    }

    private static final class Rule {
        final int level;
        final Pattern pattern;
        final String title;
        final String detail;

        Rule(int level, String regex, String title, String detail) {
            this.level = level;
            this.pattern = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);
            this.title = title;
            this.detail = detail;
        }
    }

    private static List<Rule> accountRules() {
        return Arrays.asList(
            new Rule(DANGER, "account[._]deleteAccount", alkuL("Удаление аккаунта", "Deletes the account", "删除账号", "يحذف الحساب"), alkuL("Код вызывает account.deleteAccount: аккаунт можно удалить безвозвратно.", "The code calls account.deleteAccount, which deletes the account for good.", "代码调用了 account.deleteAccount，会永久删除账号。", "يستدعي الكود account.deleteAccount، وهو يحذف الحساب نهائيًا.")),
            new Rule(DANGER, "auth[._](exportAuthorization|exportLoginToken|importLoginToken|acceptLoginToken|importAuthorization|bindTempAuthKey)", alkuL("Вход в аккаунт с другого устройства", "Signs the account in elsewhere", "在其他设备上登录账号", "يسجّل دخول الحساب من مكان آخر"), alkuL("Код создаёт или подтверждает вход в ваш аккаунт: так угоняют аккаунты.", "The code creates or confirms a sign-in to your account, the usual way accounts are stolen.", "代码会创建或确认登录你的账号，这是盗号的常见方式。", "ينشئ الكود أو يؤكد تسجيل دخول إلى حسابك، وهي الطريقة المعتادة لسرقة الحسابات.")),
            new Rule(DANGER, "account[._](getPassword|updatePasswordSettings|getPasswordSettings|confirmPasswordEmail|resetPassword)|auth[._](checkPassword|recoverPassword|requestPasswordRecovery)", alkuL("Пароль двухэтапной проверки", "Two-step verification password", "两步验证密码", "كلمة مرور التحقق بخطوتين"), alkuL("Код читает или меняет облачный пароль.", "The code reads or changes the cloud password.", "代码会读取或修改云密码。", "يقرأ الكود كلمة مرور السحابة أو يغيّرها.")),
            new Rule(DANGER, "account[._](resetAuthorization|resetWebAuthorization|resetWebAuthorizations|setAuthorizationTTL|changeAuthorizationSettings)|auth[._](resetAuthorizations|logOut)", alkuL("Управление сеансами", "Manages sessions", "管理会话", "يدير الجلسات"), alkuL("Код завершает сеансы или меняет их настройки: можно выкинуть вас со всех устройств.", "The code ends sessions or changes their settings and can sign you out everywhere.", "代码会结束会话或更改其设置，可能将你从所有设备登出。", "الكود ينهي الجلسات أو يغيّر إعداداتها وقد يسجّل خروجك من كل الأجهزة.")),
            new Rule(CAUTION, "account[._](getAuthorizations|getWebAuthorizations)", alkuL("Список ваших сеансов", "Reads your sessions", "读取你的会话", "يقرأ جلساتك"), alkuL("Код получает список устройств, на которых открыт аккаунт.", "The code reads the list of devices where the account is signed in.", "代码会读取已登录该账号的设备列表。", "يقرأ الكود قائمة الأجهزة التي سجّل الدخول فيها الحساب.")),
            new Rule(DANGER, "account[._](changePhone|sendChangePhoneCode|sendVerifyPhoneCode|verifyPhone|sendVerifyEmailCode|verifyEmail)|auth[._](sendCode|signIn|signUp|resendCode)", alkuL("Номер телефона или почта входа", "Phone number or sign-in email", "手机号或登录邮箱", "رقم الهاتف أو بريد تسجيل الدخول"), alkuL("Код меняет номер или почту аккаунта или запрашивает коды входа.", "The code changes the account's phone or email or requests sign-in codes.", "代码会更改账号的手机号或邮箱，或请求登录验证码。", "يغيّر الكود هاتف الحساب أو البريد أو يطلب رموز تسجيل الدخول.")),
            new Rule(DANGER, "payments[._](sendPaymentForm|sendStarsForm|transferStarGift|convertStarGift|sendStarGift|getPaymentForm|upgradeStarGift)", alkuL("Платежи, звёзды и подарки", "Payments, Stars and gifts", "支付、Stars 与礼物", "المدفوعات وStars والهدايا"), alkuL("Код может тратить звёзды, передавать подарки или оплачивать.", "The code can spend Stars, transfer gifts or pay.", "代码可能消费 Stars、转移礼物或进行支付。", "يمكن للكود إنفاق Stars أو نقل هدايا أو الدفع.")),
            new Rule(DANGER, "channels[._](deleteChannel|editCreator)|messages[._]deleteChat\\b|channels[._]deleteHistory", alkuL("Удаление чатов или передача владения", "Deletes chats or transfers ownership", "删除聊天或转移所有权", "يحذف الدردشات أو ينقل الملكية"), alkuL("Код удаляет каналы/группы или передаёт права владельца.", "The code deletes channels or groups or transfers ownership.", "代码会删除频道或群组，或转移所有权。", "يحذف الكود القنوات أو المجموعات أو ينقل الملكية.")),
            new Rule(CAUTION, "messages[._](deleteHistory|deleteMessages)|channels[._]deleteMessages", alkuL("Удаление сообщений", "Deletes messages", "删除消息", "يحذف الرسائل"), alkuL("Код удаляет сообщения или историю чатов.", "The code deletes messages or chat history.", "代码会删除消息或聊天记录。", "يحذف الكود الرسائل أو سجل الدردشات.")),
            new Rule(CAUTION, "contacts[._](getContacts|exportContactToken|importContacts|getSaved)|account[._]getContactSignUpNotification", alkuL("Ваши контакты", "Your contacts", "你的联系人", "جهات اتصالك"), alkuL("Код читает или загружает список контактов.", "The code reads or uploads the contact list.", "代码会读取或上传联系人列表。", "يقرأ الكود قائمة جهات الاتصال أو يرفعها.")),
            new Rule(CAUTION, "messages[._]forwardMessages", alkuL("Пересылка сообщений", "Forwards messages", "转发消息", "يعيد توجيه الرسائل"), alkuL("Код пересылает сообщения: проверьте, куда.", "The code forwards messages; check where to.", "代码会转发消息；请确认转发目标。", "يعيد توجيه الكود الرسائل؛ تحقق من الوجهة.")),
            new Rule(CAUTION, "account[._](setPrivacy|updateProfile|updateUsername|setGlobalPrivacySettings|setContentSettings)|photos[._](uploadProfilePhoto|deletePhotos)", alkuL("Профиль и приватность", "Profile and privacy", "资料与隐私", "الملف الشخصي والخصوصية"), alkuL("Код меняет ваш профиль или настройки приватности.", "The code changes your profile or privacy settings.", "代码会更改你的资料或隐私设置。", "يغيّر الكود ملفك الشخصي أو إعدادات الخصوصية.")),
            new Rule(CAUTION, "channels[._](joinChannel|leaveChannel|inviteToChannel|editAdmin)|messages[._](importChatInvite|addChatUser|editChatAdmin)", alkuL("Вступление в чаты и права", "Joins chats, changes rights", "加入聊天并更改权限", "ينضم إلى الدردشات ويغيّر الصلاحيات"), alkuL("Код вступает в каналы/группы, приглашает людей или выдаёт права.", "The code joins channels or groups, invites people or grants rights.", "代码会加入频道或群组、邀请他人或授予权限。", "ينضم الكود إلى قنوات أو مجموعات، أو يدعو أشخاصًا أو يمنح صلاحيات.")),
            new Rule(CAUTION, "messages[._](getDialogs|getHistory|search)\\b|messages[._]searchGlobal", alkuL("Чтение переписки", "Reads chat history", "读取聊天记录", "يقرأ سجل المحادثة"), alkuL("Код читает списки чатов или историю сообщений.", "The code reads chat lists or message history.", "代码会读取聊天列表或消息记录。", "يقرأ الكود قوائم الدردشة أو سجل الرسائل.")),
            new Rule(CAUTION, "messages[._](startBot|requestWebView|requestAppWebView|requestSimpleWebView)", alkuL("Боты и мини-приложения", "Bots and mini apps", "机器人与迷你应用", "البوتات والتطبيقات المصغّرة"), alkuL("Код запускает ботов или мини-приложения от вашего имени.", "The code starts bots or mini apps on your behalf.", "代码会代表你启动机器人或小程序。", "يشغّل الكود البوتات أو التطبيقات المصغرة نيابة عنك."))
        );
    }

    private static List<Rule> commonRules() {
        return Arrays.asList(
            new Rule(DANGER, "\\b\\d{8,10}:[A-Za-z0-9_-]{35}\\b", alkuL("Токен Telegram-бота в коде", "Telegram bot token in the code", "代码中的 Telegram 机器人令牌", "رمز بوت Telegram في الكود"), alkuL("Так данные обычно отправляют в бот автора.", "That is how data is usually sent to the author's bot.", "数据通常会这样发给作者的机器人。", "هكذا تُرسل البيانات عادةً إلى بوت المؤلف.")),
            new Rule(DANGER, "discord(app)?\\.com/api/webhooks|webhook\\.site|requestbin|pipedream\\.net|ngrok(-free)?\\.(io|app)|hookbin|beeceptor|interact\\.sh|burpcollaborator", alkuL("Отправка данных на перехватчик", "Sends data to a capture service", "将数据发送到拦截服务", "يرسل البيانات إلى خدمة اعتراض"), alkuL("В коде адрес сервиса для сбора запросов (вебхук, ngrok и подобные).", "The code names a request-capture service (webhook, ngrok and the like).", "代码指定了用于捕获请求的服务（webhook、ngrok 等）。", "يذكر الكود خدمة لالتقاط الطلبات (webhook وngrok وما شابه).")),
            new Rule(DANGER, "api\\.telegram\\.org/bot", alkuL("Отправка через Bot API", "Sends through the Bot API", "通过 Bot API 发送", "يرسل عبر Bot API"), alkuL("Код обращается к Bot API напрямую: так данные уходят в чужой бот.", "The code calls the Bot API directly, which sends data to someone else's bot.", "代码直接调用 Bot API，会将数据发送到他人的机器人。", "يستدعي الكود Bot API مباشرة، مما يرسل البيانات إلى بوت شخص آخر.")),
            new Rule(CAUTION, "https?://\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}", alkuL("Сервер по IP-адресу", "Server by IP address", "按 IP 地址的服务器", "الخادم حسب عنوان IP"), alkuL("Код ходит на сервер без домена.", "The code connects to a server with no domain name.", "代码会连接无域名的服务器。", "يتصل الكود بخادم بلا اسم نطاق.")),
            new Rule(CAUTION, "pastebin\\.com|paste\\.ee|hastebin|transfer\\.sh|file\\.io|anonfiles|gist\\.githubusercontent", alkuL("Загрузка кода или файлов извне", "Loads code or files from outside", "从外部加载代码或文件", "يحمّل كودًا أو ملفات من الخارج"), alkuL("Код обращается к файлообменнику или pastebin: настоящий код может прийти позже.", "The code reaches a file or paste host; the real code may arrive later.", "代码会访问文件或粘贴托管站；真实代码可能稍后才到达。", "الكود يصل إلى مستضيف ملفات أو لصق؛ قد يصل الكود الحقيقي لاحقًا.")),
            new Rule(CAUTION, "[A-Za-z0-9+/]{300,}={0,2}", alkuL("Длинный закодированный блок", "Long encoded blob", "长编码数据块", "كتلة مشفّرة طويلة"), alkuL("В коде большой base64-подобный блок: так прячут содержимое.", "The code holds a large base64-like blob, a way to hide content.", "代码包含大型类 base64 数据块，用于隐藏内容。", "يحتوي الكود على كتلة كبيرة تشبه base64، طريقة لإخفاء المحتوى.")),
            new Rule(CAUTION, "(\\\\x[0-9a-fA-F]{2}){20,}|(\\\\u[0-9a-fA-F]{4}){20,}", alkuL("Зашифрованные строки", "Escaped strings", "转义字符串", "سلاسل مُهرّبة"), alkuL("Длинные строки из \\x/\\u-кодов скрывают текст.", "Long runs of \\x/\\u escapes hide the text.", "过长的 \\x/\\u 转义序列会隐藏文本。", "سلاسل طويلة من رموز الهروب \\x/\\u تُخفي النص."))
        );
    }

    private static List<Rule> javaScriptRules() {
        return Arrays.asList(
            new Rule(DANGER, "\\beval\\s*\\(|new\\s+Function\\s*\\(|\\bFunction\\s*\\(\\s*['\"`]", alkuL("Выполнение скрытого кода", "Runs hidden code", "运行隐藏代码", "يشغّل كودًا مخفيًا"), alkuL("eval / new Function выполняют код, которого нет в файле.", "eval / new Function run code that is not in the file.", "eval / new Function 会执行文件中不存在的代码。", "يشغّل eval / new Function كودًا غير موجود في الملف.")),
            new Rule(CAUTION, "\\batob\\s*\\(|String\\.fromCharCode\\s*\\((\\s*\\d+\\s*,){8,}", alkuL("Раскодирование строк", "Decodes strings", "解码字符串", "فك ترميز السلاسل"), alkuL("atob / fromCharCode собирают текст, который в коде не виден.", "atob / fromCharCode build text that the code doesn't show.", "atob / fromCharCode 会组装代码中未显示的文本。", "يبني atob / fromCharCode نصًا لا يظهره الكود.")),
            new Rule(CAUTION, "sendMessage\\s*\\(\\s*-?\\d{5,}", alkuL("Отправка в заданный чат", "Sends to a fixed chat", "发送到指定聊天", "يرسل إلى دردشة محددة"), alkuL("Код отправляет сообщения в чат с зашитым номером, а не в текущий.", "The code sends messages to a hard-coded chat, not the one you're in.", "代码会将消息发送到硬编码的聊天，而非当前聊天。", "يرسل الكود الرسائل إلى محادثة مبرمجة مسبقًا، وليس التي أنت فيها.")),
            new Rule(NOTICE, "\\bfetch\\s*\\(", alkuL("Доступ в интернет", "Internet access", "互联网访问", "الوصول إلى الإنترنت"), alkuL("Плагин делает запросы в сеть.", "The plugin makes network requests.", "插件会发起网络请求。", "يقوم المكوّن بطلبات شبكة.")),
            new Rule(NOTICE, "sendRequest\\s*\\(", alkuL("Методы Telegram от вашего имени", "Telegram methods as you", "以您的名义调用 Telegram 方法", "طرق Telegram باسمك"), "")
        );
    }

    private static List<Rule> pythonRules() {
        return Arrays.asList(
            new Rule(DANGER, "\\b(exec|eval|compile)\\s*\\(|__import__\\s*\\(|\\bmarshal\\b|\\bpickle\\b|importlib", alkuL("Выполнение скрытого кода", "Runs hidden code", "运行隐藏代码", "يشغّل كودًا مخفيًا"), alkuL("exec / eval / __import__ / marshal выполняют код, которого нет в файле.", "exec / eval / __import__ / marshal run code that is not in the file.", "exec / eval / __import__ / marshal 会执行文件中不存在的代码。", "يشغّل exec / eval / __import__ / marshal كودًا غير موجود في الملف.")),
            new Rule(DANGER, "^\\s*(import|from)\\s+(subprocess|ctypes|socket|shutil|pty)\\b|os\\.(system|popen|exec\\w*|spawn\\w*|remove|unlink|rmdir)\\s*\\(", alkuL("Доступ к устройству", "Reaches the device", "访问设备", "يصل إلى الجهاز"), alkuL("Модули subprocess / ctypes / socket / os дают доступ к системе и файлам.", "subprocess / ctypes / socket / os reach the system and its files.", "subprocess / ctypes / socket / os 可访问系统及其文件。", "تتيح subprocess / ctypes / socket / os الوصول إلى النظام وملفاته.")),
            new Rule(CAUTION, "\\bopen\\s*\\(\\s*[^)]*['\"][wa]", alkuL("Запись файлов", "Writes files", "写入文件", "يكتب الملفات"), alkuL("Код записывает файлы на устройство.", "The code writes files on the device.", "代码会在设备上写入文件。", "يكتب الكود ملفات على الجهاز.")),
            new Rule(CAUTION, "base64\\.(b64decode|b32decode|b85decode|a85decode)|zlib\\.decompress|codecs\\.decode\\s*\\([^)]*rot", alkuL("Раскодирование данных", "Decodes data", "解码数据", "فك ترميز البيانات"), alkuL("Код распаковывает скрытое содержимое (base64, zlib, rot13).", "The code unpacks hidden content (base64, zlib, rot13).", "代码会解包隐藏内容（base64、zlib、rot13）。", "يفك الكود المحتوى المخفي (base64 وzlib وrot13).")),
            new Rule(NOTICE, "\\brequests\\.(get|post|put)|urllib", alkuL("Доступ в интернет", "Internet access", "互联网访问", "الوصول إلى الإنترنت"), alkuL("Плагин делает запросы в сеть.", "The plugin makes network requests.", "插件会发起网络请求。", "يقوم المكوّن بطلبات شبكة.")),
            new Rule(NOTICE, "send_request\\s*\\(", alkuL("Методы Telegram от вашего имени", "Telegram methods as you", "以您的名义调用 Telegram 方法", "طرق Telegram باسمك"), "")
        );
    }

    private static final Pattern HOST = Pattern.compile("https?://([A-Za-z0-9.-]+)");
    private static final HashSet<String> IGNORED_HOSTS = new HashSet<>(Arrays.asList("t.me", "telegram.org", "core.telegram.org", "github.com", "example.com", "localhost"));

    public static Report scan(String source) {
        final Report report = new Report();
        if (source == null) return report;
        final boolean python = AlkuGramPlugins.parsePythonInfo(source) != null;
        final String code = python ? source : stripJavaScriptComments(source);
        final ArrayList<Rule> rules = new ArrayList<>(accountRules());
        rules.addAll(commonRules());
        rules.addAll(python ? pythonRules() : javaScriptRules());
        final HashSet<String> seen = new HashSet<>();
        for (Rule rule : rules) {
            if (seen.contains(rule.title)) continue;
            final Matcher m = rule.pattern.matcher(code);
            if (!m.find()) continue;
            seen.add(rule.title);
            String detail = rule.detail;
            if (rule.level >= CAUTION) {
                String snippet = m.group();
                if (snippet.length() > 60) snippet = snippet.substring(0, 60) + "…";
                detail += (detail.isEmpty() ? "" : " ") + "«" + snippet + "»";
            }
            report.findings.add(new Finding(rule.level, rule.title, detail));
        }

        final Matcher hostMatcher = HOST.matcher(code);
        while (hostMatcher.find()) {
            final String host = hostMatcher.group(1).toLowerCase();
            if (!IGNORED_HOSTS.contains(host) && !report.hosts.contains(host)) report.hosts.add(host);
        }
        final boolean readsMessages = Pattern.compile(python ? "on_send_message_hook|on_update_hook|on_updates_hook|MESSAGE_CONTEXT_MENU" : "onIncoming|onOutgoing|getInputText").matcher(code).find();
        final boolean hasNetwork = Pattern.compile(python ? "requests\\.|urllib|http" : "\\bfetch\\s*\\(").matcher(code).find();
        if (readsMessages && hasNetwork && !report.hosts.isEmpty()) {
            final String hosts = TextUtils.join(", ", report.hosts.subList(0, Math.min(4, report.hosts.size())));
            report.findings.add(new Finding(CAUTION, alkuL("Видит ваши сообщения и ходит в сеть", "Sees your messages and uses the network", "可查看您的消息并使用网络", "يرى رسائلك ويستخدم الشبكة"),
                alkuL("Плагин читает отправляемые или входящие сообщения и обращается к: " + hosts + ". Убедитесь, что доверяете этим серверам.",
                    "The plugin reads sent or incoming messages and connects to: " + hosts + ". Make sure you trust these servers.",
                    "插件会读取发出或收到的消息，并连接：" + hosts + "。请确认你信任这些服务器。",
                    "يقرأ المكوّن الرسائل المرسلة أو الواردة ويتصل بـ: " + hosts + ". تأكد أنك تثق بهذه الخوادم.")));
        }
        int longest = 0;
        for (String line : code.split("\n")) longest = Math.max(longest, line.length());
        if (longest > 2000) {
            report.findings.add(new Finding(CAUTION, alkuL("Сжатый (минифицированный) код", "Minified code", "压缩（精简）代码", "كود مُصغَّر"),
                alkuL("Строка длиной " + longest + " символов: такой код нельзя прочитать и проверить.", "A line of " + longest + " characters: code like this can't be read or checked.", "一行有 " + longest + " 个字符：这样的代码无法阅读和检查。", "سطر بطول " + longest + " حرفًا: لا يمكن قراءة مثل هذا الكود أو فحصه.")));
        }
        final AlkuGramPlugins.Info info = AlkuGramPlugins.parseInfo(source);
        if (info == null || TextUtils.isEmpty(info.author)) {
            report.findings.add(new Finding(NOTICE, alkuL("Автор не указан", "No author given", "未指定作者", "لم يُحدَّد مؤلف"), ""));
        }
        return report;
    }

    /** Drops {@code //} and {@code /* *}{@code /} comments outside string literals (regex literals are not tracked). */
    private static String stripJavaScriptComments(String source) {
        final StringBuilder out = new StringBuilder(source.length());
        final int n = source.length();
        int i = 0;
        char quote = 0;
        while (i < n) {
            final char c = source.charAt(i);
            if (quote != 0) {
                out.append(c);
                if (c == '\\' && i + 1 < n) {
                    out.append(source.charAt(i + 1));
                    i += 2;
                    continue;
                }
                if (c == quote) quote = 0;
                i++;
                continue;
            }
            if (c == '"' || c == '\'' || c == '`') {
                quote = c;
                out.append(c);
                i++;
                continue;
            }
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                while (i < n && source.charAt(i) != '\n') i++;
                continue;
            }
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(source.charAt(i) == '*' && source.charAt(i + 1) == '/')) i++;
                i += 2;
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    public interface InstallCallback {
        /** {@code info} is the installed plugin, or null when the source isn't a plugin ({@code notPlugin}) or the user cancelled. */
        void run(AlkuGramPlugins.Info info, boolean notPlugin);
    }

    /**
     * Installs a plugin after the safety check. A clean or notice-only report installs at once; otherwise an alert
     * lists the findings and the user chooses.
     */
    public static void installChecked(Context context, Theme.ResourcesProvider rp, String source, InstallCallback callback) {
        final AlkuGramPlugins.Info parsed = AlkuGramPlugins.parseInfo(source);
        if (parsed == null) {
            callback.run(null, true);
            return;
        }
        final Report report = scan(source);
        if (report.level() < CAUTION || context == null) {
            if (report.level() >= CAUTION) {
                callback.run(null, false);
                return;
            }
            callback.run(AlkuGramPlugins.install(source), false);
            return;
        }
        final boolean danger = report.level() == DANGER;
        final String title = danger ? alkuL("Опасный плагин", "Dangerous plugin", "危险插件", "إضافة خطيرة") : alkuL("Проверьте плагин", "Check this plugin", "检查此插件", "تحقق من هذه الإضافة");
        final String intro = danger
            ? alkuL("«" + parsed.name + "» может навредить аккаунту. Ставьте, только если полностью доверяете автору и понимаете код.", "“" + parsed.name + "” can harm your account. Install it only if you fully trust the author and understand the code.", "「" + parsed.name + "」可能危害账号。只有完全信任作者并看懂代码时再安装。", "«" + parsed.name + "» قد يضر بحسابك. ثبّته فقط إذا كنت تثق بالمؤلف تمامًا وتفهم الكود.")
            : alkuL("В «" + parsed.name + "» есть то, что стоит проверить:", "“" + parsed.name + "” does things worth checking:", "「" + parsed.name + "」里有值得检查的地方：", "في «" + parsed.name + "» ما يستحق المراجعة:");
        final boolean[] answered = {false};
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, rp);
        builder.setTitle(title);
        builder.setMessage(intro + "\n\n" + report.summary(8));
        builder.setPositiveButton(alkuL("Установить", "Install", "安装", "تثبيت"), (d, w) -> {
            answered[0] = true;
            callback.run(AlkuGramPlugins.install(source), false);
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), (d, w) -> {
            answered[0] = true;
            callback.run(null, false);
        });
        final AlertDialog dialog = builder.create();
        dialog.setOnDismissListener(d -> {
            if (!answered[0]) {
                answered[0] = true;
                callback.run(null, false);
            }
        });
        dialog.show();
        if (danger) {
            final android.view.View button = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (button instanceof android.widget.TextView) {
                ((android.widget.TextView) button).setTextColor(Theme.getColor(Theme.key_text_RedBold, rp));
            }
        }
    }

    /**
     * AlkuGram: a .js or .plugin document opened from a chat (or files) goes to the plugin install flow instead of
     * the system "Open with" chooser. The file is read off the main thread; a file that turns out not to be a plugin
     * opens as before through {@code fallback}. Returns false when the name isn't a plugin file name.
     */
    public static boolean openPluginFile(android.app.Activity activity, Theme.ResourcesProvider rp, java.io.File file, String fileName, Runnable fallback) {
        final String name = fileName != null ? fileName : (file != null ? file.getName() : null);
        if (activity == null || file == null || name == null || file.length() > 2 * 1024 * 1024) {
            return false;
        }
        final String lower = name.toLowerCase(java.util.Locale.ROOT);
        if (!lower.endsWith(".js") && !lower.endsWith(".plugin")) {
            return false;
        }
        Utilities.globalQueue.postRunnable(() -> {
            String source = null;
            try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
                final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                final byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                }
                source = out.toString("UTF-8");
            } catch (Exception e) {
                FileLog.e(e);
            }
            final String text = source;
            final AlkuGramPlugins.Info info = text == null ? null : AlkuGramPlugins.parseInfo(text);
            AndroidUtilities.runOnUIThread(() -> {
                if (info == null) {
                    if (fallback != null) {
                        fallback.run();
                    }
                    return;
                }
                // Ask first: a tap on a file must not install anything by itself.
                final StringBuilder message = new StringBuilder();
                if (!TextUtils.isEmpty(info.description)) {
                    message.append(info.description).append("\n\n");
                }
                message.append(alkuL("Версия ", "Version ", "版本 ", "الإصدار ")).append(info.version);
                if (!TextUtils.isEmpty(info.author)) {
                    message.append(" · ").append(info.author);
                }
                final AlertDialog.Builder builder = new AlertDialog.Builder(activity, rp);
                builder.setTitle(alkuL("Плагин «", "Plugin “", "插件「", "الإضافة «") + info.name + alkuL("»", "”", "」", "»"));
                builder.setMessage(message.toString());
                builder.setPositiveButton(alkuL("Установить", "Install", "安装", "تثبيت"), (d, w) -> installChecked(activity, rp, text, (installed, notPlugin) -> {
                    if (installed != null) {
                        try {
                            org.telegram.ui.Components.BulletinFactory.global().createSimpleBulletin(R.raw.info, alkuL("Установлен «", "Installed “", "已安装「", "تم تثبيت «") + installed.name + alkuL("»", "”", "」", "»")).show();
                        } catch (Exception e) {
                            FileLog.e(e);
                        }
                    }
                }));
                builder.setNeutralButton(alkuL("Открыть файл", "Open File", "打开文件", "فتح الملف"), (d, w) -> {
                    if (fallback != null) {
                        fallback.run();
                    }
                });
                builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
                builder.show();
            });
        });
        return true;
    }
}
