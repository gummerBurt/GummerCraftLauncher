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
        /** 26.12.2026: гра одразу заходить на сервер, стежити, щоб з'єднання справді читалось ({@link #onWire}). */
        boolean wire;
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
                else if (k.equals("host")) c.host = v.isEmpty() ? null : v;
            }
            return c;
        }

        @Override
        public String toString() {
            return "autolan=" + autolan + " admit=" + admit + " join=" + join + " standby=" + standby + " skins=" + skins + " dayz=" + dayz + " wire=" + wire + " net=" + net + " host=" + host;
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
        if (cfg.standby) startControl();
    }

    /** Другий {@code -javaagent} у тій самій грі: його прапорці додаються до цих (див. {@code Agent.premain}). */
    synchronized void merge(Config more) {
        boolean wasStandby = cfg.standby;
        cfg.autolan |= more.autolan;
        cfg.admit |= more.admit;
        cfg.join |= more.join;
        cfg.standby |= more.standby;
        cfg.skins |= more.skins;
        cfg.dayz |= more.dayz;
        cfg.wire |= more.wire;
        cfg.net |= more.net;
        if (cfg.host == null) cfg.host = more.host;
        log("second agent merged: " + cfg);
        if (cfg.standby && !wasStandby) startControl();
    }

    // ------------------------------------------------------------------ команди лаунчера (standby)

    /** Ніки (нижній регістр), яких хост схвалив кнопкою «Пустити»: пускаються без підтвердження Mojang. */
    private volatile java.util.Set<String> approved = java.util.Collections.emptySet();
    /** Сервер одиночного світу, у якому зараз гравець (з першого руху), для «відкрити зараз». */
    private volatile java.lang.ref.WeakReference<Object> currentServer;
    /** Лаунчер попросив відкрити світ, а гравець ще не в світі: відкрити, щойно з'явиться. */
    private volatile boolean openWanted;
    static final String CONTROL = "gummer-lan-control.txt";
    private final Net net = new Net();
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
            if (lanPort > 0 && !Net.free(lanPort)) net.open(lanPort);
        }
        if (!open) return;
        java.lang.ref.WeakReference<Object> ref = currentServer;
        Object server = ref == null ? null : ref.get();
        if (server != null) openWorld(server);
        else openWanted = true;
    }

    static void log(String s) {
        System.out.println("[GummerLAN] " + s);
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
        if (cfg.net) net.open(port);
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
                args[i] = world.allowCommands;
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
