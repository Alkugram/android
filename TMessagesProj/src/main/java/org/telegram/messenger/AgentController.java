package org.telegram.messenger;

import android.text.TextUtils;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_agent;

import java.util.ArrayList;

/**
 * The user's own AI provider for agent bots: the providers offered by the server, the connected API keys (only their
 * last four characters come back) and the active provider.
 *
 * AlkuGram 13.2 beta port: restored from the official 13.2 beta APK (72549), messenger.AgentController.
 * Replace with the official 13.2 source once it is published.
 */
public class AgentController {

    private static final AgentController[] instances = new AgentController[UserConfig.MAX_ACCOUNT_COUNT];

    public static AgentController getInstance(int account) {
        AgentController instance = instances[account];
        if (instance == null) {
            synchronized (AgentController.class) {
                instance = instances[account];
                if (instance == null) {
                    instances[account] = instance = new AgentController(account);
                }
            }
        }
        return instance;
    }

    private final int currentAccount;
    public TL_agent.settings settings;
    public final ArrayList<TL_agent.agentProvider> providers = new ArrayList<>();
    private long providersHash;
    private int providersRequestId, settingsRequestId;
    public TLRPC.TL_error lastError;

    private AgentController(int account) {
        this.currentAccount = account;
    }

    public boolean isAgentBot(long userId) {
        return AppGlobalConfig.getInstance(currentAccount).agentBotIds.contains(userId);
    }

    public void load() {
        loadProviders();
        loadSettings();
    }

    public void loadProviders() {
        if (providersRequestId != 0) return;
        final TL_agent.getProviders req = new TL_agent.getProviders();
        req.hash = providersHash;
        providersRequestId = ConnectionsManager.getInstance(currentAccount).sendRequestTyped(req, AndroidUtilities::runOnUIThread, (res, err) -> {
            providersRequestId = 0;
            if (res instanceof TL_agent.TL_providers) {
                final TL_agent.TL_providers p = (TL_agent.TL_providers) res;
                providersHash = p.hash;
                providers.clear();
                providers.addAll(p.providers);
            }
            lastError = err;
            notifyUpdate();
        });
    }

    public void loadSettings() {
        if (settingsRequestId != 0) return;
        settingsRequestId = ConnectionsManager.getInstance(currentAccount).sendRequestTyped(new TL_agent.getSettings(), AndroidUtilities::runOnUIThread, (res, err) -> {
            settingsRequestId = 0;
            if (res != null) {
                settings = res;
            }
            lastError = err;
            notifyUpdate();
        });
    }

    public void applySettings(TL_agent.settings newSettings) {
        if (newSettings == null) return;
        settings = newSettings;
        notifyUpdate();
    }

    public void connect(String provider, String key, Utilities.Callback<TLRPC.TL_error> done) {
        final TL_agent.connect req = new TL_agent.connect();
        req.provider = provider;
        req.key = key;
        ConnectionsManager.getInstance(currentAccount).sendRequestTyped(req, AndroidUtilities::runOnUIThread, (res, err) -> {
            if (res != null) {
                applySettings(res);
            }
            if (done != null) done.run(err);
        });
    }

    public void disconnect(String provider) {
        final TL_agent.disconnect req = new TL_agent.disconnect();
        req.provider = provider;
        ConnectionsManager.getInstance(currentAccount).sendRequestTyped(req, AndroidUtilities::runOnUIThread, (res, err) -> {
            if (res != null) applySettings(res);
        });
    }

    public void setActiveProvider(String provider) {
        if (settings != null) {
            settings.active_provider = provider;
            notifyUpdate();
        }
        final TL_agent.setActiveProvider req = new TL_agent.setActiveProvider();
        req.provider = provider;
        ConnectionsManager.getInstance(currentAccount).sendRequestTyped(req, AndroidUtilities::runOnUIThread, (res, err) -> {
            if (res != null) applySettings(res);
        });
    }

    public TL_agent.agentProvider getProvider(String id) {
        for (TL_agent.agentProvider p : providers) {
            if (TextUtils.equals(p.id, id)) return p;
        }
        return null;
    }

    public TL_agent.providerKey getKey(String provider) {
        if (settings == null) return null;
        for (TL_agent.providerKey key : settings.keys) {
            if (TextUtils.equals(key.provider, provider)) return key;
        }
        return null;
    }

    public boolean isConnected(String provider) {
        return getKey(provider) != null;
    }

    public boolean isActive(String provider) {
        return settings != null && TextUtils.equals(settings.active_provider, provider);
    }

    private void notifyUpdate() {
        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.agentSettingsUpdated);
    }
}
