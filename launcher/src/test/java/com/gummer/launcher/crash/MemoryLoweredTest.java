package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;

/** 26.12.2026, тікет #705: перед запуском пам'ять зменшено до 1 ГБ, бо решту зайняли інші програми. */
public class MemoryLoweredTest {
    @Test
    public void lessThanTheBuildNeedsIsNotOffered() {
        assertEquals(0, MemoryCheck.fit(1564, 4096, 2048));
        assertEquals(1024, MemoryCheck.fit(1564, 4096, 1024));
        assertEquals(2560, MemoryCheck.fit(3100, 4096, 2048));
    }

    @Test
    public void adviceDependsOnTheLastLaunch() throws Exception {
        File dir = Files.createTempDirectory("gc-705").toFile();
        File note = new File(dir, "minecraft/.gummer/memory-lowered.txt");
        note.getParentFile().mkdirs();
        Instance i = new Instance();
        i.setName("fabric-26.4.1");
        i.setDir(dir);
        String log = "Caused by: java.lang.OutOfMemoryError: Java heap space";
        assertEquals("memory", CrashAnalyzer.analyze(i, System.currentTimeMillis(), log, -1).key);
        Files.write(note.toPath(), "1024".getBytes("UTF-8"));
        assertEquals("memoryLowered", CrashAnalyzer.analyze(i, System.currentTimeMillis(), log, -1).key);
    }
}
