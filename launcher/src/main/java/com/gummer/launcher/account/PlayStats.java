/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.util.PlayTime;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.persistence.Persistence;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 29.12.2026 (гаммер: «потрібно щоб вся інфа статистики прив'язувалась до аккаунта, а не локально до лаунчера, та очевидно
 * зберігалась на сервері»): час у збірках кожного Акаунта ГК. Головне сховище сервер ({@code prof_time},
 * {@code launcherProfile.php}): рядок на лічильник збірки ({@link PlayTime#id}), тож час є і після перевстановлення, і на
 * іншому ПК. Тут копія для роботи без мережі ({@value #FILE}). Чий час у самій збірці: {@link PlayTime#of}.
 *
 * <p>Сервер віддає ці рядки лише власнику. Іншим гравцям, як і раніше, видно «Недавні збірки», якщо їх дозволено показувати.</p>
 */
public final class PlayStats {

    private static final Logger log = Logger.getLogger(PlayStats.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String FILE = "play-time.json";
    private static final int MAX_SEND = 300;

    /** Рядок сервера: один лічильник. */
    static final class Row {
        final String pid, kind, title, src;
        final long sec;

        Row(String pid, String kind, String title, String src, long sec) {
            this.pid = pid;
            this.kind = kind;
            this.title = title;
            this.src = src;
            this.sec = sec;
        }

        Row(JsonNode j) {
            this(j.path("p").asText(""), j.path("k").asText("own"), j.path("t").asText(""), j.path("src").asText(""), Math.max(0, j.path("s").asLong(0)));
        }

        String key() {
            return PlayStats.key(kind, title);
        }
    }

    /** Одна збірка акаунта: усі її встановлення разом. */
    public static final class Build {
        public final String kind, title, src;
        public final long sec;
        /** Встановлена зараз на цьому ПК або null. */
        public final Instance instance;

        Build(String kind, String title, String src, long sec, Instance instance) {
            this.kind = kind;
            this.title = title;
            this.src = src;
            this.sec = sec;
            this.instance = instance;
        }
    }

    private static volatile Launcher launcher;
    /** Нік у нижньому регістрі -> рядки сервера. */
    private static final Map<String, List<Row>> SERVER = new HashMap<String, List<Row>>();
    /** Час цієї ж збірки з інших встановлень: номер лічильника -> секунди, для акаунта {@link #extraFor}. */
    private static volatile Map<String, Long> extra = Collections.emptyMap();
    private static volatile String extraFor = "";
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();

    private PlayStats() {
    }

    // ------------------------------------------------------------------ запуск

    /** Один раз зі стартом лаунчера. */
    public static void start(Launcher l) {
        if (launcher != null) return;
        launcher = l;
        ServerAccount.addAccountListener(() -> background(0));
        background(8_000L);
    }

    /** Список збірок прочитано: фоновий потік завантаження. */
    public static void loaded(Launcher l) {
        read(l);
        recount(l);
        Awards.loaded(l, instances(l));
    }

    /** Гра закрилась: новий час одразу на сервер. */
    static void played() {
        background(1_500L);
    }

    /** Інший час у пам'яті (акаунт змінили, сервер відповів). Потік будь-який. */
    public static void addListener(Runnable r) {
        listeners.add(r);
    }

    public static void removeListener(Runnable r) {
        listeners.remove(r);
    }

    private static void fire() {
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (RuntimeException e) {
                log.log(Level.INFO, "Play time listener failed", e);
            }
        }
    }

    private static void background(final long wait) {
        final Launcher l = launcher;
        if (l == null) return;
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(wait);
                sync(l);
            } catch (InterruptedException e) {
                // лаунчер закривається
            } catch (IOException | RuntimeException e) {
                log.log(Level.FINE, "Could not sync the play time", e);
            }
        }, "play-stats");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    // ------------------------------------------------------------------ читання

    /** Час цієї ж збірки поза цим встановленням (видалене, інший ПК), секунд. */
    public static long elsewhere(Instance i) {
        String id = i.getPlayId();
        if (id == null || !extraFor.equals(low(ServerAccount.savedNick()))) return 0;
        Long s = extra.get(id);
        return s == null ? 0 : s;
    }

    /** Збірки теперішнього акаунта, найбільше награні перші; без входу: усе, що награно на цьому ПК. */
    public static List<Build> builds(Launcher l) {
        String nick = ServerAccount.savedNick();
        return builds(instances(l), nick, rowsOf(nick));
    }

    static List<Build> builds(List<Instance> in, String nick, List<Row> server) {
        Map<String, Build> out = new LinkedHashMap<String, Build>();
        Set<String> here = new HashSet<String>();
        for (Instance i : in) {
            if (i.getPlayId() != null) here.add(i.getPlayId());
            long s = PlayTime.of(i, nick);
            if (s <= 0) continue;
            Friends.Playing p = about(i);
            Build b = out.get(key(p.kind, p.title));
            boolean mine = b == null || b.instance == null || s > PlayTime.of(b.instance, nick);
            out.put(key(p.kind, p.title), new Build(p.kind, p.title, "", s + (b == null ? 0 : b.sec), mine ? i : b.instance));
        }
        for (Row r : server) {
            if (here.contains(r.pid)) continue;
            Build b = out.get(r.key());
            out.put(r.key(), new Build(r.kind, b == null ? r.title : b.title, b == null || b.src.isEmpty() ? r.src : b.src, r.sec + (b == null ? 0 : b.sec),
                    b == null ? null : b.instance));
        }
        List<Build> all = new ArrayList<Build>(out.values());
        all.sort((a, b) -> Long.compare(b.sec, a.sec));
        return all;
    }

    private static List<Row> rowsOf(String nick) {
        synchronized (SERVER) {
            List<Row> r = SERVER.get(low(nick));
            return r == null ? Collections.<Row>emptyList() : r;
        }
    }

    // ------------------------------------------------------------------ сервер

    /** Нічиї збірки отримують господаря. Спершу старі перемоги: вони йдуть разом з годинами. Не з потоку вікна. */
    static void claim(Launcher l, List<Instance> in) {
        String nick = ServerAccount.savedNick();
        Kills.count(in, Kills.ids(l));
        for (Instance i : in) PlayTime.claim(i, nick);
    }

    /** Надіслати свій час і забрати весь. */
    private static synchronized void sync(Launcher l) throws IOException {
        ServerAccount.Login me = ServerAccount.saved();
        List<Instance> in = instances(l);
        if (me == null) {
            recount(l);
            fire();
            return;
        }
        claim(l, in);
        recount(l);
        fire(); // чужий час зникає одразу, а не після відповіді сервера
        if (FirstAccount.learn()) {
            claim(l, in);
            recount(l);
            fire();
        }
        boolean chosen = FirstAccount.chosen(me.nick);
        StringBuilder not = new StringBuilder(); // чуже: «Недавні збірки» старих лаунчерів показували його всім акаунтам ПК
        for (Instance i : in) {
            String o = i.getPlayOwner();
            if (i.getPlayId() == null || o == null || PlayTime.SOMEONE.equals(o) || o.equals(low(me.nick)) || not.length() > 5000) continue;
            not.append(not.length() == 0 ? "" : ",").append(i.getPlayId());
        }
        Map<String, Instance> byId = new HashMap<String, Instance>();
        ArrayNode send = MAPPER.createArrayNode();
        for (Instance i : in) {
            long s = PlayTime.of(i, me.nick);
            if (i.getPlayId() != null) byId.put(i.getPlayId(), i);
            if (s < 60 || send.size() >= MAX_SEND) continue;
            String id = PlayTime.id(i);
            byId.put(id, i);
            Friends.Playing p = about(i);
            ObjectNode o = send.addObject();
            o.put("p", id);
            o.put("k", p.kind);
            o.put("t", p.title);
            o.put("s", s);
            o.put("src", com.gummer.launcher.manage.PackSource.of(i));
            o.put("o", !low(me.nick).equals(i.getPlayOwner()) ? 0 : chosen ? 2 : 1); // 2: вибрано за датою реєстрації, сервер не сперечається
        }
        JsonNode r = Friends.ask("prof_time", "list", send.toString(), "not", not.toString());
        if (!me.nick.equalsIgnoreCase(ServerAccount.savedNick())) return; // поки сервер відповідав, акаунт змінили
        List<Row> rows = new ArrayList<Row>();
        for (JsonNode j : r.path("list")) rows.add(new Row(j));
        List<String> other = new ArrayList<String>();
        for (JsonNode j : r.path("other")) other.add(j.asText(""));
        apply(me.nick, byId, rows, other);
        synchronized (SERVER) {
            SERVER.put(low(me.nick), Collections.unmodifiableList(rows));
        }
        write(l);
        recount(l);
        fire();
    }

    /**
     * Відповідь сервера на збірки цього ПК. {@code other}: час до оновлення належить іншому акаунту (сервер знає його за
     * «Недавніми збірками»), тож цей рахує лише своє. А коли той акаунт увійде, сервер віддасть його рядок, і збірка
     * впізнає господаря. На сервері більше, ніж тут (instance.json відкотили з копії): доганяємо.
     */
    static void apply(String nick, Map<String, Instance> byId, List<Row> rows, List<String> other) {
        String me = low(nick);
        for (String id : other) {
            Instance i = byId.get(id);
            if (i == null || !me.equals(i.getPlayOwner())) continue;
            i.setPlayOwner(PlayTime.SOMEONE);
            Persistence.commitAndForget(i);
        }
        for (Row r : rows) {
            Instance i = byId.get(r.pid);
            if (i == null) continue;
            long have = PlayTime.of(i, nick);
            if (r.sec <= have + 1) continue;
            if (PlayTime.SOMEONE.equals(i.getPlayOwner())) {
                PlayTime.own(i, nick);
                have = PlayTime.of(i, nick);
            }
            if (r.sec > have) PlayTime.raise(i, nick, r.sec - have);
            Persistence.commitAndForget(i);
        }
    }

    /** Порахувати наперед, скільки показувати поза цим встановленням: плитки малюються в потоці вікна. */
    private static void recount(Launcher l) {
        String nick = ServerAccount.savedNick();
        List<Instance> in = instances(l);
        List<Row> rows = rowsOf(nick);
        Map<String, Long> m = nick.isEmpty() ? Collections.<String, Long>emptyMap() : elsewhere(in, nick, rows);
        extra = m;
        extraFor = low(nick);
    }

    /** Однакових за назвою збірок може бути дві: час інших встановлень дістає та, в яку грали більше. */
    static Map<String, Long> elsewhere(List<Instance> in, String nick, List<Row> rows) {
        Map<String, Long> out = new HashMap<String, Long>();
        if (rows.isEmpty()) return out;
        Set<String> here = new HashSet<String>();
        for (Instance i : in) if (i.getPlayId() != null) here.add(i.getPlayId());
        Map<String, Long> away = new HashMap<String, Long>();
        for (Row r : rows) if (!here.contains(r.pid)) away.merge(r.key(), r.sec, Long::sum);
        if (away.isEmpty()) return out;
        Map<String, Instance> best = new HashMap<String, Instance>();
        for (Instance i : in) {
            if (!i.isInstalled()) continue;
            Friends.Playing p = about(i);
            String k = key(p.kind, p.title);
            if (!away.containsKey(k)) continue;
            Instance b = best.get(k);
            if (b == null || PlayTime.of(i, nick) > PlayTime.of(b, nick)) best.put(k, i);
        }
        for (Map.Entry<String, Instance> e : best.entrySet()) out.put(PlayTime.id(e.getValue()), away.get(e.getKey()));
        return out;
    }

    /** Що це за збірка: вид і назва, як у «Недавніх збірках»; збірки ГК, яких друзям не показуємо, вид {@code gc}. */
    private static Friends.Playing about(Instance i) {
        Friends.Playing p = null;
        try {
            p = PlayingNow.of(i);
        } catch (RuntimeException e) {
            // незвична збірка
        }
        return p != null ? p : new Friends.Playing("gc", i.getTitle() == null ? String.valueOf(i.getName()) : i.getTitle(), "", "", "");
    }

    private static List<Instance> instances(Launcher l) {
        List<Instance> out = new ArrayList<Instance>();
        if (l == null) return out;
        for (int x = 0; x < l.getInstances().size(); x++) {
            Instance i = l.getInstances().get(x);
            if (i != null && (i.isInstalled() || i.getPlaySeconds() > 0)) out.add(i);
        }
        return out;
    }

    private static String key(String kind, String title) {
        return kind + "|" + title.trim().toLowerCase(Locale.ROOT);
    }

    private static String low(String nick) {
        return nick.toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ копія на диску

    /** «Прибрати з цього ПК»: і його час з цього ПК, на сервері він лишається. */
    static void forget(String nick) {
        synchronized (SERVER) {
            if (SERVER.remove(low(nick)) == null) return;
        }
        if (launcher != null) write(launcher);
    }

    private static boolean read;

    private static synchronized void read(Launcher l) {
        if (read) return;
        read = true;
        File f = new File(l.getBaseDir(), FILE);
        if (!f.isFile()) return;
        try {
            java.util.Iterator<Map.Entry<String, JsonNode>> it = MAPPER.readTree(f).fields();
            synchronized (SERVER) {
                while (it.hasNext()) {
                    Map.Entry<String, JsonNode> e = it.next();
                    List<Row> rows = new ArrayList<Row>();
                    for (JsonNode j : e.getValue()) rows.add(new Row(j));
                    if (!SERVER.containsKey(e.getKey())) SERVER.put(e.getKey(), rows);
                }
            }
        } catch (IOException | RuntimeException e) {
            log.info("Could not read " + f + ": " + e); // копія: сервер віддасть знову
        }
    }

    private static void write(Launcher l) {
        ObjectNode n = MAPPER.createObjectNode();
        synchronized (SERVER) {
            for (Map.Entry<String, List<Row>> e : SERVER.entrySet()) {
                ArrayNode a = n.putArray(e.getKey());
                for (Row r : e.getValue()) a.addObject().put("p", r.pid).put("k", r.kind).put("t", r.title).put("src", r.src).put("s", r.sec);
            }
        }
        try {
            MAPPER.writeValue(new File(l.getBaseDir(), FILE), n);
        } catch (IOException e) {
            log.info("Could not save the play time copy: " + e);
        }
    }
}
