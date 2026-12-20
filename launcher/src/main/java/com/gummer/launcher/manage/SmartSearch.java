/*
 * GummerCraft Launcher
 */
package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * 05.12.2026 (гаммер: «Я хочу більш розумний пошук. IBEEditor - щоб знайшло ibe editor ... допускало якісь помилки ...
 * або пошук по ключових словах в описі модів (АЛЕ щоб ключові слова не перекривали пошук ПО НАЗВІ - перше все що
 * сходиться по назві, А ПІД ТИМ ключові слова)»).
 *
 * <p>Modrinth і CurseForge шукають лише цілі слова і початок слова: «IBEEditor», «ibeeditor», «ibe editr», «jorneymap»
 * дають 0. Тут поверх їхнього пошуку (лише порядок «найкращий збіг» і непорожній запит):</p>
 * <ol>
 *     <li>спершу лише запит гравця, як звичайний пошук (усе з нього лишається, помилка мережі та сама);</li>
 *     <li>якщо жодна назва не збіглась з запитом, ще кілька запитів (CurseForge до 2, Modrinth до 4, бо наш cf.php
 *     пускає 60 запитів на хвилину з адреси): злите слово, розбите за великими літерами («IBEEditor» → «IBE Editor»),
 *     кілька слів разом («journey map» → «journeymap») і виправлення помилок за словником (слова з назв і описів 500
 *     найпопулярніших проєктів Modrinth цього виду, з 16.12.2026 ще 200 найпопулярніших CurseForge, плюс усього вже
 *     знайденого): ціла назва («jorneymap» → «JourneyMap»),
 *     злите слово на два відомі («ibeeditor» → «ibe editor»), слово з помилкою («editr» → «editor»), початок слова;</li>
 *     <li>усе разом сортується: спершу назва точно та, далі назва починається з запиту чи містить усі його слова, далі
 *     назва схожа з помилкою в 1-2 літери, і лише під ними решта (збіг у описі, тобто ключові слова), кожна група в
 *     порядку самого Modrinth чи CurseForge.</li>
 * </ol>
 * <p>«Показати ще» гортає далі той запит, що дав результати (запит гравця, а якщо він дав 0, перший варіант з
 * результатами), без повторів уже показаного.</p>
 */
public final class SmartSearch {

    private static final Logger log = Logger.getLogger(SmartSearch.class.getName());

    /** Сторінка пошуку одного джерела (Modrinth чи CurseForge з фільтрами вікна) для запиту з цього місця. */
    public interface Fetcher {
        ModrinthBrowse.Page fetch(String query, int offset) throws IOException, InterruptedException;
    }

