package com.gummer.launcher.modrinth;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 22.12.2026, тікет #583: мод, який автор поклав у сам модпак, повертається з архіву модпака. */
public class PackOriginalsTest {
    @Test
    public void takesTheSameFileOnly() throws Exception {
        byte[] own = {1, 2, 3, 4}, other = {9, 9};
        File f = File.createTempFile("gc-583", ".mrpack");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            for (Object[] e : new Object[][]{{"modrinth.index.json", other}, {"overrides/mods/clientsort.jar", own},
                    {"overrides/mods/changed.jar", other}, {"overrides/config/xmods/clientsort.jar", other}}) {
                z.putNextEntry(new ZipEntry((String) e[0]));
                z.write((byte[]) e[1]);
                z.closeEntry();
            }
        }
        Map<String, String> want = new HashMap<String, String>();
        want.put("mods/clientsort.jar", MrpackUpdate.sha1(new ByteArrayInputStream(own)));
        want.put("mods/changed.jar", MrpackUpdate.sha1(new ByteArrayInputStream(own)));
        want.put("mods/gone.jar", "");
        Map<String, byte[]> out = new HashMap<String, byte[]>();
        try (ZipFile zip = new ZipFile(f)) {
            MrpackUpdate.pick(zip, want, out);
        }
        assertEquals(1, out.size());
        assertArrayEquals(own, out.get("mods/clientsort.jar"));
    }
}
