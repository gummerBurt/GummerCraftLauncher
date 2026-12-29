package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/** 30.12.2026 (тікет #769): Extra Enchantments 2.1.3 для 1.21.1 має зламаний файл даних, і гра падає на створенні світу. */
public class Ticket769Test {

    private static final String CRASH = "---- Minecraft Crash Report ----\nDescription: mouseClicked event handler\n\n"
            + "java.lang.IllegalStateException: Failed to load registries due to above errors\n"
            + "\tat knot//net.minecraft.class_7655.method_45121(class_7655.java:181)\n";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static String log(String pack, String cause) {
        return "[00:56:45] [Render thread/ERROR]: Registry loading errors:\n> Errors in registry minecraft:enchantment:\n"
                + ">> Errors in element enchants:poison_aspect:\n"
                + "java.lang.IllegalStateException: Failed to parse enchants:enchantment/poison_aspect.json from pack " + pack + "\n"
                + "\tat knot//net.minecraft.class_7655.method_45122(class_7655.java:251)\nCaused by: " + cause + "\n";
    }

    private static final String JSON = "com.google.gson.stream.MalformedJsonException: Expected ':' at line 4 column 4";

    private Instance build() throws IOException {
        File mods = new File(tmp.getRoot(), "minecraft/mods");
        mods.mkdirs();
        Instance i = new Instance();
        i.setName("fabric-1.21.1");
        i.setDir(tmp.getRoot());
        mod(mods, "extra-damage-enchantments-2.0.0-1.21.jar", "mr_extra_damageenchantments", "Extra Damage Enchantments");
        mod(mods, "extra_enchantments-2.1.3-1.21.2-1.21.jar", "mr_extra_enchantments", "Extra Enchantments");
        return i;
    }

    private static void mod(File mods, String file, String id, String name) throws IOException {
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(new File(mods, file).toPath()))) {
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write(("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"2.1.3\",\"name\":\"" + name + "\"}").getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
    }

    @Test
    public void namesTheModWithTheBrokenFile() throws Exception {
        Instance i = build();
        for (String pack : new String[]{"mr_extra_enchantments", "mod:mr_extra_enchantments", "mod/mr_extra_enchantments [data]"}) {
            CrashAnalyzer.Diagnosis d = CrashAnalyzer.modBadData(i, log(pack, JSON), CRASH, null);
            assertNotNull(pack, d);
            assertEquals("modBadData", d.key);
            assertEquals("Extra Enchantments", d.modName);
            assertEquals(CrashAnalyzer.Action.DISABLE_MOD, d.action);
            assertEquals("extra_enchantments-2.1.3-1.21.2-1.21.jar", d.modFile.getName());
        }
    }

    @Test
    public void silentWhenItIsNotThisCase() throws Exception {
        Instance i = build();
        assertNull("гра не впала на цьому", CrashAnalyzer.modBadData(i, log("mr_extra_enchantments", JSON), "java.lang.NullPointerException", null));
        assertNull("звіту немає", CrashAnalyzer.modBadData(i, log("mr_extra_enchantments", JSON), null, null));
        assertNull("датапак світу, а не мод", CrashAnalyzer.modBadData(i, log("file/my.zip", JSON), CRASH, null));
        String other = log("mr_extra_enchantments", "Failed to get element incision:carrion");
        assertNull("бракує іншого мода", CrashAnalyzer.modBadData(i, other, CRASH, null));
        CrashAnalyzer.Diagnosis missing = CrashAnalyzer.worldDataMissing(other, null);
        assertEquals("incision", missing.modName);
        assertEquals("назва пакета у Fabric без дужок", "mr_extra_enchantments", missing.depName);
    }

    @Test
    public void ownMissingElementIsNotAnAbsentMod() throws Exception {
        String own = log("mr_extra_enchantments", "Failed to get element enchants:frost");
        assertNull(CrashAnalyzer.worldDataMissing(own, null));
        assertEquals("modBadData", CrashAnalyzer.modBadData(build(), own, CRASH, null).key);
    }
}
