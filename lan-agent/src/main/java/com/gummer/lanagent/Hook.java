/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.lanagent;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.zip.GZIPInputStream;

/**
 * Що роблять обгортки, які агент вставив у класи гри. Обгортка кличе {@link #apply} з масивом
 * {@code [tag, клас-власник, ім'я перейменованого оригіналу, this, аргументи...]}. Об'єкт живе в
 * {@code System.getProperties()}, тож його бачать класи з будь-якого завантажувача (Forge, Fabric, NeoForge).
 */
public final class Hook implements Function<Object, Object> {

    static final class Config {
        boolean autolan, admit, join, standby;
        /** 07.12.2026: скіни GummerCraft гравцям без скіна ({@link Skins}); dayz: брати і скін StalDayZ, якщо іншого немає. */
        boolean skins, dayz;
        /** 27.12.2026: кожен відкритий світ отримує і адресу в інтернеті ({@link Net}); без цього лише на прохання лаунчера. */
        boolean net;
        /** 31.12.2026: у збірці є мод, який дає адресу сам (e4mc, e4all): тунель відкриває лише {@link Rescue}, якщо мод не зміг. */
        boolean mod;
        /** 26.12.2026: гра одразу заходить на сервер, стежити, щоб з'єднання справді читалось ({@link #onWire}). */
        boolean wire;
        /** 31.12.2026: гра на Forge одразу відкриває світ гравця, події Forge мають бути вже ввімкнені ({@link ForgeStart}). */
        boolean world;
        /** 27.12.2026: скільки секунд тримати вхід, доки друг відкриє світ ({@link #onHold}); 0: не тримати. */
        int hold;
        /** 27.12.2026: світ так і не відкрився: закрити гру, а не лишити її в меню з усіма модами в пам'яті. */
        boolean leave;
        /** 28.12.2026: гравець дозволив чити у світі, який відкриває лаунчер: у меню гри цього вже не обрати. */
        boolean cheats;
        String host;

        static Config parse(String args) {
            Config c = new Config();
            if (args == null) return c;
            for (String part : args.split(",")) {
                int eq = part.indexOf('=');
                String k = eq < 0 ? part.trim() : part.substring(0, eq).trim();
                String v = eq < 0 ? "1" : part.substring(eq + 1).trim();
                boolean on = v.equals("1") || v.equalsIgnoreCase("true");
                if (k.equals("autolan")) c.autolan = on;
                else if (k.equals("admit")) c.admit = on;
                else if (k.equals("join")) c.join = on;
                else if (k.equals("standby")) c.standby = on;
                else if (k.equals("skins")) c.skins = on;
                else if (k.equals("dayz")) c.dayz = on;
                else if (k.equals("wire")) c.wire = on;
                else if (k.equals("net")) c.net = on;
                else if (k.equals("mod")) c.mod = on;
                else if (k.equals("world")) c.world = on;
                else if (k.equals("cheats")) c.cheats = on;
                else if (k.equals("leave")) c.leave = v.equals("1");
                else if (k.equals("hold")) c.hold = v.matches("[0-9]{1,5}") ? Integer.parseInt(v) : 0;
                else if (k.equals("host")) c.host = v.isEmpty() ? null : v;
            }
            return c;
        }

        @Override
        public String toString() {
            return "autolan=" + autolan + " admit=" + admit + " join=" + join + " standby=" + standby + " skins=" + skins + " dayz=" + dayz + " wire=" + wire + " net=" + net + " mod=" + mod + " world=" + world + " cheats=" + cheats + " hold=" + hold + " host=" + host;
        }
    }

    private final Config cfg;
    private final Map<String, Method> originals = new ConcurrentHashMap<String, Method>();

    // відкриття світу
    private volatile String lanClass, lanMethod, lanDesc;
    private final Map<Object, Boolean> seenListeners = new WeakHashMap<Object, Boolean>();
    private final Map<Object, Boolean> openedServers = new WeakHashMap<Object, Boolean>();

    Hook(Config cfg) {
        this.cfg = cfg;
        if (cfg.standby || cfg.hold > 0) startControl();
        if ((cfg.net || cfg.standby) && Net.available()) {
            log(READY + (cfg.standby ? ", listens" : ""));
            rescue.start();
        }
    }

