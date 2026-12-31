/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.lanagent;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Найпростіший редактор class-файлу без сторонніх бібліотек (ASM не читає class-файли новіших Java, ніж знає, а
 * Minecraft 26.x уже на Java 25). Уміє рівно те, що треба агенту:
 * <ul>
 * <li>прочитати пул констант і методи;</li>
 * <li>знайти методи, у коді яких є {@code ldc} певного рядка (точний розбір інструкцій);</li>
 * <li>перейменувати метод і додати на його місце обгортку з тим самим ім'ям і сигнатурою. Обгортка без переходів, тож
 *     StackMapTable їй не потрібна, а код решти методів не змінюється взагалі.</li>
 * </ul>
 */
final class ClassEdit {

    static final int ACC_PRIVATE = 0x0002, ACC_STATIC = 0x0008, ACC_SYNCHRONIZED = 0x0020, ACC_BRIDGE = 0x0040,
            ACC_VARARGS = 0x0080, ACC_NATIVE = 0x0100, ACC_INTERFACE = 0x0200, ACC_ABSTRACT = 0x0400, ACC_SYNTHETIC = 0x1000;

    /** Запис пулу констант: тег і сирі байти без тегу (null для другого слота long/double). */
    static final class Cp {
        final int tag;
        final byte[] body;

        Cp(int tag, byte[] body) {
            this.tag = tag;
            this.body = body;
        }
    }

    static final class Attr {
        int name;
        byte[] data;

        Attr(int name, byte[] data) {
            this.name = name;
            this.data = data;
        }
    }

    static final class Method {
        int access, name, desc;
        List<Attr> attrs = new ArrayList<Attr>();
    }

    private final byte[] head = new byte[8];
    final List<Cp> cp = new ArrayList<Cp>();
    int access, thisClass;
    private byte[] middle; // super, interfaces, fields
    final List<Method> methods = new ArrayList<Method>();
    private byte[] tail; // атрибути класу

    ClassEdit(byte[] b) {
        Reader r = new Reader(b);
        System.arraycopy(b, 0, head, 0, 8);
        r.pos = 8;
        int n = r.u2();
        cp.add(null);
        for (int i = 1; i < n; i++) {
            int tag = r.u1();
            int start = r.pos;
            switch (tag) {
                case 1: r.pos += 2 + r.u2At(r.pos); break;
                case 3: case 4: r.pos += 4; break;
                case 5: case 6: r.pos += 8; break;
                case 7: case 8: case 16: case 19: case 20: r.pos += 2; break;
                case 9: case 10: case 11: case 12: case 17: case 18: r.pos += 4; break;
                case 15: r.pos += 3; break;
                default: throw new IllegalStateException("cp tag " + tag);
            }
            cp.add(new Cp(tag, java.util.Arrays.copyOfRange(b, start, r.pos)));
            if (tag == 5 || tag == 6) {
                cp.add(null);
                i++;
            }
        }
        access = r.u2();
        thisClass = r.u2();
        int midStart = r.pos;
        r.pos += 2; // super
        int ni = r.u2();
        r.pos += 2 * ni; // interfaces
        int fc = r.u2();
        for (int i = 0; i < fc; i++) {
            r.pos += 6;
            skipAttrs(r);
        }
        middle = java.util.Arrays.copyOfRange(b, midStart, r.pos);
        int mc = r.u2();
        for (int i = 0; i < mc; i++) {
            Method m = new Method();
            m.access = r.u2();
            m.name = r.u2();
            m.desc = r.u2();
            int ac = r.u2();
            for (int k = 0; k < ac; k++) {
                int an = r.u2();
                int len = r.u4();
                m.attrs.add(new Attr(an, java.util.Arrays.copyOfRange(b, r.pos, r.pos + len)));
                r.pos += len;
            }
            methods.add(m);
        }
        tail = java.util.Arrays.copyOfRange(b, r.pos, b.length);
    }

    private static void skipAttrs(Reader r) {
        int ac = r.u2();
        for (int k = 0; k < ac; k++) {
            r.pos += 2;
            int len = r.u4();
            r.pos += len;
        }
    }

