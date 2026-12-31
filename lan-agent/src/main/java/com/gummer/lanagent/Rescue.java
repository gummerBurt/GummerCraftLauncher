/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.lanagent;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 31.12.2026 (тікети #734, #791; гаммер: «на всі версії зробимо запобіжник, а не будемо під кожну окрему версію»): один
 * запасний шлях для «Гри з другом» на будь-якій версії гри і модлоадері. Дивиться не на те, хто мав дати адресу, а чи вона
 * є і чи за нею справді відповідає цей світ. Немає або не відповідає: відкриває тунель лаунчера ({@link Net}), який сам
 * переходить на наш ретранслятор, коли {@code e4mc.link} лежить.
 *
 * <p>Рятує, коли: мод збірки (e4mc, e4all) не дав адреси чи загубив її посеред гри; ретранслятор мода дав адресу, але нікого
 * не пускає; агент не впізнав відкриття світу в новій версії гри (порт береться з журналу гри).</p>
 */
final class Rescue {

    /** Що каже журнал гри. */
    static final Pattern PORT = Pattern.compile("(?i)(?:(?:^|\\]: )started (?:serving )?on |published lan server on port |local game hosted on port \\[?)(\\d{2,5})\\b");
    /**
     * 31.12.2026: Minecraft 26.x пише «Published LAN server on port», і запасний шлях цього рядка не знав. Щоб наступна зміна
     * тексту його не вимкнула: будь-який рядок, схожий на відкритий порт. Чи це світ, каже сам порт, а не текст ({@link #mine}).
     */
    static final Pattern MAYBE = Pattern.compile("(?i)\\b(?:port|lan|serving|listening|published|started|opened|hosted|bound)\\b[^\\r\\n]{0,80}?\\b(\\d{4,5})\\b");
    private static final int MAYBE_MAX = 8, MAYBE_TRIES = 5;
    static final Pattern ADDRESS = Pattern.compile("(?i)(?:domain (?:re)?assigned: |hosted on domain \\[)([a-z0-9][a-z0-9.-]{0,90}\\.[a-z]{2,24})");
    static final Pattern LOST = Pattern.compile("(?i)no longer publicly hosted|relay connection lost");

    private static final int TICK_MS = 2000, ASK_MS = 5000, GAME_PORT = 25565;
    /** Скільки чекати на адресу від мода, як часто перевіряти її потім і скільки невдач поспіль рахувати поломкою. */
    private static final long WAIT_MS = Long.getLong("gummer.lan.wait", 20000), AGAIN_MS = Long.getLong("gummer.lan.again", 60000);
    private static final int FAILS = 3;

    private final Hook hook;
    private final Net net;
    private final long started = System.currentTimeMillis();

    /** Порт відкритого світу і коли він з'явився. */
    private int port;
    private long since;
    /** Адреса від мода збірки, null: немає. */
    private String theirs;
    private long askAt;
    private int fails, free;
    /** Порти з журналу, про які текст не каже, що це світ: порт і скільки разів питали. */
    private final Map<Integer, Integer> maybe = new LinkedHashMap<Integer, Integer>();

    private long pos;
    private final StringBuilder rest = new StringBuilder();

    Rescue(Hook hook, Net net) {
        this.hook = hook;
        this.net = net;
    }

    void start() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                File log = new File(new File(Hook.World.gameDir(), "logs"), "latest.log");
                while (true) {
                    try {
                        Thread.sleep(TICK_MS);
                        for (String s : fresh(log)) line(s);
                        tick(System.currentTimeMillis());
                    } catch (InterruptedException e) {
                        return;
                    } catch (Throwable e) {
                        Hook.log("spare way failed: " + e);
                    }
                }
            }
        }, "GummerLAN spare way");
        t.setDaemon(true);
        t.start();
    }

    /** Агент сам побачив, що світ відкрито. */
    synchronized void opened(int worldPort) {
        if (port == worldPort) return;
        port = worldPort;
        since = System.currentTimeMillis();
        fails = free = 0;
    }

    synchronized void line(String s) {
        if (s.contains("[GummerLAN]")) return; // свої рядки
        Matcher m = PORT.matcher(s);
        if (m.find()) {
            opened(Integer.parseInt(m.group(1)));
            return;
        }
        m = ADDRESS.matcher(s);
        if (m.find()) {
            theirs = m.group(1).toLowerCase(Locale.ROOT);
            fails = 0;
            askAt = System.currentTimeMillis() + 3000;
            return;
        }
        if (LOST.matcher(s).find()) {
            theirs = null;
            since = System.currentTimeMillis();
            // лаунчер після цього рядка вважає світ закритим, а наш тунель працює
            net.again();
            return;
        }
        if (port > 0 || s.contains("[CHAT]")) return;
        m = MAYBE.matcher(s);
        if (m.find()) {
            int n = Integer.parseInt(m.group(1));
            if (n >= 1024 && n <= 65535 && maybe.size() < MAYBE_MAX && !maybe.containsKey(n)) maybe.put(n, 0);
        }
    }

    /** Відкриття світу не впізнано за текстом: запитати самі порти. */
    private void guess() {
        String nick = hook.hostName();
        if (nick == null || !hook.wantsInternet()) return;
        List<Integer> ask;
        synchronized (this) {
            ask = new ArrayList<Integer>(maybe.keySet());
        }
        for (int n : ask) {
            boolean ours = mine(n, nick);
            synchronized (this) {
                if (port > 0) return;
                if (ours) {
                    maybe.clear();
                    opened(n);
                    return;
                }
                int tries = maybe.get(n) + 1;
                if (tries >= MAYBE_TRIES) maybe.remove(n);
                else maybe.put(n, tries);
            }
        }
    }

    private void tick(long now) {
        int p;
        String mod;
        synchronized (this) {
            p = port;
            mod = theirs;
        }
        if (p <= 0) {
            guess();
            return;
        }
        if (Net.free(p)) {
            if (++free >= 2) closed(p);
            return;
        }
        free = 0;
        if (!hook.wantsInternet() || net.runs(p)) return;
        if (mod == null) {
            // без мода тунель відкривається разом зі світом: якщо його немає, агент відкриття не впізнав
            if (now - since < (hook.modGives() ? WAIT_MS : TICK_MS)) return;
            rescue(p, hook.modGives() ? "the mod gave no address" : "the world was opened in an unknown way");
            return;
        }
        if (now < askAt) return;
        if (answers(mod, GAME_PORT)) {
            fails = 0;
            askAt = now + AGAIN_MS;
        } else if (answers("127.0.0.1", p) && ++fails >= FAILS) {
            rescue(p, mod + " does not let players in");
        }
    }

    private synchronized void closed(int p) {
        if (port != p) return;
        port = 0;
        theirs = null;
        free = fails = 0;
    }

    private void rescue(int p, String why) {
        // порт узято з журналу: за ним має відповідати світ гри, а не чужа програма
        if (!answers("127.0.0.1", p)) return;
        Hook.log("opening the spare way for friends: " + why);
        net.open(p);
    }

    // ------------------------------------------------------------------ журнал гри

    /** Нові повні рядки; журнал минулого запуску гра прибирає на старті, його не читаємо. */
    private List<String> fresh(File f) throws IOException {
        List<String> out = new ArrayList<String>();
        long len = f.length();
        if (len == 0 || f.lastModified() < started) return out;
        if (len < pos) pos = 0;
        if (len == pos) return out;
        long from = Math.max(pos, len - (1 << 20));
        byte[] b = new byte[(int) (len - from)];
        RandomAccessFile in = new RandomAccessFile(f, "r");
        try {
            in.seek(from);
            in.readFully(b);
        } finally {
            in.close();
        }
        pos = len;
        rest.append(new String(b, StandardCharsets.UTF_8));
        int nl = rest.lastIndexOf("\n");
        if (nl < 0) return out;
        for (String s : rest.substring(0, nl).split("\n")) out.add(s);
        rest.delete(0, nl + 1);
        return out;
    }

    // ------------------------------------------------------------------ чи пускає світ

    /** За адресою відповідає світ гри: той самий запит, яким гра малює сервер у списку. */
    static boolean answers(String host, int port) {
        try {
            String s = status(host, port);
            // ретранслятор, який світу вже не знає, відповідає сам: «Unknown server»
            return s.contains("\"version\"") && !s.contains("Unknown server");
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** За портом на цьому ПК світ саме цього гравця: в описі світу, відкритого для мережі, гра завжди пише нік хоста. */
    static boolean mine(int port, String nick) {
        try {
            String s = status("127.0.0.1", port);
            return s.contains("\"version\"") && Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(nick) + "(?![A-Za-z0-9_])").matcher(s).find();
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static String status(String host, int port) throws IOException {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), ASK_MS);
            s.setSoTimeout(ASK_MS);
            ByteArrayOutputStream hello = new ByteArrayOutputStream();
            hello.write(0);
            number(hello, 767); // для списку серверів версія не важлива
            byte[] h = host.getBytes(StandardCharsets.UTF_8);
            number(hello, h.length);
            hello.write(h);
            hello.write(port >> 8);
            hello.write(port);
            hello.write(1);
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            number(all, hello.size());
            hello.writeTo(all);
            all.write(1);
            all.write(0);
            OutputStream out = s.getOutputStream();
            out.write(all.toByteArray());
            out.flush();
            DataInputStream in = new DataInputStream(s.getInputStream());
            number(in);
            if (number(in) != 0) throw new IOException("not a game");
            int len = number(in);
            if (len <= 0 || len > 1 << 20) throw new IOException("strange length");
            byte[] b = new byte[len];
            in.readFully(b);
            return new String(b, StandardCharsets.UTF_8);
        } finally {
            s.close();
        }
    }

    private static void number(OutputStream out, int n) throws IOException {
        for (; n > 127; n >>>= 7) out.write(n & 127 | 128);
        out.write(n);
    }

    private static int number(DataInputStream in) throws IOException {
        int n = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int x = in.readUnsignedByte();
            n |= (x & 127) << shift;
            if (x < 128) return n;
        }
        throw new IOException("strange number");
    }
}
