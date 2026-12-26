package com.fongmi.android.tv.utils;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ToastFilterTest {

    @Test
    public void shouldAllowExpiredCookieEvenWhenAKeywordMatches() {
        assertFalse(ToastFilter.shouldBlock("[quark](saveDir) 夸克 Cookie 已失效，请重新登录", List.of("夸克")));
        assertFalse(ToastFilter.shouldBlock("CK失效，需要重新登录", List.of("ck")));
        assertFalse(ToastFilter.shouldBlock("夸克 cK 已过期", List.of("过期")));
        assertFalse(ToastFilter.shouldBlock("播放失敗：夸克 Cookie 已失效，請重新登入；自動換源失敗", List.of("播放")));
        assertFalse(ToastFilter.shouldBlock("Quark cookie expired. Sign in to Quark again", List.of("QUARK")));
    }

    @Test
    public void shouldStillBlockMatchingOrdinaryMessages() {
        assertTrue(ToastFilter.shouldBlock("正在加载夸克播放地址", List.of("夸克")));
        assertTrue(ToastFilter.shouldBlock("活动推广，请重新登录领取", List.of("推广")));
        assertTrue(ToastFilter.shouldBlock("Playback失效", List.of("PLAYBACK")));
        assertFalse(ToastFilter.shouldBlock("链接暂时无法播放", List.of("夸克")));
    }
}
