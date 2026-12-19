package com.github.catvod.utils;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.junit.Test;

import java.util.List;
import java.util.Map;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class JsonTest {

    @Test
    public void shouldParseObjectsArraysAndScalarRoots() {
        assertEquals("海信", Json.parse("{\"name\":\"海信\"}").getAsJsonObject().get("name").getAsString());
        assertEquals(2, Json.parse("[1,true]").getAsJsonArray().size());
        assertEquals(42, Json.parse("42").getAsInt());
        assertTrue(Json.parse("null").isJsonNull());
        assertTrue(Json.parse("").isJsonNull());
    }

    @Test
    public void shouldKeepLenientSourceParsing() {
        assertEquals("value", Json.parse("{/* source comment */ name:'value'}").getAsJsonObject().get("name").getAsString());
        assertThrows(RuntimeException.class, () -> Json.parse("{\"name\":\"value\"} []"));
    }

    @Test
    public void shouldStrictlyParseAllJsonRootTypes() {
        for (String value : new String[]{"{}", "[]", "\"海信\\nTV\"", "42", "-1.25e+2", "-1.25E+2", "true", "false", "null",
                "{\"quoted\":\"\\\"\\\\\\/\\b\\f\\n\\r\\t\\u4e2d\",\"items\":[null,false,1]}"}) {
            assertEquals(Json.parse(value), Json.strict(value));
        }
    }

    @Test
    public void shouldRejectEmptyStrictInput() {
        assertThrows(IllegalArgumentException.class, () -> Json.strict(null));
        assertThrows(IllegalArgumentException.class, () -> Json.strict(" \n\t "));
    }

    @Test
    public void shouldRejectNonJsonSyntaxInStrictInput() {
        for (String value : new String[]{"{", "{'name':'value'}", "{name:1}", "/* comment */ {}", "[1,]",
                "{\"name\":1,}", "{} []", "1,2", "01", ".1", "NaN", "Infinity", "TRUE", "False", "NULL",
                "{\"value\":TrUe}", "truE", "falsE", "nulL", "tRuE", "\"line\nbreak\"", "\"raw\tcontrol\"", "\"escaped\\'quote\"", "\"bad\\x20\""}) {
            assertThrows(value, RuntimeException.class, () -> Json.strict(value));
        }
    }

    @Test
    public void shouldAllowKeywordLettersAndApostrophesInsideStrings() {
        assertEquals("TRUE False NULL ' ", Json.strict("\"TRUE False NULL ' \"").getAsString());
    }

    @Test
    public void shouldAcceptLeadingBomForEveryJsonRootType() {
        for (String value : new String[]{"{}", "[]", "42", "\"text\"", "true", "null"}) {
            assertEquals(Json.parse(value), Json.strict("\uFEFF" + value));
        }
    }

    @Test
    public void shouldKeepTheExistingContainerNestingLimit() {
        String value = "[".repeat(255) + "0" + "]".repeat(255);
        assertEquals(Json.parse(value), Json.strict(value));
    }

    @Test
    public void shouldCopyNestedContainersWithoutSharingMutableChildren() {
        JsonObject source = Json.parse("{\"items\":[{\"name\":\"original\"}],\"optional\":null}").getAsJsonObject();
        JsonObject copy = Json.copy(source);
        assertEquals(source, copy);
        assertNotSame(source, copy);
        assertNotSame(source.get("items"), copy.get("items"));
        copy.getAsJsonArray("items").get(0).getAsJsonObject().addProperty("name", "changed");
        assertEquals("original", source.getAsJsonArray("items").get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("changed", copy.getAsJsonArray("items").get(0).getAsJsonObject().get("name").getAsString());
    }

    @Test
    public void shouldReuseImmutableValuesWhenCopying() {
        JsonElement value = Json.parse("42");
        assertSame(value, Json.copy(value));
        JsonElement nil = Json.parse("null");
        assertSame(nil, Json.copy(nil));
        assertNull(Json.copy(null));
    }

    @Test
    public void shouldDetectEmptyArraysWithLegacyGson() {
        JsonObject object = Json.parse("{\"empty\":[],\"filled\":[1]}").getAsJsonObject();
        assertTrue(Json.isEmpty(object, "empty"));
        assertFalse(Json.isEmpty(object, "filled"));
    }

    @Test
    public void shouldPreserveNumericLiteralsWhenConvertingPreferenceValues() {
        Map<?, ?> values = (Map<?, ?>) Json.toObject(Json.parse("{\"large\":9007199254740993,\"float\":1.0,\"nested\":[true,\"42\",null,{\"n\":3}]}"));
        assertTrue(values.get("large") instanceof Number);
        assertEquals("9007199254740993", values.get("large").toString());
        assertEquals("1.0", values.get("float").toString());
        List<?> nested = (List<?>) values.get("nested");
        assertEquals(Boolean.TRUE, nested.get(0));
        assertEquals("42", nested.get(1));
        assertNull(nested.get(2));
        assertEquals("3", ((Map<?, ?>) nested.get(3)).get("n").toString());
        assertNull(Json.toObject(null));
    }
}
