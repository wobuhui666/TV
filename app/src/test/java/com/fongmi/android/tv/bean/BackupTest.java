package com.fongmi.android.tv.bean;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class BackupTest {

    @Test
    public void shouldKeepIntegerAndDecimalPreferenceLiterals() {
        Map<String, ?> values = Backup.objectFrom("{\"prefers\":{\"count\":42,\"scale\":1.0,\"large\":9007199254740993,\"title\":\"42\",\"enabled\":true}}").getPrefers();
        assertTrue(values.get("count") instanceof Number);
        assertEquals("42", values.get("count").toString());
        assertEquals("1.0", values.get("scale").toString());
        assertEquals("9007199254740993", values.get("large").toString());
        assertEquals("42", values.get("title"));
        assertEquals(Boolean.TRUE, values.get("enabled"));
    }

    @Test
    public void shouldKeepTypedRecordsAndEmptyBackupFallbacks() {
        Backup backup = Backup.objectFrom("{\"config\":[{\"id\":7,\"type\":0,\"url\":\"https://example.test/source\"}],\"prefers\":{\"count\":2}}");
        assertEquals(1, backup.getConfig().size());
        assertEquals(7, backup.getConfig().get(0).getId());
        assertEquals("2", backup.getPrefers().get("count").toString());
        for (String json : new String[]{"null", "{", "[]"}) {
            assertTrue(Backup.objectFrom(json).getPrefers().isEmpty());
            assertTrue(Backup.objectFrom(json).getConfig().isEmpty());
        }
    }
}