    // ------------------------------------------------------------------ пул констант

    String utf(int i) {
        Cp c = cp.get(i);
        if (c == null || c.tag != 1) return null;
        int len = ((c.body[0] & 0xff) << 8) | (c.body[1] & 0xff);
        return Mutf8.decode(c.body, 2, len);
    }

    String className() {
        return utf(u2(cp.get(thisClass).body, 0));
    }

    /** Індекси записів CONSTANT_String, текст яких містить {@code part}. */
    List<Integer> stringsContaining(String part) {
        List<Integer> out = new ArrayList<Integer>();
        for (int i = 1; i < cp.size(); i++) {
            Cp c = cp.get(i);
            if (c != null && c.tag == 8) {
                String s = utf(u2(c.body, 0));
                if (s != null && s.contains(part)) out.add(i);
            }
        }
        return out;
    }

    private int add(int tag, byte[] body) {
        cp.add(new Cp(tag, body));
        return cp.size() - 1;
    }

    int utf8(String s) {
        for (int i = 1; i < cp.size(); i++) {
            Cp c = cp.get(i);
            if (c != null && c.tag == 1 && s.equals(utf(i))) return i;
        }
        byte[] m = Mutf8.encode(s);
        byte[] body = new byte[m.length + 2];
        body[0] = (byte) (m.length >> 8);
        body[1] = (byte) m.length;
        System.arraycopy(m, 0, body, 2, m.length);
        return add(1, body);
    }

    int classRef(String internal) {
        return add(7, two(utf8(internal)));
    }

    int string(String s) {
        return add(8, two(utf8(s)));
    }

    private int nameType(String name, String desc) {
        return add(12, four(utf8(name), utf8(desc)));
    }

    int methodRef(String owner, String name, String desc) {
        return add(10, four(classRef(owner), nameType(name, desc)));
    }

    int ifaceMethodRef(String owner, String name, String desc) {
        return add(11, four(classRef(owner), nameType(name, desc)));
    }

    // ------------------------------------------------------------------ методи

    String name(Method m) {
        return utf(m.name);
    }

    String desc(Method m) {
        return utf(m.desc);
    }

    Attr attr(Method m, String name) {
        for (Attr a : m.attrs) if (name.equals(utf(a.name))) return a;
        return null;
    }

    /** Чи є в коді методу ldc / ldc_w запису пулу з {@code indexes}. Розбір інструкцій точний. */
    boolean codeLoads(Method m, List<Integer> indexes) {
        Attr code = attr(m, "Code");
        if (code == null || indexes.isEmpty()) return false;
        byte[] d = code.data;
        int len = u4(d, 4);
        int start = 8, end = 8 + len, p = start;
        while (p < end) {
            int op = d[p] & 0xff;
            if (op == 0x12) { // ldc
                if (indexes.contains(d[p + 1] & 0xff)) return true;
            } else if (op == 0x13) { // ldc_w
                if (indexes.contains(u2(d, p + 1))) return true;
            }
            p += insnLength(d, p, start);
        }
        return false;
    }

    /** Чи викликає код методу метод інтерфейсу або класу з ім'ям {@code called}. Розбір інструкцій точний. */
    boolean codeCalls(Method m, String called) {
        Attr code = attr(m, "Code");
        if (code == null) return false;
        byte[] d = code.data;
        int start = 8, end = start + u4(d, 4), p = start;
        while (p < end) {
            int op = d[p] & 0xff;
            if (op == 0xb6 || op == 0xb9) { // invokevirtual, invokeinterface
                Cp ref = cp.get(u2(d, p + 1));
                Cp nt = ref == null ? null : cp.get(u2(ref.body, 2));
                if (nt != null && called.equals(utf(u2(nt.body, 0)))) return true;
            }
            p += insnLength(d, p, start);
        }
        return false;
    }

