/*
 * AlkuGram for Android — the settings page of a `.plugin`, built from what its create_settings() returns
 * (Header, Switch, Input / EditText, Selector, Text, Divider), as on iOS (AlkuGramPythonPluginSettingsController).
 */

package org.telegram.ui.AlkuGram;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AlkuGramLang;
import org.telegram.messenger.AlkuGramPython;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

public class AlkuGramPythonPluginSettingsActivity extends BaseFragment {

    /** Where a settings page's rows come from: a `.plugin`'s create_settings(), or a JavaScript plugin's screen. */
    public interface Source {
        JSONArray rows();

        void setValue(String key, Object value);

        void click(int index);

        ArrayList<FooterAction> footerActions();
    }

    /** A button under the rows ("Скопировать код", "Удалить плагин"), as on iOS. */
    public static final class FooterAction {
        public final String title;
        public final boolean destructive;
        public final Utilities.Callback<BaseFragment> action;

        public FooterAction(String title, boolean destructive, Utilities.Callback<BaseFragment> action) {
            this.title = title;
            this.destructive = destructive;
            this.action = action;
        }
    }

    private static final int FOOTER_ID = 100000;

    private final Source source;
    private final String title;
    private UniversalRecyclerView listView;
    private JSONArray rows = new JSONArray();

    public AlkuGramPythonPluginSettingsActivity(String pluginId, String title) {
        this(title, pythonSource(pluginId, null));
    }

    public AlkuGramPythonPluginSettingsActivity(String title, Source source) {
        this.source = source;
        this.title = title;
    }

