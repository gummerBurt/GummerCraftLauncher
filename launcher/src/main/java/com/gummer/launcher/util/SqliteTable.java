/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import java.io.Closeable;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 28.12.2026 (гаммер: «чудово, а інші лаунчери?»). Modrinth App тримає опис збірок лише в базі SQLite. Заради кількох
 * таблиць бібліотека на 13 МБ не потрібна: тут лише читання рядків звичайної таблиці за форматом
 * <a href="https://www.sqlite.org/fileformat2.html">sqlite.org/fileformat2</a>, разом з журналом {@code -wal} (Modrinth App
 * може бути відкрита, і останні зміни ще там). Базу не змінює і не блокує. Усе незрозуміле це IOException.
 */
public final class SqliteTable implements Closeable {
    /** Захист від зіпсованої бази: стільки сторінок і рядків однієї таблиці з запасом вистачає на тисячі збірок. */
    private static final int MAX_PAGES = 20000, MAX_ROWS = 100000, MAX_PAYLOAD = 16 << 20;

    private final RandomAccessFile db;
    private RandomAccessFile wal;
    private final Map<Integer, Long> walPages = new HashMap<Integer, Long>();
    private int pageSize, usable;

    public SqliteTable(File file) throws IOException {
        db = new RandomAccessFile(file, "r");
        boolean ok = false;
        try {
            byte[] h = new byte[100];
            db.readFully(h);
            if (!new String(h, 0, 15, StandardCharsets.US_ASCII).equals("SQLite format 3")) throw new IOException("Not a SQLite database: " + file);
            int size = u16(h, 16);
            pageSize = size == 1 ? 65536 : size;
            usable = pageSize - (h[20] & 255);
            if (pageSize < 512 || Integer.bitCount(pageSize) != 1 || usable < 480) throw new IOException("Bad page size in " + file);
            readWal(new File(file.getPath() + "-wal"));
            if (ByteBuffer.wrap(page(1)).getInt(56) > 1) throw new IOException("Not UTF-8: " + file);
            ok = true;
        } finally {
            if (!ok) close();
        }
    }

    @Override
    public void close() throws IOException {
        try {
            if (wal != null) wal.close();
        } finally {
            db.close();
        }
    }

    /** Рядки таблиці: назва колонки (малими) і Long, Double, String, byte[] або null. Немає таблиці: null. */
    public List<Map<String, Object>> rows(String table) throws IOException {
        try {
            for (Object[] r : read(1)) {
                if (r.length < 5 || !"table".equals(r[0]) || !table.equalsIgnoreCase(String.valueOf(r[1]))) continue;
                List<String> cols = columns(String.valueOf(r[4]));
                List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
                for (Object[] v : read(((Number) r[3]).intValue())) {
                    Map<String, Object> m = new LinkedHashMap<String, Object>();
                    for (int i = 0; i < cols.size(); i++) m.put(cols.get(i), i < v.length ? v[i] : null); // колонку додали після запису рядка
                    out.add(m);
                }
                return out;
            }
            return null;
        } catch (RuntimeException e) {
            throw new IOException("Broken database", e);
        }
    }