    private static int insnLength(byte[] d, int p, int codeStart) {
        int op = d[p] & 0xff;
        switch (op) {
            case 0x10: case 0x12: case 0x15: case 0x16: case 0x17: case 0x18: case 0x19:
            case 0x36: case 0x37: case 0x38: case 0x39: case 0x3a: case 0xa9: case 0xbc:
                return 2;
            case 0x11: case 0x13: case 0x14: case 0x84: case 0xb2: case 0xb3: case 0xb4: case 0xb5:
            case 0xb6: case 0xb7: case 0xb8: case 0xbb: case 0xbd: case 0xc0: case 0xc1:
            case 0x99: case 0x9a: case 0x9b: case 0x9c: case 0x9d: case 0x9e: case 0x9f: case 0xa0:
            case 0xa1: case 0xa2: case 0xa3: case 0xa4: case 0xa5: case 0xa6: case 0xa7: case 0xa8:
            case 0xc6: case 0xc7:
                return 3;
            case 0xc5:
                return 4;
            case 0xb9: case 0xba: case 0xc8: case 0xc9:
                return 5;
            case 0xc4: // wide
                return (d[p + 1] & 0xff) == 0x84 ? 6 : 4;
            case 0xaa: { // tableswitch
                int q = p + 1;
                while ((q - codeStart) % 4 != 0) q++;
                int lo = u4(d, q + 4), hi = u4(d, q + 8);
                return q + 12 + 4 * (hi - lo + 1) - p;
            }
            case 0xab: { // lookupswitch
                int q = p + 1;
                while ((q - codeStart) % 4 != 0) q++;
                int n = u4(d, q + 4);
                return q + 8 + 8 * n - p;
            }
            default:
                return 1;
        }
    }

    /** Типи параметрів з дескриптора у вигляді дескрипторів ({@code Ljava/lang/String;}, {@code I}, ...). */
    static List<String> params(String desc) {
        List<String> out = new ArrayList<String>();
        int i = 1;
        while (desc.charAt(i) != ')') {
            int s = i;
            while (desc.charAt(i) == '[') i++;
            if (desc.charAt(i) == 'L') i = desc.indexOf(';', i);
            i++;
            out.add(desc.substring(s, i));
        }
        return out;
    }

    static String returns(String desc) {
        return desc.substring(desc.indexOf(')') + 1);
    }

