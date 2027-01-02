/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.util.Json;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.util.HttpRequest;
import com.skcraft.launcher.util.SharedLocale;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * 26.11.2026 (власник: «Набори модів» у «Керуванні збіркою», «робимо вже», ТЗ «Лаунчер - робоча/НАБОРИ-МОДІВ.md»):
 * готові набори модів для однієї збірки: «Зручність», «Мапа», «Шейдери», «Атмосфера і звук» («ФПС» і «Гра з другом»
 * мають свій код, {@link FpsPresets} і {@link FriendPlay}).
 * <ul>
 * <li>Список у {@code mod-sets.json}: свіжий з CDN ({@code modSetsUrl}), запасний у jar, тож мод у наборі міняється
 * без релізу лаунчера.</li>
 * <li>Набір складається з груп. Група ставить перший варіант із {@code pick}, у якому кожен slug є під цю гру і
 * завантажувач: на Modrinth, а якщо там немає, той самий мод на CurseForge ({@link ModSources}).</li>
 * <li>Аналоги не дублюються: якщо в збірці вже є мод з {@code same} (JEI, REI, EMI ...), група «вже є».</li>
 * <li>Варіант, що порушує {@code exclusive} (два рушії, Iris і Oculus) чи OptiFine ({@code notWithOptifine}),
 * пропускається.</li>
 * <li>Поставлене записується в {@value #ADDED} теки збірки: «Прибрати набір» прибирає саме ці файли. Група, де модрінт
 * чи CurseForge кажуть про несумісність з наявним модом чи брак залежності, відкочується повністю.</li>
 * <li>«Шейдери» ще ставлять один шейдерпак під ПК ({@link FpsPresets#advise()}) і вмикають його.</li>
 * </ul>
 */
public final class ModSets {

    private static final Logger log = Logger.getLogger(ModSets.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();
    /** Що поставили набори (тека збірки): набір -> шляхи відносно теки гри (mods/..., shaderpacks/...). */
    public static final String ADDED = "mod-sets.json";
    /** Набори з наборів у json, у порядку карток. */
    public static final String COMFORT = "comfort", MAP = "map", SHADERS = "shaders", AMBIENCE = "ambience";

    private static volatile JsonNode config;
    private static volatile String cdnUrl;

    private ModSets() {
    }

    /** Адреса свіжого списку на CDN (з launcher.properties). Викликає лаунчер на старті. */
    public static void useUrl(String url) {
        cdnUrl = url == null || url.trim().isEmpty() ? null : url.trim();
    }

    /**
     * 27.12.2026: звідки «Гра з другом» бере ретранслятор ({@code relay} у списку, основний і запасні), через кому. Так його
     * можна замінити без нового релізу лаунчера, якщо e4mc.link закриється. Порожньо: той, що вшито в тунель.
     */
    public static String relays() {
        return relays(config());
    }

    static String relays(JsonNode config) {
        List<String> out = new ArrayList<String>();
        for (JsonNode u : config.path("relay")) {
            String s = u.asText("");
            if (s.matches("https://[A-Za-z0-9.-]+(?::[0-9]{1,5})?/[A-Za-z0-9._/-]*")) out.add(s);
        }
        return String.join(",", out);
    }

    /** Список наборів: з CDN (раз за запуск), інакше копія з jar. Не з потоку інтерфейсу. */
    static JsonNode config() {
        JsonNode c = config;
        if (c != null) return c;
        synchronized (ModSets.class) {
            if (config != null) return config;
            JsonNode jar = null;
            try (InputStream in = ModSets.class.getResourceAsStream("/com/gummer/launcher/manage/mod-sets.json")) {
                if (in != null) jar = MAPPER.readTree(in);
            } catch (IOException e) {
                log.warning("mod-sets.json in jar is broken: " + e);
            }
            JsonNode cdn = null;
            if (cdnUrl != null) {
                try {
                    cdn = MAPPER.readTree(HttpRequest.get(new URL(cdnUrl)).execute().expectResponseCode(200).returnContent().asString("UTF-8"));
                    if (cdn.path("version").asInt(0) != 1 || !cdn.path("sets").isArray()) cdn = null;
                } catch (Exception e) {
                    log.info("mod-sets.json from CDN unavailable, using the copy in jar: " + e.getMessage());
                }
            }
            // 18.12.2026: заборонені файли (badFiles) з jar лишаються в силі і поверх списку з CDN, де їх ще може не бути
            if (cdn instanceof com.fasterxml.jackson.databind.node.ObjectNode && jar != null && jar.path("badFiles").isObject()) {
                com.fasterxml.jackson.databind.node.ObjectNode bad = cdn.path("badFiles").isObject()
                        ? (com.fasterxml.jackson.databind.node.ObjectNode) cdn.get("badFiles")
                        : ((com.fasterxml.jackson.databind.node.ObjectNode) cdn).putObject("badFiles");
                java.util.Iterator<Map.Entry<String, JsonNode>> it = jar.get("badFiles").fields();
                while (it.hasNext()) {
                    Map.Entry<String, JsonNode> e = it.next();
                    if (!bad.has(e.getKey())) bad.set(e.getKey(), e.getValue());
                }
            }
            if (cdn instanceof com.fasterxml.jackson.databind.node.ObjectNode && jar != null && !cdn.has("own") && jar.has("own")) {
                ((com.fasterxml.jackson.databind.node.ObjectNode) cdn).set("own", jar.get("own")); // 25.12.2026: список на CDN ще без своїх збірок
            }
            if (cdn != null && jar != null) mergeSame(cdn, jar);
            config = cdn != null ? cdn : jar != null ? jar : MAPPER.createObjectNode();
            return config;
        }
    }

    /**
     * 19.12.2026 (тікет #506): id модів, з якими група вже є ({@code same}), з jar додаються до списку з CDN. Інакше
     * виправлення з нової версії лаунчера не діяло б, доки список на CDN старий.
     */
    static void mergeSame(JsonNode cdn, JsonNode jar) {
        for (JsonNode set : jar.path("sets")) {
            for (JsonNode g : set.path("groups")) {
                for (JsonNode cs : cdn.path("sets")) {
                    if (!cs.path("id").asText("").equals(set.path("id").asText())) continue;
                    for (JsonNode cg : cs.path("groups")) {
                        if (!cg.path("id").asText("").equals(g.path("id").asText()) || !cg.path("same").isArray()) continue;
                        Set<String> have = strings(cg.get("same"));
                        for (String id : strings(g.path("same"))) {
                            if (!have.contains(id)) ((com.fasterxml.jackson.databind.node.ArrayNode) cg.get("same")).add(id);
                        }
                    }
                }
            }
        }
    }

    /**
     * 27.12.2026: id і slug модів з усіх наборів: у світ друга пускає і з ними, і без них ({@link SamePack}). The One Probe
     * додає в гру свій предмет, тож він сюди не входить.
     */
    static Set<String> ids() {
        Set<String> out = new HashSet<String>();
        for (JsonNode set : config().path("sets")) {
            for (JsonNode g : set.path("groups")) {
                out.addAll(strings(g.path("same")));
                for (JsonNode o : g.path("pick")) out.addAll(o.isArray() ? strings(o) : java.util.Collections.singleton(o.asText()));
            }
        }
        out.remove("theoneprobe");
        return out;
    }

    /** Для проб: інший список замість CDN і jar. */
    static void useConfig(JsonNode c) {
        config = c;
    }

    /** Стан групи для цієї збірки. */
    public enum State {
        /** у збірці вже є такий мод чи аналог */
        HAVE,
        /** можна поставити */
        READY,
        /** під цю гру і завантажувач немає ні на Modrinth, ні на CurseForge */
        NONE
    }

    public static final class Group {
        public final String id;
        public State state = State.NONE;
        /** назва наявного аналога (HAVE) */
        public String have;
        /** що ставити (READY): знайдене, без того, що вже є */
        public final List<ModSources.Found> install = new ArrayList<ModSources.Found>();

        Group(String id) {
            this.id = id;
        }

        /** Назви модів групи для картки. */
        public String titles() {
            if (state == State.HAVE) return have;
            List<String> t = new ArrayList<String>();
            for (ModSources.Found f : install) t.add(f.title() + (f.curse ? " (CurseForge)" : ""));
            return String.join(", ", t);
        }
    }

    /** План набору для збірки. */
    public static final class Plan {
        public final String id;
        public final List<Group> groups = new ArrayList<Group>();
        /** «Шейдери»: вибраний під ПК шейдерпак (null: немає під цю гру чи вже є такий) */
        public ModSources.Found pack;
        /** «Шейдери»: пресет ПК, за яким вибрано пак */
        public FpsPresets.Preset preset;
        /** у збірці є OptiFine */
        public boolean optifine;
        /** Мережа недоступна: план неповний. */
        public boolean offline;

        Plan(String id) {
            this.id = id;
        }

        public int count(State s) {
            int n = 0;
            for (Group g : groups) if (g.state == s) n++;
            return n;
        }

        public Group group(String gid) {
            for (Group g : groups) if (g.id.equals(gid)) return g;
            return null;
        }
    }

    /** Чи можна ставити набори в цю збірку (свої моди гравця, не GummerCraft і не StalDayZ). */
    public static boolean available(Instance instance) {
        return FriendPlay.availability(instance) == FriendPlay.Availability.OK && FpsPresets.canAddMods(instance);
    }

    /** Набори в порядку сторінки «Набори модів». */
    public static final String[] ALL = {COMFORT, MAP, SHADERS, AMBIENCE};

    /** Готові (чи ті, що рахуються) плани за збіркою і набором; {@link #planAsync}. */
    private static final Map<String, Object[]> PLANS = new java.util.concurrent.ConcurrentHashMap<String, Object[]>();
    /** Скільки план вважається свіжим, якщо моди збірки не мінялись. */
    private static final long PLAN_FRESH_MS = 30 * 60_000;
    private static final java.util.concurrent.ExecutorService PLANNER = com.gummer.launcher.util.IdlePool.of(8, r -> {
        Thread t = new Thread(r, "GummerCraft mod sets");
        t.setDaemon(true);
        return t;
    });

    /**
     * 28.11.2026 (власник: «зелений текст показується поступово, з великим кд»): план набору рахується наперед (з
     * відкриттям «Керування збіркою», {@link #prefetch}) і пам'ятається, поки моди збірки не змінились; сторінка
     * «Набори модів» бере готовий без «Перевіряю...». Майбутнє з планом (може бути вже готове).
     */
    public static java.util.concurrent.Future<Plan> planAsync(final Instance instance, final String setId) {
        String key = instance.peekDir().getAbsolutePath() + "|" + setId;
        long stamp = recentStamp(instance);
        Object[] c = PLANS.get(key);
        if (c != null && (Long) c[0] == stamp && System.currentTimeMillis() - (Long) c[1] < PLAN_FRESH_MS) {
            @SuppressWarnings("unchecked")
            java.util.concurrent.Future<Plan> f = (java.util.concurrent.Future<Plan>) c[2];
            // збій (мережа) не тримаємо: наступного разу ще раз
            if (!f.isDone() || !failed(f) && !offline(f)) return f;
        }
        java.util.concurrent.Future<Plan> f = PLANNER.submit(() -> plan(instance, setId));
        PLANS.put(key, new Object[]{stamp, System.currentTimeMillis(), f});
        return f;
    }

    /** Підпис тек модів за останні {@value #STAMP_REUSE_MS} мс: тека збірка -> {підпис, коли}. */
    private static final Map<String, long[]> STAMPS = new java.util.concurrent.ConcurrentHashMap<String, long[]>();
    private static final long STAMP_REUSE_MS = 300;

    /**
     * 06.12.2026 (проба вікна «Збірка»: ~20 мс у потоці інтерфейсу на кожен виклик для 207 модів): чотири набори і
     * картка «Хочеш шейдери?» питають план одне за одним, і кожен раз перебирались файли тек. Підпис, знятий щойно (до
     * 0,3 с, тобто в тій самій побудові вікна), береться той самий. Встановлення чи прибирання набору довше за 0,3 с,
     * тож план після нього рахується з новим підписом.
     */
    private static long recentStamp(Instance instance) {
        String dir = instance.peekDir().getAbsolutePath();
        long now = System.currentTimeMillis();
        long[] c = STAMPS.get(dir);
        if (c != null && now - c[1] < STAMP_REUSE_MS) return c[0];
        long s = modsStamp(instance);
        STAMPS.put(dir, new long[]{s, now});
        return s;
    }

    private static boolean offline(java.util.concurrent.Future<Plan> f) {
        try {
            return f.get().offline;
        } catch (Exception e) {
            return true;
        }
    }

    private static boolean failed(java.util.concurrent.Future<?> f) {
        try {
            f.get();
            return false;
        } catch (Exception e) {
            return true;
        }
    }

    /**
     * 28.11.2026 (власник: «щоб і з першого відкриття зелені фрази та числа одразу показались»): на старті лаунчера
     * у фоні порахувати плани всіх наборів для всіх збірок, де є «Набори модів»; знайдене лягає в кеш на диску, тож і
     * перше відкриття «Керування збіркою» бере готове. Нічого не чекає.
     */
    public static void prefetchAll(final Iterable<Instance> instances) {
        final List<Instance> list = new ArrayList<Instance>();
        for (Instance i : instances) list.add(i);
        // 28.11.2026 ~18:50: усі збірки разом (раніше по одній): однакові пошуки різних збірок однієї версії йдуть в
        // мережу один раз (ModSources.INFLIGHT), тож паралельно це не більше запитів, а швидше
        Thread t = new Thread(() -> {
            for (Instance i : list) {
                try {
                    if (i.peekDir() == null || !i.isInstalled() || !available(i)) continue;
                    for (String id : ALL) planAsync(i, id);
                } catch (RuntimeException e) {
                    log.fine("Mod sets prefetch for " + i.getName() + " failed: " + e);
                }
            }
        }, "GummerCraft mod sets prefetch");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** {@link #prefetch} поза потоком інтерфейсу (перевірка «чи є набори» читає файли збірки). */
    public static void prefetchLater(final Instance instance) {
        if (instance == null || instance.peekDir() == null || !instance.isInstalled()) return;
        PLANNER.submit(() -> prefetch(instance));
    }

    /** Почати рахувати плани всіх наборів збірки у фоні (нічого не чекає). */
    public static void prefetch(Instance instance) {
        if (instance == null || instance.peekDir() == null) return;
        try {
            if (!available(instance)) return;
        } catch (RuntimeException e) {
            return;
        }
        for (String id : ALL) planAsync(instance, id);
    }

    /** Забути плани збірки (після встановлення чи прибирання набору). */
    public static void forgetPlans(Instance instance) {
        String prefix = instance.peekDir().getAbsolutePath() + "|";
        PLANS.keySet().removeIf(k -> k.startsWith(prefix));
        STAMPS.remove(instance.peekDir().getAbsolutePath());
    }

    /** Відбиток тек модів і шейдерпаків: змінився (поставили, видалили, вимкнули) - план перерахувати. */
    private static long modsStamp(Instance instance) {
        long s = 17;
        // 02.01.2027: лише читання. Майстер питає плани для версії, якої ще не встановлено, і тека збірки з'являлась сама
        for (File d : new File[]{InstanceMods.peekModsDir(instance), new File(instance.peekContentDir(), "shaderpacks")}) {
            File[] fs = d.listFiles();
            s = s * 31 + d.lastModified();
            if (fs != null) {
                s = s * 31 + fs.length;
                for (File f : fs) s = s * 31 + f.getName().hashCode() + f.lastModified();
            }
        }
        return s;
    }

    /** Порахувати план (мережа: Modrinth, CurseForge). Не з потоку інтерфейсу. */
    public static Plan plan(Instance instance, String setId) throws InterruptedException {
        Plan p = new Plan(setId);
        long started = System.currentTimeMillis();
        JsonNode set = setOf(setId);
        if (set == null) return p;
        String game = ModrinthBrowse.gameVersionOf(instance);
        String[] loaders = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance);
        Map<String, String> have = installedIds(instance);
        p.optifine = have.containsKey("optifine");
        Set<String> notOf = strings(config().path("notWithOptifine"));
        if (loaders != null && game != null) {
            // 28.11.2026: перші варіанти всіх груп шукаються одночасно, далі цикл бере готове (раніше по одному); запасні
            // варіанти лише коли перший не підійшов (наперед усі: удвічі більше запитів, без кешу повільніше)
            List<String> all = new ArrayList<String>();
            for (JsonNode g : set.path("groups")) {
                JsonNode option = g.path("pick").path(0);
                if (option.isMissingNode()) continue;
                for (JsonNode s : option.isArray() ? option : MAPPER.createArrayNode().add(option)) {
                    if (!has(have.keySet(), s.asText())) all.add(s.asText());
                }
            }
            ModSources.findAll(all, ModrinthBrowse.Kind.MOD, game, loaders);
        }
        for (JsonNode g : set.path("groups")) {
            Group gr = new Group(g.path("id").asText(""));
            p.groups.add(gr);
            for (String id : strings(g.path("same"))) {
                if (have.containsKey(id)) {
                    gr.state = State.HAVE;
                    gr.have = have.get(id);
                    break;
                }
            }
            if (gr.state == State.HAVE || loaders == null || game == null) continue;
            for (JsonNode option : g.path("pick")) {
                List<String> slugs = new ArrayList<String>();
                for (JsonNode s : option.isArray() ? option : MAPPER.createArrayNode().add(option)) slugs.add(s.asText());
                if (!allowed(slugs, have.keySet(), p.optifine, notOf)) continue;
                List<ModSources.Found> got = new ArrayList<ModSources.Found>();
                boolean ok = true;
                for (String slug : slugs) {
                    if (has(have.keySet(), slug)) continue; // ця частина варіанту вже є (Embeddium до Oculus)
                    ModSources.Found f = ModSources.find(slug, ModrinthBrowse.Kind.MOD, game, loaders);
                    if (f == null) {
                        ok = false;
                        break;
                    }
                    got.add(f);
                }
                if (ok) {
                    gr.state = got.isEmpty() ? State.HAVE : State.READY;
                    gr.install.addAll(got);
                    if (got.isEmpty()) gr.have = String.join(", ", slugs);
                    break;
                }
            }
        }
        JsonNode packs = set.path("packs");
        // шейдерпак без шейдерного мода не ввімкнеться: пропонуємо його, лише якщо мод є чи буде
        boolean modOk = false;
        for (Group g : p.groups) modOk |= g.state != State.NONE;
        if (packs.isObject() && modOk) {
            p.preset = FpsPresets.advise().preset;
            String[] sl = ModrinthBrowse.shaderLoadersOf(instance);
            List<String> tries = new ArrayList<String>(strings(packs.path(p.preset.name())));
            tries.addAll(strings(packs.path("fallback")));
            File dir = new File(instance.peekContentDir(), "shaderpacks");
            ModSources.findAll(tries, ModrinthBrowse.Kind.SHADER, game, sl);
            for (String slug : tries) {
                ModSources.Found f = ModSources.find(slug, ModrinthBrowse.Kind.SHADER, game, sl);
                if (f == null) continue;
                if (!ModrinthBrowse.looksInstalled(dir, f.hit.id, f.hit.slug)) p.pack = f;
                break;
            }
        }
        p.offline = ModSources.failedSince(started);
        log.info("Mod set " + setId + " for " + instance.getName() + ": ready " + p.count(State.READY) + ", have " + p.count(State.HAVE)
                + ", none " + p.count(State.NONE) + (p.pack != null ? ", pack " + p.pack.title() : ""));
        return p;
    }

    /**
     * 15.12.2026 (аудит наборів): Oculus для Forge 1.16.5-1.19.2 на Modrinth вимагає Rubidium, і поставлений першим тягнув
     * його, а Embeddium з Rubidium несумісний. Embeddium дає і id «rubidium», тож поставлений першим він цю залежність
     * закриває. Iris і Sodium лишаються як були: Iris вимагає певну версію Sodium.
     */
    static List<ModSources.Found> rendererFirst(List<ModSources.Found> group) {
        List<ModSources.Found> out = new ArrayList<ModSources.Found>(group);
        out.sort(java.util.Comparator.comparingInt(f -> f.hit != null && "embeddium".equalsIgnoreCase(f.hit.slug) ? 0 : 1));
        return out;
    }

    /** Варіант не ставить другий рушій чи шейдерний мод і не йде проти OptiFine. */
    private static boolean allowed(List<String> slugs, Set<String> have, boolean optifine, Set<String> notWithOptifine) {
        for (String slug : slugs) {
            String id = slug.replace("-", "");
            // 15.12.2026: ця частина вже стоїть (Embeddium з «ФПС», а він дає і id «rubidium»): ставити її не будемо, тож і
            // «другого рушія» від неї не буде. Інакше після «ФПС» набір «Шейдери» на Forge писав «немає під цю гру»
            if (has(have, slug)) continue;
            if (optifine && (notWithOptifine.contains(slug) || notWithOptifine.contains(id))) return false;
            for (JsonNode ex : config().path("exclusive")) {
                Set<String> e = strings(ex);
                if (!e.contains(slug) && !e.contains(id)) continue;
                for (String other : e) {
                    if (!other.equals(slug) && !other.equals(id) && have.contains(other)) return false;
                }
            }
        }
        return true;
    }

    private static boolean has(Set<String> have, String slug) {
        return have.contains(slug) || have.contains(slug.replace("-", "")) || have.contains(slug.replace('-', '_'));
    }

    /** Шейдерний мод, що вже стоїть (Iris, Oculus, OptiFine), або null. Без мережі, не з потоку інтерфейсу. */
    public static String shaderModIn(Instance instance) {
        Map<String, String> have = installedIds(instance);
        for (String id : new String[]{"iris", "oculus", "optifine", "optifabric"}) if (have.containsKey(id)) return have.get(id);
        return null;
    }

    /** Що вийшло. */
    public static final class Result {
        public final List<String> installed = new ArrayList<String>();
        public final List<String> skipped = new ArrayList<String>();
        /** «Шейдери»: назва поставленого і ввімкненого шейдерпака */
        public String pack;
        /** 01.12.2026: назви поставлених модів і шейдерпака для гравця, а не імена файлів. */
        public final List<String> titles = new ArrayList<String>();

        /** Що показати гравцю: назви, а якщо їх немає, файли. */
        public String shown() {
            if (titles.isEmpty()) return String.join(", ", installed);
            String out = String.join(", ", titles);
            int deps = installed.size() - titles.size();
            return deps > 0 ? out + " " + com.skcraft.launcher.util.SharedLocale.tr("fps.deps", deps) : out;
        }
    }

    /**
     * Поставити групи {@code groupIds} з плану (null: усі READY) і, якщо {@code withPack}, шейдерпак. Не з потоку
     * інтерфейсу. Гра має бути закрита (конфіг шейдерів).
     */
    public static Result install(Instance instance, Plan plan, Set<String> groupIds, boolean withPack) throws InterruptedException {
        return install(instance, plan, groupIds, withPack, null);
    }

    /** 01.12.2026: {@code now} отримує назву мода чи шейдерпака, який ставиться саме зараз, або null. */
    public static Result install(Instance instance, Plan plan, Set<String> groupIds, boolean withPack,
                                 java.util.function.Consumer<String> now) throws InterruptedException {
        Result r = new Result();
        String game = ModrinthBrowse.gameVersionOf(instance);
        String[] loaders = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance);
        File content = instance.getContentDir();
        File dir = InstanceMods.modsDir(instance);
        dir.mkdirs();
        List<String> added = readAdded(instance, plan.id);
        Set<String> problems = SetCheck.problems(instance);
        for (Group g : plan.groups) {
            if (g.state != State.READY || groupIds != null && !groupIds.contains(g.id)) continue;
            Set<String> before = names(dir);
            List<String> missing = new ArrayList<String>(), conflicts = new ArrayList<String>(), titles = new ArrayList<String>();
            String failed = null;
            for (ModSources.Found f : rendererFirst(g.install)) {
                try {
                    if (ModrinthBrowse.looksInstalled(dir, f.hit.id, f.hit.slug)) continue;
                    if (now != null) now.accept(f.title());
                    ModSources.install(f, ModrinthBrowse.Kind.MOD, game, loaders, dir, null, missing, conflicts);
                    titles.add(f.title());
                } catch (ModUpdates.LoaderTooOld e) {
                    // 19.12.2026 (тікет #509): мод є, але під новіший модлоадер: раніше «немає версії під цю гру»
                    failed = e.getLocalizedMessage();
                    break;
                } catch (IOException e) {
                    failed = f.title() + ": " + (com.gummer.launcher.curseforge.CurseBrowse.NOT_DOWNLOADED.equals(e.getMessage())
                            ? SharedLocale.tr("sets.notDownloaded") : SharedLocale.tr("fps.mods.noVersion"));
                    break;
                }
            }
            // 09.12.2026 (тікет #323): мод Forge до 1.13, якому Modrinth не знає залежностей (AmbientSounds 3.1.5 без
            // CreativeCore): залежності з анотації @Mod, бракує: довантажити
            if (failed == null && loaders != null && java.util.Arrays.asList(loaders).contains("forge")) {
                Set<String> have = new HashSet<String>();
                for (InstanceMods.Mod m : InstanceMods.list(instance)) if (m.enabled) have.addAll(ModInfo.of(m.file).provides);
                for (String f : names(dir)) {
                    if (before.contains(f) || !f.endsWith(".jar")) continue;
                    File jar = new File(dir, f);
                    if (!ModInfo.of(jar).loaders.contains("mcmod")) continue;
                    List<String> need = new ArrayList<String>();
                    for (String d : ModInfo.legacyRequired(jar)) if (!have.contains(d)) need.add(d);
                    if (need.isEmpty()) continue;
                    log.info("Mod set " + plan.id + ": " + f + " needs " + need + " (from @Mod), fetching");
                    for (String n : DepFetch.fetch(instance, jar, need, missing)) titles.add(n);
                    have.addAll(need);
                }
            }
            // 15.12.2026 (тікети #425, #426): та сама перевірка, що перед запуском: чи не стало після групи нових проблем.
            // Чого бракує, докачати; не вийшло: групу не ставити, ніж зламати збірку
            String broken = null;
            if (failed == null && conflicts.isEmpty() && missing.isEmpty()) {
                if (!before.equals(names(dir))) broken = SetCheck.settle(instance, problems, titles);
            }
            List<String> got = new ArrayList<String>();
            for (String f : names(dir)) if (!before.contains(f)) got.add(f);
            // 11.12.2026 (тікет #329): Sodium з набору в збірці з Sable, що несе всередині Veil 4.3.2, а Sodium з ним
            // несумісний: гра не запускалась. Нові моди проти модів збірки, з вкладеними; несумісне не ставимо
            if (failed == null && !got.isEmpty()) {
                try {
                    ModClash.Clash c = ModClash.find(instance, new HashSet<String>(got));
                    if (c != null) {
                        String inside = c.holder != null && !ModInfo.of(c.holder).provides.isEmpty()
                                && !c.other.equalsIgnoreCase(ModInfo.of(c.holder).id) ? c.holder.getName() : null;
                        log.info("Mod set " + plan.id + ": " + c.mod + " is incompatible with " + c.other + " " + c.version
                                + (inside != null ? " (inside " + inside + ")" : "") + ", group " + g.id + " not installed");
                        failed = String.join(", ", titles) + ": " + (inside != null
                                ? SharedLocale.tr("sets.incompatibleInside", c.mod, c.other, c.version, inside)
                                : SharedLocale.tr("sets.incompatible", c.mod, c.other, c.version));
                    }
                } catch (RuntimeException e) {
                    log.info("Mod set " + plan.id + ": incompatibility check failed: " + e);
                }
            }
            // 18.12.2026 (тікет #492): Mouse Tweaks 2.32 автор позначив для 26.4.1, а з Forge 68 (26.4.1) він падає ще
            // на завантаженні (NoSuchMethodError registerConfigScreen). Такі файли перелічено в badFiles за назвою
            // файла і версією гри: вийде новий файл мода, і він уже не під забороною
            if (failed == null && broken == null) {
                for (String f : got) {
                    if (!knownBad(f, game)) continue;
                    log.info("Mod set " + plan.id + ": " + f + " is known to crash on " + game + " ("
                            + config().path("badFiles").path(f).path("why").asText("") + ")");
                    broken = f;
                    break;
                }
            }
            if (failed == null && broken != null) {
                log.info("Mod set " + plan.id + ": group " + g.id + " would break the build: " + broken + ", not installed");
                failed = String.join(", ", titles) + ": " + SharedLocale.tr("sets.wouldBreak");
            }
            if (failed == null && (!conflicts.isEmpty() || !missing.isEmpty())) {
                failed = String.join(", ", titles) + ": " + (conflicts.isEmpty() ? SharedLocale.tr("fps.mods.noDeps")
                        : SharedLocale.tr("fps.mods.conflict", String.join(", ", conflicts)));
            }
            if (failed != null) {
                // група цілком або ніяк: Iris без Sodium чи мапа без світу гірше, ніж нічого
                for (String f : got) new File(dir, f).delete();
                r.skipped.add(failed);
                continue;
            }
            for (String f : got) {
                added.add(dir.getName() + "/" + f);
                r.installed.add(f);
            }
            if (!got.isEmpty()) {
                r.titles.addAll(titles);
                PreLaunchCheck.dropFabricApi(instance); // 19.12.2026 (тікет #508)
            }
        }
        if (withPack && plan.pack != null) {
            File packs = new File(content, "shaderpacks");
            packs.mkdirs();
            try {
                String[] sl = ModrinthBrowse.shaderLoadersOf(instance);
                if (now != null) now.accept(plan.pack.title());
                String file = ModSources.install(plan.pack, ModrinthBrowse.Kind.SHADER, game, sl, packs, null, null, null);
                added.add("shaderpacks/" + file);
                r.installed.add(file);
                r.titles.add(plan.pack.title());
                r.pack = plan.pack.title();
                enableShaderPack(instance, file);
            } catch (IOException e) {
                r.skipped.add(plan.pack.title() + ": " + SharedLocale.tr("fps.mods.noVersion"));
            }
        }
        writeAdded(instance, plan.id, added);
        log.info("Mod set " + plan.id + " for " + instance.getName() + ": installed " + r.installed + ", skipped " + r.skipped);
        return r;
    }

    /**
     * Увімкнути шейдерпак, щоб гравець побачив шейдери одразу після запуску, без пошуку в меню. Iris і Oculus:
     * {@code config/iris.properties} / {@code config/oculus.properties} ({@code shaderPack}, {@code enableShaders}),
     * OptiFine: {@code optionsshaders.txt}. Якщо гравець уже вибрав свій пак, його вибір лишається.
     */
    static void enableShaderPack(Instance instance, String file) {
        Map<String, String> have = installedIds(instance);
        File content = instance.getContentDir();
        try {
            if (have.containsKey("optifine")) {
                setKeys(new File(content, "optionsshaders.txt"), file, false);
            } else {
                String name = have.containsKey("oculus") ? "oculus.properties" : "iris.properties";
                setKeys(new File(new File(content, "config"), name), file, true);
            }
        } catch (IOException e) {
            log.warning("Could not enable shader pack " + file + ": " + e);
        }
    }

    private static void setKeys(File f, String pack, boolean iris) throws IOException {
        List<String> lines = f.isFile() ? new ArrayList<String>(Files.readAllLines(f.toPath(), StandardCharsets.ISO_8859_1)) : new ArrayList<String>();
        String current = null;
        for (String l : lines) if (l.startsWith("shaderPack=")) current = l.substring("shaderPack=".length()).trim();
        if (current != null && !current.isEmpty() && !current.equalsIgnoreCase("OFF") && !current.equals("(internal)")) {
            log.info("Shader pack already chosen in " + f.getName() + ": " + current + ", not changed");
            return;
        }
        Map<String, String> want = new LinkedHashMap<String, String>();
        // properties: пробіли і : у назві файлу екрануються
        want.put("shaderPack", iris ? pack.replace("\\", "\\\\").replace(":", "\\:").replace(" ", "\\ ") : pack);
        if (iris) want.put("enableShaders", "true");
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            int eq = l.indexOf('=');
            if (eq <= 0) continue;
            String k = l.substring(0, eq).trim();
            if (want.containsKey(k)) lines.set(i, k + "=" + want.remove(k));
        }
        for (Map.Entry<String, String> e : want.entrySet()) lines.add(e.getKey() + "=" + e.getValue());
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), lines, StandardCharsets.ISO_8859_1);
    }

    /** Файли, які поставив набір і які ще лежать на місці (увімкнені чи вимкнені). */
    /** 11.12.2026 (тікет #329): файли, які поставив будь-який набір модів у цю збірку (і досі є, увімкнені чи ні). */
    public static Set<File> addedAny(Instance instance) {
        Set<File> out = new HashSet<File>();
        File f = new File(instance.getDir(), ADDED);
        if (!f.isFile()) return out;
        try {
            File content = instance.getContentDir();
            java.util.Iterator<String> sets = MAPPER.readTree(f).fieldNames();
            while (sets.hasNext()) {
                for (String rel : added(instance, sets.next())) {
                    File x = resolve(instance, content, rel);
                    if (x != null) out.add(x);
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // зіпсований файл: як порожній
        }
        return out;
    }

    public static List<String> added(Instance instance, String setId) {
        List<String> out = new ArrayList<String>();
        File content = instance.getContentDir();
        for (String f : readAdded(instance, setId)) {
            File x = resolve(instance, content, f);
            if (x != null && (x.exists() || new File(x.getPath() + InstanceMods.DISABLED).isFile())) out.add(f);
        }
        return out;
    }

    /** Прибрати поставлене набором (лише ці файли). Повертає скільки прибрано. */
    public static int remove(Instance instance, String setId) throws IOException {
        File content = instance.getContentDir();
        int n = 0;
        List<String> mine = readAdded(instance, setId);
        // бібліотека (Fabric API, Kotlin, CreativeCore), яку набір поставив як залежність, а тепер вона потрібна й іншим
        // модам збірки, лишається: інакше «Прибрати набір» ламав би чужі моди
        Set<String> needed = new HashSet<String>();
        String loader = PreLaunchCheck.loader(instance), game = ModrinthBrowse.gameVersionOf(instance);
        Set<String> files = new HashSet<String>();
        for (String f : mine) files.add(f.substring(f.indexOf('/') + 1));
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            String name = m.file.getName().replaceAll(java.util.regex.Pattern.quote(InstanceMods.DISABLED) + "$", "");
            if (files.contains(name) || !m.enabled) continue;
            needed.addAll(ModInfo.of(m.file).dependsFor(loader, game));
        }
        List<String> kept = new ArrayList<String>();
        for (String f : mine) {
            File x = resolve(instance, content, f);
            if (x == null) continue;
            if (x.isFile() && f.startsWith(InstanceMods.modsDir(instance).getName() + "/")) {
                Set<String> prov = new HashSet<String>(ModInfo.of(x).provides);
                prov.retainAll(needed);
                if (!prov.isEmpty()) {
                    kept.add(f);
                    continue;
                }
            }
            for (File y : new File[]{x, new File(x.getPath() + InstanceMods.DISABLED)}) {
                if (y.isFile() && y.delete()) n++;
            }
        }
        writeAdded(instance, setId, kept);
        log.info("Mod set " + setId + " removed from " + instance.getName() + ": " + n + " file(s), kept as needed by other mods " + kept);
        return n;
    }

    /** Лише mods/x і shaderpacks/x без виходу з теки. */
    private static File resolve(Instance instance, File content, String rel) {
        if (rel.contains("..") || rel.contains("\\")) return null;
        int s = rel.indexOf('/');
        if (s <= 0 || rel.indexOf('/', s + 1) >= 0) return null;
        String folder = rel.substring(0, s), name = rel.substring(s + 1);
        if (folder.equals("shaderpacks")) return new File(new File(content, "shaderpacks"), name);
        File mods = InstanceMods.modsDir(instance);
        return folder.equals(mods.getName()) ? new File(mods, name) : null;
    }

    // ------------------------------------------------------------------ допоміжне

    static JsonNode setOf(String id) {
        for (JsonNode s : config().path("sets")) if (id.equals(s.path("id").asText())) return s;
        return null;
    }

    /** Групи набору (id) у порядку json, без мережі. */
    public static List<String> groupIds(String setId) {
        List<String> out = new ArrayList<String>();
        JsonNode s = setOf(setId);
        if (s != null) for (JsonNode g : s.path("groups")) out.add(g.path("id").asText(""));
        return out;
    }

    /** Id модів, що стоять і ввімкнені (з jar і з назви файлу), -> назва мода. */
    static Map<String, String> installedIds(Instance instance) {
        Map<String, String> have = new LinkedHashMap<String, String>();
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            if (m.file.getName().endsWith(InstanceMods.DISABLED)) continue;
            ModInfo mi = ModInfo.of(m.file);
            String name = mi.name != null && !mi.name.isEmpty() ? mi.name : m.name;
            for (String id : mi.provides) if (!have.containsKey(id)) have.put(id, name);
            String base = m.file.getName().toLowerCase(Locale.ROOT).replaceAll("[-_ ]?\\d.*$", "");
            if (!base.isEmpty() && !have.containsKey(base)) have.put(base, name);
        }
        if (have.containsKey("optifine")) have.put("optifine", "OptiFine");
        return have;
    }

    /** Файл мода, з яким гра {@code game} точно вилітає ({@code badFiles} у {@code mod-sets.json}). Не з потоку інтерфейсу. */
    public static boolean knownBad(String file, String game) {
        JsonNode bad = config().path("badFiles").path(file);
        return !bad.isMissingNode() && strings(bad.path("games")).contains(game);
    }

    private static Set<String> strings(JsonNode a) {
        Set<String> out = new LinkedHashSet<String>();
        for (JsonNode n : a) out.add(n.asText().toLowerCase(Locale.ROOT));
        return out;
    }

    private static Set<String> names(File dir) {
        Set<String> out = new HashSet<String>();
        String[] n = dir.list();
        if (n != null) out.addAll(Arrays.asList(n));
        return out;
    }

    private static List<String> readAdded(Instance instance, String setId) {
        List<String> out = new ArrayList<String>();
        File f = new File(instance.getDir(), ADDED);
        if (!f.isFile()) return out;
        try {
            for (JsonNode n : MAPPER.readTree(f).path(setId)) out.add(n.asText());
        } catch (IOException ignored) {
            // зіпсований файл: як порожній
        }
        return out;
    }

    private static synchronized void writeAdded(Instance instance, String setId, List<String> files) {
        File f = new File(instance.getDir(), ADDED);
        try {
            ObjectNode root = MAPPER.createObjectNode();
            if (f.isFile()) {
                JsonNode old = MAPPER.readTree(f);
                if (old instanceof ObjectNode) root = (ObjectNode) old;
            }
            ArrayNode a = root.putArray(setId);
            for (String s : new LinkedHashSet<String>(files)) a.add(s);
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(f, root);
        } catch (IOException e) {
            log.warning("Could not write " + ADDED + ": " + e.getMessage());
        }
    }
}
