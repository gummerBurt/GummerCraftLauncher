package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.crash.CrashAnalyzer;
import com.gummer.launcher.support.DisconnectReport;
import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 27.12.2026, тікети #711 (мод хоче новіший Forge), #714 (нік з кирилицею), #717 (код мода замість мода). */
public class Tickets2712Test {

    private static final String CTX = "(Lnet/minecraftforge/fml/javafmlmod/FMLJavaModLoadingContext;)V";

    private static JsonNode version(String... files) throws IOException {
        StringBuilder b = new StringBuilder("{\"files\":[");
        for (int i = 0; i < files.length; i++) {
            boolean primary = files[i].startsWith("*");
            b.append(i > 0 ? "," : "").append("{\"filename\":\"").append(primary ? files[i].substring(1) : files[i])
                    .append("\",\"primary\":").append(primary).append('}');
        }
        return new ObjectMapper().readTree(b.append("]}").toString());
    }

    private static String main(String... files) throws IOException {
        JsonNode f = SourcesJar.mainFile(version(files));
        return f == null ? null : f.path("filename").asText();
    }

    @Test
    public void modInsteadOfItsSources() throws Exception {
        assertEquals("forgematica-0.4.3+mc1.21.1.jar", main("*forgematica-0.4.3+mc1.21.1-sources.jar", "forgematica-0.4.3+mc1.21.1.jar"));
        assertEquals("a-1.0.jar", main("a-1.0-javadoc.jar", "a-1.0-dev.jar", "a-1.0.jar"));
        assertEquals("a-1.0.jar", main("a-1.0-sources.jar", "*a-1.0.jar"));
        // звичайний порядок не змінився
        assertEquals("b.jar", main("a.jar", "*b.jar"));
        assertEquals("a.jar", main("a.jar", "b.jar"));
        assertEquals("pack.zip", main("*pack.zip", "a.jar"));
        // іншого файлу немає: який є
        assertEquals("a-dev.jar", main("*a-dev.jar"));
        assertNull(main());
        assertFalse(SourcesJar.auxiliary("open-sources-1.0.jar"));
    }

