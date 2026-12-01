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
        exec = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "GummerCraft friend heads");
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });
    }

    public static void addListener(Runnable r) {
        listeners.add(r);
    }

    /**
     * 01.12.2026 (власник: «майже щоразу бачу як аватарки спавняться прямо на очах, поки я список друзів скролю»): раніше
     * голова вантажилась, лише коли рядок друга вже намалювався, і навіть з диска приходила пізніше за рядок. Тепер
     * {@link Friends} кличе це з фонового потоку, щойно прийшов список (з сервера чи з диска), ДО того, як вікно його
     * покаже: що є на диску (навіть старше 12 год), одразу в пам'ять, а відсутнє чи застаріле оновлюється у фоні.
     */
    static void prefetch(List<Friends.Friend> friends) {
        if (friends == null || exec == null) return;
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

    private static void queue(final String key, final String uuid, final String choice) {
        ExecutorService x = exec;
        if (x == null || queued.putIfAbsent(key, Boolean.TRUE) != null) return;
        x.execute(() -> {
            try {
                BufferedImage f = load(uuid, choice);
                Entry old = mem.get(key);
                mem.put(key, new Entry(f, System.currentTimeMillis()));
                if (old == null || !same(old.face, f)) for (Runnable r : listeners) r.run();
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
