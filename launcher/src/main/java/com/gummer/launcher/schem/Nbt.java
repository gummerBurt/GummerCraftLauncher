/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.schem;

import com.google.common.io.ByteStreams;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * 22.12.2026: читання NBT схематик. Мапи, списки, {@link Number}, рядки, {@code byte[]}, {@code int[]}, {@code long[]}.
 * Файл чужий, тож розмір, глибина і довжини обмежені; пошкоджений дає {@link IOException}.
 */
final class Nbt {

    static final int MAX = 192 * 1024 * 1024;
    private static final int DEPTH = 64;

    private Nbt() {
    }

    /** Корінь файлу, стиснутого gzip чи ні. */
    static Map<String, Object> read(InputStream raw) throws IOException {
        byte[] all = bytes(raw);
        try {
            ByteBuffer n = ByteBuffer.wrap(all);
            if (n.get() != 10) throw new IOException("not NBT");
            string(n);
            return map(value(n, 10, 0));
        } catch (BufferUnderflowException | IllegalArgumentException | NegativeArraySizeException e) {
            throw new IOException("damaged schematic", e);
        }
    }

    /** Де в розпакованому файлі лежить ціле число {@code key} кореня (-1: його немає). */
    static int intAt(byte[] all, String key) throws IOException {
        try {
            ByteBuffer n = ByteBuffer.wrap(all);
            if (n.get() != 10) throw new IOException("not NBT");
            string(n);
            for (int t = n.get(); t != 0; t = n.get()) {
                String k = string(n);
                if (t == 3 && k.equals(key)) return n.position();
                value(n, t, 1);
            }
            return -1;
        } catch (BufferUnderflowException | IllegalArgumentException | NegativeArraySizeException e) {
            throw new IOException("damaged schematic", e);
        }
    }

    /** Розпакований вміст, не більший за {@link #MAX}. */
    static byte[] bytes(InputStream raw) throws IOException {
        BufferedInputStream in = new BufferedInputStream(raw);
        in.mark(4);
        int a = in.read(), b = in.read();
        in.reset();
        byte[] all;
        try {
            all = ByteStreams.toByteArray(ByteStreams.limit(a == 0x1f && b == 0x8b ? new GZIPInputStream(in) : in, MAX + 1L));
        } catch (java.util.zip.ZipException | java.io.EOFException e) {
            throw new IOException("damaged schematic", e);
        }
        if (all.length > MAX) throw new IOException("schematic is too big");
        return all;
    }

    private static String string(ByteBuffer b) {
        byte[] s = new byte[b.getShort() & 0xFFFF];
        b.get(s);
        return new String(s, StandardCharsets.UTF_8);
    }

    /** Довжина масиву, яка справді влазить у решту файлу. */
    private static int length(ByteBuffer b, int bytes) throws IOException {
        int n = b.getInt();
        if (n < 0 || (long) n * bytes > b.remaining()) throw new IOException("damaged schematic");
        return n;
    }

    private static Object value(ByteBuffer b, int type, int depth) throws IOException {
        if (depth > DEPTH) throw new IOException("schematic is nested too deep");
        switch (type) {
            case 1:
                return b.get();
            case 2:
                return b.getShort();
            case 3:
                return b.getInt();
            case 4:
                return b.getLong();
            case 5:
                return b.getFloat();
            case 6:
                return b.getDouble();
            case 7: {
                byte[] x = new byte[length(b, 1)];
                b.get(x);
                return x;
            }
            case 8:
                return string(b);
            case 9: {
                int t = b.get();
                int n = length(b, t == 0 ? 0 : 1);
                if (t == 0) return Collections.emptyList();
                List<Object> l = new ArrayList<Object>(Math.min(n, 1 << 16));
                for (int i = 0; i < n; i++) l.add(value(b, t, depth + 1));
                return l;
            }
            case 10: {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                for (int t = b.get(); t != 0; t = b.get()) {
                    String k = string(b);
                    m.put(k, value(b, t, depth + 1));
                }
                return m;
            }
            case 11: {
                int[] x = new int[length(b, 4)];
                b.asIntBuffer().get(x);
                b.position(b.position() + x.length * 4);
                return x;
            }
            case 12: {
                long[] x = new long[length(b, 8)];
                b.asLongBuffer().get(x);
                b.position(b.position() + x.length * 8);
                return x;
            }
            default:
                throw new IOException("damaged schematic");
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : Collections.<String, Object>emptyMap();
    }

    @SuppressWarnings("unchecked")
    static List<Object> list(Object o) {
        return o instanceof List ? (List<Object>) o : Collections.emptyList();
    }

    static int num(Object o, int back) {
        return o instanceof Number ? ((Number) o).intValue() : back;
    }

    static String str(Object o) {
        return o instanceof String ? ((String) o).trim() : "";
    }
}
