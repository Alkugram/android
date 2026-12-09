/*
 * AlkuGram: interface language of AlkuGram strings.
 * Russian by default; English, Simplified Chinese and Arabic follow Settings ▸ Language (iOS alkuL).
 */

package org.telegram.messenger;

public class AlkuGramLang {

    /** "ru", "en", "zh" or "ar". */
    public static String language() {
        try {
            final LocaleController.LocaleInfo info = LocaleController.getInstance().getCurrentLocaleInfo();
            if (info == null || info.shortName == null) {
                return "ru";
            }
            final String code = info.shortName.toLowerCase();
            if (code.startsWith("zh")) {
                return "zh";
            }
            if (code.startsWith("ar")) {
                return "ar";
            }
            if (code.startsWith("en")) {
                return "en";
            }
            return "ru";
        } catch (Throwable e) {
            return "ru";
        }
    }

    public static boolean isEnglish() {
        return "en".equals(language());
    }

    public static String alkuL(String ru, String en, String zh, String ar) {
        switch (language()) {
            case "en":
                return en;
            case "zh":
                return zh;
            case "ar":
                return ar;
            default:
                return ru;
        }
    }

    /** Chinese and Arabic use the English text. Prefer the four-string form. */
    public static String alkuL(String ru, String en) {
        final String lang = language();
        if ("en".equals(lang) || "zh".equals(lang) || "ar".equals(lang)) {
            return en;
        }
        return ru;
    }
}
