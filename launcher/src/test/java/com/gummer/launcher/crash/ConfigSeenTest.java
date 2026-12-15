package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 15.12.2026: перевірка конфігів перед запуском не відкриває вдруге те, що не змінилось. */
public class ConfigSeenTest {

    private static final long OLD = System.currentTimeMillis() / 1000 * 1000 - 3600 * 1000;

    private static File write(File dir, String name, byte[] data, long time) throws Exception {
        File f = new File(dir, name);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), data);
        assertTrue(f.setLastModified(time));
        return f;
    }

    private static Instance build() throws Exception {
        Instance i = new Instance();
        i.setName("seen");
        i.setDir(Files.createTempDirectory("gc-seen").toFile());
        return i;
    }

    @Test
    public void remembersOnlyUnchangedGoodConfigs() throws Exception {
        Instance i = build();
        File root = i.getContentDir();
        byte[] good = "{\"a\": 1}".getBytes(StandardCharsets.UTF_8);
        File a = write(root, "config/a.json", good, OLD);
        write(root, "config/deep/er/b.toml", new byte[16], OLD);
        assertEquals(Collections.singletonList("config/deep/er/b.toml"), ConfigRepair.findFast(i));
        File seen = new File(root, ".gummer/" + ConfigRepair.Seen.NAME);
        String text = new String(Files.readAllBytes(seen.toPath()), StandardCharsets.UTF_8);
        assertTrue(text, text.contains("config/a.json"));
        assertFalse("порожній конфіг не запам'ятовується", text.contains("b.toml"));
        // вдруге те саме: порожній знаходиться щоразу
        assertEquals(Collections.singletonList("config/deep/er/b.toml"), ConfigRepair.findFast(i));

        // той самий розмір і час: файл не відкривається (повна перевірка бачить нулі)
        write(root, "config/a.json", new byte[good.length], a.lastModified());
        assertEquals(1, ConfigRepair.findFast(i).size());
        assertEquals(2, ConfigRepair.find(i).size());
        // змінився час: перевірка бачить нулі
        write(root, "config/a.json", new byte[good.length], OLD + 5000);
        assertEquals(2, ConfigRepair.findFast(i).size());
    }

    @Test
    public void freshConfigIsNotRemembered() throws Exception {
        Instance i = build();
        File root = i.getContentDir();
        write(root, "config/new.json", "{}".getBytes(StandardCharsets.UTF_8), System.currentTimeMillis());
        assertTrue(ConfigRepair.findFast(i).isEmpty());
        assertFalse(new File(root, ".gummer/" + ConfigRepair.Seen.NAME).exists());
    }

    @Test
    public void damagedListIsIgnored() throws Exception {
        Instance i = build();
        File root = i.getContentDir();
        write(root, "config/a.json", new byte[4], OLD);
        write(root, ".gummer/" + ConfigRepair.Seen.NAME, new byte[]{0, (byte) 0xFF, 1, 2}, OLD);
        assertEquals(1, ConfigRepair.findFast(i).size());
    }
}
