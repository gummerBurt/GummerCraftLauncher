package com.gummer.launcher.account;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 20.12.2026: посилання на cdn.modrinth.com без публікації на Modrinth не дає моду довіри. */
public class FriendPackCheckTest {

    private static String hash(String alg, byte[] b) throws Exception {
        StringBuilder s = new StringBuilder();
        for (byte x : MessageDigest.getInstance(alg).digest(b)) s.append(String.format("%02x", x & 0xff));
        return s.toString();
    }

    private static byte[] jar(String entry, String text) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(o)) {
            z.putNextEntry(new ZipEntry(entry));
            z.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return o.toByteArray();
    }

    private static String file(String path, byte[] data) throws Exception {
        return "{\"path\":\"" + path + "\",\"hashes\":{\"sha1\":\"" + hash("SHA-1", data) + "\",\"sha512\":\"" + hash("SHA-512", data)
                + "\"},\"downloads\":[\"https://cdn.modrinth.com/data/AAAAAAAA/versions/BBBBBBBB/x.jar\"]}";
    }

    private static FriendPackCheck.Report run(String files, byte[] served, Set<String> real, Map<File, String> jars, Set<String> out) throws Exception {
        FriendPackCheck.Fetcher f = FriendPackCheck.fetcher;
        FriendPackCheck.Published p = FriendPackCheck.published;
        File dir = Files.createTempDirectory("pack-check").toFile();
        FriendPackCheck.Report r = new FriendPackCheck.Report();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bytes)) {
            FriendPackCheck.fetcher = url -> served;
            FriendPackCheck.published = sha -> {
                Set<String> s = new HashSet<String>(sha);
                s.retainAll(real);
                return s;
            };
            byte[] index = FriendPackCheck.externals(r, jars, dir, new int[1], ("{\"files\":[" + files + "]}").getBytes(StandardCharsets.UTF_8), z, out);
            out.add("index:" + new com.fasterxml.jackson.databind.ObjectMapper().readTree(index).path("files").size());
            z.putNextEntry(new ZipEntry("end"));
        } finally {
            FriendPackCheck.fetcher = f;
            FriendPackCheck.published = p;
            File[] fs = dir.listFiles();
            if (fs != null) for (File x : fs) x.delete();
            dir.delete();
        }
        return r;
    }

    @Test
    public void publishedModStaysALink() throws Exception {
        byte[] mod = jar("a/B.class", "good");
        Map<File, String> jars = new LinkedHashMap<File, String>();
        Set<String> out = new HashSet<String>();
        FriendPackCheck.Report r = run(file("mods/good.jar", mod), mod, Collections.singleton(hash("SHA-1", mod)), jars, out);
        assertTrue(jars.isEmpty());
        assertTrue(r.external.isEmpty());
        assertTrue(out.contains("index:1"));
    }

    @Test
    public void unpublishedCdnFileIsScannedAndLeavesTheIndex() throws Exception {
        byte[] mod = jar("a/B.class", "draft");
        Map<File, String> jars = new LinkedHashMap<File, String>();
        Set<String> out = new HashSet<String>();
        FriendPackCheck.Report r = run(file("mods/sodium.jar", mod), mod, Collections.<String>emptySet(), jars, out);
        assertEquals(1, jars.size());
        assertTrue(out.contains("index:0"));
        assertTrue(out.contains("overrides/mods/sodium.jar"));
        assertEquals(Collections.singletonList("mods/sodium.jar"), r.external);
    }

    @Test
    public void malwareBehindACdnLinkIsFound() throws Exception {
        byte[] mod = jar("dev/neko/nekoclient/X.class", "dev/neko/nekoclient");
        FriendPackCheck.Report r = run(file("mods/lib.jar", mod), mod, Collections.<String>emptySet(), new LinkedHashMap<File, String>(), new HashSet<String>());
        assertFalse(r.malware.isEmpty());
        assertTrue(r.blocked());
    }

    @Test
    public void swappedFileIsDropped() throws Exception {
        byte[] told = jar("a/B.class", "told"), served = jar("a/B.class", "served");
        Map<File, String> jars = new LinkedHashMap<File, String>();
        FriendPackCheck.Report r = run(file("mods/lib.jar", told), served, Collections.<String>emptySet(), jars, new HashSet<String>());
        assertTrue(jars.isEmpty());
        assertEquals(Collections.singletonList("mods/lib.jar"), r.removed);
    }

    @Test
    public void programByLinkIsDropped() throws Exception {
        byte[] x = {1};
        FriendPackCheck.Report r = run(file("mods/run.exe", x), x, Collections.singleton(hash("SHA-1", x)), new LinkedHashMap<File, String>(), new HashSet<String>());
        assertEquals(Collections.singletonList("mods/run.exe"), r.removed);
    }

    @Test
    public void copyWithoutUnknownMods() throws Exception {
        File pack = File.createTempFile("pack", ".mrpack");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(pack.toPath()))) {
            for (String n : new String[]{"modrinth.index.json", "overrides/mods/own.jar", "overrides/mods/known.jar"}) {
                z.putNextEntry(new ZipEntry(n));
                z.write(1);
            }
        }
        FriendPackCheck.Report r = new FriendPackCheck.Report();
        r.clean = pack;
        r.unknown.add(new FriendPackCheck.Unknown("overrides/mods/own.jar", "own.jar", null));
        File safe = r.withoutUnknown();
        try (ZipFile z = new ZipFile(safe)) {
            assertEquals(2, z.size());
            assertTrue(z.getEntry("overrides/mods/own.jar") == null);
        }
        safe.delete();
        pack.delete();
    }

    /** 23.12.2026: файл з ПК: мод за посиланням зникає і з індексу, відомий лишається. */
    @Test
    public void copyWithoutUnknownLinks() throws Exception {
        File pack = File.createTempFile("pack", ".mrpack");
        String index = "{'files':[{'path':'mods/own.jar'},{'path':'mods/known.jar'}]}".replace((char) 39, '"');
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(pack.toPath()))) {
            z.putNextEntry(new ZipEntry("modrinth.index.json"));
            z.write(index.getBytes("UTF-8"));
        }
        FriendPackCheck.Report r = new FriendPackCheck.Report();
        r.clean = pack;
        r.unknown.add(new FriendPackCheck.Unknown("mods/own.jar", "own.jar", null));
        File safe = r.withoutUnknown(File.createTempFile("safe", ".mrpack"));
        try (ZipFile z = new ZipFile(safe)) {
            com.fasterxml.jackson.databind.JsonNode files = new com.fasterxml.jackson.databind.ObjectMapper()
                    .readTree(z.getInputStream(z.getEntry("modrinth.index.json"))).path("files");
            assertEquals(1, files.size());
            assertEquals("mods/known.jar", files.get(0).path("path").asText());
        }
        safe.delete();
        pack.delete();
    }
}
