/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.account;

import com.gummer.launcher.account.ServerAccount.Target;
import lombok.extern.java.Log;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;

/**
 * 30.11.2026 (власник: «в повідомленнях нехай аватаркою буде мініатюра голови скіна, а якої - щоб гравець міг сам обрати
 * в "мій аккаунт"»): обличчя зі скіна друга (8x8 з шаром капюшона) для аватарки в «Друзях» і «Повідомленнях».
 *
 * <p>Скін береться з того сервера скінів, який друг обрав ({@link Friends.Friend#avatar}: {@code gc} GummerCraft, {@code dz}
 * StalDayZ); не обрав: GummerCraft, якщо там є свій скін, інакше StalDayZ. Без свого скіна сервер віддає стандартного
 * Стіва з кодом 200 (перевірено 30.11: обидва сервери віддають однакові байти), тож «скіна немає» визначається порівнянням
 * зі Стівом, якого віддає вигаданий UUID. Немає скіна ніде: null, і лаунчер малює літеру ніку, як раніше.</p>
 *
 * <p>Читання ({@link #face}) без мережі: що не готове, ставиться в чергу одного фонового потоку, а по готовності
 * {@link #addListener слухачі} перемальовують вікно. Кеш у пам'яті на 30 хв, на диску ({@code account-cache/heads}) на
 * 12 год: друзі між запусками лаунчера одразу з головами, сервер скінів не смикається на кожне відкриття.</p>
 *
 * <p>18.12.2026 (гаммер: «підгрузка аватарок гравців онлайн ДУЖЕ довга»): на кожного гравця йшов окремий запит за цілим
 * скіном (до двох серверів), 103 онлайн ~6 с. Тепер усе, що стало в чергу за {@link #GATHER_MS}, їде одним запитом
 * ({@code heads}, до {@link #BATCH}), сервер віддає готові обличчя 8x8: ті самі 103 за ~0,2 с. Якщо цей запит не вдався,
 * працює старий шлях по одному. Обличчя лежать одним файлом {@code account-cache/heads/faces.txt}.</p>
 */
@Log
public final class FriendHeads {

    static final long MEM_MS = 30 * 60 * 1000L, DISK_MS = 12 * 60 * 60 * 1000L;
    /** UUID, якого точно немає: відповідь на нього це стандартний Стів сервера скінів. */
    static final String NOBODY = "00000000-0000-3000-8000-000000000000";

    private static final class Entry {
        final BufferedImage face; // null: скіна немає
        final long at;

        Entry(BufferedImage face, long at) {
            this.face = face;
            this.at = at;
        }
    }

    static final int BATCH = 150, KEEP = 3000;
    static final long GATHER_MS = 40;
    /** Черга на наступний запит {@code heads}: ключ → {uuid, вибір}. */
    private static final Map<String, String[]> wanted = new java.util.LinkedHashMap<String, String[]>();
    private static boolean draining, loadedFaces;
    private static volatile boolean facesDirty;

    private static final Map<String, Entry> mem = new ConcurrentHashMap<String, Entry>();
    private static final Map<String, Boolean> queued = new ConcurrentHashMap<String, Boolean>();
    private static final Map<Target, byte[]> steve = new ConcurrentHashMap<Target, byte[]>();
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();
    private static volatile ServerAccount api;
    private static volatile File dir;
    private static ExecutorService exec;

    private FriendHeads() {
    }

    /** Поруч з {@link AccountCache#start}. */
    public static synchronized void start(Properties launcherProperties, File baseDir) {
        if (exec != null) return;
        api = new ServerAccount(launcherProperties);
        dir = new File(new File(baseDir, "account-cache"), "heads");
        // 01.12.2026: 4 потоки замість одного: перше відкриття зі 30+ друзями без кешу йшло по одному
        exec = com.gummer.launcher.util.IdlePool.of(4, r -> {
            Thread t = new Thread(r, "GummerCraft friend heads");
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });
        exec.execute(FriendHeads::readFaces);
    }

    // ------------------------------------------------------------------ 18.12.2026: обличчя пачкою

    private static String choiceOf(String c) {
        return "gc".equals(c) || "dz".equals(c) ? c : "";
    }

    /**
     * Голови цих гравців ({@code {uuid, вибір}}) одним запитом до того, як їх покажуть. Кличеться з мережевого потоку, не
     * з потоку вікна. Чекає недовго: не встигло чи не вдалось, голови прийдуть звичайною чергою.
     */
    static void warm(List<String[]> who) {
        if (exec == null || api == null) return;
        readFaces();
        Map<String, String[]> need = new java.util.LinkedHashMap<String, String[]>();
        for (String[] w : who) {
            if (w[0] == null || w[0].isEmpty()) continue;
            String c = choiceOf(w[1]), key = w[0].toLowerCase() + "|" + c;
            if (mem.get(key) == null && need.size() < BATCH) need.put(key, new String[]{w[0], c});
        }
        if (!need.isEmpty() && fetch(need, 1500)) fire();
    }

