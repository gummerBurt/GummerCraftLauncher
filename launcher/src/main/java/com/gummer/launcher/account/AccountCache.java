/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.account.Friends.Friend;
import com.gummer.launcher.account.ServerAccount.Login;
import com.gummer.launcher.account.ServerAccount.Target;
import lombok.extern.java.Log;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * 29.11.2026 (власник: «відкриваю вікна і бачу як контент підвантажується на очах та скаче»): дані вікна «Акаунт ГК»
 * наперед, щоб воно відкривалось одразу заповненим.
 *
 * <p>Що тримається: профіль кабінету (дія {@code profile}), скіни обох серверів і свій скін для голови (уже розібрані
 * картинки, тож вікно лише малює), останні повідомлення з кожним другом. Оновлюється у фоні: на старті лаунчера, при
 * кожному відкритті вікна (тихо, вікно спершу показує кеш) і, для розмов, коли стан друзів показує нові непрочитані.
 * Друзі, заявки і запрошення вже тримає {@link Friends} (раз на 45 с).</p>
 *
 * <p>Профіль і скіни ще й на диску ({@code <лаунчер>/account-cache/}), тож перше відкриття після перезапуску теж
 * миттєве; при виході з акаунта і зміні гравця тека стирається. Повідомлення лише в пам'яті, на диск не пишуться.
 * Розмови наперед читаються з {@code peek=1}: сервер не позначає їх прочитаними, поки гравець сам не відкриє розмову.</p>
 *
 * <p>Слухачі ({@link #addListener}) викликаються у фоновому потоці: інтерфейс сам переходить у свій потік.</p>
 */
@Log
public final class AccountCache {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** Скільки розмов тримати наперед (решта читається при відкритті). */
    private static final int PREFETCH_THREADS = 12;

    /** Скін на сервері: чи свій ({@code has}), картинка (свій або стандартний Стів) або null. */
    public static final class Skin {
        public final boolean has;
        public final BufferedImage image;
        /** 24.12.2026: є попередній скін, до якого можна повернутись. */
        public final boolean prev;
        final byte[] png;

        Skin(boolean has, byte[] png, BufferedImage image, boolean prev) {
            this.prev = prev;
            this.has = has;
            this.png = png;
            this.image = image;
        }

        /** 20.12.2026: байти PNG як їх віддав сервер (кнопка «Зберегти на ПК»), null якщо немає. */
        public byte[] png() {
            return png == null ? null : png.clone();
        }
    }

    private static final List<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();
    private static final Map<Target, Skin> skins = new ConcurrentHashMap<Target, Skin>();
    /** Розмови: нік друга в нижньому регістрі → повідомлення {id, mine, text, at} від старших до новіших. */
    private static final Map<String, List<JsonNode>> threads = new ConcurrentHashMap<String, List<JsonNode>>();
    /** Скільки непрочитаних було, коли розмову востаннє читали наперед. */
    private static final Map<String, Integer> threadUnread = new ConcurrentHashMap<String, Integer>();
    private static final AtomicBoolean refreshQueued = new AtomicBoolean();

    private static ExecutorService exec;
    private static ServerAccount api;
    private static File dir;
    private static volatile String owner;
    private static volatile JsonNode profile;
    private static volatile byte[] ownPng;
    private static volatile BufferedImage own;
    private static volatile String error;

    private AccountCache() {
    }

    /** Запуск з лаунчера (поруч з {@link Friends#start}): диск, потім свіже з сервера, усе у фоні. */
    public static synchronized void start(Properties launcherProperties, File baseDir) {
        if (exec != null) return;
        api = new ServerAccount(launcherProperties);
        dir = new File(baseDir, "account-cache");
        exec = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "GummerCraft account cache");
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });
        exec.execute(AccountCache::loadDisk);
        refresh();
        Friends.addListener(() -> {
            ExecutorService e = exec;
            if (e != null) e.execute(AccountCache::prefetchThreads);
        });
    }

    // ------------------------------------------------------------------ читання (будь-який потік, без мережі і диска)

    /** Профіль кабінету гравця, що увійшов, або null (ще не завантажено). */
    public static JsonNode profile() {
        return mine() ? profile : null;
    }

    /** Свій скін для голови і фігурки (свій з GummerCraft, інакше зі StalDayZ, інакше Стів) або null. */
    public static BufferedImage ownSkin() {
        return mine() ? own : null;
    }

    public static Skin skin(Target target) {
        return mine() ? skins.get(target) : null;
    }

    /** Повідомлення з другом з пам'яті або null (ще не читали). */
    public static List<JsonNode> thread(String nick) {
        return nick == null || !mine() ? null : threads.get(key(nick));
    }

    /** Код останньої помилки оновлення ({@code token_invalid}, {@code network}...) або null. */
    public static String error() {
        return error;
    }

    public static void addListener(Runnable r) {
        listeners.add(r);
    }

    public static void removeListener(Runnable r) {
        listeners.remove(r);
    }

    // ------------------------------------------------------------------ зміни

    /** Оновити все з сервера у фоні (не блокує; кілька викликів поспіль дають один запит). */
    public static void refresh() {
        ExecutorService e = exec;
        if (e == null || !refreshQueued.compareAndSet(false, true)) return;
        e.execute(() -> {
            refreshQueued.set(false);
            refreshWork();
        });
    }

    /** Вікно саме прочитало розмову (і позначило прочитаною): тримати її. */
    public static void putThread(String nick, List<JsonNode> messages) {
        if (nick == null || messages == null) return;
        threads.put(key(nick), Collections.unmodifiableList(new ArrayList<JsonNode>(messages)));
        threadUnread.put(key(nick), 0);
    }

    /** Новий скін завантажено з вікна: одразу в кеш, свіже з сервера підтягнеться у фоні. */
    public static void skinUploaded(Target target, byte[] png) {
        ExecutorService e = exec;
        if (e == null || png == null) return;
        e.execute(() -> {
            BufferedImage img = decode(png);
            if (img == null) return;
            Skin old = skins.get(target);
            skins.put(target, new Skin(true, png, img, old != null && old.prev));
            pickOwn();
            saveDisk();
            fire();
        });
        refresh();
    }

    /** Вихід з акаунта: забути все, і на диску теж. */
    public static void clear() {
        ExecutorService e = exec;
        if (e != null) e.execute(AccountCache::clearNow);
    }

    // ------------------------------------------------------------------ фон

    private static boolean mine() {
        Login l = ServerAccount.saved();
        String o = owner;
        return l != null && o != null && o.equalsIgnoreCase(l.nick);
    }

    private static String key(String nick) {
        return nick.toLowerCase(Locale.ROOT);
    }

    private static void refreshWork() {
        Login l = ServerAccount.saved();
        if (l == null) {
            if (owner != null) clearNow();
            return;
        }
        if (owner != null && !owner.equalsIgnoreCase(l.nick)) clearNow();
        owner = l.nick;
        boolean changed = false;
        try {
            JsonNode p = api.profile(l);
            if (!p.equals(profile)) {
                profile = p;
                changed = true;
            }
            for (Target t : Target.values()) {
                ServerAccount.Status st = api.status(t, l);
                // без свого скіна сервер віддає стандартного Стіва: його і показуємо з підписом «Скін ще не завантажено»
                byte[] png = api.currentSkin(t, st.uuid);
                Skin old = skins.get(t);
                if (old == null || old.has != st.hasSkin || old.prev != st.hasPrev || !Arrays.equals(old.png, png)) {
                    skins.put(t, new Skin(st.hasSkin, png, png == null ? null : decode(png), st.hasPrev));
                    changed = true;
                }
            }
            changed |= pickOwn();
            error = null;
        } catch (ServerAccount.AccountException e) {
            error = e.code;
            if (e.isTokenInvalid()) {
                clearNow();
                return;
            }
            fire();
        } catch (IOException | RuntimeException e) {
            log.log(Level.FINE, "Account cache refresh failed", e);
            error = "network";
            fire();
        }
        if (changed) {
            saveDisk();
            fire();
        }
    }

    /** Голова: свій скін з GummerCraft, інакше зі StalDayZ, інакше стандартний з GummerCraft (як {@link ServerAccount#ownSkin}). */
    private static boolean pickOwn() {
        Skin gc = skins.get(Target.GUMMERCRAFT), dz = skins.get(Target.STALDAYZ);
        Skin s = gc != null && gc.has && gc.image != null ? gc : dz != null && dz.has && dz.image != null ? dz : gc;
        byte[] png = s == null ? null : s.png;
        if (png == null || Arrays.equals(png, ownPng)) return false;
        ownPng = png;
        own = s.image;
        return true;
    }

    private static void prefetchThreads() {
        Friends.State s = Friends.state();
        if (s == null || !mine()) return;
        int n = 0;
        boolean changed = false;
        for (Friend f : s.friends) {
            if (n++ >= PREFETCH_THREADS) break;
            String k = key(f.nick);
            Integer seen = threadUnread.get(k);
            if (threads.containsKey(k) && seen != null && seen == f.unread) continue;
            try {
                JsonNode resp = Friends.ask("msg_list", "rich", "1", "nick", f.nick, "after", "0", "peek", "1");
                List<JsonNode> list = new ArrayList<JsonNode>();
                for (JsonNode m : resp.path("messages")) list.add(m);
                List<JsonNode> old = threads.get(k);
                threads.put(k, Collections.unmodifiableList(list));
                threadUnread.put(k, f.unread);
                if (old == null || !old.equals(list)) changed = true;
            } catch (IOException | RuntimeException e) {
                log.log(Level.FINE, "Message prefetch failed", e);
                break;
            }
        }
        if (changed) fire();
    }

    private static void clearNow() {
        owner = null;
        profile = null;
        own = null;
        ownPng = null;
        skins.clear();
        threads.clear();
        threadUnread.clear();
        File d = dir;
        File[] files = d == null ? null : d.listFiles();
        if (files != null) for (File f : files) f.delete();
        fire();
    }

    private static void loadDisk() {
        Login l = ServerAccount.saved();
        File meta = new File(dir, "account.json");
        if (l == null || !meta.isFile()) return;
        try {
            JsonNode m = MAPPER.readTree(meta);
            if (!l.nick.equalsIgnoreCase(m.path("nick").asText(""))) return;
            if (profile != null) return; // мережа встигла першою
            owner = l.nick;
            profile = m.path("profile").isObject() ? m.path("profile") : null;
            for (Target t : Target.values()) {
                File f = new File(dir, t.name().toLowerCase(Locale.ROOT) + ".png");
                if (!f.isFile() || skins.containsKey(t)) continue;
                byte[] png = Files.readAllBytes(f.toPath());
                skins.put(t, new Skin(m.path("skins").path(t.name()).asBoolean(false), png, decode(png), false));
            }
            pickOwn();
            fire();
        } catch (IOException | RuntimeException e) {
            log.log(Level.FINE, "Account cache read failed", e);
        }
    }

    private static void saveDisk() {
        String o = owner;
        if (o == null || dir == null) return;
        try {
            dir.mkdirs();
            ObjectNode m = MAPPER.createObjectNode();
            m.put("nick", o);
            if (profile != null) m.set("profile", profile);
            ObjectNode sk = m.putObject("skins");
            for (Map.Entry<Target, Skin> e : skins.entrySet()) {
                sk.put(e.getKey().name(), e.getValue().has);
                if (e.getValue().png != null) write(new File(dir, e.getKey().name().toLowerCase(Locale.ROOT) + ".png"), e.getValue().png);
            }
            write(new File(dir, "account.json"), MAPPER.writeValueAsBytes(m));
        } catch (IOException | RuntimeException e) {
            log.log(Level.FINE, "Account cache write failed", e);
        }
    }

    private static void write(File f, byte[] data) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        Files.write(tmp.toPath(), data);
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private static BufferedImage decode(byte[] png) {
        try {
            return ImageIO.read(new ByteArrayInputStream(png));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static void fire() {
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "Account cache listener failed", e);
            }
        }
    }
}
