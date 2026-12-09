/*
 * AlkuGram for Android — smart edit history (iOS alkuGramWordDiff): a word-level diff between the previous and the
 * current text of a message.
 */

package org.telegram.messenger;

import java.util.ArrayList;
import java.util.List;

public class AlkuGramWordDiff {

    /** An old fragment and the offset in the new text where it used to be. */
    public static class Removal {
        public final int location;
        public final String text;

        Removal(int location, String text) {
            this.location = location;
            this.text = text;
        }
    }

    /** {start, length} ranges in the new text (UTF-16, same as Java strings). */
    public final List<int[]> inserted;
    public final List<Removal> removed;

    private AlkuGramWordDiff(List<int[]> inserted, List<Removal> removed) {
        this.inserted = inserted;
        this.removed = removed;
    }

    private static boolean isBlank(String token) {
        return token.trim().isEmpty();
    }

    /** Words (letters, digits, '_' and '\''), runs of whitespace, and every other character on its own. */
    private static List<String> tokens(String text) {
        final ArrayList<String> tokens = new ArrayList<>();
        final StringBuilder current = new StringBuilder();
        int currentKind = 0;
        for (int i = 0; i < text.length(); ) {
            final int cp = text.codePointAt(i);
            final int count = Character.charCount(cp);
            final int kind;
            if (Character.isLetterOrDigit(cp) || cp == '_' || cp == '\'') {
                kind = 1;
            } else if (Character.isWhitespace(cp)) {
                kind = 2;
            } else {
                kind = 3;
            }
            if (kind == 3) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                tokens.add(text.substring(i, i + count));
                currentKind = 0;
            } else if (kind == currentKind) {
                current.appendCodePoint(cp);
            } else {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                }
                current.setLength(0);
                current.appendCodePoint(cp);
                currentKind = kind;
            }
            i += count;
        }
        if (current.length() > 0) {
            tokens.add(current.toString());
        }
        return tokens;
    }

    /**
     * Returns null when there is nothing useful to show: no change, or the text was rewritten almost completely
     * (a word salad helps nobody — the plain struck-through history is shown instead).
     */
    public static AlkuGramWordDiff compute(String oldText, String newText) {
        if (oldText == null || newText == null || oldText.isEmpty() || oldText.equals(newText)) {
            return null;
        }
        final List<String> a = tokens(oldText);
        final List<String> b = tokens(newText);

        // Common prefix and suffix first, then LCS on the middle part only.
        int prefix = 0;
        while (prefix < a.size() && prefix < b.size() && a.get(prefix).equals(b.get(prefix))) {
            prefix++;
        }
        int suffix = 0;
        while (suffix < a.size() - prefix && suffix < b.size() - prefix && a.get(a.size() - 1 - suffix).equals(b.get(b.size() - 1 - suffix))) {
            suffix++;
        }
        final List<String> am = a.subList(prefix, a.size() - suffix);
        final List<String> bm = b.subList(prefix, b.size() - suffix);

        // Operations over the middle: 0 — equal, 1 — removed (from a), 2 — inserted (from b).
        final ArrayList<Integer> opKinds = new ArrayList<>();
        final ArrayList<String> opTokens = new ArrayList<>();
        final int n = am.size(), m = bm.size();
        if ((long) n * m <= 250_000 && n > 0 && m > 0) {
            final int[][] lcs = new int[n + 1][m + 1];
            for (int i = n - 1; i >= 0; i--) {
                for (int j = m - 1; j >= 0; j--) {
                    lcs[i][j] = am.get(i).equals(bm.get(j)) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
                }
            }
            int i = 0, j = 0;
            while (i < n && j < m) {
                if (am.get(i).equals(bm.get(j))) {
                    opKinds.add(0);
                    opTokens.add(bm.get(j));
                    i++;
                    j++;
                } else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
                    opKinds.add(1);
                    opTokens.add(am.get(i));
                    i++;
                } else {
                    opKinds.add(2);
                    opTokens.add(bm.get(j));
                    j++;
                }
            }
            for (; i < n; i++) {
                opKinds.add(1);
                opTokens.add(am.get(i));
            }
            for (; j < m; j++) {
                opKinds.add(2);
                opTokens.add(bm.get(j));
            }
        } else {
            for (String t : am) {
                opKinds.add(1);
                opTokens.add(t);
            }
            for (String t : bm) {
                opKinds.add(2);
                opTokens.add(t);
            }
        }

        // Too much changed: fall back to the plain history.
        int changedOld = 0, oldWords = 0, keptNonSpace = 0, kept = prefix + suffix;
        for (int k = 0; k < opKinds.size(); k++) {
            if (opKinds.get(k) == 1 && !isBlank(opTokens.get(k))) {
                changedOld++;
            }
            if (opKinds.get(k) == 0) {
                kept++;
                if (!isBlank(opTokens.get(k))) {
                    keptNonSpace++;
                }
            }
        }
        for (String t : a) {
            if (!isBlank(t)) {
                oldWords++;
            }
        }
        for (int k = 0; k < prefix; k++) {
            if (!isBlank(b.get(k))) {
                keptNonSpace++;
            }
        }
        for (int k = b.size() - suffix; k < b.size(); k++) {
            if (!isBlank(b.get(k))) {
                keptNonSpace++;
            }
        }
        if (a.size() > 6 && (double) changedOld / Math.max(1, oldWords) > 0.7) {
            return null;
        }
        // No word in common at all: the text was rewritten, not edited.
        if (kept == 0 || keptNonSpace == 0) {
            return null;
        }

        int location = 0;
        for (int k = 0; k < prefix; k++) {
            location += b.get(k).length();
        }
        final ArrayList<int[]> inserted = new ArrayList<>();
        final ArrayList<Removal> removed = new ArrayList<>();
        final StringBuilder pendingRemoval = new StringBuilder();
        int pendingLocation = location;
        for (int k = 0; k < opKinds.size(); k++) {
            final int kind = opKinds.get(k);
            final String token = opTokens.get(k);
            if (kind == 1) {
                if (pendingRemoval.length() == 0) {
                    pendingLocation = location;
                }
                pendingRemoval.append(token);
                continue;
            }
            flush(pendingRemoval, pendingLocation, removed);
            if (kind == 2 && !isBlank(token)) {
                final int[] last = inserted.isEmpty() ? null : inserted.get(inserted.size() - 1);
                if (last != null && last[0] + last[1] == location) {
                    last[1] += token.length();
                } else {
                    inserted.add(new int[] { location, token.length() });
                }
            }
            location += token.length();
        }
        flush(pendingRemoval, pendingLocation, removed);
        if (inserted.isEmpty() && removed.isEmpty()) {
            return null;
        }
        return new AlkuGramWordDiff(inserted, removed);
    }

    private static void flush(StringBuilder pending, int location, List<Removal> removed) {
        final String trimmed = pending.toString().trim();
        if (!trimmed.isEmpty()) {
            removed.add(new Removal(location, trimmed));
        }
        pending.setLength(0);
    }
}
