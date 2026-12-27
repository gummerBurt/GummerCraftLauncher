/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.google.common.io.ByteStreams;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * 15.12.2026 (перенос окремого світу): що записано в {@code level.dat} світу Java Edition: версія гри, модлоадер, моди,
 * чий це світ. Перевірено на справжніх світах 1.16.5-26.3 (Forge, NeoForge, Fabric):
 * <ul>
 * <li>версія: {@code Data.Version.Name} (є з 1.9);</li>
 * <li>модлоадер: корінь {@code fml}/{@code FML} (Forge, NeoForge), {@code Data.ServerBrands}, {@code DataPacks};</li>
 * <li>моди: {@code fml.LoadingModList} ({@code FML.ModList} до 1.13); які з них додають блоки чи предмети, видно з
 * {@code fml.Registries} (у NeoForge 1.21 цього вже немає);</li>
 * <li>власник: {@code Data.Player.UUID}, а з 26.1 {@code Data.singleplayer_uuid}.</li>
 * </ul>
 */
public final class LevelDat {

    private static final int MAX = 256 * 1024 * 1024;

    /** Назва світу, як її дав гравець, або null. */
    public String name;
    /** Версія гри («1.20.1»), або null: світ старіший за 1.9. */
    public String version;
    /** vanilla, fabric, quilt, forge, neoforge або null: не видно. */
    public String loader;
    /** Id модів світу (без гри і модлоадера). Для Fabric порожньо: він їх у світ не пише. */
    public final Set<String> mods = new LinkedHashSet<String>();
    /** Чи це лише моди з блоками чи предметами (інакше всі моди, і частина світу не потрібна). */
    public boolean contentOnly;
    /** UUID власника одиночного світу, або null. */
    public UUID owner;
    /** Те саме, але і нульовий: так записували гравця без акаунта деякі лаунчери, і його файли звуться нулями. */
    public UUID player;
    /** Складність (peaceful, easy, normal, hard) і режим гри (survival, creative, adventure, spectator) або порожньо. */
    public String difficulty = "", mode = "";
    public boolean hardcore;

    private byte[] raw;
    private final List<Integer> ownerAt = new ArrayList<Integer>();
    private int mostAt = -1, leastAt = -1, playerAt = -1, playerEnd = -1;

    private LevelDat() {
    }

    public static LevelDat read(File f) throws IOException {
        try (InputStream in = Files.newInputStream(f.toPath())) {
            return read(in);
        }
    }

    /** Не NBT (світ Bedrock, нулі після збою): IOException. */
    public static LevelDat read(InputStream in) throws IOException {
        BufferedInputStream b = new BufferedInputStream(in);
        b.mark(4);
        int x = b.read(), y = b.read();
        b.reset();
        if (x != 0x1f || y != 0x8b) throw new IOException("level.dat is not a Java Edition world");
        LevelDat l = new LevelDat();
        l.raw = ByteStreams.toByteArray(ByteStreams.limit(new GZIPInputStream(b), MAX));
        try {
            ByteBuffer n = ByteBuffer.wrap(l.raw);
            if (n.get() != 10) throw new IOException("level.dat: no root");
            string(n);
            l.fill(asMap(l.value(n, 10, "", 0)));
        } catch (java.nio.BufferUnderflowException | IllegalArgumentException e) {
            throw new IOException("level.dat is damaged", e);
        }
        return l;
    }

