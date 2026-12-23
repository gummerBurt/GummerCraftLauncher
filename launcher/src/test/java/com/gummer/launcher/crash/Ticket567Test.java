package com.gummer.launcher.crash;

import com.gummer.launcher.manage.McRange;
import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 21.12.2026, тікет #567: моду потрібна старша версія залежності, а вікно казало «новіша». */
public class Ticket567Test {
    private static void jar(File mods, String file, String id, String name, String version, String dep, String range) throws Exception {
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(new File(mods, file)))) {
            z.putNextEntry(new ZipEntry("META-INF/mods.toml"));
            String t = "modLoader=\"javafml\"\nloaderVersion=\"[47,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"" + id + "\"\nversion=\"" + version
                    + "\"\ndisplayName=\"" + name + "\"\n";
            if (dep != null) t += "[[dependencies." + id + "]]\nmodId=\"" + dep + "\"\nmandatory=true\nversionRange=\"" + range
                    + "\"\nordering=\"NONE\"\nside=\"BOTH\"\n";
            z.write(t.getBytes("UTF-8"));
            z.closeEntry();
        }
    }

    private static CrashAnalyzer.Diagnosis run(String log) throws Exception {
        File dir = Files.createTempDirectory("gc-567").toFile();
        File mods = new File(dir, "minecraft/mods");
        assertTrue(mods.mkdirs());
        assertTrue(new File(dir, "minecraft/crash-reports").mkdirs());
        jar(mods, "soulslike-weaponry-1.2.4-1.20.1-forge.jar", "soulsweapons", "Marium's Soulslike Weaponry", "1.2.4", "projectile_damage", "[3.2.2+1.20.1]");
        jar(mods, "projectile_damage-forge-3.2.3+1.20.1.jar", "projectile_damage", "Projectile Damage Attribute", "3.2.3+1.20.1", null, null);
        Instance i = new Instance();
        i.setName("mrpack-jojo-s-bizarre-modpack");
        i.setDir(dir);
        long at = System.currentTimeMillis() - 1000;
        Files.write(new File(dir, "minecraft/crash-reports/crash-2026-12-21_18.31.29-fml.txt").toPath(),
                ("---- Minecraft Crash Report ----\n\nDescription: Mod loading error has occurred\n\n" + log).getBytes("UTF-8"));
        return CrashAnalyzer.analyze(i, at, log, -1);
    }

    private static void newer(CrashAnalyzer.Diagnosis d) {
        assertNotNull(d);
        assertEquals("depTooNew", d.key);
        assertEquals(CrashAnalyzer.Action.FIX_OTHER_MOD, d.action);
        assertEquals("Marium's Soulslike Weaponry", d.modName);
        assertEquals("Projectile Damage Attribute", d.depName);
        assertEquals("3.2.3+1.20.1", d.depVersion);
        assertEquals("3.2.2+1.20.1", d.depNeed);
        assertNotNull(d.depFile);
    }

    @Test
    public void crashReport() throws Exception {
        newer(run("-- MOD soulsweapons --\nDetails:\n\tFailure message: Mod soulsweapons requires projectile_damage 3.2.2+1.20.1\n"
                + "\t\tCurrently, projectile_damage is 3.2.3+1.20.1\n"));
    }

    @Test
    public void gameLog() throws Exception {
        newer(run("Missing or unsupported mandatory dependencies:\n\tMod ID: 'projectile_damage', Requested by: 'soulsweapons', "
                + "Expected range: '[3.2.2+1.20.1,3.2.2+1.20.1]', Actual version: '3.2.3+1.20.1'\n"));
    }

    @Test
    public void olderStaysOlder() throws Exception {
        for (String range : new String[]{"[3.3.0,)", "[3.3.0,4.0.0)", "[3.3.0]"}) {
            CrashAnalyzer.Diagnosis d = run("\tMod ID: 'projectile_damage', Requested by: 'soulsweapons', Expected range: '" + range
                    + "', Actual version: '3.2.3+1.20.1'\n");
            assertNotNull(d);
            assertEquals(range, "depTooOld", d.key);
        }
        CrashAnalyzer.Diagnosis up = run("\tMod ID: 'projectile_damage', Requested by: 'soulsweapons', Expected range: '[3.0,3.2)', Actual version: '3.2.3'\n");
        assertEquals("depTooNew", up.key);
        assertEquals("[3.0,3.2)", up.depNeed);
    }
}
