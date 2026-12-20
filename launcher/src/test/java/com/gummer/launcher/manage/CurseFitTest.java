package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.curseforge.CurseBrowse;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 20.12.2026: CurseForge страхує Modrinth і тоді, коли файл мода на сайтах різний. */
public class CurseFitTest {

    private static List<CurseBrowse.Pick> files(String json) throws Exception {
        Constructor<CurseBrowse.Pick> c = CurseBrowse.Pick.class.getDeclaredConstructor(JsonNode.class, JsonNode.class, int.class);
        c.setAccessible(true);
        ObjectMapper m = new ObjectMapper();
        List<CurseBrowse.Pick> out = new ArrayList<CurseBrowse.Pick>();
        for (JsonNode f : m.readTree(json)) out.add(c.newInstance(f, m.createObjectNode(), 7));
        return out;
    }

    @Test
    public void installedVersionIsFoundByNameThenByDate() throws Exception {
        List<CurseBrowse.Pick> l = files("[{\"id\":30,\"fileName\":\"foo-1.3.jar\",\"date\":\"2026-11-20T10:00:00Z\"},"
                + "{\"id\":20,\"fileName\":\"foo-1.2.jar\",\"date\":\"2026-10-20T10:00:00Z\"},"
                + "{\"id\":10,\"fileName\":\"foo-1.1.jar\",\"date\":\"2026-09-20T10:00:00Z\"}]");
        assertEquals(20, CurseFit.current(l, "Foo-1.2.jar", 0));
        // інша назва файлу: та сама версія вийшла на Modrinth на кілька годин раніше
        assertEquals(20, CurseFit.current(l, "foo-fabric-1.2.jar", ModUpdates.dateOf("2026-10-20T04:00:00Z")));
        // поставлена старіша за все, що є на CurseForge: усі файли новіші
        assertEquals(9, CurseFit.current(l, "x.jar", ModUpdates.dateOf("2026-01-01T00:00:00Z")));
        // невідомо, яка версія стоїть: нічого не вгадуємо
        assertEquals(0, CurseFit.current(l, "x.jar", 0));
    }

    @Test
    public void reuploadIsNotAnUpdate() {
        assertTrue(CurseFit.newerName("foo-1.20.1-1.2.jar", "foo-1.20.1-1.10.jar", "1.20.1"));
        assertFalse(CurseFit.newerName("foo-1.2.jar", "foo-1.2.jar", "1.20.1"));
        assertFalse(CurseFit.newerName("foo-1.2+mc1.20.jar", "foo-fabric-1.2.jar", "1.20.1"));
        assertFalse(CurseFit.newerName("foo-1.3.jar", "foo-1.2.jar", "1.20.1"));
        assertTrue(CurseFit.newerName("foo-1.3-beta.2.jar", "foo-1.3.jar", "1.20.1"));
    }

    @Test
    public void onlyPresentDependencyIsSkipped() throws Exception {
        File dir = Files.createTempDirectory("gc-curse").toFile();
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(new File(dir, "a.jar")))) {
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write("{\"schemaVersion\":1,\"id\":\"cloth-config\",\"version\":\"1.0\"}".getBytes("UTF-8"));
            z.closeEntry();
        }
        assertTrue(DepFetch.provided(dir, "cloth-config"));
        assertTrue(DepFetch.provided(dir, "cloth_config 11.0+"));
        assertFalse(DepFetch.provided(dir, "ftbquests"));
    }
}
