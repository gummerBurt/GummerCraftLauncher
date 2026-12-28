/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import org.junit.Test;

import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 28.12.2026 (тікет #732): у підтримку можна додати звіт про виліт і лог, а не лише картинку. */
public class SupportFilesTest {

    private static File file(String name, byte[] data) throws Exception {
        File f = new File(Files.createTempDirectory("gc-support").toFile(), name);
        Files.write(f.toPath(), data);
        return f;
    }

    private static byte[] utf(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    public void crashReportGoesAsText() throws Exception {
        File crash = file("crash-2026-12-28_13.36.24-client.txt", utf("---- Minecraft Crash Report ----\n" + System.getProperty("user.home") + "\nкінець"));
        assertTrue(SupportShots.isLog(crash));
        List<Map.Entry<String, byte[]>> out = SupportShots.read(Collections.singletonList(crash));
        assertEquals(1, out.size());
        assertEquals("crash-2026-12-28_13.36.24-client.txt", out.get(0).getKey());
        String s = new String(out.get(0).getValue(), StandardCharsets.UTF_8);
        assertTrue(s, s.startsWith("---- Minecraft Crash Report ----") && s.endsWith("кінець"));
        assertFalse(s, s.contains(System.getProperty("user.home")));
    }

    @Test
    public void onlyTextIsALog() throws Exception {
        assertFalse(SupportShots.isLog(file("mod.jar", utf("PK"))));
        assertFalse(SupportShots.isLog(file("fake.txt", new byte[]{'M', 'Z', 0, 1, 2})));
        assertFalse(SupportShots.isLog(file("empty.log", new byte[0])));
        assertTrue(SupportShots.isLog(file("HS_ERR_PID5500.LOG", utf("#\n# A fatal error"))));
    }

    @Test
    public void longLogKeepsBothEnds() throws Exception {
        byte[] b = new byte[5 * 1024 * 1024];
        Arrays.fill(b, (byte) 'x');
        System.arraycopy(utf("HEAD"), 0, b, 0, 4);
        System.arraycopy(utf("TAIL"), 0, b, b.length - 4, 4);
        String s = new String(SupportShots.readLog(file("latest.log", b)), StandardCharsets.UTF_8);
        assertTrue(s.startsWith("HEAD") && s.endsWith("TAIL"));
        assertTrue(s.length() < SupportShots.LOG_HEAD + SupportShots.LOG_TAIL + 100);
    }

    @Test
    public void droppedLogIsTakenInSupportOnly() throws Exception {
        final File log = file("latest.log", utf("log")), png = file("a.png", utf("x"));
        Transferable t = new Transferable() {
            @Override
            public DataFlavor[] getTransferDataFlavors() {
                return new DataFlavor[]{DataFlavor.javaFileListFlavor};
            }

            @Override
            public boolean isDataFlavorSupported(DataFlavor f) {
                return DataFlavor.javaFileListFlavor.equals(f);
            }

            @Override
            public Object getTransferData(DataFlavor f) {
                return Arrays.asList(log, png);
            }
        };
        assertEquals(Arrays.asList(log, png), ForumCompose.pictures(t, "support.notPicture", true));
        assertEquals(Collections.singletonList(png), ForumCompose.pictures(t, "community.forum.notPicture", false));
    }
}
