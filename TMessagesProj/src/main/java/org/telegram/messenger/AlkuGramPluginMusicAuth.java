/*
 * AlkuGram for Android — a plugin's login page for its music service (alkugram_player.open_auth / AlkuGram.player.
 * openAuth), as on iOS. iOS uses ASWebAuthenticationSession for an app scheme and a web view for an https callback
 * address; Android has one in-app web view for both: the user signs in on the service's own page, and the first
 * navigation to "scheme:..." (or to an address starting with the https callback) ends it and goes to the plugin.
 */

package org.telegram.messenger;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.LaunchActivity;

import java.util.ArrayList;
import java.util.HashMap;

final class AlkuGramPluginMusicAuth {

    private AlkuGramPluginMusicAuth() {
    }

    private static final HashMap<String, ArrayList<Dialog>> sessions = new HashMap<>();

    /** Main thread. {@code done} gets {"url": callback URL} or {"error": "cancelled" | ...}. */
    @SuppressLint("SetJavaScriptEnabled")
    static void open(String owner, String url, String callback, boolean ephemeral, Utilities.Callback<JSONObject> done) {
        if (LaunchActivity.instance == null) {
            done.run(result(null, "no window"));
            return;
        }
        final boolean[] finished = {false};
        final Dialog dialog = new Dialog(LaunchActivity.instance, android.R.style.Theme_DeviceDefault_NoActionBar);
        final Runnable[] remove = new Runnable[1];
        final Utilities.Callback2<String, String> finish = (callbackUrl, error) -> {
            if (finished[0]) {
                return;
            }
            finished[0] = true;
            remove[0].run();
            try {
                dialog.dismiss();
            } catch (Exception ignore) {
            }
            done.run(result(callbackUrl, error));
        };
        remove[0] = () -> {
            final ArrayList<Dialog> list = sessions.get(owner);
            if (list != null) {
                list.remove(dialog);
            }
        };

        final LinearLayout layout = new LinearLayout(LaunchActivity.instance);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));

        final FrameLayout header = new FrameLayout(LaunchActivity.instance);
        final TextView title = new TextView(LaunchActivity.instance);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        title.setSingleLine(true);
        title.setText(AlkuGramLang.alkuL("Вход", "Log In", "登录", "تسجيل الدخول"));
        header.addView(title, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));
        final TextView cancel = new TextView(LaunchActivity.instance);
        cancel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        cancel.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText));
        cancel.setText(AlkuGramLang.alkuL("Отмена", "Cancel", "取消", "إلغاء"));
        cancel.setPadding(AndroidUtilities.dp(16), 0, AndroidUtilities.dp(16), 0);
        cancel.setGravity(Gravity.CENTER_VERTICAL);
        cancel.setOnClickListener(v -> finish.run(null, "cancelled"));
        header.addView(cancel, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.LEFT));
        layout.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52));

        final WebView webView = new WebView(LaunchActivity.instance);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        if (ephemeral) {
            // No cached pages from earlier logins (cookies are shared by every web view on Android).
            webView.getSettings().setCacheMode(android.webkit.WebSettings.LOAD_NO_CACHE);
        }
        webView.setWebViewClient(new WebViewClient() {
            private boolean check(String address) {
                if (address == null || callback == null) {
                    return false;
                }
                final String lower = address.toLowerCase();
                final String target = callback.toLowerCase();
                final boolean matches = target.contains("://") ? lower.startsWith(target) : lower.startsWith(target + ":");
                if (matches) {
                    AndroidUtilities.runOnUIThread(() -> finish.run(address, null));
                }
                return matches;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return check(request.getUrl().toString()) || !AlkuGramPluginMusic.isHttp(request.getUrl().toString());
            }

            @Override
            public void onPageStarted(WebView view, String address, Bitmap favicon) {
                if (check(address)) {
                    view.stopLoading();
                    return;
                }
                super.onPageStarted(view, address, favicon);
            }

            @Override
            public void onPageFinished(WebView view, String address) {
                super.onPageFinished(view, address);
                if (view.getTitle() != null && !view.getTitle().isEmpty() && !AlkuGramPluginMusic.isHttp(view.getTitle())) {
                    title.setText(view.getTitle());
                }
            }
        });
        layout.addView(webView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));

        dialog.setContentView(layout);
        final Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        dialog.setOnDismissListener(d -> {
            try {
                webView.destroy();
            } catch (Exception ignore) {
            }
            finish.run(null, "cancelled");
        });
        ArrayList<Dialog> list = sessions.get(owner);
        if (list == null) {
            sessions.put(owner, list = new ArrayList<>());
        }
        list.add(dialog);
        try {
            dialog.show();
            webView.loadUrl(url);
        } catch (Exception e) {
            FileLog.e(e);
            finish.run(null, "failed to start");
        }
    }

    /** The plugin is gone: its login pages close (their callbacks get "cancelled", which nobody hears any more). */
    static void cancelAll(String owner) {
        final ArrayList<Dialog> list = sessions.remove(owner);
        if (list == null) {
            return;
        }
        for (Dialog dialog : list) {
            try {
                dialog.dismiss();
            } catch (Exception ignore) {
            }
        }
    }

    private static JSONObject result(String url, String error) {
        final JSONObject object = new JSONObject();
        try {
            if (url != null) {
                object.put("url", url);
            } else {
                object.put("error", error == null ? "failed" : error);
            }
        } catch (Exception ignore) {
        }
        return object;
    }
}
