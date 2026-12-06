package com.fongmi.nodejs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;

public class NodeConfigMapperTest {

    @Test
    public void transformMapsEnabledSitesAndPreservesMetadata() throws Exception {
        String raw = """
                {
                  "video": {
                    "danmuSearchUrl": "http://127.0.0.1:9978/danmu",
                    "sites": [
                      {"key": "nodejs_baseset", "name": "Setting", "type": 3},
                      {"key": "custom", "name": "Custom", "api": "http://127.0.0.1:9978/spider/custom/3?from=test", "enable": true},
                      {"key": "disabled_bool", "name": "DisabledBool", "enable": false},
                      {"key": "disabled_str", "name": "DisabledStr", "enable": "0"}
                    ]
                  }
                }
                """;
        JsonObject mapped = JsonParser.parseString(NodeConfigMapper.transform(raw)).getAsJsonObject();
        assertEquals("http://127.0.0.1:9978/danmu", mapped.get("danmuSearchUrl").getAsString());
        JsonArray sites = mapped.getAsJsonArray("sites");
        assertEquals(2, sites.size());
        assertEquals("node:/spider/baseset/3", sites.get(0).getAsJsonObject().get("api").getAsString());
        assertEquals(3, sites.get(0).getAsJsonObject().get("type").getAsInt());
        assertEquals("node:/spider/custom/3?from=test", sites.get(1).getAsJsonObject().get("api").getAsString());
    }

    @Test
    public void transformUnwrapsDataEnvelopeAndRejectsMissingVideo() throws Exception {
        String raw = """
                {
                  "data": {
                    "video": {
                      "sites": [
                        {"key": "alpha", "api": "/spider/alpha/3", "enable": 1}
                      ]
                    }
                  }
                }
                """;
        JsonObject mapped = JsonParser.parseString(NodeConfigMapper.transform(raw)).getAsJsonObject();
        assertTrue(mapped.has("sites"));
        assertEquals("node:/spider/alpha/3", mapped.getAsJsonArray("sites").get(0).getAsJsonObject().get("api").getAsString());
        assertThrows(Exception.class, () -> NodeConfigMapper.transform("{\"audio\":{}}"));
    }
}
