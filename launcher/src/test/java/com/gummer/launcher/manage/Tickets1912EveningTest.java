package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.crash.CrashAnalyzer;
import com.skcraft.launcher.Instance;
import org.junit.Assume;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 19.12.2026, тікети #506 (Controlling разом з AdditionZ) і #508 (Fabric API поруч з Quilted Fabric API на Quilt).
 * Змінна середовища GC_JARS_1912: тека зі справжніми jar і логами гравців (508-console.txt, 506-crash.txt), для перевірки
 * вручну; без неї ці два тести пропускаються.
 */
public class Tickets1912EveningTest {

    private static final String QFAPI = "qfapi-7.7.0_qsl-6.3.0_fapi-0.92.2_mc-1.20.1.jar";
    private static final String FAPI = "fabric-api-0.92.13+1.20.1.jar";
    private static final String LOG508 = "Quilt Loader Version: 0.30.2\n-- Error 1 --\nDuplicate mandatory mod ids [fabric-api, fabric]\n"
            + "-- <mods>/" + QFAPI + "\n-- <mods>/" + FAPI + "\n-- Error 2 --\nUnhandled solver error involving the following rules:\n"
            + "optional mod 'fabric-api' (2 sources)\n\t - {QuiltModOption 'quilted_fabric_api' from <mods>/" + QFAPI + "}\n";
    private static final String CRASH506 = "---- Minecraft Crash Report ----\nDescription: mouseClicked event handler\n\n"
            + "java.lang.NullPointerException: Cannot invoke \"net.minecraft.class_364.method_48205(net.minecraft.class_8023)\" because \"$$0\" is null\n"
            + "\tat knot//net.minecraft.class_437.method_48265(class_437.java:183)\n"
            + "\tat knot//net.minecraft.class_6599.method_56131(class_6599.java:562)\n"
            + "\tat knot//net.minecraft.class_437.method_25423(class_437.java:310)\n";

