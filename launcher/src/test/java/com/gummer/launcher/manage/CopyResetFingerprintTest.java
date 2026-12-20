/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;

/** 18.12.2026 (тест 1.46 (9), 104): відбиток CurseForge з запису копії для пошуку мода без id. */
public class CopyResetFingerprintTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void readsFingerprintOfFileOutsideSnapshot() throws Exception {
        File m = tmp.newFile(CopyReset.MANIFEST);
        Files.write(m.toPath(), ("{\"files\":{"
                + "\"mods/moreoverlays-1.24.1-mc1.20.1-forge.jar\":{\"sha1\":\"f34bd1fd\",\"snap\":false,\"cf\":3612204961},"
                + "\"mods/linked.jar\":{\"sha1\":\"aa\",\"snap\":true}}}").getBytes(StandardCharsets.UTF_8));
        assertEquals(3612204961L, CopyReset.fingerprintOf(m, "mods/moreoverlays-1.24.1-mc1.20.1-forge.jar"));
        assertEquals(-1, CopyReset.fingerprintOf(m, "mods/linked.jar"));
        assertEquals(-1, CopyReset.fingerprintOf(m, "mods/missing.jar"));
        assertEquals(-1, CopyReset.fingerprintOf(new File(tmp.getRoot(), "nope.json"), "mods/linked.jar"));
    }
}
