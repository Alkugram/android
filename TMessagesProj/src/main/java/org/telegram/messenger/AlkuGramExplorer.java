package org.telegram.messenger;

import android.net.Uri;

import java.util.List;

/**
 * AlkuGram: explorer links on gram.org (Fragment links every wallet there) open on the explorer chosen in AlkuGram
 * settings ({@link AlkuGramConfig#KEY_EXPLORER}: 0 — Tonviewer, the default; 1 — Tonscan; 2 — keep gram.org).
 * Port of iOS {@code alkuGramTonviewerUrl} (UrlWhitelist).
 */
public final class AlkuGramExplorer {

    public static final String[] TITLES = {"Tonviewer", "Tonscan", "gram.org"};

    private AlkuGramExplorer() {
    }

    /** The link on the chosen explorer, or null when it is not a gram.org explorer link or stays as it is. */
    public static String rewrite(String url) {
        AlkuGramConfig.load();
        final int explorer = AlkuGramConfig.explorer;
        if (explorer == 2 || url == null) {
            return null;
        }
        final Uri parsed;
        try {
            parsed = Uri.parse(url);
        } catch (Exception e) {
            return null;
        }
        final String host = parsed.getHost() != null ? parsed.getHost().toLowerCase() : null;
        if (!"gram.org".equals(host) && !"www.gram.org".equals(host)) {
            return null;
        }
        final List<String> components = parsed.getPathSegments();
        if (components == null || components.size() < 2) {
            return null;
        }
        final boolean isTransaction;
        switch (components.get(0)) {
            case "address":
            case "account":
            case "nft":
                isTransaction = false;
                break;
            case "tx":
            case "transaction":
                isTransaction = true;
                break;
            default:
                return null;
        }
        final String id = components.get(1);
        if (explorer == 1) {
            return isTransaction ? "https://tonscan.org/tx/" + id : "https://tonscan.org/address/" + id;
        }
        return isTransaction ? "https://tonviewer.com/transaction/" + id : "https://tonviewer.com/" + id;
    }

    public static Uri rewrite(Uri uri) {
        if (uri == null) return null;
        final String rewritten = rewrite(uri.toString());
        return rewritten != null ? Uri.parse(rewritten) : uri;
    }
}
