package com.fongmi.android.tv.player.track;

import org.junit.Test;

import java.util.Locale;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class LangUtilTest {

    @Test public void shouldPreferChineseWhenAppLocaleIsChinese() {
        assertArrayEquals(new String[]{"zh-Hans", "zh-CN", "zh", "chs", "cmn", "cht"},
                LangUtil.getPreferredTextLanguages(Locale.SIMPLIFIED_CHINESE));
        assertArrayEquals(new String[]{"zh-Hant", "zh-TW", "zh", "cht", "cmn", "chs"},
                LangUtil.getPreferredTextLanguages(Locale.TRADITIONAL_CHINESE));
        assertArrayEquals(new String[]{"en-US", "en"}, LangUtil.getPreferredTextLanguages(Locale.US));
    }

    @Test public void shouldRankMatchingChineseScriptAndRecognizeCommonTags() {
        Locale simplified = Locale.SIMPLIFIED_CHINESE;
        Locale traditional = Locale.TRADITIONAL_CHINESE;
        assertTrue(LangUtil.getPreferredTextLanguageScore(simplified, "CHS") > LangUtil.getPreferredTextLanguageScore(simplified, "zh_Hant"));
        assertTrue(LangUtil.getPreferredTextLanguageScore(traditional, "cht") > LangUtil.getPreferredTextLanguageScore(traditional, "zh-CN"));
        assertEquals(LangUtil.getPreferredTextLanguageScore(simplified, "zh"), LangUtil.getPreferredTextLanguageScore(simplified, "chi"));
        assertEquals(LangUtil.getPreferredTextLanguageScore(traditional, "zh-Hant"),
                LangUtil.getPreferredTextLanguageScore(traditional, "zho_Hant"));
    }

    @Test public void shouldLeaveUnsupportedOrUnlabeledTracksToThePlayerFallback() {
        assertEquals(0, LangUtil.getPreferredTextLanguageScore(Locale.SIMPLIFIED_CHINESE, "en"));
        assertEquals(0, LangUtil.getPreferredTextLanguageScore(Locale.SIMPLIFIED_CHINESE, null));
        assertEquals(0, LangUtil.getPreferredTextLanguageScore(Locale.ENGLISH, "zh"));
    }
}