    /** Другий {@code -javaagent} у тій самій грі: його прапорці додаються до цих (див. {@code Agent.premain}). */
    synchronized void merge(Config more) {
        boolean listens = cfg.standby || cfg.hold > 0;
        cfg.autolan |= more.autolan;
        cfg.admit |= more.admit;
        cfg.join |= more.join;
        cfg.standby |= more.standby;
        cfg.skins |= more.skins;
        cfg.dayz |= more.dayz;
        cfg.wire |= more.wire;
        cfg.net |= more.net;
        cfg.mod |= more.mod;
        cfg.world |= more.world;
        cfg.hold = Math.max(cfg.hold, more.hold);
        cfg.leave |= more.leave;
        cfg.cheats |= more.cheats;
        if (cfg.host == null) cfg.host = more.host;
        log("second agent merged: " + cfg);
        if ((cfg.standby || cfg.hold > 0) && !listens) startControl();
    }

    // ------------------------------------------------------------------ команди лаунчера (standby)

    /** Ніки (нижній регістр), яких хост схвалив кнопкою «Пустити»: пускаються без підтвердження Mojang. */
    private volatile java.util.Set<String> approved = java.util.Collections.emptySet();
    /** Сервер одиночного світу, у якому зараз гравець (з першого руху), для «відкрити зараз». */
    private volatile java.lang.ref.WeakReference<Object> currentServer;
    /** Лаунчер попросив відкрити світ, а гравець ще не в світі: відкрити, щойно з'явиться. */
    private volatile boolean openWanted;
    static final String CONTROL = "gummer-lan-control.txt";
    private final Near near = new Near();
    private final Net net = new Net(near);
    private final Rescue rescue = new Rescue(this, net);
    /** Рядок для лаунчера, відкритого вже під час гри: ця гра може дати світу адресу в інтернеті. */
    static final String READY = "friends over the internet: ready";

    /** Світу потрібна адреса в інтернеті. */
    boolean wantsInternet() {
        return cfg.net;
    }

    /** Нік того, хто відкриває світ; null: лаунчер його не передав. */
    String hostName() {
        return cfg.host;
    }

    /** Адресу має дати мод збірки, а не агент. */
    boolean modGives() {
        return cfg.mod;
    }

    /** Порт світу, відкритого для мережі останнім; 0, якщо ще не відкривали. */
    private volatile int lanPort;

