package com.fongmi.android.tv.api.rex;

import com.google.gson.JsonObject;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RexJsonTest {

    @Test
    public void shouldParseManifestWithoutModernGsonParserMethods() {
        JsonObject manifest = RexJson.object(" \n {\"date\":\"20261219\",\"dates\":[\"20261219\",\"20261218\"]} \n ");
        assertEquals("20261219", RexJson.string(manifest, "date"));
        assertEquals(2, RexJson.array(manifest, "dates").size());
    }

    @Test
    public void shouldReturnNullForEmptyOrMalformedBodies() {
        for (String body : new String[]{null, "", " \n ", "{", "{\"date\":\"20261219\"} []"}) {
            assertNull(RexJson.parse(body));
            assertTrue(RexJson.object(body).entrySet().isEmpty());
        }
    }

    @Test
    public void shouldReturnAnEmptyObjectForOtherJsonRootTypes() {
        for (String body : new String[]{"[]", "null", "false", "42", "\"date\""}) {
            assertTrue(RexJson.object(body).entrySet().isEmpty());
        }
    }

    @Test
    public void shouldKeepSafeFieldConversions() {
        JsonObject object = RexJson.object("{\"child\":{\"name\":\"TV\"},\"count\":\"12\",\"score\":8.5,\"empty\":null}");
        assertEquals("TV", RexJson.string(RexJson.child(object, "child"), "name"));
        assertEquals(12, RexJson.longValue(object, "count"));
        assertEquals(8.5, RexJson.doubleValue(object, "score"), 0.001);
        assertEquals("", RexJson.string(object, "empty"));
        assertEquals(0, RexJson.longValue(object, "child"));
    }
}
