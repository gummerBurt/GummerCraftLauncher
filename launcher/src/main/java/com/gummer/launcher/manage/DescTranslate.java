package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.util.Json;
import com.skcraft.launcher.util.HttpRequest;

import javax.swing.SwingUtilities;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * 14.12.2026 (гаммер: описи модів українською «через наш сервер», «ніякого "спершу оригінал потім переклад"»): короткі
 * описи модів в українському лаунчері. Лаунчер надсилає нашому серверу ({@code translateUrl}) текст опису і назву мода,
 * сервер перекладає кожен опис один раз на всіх і кешує. Тут другий кеш, на диску, тож знайоме видно одразу.
 *
 * <p>Немає відповіді, ключа чи вичерпано ліміт: {@code null}, гравець бачить оригінал, і якийсь час лаунчер не питає
 * знову ({@link #pausedUntil}), щоб кожна картка не чекала даремно.
 *
 * <p>25.12.2026 (гаммер: «Для тих в кого лаунчер укр - все укр, в кого англ - все англ»): обидві мови, а крім описів ще чат,
 * обговорення, публікації ({@link #TALK}, {@link #POST}) і приватні ({@link #PRIVATE}, лише коли гравець натиснув
 * «Перекласти»; на диск не пишуться). Довгий текст іде абзацами: {@link #cachedAll}, {@link #requestAll}.
 */
public final class DescTranslate {

    private static final Logger log = Logger.getLogger(DescTranslate.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();
    /** Довший текст сервер не бере (500), а в картці однаково видно лише початок. */
    private static final int MAX_TEXT = 480;
    private static final int BATCH = 40;
    /** 25.12.2026: було 4000, тепер тут ще й чат та обговорення. */
    private static final int KEEP = 8000;
    /** Вид тексту: від нього залежать ліміти сервера. */
    public static final String DESC = "desc", TALK = "chat", POST = "post", PRIVATE = "pm";
    /** Абзац довший за це не перекладається (межі сервера). */
    private static final int MAX_TALK = 1000, MAX_POST = 3000;
    /** Скільки не питати знову текст, якого сервер не переклав (ліміт); за цей час його може перекласти Бодя. */
    private static final long MISS_MS = 10 * 60_000L;
    private static final Pattern LETTERS = Pattern.compile("\\p{L}{2}");
    private static final Pattern UKRAINIAN = Pattern.compile("[іїєґІЇЄҐ]");
    private static final Pattern CYRILLIC = Pattern.compile("\\p{IsCyrillic}{2}");
    private static final Pattern RUSSIAN = Pattern.compile("[ыэъёЫЭЪЁ]");
    /** Російські слова без жодної особливої літери: коротке «привет как дела» інакше не відрізнити від українського. */
    private static final Pattern RUSSIAN_WORD = Pattern.compile("(?iu)(?<!\\p{L})(?:что|как|или|если|где|кто|когда|почему|нет|да|привет|спасибо|пожалуйста"
            + "|надо|нужно|очень|только|сейчас|можно|сделать|сделай|помогите|меня|тебя|почти|хочу|есть|был|была|было|будет|добавьте|игра|играть"
            + "|скачать|сервер не|уже|еще|тоже|вообще|кстати|конечно|хорошо|лучше|больше|потом|теперь)(?!\\p{L})");
    /** Посилання, @ніки, наліпки і картки: не слова. */
    private static final Pattern NOT_WORDS = Pattern.compile("https?://\\S+|@[\\p{L}\\p{N}_.\\-]+|:[a-z0-9_]{2,32}:|\\[gc\\w+:[^\\]]+\\]");
    private static final Pattern WORD = Pattern.compile("\\p{L}{2,}");
    /** Ознака англійського речення: переліку назв модів і вигуку «gg wp» тут немає. */
    private static final Pattern ENGLISH_WORD = Pattern.compile("(?i)(?<!\\p{L})(?:the|is|are|am|was|were|you|your|my|me|we|they|he|she|it|this|that|there|here|to|of|for|with|from"
            + "|and|or|but|not|can|can't|don't|do|does|did|how|what|why|when|where|who|have|has|want|need|please|anyone|i'm|it's)(?!\\p{L})");
    private static final Pattern NOT_ASCII = Pattern.compile("[^\\p{ASCII}]");
    /** Налаштування «Перекладати загальний чат» ({@code LauncherPrefs}), увімкнено за замовчуванням. */
    public static final String CHAT_ON = "chat.translate";
    /** Текст гравця -> мова лаунчера його автора. */
    private static final Map<String, String> AUTHORS = new LinkedHashMap<String, String>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > 5000;
        }
    };

    private static volatile String url;
    private static volatile File file;
    /** Мова лаунчера: українська чи англійська. */
    private static volatile boolean toUkrainian = true;
    /**
     * Сервер відповів {@code why} (зайнятий, DeepL не відповів чи щойно вичерпав місяць). До цього часу лаунчер питає
     * лише вже перекладене ({@code "new": false}). 14.12.2026: раніше пауза вимикала переклад зовсім, і після першого ж
     * «limit» навіть описи, які сервер давно знає, 10 хвилин ішли оригіналом (до перезапуску лаунчера). Дешеві відмови
     * (денний ліміт, ключа немає) сервер тепер дає в полі {@code later}, на них лаунчер не зупиняється.
     */
    private static volatile long pausedUntil;
    /** Сервер недоступний (мережа, збій): до цього часу не питати зовсім, щоб картки не чекали даремно. */
    private static volatile long offlineUntil;

    private static final Map<String, String> CACHE = new LinkedHashMap<String, String>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > KEEP;
        }
    };

    /** Приватне перекладене: лише в пам'яті. */
    private static final Map<String, String> SECRET = new LinkedHashMap<String, String>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > 500;
        }
    };
    /** Чого сервер не переклав і коли це було. */
    private static final Map<String, Long> MISS = new java.util.concurrent.ConcurrentHashMap<String, Long>();

    private static final class Ask {
        final String kind;
        final String text;
        final String name;
        final Consumer<String> done;
        /** На яку мову просили: гравець міг перемкнути лаунчер, доки запит чекав. */
        final boolean ukrainian = toUkrainian;

        Ask(String kind, String text, String name, Consumer<String> done) {
            this.kind = kind;
            this.text = text;
            this.name = name;
            this.done = done;
        }
    }

    private static final List<Ask> QUEUE = new ArrayList<Ask>();
    private static final ScheduledExecutorService POOL = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Mod description translation");
        t.setDaemon(true);
        return t;
    });

    private DescTranslate() {
    }

    /**
     * На старті лаунчера і щоразу, коли гравець перемкнув мову (25.12.2026, гаммер: «шоб переклад спрацював треба було
     * перезавантажувати лаунчер»: мову читали лише на старті). {@code ukrainian}: на яку мову перекладати; кеш у кожної
     * свій, тож перекладене старою мовою зберігається у свій файл і з пам'яті йде.
     */
    public static void use(String address, File cacheFile, boolean ukrainian) {
        String test = System.getProperty("gummer.translate.url"); // для проб
        String u = test != null ? test : address;
        url = u != null && !u.trim().isEmpty() ? u.trim() : null;
        synchronized (CACHE) {
            if (ukrainian != toUkrainian) {
                final File old = file;
                final List<List<String>> left = saving && old != null ? pairs() : null;
                if (left != null) POOL.execute(() -> write(old, left));
                CACHE.clear();
                MISS.clear();
                synchronized (SECRET) {
                    SECRET.clear();
                }
            }
            toUkrainian = ukrainian;
            file = cacheFile;
        }
        synchronized (PARTS) {
            PARTS.clear();
        }
        if (url == null) return;
        POOL.execute(DescTranslate::load);
    }

    /** Мова, на яку перекладається зараз: українська чи англійська. */
    public static boolean ukrainian() {
        return toUkrainian;
    }

    /** Текст, який піде на переклад: один абзац, не довший за {@link #MAX_TEXT}. */
    private static String clean(String s) {
        if (s == null) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        if (t.length() <= MAX_TEXT) return t;
        int cut = t.lastIndexOf(' ', MAX_TEXT);
        return t.substring(0, cut > MAX_TEXT / 2 ? cut : MAX_TEXT).trim();
    }

    private static String key(String text, String name) {
        return (name == null ? "" : name.trim()) + "\n" + text;
    }

    /** Готовий переклад з кешу лаунчера або null. */
    public static String cached(String text, String name) {
        if (url == null) return null;
        synchronized (CACHE) {
            return CACHE.get(key(clean(text), name));
        }
    }

    /** Чи є сенс чекати на переклад: опис не мовою лаунчера, сервер недавно був досяжний. */
    public static boolean wanted(String text) {
        return url != null && text != null && System.currentTimeMillis() >= offlineUntil
                && (toUkrainian ? LETTERS.matcher(text).find() && !UKRAINIAN.matcher(text).find() : CYRILLIC.matcher(text).find());
    }

    /**
     * 25.12.2026 (гаммер: «Якщо в гравця укр версія лаунчера і він пише англ - не перекладати. Якщо англ версія і він пише
     * англ - перекладати»): хто написав ці слова. {@code lang}: {@code uk}, {@code en} або порожньо (старий лаунчер,
     * Discord). Однакові слова двох людей: діє останній виклик, тож чат кличе це перед показом кожного рядка.
     */
    public static void wrote(String lang, String... texts) {
        synchronized (AUTHORS) {
            for (String t : texts) {
                if (t == null || t.isEmpty()) continue;
                if (lang == null || lang.isEmpty()) AUTHORS.remove(t);
                else AUTHORS.put(t, lang);
            }
        }
    }

    /**
     * Чи написано абзац розмови іншою мовою, ніж лаунчер. Кирилиця без жодної ознаки російської вважається українською, а
     * одне латинське слово («gg», назва мода) не перекладається. Латиницю українця не чіпаємо, людини з англійським
     * лаунчером перекладаємо, а коли мова автора невідома, лише те, що справді схоже на речення.
     */
    static boolean foreign(String line, boolean ukrainian, String author) {
        String t = NOT_WORDS.matcher(line).replaceAll(" ");
        boolean cyrillic = CYRILLIC.matcher(t).find();
        if (!ukrainian) return cyrillic;
        if (UKRAINIAN.matcher(t).find()) return false;
        if (cyrillic) return RUSSIAN.matcher(t).find() || RUSSIAN_WORD.matcher(t).find();
        if ("uk".equals(author)) return false;
        java.util.regex.Matcher m = WORD.matcher(t);
        int words = 0;
        while (words < 4 && m.find()) words++;
        return "en".equals(author) ? words >= 2 : words == 4 && (ENGLISH_WORD.matcher(t).find() || NOT_ASCII.matcher(t).find());
    }

    /** Розібрані тексти: чат питає про ті самі повідомлення на кожне оновлення. */
    private static final Map<String, List<String>> PARTS = new LinkedHashMap<String, List<String>>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<String>> eldest) {
            return size() > 1500;
        }
    };

    private static List<String> parts(String text, String kind) {
        if (url == null || text == null || TALK.equals(kind) && !com.gummer.launcher.prefs.LauncherPrefs.getBoolean(CHAT_ON, true)) return Collections.emptyList();
        String author = "en"; // приватне перекладається лише на прохання гравця: він уже бачить, що це чужа мова
        if (!PRIVATE.equals(kind)) synchronized (AUTHORS) {
            author = AUTHORS.get(text);
        }
        String k = (POST.equals(kind) ? "p" : "t") + (author == null ? "" : author) + ":" + text;
        synchronized (PARTS) {
            List<String> l = PARTS.get(k);
            if (l == null) PARTS.put(k, l = split(text, kind, author));
            return l;
        }
    }

    /** Абзаци тексту, які варто перекласти (зведені до одного рядка, як їх зберігає сервер). */
    private static List<String> split(String text, String kind, String author) {
        List<String> l = new ArrayList<String>();
        for (String line : text.split("\n")) {
            String t = line.replaceAll("\\s+", " ").trim();
            if (!t.isEmpty() && t.length() <= (POST.equals(kind) ? MAX_POST : MAX_TALK) && foreign(t, toUkrainian, author) && !l.contains(t)) l.add(t);
        }
        return l;
    }

    private static String known(String part) {
        String k = key(part, "");
        synchronized (CACHE) {
            String s = CACHE.get(k);
            if (s != null) return s;
        }
        synchronized (SECRET) {
            return SECRET.get(k);
        }
    }

    /** Текст з уже перекладеними абзацами, або null, якщо жоден не перекладений чи переклад нічого не змінив. */
    public static String cachedAll(String text, String kind) {
        List<String> need = parts(text, kind);
        if (need.isEmpty()) return null;
        boolean any = false;
        StringBuilder b = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            String t = line.replaceAll("\\s+", " ").trim(), done = need.contains(t) ? known(t) : null;
            if (done != null && !done.equalsIgnoreCase(t)) any = true;
            if (b.length() > 0) b.append((char) 10);
            b.append(done != null ? done : line);
        }
        return any ? b.toString() : null;
    }

    /** Чи є в тексті неперекладене, про яке ще варто спитати сервер. */
    public static boolean missing(String text, String kind) {
        if (System.currentTimeMillis() < offlineUntil) return false;
        for (String p : parts(text, kind)) if (known(p) == null && !missed(p)) return true;
        return false;
    }

    /** Чи текст узагалі не мовою лаунчера (для «Перекласти» в меню). */
    public static boolean can(String text, String kind) {
        return !parts(text, kind).isEmpty();
    }

    private static boolean missed(String part) {
        Long at = MISS.get(part);
        if (at == null) return false;
        if (System.currentTimeMillis() - at < MISS_MS) return true;
        MISS.remove(part);
        return false;
    }

    /** Перекласти все, чого ще немає, у текстах; {@code done} у потоці інтерфейсу один раз, хай там що відповів сервер. */
    public static void requestAll(java.util.Collection<String> texts, String kind, Runnable done) {
        java.util.Set<String> need = new java.util.LinkedHashSet<String>();
        for (String t : texts) for (String p : parts(t, kind)) if (known(p) == null && !missed(p)) need.add(p);
        if (need.isEmpty()) {
            SwingUtilities.invokeLater(done);
            return;
        }
        final int[] left = {need.size()};
        for (String p : need) request(kind, p, "", s -> {
            if (--left[0] == 0) done.run();
        });
    }

    /** Перекласти; {@code done} у потоці інтерфейсу, null: перекладу немає. Запити сусідніх карток ідуть разом. */
    public static void request(String text, String name, Consumer<String> done) {
        request(DESC, clean(text), name, done);
    }

    private static void request(String kind, String text, String name, Consumer<String> done) {
        synchronized (QUEUE) {
            QUEUE.add(new Ask(kind, text, name == null ? "" : name.trim(), done));
            if (QUEUE.size() > 1) return; // відправку вже заплановано
        }
        POOL.schedule(DescTranslate::send, 80, TimeUnit.MILLISECONDS);
    }

    private static void send() {
        while (true) {
            List<Ask> part;
            synchronized (QUEUE) {
                if (QUEUE.isEmpty()) return;
                part = new ArrayList<Ask>();
                int chars = 0;
                for (Ask a : QUEUE) { // один запит: один вид і не більше, ніж сервер прочитає
                    if (part.size() == BATCH || !part.isEmpty() && (!a.kind.equals(part.get(0).kind) || a.ukrainian != part.get(0).ukrainian || chars + a.text.length() > 12_000)) break;
                    part.add(a);
                    chars += a.text.length();
                }
            }
            final String[] got = new String[part.size()];
            try {
                ask(part, got);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException | RuntimeException e) {
                offlineUntil = System.currentTimeMillis() + 5 * 60_000L;
                log.info("Mod descriptions stay in the original language for 300 s: " + e);
            }
            final List<Ask> answered = part;
            SwingUtilities.invokeLater(() -> {
                for (int i = 0; i < got.length; i++) answered.get(i).done.accept(got[i]);
            });
            synchronized (QUEUE) {
                QUEUE.subList(0, part.size()).clear();
                if (QUEUE.isEmpty()) return; // наступний request сам запланує відправку
            }
        }
    }

    private static void ask(List<Ask> part, String[] got) throws IOException, InterruptedException {
        final boolean ukrainian = part.get(0).ukrainian;
        if (ukrainian != toUkrainian) return; // мову вже перемкнули, вікно з цим текстом закрито
        List<Integer> need = new ArrayList<Integer>();
        List<Map<String, String>> items = new ArrayList<Map<String, String>>();
        for (int i = 0; i < part.size(); i++) {
            Ask a = part.get(i);
            synchronized (CACHE) {
                got[i] = CACHE.get(key(a.text, a.name));
            }
            if (got[i] != null) continue;
            Map<String, String> m = new LinkedHashMap<String, String>();
            m.put("t", a.text);
            m.put("n", a.name);
            items.add(m);
            need.add(i);
        }
        if (items.isEmpty() || System.currentTimeMillis() < offlineUntil) return;
        boolean paused = System.currentTimeMillis() < pausedUntil;
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        String kind = part.get(0).kind;
        body.put("lang", ukrainian ? "uk" : "en");
        if (!DESC.equals(kind)) body.put("kind", kind);
        body.put("items", items);
        if (paused) body.put("new", false); // лише те, що сервер уже переклав, без DeepL
        JsonNode r = MAPPER.readTree(HttpRequest.post(new URL(url)).bodyJson(body).execute()
                .expectResponseCode(200).returnContent().asString("UTF-8"));
        if (ukrainian != toUkrainian) return;
        boolean added = false;
        for (int n = 0; n < need.size(); n++) {
            String s = r.path("tr").path(n).asText(null);
            int i = need.get(n);
            if (r.path("tr").path(n).isNull() || s == null || s.trim().isEmpty()) {
                if (!DESC.equals(kind)) MISS.put(part.get(i).text, System.currentTimeMillis());
                continue;
            }
            got[i] = s.trim();
            String k = key(part.get(i).text, part.get(i).name);
            synchronized (CACHE) {
                if (ukrainian != toUkrainian) return; // перемкнули саме зараз: чужа мова в кеш не потрапить
                if (PRIVATE.equals(kind)) {
                    synchronized (SECRET) {
                        SECRET.put(k, got[i]);
                    }
                    continue;
                }
                CACHE.put(k, got[i]);
            }
            added = true;
        }
        String why = r.path("why").asText("");
        if (!why.isEmpty() && !paused) pause("busy".equals(why) ? 15_000L : 10 * 60_000L, why);
        // 25.12.2026: увесь файл (до 2 МБ) переписувався на кожну сторінку каталогу; тепер раз на кілька секунд
        if (added && !saving) {
            saving = true;
            POOL.schedule(DescTranslate::save, 5, TimeUnit.SECONDS);
        }
    }

    private static volatile boolean saving;

    private static void pause(long ms, String why) {
        pausedUntil = System.currentTimeMillis() + ms;
        log.info("Only already translated mod descriptions for " + ms / 1000 + " s: " + why);
    }

    private static void load() {
        File f = file;
        if (f == null || !f.isFile()) return;
        try {
            JsonNode n = MAPPER.readTree(f);
            synchronized (CACHE) {
                if (f != file) return; // мову перемкнули, доки файл читався
                for (JsonNode e : n) {
                    if (e.size() == 2) CACHE.putIfAbsent(e.path(0).asText(), e.path(1).asText());
                }
            }
        } catch (IOException | RuntimeException e) {
            log.info("Saved mod descriptions are unreadable, starting anew: " + e);
        }
    }

    private static void save() {
        File f;
        List<List<String>> out;
        synchronized (CACHE) {
            saving = false;
            f = file;
            out = pairs();
        }
        if (f != null) write(f, out);
    }

    /** Увесь кеш для файла; кликати під замком {@link #CACHE}. */
    private static List<List<String>> pairs() {
        List<List<String>> out = new ArrayList<List<String>>();
        for (Map.Entry<String, String> e : CACHE.entrySet()) {
            List<String> pair = new ArrayList<String>(2);
            Collections.addAll(pair, e.getKey(), e.getValue());
            out.add(pair);
        }
        return out;
    }

    private static void write(File f, List<List<String>> out) {
        try {
            f.getParentFile().mkdirs();
            File tmp = new File(f.getPath() + ".tmp");
            MAPPER.writeValue(tmp, out);
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.info("Could not save mod descriptions: " + e);
        }
    }
}
