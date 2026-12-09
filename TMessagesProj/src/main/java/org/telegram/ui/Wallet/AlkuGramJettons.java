package org.telegram.ui.Wallet;

import static org.telegram.messenger.AlkuGramLang.alkuL;
import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.PorterDuff;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.tl.TL_wallet;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * AlkuGram: the wallet's tokens other than GRAM (USDT and other TEP-74 jettons), read from the public tonapi.io API, and
 * sending them. Port of iOS {@code AlkuGramWalletAssets.swift} and {@code WalletAlkuGramJettons.swift}.
 *
 * A jetton transfer is an ordinary internal message from the wallet to the sender's own jetton wallet contract,
 * carrying a TEP-74 {@code transfer} body: it goes through {@link GramWallet#sendPreparedMessage}, the same signing
 * pipeline as staking and gift sales. Only the body is built here ({@link AlkuGramTonCells#jettonTransferBody}).
 */
public final class AlkuGramJettons {

    private AlkuGramJettons() {}

    /** The Gram attached to a jetton transfer to pay the jetton wallets' gas; what is not spent comes back. */
    public static final long TRANSFER_ATTACHED_NANOGRAMS = 50_000_000L;

    /** One token balance of the wallet. */
    public static final class Jetton {
        /** The jetton master. */
        public final String address;
        public final String symbol;
        public final String name;
        public final int decimals;
        public final BigInteger rawBalance;
        public final Double usdValue;
        public final String imageUrl;
        /** The wallet's own jetton wallet for this token, which a transfer is sent to. */
        public final String walletAddress;
        public final boolean verified;

        Jetton(String address, String symbol, String name, int decimals, BigInteger rawBalance, Double usdValue,
               String imageUrl, String walletAddress, boolean verified) {
            this.address = address;
            this.symbol = symbol;
            this.name = name;
            this.decimals = decimals;
            this.rawBalance = rawBalance;
            this.usdValue = usdValue;
            this.imageUrl = imageUrl;
            this.walletAddress = walletAddress;
            this.verified = verified;
        }

        public String balanceText() {
            return AlkuGramTonCells.formatTokenUnits(rawBalance, decimals);
        }
    }

    // region tonapi

    private static final ExecutorService queue = Executors.newSingleThreadExecutor();

    /** A GET of tonapi.io's public API (no key): JSON, or null. Blocks; retries once when rate limited. */
    static JSONObject tonapi(String path) {
        for (int attempt = 0; attempt < 2; attempt++) {
            int status = 0;
            String body = null;
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL("https://tonapi.io" + path).openConnection();
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                connection.setRequestProperty("Accept", "application/json");
                status = connection.getResponseCode();
                if (status == 200) {
                    try (InputStream in = connection.getInputStream()) {
                        final ByteArrayOutputStream out = new ByteArrayOutputStream();
                        final byte[] buffer = new byte[8192];
                        int read;
                        while ((read = in.read(buffer)) > 0) {
                            out.write(buffer, 0, read);
                            if (out.size() > 4 * 1024 * 1024) throw new java.io.IOException("too large");
                        }
                        body = out.toString("UTF-8");
                    }
                }
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                if (connection != null) connection.disconnect();
            }
            if (status == 429 && attempt == 0) {
                try {
                    Thread.sleep(1100);
                } catch (InterruptedException ignore) {
                }
                continue;
            }
            try {
                return body != null ? new JSONObject(body) : null;
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (Exception e) {
            return value;
        }
    }

    /** Runs on the tonapi queue (one request at a time: tonapi answers one per second without a key). */
    static void onQueue(Runnable runnable) {
        queue.execute(runnable);
    }

    private static final HashMap<String, List<Jetton>> cache = new HashMap<>();
    private static final HashMap<String, Long> loadedAt = new HashMap<>();

    /** What the last load for this address found, or null. */
    public static List<Jetton> cached(String address) {
        synchronized (cache) {
            return cache.get(address);
        }
    }

    /**
     * The wallet's token balances (not blacklisted, not zero), the most valuable first. Delivered on the UI thread, or
     * not at all when tonapi doesn't answer (the last good list stays). A load within a minute of the last is skipped
     * unless {@code force}.
     */
    public static void load(String address, boolean force, Utilities.Callback<List<Jetton>> whenLoaded) {
        if (TextUtils.isEmpty(address)) return;
        synchronized (cache) {
            final Long last = loadedAt.get(address);
            if (!force && last != null && System.currentTimeMillis() - last < 60_000) return;
            loadedAt.put(address, System.currentTimeMillis());
        }
        onQueue(() -> {
            final JSONObject json = tonapi("/v2/accounts/" + encode(address) + "/jettons?currencies=usd");
            if (json == null) {
                synchronized (cache) {
                    loadedAt.remove(address);
                }
                return;
            }
            final List<Jetton> result = parse(json);
            synchronized (cache) {
                cache.put(address, result);
            }
            AndroidUtilities.runOnUIThread(() -> whenLoaded.run(result));
        });
    }

    static List<Jetton> parse(JSONObject json) {
        final ArrayList<Jetton> result = new ArrayList<>();
        final JSONArray balances = json.optJSONArray("balances");
        if (balances == null) return result;
        for (int i = 0; i < balances.length(); i++) {
            final JSONObject item = balances.optJSONObject(i);
            if (item == null) continue;
            final JSONObject jetton = item.optJSONObject("jetton");
            final BigInteger raw = AlkuGramTonCells.parseUnits(item.optString("balance", ""));
            if (jetton == null || raw == null || raw.signum() <= 0) continue;
            final String verification = jetton.optString("verification", "");
            if ("blacklist".equals(verification)) continue;
            final int decimals = Math.max(0, Math.min(30, jetton.optInt("decimals", 9)));
            Double usd = null;
            final JSONObject price = item.optJSONObject("price");
            final JSONObject prices = price == null ? null : price.optJSONObject("prices");
            if (prices != null && prices.has("USD")) {
                final double unit = prices.optDouble("USD", Double.NaN);
                if (!Double.isNaN(unit)) usd = unit * new BigDecimal(raw).movePointLeft(decimals).doubleValue();
            }
            final JSONObject wallet = item.optJSONObject("wallet_address");
            result.add(new Jetton(
                jetton.optString("address", ""),
                jetton.optString("symbol", "?"),
                jetton.optString("name", ""),
                decimals,
                raw,
                usd,
                jetton.has("image") ? jetton.optString("image", null) : null,
                wallet != null && wallet.has("address") ? wallet.optString("address", null) : null,
                "whitelist".equals(verification)
            ));
        }
        Collections.sort(result, (a, b) -> Double.compare(b.usdValue == null ? 0 : b.usdValue, a.usdValue == null ? 0 : a.usdValue));
        return result;
    }

    // endregion

    // region the Assets card

    /** The wallet screen's "Assets" block: one row per token; a row opens the token's actions. */
    public static final class AssetsCard extends LinearLayout {
        private final Theme.ResourcesProvider resourcesProvider;
        private final LinearLayout block;
        private final Utilities.Callback<Jetton> onClick;
        private List<Jetton> jettons = Collections.emptyList();

        public AssetsCard(Context context, Theme.ResourcesProvider resourcesProvider, Utilities.Callback<Jetton> onClick) {
            super(context);
            this.resourcesProvider = resourcesProvider;
            this.onClick = onClick;
            setOrientation(VERTICAL);
            setPadding(dp(16), 0, dp(16), dp(12));
            setClickable(true);
            block = new LinearLayout(context);
            block.setOrientation(VERTICAL);
            block.setBackground(Theme.createRoundRectDrawable(dp(20), Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider)));
            addView(block, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }

        public boolean hasItems() {
            return !jettons.isEmpty();
        }

        public void set(List<Jetton> list) {
            jettons = list == null ? Collections.emptyList() : list;
            block.removeAllViews();
            if (jettons.isEmpty()) return;
            final TextView header = new TextView(getContext());
            header.setText(alkuL("Токены", "Assets", "资产", "الأصول"));
            header.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            header.setTypeface(AndroidUtilities.bold());
            header.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader, resourcesProvider));
            block.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16, 12, 16, 4));
            for (Jetton jetton : jettons) {
                block.addView(row(jetton), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 60));
            }
            block.addView(new View(getContext()), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 6));
        }

        private View row(Jetton jetton) {
            final Context context = getContext();
            final FrameLayout row = new FrameLayout(context);
            row.setBackground(Theme.getSelectorDrawable(false));
            row.setOnClickListener(v -> onClick.run(jetton));

            final BackupImageView icon = new BackupImageView(context);
            icon.setRoundRadius(dp(20));
            final AvatarDrawable placeholder = new AvatarDrawable();
            placeholder.setInfo(jetton.address.hashCode(), jetton.symbol, null);
            if (!TextUtils.isEmpty(jetton.imageUrl) && jetton.imageUrl.startsWith("https://")) {
                icon.setImage(jetton.imageUrl, "40_40", placeholder);
            } else {
                icon.setImageDrawable(placeholder);
            }
            row.addView(icon, LayoutHelper.createFrame(40, 40, Gravity.LEFT | Gravity.CENTER_VERTICAL, 16, 0, 0, 0));

            final LinearLayout texts = new LinearLayout(context);
            texts.setOrientation(VERTICAL);
            row.addView(texts, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.CENTER_VERTICAL, 68, 0, 140, 0));
            final TextView title = text(context, jetton.symbol + (jetton.verified ? "" : alkuL(" (не проверен)", " (unverified)", " (未验证)", " (غير موثّق)")), 16, true, Theme.key_windowBackgroundWhiteBlackText);
            texts.addView(title);
            texts.addView(text(context, jetton.name, 13, false, Theme.key_windowBackgroundWhiteGrayText2));

            final LinearLayout values = new LinearLayout(context);
            values.setOrientation(VERTICAL);
            values.setGravity(Gravity.RIGHT);
            row.addView(values, LayoutHelper.createFrame(132, LayoutHelper.WRAP_CONTENT, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 0, 0, 16, 0));
            final TextView value = text(context, jetton.balanceText(), 16, true, Theme.key_windowBackgroundWhiteBlackText);
            value.setGravity(Gravity.RIGHT);
            value.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            values.addView(value, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            if (jetton.usdValue != null) {
                final TextView usd = text(context, String.format(Locale.US, "$%.2f", jetton.usdValue), 13, false, Theme.key_windowBackgroundWhiteGrayText2);
                usd.setGravity(Gravity.RIGHT);
                values.addView(usd, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            }
            return row;
        }

        private TextView text(Context context, String value, int size, boolean bold, int colorKey) {
            final TextView view = new TextView(context);
            view.setText(value);
            view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
            if (bold) view.setTypeface(AndroidUtilities.bold());
            view.setTextColor(Theme.getColor(colorKey, resourcesProvider));
            view.setSingleLine(true);
            view.setEllipsize(TextUtils.TruncateAt.END);
            return view;
        }
    }

    // endregion

    // region sending

    /** A token's actions: send it (when the wallet can), see it in the explorer. */
    public static void open(BaseFragment fragment, int currentAccount, Jetton jetton) {
        final Context context = fragment.getParentActivity();
        if (context == null) return;
        final Theme.ResourcesProvider resourcesProvider = fragment.getResourceProvider();
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(TextUtils.isEmpty(jetton.name) ? jetton.symbol : jetton.name);
        builder.setMessage(jetton.balanceText() + " " + jetton.symbol
            + (jetton.verified ? "" : "\n\n" + alkuL("Токен не проверен tonapi.io: им может оказаться подделка.", "tonapi.io has not verified this token: it may be a fake.", "tonapi.io 未验证此代币：它可能是假冒的。", "لم يتحقق tonapi.io من هذا الرمز: قد يكون مزيفًا.")));
        final GramWallet wallet = GramWallet.getInstance(currentAccount);
        if (jetton.walletAddress != null && wallet.isReady() && wallet.canSend()) {
            builder.setPositiveButton(alkuL("Отправить", "Send", "发送", "إرسال"), (d, w) -> askTransfer(fragment, currentAccount, jetton));
        }
        builder.setNeutralButton(alkuL("Обозреватель", "Explorer", "区块浏览器", "المستكشف"),
            (d, w) -> Browser.openUrl(context, "https://tonviewer.com/" + encode(jetton.address)));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
    }

    /** Recipient, amount and comment in one dialog; nothing is built until all three are valid. */
    private static void askTransfer(BaseFragment fragment, int currentAccount, Jetton jetton) {
        final Context context = fragment.getParentActivity();
        if (context == null) return;
        final Theme.ResourcesProvider resourcesProvider = fragment.getResourceProvider();
        final LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(24), dp(4), dp(24), 0);

        final TextView available = new TextView(context);
        available.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        available.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider));
        final String availableText = jetton.balanceText() + " " + jetton.symbol;
        available.setText(alkuL("Доступно: ", "Available: ", "可用：", "المتوفر: ") + availableText);
        layout.addView(available, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        final EditTextBoldCursor address = field(context, resourcesProvider, alkuL("Адрес получателя", "Recipient address", "收款地址", "عنوان المستلم"));
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        layout.addView(address, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44));
        final EditTextBoldCursor amount = field(context, resourcesProvider, alkuL("Сумма, ", "Amount, ", "金额，", "المبلغ، ") + jetton.symbol);
        amount.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        layout.addView(amount, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44));
        final EditTextBoldCursor comment = field(context, resourcesProvider, alkuL("Комментарий (необязательно)", "Comment (optional)", "备注（可选）", "تعليق (اختياري)"));
        comment.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        layout.addView(comment, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44));

        final AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(alkuL("Отправить ", "Send ", "发送 ", "إرسال ") + jetton.symbol);
        builder.setView(layout);
        builder.setPositiveButton(alkuL("Далее", "Next", "下一步", "التالي"), null);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), (d, w) -> d.dismiss());
        final AlertDialog dialog = builder.create();
        dialog.setDismissDialogByButtons(false);
        fragment.showDialog(dialog);
        final View next = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (next == null) {
            dialog.dismiss();
            return;
        }
        next.setOnClickListener(v -> {
            final String to = address.getText().toString().trim();
            if (!WalletEngine2.isValidRecipientAddress(to) || AlkuGramTonCells.rawAddress(to) == null) {
                AndroidUtilities.shakeViewSpring(address, -6);
                return;
            }
            final BigInteger raw = AlkuGramTonCells.parseTokenAmount(amount.getText().toString(), jetton.decimals);
            if (raw == null || raw.signum() <= 0) {
                AndroidUtilities.shakeViewSpring(amount, -6);
                return;
            }
            if (raw.compareTo(jetton.rawBalance) > 0) {
                AndroidUtilities.shakeViewSpring(amount, -6);
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.error,
                    alkuL("Недостаточно ", "Not enough ", "余额不足：", "لا يكفي ") + jetton.symbol).show();
                return;
            }
            final String text = comment.getText().toString().trim();
            if (text.length() > 500) {
                AndroidUtilities.shakeViewSpring(comment, -6);
                return;
            }
            dialog.dismiss();
            prepare(fragment, currentAccount, jetton, to, raw, text.isEmpty() ? null : text);
        });
    }

    /** Builds the transfer, estimates its fee and asks for the final confirmation. */
    private static void prepare(BaseFragment fragment, int currentAccount, Jetton jetton, String to, BigInteger amount, String comment) {
        final GramWallet wallet = GramWallet.getInstance(currentAccount);
        if (!wallet.isReady() || !wallet.canSend()) {
            showError(fragment, alkuL("Кошелёк сейчас не может отправлять.", "The wallet can't send right now.", "钱包暂时无法发送。", "لا يمكن للمحفظة الإرسال الآن."));
            return;
        }
        if (wallet.hasPendingOutgoing()) {
            // the balance the checks below use doesn't include that send yet
            showError(fragment, alkuL("Дождитесь завершения предыдущего перевода.", "Wait until the previous transfer is done.", "请等待上一笔转账完成。", "انتظر حتى يكتمل التحويل السابق."));
            return;
        }
        final String own = AlkuGramTonCells.rawAddress(wallet.getAddress());
        final String jettonWallet = AlkuGramTonCells.rawAddress(jetton.walletAddress);
        final String recipient = AlkuGramTonCells.rawAddress(to);
        final GramWallet.PreparedMessage message;
        try {
            if (own == null || jettonWallet == null || recipient == null) throw new IllegalArgumentException("invalid address");
            final byte[] body = AlkuGramTonCells.jettonTransferBody(amount, recipient, own, comment, System.currentTimeMillis());
            // A jetton wallet is a contract: bounceable, so a failed transfer returns the Gram.
            message = new GramWallet.PreparedMessage(AlkuGramTonCells.friendlyAddress(jettonWallet, true),
                TRANSFER_ATTACHED_NANOGRAMS, body, null, GramWallet.PreparedMessage.MODE_DEFAULT);
        } catch (Exception e) {
            FileLog.e(e);
            showError(fragment, alkuL("Не удалось подготовить перевод.", "Could not prepare the transfer.", "无法准备转账。", "تعذر تجهيز التحويل."));
            return;
        }
        final Context context = fragment.getParentActivity();
        if (context == null) return;
        final AlertDialog progress = new AlertDialog(context, AlertDialog.ALERT_TYPE_SPINNER);
        progress.setCanCancel(false);
        progress.show();
        wallet.emulatePreparedMessage(message, (transaction, error) -> {
            progress.dismiss();
            // The emulation runs the whole trace, the jetton wallets included: a transfer that would fail there (a
            // wrong jetton wallet, not enough tokens) is not offered.
            if (transaction == null || transaction.traceIncomplete || !transaction.traceSucceeded) {
                FileLog.d("[alkugram-jettons] emulation failed: " + error);
                showError(fragment, alkuL("Проверка перевода не прошла, он не отправлен.", "The transfer did not pass its simulation and was not sent.", "转账未通过模拟，未发送。", "لم يجتز التحويل المحاكاة ولم يُرسل.")
                    + (TextUtils.isEmpty(error) ? "" : "\n\n" + error));
                return;
            }
            final long fee = Math.max(0, transaction.fee);
            final long needed = TRANSFER_ATTACHED_NANOGRAMS + fee;
            if (wallet.getBalance() < needed) {
                showError(fragment, alkuL("Недостаточно GRAM на комиссию: нужно ", "Not enough GRAM for the fees: it needs ", "GRAM 不足以支付手续费：需要 ", "لا يكفي GRAM للرسوم: يلزم ")
                    + GramWallet.formatGramsWithUnit(needed));
                return;
            }
            confirm(fragment, currentAccount, jetton, to, amount, message, needed);
        });
    }

    private static void confirm(BaseFragment fragment, int currentAccount, Jetton jetton, String to, BigInteger amount, GramWallet.PreparedMessage message, long needed) {
        final Context context = fragment.getParentActivity();
        if (context == null) return;
        final String amountText = AlkuGramTonCells.formatTokenUnits(amount, jetton.decimals) + " " + jetton.symbol;
        final String gram = GramWallet.formatGramsWithUnit(needed).toString();
        final String shortTo = AlkuGramTonCells.shortAddress(to);
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        builder.setTitle(alkuL("Подтвердите перевод", "Confirm Transfer", "确认转账", "تأكيد التحويل"));
        builder.setMessage(alkuL(
            "Отправить " + amountText + " на " + shortTo + "?\n\nСписание с баланса до " + gram + " на комиссию, неизрасходованное вернётся.",
            "Send " + amountText + " to " + shortTo + "?\n\nUp to " + gram + " is taken for fees; what is not used comes back.",
            "向 " + shortTo + " 发送 " + amountText + "？\n\n将从余额扣除最多 " + gram + " 作为手续费，未使用的部分会退回。",
            "إرسال " + amountText + " إلى " + shortTo + "؟\n\nيُخصم من الرصيد ما يصل إلى " + gram + " كرسوم، ويعود ما لم يُستخدم."));
        builder.setPositiveButton(alkuL("Отправить", "Send", "发送", "إرسال"), (d, w) -> submit(fragment, currentAccount, jetton, message, amountText));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
    }

    private static void submit(BaseFragment fragment, int currentAccount, Jetton jetton, GramWallet.PreparedMessage message, String amountText) {
        final GramWallet wallet = GramWallet.getInstance(currentAccount);
        final String owner = wallet.getAddress();
        final boolean[] told = {false};
        wallet.sendPreparedMessage(message, error -> {
            if (error != null && !GramWallet.isCancelled(error)) {
                showError(fragment, alkuL("Перевод не отправлен: ", "The transfer was not sent: ", "转账未发送：", "لم يُرسل التحويل: ") + error);
            }
        }, success -> {
            if (!success) {
                showError(fragment, message.handedToServer
                    ? alkuL("Перевод " + amountText + " мог не пройти: проверьте историю кошелька, прежде чем отправлять снова.", "The " + amountText + " transfer may have failed: check the wallet's history before sending again.", amountText + " 转账可能失败：再次发送前请先查看钱包记录。", "ربما فشل تحويل " + amountText + ": تحقق من سجل المحفظة قبل الإرسال مجددًا.")
                    : alkuL("Перевод не отправлен.", "The transfer was not sent.", "转账未发送。", "لم يُرسل التحويل."));
            }
            AndroidUtilities.runOnUIThread(() -> NotifyReload.run(currentAccount, owner), 3000);
        }, () -> {
            if (told[0]) return;
            told[0] = true;
            showInfo(fragment, alkuL(amountText + " отправлено", amountText + " sent", "已发送 " + amountText, "تم إرسال " + amountText));
            AndroidUtilities.runOnUIThread(() -> NotifyReload.run(currentAccount, owner), 8000);
        });
    }

    /** Forces the next balances load, then lets the wallet screen refresh. */
    private static final class NotifyReload {
        static void run(int currentAccount, String address) {
            synchronized (cache) {
                loadedAt.remove(address);
            }
            org.telegram.messenger.NotificationCenter.getInstance(currentAccount).postNotificationName(org.telegram.messenger.NotificationCenter.walletUpdate);
        }
    }

    private static void showError(BaseFragment fragment, String text) {
        final Context context = fragment.getParentActivity();
        if (context == null || fragment.isFinished) {
            BulletinFactory.showError(text);
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        builder.setMessage(text);
        builder.setPositiveButton(LocaleController.getString(R.string.OK), null);
        fragment.showDialog(builder.create());
    }

    private static void showInfo(BaseFragment fragment, String text) {
        if (fragment.getParentActivity() == null || fragment.isFinished) return;
        BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, text).show();
    }

    private static EditTextBoldCursor field(Context context, Theme.ResourcesProvider resourcesProvider, String hint) {
        final EditTextBoldCursor field = new EditTextBoldCursor(context);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        field.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText, resourcesProvider));
        field.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
        field.setCursorSize(dp(20));
        field.setCursorWidth(1.5f);
        field.setLineColors(Theme.getColor(Theme.key_windowBackgroundWhiteInputField, resourcesProvider), Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, resourcesProvider), Theme.getColor(Theme.key_text_RedRegular, resourcesProvider));
        field.setBackground(null);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setGravity(Gravity.CENTER_VERTICAL);
        return field;
    }

    // endregion
}
