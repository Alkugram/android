package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AlkuGramPurchaseRate;
import org.telegram.messenger.AlkuGramTonOwnership;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BillingController;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.tl.TL_fragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ColoredImageSpan;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ShareAlert;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

import java.text.DecimalFormat;
import java.util.Date;
import java.util.Locale;

import static org.telegram.messenger.AlkuGramLang.alkuL;

/**
 * AlkuGram (iOS 324, UsernameCardContentComponent): the card of a collectible username. A header colored by the name,
 * the purchase (date, TON and the dollars at that day's rate) in a table, and a button that copies the link; Copy,
 * Share and Fragment are in the "…" menu.
 */
public final class AlkuGramUsernameCardSheet {

    private AlkuGramUsernameCardSheet() {
    }

    /**
     * The card colors (gift backdrops), picked like iOS does: Java's String.hashCode of the lowercased name modulo the
     * 19 palettes, so both apps give a name the same colors. Columns: center, edge, pattern, text.
     */
    private static final int[][] PALETTES = {
        {0xc2af64, 0x887e45, 0x594c04, 0xf5ebbc}, // Light Olive
        {0xdab345, 0xb1802a, 0x7a3100, 0xffedc7}, // Amber
        {0x95b457, 0x3d9755, 0x046b06, 0xc2efbe}, // Malachite
        {0x78c585, 0x42a171, 0x006532, 0xb9f9d9}, // Emerald
        {0x5abea6, 0x3d95ba, 0x02648d, 0xb6efff}, // Pacific Cyan
        {0x6c9edd, 0x5c6ec9, 0x1239a2, 0xd3e1ff}, // Navy Blue
        {0xa980f3, 0x5b62d8, 0x3722ab, 0xd8d8ff}, // Electric Indigo
        {0xca70c6, 0x9662d4, 0x620fb4, 0xebceff}, // Electric Purple
        {0xe36692, 0xc9497c, 0x750230, 0xffd6e6}, // Mexican Pink
        {0xf05f4f, 0xc43949, 0x690009, 0xffb7a6}, // Fire Engine
        {0xa35e66, 0x6d414a, 0x340307, 0xe7bcc0}, // Burgundy
        {0xda896b, 0xc4654f, 0x891200, 0xffd9d2}, // Coral Red
        {0x97a2ac, 0x63727c, 0x334552, 0xdfe4e8}, // Steel Grey
        {0x6ba97c, 0x3e7970, 0x0b4833, 0xd8f5e5}, // Pine Green
        {0xa46e58, 0x74443b, 0x3e0a02, 0xe4b6ac}, // Chocolate
        {0x363738, 0x0e0f0f, 0x6c6868, 0x8c8f91}, // Black
        {0x537991, 0x416479, 0x031b29, 0xc2dcee}, // Indigo Dye
        {0x7596f9, 0x6862e4, 0x2828bc, 0xcfddff}, // Neon Blue
        {0x9d74c1, 0x794da0, 0x3e0a6b, 0xe0bdfe}  // Grape
    };

    static int[] palette(String username) {
        final int n = PALETTES.length;
        final int hash = username.toLowerCase(Locale.ROOT).hashCode();
        return PALETTES[((hash % n) + n) % n];
    }

    public static void open(Context context, String username, TL_fragment.TL_collectibleInfo info, Theme.ResourcesProvider resourcesProvider) {
        if (context == null || username == null || info == null) {
            return;
        }
        final BottomSheet sheet = new BottomSheet(context, false, resourcesProvider);
        sheet.fixNavigationBarKey(Theme.key_dialogBackground);
        sheet.setApplyTopPadding(false);

        final int[] palette = palette(username);
        final int textColor = Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider);
        final int secondaryColor = Theme.getColor(Theme.key_dialogTextGray2, resourcesProvider);
        final String link = "https://" + MessagesController.getInstance(UserConfig.selectedAccount).linkPrefix + "/" + username;

