/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.lanagent;

import java.util.Locale;

/**
 * 31.12.2026 (тікет #791): гра на Forge дописує до адреси, на яку заходить, свою мітку. Ретранслятор e4mc (і наш, з того
 * самого коду) шукає світ за адресою і вміє прибрати лише {@code FML}, {@code FML2} і {@code FML3}. З Minecraft 1.20.2
 * мітка інша, {@code FORGE}: ретранслятор такого світу не знає, і друг не заходить ні за якою адресою. Тому в друга
 * мітка дорогою стає {@code FML3}, а в хоста знову {@code FORGE}: Forge має знати, що в гравця ті самі моди.
 *
 * <p>З Minecraft 26.4 адреса це об'єкт з властивостями, і мітка пишеться як {@code світ.e4mc.link?FORGE=0}. Властивості
 * може додати і сама гра, тож там до ретранслятора не йде жодна.</p>
 *
 * <p>Світ у своїй мережі відкривається без ретранслятора, там цього не видно.</p>
 */
final class ForgeMark {

    /** Forge від 1.20.2; назви класу і методів у ньому справжні, не SRG. */
    static final String CLASS = "net/minecraftforge/network/NetworkContext";
    /** {@code static String enhanceHostName(String)} у друга і {@code void processIntention(String)} у хоста. */
    static final String SENDS = "enhanceHostName", READS = "processIntention";

    /** Minecraft від 26.4 на будь-якому модлоадері: {@code hostForIntentPacket()} і {@code fromIntentPacket(пакет)}. */
    static final String DETAILS = "net/minecraft/network/ServerConnectionDetails";
    static final String SENDS_NOW = "hostForIntentPacket", READS_NOW = "fromIntentPacket";

    private static final String NEW = "\0FORGE", KNOWN = "\0FML3\0", QUERY = "?FORGE=0";
    private static final String[] RELAYS = {".e4mc.link", ".world.gummercraft.fun"};

    private ForgeMark() {
    }

    /** Адреса з міткою, яку гра друга надсилає: для ретранслятора мітка, яку він знає, для решти серверів як є. */
    static String sent(String address) {
        if (address == null) return null;
        int at = address.indexOf(NEW), query = address.indexOf('?');
        boolean forge = at > 0 || address.contains("FORGE=");
        if (at <= 0) at = query;
        if (at <= 0) return address;
        String host = address.substring(0, at).toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        for (String r : RELAYS) if (host.endsWith(r)) return forge ? host + KNOWN : host;
        return address;
    }

    /** Те, що прийшло до хоста: гравець на Forge цієї самої версії, отже мітка має бути нова. */
    static String read(String address) {
        return address == null || !address.endsWith(KNOWN) ? address
                : address.substring(0, address.length() - KNOWN.length()) + NEW;
    }

    /** Те саме для пакета гри від 26.4 (record: версія, адреса, порт, намір): копія з новою міткою або він сам. */
    static Object read(Object packet) throws Exception {
        java.util.List<Class<?>> types = new java.util.ArrayList<Class<?>>();
        java.util.List<Object> values = new java.util.ArrayList<Object>();
        boolean changed = false;
        for (java.lang.reflect.Field f : packet.getClass().getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            Object v = f.get(packet);
            if (v instanceof String && ((String) v).endsWith(KNOWN)) {
                v = ((String) v).substring(0, ((String) v).length() - KNOWN.length()) + QUERY;
                changed = true;
            }
            types.add(f.getType());
            values.add(v);
        }
        if (!changed) return packet;
        java.lang.reflect.Constructor<?> c = packet.getClass().getDeclaredConstructor(types.toArray(new Class<?>[0]));
        c.setAccessible(true);
        return c.newInstance(values.toArray());
    }
}
