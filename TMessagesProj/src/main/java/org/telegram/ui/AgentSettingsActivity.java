package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AgentController;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.browser.Browser;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/**
 * The user's own AI provider for agent bots: pick a provider, connect it with an API key, switch the active one,
 * hold to remove a key.
 *
 * AlkuGram 13.2 beta port: restored from the official 13.2 beta APK (72549), hi.q / hi.s / e1.c / ui.ay0.
 * Replace with the official 13.2 source once it is published.
 */
public class AgentSettingsActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int ID_PROVIDER = 1000;

    private AgentController controller;

    @Override
    public boolean onFragmentCreate() {
        controller = AgentController.getInstance(currentAccount);
        getNotificationCenter().addObserver(this, NotificationCenter.agentSettingsUpdated);
        controller.load();
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        getNotificationCenter().removeObserver(this, NotificationCenter.agentSettingsUpdated);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.agentSettingsUpdated && listView != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.AgentProviderHeader);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asShadow(getString(R.string.AgentProviderInfo)));
        if (controller.providers.isEmpty()) {
            items.add(UItem.asShadow(getString(R.string.AgentConnecting)));
            return;
        }
        items.add(UItem.asHeader(getString(R.string.AgentChooseProvider)));
        boolean anyConnected = false;
        for (int i = 0; i < controller.providers.size(); i++) {
            final TLGen_agent_Provider provider = controller.providers.get(i);
            final TLGen_agent_ProviderKey key = getKey(provider.id);
            anyConnected |= key != null;
            final CharSequence value = key != null
                ? "•••• " + key.key_last4
                : (provider.models_searchable ? getString(R.string.AgentHundredsOfModels) : provider.vendor);
            items.add(UItem.asRadio(ID_PROVIDER + i, provider.title, value).setChecked(isActive(provider.id)));
        }
        items.add(UItem.asShadow(getString(anyConnected ? R.string.AgentTapHoldToDelete : R.string.AgentSubscriptionInfo)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final int index = item.id - ID_PROVIDER;
        if (index < 0 || index >= controller.providers.size()) return;
        final TLGen_agent_Provider provider = controller.providers.get(index);
        if (controller.isConnected(provider.id)) {
            if (!isActive(provider.id)) {
                controller.setActiveProvider(provider.id);
            }
        } else {
            askApiKey(provider);
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        final int index = item.id - ID_PROVIDER;
        if (index < 0 || index >= controller.providers.size()) return false;
        final TLGen_agent_Provider provider = controller.providers.get(index);
        if (!controller.isConnected(provider.id)) return false;
        new AlertDialog.Builder(getContext(), resourceProvider)
            .setTitle(provider.title)
            .setMessage(getString(R.string.AgentTapHoldToDelete))
            .setPositiveButton(getString(R.string.Delete), (d, w) -> controller.disconnect(provider.id))
            .setNegativeButton(getString(R.string.Cancel), null)
            .makeRed(AlertDialog.BUTTON_POSITIVE)
            .show();
        return true;
    }

    // Telegram 13.5's AgentController keeps the settings, the keys and the active provider in its settings object
    private TLGen_agent_ProviderKey getKey(String provider) {
        final TLGen_agent_Settings settings = controller.settings;
        if (settings == null) return null;
        for (int i = 0; i < settings.keys.size(); i++) {
            if (TextUtils.equals(settings.keys.get(i).provider, provider)) {
                return settings.keys.get(i);
            }
        }
        return null;
    }

    private boolean isActive(String provider) {
        final TLGen_agent_Settings settings = controller.settings;
        return settings != null && TextUtils.equals(settings.active_provider, provider);
    }

    private void askApiKey(TLGen_agent_Provider provider) {
        final Context context = getContext();
        if (context == null) return;
        final LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        final TextView hint = new TextView(context);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        hint.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, resourceProvider));
        hint.setText(getString(R.string.AgentApiKeyHint));
        layout.addView(hint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 4, 24, 0));
        final EditTextBoldCursor field = new EditTextBoldCursor(context);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourceProvider));
        field.setHintText(getString(R.string.AgentApiKeyPlaceholder));
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setLineColors(Theme.getColor(Theme.key_dialogInputField, resourceProvider), Theme.getColor(Theme.key_dialogInputFieldActivated, resourceProvider), Theme.getColor(Theme.key_text_RedRegular, resourceProvider));
        layout.addView(field, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40, 24, 12, 24, 0));
        final FrameLayout container = new FrameLayout(context);
        container.addView(layout);

        final AlertDialog.Builder builder = new AlertDialog.Builder(context, resourceProvider)
            .setTitle(LocaleController.formatString(R.string.AgentConnectProvider, provider.title))
            .setView(container)
            .setPositiveButton(getString(R.string.AgentConnectApiKey), null)
            .setNegativeButton(getString(R.string.Cancel), null);
        if (!TextUtils.isEmpty(provider.key_url)) {
            builder.setNeutralButton(getString(R.string.AgentAddApiKey), (d, w) -> Browser.openUrl(context, provider.key_url));
        }
        final AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            final View positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (positive == null) return;
            positive.setOnClickListener(v -> {
                final String key = field.getText().toString().trim();
                if (key.isEmpty()) {
                    AndroidUtilities.shakeViewSpring(field, -6);
                    return;
                }
                positive.setEnabled(false);
                controller.connect(provider.id, key, err -> {
                    positive.setEnabled(true);
                    if (err != null) {
                        field.setErrorText(getString(R.string.AgentApiKeyInvalid));
                        AndroidUtilities.shakeViewSpring(field, -6);
                        return;
                    }
                    dialog.dismiss();
                    controller.setActiveProvider(provider.id);
                    BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check,
                        LocaleController.formatString(R.string.AgentProviderConnected, provider.title),
                        LocaleController.formatString(R.string.AgentProviderConnectedText, provider.title)).show();
                });
            });
        });
        showDialog(dialog);
        AndroidUtilities.runOnUIThread(() -> {
            field.requestFocus();
            AndroidUtilities.showKeyboard(field);
        }, 200);
    }
}
