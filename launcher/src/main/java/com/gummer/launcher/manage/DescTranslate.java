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
 */
public final class DescTranslate {

    private static final Logger log = Logger.getLogger(DescTranslate.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();
    /** Довший текст сервер не бере (500), а в картці однаково видно лише початок. */
    private static final int MAX_TEXT = 480;
    private static final int BATCH = 40;
    private static final int KEEP = 4000;
    private static final Pattern LETTERS = Pattern.compile("\\p{L}{2}");
    private static final Pattern UKRAINIAN = Pattern.compile("[іїєґІЇЄҐ]");

    private static volatile String url;
    private static volatile File file;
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

    private static final class Ask {
        final String text;
        final String name;
        final Consumer<String> done;

        Ask(String text, String name, Consumer<String> done) {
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

    /** На старті лаунчера. {@code ukrainian} false: переклад вимкнено, мережі немає зовсім. */
    public static void use(String address, File cacheFile, boolean ukrainian) {
        String test = System.getProperty("gummer.translate.url"); // для проб
        String u = test != null ? test : address;
        url = ukrainian && u != null && !u.trim().isEmpty() ? u.trim() : null;
        file = cacheFile;
        if (url == null) return;
        POOL.execute(DescTranslate::load);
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

    /** Чи є сенс чекати на переклад: українська мова лаунчера, опис не український, сервер недавно був досяжний. */
    public static boolean wanted(String text) {
        return url != null && text != null && System.currentTimeMillis() >= offlineUntil
                && LETTERS.matcher(text).find() && !UKRAINIAN.matcher(text).find();
    }

    /** Перекласти; {@code done} у потоці інтерфейсу, null: перекладу немає. Запити сусідніх карток ідуть разом. */
    public static void request(String text, String name, Consumer<String> done) {
        synchronized (QUEUE) {
            QUEUE.add(new Ask(clean(text), name == null ? "" : name.trim(), done));
            if (QUEUE.size() > 1) return; // відправку вже заплановано
        }
        POOL.schedule(DescTranslate::send, 80, TimeUnit.MILLISECONDS);
    }

    private static void send() {
        while (true) {
            List<Ask> part;
            synchronized (QUEUE) {
                if (QUEUE.isEmpty()) return;
                part = new ArrayList<Ask>(QUEUE.subList(0, Math.min(BATCH, QUEUE.size())));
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
        body.put("lang", "uk");
        body.put("items", items);
        if (paused) body.put("new", false); // лише те, що сервер уже переклав, без DeepL
        JsonNode r = MAPPER.readTree(HttpRequest.post(new URL(url)).bodyJson(body).execute()
                .expectResponseCode(200).returnContent().asString("UTF-8"));
        boolean added = false;
        for (int n = 0; n < need.size(); n++) {
            String s = r.path("tr").path(n).asText(null);
            if (r.path("tr").path(n).isNull() || s == null || s.trim().isEmpty()) continue;
            int i = need.get(n);
            got[i] = s.trim();
            synchronized (CACHE) {
                CACHE.put(key(part.get(i).text, part.get(i).name), got[i]);
            }
            added = true;
        }
        String why = r.path("why").asText("");
        if (!why.isEmpty() && !paused) pause("busy".equals(why) ? 15_000L : 10 * 60_000L, why);
        if (added) save();
    }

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
                for (JsonNode e : n) {
                    if (e.size() == 2) CACHE.putIfAbsent(e.path(0).asText(), e.path(1).asText());
                }
            }
        } catch (IOException | RuntimeException e) {
            log.info("Saved mod descriptions are unreadable, starting anew: " + e);
        }
    }

    private static void save() {
        File f = file;
        if (f == null) return;
        List<List<String>> out = new ArrayList<List<String>>();
        synchronized (CACHE) {
            for (Map.Entry<String, String> e : CACHE.entrySet()) {
                List<String> pair = new ArrayList<String>(2);
                Collections.addAll(pair, e.getKey(), e.getValue());
                out.add(pair);
            }
        }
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
