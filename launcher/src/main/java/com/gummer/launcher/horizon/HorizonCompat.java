/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.horizon;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.skcraft.launcher.util.HttpRequest;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 16.12.2026 (тікет #453, гаммер: «нам потрібне адекватне відслідкування модів раст та примітки, які моди працюватимуть
 * після оновлення расту, а які ні»): чи завантажить встановлена збірка Horizon мод, ще до запуску гри.
 *
 * <p><b>Чому це можна порахувати.</b> Мод з кодом це WebAssembly, і кожен виклик гри в ньому окремий імпорт з іменем
 * {@code ClientHost::modifiers#d153adabd43631d8}: назва і відбиток підпису. Гра приймає мод, лише якщо кожне таке ім'я
 * є в неї самої ({@code crates/horizon-mod-wasm/src/runtime.rs}). Моди без коду (блоки, предмети, структури) цього не
 * мають і від оновлень коду гри не залежать.</p>
 *
 * <p><b>Звідки список гри.</b> Окремого файлу Horizon не дає, тож імена читаються з {@code horizon-client}. Компілятор
 * ріже їх на шматки по 16 байтів (останній і є відбиток), тому виклик «є», коли є всі його шматки. Чого не видно: зміни
 * всередині типів, які гра звіряє вже під час запуску, тож {@link Works#YES} означає «перешкод не знайдено», а відмова з
 * журналу гри ({@link HorizonMods#refused}) завжди важить більше. Якщо не сходиться понад третину викликів, це радше ми
 * не вміємо прочитати цю збірку, і відповідь {@link Works#UNKNOWN}.</p>
 *
 * <p>Для мода з каталогу, якого ще немає на диску, запитами Range читається лише опис і початок {@code mod.wasm}
 * (~150 КБ замість 3 МБ), раз на версію: результат у {@code <база>/horizon/compat}.</p>
 */
public final class HorizonCompat {

    private static final Logger log = Logger.getLogger(HorizonCompat.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** Формат кешу: інше число, і старі файли рахуються заново. */
    private static final String FORMAT = "v1";
    private static final int WINDOW = 16;
    /** Менше викликів у програмі гри: це не та програма чи інший компілятор, відповіді немає. */
    private static final int MIN_CALLS = 300;
    /** Виклики, які гра має в списку, але модам забороняє ({@link Table#denies}). */
    private static final String[] DENIED = {"ClientHost::clipboard_text#", "ClientHost::set_clipboard_text#"};
    private static final byte[] DENIES = "which wasm mods may no longer use".getBytes(StandardCharsets.US_ASCII);

    public enum Works {
        /** Перешкод не знайдено. */
        YES,
        /**
         * Гра завантажить, але автор пише в описі, що потрібен ще мод, а в файлі цього не оголосив: {@link Verdict#need}
         * з каталогу (Vast Ores) або null, коли це нативний мод (Voltz), яких наш лаунчер не встановлює.
         */
        PART,
        /** Гра відмовиться вантажити: мод зібрано під іншу Horizon. Решті гри не заважає. */
        NO,
        /** Бракує іншого мода ({@link Verdict#need}), якого лаунчер не встановлює: з таким модом гра не запускається зовсім. */
        NEEDS,
        UNKNOWN
    }

    public static final class Verdict {
        public final Works works;
        /** {@link Works#NEEDS}, {@link Works#PART}: назва мода, якого бракує. */
        public final String need;

        Verdict(Works works, String need) {
            this.works = works;
            this.need = need;
        }
    }

    private static final Verdict YES = new Verdict(Works.YES, null), NO = new Verdict(Works.NO, null),
            UNKNOWN = new Verdict(Works.UNKNOWN, null);
    /** Речення опису, яке починається з «потрібен»: «Needs the Voltz native mod», «**Needs Vast Ores**», «Necesita el mod nativo». */
    private static final java.util.regex.Pattern WANTS = java.util.regex.Pattern.compile("(?i)^[\\s*_>-]*(needs|requires|necesita|requiere)\\b(.*)");
    private static final java.util.regex.Pattern A_MOD = java.util.regex.Pattern.compile("(?i)\\bmod\\b");

    /** Що мод вимагає від гри. */
    static final class Needs {
        boolean wasm;
        final Set<String> deps = new LinkedHashSet<String>();
        final List<String> calls = new ArrayList<String>();
    }

    private HorizonCompat() {
    }

    // ------------------------------------------------------------------ відповідь

    /** Мод, встановлений з нашого вікна. Без мережі, крім найпершого читання нової збірки Horizon лише диск. */
    public static Verdict installed(File baseDir, File game, String id, JsonNode rec) {
        try {
            File file = new File(new File(game, HorizonMods.Kind.MOD.folder), rec.path("file").asText(""));
            Needs n = needs(baseDir, rec.path("sha256").asText(""), () -> ofFile(file));
            for (String dep : n.deps) {
                if (!HorizonMods.present(game, dep)) return new Verdict(Works.NEEDS, title(baseDir, dep));
            }
            return judge(table(baseDir), n);
        } catch (IOException | RuntimeException e) {
            log.log(Level.INFO, "Horizon compat: " + id + " not checked", e);
            return UNKNOWN;
        }
    }

    /** Найновіша версія проєкту з каталогу під цю гру. Перший раз для версії потрібна мережа. */
    public static Verdict catalog(File baseDir, File game, HorizonMods.Catalog c, HorizonMods.Project p, String mc) {
        HorizonMods.Version v = p.newest(mc);
        if (p.kind != HorizonMods.Kind.MOD || v == null) return UNKNOWN;
        try {
            Needs n = needs(baseDir, v.sha256, () -> ofUrl(v.url, v.size));
            for (String dep : n.deps) {
                if (HorizonMods.present(game, dep)) continue;
                HorizonMods.Project need = c.find(dep);
                if (need == null || need.kind != HorizonMods.Kind.MOD || need.newest(mc) == null) return new Verdict(Works.NEEDS, c.title(dep));
            }
            return described(judge(table(baseDir), n), p, c, game);
        } catch (IOException | RuntimeException e) {
            log.log(Level.INFO, "Horizon compat: " + p.id + " not checked (" + e + ")");
            return UNKNOWN;
        }
    }

    /** {@link Works#YES} з уточненням з опису мода в каталозі ({@link Works#PART}). */
    public static Verdict described(Verdict v, HorizonMods.Project p, HorizonMods.Catalog c, File game) {
        if (v.works != Works.YES) return v;
        Map<String, String> content = new LinkedHashMap<String, String>();
        for (HorizonMods.Project x : c.projects) if (x.kind == HorizonMods.Kind.MOD && !x.id.equals(p.id)) content.put(x.id, x.name);
        String also = alsoNeeds(p.summary + "\n" + p.description, content, c.nativeNames.values(), id -> HorizonMods.present(game, id));
        return also == null ? v : new Verdict(Works.PART, also.isEmpty() ? null : also);
    }

    /**
     * Чого ще, за словами автора, бракує моду: назви модів каталогу через кому, «» коли це нативний мод, null коли нічого.
     * Речення «the server needs the mod too» чи «an idol needs fuel» не про це, тому лише ті, що з цього слова починаються.
     */
    static String alsoNeeds(String text, Map<String, String> content, java.util.Collection<String> natives, java.util.function.Predicate<String> present) {
        Set<String> out = new LinkedHashSet<String>();
        for (String s : text.split("[.\\r\\n]+")) {
            java.util.regex.Matcher m = WANTS.matcher(s);
            if (!m.matches()) continue;
            String rest = m.group(2);
            boolean known = false;
            for (Map.Entry<String, String> e : content.entrySet()) {
                if (!mentions(rest, e.getValue())) continue;
                known = true;
                if (!present.test(e.getKey())) out.add(e.getValue());
            }
            for (String n : natives) if (mentions(rest, n)) return "";
            if (!known && A_MOD.matcher(rest).find()) return "";
        }
        return out.isEmpty() ? null : String.join(", ", out);
    }

    private static boolean mentions(String text, String name) {
        return name != null && name.length() > 3
                && java.util.regex.Pattern.compile("(?i)(?<!\\w)" + java.util.regex.Pattern.quote(name) + "(?!\\w)").matcher(text).find();
    }

    private static String title(File baseDir, String id) {
        try {
            return HorizonMods.catalog(baseDir, false).title(id);
        } catch (IOException e) {
            return id;
        }
    }

    static Verdict judge(Table t, Needs n) {
        if (!n.wasm) return YES;
        if (t == null) return UNKNOWN;
        int named = 0, gone = 0;
        for (String call : n.calls) {
            if (call.indexOf('#') < 0) continue;
            named++;
            if (t.denies) for (String d : DENIED) if (call.startsWith(d)) return NO;
            if (!t.has(call)) gone++;
        }
        // зібраний до 19.11.2026, коли виклики ще йшли за номерами, а не за іменами
        if (named == 0) return NO;
        if (gone == 0) return YES;
        return gone * 3 > named ? UNKNOWN : NO;
    }

    /** Встановлені моди, з якими щось не так: id -> відповідь (лише {@link Works#NO} і {@link Works#NEEDS}, увімкнені). */
    public static Map<String, Verdict> problems(File baseDir, File game) {
        Map<String, JsonNode> installed = HorizonMods.installed(game);
        Map<String, String> refused = HorizonMods.refused(game, installed);
        Map<String, Verdict> out = new LinkedHashMap<String, Verdict>();
        ObjectNode seen = seen(game);
        String build = build(baseDir);
        boolean changed = false;
        for (Map.Entry<String, JsonNode> e : installed.entrySet()) {
            if (HorizonMods.Kind.of(e.getValue().path("kind").asText("")) != HorizonMods.Kind.MOD || !HorizonMods.enabled(game, e.getKey())) continue;
            Verdict v = installed(baseDir, game, e.getKey(), e.getValue());
            if (v.works == Works.YES && refused.containsKey(e.getKey()) && build != null && build.equals(seen.path("build").asText(""))) v = NO;
            if (v.works == Works.NO || v.works == Works.NEEDS) out.put(e.getKey(), v);
            String sha = e.getValue().path("sha256").asText("");
            if (v.works == Works.YES && !sha.equals(seen.path("worked").path(e.getKey()).asText(""))) {
                seen.with("worked").put(e.getKey(), sha);
                changed = true;
            }
        }
        if (changed) save(game, seen);
        return out;
    }

    // ------------------------------------------------------------------ після оновлення Horizon

    /** {@code .gummer/horizon-compat.json}: який файл мода працював ({@code worked}), збірка останньої гри ({@code build}). */
    private static File seenFile(File game) {
        return new File(new File(game, ".gummer"), "horizon-compat.json");
    }

    private static ObjectNode seen(File game) {
        File f = seenFile(game);
        try {
            if (f.isFile()) {
                JsonNode n = MAPPER.readTree(f);
                if (n instanceof ObjectNode) return (ObjectNode) n;
            }
        } catch (IOException e) {
            log.log(Level.INFO, "Horizon compat: " + f + " is unreadable", e);
        }
        return MAPPER.createObjectNode();
    }

    private static void save(File game, ObjectNode n) {
        File f = seenFile(game);
        try {
            f.getParentFile().mkdirs();
            MAPPER.writeValue(f, n);
        } catch (IOException e) {
            log.log(Level.INFO, "Horizon compat: could not write " + f, e);
        }
    }

    /** Чи працював саме цей файл мода з попередньою збіркою Horizon. */
    public static boolean workedBefore(File game, String id, JsonNode rec) {
        String sha = rec.path("sha256").asText("");
        return !sha.isEmpty() && sha.equals(seen(game).path("worked").path(id).asText(""));
    }

    /**
     * Після гри: назви модів, які не працюють з цією збіркою Horizon (раз на збірку, інакше порожньо). Збірка
     * оновлюється сама під час запуску, і без цього гравець просто бачив би, що модів у грі немає.
     */
    public static synchronized List<String> afterGame(File baseDir, File game) {
        List<String> out = new ArrayList<String>();
        String build = build(baseDir);
        Map<String, JsonNode> installed = HorizonMods.installed(game);
        if (build == null || installed.isEmpty() || build.equals(seen(game).path("build").asText(""))) return out;
        for (Map.Entry<String, Verdict> e : problems(baseDir, game).entrySet()) {
            JsonNode rec = installed.get(e.getKey());
            if (e.getValue().works == Works.NO && rec != null) out.add(rec.path("name").asText(e.getKey()));
        }
        ObjectNode n = seen(game);
        n.put("build", build);
        save(game, n);
        return out;
    }

    // ------------------------------------------------------------------ що вимагає мод

    private interface Read {
        Needs get() throws IOException;
    }

    private static File dir(File baseDir) {
        return new File(new File(baseDir, "horizon"), "compat");
    }

    private static Needs needs(File baseDir, String sha, Read read) throws IOException {
        File f = sha.matches("[0-9a-f]{64}") ? new File(dir(baseDir), "mod-" + sha.substring(0, 32) + ".gz") : null;
        if (f != null && f.isFile()) {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(f.toPath())), StandardCharsets.UTF_8))) {
                if (FORMAT.equals(r.readLine())) {
                    Needs n = new Needs();
                    n.wasm = "wasm".equals(r.readLine());
                    String line;
                    while ((line = r.readLine()) != null) {
                        if (line.startsWith("dep ")) n.deps.add(line.substring(4));
                        else n.calls.add(line);
                    }
                    return n;
                }
            } catch (IOException e) {
                log.log(Level.INFO, "Horizon compat: " + f + " is unreadable, reading the mod again", e);
            }
        }
        Needs n = read.get();
        if (f != null) {
            f.getParentFile().mkdirs();
            File tmp = File.createTempFile("mod-", ".part", f.getParentFile());
            try (BufferedWriter w = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(tmp.toPath())), StandardCharsets.UTF_8))) {
                w.write(FORMAT + "\n" + (n.wasm ? "wasm" : "content") + "\n");
                for (String d : n.deps) w.write("dep " + d + "\n");
                for (String c : n.calls) w.write(c + "\n");
            }
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        return n;
    }

    static Needs ofFile(File hmod) throws IOException {
        Needs n = new Needs();
        n.deps.addAll(HorizonMods.required(HorizonMods.manifest(hmod)));
        try (ZipFile z = new ZipFile(hmod)) {
            ZipEntry e = z.getEntry("mod.wasm");
            if (e == null) return n;
            n.wasm = true;
            try (InputStream in = z.getInputStream(e)) {
                calls(in, n.calls);
            }
        }
        return n;
    }

    /** Те саме з адреси файлу, без завантаження всього: кінець архіву (список файлів), опис і початок {@code mod.wasm}. */
    static Needs ofUrl(String url, long size) throws IOException {
        int tailLen = (int) Math.min(size, 64 * 1024);
        byte[] tail = range(url, size - tailLen, size - 1);
        int end = -1;
        for (int i = tail.length - 22; i >= 0 && end < 0; i--) if (int32(tail, i) == 0x06054b50) end = i;
        if (end < 0) throw new IOException(url + " is not a zip");
        long cdSize = int32(tail, end + 12) & 0xffffffffL, cdAt = int32(tail, end + 16) & 0xffffffffL;
        if (cdAt + cdSize > size || cdSize > 8L << 20) throw new IOException(url + ": bad zip directory");
        long from = size - tailLen;
        byte[] cd = cdAt >= from ? Arrays.copyOfRange(tail, (int) (cdAt - from), (int) (cdAt - from + cdSize)) : range(url, cdAt, cdAt + cdSize - 1);
        Needs n = new Needs();
        for (int i = 0; i + 46 <= cd.length && int32(cd, i) == 0x02014b50; ) {
            int method = int16(cd, i + 10), nameLen = int16(cd, i + 28);
            long packed = int32(cd, i + 20) & 0xffffffffL, at = int32(cd, i + 42) & 0xffffffffL;
            String name = new String(cd, i + 46, nameLen, StandardCharsets.UTF_8);
            i += 46 + nameLen + int16(cd, i + 30) + int16(cd, i + 32);
            boolean wasm = "mod.wasm".equals(name);
            if (!wasm && !"horizon-mod.toml".equals(name)) continue;
            Remote raw = new Remote(url, at, size);
            byte[] head = new byte[30];
            new DataInputStream(raw).readFully(head);
            for (int skip = int16(head, 26) + int16(head, 28); skip > 0; skip--) if (raw.read() < 0) throw new EOFException(url);
            raw.limit(packed);
            InputStream in = method == 8 ? new InflaterInputStream(raw, new Inflater(true), 8192) : raw;
            if (wasm) {
                n.wasm = true;
                calls(in, n.calls);
            } else {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                for (int b; (b = in.read()) >= 0 && out.size() < 1 << 20; ) out.write(b);
                n.deps.addAll(HorizonMods.required(new String(out.toByteArray(), StandardCharsets.UTF_8)));
            }
        }
        return n;
    }

    /** Файл з мережі шматками: читається лише те, що справді попросили. */
    private static final class Remote extends InputStream {
        private final String url;
        private final long size;
        private long at, left = Long.MAX_VALUE;
        private byte[] buf = new byte[0];
        private int pos;
        private int step = 32 * 1024;

        Remote(String url, long at, long size) {
            this.url = url;
            this.at = at;
            this.size = size;
        }

        void limit(long bytes) {
            left = bytes;
        }

        @Override
        public int read() throws IOException {
            if (left <= 0) return -1;
            if (pos == buf.length) {
                if (at >= size) return -1;
                buf = range(url, at, Math.min(size, at + step) - 1);
                at += buf.length;
                pos = 0;
                step = Math.min(step * 2, 512 * 1024);
            }
            left--;
            return buf[pos++] & 0xff;
        }
    }

    private static byte[] range(String url, long from, long to) throws IOException {
        HttpRequest r = HttpRequest.get(new URL(url)).header("Range", "bytes=" + from + "-" + to);
        try {
            byte[] b = r.execute().expectResponseCode(206).returnContent().asBytes();
            if (b.length != to - from + 1) throw new IOException(url + ": " + b.length + " bytes instead of " + (to - from + 1));
            return b;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        } finally {
            r.close();
        }
    }

    private static int int16(byte[] b, int i) {
        return b[i] & 0xff | (b[i + 1] & 0xff) << 8;
    }

    private static int int32(byte[] b, int i) {
        return int16(b, i) | int16(b, i + 2) << 16;
    }

    /** Імена з секції імпортів WebAssembly, модуль {@code horizon}. Далі цієї секції не читає. */
    static void calls(InputStream raw, List<String> out) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(raw, 8192));
        if (in.readInt() != 0x0061736d) throw new IOException("mod.wasm is not a WebAssembly file");
        in.readInt();
        while (true) {
            int id = in.read();
            if (id < 0) return;
            long len = uleb(in);
            if (id != 2) {
                // секції йдуть за порядком номерів (0 власні, будь-де): після 2 імпортів уже не буде
                if (id > 2) return;
                for (; len > 0; len--) in.readByte();
                continue;
            }
            for (long count = uleb(in); count > 0; count--) {
                String module = name(in), name = name(in);
                int kind = in.readUnsignedByte();
                if (kind == 0) {
                    uleb(in);
                } else if (kind == 1 || kind == 2) {
                    if (kind == 1) in.readByte();
                    int flags = in.readUnsignedByte();
                    uleb(in);
                    if ((flags & 1) != 0) uleb(in);
                } else if (kind == 3) {
                    in.readShort();
                } else if (kind == 4) {
                    in.readByte();
                    uleb(in);
                } else {
                    throw new IOException("mod.wasm: import of kind " + kind);
                }
                if ("horizon".equals(module)) out.add(name);
            }
            return;
        }
    }

    private static String name(DataInputStream in) throws IOException {
        long len = uleb(in);
        if (len > 4096) throw new IOException("mod.wasm: a name of " + len + " bytes");
        byte[] b = new byte[(int) len];
        in.readFully(b);
        return new String(b, StandardCharsets.UTF_8);
    }

    private static long uleb(DataInputStream in) throws IOException {
        long r = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            int b = in.readUnsignedByte();
            r |= (long) (b & 0x7f) << shift;
            if (b < 0x80) return r;
        }
        throw new IOException("mod.wasm: bad number");
    }

    // ------------------------------------------------------------------ що має гра

    /** Шматки по 16 байтів усіх рядків програми гри, схожих на імена викликів (відсортовані відбитки шматків). */
    static final class Table {
        long[] windows;
        int calls;
        /** Гра забороняє модам буфер обміну (з 13.12.2026). */
        boolean denies;

        boolean has(String call) {
            byte[] b = call.getBytes(StandardCharsets.UTF_8);
            if (b.length < WINDOW) return false;
            for (int i = 0; i + WINDOW <= b.length; i += WINDOW) if (Arrays.binarySearch(windows, mix(b, i)) < 0) return false;
            return Arrays.binarySearch(windows, mix(b, b.length - WINDOW)) >= 0;
        }
    }

    private static volatile Table table;
    private static volatile String tableOf;

    /** Номер встановленої збірки Horizon (перші 16 знаків sha256 архіву) або null. */
    static String build(File baseDir) {
        Horizon.Build b = Horizon.installedIn(new File(baseDir, "horizon"));
        return b == null ? null : b.sha256.substring(0, 16);
    }

    /** Назва встановленої збірки для тексту («nightly-2026-12-13») або «?». */
    public static String version(File baseDir) {
        Horizon.Build b = Horizon.installedIn(new File(baseDir, "horizon"));
        return b == null ? "?" : b.version;
    }

    /** Список викликів встановленої збірки: з пам'яті, з диска або з програми гри (раз на збірку, 1-2 с). Не з EDT. */
    private static synchronized Table table(File baseDir) throws IOException {
        Horizon.Build b = Horizon.installedIn(new File(baseDir, "horizon"));
        if (b == null) return null;
        String id = b.sha256.substring(0, 16);
        if (id.equals(tableOf)) return table;
        File f = new File(dir(baseDir), "game-" + id + ".bin");
        Table t = read(f);
        if (t == null) {
            long t0 = System.nanoTime();
            try (InputStream in = Files.newInputStream(b.exe("horizon-client").toPath())) {
                t = scan(in);
            }
            log.info("Horizon compat: " + b.version + " has " + t.calls + " calls, " + t.windows.length + " pieces, clipboard "
                    + (t.denies ? "refused" : "allowed") + ", " + (System.nanoTime() - t0) / 1000000 + " ms");
            write(f, t);
            clean(dir(baseDir), f);
        }
        if (t.calls < MIN_CALLS) t = null;
        table = t;
        tableOf = id;
        return t;
    }

    /** Списки попередніх збірок більше не потрібні. */
    private static void clean(File dir, File keep) {
        File[] old = dir.listFiles((d, n) -> n.startsWith("game-") && n.endsWith(".bin"));
        if (old != null) for (File f : old) if (!f.equals(keep) && !f.delete()) log.fine("Horizon compat: could not remove " + f);
    }

    private static Table read(File f) {
        if (!f.isFile()) return null;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(f.toPath()), 1 << 16))) {
            if (!FORMAT.equals(in.readUTF())) return null;
            Table t = new Table();
            t.calls = in.readInt();
            t.denies = in.readBoolean();
            t.windows = new long[in.readInt()];
            for (int i = 0; i < t.windows.length; i++) t.windows[i] = in.readLong();
            return t;
        } catch (IOException | RuntimeException e) {
            log.log(Level.INFO, "Horizon compat: " + f + " is unreadable, reading the game again", e);
            return null;
        }
    }

    private static void write(File f, Table t) throws IOException {
        f.getParentFile().mkdirs();
        File tmp = new File(f.getPath() + ".part");
        try (DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(tmp.toPath()), 1 << 16))) {
            out.writeUTF(FORMAT);
            out.writeInt(t.calls);
            out.writeBoolean(t.denies);
            out.writeInt(t.windows.length);
            for (long w : t.windows) out.writeLong(w);
        }
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    static Table scan(InputStream in) throws IOException {
        Table t = new Table();
        long[] win = new long[1 << 16];
        int count = 0;
        byte[] buf = new byte[1 << 20];
        byte[] run = new byte[1 << 16];
        int len = 0, match = 0;
        for (int n; (n = in.read(buf)) > 0; ) {
            for (int i = 0; i < n; i++) {
                byte b = buf[i];
                // у тексті заборони перша літера «w» трапляється ще раз лише на початку слів, тож простого відкату досить
                match = b == DENIES[match] ? match + 1 : b == DENIES[0] ? 1 : 0;
                if (match == DENIES.length) {
                    t.denies = true;
                    match = 0;
                }
                boolean text = NAME[b & 0xff];
                if (text) run[len++] = b;
                if (text && len < run.length) continue;
                if (len >= WINDOW && named(run, len)) {
                    if (win.length < count + len) win = Arrays.copyOf(win, Math.max(win.length * 2, count + len));
                    for (int k = 0; k + WINDOW <= len; k++) win[count++] = mix(run, k);
                    for (int k = 0; k + WINDOW < len; k++) if (run[k] == '#' && hex(run, k + 1, len) >= WINDOW) t.calls++;
                }
                if (text) {
                    // дуже довгий рядок: хвіст лишається, щоб не загубити шматок на межі
                    System.arraycopy(run, len - WINDOW + 1, run, 0, WINDOW - 1);
                    len = WINDOW - 1;
                } else {
                    len = 0;
                }
            }
        }
        Arrays.sort(win, 0, count);
        int uniq = 0;
        for (int i = 0; i < count; i++) if (i == 0 || win[i] != win[i - 1]) win[uniq++] = win[i];
        t.windows = Arrays.copyOf(win, uniq);
        return t;
    }

    /** Рядок має назву виклику чи відбиток: «::», «#» або 16 шістнадцяткових цифр поспіль. */
    private static boolean named(byte[] b, int len) {
        for (int i = 0; i < len; i++) {
            if (b[i] == '#' || b[i] == ':' && i + 1 < len && b[i + 1] == ':') return true;
        }
        for (int i = 0; i + WINDOW <= len; ) {
            int h = hex(b, i, len);
            if (h >= WINDOW) return true;
            i += h + 1;
        }
        return false;
    }

    private static int hex(byte[] b, int from, int len) {
        int i = from;
        while (i < len && (b[i] >= '0' && b[i] <= '9' || b[i] >= 'a' && b[i] <= 'f')) i++;
        return i - from;
    }

    /** Знаки, з яких складаються імена викликів («held-ItemCapabilityProvider<dyn ResourceHandler<FluidResource>, ()>::provide#37d6...»). */
    private static final boolean[] NAME = new boolean[256];

    static {
        for (char c = '0'; c <= '9'; c++) NAME[c] = true;
        for (char c = 'a'; c <= 'z'; c++) NAME[c] = true;
        for (char c = 'A'; c <= 'Z'; c++) NAME[c] = true;
        for (char c : "_:#-<>(), &[];'".toCharArray()) NAME[c] = true;
    }

    private static long mix(byte[] b, int at) {
        long x = 0, y = 0;
        for (int i = 0; i < 8; i++) {
            x = x << 8 | b[at + i] & 0xff;
            y = y << 8 | b[at + 8 + i] & 0xff;
        }
        long h = x * 0x9E3779B97F4A7C15L ^ Long.rotateLeft(y * 0xC2B2AE3D27D4EB4FL, 31);
        return h ^ h >>> 29;
    }

    /** Для перевірок: список викликів з готового тексту. */
    static Table of(String text) throws IOException {
        return scan(new ByteArrayInputStream((text + "\0").getBytes(StandardCharsets.UTF_8)));
    }
}
