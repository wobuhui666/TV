package com.fongmi.android.tv.player.track;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.setting.AppLanguage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class LangUtil {

    private static final int SCORE_EXACT = 400;
    private static final int SCORE_SUBTAG = 300;
    private static final int SCORE_PRIMARY = 200;
    private static final int SCORE_RELATED = 100;
    private static final String LANGUAGE_CHINESE = "zh";
    private static final String SCRIPT_HANS = "Hans";
    private static final String SCRIPT_HANT = "Hant";
    private static final String TAG_HANS = "zh-Hans";
    private static final String TAG_HANT = "zh-Hant";

    public static Locale getLocale() {
        App app = App.get();
        return app == null ? Locale.getDefault() : AppLanguage.locale(app);
    }

    public static String[] getPreferredTextLanguages(Locale locale) {
        String tag = locale.toLanguageTag();
        String language = locale.getLanguage();
        if (!isChinese(locale)) return tag.equals(language) ? new String[]{language} : unique(tag, language);
        return isTraditionalChinese(locale)
                ? unique(TAG_HANT, tag, language, "cht", "cmn", "chs")
                : unique(TAG_HANS, tag, language, "chs", "cmn", "cht");
    }

    public static int getPreferredTextLanguageScore(Locale locale, String languageTag) {
        String preferred = normalize(locale.toLanguageTag());
        String language = normalizeSubtitleLanguage(languageTag);
        if (language.isEmpty()) return 0;
        if (language.equals(preferred)) return SCORE_EXACT;
        if (isChinese(locale)) return getChineseScore(locale, language);
        return getLanguageScore(preferred, locale.getLanguage(), language);
    }

    public static boolean isChinese(Locale locale) {
        return LANGUAGE_CHINESE.equals(locale.getLanguage());
    }

    private static boolean isTraditionalChinese(Locale locale) {
        String script = locale.getScript();
        if (SCRIPT_HANT.equalsIgnoreCase(script)) return true;
        if (SCRIPT_HANS.equalsIgnoreCase(script)) return false;
        String country = locale.getCountry();
        return "TW".equalsIgnoreCase(country) || "HK".equalsIgnoreCase(country) || "MO".equalsIgnoreCase(country);
    }

    private static int getChineseScore(Locale locale, String language) {
        Locale trackLocale = Locale.forLanguageTag(language);
        if (!LANGUAGE_CHINESE.equals(trackLocale.getLanguage())) return 0;
        if (language.equals(LANGUAGE_CHINESE)) return SCORE_PRIMARY;
        return isTraditionalChinese(locale) == isTraditionalChinese(trackLocale) ? SCORE_SUBTAG : SCORE_RELATED;
    }

    private static int getLanguageScore(String preferred, String preferredLanguage, String language) {
        String trackLanguage = Locale.forLanguageTag(language).getLanguage();
        if (!preferredLanguage.equals(trackLanguage)) return 0;
        return isTagPrefix(preferred, language) || isTagPrefix(language, preferred) ? SCORE_SUBTAG : SCORE_PRIMARY;
    }

    private static boolean isTagPrefix(String tag, String prefix) {
        return tag.equals(prefix) || tag.startsWith(prefix + "-");
    }

    private static String normalize(String language) {
        return language == null ? "" : language.trim().replace('_', '-').toLowerCase(Locale.ROOT);
    }

    private static String normalizeSubtitleLanguage(String languageTag) {
        String tag = normalize(languageTag);
        int separator = tag.indexOf('-');
        String primary = separator < 0 ? tag : tag.substring(0, separator);
        return switch (primary) {
            case "chs" -> "zh-hans";
            case "cht" -> "zh-hant";
            case "chi", "zho", "cmn" -> separator < 0 ? "zh" : "zh" + tag.substring(separator);
            default -> tag;
        };
    }

    private static String[] unique(String... languages) {
        List<String> result = new ArrayList<>();
        for (String language : languages) if (!result.contains(language)) result.add(language);
        return result.toArray(new String[0]);
    }
}
