package com.gummer.launcher.prefs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.util.Json;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 23.12.2026: налаштування пишуться у фоні: нічого не губиться, а зміни другого лаунчера залишаються. */
public class LauncherPrefsTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void savesInBackgroundAndKeepsTheOtherLauncher() throws Exception {
        LauncherPrefs.init(tmp.getRoot());
        File f = new File(tmp.getRoot(), "launcher-ui.json");
        for (int i = 0; i <= 200; i++) LauncherPrefs.set("test.last", String.valueOf(i));
        LauncherPrefs.set("test.flag", true);
        long end = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < end && !(f.isFile() && read(f).path("test.flag").asBoolean())) Thread.sleep(20);
        LauncherPrefs.flush(); // чекає, поки фоновий запис відпустить файл
        assertEquals("200", read(f).path("test.last").asText());

        // другий лаунчер дописав своє і змінив чуже
        ObjectNode other = (ObjectNode) read(f);
        other.put("test.other", "друге вікно");
        other.put("test.last", "9");
        Json.newMapper().writeValue(f, other);
        LauncherPrefs.set("test.mine", "своє");
        LauncherPrefs.flush();
        JsonNode now = read(f);
        assertEquals("друге вікно", now.path("test.other").asText());
        assertEquals("9", now.path("test.last").asText());
        assertEquals("своє", now.path("test.mine").asText());
        assertEquals("9", LauncherPrefs.getString("test.last", ""));

        long was = f.lastModified();
        LauncherPrefs.flush(); // нічого не змінилось: файл не чіпати
        assertEquals(was, f.lastModified());
        assertFalse(new File(tmp.getRoot(), "launcher-ui.json.tmp").exists());
        assertTrue(f.length() > 0);
    }

    private static JsonNode read(File f) throws Exception {
        for (int i = 0; ; i++) {
            try {
                return Json.newMapper().readTree(f);
            } catch (java.io.IOException e) {
                if (i > 20) throw e; // файл саме замінюється
                Thread.sleep(10);
            }
        }
    }
}