    /** Назви колонок з CREATE TABLE (SQLite дописує туди і колонки з ALTER TABLE). */
    static List<String> columns(String sql) {
        String s = sql.replaceAll("--[^\n]*", " ").replaceAll("(?s)/[*].*?[*]/", " ");
        List<String> out = new ArrayList<String>();
        int depth = 0, from = -1;
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '\'' || c == '"' || c == '`') {
                quote = c;
            } else if (c == '(') {
                if (depth++ == 0) from = i + 1;
            } else if (depth == 1 && (c == ',' || c == ')')) {
                String def = s.substring(from, i).trim(), low = def.toLowerCase(Locale.ROOT);
                from = i + 1;
                // правила таблиці, а не колонки: PRIMARY KEY (...), UNIQUE (...), FOREIGN KEY ..., CHECK (...), CONSTRAINT ...
                boolean rule = low.matches("(?s)(primary\\s+key\\b|unique\\s*[(]|foreign\\s+key\\b|check\\s*[(]|constraint\\s).*");
                if (!def.isEmpty() && !rule) out.add(low.split("[\\s(]", 2)[0].replaceAll("[\"`\\[\\]]", ""));
                if (c == ')') break;
            } else if (c == ')') {
                depth--;
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ сторінки

    private List<Object[]> read(int root) throws IOException {
        List<Object[]> out = new ArrayList<Object[]>();
        walk(root, out, new HashSet<Integer>(), 0);
        return out;
    }

    private void walk(int no, List<Object[]> out, Set<Integer> seen, int depth) throws IOException {
        if (depth > 40 || !seen.add(no) || seen.size() > MAX_PAGES) throw new IOException("Broken tree at page " + no);
        byte[] p = page(no);
        int h = no == 1 ? 100 : 0, type = p[h], cells = u16(p, h + 3);
        if (type != 5 && type != 13) throw new IOException("Not a table page " + no + ": " + type);
        int ptr = h + (type == 5 ? 12 : 8);
        for (int i = 0; i < cells; i++) {
            int at = u16(p, ptr + i * 2);
            if (type == 5) {
                walk(ByteBuffer.wrap(p).getInt(at), out, seen, depth + 1);
            } else {
                if (out.size() >= MAX_ROWS) throw new IOException("Too many rows");
                out.add(record(payload(p, at)));
            }
        }
        if (type == 5) walk(ByteBuffer.wrap(p).getInt(h + 8), out, seen, depth + 1);
    }

    private byte[] payload(byte[] p, int at) throws IOException {
        int[] pos = {at};
        long size = varint(p, pos);
        varint(p, pos); // rowid
        if (size < 0 || size > MAX_PAYLOAD) throw new IOException("Record of " + size + " bytes");
        int max = usable - 35, local = (int) size;
        if (size > max) {
            int min = (usable - 12) * 32 / 255 - 23, k = min + (int) ((size - min) % (usable - 4));
            local = k <= max ? k : min;
        }
        byte[] out = new byte[(int) size];
        System.arraycopy(p, pos[0], out, 0, local);
        int next = local < size ? ByteBuffer.wrap(p).getInt(pos[0] + local) : 0;
        for (int done = local; done < size; ) {
            byte[] o = page(next);
            int n = Math.min(usable - 4, (int) size - done);
            System.arraycopy(o, 4, out, done, n);
            done += n;
            next = ByteBuffer.wrap(o).getInt(0);
        }
        return out;
    }

    private static final int[] SIZES = {0, 1, 2, 3, 4, 6, 8, 8, 0, 0, 0, 0};

    private static Object[] record(byte[] r) throws IOException {
        int[] h = {0};
        int head = (int) varint(r, h), body = head;
        List<Object> out = new ArrayList<Object>();
        while (h[0] < head) {
            long t = varint(r, h);
            int n = t >= 12 ? (int) ((t - 12) / 2) : SIZES[(int) t];
            if (n < 0 || body + n > r.length) throw new IOException("Broken record");
            if (t >= 12) {
                if (t % 2 == 1) out.add(new String(r, body, n, StandardCharsets.UTF_8));
                else out.add(java.util.Arrays.copyOfRange(r, body, body + n));
            } else if (t == 0) {
                out.add(null);
            } else {
                long v = t == 9 ? 1 : n == 0 ? 0 : r[body];
                for (int i = 1; i < n; i++) v = v << 8 | r[body + i] & 255;
                if (t == 7) out.add(Double.longBitsToDouble(v));
                else out.add(v);
            }
            body += n;
        }
        return out.toArray();
    }

    private byte[] page(int no) throws IOException {
        if (no < 1) throw new IOException("Page " + no);
        byte[] b = new byte[pageSize];
        Long w = walPages.get(no);
        RandomAccessFile f = w != null ? wal : db;
        f.seek(w != null ? w : (no - 1L) * pageSize);
        try {
            f.readFully(b);
        } catch (EOFException e) {
            throw new IOException("Page " + no + " is past the end", e);
        }
        return b;
    }

    /** Сторінки з журналу до останнього завершеного запису: сіль і контрольна сума кожного кадру мають збігатись. */
    private void readWal(File f) throws IOException {
        if (f.length() < 32) return;
        wal = new RandomAccessFile(f, "r");
        byte[] h = new byte[32];
        wal.readFully(h);
        ByteBuffer hb = ByteBuffer.wrap(h);
        int magic = hb.getInt(0);
        if ((magic & ~1) != 0x377f0682 || hb.getInt(8) != pageSize) return;
        ByteOrder order = (magic & 1) == 1 ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;
        int[] sum = sum(h, 24, order, new int[]{0, 0});
        if (sum[0] != hb.getInt(24) || sum[1] != hb.getInt(28)) return;
        Map<Integer, Long> open = new HashMap<Integer, Long>();
        byte[] fr = new byte[24], data = new byte[pageSize];
        for (long at = 32; at + 24 + pageSize <= f.length(); at += 24 + pageSize) {
            wal.seek(at);
            wal.readFully(fr);
            wal.readFully(data);
            ByteBuffer b = ByteBuffer.wrap(fr);
            if (b.getInt(8) != hb.getInt(16) || b.getInt(12) != hb.getInt(20)) break;
            sum = sum(data, pageSize, order, sum(fr, 8, order, sum));
            if (sum[0] != b.getInt(16) || sum[1] != b.getInt(20)) break;
            open.put(b.getInt(0), at + 24);
            if (b.getInt(4) != 0) {
                walPages.putAll(open);
                open.clear();
            }
        }
    }

    private static int[] sum(byte[] b, int len, ByteOrder order, int[] from) {
        ByteBuffer x = ByteBuffer.wrap(b).order(order);
        int s0 = from[0], s1 = from[1];
        for (int i = 0; i < len; i += 8) {
            s0 += x.getInt(i) + s1;
            s1 += x.getInt(i + 4) + s0;
        }
        return new int[]{s0, s1};
    }

    private static int u16(byte[] b, int at) {
        return (b[at] & 255) << 8 | b[at + 1] & 255;
    }

    private static long varint(byte[] b, int[] pos) {
        long v = 0;
        for (int i = 0; i < 9; i++) {
            int x = b[pos[0]++];
            if (i == 8) return v << 8 | x & 255;
            v = v << 7 | x & 127;
            if (x >= 0) return v;
        }
        return v;
    }
}
