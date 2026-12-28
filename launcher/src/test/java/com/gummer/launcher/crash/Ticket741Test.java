package com.gummer.launcher.crash;

import com.gummer.launcher.manage.PreLaunchCheck;
import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 28.12.2026, тікет #741: Palladium (Mr.Toad) і ToadLib 1.3.5S-3 на Forge 1.20.1, гра закривається до вікна. */
public class Ticket741Test {
    private static final String CONSOLE = "[21:15:41] [main/INFO] [MixinExtras|Service/]: Initializing MixinExtras via com.llamalad7.mixinextras.service.MixinExtrasServiceImpl(version=0.5.3).\n"
            + "Exception in thread \"main\" java.lang.RuntimeException: java.lang.reflect.InvocationTargetException\n"
            + "\tat MC-BOOTSTRAP/cpw.mods.modlauncher@10.0.9/cpw.mods.modlauncher.Launcher.run(Launcher.java:108)\n"
            + "Caused by: java.lang.reflect.InvocationTargetException\n"
            + "\tat java.base/jdk.internal.reflect.NativeMethodAccessorImpl.invoke0(Native Method)\n"
            + "\t... 7 more\n"
            + "Caused by: java.lang.NoSuchMethodError: 'com.mr_toad.lib.api.config.entry.ConfigEntry com.mr_toad.lib.api.config.entry.BoolEntry.withWarning(com.mr_toad.lib.api.config.util.HighlightWarning)'\n"
            + "\tat TRANSFORMER/mr_toad_palladium@1.1.6.1/com.mr_toad.palladium.core.config.PalladiumConfig.<init>(PalladiumConfig.java:38)\n"
            + "\tat TRANSFORMER/mr_toad_palladium@1.1.6.1/com.mr_toad.palladium.core.Palladium.<clinit>(Palladium.java:37)\n"
            + "\tat TRANSFORMER/minecraft@1.20.1/net.minecraft.client.main.Main.main(Main.java:60)\n"
            + "\t... 15 more\n";

    private static void jar(File mods, String file, String id, String name, String version, String deps, String cls) throws Exception {
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(new File(mods, file)))) {
            z.putNextEntry(new ZipEntry("META-INF/mods.toml"));
            z.write(("modLoader=\"javafml\"\nloaderVersion=\"[46, 50)\"\nlicense=\"x\"\n[[mods]]\nmodId=\"" + id + "\"\nversion=\"" + version
                    + "\"\ndisplayName=\"" + name + "\"\n" + deps).getBytes("UTF-8"));
            z.closeEntry();
            z.putNextEntry(new ZipEntry(cls));
            z.closeEntry();
        }
    }

    private static Instance build(String toadLib) throws Exception {
        File dir = Files.createTempDirectory("gc-741").toFile();
        File mods = new File(dir, "minecraft/mods");
        assertTrue(mods.mkdirs());
        Files.write(new File(dir, "mrpack.json").toPath(), "{\"loader\":\"forge\",\"loaderVersion\":\"47.4.32\",\"mc\":\"1.20.1\"}".getBytes("UTF-8"));
        jar(mods, "Palladium-1.20-1.20.2-1.1.6.2.jar", "mr_toad_palladium", "Palladium", "1.1.6.1",
                "[[dependencies.mr_toad_palladium]]\nmodId=\"toadlib\"\nmandatory=true\nversionRange=\"[1.2.2, )\"\nordering=\"NONE\"\nside=\"BOTH\"\n",
                "com/mr_toad/palladium/core/config/PalladiumConfig.class");
        jar(mods, "palladium-4.5.11+1.20.1-forge.jar", "palladium", "Palladium", "4.5.11", "", "net/threetag/palladium/Palladium.class");
        jar(mods, "ToadLib-1.20.1.jar", "toadlib", "ToadLib", toadLib, "", "com/mr_toad/lib/api/config/entry/BoolEntry.class");
        Instance i = new Instance();
        i.setName("mrpack-741");
        i.setDir(dir);
        return i;
    }

    /** Звіту гра не написала, є лише консоль. */
    @Test
    public void namesBothMods() throws Exception {
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(build("1.3.5S-2"), System.currentTimeMillis() - 1000, CONSOLE, 1);
        assertEquals("modBreaksMod", d.key);
        assertEquals("Palladium → ToadLib", d.detail);
        assertEquals(CrashAnalyzer.Action.FIX_OTHER_MOD, d.action);
        assertEquals("toadlib", d.depId);
        assertEquals("ToadLib-1.20.1.jar", d.depFile.getName());
        assertEquals("Palladium-1.20-1.20.2-1.1.6.2.jar", d.modFile.getName());
    }

    /** Та сама помилка раніше в лозі, але гру вона не закрила; клас гри чи свій власний клас: не це правило. */
    @Test
    public void onlyFatalAndOnlyOtherMod() throws Exception {
        Instance i = build("1.3.5S-2");
        assertNull(CrashAnalyzer.fatal(CONSOLE.replace("Exception in thread \"main\" ", "")));
        assertNull(CrashAnalyzer.otherModMember(i, null, null));
        assertNull(CrashAnalyzer.otherModMember(i, CONSOLE.replace("com.mr_toad.lib.api.config.entry.BoolEntry.", "net.minecraft.world.level.Level."), null));
        assertNull(CrashAnalyzer.otherModMember(i, CONSOLE.replace("com.mr_toad.lib.api.config.entry.BoolEntry.", "com.mr_toad.palladium.core.config.PalladiumConfig."), null));
        assertNull(CrashAnalyzer.otherModMember(i, CONSOLE.replace("com.mr_toad.lib.api.config.entry.BoolEntry.", "org.unknown.Thing."), null));
    }

    /** До запуску: нова ToadLib не підходить, 1.3.5S і 1.3.5 так. */
    @Test
    public void helperSeesItBeforeLaunch() throws Exception {
        List<PreLaunchCheck.Issue> bad = PreLaunchCheck.find(build("1.3.5S-2"));
        assertEquals(1, bad.size());
        assertEquals(PreLaunchCheck.Kind.WRONG_DEP, bad.get(0).kind);
        assertEquals("ToadLib 1.3.5S-2", bad.get(0).detail);
        assertEquals("1.3.5S", bad.get(0).extra);
        assertTrue(PreLaunchCheck.find(build("1.3.5S")).isEmpty());
        assertTrue(PreLaunchCheck.find(build("1.3.5")).isEmpty());
    }
}