    private void fill(Map<String, Object> root) {
        Map<String, Object> d = asMap(root.get("Data"));
        name = str(d.get("LevelName"));
        version = str(asMap(d.get("Version")).get("Name"));
        Set<String> brands = new LinkedHashSet<String>();
        for (Object o : asList(d.get("ServerBrands"))) brands.add(String.valueOf(o).toLowerCase(Locale.ROOT));
        Object fmlTag = root.containsKey("fml") ? root.get("fml") : root.get("FML");
        Map<String, Object> fml = asMap(fmlTag);
        boolean fabricPack = false;
        for (Object o : asList(asMap(d.get("DataPacks")).get("Enabled"))) if ("fabric".equals(o) || String.valueOf(o).startsWith("fabric-")) fabricPack = true;
        if (fmlTag != null) loader = brands.contains("neoforge") ? "neoforge" : "forge";
        else if (brands.contains("quilt")) loader = "quilt";
        else if (fabricPack || brands.contains("fabric")) loader = "fabric";
        else if (brands.contains("neoforge")) loader = "neoforge";
        else if (brands.contains("forge")) loader = "forge";
        else if (version != null && (brands.isEmpty() || brands.contains("vanilla"))) loader = "vanilla";

        Object list = fml.containsKey("LoadingModList") ? fml.get("LoadingModList") : fml.get("ModList");
        for (Object o : asList(list)) addMod(str(asMap(o).get("ModId")));
        Set<String> content = new LinkedHashSet<String>();
        for (Map.Entry<String, Object> e : asMap(fml.get("Registries")).entrySet()) {
            if (!e.getKey().matches("minecraft:(blocks?|items?)")) continue;
            for (Object o : asList(asMap(e.getValue()).get("ids"))) {
                String k = str(asMap(o).get("K"));
                int c = k == null ? -1 : k.indexOf(':');
                if (c > 0) content.add(k.substring(0, c).toLowerCase(Locale.ROOT));
            }
        }
        if (!content.isEmpty()) {
            contentOnly = true;
            mods.clear();
            for (String id : content) addMod(id);
        }
        if (mostAt >= 0 && leastAt >= 0 && owner == null) {
            owner = new UUID(ByteBuffer.wrap(raw).getLong(mostAt), ByteBuffer.wrap(raw).getLong(leastAt));
        }
        player = owner;
        if (owner != null && owner.getMostSignificantBits() == 0 && owner.getLeastSignificantBits() == 0) owner = null;
        Map<String, Object> hard = asMap(d.get("difficulty_settings")); // з 26.1
        Object level = hard.containsKey("difficulty") ? hard.get("difficulty") : d.get("Difficulty");
        difficulty = level instanceof Integer ? pick(DIFFICULTIES, (Integer) level) : java.util.Arrays.asList(DIFFICULTIES).contains(level) ? (String) level : "";
        mode = d.get("GameType") instanceof Integer ? pick(MODES, (Integer) d.get("GameType")) : "";
        hardcore = Integer.valueOf(1).equals(hard.containsKey("hardcore") ? hard.get("hardcore") : d.get("hardcore"));
    }

    private static final String[] DIFFICULTIES = {"peaceful", "easy", "normal", "hard"}, MODES = {"survival", "creative", "adventure", "spectator"};

    private static String pick(String[] of, int i) {
        return i >= 0 && i < of.length ? of[i] : "";
    }

    /**
     * 26.12.2026 (світ на сервер): речі власника з цього світу файлом гравця {@code to}, або null: з 26.1 вони лежать
     * окремим файлом, а не тут. До 26.1 одиночна гра бере власника саме звідси, а {@code playerdata} може бути старішою.
     */
    public byte[] playerFile(UUID to) throws IOException {
        if (playerAt < 0) return null;
        byte[] b = new byte[3 + playerEnd - playerAt];
        b[0] = 10;
        System.arraycopy(raw, playerAt, b, 3, playerEnd - playerAt);
        return owned(b, to);
    }

    /**
     * Файл гравця ({@code <uuid>.dat}) з номером {@code to} всередині. Перейменувати мало: гра бере номер з файлу і під ним
     * зберігає, тож прогрес пішов би в інший файл, а наступного разу відкрився б старий (перевірено на коді 26.3).
     */
    public static byte[] playerFile(File f, UUID to) throws IOException {
        byte[] b = Files.readAllBytes(f.toPath());
        if (b.length > 2 && (b[0] & 0xff) == 0x1f && (b[1] & 0xff) == 0x8b) {
            b = ByteStreams.toByteArray(ByteStreams.limit(new GZIPInputStream(new ByteArrayInputStream(b)), MAX));
        }
        return owned(b, to);
    }

