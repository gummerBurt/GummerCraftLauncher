/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 27.12.2026 (тікет #711, модпак «The silent forest: siren head», Forge 1.19.2-43.4.0): головний клас мода має лише
 * конструктор з {@code FMLJavaModLoadingContext} (так робить новий MCreator). Forge дає його модам лише з певної версії, а
 * старший шукає конструктор без аргументів і падає {@code NoSuchMethodException: ...Mod.<init>()}. У mods.toml мода про це
 * ні слова («[43,)»), тож вимогу дізнаємось з самого класу. Найменші версії зі списків змін Forge (#10074 та перенесення).
 */
final class ContextCtor {

    private static final String CONTEXT = "(Lnet/minecraftforge/fml/javafmlmod/FMLJavaModLoadingContext;)V";
    private static final String MOD = "Lnet/minecraftforge/fml/common/Mod;";
    /** Скільки класів «...Mod.class» читати в одному jar. */
    private static final int MAX = 40;

    /** Версія гри -> перший Forge, який дає модам контекст. */
    private static final Map<String, String> SINCE;

    static {
        Map<String, String> m = new HashMap<String, String>();
        m.put("1.19.2", "43.4.3");
        m.put("1.19.4", "45.3.4");
        m.put("1.20.1", "47.3.10");
        m.put("1.20.4", "49.1.6");
        m.put("1.20.6", "50.1.17");
        m.put("1.21.1", "52.0.9");
        SINCE = Collections.unmodifiableMap(m);
    }

    private ContextCtor() {
    }

    /** Перший Forge для цієї гри, який приймає такі моди, або null, якщо невідомо. */
    static String since(String game) {
        return game == null ? null : SINCE.get(game);
    }

    private static final Pattern NO_CTOR = Pattern.compile("NoSuchMethodException: [\\w.$]+\\.<init>\\(\\)");
    private static final Pattern FORGE = Pattern.compile("(?:fmlloader|javafmllanguage|fmlcore)[-@](1\\.[0-9.]+)-([0-9.]+[0-9])");

    /** Версія Forge, якої бракує моду з цього вильоту, або null: виліт не про це чи Forge досить новий. */
    static String neededIn(String log) {
        if (!NO_CTOR.matcher(log).find() || !log.contains("FMLModContainer.constructMod")) return null;
        Matcher m = FORGE.matcher(log);
        if (!m.find()) return null;
        String need = since(m.group(1));
        return need != null && ModVersionFix.compare(m.group(2), need) < 0 ? need : null;
    }

    /** Чи є в jar головний клас мода, який можна створити лише з контекстом. */
    static boolean only(ZipFile zip) {
        if (zip.getEntry("META-INF/mods.toml") == null) return false;
        int read = 0;
        for (Enumeration<? extends ZipEntry> en = zip.entries(); en.hasMoreElements() && read < MAX; ) {
            ZipEntry e = en.nextElement();
            String n = e.getName();
            if (!n.endsWith("Mod.class") || n.indexOf('$') >= 0 || e.getSize() > 512 * 1024) continue;
            read++;
            try (InputStream in = zip.getInputStream(e)) {
                byte[] b = com.google.common.io.ByteStreams.toByteArray(in);
                String s = new String(b, StandardCharsets.ISO_8859_1);
                if (s.contains(CONTEXT) && s.contains(MOD) && onlyContext(b)) return true;
            } catch (IOException | RuntimeException ex) {
                // незвичний клас: гра покаже сама
            }
        }
        return false;
    }

    /** Інтерфейси, які реалізує клас («a/b/C»). */
    static java.util.List<String> interfaces(byte[] cls) throws IOException {
        java.util.List<String> out = new java.util.ArrayList<String>();
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(cls));
        if (in.readInt() != 0xCAFEBABE) return out;
        in.readInt();
        int n = in.readUnsignedShort();
        String[] utf = new String[n];
        int[] name = new int[n];
        for (int i = 1; i < n; i++) {
            int tag = in.readUnsignedByte();
            if (tag == 1) utf[i] = in.readUTF();
            else if (tag == 5 || tag == 6) {
                in.readLong();
                i++; // long і double займають два місця
            } else if (tag == 7) name[i] = in.readUnsignedShort();
            else if (tag == 8 || tag == 16 || tag == 19 || tag == 20) in.readUnsignedShort();
            else if (tag == 15) {
                in.readUnsignedByte();
                in.readUnsignedShort();
            } else in.readInt();
        }
        in.readUnsignedShort();
        in.readUnsignedShort();
        in.readUnsignedShort();
        for (int i = in.readUnsignedShort(); i > 0; i--) out.add(String.valueOf(utf[name[in.readUnsignedShort()]]));
        return out;
    }

    /** Розбір класу: серед конструкторів є з контекстом і немає без аргументів. */
    static boolean onlyContext(byte[] cls) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(cls));
        if (in.readInt() != 0xCAFEBABE) return false;
        in.readInt();
        int n = in.readUnsignedShort();
        String[] utf = new String[n];
        for (int i = 1; i < n; i++) {
            int tag = in.readUnsignedByte();
            if (tag == 1) utf[i] = in.readUTF();
            else if (tag == 5 || tag == 6) {
                in.readLong();
                i++; // long і double займають два місця
            } else if (tag == 7 || tag == 8 || tag == 16 || tag == 19 || tag == 20) in.readUnsignedShort();
            else if (tag == 15) {
                in.readUnsignedByte();
                in.readUnsignedShort();
            } else in.readInt();
        }
        in.readUnsignedShort();
        in.readUnsignedShort();
        in.readUnsignedShort();
        for (int i = in.readUnsignedShort(); i > 0; i--) in.readUnsignedShort();
        boolean context = false, plain = false;
        for (int part = 0; part < 2; part++) { // поля, потім методи
            for (int i = in.readUnsignedShort(); i > 0; i--) {
                in.readUnsignedShort();
                String name = utf[in.readUnsignedShort()], desc = utf[in.readUnsignedShort()];
                for (int a = in.readUnsignedShort(); a > 0; a--) {
                    in.readUnsignedShort();
                    in.readFully(new byte[in.readInt()]);
                }
                if (part == 1 && "<init>".equals(name)) {
                    context |= CONTEXT.equals(desc);
                    plain |= "()V".equals(desc);
                }
            }
        }
        return context && !plain;
    }
}
