package org.alkugram.loom.demo;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

import org.alkugram.loom.LoomFrame;
import org.alkugram.loom.LoomHost;
import org.alkugram.loom.LoomView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;

/** Compiles assets/demo.loom on the phone and shows it in a LoomView. */
public class DemoActivity extends Activity {

    private static final String TAG = "AlkuLoomDemo";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean dark = getIntent().getBooleanExtra("dark", false);
        LoomView view = new LoomView(this);
        view.setIosControls(true);
        HashMap<String, Integer> colors = new HashMap<>();
        colors.put("text", dark ? 0xffffffff : 0xff000000);
        colors.put("secondary", dark ? 0xff8d8e93 : 0xff8a8a8e);
        colors.put("background", dark ? 0xff000000 : 0xfff2f2f7);
        colors.put("card", dark ? 0xff1c1c1e : 0xffffffff);
        colors.put("separator", dark ? 0xff38383a : 0xffc6c6c8);
        colors.put("accent", 0xff007aff);
        view.setTheme(colors, dark);
        view.setResources(new LoomView.Resources() {
            @Override
            public Drawable image(String name) {
                int id = getResources().getIdentifier(name, "drawable", getPackageName());
                return id != 0 ? getDrawable(id) : null;
            }
        });
        try {
            long started = System.nanoTime();
            LoomHost.Page page = LoomHost.compile(asset("demo.loom"), "demo.loom", "", new String[0], null, null);
            Log.i(TAG, "compiled in " + (System.nanoTime() - started) / 1000000 + " ms, interface "
                    + LoomHost.interfaceVersion());
            view.open(page, new LoomHost.App() {
                @Override
                public void onEvent(LoomHost host, LoomFrame.Event event) {
                    Log.i(TAG, "event " + event);
                }
            });
            page.free();
            // The page doesn't know the system bars yet; keep it below them.
            android.widget.FrameLayout root = new android.widget.FrameLayout(this);
            root.setFitsSystemWindows(true);
            root.setBackgroundColor(colors.get("background"));
            root.addView(view);
            setContentView(root);
        } catch (Exception e) {
            Log.e(TAG, "can't open the page", e);
            TextView error = new TextView(this);
            error.setText(String.valueOf(e.getMessage()));
            setContentView(error);
        }
    }

    private String asset(String name) throws IOException {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }
}
