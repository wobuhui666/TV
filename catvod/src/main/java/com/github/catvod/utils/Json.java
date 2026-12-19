package com.github.catvod.utils;

import android.text.TextUtils;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class Json {

    private static final TypeAdapter<JsonElement> ELEMENT = new Gson().getAdapter(JsonElement.class);
    private static final Gson OUTPUT = new GsonBuilder().disableHtmlEscaping().create();

    public static JsonElement strict(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Value must be JSON");
        if (value.charAt(0) == '\uFEFF') value = value.substring(1);
        validateStringsAndKeywords(value);
        String trimmed = value.trim();
        boolean scalar = !trimmed.startsWith("{") && !trimmed.startsWith("[");
        // Old readers need an array wrapper for scalars; containers keep their nesting limit.
        try (JsonReader reader = new JsonReader(new StringReader(scalar ? "[" + value + "]" : value))) {
            reader.setLenient(false);
            if (scalar) reader.beginArray();
            JsonElement element = ELEMENT.read(reader);
            if (scalar) reader.endArray();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new JsonSyntaxException("Trailing JSON data");
            return element;
        } catch (IOException | IllegalStateException error) {
            throw new JsonSyntaxException(error);
        }
    }

    // Legacy readers accept uppercase keywords, raw controls and escaped apostrophes.
    private static void validateStringsAndKeywords(String value) {
        boolean quoted = false;
        boolean escaped = false;
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (quoted) {
                if (escaped) {
                    if ("\"\\/bfnrtu".indexOf(character) < 0) throw new JsonSyntaxException("Invalid JSON escape");
                    escaped = false;
                } else if (character == '\\') {
                    escaped = true;
                } else if (character == '"') {
                    quoted = false;
                } else if (character < 0x20) {
                    throw new JsonSyntaxException("Unescaped JSON control character");
                }
            } else if (character == '"') {
                quoted = true;
            } else if (character >= 'A' && character <= 'Z'
                    && !(character == 'E' && i > 0 && value.charAt(i - 1) >= '0' && value.charAt(i - 1) <= '9')) {
                throw new JsonSyntaxException("Invalid JSON keyword");
            }
        }
    }

    public static String link(String name, JsonObject target) {
        if (target == null) throw new IllegalArgumentException("Link requires a target object");
        return "[a=cr:" + OUTPUT.toJson(target) + "/]" + name + "[/a]";
    }

    @SuppressWarnings("deprecation")
    public static JsonElement parse(String json) {
        // Some TV ROMs load their pre-2.8.6 Gson before the application's dependency.
        return new JsonParser().parse(json);
    }

    @SuppressWarnings("unchecked")
    public static <T extends JsonElement> T copy(T element) {
        if (element == null || element.isJsonNull() || element.isJsonPrimitive()) return element;
        if (element.isJsonArray()) {
            JsonArray result = new JsonArray();
            for (JsonElement item : element.getAsJsonArray()) result.add(copy(item));
            return (T) result;
        }
        JsonObject result = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) result.add(entry.getKey(), copy(entry.getValue()));
        return (T) result;
    }

    /** Keep numeric literals when restoring untyped preference values with old Gson. */
    public static Object toObject(JsonElement element) {
        if (element == null || element.isJsonNull()) return null;
        if (element.isJsonArray()) {
            List<Object> result = new ArrayList<>();
            for (JsonElement item : element.getAsJsonArray()) result.add(toObject(item));
            return result;
        }
        if (element.isJsonObject()) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) result.put(entry.getKey(), toObject(entry.getValue()));
            return result;
        }
        if (element.getAsJsonPrimitive().isBoolean()) return element.getAsBoolean();
        if (element.getAsJsonPrimitive().isNumber()) return element.getAsNumber();
        return element.getAsString();
    }

    public static boolean isObj(String text) {
        try {
            if (TextUtils.isEmpty(text)) return false;
            new JSONObject(text);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isArray(String text) {
        try {
            if (TextUtils.isEmpty(text)) return false;
            new JSONArray(text);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isEmpty(JsonObject obj, String key) {
        if (!obj.has(key)) return true;
        JsonElement element = obj.get(key);
        if (element.isJsonNull()) return true;
        if (element.isJsonArray()) return element.getAsJsonArray().size() == 0;
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) return element.getAsString().trim().isEmpty();
        return true;
    }

    public static String safeString(JsonObject obj, String key) {
        try {
            return obj.getAsJsonPrimitive(key).getAsString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    public static List<String> safeListString(JsonObject obj, String key) {
        List<String> result = new ArrayList<>();
        if (!obj.has(key)) return result;
        if (obj.get(key).isJsonObject()) result.add(safeString(obj, key));
        else for (JsonElement opt : obj.getAsJsonArray(key)) result.add(opt.getAsString());
        return result;
    }

    public static List<JsonElement> safeListElement(JsonObject obj, String key) {
        List<JsonElement> result = new ArrayList<>();
        if (!obj.has(key)) return result;
        if (obj.get(key).isJsonObject()) result.add(obj.get(key).getAsJsonObject());
        else for (JsonElement opt : obj.getAsJsonArray(key)) result.add(opt.getAsJsonObject());
        return result;
    }

    public static JsonObject safeObject(JsonElement element) {
        try {
            if (element.isJsonPrimitive()) element = parse(element.getAsJsonPrimitive().getAsString());
            return element.getAsJsonObject();
        } catch (Exception e) {
            return new JsonObject();
        }
    }

    public static Map<String, String> toMap(String json) {
        return TextUtils.isEmpty(json) ? null : toMap(parse(json));
    }

    public static Map<String, String> toMap(JsonElement element) {
        Map<String, String> map = new HashMap<>();
        JsonObject object = safeObject(element);
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) map.put(entry.getKey(), safeString(object, entry.getKey()));
        return map;
    }
}
