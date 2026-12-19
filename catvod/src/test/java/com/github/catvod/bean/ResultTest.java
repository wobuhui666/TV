package com.github.catvod.bean;

import com.github.catvod.utils.Json;
import com.google.gson.JsonObject;

import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ResultTest {

    @Test
    public void shouldDeserializeTypedCategoryAndDanmakuLists() {
        List<Class> categories = Class.arrayFrom("[{\"type_id\":\"movie\",\"type_name\":\"电影\"}]");
        assertEquals("movie", categories.get(0).getTypeId());
        List<Danmaku> danmaku = Danmaku.arrayFrom("[{\"name\":\"弹幕\",\"url\":\"https://example.test/list\"}]");
        assertEquals(Danmaku.class, danmaku.get(0).getClass());
    }

    @Test
    public void shouldPreserveNestedFiltersAndOutputCharacters() throws Exception {
        String filters = "{\"movie\":[{\"key\":\"year\",\"name\":\"年份<&\",\"value\":[{\"n\":\"2026\",\"v\":\"2026\"}]}]}";
        String output = Result.get().filters(new JSONObject(filters)).string();
        assertTrue(output.contains("年份<&"));
        JsonObject object = Json.parse(output).getAsJsonObject();
        assertEquals(Json.parse(filters), object.get("filters"));
    }

    @Test
    public void shouldDeserializeVideoResultsIntoModelObjects() {
        Result result = Result.objectFrom("{\"list\":[{\"vod_id\":\"movie-1\",\"vod_name\":\"电影\"}]}");
        assertEquals(Vod.class, result.getList().get(0).getClass());
        assertEquals("movie-1", Json.parse(result.string()).getAsJsonObject().getAsJsonArray("list")
                .get(0).getAsJsonObject().get("vod_id").getAsString());
    }
}
