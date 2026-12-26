package com.gummer.launcher.manage;

import com.google.common.io.ByteStreams;
import com.gummer.launcher.util.LevelDat;
import com.gummer.launcher.util.OfflineUuid;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 26.12.2026: світ з одиночної гри на сервер. Що їде, під якими номерами лежать речі власника, і що світ на ПК не змінюється. */
public class WorldToServerTest {

    private static final UUID ANN = UUID.fromString("7944bbbe-601a-47fc-a3f0-d63bb789aa36");
    private static final UUID ZERO = new UUID(0, 0);

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File put(String path, byte[] b) throws IOException {
        File f = new File(tmp.getRoot(), path);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), b);
        return f;
    }

    private static byte[] text(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    /** Файл гравця: номер (int[4]) і досвід. */
    private static byte[] player(UUID id, int xp) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DataOutputStream o = new DataOutputStream(new GZIPOutputStream(out))) {
            o.writeByte(10);
            o.writeUTF("");
            o.writeByte(11);
            o.writeUTF("UUID");
            o.writeInt(4);
            o.writeLong(id.getMostSignificantBits());
            o.writeLong(id.getLeastSignificantBits());
            o.writeByte(3);
            o.writeUTF("XpTotal");
            o.writeInt(xp);
            o.writeByte(0);
        }
        return out.toByteArray();
    }

    private TreeMap<String, byte[]> pack(String world, Set<UUID> to) throws IOException {
        File w = new File(tmp.getRoot(), world), zip = tmp.newFile();
        String sha = WorldToServer.pack(new WorldToServer.World(w, LevelDat.read(new File(w, "level.dat")), 1000), to, zip, p -> { });
        assertEquals(40, sha.length());
        TreeMap<String, byte[]> m = new TreeMap<String, byte[]>();
        try (ZipFile z = new ZipFile(zip)) {
            for (ZipEntry e : Collections.list(z.entries())) {
                try (InputStream in = z.getInputStream(e)) {
                    m.put(e.getName(), ByteStreams.toByteArray(in));
                }
            }
        }
        return m;
    }

    private static byte[] raw(byte[] file) throws IOException {
        return ByteStreams.toByteArray(new GZIPInputStream(new ByteArrayInputStream(file)));
    }

    /** Номер усередині файлу гравця, як його прочитає гра. */
    private static UUID inside(byte[] file) throws IOException {
        byte[] raw = raw(file);
        ByteBuffer b = ByteBuffer.wrap(raw, new String(raw, StandardCharsets.ISO_8859_1).indexOf("UUID") + 8, 16);
        return new UUID(b.getLong(), b.getLong());
    }

    @Test
    public void ownerGetsBothNumbers() {
        Set<UUID> to = WorldToServer.players(" gummer ", "7944bbbe601a47fca3f0d63bb789aa36");
        assertEquals(Arrays.asList(UUID.fromString(OfflineUuid.standard("gummer")), ANN), new ArrayList<UUID>(to));
        assertEquals(1, WorldToServer.players("gummer", null).size());
    }

    @Test
    public void oldWorldCarriesThings() throws Exception {
        UUID old = UUID.fromString(OfflineUuid.legacy("gummer")), now = UUID.fromString(OfflineUuid.standard("gummer"));
        put("w/level.dat", WorldImportTest.level("1.20.1", "forge", old, false));
        put("w/region/r.0.0.mca", new byte[]{1, 2, 3});
        put("w/session.lock", new byte[]{1});
        put("w/data/DistantHorizons.sqlite", new byte[100]);
        put("w/playerdata/" + old + ".dat", player(old, 5));
        File stale = put("w/playerdata/" + now + ".dat", player(now, 1)); // колись зайшов під іншим номером
        put("w/advancements/" + old + ".json", text("{}"));
        put("w/ftbteams/player/" + old + ".snbt", text("id: '" + old + "'"));
        byte[] before = Files.readAllBytes(stale.toPath());
        TreeMap<String, byte[]> m = pack("w", WorldToServer.players("gummer", null));
        assertArrayEquals(new byte[]{1, 2, 3}, m.get("world/region/r.0.0.mca"));
        assertFalse(m.containsKey("world/session.lock"));
        assertFalse(m.containsKey("world/data/DistantHorizons.sqlite"));
        assertEquals(now, inside(m.get("world/playerdata/" + now + ".dat")));
        // саме те, з чим він грав: з level.dat, а не давній файл з тим самим номером
        assertTrue(new String(raw(m.get("world/playerdata/" + now + ".dat")), StandardCharsets.ISO_8859_1).contains("Health"));
        assertNotNull(m.get("world/advancements/" + now + ".json"));
        assertEquals("id: '" + now + "'", new String(m.get("world/ftbteams/player/" + now + ".snbt"), StandardCharsets.UTF_8));
        assertArrayEquals("світ на комп'ютері не змінено", before, Files.readAllBytes(stale.toPath()));
    }

    @Test
    public void newLayoutAndZeroOwner() throws Exception {
        UUID now = UUID.fromString(OfflineUuid.standard("gummer"));
        put("n/level.dat", WorldImportTest.level("26.3", "fabric", ANN, true));
        put("n/players/data/" + ANN + ".dat", player(ANN, 7));
        put("n/players/stats/" + ANN + ".json", text("{}"));
        TreeMap<String, byte[]> m = pack("n", WorldToServer.players("gummer", ANN.toString()));
        assertEquals(now, inside(m.get("world/players/data/" + now + ".dat")));
        assertEquals(ANN, inside(m.get("world/players/data/" + ANN + ".dat")));
        assertNotNull(m.get("world/players/stats/" + now + ".json"));
        assertFalse(m.containsKey("world/playerdata/" + now + ".dat"));

        put("z/level.dat", WorldImportTest.level("1.19.3", "fabric", ZERO, false));
        put("z/stats/" + ZERO + ".json", text("{}"));
        m = pack("z", WorldToServer.players("gummer", null));
        assertEquals(now, inside(m.get("world/playerdata/" + now + ".dat")));
        assertNotNull(m.get("world/stats/" + now + ".json"));
    }

    /** Світ 26.x, перенесений на інший акаунт: номер у файлі гравця теж новий, інакше гра зберегла б прогрес під старим. */
    @Test
    public void importedPlayerFileHasTheNewNumberInside() throws Exception {
        UUID now = UUID.fromString(OfflineUuid.standard("gummer"));
        put("i/level.dat", WorldImportTest.level("26.3", "fabric", ANN, true));
        put("i/players/data/" + ANN + ".dat", player(ANN, 7));
        File w = new File(tmp.getRoot(), "i");
        assertTrue(WorldImport.adopt(w, now, "gummer"));
        assertEquals(now, inside(Files.readAllBytes(new File(w, "players/data/" + now + ".dat").toPath())));
        assertEquals(now, LevelDat.read(new File(w, "level.dat")).owner);
    }
}
