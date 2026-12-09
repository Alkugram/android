package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.Uri;
import android.util.TypedValue;
import android.view.Gravity;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * An HTML widget of a message (messageMediaWidget): the payload is gzip or zlib compressed HTML, shown in a WebView
 * sandbox: no JavaScript bridge to the app, no file / content / DOM storage access, every network request (scripts,
 * images, iframes, fetch) is blocked so the widget cannot load remote code, track the viewer or send cookies of other
 * WebViews; top-level links open in the browser only after a confirmation. The WebView is destroyed on dismiss.
 *
 * AlkuGram 13.2 beta port: the payload format follows the official 13.2 beta APK (72549), ui.Components.fb1.
 * The widget is shown live inside the message bubble (ChatMessageCell) and can be opened full size in this sheet.
 * Replace with the official 13.2 source once it is published.
 */
public class WidgetSheet {

    public static String decodePayload(byte[] payload) {
        if (payload == null || payload.length == 0) return null;
        final boolean gzip = payload.length >= 2 && (payload[0] & 0xff) == 0x1f && (payload[1] & 0xff) == 0x8b;
        try (InputStream in = gzip ? new GZIPInputStream(new ByteArrayInputStream(payload)) : new InflaterInputStream(new ByteArrayInputStream(payload));
             ByteArrayOutputStream out = new ByteArrayOutputStream(payload.length * 4)) {
            final byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    /**
     * The widget WebView sandbox shared by the sheet and the message bubble (ChatMessageCell): JavaScript on, no bridge,
     * no file / content / storage access, its own document loads, every other request is blocked, links ask first.
     */
    @SuppressLint("SetJavaScriptEnabled")
    public static WebView createSandboxWebView(Context context, BaseFragment fragment) {
        final WebView webView = new WebView(context);
        final WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setDomStorageEnabled(false);
        settings.setGeolocationEnabled(false);
        settings.setDatabaseEnabled(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setSaveFormData(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        // the chat list draws cells with its own offsets and blur passes, so the WebView's own visible-rect
        // guess is unreliable there: rasterize the whole (small) widget viewport instead of only "visible" tiles
        settings.setOffscreenPreRaster(true);
        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false);
        webView.setBackgroundColor(0);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setOverScrollMode(android.view.View.OVER_SCROLL_NEVER);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (fragment != null) {
                    confirmLink(fragment, request.getUrl());
                }
                return true;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                // the widget is self-contained HTML: let its own document load, block everything from the network
                final String scheme = request.getUrl() != null ? request.getUrl().getScheme() : null;
                if (request.isForMainFrame() || "data".equals(scheme) || "about".equals(scheme) || "blob".equals(scheme)) {
                    return null;
                }
                return new WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", null, new ByteArrayInputStream(new byte[0]));
            }
        });
        return webView;
    }

    @SuppressLint("SetJavaScriptEnabled")
    public static void show(BaseFragment fragment, TLRPC.TL_messageMediaWidget widget) {
        final Context context = fragment.getParentActivity();
        if (context == null) return;
        final String html = decodePayload(widget.payload);
        final BottomSheet.Builder builder = new BottomSheet.Builder(context, false, fragment.getResourceProvider());
        final LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);

        final TextView title = new TextView(context);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, fragment.getResourceProvider()));
        title.setText(getString(R.string.AttachWidget));
        layout.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22, 16, 22, 10));

        if (html == null) {
            final TextView error = new TextView(context);
            error.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            error.setGravity(Gravity.CENTER);
            error.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, fragment.getResourceProvider()));
            error.setText(getString(R.string.WidgetLoadFailed));
            layout.addView(error, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 120));
        } else {
            final WebView webView = createSandboxWebView(context, fragment);
            final int width = AndroidUtilities.displaySize.x;
            final float ratio = widget.width > 0 && widget.height > 0 ? widget.height / (float) widget.width : 0.75f;
            final int height = Math.min((int) (width * ratio), (int) (AndroidUtilities.displaySize.y * 0.7f));
            final FrameLayout frame = new FrameLayout(context);
            frame.addView(webView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            layout.addView(frame, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(dp(120), height)));
            webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
        }
        builder.setCustomView(layout);
        final BottomSheet sheet = builder.create();
        sheet.setOnDismissListener(d -> {
            for (int i = 0; i < layout.getChildCount(); i++) {
                if (layout.getChildAt(i) instanceof FrameLayout) {
                    final FrameLayout frame = (FrameLayout) layout.getChildAt(i);
                    if (frame.getChildCount() > 0 && frame.getChildAt(0) instanceof WebView) {
                        final WebView webView = (WebView) frame.getChildAt(0);
                        frame.removeView(webView);
                        webView.stopLoading();
                        webView.destroy();
                    }
                }
            }
        });
        fragment.showDialog(sheet);
    }

    private static void confirmLink(BaseFragment fragment, Uri uri) {
        if (uri == null || fragment.getParentActivity() == null) return;
        final String url = uri.toString();
        new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider())
            .setTitle(getString(R.string.WidgetOpenLinkTitle))
            .setMessage(LocaleController.formatString(R.string.WidgetOpenLinkText, url))
            .setPositiveButton(getString(R.string.Open), (d, w) -> Browser.openUrl(fragment.getParentActivity(), url))
            .setNegativeButton(getString(R.string.Cancel), null)
            .show();
    }
}
