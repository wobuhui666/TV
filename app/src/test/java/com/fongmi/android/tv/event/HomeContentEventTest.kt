package com.fongmi.android.tv.event

import com.fongmi.android.tv.bean.Config
import com.fongmi.android.tv.bean.Result
import org.junit.Assert.*
import org.junit.Test

class HomeContentEventTest {
    @Test fun shouldScopeRefreshAndRepliesToTheOriginalSubscription() {
        val original = Config()
        val replacement = Config()
        val request = RefreshEvent.HomeContent(original, "site")
        assertTrue(request.matches(original, "site"))
        assertFalse(request.matches(original, "other"))
        assertFalse(request.matches(replacement, "site"))
        val reply = RefreshEvent.HomeContentLoaded(original, "site", Result.empty())
        assertFalse(reply.matches(replacement, "site"))
        assertFalse(reply.matches(original, "other"))
    }

    @Test fun shouldAllowTheCurrentSourceWhenTheCrawlerOmitsItsKey() {
        val config = Config()
        assertTrue(RefreshEvent.HomeContent(config, null).matches(config, "site"))
        assertTrue(RefreshEvent.HomeContent(config, "").matches(config, "site"))
        assertFalse(RefreshEvent.HomeContent(config, "").matches(Config(), "site"))
    }
}
