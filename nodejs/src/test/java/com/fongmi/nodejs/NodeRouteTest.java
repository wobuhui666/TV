package com.fongmi.nodejs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class NodeRouteTest {

    @Test
    public void appendNormalizesRootAndTrailingSlashes() {
        assertEquals("node:/config", NodeRoute.append("node:/", "/config"));
        assertEquals("node:/spider/douban/3/home", NodeRoute.append("node:/spider/douban/3/", "home"));
        assertEquals("node:/spider/douban/3/home", NodeRoute.append("node:spider/douban/3", "/home"));
    }

    @Test
    public void appendPreservesQueryAndDropsFragment() {
        assertEquals("node:/spider/demo/3/search?key=1", NodeRoute.append("node:/spider/demo/3?key=1#top", "/search"));
    }

    @Test
    public void appendRejectsInvalidPrefix() {
        assertThrows(IllegalArgumentException.class, () -> NodeRoute.append("csp_Demo", "/home"));
        assertThrows(IllegalArgumentException.class, () -> NodeRoute.path(null));
    }

    @Test
    public void pathNormalizesLeadingSlash() {
        assertEquals("/spider/baseset/3", NodeRoute.path("node:spider/baseset/3"));
        assertEquals("/spider/baseset/3", NodeRoute.path("node:/spider/baseset/3"));
    }
}