    /**
     * Перейменувати {@code m} на {@code newName} і додати на його місце обгортку з тим самим ім'ям: обгортка кладе
     * в масив {@code [tag, власник (Class), нове ім'я, this, аргументи...]}, викликає функцію агента з
     * {@code System.getProperties().get(key)} і повертає її результат (для void відкидає). Лише для методів з усіма
     * параметрами-посиланнями (перевіряє той, хто кличе). У статичного методу (31.12.2026) замість this стоїть null, і
     * {@code callOriginal} для нього не підтримано.
     *
     * @param callOriginal true: після виклику функції обгортка сама викликає перейменований метод з тими ж аргументами
     *                     і повертає його результат (для void-методів), результат функції відкидається
     */
    void wrap(Method m, String newName, String key, String tag, boolean callOriginal) {
        String origName = name(m);
        String desc = desc(m);
        String owner = className();
        List<String> ps = params(desc);
        String ret = returns(desc);
        boolean fixed = (m.access & ACC_STATIC) != 0;
        if (fixed && callOriginal) throw new IllegalArgumentException("wrap: static " + origName);

        Method w = new Method();
        w.access = m.access & ~(ACC_SYNTHETIC | ACC_BRIDGE | ACC_NATIVE | ACC_ABSTRACT);
        w.name = m.name;
        w.desc = m.desc;
        m.name = utf8(newName);
        // перейменований: ті самі атрибути (код, винятки, анотації); прибрати лише «вараргс», щоб не плутати рефлексію
        m.access &= ~ACC_VARARGS;

        Code c = new Code();
        c.op(0xb8).u2(methodRef("java/lang/System", "getProperties", "()Ljava/util/Properties;"));
        c.op(0x13).u2(string(key));
        c.op(0xb6).u2(methodRef("java/util/Properties", "get", "(Ljava/lang/Object;)Ljava/lang/Object;"));
        c.op(0xc0).u2(classRef("java/util/function/Function"));
        // з callOriginal аргументи функції не потрібні (лише this), тож параметри можуть бути й примітивами
        int passed = callOriginal ? 0 : ps.size();
        c.op(0x11).u2(4 + passed);
        c.op(0xbd).u2(classRef("java/lang/Object"));
        c.op(0x59).op(0x03).op(0x13).u2(string(tag)).op(0x53);
        c.op(0x59).op(0x04).op(0x13).u2(classRef(owner)).op(0x53);
        c.op(0x59).op(0x05).op(0x13).u2(string(newName)).op(0x53);
        c.op(0x59).op(0x06).op(fixed ? 0x01 : 0x2a).op(0x53); // aconst_null або this
        // 07.12.2026 (скіни): boolean і int пакуються в Boolean / Integer (getTextures(GameProfile, boolean)); слоти
        // рахуються з урахуванням long і double, хоча такі параметри сюди поки не йдуть
        for (int i = 0, slot = fixed ? 0 : 1; i < passed; i++) {
            String p = ps.get(i);
            c.op(0x59).op(0x11).u2(4 + i);
            if (p.equals("Z")) {
                c.op(0xc4).op(0x15).u2(slot).op(0xb8).u2(methodRef("java/lang/Boolean", "valueOf", "(Z)Ljava/lang/Boolean;"));
            } else if (p.equals("I")) {
                c.op(0xc4).op(0x15).u2(slot).op(0xb8).u2(methodRef("java/lang/Integer", "valueOf", "(I)Ljava/lang/Integer;"));
            } else if (p.startsWith("L") || p.startsWith("[")) {
                c.op(0xc4).op(0x19).u2(slot);
            } else {
                throw new IllegalArgumentException("wrap: unsupported parameter " + p);
            }
            c.op(0x53);
            slot += (p.equals("J") || p.equals("D")) ? 2 : 1;
        }
        c.op(0xb9).u2(ifaceMethodRef("java/util/function/Function", "apply", "(Ljava/lang/Object;)Ljava/lang/Object;")).u1(2).u1(0);
        int slots = 1;
        for (String p : ps) slots += (p.equals("J") || p.equals("D")) ? 2 : 1;
        if (callOriginal) {
            c.op(0x57); // pop
            c.op(0x2a);
            int slot = 1;
            for (String p : ps) {
                char k = p.charAt(0);
                int op = k == 'J' ? 0x16 : k == 'F' ? 0x17 : k == 'D' ? 0x18 : (k == 'L' || k == '[') ? 0x19 : 0x15;
                c.op(0xc4).op(op).u2(slot); // wide xload: будь-який номер слота
                slot += (k == 'J' || k == 'D') ? 2 : 1;
            }
            boolean priv = (m.access & ACC_PRIVATE) != 0;
            c.op(priv ? 0xb7 : 0xb6).u2(methodRef(owner, newName, desc));
            c.op(returnOp(ret));
        } else if (ret.equals("V")) {
            c.op(0x57).op(0xb1);
        } else if (ret.equals("Z")) { // 27.12.2026: відкриття світу повертає boolean
            c.op(0xc0).u2(classRef("java/lang/Boolean"));
            c.op(0xb6).u2(methodRef("java/lang/Boolean", "booleanValue", "()Z")).op(0xac);
        } else {
            c.op(0xc0).u2(classRef(ret.startsWith("[") ? ret : ret.substring(1, ret.length() - 1)));
            c.op(0xb0);
        }
        int maxLocals = slots;
        byte[] code = c.bytes();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        DataOutputStream o = new DataOutputStream(bo);
        try {
            o.writeShort(10 + 2 * ps.size()); // max_stack з запасом
            o.writeShort(maxLocals);
            o.writeInt(code.length);
            o.write(code);
            o.writeShort(0); // exception table
            o.writeShort(0); // attributes
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        w.attrs.add(new Attr(utf8("Code"), bo.toByteArray()));
        Attr ex = attr(m, "Exceptions");
        if (ex != null) w.attrs.add(new Attr(ex.name, ex.data));
        methods.add(w);
    }

    private static int returnOp(String ret) {
        switch (ret.charAt(0)) {
            case 'V': return 0xb1;
            case 'Z': case 'B': case 'C': case 'S': case 'I': return 0xac;
            case 'J': return 0xad;
            case 'F': return 0xae;
            case 'D': return 0xaf;
            default: return 0xb0;
        }
    }

    byte[] toBytes() {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(bo);
            o.write(head);
            o.writeShort(cp.size());
            for (int i = 1; i < cp.size(); i++) {
                Cp c = cp.get(i);
                if (c == null) continue;
                o.writeByte(c.tag);
                o.write(c.body);
            }
            o.writeShort(access);
            o.writeShort(thisClass);
            o.write(middle);
            o.writeShort(methods.size());
            for (Method m : methods) {
                o.writeShort(m.access);
                o.writeShort(m.name);
                o.writeShort(m.desc);
                o.writeShort(m.attrs.size());
                for (Attr a : m.attrs) {
                    o.writeShort(a.name);
                    o.writeInt(a.data.length);
                    o.write(a.data);
                }
            }
            o.write(tail);
            return bo.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ дрібниці

    static int u2(byte[] b, int p) {
        return ((b[p] & 0xff) << 8) | (b[p + 1] & 0xff);
    }

    static int u4(byte[] b, int p) {
        return ((b[p] & 0xff) << 24) | ((b[p + 1] & 0xff) << 16) | ((b[p + 2] & 0xff) << 8) | (b[p + 3] & 0xff);
    }

    private static byte[] two(int a) {
        return new byte[]{(byte) (a >> 8), (byte) a};
    }

    private static byte[] four(int a, int b) {
        return new byte[]{(byte) (a >> 8), (byte) a, (byte) (b >> 8), (byte) b};
    }

    private static final class Reader {
        final byte[] b;
        int pos;

        Reader(byte[] b) {
            this.b = b;
        }

        int u1() {
            return b[pos++] & 0xff;
        }

        int u2() {
            int v = ClassEdit.u2(b, pos);
            pos += 2;
            return v;
        }

        int u2At(int p) {
            return ClassEdit.u2(b, p);
        }

        int u4() {
            int v = ClassEdit.u4(b, pos);
            pos += 4;
            return v;
        }
    }

    private static final class Code {
        private final ByteArrayOutputStream b = new ByteArrayOutputStream();

        Code op(int v) {
            b.write(v);
            return this;
        }

        Code u1(int v) {
            b.write(v);
            return this;
        }

        Code u2(int v) {
            b.write(v >> 8);
            b.write(v);
            return this;
        }

        byte[] bytes() {
            return b.toByteArray();
        }
    }

    /** Модифікований UTF-8 class-файлів (нуль двома байтами, символи поза BMP сурогатними парами). */
    static final class Mutf8 {
        static String decode(byte[] b, int off, int len) {
            StringBuilder s = new StringBuilder(len);
            int i = off, end = off + len;
            while (i < end) {
                int c = b[i++] & 0xff;
                if (c < 0x80) {
                    s.append((char) c);
                } else if ((c & 0xe0) == 0xc0) {
                    s.append((char) (((c & 0x1f) << 6) | (b[i++] & 0x3f)));
                } else {
                    s.append((char) (((c & 0x0f) << 12) | ((b[i++] & 0x3f) << 6) | (b[i++] & 0x3f)));
                }
            }
            return s.toString();
        }

        static byte[] encode(String s) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c != 0 && c < 0x80) {
                    o.write(c);
                } else if (c < 0x800) {
                    o.write(0xc0 | (c >> 6));
                    o.write(0x80 | (c & 0x3f));
                } else {
                    o.write(0xe0 | (c >> 12));
                    o.write(0x80 | ((c >> 6) & 0x3f));
                    o.write(0x80 | (c & 0x3f));
                }
            }
            return o.toByteArray();
        }

        static byte[] ascii(String s) {
            return s.getBytes(StandardCharsets.UTF_8);
        }
    }
}
