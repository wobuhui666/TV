package com.fongmi.nodejs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;

public class NodeBundleTest {

    @Test
    public void isConfigRecognizesIndexMd5AndRejectsContentAndOtherUrls() {
        assertTrue(NodeBundle.isConfig("https://example.com/cat/index.js.md5"));
        assertTrue(NodeBundle.isConfig("http://user:pass@example.com/index.js.md5?t=1#frag"));
        assertTrue(NodeBundle.isConfig("https://example.com/%69ndex.js.md5"));
        assertFalse(NodeBundle.isConfig("content://com.example.provider/index.js.md5"));
        assertFalse(NodeBundle.isConfig("https://example.com/tv.json"));
        assertFalse(NodeBundle.isConfig("https://example.com/index.js"));
        assertFalse(NodeBundle.isConfig(null));
    }

    @Test
    public void parseMd5AcceptsValidHexAndRejectsMalformedInput() throws Exception {
        assertEquals("fcb485c472bd466a1a49c13396a3c1b4", NodeBundle.parseMd5("FCB485C472BD466A1A49C13396A3C1B4\n"));
        assertEquals("93f807174a2f253cdcf5ce9ee00f4c18", NodeBundle.parseMd5("93f807174a2f253cdcf5ce9ee00f4c18  index.config.js"));
        assertThrows(IOException.class, () -> NodeBundle.parseMd5("not-an-md5"));
        assertThrows(IOException.class, () -> NodeBundle.parseMd5(""));
    }

    @Test
    public void companionBuildsSiblingUrlsPreservingQueryAndFragment() throws Exception {
        assertEquals(
                "http://user:pass@example.com/cat/index.config.js.md5?token=1#v",
                NodeBundle.companion("http://user:pass@example.com/cat/index.js.md5?token=1#v", "index.config.js.md5")
        );
        assertEquals("https://example.com/index.js", NodeBundle.companion("https://example.com/index.js.md5", "index.js"));
        assertThrows(IOException.class, () -> NodeBundle.companion("index.js.md5", "index.js"));
    }

    @Test
    public void upgradeToHttpsPreservesCredentialsPathAndQuery() {
        assertEquals("https://user:pass@example.com/cat/index.js.md5?a=1", NodeBundle.upgradeToHttps("http://user:pass@example.com/cat/index.js.md5?a=1"));
        assertEquals("https://example.com/index.js.md5", NodeBundle.upgradeToHttps("https://example.com/index.js.md5"));
        assertTrue(NodeBundle.isPlainHttpToHttpsMessage("<title>400 The plain HTTP request was sent to HTTPS port</title>"));
        assertFalse(NodeBundle.isPlainHttpToHttpsMessage("400 Bad Request"));
    }
}
