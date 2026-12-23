package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 23.12.2026, тікет #611: клас першого кадру стеку лежить у модулі всередині мода (Polymer на Fabric 26.4). */
public class Ticket611Test {

    private static final String CRASH = "---- Minecraft Crash Report ----\n\nDescription: Unexpected error\n\n"
            + "java.lang.NullPointerException: Cannot invoke \"net.minecraft.world.entity.Entity.level()\" because \"entity\" is null\n"
            + "\tat knot//eu.pb4.polymer.soundpatcher.impl.CoreBridge.getClientSideSoundGroup(CoreBridge.java:22)\n"
            + "\tat knot//net.minecraft.world.item.BlockItem.wrapOperation$cmf000$polymer-sound-patcher$wrapPlaySound(BlockItem.java:1536)\n"
            + "\tat knot//net.minecraft.world.item.BlockItem.place(BlockItem.java:104)\n"
            + "\tat net.fabricmc.loader.impl.launch.knot.KnotClient.main(KnotClient.java:23)\n\n"
            + "A detailed walkthrough of the error, its code path and all known details is as follows:\n";

    private static Instance instance() throws Exception {
        File dir = Files.createTempDirectory("gc-611").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        Instance i = new Instance();
        i.setName("t");
        i.setDir(dir);
        return i;
    }

    private static byte[] zip(Object... parts) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (int i = 0; i < parts.length; i += 2) {
                z.putNextEntry(new ZipEntry((String) parts[i]));
                z.write(parts[i + 1] instanceof byte[] ? (byte[]) parts[i + 1] : ((String) parts[i + 1]).getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static File mod(Instance i, String id, String name) throws Exception {
        File f = new File(i.getDir(), "minecraft/mods/" + id + ".jar");
        byte[] inner = zip("eu/pb4/polymer/soundpatcher/impl/CoreBridge.class", "x");
        Files.write(f.toPath(), zip("fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1\",\"name\":\"" + name + "\"}",
                "META-INF/jars/polymer-sound-patcher.jar", inner));
        return f;
    }

    @Test
    public void moduleInsideMod() throws Exception {
        Instance i = instance();
        File polymer = mod(i, "polymer-bundled", "Polymer");
        File report = new File(i.getDir(), "crash.txt");
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.topFrameMod(i, CRASH, report);
        assertNotNull(d);
        assertEquals("modStack", d.key);
        assertEquals("Polymer", d.modName);
        assertEquals(polymer, d.modFile);
    }

    /** Той самий модуль у двох модах: хто винен, невідомо. */
    @Test
    public void sharedModuleIsNotBlamed() throws Exception {
        Instance i = instance();
        mod(i, "one", "One");
        mod(i, "two", "Two");
        assertNull(CrashAnalyzer.topFrameMod(i, CRASH, new File(i.getDir(), "crash.txt")));
    }
}
