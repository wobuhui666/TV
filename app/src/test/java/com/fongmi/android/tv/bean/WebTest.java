package com.fongmi.android.tv.bean;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;

import org.junit.Test;

import java.util.Map;

public class WebTest {

    private static final Gson GSON = new Gson();

    @Test
    public void validatesUrlModeAndCookieNames() {
        Web valid = GSON.fromJson("{\"url\":\"https://example.com/login\",\"mode\":\"view\",\"cookie\":[{\"keys\":[\"token\"]}]}", Web.class);
        assertTrue(valid.isValid());
        assertTrue(valid.isView());
        assertTrue(valid.hasCookies());

        Web badMode = GSON.fromJson("{\"url\":\"https://example.com\",\"mode\":\"popup\"}", Web.class);
        assertFalse(badMode.isValid());

        Web badCookieKey = GSON.fromJson("{\"url\":\"https://example.com\",\"cookie\":[{\"keys\":[\"bad key\"]}]}", Web.class);
        assertFalse(badCookieKey.isValid());
    }

    @Test
    public void snapshotAndIsCompleteRequireCookieChangeOnSameOrigin() {
        Web web = GSON.fromJson("{\"url\":\"https://example.com/login\",\"cookie\":[{\"keys\":[\"sid\",\"uid\"]}]}", Web.class);
        assertTrue(web.isValid());
        web.snapshot(url -> "sid=old; uid=1");

        assertFalse(web.isComplete("https://example.com/login", url -> "sid=old; uid=1"));
        assertFalse(web.isComplete("https://other.example.com/login", url -> "sid=new; uid=1"));
        assertTrue(web.isComplete("https://example.com/done", url -> "sid=new; uid=1"));

        Web unvalidated = GSON.fromJson("{\"url\":\"https://example.com/login\",\"cookie\":[{\"keys\":[\"sid\"]}]}", Web.class);
        unvalidated.snapshot(url -> "sid=old");
        assertTrue(unvalidated.isComplete("https://example.com/done", url -> "sid=new"));
    }

    @Test
    public void resultTakeWebReturnsOnceAndClearsField() {
        Result result = GSON.fromJson("{\"web\":{\"url\":\"https://example.com/auth\"}}", Result.class);
        assertTrue(result.hasWeb());
        assertNotNull(result.takeWeb());
        assertFalse(result.hasWeb());
        assertNull(result.takeWeb());
    }
}