    private static void fire() {
        for (Runnable r : listeners) r.run();
    }

    /** Один запит {@code heads}; відповіді в пам'ять. true: щось змінилось. Без винятків. */
    private static boolean fetch(Map<String, String[]> need, int timeoutMs) {
        ServerAccount a = api;
        if (a == null || need.isEmpty()) return false;
        StringBuilder who = new StringBuilder();
        for (String[] w : need.values()) who.append(who.length() > 0 ? "," : "").append(w[0].toLowerCase()).append(':').append(w[1]);
        boolean changed = false;
        try {
            com.fasterxml.jackson.databind.JsonNode n = a.socialPublic("heads", timeoutMs, "who", who.toString()).path("heads");
            long now = System.currentTimeMillis();
            for (Map.Entry<String, String[]> e : need.entrySet()) {
                com.fasterxml.jackson.databind.JsonNode v = n.path(e.getValue()[0].toLowerCase() + ":" + e.getValue()[1]);
                if (!v.isTextual()) continue;
                BufferedImage f = v.asText().isEmpty() ? null : decode(v.asText());
                if (f == null && !v.asText().isEmpty()) continue;
                Entry old = mem.put(e.getKey(), new Entry(f, now));
                changed |= old == null || !same(old.face, f);
            }
            facesDirty = true;
            writeFaces();
        } catch (IOException | RuntimeException ex) {
            log.log(Level.FINE, "Heads request failed", ex);
        }
        return changed;
    }

