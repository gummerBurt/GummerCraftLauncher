/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;

/** 19.12.2026, тест гаммера (67): параметр для кількох моніторів дописується раз і не чіпає решти рядків. */
public class LauncherIniTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void lineIsAddedOnceAndKeepsTheRest() throws Exception {
        File dir = tmp.getRoot(), ini = new File(dir, "GummerCraft.l4j.ini");
        Files.createFile(new File(dir, "GummerCraft.exe").toPath());
        Files.write(ini.toPath(), Arrays.asList("-XX:-UseBASE64Intrinsics"));
        for (int i = 0; i < 2; i++) JavaSecurity.addToInis(dir, "sun.java2d.d3d=", "-Dsun.java2d.d3d=false");
        assertEquals(Arrays.asList("-XX:-UseBASE64Intrinsics", "-Dsun.java2d.d3d=false"),
                Files.readAllLines(ini.toPath()));
    }
}