    private void startControl() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                File f = new File(World.gameDir(), CONTROL);
                long seen = -1;
                while (true) {
                    try {
                        Thread.sleep(1000);
                        long m = f.isFile() ? f.lastModified() : 0;
                        if (m == seen) continue;
                        seen = m;
                        if (m == 0) continue;
                        readControl(f);
                    } catch (InterruptedException e) {
                        return;
                    } catch (Throwable e) {
                        log("control file failed: " + e);
                    }
                }
            }
        }, "GummerLAN control");
        t.setDaemon(true);
        t.start();
    }

    private void readControl(File f) throws Exception {
        boolean open = false, internet = false;
        java.util.Set<String> names = new java.util.HashSet<String>();
        for (String line : new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8").split("\\r?\\n")) {
            line = line.trim();
            if (line.equals("open")) open = true;
            else if (line.equals("net")) internet = true;
            else if (line.equals("quit")) quit = true;
            else if (line.startsWith("join=")) joinTo = line.substring(5).trim();
            else if (line.equals("all")) cfg.admit = true; // світ відкрито кнопкою в лаунчері: як «Граємо!» і запрошення
            else if (line.startsWith("admit=")) {
                for (String n : line.substring(6).split(",")) if (!n.trim().isEmpty()) names.add(n.trim().toLowerCase(java.util.Locale.ROOT));
            }
        }
        approved = java.util.Collections.unmodifiableSet(names);
        log("launcher says: open=" + open + " net=" + internet + " approved=" + names);
        if (internet) {
            cfg.net = true;
            // світ уже відкрито лише для своєї мережі: адреса в інтернеті додається до нього
            if (!cfg.mod && lanPort > 0 && !Net.free(lanPort)) net.open(lanPort);
        }
        if (!open) return;
        java.lang.ref.WeakReference<Object> ref = currentServer;
        Object server = ref == null ? null : ref.get();
        if (server != null) openWorld(server);
        else openWanted = true;
    }

    /**
     * 31.12.2026 (тікет #791): лаунчер дізнається адресу світу з рядків агента. У latest.log вони потрапляють не на всіх
     * модлоадерах (Forge від 1.17 і NeoForge ні), і друзі адреси не бачили. Тому ті самі рядки йдуть і в окремий файл
     * ({@code -Dgummer.lan.log}).
     */
    private static final String LOG_FILE = System.getProperty("gummer.lan.log", "");

    static void log(String s) {
        System.out.println("[GummerLAN] " + s);
        if (!LOG_FILE.isEmpty()) toFile("[GummerLAN] " + s);
    }

    private static synchronized void toFile(String line) {
        File f = new File(LOG_FILE);
        try {
            File dir = f.getParentFile();
            if (dir != null && !dir.isDirectory()) dir.mkdirs();
            java.io.FileOutputStream out = new java.io.FileOutputStream(f, true);
            try {
                out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            } finally {
                out.close();
            }
        } catch (IOException e) {
            // без файла лаунчер читає latest.log, як раніше
        }
    }

    /** true: це той метод, яким відкривається світ (перший знайдений). */
    boolean lanMethodFound(String cls, String name, String desc) {
        if (lanClass != null) return false;
        lanClass = cls;
        lanMethod = name;
        lanDesc = desc;
        log("LAN opening found: " + cls + "." + name + desc);
        return true;
    }

    @Override
    public Object apply(Object o) {
        Object[] a = (Object[]) o;
        String tag = (String) a[0];
        Class<?> owner = (Class<?>) a[1];
        String renamed = (String) a[2];
        Object self = a[3];
        Object[] args = new Object[a.length - 4];
        System.arraycopy(a, 4, args, 0, args.length);
        if (tag.equals("move")) {
            try {
                onMove(self);
            } catch (Throwable t) {
                log("auto LAN failed: " + t);
            }
            return null;
        }
        if (tag.equals("hold")) {
            try {
                onHold(self);
            } catch (Throwable t) {
                log("could not wait for the friend's world: " + t);
            }
            return null;
        }
        if (tag.equals("wire")) {
            try {
                onWire(self);
            } catch (Throwable t) {
                log("connection check failed: " + t);
            }
            return null;
        }
        Method orig = original(owner, renamed);
        if (tag.equals("join")) return join(orig, self, args);
        if (tag.equals("marksent")) return ForgeMark.sent((String) call(orig, self, args));
        if (tag.equals("markreadnow")) {
            Object packet = args[0];
            try {
                packet = ForgeMark.read(packet);
            } catch (Throwable t) {
                log("could not read the address of a player: " + t);
            }
            return call(orig, self, new Object[]{packet});
        }
        if (tag.equals("markread")) return call(orig, self, new Object[]{ForgeMark.read((String) args[0])});
        if (tag.equals("world")) {
            boolean open = true;
            try {
                open = ForgeStart.ready(args[0].getClass().getClassLoader());
            } catch (Throwable t) {
                log("could not switch Forge events on: " + t);
            }
            return open ? call(orig, self, args) : null;
        }
        if (tag.equals("essential")) return essential(orig, self, args);
        if (tag.equals("tex")) return skins().textures(orig, self, args);
        if (tag.equals("packed")) return skins().packed(orig, self, args);
        if (tag.equals("unpack")) return skins().unpack(orig, self, args);
        if (tag.equals("has")) return hasJoined(orig, self, args);
        if (tag.equals("lan")) {
            Object r = call(orig, self, args);
            try {
                published(args, r);
            } catch (Throwable t) {
                log("no internet address: " + t);
            }
            return r;
        }
        return call(orig, self, args);
    }

    /** Світ відкрито для мережі нашою кнопкою чи самим гравцем (Esc, «Відкрити для мережі»). Порт: параметр або результат. */
    private void published(Object[] args, Object result) {
        int port = 0;
        for (Object a : args) if (a instanceof Integer) port = (Integer) a;
        if (Boolean.FALSE.equals(result) || result == null) return;
        if (result instanceof String && ((String) result).matches("\\d{1,5}")) port = Integer.parseInt((String) result);
        if (port <= 0) return;
        lanPort = port;
        near.open(port, cfg.host); // друг у цій самій мережі знайде світ і без інтернету
        rescue.opened(port);
        if (cfg.net && !cfg.mod) net.open(port);
    }

    /**
     * 26.12.2026: гра (до 1.20.1) вимикає читання з потоку входу, а вмикає в потоці мережі. Netty прибирає позначку
     * читання окремим завданням, і під час першого з'єднання воно інколи виконується після ввімкнення: у налаштуваннях
     * читання ввімкнено, а канал мовчить. Тут після кожної зміни стану, вже після всіх завдань у черзі, гра ще раз просить
     * канал читати. Якщо він і так читає, це нічого не змінює.
     */
    private static void onWire(Object connection) throws Exception {
        for (Class<?> c = connection.getClass(); c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                final Class<?> type = f.getType();
                if (!type.getName().equals("io.netty.channel.Channel") || Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                final Object channel = f.get(connection);
                if (channel == null) return;
                ((Executor) type.getMethod("eventLoop").invoke(channel)).execute(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            Method config = type.getMethod("config");
                            Object on = config.getReturnType().getMethod("isAutoRead").invoke(config.invoke(channel));
                            if (Boolean.TRUE.equals(on)) type.getMethod("read").invoke(channel);
                        } catch (Throwable t) {
                            log("connection check failed: " + t);
                        }
                    }
                });
                return;
            }
        }
    }

    // ------------------------------------------------------------------ гра гостя стартує раніше за світ друга

    /** Умовна адреса, з якою лаунчер запускає гру, доки світу ще немає: порт 1 ніхто не слухає. */
    static final String HOLD_HOST = "127.0.0.1";
    static final int HOLD_PORT = 1;
    /** Адреса світу друга з файла керування. */
    private volatile String joinTo;
    /** Перше з'єднання вже дочекалось завантаження гри ({@link Loading}). */
    private volatile boolean loaded;
    /** Друг пішов: чекати більше нічого. Діє, лише поки гра стоїть на екрані входу. */
    private volatile boolean quit;

    /**
     * 27.12.2026: виконується в окремому потоці входу, до самого з'єднання: на екрані гри «З'єднання з сервером», кнопка
     * «Скасувати» працює, час на вхід ще не йде. Є адреса: вона стає на місце умовної, і гра заходить як завжди. Гравець
     * сам пішов на інший сервер, скасував чи минув час: нічого не міняємо.
     */
    private void onHold(final Object thread) throws Exception {
        if (!loaded) {
            loaded = true; // далі гра вже завантажена, хоч би куди гравець заходив
            try {
                Loading.await(thread, new Loading.Stop() {
                    @Override
                    public boolean now() throws Exception {
                        return cancelled(thread);
                    }
                });
            } catch (Exception | LinkageError e) {
                log("could not see whether the game has loaded: " + e);
            }
        }
        if (cfg.hold <= 0) return;
        Field[] target = targetOf(thread);
        if (target == null) return;
        log("the game is ready, waiting for the friend's world");
        long until = System.currentTimeMillis() + cfg.hold * 1000L;
        String to;
        while ((to = joinTo) == null || to.isEmpty()) {
            if (cancelled(thread)) {
                log("the player does not want to wait any more");
                return;
            }
            if (quit || System.currentTimeMillis() > until) {
                log("the friend's world did not open" + (quit ? ", the friend is gone" : " in " + cfg.hold + " s"));
                if (cfg.leave) leave();
                return;
            }
            Thread.sleep(200);
        }
        int colon = to.lastIndexOf(':');
        String host = colon > 0 ? to.substring(0, colon) : to;
        int port = colon > 0 ? Integer.parseInt(to.substring(colon + 1)) : 25565;
        aim(thread, target, host, port);
        log("the friend's world is open, joining " + host + ":" + port);
    }

    /** Гра ще ні в якому світі, тож закрити її можна будь-коли. При exit сама гра може зависнути, тоді за 8 с halt. */
    private static void leave() {
        log("closing the game, there is nobody to join");
        Thread t = new Thread("GummerLAN quit") {
            public void run() {
                try {
                    Thread.sleep(8000);
                } catch (InterruptedException e) {
                    // закриваємо одразу
                }
                kill("halt");
            }
        };
        t.setDaemon(true);
        t.start();
        try {
            System.exit(0);
        } catch (SecurityException e) {
            kill("exit");
        }
    }

    /** Forge до 1.12.2 забороняє exit усім, крім себе (FMLSecurityManager), і це завжди Java 8: там працює прямий виклик. */
    private static void kill(String how) {
        try {
            Method m = Class.forName("java.lang.Shutdown").getDeclaredMethod(how, int.class);
            m.setAccessible(true);
            m.invoke(null, 0);
        } catch (Exception e) {
            Runtime.getRuntime().halt(0);
        }
    }

    /** Поля потоку з умовною адресою: рядок і число (до 1.17) або один об'єкт адреси (з 1.17); null, якщо адреса не наша. */
    private static Field[] targetOf(Object thread) throws Exception {
        Field text = null, number = null;
        for (Field f : thread.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            Object v = f.get(thread);
            if (f.getType() == String.class && HOLD_HOST.equals(v)) text = f;
            else if (f.getType() == int.class && Integer.valueOf(HOLD_PORT).equals(v)) number = f;
            else if (v != null && isHold(v)) return new Field[]{f};
        }
        return text != null && number != null ? new Field[]{text, number} : null;
    }

    /** ServerAddress гри: єдине поле типу HostAndPort (Guava, ім'я відкрите). */
    private static boolean isHold(Object address) throws Exception {
        for (Field f : address.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || !f.getType().getName().equals("com.google.common.net.HostAndPort")) continue;
            f.setAccessible(true);
            return (HOLD_HOST + ":" + HOLD_PORT).equals(String.valueOf(f.get(address)));
        }
        return false;
    }

    private static void aim(Object thread, Field[] target, String host, int port) throws Exception {
        if (target.length == 2) {
            target[0].set(thread, host);
            target[1].set(thread, port);
        } else {
            // єдиний статичний метод «рядок -> адреса» (parseString): є з 1.17, а конструктор у 26.4.1 уже інший
            Method parse = null;
            for (Method m : target[0].getType().getDeclaredMethods()) {
                if (Modifier.isStatic(m.getModifiers()) && m.getReturnType() == target[0].getType()
                        && m.getParameterTypes().length == 1 && m.getParameterTypes()[0] == String.class) parse = m;
            }
            if (parse == null) throw new NoSuchMethodException("server address from text in " + target[0].getType().getName());
            parse.setAccessible(true);
            target[0].set(thread, parse.invoke(null, host + ":" + port));
        }
        // запис сервера з умовною адресою (1.19.3 і новіші): за нею мапи та інші моди розрізняють світи
        for (Field f : thread.getClass().getDeclaredFields()) {
            f.setAccessible(true);
            Object v = Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive() ? null : f.get(thread);
            if (v == null || v.getClass().getName().startsWith("java.")) continue;
            for (Field k : v.getClass().getDeclaredFields()) {
                if (Modifier.isStatic(k.getModifiers()) || Modifier.isFinal(k.getModifiers()) || k.getType() != String.class) continue;
                try {
                    k.setAccessible(true);
                    if ((HOLD_HOST + ":" + HOLD_PORT).equals(k.get(v))) k.set(v, host + ":" + port);
                } catch (Exception e) {
                    // не вийшло: гра зайде і так
                }
            }
        }
    }

    /** «Скасувати» на екрані входу: єдина логічна змінна самого екрана (об'єкт, у якому створено потік). */
    private static boolean cancelled(Object thread) throws Exception {
        String outer = thread.getClass().getName();
        int cut = outer.lastIndexOf('$');
        if (cut < 0) return false;
        outer = outer.substring(0, cut);
        for (Field f : thread.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || !f.getType().getName().equals(outer)) continue;
            f.setAccessible(true);
            Object screen = f.get(thread);
            if (screen == null) return false;
            for (Field k : f.getType().getDeclaredFields()) {
                if (k.getType() != boolean.class || Modifier.isStatic(k.getModifiers())) continue;
                k.setAccessible(true);
                if (k.getBoolean(screen)) return true;
            }
        }
        return false;
    }

    private Method original(Class<?> owner, String renamed) {
        String key = owner.getName() + "#" + renamed + "@" + System.identityHashCode(owner);
        Method m = originals.get(key);
        if (m == null) {
            for (Method k : owner.getDeclaredMethods()) {
                if (k.getName().equals(renamed)) {
                    m = k;
                    break;
                }
            }
            if (m == null) throw new IllegalStateException("no " + renamed + " in " + owner.getName());
            try {
                m.setAccessible(true);
            } catch (RuntimeException ignored) {
                // публічний метод і так доступний
            }
            originals.put(key, m);
        }
        return m;
    }

    private volatile Skins skins;

    private Skins skins() {
        Skins k = skins;
        if (k == null) {
            synchronized (this) {
                if (skins == null) skins = new Skins(cfg);
                k = skins;
            }
        }
        return k;
    }

    /** Перший з методів-гетерів, що є в об'єкта (authlib до 6 getName, з 6 name). */
    static Object accessor(Object o, String... names) throws Exception {
        for (String n : names) {
            try {
                return o.getClass().getMethod(n).invoke(o);
            } catch (NoSuchMethodException ignored) {
                // інша версія authlib
            }
        }
        return null;
    }

    static Object call(Method m, Object self, Object[] args) {
        try {
            return m.invoke(self, args);
        } catch (InvocationTargetException e) {
            throw Hook.<RuntimeException>sneaky(e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T sneaky(Throwable t) throws T {
        throw (T) t;
    }

    private static boolean isA(Throwable t, String simpleNamePart) {
        for (Class<?> c = t.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getName().startsWith("com.mojang.authlib.") && c.getSimpleName().contains(simpleNamePart)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ вхід гравця з локальним акаунтом (клієнт)

    private Object join(Method orig, Object self, Object[] args) {
        try {
            return orig.invoke(self, args);
        } catch (InvocationTargetException e) {
            Throwable t = e.getCause();
            if (cfg.join && isA(t, "AuthenticationException")) {
                log("Mojang refused joinServer (" + t + "), continuing: local account");
                return null;
            }
            throw Hook.<RuntimeException>sneaky(t);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * 28.12.2026: дані Essential, які друг не може прийняти (мода в нього немає або версія інша), просто не йдуть, і він
     * заходить у світ. Потрібні вони лише для гри через сам Essential. Решта винятків іде далі, як і було.
     */
    static Object essential(Method orig, Object self, Object[] args) {
        try {
            return orig.invoke(self, args);
        } catch (InvocationTargetException e) {
            Throwable t = e.getCause();
            if (t instanceof UnsupportedOperationException && String.valueOf(t.getMessage()).contains("may not be sent")) {
                log("Essential data skipped, the friend cannot take it: " + t.getMessage());
                return null;
            }
            throw Hook.<RuntimeException>sneaky(t);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ перевірка гравця на хості

    private Object hasJoined(Method orig, Object self, Object[] args) {
        Object result;
        String why;
        try {
            result = orig.invoke(self, args);
            why = "not confirmed by Mojang";
        } catch (InvocationTargetException e) {
            Throwable t = e.getCause();
            // немає зв'язку з Mojang: гра в одній мережі без інтернету
            if ((cfg.admit || cfg.standby) && isA(t, "Unavailable")) {
                result = null;
                why = "Mojang unavailable (" + t + ")";
            } else {
                throw Hook.<RuntimeException>sneaky(t);
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
        String name = nameOf(args.length > 0 ? args[0] : null);
        // 29.11.2026: у режимі standby пускаються лише ніки, які хост схвалив кнопкою «Пустити»
        boolean ok = cfg.admit || (name != null && approved.contains(name.toLowerCase(java.util.Locale.ROOT)));
        if (result != null || !ok) return result;
        if (name == null || name.isEmpty()) return null;
        if (cfg.host != null && cfg.host.equalsIgnoreCase(name)) {
            log("NOT letting in '" + name + "': " + why + " and it is the host's own name");
            return null;
        }
        try {
            Object made = offlineResult(orig, name);
            log("letting in '" + name + "' with the offline UUID: " + why);
            return made;
        } catch (Throwable t) {
            log("could not make an offline profile for '" + name + "': " + t);
            return null;
        }
    }

    private static String nameOf(Object arg) {
        if (arg == null) return null;
        if (arg instanceof String) return (String) arg;
        for (String getter : new String[]{"getName", "name"}) {
            try {
                Object v = arg.getClass().getMethod(getter).invoke(arg);
                if (v instanceof String) return (String) v;
            } catch (Throwable ignored) {
                // інша версія authlib
            }
        }
        return null;
    }

    /** GameProfile(офлайн-UUID, нік), а для authlib 5+ ще й обгортка ProfileResult(profile). */
    private static Object offlineResult(Method orig, String name) throws Exception {
        Class<?> owner = orig.getDeclaringClass();
        ClassLoader cl = owner.getClassLoader();
        Class<?> gp = Class.forName("com.mojang.authlib.GameProfile", false, cl);
        UUID id = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
        Object profile = gp.getConstructor(UUID.class, String.class).newInstance(id, name);
        Class<?> ret = orig.getReturnType();
        if (ret.isInstance(profile)) return profile;
        for (Constructor<?> c : ret.getConstructors()) {
            Class<?>[] p = c.getParameterTypes();
            if (p.length == 1 && p[0].isAssignableFrom(gp)) return c.newInstance(profile);
        }
        throw new IllegalStateException("no " + ret.getName() + "(GameProfile)");
    }

    // ------------------------------------------------------------------ відкриття світу для мережі

    private void onMove(Object listener) throws Exception {
        if (!(cfg.autolan || cfg.standby) || lanClass == null) return;
        synchronized (seenListeners) {
            if (seenListeners.containsKey(listener)) return;
            seenListeners.put(listener, Boolean.TRUE);
        }
        final Object server = findServer(listener);
        if (server == null) {
            log("auto LAN: integrated server not found near " + listener.getClass().getName());
            return;
        }
        currentServer = new java.lang.ref.WeakReference<Object>(server);
        if (cfg.autolan || openWanted) {
            openWanted = false;
            openWorld(server);
        }
    }

    /** Відкрити світ цього сервера для мережі (один раз на сервер), у потоці гри. */
    private void openWorld(final Object server) throws Exception {
        synchronized (openedServers) {
            if (openedServers.containsKey(server)) return;
            openedServers.put(server, Boolean.TRUE);
        }
        Runnable task = new Runnable() {
            @Override
            public void run() {
                try {
                    publish(server);
                } catch (Throwable t) {
                    log("auto LAN failed: " + t);
                }
            }
        };
        if (!runOnClient(server, task)) log("auto LAN: client thread not found, world stays closed");
    }

    private Object findServer(Object listener) throws Exception {
        for (Class<?> c = listener.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                Object v;
                try {
                    f.setAccessible(true);
                    v = f.get(listener);
                } catch (RuntimeException e) {
                    continue;
                }
                if (v != null && isLanServer(v.getClass())) return v;
            }
        }
        return null;
    }

    private boolean isLanServer(Class<?> c) {
        for (; c != null; c = c.getSuperclass()) if (c.getName().equals(lanClass)) return true;
        return false;
    }

    /** Код «Відкрити для мережі» чіпає клієнтського гравця і вікно, тож як і кнопка: у потоці клієнта. */
    private boolean runOnClient(Object server, Runnable task) throws Exception {
        Class<?> sc = server.getClass();
        while (sc != null && !sc.getName().equals(lanClass)) sc = sc.getSuperclass();
        if (sc == null) return false;
        for (Field f : sc.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
            f.setAccessible(true);
            Object v = f.get(server);
            if (v == null || v == server) continue;
            if (v instanceof Executor && !(v instanceof Thread)) { // 1.14+: Minecraft це черга задач клієнта
                ((Executor) v).execute(task);
                return true;
            }
            for (Method m : v.getClass().getMethods()) { // 1.8-1.12: Minecraft.addScheduledTask(Runnable)
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 1 && p[0] == Runnable.class
                        && m.getReturnType().getName().equals("com.google.common.util.concurrent.ListenableFuture")) {
                    m.invoke(v, task);
                    return true;
                }
            }
        }
        return false;
    }

    private void publish(Object server) throws Exception {
        Method pm = null;
        for (Class<?> c = server.getClass(); c != null && pm == null; c = c.getSuperclass()) {
            if (!c.getName().equals(lanClass)) continue;
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(lanMethod) && descOf(m).equals(lanDesc)) pm = m;
            }
        }
        if (pm == null) {
            log("auto LAN: " + lanMethod + lanDesc + " not found at run time");
            return;
        }
        pm.setAccessible(true);
        Class<?>[] types = pm.getParameterTypes();
        Object[] args = new Object[types.length];
        World world = null;
        for (int i = 0; i < types.length; i++) {
            Class<?> t = types[i];
            if (t == int.class) {
                args[i] = freePort();
            } else if (t == boolean.class) {
                if (world == null) world = World.current();
                if (world == null) {
                    log("auto LAN: level.dat not readable, world stays closed");
                    return;
                }
                args[i] = cfg.cheats || world.allowCommands;
            } else if (t.isEnum()) {
                Object lan = constant(t, "LAN");
                if (lan != null) {
                    args[i] = lan;
                } else {
                    if (world == null) world = World.current();
                    if (world == null) {
                        log("auto LAN: level.dat not readable, world stays closed");
                        return;
                    }
                    args[i] = gameType(t, world.gameType);
                    if (args[i] == null) {
                        log("auto LAN: game mode " + world.gameType + " not matched in " + t.getName());
                        return;
                    }
                }
            } else {
                log("auto LAN: unexpected parameter " + t.getName());
                return;
            }
        }
        Object r = pm.invoke(server, args);
        boolean ok = r instanceof Boolean ? (Boolean) r : r != null;
        StringBuilder sb = new StringBuilder();
        for (Object x : args) sb.append(sb.length() == 0 ? "" : ", ").append(x);
        log((ok ? "world opened for LAN" : "opening the world for LAN failed") + " (" + sb + ") -> " + r
                + (world != null ? ", world " + world.dir.getName() : ""));
    }

    private static String descOf(Method m) {
        StringBuilder sb = new StringBuilder("(");
        for (Class<?> p : m.getParameterTypes()) sb.append(desc(p));
        return sb.append(')').append(desc(m.getReturnType())).toString();
    }

    private static String desc(Class<?> c) {
        if (c == void.class) return "V";
        if (c == boolean.class) return "Z";
        if (c == int.class) return "I";
        if (c == long.class) return "J";
        if (c == byte.class) return "B";
        if (c == char.class) return "C";
        if (c == short.class) return "S";
        if (c == float.class) return "F";
        if (c == double.class) return "D";
        if (c.isArray()) return c.getName().replace('.', '/');
        return "L" + c.getName().replace('.', '/') + ";";
    }

    private static int freePort() {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        } catch (IOException e) {
            return 25564;
        }
    }

    private static Object constant(Class<?> e, String name) {
        for (Object k : e.getEnumConstants()) if (((Enum<?>) k).name().equals(name)) return k;
        return null;
    }

    private static final String[] MODES = {"survival", "creative", "adventure", "spectator"};

    /**
     * Константа режиму гри з номером {@code id} з level.dat. Імена констант зашифровані, тож шукаємо метод без
     * параметрів, що повертає «survival» / «creative» (ім'я режиму є в усіх версіях).
     */
    static Object gameType(Class<?> e, int id) {
        if (id < 0 || id >= MODES.length) return null;
        Object[] all = e.getEnumConstants();
        for (Method m : e.getDeclaredMethods()) {
            if (Modifier.isStatic(m.getModifiers()) || m.getParameterTypes().length != 0 || m.getReturnType() != String.class) continue;
            try {
                m.setAccessible(true);
                Object hit = null;
                boolean other = false;
                for (Object k : all) {
                    Object v = m.invoke(k);
                    if (MODES[id].equals(v)) hit = k;
                    else if (v != null && java.util.Arrays.asList(MODES).contains(v)) other = true;
                }
                if (hit != null && other) return hit;
            } catch (Throwable ignored) {
                // не той метод
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ level.dat поточного світу

    static final class World {
        final File dir;
        int gameType;
        boolean allowCommands;

        World(File dir) {
            this.dir = dir;
        }

        /** Світ, який гра зараз тримає відкритим: найсвіжіший session.lock у saves. */
        static World current() {
            File saves = new File(gameDir(), "saves");
            File[] dirs = saves.listFiles();
            if (dirs == null) return null;
            File best = null;
            long bestTime = 0;
            for (File d : dirs) {
                File lock = new File(d, "session.lock");
                if (lock.isFile() && lock.lastModified() > bestTime) {
                    bestTime = lock.lastModified();
                    best = d;
                }
            }
            if (best == null) return null;
            World w = new World(best);
            try (InputStream in = new DataInputStream(new GZIPInputStream(new FileInputStream(new File(best, "level.dat"))))) {
                DataInputStream d = (DataInputStream) in;
                if (d.readByte() != 10) return null;
                d.skipBytes(d.readUnsignedShort());
                if (!readRoot(d, w)) return null;
                return w;
            } catch (IOException e) {
                log("level.dat: " + e);
                return null;
            }
        }

        private static boolean readRoot(DataInputStream d, World w) throws IOException {
            while (true) {
                int t = d.readByte();
                if (t == 0) return false;
                String n = d.readUTF();
                if (t == 10 && n.equals("Data")) {
                    readData(d, w);
                    return true;
                }
                skip(d, t);
            }
        }

        private static void readData(DataInputStream d, World w) throws IOException {
            while (true) {
                int t = d.readByte();
                if (t == 0) return;
                String n = d.readUTF();
                if (t == 3 && n.equals("GameType")) w.gameType = d.readInt();
                else if (t == 1 && n.equals("allowCommands")) w.allowCommands = d.readByte() != 0;
                else skip(d, t);
            }
        }

        private static void skip(DataInputStream d, int t) throws IOException {
            switch (t) {
                case 1: d.skipBytes(1); break;
                case 2: d.skipBytes(2); break;
                case 3: case 5: d.skipBytes(4); break;
                case 4: case 6: d.skipBytes(8); break;
                case 7: d.skipBytes(d.readInt()); break;
                case 8: d.skipBytes(d.readUnsignedShort()); break;
                case 9: {
                    int et = d.readByte();
                    int n = d.readInt();
                    for (int i = 0; i < n; i++) skip(d, et);
                    break;
                }
                case 10: {
                    while (true) {
                        int ct = d.readByte();
                        if (ct == 0) break;
                        d.skipBytes(d.readUnsignedShort());
                        skip(d, ct);
                    }
                    break;
                }
                case 11: d.skipBytes(4 * d.readInt()); break;
                case 12: d.skipBytes(8 * d.readInt()); break;
                default: throw new IOException("nbt tag " + t);
            }
        }

        static File gameDir() {
            String cmd = System.getProperty("sun.java.command", "");
            String[] parts = cmd.split(" ");
            for (int i = 0; i < parts.length - 1; i++) {
                if (parts[i].equals("--gameDir")) {
                    // шлях міг містити пробіли: беремо до наступного «--»
                    StringBuilder sb = new StringBuilder(parts[i + 1]);
                    for (int k = i + 2; k < parts.length && !parts[k].startsWith("--"); k++) sb.append(' ').append(parts[k]);
                    File f = new File(sb.toString());
                    if (f.isDirectory()) return f;
                }
            }
            return new File(".").getAbsoluteFile();
        }

        @Override
        public String toString() {
            return dir.getName() + " gameType=" + gameType + " cheats=" + allowCommands;
        }
    }
}
