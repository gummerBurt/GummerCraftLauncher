/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.curseforge.CurseForge;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.shared.TrustedTls;
import com.gummer.launcher.util.Json;
import com.gummer.launcher.util.LauncherUa;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 24.12.2026 (гаммер: «на будь-якій збірці гравець в два кліка робить сервер. Прямо з лаунчера»): сервер на ГК хост зі
 * збірки гравця.
 *
 * <p>Лаунчер надсилає список модів (назва, sha1, розмір), а сервіс бере їх з Modrinth. Чого там немає, те лаунчер
 * вивантажує частинами разом із zip налаштувань ({@link #DIRS}). Далі все робить сервіс, і лаунчер можна закрити.
 * Світи, скриншоти, паролі та шляхи нікуди не йдуть.</p>
 *
 * <p>Кому це доступно, вирішує сервіс: {@code GET /api/make} іншим відповідає 404, і кнопки в них немає.</p>
 */
public final class ServerMaker {

    private static final Logger log = Logger.getLogger(ServerMaker.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();
    /** Адресу міняє лише перевірка на пробному сервісі. */
    public static final String SITE = System.getProperty("gc.host.url", "https://host.gummercraft.fun");
    public static final String EULA = "https://aka.ms/MinecraftEULA";
    /** Теки збірки, котрі потрібні і серверу (той самий перелік у gc-host, {@code Pack.DIRS}). */
    static final List<String> DIRS = Collections.unmodifiableList(Arrays.asList("config", "defaultconfigs", "kubejs", "scripts",
            "global_packs", "openloader", "resources", "structures", "patchouli_books", "oresources", "groovy", "tacz"));
    static final int PART = 4_000_000, MAX_FILES = 40_000;
    static final long MAX_EXTRA = 280L << 20;
    private static final String K_REF = "myServer.ref", K_FROM = "myServer.from", K_BUILD = "myServer.build.", K_PLACE = "myServer.place";
    private static final long FRESH = 30 * 60_000L;

    private ServerMaker() {
    }

    /** Відмова сервісу з текстом для гравця (українською) або {@link #network}. */
    public static final class Refused extends IOException {
        public final int code;
        public final boolean network;

        Refused(int code, String text, Throwable cause) {
            super(text, cause);
            this.code = code;
            this.network = code == 0;
        }
    }

    // ------------------------------------------------------------------ чи можна

    private static volatile JsonNode options;
    private static volatile String optionsNick = "";
    private static volatile long optionsAt;
    private static volatile boolean asking;
    private static final List<Runnable> openListeners = new CopyOnWriteArrayList<Runnable>();

    /** 25.12.2026: змінилось {@link #open()} (ввели ключ, інший акаунт). З фонового потоку. */
    public static void addOpenListener(Runnable r) {
        openListeners.add(r);
    }

    /** Ввели ключ: спитати сервіс знову, не чекаючи {@link #FRESH}. Мережа: не з потоку вікна. */
    public static void recheck() {
        optionsAt = 0;
        if (!ServerAccount.savedNick().isEmpty()) ask(ServerAccount.savedNick());
    }

    static {
        ServerAccount.addAccountListener(ServerMaker::refresh);
    }

    /** 30.12.2026: чи не видали цьому акаунту сервер щойно. Мережа: не з потоку вікна. */
    public static void check() {
        if (!mine()) recheck();
    }

    /** Що вміє ГК хост, тарифи і чи вже можна орендувати: бачать усі, вхід не обов'язковий. {@code quiet}: не рахувати як перегляд. */
    public static JsonNode show(boolean quiet) throws Refused {
        ServerAccount.Login l = ServerAccount.saved();
        return exchange("GET", "/api/show" + (quiet ? "?quiet=1" : ""), null, null, l == null ? null : l.token);
    }

    /** «Повідомити про відкриття» або передумав. */
    public static JsonNode showNote(boolean on) throws Refused {
        return call("POST", "/api/show", MAPPER.createObjectNode().put("on", on));
    }

    /** Сайт ГК хосту. */
    public static String siteUrl() {
        return SITE + "/";
    }

    /** Спитати сервіс у фоні, чи може цей акаунт робити сервери. Викликати можна з потоку вікна. */
    public static void refresh() {
        final String nick = ServerAccount.savedNick();
        if (nick.isEmpty()) {
            boolean was = options != null;
            options = null;
            optionsNick = "";
            if (was) for (Runnable r : openListeners) r.run();
            return;
        }
        if (asking || nick.equals(optionsNick) && System.currentTimeMillis() - optionsAt < FRESH) return;
        asking = true;
        Thread t = new Thread(() -> {
            try {
                ask(nick);
            } finally {
                asking = false;
            }
        }, "GummerCraft server maker");
        t.setDaemon(true);
        t.start();
    }

    private static void ask(String nick) {
        boolean was = options != null && nick.equals(optionsNick);
        try {
            JsonNode n = call("GET", "/api/make", null);
            options = allowed(n) || owner(n) || slots(n).size() > 0 ? n : null;
            optionsNick = nick;
            optionsAt = System.currentTimeMillis();
        } catch (Refused e) {
            // 404: цьому акаунту ще не відкрито. Без мережі спитаємо наступного разу
            if (!e.network && e.code < 500) {
                options = null;
                optionsNick = nick;
                optionsAt = System.currentTimeMillis();
            }
        }
        if (was != (options != null && nick.equals(optionsNick))) for (Runnable r : openListeners) r.run();
    }

    /** Вимикач на сервісі ({@code launcher.make}). Сервіс, старший за цю можливість, поля не має: тоді кнопки немає. */
    static boolean allowed(JsonNode answer) {
        return answer.path("launcher").asBoolean(false);
    }

    /** 26.12.2026: сервер цьому гравцю видали з Jarvis. Нових він не робить, а на свій збірку покласти може. */
    static boolean owner(JsonNode answer) {
        return answer.path("mine").asBoolean(false);
    }

    private static JsonNode slots(JsonNode answer) {
        return answer.path("slots");
    }

    /** 31.12.2026: чисті сервери, які цьому гравцю видали, а він ще нічого на них не поставив ({@code ref}, {@code name}, {@code plan}, {@code mem}). */
    public static List<JsonNode> slots() {
        List<JsonNode> l = new ArrayList<JsonNode>();
        final JsonNode o = options;
        if (open() && o != null) for (JsonNode s : slots(o)) l.add(s);
        return l;
    }

    /** Чи може цей акаунт робити сервери зі своїх збірок. Викликати після {@link #open()} або разом з ним. */
    public static boolean mayMake() {
        final JsonNode o = options;
        return open() && o != null && allowed(o);
    }

    /** Чи показувати кнопку: сервіс дозволив цьому акаунту. Заразом оновлює відповідь, якщо вона стара. */
    public static boolean open() {
        refresh();
        return options != null && ServerAccount.savedNick().equals(optionsNick);
    }

    /** 30.12.2026: чи є в цього акаунта свій сервер. {@link #open()} істинне і в того, хто може його створити, але ще не має. */
    public static boolean mine() {
        final JsonNode o = options;
        return open() && o != null && owner(o);
    }

    /** Зі збірки можна зробити новий сервер або перезібрати свій. */
    public static boolean available(Instance instance) {
        final JsonNode o = options;
        return FriendPlay.availability(instance) != FriendPlay.Availability.LOCKED && open() && o != null && (allowed(o) || owner(o) || slots(o).size() > 0);
    }

    /** 26.12.2026: сервер, який вже є, і на який можна перенести збірку. */
    public static final class Place {
        public final String id, name;
        /** Оперативна пам'ять, МБ. 0: невідомо. */
        public final int mem;
        /** Скільки людей грає там зараз. */
        public final int online;
        private final JsonNode cores, shelf;
        /** Який світ з комп'ютера вміститься на диску, байтів. Від'ємне: сервіс, старший за перенесення світів, його не прийме. */
        public final long room;

        Place(JsonNode server, JsonNode cores) {
            this(server, cores, MAPPER.createObjectNode());
        }

        Place(JsonNode server, JsonNode cores, JsonNode copies) {
            shelf = copies.path("shelf");
            id = server.path("id").asText();
            name = server.path("name").asText();
            mem = (int) (server.path("limits").path("mem").asLong() >> 20);
            online = server.path("online").size();
            this.cores = cores;
            room = cores.path("room").asLong(-1);
        }

        /** Чи відкриється теперішній світ у цій збірці. На старшій версії гри його не відкрити, і світ буде новий. */
        public boolean keeps(Fit fit) {
            for (JsonNode v : cores.path("cores").path(fit.core)) if (v.asText().equals(fit.mc)) return true;
            return false;
        }

        /** Теперішня збірка зі світом не зникне, а чекатиме на полиці. Сервіс, старший за полицю, її не має: тоді світ іде в бекапи. */
        public boolean shelves(Fit fit, boolean fresh) {
            return fresh && shelf.has("max") && cores.path("world").asBoolean()
                    && (fit.mods > 0 || !cores.path("core").asText().equals(fit.core) || !cores.path("mc").asText().equals(fit.mc));
        }

        /** Збірки на повній полиці (id, назва): одну з них потрібно прибрати, щоб теперішня вмістилась. Є місце: порожньо. */
        public List<String[]> full() {
            List<String[]> l = new ArrayList<String[]>();
            if (shelf.path("items").size() >= shelf.path("max").asInt(Integer.MAX_VALUE)) for (JsonNode i : shelf.path("items")) {
                String name = i.path("name").asText("");
                l.add(new String[]{i.path("id").asText(), i.path("name").isNull() || name.isEmpty() ? "Minecraft " + i.path("mc").asText() : name});
            }
            return l;
        }

        /** Чи вистачить пам'яті на збірку з такою кількістю модів. */
        public boolean fits(Fit fit) {
            return mem == 0 || mem >= fit.mem();
        }
    }

    /** Свої сервери, або лише {@code only}, коли вікно відкрито з його сторінки. Мережа: не з потоку вікна. */
    public static List<Place> places(String only) throws Refused {
        List<String> ids = new ArrayList<String>();
        // чужі сервери підтримка бачить з полем owner: на них збірку кладуть лише зі сторінки самого сервера
        if (only.isEmpty()) for (JsonNode s : call("GET", "/api/me", null).path("servers")) {
            if (!s.has("owner") && ids.size() < 8) ids.add(s.path("id").asText());
        }
        else ids.add(only);
        List<Place> l = new ArrayList<Place>();
        for (String id : ids) l.add(new Place(call("GET", "/api/servers/" + id, null), call("GET", "/api/servers/" + id + "/core", null),
                call("GET", "/api/servers/" + id + "/copies", null)));
        return l;
    }

    /** Що стане сервером. */
    public static final class Fit {
        /** Ядро (paper, vanilla, fabric, quilt, forge, neoforge) або null: для цієї версії сервера немає. */
        public final String core;
        public final String mc, loader;
        public final int mods;
        /** Скільки модів працюватиме на сервері: клієнтські туди не їдуть і пам'яті там не займають. */
        public final int server;
        /** Скільки ці моди важать, байтів. */
        public final long weight;
        /** Скільки пам'яті додатково беруть моди, які тримають свої дані поза Java, МБ. */
        final int extra;

        Fit(String core, String mc, String loader, int mods) {
            this(core, mc, loader, mods, mods, 0, 0);
        }

        Fit(String core, String mc, String loader, int mods, int server, long weight, int extra) {
            this.core = core;
            this.mc = mc;
            this.loader = loader;
            this.mods = mods;
            this.server = server;
            this.weight = weight;
            this.extra = extra;
        }

        /** Найменший тариф, на якому збірка має працювати, а якщо не вистачить жодного, то найбільший. */
        public String plan() {
            String best = "max";
            int most = 0;
            for (Map.Entry<String, Integer> p : sizes().entrySet()) {
                if (p.getValue() >= mem()) return p.getKey();
                if (p.getValue() > most) best = p.getKey();
                most = Math.max(most, p.getValue());
            }
            return best;
        }

        /**
         * Скільки пам'яті потрібно, МБ, кроками по 2 ГБ. Числа за заміром справжніх збірок (Jarvis/node03/probe_memory.py), віддає їх сервіс.
         * Вага модів каже більше за їхню кількість. Може бути більше за найбільший тариф.
         */
        public int mem() {
            return need(options, server, weight, extra);
        }
    }

    /** Те саме, що в make.json сервісу, для сервісу, старшого за пораду. */
    private static final double BASE = 1000, PER_MOD = 5, PER_MB = 4.5;

    static int need(JsonNode o, int mods, long weight, int extra) {
        JsonNode a = o == null ? MAPPER.missingNode() : o.path("advice");
        double need = a.path("base").asDouble(BASE) + a.path("mod").asDouble(PER_MOD) * mods + a.path("mb").asDouble(PER_MB) * weight / 1048576 + extra;
        return Math.max(1, (int) Math.ceil(need / 2048)) * 2048;
    }

    /** Моди, про які вага нічого не каже: Valkyrien Skies тримає копії чанків поза Java, і на 4 та 6 ГБ сервер з ним вбивало. */
    static int extra(JsonNode o, List<File> mods) {
        int sum = 0;
        JsonNode heavy = o == null ? MAPPER.missingNode() : o.path("advice").path("heavy");
        for (Iterator<String> i = heavy.fieldNames(); i.hasNext(); ) {
            String id = i.next();
            for (File f : mods) {
                if (!f.getName().toLowerCase(Locale.ROOT).contains(id)) continue;
                sum += heavy.path(id).asInt();
                break;
            }
        }
        return sum;
    }

    /** Тарифи від найменшого: назва і пам'ять, МБ. */
    public static Map<String, Integer> sizes() {
        return sizes(options);
    }

    static Map<String, Integer> sizes(JsonNode o) {
        Map<String, Integer> m = new LinkedHashMap<String, Integer>();
        JsonNode p = o == null ? MAPPER.missingNode() : o.path("advice").path("plans");
        for (Iterator<String> i = p.fieldNames(); i.hasNext(); ) {
            String id = i.next();
            m.put(id, p.path(id).asInt());
        }
        if (m.isEmpty()) {
            m.put("friends", 2048);
            m.put("mods", 4096);
            m.put("pack", 6144);
            m.put("max", 8192);
        }
        return m;
    }

    public static Fit fit(Instance instance) {
        String mc = InstanceCopies.minecraftVersionOf(instance);
        List<File> mods = instance.isVanillaLike() ? Collections.<File>emptyList() : mods(instance, mc);
        LoaderVersion lv = LoaderVersion.of(instance);
        String section = InstanceCopies.sectionOf(instance);
        List<File> go = forServer(mods);
        long weight = 0;
        for (File f : go) weight += f.length();
        Fit f = fit(options, instance.isVanillaLike() ? null : lv != null ? lv.loader : section, lv == null ? null : lv.version, mc, mods.size());
        return new Fit(f.core, f.mc, f.loader, f.mods, go.size(), weight, extra(options, go));
    }

    /** Моди без клієнтських. Modrinth питаємо не довше кількох секунд: порада тарифу не варта того, щоб вікно зависло. */
    static List<File> forServer(final List<File> mods) {
        if (mods.isEmpty()) return mods;
        final Map<File, ModSides.Side> sides = new java.util.concurrent.ConcurrentHashMap<File, ModSides.Side>();
        Thread t = new Thread(() -> sides.putAll(ModSides.lookup(mods)), "GummerCraft server mod sides");
        t.setDaemon(true);
        t.start();
        try {
            t.join(8000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        List<File> l = new ArrayList<File>();
        for (File f : mods) {
            ModSides.Side s = sides.get(f);
            if ((s == null ? ModSides.cached(f) : s) != ModSides.Side.CLIENT) l.add(f);
        }
        return l;
    }

    static Fit fit(JsonNode options, String loader, String version, String mc, int mods) {
        String core = null;
        if (options != null && mc != null) {
            for (String c : loader == null ? new String[]{"paper", "vanilla"} : new String[]{loader}) {
                for (JsonNode v : options.path("cores").path(c)) if (core == null && v.asText().equals(mc)) core = c;
            }
        }
        return new Fit(core, mc, version == null ? "latest" : version, mods);
    }

    public static List<String> plans() {
        List<String> l = new ArrayList<String>();
        JsonNode o = options;
        if (o != null) for (JsonNode p : o.path("plans")) l.add(p.asText());
        return l;
    }

    /** Який світ з комп'ютера вміститься на новому сервері з цим тарифом, байтів. Від'ємне: сервіс світів ще не приймає. */
    public static long room(String plan) {
        JsonNode o = options;
        return o == null ? -1 : o.path("world").path(plan).asLong(-1);
    }

    /** Увімкнені моди. Старий Forge читає ще й {@code mods/<версія гри>}. */
    static List<File> mods(Instance instance, String mc) {
        File dir = InstanceMods.peekModsDir(instance);
        List<File> l = new ArrayList<File>();
        for (File d : mc == null ? new File[]{dir} : new File[]{dir, new File(dir, mc)}) {
            File[] all = d.listFiles();
            if (all == null) continue;
            Arrays.sort(all);
            for (File f : all) if (f.isFile() && f.length() > 0 && f.getName().toLowerCase(Locale.ROOT).endsWith(".jar")) l.add(f);
        }
        return l;
    }

    // ------------------------------------------------------------------ робота

    public enum State {
        /** Лаунчер збирає і вивантажує файли: закривати його ще не можна. */
        SENDING,
        /** Далі працює сервіс. */
        MAKING, DONE, FAILED
    }

    /** Одне створення. Живе без вікна: закрите вікно його не зупиняє. */
    public static final class Job {
        /** Збірка, з якої роблять сервер ({@link Instance#getName()}), і назва сервера. */
        public final String instance, name;
        public volatile State state = State.SENDING;
        /** {@code list}, {@code pack}, {@code world}, {@code send}, {@code sendWorld}, {@code install} або готовий текст від сервісу в {@link #step}. */
        public volatile String phase = "list";
        public volatile String step = "", error = "";
        public volatile int pct;
        public volatile String ref = "", server = "", address = "";
        /** Файли дійшли, і сервіс вже створює: повтор робить він, а не лаунчер. */
        public volatile boolean sent;
        /** Вхід з паролем: друзі заходять одразу, без вайтлиста. */
        public volatile boolean password;
        final String nick = ServerAccount.savedNick();
        /** Сервер, який перезбирають, або порожньо, коли він новий. */
        public final String place;
        /** Що не перенеслось: назва і причина. */
        public volatile List<String[]> left = Collections.emptyList();
        private final List<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();

        Job(String instance, String name) {
            this(instance, name, "");
        }

        Job(String instance, String name, String place) {
            this.instance = instance;
            this.name = name;
            this.place = place;
        }

        /** Нові сервери і перезбирання сервіс веде за різними адресами, а відповіді в них однакові. */
        String url() {
            return place.isEmpty() ? "/api/make" : "/api/servers/" + place + "/build";
        }

        /** Зміни приходять з фонового потоку. */
        public void listen(Runnable r) {
            listeners.add(r);
        }

        public void quiet(Runnable r) {
            listeners.remove(r);
        }

        /** Чи дивиться хтось на це зараз. */
        public boolean watched() {
            return !listeners.isEmpty();
        }

        public boolean busy() {
            return state == State.SENDING || state == State.MAKING;
        }

        void tell() {
            for (Runnable r : listeners) r.run();
        }

        void fail(String text) {
            error = text == null ? "" : text;
            state = State.FAILED;
            tell();
        }
    }

    private static volatile Job current;
    /** Кличеться з фонового потоку, коли сервер готовий або не вдався, а вікна вже немає. */
    public static volatile java.util.function.Consumer<Job> finished;

    /** Створення цього акаунта: на спільному ПК чужого не показуємо. */
    public static Job current() {
        Job j = current;
        return j != null && j.nick.equals(ServerAccount.savedNick()) ? j : null;
    }

    /** Готове чи невдале переглянуто: наступне відкриття починає спочатку. */
    public static void forget() {
        Job j = current;
        if (j != null && j.busy()) return;
        current = null;
        LauncherPrefs.set(ServerAccount.own(K_REF), "");
    }

    /**
     * Створення, розпочате до перезапуску лаунчера, або null. Мережа: не з потоку вікна.
     */
    public static synchronized Job resume() {
        if (current() != null) return current;
        if (current != null && current.busy()) return null;
        String ref = LauncherPrefs.getString(ServerAccount.own(K_REF), "");
        String place = LauncherPrefs.getString(ServerAccount.own(K_PLACE), "");
        if (!ref.matches("[0-9a-f-]{36}") || !place.matches("[0-9a-f]{0,36}")) return null;
        try {
            JsonNode n = call("GET", new Job("", "", place).url() + "/" + ref, null);
            Job j = new Job(LauncherPrefs.getString(ServerAccount.own(K_FROM), ""), n.path("name").asText(), place);
            j.ref = ref;
            j.sent = true;
            if (n.path("state").asText().equals("files")) { // файли не дійшли, а лаунчер закрили
                LauncherPrefs.set(ServerAccount.own(K_REF), "");
                return null;
            }
            read(j, n);
            current = j;
            if (j.busy()) start(j, () -> follow(j));
            return j;
        } catch (Refused e) {
            if (e.code == 404) LauncherPrefs.set(ServerAccount.own(K_REF), "");
            return null;
        }
    }

    /** Літери для адреси, як їх пише сервіс. Старіший сервіс їх не дає, і тоді адресу не питаємо. */
    public static JsonNode letters() {
        JsonNode o = options;
        return o == null ? MAPPER.createObjectNode() : o.path("letters");
    }

    /** Чим закінчується адреса сервера: домен і, якщо потрібен, порт. */
    public static String tail() {
        JsonNode o = options;
        return o == null ? "" : o.path("tail").asText();
    }

    /** Адреса латинкою, так само як її складе сервіс. */
    public static String latin(String raw, JsonNode letters) {
        StringBuilder b = new StringBuilder();
        for (char c : raw.toLowerCase(java.util.Locale.ROOT).toCharArray()) {
            JsonNode l = letters.get(String.valueOf(c));
            if (l != null) b.append(l.asText());
            else if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9') b.append(c);
            else if ("'’ʼь".indexOf(c) < 0) b.append('-');
        }
        String s = b.toString().replaceAll("-+", "-").replaceAll("^-|-$", "");
        return s.length() > 24 ? s.substring(0, 24).replaceAll("-$", "") : s;
    }

    /** Чи вільна адреса: ok, why (short, taken), other. Не з потоку вікна. {@code server}: чий це сервер, або порожньо. */
    public static JsonNode address(String label, String server) throws Refused {
        return call("GET", "/api/address?name=" + label + "&for=" + server, null);
    }

    /**
     * @param address адреса, яку ввів гравець, або порожньо: сервіс складе її з назви
     * @param open пускати гравців без ліцензії (лише тих, кого додано до списку)
     * @param nick під яким ніком гравець заходить у гру, або null
     * @param world світ з цієї збірки, або null: на сервері почнеться новий
     * @param slot чистий сервер, на який вона стане ({@link #slots}), або порожньо: новий
     */
    public static synchronized Job make(final Launcher launcher, final Instance instance, final Fit fit, String name, final String address, final String plan, final boolean open, final String nick, final WorldToServer.World world, final String slot) {
        if (current != null && current.busy() && current() != null) return current;
        final Job j = new Job(instance.getName(), name);
        current = j;
        final ObjectNode q = MAPPER.createObjectNode().put("name", j.name).put("address", address).put("plan", plan).put("open", open);
        if (!slot.isEmpty()) q.put("slot", slot);
        start(j, () -> send(launcher, j, instance, fit, q, nick, world));
        return j;
    }

    /**
     * Збірка на сервер, який вже є. {@code fresh}: почати новий світ, а попередня збірка чекатиме на полиці сервера.
     * {@code drop}: що прибрати з повної полиці, або порожньо. {@code world}: світ з цієї збірки замість нового, або null.
     */
    public static synchronized Job rebuild(final Launcher launcher, final Instance instance, final Fit fit, Place place, final boolean fresh, final String drop, final WorldToServer.World world) {
        if (current != null && current.busy() && current() != null) return current;
        final Job j = new Job(instance.getName(), place.name, place.id);
        current = j;
        start(j, () -> send(launcher, j, instance, fit, MAPPER.createObjectNode().put("fresh", fresh).put("drop", drop), null, world));
        return j;
    }

    /** Ще раз після невдачі на сервері. */
    public static void again(final Job j) {
        if (j.ref.isEmpty() || j.busy()) return;
        j.state = State.MAKING;
        j.phase = "install";
        j.step = "";
        j.pct = 0;
        j.tell();
        start(j, () -> {
            call("POST", j.url(), MAPPER.createObjectNode().put("action", "again").put("ref", j.ref));
            follow(j);
        });
    }

    private interface Work {
        void run() throws IOException;
    }

    private static void start(final Job j, final Work w) {
        Thread t = new Thread(() -> {
            try {
                w.run();
            } catch (Refused e) {
                log.log(Level.INFO, "Server from build: " + e.code + " " + e.getMessage(), e.network ? e : null);
                j.fail(e.network ? null : e.getMessage());
            } catch (IOException | RuntimeException e) {
                log.log(Level.WARNING, "Server from build failed", e);
                j.fail(null);
            }
            java.util.function.Consumer<Job> f = finished;
            if (!j.watched() && f != null) f.accept(j);
        }, "GummerCraft server from build");
        t.setDaemon(true);
        t.start();
    }

    private static void send(Launcher launcher, Job j, Instance instance, Fit fit, ObjectNode q, String nick, WorldToServer.World world) throws IOException {
        Map<String, File> files = new HashMap<String, File>();
        File zip = null, save = null;
        try {
            q.put("action", "pack").put("core", fit.core).put("mc", fit.mc).put("loader", fit.loader).put("eula", true).put("title", instance.getTitle());
            if (nick != null) q.put("nick", nick);
            ArrayNode a = q.putArray("mods");
            List<File> mods = fit.mods == 0 ? Collections.<File>emptyList() : mods(instance, fit.mc);
            for (int i = 0; i < mods.size(); i++) {
                File f = mods.get(i);
                // кеш сум пишеться поруч з mods, тож для mods/1.7.10 він ліг би в саму теку модів
                String sha = "mods".equals(f.getParentFile().getName()) ? ModSides.sha1Cached(f) : sha1(f);
                a.addObject().put("name", f.getName()).put("sha", sha).put("size", f.length());
                files.put(sha, f);
                j.pct = 100 * i / mods.size();
                j.tell();
            }
            if (!mods.isEmpty()) {
                j.phase = "pack";
                j.pct = 0;
                j.tell();
                zip = File.createTempFile("gc-server-", ".zip");
                String sha = pack(InstanceMods.peekModsDir(instance).getParentFile(), zip);
                if (sha != null) {
                    q.putObject("extra").put("sha", sha).put("size", zip.length());
                    files.put(sha, zip);
                }
            }
            if (world != null) {
                j.phase = "world";
                j.pct = 0;
                j.tell();
                save = File.createTempFile("gc-world-", ".zip");
                if (save.getUsableSpace() < world.size + (512L << 20)) throw new Refused(507, com.skcraft.launcher.util.SharedLocale.tr("myServer.worldDisk"), null);
                String sha = WorldToServer.pack(world, WorldToServer.players(launcher), save, p -> {
                    if (p == j.pct) return;
                    j.pct = p;
                    j.tell();
                });
                // доки пакували, світ могли відкрити, і в архіві були б файли з різних хвилин
                if (WorldImport.isOpen(world.dir)) throw new Refused(409, com.skcraft.launcher.util.SharedLocale.tr("myServer.worldOpen"), null);
                q.putObject("world").put("name", world.title).put("sha", sha).put("size", save.length()).put("full", world.size + (1L << 20))
                        .put("difficulty", world.dat.difficulty).put("mode", world.dat.mode).put("hardcore", world.dat.hardcore);
                files.put(sha, save);
            }
            JsonNode n = call("POST", j.url(), q);
            j.ref = n.path("ref").asText();
            LauncherPrefs.set(ServerAccount.own(K_REF), j.ref);
            LauncherPrefs.set(ServerAccount.own(K_FROM), j.instance);
            LauncherPrefs.set(ServerAccount.own(K_PLACE), j.place);
            j.phase = world == null ? "send" : "sendWorld";
            j.pct = 0;
            j.tell();
            long all = 0, done = 0;
            List<String> need = new ArrayList<String>();
            for (JsonNode s : n.path("need")) {
                File f = files.get(s.asText());
                if (f == null) throw new IOException("Unknown file requested: " + s.asText());
                need.add(s.asText());
            }
            ObjectNode cf = curse(launcher, need, files);
            need = left(j, need, cf);
            for (String sha : need) all += files.get(sha).length();
            for (String sha : need) {
                upload(j, sha, files.get(sha), done, all);
                done += files.get(sha).length();
            }
            ObjectNode go = MAPPER.createObjectNode().put("action", "go").put("ref", j.ref);
            if (cf.size() > 0) go.set("cf", cf);
            call("POST", j.url(), go);
        } finally {
            if (zip != null && !zip.delete()) zip.deleteOnExit();
            if (save != null && !save.delete()) save.deleteOnExit();
        }
        j.sent = true;
        j.state = State.MAKING;
        j.phase = "install";
        j.pct = 0;
        j.tell();
        follow(j);
    }

    /**
     * Що лишилось вивантажити, коли сервіс уже знає про CurseForge (з 29.12.2026). Він звіряє суму і дозвіл автора, тож частину
     * файлів може попросити однаково. Старий сервіс такого запиту не знає, і тоді вивантажуємо все, як раніше.
     */
    static List<String> left(Job j, List<String> need, ObjectNode cf) throws IOException {
        if (cf.size() == 0) return need;
        ObjectNode q = MAPPER.createObjectNode().put("action", "cf").put("ref", j.ref);
        q.set("cf", cf);
        try {
            List<String> left = kept(need, call("POST", j.url(), q).path("need"));
            log.info("Server from build: " + (need.size() - left.size()) + " of " + need.size() + " files will come from CurseForge");
            return left;
        } catch (Refused e) {
            log.info("Server from build: the service did not take CurseForge files, uploading everything: " + e.getMessage());
            return need;
        }
    }

    /** Нового файлу сервіс тут просити не може, а незрозуміла відповідь означає «вивантажити все». */
    static List<String> kept(List<String> need, JsonNode n) {
        if (!n.isArray()) return need;
        List<String> left = new ArrayList<String>();
        for (JsonNode s : n) if (need.contains(s.asText())) left.add(s.asText());
        return left;
    }

    /** Частинами: Cloudflare не пропускає запитів, більших за 100 МБ, а після обриву сервіс каже, звідки продовжити. */
    static void upload(Job j, String sha, File f, long before, long all) throws IOException {
        long at = 0;
        int bad = 0;
        try (java.io.RandomAccessFile in = new java.io.RandomAccessFile(f, "r")) {
            while (at < f.length()) {
                byte[] b = new byte[(int) Math.min(PART, f.length() - at)];
                in.seek(at);
                in.readFully(b);
                try {
                    long have = request("POST", j.url() + "/" + j.ref + "/files/" + sha + "?at=" + at, b, "application/octet-stream").path("have").asLong(-1);
                    if (have < 0 || have > f.length()) throw new IOException("Bad upload answer");
                    if (have <= at) bad++;
                    else bad = 0;
                    at = have;
                } catch (Refused e) {
                    if (!e.network && e.code < 500 && e.code != 422 && e.code != 429) throw e;
                    if (++bad > 4) throw e;
                    if (e.code == 422) at = 0;
                    pause(2000L * bad);
                }
                if (bad > 4) throw new IOException("Upload does not move");
                j.pct = (int) (100 * (before + at) / Math.max(1, all));
                j.tell();
            }
        }
    }

    /**
     * Моди, яких немає на Modrinth, але які є на CurseForge. Сервіс завантажить їх звідти сам, і друзі за запрошенням теж.
     * Упізнати файл можна лише за вмістом, а він у нас, тому шукає лаунчер. Не вийшло: файл поїде з комп'ютера гравця.
     */
    static ObjectNode curse(Launcher launcher, List<String> need, Map<String, File> files) {
        ObjectNode o = MAPPER.createObjectNode();
        Map<String, File> jars = new LinkedHashMap<String, File>();
        for (String sha : need) if (files.get(sha).getName().endsWith(".jar")) jars.put(sha, files.get(sha));
        if (launcher == null || jars.isEmpty()) return o;
        try {
            for (Map.Entry<File, CurseForge.FileInfo> e : CurseForge.modsOf(launcher, jars, null).entrySet()) {
                for (Map.Entry<String, File> f : jars.entrySet()) if (f.getValue().equals(e.getKey())) o.putArray(f.getKey()).add(e.getValue().modId).add(e.getValue().id);
            }
        } catch (IOException | RuntimeException e) {
            log.info("Server from build: CurseForge is unavailable, friends will get these mods as files: " + e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return o;
    }

    static void follow(Job j) throws IOException {
        long lost = 0;
        while (j.state == State.MAKING) {
            try {
                read(j, call("GET", j.url() + "/" + j.ref, null));
                lost = 0;
            } catch (Refused e) {
                // сервіс могли перезапустити, а інтернет зникнути: сервер тим часом створюється далі
                if (!e.network && e.code < 500 && e.code != 429) throw e;
                if (lost == 0) lost = System.currentTimeMillis();
                if (System.currentTimeMillis() - lost > 5 * 60_000L) throw e;
            }
            j.tell();
            if (j.state == State.MAKING) pause(2000);
        }
    }

    static void read(Job j, JsonNode n) {
        String s = n.path("state").asText();
        j.server = n.path("server").asText("");
        j.address = n.path("address").asText("");
        j.password = n.path("password").asBoolean();
        List<String[]> l = new ArrayList<String[]>();
        for (JsonNode x : n.path("left")) l.add(new String[]{x.path("name").asText(), x.path("why").asText()});
        j.left = l;
        j.step = n.path("step").asText("");
        j.pct = n.path("pct").asInt();
        // доки перезбирання не вдалось, на сервері працює попередня збірка
        if (!j.server.isEmpty() && !j.instance.isEmpty() && (j.place.isEmpty() || s.equals("done"))) {
            builds(j.server, j.ref, j.instance);
        }
        if (s.equals("done")) j.state = State.DONE;
        else if (s.equals("fail")) {
            j.error = n.path("error").asText("");
            j.state = State.FAILED;
        } else {
            j.phase = "install";
            j.state = State.MAKING;
        }
    }

    /** З якою збіркою грати на цьому сервері ({@link Instance#getName()}) або порожньо. */
    public static String build(String server) {
        return LauncherPrefs.getString(K_BUILD + server, "");
    }

    public static void build(String server, String instance) {
        if (!instance.equals(build(server))) LauncherPrefs.set(K_BUILD + server, instance);
    }

    /**
     * Збірка для того, що зараз на сервері. {@code pack}: номер, під яким сервіс її знає (полиця міняє збірки місцями і повертає номер), або порожньо.
     */
    public static void builds(String server, String pack, String instance) {
        build(server, instance);
        build(server + "/", pack.isEmpty() ? "-" : pack);
        if (!pack.isEmpty()) build(server + "/" + pack, instance);
    }

    /**
     * Де шукати збірку для {@code pack}, найточніше перше. Остання обрана для сервера годиться, лише якщо її обрано для цієї ж збірки:
     * інакше після повернення з полиці гра пішла б з модами іншої, і лаунчер запропонував би надіслати їх на сервер.
     */
    public static List<String> buildKeys(String server, String pack, String here) {
        List<String> l = new ArrayList<String>();
        if (!pack.isEmpty()) l.add(server + "/" + pack);
        String last = build(server + "/");
        if (last.isEmpty() || last.equals(pack.isEmpty() ? "-" : pack)) {
            l.add(server);
            l.add(here);
        }
        return l;
    }

    /** Адреса панелі цього сервера: з одноразовим входом, а без мережі просто сторінка входу. Мережа: не з потоку вікна. */
    public static String panelUrl(String server) {
        return panelUrl(server, "");
    }

    /** {@code page}: сторінка чи вкладка («players/roles»), на якій відкрити. */
    public static String panelUrl(String server, String page) {
        try {
            String p = call("POST", "/api/pass", MAPPER.createObjectNode().put("server", server).put("page", page)).path("path").asText();
            if (p.startsWith("/enter?c=")) return SITE + p;
        } catch (Refused e) {
            log.info("No panel pass: " + e.getMessage());
        }
        return SITE + "/panel" + (server.isEmpty() ? "" : "#" + server + (page.isEmpty() ? "" : "/" + page));
    }

    // ------------------------------------------------------------------ налаштування збірки

    /** Zip тек {@link #DIRS}; повертає його sha1 або null, коли переносити нічого. */
    static String pack(File game, File zip) throws IOException {
        Map<String, File> files = new LinkedHashMap<String, File>();
        long[] size = {0};
        for (String d : DIRS) collect(new File(game, d), d, files, size, 0);
        if (files.isEmpty()) return null;
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-1");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        byte[] buf = new byte[64 * 1024];
        try (ZipOutputStream out = new ZipOutputStream(new DigestOutputStream(new FileOutputStream(zip), md), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, File> e : files.entrySet()) {
                try (InputStream in = new BufferedInputStream(new FileInputStream(e.getValue()))) {
                    out.putNextEntry(new ZipEntry(e.getKey()));
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    out.closeEntry();
                } catch (java.io.FileNotFoundException gone) {
                    log.info("Server from build, skipped: " + gone.getMessage()); // зник або зайнятий
                }
            }
        }
        return hex(md);
    }

    private static String sha1(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            return hex(md);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    static String hex(MessageDigest md) {
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static void collect(File f, String path, Map<String, File> to, long[] size, int depth) {
        if (depth > 12 || java.nio.file.Files.isSymbolicLink(f.toPath())) return;
        if (f.isDirectory()) {
            File[] all = f.listFiles();
            if (all == null) return;
            Arrays.sort(all);
            for (File k : all) collect(k, path + "/" + k.getName(), to, size, depth + 1);
        } else if (f.isFile() && depth > 0 && wanted(path) && to.size() < MAX_FILES && size[0] + f.length() <= MAX_EXTRA) {
            size[0] += f.length();
            to.put(path, f);
        }
    }

    /** Без старих копій налаштувань, логів, службових файлів і того, що належить самому гравцю. */
    static boolean wanted(String path) {
        if (com.gummer.launcher.util.PersonalFiles.is(path)) return false;
        String n = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        return !n.startsWith(".") && !n.endsWith(".bak") && !n.endsWith(".log") && !n.endsWith(".tmp") && !n.equals("thumbs.db");
    }

    // ------------------------------------------------------------------ запити

    static JsonNode call(String method, String path, JsonNode body) throws Refused {
        return request(method, path, body == null ? null : body.toString().getBytes(StandardCharsets.UTF_8), "application/json");
    }

    static JsonNode request(String method, String path, byte[] body, String type) throws Refused {
        ServerAccount.Login l = ServerAccount.saved();
        if (l == null) throw new Refused(401, com.skcraft.launcher.util.SharedLocale.tr("myServer.signIn"), null);
        return exchange(method, path, body, type, l.token);
    }

    /** Той самий запит, але вхід не обов'язковий: друг за запрошенням ще не має акаунта. */
    static JsonNode exchange(String method, String path, byte[] body, String type, String token) throws Refused {
        try {
            return once(method, path, body, type, token);
        } catch (Refused e) {
            // 26.12.2026: після простою з'єднання може виявитись закритим з того боку. Читання можна спокійно повторити,
            // а дії (POST) ні: перша могла вже виконатись
            if (e.code != 0 || !method.equals("GET") || e.getCause() instanceof java.net.SocketTimeoutException) throw e;
            try {
                Thread.sleep(400);
            } catch (InterruptedException i) {
                Thread.currentThread().interrupt();
                throw e;
            }
            return once(method, path, body, type, token);
        }
    }

    /** Хто питає і якою мовою відповідати: свої тексти ГК хост має двома мовами. */
    static void introduce(HttpURLConnection c) {
        c.setRequestProperty("X-GC-From", "launcher");
        c.setRequestProperty("X-GC-Lang", "uk".equals(com.skcraft.launcher.util.SharedLocale.getLocale().getLanguage()) ? "uk" : "en");
    }

    private static JsonNode once(String method, String path, byte[] body, String type, String token) throws Refused {
        TrustedTls.install();
        int code;
        byte[] resp;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(SITE + path).openConnection();
            c.setInstanceFollowRedirects(false); // токен лише нашому сервісу
            c.setConnectTimeout(15_000);
            c.setReadTimeout(90_000);
            c.setRequestMethod(method);
            c.setRequestProperty("User-Agent", LauncherUa.USER_AGENT);
            if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
            introduce(c);
            if (body != null) {
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(body.length);
                c.setRequestProperty("Content-Type", type);
                try (OutputStream o = c.getOutputStream()) {
                    o.write(body);
                }
            }
            code = c.getResponseCode();
            try (InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream()) {
                resp = in == null ? new byte[0] : all(in);
            }
        } catch (IOException e) {
            log.info("GC host: no answer to " + method + " " + path.replaceAll("[?].*", "") + ": " + e);
            throw new Refused(0, "network", e);
        }
        JsonNode n = null;
        try {
            n = com.gummer.launcher.util.Json.noHtml(MAPPER.readTree(resp));
        } catch (IOException e) {
            // сторінка Cloudflare чи порожня відповідь
        }
        if (code != 200 || n == null) throw new Refused(code == 200 ? 502 : code, n == null ? "" : n.path("error").asText(""), null);
        return n;
    }

    /** Текст відмови сервісу або порожньо. */
    static String errorOf(HttpURLConnection c) {
        try (InputStream in = c.getErrorStream()) {
            return in == null ? "" : MAPPER.readTree(all(in)).path("error").asText("");
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    private static byte[] all(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) {
            out.write(b, 0, n);
            if (out.size() > 4 << 20) throw new IOException("response too large");
        }
        return out.toByteArray();
    }

    private static void pause(long ms) throws IOException {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new java.io.InterruptedIOException();
        }
    }
}
