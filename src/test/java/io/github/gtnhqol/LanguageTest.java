package io.github.gtnhqol;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

class LanguageTest {
    private Map<String, String> labels(String locale) throws IOException {
        String path = "/assets/gtnhqol/lang/" + locale + ".lang";
        InputStream resource = getClass().getResourceAsStream(path);
        assertNotNull(resource, path);
        Map<String, String> entries = new TreeMap<>();
        try (BufferedReader lines =
                new BufferedReader(new InputStreamReader(resource, StandardCharsets.UTF_8))) {
            String line;
            while ((line = lines.readLine()) != null) {
                if (line.trim().isEmpty() || line.startsWith("#")) continue;
                int split = line.indexOf('=');
                assertTrue(split > 0, line);
                String key = line.substring(0, split);
                String value = line.substring(split + 1);
                assertFalse(value.trim().isEmpty(), key);
                assertNull(entries.put(key, value), "Duplicate " + key);
            }
        }
        return entries;
    }

    @Test
    void translationsKeepKeysAndFormatArgumentsInSync() throws IOException {
        Map<String, String> en = labels("en_US"), ru = labels("ru_RU");
        assertEquals(en.keySet(), ru.keySet());
        assertEquals("Language", en.get("ui.gtnhqol.options.language"));
        assertEquals("Язык", ru.get("ui.gtnhqol.options.language"));
        en.forEach(
                (key, text) -> {
                    assertFalse(text.matches(".*[А-Яа-яЁё].*"), key);
                    assertEquals(
                            text.chars().filter(c -> c == '%').count(),
                            ru.get(key).chars().filter(c -> c == '%').count(),
                            key);
                });
    }
}