    private static File jar(File dir, String name, Object... entries) throws IOException {
        File f = new File(dir, name);
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            for (int i = 0; i < entries.length; i += 2) {
                z.putNextEntry(new ZipEntry((String) entries[i]));
                z.write(entries[i + 1] instanceof byte[] ? (byte[]) entries[i + 1] : ((String) entries[i + 1]).getBytes("UTF-8"));
                z.closeEntry();
            }
        }
        return f;
    }

    private static File build(String loader, String version, String game) throws IOException {
        File dir = Files.createTempDirectory("gc-2712").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        assertTrue(new File(dir, "minecraft/crash-reports").mkdirs());
        Files.write(new File(dir, "mrpack.json").toPath(),
                ("{\"loader\":\"" + loader + "\",\"loaderVersion\":\"" + version + "\",\"mc\":\"" + game + "\"}").getBytes("UTF-8"));
        return dir;
    }

    private static Instance instance(File dir) {
        Instance i = new Instance();
        i.setName("mrpack-test-2712");
        i.setDir(dir); i.setLocal(true); i.setInstalled(true);
        return i;
    }

    @Test
    public void installedSourcesAreFound() throws Exception {
        File dir = build("neoforge", "21.1.200", "1.21.1"), mods = new File(dir, "minecraft/mods");
        String toml = "modLoader=\"javafml\"\n[[mods]]\nmodId=\"x\"\nversion=\"1\"\n";
        jar(mods, "x-1.0-sources.jar", "META-INF/neoforge.mods.toml", toml, "a/X.java", "class X {}");
        jar(mods, "y-1.0-dev.jar", "META-INF/neoforge.mods.toml", toml.replace("\"x\"", "\"y\""), "a/Y.class", new byte[]{1});
        jar(mods, "z-1.0.jar", "META-INF/neoforge.mods.toml", toml.replace("\"x\"", "\"z\""), "a/Z.class", new byte[]{1});
        java.util.List<InstanceMods.Mod> found = SourcesJar.find(instance(dir));
        assertEquals(1, found.size());
        assertEquals("x-1.0-sources.jar", found.get(0).file.getName());
    }

    /** Клас мода з конструкторами {@code descs}. */
    private static byte[] modClass(String... descs) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(out);
        d.writeInt(0xCAFEBABE);
        d.writeInt(61);
        d.writeShort(6 + descs.length + 2);
        String[] utf = {"net/mcreator/x/XMod", "java/lang/Object", "<init>", "Lnet/minecraftforge/fml/common/Mod;"};
        for (String s : utf) {
            d.writeByte(1);
            d.writeUTF(s);
        }
        d.writeByte(7);
        d.writeShort(1);
        d.writeByte(5); // long займає два місця
        d.writeLong(7);
        for (String s : descs) {
            d.writeByte(1);
            d.writeUTF(s);
        }
        d.writeShort(1);
        d.writeShort(5);
        d.writeShort(5);
        d.writeShort(0);
        d.writeShort(0);
        d.writeShort(descs.length);
        for (int i = 0; i < descs.length; i++) {
            d.writeShort(1);
            d.writeShort(3);
            d.writeShort(8 + i);
            d.writeShort(0);
        }
        return out.toByteArray();
    }

    private static boolean fits(String forge, String game, String... ctors) throws Exception {
        File dir = build("forge", game + "-" + forge, game), mods = new File(dir, "minecraft/mods");
        File f = jar(mods, "x.jar", "META-INF/mods.toml",
                "modLoader=\"javafml\"\nloaderVersion=\"[43,)\"\n[[mods]]\nmodId=\"x\"\nversion=\"1.0.0\"\n", "net/mcreator/x/XMod.class", modClass(ctors));
        return LoaderVersion.ofModsDir(mods).fits(ModInfo.of(f), mods);
    }

    @Test
    public void contextConstructorNeedsNewerForge() throws Exception {
        assertFalse(fits("43.4.0", "1.19.2", CTX));
        assertTrue(fits("43.4.3", "1.19.2", CTX));
        assertFalse(fits("47.2.0", "1.20.1", CTX));
        assertTrue(fits("47.4.0", "1.20.1", CTX));
        // звичайний конструктор або обидва: підходить будь-який Forge
        assertTrue(fits("43.4.0", "1.19.2", "()V"));
        assertTrue(fits("43.4.0", "1.19.2", CTX, "()V"));
        // гра, про яку не знаємо: не чіпаємо
        assertTrue(fits("40.2.0", "1.18.2", CTX));
    }

    private static CrashAnalyzer.Diagnosis crash(String forge) throws Exception {
        File dir = build("forge", "1.19.2-" + forge, "1.19.2");
        long at = System.currentTimeMillis() - 1000;
        Files.write(new File(dir, "minecraft/crash-reports/crash-2026-12-27_13.16.40-fml.txt").toPath(),
                ("---- Minecraft Crash Report ----\n\nTime: 2026-12-27 13:16:40\nDescription: Mod loading error has occurred\n\n"
                        + "-- MOD auto_mod_forge_ --\nDetails:\n\tFailure message: auto mod forge 1.19.2 (auto_mod_forge_) has failed to load correctly\n"
                        + "\t\tjava.lang.NoSuchMethodException: net.mcreator.automodforge.AutoModForgeMod.<init>()\n"
                        + "\tat net.minecraftforge.fml.javafmlmod.FMLModContainer.constructMod(FMLModContainer.java:70) ~[javafmllanguage-1.19.2-"
                        + forge + ".jar%23269!/:?] {}\n\nMinecraft Version: 1.19.2\n").getBytes("UTF-8"));
        return CrashAnalyzer.analyze(instance(dir), at, "", -1);
    }

    @Test
    public void crashNamesForge() throws Exception {
        CrashAnalyzer.Diagnosis d = crash("43.4.0");
        assertNotNull(d);
        assertEquals("loaderTooOld", d.key);
        assertEquals("forge", d.loader);
        assertEquals("43.4.3", d.loaderNeed);
        d = crash("43.5.2");
        assertTrue(d == null || !"loaderTooOld".equals(d.key));
    }

    private static boolean badNick(String reason) throws Exception {
        File dir = Files.createTempDirectory("gc-714").toFile();
        Files.write(new File(dir, DisconnectReport.FILE_NAME).toPath(), new ObjectMapper().writeValueAsBytes(
                java.util.Collections.singletonMap("reason", reason)));
        return DisconnectReport.take(dir).isBadNick();
    }

    @Test
    public void serverRefusesCyrillicNick() throws Exception {
        assertTrue(badNick("Не вдалося приєднатися до сервера: АНТИБОТ ПЕРЕВІРКА\n\nНажаль ваш нікнейм недійсний"));
        assertFalse(badNick("Сервер знаходиться під атакою"));
    }
}
