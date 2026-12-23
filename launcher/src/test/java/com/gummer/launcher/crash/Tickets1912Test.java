package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 19.12.2026: тікети #496 і #497 (Intel HD Graphics 3000, Fabric 26.4.1). Vulkan немає, гра переходить на OpenGL і
 * закривається одразу після створення пристрою, без звіту про збій і без рядка WGL. Вікно вильоту має пояснити, що
 * HD 2000/3000 не тягне Minecraft 1.17+, а не радити оновити драйвер.
 */
public class Tickets1912Test {

    static final String LOG496 = "[01:11:35] [main/INFO]: Found graphics adapter: AdapterInfo{vendor=INTEL, description='Intel(R) HD Graphics 3000', adapterType=0x0000000B, openglIcdFilePath='ig4icd64.dll', openglIcdVersion=9.17.10.4459}\n"
            + "[01:11:36] [main/WARN]: Failed to load Vulkan loader\n"
            + "java.lang.UnsatisfiedLinkError: Failed to locate library: vulkan-1.dll\n"
            + "[01:12:01] [Render thread/INFO]: Backend library: LWJGL version 3.4.3-snapshot\n"
            + "[01:12:01] [Render thread/INFO]: SDL [SYSTEM]: App name: Minecraft\n"
            + "[01:12:01] [Render thread/INFO]: SDL [SYSTEM]: App version: 26.4.1\n"
            + "[01:12:01] [Render thread/ERROR]: Failed to create backend Vulkan\n"
            + "com.mojang.renderpearl.api.device.BackendCreationException: Vulkan loader library is missing\n"
            + "\tat knot//com.mojang.renderpearl.backend.vulkan.VulkanBackend.loadLibrary(VulkanBackend.java:73)\n"
            + "\tat knot//net.minecraft.client.Minecraft.<init>(Minecraft.java:522)\n"
            + "[01:12:01] [Render thread/WARN]: Debug labels unavailable: neither KHR_debug nor EXT_debug_label are supported\n"
            + "FATAL ERROR in native method: [LWJGL] Thread[#3,Render thread,5,main]: No context is current or a function that is not available in the current context was called. The JVM will abort execution.\n"
            + "\tat org.lwjgl.opengl.GL30C.nglGenFramebuffers(Native Method)\n"
            + "\tat com.mojang.renderpearl.backend.opengl.GlCommandEncoder.<init>(GlCommandEncoder.java:64)\n"
            + "\tat com.mojang.renderpearl.backend.opengl.GlDevice.<init>(GlDevice.java:160)\n";

    @Test
    public void ticket496() throws Exception {
        File dir = Files.createTempDirectory("gc-1912").toFile();
        assertTrue(new File(dir, "minecraft").mkdirs());
        Instance i = new Instance();
        i.setName("26.4.1-mods");
        i.setDir(dir);
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, LOG496, 1);
        assertNotNull(d);
        System.out.println("ticket496: key=" + d.key + " sandy=" + d.sandyBridge + " game=" + d.gameVersion);
        assertEquals("driver", d.key);
        assertTrue(d.sandyBridge);
        assertEquals("26.4.1", d.gameVersion);
    }

    /** #618 (RX 580, Fabric 26.4): «Графічний API» = OpenGL, драйвер не дав контексту: порада «не відповів» і шлях назад на Vulkan. */
    @Test
    public void ticket618() throws Exception {
        String log = "[22:16:58] [Render thread/INFO]: SDL [SYSTEM]: App version: 26.4\n"
                + "FATAL ERROR in native method: [LWJGL] Thread[#3,Render thread,5,main]: No context is current or a function that is not available in the current context was called. The JVM will abort execution.\n"
                + "\tat org.lwjgl.opengl.GL30C.nglGenFramebuffers(Native Method)\n"
                + "\tat com.mojang.renderpearl.backend.opengl.GlDevice.<init>(GlDevice.java:160)\n"
                + "\tat com.mojang.renderpearl.backend.opengl.GlBackend.createDevice(GlBackend.java:73)\n";
        File dir = Files.createTempDirectory("gc-1912").toFile();
        assertTrue(new File(dir, "minecraft").mkdirs());
        Instance i = new Instance();
        i.setName("fabric-26.4");
        i.setDir(dir);
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, log, 1);
        assertEquals("driver", d.key);
        assertTrue(d.noGl && !d.glForced && !d.sandyBridge);
        CrashAnalyzer.useOpenGl(new File(i.getContentDir(), "options.txt"));
        d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, log, 1);
        assertTrue(d.noGl && d.glForced);
    }

    static void jar(File f, String cls, String body) throws Exception {
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(f))) {
            z.putNextEntry(new java.util.zip.ZipEntry(cls));
            z.write(body.getBytes("UTF-8"));
            z.closeEntry();
        }
    }

    /**
     * #502 (NeoForge 1.21.1, TaCZ): MixinTransformerError з ClassMetadataNotFoundException на клас Sable. Міксин аддона
     * tacz_aero_compat посилається на Sable, якого немає. Сам TaCZ теж згадує Sable, але не в міксині: винен аддон.
     */
    @Test
    public void ticket502() throws Exception {
        File dir = Files.createTempDirectory("gc-1912-502").toFile();
        File mods = new File(dir, "minecraft/mods");
        assertTrue(mods.mkdirs());
        jar(new File(mods, "tacz-neoforge-1.21.1-1.2.0-hotfix2.jar"), "com/tacz/guns/compat/sable/SableCompatImpl.class",
                "....dev/ryanhcode/sable/sublevel/SubLevel....");
        jar(new File(mods, "tacz_aero_compat-1.8.0.jar"), "com/animenkin/taczaerocompat/mixin/BulletHoleParticleMixin.class",
                "..Lorg/spongepowered/asm/mixin/Mixin;..dev/ryanhcode/sable/sublevel/SubLevel..");
        Instance i = new Instance();
        i.setName("tacz");
        i.setDir(dir);
        String log = "[14:00:28] [Render thread/ERROR] [ne.ne.fm.ja.FMLModContainer/]: Exception caught during firing event: An unexpected critical error was encountered\n"
                + "org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered\n"
                + "\tat TRANSFORMER/tacz@1.2.0-hotfix2/com.tacz.guns.client.init.ParticleFactoryRegistry.onRegisterParticleFactory(ParticleFactoryRegistry.java:15)\n"
                + "\tat TRANSFORMER/neoforge@21.1.268/net.neoforged.neoforge.client.ClientHooks.onRegisterParticleProviders(ClientHooks.java:735)\n"
                + "Caused by: org.spongepowered.asm.mixin.throwables.ClassMetadataNotFoundException: dev.ryanhcode.sable.sublevel.SubLevel\n"
                + "\tat MC-BOOTSTRAP/org.spongepowered.mixin@0.16.4+mixin.0.8.7/org.spongepowered.asm.mixin.transformer.MixinTargetContext.transformSingleDescriptor(MixinTargetContext.java:1016)\n";
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, log, 1);
        assertNotNull(d);
        System.out.println("ticket502: key=" + d.key + " detail=" + d.detail + " action=" + d.action);
        assertEquals("modClassMissing", d.key);
        assertTrue(d.detail, d.detail.contains("tacz_aero_compat") && d.detail.endsWith("→ sable"));
        assertEquals(CrashAnalyzer.Action.DISABLE_MOD, d.action);
    }
}
