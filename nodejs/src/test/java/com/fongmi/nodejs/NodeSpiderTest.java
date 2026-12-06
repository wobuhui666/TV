package com.fongmi.nodejs;

import static org.junit.Assert.assertEquals;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;

public class NodeSpiderTest {

    @Test
    public void addMissingActionsPopulatesActionFromVodIdWithoutOverwritingExisting() {
        String raw = """
                {
                  "list": [
                    {"vod_id": "ali_login", "vod_name": "Aliyun"},
                    {"vod_id": "keep", "vod_name": "Keep", "action": "custom_action"}
                  ]
                }
                """;
        String updated = NodeSpider.addMissingActions(raw);
        JsonObject root = JsonParser.parseString(updated).getAsJsonObject();
        JsonArray list = root.getAsJsonArray("list");
        assertEquals("ali_login", list.get(0).getAsJsonObject().get("action").getAsString());
        assertEquals("custom_action", list.get(1).getAsJsonObject().get("action").getAsString());
    }
}
