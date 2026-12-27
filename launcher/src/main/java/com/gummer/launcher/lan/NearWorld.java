/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.lan;

import com.gummer.launcher.server.ServerPing;
import lombok.extern.java.Log;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 27.12.2026 (гаммер: «на питаннях "близько чи далеко" сипалось багато гравців»): чи не в моїй мережі світ друга. Перед
 * запуском гри лаунчер питає всі свої мережі, гра хоста відповідає портом (агент, клас {@code Near}: там і чому не
 * оголошення самої гри), а далі пробне з'єднання. Вийшло: заходимо навпростець. Ні: за адресою в інтернеті, як завжди.
 *
 * <p>За однаковою зовнішньою адресою ({@code same_net} сервера друзів) цього не визначити: у мобільних операторів вона
 * одна на тисячі незнайомих людей.</p>
 */
@Log
public final class NearWorld {

    static final String GROUP = "239.71.67.1";
    static final int PORT = 4447;
    static final String ASK = "GummerLAN1 ask ", HERE = "GummerLAN1 here ";
    /** Скільки чекаємо відповіді і коли питаємо: Wi-Fi губить групові пакети, тому тричі. */
    private static final int WAIT_MS = 900;
    private static final int[] ASK_AT_MS = {0, 250, 500};
    private static final int CONNECT_MS = 1500;

    private NearWorld() {
    }

    /**
     * Адреса «ip:порт» світу друга в моїй мережі або null. Блокує до секунди (з відповіддю ще до 1,5 с), не з потоку
     * інтерфейсу.
     *
     * @param address адреса світу в інтернеті або null
     * @param nick    нік хоста, коли адреси немає, або null
     */
    public static String find(String address, String nick) {
        String a = word(address == null ? null : ServerPing.hostOf(address), "[a-z0-9.-]{3,200}"), n = word(nick, "[a-z0-9_]{1,32}");
        if (a.equals("-") && n.equals("-")) return null;
        String token = UUID.randomUUID().toString().replace("-", "");
        byte[] ask = (ASK + token + " " + a + " " + n).getBytes(StandardCharsets.UTF_8);
        try (MulticastSocket s = new MulticastSocket(0)) {
            s.setBroadcast(true);
            long from = System.currentTimeMillis();
            Set<String> tried = new HashSet<String>();
            byte[] buf = new byte[256];
            for (int i = 0; i < ASK_AT_MS.length; i++) {
                send(s, ask);
                long until = from + (i + 1 < ASK_AT_MS.length ? ASK_AT_MS[i + 1] : WAIT_MS);
                for (long left; (left = until - System.currentTimeMillis()) > 0; ) {
                    s.setSoTimeout((int) left);
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    try {
                        s.receive(p);
                    } catch (SocketTimeoutException e) {
                        break;
                    }
                    int port = port(new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8), token);
                    if (port == 0) continue;
                    String at = p.getAddress().getHostAddress() + ":" + port;
                    if (!tried.add(at)) continue;
                    if (ServerPing.answers(at, CONNECT_MS)) {
                        log.info("The friend's world is in this network: " + at);
                        return at;
                    }
                    log.info("The friend's world is in this network, but " + at + " does not answer");
                }
            }
        } catch (IOException e) {
            log.info("Could not look for the friend's world in this network: " + e);
        }
        return null;
    }

    private static String word(String s, String allowed) {
        String w = s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
        return w.matches(allowed) ? w : "-";
    }

    /** Порт з відповіді саме на наш запит або 0. */
    static int port(String reply, String token) {
        String start = HERE + token + " ";
        if (!reply.startsWith(start)) return 0;
        String p = reply.substring(start.length()).trim();
        int port = p.matches("[0-9]{1,5}") ? Integer.parseInt(p) : 0;
        return port > 65535 ? 0 : port;
    }

    /** У кожну мережу ПК (Wi-Fi, кабель, Radmin чи Hamachi): груповим пакетом і широкомовним, дехто пропускає лише один. */
    private static void send(MulticastSocket s, byte[] ask) throws IOException {
        InetAddress group = InetAddress.getByName(GROUP);
        for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            try {
                if (!n.isUp() || n.isLoopback()) continue;
                boolean v4 = false;
                for (InterfaceAddress a : n.getInterfaceAddresses()) {
                    if (a == null || !(a.getAddress() instanceof Inet4Address)) continue;
                    v4 = true;
                    if (a.getBroadcast() != null) s.send(new DatagramPacket(ask, ask.length, a.getBroadcast(), PORT));
                }
                if (!v4 || !n.supportsMulticast()) continue;
                s.setNetworkInterface(n);
                s.send(new DatagramPacket(ask, ask.length, group, PORT));
            } catch (IOException e) {
                // ця мережа не приймає: питаємо решту
            }
        }
    }
}