        final LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);

        // Header with the close and "…" buttons on top of it.
        final FrameLayout headerFrame = new FrameLayout(context);
        final HeaderView header = new HeaderView(context, username, alkuL("Коллекционный юзернейм", "Collectible username", "收藏用户名", "اسم مستخدم قابل للجمع"), palette);
        headerFrame.addView(header, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 208));
        headerFrame.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                final int r = dp(14);
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight() + r, r);
            }
        });
        headerFrame.setClipToOutline(true);
        final int barColor = androidx.core.graphics.ColorUtils.blendARGB(0xFF000000 | palette[0], Color.WHITE, 0.2f);
        final ImageView closeButton = barButton(context, R.drawable.ic_close_white, barColor);
        closeButton.setContentDescription(getString(R.string.Close));
        closeButton.setOnClickListener(v -> sheet.dismiss());
        headerFrame.addView(closeButton, LayoutHelper.createFrame(40, 40, Gravity.LEFT | Gravity.TOP, 14, 14, 0, 0));
        final ImageView moreButton = barButton(context, R.drawable.ic_ab_other, barColor);
        moreButton.setContentDescription(getString(R.string.AccDescrMoreOptions));
        headerFrame.addView(moreButton, LayoutHelper.createFrame(40, 40, Gravity.RIGHT | Gravity.TOP, 0, 14, 14, 0));
        layout.addView(headerFrame, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 208));

        moreButton.setOnClickListener(v -> {
            final ItemOptions o = ItemOptions.makeOptions(sheet.getContainer(), resourcesProvider, moreButton);
            o.add(R.drawable.msg_copy, getString(R.string.ProfileCopyUsername), () -> {
                AndroidUtilities.addToClipboard("@" + username);
                BulletinFactory.of(sheet.getContainer(), resourcesProvider).createCopyBulletin(getString(R.string.UsernameCopied)).show();
            });
            o.add(R.drawable.msg_share, getString(R.string.ShareLink), () -> {
                new ShareAlert(context, null, link, false, link, false, resourcesProvider).show();
            });
            o.add(R.drawable.msg_openin, alkuL("Открыть на Fragment", "Open on Fragment", "在 Fragment 上打开", "فتح في Fragment"), () -> {
                Browser.openUrl(context, info.url);
                sheet.dismiss();
            });
            o.setGravity(Gravity.RIGHT);
            o.show();
        });

        // The purchase.
        final LinearLayout table = new LinearLayout(context);
        table.setOrientation(LinearLayout.VERTICAL);
        final GradientDrawable border = new GradientDrawable();
        border.setCornerRadius(dp(10));
        border.setStroke(Math.max(1, dp(0.66f)), Theme.multAlpha(textColor, 0.15f));
        table.setBackground(border);
        table.setClipToOutline(true);
        table.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(10));
            }
        });
        final String date = LocaleController.getInstance().getFormatterBoostExpired().format(new Date(info.purchase_date * 1000L));
        final TextView dateValue = valueView(context, textColor);
        dateValue.setText(date);
        addRow(context, table, alkuL("Дата покупки", "Purchased", "购买日期", "تاريخ الشراء"), dateValue, textColor, false);
        final TextView priceValue = valueView(context, textColor);
        addRow(context, table, alkuL("Куплен за", "Bought for", "购买价格", "سعر الشراء"), priceValue, textColor, true);
        final TextView rateValue = valueView(context, textColor);
        final View rateRow = addRow(context, table, alkuL("Курс тогда", "Rate then", "当时汇率", "السعر حينها"), rateValue, textColor, true);
        layout.addView(table, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16, 18, 16, 18));

        // Telegram's own dollar figure is at today's rate, so it only stands in where there is no history.
        final Runnable[] fill = new Runnable[1];
        final Double[] rate = new Double[1];
        final boolean[] unavailable = {!AlkuGramPurchaseRate.supports(info.crypto_currency)};
        fill[0] = () -> {
            final SpannableStringBuilder price = new SpannableStringBuilder();
            final SpannableString ton = new SpannableString("T");
            final ColoredImageSpan span = new ColoredImageSpan(R.drawable.mini_gram_16);
            span.recolorDrawable = false;
            span.setWidth(dp(14));
            ton.setSpan(span, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            price.append(ton).append(' ').append(tonAmountText(info.crypto_amount));
            String dollars = null;
            if (rate[0] != null) {
                dollars = BillingController.getInstance().formatCurrency(AlkuGramPurchaseRate.cents(rate[0], info.crypto_amount), "USD");
            } else if (unavailable[0] && !TextUtils.isEmpty(info.currency)) {
                try {
                    dollars = BillingController.getInstance().formatCurrency(info.amount, info.currency);
                } catch (Exception ignore) {
                }
            }
            if (!TextUtils.isEmpty(dollars)) {
                final int start = price.length();
                price.append(" ≈").append(dollars);
                price.setSpan(new ForegroundColorSpan(secondaryColor), start, price.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            priceValue.setText(price);
            if (rate[0] != null) {
                rateValue.setText(AlkuGramPurchaseRate.rateText(rate[0]));
                rateRow.setVisibility(View.VISIBLE);
            } else if (unavailable[0]) {
                rateRow.setVisibility(View.GONE);
            } else {
                rateValue.setText("…");
                rateRow.setVisibility(View.VISIBLE);
            }
        };
        if (!unavailable[0]) {
            rate[0] = AlkuGramPurchaseRate.cached(info.purchase_date);
            if (rate[0] == null) {
                AlkuGramPurchaseRate.load(info.purchase_date, r -> {
                    rate[0] = r;
                    unavailable[0] = r == null;
                    fill[0].run();
                });
            }
        }
        fill[0].run();

        // Who really holds it, as worked out in the profile (own wallet, rental, or unknown).
        final String note = AlkuGramTonOwnership.getNote("username:" + username);
        if (note != null) {
            final TextView noteView = new TextView(context);
            noteView.setGravity(Gravity.CENTER);
            noteView.setTypeface(AndroidUtilities.bold());
            noteView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            noteView.setTextColor(Theme.getColor(AlkuGramTonOwnership.noteColorKey(note), resourcesProvider));
            noteView.setText(note);
            layout.addView(noteView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 0, 24, 18));
        }

        final ButtonWithCounterView copyButton = new ButtonWithCounterView(context, resourcesProvider).setRound();
        copyButton.setText(getString(R.string.FragmentUsernameCopy), false);
        copyButton.setOnClickListener(v -> {
            AndroidUtilities.addToClipboard(link);
            BulletinFactory.global().createCopyLinkBulletin().show();
            sheet.dismiss();
        });
        layout.addView(copyButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16, 0, 16, 8));

        sheet.setCustomView(layout);
        sheet.show();
    }

    private static ImageView barButton(Context context, int icon, int color) {
        final ImageView view = new ImageView(context);
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setImageResource(icon);
        view.setColorFilter(Color.WHITE);
        final GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Theme.multAlpha(color, 0.85f));
        view.setBackground(bg);
        return view;
    }

    private static TextView valueView(Context context, int color) {
        final TextView view = new TextView(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private static View addRow(Context context, LinearLayout table, String title, TextView value, int textColor, boolean divider) {
        final LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        if (divider) {
            final View line = new View(context);
            line.setBackgroundColor(Theme.multAlpha(textColor, 0.15f));
            table.addView(line, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1));
        }
        final TextView titleView = new TextView(context);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setTextColor(textColor);
        titleView.setGravity(Gravity.CENTER_VERTICAL);
        titleView.setPadding(dp(12), dp(10), dp(12), dp(10));
        titleView.setBackgroundColor(Theme.multAlpha(textColor, 0.04f));
        titleView.setText(title);
        row.addView(titleView, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 0.4f));
        final View between = new View(context);
        between.setBackgroundColor(Theme.multAlpha(textColor, 0.15f));
        row.addView(between, LayoutHelper.createLinear(1, LayoutHelper.MATCH_PARENT));
        value.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.addView(value, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 0.6f));
        table.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        return divider ? new RowGroup(row, table.getChildAt(table.getChildCount() - 2)) : row;
    }

    /** A row with its divider, shown or hidden together. */
    private static final class RowGroup extends View {
        private final View row;
        private final View divider;

        RowGroup(View row, View divider) {
            super(row.getContext());
            this.row = row;
            this.divider = divider;
        }

        @Override
        public void setVisibility(int visibility) {
            row.setVisibility(visibility);
            divider.setVisibility(visibility);
        }
    }

    /** "1,234.5" TON from nanotons: two decimals at most, four under one. */
    private static String tonAmountText(long nano) {
        final double value = nano / 1_000_000_000.0;
        final DecimalFormat format = new DecimalFormat(value < 1.0 ? "#,##0.####" : "#,##0.##");
        return format.format(value);
    }

    /** The colored top of the card: a radial gradient, scattered symbols, twinkling sparkles and the name. */
    private static final class HeaderView extends View {
        private static final int CROWN = 0, STAR = 1, PLANE = 2, DIAMOND = 3;
        // symbol, x, y (fractions of the header from its middle), size (dp), angle
        private static final float[][] SYMBOLS = {
            {DIAMOND, 0.0f, -0.34f, 17, 0}, {CROWN, -0.18f, -0.25f, 17, -8}, {PLANE, 0.18f, -0.24f, 16, 10},
            {PLANE, -0.40f, -0.14f, 14, -12}, {STAR, 0.42f, -0.12f, 15, 12}, {STAR, -0.30f, -0.06f, 15, -10},
            {CROWN, 0.32f, -0.02f, 16, 10}, {PLANE, -0.33f, 0.14f, 15, -8}, {DIAMOND, 0.34f, 0.17f, 15, 6},
            {DIAMOND, -0.42f, 0.28f, 12, -6}, {STAR, 0.44f, 0.32f, 13, -8}, {STAR, -0.25f, 0.36f, 15, 8},
            {CROWN, 0.25f, 0.38f, 15, 8}, {PLANE, 0.0f, 0.42f, 14, 0}
        };
        private static final float[][] SPARKLES = {
            {-0.08f, -0.40f, 6}, {0.08f, -0.41f, 6}, {-0.25f, -0.36f, 5}, {0.27f, -0.33f, 5},
            {-0.08f, -0.14f, 5}, {0.10f, -0.13f, 5}, {-0.21f, 0.24f, 6}, {0.22f, 0.27f, 6},
            {-0.36f, 0.05f, 5}, {0.38f, 0.08f, 5}, {-0.12f, 0.34f, 5}, {0.12f, 0.33f, 5}
        };

        private final String title;
        private final String subtitle;
        private final int[] palette;
        private final Paint gradientPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint symbolPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sparklePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint subtitlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private long attachTime;

        HeaderView(Context context, String username, String subtitle, int[] palette) {
            super(context);
            this.title = "@" + username;
            this.subtitle = subtitle;
            this.palette = palette;
            symbolPaint.setColor(0xFF000000 | palette[2]);
            symbolPaint.setAlpha((int) (255 * 0.32f));
            sparklePaint.setColor(Color.WHITE);
            titlePaint.setColor(Color.WHITE);
            titlePaint.setTypeface(AndroidUtilities.bold());
            titlePaint.setTextAlign(Paint.Align.CENTER);
            subtitlePaint.setColor(0xFF000000 | palette[3]);
            subtitlePaint.setTextSize(dp(15));
            subtitlePaint.setTextAlign(Paint.Align.CENTER);
            setContentDescription(title + ", " + subtitle);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            attachTime = SystemClock.elapsedRealtime();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            // A circle rather than an ellipse: it reaches the edge color at the side edges.
            gradientPaint.setShader(new RadialGradient(w / 2f, h / 2f, Math.max(1, w / 2f), 0xFF000000 | palette[0], 0xFF000000 | palette[1], Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final int w = getWidth(), h = getHeight();
            canvas.drawRect(0, 0, w, h, gradientPaint);
            final long now = SystemClock.elapsedRealtime();
            final float cx = w / 2f, cy = h / 2f;

            // The symbols fly out from behind the name.
            final float t = Math.min(1f, (now - attachTime) / 700f);
            for (int i = 0; i < SYMBOLS.length; i++) {
                final float[] s = SYMBOLS[i];
                final float delay = 0.1f + (i % 4) * 0.03f;
                final float p = CubicBezierInterpolator.EASE_OUT_BACK.getInterpolation(Math.max(0f, Math.min(1f, (t - delay / 0.7f) / (1f - delay / 0.7f))));
                final float x = w * (0.5f + s[1]), y = h * (0.5f + s[2]);
                final float px = cx + (x - cx) * (0.4f + 0.6f * p), py = cy + (y - cy) * (0.4f + 0.6f * p);
                symbolPaint.setAlpha((int) (255 * 0.32f * Math.min(1f, p * 3f)));
                canvas.save();
                canvas.translate(px, py);
                canvas.rotate(s[4]);
                final float scale = 0.2f + 0.8f * Math.min(1f, p);
                canvas.scale(scale, scale);
                drawSymbol(canvas, (int) s[0], dp(s[3]));
                canvas.restore();
            }
            for (int i = 0; i < SPARKLES.length; i++) {
                final float[] s = SPARKLES[i];
                drawSparkle(canvas, w * (0.5f + s[0]), h * (0.5f + s[1]), dp(s[2]), 0.4f * twinkle(i, now));
            }

            // The name, scaled down to fit, with the subtitle under it.
            float textSize = dp(40);
            titlePaint.setTextSize(textSize);
            final float maxWidth = w - dp(80);
            final float width = titlePaint.measureText(title);
            if (width > maxWidth && width > 0) {
                textSize = Math.max(textSize * 0.4f, textSize * maxWidth / width);
                titlePaint.setTextSize(textSize);
            }
            final float titleWidth = Math.min(maxWidth, titlePaint.measureText(title));
            final float titleTop = (float) Math.floor(cy) - dp(28);
            final float titleMid = titleTop + dp(24);
            final Paint.FontMetrics fm = titlePaint.getFontMetrics();
            canvas.drawText(title, cx, titleMid - (fm.ascent + fm.descent) / 2f, titlePaint);
            final Paint.FontMetrics sfm = subtitlePaint.getFontMetrics();
            canvas.drawText(subtitle, cx, titleTop + dp(48) + dp(1) + dp(10) - (sfm.ascent + sfm.descent) / 2f, subtitlePaint);
            final float l = cx - titleWidth / 2f, r = cx + titleWidth / 2f;
            drawSparkle(canvas, l - dp(11), titleMid - dp(7), dp(6), twinkle(12, now));
            drawSparkle(canvas, l - dp(13), titleMid + dp(11), dp(5), twinkle(13, now));
            drawSparkle(canvas, r + dp(12), titleMid - dp(11), dp(4), twinkle(14, now));
            drawSparkle(canvas, r + dp(10), titleMid + dp(7), dp(5), twinkle(15, now));

            if (isAttachedToWindow()) {
                postInvalidateOnAnimation();
            }
        }

        /** Opacity factor of sparkle i: each fades to 15% and back at its own pace. */
        private static float twinkle(int i, long now) {
            final double period = 0.9 + (i % 5) * 0.25;
            final double phase = ((now / 1000.0) + ((i * 7) % 11) * 0.3) / period;
            final double tri = Math.abs((phase % 2.0) - 1.0); // 1 → 0 → 1
            final double eased = 0.5 - 0.5 * Math.cos(tri * Math.PI);
            return (float) (0.15 + 0.85 * eased);
        }

        private void drawSparkle(Canvas canvas, float x, float y, float size, float alpha) {
            final float h = size / 2f;
            path.reset();
            path.moveTo(x, y - h);
            path.quadTo(x, y, x + h, y);
            path.quadTo(x, y, x, y + h);
            path.quadTo(x, y, x - h, y);
            path.quadTo(x, y, x, y - h);
            path.close();
            sparklePaint.setAlpha((int) (255 * Math.max(0f, Math.min(1f, alpha))));
            canvas.drawPath(path, sparklePaint);
        }

        /** The symbol centered at 0,0, size wide. */
        private void drawSymbol(Canvas canvas, int symbol, float size) {
            final float h = size / 2f;
            path.reset();
            switch (symbol) {
                case STAR: {
                    for (int k = 0; k < 10; k++) {
                        final double a = -Math.PI / 2 + k * Math.PI / 5;
                        final float rr = k % 2 == 0 ? h : h * 0.45f;
                        final float px = (float) (Math.cos(a) * rr), py = (float) (Math.sin(a) * rr);
                        if (k == 0) path.moveTo(px, py); else path.lineTo(px, py);
                    }
                    path.close();
                    break;
                }
                case CROWN: {
                    path.moveTo(-h, -h * 0.45f);
                    path.lineTo(-h * 0.5f, h * 0.05f);
                    path.lineTo(0, -h * 0.7f);
                    path.lineTo(h * 0.5f, h * 0.05f);
                    path.lineTo(h, -h * 0.45f);
                    path.lineTo(h * 0.8f, h * 0.55f);
                    path.lineTo(-h * 0.8f, h * 0.55f);
                    path.close();
                    path.addRect(-h * 0.8f, h * 0.65f, h * 0.8f, h * 0.85f, Path.Direction.CW);
                    break;
                }
                case PLANE: {
                    // A paper plane pointing up-right.
                    path.moveTo(h, -h);
                    path.lineTo(-h, -h * 0.05f);
                    path.lineTo(-h * 0.2f, h * 0.2f);
                    path.lineTo(0, h);
                    path.close();
                    break;
                }
                default: {
                    // TON's diamond: a rounded inverted triangle split down the middle.
                    path.moveTo(-h, -h * 0.7f);
                    path.lineTo(h, -h * 0.7f);
                    path.lineTo(0, h * 0.9f);
                    path.close();
                    canvas.drawPath(path, symbolPaint);
                    final float stroke = symbolPaint.getStrokeWidth();
                    final Paint.Style style = symbolPaint.getStyle();
                    final int alpha = symbolPaint.getAlpha();
                    symbolPaint.setStyle(Paint.Style.STROKE);
                    symbolPaint.setStrokeWidth(Math.max(1, size * 0.08f));
                    symbolPaint.setColor(0xFF000000 | palette[0]);
                    symbolPaint.setAlpha(alpha);
                    canvas.drawLine(0, -h * 0.7f, 0, h * 0.8f, symbolPaint);
                    symbolPaint.setStyle(style);
                    symbolPaint.setStrokeWidth(stroke);
                    symbolPaint.setColor(0xFF000000 | palette[2]);
                    symbolPaint.setAlpha(alpha);
                    return;
                }
            }
            canvas.drawPath(path, symbolPaint);
        }
    }
}
