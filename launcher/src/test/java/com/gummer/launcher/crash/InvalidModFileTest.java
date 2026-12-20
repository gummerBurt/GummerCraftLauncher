package com.gummer.launcher.crash;

import org.junit.Test;

import java.util.regex.Matcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 19.12.2026 (тест 66): NeoForge 21.1 «File ...\mods\x.jar is not a valid mod file» на екрані помилок модів. */
public class InvalidModFileTest {

    @Test
    public void windowsPathGivesFileName() {
        String line = "[Render thread/FATAL] [net.neoforged.fml.ModLoader/CORE]: Error during pre-loading phase: File "
                + "C:\\Users\\Gummer\\Desktop\\Тестовий лаунчер 1.46\\instances\\copy-tk468\\minecraft\\mods\\gc-pin-test-1.0.0.jar is not a valid mod file";
        Matcher m = CrashAnalyzer.INVALID_MOD_FILE.matcher(line);
        assertTrue(m.find());
        assertEquals("gc-pin-test-1.0.0.jar", m.group(1));
    }

    @Test
    public void unixPathAndSpacesInName() {
        Matcher m = CrashAnalyzer.INVALID_MOD_FILE.matcher("File /home/a/.mc/mods/Some Mod 1.2.jar is not a valid mod file");
        assertTrue(m.find());
        assertEquals("Some Mod 1.2.jar", m.group(1));
    }

    @Test
    public void otherLinesDoNotMatch() {
        assertFalse(CrashAnalyzer.INVALID_MOD_FILE.matcher("Mod File: /mods/x.jar").find());
    }
}
