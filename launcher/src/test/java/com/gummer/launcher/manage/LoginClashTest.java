package com.gummer.launcher.manage;

import com.gummer.launcher.crash.CrashAnalyzer;
import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 26.12.2026, тікет #701 (Cobblemon Official Modpack, Fabric 1.21.1): e4mc 6.2.3 і Krypton 0.2.8 разом. */
public class LoginClashTest {
    private static final String REDIRECT = "x Lorg/spongepowered/asm/mixin/injection/Redirect; y";
    private static final String E4MC = "link/e4mc/mixin/ServerLoginPacketListenerImplMixin.class";
    private static final String KRYPTON = "me/steinborn/krypton/mixin/shared/network/pipeline/encryption/ServerLoginNetworkHandlerMixin.class";
    private static final String CONFLICT = "[21:14:02] [Netty Server IO #1/WARN]: @Redirect conflict. Skipping krypton.mixins.json:shared.network.pipeline.encryption."
            + "ServerLoginNetworkHandlerMixin from mod krypton->@Redirect::onKey$initializeVelocityCipher(I)V with priority 1000, already redirected by "
            + "e4mc.mixins.json:ServerLoginPacketListenerImplMixin from mod e4mc->@Redirect::getCipher(I)V with priority 1000\n";

    private static File mod(File dir, String id, String version, String cls, String body) throws Exception {
        File f = new File(dir, id + "-" + version + ".jar");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write(("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"" + version + "\",\"name\":\"" + id + "\"}").getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            if (cls != null) {
                z.putNextEntry(new ZipEntry(cls));
                z.write(body.getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return f;
    }

    private static Instance build() throws Exception {
        File dir = Files.createTempDirectory("gc-701").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        Files.write(new File(dir, "mrpack.json").toPath(),
                "{\"loader\":\"fabric\",\"loaderVersion\":\"0.18.4\",\"mc\":\"1.21.1\"}".getBytes(StandardCharsets.UTF_8));
        Instance i = new Instance();
        i.setName("mrpack-cobblemon-fabric");
        i.setDir(dir);
        return i;
    }

    private static File mods(Instance i) {
        return new File(i.getDir(), "minecraft/mods");
    }

    @Test
    public void onlyTheRealPair() throws Exception {
        Instance i = build();
        File e4mc = mod(mods(i), "e4mc", "6.2.3", E4MC, REDIRECT);
        assertNull(LoginClash.find(i));
        mod(mods(i), "krypton", "0.3.3", KRYPTON, "без Redirect, як у версії для 26.4");
        assertNull(LoginClash.find(i));
        File krypton = mod(mods(i), "krypton", "0.2.8", KRYPTON, REDIRECT);
        LoginClash.Found f = LoginClash.find(i);
        assertNotNull(f);
        assertEquals(e4mc, f.e4mc);
        assertEquals(krypton, f.krypton);

        FriendPlay.Result r = new FriendPlay.Result();
        FriendPlay.dropHider(i, r);
        assertFalse(e4mc.exists());
        assertTrue(krypton.exists());
        assertEquals(1, r.notes.size());
        assertNull(LoginClash.find(i));
    }

    @Test
    public void candidateIsCheckedBeforeInstall() throws Exception {
        Instance i = build();
        File out = Files.createTempDirectory("gc-701-new").toFile();
        File bad = mod(out, "e4mc", "6.2.3", E4MC, REDIRECT), old = mod(out, "e4mc", "5.5.4", null, null);
        assertNull(ModrinthBrowse.installedDepClash(bad, mods(i), "fabric", "1.21.1"));
        mod(mods(i), "krypton", "0.2.8", KRYPTON, REDIRECT);
        DepRanges.Cond c = ModrinthBrowse.installedDepClash(bad, mods(i), "fabric", "1.21.1");
        assertNotNull(c);
        assertEquals(Boolean.FALSE, c.accepts("6.0.0"));
        assertEquals(Boolean.FALSE, c.accepts("6.2.3"));
        assertEquals(Boolean.TRUE, c.accepts("5.5.4"));
        assertNull(ModrinthBrowse.installedDepClash(old, mods(i), "fabric", "1.21.1"));
        assertTrue(LoginClash.clashes(bad, mods(i)));
        assertFalse(LoginClash.clashes(old, mods(i)));
        // номер з Modrinth: такі версії відкидаються без завантаження
        assertEquals(c, DepRanges.rejecting(java.util.Collections.singletonList(c), DepRanges.modrinthVersion(ModSwap.plainNumber("6.1.1-fabric"), "1.21.1")));
        assertNull(DepRanges.rejecting(java.util.Collections.singletonList(c), DepRanges.modrinthVersion(ModSwap.plainNumber("5.5.4-neoforge"), "1.21.1")));
    }

    /** Гравець вимкнув непридатну версію за порадою лаунчера: «Гра з другом» однаково встановить іншу. */
    @Test
    public void disabledWrongVersionIsNotARefusal() throws Exception {
        Instance i = build();
        File e4mc = mod(mods(i), "e4mc", "6.2.3", E4MC, REDIRECT);
        assertTrue(e4mc.renameTo(new File(mods(i), e4mc.getName() + InstanceMods.DISABLED)));
        assertTrue(FriendPlay.disabledHere(mods(i), "e4mc"));
        mod(mods(i), "krypton", "0.2.8", KRYPTON, REDIRECT);
        assertFalse(FriendPlay.disabledHere(mods(i), "e4mc"));
        assertFalse(FriendPlay.netModOff(i));
        FriendPlay.dropHider(i, new FriendPlay.Result());
        assertEquals(1, mods(i).list().length);
    }

    @Test
    public void crashNamesBothMods() throws Exception {
        Instance i = build();
        File e4mc = mod(mods(i), "e4mc", "6.2.3", E4MC, REDIRECT);
        mod(mods(i), "krypton", "0.2.8", KRYPTON, REDIRECT);
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.analyze(i, System.currentTimeMillis(), CONFLICT, -805306369);
        assertEquals("loginClash", d.key);
        assertEquals(CrashAnalyzer.Action.FIX_OTHER_MOD, d.action);
        assertEquals(e4mc, d.depFile);
        assertEquals("6.2.3", d.depVersion);

        // інша причина у звіті про збій: пара ні до чого
        File reports = new File(i.getDir(), "minecraft/crash-reports");
        assertTrue(reports.mkdirs());
        File crash = new File(reports, "crash-2026-12-26_21.15.00-client.txt");
        Files.write(crash.toPath(), "---- Minecraft Crash Report ----\nDescription: Rendering\n\njava.lang.OutOfMemoryError: Java heap space\n".getBytes(StandardCharsets.UTF_8));
        assertNotEquals("loginClash", CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, CONFLICT, 1).key);
        Files.write(crash.toPath(), "---- Minecraft Crash Report ----\nDescription: Exception in server tick loop\n\njava.lang.IllegalStateException: Multiple servers running at once is not supported!\n".getBytes(StandardCharsets.UTF_8));
        assertEquals("loginClash", CrashAnalyzer.analyze(i, System.currentTimeMillis() - 1000, CONFLICT, 1).key);
    }
}
