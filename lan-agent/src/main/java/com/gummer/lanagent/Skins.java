/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.lanagent;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * 07.12.2026: скін-система лаунчера (план {@code СКІН-СИСТЕМА.md}). Гравець без скіна отримує скін GummerCraft:
 * текстуру з підписом Mojang (MineSkin), яку SkinsRestorer тримає в своїй базі. Гра перевіряє підпис сама, як для
 * будь-якого скіна, ключі Mojang не підміняються.
 *
 * <p>Правило одне: агент дає скін лише тому, у кого скіна немає. Скін від сервера, ліцензії чи мода не чіпається.</p>
 * <ul>
 * <li><b>Свій скін</b> (нік {@code host}): з файлу {@code gummer-skin.txt} у теці гри, який лаунчер пише перед
 *     запуском. Без мережі.</li>
 * <li><b>Скіни інших</b>: за ніком з нашого сервера ({@code /api/launcher/textures}), лише якщо UUID гравця дорівнює
 *     офлайн-UUID його ніка (так ліцензійні гравці, NPC і рядки табу відсіюються самі). Запити пачками, відповідь
 *     «немає» теж пам'ятається. У потоці малювання мережа ніколи не чекається; в інших потоках не довше 2 с. Два збої
 *     мережі поспіль, і агент до кінця гри більше не питає.</li>
 * </ul>
 * <p>22.12.2026 (гаммер: «З'єднуй плащі з лаунчера з грою (як скіни)»): плащ з «Прикрас» лаунчера. Своє правило: плащ
 * отримує і той, у кого скін уже є, але лише якщо плаща в нього немає (плащ від Mojang чи сервера не чіпається), і лише
 * картинка з нашої адреси {@link #CAPES}. Будь-яка помилка: усе як було, без плаща.</p>
 * Де що в authlib: до 1.20.1 {@code getTextures(GameProfile, boolean)}, з 1.20.2 {@code getPackedTextures} (потік
 * малювання: лише позначка з ніком) і {@code unpackTextures} (фоновий потік: справжній скін замість позначки).
 */
final class Skins {

    static final String FILE = "gummer-skin.txt";
    static final String MARK = "gummer-skin:";
    /** 1.20.2+: «скін свій, додай лише плащ»: {@code gummer-cape:<нік>|<справжні текстури>}, підпис справжній. */
    static final String CAPE_MARK = "gummer-cape:";
    static final String CAPES = "https://skin.gummercraft.fun/resources/capes/";
    private static final String DEFAULT_API = "https://skin.gummercraft.fun/api/launcher/textures";
    private static final String[] NONE = new String[0];
    private static final int BATCH = 32;
    private static final long WAIT_MS = 2000;

    private final Hook.Config cfg;
    private final String api;
    private volatile String[] own;
    private volatile boolean ownRead;
    /** Нік малими → {текстура чи null, підпис чи null, адреса плаща чи null} або {@link #NONE}. */
    private final Map<String, String[]> cache = new ConcurrentHashMap<String, String[]>();
    /** Офлайн-UUID ніків: профіль у кадрі перевіряється часто. */
    private final Map<String, UUID> offlineIds = new ConcurrentHashMap<String, UUID>();
    /** Нік → {справжні текстури, позначка з плащем}: щоб не складати той самий рядок у кожному кадрі. */
    private final Map<String, Object[]> marked = new ConcurrentHashMap<String, Object[]>();
    private final Map<String, CountDownLatch> waiting = new ConcurrentHashMap<String, CountDownLatch>();
    private final LinkedBlockingQueue<String> queue = new LinkedBlockingQueue<String>();
    private volatile Thread worker;
    private volatile int failures;
    private volatile boolean off;

    Skins(Hook.Config cfg) {
        this.cfg = cfg;
        String a = System.getProperty("gummer.skins.api");
        this.api = a != null && a.startsWith("http") ? a : DEFAULT_API;
        userAgent();
    }

    /**
     * Картинку плаща качає сама гра, з Java 8 вона представляється «Java/1.8.0_...», а таким Cloudflare відмовляє (403).
     * Властивість дописує назву спереду. Чуже значення і новіші Java не чіпаються.
     */
    private static void userAgent() {
        try {
            if (System.getProperty("java.version", "").startsWith("1.") && System.getProperty("http.agent") == null) System.setProperty("http.agent", "Minecraft");
        } catch (SecurityException ignored) {
            // без плаща
        }
    }

    // ------------------------------------------------------------------ обгортки authlib

    /** {@code getTextures(GameProfile, boolean)}: authlib до 1.20.1. */
    Object textures(Method orig, Object self, Object[] args) {
        Object r = Hook.call(orig, self, args);
        try {
            if (!(r instanceof Map) || args.length < 1) return r;
            String[] s = lookup(args[0], mayWait());
            if (s == null) return r;
            ClassLoader cl = orig.getDeclaringClass().getClassLoader();
            if (((Map<?, ?>) r).isEmpty() && s[0] != null) {
                Object[] again = args.clone();
                again[0] = profileWith(cl, args[0], s);
                Object r2 = orig.invoke(self, again);
                if (r2 instanceof Map && !((Map<?, ?>) r2).isEmpty()) r = r2;
            }
            return s[2] == null ? r : withCape(cl, (Map<?, ?>) r, s[2]);
        } catch (Throwable t) {
            once("textures", t);
            return r;
        }
    }

    /** {@code getPackedTextures(GameProfile)}: authlib 5+ (1.20.2+), потік малювання. */
    Object packed(Method orig, Object self, Object[] args) {
        Object r = Hook.call(orig, self, args);
        try {
            if (args.length < 1) return r;
            String name = eligible(args[0]);
            if (name == null) return r;
            String key = name.toLowerCase(Locale.ROOT);
            String[] c = isOwn(name) ? own() : cache.get(key);
            if (c == NONE || c == null && (off || isOwn(name))) return r;
            if (c == null) request(key);
            ClassLoader cl = orig.getDeclaringClass().getClassLoader();
            if (r == null) return property(cl, MARK + name, null);
            if (c != null && c[2] == null) return r; // скін є, плаща в нас немає
            String value = String.valueOf(Hook.accessor(r, "value", "getValue"));
            Object[] m = marked.get(key);
            if (m == null || !value.equals(m[0])) {
                Object sig = Hook.accessor(r, "signature", "getSignature");
                m = new Object[]{value, property(cl, CAPE_MARK + name + "|" + value, sig == null ? null : String.valueOf(sig))};
                marked.put(key, m);
            }
            return m[1];
        } catch (Throwable t) {
            once("packed", t);
            return r;
        }
    }

    /** {@code unpackTextures(Property)}: authlib 5+, фоновий потік гри. */
    Object unpack(Method orig, Object self, Object[] args) {
        String value = null;
        try {
            value = args.length > 0 ? String.valueOf(Hook.accessor(args[0], "value", "getValue")) : null;
        } catch (Throwable ignored) {
            // інша authlib
        }
        ClassLoader cl = orig.getDeclaringClass().getClassLoader();
        if (value != null && value.startsWith(CAPE_MARK)) {
            int i = value.indexOf('|');
            Object[] again = args.clone();
            try {
                Object sig = Hook.accessor(args[0], "signature", "getSignature");
                again[0] = property(cl, value.substring(i + 1), sig == null ? null : String.valueOf(sig));
            } catch (Throwable t) {
                once("cape", t);
                return empty(orig);
            }
            return caped(cl, Hook.call(orig, self, again), value.substring(CAPE_MARK.length(), i));
        }
        if (value == null || !value.startsWith(MARK)) return Hook.call(orig, self, args);
        String name = value.substring(MARK.length());
        String[] s = null;
        try {
            s = isOwn(name) ? own() : waitFor(name.toLowerCase(Locale.ROOT), true);
            if (s != null && s[0] != null) {
                Object[] again = args.clone();
                again[0] = property(cl, s[0], s[1]);
                return caped(cl, Hook.call(orig, self, again), name);
            }
        } catch (Throwable t) {
            once("unpack", t);
        }
        // скіна немає: порожні текстури (позначку саму authlib розібрати не зможе) і, можливо, плащ
        Object none = empty(orig);
        if (none != null) return caped(cl, none, name);
        Object[] again = args.clone();
        try {
            again[0] = property(cl, "", null);
        } catch (Throwable t2) {
            return null;
        }
        return Hook.call(orig, self, again);
    }

    private static Object empty(Method unpack) {
        try {
            return unpack.getReturnType().getField("EMPTY").get(null);
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------------ плащ

    /** Authlib до 1.20.1: копія таблиці текстур з плащем, якщо його там немає. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object withCape(ClassLoader cl, Map<?, ?> r, String url) throws Exception {
        Class type = Class.forName("com.mojang.authlib.minecraft.MinecraftProfileTexture$Type", false, cl);
        Object cape = Enum.valueOf(type, "CAPE");
        if (r.containsKey(cape)) return r;
        Map m = new HashMap(r);
        m.put(cape, texture(cl, url));
        return m;
    }

    private static Object texture(ClassLoader cl, String url) throws Exception {
        Class<?> t = Class.forName("com.mojang.authlib.minecraft.MinecraftProfileTexture", false, cl);
        try {
            return t.getConstructor(String.class, Map.class).newInstance(url, new HashMap<String, String>());
        } catch (NoSuchMethodException e) {
            return t.getConstructor(String.class).newInstance(url); // найстаріша authlib
        }
    }

    /** Authlib 5+: ті самі текстури з плащем; немає чого додати чи помилка: як було. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Object caped(ClassLoader cl, Object r, String name) {
        try {
            String[] s = r == null ? null : isOwn(name) ? own() : waitFor(name.toLowerCase(Locale.ROOT), true);
            if (s == null || s[2] == null || Hook.accessor(r, "cape") != null) return r;
            Object skin = Hook.accessor(r, "skin"), state = Hook.accessor(r, "signatureState");
            // гра малює іншого гравця лише з підписаними текстурами; без скіна підписувати нічого, тож плащ не губиться
            if (skin == null) state = Enum.valueOf((Class) state.getClass(), "SIGNED");
            for (java.lang.reflect.Constructor<?> c : r.getClass().getDeclaredConstructors()) {
                if (c.getParameterTypes().length == 4) return c.newInstance(skin, texture(cl, s[2]), Hook.accessor(r, "elytra"), state);
            }
        } catch (Throwable t) {
            once("cape", t);
        }
        return r;
    }

    /** Лише наші картинки: сервер помилився чи його підмінили, а гра чужого не завантажить. */
    static String goodCape(Object url) {
        return url instanceof String && ((String) url).startsWith(CAPES) && ((String) url).substring(CAPES.length()).matches("[a-z0-9_]{1,40}[.]png") ? (String) url : null;
    }

    // ------------------------------------------------------------------ хто отримує скін

    /** Скін для цього профілю або null. */
    private String[] lookup(Object profile, boolean mayWait) throws Exception {
        String name = eligible(profile);
        if (name == null) return null;
        if (isOwn(name)) return own();
        return waitFor(name.toLowerCase(Locale.ROOT), mayWait);
    }

    /** Нік, якщо профіль може отримати наш скін: свій нік або офлайн-UUID, що відповідає ніку. */
    private String eligible(Object profile) throws Exception {
        if (profile == null) return null;
        Object n = Hook.accessor(profile, "getName", "name");
        if (!(n instanceof String)) return null;
        String name = (String) n;
        if (!name.matches("[A-Za-z0-9_]{1,32}")) return null;
        if (isOwn(name)) return name;
        Object id = Hook.accessor(profile, "getId", "id");
        UUID mine = offlineIds.get(name);
        if (mine == null) {
            if (offlineIds.size() > 2000) offlineIds.clear();
            offlineIds.put(name, mine = offline(name));
        }
        if (!(id instanceof UUID) || !id.equals(mine)) return null;
        return name;
    }

    private boolean isOwn(String name) {
        return cfg.host != null && cfg.host.equalsIgnoreCase(name);
    }

    static UUID offline(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    /** Свій скін з файлу лаунчера (раз за гру). */
    private String[] own() {
        if (ownRead) return own;
        synchronized (this) {
            if (ownRead) return own;
            String v = null, s = null, cape = null;
            try {
                File f = new File(Hook.World.gameDir(), FILE);
                if (f.isFile()) {
                    for (String line : new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\\r?\\n")) {
                        if (line.startsWith("value=")) v = line.substring(6).trim();
                        else if (line.startsWith("signature=")) s = line.substring(10).trim();
                        else if (line.startsWith("cape=")) cape = goodCape(line.substring(5).trim());
                    }
                }
            } catch (Throwable t) {
                Hook.log("skins: could not read " + FILE + ": " + t);
            }
            boolean skin = v != null && !v.isEmpty() && s != null && !s.isEmpty();
            own = skin || cape != null ? new String[]{skin ? v : null, skin ? s : null, cape} : null;
            ownRead = true;
            Hook.log("skins: own skin " + (skin ? "from the launcher" : "not set") + (cape == null ? "" : ", cape " + cape.substring(CAPES.length())));
            return own;
        }
    }

    /** Потік малювання гри не чекає мережі ніколи. */
    private static boolean mayWait() {
        String t = Thread.currentThread().getName();
        return !(t.equals("Render thread") || t.equals("Client thread") || t.equals("main") || t.startsWith("Server thread"));
    }

    // ------------------------------------------------------------------ запити до сервера

    private String[] waitFor(String key, boolean mayWait) throws InterruptedException {
        String[] c = cache.get(key);
        if (c != null) return c == NONE ? null : c;
        if (off) return null;
        CountDownLatch l = request(key);
        if (!mayWait) return null;
        l.await(WAIT_MS, TimeUnit.MILLISECONDS);
        c = cache.get(key);
        return c == null || c == NONE ? null : c;
    }

    private CountDownLatch request(String key) {
        CountDownLatch l = new CountDownLatch(1);
        CountDownLatch was = waiting.putIfAbsent(key, l);
        if (was != null) return was;
        queue.add(key);
        startWorker();
        return l;
    }

    private void startWorker() {
        if (worker != null) return;
        synchronized (this) {
            if (worker != null) return;
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true) {
                        try {
                            List<String> batch = new ArrayList<String>();
                            batch.add(queue.take());
                            Thread.sleep(80); // ще кілька ніків з того самого табу
                            queue.drainTo(batch, BATCH - 1);
                            fetch(batch);
                        } catch (InterruptedException e) {
                            return;
                        } catch (Throwable t) {
                            Hook.log("skins: worker error: " + t);
                        }
                    }
                }
            }, "GummerSkins");
            t.setDaemon(true);
            worker = t;
            t.start();
        }
    }

    private void fetch(List<String> batch) {
        try {
            if (off) return;
            Map<String, String[]> got = post(batch);
            failures = 0;
            for (String k : batch) {
                String[] s = got.get(k);
                cache.put(k, s != null ? s : NONE);
            }
            Hook.log("skins: asked " + batch.size() + ", got " + got.size());
        } catch (Throwable t) {
            int f = ++failures;
            Hook.log("skins: request failed (" + f + "): " + t);
            if (f >= 2) {
                off = true;
                Hook.log("skins: server unreachable, no more requests in this game");
            }
        } finally {
            for (String k : batch) {
                CountDownLatch l = waiting.remove(k);
                if (l != null) l.countDown();
            }
        }
    }

    private Map<String, String[]> post(List<String> names) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String n : names) sb.append(sb.length() == 0 ? "" : ",").append(n);
        byte[] body = ("names=" + URLEncoder.encode(sb.toString(), "UTF-8")).getBytes(StandardCharsets.UTF_8);
        HttpURLConnection c = (HttpURLConnection) new URL(api).openConnection();
        c.setConnectTimeout(2000);
        c.setReadTimeout(3000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("User-Agent", "GummerCraft-SkinAgent");
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
        try (OutputStream o = c.getOutputStream()) {
            o.write(body);
        }
        int code = c.getResponseCode();
        if (code != 200) throw new java.io.IOException("HTTP " + code);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > (1 << 20)) throw new java.io.IOException("response too big");
            }
        }
        Object root = new Json(new String(bo.toByteArray(), StandardCharsets.UTF_8)).value();
        Map<String, String[]> out = new HashMap<String, String[]>();
        if (!(root instanceof Map)) throw new java.io.IOException("not JSON");
        Object skins = ((Map<?, ?>) root).get("skins");
        Object capes = ((Map<?, ?>) root).get("capes");
        if (capes instanceof Map) for (Map.Entry<?, ?> e : ((Map<?, ?>) capes).entrySet()) {
            String url = goodCape(e.getValue());
            if (url != null) out.put(String.valueOf(e.getKey()).toLowerCase(Locale.ROOT), new String[]{null, null, url});
        }
        if (!(skins instanceof Map)) return out;
        for (Map.Entry<?, ?> e : ((Map<?, ?>) skins).entrySet()) {
            if (!(e.getValue() instanceof Map)) continue;
            Map<?, ?> m = (Map<?, ?>) e.getValue();
            Object v = m.get("value"), s = m.get("signature"), from = m.get("from");
            if (!(v instanceof String) || !(s instanceof String)) continue;
            // скін StalDayZ замість GummerCraft лише там, де лаунчер дозволив (не в збірках GummerCraft)
            if ("dayz".equals(from) && !cfg.dayz) continue;
            String key = String.valueOf(e.getKey()).toLowerCase(Locale.ROOT);
            String[] cape = out.get(key);
            out.put(key, new String[]{(String) v, (String) s, cape == null ? null : cape[2]});
        }
        return out;
    }

    // ------------------------------------------------------------------ authlib через рефлексію

    static Object property(ClassLoader cl, String value, String signature) throws Exception {
        Class<?> p = Class.forName("com.mojang.authlib.properties.Property", false, cl);
        return p.getConstructor(String.class, String.class, String.class).newInstance("textures", value, signature);
    }

    /** Копія профілю (той самий UUID і нік) з нашим скіном: профіль гри не змінюється. */
    private static Object profileWith(ClassLoader cl, Object profile, String[] s) throws Exception {
        Class<?> gp = Class.forName("com.mojang.authlib.GameProfile", false, cl);
        Object id = Hook.accessor(profile, "getId", "id"), name = Hook.accessor(profile, "getName", "name");
        Object copy = gp.getConstructor(UUID.class, String.class).newInstance(id, name);
        Object map = Hook.accessor(copy, "getProperties", "properties");
        for (Method m : map.getClass().getMethods()) {
            if (m.getName().equals("put") && m.getParameterTypes().length == 2) {
                m.invoke(map, "textures", property(cl, s[0], s[1]));
                return copy;
            }
        }
        throw new IllegalStateException("no PropertyMap.put");
    }

    private volatile boolean warned;

    private void once(String where, Throwable t) {
        if (t instanceof InvocationTargetException && t.getCause() != null) t = t.getCause();
        if (warned) return;
        warned = true;
        Hook.log("skins: " + where + " failed, the game goes on without our skin: " + t);
    }

    // ------------------------------------------------------------------ найменший JSON (агент без залежностей)

    static final class Json {
        private final String s;
        private int i;

        Json(String s) {
            this.s = s;
        }

        Object value() {
            ws();
            if (i >= s.length()) throw new IllegalArgumentException("end");
            char c = s.charAt(i);
            if (c == '{') {
                i++;
                Map<String, Object> m = new HashMap<String, Object>();
                ws();
                if (peek('}')) return m;
                while (true) {
                    ws();
                    String k = string();
                    ws();
                    expect(':');
                    m.put(k, value());
                    ws();
                    if (peek('}')) return m;
                    expect(',');
                }
            }
            if (c == '[') {
                i++;
                List<Object> l = new ArrayList<Object>();
                ws();
                if (peek(']')) return l;
                while (true) {
                    l.add(value());
                    ws();
                    if (peek(']')) return l;
                    expect(',');
                }
            }
            if (c == '"') return string();
            int st = i;
            while (i < s.length() && ",}] \t\r\n".indexOf(s.charAt(i)) < 0) i++;
            String w = s.substring(st, i);
            if (w.equals("true")) return Boolean.TRUE;
            if (w.equals("false")) return Boolean.FALSE;
            if (w.equals("null")) return null;
            return w;
        }

        private String string() {
            expect('"');
            StringBuilder b = new StringBuilder();
            while (true) {
                char c = s.charAt(i++);
                if (c == '"') return b.toString();
                if (c != '\\') {
                    b.append(c);
                    continue;
                }
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': b.append('\n'); break;
                    case 't': b.append('\t'); break;
                    case 'r': b.append('\r'); break;
                    case 'b': b.append('\b'); break;
                    case 'f': b.append('\f'); break;
                    case 'u': b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                    default: b.append(e);
                }
            }
        }

        private void ws() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        private boolean peek(char c) {
            if (i < s.length() && s.charAt(i) == c) {
                i++;
                return true;
            }
            return false;
        }

        private void expect(char c) {
            if (!peek(c)) throw new IllegalArgumentException("expected " + c + " at " + i);
        }
    }
}