    private static byte[] owned(byte[] file, UUID to) throws IOException {
        LevelDat l = new LevelDat();
        l.raw = file;
        try {
            ByteBuffer n = ByteBuffer.wrap(file);
            if (n.get() != 10) throw new IOException("player data: no root");
            string(n);
            l.value(n, 10, "/Data/Player", 0);
        } catch (java.nio.BufferUnderflowException | IllegalArgumentException e) {
            throw new IOException("player data is damaged", e);
        }
        return l.withOwner(to);
    }

    private void addMod(String id) {
        if (id == null) return;
        String s = id.toLowerCase(Locale.ROOT);
        if (s.equals("minecraft") || s.equals("forge") || s.equals("neoforge") || s.equals("fml") || s.equals("mcp") || s.equals("c")) return;
        mods.add(s);
    }

    /** Переписати UUID власника в {@code f} на {@code to} (довжина та сама, решта байтів без змін). */
    public void writeOwner(File f, UUID to) throws IOException {
        if (ownerAt.isEmpty() && (mostAt < 0 || leastAt < 0)) return;
        Files.write(f.toPath(), withOwner(to));
        owner = to;
    }

    private byte[] withOwner(UUID to) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(raw);
        for (int at : ownerAt) {
            b.putLong(at, to.getMostSignificantBits());
            b.putLong(at + 8, to.getLeastSignificantBits());
        }
        if (mostAt >= 0 && leastAt >= 0) {
            b.putLong(mostAt, to.getMostSignificantBits());
            b.putLong(leastAt, to.getLeastSignificantBits());
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream z = new GZIPOutputStream(out)) {
            z.write(raw);
        }
        return out.toByteArray();
    }

    // ------------------------------------------------------------------ NBT

    private static String string(ByteBuffer b) {
        byte[] s = new byte[b.getShort() & 0xffff];
        b.get(s);
        return new String(s, StandardCharsets.UTF_8);
    }

    private Object value(ByteBuffer b, int type, String path, int depth) throws IOException {
        if (depth > 512) throw new IOException("level.dat: too deep");
        switch (type) {
            case 1:
                return (int) b.get();
            case 2:
                return (int) b.getShort();
            case 3:
                return b.getInt();
            case 4:
                if (path.equals("/Data/Player/UUIDMost")) mostAt = b.position();
                if (path.equals("/Data/Player/UUIDLeast")) leastAt = b.position();
                return b.getLong();
            case 5:
                return b.getFloat();
            case 6:
                return b.getDouble();
            case 7:
                skip(b, 1);
                return null;
            case 8:
                return string(b);
            case 9: {
                int t = b.get(), n = b.getInt();
                List<Object> l = new ArrayList<Object>();
                if (n > 0 && t == 0) throw new IOException("level.dat: bad list");
                for (int i = 0; i < n; i++) l.add(value(b, t, path + "[]", depth + 1));
                return l;
            }
            case 10: {
                if (path.equals("/Data/Player")) playerAt = b.position();
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                for (int t; (t = b.get()) != 0; ) {
                    String k = string(b);
                    m.put(k, value(b, t, path + "/" + k, depth + 1));
                }
                if (path.equals("/Data/Player")) playerEnd = b.position();
                return m;
            }
            case 11: {
                boolean own = path.equals("/Data/Player/UUID") || path.equals("/Data/singleplayer_uuid");
                if (own && b.getInt(b.position()) == 4) {
                    ownerAt.add(b.position() + 4);
                    owner = new UUID(b.getLong(b.position() + 4), b.getLong(b.position() + 12));
                }
                skip(b, 4);
                return null;
            }
            case 12:
                skip(b, 8);
                return null;
            default:
                throw new IOException("level.dat: unknown tag " + type);
        }
    }

    private static void skip(ByteBuffer b, int size) throws IOException {
        long n = (long) b.getInt() * size;
        if (n < 0 || n > b.remaining()) throw new IOException("level.dat: bad array");
        b.position(b.position() + (int) n);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : java.util.Collections.<String, Object>emptyMap();
    }

    private static List<?> asList(Object o) {
        return o instanceof List ? (List<?>) o : java.util.Collections.emptyList();
    }

    private static String str(Object o) {
        return o instanceof String && !((String) o).trim().isEmpty() ? Json.noHtml((String) o) : null;
    }
}