    /** Свої потоки: виклик іде з ModrinthBrowse.POOL, і чекати на нього ж з нього ж не можна. */
    private static final ExecutorService EXTRA = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "smart-search-" + System.nanoTime());
        t.setDaemon(true);
        return t;
    });

    private SmartSearch() {
    }

    // ------------------------------------------------------------ пошук

    /** Що вже показано для запиту з цього місця, щоб «Показати ще» гортав далі без повторів. */
    private static final class Session {
        String query;
        int next, shown, total;
        final Set<String> ids = new java.util.HashSet<String>();
    }

    private static final Map<String, Session> SESSIONS = java.util.Collections.synchronizedMap(
            new LinkedHashMap<String, Session>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Session> e) {
                    return size() > 40;
                }
            });

    /**
     * Пошук з варіантами і порядком «спершу назва».
     *
     * @param place джерело і фільтри вікна (Modrinth/CurseForge, вид, гра, завантажувач, категорія), щоб гортання не
     *              змішувало різні вікна
     * @param smart false (порядок «нові», «оновлені»): як раніше, один запит
     */
    public static ModrinthBrowse.Page search(String place, ModrinthBrowse.Kind kind, String query, int offset, boolean smart,
                                             Fetcher f) throws IOException, InterruptedException {
        String q = query == null ? "" : query.trim();
        if (!smart || norm(q).length() < 2) return f.fetch(query, offset);
        String key = place + "|" + kind + "|" + q.toLowerCase(Locale.ROOT);
        // 05.12.2026 (гаммер: «розумний пошук не має зламати основний пошук»): будь-яка помилка самих варіантів і
        // сортування дає звичайний пошук, як до розумного; помилка запиту гравця така сама, як була б без варіантів
        try {
            return offset > 0 ? more(key, query, offset, f) : first(key, kind, q, f);
        } catch (IOException | InterruptedException e) {
            throw e;
        } catch (RuntimeException e) {
            log.log(java.util.logging.Level.WARNING, "Smart search failed, plain search instead: " + q, e);
            return f.fetch(query, offset);
        }
    }

    /** Варіанти, які не встигли: без них, а не чекати (запит гравця вже прийшов). */
    private static final long VARIANT_WAIT = 2000, VOCAB_WAIT = 1500, FIX_WAIT = 2500;

    private static ModrinthBrowse.Page first(String key, ModrinthBrowse.Kind kind, String q, Fetcher f)
            throws IOException, InterruptedException {
        long t0 = System.nanoTime();

        // 1. спершу лише запит гравця, як звичайний пошук: варіанти не мають з'їдати ліміт запитів (наш cf.php
        // пускає 60 запитів на хвилину з однієї адреси), тож вони лише тоді, коли назва не збіглась
        boolean curse = key.startsWith("cf"); // place з «cf» це CurseForge через наш cf.php
        List<String> names = new ArrayList<String>();
        names.add(q);
        String split = camelSplit(q);
        if (split != null) names.add(split);
        String glued = glued(q);
        if (glued != null) names.add(glued);
        Future<Vocab> vocab = vocab(kind); // словник з Modrinth готується у фоні (раз за роботу лаунчера)
        ModrinthBrowse.Page base = f.fetch(q, 0);
        Map<String, ModrinthBrowse.Page> pages = new LinkedHashMap<String, ModrinthBrowse.Page>();
        pages.put(q, base);
        long until = System.currentTimeMillis() + VARIANT_WAIT;

        // назви збіглись з запитом лише описом: друга сторінка запиту гравця, бо назва могла бути на ній (лише Modrinth:
        // його ліміт 300 на хвилину)
        Future<ModrinthBrowse.Page> second = null;
        if (!curse && base.total > base.hits.size() && base.hits.size() >= ModrinthBrowse.PAGE && hasLoose(base.hits, names)) {
            second = EXTRA.submit(() -> f.fetch(q, base.hits.size()));
        }

        // 2. жодної назви, що збіглась: злите розбити, помилки виправити (CurseForge до 2 запитів, Modrinth до 4)
        if (!hasStrong(pages.values(), names)) {
            Vocab v = null;
            try {
                v = vocab.get(VOCAB_WAIT, TimeUnit.MILLISECONDS);
            } catch (Exception e) {
                log.info("Search vocabulary not ready: " + e);
            }
            List<String> fixes = new ArrayList<String>();
            for (String c : names) if (!c.equals(q)) fixes.add(c);
            for (String c : corrections(q, v, base.hits)) if (!fixes.contains(c) && !c.equals(q)) fixes.add(c);
            int cap = curse ? 2 : 4;
            if (fixes.size() > cap) fixes = new ArrayList<String>(fixes.subList(0, cap));
            Map<String, Future<ModrinthBrowse.Page>> more = fetchAll(fixes, f);
            long fixUntil = System.currentTimeMillis() + FIX_WAIT;
            for (String c : fixes) {
                pages.put(c, getQuiet(more.get(c), fixUntil));
                if (!names.contains(c)) names.add(c);
            }
        }
        ModrinthBrowse.Page next = second == null ? null : getQuiet(second, Math.max(until, System.currentTimeMillis() + 500));

        // 3. разом: з варіантів лише те, де збіглась назва; збіг в описі лише із запиту гравця
        List<ModrinthBrowse.Hit> all = new ArrayList<ModrinthBrowse.Hit>();
        Set<String> ids = new java.util.HashSet<String>();
        String source = null;
        for (Map.Entry<String, ModrinthBrowse.Page> e : pages.entrySet()) {
            ModrinthBrowse.Page p = e.getValue();
            if (p == null) continue;
            if (source == null && p.total > 0) source = e.getKey();
            boolean own = e.getKey().equals(source);
            for (ModrinthBrowse.Hit h : p.hits) {
                // усе з запиту гравця лишається (як у звичайному пошуку), з варіантів лише нове і зі збігом назви
                if (h.id == null) {
                    if (own) all.add(h);
                    continue;
                }
                if (ids.contains(h.id)) continue;
                if (!own && tier(h, names) == 0) continue;
                ids.add(h.id);
                all.add(h);
            }
            if (own && e.getKey().equals(q) && next != null) {
                for (ModrinthBrowse.Hit h : next.hits) if (h.id != null && ids.add(h.id)) all.add(h);
            }
        }
        List<ModrinthBrowse.Hit> sorted = rank(all, names);

        ModrinthBrowse.Page out = new ModrinthBrowse.Page();
        out.hits.addAll(sorted);
        ModrinthBrowse.Page src = source == null ? null : pages.get(source);
        int fromSource = 0;
        if (src != null) {
            for (ModrinthBrowse.Hit h : src.hits) if (ids.contains(h.id)) fromSource++;
            if (source.equals(q) && next != null) fromSource += next.hits.size();
        }
        out.total = src == null ? out.hits.size() : Math.max(out.hits.size(), src.total + (out.hits.size() - fromSource));
        Session s = new Session();
        s.query = source == null ? q : source;
        s.next = src == null ? 0 : src.hits.size() + (source.equals(q) && next != null ? next.hits.size() : 0);
        s.shown = out.hits.size();
        s.total = out.total;
        s.ids.addAll(ids);
        SESSIONS.put(key, s);
        if (names.size() > 1 || sorted != all) {
            log.info("Smart search \"" + q + "\" " + kind + ": " + names + " -> " + out.hits.size() + " of " + out.total
                    + " in " + (System.nanoTime() - t0) / 1000000 + " ms");
        }
        return out;
    }

    /** «Показати ще»: далі той самий запит, без уже показаного. */
    private static ModrinthBrowse.Page more(String key, String query, int offset, Fetcher f) throws IOException, InterruptedException {
        Session s = SESSIONS.get(key);
        if (s == null || s.shown != offset) return f.fetch(query, offset);
        ModrinthBrowse.Page out = new ModrinthBrowse.Page();
        synchronized (s) {
            for (int round = 0; round < 3 && out.hits.isEmpty(); round++) {
                ModrinthBrowse.Page p = f.fetch(s.query, s.next);
                if (p.hits.isEmpty()) break;
                s.next += p.hits.size();
                for (ModrinthBrowse.Hit h : p.hits) if (h.id != null && s.ids.add(h.id)) out.hits.add(h);
            }
            s.shown += out.hits.size();
            // кінець: лічильник не обіцяє більше, ніж є, і «Показати ще» ховається
            out.total = out.hits.isEmpty() ? s.shown : Math.max(s.total, s.shown);
            s.total = out.total;
        }
        return out;
    }

    private static Map<String, Future<ModrinthBrowse.Page>> fetchAll(List<String> queries, Fetcher f) {
        Map<String, Future<ModrinthBrowse.Page>> out = new LinkedHashMap<String, Future<ModrinthBrowse.Page>>();
        for (String q : queries) out.put(q, EXTRA.submit(() -> f.fetch(q, 0)));
        return out;
    }

    private static ModrinthBrowse.Page getQuiet(Future<ModrinthBrowse.Page> f, long until) {
        try {
            return f == null ? null : f.get(Math.max(1, until - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            if (f != null) f.cancel(true);
            log.info("Search variant failed: " + e);
            return null;
        }
    }

    private static boolean hasStrong(Collection<ModrinthBrowse.Page> pages, List<String> names) {
        for (ModrinthBrowse.Page p : pages) {
            if (p == null) continue;
            for (ModrinthBrowse.Hit h : p.hits) if (tier(h, names) >= 2) return true;
        }
        return false;
    }

    private static boolean hasLoose(List<ModrinthBrowse.Hit> hits, List<String> names) {
        for (ModrinthBrowse.Hit h : hits) if (tier(h, names) == 0) return true;
        return false;
    }

    /** Спершу збіг назви (3, 2, 1), під ним решта; усередині групи порядок самого пошуку. */
    static List<ModrinthBrowse.Hit> rank(List<ModrinthBrowse.Hit> hits, List<String> names) {
        Map<ModrinthBrowse.Hit, Integer> t = new HashMap<ModrinthBrowse.Hit, Integer>();
        boolean moved = false;
        int last = 3;
        for (ModrinthBrowse.Hit h : hits) {
            int x = tier(h, names);
            t.put(h, x);
            if (x > last) moved = true;
            last = x;
        }
        if (!moved) return hits;
        List<ModrinthBrowse.Hit> out = new ArrayList<ModrinthBrowse.Hit>(hits);
        out.sort((a, b) -> Integer.compare(t.get(b), t.get(a))); // сортування стабільне
        return out;
    }

    // ------------------------------------------------------------ збіг назви

    /** Найкращий збіг назви результату з будь-яким із запитів (див. {@link #tier(String, String, String)}). */
    public static int tier(ModrinthBrowse.Hit h, List<String> names) {
        int best = 0;
        for (String n : names) {
            best = Math.max(best, tier(h.title, h.slug, n));
            if (best == 3) break;
        }
        return best;
    }

    /**
     * 3: назва (чи slug, чи частина в дужках: «Just Enough Items (JEI)») точно запит без пробілів, знаків і регістру;
     * 2: назва починається з запиту, містить його (від 4 знаків) чи кожне слово запиту початок слова назви;
     * 1: схожа з помилкою: 1 літера на 4-6 знаків, 2 на довші (уся назва, частина назви чи кожне слово);
     * 0: назва не про це (знайдено описом, тобто ключовими словами).
     */
    public static int tier(String title, String slug, String query) {
        String nq = norm(query);
        if (nq.isEmpty()) return 0;
        String nt = norm(title), ns = norm(slug);
        List<String> parts = new ArrayList<String>();
        String bare = title == null ? "" : title;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[(\\[]([^)\\]]*)[)\\]]").matcher(bare);
        while (m.find()) parts.add(norm(m.group(1)));
        String nb = norm(bare.replaceAll("[(\\[][^)\\]]*[)\\]]", " "));
        if (nq.equals(nt) || nq.equals(ns) || nq.equals(nb)) return 3;
        // у дужках скорочення самої назви («Just Enough Items (JEI)», «[TaCZ] Timeless and Classics Zero»): точно вона;
        // інакше («(Sodium) Chloride», «[TACZ]Enchanted Arsenal») лише згадка, як слово назви
        if (parts.contains(nq)) {
            StringBuilder initials = new StringBuilder();
            for (String w : bare.replaceAll("[(\\[][^)\\]]*[)\\]]", " ").split("[^\\p{L}\\p{N}]+")) {
                if (!w.isEmpty()) initials.append(Character.toLowerCase(w.charAt(0)));
            }
            return initials.toString().equals(nq) ? 3 : 2;
        }

        List<String> qt = tokens(query);
        List<String> tt = tokens(title);
        tt.addAll(tokens(slug));
        if (nt.startsWith(nq) || ns.startsWith(nq) || nb.startsWith(nq) || nq.length() >= 4 && (nt.contains(nq) || ns.contains(nq))) {
            return 2;
        }
        if (!qt.isEmpty() && everyToken(qt, tt, false)) return 2;

        int allow = allowed(nq.length());
        if (allow > 0) {
            if (dist(nq, nt) <= allow || dist(nq, nb) <= allow || dist(nq, ns) <= allow) return 1;
            if (nq.length() >= 5 && (inside(nq, nt) <= allow || inside(nq, ns) <= allow)) return 1;
            for (String p : parts) if (dist(nq, p) <= allow) return 1;
        }
        if (!qt.isEmpty() && everyToken(qt, tt, true)) return 1;
        return 0;
    }

    /** Кожне слово запиту є (початком) якогось слова назви; з fuzzy ще і з помилкою. Хоч одне слово від 3 знаків. */
    private static boolean everyToken(List<String> qt, List<String> tt, boolean fuzzy) {
        boolean longOne = false;
        for (String a : qt) {
            if (a.length() >= 3) longOne = true;
            boolean ok = false;
            for (String b : tt) {
                if (a.length() <= 2 ? a.equals(b) : b.startsWith(a)) {
                    ok = true;
                    break;
                }
                if (!fuzzy || a.length() < 4) continue;
                int allow = allowed(a.length());
                if (dist(a, b) <= allow || b.length() > a.length() && dist(a, b.substring(0, a.length())) <= allow) {
                    ok = true;
                    break;
                }
            }
            if (!ok) return false;
        }
        return longOne;
    }

    /** Скільки помилок пробачати слову такої довжини. */
    static int allowed(int len) {
        return len < 4 ? 0 : len <= 6 ? 1 : 2;
    }

    /** Без регістру, пробілів і знаків. */
    static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "");
    }

    /** Слова: за пробілами і знаками, за великими літерами («IBEEditor» → ibe, editor) і між літерами та цифрами. */
    static List<String> tokens(String s) {
        List<String> out = new ArrayList<String>();
        if (s == null) return out;
        String t = s.replaceAll("(?<=\\p{Ll})(?=\\p{Lu})", " ")
                .replaceAll("(?<=\\p{Lu})(?=\\p{Lu}\\p{Ll})", " ")
                .replaceAll("(?<=\\p{L})(?=\\p{N})|(?<=\\p{N})(?=\\p{L})", " ");
        for (String w : t.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) if (!w.isEmpty()) out.add(w);
        return out;
    }

    /** «IBEEditor» → «IBE Editor», «JourneyMap» → «Journey Map»; null, якщо великих літер усередині слова немає. */
    static String camelSplit(String q) {
        String t = q.replaceAll("(?<=\\p{Ll})(?=\\p{Lu})", " ").replaceAll("(?<=\\p{Lu})(?=\\p{Lu}\\p{Ll})", " ");
        return t.equals(q) ? null : t;
    }

    /** «journey map» → «journeymap»; null для одного слова. */
    static String glued(String q) {
        String[] w = q.trim().split("[\\s_.-]+");
        if (w.length < 2 || w.length > 3) return null;
        String g = String.join("", w);
        return g.length() >= 4 ? g : null;
    }

    /** Відстань Дамерау-Левенштейна (заміна, вставка, пропуск, дві сусідні літери місцями). */
    static int dist(String a, String b) {
        int n = a.length(), m = b.length();
        if (Math.abs(n - m) > 3) return 99;
        int[][] d = new int[n + 1][m + 1];
        for (int i = 0; i <= n; i++) d[i][0] = i;
        for (int j = 0; j <= m; j++) d[0][j] = j;
        for (int i = 1; i <= n; i++) {
            for (int j = 1; j <= m; j++) {
                int c = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + c);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
                }
            }
        }
        return d[n][m];
    }

    /** Найменша кількість помилок, з якою {@code p} стоїть десь усередині {@code t} (алгоритм Селлерса). */
    static int inside(String p, String t) {
        int n = p.length(), m = t.length();
        if (n == 0) return 0;
        if (m == 0) return n;
        int[] prev = new int[m + 1], cur = new int[m + 1];
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            for (int j = 1; j <= m; j++) {
                int c = p.charAt(i - 1) == t.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + c);
            }
            int[] x = prev;
            prev = cur;
            cur = x;
        }
        int best = n;
        for (int j = 0; j <= m; j++) best = Math.min(best, prev[j]);
        return best;
    }

    // ------------------------------------------------------------ виправлення помилок

    /** Слова і назви популярних проєктів одного виду. */
    static final class Vocab {
        final Map<String, Integer> words = new HashMap<String, Integer>();
        /** {нормалізована назва без дужок, назва для запиту}. */
        final List<String[]> titles = new ArrayList<String[]>();

        void add(ModrinthBrowse.Hit h, boolean title) {
            for (String w : tokens(h.title)) words.merge(w, 3, Integer::sum);
            for (String w : tokens(h.slug)) words.merge(w, 2, Integer::sum);
            if (h.description != null) {
                for (String w : h.description.toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) {
                    if (w.length() >= 3) words.merge(w, 1, Integer::sum);
                }
            }
            if (title && h.title != null) {
                String bare = h.title.replaceAll("[(\\[][^)\\]]*[)\\]]", " ").replaceAll("\\s+", " ").trim();
                if (norm(bare).length() >= 4) titles.add(new String[]{norm(bare), bare});
            }
        }
    }

    private static final Map<ModrinthBrowse.Kind, Object[]> VOCABS = new java.util.concurrent.ConcurrentHashMap<ModrinthBrowse.Kind, Object[]>();
    private static final int VOCAB_SIZE = 500;
    /** 16.12.2026: скільки найпопулярніших проєктів CurseForge додати в словник (10 запитів по 20). */
    private static final int CF_VOCAB_SIZE = 200;

    /** Словник виду: раз за роботу лаунчера (невдача: знову через 5 хв), у фоні. */
    static Future<Vocab> vocab(ModrinthBrowse.Kind kind) {
        Object[] c = VOCABS.get(kind);
        if (c != null && (c[1] != null || System.currentTimeMillis() - (Long) c[0] < 5 * 60 * 1000L)) {
            @SuppressWarnings("unchecked") Future<Vocab> f = (Future<Vocab>) c[2];
            return f;
        }
        final java.util.concurrent.CompletableFuture<Vocab> f = new java.util.concurrent.CompletableFuture<Vocab>();
        VOCABS.put(kind, new Object[]{System.currentTimeMillis(), null, f});
        EXTRA.execute(() -> {
            try {
                f.complete(buildVocab(kind));
                VOCABS.put(kind, new Object[]{System.currentTimeMillis(), f.getNow(null), f});
            } catch (Throwable e) {
                log.info("Search vocabulary " + kind + " failed: " + e);
                f.completeExceptionally(e);
            }
        });
        return f;
    }

    private static Vocab buildVocab(ModrinthBrowse.Kind kind) throws Exception {
        {
            Vocab v = new Vocab();
            List<Future<JsonNode>> parts = new ArrayList<Future<JsonNode>>();
            for (int off = 0; off < VOCAB_SIZE; off += 100) {
                final String url = "https://api.modrinth.com/v2/search?limit=100&offset=" + off + "&index=downloads&facets="
                        + java.net.URLEncoder.encode("[[\"project_type:" + kind.projectType + "\"]]", "UTF-8");
                parts.add(EXTRA.submit(() -> ModrinthBrowse.getJson(url)));
            }
            Exception modrinthFailed = null;
            try {
                for (Future<JsonNode> p : parts) {
                    for (JsonNode n : p.get().path("hits")) {
                        ModrinthBrowse.Hit h = new ModrinthBrowse.Hit();
                        h.title = n.path("title").asText("");
                        h.slug = n.path("slug").asText("");
                        h.description = n.path("description").asText("");
                        v.add(h, true);
                    }
                }
            } catch (java.util.concurrent.ExecutionException e) {
                modrinthFailed = e; // Modrinth недоступний: словник з CurseForge нижче, а не жодного
            }
            int fromModrinth = v.titles.size();
            // 16.12.2026 (гаммер: «де щось шукається на модрінті, і якщо на модрінті не знайшлось, має шукатись на
            // курсфорджі»): і найпопулярніші проєкти CurseForge, щоб помилка в назві мода, якого немає на Modrinth, теж
            // виправлялась. По 20 за запит, один за одним (наш cf.php пускає 60 запитів на хвилину), раз за роботу
            // лаунчера; невдача CurseForge не ламає словник з Modrinth.
            com.skcraft.launcher.Launcher l = com.gummer.launcher.curseforge.CurseBrowse.shared();
            if (l != null) {
                try {
                    for (int off = 0; off < CF_VOCAB_SIZE; off += ModrinthBrowse.PAGE) {
                        List<ModrinthBrowse.Hit> hits = com.gummer.launcher.curseforge.CurseBrowse.search(l, kind, "", null, null, null,
                                com.gummer.launcher.curseforge.CurseBrowse.Sort.BEST, off).hits;
                        for (ModrinthBrowse.Hit h : hits) v.add(h, true);
                        if (hits.size() < ModrinthBrowse.PAGE) break;
                    }
                } catch (IOException e) {
                    log.info("Search vocabulary " + kind + ": CurseForge part failed: " + e.getMessage());
                }
            }
            if (v.titles.isEmpty() && modrinthFailed != null) throw modrinthFailed;
            log.info("Search vocabulary " + kind + ": " + v.words.size() + " words, " + v.titles.size() + " titles ("
                    + fromModrinth + " from Modrinth" + (modrinthFailed != null ? ", Modrinth failed" : "") + ")");
            return v;
        }
    }

    /** Для перевірок без мережі. */
    static void setVocab(ModrinthBrowse.Kind kind, Vocab v) {
        VOCABS.put(kind, new Object[]{System.currentTimeMillis(), v, java.util.concurrent.CompletableFuture.completedFuture(v)});
    }

    /**
     * Запити з виправленими помилками (до 3): найближча популярна назва цілком, злите слово на два відомі і кожне
     * слово до найближчого відомого, і те саме з початками невідомих слів (пошук знаходить слово за початком).
     */
    static List<String> corrections(String q, Vocab v, Collection<ModrinthBrowse.Hit> seen) {
        Vocab dict = new Vocab();
        if (v != null) {
            dict.words.putAll(v.words);
            dict.titles.addAll(v.titles);
        }
        if (seen != null) for (ModrinthBrowse.Hit h : seen) dict.add(h, true);
        Set<String> out = new LinkedHashSet<String>();
        String nq = norm(q);

        // ціла назва: «jorneymap» → «JourneyMap»
        int allow = allowed(nq.length());
        if (allow > 0) {
            String best = null;
            int bestD = allow + 1;
            for (String[] t : dict.titles) {
                if (t[0].equals(nq)) {
                    best = null;
                    break;
                }
                int d = dist(nq, t[0]);
                if (d < bestD) {
                    bestD = d;
                    best = t[1];
                }
            }
            if (best != null) out.add(best);
        }

        // по словах: злите розбити, помилку виправити
        List<String> words = new ArrayList<String>();
        for (String w : tokens(q)) words.addAll(segment(w, dict));
        List<String> fixed = new ArrayList<String>();
        for (String w : words) fixed.add(correctWord(w, dict));
        String joined = String.join(" ", fixed);
        if (!norm(joined).equals(nq) || fixed.size() != tokens(q).size()) out.add(joined);

        // невідомі слова початком: «editr» → «edi»
        List<String> starts = new ArrayList<String>();
        boolean cut = false;
        for (String w : fixed) {
            if (w.length() >= 5 && !dict.words.containsKey(w)) {
                starts.add(w.substring(0, Math.max(3, w.length() - 2)));
                cut = true;
            } else {
                starts.add(w);
            }
        }
        if (cut) out.add(String.join(" ", starts));
        out.remove(q);
        List<String> list = new ArrayList<String>(out);
        return list.size() > 3 ? list.subList(0, 3) : list;
    }

    /** Злите з двох слів, з яких хоч одне відоме (друге від 3 знаків): «ibeeditor» → ibe, editor. */
    static List<String> segment(String w, Vocab dict) {
        List<String> one = java.util.Collections.singletonList(w);
        if (w.length() < 6 || dict.words.containsKey(w)) return one;
        int best = 0;
        String[] pick = null;
        for (int i = 2; i <= w.length() - 3; i++) {
            String l = w.substring(0, i), r = w.substring(i);
            boolean kl = l.length() >= 3 && dict.words.containsKey(l), kr = dict.words.containsKey(r);
            if (!kl && !kr) continue;
            int score = (kl ? l.length() : 0) + (kr ? r.length() : 0) + (kl && kr ? 100 : 0);
            if (score > best) {
                best = score;
                pick = new String[]{l, r};
            }
        }
        return pick == null ? one : java.util.Arrays.asList(pick);
    }

    /** Найближче відоме слово (1 помилка на 4-6 літер, 2 на довші), з рівних найчастіше; відоме і коротке як є. */
    static String correctWord(String w, Vocab dict) {
        if (w.length() < 4 || dict.words.containsKey(w) || w.matches("\\d+")) return w;
        int allow = allowed(w.length());
        String best = w;
        int bestD = allow + 1, bestF = 0;
        for (Map.Entry<String, Integer> e : dict.words.entrySet()) {
            String c = e.getKey();
            if (c.length() < 3 || Math.abs(c.length() - w.length()) > allow) continue;
            int d = dist(w, c);
            if (d < bestD || d == bestD && e.getValue() > bestF) {
                bestD = d;
                bestF = e.getValue();
                best = c;
            }
        }
        return bestD <= allow ? best : w;
    }
}
