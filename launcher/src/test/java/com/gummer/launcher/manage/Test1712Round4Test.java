package com.gummer.launcher.manage;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 17.12.2026, тест 1.46 (4): фон видаленої збірки не показується новій з тією самою назвою. */
public class Test1712Round4Test {

    @Test
    public void goneScreenshotIsNotShown() throws Exception {
        File dir = Files.createTempDirectory("gc-ab").toFile();
        File shot = new File(dir, "2026-11-24_23.43.31.png");
        Files.write(shot.toPath(), new byte[]{1});
        String source = "shot:" + shot.getAbsolutePath() + "|" + shot.lastModified();
        assertTrue(AutoBackground.stillThere(source));
        assertTrue(AutoBackground.stillThere("pano:abc|def"));
        assertTrue(AutoBackground.stillThere(null));
        assertFalse(AutoBackground.stillThere("shot:" + shot.getAbsolutePath() + "|" + (shot.lastModified() + 5000)));
        assertTrue(shot.delete());
        assertFalse(AutoBackground.stillThere(source));
        assertFalse(AutoBackground.stillThere("shot:broken"));
        dir.delete();
    }
}