    public static Source pythonSource(String pluginId, ArrayList<FooterAction> footer) {
        return new Source() {
            @Override
            public JSONArray rows() {
                return AlkuGramPython.settingsRows(pluginId);
            }

            @Override
            public void setValue(String key, Object value) {
                AlkuGramPython.setSetting(pluginId, key, value);
            }

            @Override
            public void click(int index) {
                AlkuGramPython.clickSetting(pluginId, index);
            }

            @Override
            public ArrayList<FooterAction> footerActions() {
                return footer;
            }
        };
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
                }
            }
        });
        rows = source.rows();
        final FrameLayout contentView = new FrameLayout(context);
        listView = new UniversalRecyclerView(this, this::fillItems, this::onClick, null);
        listView.setSections();
        listView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray, resourceProvider));
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        actionBar.setAdaptiveBackground(listView);
        return fragmentView = contentView;
    }

    /** A setting's on_change may change what create_settings() returns. */
    private void reload() {
        // Off the main thread: a row whose on_click does network work keeps the plugin busy for seconds, and the
        // main thread's short wait would read that as "no settings" and empty the page.
        Utilities.globalQueue.postRunnable(() -> {
            final JSONArray updated = source.rows();
            AndroidUtilities.runOnUIThread(() -> {
                if (updated.length() == 0 && rows != null && rows.length() > 0) {
                    return;
                }
                rows = updated;
                if (listView != null) {
                    listView.adapter.update(true);
                }
            });
        }, 150);
    }

    private static boolean truthy(Object value) {
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        if (value instanceof Number) {
            return ((Number) value).intValue() != 0;
        }
        return false;
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        boolean pendingShadow = false;
        for (int i = 0; i < rows.length(); i++) {
            final JSONObject row = rows.optJSONObject(i);
            if (row == null) {
                continue;
            }
            final String text = row.optString("text");
            final String subtext = row.optString("subtext", "");
            switch (row.optString("type")) {
                case "header":
                    if (pendingShadow) {
                        items.add(UItem.asShadow(null));
                    }
                    items.add(UItem.asHeader(text));
                    pendingShadow = true;
                    break;
                case "divider":
                    items.add(UItem.asShadow(TextUtils.isEmpty(text) ? null : text));
                    pendingShadow = false;
                    break;
                case "switch": {
                    final UItem item = UItem.asCheck(i, text).setChecked(truthy(row.opt("value")));
                    if (!TextUtils.isEmpty(subtext)) {
                        item.subtext = subtext;
                    }
                    items.add(item);
                    pendingShadow = true;
                    break;
                }
                case "input": {
                    final Object value = row.opt("value");
                    items.add(UItem.asButton(i, text, value == null || value == JSONObject.NULL ? "" : String.valueOf(value)));
                    pendingShadow = true;
                    break;
                }
                case "selector": {
                    final JSONArray options = row.optJSONArray("items");
                    final int selected = row.optInt("value", 0);
                    items.add(UItem.asButton(i, text, options != null && selected >= 0 && selected < options.length() ? options.optString(selected) : ""));
                    pendingShadow = true;
                    break;
                }
                case "text": {
                    final UItem item = UItem.asButton(i, TextUtils.isEmpty(subtext) ? text : text + "\n" + subtext);
                    items.add(item);
                    pendingShadow = true;
                    break;
                }
                default:
                    break;
            }
        }
        if (items.isEmpty()) {
            items.add(UItem.asShadow(AlkuGramLang.alkuL("У этого плагина нет настроек.", "This plugin has no settings.", "此插件没有设置。", "لا توجد إعدادات لهذا المكوّن.")));
        } else if (pendingShadow) {
            items.add(UItem.asShadow(null));
        }
        final ArrayList<FooterAction> footer = source.footerActions();
        if (footer != null && !footer.isEmpty()) {
            for (int i = 0; i < footer.size(); i++) {
                final UItem item = UItem.asButton(FOOTER_ID + i, footer.get(i).title);
                if (footer.get(i).destructive) {
                    item.red();
                }
                items.add(item);
            }
            items.add(UItem.asShadow(null));
        }
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        final ArrayList<FooterAction> footer = source.footerActions();
        if (footer != null && item.id >= FOOTER_ID && item.id - FOOTER_ID < footer.size()) {
            footer.get(item.id - FOOTER_ID).action.run(this);
            return;
        }
        final JSONObject row = rows.optJSONObject(item.id);
        if (row == null) {
            return;
        }
        final String key = row.optString("key", "");
        switch (row.optString("type")) {
            case "switch": {
                final boolean value = !truthy(row.opt("value"));
                try {
                    row.put("value", value);
                } catch (Exception ignore) {
                }
                if (view instanceof TextCheckCell) {
                    ((TextCheckCell) view).setChecked(value);
                }
                source.setValue(key, value);
                reload();
                break;
            }
            case "input":
                editInput(row, key);
                break;
            case "selector": {
                final JSONArray options = row.optJSONArray("items");
                if (options == null || options.length() == 0) {
                    return;
                }
                final CharSequence[] titles = new CharSequence[options.length()];
                for (int i = 0; i < titles.length; i++) {
                    titles[i] = options.optString(i);
                }
                final AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), resourceProvider);
                builder.setTitle(row.optString("text"));
                builder.setItems(titles, (dialog, which) -> {
                    source.setValue(key, which);
                    reload();
                });
                showDialog(builder.create());
                break;
            }
            case "text":
                source.click(item.id);
                reload();
                break;
        }
    }

    private void editInput(JSONObject row, String key) {
        final Context context = getContext();
        if (context == null) {
            return;
        }
        final EditTextBoldCursor field = new EditTextBoldCursor(context);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourceProvider));
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        final Object value = row.opt("value");
        field.setText(value == null || value == JSONObject.NULL ? "" : String.valueOf(value));
        field.setSelection(field.length());
        field.setLineColors(Theme.getColor(Theme.key_dialogInputField, resourceProvider), Theme.getColor(Theme.key_dialogInputFieldActivated, resourceProvider), Theme.getColor(Theme.key_text_RedRegular, resourceProvider));
        final FrameLayout container = new FrameLayout(context);
        container.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 24, 8, 24, 0));
        new AlertDialog.Builder(context, resourceProvider)
            .setTitle(row.optString("text"))
            .setView(container)
            .setPositiveButton(LocaleController.getString(R.string.OK), (dialog, which) -> {
                source.setValue(key, field.getText().toString());
                reload();
            })
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .show();
        AndroidUtilities.runOnUIThread(() -> {
            field.requestFocus();
            AndroidUtilities.showKeyboard(field);
        }, 200);
    }
}