    private static void jar(File f, String entry, String body) throws Exception {
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            z.putNextEntry(new ZipEntry(entry));
            z.write(body.getBytes("UTF-8"));
            z.closeEntry();
        }
    }

    private static Instance build(String name) throws Exception {
        File dir = Files.createTempDirectory("gc-1912e").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        Instance i = new Instance();
        i.setName(name);
        i.setDir(dir);
        return i;
    }

    private static File mods(Instance i) {
        return InstanceMods.modsDir(i);
    }

    private static void fabricApi(Instance i) throws Exception {
        jar(new File(mods(i), FAPI), "fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"fabric-api\",\"name\":\"Fabric API\",\"version\":\"0.92.13+1.20.1\",\"provides\":[\"fabric\"]}");
    }

    private static void qfapi(Instance i) throws Exception {
        jar(new File(mods(i), QFAPI), "quilt.mod.json", "{\"schema_version\":1,\"quilt_loader\":{\"group\":\"org.quiltmc\",\"id\":\"quilted_fabric_api\",\"version\":\"7.7.0\","
                + "\"metadata\":{\"name\":\"Quilted Fabric API\"},\"provides\":[{\"id\":\"fabric-api\",\"version\":\"0.92.2\"},{\"id\":\"fabric\",\"version\":\"0.92.2\"}]}}");
    }

    private static void checkPair(Instance i) {
        PreLaunchCheck.Issue hit = null;
        for (PreLaunchCheck.Issue is : PreLaunchCheck.find(i)) {
            if (is.kind == PreLaunchCheck.Kind.DUPLICATE) {
                assertNull("one issue for the pair", hit);
                hit = is;
            }
        }
        assertNotNull(hit);
        assertTrue(hit.fabricApi);
        assertEquals(1, hit.disable.size());
        assertEquals(FAPI, hit.disable.get(0).name);
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, LOG508, 1);
        assertEquals("packetTwice", d.key);
        assertEquals(CrashAnalyzer.Action.DISABLE_MOD, d.action);
        assertEquals(FAPI, d.modFile.getName());
        assertEquals("Fabric API", d.modName);
        assertEquals(1, PreLaunchCheck.dropFabricApi(i));
        assertTrue(new File(mods(i), FAPI + InstanceMods.DISABLED).isFile());
        assertTrue(new File(mods(i), QFAPI).isFile());
        assertTrue(String.valueOf(PreLaunchCheck.find(i).size()), PreLaunchCheck.find(i).isEmpty());
        assertEquals(0, PreLaunchCheck.dropFabricApi(i));
    }

    @Test
    public void ticket508() throws Exception {
        Instance i = build("quilt-1.20.1");
        fabricApi(i);
        qfapi(i);
        jar(new File(mods(i), "needs.jar"), "fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"needs\",\"name\":\"Needs\",\"version\":\"1.0\",\"depends\":{\"fabric-api\":\"*\"}}");
        checkPair(i);
    }

    @Test
    public void ticket508OneApiStays() throws Exception {
        Instance i = build("quilt-1.20.1");
        fabricApi(i);
        assertEquals(0, PreLaunchCheck.dropFabricApi(i));
        assertTrue(PreLaunchCheck.find(i).isEmpty());
        assertTrue(new File(mods(i), FAPI).isFile());
    }

    @Test
    public void ticket508FabricBuildUntouched() throws Exception {
        Instance i = build("fabric-1.20.1");
        fabricApi(i);
        qfapi(i);
        assertEquals(0, PreLaunchCheck.dropFabricApi(i));
        assertTrue(new File(mods(i), FAPI).isFile());
    }

    @Test
    public void ticket506() throws Exception {
        Instance i = build("fabric-1.21.1");
        File rep = new File(i.getContentDir(), "crash-reports");
        assertTrue(rep.mkdirs());
        Files.write(new File(rep, "crash-2026-12-19_16.27.15-client.txt").toPath(), CRASH506.getBytes("UTF-8"));
        jar(new File(mods(i), "additionz-1.4.1.jar"), "fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"additionz\",\"name\":\"AdditionZ\",\"version\":\"1.4.1\"}");
        CrashAnalyzer.Diagnosis alone = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 5000, "", 1);
        assertFalse("keysScreen".equals(alone.key));
        jar(new File(mods(i), "Controlling.jar"), "fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"controlling\",\"name\":\"Controlling\",\"version\":\"19.0.7\"}");
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 5000, "", 1);
        assertEquals("keysScreen", d.key);
        assertEquals("Controlling", d.modName);
        assertEquals("AdditionZ", d.depName);
        assertEquals(CrashAnalyzer.Action.DISABLE_MOD, d.action);
        assertEquals("Controlling.jar", d.modFile.getName());
    }

    /** Старий список з CDN без AdditionZ отримує її з jar, решта списку лишається з CDN. */
    @Test
    public void ticket506CdnList() throws Exception {
        ObjectMapper m = new ObjectMapper();
        JsonNode jar = m.readTree(ModSets.class.getResourceAsStream("/com/gummer/launcher/manage/mod-sets.json"));
        JsonNode cdn = m.readTree("{\"version\":1,\"sets\":[{\"id\":\"comfort\",\"groups\":[{\"id\":\"keys\",\"pick\":[[\"other\"]],\"same\":[\"controlling\",\"x\"]}]}]}");
        ModSets.mergeSame(cdn, jar);
        JsonNode g = cdn.path("sets").path(0).path("groups").path(0);
        assertEquals("[\"controlling\",\"x\",\"additionz\"]", g.path("same").toString());
        assertEquals("[[\"other\"]]", g.path("pick").toString());
        assertEquals(1, cdn.path("sets").size());
    }

    private static File real() {
        String p = System.getenv("GC_JARS_1912");
        Assume.assumeTrue(p != null && new File(p).isDirectory());
        return new File(p);
    }

    @Test
    public void real508() throws Exception {
        File r = real();
        Instance i = build("quilt-1.20.1");
        for (String n : new String[]{QFAPI, FAPI, "mcwifipnp-1.7.6-1.20.1-quilt.jar"}) {
            Files.copy(new File(r, n).toPath(), new File(mods(i), n).toPath());
        }
        String log = new String(Files.readAllBytes(new File(r, "508-console.txt").toPath()), "UTF-8");
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, log, 1);
        System.out.println("real508: " + d.key + " " + d.modName + " / " + d.depName + " " + d.action + " " + d.modFile);
        assertEquals("packetTwice", d.key);
        checkPair(i);
    }

    @Test
    public void real506() throws Exception {
        File r = real();
        Instance i = build("fabric-1.21.1");
        File rep = new File(i.getContentDir(), "crash-reports");
        assertTrue(rep.mkdirs());
        Files.write(new File(rep, "crash-2026-12-19_16.27.15-client.txt").toPath(), Files.readAllBytes(new File(r, "506-crash.txt").toPath()));
        for (String n : new String[]{"additionz-1.4.1.jar", "controlling.jar"}) Files.copy(new File(r, n).toPath(), new File(mods(i), n).toPath());
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 5000, "", 1);
        System.out.println("real506: " + d.key + " " + d.modName + " / " + d.depName + " " + d.action + " " + d.modFile);
        assertEquals("keysScreen", d.key);
        assertTrue(ModSets.installedIds(i).containsKey("additionz"));
    }
}
