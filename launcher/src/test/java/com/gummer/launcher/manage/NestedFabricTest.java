package com.gummer.launcher.manage;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 15.12.2026: тікети #425, #426 (Essential і Kotlin) та #418 (моди для 1.20.6 у збірці 1.12.2). */
public class NestedFabricTest {

    private static byte[] jar(Object... nameAndContent) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            for (int i = 0; i < nameAndContent.length; i += 2) {
                z.putNextEntry(new ZipEntry((String) nameAndContent[i]));
                Object c = nameAndContent[i + 1];
                z.write(c instanceof byte[] ? (byte[]) c : ((String) c).getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return b.toByteArray();
    }

    private static String mod(String id, String... jars) {
        StringBuilder s = new StringBuilder("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1.0.0\",\"jars\":[");
        for (int i = 0; i < jars.length; i++) s.append(i > 0 ? "," : "").append("{\"file\":\"").append(jars[i]).append("\"}");
        return s.append("]}").toString();
    }

    private static ModInfo read(byte[] jar) throws IOException {
        File f = File.createTempFile("gc-nested", ".jar");
        f.deleteOnExit();
        Files.write(f.toPath(), jar);
        return ModInfo.of(f);
    }

    /** Будова Essential 1.5.2: Kotlin лежить у jar, якого немає в списку «jars». */
    @Test
    public void unlistedJarOfFabricModGivesOnlyItsOwnId() throws IOException {
        byte[] kotlin = jar("fabric.mod.json", mod("fabric-language-kotlin"));
        byte[] essential = jar("fabric.mod.json", mod("essential", "META-INF/jars/flk.jar"), "META-INF/jars/flk.jar", kotlin);
        byte[] loader = jar("fabric.mod.json", mod("essential-loader"));
        ModInfo m = read(jar("fabric.mod.json", mod("essential-container", "essential-loader.jar"),
                "essential-loader.jar", loader, "essential-748.jar", essential));
        assertTrue(m.provides.contains("essential-container"));
        assertTrue(m.provides.contains("essential-loader"));
        assertTrue(m.provides.contains("essential"));
        assertFalse(m.provides.contains("fabric-language-kotlin"));
    }

    /** Описані вкладені, і вкладені у вкладених (#300: SkyOcean, skyblock-api, hypixel-mod-api), як раніше. */
    @Test
    public void listedJarsAreReadDeep() throws IOException {
        byte[] inner = jar("fabric.mod.json", mod("hypixel-mod-api"));
        byte[] middle = jar("fabric.mod.json", mod("skyblock-api", "i.jar"), "i.jar", inner);
        ModInfo m = read(jar("fabric.mod.json", mod("skyocean", "m.jar"), "m.jar", middle));
        assertTrue(m.provides.contains("skyblock-api"));
        assertTrue(m.provides.contains("hypixel-mod-api"));
    }

    @Test
    public void modernModInLegacyBuild() {
        for (String f : new String[]{"MouseTweaks-forge-mc1.20.6-2.26.jar", "durabilitytooltip-1.2.0-forge-mc1.20.6.jar",
                "ExplorersCompass-1.20.6-1.3.7-forge.jar", "ironfurnaces-1.20.1-4.1.8.jar", "justenoughbreeding-forge-1.20.6-1.6.2.jar",
                "NaturesCompass-1.20.6-1.11.6-forge.jar", "supermartijn642configlib-1.1.8-forge-mc1.20.6.jar"}) {
            assertNotNull(f, PreLaunchCheck.modernTag(f, "1.12.2"));
        }
        for (String f : new String[]{"ironfurnaces_1.12.2_1.3.jar", "AppleSkin-mc1.12-1.0.14.jar", "inventorypets-1.12-2.0.15.jar",
                "jei_1.12.2-4.24.0.1043.jar", "IronBarrels1.12.2-V2.0.zip", "guns_0.15.3_1.12.2.zip", "OptiFine_1.12.2_HD_U_G5.jar",
                "ironchest_1.12.2_7.0.72.847.jar", "Galacticraft-1.12.2-4.0.7.jar", "industrialcraft-2-2.8.222-ex112.jar"}) {
            assertNull(f, PreLaunchCheck.modernTag(f, "1.12.2"));
        }
        assertNull(PreLaunchCheck.modernTag("ironfurnaces-1.20.1-4.1.8.jar", "1.20.6"));
        assertEquals("1.20.6", PreLaunchCheck.modernTag("NaturesCompass-1.20.6-1.11.6-forge.jar", "1.12.2"));
    }
}
