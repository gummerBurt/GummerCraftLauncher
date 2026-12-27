/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.lanagent;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 27.12.2026: гравець більше не обирає, друг поруч чи далеко. Лаунчер друга питає у своїй мережі «хто тримає світ з цією
 * адресою», а гра хоста відповідає портом світу, і друг заходить навпростець, а не через ретранслятор. Не відповів ніхто
 * (інша мережа, фаєрвол, гостьовий Wi-Fi): друг іде за адресою в інтернеті.
 *
 * <p>Своє запитання, а не оголошення гри на 224.0.2.60:4445: щоб слухати оголошення, лаунчер кожного гостя мусив би
 * відкрити порт, і Windows питала б дозвіл для нього навіть тоді, коли друг в іншому місті. В оголошенні до того ж лише
 * нік і назва світу, а тут світ упізнається за адресою.</p>
 *
 * <p>Запит: {@code GummerLAN1 ask <мітка> <адреса або -> <нік або ->}, відповідь: {@code GummerLAN1 here <мітка> <порт>}.
 * Ті самі рядки в {@code NearWorld} лаунчера.</p>
 */
final class Near {

    static final String GROUP = "239.71.67.1";
    static final int PORT = 4447;
    static final String ASK = "GummerLAN1 ask ", HERE = "GummerLAN1 here ";
    /** Стільки чекати запиту, а тоді перевірити, чи не з'явилась нова мережа (Wi-Fi під'єднали посеред гри). */
    private static final int REJOIN_MS = 30_000;

    private volatile int port;
    private volatile String address, nick;
    private boolean running;

    /** Світ відкрито на цьому порту. */
    synchronized void open(int worldPort, String host) {
        port = worldPort;
        nick = host;
        if (running) return;
        running = true;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                listen();
            }
        }, "GummerLAN near");
        t.setDaemon(true);
        t.start();
    }

    /** Адреса світу в інтернеті, за якою його шукатиме друг. */
    void address(String a) {
        address = a.trim().toLowerCase(Locale.ROOT);
    }

    private void listen() {
        try (MulticastSocket s = new MulticastSocket(null)) {
            s.setReuseAddress(true); // дві гри на одному ПК
            s.bind(new InetSocketAddress(PORT));
            s.setSoTimeout(REJOIN_MS);
            InetSocketAddress group = new InetSocketAddress(InetAddress.getByName(GROUP), PORT);
            Set<String> joined = new HashSet<String>();
            join(s, group, joined);
            byte[] buf = new byte[512];
            while (true) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(p);
                } catch (SocketTimeoutException e) {
                    join(s, group, joined);
                    continue;
                }
                String reply = reply(new String(p.getData(), p.getOffset(), p.getLength(), "UTF-8"), address, nick, port);
                if (reply == null || Net.free(port)) continue; // не про наш світ або його вже закрито
                byte[] b = reply.getBytes("UTF-8");
                s.send(new DatagramPacket(b, b.length, p.getSocketAddress()));
                Hook.log("a friend is in the same network, the world is on port " + port);
            }
        } catch (IOException e) {
            Hook.log("friends in the same network will join over the internet: " + e);
        } finally {
            synchronized (this) {
                running = false;
            }
        }
    }

    /** Відповідь на запит або null, якщо шукають не цей світ. */
    static String reply(String ask, String address, String nick, int port) {
        if (port <= 0 || !ask.startsWith(ASK)) return null;
        String[] a = ask.substring(ASK.length()).trim().split(" ");
        if (a.length != 3 || !a[0].matches("[a-z0-9]{8,32}")) return null;
        boolean mine = !a[1].equals("-") && a[1].equalsIgnoreCase(address) || !a[2].equals("-") && a[2].equalsIgnoreCase(nick);
        return mine ? HERE + a[0] + " " + port : null;
    }

    private static void join(MulticastSocket s, InetSocketAddress group, Set<String> joined) throws IOException {
        for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            try {
                if (joined.contains(n.getName()) || !n.isUp() || n.isLoopback() || !n.supportsMulticast() || !v4(n)) continue;
                s.joinGroup(group, n);
                joined.add(n.getName());
            } catch (IOException e) {
                // ця мережа не вміє групових адрес: запит прийде широкомовним
            }
        }
    }

    private static boolean v4(NetworkInterface n) {
        for (InterfaceAddress a : n.getInterfaceAddresses()) if (a != null && a.getAddress() instanceof Inet4Address) return true;
        return false;
    }
}
