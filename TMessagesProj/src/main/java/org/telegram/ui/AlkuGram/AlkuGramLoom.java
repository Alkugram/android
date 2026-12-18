package org.telegram.ui.AlkuGram;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.SeekBarView;
import org.telegram.ui.Components.SlideChooseView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * AlkuGram: plugin screens written in Loom (as AlkuGramLoom.swift on iOS). A plugin hands over Loom source; the
 * document can change its own state and {@code emit(name, …)} events back to the plugin, nothing else. Screens belong
 * to their plugin and close when it is reloaded, disabled or removed.
 */
public final class AlkuGramLoom {

    private AlkuGramLoom() {
    }

    private static final class Entry {
        final String owner;
        final WeakReference<Screen> screen;

        Entry(String owner, Screen screen) {
            this.owner = owner;
            this.screen = new WeakReference<>(screen);
        }
    }

    /** Main thread only. */
    private static final HashMap<String, Entry> entries = new HashMap<>();

    /** Any thread. The message is shown to the plugin developer as is. */
    public static AlkuGramLoomScript.Program compile(String source) {
        return AlkuGramLoomScript.compile(source == null ? "" : source);
    }

    /** Main thread. A screen already open under the same id closes first. */
    public static Screen makeScreen(String owner, String screenId, String title, AlkuGramLoomScript.Program program, Map<String, Object> state,
                                    Utilities.Callback2<String, List<Object>> onEvent, Runnable onClose) {
        close(screenId);
        final Screen screen = new Screen(title, program, state, onEvent, onClose);
        screen.screenId = screenId;
        entries.put(screenId, new Entry(owner, screen));
        return screen;
    }

    /** Main thread. Sets a state slot of an open screen. */
    public static void set(String screenId, String name, Object value) {
        final Entry entry = entries.get(screenId);
        final Screen screen = entry == null ? null : entry.screen.get();
        if (screen != null) {
            screen.doc.set(name, value);
        }
    }

    public static boolean isOpen(String screenId) {
        final Entry entry = entries.get(screenId);
        final Screen screen = entry == null ? null : entry.screen.get();
        return screen != null && !screen.closed;
    }

    /** Main thread. */
    public static void close(String screenId) {
        final Entry entry = entries.remove(screenId);
        final Screen screen = entry == null ? null : entry.screen.get();
        if (screen != null && !screen.closed) {
            // finishFragment closes the top page; a screen further down the stack is taken out of it instead.
            if (screen.getParentLayout() != null && screen.getParentLayout().getLastFragment() == screen) {
                screen.finishFragment();
            } else if (screen.getParentLayout() != null) {
                screen.removeSelfFromStack();
            }
        }
    }

    /** Main thread. The plugin went away: its screens go too. */
    public static void closeAll(String owner) {
        for (String id : new ArrayList<>(entries.keySet())) {
            final Entry entry = entries.get(id);
            if (entry != null && entry.owner.equals(owner)) {
                close(id);
            }
        }
    }

    /** A Loom document on a page of its own, under the action bar, like the plugin settings pages. */
    public static final class Screen extends BaseFragment {
        private final String title;
        final AlkuGramLoomScript.Doc doc;
        private final Utilities.Callback2<String, List<Object>> onEvent;
        private final Runnable onClose;
        private ArrayList<AlkuGramPythonPluginSettingsActivity.FooterAction> footerActions;
        String screenId;
        boolean closed;
        private AlkuGramLoomView loomView;

        Screen(String title, AlkuGramLoomScript.Program program, Map<String, Object> state, Utilities.Callback2<String, List<Object>> onEvent, Runnable onClose) {
            this.title = title;
            this.doc = new AlkuGramLoomScript.Doc(program, state);
            this.onEvent = onEvent;
            this.onClose = onClose;
        }

        /** The plugins list's actions for this plugin (copy, delete), behind a "⋮" button. */
        public void setFooterActions(ArrayList<AlkuGramPythonPluginSettingsActivity.FooterAction> actions) {
            footerActions = actions;
        }

        @Override
        public View createView(Context context) {
            actionBar.setBackButtonImage(R.drawable.ic_ab_back);
            actionBar.setAllowOverlayTitle(true);
            actionBar.setTitle(title);
            actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
                @Override
                public void onItemClick(int id) {
                    if (id == -1) {
                        finishFragment();
                    } else if (id == 1) {
                        showFooterActions();
                    }
                }
            });
            if (footerActions != null && !footerActions.isEmpty()) {
                actionBar.createMenu().addItem(1, R.drawable.ic_ab_other);
            }
            final FrameLayout content = new FrameLayout(context);
            content.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
            loomView = new AlkuGramLoomView(context, this, doc, (name, args) -> {
                if (onEvent != null) {
                    onEvent.run(name, args);
                }
            });
            content.addView(loomView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            return fragmentView = content;
        }

        private void showFooterActions() {
            if (getParentActivity() == null || footerActions == null) {
                return;
            }
            final CharSequence[] titles = new CharSequence[footerActions.size()];
            for (int i = 0; i < titles.length; i++) {
                titles[i] = footerActions.get(i).title;
            }
            final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
            builder.setItems(titles, (d, which) -> {
                if (which >= 0 && which < footerActions.size()) {
                    footerActions.get(which).action.run(this);
                }
            });
            final AlertDialog dialog = builder.create();
            showDialog(dialog);
            for (int i = 0; i < footerActions.size(); i++) {
                if (footerActions.get(i).destructive) {
                    final int red = Theme.getColor(Theme.key_text_RedRegular);
                    dialog.setItemColor(i, red, red);
                }
            }
        }

        @Override
        public void onFragmentDestroy() {
            super.onFragmentDestroy();
            if (!closed) {
                closed = true;
                if (screenId != null) {
                    final Entry entry = entries.get(screenId);
                    if (entry != null && entry.screen.get() == this) {
                        entries.remove(screenId);
                    }
                }
                onClose.run();
            }
        }

        // The back swipe works anywhere; horizontal drags on sliders, charts and the colour plane stay with them.
        @Override
        public boolean isSwipeBackEnabled(MotionEvent event) {
            if (loomView != null && event != null) {
                final int[] origin = new int[2];
                loomView.getLocationOnScreen(origin);
                if (wantsHorizontalPan(loomView, event.getRawX() - origin[0], event.getRawY() - origin[1])) {
                    return false;
                }
            }
            return super.isSwipeBackEnabled(event);
        }

        @SuppressLint("ClickableViewAccessibility")
        private static boolean wantsHorizontalPan(View v, float x, float y) {
            if (x < 0 || y < 0 || x >= v.getWidth() || y >= v.getHeight() || v.getVisibility() != View.VISIBLE) {
                return false;
            }
            if (v instanceof SeekBarView || v instanceof SlideChooseView || v instanceof HorizontalScrollView || v instanceof AlkuGramLoomCharts.LineChart
                || v instanceof AlkuGramLoomWidgets.ColorPlane || v instanceof AlkuGramLoomWidgets.Segments) {
                return true;
            }
            if (v instanceof ViewGroup) {
                final ViewGroup g = (ViewGroup) v;
                for (int i = g.getChildCount() - 1; i >= 0; i--) {
                    final View c = g.getChildAt(i);
                    final float cx = x + v.getScrollX() - c.getLeft() - c.getTranslationX(), cy = y + v.getScrollY() - c.getTop() - c.getTranslationY();
                    if (wantsHorizontalPan(c, cx, cy)) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    static int dp(float v) {
        return AndroidUtilities.dp(v);
    }
}