    private static BufferedImage decode(String b64) {
        try {
            BufferedImage im = ImageIO.read(new ByteArrayInputStream(java.util.Base64.getDecoder().decode(b64)));
            if (im == null || im.getWidth() != 8 || im.getHeight() != 8) return null;
            BufferedImage out = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) out.setRGB(x, y, im.getRGB(x, y));
            return out;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Обличчя з минулих запусків: одразу в пам'ять з їхнім часом, тож давні оновляться у фоні. Рядок: ключ, час, 64 пікселі. */
    private static synchronized void readFaces() {
        if (loadedFaces) return;
        loadedFaces = true;
        File f = dir == null ? null : new File(dir, "faces.txt");
        if (f == null || !f.isFile()) return;
        try {
            for (String line : Files.readAllLines(f.toPath(), java.nio.charset.StandardCharsets.UTF_8)) {
                String[] p = line.split(" ");
                if (p.length < 2) continue;
                BufferedImage im = null;
                if (p.length > 2) {
                    byte[] b = java.util.Base64.getDecoder().decode(p[2]);
                    if (b.length != 256) continue;
                    im = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
                    java.nio.IntBuffer ib = java.nio.ByteBuffer.wrap(b).asIntBuffer();
                    for (int i = 0; i < 64; i++) im.setRGB(i % 8, i / 8, ib.get(i));
                }
                mem.putIfAbsent(p[0], new Entry(im, Long.parseLong(p[1])));
            }
        } catch (IOException | RuntimeException e) {
            log.log(Level.FINE, "Faces cache unreadable", e);
        }
    }

    private static synchronized void writeFaces() {
        if (dir == null || !facesDirty) return;
        facesDirty = false;
        List<Map.Entry<String, Entry>> all = new java.util.ArrayList<Map.Entry<String, Entry>>(mem.entrySet());
        all.sort((x, y) -> Long.compare(y.getValue().at, x.getValue().at));
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Entry> e : all.subList(0, Math.min(KEEP, all.size()))) {
            sb.append(e.getKey()).append(' ').append(e.getValue().at);
            if (e.getValue().face != null) {
                java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(256);
                for (int i = 0; i < 64; i++) b.putInt(e.getValue().face.getRGB(i % 8, i / 8));
                sb.append(' ').append(java.util.Base64.getEncoder().encodeToString(b.array()));
            }
            sb.append((char) 10);
        }
        try {
            Files.createDirectories(dir.toPath());
            java.nio.file.Path tmp = new File(dir, "faces.txt.tmp").toPath();
            Files.write(tmp, sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Files.move(tmp, new File(dir, "faces.txt").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.log(Level.FINE, "Faces cache not saved", e);
        }
    }

    /** Гравець щойно змінив свій скін: наступне малювання візьме нову голову, а не ту, що в пам'яті. */
    static void forget(String uuid) {
        if (uuid == null || uuid.isEmpty()) return;
        String u = uuid.toLowerCase();
        for (String c : new String[]{"", "gc", "dz"}) {
            Entry e = mem.get(u + "|" + c);
            if (e != null) mem.put(u + "|" + c, new Entry(e.face, 0));
        }
        File d = dir;
        if (d == null) return;
        for (Target t : Target.values()) {
            File f = new File(d, t.name().toLowerCase() + "-" + u.replaceAll("[^0-9a-f-]", "") + ".png");
            f.setLastModified(0);
            new File(d, f.getName() + ".none").setLastModified(0);
        }
    }

    public static void addListener(Runnable r) {
        listeners.add(r);
    }

    /** 18.12.2026: панель спільноти живе з головним вікном, а воно створюється наново після кожної гри. */
    public static void removeListener(Runnable r) {
        listeners.remove(r);
    }

    /**
     * 01.12.2026 (власник: «майже щоразу бачу як аватарки спавняться прямо на очах, поки я список друзів скролю»): раніше
     * голова вантажилась, лише коли рядок друга вже намалювався, і навіть з диска приходила пізніше за рядок. Тепер
     * {@link Friends} кличе це з фонового потоку, щойно прийшов список (з сервера чи з диска), ДО того, як вікно його
     * покаже: що є на диску (навіть старше 12 год), одразу в пам'ять, а відсутнє чи застаріле оновлюється у фоні.
     */
    static void prefetch(List<Friends.Friend> friends) {
        if (friends == null || exec == null) return;
        readFaces();
        long now = System.currentTimeMillis();
        for (Friends.Friend f : friends) {
            if (f.uuid == null || f.uuid.isEmpty()) continue;
            String c = "gc".equals(f.avatar) || "dz".equals(f.avatar) ? f.avatar : "";
            String key = f.uuid.toLowerCase() + "|" + c;
            Entry e = mem.get(key);
            if (e == null) {
                e = fromDisk(f.uuid, c);
                if (e != null) mem.put(key, e);
            }
            if (e == null || now - e.at > MEM_MS) queue(key, f.uuid, c);
        }
    }

    /**
     * Голова з дискового кешу без мережі і без огляду на вік: {@code at} це час файлу, тож застаріле одразу оновиться у
     * фоні. null: на диску для якогось із потрібних серверів нічого немає (тоді чекаємо мережу).
     */
    private static Entry fromDisk(String uuid, String choice) {
        File d = dir;
        if (d == null) return null;
        String id = uuid.toLowerCase().replaceAll("[^0-9a-f-]", "");
        Target[] order = "gc".equals(choice) ? new Target[]{Target.GUMMERCRAFT}
                : "dz".equals(choice) ? new Target[]{Target.STALDAYZ} : new Target[]{Target.GUMMERCRAFT, Target.STALDAYZ};
        long at = Long.MAX_VALUE;
        for (Target t : order) {
            File f = new File(d, t.name().toLowerCase() + "-" + id + ".png");
            File none = new File(d, f.getName() + ".none");
            if (f.isFile()) {
                try {
                    BufferedImage face = faceOf(Files.readAllBytes(f.toPath()));
                    if (face != null) return new Entry(face, Math.min(at, f.lastModified()));
                } catch (IOException ignored) {
                    return null;
                }
            }
            if (!none.isFile()) return null;
            at = Math.min(at, none.lastModified());
        }
        return new Entry(null, at); // свого скіна немає ніде: літера ніку одразу, без очікування
    }

    /**
     * Обличчя друга 8x8 або null (ще вантажиться, лаунчер не стартував, чи скіна немає). Будь-який потік, без мережі.
     *
     * @param choice {@code gc}, {@code dz} чи порожньо (сам вибирає)
     */
    public static BufferedImage face(String nick, String uuid, String choice) {
        if (uuid == null || uuid.isEmpty()) return null;
        final String c = "gc".equals(choice) || "dz".equals(choice) ? choice : "";
        final String key = uuid.toLowerCase() + "|" + c;
        Entry e = mem.get(key);
        long now = System.currentTimeMillis();
        if (e == null || now - e.at > MEM_MS) queue(key, uuid, c);
        return e == null ? null : e.face;
    }

    /** Чи вже відомо, яке обличчя (чи що його немає): чекати більше нічого. */
    public static boolean known(String uuid, String choice) {
        return exec == null || uuid == null || uuid.isEmpty() || mem.containsKey(uuid.toLowerCase() + "|" + choiceOf(choice));
    }

    private static void queue(final String key, final String uuid, final String choice) {
        ExecutorService x = exec;
        if (x == null || queued.putIfAbsent(key, Boolean.TRUE) != null) return;
        synchronized (wanted) {
            wanted.put(key, new String[]{uuid, choice});
            if (draining) return;
            draining = true;
        }
        x.execute(() -> {
            try {
                Thread.sleep(GATHER_MS); // рядки списку малюються один за одним: зібрати їх в один запит
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            while (true) {
                Map<String, String[]> part = new java.util.LinkedHashMap<String, String[]>();
                synchronized (wanted) {
                    for (java.util.Iterator<Map.Entry<String, String[]>> it = wanted.entrySet().iterator(); it.hasNext() && part.size() < BATCH; ) {
                        Map.Entry<String, String[]> e = it.next();
                        part.put(e.getKey(), e.getValue());
                        it.remove();
                    }
                    if (part.isEmpty()) {
                        draining = false;
                        return;
                    }
                }
                long t0 = System.currentTimeMillis();
                if (fetch(part, 6000)) fire();
                for (Map.Entry<String, String[]> e : part.entrySet()) {
                    Entry got = mem.get(e.getKey());
                    if (got != null && got.at >= t0) queued.remove(e.getKey());
                    else single(e.getKey(), e.getValue()[0], e.getValue()[1]);
                }
            }
        });
    }

    /** Старий шлях: повний скін одного гравця (коли запит {@link #fetch} його не дав). */
    private static void single(final String key, final String uuid, final String choice) {
        exec.execute(() -> {
            try {
                BufferedImage f = load(uuid, choice);
                Entry old = mem.get(key);
                // нічого не прийшло: немає скіна чи немає мережі, не знати. Лишити, що було, і спитати знову за хвилину
                if (f == null) mem.put(key, new Entry(old == null ? null : old.face, System.currentTimeMillis() - MEM_MS + 60000L));
                else mem.put(key, new Entry(f, System.currentTimeMillis()));
                if (f != null && (old == null || !same(old.face, f))) fire();
            } catch (RuntimeException ex) {
                log.log(Level.FINE, "Friend head failed", ex);
            } finally {
                queued.remove(key);
            }
        });
    }

    private static BufferedImage load(String uuid, String choice) {
        if ("gc".equals(choice)) return faceOf(skin(Target.GUMMERCRAFT, uuid));
        if ("dz".equals(choice)) return faceOf(skin(Target.STALDAYZ, uuid));
        BufferedImage f = faceOf(skin(Target.GUMMERCRAFT, uuid));
        return f != null ? f : faceOf(skin(Target.STALDAYZ, uuid));
    }

    /** PNG свого скіна гравця на цьому сервері або null (немає свого, нема мережі). Диск на {@link #DISK_MS}. */
    static byte[] skin(Target t, String uuid) {
        File f = dir == null ? null : new File(dir, t.name().toLowerCase() + "-" + uuid.toLowerCase().replaceAll("[^0-9a-f-]", "") + ".png");
        File none = f == null ? null : new File(dir, f.getName() + ".none");
        long now = System.currentTimeMillis();
        try {
            if (none != null && none.isFile() && now - none.lastModified() < DISK_MS) return null;
            if (f != null && f.isFile() && now - f.lastModified() < DISK_MS) return Files.readAllBytes(f.toPath());
        } catch (IOException ignored) {
            // перечитаємо з мережі
        }
        ServerAccount a = api;
        if (a == null) return null;
        byte[] png = a.currentSkin(t, uuid);
        if (png == null) return null; // мережа: нічого не записуємо, спробуємо пізніше
        byte[] def = steve.get(t);
        if (def == null) {
            def = a.currentSkin(t, NOBODY);
            if (def != null) steve.put(t, def);
        }
        boolean own = def == null || !Arrays.equals(digest(def), digest(png));
        try {
            if (dir != null) {
                Files.createDirectories(dir.toPath());
                if (own) {
                    Files.write(f.toPath(), png);
                    Files.deleteIfExists(none.toPath());
                } else {
                    Files.write(none.toPath(), new byte[0]);
                    Files.deleteIfExists(f.toPath());
                }
            }
        } catch (IOException ignored) {
            // без диска теж працює
        }
        return own ? png : null;
    }

    /** Обличчя 8x8 з шаром капюшона або null. */
    public static BufferedImage faceOf(byte[] png) {
        if (png == null) return null;
        try {
            BufferedImage skin = ImageIO.read(new ByteArrayInputStream(png));
            return faceOf(skin);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public static BufferedImage faceOf(BufferedImage skin) {
        if (skin == null || skin.getWidth() < 64 || skin.getHeight() < 32) return null;
        int k = skin.getWidth() / 64; // HD-скіни 128x128 і більше
        BufferedImage out = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(skin.getSubimage(8 * k, 8 * k, 8 * k, 8 * k), 0, 0, 8, 8, null);
        g.drawImage(skin.getSubimage(40 * k, 8 * k, 8 * k, 8 * k), 0, 0, 8, 8, null);
        g.dispose();
        return out;
    }

    private static byte[] digest(byte[] b) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(b);
        } catch (Exception e) {
            return b;
        }
    }

    private static boolean same(BufferedImage a, BufferedImage b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) if (a.getRGB(x, y) != b.getRGB(x, y)) return false;
        return true;
    }
}
