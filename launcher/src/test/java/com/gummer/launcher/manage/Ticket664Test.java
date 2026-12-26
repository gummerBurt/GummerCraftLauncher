package com.gummer.launcher.manage;

import com.gummer.launcher.modrinth.MrpackPacks;
import com.skcraft.launcher.Instance;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 25.12.2026, тікет #664: клієнт BatMod у .minecraft (json без inheritsFrom, jar старої гри без version.json). */
public class Ticket664Test {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static byte[] cls(String... words) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DataOutputStream o = new DataOutputStream(b);
        o.writeInt(0xCAFEBABE);
        o.writeInt(51);
        o.writeShort(words.length + 3);
        o.writeByte(5); // long: два місця в таблиці
        o.writeLong(7);
        for (String w : words) {
            o.writeByte(1);
            o.writeUTF(w);
        }
        return b.toByteArray();
    }

    /** @param classes скільки класів гри знають її версію; 0: jar без версії */
    private File dot(int classes) throws Exception {
        File dot = tmp.newFolder(), v = new File(dot, "versions/BatMod");
        assertTrue(v.mkdirs());
        Files.write(new File(dot, "launcher_profiles.json").toPath(),
                "{\"profiles\":{\"a\":{\"name\":\"BatMod\",\"lastVersionId\":\"BatMod\"}}}".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(v, "BatMod.json").toPath(), "{\"id\":\"BatMod\",\"libraries\":[]}".getBytes(StandardCharsets.UTF_8));
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(new File(v, "BatMod.jar").toPath()))) {
            for (int i = 0; i < 5; i++) {
                z.putNextEntry(new ZipEntry("a" + i + ".class"));
                z.write(i < classes ? cls("x", "1.8.9", i == 0 ? "1.7" : "y") : cls("x", "1.8.9 beta"));
                z.closeEntry();
            }
        }
        return dot;
    }

    private static LauncherImport.Found only(File dot) {
        List<LauncherImport.Found> l = new ArrayList<LauncherImport.Found>();
        LauncherImport.scanDotMinecraft(dot, l);
        assertEquals(1, l.size());
        return l.get(0);
    }

    @Test
    public void versionComesFromOldClasses() throws Exception {
        LauncherImport.Found f = only(dot(5));
        assertEquals("1.8.9", f.mc);
        assertEquals("BatMod", f.title);
        assertNull(f.problem);
    }

    @Test
    public void nameIsNotAVersion() throws Exception {
        assertEquals("noVersion", only(dot(0)).problem);
        assertEquals("двох класів мало", "noVersion", only(dot(2)).problem);
    }

    @Test
    public void brokenImportIsHealed() throws Exception {
        File dir = tmp.newFolder();
        Files.write(new File(dir, MrpackPacks.INFO).toPath(), ("{\"name\":\"BatMod\",\"mc\":\"BatMod\",\"loader\":\"vanilla\",\"importedPath\":\""
                + dot(5).getAbsolutePath().replace(File.separatorChar, '/') + "\"}").getBytes(StandardCharsets.UTF_8));
        Instance i = new Instance();
        i.setName("mrpack-batmod");
        i.setDir(dir);
        assertEquals("1.8.9", LauncherImport.healVersion(i));
        assertEquals("1.8.9", MrpackPacks.mcOf(i));
    }
}
