package com.fongmi.android.tv.ui.custom;

import android.webkit.CookieManager;

import com.github.catvod.utils.UriUtil;

public final class WebViewCookies {

    public static String get(String url) {
        if (!isHttp(url)) return "";
        String value = CookieManager.getInstance().getCookie(url);
        return value == null || hasLineBreak(value) ? "" : value;
    }

    public static boolean set(String url, String cookie) {
        if (!isHttp(url) || cookie == null || cookie.isEmpty() || hasLineBreak(cookie)) return false;
        CookieManager manager = CookieManager.getInstance();
        manager.setAcceptCookie(true);
        manager.setCookie(url, cookie);
        manager.flush();
        return true;
    }

    private static boolean isHttp(String url) {
        String scheme = UriUtil.scheme(url);
        return "http".equals(scheme) || "https".equals(scheme);
    }

    private static boolean hasLineBreak(String value) {
        return value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0;
    }

    private WebViewCookies() {
    }
}
